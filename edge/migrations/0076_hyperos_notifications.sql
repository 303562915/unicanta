-- 0076：澎湃更新邮件提醒（按身份保存邮箱与关注机型，并记录每台机型已通知到的版本）
CREATE TABLE IF NOT EXISTS hyperos_subscriptions (
  user_id TEXT PRIMARY KEY NOT NULL,
  email TEXT NOT NULL,
  codenames TEXT NOT NULL DEFAULT '[]',
  enabled INTEGER NOT NULL DEFAULT 1 CHECK (enabled IN (0,1)),
  notified TEXT NOT NULL DEFAULT '{}',
  updated_at TEXT NOT NULL DEFAULT ''
) STRICT;
