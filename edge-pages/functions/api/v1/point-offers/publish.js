// Cloudflare Pages Function: `/api/v1/point-offers/publish` —— 兑换中心（发布兑换码 / 兑换）。
//
// 注意 import 是**五层**（比平铺的那些多一层，因为这里多一级目录）。
import { pointsWrite } from "../../../../../edge/src/points-write.js";

export async function onRequest(context) {
  const answered = await pointsWrite(context.request, context.env);
  if (answered) return answered;
  return new Response(JSON.stringify({ error: "method_not_allowed" }), {
    status: 405,
    headers: { "Content-Type": "application/json; charset=utf-8", Allow: "POST" },
  });
}
