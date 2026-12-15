-- 投票写侧权威表（0010）。
--
-- 背景：Supabase 的数据面整体 402（`exceed_egress_quota`），`plan_vote` / `package_vote_choice` /
-- `description_fix_vote` / `recommend_suggestion_vote` 这四个写函数一起挂了，客户端现在点的每一票
-- 都落不到任何地方。做法与评论（0007）完全一样：D1 变成权威写入点，`vote-write.js` 先写这里，
-- 读侧照旧吃 0002/0003 的快照投影。
--
-- 为什么要「快照基线 + 本地票」而不是从 0 重算：`package_votes_snapshot` 只有三格合计（连设备列
-- 都没有），`plans_snapshot.votes` 只有一个数——历史票没法拆回到逐个人。所以这四个表只装**边缘
-- 收下的新票**，票数由 `vote-write.js` 把快照基线加上本地行算出来。这也意味着同一个身份在
-- Supabase 时代投过一票、现在再投一票，本地会多算一格；这是投影的代价，不是幂等坏了
-- （同一身份对同一目标在本地只会有一行）。
--
-- 全部 IF NOT EXISTS：CI 会把 migrations 目录 apply 两遍验幂等。不碰 `write_throttle`
-- （0007 已经建了，四条限速桶共用那张表）。
--
-- 时间列的 CHECK 与 0007 同一口径：UTC 六位微秒定长字符串（`2026-12-16T00:00:00.000000Z`），
-- 这样 `canonicalUtc()` 写进来的值一定过，写错的格式在 D1 这一层就被拦住。

-- ---------------------------------------------------------------- 方案票
-- 一条 (方案, 身份) 一行：第二次投同一票是 DO NOTHING，取消是删掉这一行（对应 `plan_unvote`）。
CREATE TABLE IF NOT EXISTS plan_votes (
  plan_id TEXT NOT NULL
    CHECK (length(plan_id) BETWEEN 1 AND 20 AND plan_id NOT GLOB '*[^0-9]*' AND substr(plan_id, 1, 1) <> '0'),
  -- 存的是解析出来的 principal（数字 id），不是客户端自报的 voter 字符串。
  voter TEXT NOT NULL CHECK (length(voter) BETWEEN 1 AND 60),
  created_at TEXT NOT NULL CHECK (length(created_at) = 27 AND substr(created_at, 20, 1) = '.'
    AND substr(created_at, 27, 1) = 'Z'
    AND replace(replace(replace(replace(replace(created_at, '-', ''), 'T', ''), ':', ''), '.', ''), 'Z', '')
        NOT GLOB '*[^0-9]*'),
  PRIMARY KEY (plan_id, voter)
) STRICT;

-- ---------------------------------------------------------------- 「可以删 / 不可以删 / 不知道」
-- 三态照 Supabase 的 `package_votes.can_remove`：1 = 可以删、0 = 不可以删、NULL = 不知道。
-- 「不知道」不进任何比例，所以它必须是一个能表达 NULL 的列，而不是再塞一个布尔默认值。
-- 设备列是这张表自己的价值：本机作用域的票数（yes/no/unknown）与按系统版本的明细都靠它们算，
-- 快照那边一格设备信息都没有。
CREATE TABLE IF NOT EXISTS package_votes (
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
  PRIMARY KEY (pkg, voter)
) STRICT;

-- 本机作用域与按系统版本的明细都要先按 pkg 收窄再按 model/rom 分组，主键前缀覆盖不到这一路。
CREATE INDEX IF NOT EXISTS package_votes_pkg_device_idx
  ON package_votes(pkg, model, rom, rom_version);

-- ---------------------------------------------------------------- 描述修正票
-- 一条 (修正, 身份) 一行：赞同/不赞同切换是 UPSERT 覆盖 `agree`，不会多出第二票。
CREATE TABLE IF NOT EXISTS description_fix_votes (
  fix_id TEXT NOT NULL
    CHECK (length(fix_id) BETWEEN 1 AND 20 AND fix_id NOT GLOB '*[^0-9]*' AND substr(fix_id, 1, 1) <> '0'),
  voter TEXT NOT NULL CHECK (length(voter) BETWEEN 1 AND 60),
  agree INTEGER NOT NULL CHECK (agree IN (0, 1)),
  created_at TEXT NOT NULL CHECK (length(created_at) = 27 AND substr(created_at, 20, 1) = '.'
    AND substr(created_at, 27, 1) = 'Z'
    AND replace(replace(replace(replace(replace(created_at, '-', ''), 'T', ''), ':', ''), '.', ''), 'Z', '')
        NOT GLOB '*[^0-9]*'),
  PRIMARY KEY (fix_id, voter)
) STRICT;

-- ---------------------------------------------------------------- 推荐条目票
-- 与描述修正票同构：一条 (条目, 身份) 一行，改主意就是覆盖那一行。
CREATE TABLE IF NOT EXISTS recommend_votes (
  suggestion_id TEXT NOT NULL
    CHECK (length(suggestion_id) BETWEEN 1 AND 20 AND suggestion_id NOT GLOB '*[^0-9]*'
      AND substr(suggestion_id, 1, 1) <> '0'),
  voter TEXT NOT NULL CHECK (length(voter) BETWEEN 1 AND 60),
  agree INTEGER NOT NULL CHECK (agree IN (0, 1)),
  created_at TEXT NOT NULL CHECK (length(created_at) = 27 AND substr(created_at, 20, 1) = '.'
    AND substr(created_at, 27, 1) = 'Z'
    AND replace(replace(replace(replace(replace(created_at, '-', ''), 'T', ''), ':', ''), '.', ''), 'Z', '')
        NOT GLOB '*[^0-9]*'),
  PRIMARY KEY (suggestion_id, voter)
) STRICT;
