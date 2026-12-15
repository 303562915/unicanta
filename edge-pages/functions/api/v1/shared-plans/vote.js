// Cloudflare Pages Function: `/api/v1/shared-plans/vote` —— 分享方案（0029）。
//
// 注意 import 是**五层**（多一级目录）。
import { sharedPlanWrite } from "../../../../../edge/src/shared-plan-write.js";

export async function onRequest(context) {
  const answered = await sharedPlanWrite(context.request, context.env);
  if (answered) return answered;
  return new Response(JSON.stringify({ error: "method_not_allowed" }), {
    status: 405,
    headers: { "Content-Type": "application/json; charset=utf-8", Allow: "POST" },
  });
}
