// Cloudflare Pages Function: `/api/v1/shared-plans/comments` —— 一份清单的评论（0035，匿名可读）。
//
// 注意 import 是**五层**（比 shared-plans.js 多一级目录）。
//
// 为什么这个文件必须存在：客户端请求的是 Pages 入口（`unicanta-edge.pages.dev`），Pages 按**文件名**
// 挂路径，`edge/src/index.js` 那张路由表只在 Worker 上生效。少了它，Worker 那边部署成功、单测全绿，
// 客户端仍然拿到 405 —— 2026-12-16 就踩过一次（见 `edge-pages/check-routes.mjs`）。
import { sharedPlanWrite } from "../../../../../edge/src/shared-plan-write.js";

export async function onRequest(context) {
  const answered = await sharedPlanWrite(context.request, context.env);
  if (answered) return answered;
  return new Response(JSON.stringify({ error: "method_not_allowed" }), {
    status: 405,
    headers: { "Content-Type": "application/json; charset=utf-8", Allow: "POST" },
  });
}
