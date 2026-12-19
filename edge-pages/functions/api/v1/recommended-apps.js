// Cloudflare Pages Function: `/api/v1/recommended-apps` —— 公开只读的 D1 推荐目录。
import { readRecommendedApps } from "../../../../edge/src/recommended-apps.js";

export async function onRequest(context) {
  return readRecommendedApps(context.request, context.env);
}
