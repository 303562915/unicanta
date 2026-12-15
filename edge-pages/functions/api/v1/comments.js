// Cloudflare Pages Function: `/api/v1/comments` —— 读与写在同一个路径上，按方法分流。
//
// 从 0007 起 D1 是评论的权威写入点（Supabase 数据面 402，写那边等于丢数据）。`commentWrite` 对
// GET/HEAD 返回 null（表示「这条请求不归我」），于是读请求仍然交给 `readComments`，读侧的
// readiness 闸门、游标分页、行校验一行都不用改。
import { readComments } from "../../../../edge/src/comment-read.js";
import { commentWrite } from "../../../../edge/src/comment-write.js";

export async function onRequest(context) {
  const written = await commentWrite(context.request, context.env);
  if (written) return written;
  return readComments(context.request, context.env);
}
