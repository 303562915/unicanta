-- 0128：机场列表的票数 / 评分数计数表。
--
-- `airport_entries_visible` 视图里每个机场要现算 8 个相关子查询：agree/disagree 各 2 个
-- `count(*)`（当前 + baseline），评分要 8 个（count/sum × 当前/baseline），外加管理端覆盖票。
-- D1 insights 里机场列表平均每次读 2,690 行（202 次/3.5 分钟）。
--
-- 本迁移把两样落成计数表，由 airport_votes / airport_ratings 的增删改触发器维护，视图 JOIN 主键点查：
--   * airport_vote_stats(entry_id, agree_delta, disagree_delta)
--       agree_delta    = count(agree=1) - count(baseline_agree=1)
--       disagree_delta = count(agree=0) - count(baseline_agree=0)
--   * airport_rating_stats(entry_id, n_delta, stars_delta)
--       n_delta     = count(*) - count(baseline_stars IS NOT NULL)
--       stars_delta = sum(stars) - sum(baseline_stars)
-- 视图里的 stars 平均分公式、管理端 airport_admin_votes 覆盖逻辑原样保留。
--
-- 幂等：表/触发器 IF NOT EXISTS；回填用 UPSERT，CI 重放会按原始表重新校准。

CREATE TABLE IF NOT EXISTS airport_vote_stats (
  entry_id TEXT PRIMARY KEY NOT NULL,
  agree_delta INTEGER NOT NULL DEFAULT 0,
  disagree_delta INTEGER NOT NULL DEFAULT 0
) STRICT;

INSERT INTO airport_vote_stats (entry_id, agree_delta, disagree_delta)
SELECT entry_id,
       coalesce(sum(CASE WHEN agree = 1 THEN 1 ELSE 0 END), 0)
         - coalesce(sum(CASE WHEN baseline_agree = 1 THEN 1 ELSE 0 END), 0),
       coalesce(sum(CASE WHEN agree = 0 THEN 1 ELSE 0 END), 0)
         - coalesce(sum(CASE WHEN baseline_agree = 0 THEN 1 ELSE 0 END), 0)
  FROM airport_votes
 GROUP BY entry_id
ON CONFLICT(entry_id) DO UPDATE SET
  agree_delta = excluded.agree_delta,
  disagree_delta = excluded.disagree_delta;

CREATE TRIGGER IF NOT EXISTS airport_votes_stats_ins
AFTER INSERT ON airport_votes
BEGIN
  INSERT INTO airport_vote_stats (entry_id, agree_delta, disagree_delta)
  VALUES (NEW.entry_id,
          CASE WHEN NEW.agree = 1 THEN 1 ELSE 0 END
            - CASE WHEN NEW.baseline_agree = 1 THEN 1 ELSE 0 END,
          CASE WHEN NEW.agree = 0 THEN 1 ELSE 0 END
            - CASE WHEN NEW.baseline_agree = 0 THEN 1 ELSE 0 END)
  ON CONFLICT(entry_id) DO UPDATE SET
    agree_delta = agree_delta + excluded.agree_delta,
    disagree_delta = disagree_delta + excluded.disagree_delta;
END;

CREATE TRIGGER IF NOT EXISTS airport_votes_stats_del
AFTER DELETE ON airport_votes
BEGIN
  UPDATE airport_vote_stats SET
    agree_delta = agree_delta
      - (CASE WHEN OLD.agree = 1 THEN 1 ELSE 0 END - CASE WHEN OLD.baseline_agree = 1 THEN 1 ELSE 0 END),
    disagree_delta = disagree_delta
      - (CASE WHEN OLD.agree = 0 THEN 1 ELSE 0 END - CASE WHEN OLD.baseline_agree = 0 THEN 1 ELSE 0 END)
   WHERE entry_id = OLD.entry_id;
END;

CREATE TRIGGER IF NOT EXISTS airport_votes_stats_upd
AFTER UPDATE OF agree, baseline_agree ON airport_votes
BEGIN
  UPDATE airport_vote_stats SET
    agree_delta = agree_delta
      - (CASE WHEN OLD.agree = 1 THEN 1 ELSE 0 END - CASE WHEN OLD.baseline_agree = 1 THEN 1 ELSE 0 END)
      + (CASE WHEN NEW.agree = 1 THEN 1 ELSE 0 END - CASE WHEN NEW.baseline_agree = 1 THEN 1 ELSE 0 END),
    disagree_delta = disagree_delta
      - (CASE WHEN OLD.agree = 0 THEN 1 ELSE 0 END - CASE WHEN OLD.baseline_agree = 0 THEN 1 ELSE 0 END)
      + (CASE WHEN NEW.agree = 0 THEN 1 ELSE 0 END - CASE WHEN NEW.baseline_agree = 0 THEN 1 ELSE 0 END)
   WHERE entry_id = NEW.entry_id;
END;

CREATE TABLE IF NOT EXISTS airport_rating_stats (
  entry_id TEXT PRIMARY KEY NOT NULL,
  n_delta INTEGER NOT NULL DEFAULT 0,
  stars_delta INTEGER NOT NULL DEFAULT 0
) STRICT;

INSERT INTO airport_rating_stats (entry_id, n_delta, stars_delta)
SELECT entry_id,
       count(*) - coalesce(sum(CASE WHEN baseline_stars IS NOT NULL THEN 1 ELSE 0 END), 0),
       coalesce(sum(stars), 0) - coalesce(sum(baseline_stars), 0)
  FROM airport_ratings
 GROUP BY entry_id
ON CONFLICT(entry_id) DO UPDATE SET
  n_delta = excluded.n_delta,
  stars_delta = excluded.stars_delta;

CREATE TRIGGER IF NOT EXISTS airport_ratings_stats_ins
AFTER INSERT ON airport_ratings
BEGIN
  INSERT INTO airport_rating_stats (entry_id, n_delta, stars_delta)
  VALUES (NEW.entry_id,
          1 - CASE WHEN NEW.baseline_stars IS NOT NULL THEN 1 ELSE 0 END,
          NEW.stars - coalesce(NEW.baseline_stars, 0))
  ON CONFLICT(entry_id) DO UPDATE SET
    n_delta = n_delta + excluded.n_delta,
    stars_delta = stars_delta + excluded.stars_delta;
END;

CREATE TRIGGER IF NOT EXISTS airport_ratings_stats_del
AFTER DELETE ON airport_ratings
BEGIN
  UPDATE airport_rating_stats SET
    n_delta = n_delta - (1 - CASE WHEN OLD.baseline_stars IS NOT NULL THEN 1 ELSE 0 END),
    stars_delta = stars_delta - (OLD.stars - coalesce(OLD.baseline_stars, 0))
   WHERE entry_id = OLD.entry_id;
END;

CREATE TRIGGER IF NOT EXISTS airport_ratings_stats_upd
AFTER UPDATE OF stars, baseline_stars ON airport_ratings
BEGIN
  UPDATE airport_rating_stats SET
    n_delta = n_delta
      - (1 - CASE WHEN OLD.baseline_stars IS NOT NULL THEN 1 ELSE 0 END)
      + (1 - CASE WHEN NEW.baseline_stars IS NOT NULL THEN 1 ELSE 0 END),
    stars_delta = stars_delta
      - (OLD.stars - coalesce(OLD.baseline_stars, 0))
      + (NEW.stars - coalesce(NEW.baseline_stars, 0))
   WHERE entry_id = NEW.entry_id;
END;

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
    s.agrees + coalesce(vs.agree_delta, 0)
  ) AS agrees,
  coalesce(
    (SELECT av.disagrees FROM airport_admin_votes av WHERE av.entry_id = s.id),
    s.disagrees + coalesce(vs.disagree_delta, 0)
  ) AS disagrees,
  CASE WHEN s.rating_count + coalesce(rs.n_delta, 0) = 0 THEN 0
       ELSE round((s.stars * s.rating_count + coalesce(rs.stars_delta, 0))
                  * 1.0 / (s.rating_count + coalesce(rs.n_delta, 0)), 2)
  END AS stars,
  s.rating_count + coalesce(rs.n_delta, 0) AS rating_count,
  s.detail_json AS detail_json,
  s.snapshot_generation AS snapshot_generation,
  s.has_subscription AS has_subscription
FROM airport_entries_snapshot s
LEFT JOIN airport_vote_stats vs ON vs.entry_id = s.id
LEFT JOIN airport_rating_stats rs ON rs.entry_id = s.id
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
    coalesce(s.agrees, 0) + coalesce(vs.agree_delta, 0)
  ) AS agrees,
  coalesce(
    (SELECT av.disagrees FROM airport_admin_votes av WHERE av.entry_id = e.id),
    coalesce(s.disagrees, 0) + coalesce(vs.disagree_delta, 0)
  ) AS disagrees,
  CASE WHEN coalesce(s.rating_count, 0) + coalesce(rs.n_delta, 0) = 0 THEN 0
       ELSE round((coalesce(s.stars, 0) * coalesce(s.rating_count, 0) + coalesce(rs.stars_delta, 0))
                  * 1.0 / (coalesce(s.rating_count, 0) + coalesce(rs.n_delta, 0)), 2)
  END AS stars,
  coalesce(s.rating_count, 0) + coalesce(rs.n_delta, 0) AS rating_count,
  e.detail_json AS detail_json,
  'local' AS snapshot_generation,
  CASE WHEN trim(e.subscribe_url) <> '' THEN 1 ELSE 0 END AS has_subscription
FROM airport_entries e
LEFT JOIN airport_entries_snapshot s ON s.id = e.id
LEFT JOIN airport_vote_stats vs ON vs.entry_id = e.id
LEFT JOIN airport_rating_stats rs ON rs.entry_id = e.id
WHERE NOT EXISTS (SELECT 1 FROM airport_admin_archive x WHERE x.entry_id = e.id AND x.archived = 1);
