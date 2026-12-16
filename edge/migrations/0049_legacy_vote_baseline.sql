-- 0049：旧逐人票 / 点赞的「基线」列（方案票、包投票、描述修正票、推荐票、
-- 级别修正票、三维选票、包新增票、帖子点赞）。
--
-- 背景：0002/0003/0006 的快照投影只带聚合计数（plans_snapshot.votes、
-- package_votes_snapshot.yes/no/unknown、description_fixes_snapshot.agrees/disagrees、
-- recommendations_snapshot.agrees/disagrees、level_fixes_snapshot.agrees/disagrees、
-- level_fix_ballots_snapshot.votes、package_additions_snapshot.agrees/disagrees、
-- posts_snapshot.likes）。Supabase 时代的逐人记录没有回灌，本地票表里只有 CF 时代的新票，
-- 所以「我投过什么」在边缘读不到，而且本地票数口径是「快照 + 本机全部行」。
--
-- 现在把 Supabase 历史逐人记录导入同一张表，但给每一行打上「它已计入快照基线」的标记：
--   * plan_votes / post_likes：支持取消（原实现是删行），所以加两列
--       baseline_present = 1：这一行在导入时已经计入快照
--       active = 1：当前仍然有效；取消改为置 0（不删行，标记不丢）
--     计数 = 快照 + sum(active - baseline_present)
--   * package_votes：加 baseline_present + baseline_can_remove（三态，NULL = 不知道；
--     baseline_present 用来区分「不知道」的基线行与非基线行）
--   * description_fix_votes / recommend_votes / level_fix_votes / package_addition_votes：
--     加 baseline_agree（0/1）；改票只改 agree，baseline_agree 保留旧值
--   * level_fix_ballots：加 baseline_choice；改票只改 choice，baseline_choice 保留旧值
-- 没有取消入口的表（除 plan_votes / post_likes 外）不需要 active 列。
--
-- 新写的本地行这几列保持默认（0 / NULL），即纯增量。
-- 评论点赞（comment_likes）与印章票（package_stamp_votes）在 0037 / 之前的评论同步里已经整表
-- 回灌，读侧直接 count 该表，没有快照聚合基线，故本迁移不动它们；airport_* 已由 0044 处理。
--
-- 幂等：SQLite 没有 `ADD COLUMN IF NOT EXISTS`，照 0044 的「建新表 → 复制 → 丢旧表 → 改名 →
-- 重建索引」重建；复制只取旧表已有的列（首跑时新列还不存在，重放时新列走默认值）。
-- 挂在被重建表上的视图必须先在 0050 重建：这里先全部 DROP，0050 按新口径 CREATE。
-- 已知代价同 0044：手工再重放一遍本迁移时，基线标记会退回默认值（行本身不丢）；线上靠
-- d1_migrations 台账只跑一次。

DROP VIEW IF EXISTS plans_visible;
DROP VIEW IF EXISTS package_votes_visible;
DROP VIEW IF EXISTS description_fixes_visible;
DROP VIEW IF EXISTS recommendations_visible;
DROP VIEW IF EXISTS level_fixes_visible;
DROP VIEW IF EXISTS level_fix_ballots_visible;
DROP VIEW IF EXISTS package_additions_visible;
DROP VIEW IF EXISTS posts_visible;

-- ---------------------------------------------------------------- 方案票
CREATE TABLE IF NOT EXISTS plan_votes_v2 (
  plan_id TEXT NOT NULL
    CHECK (length(plan_id) BETWEEN 1 AND 20 AND plan_id NOT GLOB '*[^0-9]*' AND substr(plan_id, 1, 1) <> '0'),
  voter TEXT NOT NULL CHECK (length(voter) BETWEEN 1 AND 60),
  created_at TEXT NOT NULL CHECK (length(created_at) = 27 AND substr(created_at, 20, 1) = '.'
    AND substr(created_at, 27, 1) = 'Z'
    AND replace(replace(replace(replace(replace(created_at, '-', ''), 'T', ''), ':', ''), '.', ''), 'Z', '')
        NOT GLOB '*[^0-9]*'),
  baseline_present INTEGER NOT NULL DEFAULT 0 CHECK (baseline_present IN (0, 1)),
  active INTEGER NOT NULL DEFAULT 1 CHECK (active IN (0, 1)),
  PRIMARY KEY (plan_id, voter)
) STRICT;

INSERT OR IGNORE INTO plan_votes_v2 (plan_id, voter, created_at)
SELECT plan_id, voter, created_at FROM plan_votes;

DROP TABLE IF EXISTS plan_votes;

ALTER TABLE plan_votes_v2 RENAME TO plan_votes;

-- ---------------------------------------------------------------- 「可以删 / 不可以删 / 不知道」
CREATE TABLE IF NOT EXISTS package_votes_v2 (
  pkg TEXT NOT NULL CHECK (length(pkg) BETWEEN 1 AND 200),
  voter TEXT NOT NULL CHECK (length(voter) BETWEEN 1 AND 60),
  can_remove INTEGER CHECK (can_remove IS NULL OR can_remove IN (0, 1)),
  brand TEXT NOT NULL DEFAULT '' CHECK (length(brand) <= 60),
  model TEXT NOT NULL DEFAULT '' CHECK (length(model) <= 80),
  codename TEXT NOT NULL DEFAULT '' CHECK (length(codename) <= 80),
  rom TEXT NOT NULL DEFAULT '' CHECK (length(rom) <= 60),
  rom_version INTEGER NOT NULL DEFAULT 0 CHECK (rom_version >= 0),
  sdk INTEGER NOT NULL DEFAULT 0 CHECK (sdk >= 0),
  created_at TEXT NOT NULL CHECK (length(created_at) = 27 AND substr(created_at, 20, 1) = '.'
    AND substr(created_at, 27, 1) = 'Z'
    AND replace(replace(replace(replace(replace(created_at, '-', ''), 'T', ''), ':', ''), '.', ''), 'Z', '')
        NOT GLOB '*[^0-9]*'),
  updated_at TEXT NOT NULL CHECK (length(updated_at) = 27 AND substr(updated_at, 20, 1) = '.'
    AND substr(updated_at, 27, 1) = 'Z'
    AND replace(replace(replace(replace(replace(updated_at, '-', ''), 'T', ''), ':', ''), '.', ''), 'Z', '')
        NOT GLOB '*[^0-9]*'),
  baseline_present INTEGER NOT NULL DEFAULT 0 CHECK (baseline_present IN (0, 1)),
  baseline_can_remove INTEGER CHECK (baseline_can_remove IS NULL OR baseline_can_remove IN (0, 1)),
  PRIMARY KEY (pkg, voter)
) STRICT;

INSERT OR IGNORE INTO package_votes_v2 (
  pkg, voter, can_remove, brand, model, codename, rom, rom_version, sdk, created_at, updated_at
)
SELECT pkg, voter, can_remove, brand, model, codename, rom, rom_version, sdk, created_at, updated_at
  FROM package_votes;

DROP TABLE IF EXISTS package_votes;

ALTER TABLE package_votes_v2 RENAME TO package_votes;

CREATE INDEX IF NOT EXISTS package_votes_pkg_device_idx
  ON package_votes(pkg, model, rom, rom_version);

-- ---------------------------------------------------------------- 描述修正票
CREATE TABLE IF NOT EXISTS description_fix_votes_v2 (
  fix_id TEXT NOT NULL
    CHECK (length(fix_id) BETWEEN 1 AND 20 AND fix_id NOT GLOB '*[^0-9]*' AND substr(fix_id, 1, 1) <> '0'),
  voter TEXT NOT NULL CHECK (length(voter) BETWEEN 1 AND 60),
  agree INTEGER NOT NULL CHECK (agree IN (0, 1)),
  created_at TEXT NOT NULL CHECK (length(created_at) = 27 AND substr(created_at, 20, 1) = '.'
    AND substr(created_at, 27, 1) = 'Z'
    AND replace(replace(replace(replace(replace(created_at, '-', ''), 'T', ''), ':', ''), '.', ''), 'Z', '')
        NOT GLOB '*[^0-9]*'),
  baseline_agree INTEGER CHECK (baseline_agree IS NULL OR baseline_agree IN (0, 1)),
  PRIMARY KEY (fix_id, voter)
) STRICT;

INSERT OR IGNORE INTO description_fix_votes_v2 (fix_id, voter, agree, created_at)
SELECT fix_id, voter, agree, created_at FROM description_fix_votes;

DROP TABLE IF EXISTS description_fix_votes;

ALTER TABLE description_fix_votes_v2 RENAME TO description_fix_votes;

-- ---------------------------------------------------------------- 推荐条目票（recommend_votes）
CREATE TABLE IF NOT EXISTS recommend_votes_v2 (
  suggestion_id TEXT NOT NULL
    CHECK (length(suggestion_id) BETWEEN 1 AND 20 AND suggestion_id NOT GLOB '*[^0-9]*'
      AND substr(suggestion_id, 1, 1) <> '0'),
  voter TEXT NOT NULL CHECK (length(voter) BETWEEN 1 AND 60),
  agree INTEGER NOT NULL CHECK (agree IN (0, 1)),
  created_at TEXT NOT NULL CHECK (length(created_at) = 27 AND substr(created_at, 20, 1) = '.'
    AND substr(created_at, 27, 1) = 'Z'
    AND replace(replace(replace(replace(replace(created_at, '-', ''), 'T', ''), ':', ''), '.', ''), 'Z', '')
        NOT GLOB '*[^0-9]*'),
  baseline_agree INTEGER CHECK (baseline_agree IS NULL OR baseline_agree IN (0, 1)),
  PRIMARY KEY (suggestion_id, voter)
) STRICT;

INSERT OR IGNORE INTO recommend_votes_v2 (suggestion_id, voter, agree, created_at)
SELECT suggestion_id, voter, agree, created_at FROM recommend_votes;

DROP TABLE IF EXISTS recommend_votes;

ALTER TABLE recommend_votes_v2 RENAME TO recommend_votes;

-- ---------------------------------------------------------------- 帖子点赞
CREATE TABLE IF NOT EXISTS post_likes_v2 (
  post_id TEXT NOT NULL
    CHECK (length(post_id) BETWEEN 1 AND 20 AND post_id NOT GLOB '*[^0-9]*' AND substr(post_id, 1, 1) <> '0'),
  actor TEXT NOT NULL CHECK (length(actor) BETWEEN 1 AND 60),
  origin TEXT NOT NULL DEFAULT 'local' CHECK (origin IN ('supabase', 'local')),
  created_at TEXT NOT NULL CHECK (length(created_at) = 27 AND substr(created_at, 20, 1) = '.'
    AND substr(created_at, 27, 1) = 'Z'
    AND replace(replace(replace(replace(replace(created_at, '-', ''), 'T', ''), ':', ''), '.', ''), 'Z', '')
        NOT GLOB '*[^0-9]*'),
  baseline_present INTEGER NOT NULL DEFAULT 0 CHECK (baseline_present IN (0, 1)),
  active INTEGER NOT NULL DEFAULT 1 CHECK (active IN (0, 1)),
  PRIMARY KEY (post_id, actor)
) STRICT;

INSERT OR IGNORE INTO post_likes_v2 (post_id, actor, origin, created_at)
SELECT post_id, actor, origin, created_at FROM post_likes;

DROP TABLE IF EXISTS post_likes;

ALTER TABLE post_likes_v2 RENAME TO post_likes;

-- ---------------------------------------------------------------- 级别修正提案票
CREATE TABLE IF NOT EXISTS level_fix_votes_v2 (
  fix_id TEXT NOT NULL
    CHECK (length(fix_id) BETWEEN 1 AND 20 AND fix_id NOT GLOB '*[^0-9]*' AND substr(fix_id, 1, 1) <> '0'),
  voter TEXT NOT NULL CHECK (length(voter) BETWEEN 1 AND 60),
  agree INTEGER NOT NULL CHECK (agree IN (0, 1)),
  created_at TEXT NOT NULL CHECK (length(created_at) = 27 AND substr(created_at, 20, 1) = '.'
    AND substr(created_at, 27, 1) = 'Z'
    AND replace(replace(replace(replace(replace(created_at, '-', ''), 'T', ''), ':', ''), '.', ''), 'Z', '')
        NOT GLOB '*[^0-9]*'),
  baseline_agree INTEGER CHECK (baseline_agree IS NULL OR baseline_agree IN (0, 1)),
  PRIMARY KEY (fix_id, voter)
) STRICT;

INSERT OR IGNORE INTO level_fix_votes_v2 (fix_id, voter, agree, created_at)
SELECT fix_id, voter, agree, created_at FROM level_fix_votes;

DROP TABLE IF EXISTS level_fix_votes;

ALTER TABLE level_fix_votes_v2 RENAME TO level_fix_votes;

-- ---------------------------------------------------------------- 三维度选票
CREATE TABLE IF NOT EXISTS level_fix_ballots_v2 (
  pkg TEXT NOT NULL CHECK (length(pkg) BETWEEN 1 AND 200),
  dimension TEXT NOT NULL CHECK (dimension IN ('level', 'impact', 'system')),
  choice TEXT NOT NULL,
  voter TEXT NOT NULL CHECK (length(voter) BETWEEN 1 AND 60),
  voter_name TEXT NOT NULL DEFAULT '' CHECK (length(voter_name) <= 40),
  note TEXT NOT NULL DEFAULT '' CHECK (length(note) <= 300),
  created_at TEXT NOT NULL CHECK (length(created_at) = 27 AND substr(created_at, 20, 1) = '.'
    AND substr(created_at, 27, 1) = 'Z'
    AND replace(replace(replace(replace(replace(created_at, '-', ''), 'T', ''), ':', ''), '.', ''), 'Z', '')
        NOT GLOB '*[^0-9]*'),
  updated_at TEXT NOT NULL CHECK (length(updated_at) = 27 AND substr(updated_at, 20, 1) = '.'
    AND substr(updated_at, 27, 1) = 'Z'
    AND replace(replace(replace(replace(replace(updated_at, '-', ''), 'T', ''), ':', ''), '.', ''), 'Z', '')
        NOT GLOB '*[^0-9]*'),
  baseline_choice TEXT CHECK (baseline_choice IS NULL OR length(baseline_choice) BETWEEN 1 AND 40),
  PRIMARY KEY (pkg, dimension, voter),
  CHECK (
    (dimension = 'level'  AND choice IN ('Recommended', 'Advanced', 'Expert', 'Unsafe', 'unknown'))
    OR (dimension = 'impact' AND choice IN ('breaks', 'bootloop', 'unknown'))
    OR (dimension = 'system' AND choice IN ('yes', 'no', 'unknown'))
  )
) STRICT;

INSERT OR IGNORE INTO level_fix_ballots_v2 (
  pkg, dimension, choice, voter, voter_name, note, created_at, updated_at
)
SELECT pkg, dimension, choice, voter, voter_name, note, created_at, updated_at
  FROM level_fix_ballots;

DROP TABLE IF EXISTS level_fix_ballots;

ALTER TABLE level_fix_ballots_v2 RENAME TO level_fix_ballots;

-- ---------------------------------------------------------------- 包新增上报票
CREATE TABLE IF NOT EXISTS package_addition_votes_v2 (
  addition_id TEXT NOT NULL
    CHECK (length(addition_id) BETWEEN 1 AND 20 AND addition_id NOT GLOB '*[^0-9]*'
      AND substr(addition_id, 1, 1) <> '0'),
  voter TEXT NOT NULL CHECK (length(voter) BETWEEN 1 AND 60),
  agree INTEGER NOT NULL DEFAULT 1 CHECK (agree IN (0, 1)),
  created_at TEXT NOT NULL CHECK (length(created_at) = 27 AND substr(created_at, 20, 1) = '.'
    AND substr(created_at, 27, 1) = 'Z'
    AND replace(replace(replace(replace(replace(created_at, '-', ''), 'T', ''), ':', ''), '.', ''), 'Z', '')
        NOT GLOB '*[^0-9]*'),
  baseline_agree INTEGER CHECK (baseline_agree IS NULL OR baseline_agree IN (0, 1)),
  PRIMARY KEY (addition_id, voter)
) STRICT;

INSERT OR IGNORE INTO package_addition_votes_v2 (addition_id, voter, agree, created_at)
SELECT addition_id, voter, agree, created_at FROM package_addition_votes;

DROP TABLE IF EXISTS package_addition_votes;

ALTER TABLE package_addition_votes_v2 RENAME TO package_addition_votes;
