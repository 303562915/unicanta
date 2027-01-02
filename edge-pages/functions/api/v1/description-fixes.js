// Cloudflare Pages Function: `/api/v1/description-fixes` —— 读写同路：POST 提交修正，GET 读快照投影。
import { readSnapshot } from "../../../../edge/src/snapshot-read.js";
import { submitWrite } from "../../../../edge/src/submit-write.js";

export async function onRequest(context) {
  const submitted = await submitWrite(context.request, context.env);
  if (submitted) return submitted;
  return readSnapshot(context.request, context.env, "descriptionFixes");
}
