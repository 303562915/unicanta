-- 0103：方案 / 帖子 / 分享集的收藏存服务端（重装 / 清数据后按身份恢复「我的收藏」）
-- 应用与机场已有 favorite_apps / favorite_airports 两张表（0101 / 0102）。
-- 幂等：IF NOT EXISTS，重复执行不炸。
CREATE TABLE IF NOT EXISTS favorite_items (
  user_id TEXT NOT NULL,
  kind TEXT NOT NULL CHECK (kind IN ('plan','post','shared_plan')),
  item_id TEXT NOT NULL,
  -- 收藏顺序（最近收藏的在前，从 0 开始）：整份替换时按客户端传来的顺序写
  position INTEGER NOT NULL DEFAULT 0,
  created_at TEXT NOT NULL DEFAULT '',
  updated_at TEXT NOT NULL DEFAULT '',
  PRIMARY KEY (user_id, kind, item_id)
) STRICT;

CREATE INDEX IF NOT EXISTS favorite_items_user_kind_idx ON favorite_items (user_id, kind, position);
