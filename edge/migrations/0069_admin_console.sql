-- 0069：CF 边缘版管理后台的凭据与审计（Supabase private.admin_keys 不再可用时的备用管理入口）。
--
-- 背景：site/admin.html 原来直连 Supabase PostgREST/RPC；Supabase 402 之后管理员控制台不可用。
-- 边缘版把「管理员 token 校验」落在 D1：只存 SHA-256(token) 的十六进制摘要，不存明文；
-- 也支持用 Pages secret ADMIN_TOKEN_SHA256 直接配置摘要（见 edge/ADMIN.md）。
-- 审计日志只记动作 / 域 / 目标 / 简短说明，绝不记 token、secret 或摘要。
--
-- 全部 IF NOT EXISTS：apply-d1-migrations / verify-writes-sqlite 会重放两遍验幂等。

CREATE TABLE IF NOT EXISTS admin_credential (
  token_sha256 TEXT PRIMARY KEY NOT NULL CHECK (
    length(token_sha256) = 64 AND token_sha256 NOT GLOB '*[^0-9a-f]*'
  ),
  label TEXT NOT NULL DEFAULT '' CHECK (length(label) <= 64),
  created_at TEXT NOT NULL CHECK (length(created_at) BETWEEN 20 AND 40),
  revoked_at TEXT CHECK (revoked_at IS NULL OR length(revoked_at) BETWEEN 20 AND 40)
) STRICT;

CREATE TABLE IF NOT EXISTS admin_audit_log (
  id INTEGER PRIMARY KEY AUTOINCREMENT,
  action TEXT NOT NULL CHECK (length(action) BETWEEN 1 AND 40),
  domain TEXT NOT NULL DEFAULT '' CHECK (length(domain) <= 40),
  target_id TEXT NOT NULL DEFAULT '' CHECK (length(target_id) <= 80),
  detail TEXT NOT NULL DEFAULT '' CHECK (length(detail) <= 300),
  created_at TEXT NOT NULL CHECK (length(created_at) BETWEEN 20 AND 40)
) STRICT;

CREATE INDEX IF NOT EXISTS admin_audit_log_created_idx
  ON admin_audit_log(created_at DESC);
