-- 0130：旧浏览器账号云备份的恢复密钥。
--
-- 旧密文是用上传当时的身份 token 派生的密钥加密的；身份 token 轮换后，当前 token 解不开。
-- 这里保存一份用 Worker secret 加密的旧 token，只供 /api/v1/browser-vault/rekey 在用户用
-- 当前 token 认证成功后，把旧密文重加密为当前 token 的密文。rekey 成功后立即删除这一行。
CREATE TABLE IF NOT EXISTS browser_vault_legacy_token (
  user_id TEXT PRIMARY KEY NOT NULL,
  token_ciphertext TEXT NOT NULL,
  updated_at TEXT NOT NULL
) STRICT;
