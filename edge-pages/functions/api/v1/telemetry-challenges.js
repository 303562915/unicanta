// Cloudflare Pages Function: `/api/v1/telemetry-challenges` —— 诊断遥测（0027）。全部匿名，不收任何凭据。
import { telemetryExtraWrite } from "../../../../edge/src/telemetry-extra.js";

export async function onRequest(context) {
  const answered = await telemetryExtraWrite(context.request, context.env);
  if (answered) return answered;
  return new Response(JSON.stringify({ error: "method_not_allowed" }), {
    status: 405,
    headers: { "Content-Type": "application/json; charset=utf-8", Allow: "POST" },
  });
}
