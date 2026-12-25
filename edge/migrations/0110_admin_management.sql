-- 0110：后台全量管理扩展（审计事件、角色、聊天成员移除快照、修正审核、赞助历史、
-- 诊断备注、系统配置版本、积分管理幂等索引等）。
-- 全部 IF NOT EXISTS / 仅新建表或索引，可重复重放。

CREATE TABLE IF NOT EXISTS admin_audit_events (
  id INTEGER PRIMARY KEY AUTOINCREMENT,
  action TEXT NOT NULL CHECK (length(action) BETWEEN 1 AND 60),
  domain TEXT NOT NULL DEFAULT '' CHECK (length(domain) <= 40),
  target_id TEXT NOT NULL DEFAULT '' CHECK (length(target_id) <= 120),
  actor TEXT NOT NULL DEFAULT '' CHECK (length(actor) <= 80),
  role TEXT NOT NULL DEFAULT '' CHECK (length(role) <= 40),
  result TEXT NOT NULL DEFAULT 'ok' CHECK (result IN ('ok', 'failed', 'partial')),
  reason TEXT NOT NULL DEFAULT '' CHECK (length(reason) <= 300),
  before_json TEXT NOT NULL DEFAULT '' CHECK (length(before_json) <= 2000),
  after_json TEXT NOT NULL DEFAULT '' CHECK (length(after_json) <= 2000),
  created_at TEXT NOT NULL CHECK (length(created_at) BETWEEN 20 AND 40)
) STRICT;

CREATE INDEX IF NOT EXISTS admin_audit_events_created_idx ON admin_audit_events(created_at DESC, id DESC);
CREATE INDEX IF NOT EXISTS admin_audit_events_domain_idx ON admin_audit_events(domain, created_at DESC);
CREATE INDEX IF NOT EXISTS admin_audit_events_action_idx ON admin_audit_events(action, created_at DESC);
CREATE INDEX IF NOT EXISTS admin_audit_events_target_idx ON admin_audit_events(target_id, created_at DESC);

CREATE TABLE IF NOT EXISTS admin_credential_roles (
  token_sha256 TEXT PRIMARY KEY NOT NULL CHECK (
    length(token_sha256) = 64 AND token_sha256 NOT GLOB '*[^0-9a-f]*'
  ),
  role TEXT NOT NULL DEFAULT 'superadmin'
    CHECK (role IN ('superadmin', 'system', 'content', 'airport', 'sponsor', 'readonly')),
  updated_at TEXT NOT NULL CHECK (length(updated_at) BETWEEN 20 AND 40)
) STRICT;

CREATE TABLE IF NOT EXISTS admin_user_notes (
  user_id TEXT PRIMARY KEY NOT NULL CHECK (length(user_id) BETWEEN 1 AND 60),
  note TEXT NOT NULL DEFAULT '' CHECK (length(note) <= 1000),
  tags_json TEXT NOT NULL DEFAULT '[]' CHECK (json_valid(tags_json)),
  updated_at TEXT NOT NULL CHECK (length(updated_at) BETWEEN 20 AND 40)
) STRICT;

CREATE TABLE IF NOT EXISTS admin_chat_member_removals (
  id INTEGER PRIMARY KEY AUTOINCREMENT,
  conversation_id INTEGER NOT NULL,
  member TEXT NOT NULL CHECK (length(member) BETWEEN 1 AND 60),
  member_name TEXT NOT NULL DEFAULT '' CHECK (length(member_name) <= 60),
  snapshot_json TEXT NOT NULL DEFAULT '{}' CHECK (json_valid(snapshot_json)),
  reason TEXT NOT NULL DEFAULT '' CHECK (length(reason) <= 300),
  removed_at TEXT NOT NULL CHECK (length(removed_at) BETWEEN 20 AND 40),
  restored_at TEXT CHECK (restored_at IS NULL OR length(restored_at) BETWEEN 20 AND 40),
  active INTEGER NOT NULL DEFAULT 1 CHECK (active IN (0, 1))
) STRICT;

CREATE INDEX IF NOT EXISTS admin_chat_member_removals_idx
  ON admin_chat_member_removals(conversation_id, member, active);

CREATE TABLE IF NOT EXISTS admin_recommend_reviews (
  suggestion_id TEXT PRIMARY KEY NOT NULL CHECK (length(suggestion_id) BETWEEN 1 AND 40),
  status TEXT NOT NULL DEFAULT 'pending' CHECK (status IN ('pending', 'approved', 'rejected', 'merged')),
  reason TEXT NOT NULL DEFAULT '' CHECK (length(reason) <= 300),
  merged_into TEXT NOT NULL DEFAULT '' CHECK (length(merged_into) <= 40),
  reviewed_at TEXT NOT NULL CHECK (length(reviewed_at) BETWEEN 20 AND 40)
) STRICT;

CREATE TABLE IF NOT EXISTS admin_fix_reviews (
  domain TEXT NOT NULL CHECK (domain IN ('description', 'level', 'package')),
  target_id TEXT NOT NULL CHECK (length(target_id) BETWEEN 1 AND 60),
  status TEXT NOT NULL DEFAULT 'pending' CHECK (status IN ('pending', 'approved', 'rejected')),
  reason TEXT NOT NULL DEFAULT '' CHECK (length(reason) <= 300),
  reviewed_at TEXT NOT NULL CHECK (length(reviewed_at) BETWEEN 20 AND 40),
  PRIMARY KEY (domain, target_id)
) STRICT;

CREATE TABLE IF NOT EXISTS admin_sponsor_claim_events (
  id INTEGER PRIMARY KEY AUTOINCREMENT,
  claim_id TEXT NOT NULL CHECK (length(claim_id) BETWEEN 1 AND 40),
  action TEXT NOT NULL CHECK (length(action) BETWEEN 1 AND 40),
  actor TEXT NOT NULL DEFAULT '' CHECK (length(actor) <= 80),
  detail TEXT NOT NULL DEFAULT '' CHECK (length(detail) <= 500),
  created_at TEXT NOT NULL CHECK (length(created_at) BETWEEN 20 AND 40)
) STRICT;

CREATE INDEX IF NOT EXISTS admin_sponsor_claim_events_claim_idx
  ON admin_sponsor_claim_events(claim_id, created_at DESC);

CREATE TABLE IF NOT EXISTS admin_hyperos_review_moderation (
  review_id INTEGER PRIMARY KEY NOT NULL,
  hidden INTEGER NOT NULL DEFAULT 0 CHECK (hidden IN (0, 1)),
  reason TEXT NOT NULL DEFAULT '' CHECK (length(reason) <= 300),
  updated_at TEXT NOT NULL CHECK (length(updated_at) BETWEEN 20 AND 40)
) STRICT;

CREATE TABLE IF NOT EXISTS admin_diagnostic_notes (
  domain TEXT NOT NULL CHECK (domain IN ('update', 'crash', 'tweak', 'operation', 'telemetry')),
  target_id TEXT NOT NULL CHECK (length(target_id) BETWEEN 1 AND 80),
  status TEXT NOT NULL DEFAULT 'open' CHECK (status IN ('open', 'processing', 'resolved', 'ignored')),
  note TEXT NOT NULL DEFAULT '' CHECK (length(note) <= 1000),
  updated_at TEXT NOT NULL CHECK (length(updated_at) BETWEEN 20 AND 40),
  PRIMARY KEY (domain, target_id)
) STRICT;

CREATE TABLE IF NOT EXISTS admin_system_configs (
  key TEXT PRIMARY KEY NOT NULL CHECK (length(key) BETWEEN 1 AND 80),
  value_json TEXT NOT NULL DEFAULT '{}' CHECK (json_valid(value_json)),
  description TEXT NOT NULL DEFAULT '' CHECK (length(description) <= 300),
  published INTEGER NOT NULL DEFAULT 0 CHECK (published IN (0, 1)),
  updated_at TEXT NOT NULL CHECK (length(updated_at) BETWEEN 20 AND 40)
) STRICT;

CREATE TABLE IF NOT EXISTS admin_system_config_versions (
  id INTEGER PRIMARY KEY AUTOINCREMENT,
  key TEXT NOT NULL CHECK (length(key) BETWEEN 1 AND 80),
  value_json TEXT NOT NULL DEFAULT '{}' CHECK (json_valid(value_json)),
  actor TEXT NOT NULL DEFAULT '' CHECK (length(actor) <= 80),
  note TEXT NOT NULL DEFAULT '' CHECK (length(note) <= 300),
  created_at TEXT NOT NULL CHECK (length(created_at) BETWEEN 20 AND 40)
) STRICT;

CREATE INDEX IF NOT EXISTS admin_system_config_versions_key_idx
  ON admin_system_config_versions(key, created_at DESC);

CREATE TABLE IF NOT EXISTS admin_shared_plan_moderation (
  plan_id TEXT PRIMARY KEY NOT NULL CHECK (length(plan_id) BETWEEN 1 AND 40),
  hidden INTEGER NOT NULL DEFAULT 0 CHECK (hidden IN (0, 1)),
  reason TEXT NOT NULL DEFAULT '' CHECK (length(reason) <= 300),
  updated_at TEXT NOT NULL CHECK (length(updated_at) BETWEEN 20 AND 40)
) STRICT;

CREATE UNIQUE INDEX IF NOT EXISTS points_ledger_admin_ref_idx
  ON points_ledger(ref) WHERE reason = 'admin_adjust';

CREATE TABLE IF NOT EXISTS admin_point_code_voids (
  code_id INTEGER PRIMARY KEY NOT NULL,
  reason TEXT NOT NULL DEFAULT '' CHECK (length(reason) <= 300),
  voided_at TEXT NOT NULL CHECK (length(voided_at) BETWEEN 20 AND 40)
) STRICT;

CREATE TABLE IF NOT EXISTS admin_idempotency (
  key TEXT PRIMARY KEY NOT NULL CHECK (length(key) BETWEEN 1 AND 120),
  action TEXT NOT NULL CHECK (length(action) BETWEEN 1 AND 60),
  result_json TEXT NOT NULL DEFAULT '{}' CHECK (json_valid(result_json)),
  created_at TEXT NOT NULL CHECK (length(created_at) BETWEEN 20 AND 40)
) STRICT;
