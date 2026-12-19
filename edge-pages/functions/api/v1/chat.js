// Cloudflare Pages Function: `/api/v1/chat` —— 聊天域八个只读 RPC 的统一入口。
//
// 与 `edge/src/index.js` 那条路由同一份实现：POST + JSON body 按 `fn` 分发
// （`conversations_for` / `conversation_detail` / `conversation_live` / `messages_for` /
// `messages_before` / `messages_after` / `messages_pinned` / `messages_search`）。
// 形状说明与每一段的原文对应关系见 `edge/src/chat-read.js` 表头。
import { readChat } from "../../../../edge/src/chat-read.js";

export async function onRequest(context) {
  const answered = await readChat(context.request, context.env);
  if (answered) return answered;
  return new Response(JSON.stringify({ error: "not_implemented" }), {
    status: 501,
    headers: { "Content-Type": "application/json; charset=utf-8" },
  });
}
