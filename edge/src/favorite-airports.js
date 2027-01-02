import { ensureIdentity } from "./user-email.js";
import { formatCommentDetails, recentCommentDetails } from "./comment-email.js";

const MAX_AIRPORTS = 200;
const COUNT_CHUNK = 50;
const AIRPORT_CATALOG_URL = "https://303562915.github.io/unicanta/airports/catalog.json";

/** 与客户端 `normalizeAirportName` 同一套：只用于把收藏的机场和目录条目对上。 */
function normalizeAirportName(name) {
  let text = String(name || "").toLowerCase().replace(/[ \u3000　（）()]/g, "");
  const suffixes = ["网络加速器", "加速器", "机场", "vpn", "telecom", "network", "云"];
  let changed = true;
  while (changed) {
    changed = false;
    for (const suffix of suffixes) {
      if (text.length > suffix.length && text.endsWith(suffix)) {
        text = text.slice(0, -suffix.length);
        changed = true;
      }
    }
  }
  return text;
}

function promoSignature(promo) {
  if (!promo) return "";
  return JSON.stringify({
    discount: promo.discount ?? null,
    until: String(promo.until ?? ""),
    note: String(promo.note ?? ""),
  });
}

function promoSummary(promo) {
  if (!promo) return "";
  const parts = [];
  if (promo.discount !== null && promo.discount !== undefined && promo.discount !== "") {
    parts.push(`${promo.discount} 折`);
  }
  if (promo.until) parts.push(`截止 ${promo.until}`);
  return parts.join(" · ");
}

function json(body, status = 200) {
  return new Response(JSON.stringify(body), {
    status,
    headers: {
      "Cache-Control": "no-store",
      "Content-Type": "application/json; charset=utf-8",
      "X-Content-Type-Options": "nosniff",
    },
  });
}

/** 把客户端交来的机场收藏归一成 airportId → { name, emailNotify }；非法 id、重复的去掉，最多 200 条。 */
function parseAirports(payload) {
  const raw = Array.isArray(payload?.airports) ? payload.airports : [];
  const airports = new Map();
  for (const item of raw) {
    const id = String(item?.airportId ?? "").trim();
    if (!/^[1-9][0-9]{0,19}$/.test(id)) continue;
    const name = String(item?.name ?? "").trim().slice(0, 120);
    const emailNotify = item?.emailNotify === false ? 0 : 1;
    if (!airports.has(id)) airports.set(id, { name, emailNotify });
    if (airports.size >= MAX_AIRPORTS) break;
  }
  return airports;
}

/** 每个机场当前评论总数（comments_visible 里 kind='airport' 的行数）。 */
export async function airportCommentCounts(env, airportIds) {
  const counts = new Map();
  const unique = [...new Set(airportIds.map((id) => String(id ?? "").trim()).filter(Boolean))];
  for (let i = 0; i < unique.length; i += COUNT_CHUNK) {
    const chunk = unique.slice(i, i + COUNT_CHUNK);
    const placeholders = chunk.map(() => "?").join(",");
    const rows = await env.DB.prepare(
      `SELECT target, COUNT(*) AS n
         FROM comments_visible
        WHERE kind = 'airport' AND target IN (${placeholders})
        GROUP BY target`,
    ).bind(...chunk).all();
    for (const row of rows?.results || []) {
      counts.set(String(row.target), Number(row.n) || 0);
    }
  }
  return counts;
}

/**
 * GET/POST /api/v1/favorite-airports —— 这个账号收藏的机场（供新评论邮件提醒）。
 *
 * GET  : `{ airports: [{ airportId, name, emailNotify }] }`
 * POST : `{ airports: [{ airportId, name, emailNotify }] }` 整份替换。
 *        新收藏的条目把 `notified_comments` 设成当前评论总数（建基线，不因旧评论发邮件）；
 *        已有条目保留原来的基线，评论变多后由即时通知或定时任务发信。
 */
export async function favoriteAirports(request, env = {}) {
  if (request.method !== "GET" && request.method !== "POST") {
    return json({ error: "method_not_allowed" }, 405);
  }
  if (!env.DB?.prepare) return json({ error: "not_ready" }, 503);
  if (!env.IDENTITY_HMAC_SECRET) return json({ error: "identity_unavailable" }, 503);

  const identity = await ensureIdentity(request, env);
  if (!identity?.userId) return json({ error: "unauthorized" }, 401);
  const userId = String(identity.userId);

  if (request.method === "GET") {
    try {
      const rows = await env.DB.prepare(
        "SELECT airport_id, name, email_notify FROM favorite_airports WHERE user_id = ? ORDER BY created_at DESC, airport_id ASC",
      ).bind(userId).all();
      return json({
        airports: (rows?.results || []).map((row) => ({
          airportId: String(row.airport_id || ""),
          name: String(row.name || ""),
          emailNotify: Number(row.email_notify ?? 1) !== 0,
        })),
      });
    } catch (error) {
      return json({ error: "favorite_airports_read_failed", message: String(error?.message || error).slice(0, 160) }, 503);
    }
  }

  let payload;
  try {
    payload = await request.json();
  } catch {
    return json({ error: "invalid_json" }, 400);
  }
  const airports = parseAirports(payload);
  const now = new Date().toISOString();

  try {
    const existingRows = await env.DB.prepare(
      "SELECT airport_id FROM favorite_airports WHERE user_id = ?",
    ).bind(userId).all();
    const existing = new Set((existingRows?.results || []).map((row) => String(row.airport_id || "")));

    const added = [...airports.keys()].filter((id) => !existing.has(id));
    const counts = added.length ? await airportCommentCounts(env, added) : new Map();

    const removed = [...existing].filter((id) => !airports.has(id));
    for (const id of removed) {
      await env.DB.prepare("DELETE FROM favorite_airports WHERE user_id = ? AND airport_id = ?")
        .bind(userId, id).run();
    }
    for (const [id, airport] of airports) {
      const baseline = counts.get(id) ?? 0;
      await env.DB.prepare(
        `INSERT INTO favorite_airports (user_id, airport_id, name, email_notify, created_at, updated_at, notified_comments)
         VALUES (?,?,?,?,?,?,?)
         ON CONFLICT(user_id, airport_id) DO UPDATE SET
           name=CASE WHEN excluded.name <> '' THEN excluded.name ELSE favorite_airports.name END,
           email_notify=excluded.email_notify, updated_at=excluded.updated_at`,
      ).bind(userId, id, airport.name, airport.emailNotify, now, now, baseline).run();
    }
  } catch (error) {
    return json({ error: "favorite_airports_write_failed", message: String(error?.message || error).slice(0, 160) }, 503);
  }

  return json({ ok: true, count: airports.size });
}

async function defaultSendMail(env, mail) {
  const { sendSmtpMail } = await import("./smtp.js");
  return sendSmtpMail(env, mail);
}

/**
 * 机场页新评论落库后立刻通知收藏了这个机场的人（不等五分钟定时任务）。
 * 只发给收藏了该机场、绑定了邮箱、开着邮件开关、且不是评论作者的人。
 * 发送成功的人把 `notified_comments` 推进到当前总数，避免定时任务补发同一批。
 */
export async function notifyFavoriteAirportComment(env, info, options = {}) {
  const airportId = String(info?.airportId ?? "").trim();
  if (!env?.DB?.prepare || !airportId) return { ok: false, skipped: true, reason: "d1_not_configured" };
  const sendMail = options.sendMail ?? defaultSendMail;
  if (!options.sendMail && (!env.FOXMAIL_USER || !env.FOXMAIL_AUTH_CODE)) {
    return { ok: true, skipped: true, reason: "smtp_not_configured" };
  }

  const excludeUserId = String(info?.excludeUserId ?? "");
  const rows = await env.DB.prepare(
    `SELECT f.user_id, f.name, e.email
       FROM favorite_airports f
       JOIN user_emails e ON e.user_id = f.user_id
      WHERE f.airport_id = ? AND e.email <> '' AND f.user_id <> ? AND f.email_notify = 1`,
  ).bind(airportId, excludeUserId).all();
  const targets = rows?.results || [];
  if (!targets.length) return { ok: true, checked: 0, sent: 0, failed: 0 };

  const label = targets.find((row) => String(row.name || "").trim())?.name || `机场 #${airportId}`;
  const body = String(info?.body ?? "").trim();
  const author = String(info?.author ?? "").trim() || "有人";
  const subject = `UniCanta 收藏的机场有新评论：${label}`;
  const text = [
    "你收藏的机场有新评论：",
    "",
    label,
    `${author}：`,
    body || "（评论内容为空）",
    "",
    "打开 UniCanta，在「我的 → 收藏 → 机场」里查看完整评论。",
    "不想再收到提醒：在收藏页右上角的通知设置里关掉，或取消收藏。",
  ].join("\r\n");

  let sent = 0;
  let failed = 0;
  const delivered = [];
  for (const row of targets) {
    try {
      await sendMail(env, { to: String(row.email || "").trim(), subject, text });
      delivered.push(String(row.user_id || ""));
      sent++;
    } catch (error) {
      failed++;
      console.warn(JSON.stringify({
        task: "favorite_airport_comment_notify",
        ok: false,
        error: String(error?.message || error).slice(0, 200),
      }));
    }
  }

  if (delivered.length) {
    try {
      const totalRow = await env.DB.prepare(
        `SELECT COUNT(*) AS n FROM comments_visible WHERE kind = 'airport' AND target = ?`,
      ).bind(airportId).first();
      const total = Number(totalRow?.n) || 0;
      const nowIso = new Date(Number(info?.now) || Date.now()).toISOString();
      for (const userId of delivered) {
        await env.DB.prepare(
          `UPDATE favorite_airports SET notified_comments = ?, updated_at = ?
            WHERE user_id = ? AND airport_id = ?`,
        ).bind(total, nowIso, userId, airportId).run();
      }
    } catch {
      // 基线没推进只会让定时任务多补一封，不影响这次已发出去的邮件。
    }
  }

  return { ok: true, checked: targets.length, sent, failed };
}

/** 定时任务：收藏的机场有新评论时给绑定邮箱发汇总邮件（即时通知失败时的兜底）。 */
export async function notifyFavoriteAirportComments(env = {}, options = {}) {
  if (!env.DB?.prepare) return { ok: false, skipped: true, reason: "d1_not_configured" };
  const sendMail = options.sendMail ?? defaultSendMail;
  if (!options.sendMail && (!env.FOXMAIL_USER || !env.FOXMAIL_AUTH_CODE)) {
    return { ok: true, skipped: true, reason: "smtp_not_configured" };
  }

  const rows = await env.DB.prepare(
    `SELECT f.user_id, f.airport_id, f.name, f.notified_comments, e.email
       FROM favorite_airports f
       JOIN user_emails e ON e.user_id = f.user_id
      WHERE e.email <> '' AND f.email_notify = 1`,
  ).all();

  const byUser = new Map();
  for (const row of rows?.results || []) {
    const userId = String(row.user_id || "");
    if (!userId) continue;
    if (!byUser.has(userId)) byUser.set(userId, { email: String(row.email || "").trim(), items: [] });
    byUser.get(userId).items.push({
      airportId: String(row.airport_id || ""),
      name: String(row.name || ""),
      prev: Number(row.notified_comments) || 0,
    });
  }

  const allIds = [...new Set(
    [...byUser.values()].flatMap((entry) => entry.items.map((item) => item.airportId)),
  )];
  const counts = allIds.length ? await airportCommentCounts(env, allIds) : new Map();
  const maxDeltaByAirport = new Map();
  for (const entry of byUser.values()) {
    for (const item of entry.items) {
      const delta = (counts.get(item.airportId) ?? 0) - item.prev;
      if (delta > (maxDeltaByAirport.get(item.airportId) ?? 0)) maxDeltaByAirport.set(item.airportId, delta);
    }
  }
  const detailsByAirport = new Map();
  for (const [airportId, delta] of maxDeltaByAirport) {
    detailsByAirport.set(airportId, await recentCommentDetails(env, "airport", airportId, delta));
  }

  let checked = 0;
  let sent = 0;
  let failed = 0;
  for (const [userId, entry] of byUser) {
    checked++;
    const changes = [];
    for (const item of entry.items) {
      const now = counts.get(item.airportId) ?? 0;
      if (now > item.prev) {
        const added = now - item.prev;
        const allRecent = detailsByAirport.get(item.airportId) || [];
        const recent = allRecent.slice(-Math.min(added, allRecent.length));
        const comments = recent.filter((comment) => !comment.authorId || comment.authorId !== userId);
        const missingDetails = Math.max(0, added - recent.length);
        const shownCount = comments.length + missingDetails;
        changes.push({ ...item, now, added: shownCount, comments, selfOnly: recent.length >= added && comments.length === 0 });
      }
    }
    if (!changes.length) continue;

    const selfOnly = changes.filter((item) => item.selfOnly);
    for (const item of selfOnly) {
      await env.DB.prepare(
        `UPDATE favorite_airports SET notified_comments = ?, updated_at = ?
          WHERE user_id = ? AND airport_id = ?`,
      ).bind(item.now, new Date().toISOString(), userId, item.airportId).run();
    }
    const deliverable = changes.filter((item) => !item.selfOnly);
    if (!deliverable.length || !entry.email) continue;

    const label = deliverable[0]?.name || `机场 #${deliverable[0]?.airportId}`;
    const subject = deliverable.length === 1
      ? `UniCanta 收藏的机场有新评论：${label}`
      : `UniCanta 收藏的 ${deliverable.length} 个机场有新评论`;
    const lines = ["你收藏的机场有新的评论：", ""];
    for (const item of deliverable) {
      const name = item.name || `机场 #${item.airportId}`;
      lines.push(`【${name}】有新评论：`);
      lines.push(...formatCommentDetails(item.comments, item.added), "");
    }
    lines.push(
      "",
      "打开 UniCanta，在「我的 → 收藏 → 机场」里查看对应机场的最新评论。",
      "不想再收到提醒：在收藏页右上角的通知设置里关掉，或取消收藏。",
    );

    try {
      await sendMail(env, { to: entry.email, subject, text: lines.join("\r\n") });
      const nowIso = new Date().toISOString();
      for (const item of deliverable) {
        await env.DB.prepare(
          `UPDATE favorite_airports SET notified_comments = ?, updated_at = ?
            WHERE user_id = ? AND airport_id = ?`,
        ).bind(item.now, nowIso, userId, item.airportId).run();
      }
      sent++;
    } catch (error) {
      failed++;
      console.warn(JSON.stringify({
        task: "favorite_airport_notify",
        ok: false,
        error: String(error?.message || error).slice(0, 200),
      }));
    }
  }

  return { ok: true, checked, sent, failed };
}

/**
 * 定时任务：收藏的机场活动变了就给绑定邮箱发邮件。
 *
 * 活动来源是 Pages 上同步的 `catalog.json`。`notified_promo` 存上次看到的活动签名：
 * NULL 表示迁移后还没建基线，第一次只记不发（避免把存量里的旧活动一次性群发）；
 * 之后签名变化且新活动存在时发信，活动结束则静默更新基线。
 */
export async function notifyFavoriteAirportPromos(env = {}, options = {}) {
  if (!env.DB?.prepare) return { ok: false, skipped: true, reason: "d1_not_configured" };
  const sendMail = options.sendMail ?? defaultSendMail;
  if (!options.sendMail && (!env.FOXMAIL_USER || !env.FOXMAIL_AUTH_CODE)) {
    return { ok: true, skipped: true, reason: "smtp_not_configured" };
  }

  const rows = await env.DB.prepare(
    `SELECT f.user_id, f.airport_id, COALESCE(NULLIF(a.name, ''), f.name) AS name,
            f.notified_promo, e.email
       FROM favorite_airports f
       JOIN user_emails e ON e.user_id = f.user_id
       LEFT JOIN airport_entries_snapshot a ON a.id = f.airport_id
      WHERE e.email <> '' AND f.email_notify = 1`,
  ).all();
  const favorites = rows?.results || [];
  if (!favorites.length) return { ok: true, checked: 0, sent: 0, failed: 0 };

  const fetchCatalog = options.fetchCatalog ?? ((url) => fetch(url));
  let entries = null;
  try {
    const response = await fetchCatalog(String(env.AIRPORT_CATALOG_URL || AIRPORT_CATALOG_URL));
    if (response?.ok !== false) {
      const data = response?.json ? await response.json() : response;
      if (Array.isArray(data?.entries)) entries = data.entries;
    }
  } catch (error) {
    console.warn(JSON.stringify({
      task: "favorite_airport_promo_catalog",
      ok: false,
      error: String(error?.message || error).slice(0, 200),
    }));
  }
  if (!entries) return { ok: true, skipped: true, reason: "catalog_unavailable" };

  const catalogByKey = new Map();
  for (const entry of entries) {
    const key = normalizeAirportName(entry?.name || "");
    if (key) catalogByKey.set(key, entry);
  }

  const byUser = new Map();
  for (const row of favorites) {
    const userId = String(row.user_id || "");
    if (!userId) continue;
    if (!byUser.has(userId)) byUser.set(userId, { email: String(row.email || "").trim(), items: [] });
    byUser.get(userId).items.push({
      airportId: String(row.airport_id || ""),
      name: String(row.name || ""),
      prev: row.notified_promo == null ? null : String(row.notified_promo),
    });
  }

  let checked = 0;
  let sent = 0;
  let failed = 0;
  const updatePromo = async (userId, item, signature, nowIso) => {
    await env.DB.prepare(
      `UPDATE favorite_airports SET notified_promo = ?, updated_at = ?
        WHERE user_id = ? AND airport_id = ?`,
    ).bind(signature, nowIso, userId, item.airportId).run();
  };

  for (const [userId, entry] of byUser) {
    checked++;
    const mailItems = [];
    const silentUpdates = [];
    for (const item of entry.items) {
      const catalogEntry = catalogByKey.get(normalizeAirportName(item.name));
      if (!catalogEntry) continue;
      const promo = catalogEntry.promo ?? null;
      const signature = promoSignature(promo);
      if (item.prev == null) {
        silentUpdates.push({ ...item, signature });
        continue;
      }
      if (signature === item.prev) continue;
      if (promo) mailItems.push({ ...item, label: catalogEntry.name || item.name, promo });
      else silentUpdates.push({ ...item, signature });
    }

    const nowIso = new Date().toISOString();
    for (const item of silentUpdates) {
      await updatePromo(userId, item, item.signature, nowIso);
    }
    if (!mailItems.length) continue;

    const label = mailItems[0].label || `机场 #${mailItems[0].airportId}`;
    const subject = mailItems.length === 1
      ? `UniCanta 收藏的机场有新活动：${label}`
      : `UniCanta 收藏的 ${mailItems.length} 个机场有新活动`;
    const lines = ["你收藏的机场有新活动：", ""];
    for (const item of mailItems) {
      const name = item.label || `机场 #${item.airportId}`;
      const summary = promoSummary(item.promo);
      lines.push(summary ? `- ${name}：${summary}` : `- ${name}`);
      if (item.promo?.note) lines.push(`  ${item.promo.note}`);
    }
    lines.push(
      "",
      "打开 UniCanta，在「我的 → 收藏 → 机场」里查看。",
      "不想再收到提醒：在收藏页右上角的通知设置里关掉，或取消收藏。",
    );

    try {
      await sendMail(env, { to: entry.email, subject, text: lines.join("\r\n") });
      for (const item of mailItems) {
        await updatePromo(userId, item, promoSignature(item.promo), nowIso);
      }
      sent++;
    } catch (error) {
      failed++;
      console.warn(JSON.stringify({
        task: "favorite_airport_promo_notify",
        ok: false,
        error: String(error?.message || error).slice(0, 200),
      }));
    }
  }

  return { ok: true, checked, sent, failed };
}
