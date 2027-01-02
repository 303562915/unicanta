// Cloudflare Pages Function: `/api/v1/chat` —— 聊天域读写的统一入口。
//
// 与 `edge/src/index.js` 那条路由同一份实现：POST + JSON body 按 `fn` 分发，
// 读侧八个（`conversations_for` / `conversation_detail` / `conversation_live` / `messages_for` /
// `messages_before` / `messages_after` / `messages_pinned` / `messages_search`），
// 写侧十三个（`message_send` / `message_send_image` / `message_forward` / `message_delete` /
// `message_hide` / `message_pin` / `message_read` / `conversation_typing` / `conversation_pin` /
// `conversation_mute` / `conversation_fold` / `conversation_set_nickname` / `conversation_clear_history`）。
// 形状说明与每一段的原文对应关系见 `edge/src/chat-read.js` 与 `edge/src/chat-write.js` 表头。
import { handleChat } from "../../../../edge/src/chat-route.js";

export async function onRequest(context) {
  const answered = await handleChat(context.request, context.env);
  if (answered) return answered;
  return new Response(JSON.stringify({ error: "not_implemented" }), {
    status: 501,
    headers: { "Content-Type": "application/json; charset=utf-8" },
  });
}
