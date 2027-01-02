import { hmacFingerprint, identityConfigured, resolveIdentity } from "./identity.js";

const MAX_BODY_BYTES = 1024 * 1024;
const MAX_APPS = 5000;
const APPLICATIONS_PER_MINUTE = 6;
const PACKAGE_NAME = /^[A-Za-z][A-Za-z0-9_]*(\.[A-Za-z0-9_]+)+$/;

// Recheck the same token/owner pair in the write itself. The user could sign out, switch
// accounts or be banned while the request body is still in flight.
const ACCOUNT_SQL = `
  SELECT f.user_id AS owner, b.user_id IS NOT NULL OR bf.fingerprint IS NOT NULL AS banned
    FROM identity_credential_fingerprint f
    LEFT JOIN identity_ban b ON b.user_id = f.user_id
    LEFT JOIN identity_ban_fingerprint bf ON bf.fingerprint = f.fingerprint
   WHERE f.fingerprint = ? AND f.kind = 'token' AND f.user_id = ?
`;

// 0020: the ledger is authoritative even if writing the derived points_checkins row failed.
// Its checkin:<owner>:<day> ref records the Shanghai day. Older imports may only have a timestamp.
const ACCESS_SQL = `
  SELECT a.id,
         CASE WHEN account.banned THEN 'banned'
              WHEN a.status IN ('approved', 'pending') THEN a.status
              WHEN (
                SELECT sum(delta) >= 30 AND count(DISTINCT
                  coalesce(CASE WHEN ref GLOB 'checkin:*:????-??-??' THEN date(substr(ref, -10)) END,
                           date(substr(created_at, 1, 19), '+8 hours'))
                ) >= 3
                FROM points_ledger WHERE user_id = account.owner AND reason = 'check_in'
              ) THEN coalesce(a.status, 'eligible')
              ELSE 'locked' END AS status
    FROM (${ACCOUNT_SQL}) account
    LEFT JOIN research_applications a ON a.owner = account.owner
`;

// Only replace the specific rejection observed when this submission started. Neither a duplicate
// request nor a slow upload can overwrite a newer application or undo an approval.
const APPLY_SQL = `
  INSERT INTO research_applications (id, owner, apps_json, created_at)
  SELECT ?, account.owner, ?, ? FROM (${ACCOUNT_SQL}) account WHERE NOT account.banned
  ON CONFLICT(owner) DO UPDATE SET
    id = excluded.id, status = 'pending', apps_json = excluded.apps_json,
    created_at = excluded.created_at, reviewed_at = NULL
  WHERE research_applications.status = 'rejected' AND research_applications.id = ?
  RETURNING status
`;

function json(value, status = 200, headers = {}) {
  return Response.json(value, { status, headers: {
    "Cache-Control": "private, no-store",
    "X-Content-Type-Options": "nosniff",
    ...headers,
  } });
}

// Match the airport write quota. Increment both keys together, even if one is already over quota.
async function applicationRetryAfter(request, env, owner) {
  const ip = request.headers.get("CF-Connecting-IP")?.trim() ||
    request.headers.get("X-Forwarded-For")?.split(",")[0].trim() || "unknown";
  const now = Math.floor(Date.now() / 1000);
  const start = now - now % 60;
  const { results } = await env.DB.prepare(`
    INSERT INTO write_throttle (bucket, key, window_start, count)
    VALUES ('research_apply', ?, ?, 1), ('research_apply', ?, ?, 1)
    ON CONFLICT(bucket, key) DO UPDATE SET
      count = CASE WHEN write_throttle.window_start = excluded.window_start
                   THEN write_throttle.count + 1 ELSE 1 END,
      window_start = excluded.window_start
    RETURNING count
  `).bind(`principal:${owner}`, start, `ip:${ip}`, start).all();
  return results.some(row => row.count > APPLICATIONS_PER_MINUTE) ? start + 60 - now : 0;
}

async function readApplication(request) {
  const reader = request.body?.getReader();
  if (!reader) return json({ error: "invalid_json" }, 400);
  const decoder = new TextDecoder("utf-8", { fatal: true });
  let bytes = 0;
  let text = "";
  let payload;
  try {
    while (true) {
      const { done, value } = await reader.read();
      if (done) break;
      bytes += value.byteLength;
      if (bytes > MAX_BODY_BYTES) {
        await reader.cancel();
        return json({ error: "payload_too_large" }, 413);
      }
      text += decoder.decode(value, { stream: true });
    }
    payload = JSON.parse(text + decoder.decode());
  } catch {
    return json({ error: "invalid_json" }, 400);
  } finally {
    reader.releaseLock();
  }

  if (payload?.consent !== true) return json({ error: "consent_required" }, 400);
  if (!Array.isArray(payload.apps) || !payload.apps.length || payload.apps.length > MAX_APPS) {
    return json({ error: "invalid_apps" }, 400);
  }
  const seen = new Set();
  const apps = [];
  for (const app of payload.apps) {
    const { packageName, name } = app ?? {};
    if (typeof packageName !== "string" || packageName.length > 255 || !PACKAGE_NAME.test(packageName) ||
        seen.has(packageName) || typeof name !== "string" || !name.trim() || name.length > 512 || name.includes("\0")) {
      return json({ error: "invalid_apps" }, 400);
    }
    seen.add(packageName);
    apps.push({ packageName, name: name.trim() });
  }
  return apps;
}

export async function researchAccess(request, env) {
  const { pathname } = new URL(request.url);
  const applying = pathname === "/api/v1/research-access/apply";
  if (!applying && pathname !== "/api/v1/research-access") return json({ error: "not_found" }, 404);
  if (request.method !== "POST") return json({ error: "method_not_allowed" }, 405, { Allow: "POST" });
  // Pages calls this handler directly, without the Worker's domainOfPath switch.
  if (applying) {
    const disabled = String(env?.EDGE_WRITE_KILL ?? "").toLowerCase().split(/[\s,]+/);
    if (disabled.includes("all") || disabled.includes("airport")) {
      return json({ error: "write_disabled", domain: "airport" }, 503);
    }
  }
  if (!identityConfigured(env) || typeof env.DB?.prepare !== "function" || typeof env.DB?.batch !== "function") {
    return json({ error: "service_unavailable" }, 503);
  }
  try {
    const token = /^Bearer\s+(\S+)$/i.exec(request.headers.get("Authorization") ?? "")?.[1];
    const identity = token && await resolveIdentity(request, env);
    if (!identity) return json({ error: "identity_required" }, 401);
    const owner = identity.userId;
    const fingerprint = await hmacFingerprint(env.IDENTITY_HMAC_SECRET, "token", token);
    const readStatus = () => env.DB.prepare(ACCESS_SQL).bind(fingerprint, owner).first();
    const current = await readStatus();
    if (!applying || (current?.status !== "eligible" && current?.status !== "rejected")) {
      return statusResponse(current);
    }
    if (request.headers.get("Content-Type")?.split(";", 1)[0].trim().toLowerCase() !== "application/json") {
      return json({ error: "unsupported_media_type" }, 415);
    }
    const retryAfter = await applicationRetryAfter(request, env, owner);
    if (retryAfter > 0) {
      return json({ error: "rate_limited", retryAfter }, 429, { "Retry-After": String(retryAfter) });
    }
    const apps = await readApplication(request);
    if (apps instanceof Response) return apps;
    const saved = await env.DB.prepare(APPLY_SQL)
      .bind(crypto.randomUUID(), JSON.stringify(apps), new Date().toISOString(), fingerprint, owner, current.id)
      .first();
    return statusResponse(saved ?? await readStatus());
  } catch {
    // D1 errors can include request details. Never log or reflect any application data.
    return json({ error: "service_unavailable" }, 503);
  }
}

function statusResponse(row) {
  if (!row) return json({ error: "identity_required" }, 401);
  if (row.status === "banned") return json({ error: "banned" }, 403);
  return json({ status: row.status });
}
