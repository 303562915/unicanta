// Cloudflare Pages Function: `/api/v1/deletion-sync` —— 卸载/冻结清单同步（0028）。
//
// 一人一行、每次全量覆盖；可见性照原文：公开的谁都能读，私密的只有本人带 token 读得到。
import { deletionSyncWrite } from "../../../../edge/src/deletion-sync.js";

export async function onRequest(context) {
  const answered = await deletionSyncWrite(context.request, context.env);
  if (answered) return answered;
  return new Response(JSON.stringify({ error: "method_not_allowed" }), {
    status: 405,
    headers: { "Content-Type": "application/json; charset=utf-8", Allow: "GET, HEAD, POST" },
  });
}
