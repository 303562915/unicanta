import { hmacFingerprint, identityConfigured, resolveIdentity } from "./identity.js";

const PATH = "/api/v1/research-access";
const MAX_BODY_BYTES = 1024 * 1024;
const MAX_REFERRAL_BODY_BYTES = 4096;
const MAX_APPS = 5000;
const REQUESTS_PER_MINUTE = 6;
const INVITE_REWARD_POINTS = 50;
const AMBASSADOR_THRESHOLD = 5;
const PACKAGE_NAME = /^[A-Za-z][A-Za-z0-9_]*(\.[A-Za-z0-9_]+)+$/;

// A known credential ban covers the whole account, including requests using another token.
// Plaintext credentials never enter the access or referral tables.
function bannedSql(owner) {
  return `EXISTS (SELECT 1 FROM identity_ban WHERE user_id = ${owner}) OR EXISTS (
    SELECT 1 FROM identity_credential_fingerprint c
    JOIN identity_ban_fingerprint b ON b.fingerprint = c.fingerprint WHERE c.user_id = ${owner}
  )`;
}

// The ledger is authoritative even if the derived points_checkins write failed. The check-in ref
// records the Shanghai day; older imports may only have a UTC timestamp. Balance includes spending.
function automaticSql(owner) {
  return `EXISTS (SELECT 1 FROM research_referrals WHERE invitee = ${owner})
    OR (SELECT coalesce(sum(delta), 0) FROM points_ledger WHERE user_id = ${owner}) >= 30
    OR (SELECT count(DISTINCT
      coalesce(CASE WHEN ref GLOB 'checkin:*:????-??-??' THEN date(substr(ref, -10)) END,
               date(substr(created_at, 1, 19), '+8 hours'))
    ) FROM points_ledger WHERE user_id = ${owner} AND reason = 'check_in') >= 3`;
}

function qualifiedSql(owner) {
  return `EXISTS (SELECT 1 FROM research_applications WHERE owner = ${owner} AND status = 'approved')
    OR (${automaticSql(owner)})`;
}

// Only the email-account verification flow writes this table. Legacy notification addresses in
// user_emails are intentionally insufficient. profile-email already exposes loginEnabled/loginEmail.
function verifiedEmailSql(owner) {
  return `EXISTS (SELECT 1 FROM user_email_accounts WHERE user_id = ${owner} AND trim(email) <> '')`;
}

// Recheck the exact token/owner pair inside writes: an upload can race an account switch or ban.
const ACCOUNT_SQL = `
  SELECT f.user_id AS owner, (${bannedSql("f.user_id")}) AS banned
    FROM identity_credential_fingerprint f
   WHERE f.fingerprint = ? AND f.kind = 'token' AND f.user_id = ?
`;

const ACCESS_SQL = `
  SELECT state.*,
         CASE WHEN banned THEN 'banned'
              WHEN application_status = 'approved' OR automatic THEN 'approved'
              WHEN application_status IN ('pending', 'rejected') THEN application_status
              ELSE 'locked' END AS status
    FROM (
      SELECT account.*, a.id, a.status AS application_status, (${automaticSql("account.owner")}) AS automatic
        FROM (${ACCOUNT_SQL}) account
        LEFT JOIN research_applications a ON a.owner = account.owner
    ) state
`;

const APPROVE_PENDING_SQL = `
  UPDATE research_applications SET status = 'approved', apps_json = NULL, reviewed_at = ?
   WHERE id = ? AND owner = ? AND status = 'pending' AND EXISTS (
     SELECT 1 FROM (${ACCOUNT_SQL}) account WHERE NOT account.banned AND (${automaticSql("account.owner")})
   )
`;

// Only replace the specific rejection observed at request start. A duplicate/slow submission may
// neither replace a newer application nor collect the inventory of an already qualified user.
const APPLY_SQL = `
  INSERT INTO research_applications (id, owner, apps_json, created_at)
  SELECT ?, account.owner, ?, ? FROM (${ACCOUNT_SQL}) account
   WHERE NOT account.banned AND (${verifiedEmailSql("account.owner")}) AND NOT (${qualifiedSql("account.owner")})
  ON CONFLICT(owner) DO UPDATE SET
    id = excluded.id, status = 'pending', apps_json = excluded.apps_json,
    created_at = excluded.created_at, reviewed_at = NULL
  WHERE research_applications.status = 'rejected' AND research_applications.id = ?
`;

const CREATE_INVITE_SQL = `
  INSERT INTO research_invite_codes (owner, code, created_at)
  SELECT account.owner, ?, ? FROM (${ACCOUNT_SQL}) account
   WHERE NOT account.banned AND (${qualifiedSql("account.owner")})
  ON CONFLICT(owner) DO NOTHING
`;

const INVITE_INFO_SQL = `
  SELECT access.*, CASE WHEN access.status = 'approved' THEN c.code ELSE NULL END AS code,
         (SELECT count(*) FROM research_referrals WHERE inviter = access.owner) AS invite_count,
         EXISTS (SELECT 1 FROM research_referrals WHERE invitee = access.owner) AS redeemed
    FROM (${ACCESS_SQL}) access LEFT JOIN research_invite_codes c ON c.owner = access.owner
`;

// This INSERT and 0149's reward/title trigger form one SQLite statement transaction. A failed
// grant aborts the relation too. The invitee primary key and unique ledger ref make retries and
// competing codes safe without compensating writes or client-supplied rewards/counts.
const REDEEM_SQL = `
  INSERT INTO research_referrals (invitee, inviter, code, redeemed_at)
  SELECT account.owner, c.owner, c.code, ?
    FROM (${ACCOUNT_SQL}) account JOIN research_invite_codes c ON c.code = ?
   WHERE NOT account.banned AND c.owner <> account.owner
     AND NOT (${bannedSql("c.owner")}) AND (${qualifiedSql("c.owner")})
     AND EXISTS (SELECT 1 FROM identity_credential_fingerprint WHERE user_id = c.owner AND kind = 'token')
  ON CONFLICT(invitee) DO NOTHING
`;

function json(value, status = 200, headers = {}) {
  return Response.json(value, { status, headers: {
    "Cache-Control": "private, no-store",
    "X-Content-Type-Options": "nosniff",
    ...headers,
  } });
}

function canonicalUtc() {
  return new Date().toISOString().replace("Z", "000Z");
}

async function retryAfter(request, env, owner, action) {
  const ip = request.headers.get("CF-Connecting-IP")?.trim() ||
    request.headers.get("X-Forwarded-For")?.split(",")[0].trim() || "unknown";
  const now = Math.floor(Date.now() / 1000);
  const start = now - now % 60;
  const { results } = await env.DB.prepare(`
    INSERT INTO write_throttle (bucket, key, window_start, count)
    VALUES (?, ?, ?, 1), (?, ?, ?, 1)
    ON CONFLICT(bucket, key) DO UPDATE SET
      count = CASE WHEN write_throttle.window_start = excluded.window_start
                   THEN write_throttle.count + 1 ELSE 1 END,
      window_start = excluded.window_start
    RETURNING count
  `).bind(`research_${action}`, `principal:${owner}`, start, `research_${action}`, `ip:${ip}`, start).all();
  return results.some(row => row.count > REQUESTS_PER_MINUTE) ? start + 60 - now : 0;
}

async function readJson(request, maxBytes) {
  const reader = request.body?.getReader();
  if (!reader) return json({ error: "invalid_json" }, 400);
  const decoder = new TextDecoder("utf-8", { fatal: true });
  let bytes = 0;
  let text = "";
  try {
    while (true) {
      const { done, value } = await reader.read();
      if (done) break;
      bytes += value.byteLength;
      if (bytes > maxBytes) {
        await reader.cancel();
        return json({ error: "payload_too_large" }, 413);
      }
      text += decoder.decode(value, { stream: true });
    }
    return JSON.parse(text + decoder.decode());
  } catch {
    return json({ error: "invalid_json" }, 400);
  } finally {
    reader.releaseLock();
  }
}

function applicationApps(payload) {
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

function statusResponse(row) {
  if (!row) return json({ error: "identity_required" }, 401);
  if (row.status === "banned") return json({ error: "banned" }, 403);
  return json({ status: row.status });
}

function randomCode() {
  const bytes = crypto.getRandomValues(new Uint8Array(24));
  return btoa(String.fromCharCode(...bytes)).replace(/\+/g, "-").replace(/\//g, "_");
}

export async function researchAccess(request, env) {
  const { pathname } = new URL(request.url);
  const action = pathname === PATH ? "status" : pathname.startsWith(`${PATH}/`) ? pathname.slice(PATH.length + 1) : "";
  if (!["status", "apply", "invite", "redeem"].includes(action)) return json({ error: "not_found" }, 404);
  if (request.method !== "POST") return json({ error: "method_not_allowed" }, 405, { Allow: "POST" });
  // Pages calls this handler directly, without the Worker's domainOfPath switch.
  const disabled = String(env?.EDGE_WRITE_KILL ?? "").toLowerCase().split(/[\s,]+/);
  const writeDisabled = disabled.includes("all") || disabled.includes("airport");
  if (action !== "status" && writeDisabled) {
    return json({ error: "write_disabled", domain: "airport" }, 503);
  }
  if (!identityConfigured(env) || typeof env.DB?.prepare !== "function" || typeof env.DB?.batch !== "function") {
    return json({ error: "service_unavailable" }, 503);
  }
  try {
    const token = /^Bearer\s+(\S+)$/i.exec(request.headers.get("Authorization") ?? "")?.[1];
    const identity = token && await resolveIdentity(request, env);
    if (!identity) return json({ error: "identity_required" }, 401);
    const owner = String(identity.userId);
    const fingerprint = await hmacFingerprint(env.IDENTITY_HMAC_SECRET, "token", token);
    const readStatus = async () => {
      let row = await env.DB.prepare(ACCESS_SQL).bind(fingerprint, owner).first();
      if (!writeDisabled && row?.status === "approved" && row.application_status === "pending" && row.automatic) {
        await env.DB.prepare(APPROVE_PENDING_SQL).bind(canonicalUtc(), row.id, owner, fingerprint, owner).run();
        row = await env.DB.prepare(ACCESS_SQL).bind(fingerprint, owner).first();
      }
      return row;
    };
    const hasVerifiedEmail = async () => Boolean(await env.DB.prepare(
      "SELECT 1 AS verified FROM user_email_accounts WHERE user_id = ? AND trim(email) <> ''",
    ).bind(owner).first());
    const current = await readStatus();
    if (!current || current.status === "banned" || action === "status") return statusResponse(current);
    if (action === "apply" && !["locked", "rejected"].includes(current.status)) return statusResponse(current);
    if (action === "apply" && !await hasVerifiedEmail()) return json({ error: "verified_email_required" }, 409);
    if (request.headers.get("Content-Type")?.split(";", 1)[0].trim().toLowerCase() !== "application/json") {
      return json({ error: "unsupported_media_type" }, 415);
    }
    const wait = await retryAfter(request, env, owner, action);
    if (wait > 0) return json({ error: "rate_limited", retryAfter: wait }, 429, { "Retry-After": String(wait) });
    const payload = await readJson(request, action === "apply" ? MAX_BODY_BYTES : MAX_REFERRAL_BODY_BYTES);
    if (payload instanceof Response) return payload;

    if (action === "apply") {
      const apps = applicationApps(payload);
      if (apps instanceof Response) return apps;
      await env.DB.prepare(APPLY_SQL)
        .bind(crypto.randomUUID(), JSON.stringify(apps), canonicalUtc(), fingerprint, owner, current.id).run();
      const latest = await readStatus();
      if (latest && ["locked", "rejected"].includes(latest.status) && !await hasVerifiedEmail()) {
        return json({ error: "verified_email_required" }, 409);
      }
      return statusResponse(latest);
    }
    if (!payload || typeof payload !== "object" || Array.isArray(payload)) return json({ error: "invalid_json" }, 400);

    if (action === "invite") {
      await env.DB.prepare(CREATE_INVITE_SQL).bind(randomCode(), canonicalUtc(), fingerprint, owner).run();
      const row = await env.DB.prepare(INVITE_INFO_SQL).bind(fingerprint, owner).first();
      if (!row || row.status === "banned") return statusResponse(row);
      return json({
        code: row.code ?? null, invite_count: Number(row.invite_count), reward_points: INVITE_REWARD_POINTS,
        ambassador_threshold: AMBASSADOR_THRESHOLD, redeemed: Boolean(row.redeemed), can_invite: row.status === "approved",
      });
    }

    const code = typeof payload.code === "string" ? payload.code.trim() : "";
    if (!/^[A-Za-z0-9_-]{1,64}$/.test(code)) return json({ error: "invalid_invite_code" }, 400);
    await env.DB.prepare(REDEEM_SQL).bind(canonicalUtc(), fingerprint, owner, code).run();
    const latest = await readStatus();
    if (!latest || latest.status === "banned") return statusResponse(latest);
    const redeemed = await env.DB.prepare("SELECT code FROM research_referrals WHERE invitee = ?").bind(owner).first();
    if (redeemed) {
      if (redeemed.code !== code) return json({ error: "already_redeemed" }, 409);
      return statusResponse(latest);
    }
    const inviter = await env.DB.prepare("SELECT owner FROM research_invite_codes WHERE code = ?").bind(code).first();
    return json({ error: inviter?.owner === owner ? "self_invite" : "invalid_invite_code" }, 400);
  } catch {
    // D1 errors may contain request details. Never log or reflect inventories, codes or credentials.
    return json({ error: "service_unavailable" }, 503);
  }
}
