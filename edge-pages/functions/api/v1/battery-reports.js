// Cloudflare Pages Function: `/api/v1/battery-reports` —— 电池健康上报（POST）与历史（GET）。
//
// Pages 是文件路由：`edge/src/index.js` 那张路由表只在 Worker 域名下生效，线上跑的是这个文件。
import { batteryHealth } from "../../../../edge/src/battery-health.js";

export async function onRequest(context) {
  const answered = await batteryHealth(context.request, context.env);
  if (answered) return answered;
  return new Response(JSON.stringify({ error: "not_implemented" }), {
    status: 501,
    headers: { "Content-Type": "application/json; charset=utf-8", "Cache-Control": "no-store" },
  });
}
