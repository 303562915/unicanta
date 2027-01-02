// Cloudflare Pages Function: `/api/v1/post-comments` —— POST 回帖，GET 读快照投影。
import { readSnapshot } from "../../../../edge/src/snapshot-read.js";
import { postWrite } from "../../../../edge/src/post-write.js";

export async function onRequest(context) {
  const written = await postWrite(context.request, context.env, context);
  if (written) return written;
  return readSnapshot(context.request, context.env, "postComments");
}
