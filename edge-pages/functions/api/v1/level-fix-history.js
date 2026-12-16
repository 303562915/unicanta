// Cloudflare Pages Function: `/api/v1/level-fix-history` —— 「修正历史」的只读口（0013 的明细表）。
//
// Pages 是文件路由：`edge/src/index.js` 那张路由表只在 Worker 域名下生效，线上跑的是这个文件。
// 非 GET / HEAD 由模块自己答 405（这里再兜一层，与 `post-deletes.js` 同一写法）。
import { readLevelFixHistory } from "../../../../edge/src/levelfix-history.js";

export async function onRequest(context) {
  const answered = await readLevelFixHistory(context.request, context.env);
  if (answered) return answered;
  return new Response(JSON.stringify({ error: "method_not_allowed" }), {
    status: 405,
    headers: { "Content-Type": "application/json; charset=utf-8", Allow: "GET, HEAD" },
  });
}
