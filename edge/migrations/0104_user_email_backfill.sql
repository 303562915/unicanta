-- 0104：把只存在于 hyperos_subscriptions 的老邮箱补回统一账号邮箱表
--
-- 0101 已经搬过一次；这里再补一次，覆盖“迁移 0101 之后仍在老客户端澎湃页保存邮箱”的行。
-- INSERT OR IGNORE：已有 user_emails 行（包括用户之后在个人资料里改过的）一律保留。
INSERT OR IGNORE INTO user_emails (user_id, email, updated_at)
SELECT user_id, lower(trim(email)), updated_at
  FROM hyperos_subscriptions
 WHERE trim(email) <> '';
