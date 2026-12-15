// Cloudflare Pages Function: `/api/v1/stamps` —— 印章投票（毒瘤/病毒/远控/木马/广告/弹窗）。
//
// 纯写：没有对应的公开投影可读，所以不接管时 405 而不是回落读。
import { contentWrite } from "../../../../edge/src/content-write.js";

export async function onRequest(context) {
  const written = await contentWrite(context.request, context.env);
  if (written) return written;
  return new Response(JSON.stringify({ error: "method_not_allowed" }), {
    status: 405,
    headers: { "Content-Type": "application/json; charset=utf-8", Allow: "POST" },
  });
}
