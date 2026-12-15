// Cloudflare Pages Function: `/api/v1/post-comment-deletes` —— 删自己的回帖（0025）。
import { postWrite } from "../../../../edge/src/post-write.js";

export async function onRequest(context) {
  const answered = await postWrite(context.request, context.env);
  if (answered) return answered;
  return new Response(JSON.stringify({ error: "method_not_allowed" }), {
    status: 405,
    headers: { "Content-Type": "application/json; charset=utf-8", Allow: "GET, HEAD, POST, DELETE" },
  });
}
