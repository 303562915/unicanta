// Cloudflare Pages Function: `/api/v1/identity-code/recover` —— 用恢复码找回身份（0026）。
//
// 注意 import 是**五层**（多一级目录）。口令就是钥匙：这条不带 token 也能成。
import { identityCodeRecover } from "../../../../../edge/src/identity-code.js";

export async function onRequest(context) {
  const answered = await identityCodeRecover(context.request, context.env);
  if (answered) return answered;
  return new Response(JSON.stringify({ error: "method_not_allowed" }), {
    status: 405,
    headers: { "Content-Type": "application/json; charset=utf-8", Allow: "POST" },
  });
}
