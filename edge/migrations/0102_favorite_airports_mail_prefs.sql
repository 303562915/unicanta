-- 0102：收藏机场（新评论邮件提醒）+ 每条收藏的邮件开关（默认开）
--
-- 幂等说明：迁移由 apply-d1-migrations 记录已应用，不会重复执行；ALTER 只跑一次。
ALTER TABLE favorite_apps ADD COLUMN email_notify INTEGER NOT NULL DEFAULT 1;

CREATE TABLE IF NOT EXISTS favorite_airports (
  user_id TEXT NOT NULL,
  airport_id TEXT NOT NULL,
  -- 机场显示名（客户端同步时带上，邮件里好认；空串则只写 #id）
  name TEXT NOT NULL DEFAULT '',
  email_notify INTEGER NOT NULL DEFAULT 1 CHECK (email_notify IN (0,1)),
  created_at TEXT NOT NULL DEFAULT '',
  updated_at TEXT NOT NULL DEFAULT '',
  -- 上次已通知到的评论总数；新收藏时先写成当前总数，避免刚收藏就收到旧评论的邮件
  notified_comments INTEGER NOT NULL DEFAULT 0,
  PRIMARY KEY (user_id, airport_id)
) STRICT;

CREATE INDEX IF NOT EXISTS favorite_airports_airport_idx ON favorite_airports (airport_id);
