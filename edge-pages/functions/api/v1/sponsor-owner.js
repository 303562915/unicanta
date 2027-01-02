// Cloudflare Pages Function: `/api/v1/sponsor-owner` —— 称号「赞助者」的逐笔明细（只读）。
//
// Pages 是**文件路由**：`edge/src/index.js` 那张路由表只在 Worker 上生效，这里没有同名文件线上
// 就是 404（`edge-pages/check-routes.mjs` 守的正是这条）。
import { readSponsorOwner } from "../../../../edge/src/sponsor-read.js";

export async function onRequest(context) {
  const answered = await readSponsorOwner(context.request, context.env);
  if (answered) return answered;
  return new Response(JSON.stringify({ error: "method_not_allowed" }), {
    status: 405,
    headers: { "Content-Type": "application/json; charset=utf-8", Allow: "GET, HEAD" },
  });
}
