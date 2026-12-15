// Cloudflare Pages Function: `/api/v1/description-fixes/vote` —— 描述修正的认同/反对。
//
// 挂在 `description-fixes.js` 下面做子路径，是因为 Pages Function 按文件名挂路径：
// 同一个文件里的多路径分发不会被路由到（之前踩过）。
import { voteWrite } from "../../../../../edge/src/vote-write.js";

export async function onRequest(context) {
  const written = await voteWrite(context.request, context.env);
  if (written) return written;
  return new Response(JSON.stringify({ error: "method_not_allowed" }), {
    status: 405,
    headers: { "Content-Type": "application/json; charset=utf-8", Allow: "POST" },
  });
}
