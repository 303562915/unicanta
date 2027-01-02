// Cloudflare Pages Function: `/api/v1/point-ledger` —— 我的积分流水（最近 100 条）。
//
// 为什么单独一个文件：Pages 是**文件路由**，`edge/src/index.js` 那张路由表只在 Worker
// （wrangler dev / `unicanta-edge.workers.dev`）上生效；线上用的是 Pages，一条路径必须有一个
// 同名文件，否则新路由会安静地 404 —— 2026-12-16 就是这么漏掉的（`edge-pages/check-routes.mjs`
// 专门查这件事）。
//
// 数据在 D1 的 `points_ledger`（0020）：余额是 `sum(delta)`，这一条给的是那些 delta 本身。
// SQL 与形状都在 `edge/src/points-write.js` 的 `ledgerView`。
// 这条路由要身份（认不出就 401），客户端 `CdkStore.ledger()` 先打这里，非 2xx 再落回
// Supabase 那条 `points_ledger` RPC。
import { pointsWrite } from "../../../../edge/src/points-write.js";

export async function onRequest(context) {
  const answered = await pointsWrite(context.request, context.env);
  if (answered) return answered;
  return new Response(JSON.stringify({ error: "method_not_allowed" }), {
    status: 405,
    headers: { "Content-Type": "application/json; charset=utf-8", Allow: "POST" },
  });
}
