// Cloudflare Pages Function: `/api/v1/identity-code` —— 设置恢复码（0026）：只存 HMAC 指纹，明文只在内存里。
import { identityCodeWrite } from "../../../../edge/src/identity-code.js";

export async function onRequest(context) {
  const answered = await identityCodeWrite(context.request, context.env);
  if (answered) return answered;
  return new Response(JSON.stringify({ error: "method_not_allowed" }), {
    status: 405,
    headers: { "Content-Type": "application/json; charset=utf-8", Allow: "GET, HEAD, POST, DELETE" },
  });
}
