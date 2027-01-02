// Cloudflare Pages Function: `/api/v1/banned-identities` —— 社区公开封禁名单（`banned_identities()`）。
//
// 纯读：GET/HEAD 才接手，别的动词一律 405（`Allow: GET, HEAD`）。
// 列表本身是匿名公开数据（`user_id / reason / created_at`，没有 token / device_key / 指纹），
// 所以允许短缓存：客户端自己也缓存 10 分钟（`BannedUsers`）。
import { readBannedIdentities } from "../../../../edge/src/profile-write.js";

const ALLOW = "GET, HEAD";
const HEADERS = {
  "Cache-Control": "public, max-age=60",
  "Content-Type": "application/json; charset=utf-8",
  "X-Content-Type-Options": "nosniff",
};

export async function onRequest(context) {
  const { request, env } = context;
  if (request.method !== "GET" && request.method !== "HEAD") {
    return new Response(JSON.stringify({ error: "method_not_allowed" }), {
      status: 405,
      headers: { ...HEADERS, "Cache-Control": "no-store", Allow: ALLOW },
    });
  }
  // null = 这一轮没拿到（没有 D1 / 0005 还没应用）：503 让客户端回落 RPC，并继续用手上那份名单。
  const rows = await readBannedIdentities(env);
  if (rows === null) {
    return new Response(JSON.stringify({ error: "service_unavailable" }), {
      status: 503,
      headers: { ...HEADERS, "Cache-Control": "no-store" },
    });
  }
  return new Response(request.method === "HEAD" ? null : JSON.stringify(rows), {
    status: 200,
    headers: HEADERS,
  });
}
