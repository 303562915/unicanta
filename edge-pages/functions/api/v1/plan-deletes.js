// Cloudflare Pages Function: `/api/v1/plan-deletes` —— 删自己的方案（0025）。
import { contentWrite } from "../../../../edge/src/content-write.js";

export async function onRequest(context) {
  const answered = await contentWrite(context.request, context.env);
  if (answered) return answered;
  return new Response(JSON.stringify({ error: "method_not_allowed" }), {
    status: 405,
    headers: { "Content-Type": "application/json; charset=utf-8", Allow: "GET, HEAD, POST, DELETE" },
  });
}
