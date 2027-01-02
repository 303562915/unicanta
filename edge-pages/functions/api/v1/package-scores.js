// Cloudflare Pages Function: `/api/v1/package-scores` —— 全局包分数（`package_scores()`）。
//
// 纯读：GET/HEAD；数据来自 D1 的 `package_scores_snapshot` 投影，由 snapshot-refresh 从
// `public.package_scores()` 灌入。没有身份参数、没有 token / 设备列。
import { readPackageScores } from "../../../../edge/src/snapshot-read.js";

export async function onRequest(context) {
  return readPackageScores(context.request, context.env);
}
