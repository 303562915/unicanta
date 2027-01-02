import { ensureIdentity } from "./user-email.js";
import { formatCommentDetails, recentCommentDetails } from "./comment-email.js";

const MAX_APPS = 200;
const COUNT_CHUNK = 50;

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

/** 把客户端交来的收藏列表归一成 package → { name, emailNotify }；空白包名、重复的去掉，最多 200 条。 */
function parseApps(payload) {
  const raw = Array.isArray(payload?.apps) ? payload.apps : [];
  const apps = new Map();
  for (const item of raw) {
    const pkg = String(item?.package ?? "").trim().slice(0, 200);
    if (pkg.length < 3) continue;
    const name = String(item?.name ?? "").trim().slice(0, 120);
    const emailNotify = item?.emailNotify === false ? 0 : 1;
    if (!apps.has(pkg)) apps.set(pkg, { name, emailNotify });
    if (apps.size >= MAX_APPS) break;
  }
  return apps;
}

/** 每个包当前的应用评论总数（comments_visible 里 kind='app' 的行数）。 */
export async function appCommentCounts(env, packages) {
  const counts = new Map();
  const unique = [...new Set(packages.map((pkg) => String(pkg ?? "").trim()).filter(Boolean))];
  for (let i = 0; i < unique.length; i += COUNT_CHUNK) {
    const chunk = unique.slice(i, i + COUNT_CHUNK);
    const placeholders = chunk.map(() => "?").join(",");
    const rows = await env.DB.prepare(
      `SELECT target, COUNT(*) AS n
         FROM comments_visible
        WHERE kind = 'app' AND target IN (${placeholders})
        GROUP BY target`,
    ).bind(...chunk).all();
    for (const row of rows?.results || []) {
      counts.set(String(row.target), Number(row.n) || 0);
    }
  }
  return counts;
}

/**
 * GET/POST /api/v1/favorite-apps —— 这个账号收藏的应用（只存包名与显示名，供服务端发邮件）。
 *
 * GET  : `{ apps: [{ package, name }] }`
 * POST : `{ apps: [{ package, name }] }` 整份替换。
 *        新收藏的条目把 `notified_comments` 设成当前评论总数（建基线，不因旧评论发邮件）；
 *        已有条目保留原来的基线，评论变多后由定时任务发信。
 */
export async function favoriteApps(request, env = {}) {
  if (request.method !== "GET" && request.method !== "POST") {
    return json({ error: "method_not_allowed" }, 405);
  }
  if (!env.DB?.prepare) return json({ error: "not_ready" }, 503);

  // 公开收藏数：应用详情页的星标旁边要显示「多少人收藏了它」。
  // 只读一个 COUNT，不返回任何用户信息；不要求登录。
  const url = new URL(request.url);
  if (request.method === "GET" && url.searchParams.get("count") === "1") {
    const pkg = (url.searchParams.get("package") ?? "").trim().slice(0, 200);
    if (pkg.length < 3) return json({ error: "invalid_package" }, 400);
    try {
      const row = await env.DB.prepare(
        "SELECT COUNT(*) AS n FROM favorite_apps WHERE package = ?",
      ).bind(pkg).first();
      return json({ package: pkg, count: Number(row?.n) || 0 });
    } catch (error) {
      return json({ error: "favorite_count_read_failed", message: String(error?.message || error).slice(0, 160) }, 503);
    }
  }

  if (!env.IDENTITY_HMAC_SECRET) return json({ error: "identity_unavailable" }, 503);

  const identity = await ensureIdentity(request, env);
  if (!identity?.userId) return json({ error: "unauthorized" }, 401);
  const userId = String(identity.userId);

  if (request.method === "GET") {
    try {
      const rows = await env.DB.prepare(
        "SELECT package, name, email_notify FROM favorite_apps WHERE user_id = ? ORDER BY created_at DESC, package ASC",
      ).bind(userId).all();
      return json({
        apps: (rows?.results || []).map((row) => ({
          package: String(row.package || ""),
          name: String(row.name || ""),
          emailNotify: Number(row.email_notify ?? 1) !== 0,
        })),
      });
    } catch (error) {
      return json({ error: "favorite_apps_read_failed", message: String(error?.message || error).slice(0, 160) }, 503);
    }
  }

  let payload;
  try {
    payload = await request.json();
  } catch {
    return json({ error: "invalid_json" }, 400);
  }
  const apps = parseApps(payload);
  const now = new Date().toISOString();

  try {
    const existingRows = await env.DB.prepare(
      "SELECT package FROM favorite_apps WHERE user_id = ?",
    ).bind(userId).all();
    const existing = new Set((existingRows?.results || []).map((row) => String(row.package || "")));

    const added = [...apps.keys()].filter((pkg) => !existing.has(pkg));
    const counts = added.length ? await appCommentCounts(env, added) : new Map();

    const removed = [...existing].filter((pkg) => !apps.has(pkg));
    for (const pkg of removed) {
      await env.DB.prepare("DELETE FROM favorite_apps WHERE user_id = ? AND package = ?")
        .bind(userId, pkg).run();
    }
    for (const [pkg, app] of apps) {
      const baseline = counts.get(pkg) ?? 0;
      await env.DB.prepare(
        `INSERT INTO favorite_apps (user_id, package, name, email_notify, created_at, updated_at, notified_comments)
         VALUES (?,?,?,?,?,?,?)
         ON CONFLICT(user_id, package) DO UPDATE SET name=excluded.name, email_notify=excluded.email_notify,
           updated_at=excluded.updated_at`,
      ).bind(userId, pkg, app.name, app.emailNotify, now, now, baseline).run();
    }
  } catch (error) {
    return json({ error: "favorite_apps_write_failed", message: String(error?.message || error).slice(0, 160) }, 503);
  }

  return json({ ok: true, count: apps.size });
}

async function defaultSendMail(env, mail) {
  const { sendSmtpMail } = await import("./smtp.js");
  return sendSmtpMail(env, mail);
}

/**
 * 新评论落库后立刻通知收藏了这个应用的人（不等 5 分钟一拍的定时任务）。
 *
 * 只发给收藏了该应用、绑定了邮箱、且不是这条评论作者的人。发送成功的那些人把
 * `notified_comments` 推进到当前评论总数，避免下一轮定时任务把同一条再发一遍；
 * 发失败的不动基线，定时任务会补发。
 * [options.sendMail] 只给测试注入用，生产走 smtp.js。
 */
export async function notifyFavoriteAppComment(env, info, options = {}) {
  const packageName = String(info?.packageName ?? "").trim();
  if (!env?.DB?.prepare || !packageName) return { ok: false, skipped: true, reason: "d1_not_configured" };
  const sendMail = options.sendMail ?? defaultSendMail;
  if (!options.sendMail && (!env.FOXMAIL_USER || !env.FOXMAIL_AUTH_CODE)) {
    return { ok: true, skipped: true, reason: "smtp_not_configured" };
  }

  const excludeUserId = String(info?.excludeUserId ?? "");
  const rows = await env.DB.prepare(
    `SELECT f.user_id, f.name, e.email
       FROM favorite_apps f
       JOIN user_emails e ON e.user_id = f.user_id
      WHERE f.package = ? AND e.email <> '' AND f.user_id <> ? AND f.email_notify = 1`,
  ).bind(packageName, excludeUserId).all();
  const targets = rows?.results || [];
  if (!targets.length) return { ok: true, checked: 0, sent: 0, failed: 0 };

  const label = targets.find((row) => String(row.name || "").trim())?.name || packageName;
  const body = String(info?.body ?? "").trim();
  const author = String(info?.author ?? "").trim() || "有人";
  const subject = `UniCanta 收藏应用有新评论：${label}`;
  const text = [
    "你收藏的应用有新评论：",
    "",
    `${label}（${packageName}）`,
    `${author}：`,
    body || "（评论内容为空）",
    "",
    "打开 UniCanta，在「我的 → 收藏 → 应用」里查看完整评论。",
    "不想再收到提醒：在该应用详情页取消收藏即可。",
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
        task: "favorite_app_comment_notify",
        ok: false,
        error: String(error?.message || error).slice(0, 200),
      }));
    }
  }

  // 发送成功的人把基线推进到当前总数，防止定时任务补发同一批评论。
  if (delivered.length) {
    try {
      const totalRow = await env.DB.prepare(
        `SELECT COUNT(*) AS n FROM comments_visible WHERE kind = 'app' AND target = ?`,
      ).bind(packageName).first();
      const total = Number(totalRow?.n) || 0;
      const nowIso = new Date(Number(info?.now) || Date.now()).toISOString();
      for (const userId of delivered) {
        await env.DB.prepare(
          `UPDATE favorite_apps SET notified_comments = ?, updated_at = ?
            WHERE user_id = ? AND package = ?`,
        ).bind(total, nowIso, userId, packageName).run();
      }
    } catch {
      // 基线没推进只会让定时任务多补一封，不影响这次已发出去的邮件。
    }
  }

  return { ok: true, checked: targets.length, sent, failed };
}

function buildSubject(changes) {
  const first = changes[0]?.name || changes[0]?.package || "收藏的应用";
  return changes.length === 1
    ? `UniCanta 收藏应用有新评论：${first}`
    : `UniCanta 收藏的 ${changes.length} 个应用有新评论`;
}

function buildBody(changes) {
  const lines = ["你收藏的应用有新的评论：", ""];
  for (const item of changes) {
    const label = item.name ? `${item.name}（${item.package}）` : item.package;
    lines.push(`【${label}】有新评论：`);
    lines.push(...formatCommentDetails(item.comments, item.added), "");
  }
  lines.push(
    "打开 UniCanta，在「我的 → 收藏 → 应用」里查看完整评论。",
    "不想再收到提醒：在该应用详情页取消收藏即可。",
  );
  return lines.join("\r\n");
}

/**
 * 定时任务：收藏的应用有新评论就给绑定邮箱发一封汇总邮件。
 *
 * 每个用户每轮最多一封；`notified_comments` 只在发送成功后写回，失败下轮重试。
 * 新收藏的基线在 `/api/v1/favorite-apps` 同步时已记成当前评论数，所以不会为旧评论发信。
 */
export async function notifyFavoriteAppComments(env = {}, options = {}) {
  if (!env.DB?.prepare) return { ok: false, skipped: true, reason: "d1_not_configured" };
  const sendMail = options.sendMail ?? defaultSendMail;
  if (!options.sendMail && (!env.FOXMAIL_USER || !env.FOXMAIL_AUTH_CODE)) {
    return { ok: true, skipped: true, reason: "smtp_not_configured" };
  }

  const rows = await env.DB.prepare(
    `SELECT f.user_id, f.package, f.name, f.notified_comments, e.email
       FROM favorite_apps f
       JOIN user_emails e ON e.user_id = f.user_id
      WHERE e.email <> '' AND f.email_notify = 1`,
  ).all();

  const byUser = new Map();
  for (const row of rows?.results || []) {
    const userId = String(row.user_id || "");
    if (!userId) continue;
    if (!byUser.has(userId)) byUser.set(userId, { email: String(row.email || "").trim(), items: [] });
    byUser.get(userId).items.push({
      package: String(row.package || ""),
      name: String(row.name || ""),
      prev: Number(row.notified_comments) || 0,
    });
  }

  const allPackages = [...new Set(
    [...byUser.values()].flatMap((entry) => entry.items.map((item) => item.package)),
  )];
  const counts = allPackages.length ? await appCommentCounts(env, allPackages) : new Map();
  const maxDeltaByPackage = new Map();
  for (const entry of byUser.values()) {
    for (const item of entry.items) {
      const delta = (counts.get(item.package) ?? 0) - item.prev;
      if (delta > (maxDeltaByPackage.get(item.package) ?? 0)) maxDeltaByPackage.set(item.package, delta);
    }
  }
  const detailsByPackage = new Map();
  for (const [packageName, delta] of maxDeltaByPackage) {
    detailsByPackage.set(packageName, await recentCommentDetails(env, "app", packageName, delta));
  }

  let checked = 0;
  let sent = 0;
  let failed = 0;
  for (const [userId, entry] of byUser) {
    checked++;
    const changes = [];
    for (const item of entry.items) {
      const now = counts.get(item.package) ?? 0;
      if (now > item.prev) {
        const added = now - item.prev;
        const allRecent = detailsByPackage.get(item.package) || [];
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
        `UPDATE favorite_apps SET notified_comments = ?, updated_at = ?
          WHERE user_id = ? AND package = ?`,
      ).bind(item.now, new Date().toISOString(), userId, item.package).run();
    }
    const deliverable = changes.filter((item) => !item.selfOnly);
    if (!deliverable.length || !entry.email) continue;

    try {
      await sendMail(env, {
        to: entry.email,
        subject: buildSubject(deliverable),
        text: buildBody(deliverable),
      });
      const now = new Date().toISOString();
      for (const item of deliverable) {
        await env.DB.prepare(
          `UPDATE favorite_apps SET notified_comments = ?, updated_at = ?
            WHERE user_id = ? AND package = ?`,
        ).bind(item.now, now, userId, item.package).run();
      }
      sent++;
    } catch (error) {
      failed++;
      console.warn(JSON.stringify({
        task: "favorite_app_notify",
        ok: false,
        error: String(error?.message || error).slice(0, 200),
      }));
    }
  }

  return { ok: true, checked, sent, failed };
}
