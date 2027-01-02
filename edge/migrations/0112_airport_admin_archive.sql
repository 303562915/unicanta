-- 0112：机场目录管理归档（软删除）。不物理删除机场行，不丢评价、投票、收藏或评论。
-- airport_entries_visible 只排除 archived=1 的条目；恢复只将 archived 置回 0。

CREATE TABLE IF NOT EXISTS airport_admin_archive (
  entry_id TEXT PRIMARY KEY NOT NULL
    CHECK (length(entry_id) BETWEEN 1 AND 20 AND entry_id NOT GLOB '*[^0-9]*' AND substr(entry_id, 1, 1) <> '0'),
  archived INTEGER NOT NULL DEFAULT 1 CHECK (archived IN (0, 1)),
  reason TEXT NOT NULL DEFAULT '' CHECK (length(reason) <= 300),
  actor TEXT NOT NULL DEFAULT '' CHECK (length(actor) <= 80),
  updated_at TEXT NOT NULL CHECK (length(updated_at) BETWEEN 20 AND 40)
) STRICT;

CREATE INDEX IF NOT EXISTS airport_admin_archive_state_idx ON airport_admin_archive(archived, updated_at DESC);

DROP VIEW IF EXISTS airport_entries_visible;

CREATE VIEW airport_entries_visible AS
SELECT
  s.id AS id,
  s.source_id_order AS source_id_order,
  s.name AS name,
  s.url AS url,
  s.summary AS summary,
  s.kind AS kind,
  s.author AS author,
  s.author_id AS author_id,
  s.created_at AS created_at,
  coalesce((SELECT a.approved FROM airport_admin_approval a WHERE a.entry_id = s.id), s.approved) AS approved,
  coalesce(
    (SELECT av.agrees FROM airport_admin_votes av WHERE av.entry_id = s.id),
    s.agrees
      + (SELECT count(*) FROM airport_votes v WHERE v.entry_id = s.id AND v.agree = 1)
      - (SELECT count(*) FROM airport_votes v WHERE v.entry_id = s.id AND v.baseline_agree = 1)
  ) AS agrees,
  coalesce(
    (SELECT av.disagrees FROM airport_admin_votes av WHERE av.entry_id = s.id),
    s.disagrees
      + (SELECT count(*) FROM airport_votes v WHERE v.entry_id = s.id AND v.agree = 0)
      - (SELECT count(*) FROM airport_votes v WHERE v.entry_id = s.id AND v.baseline_agree = 0)
  ) AS disagrees,
  CASE WHEN s.rating_count
              + (SELECT count(*) FROM airport_ratings r WHERE r.entry_id = s.id)
              - (SELECT count(*) FROM airport_ratings r WHERE r.entry_id = s.id AND r.baseline_stars IS NOT NULL)
            = 0 THEN 0
       ELSE round((s.stars * s.rating_count
                   + coalesce((SELECT sum(r2.stars) FROM airport_ratings r2 WHERE r2.entry_id = s.id), 0)
                   - coalesce((SELECT sum(r2.baseline_stars) FROM airport_ratings r2 WHERE r2.entry_id = s.id), 0))
                  * 1.0 / (s.rating_count
                   + (SELECT count(*) FROM airport_ratings r WHERE r.entry_id = s.id)
                   - (SELECT count(*) FROM airport_ratings r WHERE r.entry_id = s.id AND r.baseline_stars IS NOT NULL)), 2)
  END AS stars,
  s.rating_count
    + (SELECT count(*) FROM airport_ratings r WHERE r.entry_id = s.id)
    - (SELECT count(*) FROM airport_ratings r WHERE r.entry_id = s.id AND r.baseline_stars IS NOT NULL) AS rating_count,
  s.detail_json AS detail_json,
  s.snapshot_generation AS snapshot_generation,
  s.has_subscription AS has_subscription
FROM airport_entries_snapshot s
WHERE NOT EXISTS (SELECT 1 FROM airport_entries e WHERE e.id = s.id)
  AND NOT EXISTS (SELECT 1 FROM airport_admin_archive x WHERE x.entry_id = s.id AND x.archived = 1)
UNION ALL
SELECT
  e.id AS id,
  substr(hex(zeroblob(64)), 1, 128 - length(e.id)) || e.id AS source_id_order,
  e.name AS name,
  e.url AS url,
  e.summary AS summary,
  e.kind AS kind,
  e.author AS author,
  e.author_id AS author_id,
  e.created_at AS created_at,
  coalesce((SELECT a.approved FROM airport_admin_approval a WHERE a.entry_id = e.id), coalesce(s.approved, e.approved)) AS approved,
  coalesce(
    (SELECT av.agrees FROM airport_admin_votes av WHERE av.entry_id = e.id),
    coalesce(s.agrees, 0)
      + (SELECT count(*) FROM airport_votes v WHERE v.entry_id = e.id AND v.agree = 1)
      - (SELECT count(*) FROM airport_votes v WHERE v.entry_id = e.id AND v.baseline_agree = 1)
  ) AS agrees,
  coalesce(
    (SELECT av.disagrees FROM airport_admin_votes av WHERE av.entry_id = e.id),
    coalesce(s.disagrees, 0)
      + (SELECT count(*) FROM airport_votes v WHERE v.entry_id = e.id AND v.agree = 0)
      - (SELECT count(*) FROM airport_votes v WHERE v.entry_id = e.id AND v.baseline_agree = 0)
  ) AS disagrees,
  CASE WHEN coalesce(s.rating_count, 0)
              + (SELECT count(*) FROM airport_ratings r WHERE r.entry_id = e.id)
              - (SELECT count(*) FROM airport_ratings r WHERE r.entry_id = e.id AND r.baseline_stars IS NOT NULL)
            = 0 THEN 0
       ELSE round((coalesce(s.stars, 0) * coalesce(s.rating_count, 0)
                   + coalesce((SELECT sum(r2.stars) FROM airport_ratings r2 WHERE r2.entry_id = e.id), 0)
                   - coalesce((SELECT sum(r2.baseline_stars) FROM airport_ratings r2 WHERE r2.entry_id = e.id), 0))
                  * 1.0 / (coalesce(s.rating_count, 0)
                   + (SELECT count(*) FROM airport_ratings r WHERE r.entry_id = e.id)
                   - (SELECT count(*) FROM airport_ratings r WHERE r.entry_id = e.id AND r.baseline_stars IS NOT NULL)), 2)
  END AS stars,
  coalesce(s.rating_count, 0)
    + (SELECT count(*) FROM airport_ratings r WHERE r.entry_id = e.id)
    - (SELECT count(*) FROM airport_ratings r WHERE r.entry_id = e.id AND r.baseline_stars IS NOT NULL) AS rating_count,
  e.detail_json AS detail_json,
  'local' AS snapshot_generation,
  CASE WHEN trim(e.subscribe_url) <> '' THEN 1 ELSE 0 END AS has_subscription
FROM airport_entries e
LEFT JOIN airport_entries_snapshot s ON s.id = e.id
WHERE NOT EXISTS (SELECT 1 FROM airport_admin_archive x WHERE x.entry_id = e.id AND x.archived = 1);
