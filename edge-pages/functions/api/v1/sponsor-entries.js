// Cloudflare Pages Function: `/api/v1/sponsor-entries` —— POST 上墙，GET 读快照投影。
import { readSnapshot } from "../../../../edge/src/snapshot-read.js";
import { postWrite } from "../../../../edge/src/post-write.js";

export async function onRequest(context) {
  const written = await postWrite(context.request, context.env);
  if (written) return written;
  return readSnapshot(context.request, context.env, "sponsorEntries");
}
