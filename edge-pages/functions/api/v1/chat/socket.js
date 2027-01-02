// Cloudflare Pages Function: `/api/v1/chat/socket` —— 聊天实时通道的 WebSocket 入口。
//
// 与 Worker 那条 `/api/v1/chat/socket` 同一份实现（`edge/src/chat-room.js` 的 `handleChatSocket`）：
// 闸 → 身份 → 成员资格 → 转给 Durable Object（`CHAT_ROOM`，绑定在 `wrangler.toml` 里指向 Worker
// 的 ChatRoom 类）。实时只推「有新消息」，正文仍由客户端拿 token 走 `POST /api/v1/chat` 读。
import { handleChatSocket } from "../../../../../edge/src/chat-room.js";

export async function onRequest(context) {
  const answered = await handleChatSocket(context.request, context.env);
  if (answered) return answered;
  return new Response(JSON.stringify({ error: "not_implemented" }), {
    status: 501,
    headers: { "Content-Type": "application/json; charset=utf-8" },
  });
}
