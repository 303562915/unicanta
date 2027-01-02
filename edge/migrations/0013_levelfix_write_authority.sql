-- 级别修正 + 包新增上报的写侧权威表（0013）。
--
-- 背景：Supabase 数据面整体 402（`exceed_egress_quota`），`level_fix_vote` /
-- `level_fix_ballot_vote_v2` / `package_addition_vote` 都在那边，客户端点了没反应。做法与评论
-- （0007）、投票（0010）、帖子（0011）完全一样：D1 变成权威写入点，`levelfix-write.js` 先写这里，
-- 读侧照旧吃已有投影（`level_fixes_snapshot` / `level_fix_ballots_snapshot` /
-- `package_additions_snapshot`，分别是 0003 与 0006 建的）。
--
-- 四张表各管一件事：
--   level_fixes            —— 本机判定「通过」的级别修正行（三维度结算的产物；也是提案票的本地目标）
--   level_fix_votes        —— 提案票：一条 (提案, 身份) 一行
--   level_fix_ballots      —— 三维度选票：主键 (包, 维度, 身份)
--   package_addition_votes —— 包新增票：一条 (上报, 身份) 一行
--
-- 为什么不改那三张 `*_snapshot`：它们是公开投影，`snapshot-refresh` 会整表覆盖，写进去的值下一轮就
-- 没了；而且投影里没有 `voter`，本来也存不下「谁投的」。所以票永远落在本机的表里，票数 = 投影
-- 基线 + 本机行（与 0010 头注释同一条理由：历史票拆不回逐个人）。
--
-- 全部 IF NOT EXISTS：CI 会把 migrations 目录 apply 两遍验幂等。**不碰 `write_throttle`**
-- （0007 已建，各条限速桶共用那张表）。
--
-- 时间列的 CHECK 与 0007/0010 同一口径：UTC 六位微秒定长字符串（`2026-12-16T00:00:00.000000Z`），
-- 这样 `canonicalUtc()` 写进来的值一定过，写错的格式在 D1 这一层就被拦住。

-- ---------------------------------------------------------------- 级别修正行
-- 只装本机结算出来的 applied 行（`private.level_fix_ballot_settle` 的产物）。上游历史提案仍在
-- `level_fixes_snapshot` 里，读侧与提案票两条路都查。
CREATE TABLE IF NOT EXISTS level_fixes (
  id TEXT NOT NULL PRIMARY KEY
    CHECK (length(id) BETWEEN 1 AND 20 AND id NOT GLOB '*[^0-9]*' AND substr(id, 1, 1) <> '0'),
  pkg TEXT NOT NULL CHECK (length(pkg) BETWEEN 1 AND 200),
  -- 与 Supabase 的 `level_fixes_removal_check` 同一套值（结算只写前四个，System 留给上游）。
  removal TEXT NOT NULL CHECK (removal IN ('Recommended', 'Advanced', 'Expert', 'Unsafe', 'System')),
  -- 结算时跟着级别一起带出去的「删了会怎样」与「是不是系统应用」；没票时是 NULL。
  impact TEXT CHECK (impact IS NULL OR impact IN ('breaks', 'bootloop')),
  system_app INTEGER CHECK (system_app IS NULL OR system_app IN (0, 1)),
  note TEXT NOT NULL DEFAULT '' CHECK (length(note) <= 300),
  author TEXT NOT NULL DEFAULT '' CHECK (length(author) <= 60),
  author_id TEXT NOT NULL DEFAULT '' CHECK (length(author_id) <= 60),
  applied INTEGER NOT NULL DEFAULT 0 CHECK (applied IN (0, 1)),
  applied_at TEXT CHECK (applied_at IS NULL OR (length(applied_at) = 27 AND substr(applied_at, 20, 1) = '.'
    AND substr(applied_at, 27, 1) = 'Z'
    AND replace(replace(replace(replace(replace(applied_at, '-', ''), 'T', ''), ':', ''), '.', ''), 'Z', '')
        NOT GLOB '*[^0-9]*')),
  superseded_at TEXT CHECK (superseded_at IS NULL OR (length(superseded_at) = 27 AND substr(superseded_at, 20, 1) = '.'
    AND substr(superseded_at, 27, 1) = 'Z'
    AND replace(replace(replace(replace(replace(superseded_at, '-', ''), 'T', ''), ':', ''), '.', ''), 'Z', '')
        NOT GLOB '*[^0-9]*')),
  created_at TEXT NOT NULL CHECK (length(created_at) = 27 AND substr(created_at, 20, 1) = '.'
    AND substr(created_at, 27, 1) = 'Z'
    AND replace(replace(replace(replace(replace(created_at, '-', ''), 'T', ''), ':', ''), '.', ''), 'Z', '')
        NOT GLOB '*[^0-9]*'),
  updated_at TEXT NOT NULL CHECK (length(updated_at) = 27 AND substr(updated_at, 20, 1) = '.'
    AND substr(updated_at, 27, 1) = 'Z'
    AND replace(replace(replace(replace(replace(updated_at, '-', ''), 'T', ''), ':', ''), '.', ''), 'Z', '')
        NOT GLOB '*[^0-9]*')
) STRICT;

-- 结算与 `needed` 都按 pkg 收窄；主键是 id，前缀覆盖不到这一路。
CREATE INDEX IF NOT EXISTS level_fixes_pkg_idx
  ON level_fixes(pkg, applied DESC, created_at DESC);

-- ---------------------------------------------------------------- 提案票
-- 一条 (提案, 身份) 一行：同边重复投是覆盖同一个值，反向投原地切换（对应原函数的 ON CONFLICT）。
CREATE TABLE IF NOT EXISTS level_fix_votes (
  fix_id TEXT NOT NULL
    CHECK (length(fix_id) BETWEEN 1 AND 20 AND fix_id NOT GLOB '*[^0-9]*' AND substr(fix_id, 1, 1) <> '0'),
  -- 存的是解析出来的 principal，不是客户端自报的 voter 字符串。
  voter TEXT NOT NULL CHECK (length(voter) BETWEEN 1 AND 60),
  agree INTEGER NOT NULL CHECK (agree IN (0, 1)),
  created_at TEXT NOT NULL CHECK (length(created_at) = 27 AND substr(created_at, 20, 1) = '.'
    AND substr(created_at, 27, 1) = 'Z'
    AND replace(replace(replace(replace(replace(created_at, '-', ''), 'T', ''), ':', ''), '.', ''), 'Z', '')
        NOT GLOB '*[^0-9]*'),
  PRIMARY KEY (fix_id, voter)
) STRICT;

-- ---------------------------------------------------------------- 三维度选票
-- 三个维度各自一人一票。`unknown`（我了解过、但不表态）也是合法选项：它不进百分比分母、
-- 不参与结算、不下发，所以白名单里必须有它，而 `removal` 的 CHECK 里不能有它。
CREATE TABLE IF NOT EXISTS level_fix_ballots (
  pkg TEXT NOT NULL CHECK (length(pkg) BETWEEN 1 AND 200),
  dimension TEXT NOT NULL CHECK (dimension IN ('level', 'impact', 'system')),
  choice TEXT NOT NULL,
  voter TEXT NOT NULL CHECK (length(voter) BETWEEN 1 AND 60),
  -- 投票时带上的显示名（旧 APK 不带就是空串，历史里显示"匿名"）。
  voter_name TEXT NOT NULL DEFAULT '' CHECK (length(voter_name) <= 40),
  -- 只有级别维度会存：为什么这么判，随级别一起当下发依据。
  note TEXT NOT NULL DEFAULT '' CHECK (length(note) <= 300),
  created_at TEXT NOT NULL CHECK (length(created_at) = 27 AND substr(created_at, 20, 1) = '.'
    AND substr(created_at, 27, 1) = 'Z'
    AND replace(replace(replace(replace(replace(created_at, '-', ''), 'T', ''), ':', ''), '.', ''), 'Z', '')
        NOT GLOB '*[^0-9]*'),
  updated_at TEXT NOT NULL CHECK (length(updated_at) = 27 AND substr(updated_at, 20, 1) = '.'
    AND substr(updated_at, 27, 1) = 'Z'
    AND replace(replace(replace(replace(replace(updated_at, '-', ''), 'T', ''), ':', ''), '.', ''), 'Z', '')
        NOT GLOB '*[^0-9]*'),
  PRIMARY KEY (pkg, dimension, voter),
  CHECK (
    (dimension = 'level'  AND choice IN ('Recommended', 'Advanced', 'Expert', 'Unsafe', 'unknown'))
    OR (dimension = 'impact' AND choice IN ('breaks', 'bootloop', 'unknown'))
    OR (dimension = 'system' AND choice IN ('yes', 'no', 'unknown'))
  )
) STRICT;

-- 每投一票都要「这个包这一维度各选项几票」；主键前缀是 (pkg, dimension, voter)，计数走不到。
CREATE INDEX IF NOT EXISTS level_fix_ballots_pkg_idx
  ON level_fix_ballots(pkg, dimension);

-- ---------------------------------------------------------------- 包新增票
-- 一条 (上报, 身份) 一行：重复投 = 改票。上报本体仍在 0006 的 `package_additions_snapshot` 投影里
-- （本轮不建本地档案表：上报入口 `package_addition_add` 还没搬过来）。
CREATE TABLE IF NOT EXISTS package_addition_votes (
  addition_id TEXT NOT NULL
    CHECK (length(addition_id) BETWEEN 1 AND 20 AND addition_id NOT GLOB '*[^0-9]*'
      AND substr(addition_id, 1, 1) <> '0'),
  voter TEXT NOT NULL CHECK (length(voter) BETWEEN 1 AND 60),
  agree INTEGER NOT NULL DEFAULT 1 CHECK (agree IN (0, 1)),
  created_at TEXT NOT NULL CHECK (length(created_at) = 27 AND substr(created_at, 20, 1) = '.'
    AND substr(created_at, 27, 1) = 'Z'
    AND replace(replace(replace(replace(replace(created_at, '-', ''), 'T', ''), ':', ''), '.', ''), 'Z', '')
        NOT GLOB '*[^0-9]*'),
  PRIMARY KEY (addition_id, voter)
) STRICT;
