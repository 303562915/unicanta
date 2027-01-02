-- 更新诊断上报（0012）。
--
-- 背景：Supabase 数据面整体 402（`exceed_egress_quota`），`public.update_report` 从 2026-12-10 起
-- 一行都写不进去 —— 用户「检查更新 / 下载 / 安装」失败在哪一步就再也没有证据了。做法与评论
-- （0007）、投票（0010）、帖子（0011）一样：D1 变成权威写入点，`telemetry-write.js` 先写这里。
--
-- 列照 Supabase 的 `public.update_reports`（`20261124140000_update_reports.sql`）逐列对齐，名字
-- 也照抄，将来回灌能一眼对上。**没有 `code_name` 列**：原表就没有，失败原因的名字就是 `code` 里
-- 那个枚举（NETWORK / RATE_LIMITED / REFUSED_ALL_ROUTES …），再存一份中文名只会两边不同步。
--
-- 全部 IF NOT EXISTS：CI 会把 migrations 目录 apply 两遍验幂等。不碰 `write_throttle`
-- （0007 已经建了，`update_report` 是第五个共用那张表的桶）。
--
-- 时间列的 CHECK 与 0007/0011 同一口径：UTC 六位微秒定长字符串，`canonicalUtc()` 写出来的形状。
-- 长度 CHECK 只加在**边缘会截断**的那几列上，数字与原函数里的 left() 一致；platform / brand / rom
-- 原函数不截断，这里也不设上限，否则一条长字符串会让整行写不进来（503），比截断更糟。

CREATE TABLE IF NOT EXISTS update_reports (
  -- SQLite 的 INTEGER PRIMARY KEY 就是 rowid，够 replace 掉 Supabase 那个 identity 列。
  id INTEGER PRIMARY KEY,
  received_at TEXT NOT NULL CHECK (length(received_at) = 27 AND substr(received_at, 20, 1) = '.'
    AND substr(received_at, 27, 1) = 'Z'
    AND replace(replace(replace(replace(replace(received_at, '-', ''), 'T', ''), ':', ''), '.', ''), 'Z', '')
        NOT GLOB '*[^0-9]*'),
  -- 客户端自己的平台标签：android / desktop / web。
  platform TEXT NOT NULL DEFAULT 'unknown',
  -- 原函数的白名单：check / download / install / handoff（handoff = 交给了系统安装器）。
  stage TEXT NOT NULL CHECK (stage IN ('check', 'download', 'install', 'handoff')),
  outcome TEXT NOT NULL CHECK (outcome IN ('ok', 'failed', 'cancelled')),
  channel TEXT NOT NULL DEFAULT '' CHECK (length(channel) <= 20),
  version TEXT NOT NULL DEFAULT '' CHECK (length(version) <= 80),
  code TEXT NOT NULL DEFAULT '' CHECK (length(code) <= 80),
  -- 屏幕上那句话（已本地化）：用户实际看到的。
  reason TEXT NOT NULL DEFAULT '' CHECK (length(reason) <= 400),
  -- 逐通道的 pm install 原文，或抛出来的错误文本。
  detail TEXT NOT NULL DEFAULT '' CHECK (length(detail) <= 2000),
  progress INTEGER NOT NULL DEFAULT -1,
  bytes INTEGER NOT NULL DEFAULT 0,
  elapsed_ms INTEGER NOT NULL DEFAULT 0,
  canta_version TEXT NOT NULL DEFAULT '' CHECK (length(canta_version) <= 40),
  brand TEXT NOT NULL DEFAULT 'unknown',
  rom TEXT NOT NULL DEFAULT 'unknown',
  rom_version INTEGER NOT NULL DEFAULT 0,
  sdk INTEGER NOT NULL DEFAULT 0,
  -- 机型是分析的分组键：同一台机器同一个 APK 同一个理由。
  model TEXT NOT NULL DEFAULT '' CHECK (length(model) <= 80),
  codename TEXT NOT NULL DEFAULT '' CHECK (length(codename) <= 80)
) STRICT;

-- 运维看盘都从「最近」开始：按时间倒序取一页。
CREATE INDEX IF NOT EXISTS update_reports_received_idx
  ON update_reports(received_at DESC);

-- 谁装不上：照 Supabase 同名视图的口径，按 stage/outcome/code/model（连设备一起）聚合，条数倒序。
-- `select * from update_failure_summary where outcome = 'failed' order by reports desc limit 50;`
--
-- 两处与原视图不同，都因为 SQLite 没有对应函数：
--   ① 没有 `mode() within group`，所以给的是 sample_reason / sample_detail（该组里字典序最后的一条，
--      当样本用），不是众数；要众数就按 reason 再 group 一次。
--   ② 平均进度/耗时用 cast(round(...) AS INTEGER)，SQLite 的 round 回的是 REAL。
CREATE VIEW IF NOT EXISTS update_failure_summary AS
SELECT
  stage,
  outcome,
  code,
  model,
  rom,
  rom_version,
  sdk,
  canta_version,
  count(*)                                  AS reports,
  min(received_at)                          AS first_seen,
  max(received_at)                          AS last_seen,
  cast(round(avg(progress)) AS INTEGER)     AS avg_progress,
  cast(round(avg(elapsed_ms)) AS INTEGER)   AS avg_elapsed_ms,
  max(reason)                               AS sample_reason,
  max(detail)                               AS sample_detail
FROM update_reports
GROUP BY stage, outcome, code, model, rom, rom_version, sdk, canta_version
ORDER BY reports DESC;
