-- 0090：澎湃更新「讨论」——机型评价与系统版本评价。
-- 一个身份对同一台机型 / 同一个系统版本只保留一条评价（再次提交为更新），
-- 公开读、写要身份；与帖子（community_posts）无关。
CREATE TABLE IF NOT EXISTS hyperos_reviews (
  id INTEGER PRIMARY KEY AUTOINCREMENT,
  target_type TEXT NOT NULL CHECK (target_type IN ('device','system')),
  target_key TEXT NOT NULL,
  target_name TEXT NOT NULL DEFAULT '',
  rating INTEGER NOT NULL CHECK (rating BETWEEN 1 AND 5),
  body TEXT NOT NULL DEFAULT '',
  author_id TEXT NOT NULL,
  author_name TEXT NOT NULL DEFAULT '',
  device_model TEXT NOT NULL DEFAULT '',
  system_name TEXT NOT NULL DEFAULT '',
  created_at TEXT NOT NULL,
  updated_at TEXT NOT NULL,
  UNIQUE (author_id, target_type, target_key)
) STRICT;
CREATE INDEX IF NOT EXISTS hyperos_reviews_target_idx
  ON hyperos_reviews (target_type, target_key, created_at DESC);
