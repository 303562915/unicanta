// Cloudflare Pages Function: `/api/v1/shared-plans/comment` —— 在清单下发一条评论（0035，要身份）。
//
// 注意 import 是**五层**（比 shared-plans.js 多一级目录）。
//
// 路径是**单数** `comment`：与读口 `/comments` 是两个不同字符串，删了这条写入就 405。
import { sharedPlanWrite } from "../../../../../edge/src/shared-plan-write.js";

export async function onRequest(context) {
  const answered = await sharedPlanWrite(context.request, context.env, context);
  if (answered) return answered;
  return new Response(JSON.stringify({ error: "method_not_allowed" }), {
    status: 405,
    headers: { "Content-Type": "application/json; charset=utf-8", Allow: "POST" },
  });
}
