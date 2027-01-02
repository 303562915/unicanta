// 专用链接只授予科研申请的三项操作；不经过也不放宽统一后台鉴权。
import { json as adminJson, MAX_BODY_BYTES } from "./admin-core.js";
import { actions } from "./admin-modules/research.js";
import { disabledWriteResponse } from "./write-kill.js";

const ROUTES = new Map([
  ["/api/v1/research-review/list", "research-applications"],
  ["/api/v1/research-review/detail", "research-application-detail"],
  ["/api/v1/research-review/review", "research-application-review"],
]);
const WINDOW_SECONDS = 60;
const API_LIMIT = 120;
const AUTH_FAIL_LIMIT = 10;
const THROTTLE_SQL = `
  INSERT INTO write_throttle (bucket, key, window_start, count) VALUES (?, ?, ?, 1)
  ON CONFLICT(bucket, key) DO UPDATE SET
    count = CASE WHEN write_throttle.window_start = excluded.window_start
                 THEN write_throttle.count + 1 ELSE 1 END,
    window_start = excluded.window_start
  RETURNING count
`;

function json(value, status = 200, headers = {}) {
  return adminJson(value, status, { "Cache-Control": "private, no-store", ...headers });
}

function privateResponse(response) {
  const headers = new Headers(response.headers);
  headers.set("Cache-Control", "private, no-store");
  headers.set("Referrer-Policy", "no-referrer");
  headers.set("X-Content-Type-Options", "nosniff");
  return new Response(response.body, { status: response.status, headers });
}

async function sha256(value) {
  const digest = await crypto.subtle.digest("SHA-256", new TextEncoder().encode(value));
  return Array.from(new Uint8Array(digest), byte => byte.toString(16).padStart(2, "0")).join("");
}

function sameDigest(left, right) {
  let difference = 0;
  for (let i = 0; i < 64; i += 1) difference |= left.charCodeAt(i) ^ right.charCodeAt(i);
  return difference === 0;
}

async function hitThrottle(env, bucket, key, limit) {
  const now = Math.floor(Date.now() / 1000);
  const start = now - now % WINDOW_SECONDS;
  const row = await env.DB.prepare(THROTTLE_SQL).bind(bucket, key, start).first();
  if (!Number.isSafeInteger(row?.count) || row.count < 1) throw new Error("unavailable_throttle");
  return row.count > limit ? start + WINDOW_SECONDS - now : 0;
}

function rateLimited(retryAfter) {
  return json({ error: "rate_limited" }, 429, { "Retry-After": String(retryAfter) });
}

async function readPayload(request) {
  const declared = Number(request.headers.get("Content-Length") || 0);
  if (Number.isFinite(declared) && declared > MAX_BODY_BYTES) return json({ error: "payload_too_large" }, 413);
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
      if (bytes > MAX_BODY_BYTES) {
        await reader.cancel().catch(() => {});
        return json({ error: "payload_too_large" }, 413);
      }
      text += decoder.decode(value, { stream: true });
    }
    const payload = JSON.parse(text + decoder.decode());
    if (payload === null || typeof payload !== "object" || Array.isArray(payload)) {
      return json({ error: "invalid_json" }, 400);
    }
    return payload;
  } catch {
    return json({ error: "invalid_json" }, 400);
  } finally {
    reader.releaseLock();
  }
}

export async function researchReview(request, env) {
  const url = new URL(request.url);
  const action = ROUTES.get(url.pathname);
  if (!action) return json({ error: "not_found" }, 404);
  if (request.method !== "POST") return json({ error: "method_not_allowed" }, 405, { Allow: "POST" });
  const origin = request.headers.get("Origin");
  if ((origin !== null && origin !== url.origin) || request.headers.get("Sec-Fetch-Site") === "cross-site") {
    return json({ error: "forbidden_origin" }, 403);
  }
  if (request.headers.get("Content-Type")?.split(";")[0].trim().toLowerCase() !== "application/json") {
    return json({ error: "unsupported_media_type" }, 415);
  }
  const configured = env?.RESEARCH_REVIEW_KEY_SHA256;
  if (typeof configured !== "string" || !/^[0-9a-f]{64}$/i.test(configured)) {
    return json({ error: "review_not_configured" }, 503);
  }
  if (typeof env?.DB?.prepare !== "function" || typeof env.DB.batch !== "function") {
    return json({ error: "service_unavailable" }, 503);
  }

  try {
    // 计数键只保留带作用域的 IP 摘要；链接、能力密钥和应用清单均不进限速/审计记录。
    const ip = (request.headers.get("CF-Connecting-IP") ||
      request.headers.get("X-Forwarded-For")?.split(",")[0] || "unknown").trim();
    const ipDigest = await sha256(`research-review-ip:${ip}`);
    const retryAfter = await hitThrottle(env, "research_review_api", ipDigest, API_LIMIT);
    if (retryAfter) return rateLimited(retryAfter);
    const key = request.headers.get("X-Research-Review-Key");
    const allowed = typeof key === "string" && /^[A-Za-z0-9_-]{43}$/.test(key) &&
      sameDigest(await sha256(key), configured.toLowerCase());
    if (!allowed) {
      const authRetry = await hitThrottle(env, "research_review_auth_fail", ipDigest, AUTH_FAIL_LIMIT);
      return authRetry ? rateLimited(authRetry) : json({ error: "unauthorized" }, 401);
    }

    const payload = await readPayload(request);
    if (payload instanceof Response) return payload;
    if (action === "research-application-review") {
      // Pages 直接调用本模块，写闸在此处统一执行；列表和详情保持只读可用。
      const disabled = disabledWriteResponse(env, "airport");
      if (disabled) return privateResponse(disabled);
    }
    return privateResponse(await actions[action](env, payload, { actor: "research-direct", role: "research-review" }));
  } catch {
    return json({ error: "service_unavailable" }, 503);
  }
}
