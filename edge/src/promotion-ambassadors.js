import { identityConfigured, resolveIdentity } from "./identity.js";

const PATH = "/api/v1/promotion-ambassadors";
const PLATFORM_RULES = Object.freeze({
  coolapk: [
    { level: 1, views: 10000, favorites: 50, likes: 30 },
    { level: 2, views: 20000, favorites: 100, likes: 60 },
    { level: 3, views: 30000, favorites: 150, likes: 90 },
  ],
  bilibili: [
    { level: 1, views: 5000, favorites: 30, likes: 30 },
    { level: 2, views: 10000, favorites: 60, likes: 60 },
    { level: 3, views: 15000, favorites: 90, likes: 90 },
  ],
  douyin: [
    { level: 1, views: 10000, favorites: 30, likes: 30 },
    { level: 2, views: 20000, favorites: 60, likes: 60 },
    { level: 3, views: 30000, favorites: 90, likes: 90 },
  ],
  other: [
    { level: 1, views: 10000, favorites: 30, likes: 30 },
    { level: 2, views: 20000, favorites: 60, likes: 60 },
    { level: 3, views: 30000, favorites: 90, likes: 90 },
  ],
});
const PLATFORM = new Set(Object.keys(PLATFORM_RULES));
const MAX_BODY_BYTES = 4096;
const WINDOW_SECONDS = 60;
const MAX_SUBMISSIONS_PER_WINDOW = 10;
const THROTTLE_SQL = `
  INSERT INTO write_throttle (bucket, key, window_start, count)
  VALUES (?, ?, ?, 1)
  ON CONFLICT(bucket, key) DO UPDATE SET
    count = CASE WHEN write_throttle.window_start = excluded.window_start
                 THEN write_throttle.count + 1 ELSE 1 END,
    window_start = excluded.window_start
  RETURNING count
`;
const HEADERS = {
  "Cache-Control": "private, no-store",
  "Content-Type": "application/json; charset=utf-8",
  "X-Content-Type-Options": "nosniff",
};

function json(value, status = 200, headers = {}) {
  return new Response(JSON.stringify(value), { status, headers: { ...HEADERS, ...headers } });
}

function canonicalUtc() {
  const iso = new Date().toISOString();
  return `${iso.slice(0, 19)}${iso.slice(19, 23)}000Z`;
}

async function identityOf(request, env) {
  if (!identityConfigured(env)) return null;
  return resolveIdentity(request, env);
}

async function bodyOf(request) {
  try {
    const text = await request.text();
    if (new TextEncoder().encode(text).length > MAX_BODY_BYTES) return null;
    const value = JSON.parse(text);
    return value && typeof value === "object" && !Array.isArray(value) ? value : null;
  } catch { return null; }
}

function httpUrl(value) {
  if (typeof value !== "string") return null;
  const text = value.trim();
  if (text.length < 8 || text.length > 500 || !/^https?:\/\//i.test(text) || /[\u0000-\u0020\u007f]/.test(text)) return null;
  try {
    const url = new URL(text);
    return (url.protocol === "https:" || url.protocol === "http:") && url.hostname && !url.username && !url.password
      ? text : null;
  } catch { return null; }
}

function bestLevel(platform, counts) {
  let best = 0;
  for (const rule of PLATFORM_RULES[platform]) {
    const viewsMeet = counts.views > rule.views;
    const engagementMeet = counts.favorites > rule.favorites || counts.likes > rule.likes;
    if (viewsMeet || engagementMeet) best = rule.level;
  }
  return best;
}

function validCounts(payload) {
  const counts = {};
  for (const key of ["views", "favorites", "likes"]) {
    const value = payload[key] === undefined ? 0 : payload[key];
    if (!Number.isSafeInteger(value) || value < 0 || value > 2_000_000_000) return null;
    counts[key] = value;
  }
  return counts;
}

function mapClaim(row) {
  return {
    id: String(row.id), owner: String(row.owner), name: String(row.name ?? ""), platform: row.platform,
    post_url: row.post_url, evidence_url: row.evidence_url, views: Number(row.views ?? 0),
    favorites: Number(row.favorites ?? 0), likes: Number(row.likes ?? 0), note: row.note ?? "",
    status: row.status, requested_level: Number(row.requested_level),
    reviewed_level: row.reviewed_level == null ? null : Number(row.reviewed_level),
    review_note: row.review_note ?? "", created_at: row.created_at, reviewed_at: row.reviewed_at ?? null,
  };
}

async function submissionLimit(env, userId, now) {
  const windowStart = Math.floor(now / 1000 / WINDOW_SECONDS) * WINDOW_SECONDS;
  const row = await env.DB.prepare(THROTTLE_SQL)
    .bind("promotion_ambassador_submit", `principal:${userId}`, windowStart).first();
  const count = Number(row?.count);
  if (!Number.isSafeInteger(count) || count < 1) throw new Error("throttle_unavailable");
  if (count <= MAX_SUBMISSIONS_PER_WINDOW) return null;
  const retryAfter = Math.max(1, windowStart + WINDOW_SECONDS - Math.floor(now / 1000));
  return json({ error: "rate_limited", retryAfter }, 429, { "Retry-After": String(retryAfter) });
}

async function submit(request, env, identity) {
  const payload = await bodyOf(request);
  if (!payload) return json({ error: "invalid_json" }, 400);
  const postUrl = httpUrl(payload.post_url);
  const evidenceUrl = httpUrl(payload.evidence_url);
  if (!PLATFORM.has(payload.platform) || !postUrl || !evidenceUrl) {
    return json({ error: "invalid_material" }, 400);
  }
  const counts = validCounts(payload);
  if (!counts) return json({ error: "invalid_counts" }, 400);
  if (payload.note !== undefined && typeof payload.note !== "string") return json({ error: "invalid_note" }, 400);
  const note = String(payload.note ?? "").trim();
  if (note.length > 500) return json({ error: "invalid_note" }, 400);
  const requestedLevel = bestLevel(payload.platform, counts);
  if (requestedLevel === 0) return json({ error: "threshold_not_met" }, 422);
  try {
    const prior = await env.DB.prepare(
      "SELECT id FROM promotion_ambassador_claims WHERE owner = ? AND post_url = ? AND status = 'pending'",
    ).bind(String(identity.userId), postUrl).first();
    if (prior) return json({ error: "already_pending", id: String(prior.id) }, 409);
    // Spend one slot per eligible new submission; reads and pending retries do not
    // consume another slot. A stable principal also covers rotated tokens and IPs.
    const limited = await submissionLimit(env, String(identity.userId), Date.now());
    if (limited) return limited;
    const result = await env.DB.prepare(
      `INSERT INTO promotion_ambassador_claims (owner, platform, post_url, evidence_url, views, favorites, likes, note, requested_level, created_at)
       VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)`,
    ).bind(String(identity.userId), payload.platform, postUrl, evidenceUrl, counts.views, counts.favorites, counts.likes, note, requestedLevel, canonicalUtc()).run();
    return json({ ok: true, id: String(result.meta?.last_row_id ?? ""), owner: String(identity.userId), status: "pending", requested_level: requestedLevel }, 201);
  } catch {
    const duplicate = await env.DB.prepare(
      "SELECT id FROM promotion_ambassador_claims WHERE owner = ? AND post_url = ? AND status = 'pending'",
    ).bind(String(identity.userId), postUrl).first().catch(() => null);
    if (duplicate) return json({ error: "already_pending", id: String(duplicate.id) }, 409);
    return json({ error: "data_unavailable" }, 503);
  }
}

async function readMine(request, env, identity) {
  const url = new URL(request.url);
  if ([...url.searchParams.keys()].length > 0) return json({ error: "invalid_query" }, 400);
  const owner = String(identity?.userId ?? "");
  try {
    const rows = owner ? await env.DB.prepare(
      `SELECT c.id, c.owner, coalesce(i.display_name, '') AS name, c.platform, c.post_url, c.evidence_url,
              c.views, c.favorites, c.likes, c.note, c.status, c.requested_level,
              c.reviewed_level, c.review_note, c.created_at, c.reviewed_at
         FROM promotion_ambassador_claims c LEFT JOIN identity_principal i ON i.user_id = c.owner
        WHERE c.owner = ? ORDER BY c.created_at DESC, c.id DESC LIMIT 50`,
    ).bind(owner).all() : { results: [] };
    const approved = await env.DB.prepare(
      `WITH grouped AS (
         SELECT c.owner, coalesce(i.display_name, '') AS name, max(c.reviewed_level) AS level,
                count(DISTINCT c.post_url) AS approved_count, max(c.reviewed_at) AS last_granted_at
           FROM promotion_ambassador_claims c LEFT JOIN identity_principal i ON i.user_id = c.owner
          WHERE c.status = 'approved' GROUP BY c.owner
       ), ranked AS (
         SELECT grouped.*, row_number() OVER (
           ORDER BY level DESC, approved_count DESC, last_granted_at DESC, owner
         ) AS rank FROM grouped
       )
       SELECT owner, name, level, approved_count, last_granted_at, rank FROM ranked
        WHERE rank <= 100 OR owner = ? ORDER BY rank`,
    ).bind(owner).all();
    const leaderboard = (approved.results ?? []).map((row) => ({
      rank: Number(row.rank ?? 0), owner: String(row.owner), name: String(row.name ?? ""), level: Number(row.level ?? 0),
      approved_count: Number(row.approved_count ?? 0), granted_at: String(row.last_granted_at ?? ""),
    }));
    const me = owner ? leaderboard.find((entry) => entry.owner === owner) ?? null : null;
    const recent = await env.DB.prepare(
      `SELECT c.owner, coalesce(i.display_name, '') AS name, c.reviewed_level AS level,
              c.reviewed_at AS granted_at, c.id AS claim_id
         FROM promotion_ambassador_claims c LEFT JOIN identity_principal i ON i.user_id = c.owner
        WHERE c.status = 'approved' ORDER BY c.reviewed_at DESC, c.id DESC LIMIT 20`,
    ).all();
    return json({
      items: (rows.results ?? []).map(mapClaim), leaderboard, me,
      recent_grants: (recent.results ?? []).map((row) => ({
        claim_id: String(row.claim_id), owner: String(row.owner), name: String(row.name ?? ""), level: Number(row.level ?? 0),
        granted_at: String(row.granted_at ?? ""),
      })),
      rules: PLATFORM_RULES,
    });
  } catch { return json({ error: "data_unavailable" }, 503); }
}

export async function promotionAmbassadors(request, env) {
  const url = new URL(request.url);
  if (url.pathname !== PATH) return null;
  if (request.method !== "GET" && request.method !== "POST") return json({ error: "method_not_allowed" }, 405, { Allow: "GET, POST" });
  if (!env || typeof env.DB?.prepare !== "function" || typeof env.DB?.batch !== "function") return json({ error: "service_unavailable" }, 503);
  if (request.method === "POST" && !identityConfigured(env)) return json({ error: "service_unavailable" }, 503);
  let identity;
  try { identity = await identityOf(request, env); } catch { return json({ error: "service_unavailable" }, 503); }
  if (!identity && request.method === "POST") return json({ error: "identity_required" }, 401);
  if (identity) {
    try {
      const userBan = await env.DB.prepare("SELECT user_id FROM identity_ban WHERE user_id = ?")
        .bind(String(identity.userId)).first();
      if (userBan) return json({ error: "banned" }, 403);
      const fingerprintBan = await env.DB.prepare(
        `SELECT b.fingerprint FROM identity_ban_fingerprint b
          JOIN identity_credential_fingerprint c ON c.fingerprint = b.fingerprint
         WHERE c.user_id = ? LIMIT 1`,
      ).bind(String(identity.userId)).first();
      if (fingerprintBan) return json({ error: "banned" }, 403);
    } catch {
      return json({ error: "service_unavailable" }, 503);
    }
  }
  return request.method === "GET" ? readMine(request, env, identity) : submit(request, env, identity);
}
