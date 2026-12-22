// Cloudflare Pages Function: `/api/v1/description-fix-deletes` —— 撤回 / 删除自己的描述修正。
import { submitWrite } from "../../../../edge/src/submit-write.js";

export async function onRequest(context) {
  const answered = await submitWrite(context.request, context.env);
  if (answered) return answered;
  return new Response(JSON.stringify({ error: "method_not_allowed" }), {
    status: 405,
    headers: { "Content-Type": "application/json; charset=utf-8", Allow: "POST" },
  });
}
