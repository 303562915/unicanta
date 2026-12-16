// Cloudflare Pages Function: `/api/v1/sponsor-entries/hide` —— 赞助墙（0029 之后补的两条边缘落点）。
//
// 注意 import 是**五层**（比 `sponsor-entries.js` 多一级）。
import { postWrite } from "../../../../../edge/src/post-write.js";

export async function onRequest(context) {
  const answered = await postWrite(context.request, context.env);
  if (answered) return answered;
  return new Response(JSON.stringify({ error: "method_not_allowed" }), {
    status: 405,
    headers: { "Content-Type": "application/json; charset=utf-8", Allow: "POST" },
  });
}
