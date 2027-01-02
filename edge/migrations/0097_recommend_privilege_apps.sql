-- 推荐提交表放行新的「特权管理」分类（privilege）。
-- SQLite 不能直接改 CHECK，按 0023 的列定义重建；先撤下并集视图，避免 rename 时对旧依赖做校验，
-- 重建后按 0050 口径挂回。推荐目录本身的 80 条数据由 recommend-catalog-sync.yml 从
-- recommended_apps.json 同步到 D1，不在迁移文件里塞大 payload。

DROP VIEW IF EXISTS recommendations_visible;
DROP TABLE IF EXISTS recommend_suggestions_v2;
CREATE TABLE recommend_suggestions_v2 (
  id TEXT PRIMARY KEY NOT NULL
    CHECK (length(id) BETWEEN 1 AND 20 AND id NOT GLOB '*[^0-9]*' AND substr(id, 1, 1) <> '0'),
  name TEXT NOT NULL CHECK (length(name) BETWEEN 1 AND 60),
  url TEXT NOT NULL CHECK (length(url) BETWEEN 1 AND 300),
  category TEXT NOT NULL DEFAULT 'tools'
    CHECK (category IN ('system', 'store', 'privacy', 'files', 'media', 'tools', 'privilege')),
  summary TEXT NOT NULL DEFAULT '' CHECK (length(summary) <= 300),
  license TEXT NOT NULL DEFAULT '' CHECK (length(license) <= 40),
  author TEXT NOT NULL DEFAULT '' CHECK (length(author) <= 60),
  author_id TEXT NOT NULL CHECK (length(author_id) BETWEEN 1 AND 60),
  applied INTEGER NOT NULL DEFAULT 0 CHECK (applied IN (0, 1)),
  created_at TEXT NOT NULL CHECK (length(created_at) = 27 AND substr(created_at, 20, 1) = '.'
    AND substr(created_at, 27, 1) = 'Z'
    AND replace(replace(replace(replace(replace(created_at, '-', ''), 'T', ''), ':', ''), '.', ''), 'Z', '')
        NOT GLOB '*[^0-9]*'),
  updated_at TEXT NOT NULL CHECK (length(updated_at) = 27 AND substr(updated_at, 20, 1) = '.'
    AND substr(updated_at, 27, 1) = 'Z'
    AND replace(replace(replace(replace(replace(updated_at, '-', ''), 'T', ''), ':', ''), '.', ''), 'Z', '')
        NOT GLOB '*[^0-9]*')
) STRICT;
INSERT INTO recommend_suggestions_v2 (
  id, name, url, category, summary, license, author, author_id, applied, created_at, updated_at
)
SELECT id, name, url, category, summary, license, author, author_id, applied, created_at, updated_at
  FROM recommend_suggestions;
DROP TABLE recommend_suggestions;
ALTER TABLE recommend_suggestions_v2 RENAME TO recommend_suggestions;
CREATE UNIQUE INDEX IF NOT EXISTS recommend_suggestions_project_idx
  ON recommend_suggestions (lower(url));
CREATE INDEX IF NOT EXISTS recommend_suggestions_author_idx
  ON recommend_suggestions (author_id, created_at DESC);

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
  s.agrees
    + (SELECT count(*) FROM recommend_votes v WHERE v.suggestion_id = s.id AND v.agree = 1)
    - (SELECT count(*) FROM recommend_votes v WHERE v.suggestion_id = s.id AND v.baseline_agree = 1) AS agrees,
  s.disagrees
    + (SELECT count(*) FROM recommend_votes v WHERE v.suggestion_id = s.id AND v.agree = 0)
    - (SELECT count(*) FROM recommend_votes v WHERE v.suggestion_id = s.id AND v.baseline_agree = 0) AS disagrees,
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
