import { adoptDeviceKey, adoptToken, bannedFingerprint, hmacFingerprint, identityConfigured, syncDeviceSession } from "./identity.js";
import { ensureIdentity } from "./user-email.js";

const EMAIL_RE = /^[^\s@]+@[^\s@]+\.[^\s@]+$/;
const CODE_TTL_SECONDS = 10 * 60;
const PASSWORD_ITERATIONS = 100_000;
const PASSWORD_FALLBACK_ITERATIONS = 50_000;
const PASSWORD_MIN_LENGTH = 8;
const MAX_ATTEMPTS = 5;

function json(body, status = 200, extraHeaders = {}) {
  return new Response(JSON.stringify(body), {
    status,
    headers: {
      "Cache-Control": "no-store",
      "Content-Type": "application/json; charset=utf-8",
      "X-Content-Type-Options": "nosniff",
      ...extraHeaders,
    },
  });
}

function normalizedEmail(value) {
  const email = String(value ?? "").trim().toLowerCase();
  return email.length <= 254 && EMAIL_RE.test(email) ? email : "";
}

function randomCode() {
  const value = new Uint32Array(1);
  crypto.getRandomValues(value);
  return String(value[0] % 1_000_000).padStart(6, "0");
}

function randomSalt() {
  const bytes = crypto.getRandomValues(new Uint8Array(16));
  return Array.from(bytes, (byte) => byte.toString(16).padStart(2, "0")).join("");
}

function passwordSalt(iterations, salt = randomSalt()) {
  return `pbkdf2-sha256:${iterations}:${salt}`;
}

function parsePasswordSalt(value) {
  const salt = String(value || "");
  const encoded = /^pbkdf2-sha256:(\d+):([0-9a-f]{32})$/i.exec(salt);
  if (encoded) {
    const iterations = Number(encoded[1]);
    if (iterations >= 10_000 && iterations <= 1_000_000) {
      return { iterations, saltHex: encoded[2] };
    }
  }
  if (/^[0-9a-f]{32}$/i.test(salt)) {
    return { iterations: PASSWORD_ITERATIONS, saltHex: salt };
  }
  throw new Error("invalid password salt");
}

function hexBytes(value) {
  const bytes = new Uint8Array(value.length / 2);
  for (let index = 0; index < bytes.length; index += 1) {
    bytes[index] = Number.parseInt(value.slice(index * 2, index * 2 + 2), 16);
  }
  return bytes;
}

function toHex(bytes) {
  return Array.from(bytes, (byte) => byte.toString(16).padStart(2, "0")).join("");
}

function constantTimeHexEqual(left, right) {
  if (typeof left !== "string" || typeof right !== "string" || left.length !== right.length) return false;
  const leftBytes = hexBytes(left);
  const rightBytes = hexBytes(right);
  let difference = 0;
  for (let index = 0; index < leftBytes.length; index += 1) difference |= leftBytes[index] ^ rightBytes[index];
  return difference === 0;
}

async function keyedFingerprint(env, namespace, value) {
  const encoder = new TextEncoder();
  const key = await crypto.subtle.importKey(
    "raw",
    encoder.encode(env.IDENTITY_HMAC_SECRET),
    { name: "HMAC", hash: "SHA-256" },
    false,
    ["sign"],
  );
  return toHex(new Uint8Array(await crypto.subtle.sign("HMAC", key, encoder.encode(`${namespace}\u0000${value}`))));
}

async function passwordDigest(password, salt) {
  const encoder = new TextEncoder();
  const parsedSalt = parsePasswordSalt(salt);
  const key = await crypto.subtle.importKey("raw", encoder.encode(password), "PBKDF2", false, ["deriveBits"]);
  const bits = await crypto.subtle.deriveBits(
    { name: "PBKDF2", hash: "SHA-256", salt: hexBytes(parsedSalt.saltHex), iterations: parsedSalt.iterations },
    key,
    256,
  );
  return toHex(new Uint8Array(bits));
}

async function createPasswordCredential(password) {
  const rawSalt = randomSalt();
  for (const iterations of [PASSWORD_ITERATIONS, PASSWORD_FALLBACK_ITERATIONS]) {
    const salt = passwordSalt(iterations, rawSalt);
    try {
      return { salt, hash: await passwordDigest(password, salt) };
    } catch {
    }
  }
  return null;
}

async function takeRateLimit(env, bucket, key, limit, windowSeconds) {
  const now = Math.floor(Date.now() / 1000);
  const windowStart = Math.floor(now / windowSeconds) * windowSeconds;
  const row = await env.DB.prepare(
    `INSERT INTO write_throttle (bucket, key, window_start, count)
     VALUES (?, ?, ?, 1)
     ON CONFLICT(bucket, key) DO UPDATE SET
       count = CASE WHEN write_throttle.window_start = excluded.window_start
                    THEN write_throttle.count + 1 ELSE 1 END,
       window_start = excluded.window_start
     RETURNING count`,
  ).bind(bucket, key, windowStart).first();
  return Number(row?.count || 0) > limit;
}

async function rateLimit(env, request, action, email, emailLimit) {
  const address = request.headers.get("CF-Connecting-IP")?.trim() || "unknown";
  const ipKey = await keyedFingerprint(env, "email-auth-rate", `ip:${address}`);
  const emailKey = await keyedFingerprint(env, "email-auth-rate", `email:${email}`);
  const ipLimited = await takeRateLimit(env, `email_${action}_ip`, ipKey, action === "send" ? 10 : 30, 3600);
  const emailLimited = emailLimit > 0
    ? await takeRateLimit(env, `email_${action}_address`, emailKey, emailLimit, 3600)
    : false;
  return ipLimited || emailLimited;
}

async function challengeFingerprint(env, purpose, email, code) {
  return keyedFingerprint(env, "email-auth-code", `${purpose}\u0000${email}\u0000${code}`);
}

async function accountsForEmail(env, email) {
  try {
    const result = await env.DB.prepare(
      `SELECT a.user_id, COALESCE(p.display_name, '') AS display_name
         FROM user_email_accounts a
         LEFT JOIN identity_principal p ON p.user_id = a.user_id
        WHERE a.email = ? COLLATE NOCASE
        ORDER BY a.created_at, a.user_id`,
    ).bind(email).all();
    return (result?.results ?? []).map((row) => ({
      userId: String(row.user_id ?? ""),
      displayName: String(row.display_name ?? ""),
    })).filter((row) => row.userId !== "");
  } catch {
    return [];
  }
}

function accountSelectionError(accounts) {
  return { error: "account_selection_required", accounts };
}

async function requestCode(request, env, body) {
  const email = normalizedEmail(body.email);
  const purpose = body.purpose === "recovery" ? "recovery"
    : body.purpose === "bind" ? "bind"
      : body.purpose === "login" ? "login" : "";
  if (!email || !purpose) return json({ error: "invalid_request" }, 400);

  let userId = "";
  if (purpose === "bind") {
    const identity = await ensureIdentity(request, env);
    if (!identity?.userId) return json({ error: "unauthorized" }, 401);
    userId = String(identity.userId);
  } else {
    const account = await env.DB.prepare(
      "SELECT user_id FROM user_email_accounts WHERE email = ? COLLATE NOCASE LIMIT 1",
    ).bind(email).first();
    if (!account) return json({ ok: true });
  }

  if (await rateLimit(env, request, "send", email, 3)) {
    return json({ error: "rate_limited" }, 429, { "Retry-After": "3600" });
  }

  const code = randomCode();
  const now = Math.floor(Date.now() / 1000);
  const codeFingerprint = await challengeFingerprint(env, purpose, email, code);
  await env.DB.prepare(
    `INSERT INTO user_email_challenges
       (email, purpose, user_id, code_fingerprint, created_at, expires_at, attempts, consumed_at)
     VALUES (?, ?, ?, ?, ?, ?, 0, NULL)
     ON CONFLICT(purpose, email, user_id) DO UPDATE SET
       code_fingerprint = excluded.code_fingerprint,
       created_at = excluded.created_at, expires_at = excluded.expires_at, attempts = 0, consumed_at = NULL`,
  ).bind(email, purpose, userId, codeFingerprint, now, now + CODE_TTL_SECONDS).run();

  const { sendSmtpMail } = await import("./smtp.js");
  try {
    await sendSmtpMail(env, {
      to: email,
      subject: purpose === "login" ? "UniCanta 登录验证码" : "UniCanta 邮箱验证码",
      text: `你的验证码是：${code}\r\n\r\n验证码 10 分钟内有效。若不是你本人操作，请忽略此邮件。`,
    });
  } catch {
    await env.DB.prepare(
      "DELETE FROM user_email_challenges WHERE email = ? COLLATE NOCASE AND purpose = ? AND user_id = ?",
    ).bind(email, purpose, userId).run();
    return json({ error: "email_delivery_failed" }, 502);
  }
  return json({ ok: true });
}

async function verifyChallenge(env, { email, purpose, userId = "", code }) {
  const challenge = await env.DB.prepare(
    `SELECT user_id, code_fingerprint, expires_at, attempts, consumed_at
       FROM user_email_challenges WHERE email = ? COLLATE NOCASE AND purpose = ? AND user_id = ?`,
  ).bind(email, purpose, userId).first();
  const now = Math.floor(Date.now() / 1000);
  if (!challenge || challenge.consumed_at != null || Number(challenge.expires_at) <= now) {
    return { error: "code_expired" };
  }
  if (Number(challenge.attempts) >= MAX_ATTEMPTS) return { error: "too_many_attempts" };
  const suppliedFingerprint = await challengeFingerprint(env, purpose, email, code);
  if (!constantTimeHexEqual(challenge.code_fingerprint, suppliedFingerprint)) {
    await env.DB.prepare(
      `UPDATE user_email_challenges SET attempts = attempts + 1
        WHERE email = ? COLLATE NOCASE AND purpose = ? AND user_id = ? AND code_fingerprint = ?
          AND consumed_at IS NULL AND expires_at > ? AND attempts < ?`,
    ).bind(email, purpose, userId, challenge.code_fingerprint, now, MAX_ATTEMPTS).run();
    return { error: "invalid_code" };
  }
  return { ok: true, userId: String(challenge.user_id || ""), codeFingerprint: suppliedFingerprint };
}

async function setPasswordAfterChallenge(env, { email, password, purpose, userId, codeFingerprint }) {
  if (password.length < PASSWORD_MIN_LENGTH || password.length > 128) return { error: "password_too_short" };
  const credential = await createPasswordCredential(password);
  if (!credential) return { error: "password_hash_failed" };
  const { salt, hash } = credential;
  const now = new Date().toISOString();
  const nowSeconds = Math.floor(Date.now() / 1000);
  const challengeUserId = purpose === "recovery" ? "" : String(userId);
  try {
    const challengeUpdate = purpose === "recovery"
      ? `UPDATE user_email_challenges SET consumed_at = ?
           WHERE email = ? COLLATE NOCASE AND purpose = ? AND user_id = ? AND code_fingerprint = ?
             AND consumed_at IS NULL AND expires_at > ? AND attempts < ?
             AND EXISTS (SELECT 1 FROM user_email_accounts WHERE email = ? COLLATE NOCASE AND user_id = ?)`
      : `UPDATE user_email_challenges SET consumed_at = ?
           WHERE email = ? COLLATE NOCASE AND purpose = ? AND user_id = ? AND code_fingerprint = ?
             AND consumed_at IS NULL AND expires_at > ? AND attempts < ?`;
    const challengeBindings = purpose === "recovery"
      ? [nowSeconds, email, purpose, challengeUserId, codeFingerprint, nowSeconds, MAX_ATTEMPTS, email, String(userId)]
      : [nowSeconds, email, purpose, challengeUserId, codeFingerprint, nowSeconds, MAX_ATTEMPTS];
    const accountWrite = purpose === "recovery"
      ? env.DB.prepare(
        `UPDATE user_email_accounts SET password_salt = ?, password_hash = ?, updated_at = ?
          WHERE email = ? COLLATE NOCASE AND user_id = ? AND changes() = 1`,
      ).bind(salt, hash, now, email, String(userId))
      : env.DB.prepare(
        `INSERT INTO user_email_accounts (user_id, email, password_salt, password_hash, created_at, updated_at)
         SELECT ?, ?, ?, ?, ?, ? WHERE changes() = 1
         ON CONFLICT(user_id) DO UPDATE SET email = excluded.email, password_salt = excluded.password_salt,
           password_hash = excluded.password_hash, updated_at = excluded.updated_at`,
      ).bind(String(userId), email, salt, hash, now, now);
    const results = await env.DB.batch([
      env.DB.prepare(challengeUpdate).bind(...challengeBindings),
      accountWrite,
    ]);
    if (Number(results?.[0]?.meta?.changes ?? 0) !== 1) return { error: "code_expired" };
    if (Number(results?.[1]?.meta?.changes ?? 0) !== 1) return { error: "database_write_failed" };
  } catch {
    return { error: "database_write_failed" };
  }
  if (purpose === "bind") {
    try {
      await env.DB.prepare(
        `INSERT INTO user_emails (user_id, email, updated_at) VALUES (?, ?, ?)
         ON CONFLICT(user_id) DO UPDATE SET email = excluded.email, updated_at = excluded.updated_at`,
      ).bind(String(userId), email, now).run();
    } catch {
    }
  }
  try {
    const { sendSmtpMail } = await import("./smtp.js");
    const action = purpose === "recovery" ? "重置" : "设置";
    await sendSmtpMail(env, {
      to: email,
      subject: `UniCanta 登录密码已${action}`,
      text: `你的 UniCanta 登录密码已${action}：${password}\r\n\r\n这是 UniCanta 登录密码，不是邮箱服务密码。请妥善保管，避免泄露。\r\n如果这不是你本人操作，请立即通过邮箱验证码重置 UniCanta 登录密码。`,
    });
  } catch {
    // 邮件通知失败不影响密码设置；用户仍可用刚设置的密码登录。
  }
  try {
    await env.DB.prepare(
      "UPDATE hyperos_subscriptions SET email = ?, updated_at = ? WHERE user_id = ?",
    ).bind(email, now, String(userId || "")).run();
  } catch {
    return { ok: true };
  }
  return { ok: true };
}

async function bindEmail(request, env, body) {
  const identity = await ensureIdentity(request, env);
  if (!identity?.userId) return json({ error: "unauthorized" }, 401);
  const email = normalizedEmail(body.email);
  const code = String(body.code ?? "").trim();
  const password = String(body.password ?? "");
  if (!email || !/^\d{6}$/.test(code)) return json({ error: "invalid_request" }, 400);
  if (password.length < PASSWORD_MIN_LENGTH || password.length > 128) return json({ error: "password_too_short" }, 400);
  const challenge = await verifyChallenge(env, { email, purpose: "bind", userId: identity.userId, code });
  if (challenge.error) return json({ error: challenge.error }, challenge.error === "too_many_attempts" ? 429 : 400);
  const result = await setPasswordAfterChallenge(env, {
    email, password, purpose: "bind", userId: String(identity.userId), codeFingerprint: challenge.codeFingerprint,
  });
  if (result.error) return json(result, 400);
  return json({ ok: true, email });
}

async function recoverPassword(env, body) {
  const email = normalizedEmail(body.email);
  const code = String(body.code ?? "").trim();
  const password = String(body.password ?? "");
  if (!email || !/^\d{6}$/.test(code)) return json({ error: "invalid_request" }, 400);
  if (password.length < PASSWORD_MIN_LENGTH || password.length > 128) return json({ error: "password_too_short" }, 400);
  const challenge = await verifyChallenge(env, { email, purpose: "recovery", userId: "", code });
  if (challenge.error) return json({ error: challenge.error }, challenge.error === "too_many_attempts" ? 429 : 400);
  const accounts = await accountsForEmail(env, email);
  if (!accounts.length) return json({ error: "code_expired" }, 400);
  const requestedUserId = String(body.userId ?? "").trim();
  if (!requestedUserId && accounts.length > 1) return json(accountSelectionError(accounts), 409);
  const account = requestedUserId ? accounts.find((row) => row.userId === requestedUserId) : accounts[0];
  if (!account) return json({ error: "invalid_request" }, 400);
  const result = await setPasswordAfterChallenge(env, {
    email, password, purpose: "recovery", userId: account.userId, codeFingerprint: challenge.codeFingerprint,
  });
  if (result.error) return json(result, 400);
  return json({ ok: true, userId: account.userId });
}

async function completeLogin(env, account, token, deviceKey) {
  const userId = String(account.user_id ?? account.userId ?? "");
  if (!userId) return { error: "identity_unavailable", status: 503 };
  const tokenFingerprint = await hmacFingerprint(env.IDENTITY_HMAC_SECRET, "token", token);
  const banned = await env.DB.prepare("SELECT user_id FROM identity_ban WHERE user_id = ?").bind(userId).first();
  const deviceFingerprint = deviceKey
    ? await hmacFingerprint(env.IDENTITY_HMAC_SECRET, "device_key", deviceKey)
    : null;
  const bannedCredential = await bannedFingerprint(env, [tokenFingerprint, deviceFingerprint]);
  if (banned || bannedCredential) return { error: "banned", status: 403 };

  const now = new Date().toISOString();
  const adopted = await adoptToken(env, { fingerprint: tokenFingerprint, userId, now, move: true });
  if (!adopted) return { error: "identity_unavailable", status: 503 };
  if (deviceFingerprint) {
    const deviceAdopted = await adoptDeviceKey(env, { fingerprint: deviceFingerprint, userId, now });
    if (!deviceAdopted) return { error: "identity_unavailable", status: 503 };
  }
  // Record the current device before answering so the client can refresh its device list
  // immediately, without waiting for a second identity-bind round trip.
  try {
    await syncDeviceSession(env, { userId, deviceFingerprint, tokenFingerprint, now });
  } catch {
    // Session history is additive; login and switching must still succeed.
  }
  const principal = await env.DB.prepare(
    "SELECT display_name FROM identity_principal WHERE user_id = ?",
  ).bind(userId).first();
  return { ok: true, userId, displayName: String(principal?.display_name || "") };
}

async function login(request, env, body) {
  const email = normalizedEmail(body.email);
  const password = String(body.password ?? "");
  const token = request.headers.get("Authorization")?.replace(/^Bearer\s+/i, "").trim()
    || request.headers.get("X-Canta-Token")?.trim()
    || String(body.token ?? "").trim();
  const deviceKey = String(body.deviceKey ?? "").trim().slice(0, 128);
  if (!email || password.length === 0 || password.length > 128 || token.length < 8 || token.length > 120) {
    return json({ error: "invalid_request" }, 400);
  }
  if (await rateLimit(env, request, "login", email, 8)) {
    return json({ error: "rate_limited" }, 429, { "Retry-After": "3600" });
  }

  const result = await env.DB.prepare(
    `SELECT a.user_id, a.password_salt, a.password_hash, COALESCE(p.display_name, '') AS display_name
       FROM user_email_accounts a
       LEFT JOIN identity_principal p ON p.user_id = a.user_id
      WHERE a.email = ? COLLATE NOCASE
      ORDER BY a.created_at, a.user_id`,
  ).bind(email).all();
  const rows = result?.results ?? [];
  const requestedUserId = String(body.userId ?? "").trim();
  const matches = [];
  for (const account of rows) {
    if (requestedUserId && String(account.user_id) !== requestedUserId) continue;
    const salt = String(account.password_salt || "00000000000000000000000000000000");
    const expected = String(account.password_hash || "0".repeat(64));
    try {
      const supplied = await passwordDigest(password, salt);
      if (constantTimeHexEqual(expected, supplied)) matches.push(account);
    } catch {
      // Ignore malformed credential rows and keep checking the remaining accounts.
    }
  }
  if (matches.length === 0) return json({ error: "invalid_credentials" }, 401);
  if (!requestedUserId && matches.length > 1) {
    return json(accountSelectionError(matches.map((row) => ({
      userId: String(row.user_id),
      displayName: String(row.display_name || ""),
    }))), 409);
  }
  const completed = await completeLogin(env, matches[0], token, deviceKey);
  return json(completed, completed.status ?? 200);
}

async function loginCode(request, env, body) {
  const email = normalizedEmail(body.email);
  const code = String(body.code ?? "").trim();
  const token = request.headers.get("Authorization")?.replace(/^Bearer\s+/i, "").trim()
    || request.headers.get("X-Canta-Token")?.trim()
    || String(body.token ?? "").trim();
  const deviceKey = String(body.deviceKey ?? "").trim().slice(0, 128);
  if (!email || !/^\d{6}$/.test(code) || token.length < 8 || token.length > 120) {
    return json({ error: "invalid_request" }, 400);
  }
  if (await rateLimit(env, request, "login", email, 8)) {
    return json({ error: "rate_limited" }, 429, { "Retry-After": "3600" });
  }
  const challenge = await verifyChallenge(env, { email, purpose: "login", userId: "", code });
  if (challenge.error) return json({ error: challenge.error }, challenge.error === "too_many_attempts" ? 429 : 400);
  const accounts = await accountsForEmail(env, email);
  if (!accounts.length) return json({ error: "code_expired" }, 400);
  const requestedUserId = String(body.userId ?? "").trim();
  if (!requestedUserId && accounts.length > 1) return json(accountSelectionError(accounts), 409);
  const account = requestedUserId ? accounts.find((row) => row.userId === requestedUserId) : accounts[0];
  if (!account) return json({ error: "invalid_request" }, 400);
  const nowSeconds = Math.floor(Date.now() / 1000);
  const consumed = await env.DB.prepare(
    `UPDATE user_email_challenges SET consumed_at = ?
      WHERE email = ? COLLATE NOCASE AND purpose = 'login' AND user_id = ''
        AND code_fingerprint = ? AND consumed_at IS NULL AND expires_at > ? AND attempts < ?`,
  ).bind(nowSeconds, email, challenge.codeFingerprint, nowSeconds, MAX_ATTEMPTS).run();
  if (Number(consumed?.meta?.changes ?? 0) !== 1) return json({ error: "code_expired" }, 400);
  const completed = await completeLogin(env, account, token, deviceKey);
  return json(completed, completed.status ?? 200);
}

async function accountList(env, body) {
  const email = normalizedEmail(body.email);
  if (!email) return json({ error: "invalid_request" }, 400);
  return json({ accounts: await accountsForEmail(env, email) });
}

async function linkedAccounts(request, env, body) {
  // After a reinstall the token is new; passing the stable device key lets identityBindPublic
  // recover the old account here instead of creating a fresh identity with no email link.
  const identity = await ensureIdentity(request, env, { deviceKey: body.deviceKey });
  if (!identity?.userId) return json({ error: "unauthorized" }, 401);
  const userId = String(identity.userId);
  const suppliedEmail = body.email == null ? "" : String(body.email).trim();
  let email = normalizedEmail(suppliedEmail);
  if (suppliedEmail && !email) return json({ error: "invalid_request" }, 400);
  if (!email) {
    try {
      const account = await env.DB.prepare(
        "SELECT email FROM user_email_accounts WHERE user_id = ?",
      ).bind(userId).first();
      email = normalizedEmail(account?.email);
    } catch {
      email = "";
    }
  } else {
    const linked = await env.DB.prepare(
      "SELECT 1 AS linked FROM user_email_accounts WHERE user_id = ? AND email = ? COLLATE NOCASE",
    ).bind(userId, email).first();
    if (!linked) return json({ error: "email_not_linked" }, 403);
  }
  let recoveryConfigured = false;
  try {
    const recovery = await env.DB.prepare(
      "SELECT 1 AS configured FROM identity_recovery_code WHERE user_id = ? LIMIT 1",
    ).bind(userId).first();
    recoveryConfigured = Boolean(recovery?.configured);
  } catch {
    // Before the recovery-code migration the account simply has no recovery code.
  }
  return json({
    currentUserId: userId,
    email,
    recoveryConfigured,
    accounts: email ? await accountsForEmail(env, email) : [],
  });
}

async function switchAccount(request, env, body) {
  const email = normalizedEmail(body.email);
  const targetUserId = String(body.userId ?? "").trim();
  const token = request.headers.get("Authorization")?.replace(/^Bearer\s+/i, "").trim()
    || request.headers.get("X-Canta-Token")?.trim()
    || "";
  const deviceKey = String(body.deviceKey ?? "").trim().slice(0, 128);
  if (!email || !/^\d{1,20}$/.test(targetUserId) || token.length < 8 || token.length > 120) {
    return json({ error: "invalid_request" }, 400);
  }
  const identity = await ensureIdentity(request, env);
  if (!identity?.userId) return json({ error: "unauthorized" }, 401);
  const links = await env.DB.prepare(
    `SELECT user_id FROM user_email_accounts
      WHERE email = ? COLLATE NOCASE AND user_id IN (?, ?)`
  ).bind(email, String(identity.userId), targetUserId).all();
  const linkedIds = new Set((links?.results ?? []).map((row) => String(row.user_id)));
  if (!linkedIds.has(String(identity.userId))) return json({ error: "email_not_linked" }, 403);
  if (!linkedIds.has(targetUserId)) return json({ error: "account_not_linked" }, 404);

  const result = await completeLogin(env, { user_id: targetUserId }, token, deviceKey);
  return json(result, result.status ?? 200);
}

export async function userEmailAuth(request, env = {}) {
  if (request.method !== "POST") return json({ error: "method_not_allowed" }, 405, { Allow: "POST" });
  if (!env.DB?.prepare || typeof env.DB.batch !== "function") return json({ error: "not_ready" }, 503);
  if (!identityConfigured(env)) return json({ error: "identity_unavailable" }, 503);
  if (!request.headers.get("Content-Type")?.toLowerCase().startsWith("application/json")) {
    return json({ error: "unsupported_media_type" }, 415);
  }
  let raw;
  try {
    raw = await request.text();
    if (raw.length > 12_000) return json({ error: "payload_too_large" }, 413);
  } catch {
    return json({ error: "invalid_json" }, 400);
  }
  let body;
  try {
    body = JSON.parse(raw);
  } catch {
    return json({ error: "invalid_json" }, 400);
  }
  try {
    switch (String(body?.action || "")) {
      case "request_code": return await requestCode(request, env, body);
      case "bind": return await bindEmail(request, env, body);
      case "recover": return await recoverPassword(env, body);
      case "login": return await login(request, env, body);
      case "login_code": return await loginCode(request, env, body);
      case "accounts": return await accountList(env, body);
      case "linked_accounts": return await linkedAccounts(request, env, body);
      case "switch": return await switchAccount(request, env, body);
      default: return json({ error: "invalid_action" }, 400);
    }
  } catch {
    return json({ error: "service_unavailable" }, 503);
  }
}
