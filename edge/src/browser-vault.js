import { ensureIdentity } from "./user-email.js";

const MAX_PAYLOAD_CHARS = 200_000;
const MAX_BODY_CHARS = MAX_PAYLOAD_CHARS + 4_000;
const WINDOW_SECONDS = 60;
const MAX_WRITES_PER_WINDOW = 30;
const VAULT_KEY_PREFIX = "unicanta-browser-vault-v1:";
const LEGACY_TOKEN_KEY_PREFIX = "lv1:";
const SERVER_VAULT_KEY_PREFIX = "unicanta-browser-vault-key-v1:";
const SERVER_VAULT_KEY_BYTES = 32;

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

function bytesToBase64(bytes) {
  let binary = "";
  for (const byte of bytes) binary += String.fromCharCode(byte);
  return btoa(binary);
}

function base64ToBytes(text) {
  const binary = atob(text);
  const bytes = new Uint8Array(binary.length);
  for (let index = 0; index < binary.length; index += 1) bytes[index] = binary.charCodeAt(index);
  return bytes;
}

async function deriveKey(prefix, secret) {
  const digest = await crypto.subtle.digest(
    "SHA-256",
    new TextEncoder().encode(prefix + secret),
  );
  return crypto.subtle.importKey("raw", digest, "AES-GCM", false, ["encrypt", "decrypt"]);
}

async function decryptBase64(blob, key) {
  const bytes = base64ToBytes(blob);
  if (bytes.length <= 12) throw new Error("ciphertext_too_short");
  const iv = bytes.slice(0, 12);
  const ciphertext = bytes.slice(12);
  const plain = await crypto.subtle.decrypt({ name: "AES-GCM", iv, tagLength: 128 }, key, ciphertext);
  return new TextDecoder().decode(plain);
}

async function encryptBase64(plain, key) {
  const iv = crypto.getRandomValues(new Uint8Array(12));
  const ciphertext = new Uint8Array(await crypto.subtle.encrypt(
    { name: "AES-GCM", iv, tagLength: 128 },
    key,
    new TextEncoder().encode(plain),
  ));
  const out = new Uint8Array(12 + ciphertext.length);
  out.set(iv, 0);
  out.set(ciphertext, 12);
  return bytesToBase64(out);
}

async function sealLegacyToken(token, env) {
  const key = await deriveKey(LEGACY_TOKEN_KEY_PREFIX, env.IDENTITY_HMAC_SECRET);
  return encryptBase64(token, key);
}

async function sealServerVaultKey(rawKey, env) {
  const wrapKey = await deriveKey(SERVER_VAULT_KEY_PREFIX, env.IDENTITY_HMAC_SECRET);
  return encryptBase64(bytesToBase64(rawKey), wrapKey);
}

async function openServerVaultKey(ciphertext, env) {
  const wrapKey = await deriveKey(SERVER_VAULT_KEY_PREFIX, env.IDENTITY_HMAC_SECRET);
  const encoded = await decryptBase64(ciphertext, wrapKey);
  const rawKey = base64ToBytes(encoded);
  if (rawKey.length !== SERVER_VAULT_KEY_BYTES) throw new Error("invalid_vault_key");
  return crypto.subtle.importKey("raw", rawKey, "AES-GCM", false, ["encrypt", "decrypt"]);
}

async function loadServerVaultKey(env, userId) {
  try {
    const row = await env.DB.prepare(
      "SELECT key_ciphertext FROM browser_vault_keys WHERE user_id = ?",
    ).bind(userId).first();
    if (!row?.key_ciphertext) return null;
    return await openServerVaultKey(row.key_ciphertext, env);
  } catch {
    return null;
  }
}

async function ensureServerVaultKey(env, userId, now) {
  const existing = await loadServerVaultKey(env, userId);
  if (existing) return existing;
  const rawKey = crypto.getRandomValues(new Uint8Array(SERVER_VAULT_KEY_BYTES));
  const sealed = await sealServerVaultKey(rawKey, env);
  await env.DB.prepare(
    `INSERT INTO browser_vault_keys (user_id, key_ciphertext, updated_at)
     VALUES (?, ?, ?)
     ON CONFLICT(user_id) DO NOTHING`,
  ).bind(userId, sealed, now).run();
  const stored = await loadServerVaultKey(env, userId);
  if (!stored) throw new Error("vault_key_unavailable");
  return stored;
}

async function decryptForToken(blob, token) {
  return decryptBase64(blob, await deriveKey(VAULT_KEY_PREFIX, token));
}

async function encryptForToken(plain, token) {
  return encryptBase64(plain, await deriveKey(VAULT_KEY_PREFIX, token));
}

async function migratePayloadToServerKey(env, userId, row, token, now) {
  const vaultKey = await ensureServerVaultKey(env, userId, now);
  const plain = await decryptForToken(row.payload, token);
  const sealed = await encryptBase64(plain, vaultKey);
  await env.DB.prepare(
    "UPDATE browser_vault SET payload = ?, updated_at = ? WHERE user_id = ? AND payload = ?",
  ).bind(sealed, now, userId, row.payload).run();
  return plain;
}

async function payloadMatches(env, userId, expectedPayload, token) {
  const row = await env.DB.prepare(
    "SELECT payload FROM browser_vault WHERE user_id = ?",
  ).bind(userId).first();
  if (!row?.payload) return false;
  if (row.payload === expectedPayload) return true;
  const vaultKey = await loadServerVaultKey(env, userId);
  if (!vaultKey) return false;
  try {
    const storedPlain = await decryptBase64(row.payload, vaultKey);
    const expectedPlain = await decryptForToken(expectedPayload, token);
    return storedPlain === expectedPlain;
  } catch {
    return false;
  }
}

function parseVaultEntries(text) {
  const value = JSON.parse(text);
  if (!Array.isArray(value)) throw new Error("invalid_vault_entries");
  return value;
}

function mergeVaultEntries(existingText, incomingText, deletedHosts) {
  const entries = new Map();
  for (const entry of parseVaultEntries(existingText)) {
    if (entry && typeof entry.host === "string") entries.set(entry.host, entry);
  }
  for (const host of deletedHosts) entries.delete(host);
  for (const entry of parseVaultEntries(incomingText)) {
    if (entry && typeof entry.host === "string") entries.set(entry.host, entry);
  }
  return JSON.stringify([...entries.values()]);
}

function parseDeletedHosts(value) {
  if (!Array.isArray(value)) return [];
  return value
    .filter((host) => typeof host === "string")
    .map((host) => host.trim())
    .filter(Boolean)
    .slice(0, 1000);
}

async function decryptExistingVaultPayload(env, userId, payload) {
  const vaultKey = await loadServerVaultKey(env, userId);
  if (vaultKey) {
    try {
      return await decryptBase64(payload, vaultKey);
    } catch {
      // 旧令牌加密的行继续尝试旧令牌。
    }
  }
  try {
    const legacy = await env.DB.prepare(
      "SELECT token_ciphertext FROM browser_vault_legacy_token WHERE user_id = ?",
    ).bind(userId).first();
    if (!legacy?.token_ciphertext) return null;
    const legacyKey = await deriveKey(LEGACY_TOKEN_KEY_PREFIX, env.IDENTITY_HMAC_SECRET);
    const token = await decryptBase64(legacy.token_ciphertext, legacyKey);
    return await decryptForToken(payload, token);
  } catch {
    return null;
  }
}

async function batch(env, statements) {
  if (typeof env.DB?.batch !== "function") throw new Error("batch_unavailable");
  return env.DB.batch(statements);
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
 * 客户端用当前身份 token 派生密钥做 AES-GCM；服务端按账号保存一把随机 AES 密钥，
 * 把密文迁移成账号密钥加密，读出时再临时重加密成当前 token 的密文。这样换设备或清数据
 * 后重新登录，拿到新 token 也能恢复。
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
  const token = credentialFromRequest(request);
  const legacyKey = await legacyTokenKey(token);
  const now = new Date().toISOString();

  if (request.method === "GET") {
    const row = await env.DB.prepare(
      "SELECT payload, updated_at FROM browser_vault WHERE user_id = ?",
    ).bind(userId).first();
    if (row?.payload) {
      const vaultKey = await loadServerVaultKey(env, userId);
      if (vaultKey && token.length >= 8) {
        try {
          const plain = await decryptBase64(row.payload, vaultKey);
          return json({
            payload: await encryptForToken(plain, token),
            updated_at: row.updated_at ?? "",
          });
        } catch {
          // 旧令牌加密的行：下面尝试用当前令牌迁移到账号密钥。
        }
      }
      if (token.length >= 8) {
        try {
          await migratePayloadToServerKey(env, userId, row, token, now);
        } catch {
          // 当前令牌也解不开时保留原密文，交给旧令牌重加密流程。
        }
      }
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
    await batch(env, [
      env.DB.prepare("DELETE FROM browser_vault WHERE user_id = ?").bind(userId),
      env.DB.prepare("DELETE FROM browser_vault_legacy_token WHERE user_id = ?").bind(userId),
      env.DB.prepare("DELETE FROM browser_vault_keys WHERE user_id = ?").bind(userId),
      ...(legacyKey ? [env.DB.prepare("DELETE FROM browser_vault WHERE user_id = ?").bind(legacyKey)] : []),
    ]);
    return json({ ok: true });
  }

  let payload;
  let expectedPayload = "";
  let rememberToken = false;
  let deletedHosts = [];
  try {
    const raw = await request.text();
    if (raw.length > MAX_BODY_CHARS) return json({ error: "payload_too_large" }, 413);
    const body = JSON.parse(raw);
    if (body && body.rekey === true) return browserVaultRekey(request, env);
    rememberToken = body?.remember_token === true;
    expectedPayload = typeof body?.expected_payload === "string" ? body.expected_payload : "";
    deletedHosts = parseDeletedHosts(body?.deleted_hosts);
    payload = body && typeof body.payload === "string" ? body.payload : "";
  } catch {
    return json({ error: "invalid_json" }, 400);
  }
  if (rememberToken) {
    const token = credentialFromRequest(request);
    if (token.length < 8) return json({ error: "token_required" }, 400);
    if (!expectedPayload || expectedPayload.length > MAX_PAYLOAD_CHARS) {
      return json({ error: "expected_payload_required" }, 400);
    }
    try {
      const limited = await writeLimited(env, userId, request, Date.now());
      if (limited) return limited;
      if (!(await payloadMatches(env, userId, expectedPayload, token))) {
        return json({ error: "vault_changed" }, 409);
      }
      const tokenCiphertext = await sealLegacyToken(token, env);
      await env.DB.prepare(
        `INSERT INTO browser_vault_legacy_token (user_id, token_ciphertext, updated_at)
         VALUES (?, ?, ?)
         ON CONFLICT(user_id) DO UPDATE SET token_ciphertext=excluded.token_ciphertext, updated_at=excluded.updated_at`,
      ).bind(userId, tokenCiphertext, new Date().toISOString()).run();
      return json({ ok: true });
    } catch {
      return json({ error: "remember_token_failed" }, 503);
    }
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

  if (token.length < 8) return json({ error: "token_required" }, 400);
  let tokenCiphertext;
  try {
    tokenCiphertext = await sealLegacyToken(token, env);
  } catch {
    return json({ error: "token_seal_failed" }, 503);
  }
  let storedPayload = payload;
  let incomingPlain = null;
  try {
    incomingPlain = await decryptForToken(payload, token);
    parseVaultEntries(incomingPlain);
  } catch {
    incomingPlain = null;
  }
  if (incomingPlain !== null) {
    try {
      const existing = await env.DB.prepare(
        "SELECT payload FROM browser_vault WHERE user_id = ?",
      ).bind(userId).first();
      let mergedPlain = incomingPlain;
      if (existing?.payload) {
        const existingPlain = await decryptExistingVaultPayload(env, userId, existing.payload);
        if (existingPlain === null) {
          return json({ error: "vault_unreadable" }, 409);
        }
        mergedPlain = mergeVaultEntries(existingPlain, incomingPlain, deletedHosts);
      } else if (deletedHosts.length > 0) {
        mergedPlain = mergeVaultEntries("[]", incomingPlain, deletedHosts);
      }
      const vaultKey = await ensureServerVaultKey(env, userId, now);
      storedPayload = await encryptBase64(mergedPlain, vaultKey);
    } catch {
      return json({ error: "vault_merge_failed" }, 503);
    }
  } else if (deletedHosts.length > 0) {
    return json({ error: "vault_merge_failed" }, 400);
  }
  try {
    await batch(env, [
      env.DB.prepare(
        `INSERT INTO browser_vault (user_id, payload, updated_at)
         VALUES (?, ?, ?)
         ON CONFLICT(user_id) DO UPDATE SET payload=excluded.payload, updated_at=excluded.updated_at`,
      ).bind(userId, storedPayload, now),
      env.DB.prepare(
        `INSERT INTO browser_vault_legacy_token (user_id, token_ciphertext, updated_at)
         VALUES (?, ?, ?)
         ON CONFLICT(user_id) DO UPDATE SET token_ciphertext=excluded.token_ciphertext, updated_at=excluded.updated_at`,
      ).bind(userId, tokenCiphertext, now),
    ]);
  } catch {
    return json({ error: "save_failed" }, 503);
  }
  return json({ ok: true, updated_at: now });
}

/**
 * POST /api/v1/browser-vault（body `{ rekey: true }`）
 *
 * 旧密文是用上传时那根 token 加密的；当前 token 可能已轮换。这里用 Worker secret 保护的
 * 旧 token 解出旧密文，再用当前请求的 token 重新加密，并原子更新密文与令牌封存值。
 */
export async function browserVaultRekey(request, env = {}) {
  if (request.method !== "POST") {
    return json({ error: "method_not_allowed" }, 405, { Allow: "POST" });
  }
  if (!env.DB?.prepare) return json({ error: "not_ready" }, 503);
  if (!env.IDENTITY_HMAC_SECRET) return json({ error: "identity_unavailable" }, 503);

  const identity = await ensureIdentity(request, env);
  if (!identity?.userId) return json({ error: "unauthorized" }, 401);
  const currentToken = credentialFromRequest(request);
  if (currentToken.length < 8) return json({ error: "token_required" }, 400);
  const userId = String(identity.userId);

  const row = await env.DB.prepare(
    "SELECT payload, updated_at FROM browser_vault WHERE user_id = ?",
  ).bind(userId).first();
  if (!row?.payload) return json({ error: "no_vault" }, 404);

  try {
    const vaultKey = await loadServerVaultKey(env, userId);
    if (vaultKey) {
      await decryptBase64(row.payload, vaultKey);
      return json({ ok: true, updated_at: row.updated_at ?? "" });
    }
  } catch {
    // 不是账号密钥加密的旧密文，继续走旧令牌重加密。
  }

  let legacy;
  try {
    legacy = await env.DB.prepare(
      "SELECT token_ciphertext FROM browser_vault_legacy_token WHERE user_id = ?",
    ).bind(userId).first();
  } catch {
    return json({ error: "legacy_token_unavailable" }, 503);
  }
  if (!legacy?.token_ciphertext) return json({ error: "no_legacy_token" }, 404);

  try {
    const legacyKey = await deriveKey(LEGACY_TOKEN_KEY_PREFIX, env.IDENTITY_HMAC_SECRET);
    const legacyToken = await decryptBase64(legacy.token_ciphertext, legacyKey);
    const oldVaultKey = await deriveKey(VAULT_KEY_PREFIX, legacyToken);
    const plain = await decryptBase64(row.payload, oldVaultKey);
    const newVaultKey = await deriveKey(VAULT_KEY_PREFIX, currentToken);
    const nextPayload = await encryptBase64(plain, newVaultKey);
    const now = new Date().toISOString();
    const nextTokenCiphertext = await sealLegacyToken(currentToken, env);
    const results = await batch(env, [
      env.DB.prepare(
        `UPDATE browser_vault SET payload = ?, updated_at = ?
          WHERE user_id = ? AND payload = ? AND updated_at = ?`,
      ).bind(nextPayload, now, userId, row.payload, row.updated_at),
      env.DB.prepare(
        `INSERT INTO browser_vault_legacy_token (user_id, token_ciphertext, updated_at)
         SELECT ?, ?, ? WHERE EXISTS (
           SELECT 1 FROM browser_vault WHERE user_id = ? AND payload = ? AND updated_at = ?
         )
         ON CONFLICT(user_id) DO UPDATE SET token_ciphertext=excluded.token_ciphertext, updated_at=excluded.updated_at`,
      ).bind(userId, nextTokenCiphertext, now, userId, nextPayload, now),
    ]);
    if (Number(results?.[0]?.meta?.changes ?? 0) !== 1
        || Number(results?.[1]?.meta?.changes ?? 0) !== 1) {
      return json({ error: "vault_changed" }, 409);
    }
    return json({ ok: true, updated_at: now });
  } catch {
    return json({ error: "rekey_failed" }, 422);
  }
}
