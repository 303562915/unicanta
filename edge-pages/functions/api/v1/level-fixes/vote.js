// Cloudflare Pages Function: `/api/v1/level-fixes/vote` —— 级别修正的认同/反对。
//
// 挂在 `level-fixes.js` 下面做子路径：Pages Function 按文件名挂路径，同一个文件里的多路径
// 分发不会被路由到（之前踩过）。
import { levelfixWrite } from "../../../../../edge/src/levelfix-write.js";

export async function onRequest(context) {
  const written = await levelfixWrite(context.request, context.env);
  if (written) return written;
  return new Response(JSON.stringify({ error: "method_not_allowed" }), {
    status: 405,
    headers: { "Content-Type": "application/json; charset=utf-8", Allow: "POST" },
  });
}
