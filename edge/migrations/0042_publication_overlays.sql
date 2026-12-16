-- 0042：工作流要回写的「已下发」与「推荐图标」在 D1 快照上的 overlay。
--
-- 为什么要 overlay：`snapshot-refresh` 每轮都会从 Supabase 把 `*_snapshot` 整表覆盖回来，
-- 直接改快照行（`published` / `published_at` / `superseded_at` / `icon`）下一轮就被抹平。
-- 工作流改的是 D1 这一侧的展示状态，不能回头写 Supabase；做法与 0025 `content_edits`、
-- 0031 `sponsor_hidden_overlay` 一致：不动快照表，另起 overlay，视图里叠回去。
--
-- 两张 overlay：
--   * `bloat_publish_overlay` —— 级别修正 / 包新增的「已下发」时间。`kind` 区分两张表；
--     `level_fixes` 的旧语义是 `superseded_at`，`package_additions` 是 `published/published_at`。
--   * `recommendation_icon_overlay` —— 推荐条目的图标地址（快照行和本地提交行都可以被它覆盖）。
--
-- 本文件只新增表并重定义三张并集视图；列名/列序逐字照原定义（snapshot-read.js 按列读），
-- 不碰任何 `*_snapshot` 与本地权威表。幂等：CREATE TABLE IF NOT EXISTS + DROP VIEW IF EXISTS + CREATE VIEW。

CREATE TABLE IF NOT EXISTS bloat_publish_overlay (
  kind TEXT NOT NULL CHECK (kind IN ('level_fix', 'package_addition')),
  id TEXT NOT NULL
    CHECK (length(id) BETWEEN 1 AND 20 AND id NOT GLOB '*[^0-9]*' AND substr(id, 1, 1) <> '0'),
  published_at TEXT NOT NULL CHECK (length(published_at) = 27 AND substr(published_at, 20, 1) = '.'
    AND substr(published_at, 27, 1) = 'Z'
    AND replace(replace(replace(replace(replace(published_at, '-', ''), 'T', ''), ':', ''), '.', ''), 'Z', '')
        NOT GLOB '*[^0-9]*'),
  PRIMARY KEY (kind, id)
) STRICT;

CREATE TABLE IF NOT EXISTS recommendation_icon_overlay (
  id TEXT NOT NULL PRIMARY KEY
    CHECK (length(id) BETWEEN 1 AND 20 AND id NOT GLOB '*[^0-9]*' AND substr(id, 1, 1) <> '0'),
  icon TEXT NOT NULL CHECK (length(icon) BETWEEN 1 AND 300),
  updated_at TEXT NOT NULL CHECK (length(updated_at) = 27 AND substr(updated_at, 20, 1) = '.'
    AND substr(updated_at, 27, 1) = 'Z'
    AND replace(replace(replace(replace(replace(updated_at, '-', ''), 'T', ''), ':', ''), '.', ''), 'Z', '')
        NOT GLOB '*[^0-9]*')
) STRICT;

-- ---------------------------------------------------------------- 推荐条目（recommendations_visible）
-- 列名/列序照 0023：id, source_id_order, name, url, category, summary, license, author, author_id,
-- icon, applied, created_at, updated_at, agrees, disagrees, snapshot_generation。
-- 相对 0023 只把 icon 换成 overlay 优先；本地行原本恒为空串，现在也能从 overlay 拿到图标。
DROP VIEW IF EXISTS recommendations_visible;

CREATE VIEW recommendations_visible AS
SELECT
  s.id AS id,
  s.source_id_order AS source_id_order,
  s.name AS name,
  s.url AS url,
  s.category AS category,
  s.summary AS summary,
  s.license AS license,
  s.author AS author,
  s.author_id AS author_id,
  CASE WHEN o.id IS NOT NULL THEN o.icon ELSE s.icon END AS icon,
  s.applied AS applied,
  s.created_at AS created_at,
  CASE WHEN o.id IS NOT NULL THEN o.updated_at ELSE s.updated_at END AS updated_at,
  s.agrees + (SELECT count(*) FROM recommend_votes v WHERE v.suggestion_id = s.id AND v.agree = 1) AS agrees,
  s.disagrees + (SELECT count(*) FROM recommend_votes v WHERE v.suggestion_id = s.id AND v.agree = 0) AS disagrees,
  s.snapshot_generation AS snapshot_generation
FROM recommendations_snapshot s
LEFT JOIN recommendation_icon_overlay o ON o.id = s.id
WHERE NOT EXISTS (
  SELECT 1 FROM recommend_suggestions l WHERE lower(l.url) = lower(s.url)
)
UNION ALL
SELECT
  l.id AS id,
  substr(hex(zeroblob(64)), 1, 128 - length(l.id)) || l.id AS source_id_order,
  l.name AS name,
  l.url AS url,
  l.category AS category,
  l.summary AS summary,
  l.license AS license,
  l.author AS author,
  l.author_id AS author_id,
  CASE WHEN o.id IS NOT NULL THEN o.icon ELSE '' END AS icon,
  l.applied AS applied,
  l.created_at AS created_at,
  CASE WHEN o.id IS NOT NULL THEN o.updated_at ELSE l.updated_at END AS updated_at,
  (SELECT count(*) FROM recommend_votes v WHERE v.suggestion_id = l.id AND v.agree = 1) AS agrees,
  (SELECT count(*) FROM recommend_votes v WHERE v.suggestion_id = l.id AND v.agree = 0) AS disagrees,
  'local' AS snapshot_generation
FROM recommend_suggestions l
LEFT JOIN recommendation_icon_overlay o ON o.id = l.id;

-- ---------------------------------------------------------------- 级别修正行（level_fixes_visible）
-- 列名/列序照 0033：id, source_id_order, pkg, removal, impact, system_app, notes_json, author,
-- author_id, applied, applied_at, superseded_at, created_at, updated_at, agrees, disagrees,
-- snapshot_generation。
-- overlay 记下发时间：在 `superseded_at` 仍为空时把它当作 superseded_at（原 Supabase
-- `level_fix_mark_published` 的语义），同时刷新 updated_at。已有 superseded_at 的投影行保持原样。
DROP VIEW IF EXISTS level_fixes_visible;

CREATE VIEW level_fixes_visible AS
SELECT
  s.id AS id,
  s.source_id_order AS source_id_order,
  s.pkg AS pkg,
  s.removal AS removal,
  s.impact AS impact,
  s.system_app AS system_app,
  s.notes_json AS notes_json,
  s.author AS author,
  s.author_id AS author_id,
  s.applied AS applied,
  s.applied_at AS applied_at,
  CASE WHEN o.id IS NOT NULL AND s.superseded_at IS NULL THEN o.published_at ELSE s.superseded_at END AS superseded_at,
  s.created_at AS created_at,
  CASE WHEN o.id IS NOT NULL AND s.superseded_at IS NULL THEN o.published_at ELSE s.updated_at END AS updated_at,
  s.agrees + (SELECT count(*) FROM level_fix_votes v WHERE v.fix_id = s.id AND v.agree = 1) AS agrees,
  s.disagrees + (SELECT count(*) FROM level_fix_votes v WHERE v.fix_id = s.id AND v.agree = 0) AS disagrees,
  s.snapshot_generation AS snapshot_generation
FROM level_fixes_snapshot s
LEFT JOIN bloat_publish_overlay o
  ON o.kind = 'level_fix' AND o.id = s.id
UNION ALL
SELECT
  w.id AS id,
  substr(hex(zeroblob(64)), 1, 128 - length(w.id)) || w.id AS source_id_order,
  w.pkg AS pkg,
  w.removal AS removal,
  w.impact AS impact,
  w.system_app AS system_app,
  CASE WHEN w.note = '' THEN '{}' ELSE json_object('zh', w.note, 'en', w.note) END AS notes_json,
  w.author AS author,
  w.author_id AS author_id,
  w.applied AS applied,
  w.applied_at AS applied_at,
  CASE WHEN o.id IS NOT NULL AND w.superseded_at IS NULL THEN o.published_at ELSE w.superseded_at END AS superseded_at,
  w.created_at AS created_at,
  CASE WHEN o.id IS NOT NULL AND w.superseded_at IS NULL THEN o.published_at ELSE w.updated_at END AS updated_at,
  (SELECT count(*) FROM level_fix_votes v WHERE v.fix_id = w.id AND v.agree = 1) AS agrees,
  (SELECT count(*) FROM level_fix_votes v WHERE v.fix_id = w.id AND v.agree = 0) AS disagrees,
  'local' AS snapshot_generation
FROM level_fixes w
LEFT JOIN bloat_publish_overlay o
  ON o.kind = 'level_fix' AND o.id = w.id
WHERE NOT EXISTS (SELECT 1 FROM level_fixes_snapshot s WHERE s.id = w.id);

-- ---------------------------------------------------------------- 包新增（package_additions_visible）
-- 列名/列序照 0015：id, source_id_order, pkg, name, removal, notes, author, author_id, applied,
-- published, applied_at, published_at, agrees, disagrees, created_at, updated_at, snapshot_generation。
-- overlay 存在时 published=1、published_at 取 overlay 的时间；本地行同时由工作流更新原列。
DROP VIEW IF EXISTS package_additions_visible;

CREATE VIEW package_additions_visible AS
SELECT
  s.id AS id,
  s.source_id_order AS source_id_order,
  s.pkg AS pkg,
  s.name AS name,
  s.removal AS removal,
  s.notes AS notes,
  s.author AS author,
  s.author_id AS author_id,
  s.applied AS applied,
  CASE WHEN o.id IS NOT NULL THEN 1 ELSE s.published END AS published,
  s.applied_at AS applied_at,
  CASE WHEN o.id IS NOT NULL THEN o.published_at ELSE s.published_at END AS published_at,
  s.agrees AS agrees,
  s.disagrees AS disagrees,
  s.created_at AS created_at,
  s.updated_at AS updated_at,
  s.snapshot_generation AS snapshot_generation
FROM package_additions_snapshot s
LEFT JOIN bloat_publish_overlay o
  ON o.kind = 'package_addition' AND o.id = s.id
UNION ALL
SELECT
  a.id AS id,
  substr(hex(zeroblob(64)), 1, 128 - length(a.id)) || a.id AS source_id_order,
  a.pkg AS pkg,
  a.name AS name,
  a.removal AS removal,
  a.notes AS notes,
  a.author AS author,
  a.author_id AS author_id,
  a.applied AS applied,
  CASE WHEN o.id IS NOT NULL THEN 1 ELSE a.published END AS published,
  a.applied_at AS applied_at,
  CASE WHEN o.id IS NOT NULL THEN o.published_at ELSE a.published_at END AS published_at,
  (SELECT count(*) FROM package_addition_votes v WHERE v.addition_id = a.id AND v.agree = 1) AS agrees,
  (SELECT count(*) FROM package_addition_votes v WHERE v.addition_id = a.id AND v.agree = 0) AS disagrees,
  a.created_at AS created_at,
  a.updated_at AS updated_at,
  'local' AS snapshot_generation
FROM package_additions a
LEFT JOIN bloat_publish_overlay o
  ON o.kind = 'package_addition' AND o.id = a.id
WHERE NOT EXISTS (SELECT 1 FROM package_additions_snapshot s WHERE s.pkg = a.pkg);
