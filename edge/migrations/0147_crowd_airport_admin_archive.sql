-- 众筹机场后台覆盖与归档。归档保留原始项目、认筹和合买群，并从公开读写入口隐藏。
CREATE TABLE IF NOT EXISTS crowd_airport_admin_overrides (
  crowd_id TEXT PRIMARY KEY NOT NULL
    CHECK (length(crowd_id) BETWEEN 1 AND 20 AND crowd_id NOT GLOB '*[^0-9]*' AND substr(crowd_id, 1, 1) <> '0'),
  name TEXT NOT NULL CHECK (length(name) BETWEEN 1 AND 80),
  url TEXT NOT NULL CHECK (length(url) <= 400),
  share TEXT NOT NULL CHECK (length(share) <= 80),
  summary TEXT NOT NULL CHECK (length(summary) <= 600),
  target INTEGER NOT NULL CHECK (target BETWEEN 1 AND 999),
  status TEXT NOT NULL CHECK (status IN ('open', 'funded', 'closed')),
  period TEXT NOT NULL CHECK (period IN ('', 'month', 'quarter', 'half', 'year', 'once')),
  total_price REAL CHECK (total_price IS NULL OR total_price >= 0),
  details TEXT NOT NULL CHECK (length(details) <= 2000),
  updated_at TEXT NOT NULL CHECK (length(updated_at) BETWEEN 20 AND 40)
) STRICT;

CREATE TABLE IF NOT EXISTS crowd_airport_admin_archive (
  crowd_id TEXT PRIMARY KEY NOT NULL
    CHECK (length(crowd_id) BETWEEN 1 AND 20 AND crowd_id NOT GLOB '*[^0-9]*' AND substr(crowd_id, 1, 1) <> '0'),
  archived INTEGER NOT NULL DEFAULT 1 CHECK (archived IN (0, 1)),
  reason TEXT NOT NULL DEFAULT '' CHECK (length(reason) <= 300),
  actor TEXT NOT NULL DEFAULT '' CHECK (length(actor) <= 80),
  updated_at TEXT NOT NULL CHECK (length(updated_at) BETWEEN 20 AND 40)
) STRICT;
CREATE INDEX IF NOT EXISTS crowd_airport_admin_archive_state_idx
  ON crowd_airport_admin_archive(archived, updated_at DESC);

-- Drop dependent views first. This also recovers databases where an earlier attempt stopped after
-- persisting statements 1-7 but failed when first querying the circular alias views.
DROP VIEW IF EXISTS crowd_airports_visible;
DROP VIEW IF EXISTS crowd_airports_admin_visible;
DROP VIEW IF EXISTS crowd_airports_base_visible;

CREATE VIEW crowd_airports_admin_visible AS
SELECT s.id AS id, s.source_id_order AS source_id_order,
       CASE WHEN o.crowd_id IS NULL THEN s.name ELSE o.name END AS name,
       CASE WHEN o.crowd_id IS NULL THEN s.url ELSE o.url END AS url,
       CASE WHEN o.crowd_id IS NULL THEN s.summary ELSE o.summary END AS summary,
       CASE WHEN o.crowd_id IS NULL THEN s.share ELSE o.share END AS share,
       s.author AS author, s.author_id AS author_id,
       CASE WHEN o.crowd_id IS NULL THEN s.target ELSE o.target END AS target,
       CASE WHEN o.crowd_id IS NULL
              THEN CASE WHEN s.status = 'open' AND s."joined" + coalesce(ps.joined_delta, 0) >= s.target
                        THEN 'funded' ELSE s.status END
            WHEN o.status = 'open' AND s."joined" + coalesce(ps.joined_delta, 0) >= o.target
              THEN 'funded'
            ELSE o.status END AS status,
       s.created_at AS created_at,
       CASE WHEN o.crowd_id IS NULL THEN s.updated_at ELSE o.updated_at END AS updated_at,
       CASE WHEN o.crowd_id IS NULL THEN s.period ELSE o.period END AS period,
       CASE WHEN o.crowd_id IS NULL THEN s.total_price ELSE o.total_price END AS total_price,
       CASE WHEN o.crowd_id IS NULL THEN s.details ELSE o.details END AS details,
       s.group_id AS group_id,
       s."joined" + coalesce(ps.joined_delta, 0) AS joined,
       s.snapshot_generation AS snapshot_generation,
       coalesce(a.archived, 0) AS archived,
       coalesce(a.reason, '') AS archive_reason,
       coalesce(a.updated_at, '') AS archived_at
  FROM crowd_airports_snapshot s
  LEFT JOIN crowd_pledge_stats ps ON ps.crowd_id = s.id
  LEFT JOIN crowd_airport_admin_overrides o ON o.crowd_id = s.id
  LEFT JOIN crowd_airport_admin_archive a ON a.crowd_id = s.id
 WHERE NOT EXISTS (SELECT 1 FROM crowd_airports c WHERE c.id = s.id)
UNION ALL
SELECT c.id AS id,
       substr(hex(zeroblob(64)), 1, 128 - length(c.id)) || c.id AS source_id_order,
       CASE WHEN o.crowd_id IS NULL THEN c.name ELSE o.name END AS name,
       CASE WHEN o.crowd_id IS NULL THEN c.url ELSE o.url END AS url,
       CASE WHEN o.crowd_id IS NULL THEN c.summary ELSE o.summary END AS summary,
       CASE WHEN o.crowd_id IS NULL THEN c.share ELSE o.share END AS share,
       c.author AS author, c.author_id AS author_id,
       CASE WHEN o.crowd_id IS NULL THEN c.target ELSE o.target END AS target,
       CASE WHEN o.crowd_id IS NULL
              THEN CASE WHEN c.status <> 'open' THEN c.status
                        WHEN coalesce(s.status, 'open') <> 'open' THEN s.status
                        WHEN coalesce(s."joined", 0) + coalesce(ps.joined_delta, 0) >= c.target THEN 'funded'
                        ELSE 'open' END
            WHEN o.status = 'open' AND coalesce(s."joined", 0) + coalesce(ps.joined_delta, 0) >= o.target
              THEN 'funded'
            ELSE o.status END AS status,
       c.created_at AS created_at,
       CASE WHEN o.crowd_id IS NULL THEN c.updated_at ELSE o.updated_at END AS updated_at,
       CASE WHEN o.crowd_id IS NULL
              THEN CASE WHEN c.period <> '' THEN c.period ELSE coalesce(s.period, '') END
            ELSE o.period END AS period,
       CASE WHEN o.crowd_id IS NULL THEN coalesce(c.total_price, s.total_price) ELSE o.total_price END AS total_price,
       CASE WHEN o.crowd_id IS NULL
              THEN CASE WHEN c.details <> '' THEN c.details ELSE coalesce(s.details, '') END
            ELSE o.details END AS details,
       coalesce(c.group_id, s.group_id) AS group_id,
       coalesce(s."joined", 0) + coalesce(ps.joined_delta, 0) AS joined,
       'local' AS snapshot_generation,
       coalesce(a.archived, 0) AS archived,
       coalesce(a.reason, '') AS archive_reason,
       coalesce(a.updated_at, '') AS archived_at
  FROM crowd_airports c
  LEFT JOIN crowd_airports_snapshot s ON s.id = c.id
  LEFT JOIN crowd_pledge_stats ps ON ps.crowd_id = c.id
  LEFT JOIN crowd_airport_admin_overrides o ON o.crowd_id = c.id
  LEFT JOIN crowd_airport_admin_archive a ON a.crowd_id = c.id;

CREATE VIEW crowd_airports_visible AS
SELECT id, source_id_order, name, url, summary, share, author, author_id, target, status,
       created_at, updated_at, period, total_price, details, group_id, joined, snapshot_generation
  FROM crowd_airports_admin_visible
 WHERE archived = 0;
