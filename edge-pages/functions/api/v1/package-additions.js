// Cloudflare Pages Function: `/api/v1/package-additions` —— 读写同路：POST 上报一个缺包，GET 读快照投影。
//
// 写侧（0014）先试，不接管（GET/HEAD）就照旧走 `package_additions_snapshot`。
import { readSnapshot } from "../../../../edge/src/snapshot-read.js";
import { contentWrite } from "../../../../edge/src/content-write.js";

export async function onRequest(context) {
  const written = await contentWrite(context.request, context.env);
  if (written) return written;
  return readSnapshot(context.request, context.env, "packageAdditions");
}
