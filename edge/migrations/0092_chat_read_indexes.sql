-- 聊天读口的两个索引（0092）—— 解决「点进群聊很慢、外面看到消息里面还没有」的查询侧原因。
--
-- 1) conversation_detail 的成员名单（chat-read.js 的 DETAIL_MEMBERS_SQL）每行都要问一句
--    `EXISTS (SELECT 1 FROM messages sent WHERE sent.conversation_id = ?1 AND sent.sender = m.member)`：
--    14400 人群里 200 个成员各扫一遍 `messages`（只有 (conversation_id, id) 索引，按 sender 过滤要走全表），
--    实测一次 conversation_detail 3.9 秒。补 (conversation_id, sender) 后每条成员只剩一次索引命中。
--
-- 2) 同一句 SQL 按 `lower(prof.model)` 去 join `device_names(model)`：函数包着列让 PK 失效，
--    200 行 × 711 个机型名次次全扫。建表达式索引 `(lower(model))` 后走索引。
--
-- 全部 IF NOT EXISTS：CI 会 apply 两遍。

CREATE INDEX IF NOT EXISTS messages_conversation_sender_idx ON messages (conversation_id, sender);

CREATE INDEX IF NOT EXISTS device_names_lower_model_idx ON device_names (lower(model));
