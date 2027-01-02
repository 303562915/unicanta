-- 用户产内容的三条写侧权威表（0014）。
--
-- 背景与 0007 / 0010 / 0011 / 0013 完全一样：Supabase 数据面整体 402（`exceed_egress_quota`），
-- `package_addition_add` / `stamp_vote` / `plan_submit` 都在那边，客户端点了没反应。做法照那四份：
-- D1 变成权威写入点，`content-write.js` 先写这里，读侧照旧吃已有投影。
--
-- 四张（五张）表各管一件事：
--   package_additions      —— 本机提交的「总库里没有这个包」档案（对应 public.package_additions）
--   package_stamp_votes    —— 印章票：主键 (包, 身份)，一人一包一枚章，改票就是覆盖
--   package_stamps         —— 已经盖上去的那一枚主章（结算产物，等于 public.package_stamps）
--   upload_nonce           —— 上传挑战：对应 private.upload_nonce，绑 IP、5 分钟、一次性
--   plans                  —— 本机提交的方案（对应 public.plans；投影在 0002 的 plans_snapshot）
--
-- 为什么档案本体要落本地：`package_additions_snapshot` / `plans_snapshot` 是公开投影，
-- `snapshot-refresh` 会整表覆盖，写进去的值下一轮就没了；而且投影里没有 `device`、`author_id`
-- 这类只有写侧才知道的列（0006 头注释明确写了 device 不投影）。所以写侧自己记账。
--
-- 全部 IF NOT EXISTS：CI 会把 migrations 目录 apply 两遍验幂等。**不碰 `write_throttle`**
-- （0007 已建，各条限速桶共用那张表），也**不改任何 `*_snapshot`**。
--
-- 时间列的 CHECK 与 0007/0010/0013 同一口径：UTC 六位微秒定长字符串（`2026-12-16T00:00:00.000000Z`），
-- 这样 `canonicalUtc()` 写进来的值一定过，写错的格式在 D1 这一层就被拦住。

-- ---------------------------------------------------------------- 包新增上报档案
-- 只装本机提交的包。上游已有档案（含已 published 的）仍在 0006 的 `package_additions_snapshot` 里，
-- 写侧先查投影，投影里有就不动它 —— 那份不归我们改。
CREATE TABLE IF NOT EXISTS package_additions (
  id TEXT NOT NULL PRIMARY KEY
    CHECK (length(id) BETWEEN 1 AND 20 AND id NOT GLOB '*[^0-9]*' AND substr(id, 1, 1) <> '0'),
  -- 与 Supabase 的 `package_additions_pkg_check` 同一条规则：至少两段、只含字母数字下划线。
  pkg TEXT NOT NULL UNIQUE CHECK (
    length(pkg) BETWEEN 3 AND 200
    AND substr(pkg, 1, 1) GLOB '[A-Za-z]'
    AND pkg NOT GLOB '*[^A-Za-z0-9_.]*'
    AND instr(pkg, '.') > 1
    AND instr(pkg, '..') = 0
    AND substr(pkg, -1, 1) <> '.'
  ),
  name TEXT NOT NULL CHECK (length(name) BETWEEN 1 AND 80),
  removal TEXT NOT NULL CHECK (removal IN ('Recommended', 'Advanced', 'Expert', 'Unsafe', 'System')),
  -- 原函数 `length(notes_text) < 4` 即拒，上界是 left(…, 400)。
  notes TEXT NOT NULL CHECK (length(notes) BETWEEN 4 AND 400),
  device TEXT NOT NULL DEFAULT '' CHECK (length(device) <= 120),
  author TEXT NOT NULL DEFAULT '' CHECK (length(author) <= 60),
  author_id TEXT NOT NULL DEFAULT '' CHECK (length(author_id) <= 60),
  -- 票够（needed = 1）+ 认同率过 60% 就是 1。**不代表已下发**：要等工作流并进 bloat_extra.json。
  applied INTEGER NOT NULL DEFAULT 0 CHECK (applied IN (0, 1)),
  applied_at TEXT CHECK (applied_at IS NULL OR (length(applied_at) = 27 AND substr(applied_at, 20, 1) = '.'
    AND substr(applied_at, 27, 1) = 'Z'
    AND replace(replace(replace(replace(replace(applied_at, '-', ''), 'T', ''), ':', ''), '.', ''), 'Z', '')
        NOT GLOB '*[^0-9]*')),
  -- 本机永远不会置 1：published 是「已经写进 bloat_extra.json」，只有上游工作流说了算。
  published INTEGER NOT NULL DEFAULT 0 CHECK (published IN (0, 1)),
  published_at TEXT CHECK (published_at IS NULL OR (length(published_at) = 27 AND substr(published_at, 20, 1) = '.'
    AND substr(published_at, 27, 1) = 'Z'
    AND replace(replace(replace(replace(replace(published_at, '-', ''), 'T', ''), ':', ''), '.', ''), 'Z', '')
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

-- 上报列表按「票够、还没下发」筛（与 `package_addition_pending()` 同一个 WHERE）。
CREATE INDEX IF NOT EXISTS package_additions_applied_idx
  ON package_additions(applied, created_at DESC);

-- ---------------------------------------------------------------- 印章票
-- 一人一包一枚章：换一枚就是覆盖同一行（原表 primary key 也是 (pkg, voter)）。
-- 六个词与客户端 `Stamps.TITLES` 和 `.github/sql/package_stamps.sql` 的 CHECK 必须一致，
-- 否则新词投上去会被 D1 拦住（原函数是静默回 null）。
CREATE TABLE IF NOT EXISTS package_stamp_votes (
  pkg TEXT NOT NULL CHECK (length(pkg) BETWEEN 1 AND 200),
  title TEXT NOT NULL CHECK (title IN ('毒瘤', '病毒', '远控', '木马', '广告', '弹窗')),
  voter TEXT NOT NULL CHECK (length(voter) BETWEEN 1 AND 60),
  voter_name TEXT NOT NULL DEFAULT '' CHECK (length(voter_name) <= 40),
  -- 原函数改票时把 created_at 也刷成 now()，这里照做（留 updated_at 是为了排序不歧义）。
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

-- 每次盖章都要「这个包每枚章几票」：主键前缀是 (pkg, voter)，按 title 计数走不到索引。
CREATE INDEX IF NOT EXISTS package_stamp_votes_pkg_idx
  ON package_stamp_votes(pkg, title);

-- ---------------------------------------------------------------- 已盖上的主章
-- 一个包只盖一枚；章不经投票撤销（认定过的事不因为票数回落就撤回），所以这里是 upsert 而不是删。
CREATE TABLE IF NOT EXISTS package_stamps (
  pkg TEXT NOT NULL PRIMARY KEY CHECK (length(pkg) BETWEEN 1 AND 200),
  title TEXT NOT NULL CHECK (title IN ('毒瘤', '病毒', '远控', '木马', '广告', '弹窗')),
  votes INTEGER NOT NULL CHECK (votes >= 0),
  applied_at TEXT NOT NULL CHECK (length(applied_at) = 27 AND substr(applied_at, 20, 1) = '.'
    AND substr(applied_at, 27, 1) = 'Z'
    AND replace(replace(replace(replace(replace(applied_at, '-', ''), 'T', ''), ':', ''), '.', ''), 'Z', '')
        NOT GLOB '*[^0-9]*')
) STRICT;

-- ---------------------------------------------------------------- 上传挑战
-- 对应 private.upload_nonce：绑来源 IP、5 分钟内可用、用一次即作废。
-- nonce 是 64 位小写 hex（PG 那边是两个去掉横线的 uuid 拼起来，长度一样）。
CREATE TABLE IF NOT EXISTS upload_nonce (
  nonce TEXT NOT NULL PRIMARY KEY
    CHECK (length(nonce) = 64 AND nonce NOT GLOB '*[^0-9a-f]*'),
  kind TEXT NOT NULL DEFAULT 'plan_submit' CHECK (kind IN ('plan_submit')),
  ip TEXT NOT NULL DEFAULT 'unknown' CHECK (length(ip) BETWEEN 1 AND 60),
  issued_at TEXT NOT NULL CHECK (length(issued_at) = 27 AND substr(issued_at, 20, 1) = '.'
    AND substr(issued_at, 27, 1) = 'Z'
    AND replace(replace(replace(replace(replace(issued_at, '-', ''), 'T', ''), ':', ''), '.', ''), 'Z', '')
        NOT GLOB '*[^0-9]*'),
  used_at TEXT CHECK (used_at IS NULL OR (length(used_at) = 27 AND substr(used_at, 20, 1) = '.'
    AND substr(used_at, 27, 1) = 'Z'
    AND replace(replace(replace(replace(replace(used_at, '-', ''), 'T', ''), ':', ''), '.', ''), 'Z', '')
        NOT GLOB '*[^0-9]*'))
) STRICT;

-- 每次签发都顺手清掉 30 分钟前的行（原函数那句 delete），清理按这列扫。
CREATE INDEX IF NOT EXISTS upload_nonce_issued_idx
  ON upload_nonce(issued_at);

-- ---------------------------------------------------------------- 方案
-- 列与 0002 的 `plans_snapshot` 对齐（少 `source_id_order` / `snapshot_generation` / `votes` /
-- `comments` —— 那四列是投影的记账，票数与评论数在 `plan_votes` / `comments` 里另算），
-- 多 `proof_level` / `submit_ip` 两列审计（对应 `plan_upload_proof` 那次改动）。
CREATE TABLE IF NOT EXISTS plans (
  id TEXT NOT NULL PRIMARY KEY
    CHECK (length(id) BETWEEN 1 AND 20 AND id NOT GLOB '*[^0-9]*' AND substr(id, 1, 1) <> '0'),
  brand TEXT NOT NULL CHECK (length(brand) BETWEEN 1 AND 60),
  model TEXT NOT NULL CHECK (length(model) BETWEEN 1 AND 80),
  market_name TEXT NOT NULL DEFAULT '' CHECK (length(market_name) <= 80),
  codename TEXT NOT NULL DEFAULT '' CHECK (length(codename) <= 80),
  rom TEXT NOT NULL CHECK (length(rom) BETWEEN 1 AND 60),
  rom_version INTEGER NOT NULL DEFAULT 0 CHECK (rom_version >= 0),
  rom_build TEXT NOT NULL DEFAULT '' CHECK (length(rom_build) <= 60),
  sdk INTEGER NOT NULL DEFAULT 0 CHECK (sdk >= 0),
  title TEXT NOT NULL CHECK (length(title) BETWEEN 1 AND 120),
  note TEXT NOT NULL DEFAULT '' CHECK (length(note) <= 2000),
  -- 包列表存 JSON 文本：投影（`plans_snapshot.packages_json`）本来就是这么存的。
  packages_json TEXT NOT NULL CHECK (json_valid(packages_json)),
  -- 原函数只收 `reboot_verified = true` 的上传，所以本地行这一列恒为 1。
  reboot_verified INTEGER NOT NULL DEFAULT 1 CHECK (reboot_verified IN (0, 1)),
  rebooted_at TEXT NOT NULL CHECK (length(rebooted_at) = 27 AND substr(rebooted_at, 20, 1) = '.'
    AND substr(rebooted_at, 27, 1) = 'Z'
    AND replace(replace(replace(replace(replace(rebooted_at, '-', ''), 'T', ''), ':', ''), '.', ''), 'Z', '')
        NOT GLOB '*[^0-9]*'),
  reporter TEXT NOT NULL DEFAULT '' CHECK (length(reporter) <= 120),
  owner TEXT NOT NULL DEFAULT '' CHECK (length(owner) <= 120),
  is_test INTEGER NOT NULL DEFAULT 0 CHECK (is_test IN (0, 1)),
  -- `challenge` = 带过服务端签发的挑战；没带就是 `self-reported`（与 plans.proof_level 同一套值）。
  proof_level TEXT NOT NULL DEFAULT 'self-reported'
    CHECK (proof_level IN ('challenge', 'self-reported')),
  submit_ip TEXT NOT NULL DEFAULT '' CHECK (length(submit_ip) <= 60),
  created_at TEXT NOT NULL CHECK (length(created_at) = 27 AND substr(created_at, 20, 1) = '.'
    AND substr(created_at, 27, 1) = 'Z'
    AND replace(replace(replace(replace(replace(created_at, '-', ''), 'T', ''), ':', ''), '.', ''), 'Z', '')
        NOT GLOB '*[^0-9]*'),
  updated_at TEXT NOT NULL CHECK (length(updated_at) = 27 AND substr(updated_at, 20, 1) = '.'
    AND substr(updated_at, 27, 1) = 'Z'
    AND replace(replace(replace(replace(replace(updated_at, '-', ''), 'T', ''), ':', ''), '.', ''), 'Z', '')
        NOT GLOB '*[^0-9]*')
) STRICT;

-- 「我传过的方案」按 owner 查；列表按时间倒序（与 `plans_for` 的 ORDER BY 一致）。
CREATE INDEX IF NOT EXISTS plans_owner_idx ON plans(owner, created_at DESC, id DESC);
CREATE INDEX IF NOT EXISTS plans_created_idx ON plans(created_at DESC, id DESC);
