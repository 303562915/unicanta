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

/** 认请求里的身份；还没绑定的 token 顺手注册一个（与 hyperos-notify 同一套口径）。 */
export async function ensureIdentity(request, env, options = {}) {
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
  const deviceKey = typeof options.deviceKey === "string" ? options.deviceKey.trim().slice(0, 128) : "";
  try {
    const bindRequest = new Request(request.url, {
      method: "POST",
      headers: { "Content-Type": "application/json", Authorization: `Bearer ${token}` },
      body: JSON.stringify(deviceKey ? { token, deviceKey } : { token }),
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

/** 这个账号当前绑定的邮箱；没绑或读不到返回空串。 */
export async function emailOf(env, userId) {
  try {
    const row = await env.DB.prepare("SELECT email FROM user_emails WHERE user_id = ?")
      .bind(userId).first();
    return String(row?.email || "").trim().toLowerCase();
  } catch {
    return "";
  }
}

/** 老版本只在澎湃订阅表里存的邮箱；个人资料页补显示时用。 */
async function legacyEmailOf(env, userId) {
  try {
    const row = await env.DB.prepare(
      "SELECT s.email FROM hyperos_subscriptions s WHERE s.user_id = ?",
    ).bind(userId).first();
    return String(row?.email || "").trim().toLowerCase();
  } catch {
    return "";
  }
}

/**
 * GET/POST /api/v1/profile-email —— 个人资料的通知邮箱；登录凭据必须走 email-account 验证。
 *
 * GET  : `{ email, loginEnabled, loginEmail }`
 * POST : 只允许 `{ email, test: true }` 往这个邮箱发测试邮件；普通保存已停用。
 * 邮箱是「澎湃更新」与「收藏应用新评论」两类提醒共用的收件地址，按身份 token 归属。
 */
export async function profileEmail(request, env = {}) {
  if (request.method !== "GET" && request.method !== "POST") {
    return json({ error: "method_not_allowed" }, 405);
  }
  if (!env.DB?.prepare) return json({ error: "not_ready" }, 503);
  if (!env.IDENTITY_HMAC_SECRET) return json({ error: "identity_unavailable" }, 503);

  const identity = await ensureIdentity(request, env);
  if (!identity?.userId) return json({ error: "unauthorized" }, 401);

  if (request.method === "GET") {
    let loginAccount = null;
    try {
      loginAccount = await env.DB.prepare(
        "SELECT email FROM user_email_accounts WHERE user_id = ?",
      ).bind(identity.userId).first();
    } catch {
      // Before migration 0131, the legacy notification address is still readable.
    }
    let email = String(loginAccount?.email || "").trim().toLowerCase();
    if (!email) email = await emailOf(env, identity.userId);
    if (!email) {
      const legacy = await legacyEmailOf(env, identity.userId);
      if (legacy) {
        email = legacy;
        // 老客户端只在澎湃订阅行里写过邮箱；补回统一邮箱表后，个人资料与收藏邮件
        // 都走同一条数据。INSERT OR IGNORE 不覆盖已经绑定的新邮箱。
        try {
          await env.DB.prepare(
            `INSERT OR IGNORE INTO user_emails (user_id, email, updated_at)
             VALUES (?,?,?)`,
          ).bind(identity.userId, legacy, new Date().toISOString()).run();
        } catch {
          // 补写失败时这次 GET 仍把老邮箱显示出来，下次再补。
        }
      }
    }
    let recoveryConfigured = false;
    try {
      const recovery = await env.DB.prepare(
        "SELECT 1 AS configured FROM identity_recovery_code WHERE user_id = ? LIMIT 1",
      ).bind(String(identity.userId)).first();
      recoveryConfigured = Boolean(recovery?.configured);
    } catch {
      // Older D1 instances may not have the recovery table yet.
    }
    const response = {
      email,
      loginEnabled: Boolean(loginAccount?.email),
      loginEmail: String(loginAccount?.email || "").trim().toLowerCase(),
    };
    if (recoveryConfigured) response.recoveryConfigured = true;
    return json(response);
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
        subject: "UniCanta 邮箱绑定 · 测试邮件",
        text: "这是一封来自 UniCanta 的测试邮件。\r\n\r\n你的邮箱可以正常接收澎湃OS更新与收藏应用新评论提醒。",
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

  return json({ error: "verification_required" }, 409);
}
