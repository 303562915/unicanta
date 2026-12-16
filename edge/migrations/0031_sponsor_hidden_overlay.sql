-- 赞助墙：投影旧账的「摘掉」（0031）。
--
-- 为什么：`sponsor_hide` 只翻本机表 `sponsor_entries.hidden`，而 Supabase 时代记的赞助落在
-- `sponsor_entries_snapshot` 里（0006 的刷新脚本已把当时隐藏的行滤掉，之后不会再更新）。于是出现
-- 两条只能看不能修的缝：
--   * 本机 `UPDATE` 一行都碰不到投影行 → `sponsor_hide` 回 false，榜上照旧显示那一笔；
--   * 想「按 id 折叠」也没处落 —— 投影表是整表覆盖的，往里加 `hidden` 列下一轮导入就被抹平。
-- 做法照 0025 的 `content_deletions`：不动投影表，另起一张 overlay，视图里 `WHERE NOT EXISTS` 叠上去。
--
-- 表只记「谁把哪一笔按住了」，不含金额、不含名字，也没有任何凭据列。
-- `source_system` 与 0022 的影子表同一套取值：今天只有 'supabase' 这一支（本机行有 `hidden` 列，
-- 不需要 overlay）；写侧常量在 `post-write.js` 的 `SPONSOR_OVERLAY_INSERT_SQL`。
--
-- 幂等：`CREATE TABLE IF NOT EXISTS` + `DROP VIEW IF EXISTS` + `CREATE VIEW`，整份重放两遍不炸。
-- 不碰 `sponsor_entries_snapshot`、不碰 `sponsor_entries`、不改 0006 与 0015。

CREATE TABLE IF NOT EXISTS sponsor_hidden_overlay (
  source_system TEXT NOT NULL CHECK (source_system IN ('supabase', 'edge')),
  -- 与 0006 的 `sponsor_entries_snapshot.id` 同一口径（十进制 TEXT，不补零、首字符不为 0）。
  source_id TEXT NOT NULL
    CHECK (length(source_id) BETWEEN 1 AND 20 AND source_id NOT GLOB '*[^0-9]*' AND substr(source_id, 1, 1) BETWEEN '1' AND '9'),
  -- 按住这一笔的身份（0005/0008 的 `identity_principal.user_id` 那一套十进制 id）。
  owner_id TEXT NOT NULL CHECK (length(owner_id) BETWEEN 1 AND 60),
  created_at TEXT NOT NULL CHECK (length(created_at) = 27 AND substr(created_at, 20, 1) = '.'
    AND substr(created_at, 27, 1) = 'Z'
    AND replace(replace(replace(replace(replace(created_at, '-', ''), 'T', ''), ':', ''), '.', ''), 'Z', '')
        NOT GLOB '*[^0-9]*'),
  -- 一笔只留一行：摘两次是幂等的（写侧 `ON CONFLICT … DO NOTHING`）。
  PRIMARY KEY (source_system, source_id)
) STRICT;

-- ---------------------------------------------------------------- 视图重定义
--
-- 列名与列序**逐字照 0015**（id, source_id_order, owner, name, amount_yuan, amount_exact, token_count,
-- kind, anonymous, created_at, snapshot_generation）：`snapshot-read.js` 按位置读这张视图，
-- CREATE VIEW 改列序不会报错，只会让墙上的金额与名字错位。
-- 相对 0015 只多一条谓词：投影那一支加了 `WHERE NOT EXISTS (… overlay 里有没有这一笔 …)`。
-- 本机那一支一个字不动，仍按 `hidden = 0`。
DROP VIEW IF EXISTS sponsor_entries_visible;

CREATE VIEW sponsor_entries_visible AS
SELECT
  id AS id,
  source_id_order AS source_id_order,
  owner AS owner,
  name AS name,
  amount_yuan AS amount_yuan,
  amount_exact AS amount_exact,
  token_count AS token_count,
  kind AS kind,
  anonymous AS anonymous,
  created_at AS created_at,
  snapshot_generation AS snapshot_generation
FROM sponsor_entries_snapshot
WHERE NOT EXISTS (
  SELECT 1 FROM sponsor_hidden_overlay o
   WHERE o.source_system = 'supabase' AND o.source_id = sponsor_entries_snapshot.id
)
UNION ALL
SELECT
  w.id AS id,
  substr(hex(zeroblob(64)), 1, 128 - length(w.id)) || w.id AS source_id_order,
  w.owner AS owner,
  CASE WHEN w.anonymous = 1 THEN '' ELSE w.name END AS name,
  CAST(w.amount_yuan AS INTEGER) AS amount_yuan,
  w.amount_yuan AS amount_exact,
  w.token_count AS token_count,
  w.kind AS kind,
  w.anonymous AS anonymous,
  w.created_at AS created_at,
  'local' AS snapshot_generation
FROM sponsor_entries w
WHERE w.hidden = 0;
