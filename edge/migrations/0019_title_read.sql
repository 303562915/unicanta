-- 称号读侧（0019）：`titles_for` / `titles_of` / `title_progress` 搬到 D1 需要的索引 + 两张极小的表。
--
-- 为什么不建宽表：原文（server/supabase/migrations/20261204030000_user_titles.sql）的判定全部**现算**，
-- 称号不是一份可以冗余下来的状态。所以这里只有两类东西：
--   * 三条索引 —— 让每条计数都走「等值条件 + 索引」，不做整表扫（2026-12-15 那次 8.3M 行读就是账单事故）；
--   * 两张极小表 —— 一张放「元老」的边界值（原文要算 `min(canta_users.id) + 499`，那是整表聚合），
--     一张镜像原文 `private.user_titles` 的手工授予（维护者称号从行为里推不出来）。
--
-- 一列既有表都不动，也没有 ALTER：`plans_snapshot` / `sponsor_entries_snapshot` / `comments` 原样保留。
-- 全 `IF NOT EXISTS`：`edge/scripts/verify-writes-sqlite.mjs` 会把 migrations 目录整个 apply 两遍验幂等。

-- ---------------------------------------------------------------- 索引

-- `plans_snapshot` 原来只有 (brand, model, rom, rom_version) 一条索引，「这个人传过几个方案」是按 owner
-- 查的，没这条就是整表扫。0002 建表时没有这个查询形态，所以补在这里而不是改 0002。
CREATE INDEX IF NOT EXISTS plans_snapshot_owner_idx ON plans_snapshot(owner);

-- 同上：赞助墙投影只有 id 主键与 source_id_order 唯一索引，原文「未隐藏、未匿名」是按 owner 数的。
CREATE INDEX IF NOT EXISTS sponsor_entries_snapshot_owner_idx ON sponsor_entries_snapshot(owner);

-- 评论的两个数（条数 + 覆盖页面数）都只按作者收窄。0007 的 comments_author_idx 是
-- (author_id, created_at DESC)，取一条作者的全部行之后还要回表读 kind/target；这条是覆盖索引，
-- 两个数都只读索引项。`WHERE deleted_at IS NULL` 让墓碑行不进索引（原文删除是物理删，本侧是墓碑）。
CREATE INDEX IF NOT EXISTS comments_author_titles_idx
  ON comments(author_id, kind, target) WHERE deleted_at IS NULL;

-- 原文 `title_progress` 里那句 `u.id <= (select min(v.id) + 499 from public.canta_users v)` 是整表聚合。
-- 每次请求都跑一遍就是给账单挖坑，所以边界值算一次落这张表（键只有一行）。
CREATE TABLE IF NOT EXISTS title_read_cache (
  key        TEXT PRIMARY KEY NOT NULL CHECK (length(key) BETWEEN 1 AND 64),
  value      TEXT NOT NULL DEFAULT '' CHECK (length(value) <= 64),
  -- 口径照写侧的 canonicalUtc()：27 位、六位小数、以 Z 结尾。
  updated_at TEXT NOT NULL CHECK (length(updated_at) = 27 AND substr(updated_at, 20, 1) = '.'
    AND substr(updated_at, 27, 1) = 'Z'
    AND replace(replace(replace(replace(replace(updated_at, '-', ''), 'T', ''), ':', ''), '.', ''), 'Z', '')
        NOT GLOB '*[^0-9]*')
) STRICT;

-- --------------------------------8----------------------------------------------------------------
-- 手工授予：`private.user_titles` 的镜像。维护者称号没法从行为推出来，原文靠这张表。
--
-- 只留判定真正用到的列（owner / title / 生效区间）。`variant` / `note` 原文也没在 `titles_for` 里读过 ——
-- 标签与配色在目录里写死（'维护者' / 'gold'）。空表 = 没人被授予，与原文对未授予者的行为一致。
CREATE TABLE IF NOT EXISTS title_grant (
  owner      TEXT NOT NULL CHECK (length(owner) BETWEEN 1 AND 40),
  title      TEXT NOT NULL CHECK (length(title) BETWEEN 1 AND 32),
  -- 原文按 granted_at 排序（`jsonb_agg(x.title order by x.granted_at)`）。
  granted_at TEXT NOT NULL CHECK (length(granted_at) = 27 AND substr(granted_at, 20, 1) = '.'
    AND substr(granted_at, 27, 1) = 'Z'
    AND replace(replace(replace(replace(replace(granted_at, '-', ''), 'T', ''), ':', ''), '.', ''), 'Z', '')
        NOT GLOB '*[^0-9]*'),
  -- 原文：`x.expires_at is null or x.expires_at > now()`。两种规范串定长，文本序就是时间序。
  expires_at TEXT CHECK (expires_at IS NULL OR (length(expires_at) = 27 AND substr(expires_at, 20, 1) = '.'
    AND substr(expires_at, 27, 1) = 'Z'
    AND replace(replace(replace(replace(replace(expires_at, '-', ''), 'T', ''), ':', ''), '.', ''), 'Z', '')
        NOT GLOB '*[^0-9]*')),
  PRIMARY KEY (owner, title)
) STRICT;
