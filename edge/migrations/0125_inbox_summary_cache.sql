-- 0125：收件箱摘要缓存表。
--
-- `SUMMARY_SQL` 每次要按「我的」内容算 6 类未读/总数，即使索引化后仍有固定扫描成本；
-- 客户端在消息页/互动页/「我的」等几个路由之间切换会重复请求同一份摘要。
-- 这里把算好的摘要按 (user_id, cursors) 存一份 20 秒，命中时不再跑 SUMMARY_SQL；
-- 游标（已读位置）变了 key 就不匹配，自然重新计算；20 秒内的新消息最多晚 20 秒体现在红点上。
--
-- 幂等：IF NOT EXISTS。

CREATE TABLE IF NOT EXISTS inbox_summary_cache (
  user_id TEXT PRIMARY KEY NOT NULL,
  cursors_key TEXT NOT NULL,
  body_json TEXT NOT NULL,
  computed_at INTEGER NOT NULL
) STRICT;
