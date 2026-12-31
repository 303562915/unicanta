import { bannedUserId, hmacFingerprint, identityConfigured, resolveIdentity } from "./identity.js";

const MAX_BODY_BYTES = 8 * 1024;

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

async function readBody(request) {
  try {
    const text = await request.text();
    if (text.length > MAX_BODY_BYTES) return null;
    const body = JSON.parse(text);
    return body && typeof body === "object" && !Array.isArray(body) ? body : null;
  } catch {
    return null;
  }
}

function bearerToken(request) {
  const authorization = request.headers.get("Authorization") ?? "";
  const bearer = /^Bearer\s+([^\s]+)$/i.exec(authorization.trim());
  if (bearer) return bearer[1];
  return request.headers.get("X-Canta-Token")?.trim() ?? "";
}

/** List or revoke this account's device sessions. Credentials are accepted only in the auth header. */
export async function accountDevices(request, env = {}) {
  if (request.method !== "POST") return json({ error: "method_not_allowed" }, 405);
  if (!env.DB?.prepare || typeof env.DB.batch !== "function") return json({ error: "service_unavailable" }, 503);
  if (!identityConfigured(env)) return json({ error: "identity_unavailable" }, 503);
  if (!request.headers.get("Content-Type")?.toLowerCase().startsWith("application/json")) {
    return json({ error: "unsupported_media_type" }, 415);
  }

  const body = await readBody(request);
  if (!body || (body.action !== "list" && body.action !== "revoke")) return json({ error: "invalid_request" }, 400);
  const identity = await resolveIdentity(request, env).catch(() => null);
  if (!identity?.userId) return json({ error: "unauthorized" }, 401);
  if (await bannedUserId(env, String(identity.userId))) return json({ error: "banned" }, 403);

  const userId = String(identity.userId);
  const token = bearerToken(request);
  const tokenFingerprint = await hmacFingerprint(env.IDENTITY_HMAC_SECRET, "token", token);
  const currentRow = await env.DB.prepare(
    `SELECT s.device_id
       FROM identity_device_session s
       JOIN identity_device_session_credential c
         ON c.device_id = s.device_id AND c.user_id = s.user_id
      WHERE s.user_id = ? AND c.fingerprint = ? AND c.kind = 'token'`,
  ).bind(userId, tokenFingerprint).first().catch(() => null);
  const currentId = String(currentRow?.device_id ?? "");

  if (body.action === "list") {
    try {
      const result = await env.DB.prepare(
        `SELECT s.device_id, s.device_name, s.model, s.rom, s.rom_version, s.platform, s.last_seen_at
           FROM identity_device_session s
          WHERE s.user_id = ?
            AND EXISTS (
              SELECT 1 FROM identity_device_session_credential c
               WHERE c.device_id = s.device_id AND c.user_id = s.user_id
            )
          ORDER BY s.last_seen_at DESC
          LIMIT 100`,
      ).bind(userId).all();
      return json({
        devices: (result?.results ?? []).map((row) => ({
          id: String(row.device_id ?? ""),
          name: String(row.device_name ?? "Canta 设备"),
          model: String(row.model ?? ""),
          rom: String(row.rom ?? ""),
          romVersion: Number(row.rom_version ?? 0),
          platform: String(row.platform ?? ""),
          lastSeenAt: String(row.last_seen_at ?? ""),
          current: String(row.device_id ?? "") === currentId,
        })),
      });
    } catch {
      return json({ error: "device_sessions_unavailable" }, 503);
    }
  }

  const deviceId = typeof body.deviceId === "string" ? body.deviceId.trim() : "";
  if (!/^[0-9a-f]{32}$/.test(deviceId)) return json({ error: "invalid_device" }, 400);
  if (deviceId === currentId) return json({ error: "current_device" }, 409);

  try {
    const owned = await env.DB.prepare(
      "SELECT device_id FROM identity_device_session WHERE device_id = ? AND user_id = ?",
    ).bind(deviceId, userId).first();
    if (!owned) return json({ error: "device_not_found" }, 404);
    // Every credential is deleted by fingerprint AND kind AND owner, joined to the still-owned
    // session. A concurrent account switch or already-revoked token can therefore never make this
    // request remove another account's row. The conditional DELETE statements execute atomically in
    // one D1 batch; the final session delete is gated on no remaining credentials.
    await env.DB.batch([
      env.DB.prepare(
        `DELETE FROM identity_credential_fingerprint
          WHERE kind = 'token' AND user_id = ? AND fingerprint IN (
                SELECT c.fingerprint FROM identity_device_session_credential c
                 WHERE c.device_id = ? AND c.user_id = ? AND c.kind = 'token'
              )`,
      ).bind(userId, deviceId, userId),
      env.DB.prepare(
        `DELETE FROM identity_credential_fingerprint
          WHERE kind = 'device_key' AND user_id = ? AND fingerprint IN (
                SELECT c.fingerprint FROM identity_device_session_credential c
                 WHERE c.device_id = ? AND c.user_id = ? AND c.kind = 'device_key'
              )`,
      ).bind(userId, deviceId, userId),
      env.DB.prepare(
        "DELETE FROM identity_device_session_credential WHERE device_id = ? AND user_id = ?",
      ).bind(deviceId, userId),
      env.DB.prepare(
        `DELETE FROM identity_device_session
          WHERE device_id = ? AND user_id = ?
            AND NOT EXISTS (
              SELECT 1 FROM identity_device_session_credential
               WHERE device_id = ? AND user_id = ?
            )`,
      ).bind(deviceId, userId, deviceId, userId),
    ]);
    return json({ ok: true });
  } catch {
    return json({ error: "device_revoke_failed" }, 503);
  }
}
