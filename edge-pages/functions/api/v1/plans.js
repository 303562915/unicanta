// Cloudflare Pages Function: `/api/v1/plans` —— 读写同路：POST 改备注/删方案，GET 读快照投影。
//
// 0025 之后这条路径也能写了，所以写侧先试；不接管（GET/HEAD）就照旧走 `plans_visible`。
import { readSnapshot } from "../../../../edge/src/snapshot-read.js";
import { contentWrite } from "../../../../edge/src/content-write.js";

export async function onRequest(context) {
  const written = await contentWrite(context.request, context.env);
  if (written) return written;
  return readSnapshot(context.request, context.env, "plans");
}
