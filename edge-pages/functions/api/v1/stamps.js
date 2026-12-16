// Cloudflare Pages Function: `/api/v1/stamps` —— 印章投票（毒瘤/病毒/远控/木马/广告/弹窗）。
//
// 读写同路：
//   GET  / HEAD ?package=<包名>  ← `stamp_votes_for`，票数 / 盖上的那一枚 / 我投了哪一枚（`readStamps`）
//   POST                          ← `stamp_vote`，盖一枚章（`contentWrite`）
//
// 都不接手（PUT 之类）才 405，`Allow` 把三个动词一起写上。
import { contentWrite, readStamps } from "../../../../edge/src/content-write.js";

export async function onRequest(context) {
  const read = await readStamps(context.request, context.env);
  if (read) return read;
  const written = await contentWrite(context.request, context.env);
  if (written) return written;
  return new Response(JSON.stringify({ error: "method_not_allowed" }), {
    status: 405,
    headers: { "Content-Type": "application/json; charset=utf-8", Allow: "GET, HEAD, POST" },
  });
}
