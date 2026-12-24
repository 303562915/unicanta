-- 0101：统一账号邮箱（个人资料绑定；澎湃更新与收藏应用新评论提醒共用）
--       + 收藏应用（供 Worker 定时检查新评论并发邮件）
--
-- 幂等：全部 IF NOT EXISTS / INSERT OR IGNORE，重复执行不炸。
-- 存量：把澎湃订阅里已有的邮箱搬进账号邮箱表（只补没有的，不覆盖用户后绑的）。

CREATE TABLE IF NOT EXISTS user_emails (
  user_id TEXT PRIMARY KEY NOT NULL,
  email TEXT NOT NULL DEFAULT '',
  updated_at TEXT NOT NULL DEFAULT ''
) STRICT;

CREATE TABLE IF NOT EXISTS favorite_apps (
  user_id TEXT NOT NULL,
  package TEXT NOT NULL,
  -- 应用显示名（客户端同步时带上，邮件里好认；空串则只写包名）
  name TEXT NOT NULL DEFAULT '',
  created_at TEXT NOT NULL DEFAULT '',
  updated_at TEXT NOT NULL DEFAULT '',
  -- 上次已通知到的评论总数；新收藏时先写成当前总数，避免刚收藏就收到旧评论的邮件
  notified_comments INTEGER NOT NULL DEFAULT 0,
  -- 这一条收藏是否接收邮件通知（收藏页右上角通知设置里改；默认开）
  email_notify INTEGER NOT NULL DEFAULT 1 CHECK (email_notify IN (0,1)),
  PRIMARY KEY (user_id, package)
) STRICT;

CREATE INDEX IF NOT EXISTS favorite_apps_package_idx ON favorite_apps (package);

INSERT OR IGNORE INTO user_emails (user_id, email, updated_at)
SELECT user_id, lower(trim(email)), updated_at
  FROM hyperos_subscriptions
 WHERE trim(email) <> '';
