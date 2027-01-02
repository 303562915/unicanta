-- 影子评论补 `author_id`。
--
-- 为什么：上游 `public.community_comments.author_id`（`text not null default ''`，注释写明「我的评论」
-- 与删除都按它认）在 0001 建影子表时漏了，只留了显示名 `author`。少这一列有两处在悄悄算错：
--   * 0019 的 `reviewer_10/50/200` 按 `author_id` 数评论 —— 影子行数不进去，老用户凭空掉称号；
--   * 0018 的 `reply` 只能按显示名认「我的评论」—— 改名后旧评论认不出、同名会串号。
--
-- 手法：SQLite 没有 `ADD COLUMN IF NOT EXISTS`，照 0003 那套「建新表 → 复制 → 丢旧表 → 改名」重建。
-- 三处必须照做，否则 CI 的「整份重放一遍」会红：
--   1. 复制在丢之前，且**只按 0001 的 15 个列名取值** —— 首跑时旧表没有 `author_id`，重放时旧表有；
--      只写旧列名两种形状都能跑（新列走 `DEFAULT ''`）。反过来写 `author_id` 会让首跑炸。
--   2. 表之外的附属对象一并带过来：0001 的两个部分索引、0018 的 `comment_shadow_author_idx`、
--      以及 0009 的 `comments_visible` 视图 —— 它们都挂在被丢掉的旧表上。
--   3. 视图要先拆后装：SQLite 的 `ALTER TABLE … RENAME` 会重解析引用它的视图，旧表被丢掉的那一刻
--      视图是悬空的，改名会直接报 `error in view comments_visible: no such table`（实测）。
--
-- 已知代价：重放时新列的既有值退回 `DEFAULT ''`（行本身不丢）。要连值一起保留只有两条路，
-- 两条在本仓库都走不通：SQLite 没有条件 DDL；触发器 body 里的分号会被
-- `apply-d1-migrations.mjs` / `verify-writes-sqlite.mjs` 的裸分号切分切碎。生产靠 `d1_migrations`
-- 台账只跑一次，CI 重放时这张表是空的，所以代价只落在「有人手工再跑一遍 0022」。
--
-- 回滚：重建失败时数据在 `community_comments_shadow_v2`（复制已完成、旧表已丢）或旧表还在
-- （复制之前就失败）。详见 session-tasks/edge-shadow-author-id.md。

-- ---------------------------------------------------------------- 先拆掉挂在这张表上的视图

DROP VIEW IF EXISTS comments_visible;

-- ---------------------------------------------------------------- 新表：0001 的全部列 + author_id

CREATE TABLE IF NOT EXISTS community_comments_shadow_v2 (
  source_system TEXT NOT NULL CHECK (source_system = 'supabase'),
  source_id TEXT NOT NULL CHECK (length(source_id) > 0 AND source_id NOT GLOB '*[^0-9]*' AND substr(source_id, 1, 1) BETWEEN '1' AND '9'),
  source_id_order TEXT NOT NULL CHECK (length(source_id_order) = 128 AND source_id_order NOT GLOB '*[^0-9]*'),
  source_version TEXT NOT NULL CHECK (length(source_version) > 0 AND source_version NOT GLOB '*[^0-9]*'),
  source_version_order TEXT NOT NULL CHECK (length(source_version_order) = 128 AND source_version_order NOT GLOB '*[^0-9]*'),
  created_at_order TEXT CHECK (created_at_order IS NULL OR (length(created_at_order) = 27 AND substr(created_at_order, 5, 1) = '-' AND substr(created_at_order, 8, 1) = '-' AND substr(created_at_order, 11, 1) = 'T' AND substr(created_at_order, 14, 1) = ':' AND substr(created_at_order, 17, 1) = ':' AND substr(created_at_order, 20, 1) = '.' AND substr(created_at_order, 27, 1) = 'Z' AND replace(replace(replace(replace(replace(created_at_order, '-', ''), 'T', ''), ':', ''), '.', ''), 'Z', '') NOT GLOB '*[^0-9]*')),
  kind TEXT CHECK (kind IN ('plan', 'app', 'recommend', 'airport')),
  target TEXT,
  parent_source_id TEXT,
  author TEXT,
  -- 与上游同一口径：没有身份号就是空串，不是 NULL（读侧一律按 `author_id <> ''` 判断「认得出人」）。
  author_id TEXT NOT NULL DEFAULT '',
  device_model TEXT,
  system_name TEXT,
  body TEXT,
  created_at TEXT,
  deleted_at TEXT,
  PRIMARY KEY (source_system, source_id)
) STRICT;

-- 复制：只在丢表之前，且只取 0001 的列。`author_id` 不在这里出现（首跑时它还不存在）。
INSERT OR IGNORE INTO community_comments_shadow_v2 (
  source_system, source_id, source_id_order, source_version, source_version_order, created_at_order,
  kind, target, parent_source_id, author, device_model, system_name, body, created_at, deleted_at
) SELECT
  source_system, source_id, source_id_order, source_version, source_version_order, created_at_order,
  kind, target, parent_source_id, author, device_model, system_name, body, created_at, deleted_at
FROM community_comments_shadow;

-- 换名：旧表在这一行之后不再存在。
DROP TABLE IF EXISTS community_comments_shadow;

ALTER TABLE community_comments_shadow_v2 RENAME TO community_comments_shadow;

-- ---------------------------------------------------------------- 索引：0001 的两个 + 0018 的一个 + 新列的

-- 这两条逐字照 0001，读侧分页靠它们。
CREATE INDEX IF NOT EXISTS comment_shadow_thread_idx
  ON community_comments_shadow(kind, target, created_at_order DESC, source_id_order DESC)
  WHERE deleted_at IS NULL;
CREATE INDEX IF NOT EXISTS comment_shadow_parent_idx
  ON community_comments_shadow(source_system, parent_source_id)
  WHERE parent_source_id IS NOT NULL AND deleted_at IS NULL;

-- 逐字照 0018：显示名兜底那条路（`author = 名字`）还留着，这条不能少。
CREATE INDEX IF NOT EXISTS comment_shadow_author_idx
  ON community_comments_shadow(author)
  WHERE deleted_at IS NULL;

-- 新列的索引：称号计数与「我的评论」都按 `author_id` 等值收窄，没有它每次都是整表扫
-- （免费额度 5M 行/天，2026-12-15 已经因为整表扫挂过一次）。
CREATE INDEX IF NOT EXISTS comment_shadow_author_id_idx
  ON community_comments_shadow(author_id)
  WHERE deleted_at IS NULL;

-- ---------------------------------------------------------------- 把 0009 的视图装回去
--
-- 定义逐字抄自 0009_comments_visible.sql（这段必须在表换名之后才建，而换名又会拆掉它，
-- 所以只能在这里重写一遍）。**改 0009 的视图就必须同步改这里**，否则首跑与重放的最终状态不一致。

CREATE VIEW comments_visible AS
SELECT
  source_system,
  source_id,
  source_id_order,
  parent_source_id,
  kind,
  target,
  author,
  device_model,
  system_name,
  body,
  created_at,
  created_at_order,
  deleted_at
FROM community_comments_shadow
WHERE source_system = 'supabase' AND deleted_at IS NULL
UNION ALL
SELECT
  'edge' AS source_system,
  id AS source_id,
  substr(hex(zeroblob(64)), 1, 128 - length(id)) || id AS source_id_order,
  parent_id AS parent_source_id,
  kind AS kind,
  target AS target,
  author AS author,
  device_model AS device_model,
  system_name AS system_name,
  body AS body,
  created_at AS created_at,
  created_at AS created_at_order,
  NULL AS deleted_at
FROM comments
WHERE deleted_at IS NULL
  AND length(created_at) = 27
  AND substr(created_at, 5, 1) = '-'
  AND substr(created_at, 8, 1) = '-'
  AND substr(created_at, 11, 1) = 'T'
  AND substr(created_at, 14, 1) = ':'
  AND substr(created_at, 17, 1) = ':'
  AND substr(created_at, 20, 1) = '.'
  AND substr(created_at, 27, 1) = 'Z';
