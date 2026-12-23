// Cloudflare Pages Function: `/api/v1/recommendations` —— 读写同路：POST 提交条目，GET 读快照投影。
//
// 写侧（0023）先试，不接管（GET/HEAD）就照旧走 `recommendations_visible`（投影 + 本机提交）。
import { readSnapshot } from "../../../../edge/src/snapshot-read.js";
import { resolveRecommendationIcon, uploadRecommendationIcon } from "../../../../edge/src/recommend-icon.js";
import { submitWrite } from "../../../../edge/src/submit-write.js";

export async function onRequest(context) {
  const submitted = await submitWrite(context.request, context.env, {
    resolveIcon: resolveRecommendationIcon,
    uploadIcon: uploadRecommendationIcon,
  });
  if (submitted) return submitted;
  return readSnapshot(context.request, context.env, "recommendations");
}
