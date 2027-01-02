// Cloudflare Pages Function: `/api/v1/plan-votes` —— 方案投票 / 撤票。
//
// 只有写：读侧没有这个路径（方案票数跟着 `plans` 快照走）。所以不接管时直接 405，
// 而不是像 `package-votes` 那样继续交给快照读。
import { voteWrite } from "../../../../edge/src/vote-write.js";

export async function onRequest(context) {
  const written = await voteWrite(context.request, context.env);
  if (written) return written;
  return new Response(JSON.stringify({ error: "method_not_allowed" }), {
    status: 405,
    headers: { "Content-Type": "application/json; charset=utf-8", Allow: "POST" },
  });
}
