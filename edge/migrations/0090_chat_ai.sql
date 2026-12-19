-- 群 AI（0090）：`chat_ai_jobs` —— 一条 @群聊AI 的提问对应一行。
--
-- 原文在 Supabase 的 `private.ai_jobs`（bigserial 主键、pg_net request_id、context_request_id…）。
-- 这里只保留切到 D1 之后真正要用的几列：谁问的、问的什么、回执消息是哪一条、办完没有、
-- 客户端拉过没有。模型调用本身改成在会话的 Durable Object 里跑（`chat-room.js` 的 `/ai-run`），
-- 所以不需要 pg_net 那一套 request/response 表。
--
-- 主键用 `ack_message_id` 而不是另发一个号：一行任务和它那条「收到，正在分析…」是一起诞生的，
-- 共用同一个 id，`ai_poll` / 写回答案都直接按它定位，省一次取号、也省一次「哪个任务是哪条回执」的关联。
--
-- 时间列照 0089 / 0007 那套 27 位定长 UTC；`polled_at` 非空表示客户端已经知道这次变化，不用再提醒。

CREATE TABLE IF NOT EXISTS chat_ai_jobs (
  ack_message_id INTEGER PRIMARY KEY NOT NULL,
  conversation_id INTEGER NOT NULL,
  asked_by TEXT NOT NULL CHECK (length(asked_by) BETWEEN 1 AND 60),
  question TEXT NOT NULL CHECK (length(question) <= 1000),
  -- pending：DO 还在等模型；answered：答案写回了 ack 那条消息；failed：模型没答上来（回执里写了原因）。
  outcome TEXT NOT NULL DEFAULT 'pending' CHECK (outcome IN ('pending', 'answered', 'failed')),
  created_at TEXT NOT NULL CHECK (length(created_at) = 27 AND substr(created_at, 20, 1) = '.'
    AND substr(created_at, 27, 1) = 'Z'
    AND replace(replace(replace(replace(replace(created_at, '-', ''), 'T', ''), ':', ''), '.', ''), 'Z', '')
        NOT GLOB '*[^0-9]*'),
  finished_at TEXT CHECK (finished_at IS NULL OR (length(finished_at) = 27 AND substr(finished_at, 20, 1) = '.'
    AND substr(finished_at, 27, 1) = 'Z'
    AND replace(replace(replace(replace(replace(finished_at, '-', ''), 'T', ''), ':', ''), '.', ''), 'Z', '')
        NOT GLOB '*[^0-9]*')),
  polled_at TEXT CHECK (polled_at IS NULL OR (length(polled_at) = 27 AND substr(polled_at, 20, 1) = '.'
    AND substr(polled_at, 27, 1) = 'Z'
    AND replace(replace(replace(replace(replace(polled_at, '-', ''), 'T', ''), ':', ''), '.', ''), 'Z', '')
        NOT GLOB '*[^0-9]*'))
) STRICT;

-- `ai_poll` 的主查询：某会话里「已经办完、还没被客户端拉走」的那几行。
CREATE INDEX IF NOT EXISTS chat_ai_jobs_poll_idx
  ON chat_ai_jobs (conversation_id, outcome, polled_at);
