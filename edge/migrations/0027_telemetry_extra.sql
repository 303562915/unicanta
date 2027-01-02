-- 遥测补齐（0027）：崩溃现场 / 工具页操作 / 操作失败 / PoW 挑战与事件。
--
-- 背景同 0012：Supabase 数据面整体 402（`exceed_egress_quota`），这四组 RPC 从 2026-12-10 起
-- 一行都写不进去。`update_report` 已由 0012 接走，这一份把剩下的补齐：
--
--   20261128190000_crash_reports.sql    → public.crash_reports      + crash_report()
--   20261125140000_tweak_reports.sql    → public.tweak_reports      + tweak_report()
--   20261122180000_privilege_route.sql  → public.operation_failures + operation_failure()
--   20261116120000_telemetry_core.sql   → public.telemetry_challenges / telemetry_events
--   20261116120100_telemetry_rpc.sql    → public.challenge() / record()（pow_* 是 record 的内部函数）
--
-- 表名、列名、截断长度全部照 Supabase 原文，将来回灌一眼对得上。逐列 CHECK 的上限就是原函数里
-- 那些 `left()` 的长度；原文不截断的列（platform / brand / rom / pkg）这里也不设上限 ——
-- 设了会让一条长字符串把整行写不进来（503），比截断更糟。
--
-- **没有身份列**：原文这几张表就没有 token / device_key / IP，本份也不加。边缘侧限速 key 是 IP
-- 的散列，落在 0007 的 `write_throttle` 里，不进这几张表。
--
-- 全部 IF NOT EXISTS：CI 会把 migrations 目录 apply 两遍验幂等，一份迁移只能含可重放语句。
-- 时间列与 0007/0012 同一口径：UTC 六位微秒定长字符串，`canonicalUtc()` 写出来的形状。
--
-- 唯一一次「已存在的表加列」豁免被 0004 占了（SQLite 没有 ADD COLUMN IF NOT EXISTS），
-- 所以这一份只新建表，不动 0001..0026 里任何一张。

CREATE TABLE IF NOT EXISTS crash_reports (
  id INTEGER PRIMARY KEY,
  received_at TEXT NOT NULL CHECK (length(received_at) = 27 AND substr(received_at, 20, 1) = '.'
    AND substr(received_at, 27, 1) = 'Z'
    AND replace(replace(replace(replace(replace(received_at, '-', ''), 'T', ''), ':', ''), '.', ''), 'Z', '')
        NOT GLOB '*[^0-9]*'),
  platform TEXT NOT NULL DEFAULT 'unknown',
  canta_version TEXT NOT NULL DEFAULT '' CHECK (length(canta_version) <= 40),
  os TEXT NOT NULL DEFAULT '' CHECK (length(os) <= 120),
  crashed_at TEXT NOT NULL DEFAULT '' CHECK (length(crashed_at) <= 40),
  signature TEXT NOT NULL CHECK (length(signature) BETWEEN 1 AND 200),
  stack TEXT NOT NULL DEFAULT '' CHECK (length(stack) <= 8000),
  brand TEXT NOT NULL DEFAULT 'unknown',
  rom TEXT NOT NULL DEFAULT 'unknown',
  rom_version INTEGER NOT NULL DEFAULT 0,
  sdk INTEGER NOT NULL DEFAULT 0,
  model TEXT NOT NULL DEFAULT '' CHECK (length(model) <= 80),
  codename TEXT NOT NULL DEFAULT '' CHECK (length(codename) <= 80)
) STRICT;

CREATE INDEX IF NOT EXISTS crash_reports_received_idx ON crash_reports(received_at DESC);
CREATE INDEX IF NOT EXISTS crash_reports_signature_idx ON crash_reports(signature);
CREATE INDEX IF NOT EXISTS crash_reports_version_idx ON crash_reports(canta_version);
CREATE INDEX IF NOT EXISTS crash_reports_model_idx ON crash_reports(model);

CREATE TABLE IF NOT EXISTS tweak_reports (
  id INTEGER PRIMARY KEY,
  received_at TEXT NOT NULL CHECK (length(received_at) = 27 AND substr(received_at, 20, 1) = '.'
    AND substr(received_at, 27, 1) = 'Z'
    AND replace(replace(replace(replace(replace(received_at, '-', ''), 'T', ''), ':', ''), '.', ''), 'Z', '')
        NOT GLOB '*[^0-9]*'),
  platform TEXT NOT NULL DEFAULT 'unknown',
  tweak TEXT NOT NULL CHECK (length(tweak) BETWEEN 1 AND 60),
  stage TEXT NOT NULL CHECK (stage IN ('read', 'run', 'restore')),
  outcome TEXT NOT NULL CHECK (outcome IN ('ok', 'failed', 'unsupported', 'blocked')),
  code TEXT NOT NULL DEFAULT '' CHECK (length(code) <= 80),
  level TEXT NOT NULL DEFAULT '' CHECK (length(level) <= 40),
  config_path TEXT NOT NULL DEFAULT '' CHECK (length(config_path) <= 200),
  entries INTEGER NOT NULL DEFAULT 0 CHECK (entries BETWEEN 0 AND 10000),
  installed INTEGER NOT NULL DEFAULT 0 CHECK (installed BETWEEN 0 AND 10000),
  diagnostics TEXT NOT NULL DEFAULT '' CHECK (length(diagnostics) <= 8000),
  output TEXT NOT NULL DEFAULT '' CHECK (length(output) <= 4000),
  canta_version TEXT NOT NULL DEFAULT '' CHECK (length(canta_version) <= 40),
  brand TEXT NOT NULL DEFAULT 'unknown',
  rom TEXT NOT NULL DEFAULT 'unknown',
  rom_version INTEGER NOT NULL DEFAULT 0,
  sdk INTEGER NOT NULL DEFAULT 0,
  model TEXT NOT NULL DEFAULT '' CHECK (length(model) <= 80),
  codename TEXT NOT NULL DEFAULT '' CHECK (length(codename) <= 80)
) STRICT;

CREATE INDEX IF NOT EXISTS tweak_reports_received_idx ON tweak_reports(received_at DESC);
CREATE INDEX IF NOT EXISTS tweak_reports_tweak_idx ON tweak_reports(tweak, outcome);
CREATE INDEX IF NOT EXISTS tweak_reports_model_idx ON tweak_reports(model);
CREATE INDEX IF NOT EXISTS tweak_reports_config_idx ON tweak_reports(config_path);

CREATE TABLE IF NOT EXISTS operation_failures (
  id INTEGER PRIMARY KEY,
  received_at TEXT NOT NULL CHECK (length(received_at) = 27 AND substr(received_at, 20, 1) = '.'
    AND substr(received_at, 27, 1) = 'Z'
    AND replace(replace(replace(replace(replace(received_at, '-', ''), 'T', ''), ':', ''), '.', ''), 'Z', '')
        NOT GLOB '*[^0-9]*'),
  platform TEXT NOT NULL DEFAULT 'unknown',
  privilege TEXT NOT NULL DEFAULT '' CHECK (privilege IN ('', 'root', 'shizuku', 'dhizuku', 'none')),
  kind TEXT NOT NULL CHECK (kind IN ('uninstall', 'reinstall', 'disable', 'enable')),
  pkg TEXT NOT NULL CHECK (length(pkg) BETWEEN 1 AND 200),
  status INTEGER NOT NULL DEFAULT 0,
  message TEXT NOT NULL DEFAULT '' CHECK (length(message) <= 400),
  reason TEXT NOT NULL DEFAULT '' CHECK (length(reason) <= 400),
  advice TEXT NOT NULL DEFAULT '' CHECK (length(advice) <= 400),
  system_app INTEGER NOT NULL DEFAULT 0 CHECK (system_app IN (0, 1)),
  batch_index INTEGER NOT NULL DEFAULT 0,
  batch_size INTEGER NOT NULL DEFAULT 0,
  android_user INTEGER NOT NULL DEFAULT 0,
  app_version TEXT NOT NULL DEFAULT '' CHECK (length(app_version) <= 80),
  canta_version TEXT NOT NULL DEFAULT '' CHECK (length(canta_version) <= 40),
  brand TEXT NOT NULL DEFAULT 'unknown',
  rom TEXT NOT NULL DEFAULT 'unknown',
  rom_version INTEGER NOT NULL DEFAULT 0,
  sdk INTEGER NOT NULL DEFAULT 0,
  model TEXT NOT NULL DEFAULT '' CHECK (length(model) <= 80),
  codename TEXT NOT NULL DEFAULT '' CHECK (length(codename) <= 80)
) STRICT;

CREATE INDEX IF NOT EXISTS operation_failures_received_idx ON operation_failures(received_at DESC);
CREATE INDEX IF NOT EXISTS operation_failures_pkg_idx ON operation_failures(pkg);
CREATE INDEX IF NOT EXISTS operation_failures_kind_model_idx ON operation_failures(kind, model);
CREATE INDEX IF NOT EXISTS operation_failures_privilege_idx ON operation_failures(privilege, kind);

CREATE TABLE IF NOT EXISTS telemetry_challenges (
  challenge TEXT PRIMARY KEY NOT NULL CHECK (length(challenge) BETWEEN 32 AND 128),
  sig TEXT NOT NULL CHECK (length(sig) BETWEEN 1 AND 64),
  created_at TEXT NOT NULL CHECK (length(created_at) = 27 AND substr(created_at, 20, 1) = '.'
    AND substr(created_at, 27, 1) = 'Z'
    AND replace(replace(replace(replace(replace(created_at, '-', ''), 'T', ''), ':', ''), '.', ''), 'Z', '')
        NOT GLOB '*[^0-9]*'),
  used_at TEXT CHECK (used_at IS NULL OR (length(used_at) = 27 AND substr(used_at, 20, 1) = '.'
    AND substr(used_at, 27, 1) = 'Z'
    AND replace(replace(replace(replace(replace(used_at, '-', ''), 'T', ''), ':', ''), '.', ''), 'Z', '')
        NOT GLOB '*[^0-9]*'))
) STRICT;

CREATE INDEX IF NOT EXISTS telemetry_challenges_created_idx ON telemetry_challenges(created_at);

CREATE TABLE IF NOT EXISTS telemetry_events (
  id INTEGER PRIMARY KEY,
  received_at TEXT NOT NULL CHECK (length(received_at) = 27 AND substr(received_at, 20, 1) = '.'
    AND substr(received_at, 27, 1) = 'Z'
    AND replace(replace(replace(replace(replace(received_at, '-', ''), 'T', ''), ':', ''), '.', ''), 'Z', '')
        NOT GLOB '*[^0-9]*'),
  platform TEXT NOT NULL DEFAULT 'unknown',
  pkg TEXT NOT NULL,
  kind TEXT NOT NULL CHECK (kind IN ('uninstalled', 'survived_reboot', 'reinstalled', 'voided', 'restored')),
  cohort_week TEXT NOT NULL CHECK (cohort_week GLOB '[0-9][0-9][0-9][0-9]-[0-9][0-9]-[0-9][0-9]'),
  batch_bucket TEXT NOT NULL CHECK (batch_bucket IN ('1', '2-10', '11+')),
  brand TEXT NOT NULL DEFAULT 'unknown',
  rom TEXT NOT NULL DEFAULT 'unknown',
  rom_version INTEGER NOT NULL DEFAULT 0,
  sdk INTEGER NOT NULL DEFAULT 0
) STRICT;

CREATE INDEX IF NOT EXISTS telemetry_events_pkg_idx ON telemetry_events(pkg);
CREATE INDEX IF NOT EXISTS telemetry_events_pkg_rom_idx ON telemetry_events(pkg, rom, rom_version);
CREATE INDEX IF NOT EXISTS telemetry_events_received_idx ON telemetry_events(received_at);

-- 运维看盘的三张视图，照原文同名同口径。两处因 SQLite 能力不同而改成「取一条样本」：
-- 没有 `mode() within group`，所以 common_stack / common_diagnostics / common_message 是
-- 该组里字典序最短/最长的那一条，不是众数；要众数就按那一列再 group 一次。
CREATE VIEW IF NOT EXISTS crash_summary AS
SELECT
  signature,
  canta_version,
  model,
  rom,
  sdk,
  count(*) AS reports,
  count(distinct (coalesce(brand, '') || '|' || coalesce(model, '') || '|' || coalesce(sdk, ''))) AS devices,
  min(received_at) AS first_seen,
  max(received_at) AS last_seen,
  min(stack) AS sample_stack
FROM crash_reports
GROUP BY signature, canta_version, model, rom, sdk
ORDER BY reports DESC;

CREATE VIEW IF NOT EXISTS tweak_failure_summary AS
SELECT
  tweak,
  stage,
  outcome,
  code,
  level,
  config_path,
  model,
  rom,
  rom_version,
  sdk,
  canta_version,
  count(*) AS reports,
  min(received_at) AS first_seen,
  max(received_at) AS last_seen,
  cast(round(avg(entries)) AS INTEGER) AS avg_entries,
  min(diagnostics) AS sample_diagnostics,
  min(output) AS sample_output
FROM tweak_reports
GROUP BY tweak, stage, outcome, code, level, config_path, model, rom, rom_version, sdk, canta_version
ORDER BY reports DESC;

CREATE VIEW IF NOT EXISTS operation_failure_summary AS
SELECT
  kind,
  pkg,
  model,
  rom,
  rom_version,
  sdk,
  count(*) AS refusals,
  count(distinct status) AS distinct_statuses,
  min(received_at) AS first_seen,
  max(received_at) AS last_seen,
  max(status) AS sample_status,
  max(message) AS sample_message,
  min(nullif(reason, '')) AS example_reason
FROM operation_failures
GROUP BY kind, pkg, model, rom, rom_version, sdk
ORDER BY refusals DESC;
