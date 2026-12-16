// Cloudflare Pages Function: `/api/v1/level-fixes` —— 读写同路：POST 提一条级别修正（`level_fix_add`），GET/HEAD 是快照。
//
// 写侧先试，不接管（GET/HEAD）就照旧走 `level_fixes_snapshot` 的公开投影。
import { readSnapshot } from "../../../../edge/src/snapshot-read.js";
import { levelfixWrite } from "../../../../edge/src/levelfix-write.js";

export async function onRequest(context) {
  const written = await levelfixWrite(context.request, context.env);
  if (written) return written;
  return readSnapshot(context.request, context.env, "levelFixes");
}
