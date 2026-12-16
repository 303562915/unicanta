// Cloudflare Pages Function: `/api/v1/point-my-orders` —— 「我兑换过的」（0032 之后新加）。
//
// 为什么单独一个文件：Pages 是**文件路由**，`edge/src/index.js` 那张路由表只在 Worker
// （wrangler dev / `unicanta-edge.workers.dev`）上生效；线上用的是 Pages，一条路径必须有一个
// 同名文件，否则新路由会安静地 404 —— 2026-12-16 就是这么漏掉的。
//
// 数据没有订单表：D1 里只有 `point_offer_codes`，所以从码池投影（`claimed_by = 我`），
// SQL 与形状都在 `edge/src/points-write.js` 的 `myOrdersView`。
import { pointsWrite } from "../../../../edge/src/points-write.js";

export async function onRequest(context) {
  const answered = await pointsWrite(context.request, context.env);
  if (answered) return answered;
  return new Response(JSON.stringify({ error: "method_not_allowed" }), {
    status: 405,
    headers: { "Content-Type": "application/json; charset=utf-8", Allow: "POST" },
  });
}
