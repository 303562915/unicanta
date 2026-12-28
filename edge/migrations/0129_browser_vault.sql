-- 0129：应用内浏览器账号密码的云端密文，迁到 D1。
--
-- 客户端仍然先做 AES-GCM，服务端只按身份保存 payload 密文；这里不保存明文账号密码。
-- user_id 为 Cloudflare 身份号；tok: 前缀只用于承接旧 Supabase 行里未绑定身份的那部分。
CREATE TABLE IF NOT EXISTS browser_vault (
  user_id TEXT PRIMARY KEY NOT NULL,
  payload TEXT NOT NULL,
  updated_at TEXT NOT NULL
) STRICT;
