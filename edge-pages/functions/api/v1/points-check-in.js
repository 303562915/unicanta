// Cloudflare Pages Function: `/api/v1/points-check-in` —— 每日签到（+10，按 Asia/Shanghai 换日）。
//
// 没有这条，新用户余额永远是 0 —— 兑换那条路即使全通也只会答「积分不够」。
import { pointsWrite } from "../../../../edge/src/points-write.js";

export async function onRequest(context) {
  const answered = await pointsWrite(context.request, context.env);
  if (answered) return answered;
  return new Response(JSON.stringify({ error: "method_not_allowed" }), {
    status: 405,
    headers: { "Content-Type": "application/json; charset=utf-8", Allow: "POST" },
  });
}
