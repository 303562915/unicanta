// Cloudflare Pages Function: `/api/v1/meta` —— 静态元信息（缓存契约 / 版本 / ETag）。
//
// 为什么单独一个文件：Pages 是**文件路由**，`edge/src/index.js` 里那条 `url.pathname === "/api/v1/meta"`
// 只在 Worker 上生效。线上跑 Pages，所以这条从上线起就一直是 404（2026-12-16 由
// `edge-pages/check-routes.mjs` 扫出来的）。实现仍在 `edge/src/index.js` 的 fetch 分支里，
// 这里只按 Pages 的形状转发一次。
import worker from "../../../../edge/src/index.js";

export async function onRequest(context) {
  return worker.fetch(context.request, context.env);
}
