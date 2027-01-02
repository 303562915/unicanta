-- 0123：官方群（12 灰度测试群、18 Bug 反馈群）禁言 + 清空记录 + 清空成员 + 停用自动入群。
--
-- 运营要求（2026-12-28）：
--   * 两个官方群禁言：除群主（conversations.created_by）外不能发言；
--   * 清空两个群已有的聊天记录；
--   * 把两个群的成员全部移出，需要的用户再从客户端「官方群」入口用邀请码自行加入；
--   * 不再所有人自动进群：删掉 0091 的 identity_principal AFTER INSERT 触发器；
--   * 之后每天清空这两个群的聊天记录（Worker cron 调 chat-maintenance.js）。
--
-- 幂等：建表用 IF NOT EXISTS，禁言开关用 UPSERT 置 1；DELETE 语句重放时已经是空表，无害；
-- DROP TRIGGER IF EXISTS 删掉 0091 的触发器（0091 先于本文件执行，重放顺序固定）。

-- 群级禁言开关：send_locked = 1 时，除群主外的成员发消息一律拒绝（chat-write.js 检查）。
CREATE TABLE IF NOT EXISTS conversation_settings (
  conversation_id INTEGER PRIMARY KEY NOT NULL,
  send_locked INTEGER NOT NULL DEFAULT 0 CHECK (send_locked IN (0, 1))
) STRICT;

INSERT INTO conversation_settings (conversation_id, send_locked)
VALUES (12, 1), (18, 1)
ON CONFLICT(conversation_id) DO UPDATE SET send_locked = 1;

-- 每日清空任务的幂等水位：id 固定 1，day 记录已清空的 UTC 日期。
CREATE TABLE IF NOT EXISTS chat_purge_state (
  id INTEGER PRIMARY KEY NOT NULL CHECK (id = 1),
  day TEXT NOT NULL,
  updated_at TEXT NOT NULL DEFAULT ''
) STRICT;

-- 先清隐藏记录（message_hidden 按 message_id 引用 messages），再删消息本体。
DELETE FROM message_hidden
 WHERE message_id IN (SELECT id FROM messages WHERE conversation_id IN (12, 18));

DELETE FROM messages WHERE conversation_id IN (12, 18);
DELETE FROM group_rename_log WHERE conversation_id IN (12, 18);
DELETE FROM group_avatar_log WHERE conversation_id IN (12, 18);

-- 全员移出两个群；conversation_members_count_del 触发器会把 0122 的计数行减到 0。
DELETE FROM conversation_members WHERE conversation_id IN (12, 18);
DELETE FROM conversation_member_counts WHERE conversation_id IN (12, 18);

-- 不再所有人自动进：新身份建出来时不再自动写入 12 / 18 的成员行。
DROP TRIGGER IF EXISTS identity_principal_auto_join_official_groups;
