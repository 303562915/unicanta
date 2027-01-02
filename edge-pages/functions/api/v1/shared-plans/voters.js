// Cloudflare Pages Function: `/api/v1/shared-plans/voters` — shared-set recommendation roster.
import { sharedPlanWrite } from "../../../../../edge/src/shared-plan-write.js";

export async function onRequest(context) {
  const answered = await sharedPlanWrite(context.request, context.env);
  if (answered) return answered;
  return new Response(JSON.stringify({ error: "method_not_allowed" }), {
    status: 405,
    headers: { "Content-Type": "application/json; charset=utf-8", Allow: "POST" },
  });
}
