// Cloudflare Pages Function: `/api/v1/posts` —— 读写同路：POST 发帖，GET 读快照投影。
//
// 写侧（0011）先试，不接管（GET/HEAD）就照旧走 `posts_snapshot`。
import { readSnapshot } from "../../../../edge/src/snapshot-read.js";
import { postWrite } from "../../../../edge/src/post-write.js";

export async function onRequest(context) {
  const written = await postWrite(context.request, context.env, context);
  if (written) return written;
  return readSnapshot(context.request, context.env, "posts");
}
