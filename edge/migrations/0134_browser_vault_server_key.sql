-- 0134：浏览器账号密码备份的账号级密钥。
--
-- 以前密文只用设备身份 token 派生密钥，清数据/换机后新 token 解不开。
-- 这里按账号保存一把随机 AES 密钥，用 Worker secret 包一层；服务端在读/写时
-- 临时用它重加密成当前 token 的密文，登录后的设备即可恢复。密钥本身不返回给客户端。
CREATE TABLE IF NOT EXISTS browser_vault_keys (
  user_id TEXT PRIMARY KEY NOT NULL,
  key_ciphertext TEXT NOT NULL,
  updated_at TEXT NOT NULL
) STRICT;
