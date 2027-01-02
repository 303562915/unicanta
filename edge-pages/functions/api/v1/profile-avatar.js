// Cloudflare Pages Function: `/api/v1/profile-avatar` —— 个人资料 / 关注（0024）。
//
// 读路由同时收 GET（查询串）与 POST（body 别名）：客户端 `rpc()` 只会 POST。
import { profileWrite } from "../../../../edge/src/profile-write.js";

export async function onRequest(context) {
  const answered = await profileWrite(context.request, context.env);
  if (answered) return answered;
  return new Response(JSON.stringify({ error: "method_not_allowed" }), {
    status: 405,
    headers: { "Content-Type": "application/json; charset=utf-8", Allow: "GET, HEAD, POST" },
  });
}
