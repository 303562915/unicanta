// Cloudflare Pages Function: `/api/v1/post-boost-deletes` —— 撤掉自己发的转推（boost）。
//
// 为什么单独一个文件：Pages 是**文件路由**，`edge/src/index.js` 那张路由表只在 Worker 上生效；
// 线上是 Pages，一条路径必须有一个同名文件，否则新路由会安静地 404。
//
// 语义与 `post_boost_delete` 一致：只认请求头里的 token，撤别人的 403，重复撤幂等回 true，
// 无 token 401，限速沿用「顶一下」那 40/min 一档。实现见 `edge/src/post-write.js` 的 `deletePostBoost`。
import { postWrite } from "../../../../edge/src/post-write.js";

export async function onRequest(context) {
  const answered = await postWrite(context.request, context.env);
  if (answered) return answered;
  return new Response(JSON.stringify({ error: "method_not_allowed" }), {
    status: 405,
    headers: { "Content-Type": "application/json; charset=utf-8", Allow: "POST" },
  });
}
