-- 0122：D1 读取量治理。
--
-- 2026-12-27 的 D1 insights（近两天）显示读取量最高的一条是聊天会话列表
-- `conversations_for`：约 36.4 亿行 / 7.7 万次，平均每次 4.7 万行。执行计划证明钱烧在两处：
--   1) 每个会话都要 `SELECT count(*) FROM conversation_members WHERE conversation_id = ?`
--      —— 两个官方群各有上万成员，列表每次刷新都要把整张成员表扫一遍；
--   2) 未读计数 `WHERE conversation_id = ? AND created_at > last_read_at`
--      —— 只有 `(conversation_id, id)` 索引，按会话把全部历史消息扫一遍，两条未读子查询各扫一次。
--
-- 本迁移：
--   * 给 messages 补 `(conversation_id, created_at)`，未读只扫 last_read_at 之后的新消息；
--   * 新增 `conversation_member_counts` 计数表，由触发器在成员增删时维护；
--     列表直接 JOIN 计数，不再逐会话 `count(*)`。
--
-- 幂等：表/索引/触发器都用 IF NOT EXISTS，回填用 UPSERT 覆盖为真实行数，
-- 所以 CI 重放整份迁移不会把计数算错（第二次回填重新以 conversation_members 为准）。

CREATE INDEX IF NOT EXISTS messages_conversation_created_idx
  ON messages (conversation_id, created_at);

CREATE TABLE IF NOT EXISTS conversation_member_counts (
  conversation_id INTEGER PRIMARY KEY NOT NULL,
  n INTEGER NOT NULL DEFAULT 0
) STRICT;

INSERT INTO conversation_member_counts (conversation_id, n)
SELECT conversation_id, count(*) FROM conversation_members GROUP BY conversation_id
ON CONFLICT(conversation_id) DO UPDATE SET n = excluded.n;

CREATE TRIGGER IF NOT EXISTS conversation_members_count_ins
AFTER INSERT ON conversation_members
BEGIN
  INSERT INTO conversation_member_counts (conversation_id, n) VALUES (NEW.conversation_id, 1)
  ON CONFLICT(conversation_id) DO UPDATE SET n = n + 1;
END;

CREATE TRIGGER IF NOT EXISTS conversation_members_count_del
AFTER DELETE ON conversation_members
BEGIN
  UPDATE conversation_member_counts SET n = n - 1 WHERE conversation_id = OLD.conversation_id;
END;
