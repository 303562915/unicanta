// Cloudflare Pages Function: `/api/v1/package-votes` —— 读写同路：POST 是投票，GET 是快照。
//
// 投票写侧（0010）先试，不接管（GET/HEAD）就照旧走 `package_votes_snapshot` 的公开投影。
import { readSnapshot } from "../../../../edge/src/snapshot-read.js";
import { voteWrite } from "../../../../edge/src/vote-write.js";

export async function onRequest(context) {
  const written = await voteWrite(context.request, context.env);
  if (written) return written;
  return readSnapshot(context.request, context.env, "packageVotes");
}
