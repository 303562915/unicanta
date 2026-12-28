import { ensureIdentity } from "./user-email.js";

const MAX_PAYLOAD_CHARS = 200_000;
const MAX_BODY_CHARS = MAX_PAYLOAD_CHARS + 4_000;
const WINDOW_SECONDS = 60;
const MAX_WRITES_PER_WINDOW = 30;

const THROTTLE_SQL = `
  INSERT INTO write_throttle (bucket, key, window_start, count)
  VALUES (?, ?, ?, 1)
  ON CONFLICT(bucket, key) DO UPDATE SET
    count = CASE WHEN write_throttle.window_start = excluded.window_start
                 THEN write_throttle.count + 1 ELSE 1 END,
    window_start = excluded.window_start
  RETURNING count
`;

function json(body, status = 200, headers = {}) {
  return new Response(JSON.stringify(body), {
    status,
    headers: {
      "Cache-Control": "no-store",
      "Content-Type": "application/json; charset=utf-8",
      "X-Content-Type-Options": "nosniff",
      ...headers,
    },
  });
}

function credentialFromRequest(request) {
  const authorization = request.headers.get("Authorization") ?? "";
  const bearer = /^Bearer\s+([^\s]+)$/i.exec(authorization.trim());
  if (bearer) return bearer[1].trim();
  return (request.headers.get("X-Canta-Token") ?? "").trim();
}

function clientIp(request) {
  const direct = request.headers.get("CF-Connecting-IP");
  if (typeof direct === "string" && direct.trim()) return direct.trim();
  const forwarded = (request.headers.get("x-forwarded-for") ?? "").split(",")[0].trim();
  return forwarded || "unknown";
}

async function legacyTokenKey(token) {
  if (token.length < 16) return "";
  const digest = await crypto.subtle.digest("SHA-256", new TextEncoder().encode(token));
  const hex = [...new Uint8Array(digest)].map((byte) => byte.toString(16).padStart(2, "0")).join("");
  return `tok:${hex}`;
}

async function writeLimited(env, userId, request, now) {
  const windowStart = Math.floor(now / 1000 / WINDOW_SECONDS) * WINDOW_SECONDS;
  const keys = [`principal:${userId}`, `ip:${clientIp(request)}`];
  for (const key of keys) {
    const row = await env.DB.prepare(THROTTLE_SQL)
      .bind("browser_vault_save", key, windowStart)
      .first();
    if (Number(row?.count ?? 0) > MAX_WRITES_PER_WINDOW) {
      const retryAfter = Math.max(1, windowStart + WINDOW_SECONDS - Math.floor(now / 1000));
      return json({ error: "rate_limited", retryAfter }, 429, { "Retry-After": String(retryAfter) });
    }
  }
  return null;
}

/**
 * GET /api/v1/browser-vault    -> { payload: string|null, updated_at?: string }
 * POST /api/v1/browser-vault   -> body { payload }, returns { ok: true, updated_at }
 * DELETE /api/v1/browser-vault -> { ok: true }
 *
 * 客户端已经用身份 token 派生密钥做过 AES-GCM；这里只保存密文，按 Cloudflare 身份归属。
 */
export async function browserVault(request, env = {}) {
  if (!env.DB?.prepare) return json({ error: "not_ready" }, 503);
  if (!env.IDENTITY_HMAC_SECRET) return json({ error: "identity_unavailable" }, 503);
  if (!["GET", "POST", "DELETE"].includes(request.method)) {
    return json({ error: "method_not_allowed" }, 405, { Allow: "GET, POST, DELETE" });
  }

  const identity = await ensureIdentity(request, env);
  if (!identity?.userId) return json({ error: "unauthorized" }, 401);

  const userId = String(identity.userId);
  const legacyKey = await legacyTokenKey(credentialFromRequest(request));
  const now = new Date().toISOString();

  if (request.method === "GET") {
    const row = await env.DB.prepare(
      "SELECT payload, updated_at FROM browser_vault WHERE user_id = ?",
    ).bind(userId).first();
    if (row?.payload) {
      return json({ payload: row.payload, updated_at: row.updated_at ?? "" });
    }
    if (legacyKey) {
      const legacy = await env.DB.prepare(
        "SELECT payload, updated_at FROM browser_vault WHERE user_id = ?",
      ).bind(legacyKey).first();
      if (legacy?.payload) {
        // 旧 Supabase 行按 tok: 哈希存；读到后顺手搬到当前身份号下，后续只走新键。
        try {
          await env.DB.prepare(
            `INSERT INTO browser_vault (user_id, payload, updated_at)
             VALUES (?, ?, ?)
             ON CONFLICT(user_id) DO UPDATE SET payload=excluded.payload, updated_at=excluded.updated_at`,
          ).bind(userId, legacy.payload, now).run();
        } catch {
          // 迁移失败不挡本次读取，下次再搬。
        }
        return json({ payload: legacy.payload, updated_at: legacy.updated_at ?? "" });
      }
    }
    return json({ payload: null });
  }

  if (request.method === "DELETE") {
    await env.DB.prepare("DELETE FROM browser_vault WHERE user_id = ?").bind(userId).run();
    if (legacyKey) {
      await env.DB.prepare("DELETE FROM browser_vault WHERE user_id = ?").bind(legacyKey).run();
    }
    return json({ ok: true });
  }

  let payload;
  try {
    const raw = await request.text();
    if (raw.length > MAX_BODY_CHARS) return json({ error: "payload_too_large" }, 413);
    const body = JSON.parse(raw);
    payload = body && typeof body.payload === "string" ? body.payload : "";
  } catch {
    return json({ error: "invalid_json" }, 400);
  }
  if (!payload) return json({ error: "invalid_payload" }, 400);
  if (payload.length > MAX_PAYLOAD_CHARS) return json({ error: "payload_too_large" }, 413);

  try {
    const limited = await writeLimited(env, userId, request, Date.now());
    if (limited) return limited;
  } catch {
    // 限速表故障时宁可让这次写入失败，避免公共接口无限写大字段。
    return json({ error: "service_unavailable" }, 503);
  }

  await env.DB.prepare(
    `INSERT INTO browser_vault (user_id, payload, updated_at)
     VALUES (?, ?, ?)
     ON CONFLICT(user_id) DO UPDATE SET payload=excluded.payload, updated_at=excluded.updated_at`,
  ).bind(userId, payload, now).run();
  return json({ ok: true, updated_at: now });
}
