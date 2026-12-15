// Cloudflare Pages Function: `/api/v1/plan-submits` —— 提交一份方案（走 upload-challenge 的 nonce）。
import { contentWrite } from "../../../../edge/src/content-write.js";

export async function onRequest(context) {
  const written = await contentWrite(context.request, context.env);
  if (written) return written;
  return new Response(JSON.stringify({ error: "method_not_allowed" }), {
    status: 405,
    headers: { "Content-Type": "application/json; charset=utf-8", Allow: "POST" },
  });
}
