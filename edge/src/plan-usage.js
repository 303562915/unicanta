import { bannedUserId, identityConfigured, resolveIdentity } from "./identity.js";

const PATH = "/api/v1/plan-usage";
const MAX_BODY_BYTES = 8 * 1024;
const MAX_DETAILS = 50;

function json(body, status = 200) {
  return new Response(JSON.stringify(body), {
    status,
    headers: {
      "Cache-Control": "private, no-store",
      "Content-Type": "application/json; charset=utf-8",
      "X-Content-Type-Options": "nosniff",
    },
  });
}

async function readBody(request) {
  try {
    const declared = Number(request.headers.get("content-length") ?? 0);
    if (Number.isFinite(declared) && declared > MAX_BODY_BYTES) return null;
    const text = await request.text();
    if (text.length > MAX_BODY_BYTES) return null;
    const body = JSON.parse(text);
    return body && typeof body === "object" && !Array.isArray(body) ? body : null;
  } catch {
    return null;
  }
}

function validId(value) {
  const text = typeof value === "number" ? String(value) : typeof value === "string" ? value.trim() : "";
  return /^[1-9][0-9]{0,19}$/.test(text) ? text : "";
}

function canonicalUtc(now = Date.now()) {
  const iso = new Date(now).toISOString();
  return `${iso.slice(0, 19)}${iso.slice(19, 23)}000Z`;
}

/** Confirmed plan use plus owner-only adopter details. Identity is always derived from the token header. */
export async function planUsage(request, env = {}) {
  if (request.method !== "POST") return json({ error: "method_not_allowed" }, 405);
  if (!env.DB?.prepare) return json({ error: "service_unavailable" }, 503);
  if (!identityConfigured(env)) return json({ error: "identity_unavailable" }, 503);
  if (!request.headers.get("Content-Type")?.toLowerCase().startsWith("application/json")) {
    return json({ error: "unsupported_media_type" }, 415);
  }
  const body = await readBody(request);
  if (!body || !["record", "summary", "detail"].includes(body.action)) return json({ error: "invalid_request" }, 400);
  const identity = await resolveIdentity(request, env).catch(() => null);
  if (!identity?.userId) return json({ error: "unauthorized" }, 401);
  const userId = String(identity.userId);
  if (await bannedUserId(env, userId)) return json({ error: "banned" }, 403);

  try {
    if (body.action === "record") {
      const planId = validId(body.planId);
      if (!planId) return json({ error: "invalid_plan" }, 400);
      const plan = await env.DB.prepare(
        "SELECT owner FROM plans_visible WHERE id = ? AND coalesce(is_test, 0) = 0",
      ).bind(planId).first();
      if (!plan) return json({ error: "plan_not_found" }, 404);
      if (String(plan.owner ?? "") === userId) return json({ ok: true, recorded: false, reason: "own_plan" });
      const stamp = canonicalUtc();
      await env.DB.prepare(
        `INSERT INTO plan_usage (plan_id, user_id, first_used_at, last_used_at, use_count)
         VALUES (?, ?, ?, ?, 1)
         ON CONFLICT(plan_id, user_id) DO UPDATE SET
           last_used_at = excluded.last_used_at,
           use_count = plan_usage.use_count + 1`,
      ).bind(planId, userId, stamp, stamp).run();
      return json({ ok: true, recorded: true });
    }

    if (body.action === "summary") {
      const result = await env.DB.prepare(
        `SELECT u.plan_id, count(*) AS people
           FROM plan_usage u
           JOIN plans_visible p ON p.id = u.plan_id
          WHERE p.owner = ? AND coalesce(p.is_test, 0) = 0
          GROUP BY u.plan_id`,
      ).bind(userId).all();
      return json({ items: (result?.results ?? []).map((row) => ({ planId: String(row.plan_id), people: Number(row.people ?? 0) })) });
    }

    const planId = validId(body.planId);
    if (!planId) return json({ error: "invalid_plan" }, 400);
    const owned = await env.DB.prepare(
      "SELECT 1 AS present FROM plans_visible WHERE id = ? AND owner = ? AND coalesce(is_test, 0) = 0",
    ).bind(planId, userId).first();
    if (!owned) return json({ error: "plan_not_found" }, 404);
    const offsetValue = Number(body.offset ?? 0);
    if (!Number.isInteger(offsetValue) || offsetValue < 0 || offsetValue > 1_000_000) {
      return json({ error: "invalid_offset" }, 400);
    }
    const totalRow = await env.DB.prepare(
      "SELECT count(*) AS total FROM plan_usage WHERE plan_id = ? AND user_id <> ?",
    ).bind(planId, userId).first();
    const total = Number(totalRow?.total ?? 0);
    const result = await env.DB.prepare(
      `SELECT u.user_id, coalesce(nullif(trim(p.display_name), ''), '匿名用户') AS name,
              coalesce(nullif(trim(m.market_name), ''), nullif(trim(i.model), ''), '') AS device,
              u.last_used_at, u.use_count
         FROM plan_usage u
         LEFT JOIN identity_principal p ON p.user_id = u.user_id
         LEFT JOIN identity_profile i ON i.user_id = u.user_id
         LEFT JOIN identity_device_meta m ON m.user_id = u.user_id
        WHERE u.plan_id = ? AND u.user_id <> ?
        ORDER BY u.last_used_at DESC, u.user_id ASC
        LIMIT ? OFFSET ?`,
    ).bind(planId, userId, MAX_DETAILS, offsetValue).all();
    const items = (result?.results ?? []).map((row) => ({
      name: String(row.name ?? ""),
      device: String(row.device ?? ""),
      lastUsedAt: String(row.last_used_at ?? ""),
      useCount: Number(row.use_count ?? 0),
    }));
    return json({ total, items, offset: offsetValue, hasMore: offsetValue + items.length < total });
  } catch {
    return json({ error: "plan_usage_unavailable" }, 503);
  }
}
