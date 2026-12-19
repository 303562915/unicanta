// 群 AI 的 D1 侧：入队（发消息时命中 @群聊AI）与客户端轮询（ai_poll）。
//
// 原来这一整套在 Supabase：`private.ai_queue` 插任务 + `pg_net` 异步调模型，
// `private.apply_ai_reply`（cron）或 `public.ai_poll`（客户端每 2 秒）把答案写回那条回执消息。
// 切到 D1 之后：
//   * 入队 = 写一条 `sender='ai'` 的回执消息（「收到，正在分析…」）+ 一行 `chat_ai_jobs`；
//   * 真正调模型在**会话的 Durable Object** 里跑（`chat-room.js` 的 `/ai-run`）—— 模型密钥只放在
//     Worker secret 里，Pages 那侧不用再配一份；
//   * `ai_poll` 只做一件事：数一下这个会话里「已经办完、客户端还没拉走」的任务，顺手标成已拉。
//     它返回 int，客户端拿 >0 去刷新消息，正文仍在 `messages_for` 里。
//
// 与原文的差距（有意为之，先跑起来）：
//   * 没有 ai_queue 的那套频控（每会话 6/小时、每人 4/小时、每人 8/天、每会话 20/天）：先在 DO 里
//     串行、每条提问一次调用；频控等量上来再补。
//   * 没有「先调 Worker 取删除记录上下文」那一步（`ai-deletion-context`）；prompt 里只有提问本身。
// 注意：`LLM_API_KEY` 只放在 **Worker secret** 里（模型由会话的 DO 调，DO 在 Worker 上跑）。
// Pages 那份环境里没有这个变量，所以入队这里**不能**拿它当闸 —— 之前那样写过一次，
// 结果客户端一句「群聊AI 正在思考…」挂在那里、D1 里一条任务都没有：Pages 侧 `LLM_API_KEY`
// 是 undefined，`queueAiJob` 直接 return null 了。闸挪到 DO 里（没配就写一句失败的实话）。

import { notifyChatRoom, notifyChatAiRun } from "./chat-room.js";

/** 与原文 `body ~ '@\s*群聊AI'` 同一条判据。 */
const AI_MENTION = /@\s*群聊AI/;
const ACK_TEXT = "收到，正在分析…";
const MAX_QUESTION_LENGTH = 1000;

function canonicalUtc(ms) {
  const iso = new Date(ms).toISOString();
  return `${iso.slice(0, 19)}${iso.slice(19, 23)}000Z`;
}

export function mentionsAi(body) {
  return AI_MENTION.test(String(body ?? ""));
}

/**
 * 一条 @群聊AI 的消息入队：发回执 + 写任务行 + 通知会话的 DO 去跑模型。
 *
 * 只在「群 + 模型已配置」时生效；其余情况返回 null，调用方当没这回事。
 */
export async function queueAiJob(env, conversationId, askedBy, question) {
  const conversation = await env.DB.prepare(
    "SELECT kind FROM conversations WHERE id = ?1 LIMIT 1",
  ).bind(conversationId).first();
  if (!conversation || String(conversation.kind) !== "group") return null;

  const at = canonicalUtc(Date.now());
  const row = await env.DB.prepare(
    `UPDATE chat_id_seq SET next_message = next_message + 1 WHERE singleton = 1 RETURNING next_message - 1 AS id`,
  ).first();
  const ackId = Number(row?.id);
  if (!Number.isSafeInteger(ackId) || ackId <= 0) throw new Error("chat_id_seq not initialised");

  const text = String(question ?? "").slice(0, MAX_QUESTION_LENGTH);

  await env.DB.batch([
    env.DB.prepare(
      `INSERT INTO messages (id, conversation_id, sender, sender_name, body, created_at, removed, kind, mentions_json, reply_to)
       VALUES (?1, ?2, 'ai', '群聊AI', ?3, ?4, 0, 'text', '[]', NULL)`,
    ).bind(ackId, conversationId, ACK_TEXT, at),
    env.DB.prepare("UPDATE conversations SET last_message_at = ?1 WHERE id = ?2").bind(at, conversationId),
    env.DB.prepare(
      `INSERT INTO chat_ai_jobs (ack_message_id, conversation_id, asked_by, question, outcome, created_at)
       VALUES (?1, ?2, ?3, ?4, 'pending', ?5)`,
    ).bind(ackId, conversationId, askedBy, text, at),
  ]);

  await notifyChatRoom(env, conversationId, { type: "message", conversation_id: conversationId, id: ackId });
  // 让 DO 去调模型（异步：DO 收到就回 200，模型调用在它的 waitUntil 里跑）。
  await notifyChatAiRun(env, conversationId, { ackId, conversationId, question: text });

  return ackId;
}

/**
 * 客户端每 2 秒调的 `ai_poll`：把这个会话里「办完了但还没被拉走」的任务数出来、标成已拉。
 * 返回整数；调用方拿 >0 去刷新消息列表。
 */
export async function aiPoll(env, me, conversationId) {
  if (!Number.isSafeInteger(conversationId) || conversationId <= 0) return 0;
  const member = await env.DB.prepare(
    "SELECT 1 AS ok FROM conversation_members WHERE conversation_id = ?1 AND member = ?2 LIMIT 1",
  ).bind(conversationId, me).first();
  if (!member?.ok) return 0;

  const at = canonicalUtc(Date.now());
  const result = await env.DB.prepare(
    `UPDATE chat_ai_jobs SET polled_at = ?1
      WHERE conversation_id = ?2 AND outcome <> 'pending' AND polled_at IS NULL`,
  ).bind(at, conversationId).run();

  return Number(result?.meta?.changes ?? 0) || 0;
}

