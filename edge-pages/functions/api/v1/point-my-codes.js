// Cloudflare Pages Function: `/api/v1/point-my-codes` —— 兑换中心（积分账本 / 货架 / 我的码）。
import { pointsWrite } from "../../../../edge/src/points-write.js";

export async function onRequest(context) {
  const answered = await pointsWrite(context.request, context.env);
  if (answered) return answered;
  return new Response(JSON.stringify({ error: "method_not_allowed" }), {
    status: 405,
    headers: { "Content-Type": "application/json; charset=utf-8", Allow: "POST" },
  });
}
