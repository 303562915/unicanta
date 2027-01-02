// 澎湃更新「讨论」：机型评价 / 系统版本评价（不是社区帖子）。
// 读口匿名可读；写口只认请求头身份，一人对同一目标只保留一条，重复提交即更新。
import { identityConfigured, resolveIdentity } from "./identity.js";

const MAX_BODY_BYTES = 8192;
const MAX_BODY_CHARS = 500;
const MAX_TARGET_CHARS = 120;
const MAX_LABEL_CHARS = 80;
const PAGE_LIMIT = 2000;
const REVIEWS_PER_TARGET = 20;
const WINDOW_SECONDS = 60;
const QUOTA = 20;

const HEADERS = {
  "Cache-Control": "no-store",
  "Content-Type": "application/json; charset=utf-8",
  "X-Content-Type-Options": "nosniff",
};

const THROTTLE_SQL = `
  INSERT INTO write_throttle (bucket, key, window_start, count)
  VALUES (?, ?, ?, 1)
  ON CONFLICT(bucket, key) DO UPDATE SET
    count = CASE WHEN write_throttle.window_start = excluded.window_start
                 THEN write_throttle.count + 1 ELSE 1 END,
    window_start = excluded.window_start
  RETURNING count
`;

const LIST_SQL = `
  SELECT id, target_type, target_key, target_name, rating, body,
         author_id, author_name, device_model, system_name, created_at
    FROM hyperos_reviews
   WHERE target_type = ?
     AND NOT EXISTS (SELECT 1 FROM admin_hyperos_review_moderation m WHERE m.review_id = hyperos_reviews.id AND m.hidden = 1)
   ORDER BY created_at DESC, id DESC
   LIMIT ?
`;

const UPSERT_SQL = `
  INSERT INTO hyperos_reviews (
    target_type, target_key, target_name, rating, body,
    author_id, author_name, device_model, system_name, created_at, updated_at
  ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
  ON CONFLICT(author_id, target_type, target_key) DO UPDATE SET
    target_name = excluded.target_name,
    rating = excluded.rating,
    body = excluded.body,
    author_name = excluded.author_name,
    device_model = excluded.device_model,
    system_name = excluded.system_name,
    updated_at = excluded.updated_at
`;

function json(value, status = 200, extra = {}) {
  return new Response(value === null ? null : JSON.stringify(value), {
    status,
    headers: { ...HEADERS, ...extra },
  });
}

function clip(value, max) {
  return Array.from(String(value ?? "").trim()).slice(0, max).join("");
}

function clientIp(request) {
  const direct = request.headers.get("CF-Connecting-IP");
  if (typeof direct === "string" && direct.trim().length > 0) return direct.trim();
  const forwarded = (request.headers.get("x-forwarded-for") ?? "").split(",")[0].trim();
  return forwarded.length > 0 ? forwarded : "unknown";
}

async function throttle(env, keys, now) {
  const windowStart = Math.floor(now / 1000 / WINDOW_SECONDS) * WINDOW_SECONDS;
  let retryAfter = 0;
  for (const key of keys) {
    const row = await env.DB.prepare(THROTTLE_SQL).bind("hyperos_reviews", key, windowStart).first();
    if (Number(row?.count ?? 0) > QUOTA && retryAfter === 0) {
      retryAfter = Math.max(1, windowStart + WINDOW_SECONDS - Math.floor(now / 1000));
    }
  }
  return retryAfter;
}

async function readReviews(request, env, url) {
  const type = url.searchParams.get("type") || "device";
  if (type !== "device" && type !== "system") return json({ error: "invalid_type" }, 400);
  const rows = await env.DB.prepare(LIST_SQL).bind(type, PAGE_LIMIT).all();
  const groups = new Map();
  for (const row of rows?.results || []) {
    const key = String(row.target_key || "");
    if (!key) continue;
    let group = groups.get(key);
    if (!group) {
      group = {
        targetType: row.target_type,
        targetKey: key,
        targetName: row.target_name || key,
        count: 0,
        ratingSum: 0,
        reviews: [],
      };
      groups.set(key, group);
    }
    group.count++;
    group.ratingSum += Number(row.rating) || 0;
    if (group.reviews.length < REVIEWS_PER_TARGET) {
      group.reviews.push({
        id: row.id,
        rating: Number(row.rating) || 0,
        body: row.body || "",
        authorId: row.author_id || "",
        authorName: row.author_name || "",
        deviceModel: row.device_model || "",
        systemName: row.system_name || "",
        createdAt: row.created_at || "",
      });
    }
  }
  const items = [...groups.values()].map((group) => ({
    targetType: group.targetType,
    targetKey: group.targetKey,
    targetName: group.targetName,
    count: group.count,
    rating: Math.round((group.ratingSum / group.count) * 10) / 10,
    reviews: group.reviews,
  }));
  return json(request.method === "HEAD" ? null : { items });
}

async function writeReview(request, env) {
  const text = await request.text();
  if (text.length > MAX_BODY_BYTES) return json({ error: "body_too_large" }, 413);
  let payload;
  try {
    payload = JSON.parse(text);
  } catch {
    return json({ error: "invalid_json" }, 400);
  }
  if (!payload || typeof payload !== "object" || Array.isArray(payload)) {
    return json({ error: "invalid_json" }, 400);
  }

  const targetType = payload.targetType;
  if (targetType !== "device" && targetType !== "system") return json({ error: "invalid_type" }, 400);
  const targetKey = clip(payload.targetKey, MAX_TARGET_CHARS);
  if (!targetKey) return json({ error: "invalid_target" }, 400);
  const rating = Number(payload.rating);
  if (!Number.isInteger(rating) || rating < 1 || rating > 5) return json({ error: "invalid_rating" }, 400);
  if (payload.body !== undefined && typeof payload.body !== "string") return json({ error: "invalid_body" }, 400);
  const body = clip(payload.body, MAX_BODY_CHARS);

  if (!identityConfigured(env)) return json({ error: "identity_unavailable" }, 503);
  let identity = null;
  try {
    identity = await resolveIdentity(request, env);
  } catch {
    return json({ error: "identity_unavailable" }, 503);
  }
  if (!identity?.userId) return json({ error: "identity_required" }, 401);
  const banned = await env.DB.prepare("SELECT user_id FROM identity_ban WHERE user_id = ?").bind(identity.userId).first();
  if (banned) return json({ error: "banned" }, 403);

  const now = Date.now();
  const retryAfter = await throttle(env, [`principal:${identity.userId}`, `ip:${clientIp(request)}`], now);
  if (retryAfter > 0) {
    return json({ error: "rate_limited", retryAfter }, 429, { "Retry-After": String(retryAfter) });
  }

  const stamp = new Date(now).toISOString();
  await env.DB.prepare(UPSERT_SQL).bind(
    targetType,
    targetKey,
    clip(payload.targetName, MAX_TARGET_CHARS) || targetKey,
    rating,
    body,
    identity.userId,
    clip(identity.displayName, MAX_LABEL_CHARS),
    clip(payload.deviceModel, MAX_LABEL_CHARS),
    clip(payload.systemName, MAX_LABEL_CHARS),
    stamp,
    stamp,
  ).run();
  return json({ ok: true });
}

/** GET/POST /api/v1/hyperos-reviews — 机型 / 系统版本评价列表与提交。 */
export async function hyperosReviews(request, env = {}) {
  if (!env.DB?.prepare) return json({ error: "not_ready" }, 503);
  const url = new URL(request.url);
  if (request.method === "GET" || request.method === "HEAD") return readReviews(request, env, url);
  if (request.method === "POST") return writeReview(request, env);
  return json({ error: "method_not_allowed" }, 405, { Allow: "GET, HEAD, POST" });
}
