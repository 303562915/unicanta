// Cloudflare Pages Function: `/api/v1/level-fix-ballots` —— 读写同路：POST 是三维度 ballot 投票，GET 是快照。
//
// 写侧（0013）先试，不接管（GET/HEAD）就照旧走 `level_fix_ballots_snapshot` 的公开投影。
import { readSnapshot } from "../../../../edge/src/snapshot-read.js";
import { levelfixWrite } from "../../../../edge/src/levelfix-write.js";

export async function onRequest(context) {
  const written = await levelfixWrite(context.request, context.env);
  if (written) return written;
  return readSnapshot(context.request, context.env, "levelFixBallots");
}
