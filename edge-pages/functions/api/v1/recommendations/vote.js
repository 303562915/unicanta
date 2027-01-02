// Cloudflare Pages Function: `/api/v1/recommendations/vote` —— 推荐条目的认同/反对。
import { voteWrite } from "../../../../../edge/src/vote-write.js";

export async function onRequest(context) {
  const written = await voteWrite(context.request, context.env);
  if (written) return written;
  return new Response(JSON.stringify({ error: "method_not_allowed" }), {
    status: 405,
    headers: { "Content-Type": "application/json; charset=utf-8", Allow: "POST" },
  });
}
