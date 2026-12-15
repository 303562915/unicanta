// Cloudflare Pages Function: `/api/v1/upload-challenge` —— 发一个一次性 nonce 给 plan-submit 用。
import { contentWrite } from "../../../../edge/src/content-write.js";

export async function onRequest(context) {
  const written = await contentWrite(context.request, context.env);
  if (written) return written;
  return new Response(JSON.stringify({ error: "method_not_allowed" }), {
    status: 405,
    headers: { "Content-Type": "application/json; charset=utf-8", Allow: "POST" },
  });
}
