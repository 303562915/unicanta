import { identityBindPublic, resolveIdentity } from "./identity.js";

const EMAIL_RE = /^[^\s@]+@[^\s@]+\.[^\s@]+$/;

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

function parseList(value) {
  try {
    const parsed = JSON.parse(String(value || "[]"));
    return Array.isArray(parsed) ? parsed : [];
  } catch {
    return [];
  }
}

function parseMap(value) {
  try {
    const parsed = JSON.parse(String(value || "{}"));
    return parsed && typeof parsed === "object" && !Array.isArray(parsed) ? parsed : {};
  } catch {
    return {};
  }
}

async function ensureIdentity(request, env) {
  try {
    const identity = await resolveIdentity(request, env);
    if (identity?.userId) return identity;
  } catch {
    // A token that has not been bound yet is registered below.
  }
  const token = request.headers.get("Authorization")?.replace(/^Bearer\s+/i, "").trim()
    || request.headers.get("X-Canta-Token")?.trim()
    || "";
  if (token.length < 8) return null;
  try {
    const bindRequest = new Request(request.url, {
      method: "POST",
      headers: { "Content-Type": "application/json", Authorization: `Bearer ${token}` },
      body: JSON.stringify({ token }),
    });
    const response = await identityBindPublic(bindRequest, env);
    if (!response.ok) return null;
    const body = await response.json();
    const userId = String(body?.userId || "").trim();
    return userId ? { userId, displayName: String(body?.displayName || "") } : null;
  } catch {
    return null;
  }
}

async function subscriptionRow(env, userId) {
  try {
    return await env.DB.prepare(
      `SELECT s.email, s.codenames, s.enabled, s.notified,
              coalesce(t.weekly_progress, 1) AS weekly_progress,
              coalesce(t.rom_announcements, 1) AS rom_announcements,
              coalesce(t.hyperos_guides, 1) AS hyperos_guides
         FROM hyperos_subscriptions s
         LEFT JOIN hyperos_subscription_topics t ON t.user_id = s.user_id
        WHERE s.user_id = ?`,
    ).bind(userId).first();
  } catch {
    // Older edge deployments may have the base subscription table before the topic table.
    // Keep machine subscriptions writable while the next migration catches up.
    return env.DB.prepare(
      "SELECT email, codenames, enabled, notified FROM hyperos_subscriptions WHERE user_id = ?",
    ).bind(userId).first();
  }
}

async function latestByCodename(env, codenames) {
  const result = new Map();
  if (!codenames.length) return result;
  const placeholders = codenames.map(() => "?").join(",");
  const rows = await env.DB.prepare(
    `SELECT d.codename AS codename, r.id AS id, r.release_date AS releaseDate,
            r.update_version AS updateVersion, r.title AS title, r.release_type AS releaseType,
            r.description AS description
       FROM hyperos_release_devices d
       JOIN hyperos_releases r ON r.id = d.release_id
      WHERE d.codename IN (${placeholders}) AND r.update_version <> ''
      ORDER BY r.release_date DESC, r.id DESC`,
  ).bind(...codenames).all();
  for (const row of rows?.results || []) {
    if (!result.has(row.codename)) result.set(row.codename, row);
  }
  return result;
}

/**
 * GET/POST /api/v1/hyperos-subscription — 按身份读写「邮箱 + 关注机型」。
 * 关注时若该机型还没有通知基线，就把基线设成当前最新版本，避免刚关注就收到旧版本邮件。
 */
export async function hyperosSubscription(request, env = {}) {
  if (request.method !== "GET" && request.method !== "POST") {
    return json({ error: "method_not_allowed" }, 405);
  }
  if (!env.DB?.prepare) return json({ error: "not_ready" }, 503);
  if (!env.IDENTITY_HMAC_SECRET) return json({ error: "identity_unavailable" }, 503);

  const identity = await ensureIdentity(request, env);
  if (!identity?.userId) return json({ error: "unauthorized" }, 401);

  const existing = await subscriptionRow(env, identity.userId);

  if (request.method === "GET") {
    return json({
      subscription: {
        email: existing?.email || "",
        codenames: parseList(existing?.codenames),
        enabled: Boolean(existing?.enabled),
        weeklyProgress: Boolean(existing?.weekly_progress),
        romAnnouncements: Boolean(existing?.rom_announcements),
        hyperosGuides: Boolean(existing?.hyperos_guides),
      },
    });
  }

  let payload;
  try {
    payload = await request.json();
  } catch {
    return json({ error: "invalid_json" }, 400);
  }

  const email = String(payload?.email ?? "").trim().toLowerCase();
  if (!email || email.length > 254 || !EMAIL_RE.test(email)) {
    return json({ error: "invalid_email" }, 400);
  }
  if (payload?.test === true) {
    try {
      const { sendSmtpMail } = await import("./smtp.js");
      await sendSmtpMail(env, {
        to: email,
        subject: "澎湃OS更新提醒 · 测试邮件",
        text: "这是一封来自 UniCanta 的测试邮件。\r\n\r\n你的邮箱可以正常接收澎湃OS更新提醒；关注的机型有新版本时才会再发邮件。",
      });
      return json({ ok: true, test: true });
    } catch (error) {
      return json({
        ok: false,
        error: "test_email_failed",
        message: String(error?.message || error).slice(0, 160),
      }, 502);
    }
  }
  const rawCodenames = Array.isArray(payload?.codenames) ? payload.codenames : [];
  const codenames = [...new Set(rawCodenames.map((item) => String(item ?? "").trim().slice(0, 100)).filter(Boolean))].slice(0, 200);
  const enabled = payload?.enabled === false ? 0 : 1;
  const weeklyProgress = payload?.weeklyProgress === false ? 0 : 1;
  const romAnnouncements = payload?.romAnnouncements === false ? 0 : 1;
  const hyperosGuides = payload?.hyperosGuides === false ? 0 : 1;

  const previousNotified = parseMap(existing?.notified);
  const notified = {};
  for (const codename of codenames) {
    if (Object.prototype.hasOwnProperty.call(previousNotified, codename)) {
      notified[codename] = previousNotified[codename];
    }
  }
  const missing = codenames.filter((codename) => !Object.prototype.hasOwnProperty.call(notified, codename));
  if (missing.length) {
    const latest = await latestByCodename(env, missing);
    for (const codename of missing) notified[codename] = latest.get(codename)?.id || "";
  }

  const now = new Date().toISOString();
  await env.DB.prepare(
    `INSERT INTO hyperos_subscriptions (user_id, email, codenames, enabled, notified, updated_at)
     VALUES (?,?,?,?,?,?)
     ON CONFLICT(user_id) DO UPDATE SET email=excluded.email, codenames=excluded.codenames,
       enabled=excluded.enabled, notified=excluded.notified, updated_at=excluded.updated_at`,
  ).bind(identity.userId, email, JSON.stringify(codenames), enabled, JSON.stringify(notified), now).run();
  try {
    await env.DB.prepare(
      `INSERT INTO hyperos_subscription_topics (user_id, weekly_progress, rom_announcements, hyperos_guides, updated_at)
     VALUES (?,?,?,?,?)
     ON CONFLICT(user_id) DO UPDATE SET weekly_progress=excluded.weekly_progress,
       rom_announcements=excluded.rom_announcements, hyperos_guides=excluded.hyperos_guides,
       updated_at=excluded.updated_at`,
    ).bind(identity.userId, weeklyProgress, romAnnouncements, hyperosGuides, now).run();
  } catch {
    // Topic preferences are additive; a lagging deployment must not reject machine follows.
  }

  return json({ subscription: {
    email, codenames, enabled: Boolean(enabled),
    weeklyProgress: Boolean(weeklyProgress), romAnnouncements: Boolean(romAnnouncements), hyperosGuides: Boolean(hyperosGuides),
  } });
}

function buildSubject(changes) {
  const names = changes.map((item) => item.codename).slice(0, 3).join("、");
  return `澎湃OS更新提醒：${names}${changes.length > 3 ? ` 等 ${changes.length} 台` : ""}`;
}

function buildBody(changes) {
  const lines = ["你关注的机型有新的澎湃OS版本：", ""];
  for (const item of changes) {
    const release = item.release;
    lines.push(`- ${item.codename}：${release.updateVersion || "未知版本"}（${release.releaseDate || "日期未知"}）`);
    if (release.title) lines.push(`  ${release.title}`);
    if (release.description) lines.push(`  ${String(release.description).slice(0, 400)}`);
  }
  lines.push("", "监控数据：https://unicanta-edge.pages.dev/api/v1/hyperos-catalog?type=releases");
  return lines.join("\r\n");
}

async function defaultSendMail(env, mail) {
  const { sendSmtpMail } = await import("./smtp.js");
  return sendSmtpMail(env, mail);
}

/**
 * 每个订阅者：只对「关注的机型有了新版本」发一封汇总邮件；
 * 发送成功后才把已通知版本写回，失败下次巡检会重试。
 */
export async function notifyHyperosSubscribers(env = {}, options = {}) {
  if (!env.DB?.prepare) return { ok: false, skipped: true, reason: "d1_not_configured" };
  const sendMail = options.sendMail ?? defaultSendMail;
  if (!options.sendMail && (!env.FOXMAIL_USER || !env.FOXMAIL_AUTH_CODE)) {
    return { ok: true, skipped: true, reason: "smtp_not_configured" };
  }
  const rows = await env.DB.prepare(
    `SELECT s.user_id, s.email, s.codenames, s.notified,
            coalesce(t.rom_announcements, 1) AS rom_announcements
       FROM hyperos_subscriptions s
       LEFT JOIN hyperos_subscription_topics t ON t.user_id = s.user_id
      WHERE s.enabled = 1 AND s.email <> ''`,
  ).all();

  let sent = 0;
  let failed = 0;
  let checked = 0;
  for (const row of rows?.results || []) {
    checked++;
    const codenames = parseList(row.codenames);
    if (!codenames.length || Number(row.rom_announcements ?? 1) !== 1) continue;
    const notified = parseMap(row.notified);
    const latest = await latestByCodename(env, codenames);
    const changes = [];
    let baselineChanged = false;
    for (const codename of codenames) {
      const release = latest.get(codename);
      if (!release?.id) continue;
      const previous = notified[codename];
      if (!previous) {
        notified[codename] = release.id;
        baselineChanged = true;
        continue;
      }
      if (previous !== release.id) {
        changes.push({ codename, release });
        notified[codename] = release.id;
      }
    }
    const now = new Date().toISOString();
    if (!changes.length) {
      if (baselineChanged) {
        await env.DB.prepare(
          "UPDATE hyperos_subscriptions SET notified = ?, updated_at = ? WHERE user_id = ?",
        ).bind(JSON.stringify(notified), now, row.user_id).run();
      }
      continue;
    }
    try {
      await sendMail(env, {
        to: row.email,
        subject: buildSubject(changes),
        text: buildBody(changes),
      });
      await env.DB.prepare(
        "UPDATE hyperos_subscriptions SET notified = ?, updated_at = ? WHERE user_id = ?",
      ).bind(JSON.stringify(notified), now, row.user_id).run();
      sent++;
    } catch (error) {
      failed++;
      console.warn(JSON.stringify({
        task: "hyperos_notify",
        ok: false,
        error: String(error?.message || error).slice(0, 200),
      }));
    }
  }
  return { ok: true, checked, sent, failed };
}
