// Cloudflare Pages Function: `/api/v1/comments/like` —— 点赞与取消。
//
// 单独一个文件是因为 Pages Function 按文件名挂路径：`comments.js` 只答 `/api/v1/comments`，
// 多出来的子路径必须自己占一个文件，否则落在 `comments.js` 的 onRequest 里也不会被路由到。
import { commentWrite } from "../../../../../edge/src/comment-write.js";

export async function onRequest(context) {
  return commentWrite(context.request, context.env);
}
