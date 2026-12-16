// Cloudflare Pages Function: `/api/v1/update-reports` —— POST 上报一次更新诊断。
//
// 为什么需要：Supabase 的 `update_report` 从 2026-12-10 起 402，用户的「检查更新 / 下载 / 安装」
// 失败细节一条都没落库过，群里报「装不上」时没有证据可查。这条是纯写，没有 GET。
import { telemetryWrite } from "../../../../edge/src/telemetry-write.js";

export async function onRequest(context) {
  const answered = await telemetryWrite(context.request, context.env);
  if (answered) return answered;
  // 与 Worker 的最终兜底保持一致：这条没有读侧，GET/HEAD 不应把 undefined 交回 Pages 运行时。
  return new Response(JSON.stringify({ error: "not_implemented", message: "This API route is not implemented." }), {
    status: 501,
    headers: { "Cache-Control": "no-store", "Content-Type": "application/json; charset=utf-8", "X-Content-Type-Options": "nosniff" },
  });
}
