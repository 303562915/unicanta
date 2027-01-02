-- 0129：把剩下仍在列表里「逐行重新数票/数认筹」的视图全部改成计数表。
--
-- 覆盖：
--   * description_fixes_visible   ← description_fix_votes
--   * level_fixes_visible         ← level_fix_votes
--   * package_additions_visible   ← package_addition_votes
--   * package_votes_visible       ← package_votes（三态 + total）
--   * level_fix_ballots_visible   ← level_fix_ballots（只改快照分支；本地分支要 min(rowid) 当排序键，保持原样）
--   * posts_visible               ← post_likes（likes；本地分支的评论计数保留原样）
--   * crowd_airports_visible      ← crowd_airport_pledges（joined）
--
-- 与 0124 / 0127 / 0128 同一套做法：每张票表一张计数表 + 增删改触发器，视图 JOIN 主键点查。
-- 幂等：表/触发器 IF NOT EXISTS；回填 UPSERT 覆盖为按原始表重算的真实值；视图 DROP + CREATE。

-- ---------------------------------------------------------------- 描述修正票
CREATE TABLE IF NOT EXISTS description_fix_vote_stats (
  fix_id TEXT PRIMARY KEY NOT NULL,
  agree_n INTEGER NOT NULL DEFAULT 0,
  disagree_n INTEGER NOT NULL DEFAULT 0,
  baseline_agree_n INTEGER NOT NULL DEFAULT 0,
  baseline_disagree_n INTEGER NOT NULL DEFAULT 0
) STRICT;

INSERT INTO description_fix_vote_stats (fix_id, agree_n, disagree_n, baseline_agree_n, baseline_disagree_n)
SELECT fix_id,
       coalesce(sum(CASE WHEN agree = 1 THEN 1 ELSE 0 END), 0),
       coalesce(sum(CASE WHEN agree = 0 THEN 1 ELSE 0 END), 0),
       coalesce(sum(CASE WHEN baseline_agree = 1 THEN 1 ELSE 0 END), 0),
       coalesce(sum(CASE WHEN baseline_agree = 0 THEN 1 ELSE 0 END), 0)
  FROM description_fix_votes GROUP BY fix_id
ON CONFLICT(fix_id) DO UPDATE SET
  agree_n = excluded.agree_n, disagree_n = excluded.disagree_n,
  baseline_agree_n = excluded.baseline_agree_n, baseline_disagree_n = excluded.baseline_disagree_n;

CREATE TRIGGER IF NOT EXISTS description_fix_votes_stats_ins AFTER INSERT ON description_fix_votes
BEGIN
  INSERT INTO description_fix_vote_stats (fix_id, agree_n, disagree_n, baseline_agree_n, baseline_disagree_n)
  VALUES (NEW.fix_id,
          CASE WHEN NEW.agree = 1 THEN 1 ELSE 0 END,
          CASE WHEN NEW.agree = 0 THEN 1 ELSE 0 END,
          CASE WHEN NEW.baseline_agree = 1 THEN 1 ELSE 0 END,
          CASE WHEN NEW.baseline_agree = 0 THEN 1 ELSE 0 END)
  ON CONFLICT(fix_id) DO UPDATE SET
    agree_n = agree_n + excluded.agree_n,
    disagree_n = disagree_n + excluded.disagree_n,
    baseline_agree_n = baseline_agree_n + excluded.baseline_agree_n,
    baseline_disagree_n = baseline_disagree_n + excluded.baseline_disagree_n;
END;

CREATE TRIGGER IF NOT EXISTS description_fix_votes_stats_del AFTER DELETE ON description_fix_votes
BEGIN
  UPDATE description_fix_vote_stats SET
    agree_n = agree_n - CASE WHEN OLD.agree = 1 THEN 1 ELSE 0 END,
    disagree_n = disagree_n - CASE WHEN OLD.agree = 0 THEN 1 ELSE 0 END,
    baseline_agree_n = baseline_agree_n - CASE WHEN OLD.baseline_agree = 1 THEN 1 ELSE 0 END,
    baseline_disagree_n = baseline_disagree_n - CASE WHEN OLD.baseline_agree = 0 THEN 1 ELSE 0 END
   WHERE fix_id = OLD.fix_id;
END;

CREATE TRIGGER IF NOT EXISTS description_fix_votes_stats_upd AFTER UPDATE OF agree, baseline_agree ON description_fix_votes
BEGIN
  UPDATE description_fix_vote_stats SET
    agree_n = agree_n - CASE WHEN OLD.agree = 1 THEN 1 ELSE 0 END + CASE WHEN NEW.agree = 1 THEN 1 ELSE 0 END,
    disagree_n = disagree_n - CASE WHEN OLD.agree = 0 THEN 1 ELSE 0 END + CASE WHEN NEW.agree = 0 THEN 1 ELSE 0 END,
    baseline_agree_n = baseline_agree_n - CASE WHEN OLD.baseline_agree = 1 THEN 1 ELSE 0 END + CASE WHEN NEW.baseline_agree = 1 THEN 1 ELSE 0 END,
    baseline_disagree_n = baseline_disagree_n - CASE WHEN OLD.baseline_agree = 0 THEN 1 ELSE 0 END + CASE WHEN NEW.baseline_agree = 0 THEN 1 ELSE 0 END
   WHERE fix_id = NEW.fix_id;
END;

DROP VIEW IF EXISTS description_fixes_visible;

CREATE VIEW description_fixes_visible AS
SELECT
  s.id AS id,
  s.source_id_order AS source_id_order,
  s.pkg AS pkg,
  s.body AS body,
  s.note AS note,
  s.author AS author,
  s.author_id AS author_id,
  s.applied AS applied,
  s.agrees + coalesce(vs.agree_n, 0) - coalesce(vs.baseline_agree_n, 0) AS agrees,
  s.disagrees + coalesce(vs.disagree_n, 0) - coalesce(vs.baseline_disagree_n, 0) AS disagrees,
  s.created_at AS created_at,
  s.updated_at AS updated_at,
  s.snapshot_generation AS snapshot_generation
FROM description_fixes_snapshot s
LEFT JOIN description_fix_vote_stats vs ON vs.fix_id = s.id
WHERE NOT EXISTS (
  SELECT 1 FROM description_fixes l WHERE l.id = s.id
)
  AND NOT EXISTS (
  SELECT 1 FROM description_fix_deletions d WHERE d.fix_id = s.id
)
UNION ALL
SELECT
  l.id AS id,
  substr(hex(zeroblob(64)), 1, 128 - length(l.id)) || l.id AS source_id_order,
  l.pkg AS pkg,
  l.body AS body,
  l.note AS note,
  l.author AS author,
  l.author_id AS author_id,
  l.applied AS applied,
  coalesce(vs.agree_n, 0) AS agrees,
  coalesce(vs.disagree_n, 0) AS disagrees,
  l.created_at AS created_at,
  l.updated_at AS updated_at,
  'local' AS snapshot_generation
FROM description_fixes l
LEFT JOIN description_fix_vote_stats vs ON vs.fix_id = l.id
WHERE NOT EXISTS (
  SELECT 1 FROM description_fix_deletions d WHERE d.fix_id = l.id
);

-- ---------------------------------------------------------------- 级别修正票
CREATE TABLE IF NOT EXISTS level_fix_vote_stats (
  fix_id TEXT PRIMARY KEY NOT NULL,
  agree_n INTEGER NOT NULL DEFAULT 0,
  disagree_n INTEGER NOT NULL DEFAULT 0,
  baseline_agree_n INTEGER NOT NULL DEFAULT 0,
  baseline_disagree_n INTEGER NOT NULL DEFAULT 0
) STRICT;

INSERT INTO level_fix_vote_stats (fix_id, agree_n, disagree_n, baseline_agree_n, baseline_disagree_n)
SELECT fix_id,
       coalesce(sum(CASE WHEN agree = 1 THEN 1 ELSE 0 END), 0),
       coalesce(sum(CASE WHEN agree = 0 THEN 1 ELSE 0 END), 0),
       coalesce(sum(CASE WHEN baseline_agree = 1 THEN 1 ELSE 0 END), 0),
       coalesce(sum(CASE WHEN baseline_agree = 0 THEN 1 ELSE 0 END), 0)
  FROM level_fix_votes GROUP BY fix_id
ON CONFLICT(fix_id) DO UPDATE SET
  agree_n = excluded.agree_n, disagree_n = excluded.disagree_n,
  baseline_agree_n = excluded.baseline_agree_n, baseline_disagree_n = excluded.baseline_disagree_n;

CREATE TRIGGER IF NOT EXISTS level_fix_votes_stats_ins AFTER INSERT ON level_fix_votes
BEGIN
  INSERT INTO level_fix_vote_stats (fix_id, agree_n, disagree_n, baseline_agree_n, baseline_disagree_n)
  VALUES (NEW.fix_id,
          CASE WHEN NEW.agree = 1 THEN 1 ELSE 0 END,
          CASE WHEN NEW.agree = 0 THEN 1 ELSE 0 END,
          CASE WHEN NEW.baseline_agree = 1 THEN 1 ELSE 0 END,
          CASE WHEN NEW.baseline_agree = 0 THEN 1 ELSE 0 END)
  ON CONFLICT(fix_id) DO UPDATE SET
    agree_n = agree_n + excluded.agree_n,
    disagree_n = disagree_n + excluded.disagree_n,
    baseline_agree_n = baseline_agree_n + excluded.baseline_agree_n,
    baseline_disagree_n = baseline_disagree_n + excluded.baseline_disagree_n;
END;

CREATE TRIGGER IF NOT EXISTS level_fix_votes_stats_del AFTER DELETE ON level_fix_votes
BEGIN
  UPDATE level_fix_vote_stats SET
    agree_n = agree_n - CASE WHEN OLD.agree = 1 THEN 1 ELSE 0 END,
    disagree_n = disagree_n - CASE WHEN OLD.agree = 0 THEN 1 ELSE 0 END,
    baseline_agree_n = baseline_agree_n - CASE WHEN OLD.baseline_agree = 1 THEN 1 ELSE 0 END,
    baseline_disagree_n = baseline_disagree_n - CASE WHEN OLD.baseline_agree = 0 THEN 1 ELSE 0 END
   WHERE fix_id = OLD.fix_id;
END;

CREATE TRIGGER IF NOT EXISTS level_fix_votes_stats_upd AFTER UPDATE OF agree, baseline_agree ON level_fix_votes
BEGIN
  UPDATE level_fix_vote_stats SET
    agree_n = agree_n - CASE WHEN OLD.agree = 1 THEN 1 ELSE 0 END + CASE WHEN NEW.agree = 1 THEN 1 ELSE 0 END,
    disagree_n = disagree_n - CASE WHEN OLD.agree = 0 THEN 1 ELSE 0 END + CASE WHEN NEW.agree = 0 THEN 1 ELSE 0 END,
    baseline_agree_n = baseline_agree_n - CASE WHEN OLD.baseline_agree = 1 THEN 1 ELSE 0 END + CASE WHEN NEW.baseline_agree = 1 THEN 1 ELSE 0 END,
    baseline_disagree_n = baseline_disagree_n - CASE WHEN OLD.baseline_agree = 0 THEN 1 ELSE 0 END + CASE WHEN NEW.baseline_agree = 0 THEN 1 ELSE 0 END
   WHERE fix_id = NEW.fix_id;
END;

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
  s.agrees + coalesce(vs.agree_n, 0) - coalesce(vs.baseline_agree_n, 0) AS agrees,
  s.disagrees + coalesce(vs.disagree_n, 0) - coalesce(vs.baseline_disagree_n, 0) AS disagrees,
  s.snapshot_generation AS snapshot_generation
FROM level_fixes_snapshot s
LEFT JOIN bloat_publish_overlay o
  ON o.kind = 'level_fix' AND o.id = s.id
LEFT JOIN level_fix_vote_stats vs ON vs.fix_id = s.id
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
  coalesce(vs.agree_n, 0) AS agrees,
  coalesce(vs.disagree_n, 0) AS disagrees,
  'local' AS snapshot_generation
FROM level_fixes w
LEFT JOIN bloat_publish_overlay o
  ON o.kind = 'level_fix' AND o.id = w.id
LEFT JOIN level_fix_vote_stats vs ON vs.fix_id = w.id
WHERE NOT EXISTS (SELECT 1 FROM level_fixes_snapshot s WHERE s.id = w.id);

-- ---------------------------------------------------------------- 包新增上报票
CREATE TABLE IF NOT EXISTS package_addition_vote_stats (
  addition_id TEXT PRIMARY KEY NOT NULL,
  agree_n INTEGER NOT NULL DEFAULT 0,
  disagree_n INTEGER NOT NULL DEFAULT 0,
  baseline_agree_n INTEGER NOT NULL DEFAULT 0,
  baseline_disagree_n INTEGER NOT NULL DEFAULT 0
) STRICT;

INSERT INTO package_addition_vote_stats (addition_id, agree_n, disagree_n, baseline_agree_n, baseline_disagree_n)
SELECT addition_id,
       coalesce(sum(CASE WHEN agree = 1 THEN 1 ELSE 0 END), 0),
       coalesce(sum(CASE WHEN agree = 0 THEN 1 ELSE 0 END), 0),
       coalesce(sum(CASE WHEN baseline_agree = 1 THEN 1 ELSE 0 END), 0),
       coalesce(sum(CASE WHEN baseline_agree = 0 THEN 1 ELSE 0 END), 0)
  FROM package_addition_votes GROUP BY addition_id
ON CONFLICT(addition_id) DO UPDATE SET
  agree_n = excluded.agree_n, disagree_n = excluded.disagree_n,
  baseline_agree_n = excluded.baseline_agree_n, baseline_disagree_n = excluded.baseline_disagree_n;

CREATE TRIGGER IF NOT EXISTS package_addition_votes_stats_ins AFTER INSERT ON package_addition_votes
BEGIN
  INSERT INTO package_addition_vote_stats (addition_id, agree_n, disagree_n, baseline_agree_n, baseline_disagree_n)
  VALUES (NEW.addition_id,
          CASE WHEN NEW.agree = 1 THEN 1 ELSE 0 END,
          CASE WHEN NEW.agree = 0 THEN 1 ELSE 0 END,
          CASE WHEN NEW.baseline_agree = 1 THEN 1 ELSE 0 END,
          CASE WHEN NEW.baseline_agree = 0 THEN 1 ELSE 0 END)
  ON CONFLICT(addition_id) DO UPDATE SET
    agree_n = agree_n + excluded.agree_n,
    disagree_n = disagree_n + excluded.disagree_n,
    baseline_agree_n = baseline_agree_n + excluded.baseline_agree_n,
    baseline_disagree_n = baseline_disagree_n + excluded.baseline_disagree_n;
END;

CREATE TRIGGER IF NOT EXISTS package_addition_votes_stats_del AFTER DELETE ON package_addition_votes
BEGIN
  UPDATE package_addition_vote_stats SET
    agree_n = agree_n - CASE WHEN OLD.agree = 1 THEN 1 ELSE 0 END,
    disagree_n = disagree_n - CASE WHEN OLD.agree = 0 THEN 1 ELSE 0 END,
    baseline_agree_n = baseline_agree_n - CASE WHEN OLD.baseline_agree = 1 THEN 1 ELSE 0 END,
    baseline_disagree_n = baseline_disagree_n - CASE WHEN OLD.baseline_agree = 0 THEN 1 ELSE 0 END
   WHERE addition_id = OLD.addition_id;
END;

CREATE TRIGGER IF NOT EXISTS package_addition_votes_stats_upd AFTER UPDATE OF agree, baseline_agree ON package_addition_votes
BEGIN
  UPDATE package_addition_vote_stats SET
    agree_n = agree_n - CASE WHEN OLD.agree = 1 THEN 1 ELSE 0 END + CASE WHEN NEW.agree = 1 THEN 1 ELSE 0 END,
    disagree_n = disagree_n - CASE WHEN OLD.agree = 0 THEN 1 ELSE 0 END + CASE WHEN NEW.agree = 0 THEN 1 ELSE 0 END,
    baseline_agree_n = baseline_agree_n - CASE WHEN OLD.baseline_agree = 1 THEN 1 ELSE 0 END + CASE WHEN NEW.baseline_agree = 1 THEN 1 ELSE 0 END,
    baseline_disagree_n = baseline_disagree_n - CASE WHEN OLD.baseline_agree = 0 THEN 1 ELSE 0 END + CASE WHEN NEW.baseline_agree = 0 THEN 1 ELSE 0 END
   WHERE addition_id = NEW.addition_id;
END;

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
  s.agrees + coalesce(vs.agree_n, 0) - coalesce(vs.baseline_agree_n, 0) AS agrees,
  s.disagrees + coalesce(vs.disagree_n, 0) - coalesce(vs.baseline_disagree_n, 0) AS disagrees,
  s.created_at AS created_at,
  s.updated_at AS updated_at,
  s.snapshot_generation AS snapshot_generation
FROM package_additions_snapshot s
LEFT JOIN bloat_publish_overlay o
  ON o.kind = 'package_addition' AND o.id = s.id
LEFT JOIN package_addition_vote_stats vs ON vs.addition_id = s.id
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
  coalesce(vs.agree_n, 0) AS agrees,
  coalesce(vs.disagree_n, 0) AS disagrees,
  a.created_at AS created_at,
  a.updated_at AS updated_at,
  'local' AS snapshot_generation
FROM package_additions a
LEFT JOIN bloat_publish_overlay o
  ON o.kind = 'package_addition' AND o.id = a.id
LEFT JOIN package_addition_vote_stats vs ON vs.addition_id = a.id
WHERE NOT EXISTS (SELECT 1 FROM package_additions_snapshot s WHERE s.pkg = a.pkg);

-- ---------------------------------------------------------------- 包投票（三态）
CREATE TABLE IF NOT EXISTS package_vote_stats (
  pkg TEXT PRIMARY KEY NOT NULL,
  yes_n INTEGER NOT NULL DEFAULT 0,
  no_n INTEGER NOT NULL DEFAULT 0,
  unknown_n INTEGER NOT NULL DEFAULT 0,
  total_n INTEGER NOT NULL DEFAULT 0,
  baseline_yes_n INTEGER NOT NULL DEFAULT 0,
  baseline_no_n INTEGER NOT NULL DEFAULT 0,
  baseline_unknown_n INTEGER NOT NULL DEFAULT 0,
  baseline_present_n INTEGER NOT NULL DEFAULT 0
) STRICT;

INSERT INTO package_vote_stats (pkg, yes_n, no_n, unknown_n, total_n, baseline_yes_n, baseline_no_n, baseline_unknown_n, baseline_present_n)
SELECT pkg,
       coalesce(sum(CASE WHEN can_remove = 1 THEN 1 ELSE 0 END), 0),
       coalesce(sum(CASE WHEN can_remove = 0 THEN 1 ELSE 0 END), 0),
       coalesce(sum(CASE WHEN can_remove IS NULL THEN 1 ELSE 0 END), 0),
       count(*),
       coalesce(sum(CASE WHEN baseline_present = 1 AND baseline_can_remove = 1 THEN 1 ELSE 0 END), 0),
       coalesce(sum(CASE WHEN baseline_present = 1 AND baseline_can_remove = 0 THEN 1 ELSE 0 END), 0),
       coalesce(sum(CASE WHEN baseline_present = 1 AND baseline_can_remove IS NULL THEN 1 ELSE 0 END), 0),
       coalesce(sum(baseline_present), 0)
  FROM package_votes GROUP BY pkg
ON CONFLICT(pkg) DO UPDATE SET
  yes_n = excluded.yes_n, no_n = excluded.no_n, unknown_n = excluded.unknown_n,
  total_n = excluded.total_n, baseline_yes_n = excluded.baseline_yes_n,
  baseline_no_n = excluded.baseline_no_n, baseline_unknown_n = excluded.baseline_unknown_n,
  baseline_present_n = excluded.baseline_present_n;

CREATE TRIGGER IF NOT EXISTS package_votes_stats_ins AFTER INSERT ON package_votes
BEGIN
  INSERT INTO package_vote_stats (pkg, yes_n, no_n, unknown_n, total_n, baseline_yes_n, baseline_no_n, baseline_unknown_n, baseline_present_n)
  VALUES (NEW.pkg,
          CASE WHEN NEW.can_remove = 1 THEN 1 ELSE 0 END,
          CASE WHEN NEW.can_remove = 0 THEN 1 ELSE 0 END,
          CASE WHEN NEW.can_remove IS NULL THEN 1 ELSE 0 END,
          1,
          CASE WHEN NEW.baseline_present = 1 AND NEW.baseline_can_remove = 1 THEN 1 ELSE 0 END,
          CASE WHEN NEW.baseline_present = 1 AND NEW.baseline_can_remove = 0 THEN 1 ELSE 0 END,
          CASE WHEN NEW.baseline_present = 1 AND NEW.baseline_can_remove IS NULL THEN 1 ELSE 0 END,
          CASE WHEN NEW.baseline_present = 1 THEN 1 ELSE 0 END)
  ON CONFLICT(pkg) DO UPDATE SET
    yes_n = yes_n + excluded.yes_n, no_n = no_n + excluded.no_n,
    unknown_n = unknown_n + excluded.unknown_n, total_n = total_n + excluded.total_n,
    baseline_yes_n = baseline_yes_n + excluded.baseline_yes_n,
    baseline_no_n = baseline_no_n + excluded.baseline_no_n,
    baseline_unknown_n = baseline_unknown_n + excluded.baseline_unknown_n,
    baseline_present_n = baseline_present_n + excluded.baseline_present_n;
END;

CREATE TRIGGER IF NOT EXISTS package_votes_stats_del AFTER DELETE ON package_votes
BEGIN
  UPDATE package_vote_stats SET
    yes_n = yes_n - CASE WHEN OLD.can_remove = 1 THEN 1 ELSE 0 END,
    no_n = no_n - CASE WHEN OLD.can_remove = 0 THEN 1 ELSE 0 END,
    unknown_n = unknown_n - CASE WHEN OLD.can_remove IS NULL THEN 1 ELSE 0 END,
    total_n = total_n - 1,
    baseline_yes_n = baseline_yes_n - CASE WHEN OLD.baseline_present = 1 AND OLD.baseline_can_remove = 1 THEN 1 ELSE 0 END,
    baseline_no_n = baseline_no_n - CASE WHEN OLD.baseline_present = 1 AND OLD.baseline_can_remove = 0 THEN 1 ELSE 0 END,
    baseline_unknown_n = baseline_unknown_n - CASE WHEN OLD.baseline_present = 1 AND OLD.baseline_can_remove IS NULL THEN 1 ELSE 0 END,
    baseline_present_n = baseline_present_n - CASE WHEN OLD.baseline_present = 1 THEN 1 ELSE 0 END
   WHERE pkg = OLD.pkg;
END;

CREATE TRIGGER IF NOT EXISTS package_votes_stats_upd AFTER UPDATE OF can_remove, baseline_present, baseline_can_remove ON package_votes
BEGIN
  UPDATE package_vote_stats SET
    yes_n = yes_n - CASE WHEN OLD.can_remove = 1 THEN 1 ELSE 0 END + CASE WHEN NEW.can_remove = 1 THEN 1 ELSE 0 END,
    no_n = no_n - CASE WHEN OLD.can_remove = 0 THEN 1 ELSE 0 END + CASE WHEN NEW.can_remove = 0 THEN 1 ELSE 0 END,
    unknown_n = unknown_n - CASE WHEN OLD.can_remove IS NULL THEN 1 ELSE 0 END + CASE WHEN NEW.can_remove IS NULL THEN 1 ELSE 0 END,
    baseline_yes_n = baseline_yes_n - CASE WHEN OLD.baseline_present = 1 AND OLD.baseline_can_remove = 1 THEN 1 ELSE 0 END
                                        + CASE WHEN NEW.baseline_present = 1 AND NEW.baseline_can_remove = 1 THEN 1 ELSE 0 END,
    baseline_no_n = baseline_no_n - CASE WHEN OLD.baseline_present = 1 AND OLD.baseline_can_remove = 0 THEN 1 ELSE 0 END
                                     + CASE WHEN NEW.baseline_present = 1 AND NEW.baseline_can_remove = 0 THEN 1 ELSE 0 END,
    baseline_unknown_n = baseline_unknown_n - CASE WHEN OLD.baseline_present = 1 AND OLD.baseline_can_remove IS NULL THEN 1 ELSE 0 END
                                                + CASE WHEN NEW.baseline_present = 1 AND NEW.baseline_can_remove IS NULL THEN 1 ELSE 0 END,
    baseline_present_n = baseline_present_n - CASE WHEN OLD.baseline_present = 1 THEN 1 ELSE 0 END
                                              + CASE WHEN NEW.baseline_present = 1 THEN 1 ELSE 0 END
   WHERE pkg = NEW.pkg;
END;

DROP VIEW IF EXISTS package_votes_visible;

CREATE VIEW package_votes_visible AS
SELECT
  s.pkg AS pkg,
  s.source_id_order AS source_id_order,
  s.yes_votes + coalesce(vs.yes_n, 0) - coalesce(vs.baseline_yes_n, 0) AS yes_votes,
  s.no_votes + coalesce(vs.no_n, 0) - coalesce(vs.baseline_no_n, 0) AS no_votes,
  s.unknown_votes + coalesce(vs.unknown_n, 0) - coalesce(vs.baseline_unknown_n, 0) AS unknown_votes,
  s.yes_votes + s.no_votes + s.unknown_votes + coalesce(vs.total_n, 0) - coalesce(vs.baseline_present_n, 0) AS total_votes,
  s.snapshot_generation AS snapshot_generation
FROM package_votes_snapshot s
LEFT JOIN package_vote_stats vs ON vs.pkg = s.pkg
UNION ALL
SELECT
  v.pkg AS pkg,
  substr(hex(zeroblob(64)), 1, 128 - length(CAST(min(v.rowid) AS TEXT))) || CAST(min(v.rowid) AS TEXT) AS source_id_order,
  sum(CASE WHEN v.can_remove = 1 THEN 1 ELSE 0 END) AS yes_votes,
  sum(CASE WHEN v.can_remove = 0 THEN 1 ELSE 0 END) AS no_votes,
  sum(CASE WHEN v.can_remove IS NULL THEN 1 ELSE 0 END) AS unknown_votes,
  count(*) AS total_votes,
  'local' AS snapshot_generation
FROM package_votes v
WHERE NOT EXISTS (SELECT 1 FROM package_votes_snapshot s WHERE s.pkg = v.pkg)
GROUP BY v.pkg;

-- ---------------------------------------------------------------- 三维度选票（快照分支用计数表）
CREATE TABLE IF NOT EXISTS level_fix_ballot_stats (
  pkg TEXT NOT NULL,
  dimension TEXT NOT NULL,
  choice TEXT NOT NULL,
  cur_n INTEGER NOT NULL DEFAULT 0,
  base_n INTEGER NOT NULL DEFAULT 0,
  PRIMARY KEY (pkg, dimension, choice)
) STRICT;

INSERT INTO level_fix_ballot_stats (pkg, dimension, choice, cur_n, base_n)
SELECT k.pkg, k.dimension, k.choice,
       coalesce((SELECT count(*) FROM level_fix_ballots b
                  WHERE b.pkg = k.pkg AND b.dimension = k.dimension AND b.choice = k.choice), 0),
       coalesce((SELECT count(*) FROM level_fix_ballots b
                  WHERE b.pkg = k.pkg AND b.dimension = k.dimension AND b.baseline_choice = k.choice), 0)
  FROM (
    SELECT pkg, dimension, choice FROM level_fix_ballots
    UNION
    SELECT pkg, dimension, baseline_choice FROM level_fix_ballots WHERE baseline_choice IS NOT NULL
  ) k
 WHERE 1
ON CONFLICT(pkg, dimension, choice) DO UPDATE SET
  cur_n = excluded.cur_n, base_n = excluded.base_n;

CREATE TRIGGER IF NOT EXISTS level_fix_ballots_stats_ins AFTER INSERT ON level_fix_ballots
BEGIN
  INSERT INTO level_fix_ballot_stats (pkg, dimension, choice, cur_n, base_n)
  VALUES (NEW.pkg, NEW.dimension, NEW.choice, 1, 0)
  ON CONFLICT(pkg, dimension, choice) DO UPDATE SET cur_n = cur_n + 1;
  INSERT INTO level_fix_ballot_stats (pkg, dimension, choice, cur_n, base_n)
  SELECT NEW.pkg, NEW.dimension, NEW.baseline_choice, 0, 1
   WHERE NEW.baseline_choice IS NOT NULL
  ON CONFLICT(pkg, dimension, choice) DO UPDATE SET base_n = base_n + 1;
END;

CREATE TRIGGER IF NOT EXISTS level_fix_ballots_stats_del AFTER DELETE ON level_fix_ballots
BEGIN
  UPDATE level_fix_ballot_stats SET cur_n = cur_n - 1
   WHERE pkg = OLD.pkg AND dimension = OLD.dimension AND choice = OLD.choice;
  UPDATE level_fix_ballot_stats SET base_n = base_n - 1
   WHERE OLD.baseline_choice IS NOT NULL
     AND pkg = OLD.pkg AND dimension = OLD.dimension AND choice = OLD.baseline_choice;
END;

CREATE TRIGGER IF NOT EXISTS level_fix_ballots_stats_upd AFTER UPDATE OF choice, baseline_choice ON level_fix_ballots
BEGIN
  UPDATE level_fix_ballot_stats SET cur_n = cur_n - 1
   WHERE pkg = OLD.pkg AND dimension = OLD.dimension AND choice = OLD.choice;
  UPDATE level_fix_ballot_stats SET base_n = base_n - 1
   WHERE OLD.baseline_choice IS NOT NULL
     AND pkg = OLD.pkg AND dimension = OLD.dimension AND choice = OLD.baseline_choice;
  INSERT INTO level_fix_ballot_stats (pkg, dimension, choice, cur_n, base_n)
  VALUES (NEW.pkg, NEW.dimension, NEW.choice, 1, 0)
  ON CONFLICT(pkg, dimension, choice) DO UPDATE SET cur_n = cur_n + 1;
  INSERT INTO level_fix_ballot_stats (pkg, dimension, choice, cur_n, base_n)
  SELECT NEW.pkg, NEW.dimension, NEW.baseline_choice, 0, 1
   WHERE NEW.baseline_choice IS NOT NULL
  ON CONFLICT(pkg, dimension, choice) DO UPDATE SET base_n = base_n + 1;
END;

DROP VIEW IF EXISTS level_fix_ballots_visible;

CREATE VIEW level_fix_ballots_visible AS
SELECT
  s.pkg AS pkg,
  s.dimension AS dimension,
  s.choice AS choice,
  s.votes + coalesce(bs.cur_n, 0) - coalesce(bs.base_n, 0) AS votes,
  s.source_id_order AS source_id_order,
  s.snapshot_generation AS snapshot_generation
FROM level_fix_ballots_snapshot s
LEFT JOIN level_fix_ballot_stats bs
  ON bs.pkg = s.pkg AND bs.dimension = s.dimension AND bs.choice = s.choice
UNION ALL
SELECT
  b.pkg AS pkg,
  b.dimension AS dimension,
  b.choice AS choice,
  count(*) - coalesce(sum(CASE WHEN b.baseline_choice = b.choice THEN 1 ELSE 0 END), 0) AS votes,
  substr(hex(zeroblob(64)), 1, 128 - length(CAST(min(b.rowid) AS TEXT))) || CAST(min(b.rowid) AS TEXT) AS source_id_order,
  'local' AS snapshot_generation
FROM level_fix_ballots b
WHERE NOT EXISTS (
  SELECT 1 FROM level_fix_ballots_snapshot s
   WHERE s.pkg = b.pkg AND s.dimension = b.dimension AND s.choice = b.choice
)
GROUP BY b.pkg, b.dimension, b.choice;

-- ---------------------------------------------------------------- 帖子点赞
CREATE TABLE IF NOT EXISTS post_like_stats (
  post_id TEXT PRIMARY KEY NOT NULL,
  active_n INTEGER NOT NULL DEFAULT 0,
  baseline_n INTEGER NOT NULL DEFAULT 0
) STRICT;

INSERT INTO post_like_stats (post_id, active_n, baseline_n)
SELECT post_id,
       coalesce(sum(CASE WHEN active = 1 THEN 1 ELSE 0 END), 0),
       coalesce(sum(baseline_present), 0)
  FROM post_likes GROUP BY post_id
ON CONFLICT(post_id) DO UPDATE SET active_n = excluded.active_n, baseline_n = excluded.baseline_n;

CREATE TRIGGER IF NOT EXISTS post_likes_stats_ins AFTER INSERT ON post_likes
BEGIN
  INSERT INTO post_like_stats (post_id, active_n, baseline_n)
  VALUES (NEW.post_id, CASE WHEN NEW.active = 1 THEN 1 ELSE 0 END, NEW.baseline_present)
  ON CONFLICT(post_id) DO UPDATE SET
    active_n = active_n + excluded.active_n,
    baseline_n = baseline_n + excluded.baseline_n;
END;

CREATE TRIGGER IF NOT EXISTS post_likes_stats_del AFTER DELETE ON post_likes
BEGIN
  UPDATE post_like_stats SET
    active_n = active_n - CASE WHEN OLD.active = 1 THEN 1 ELSE 0 END,
    baseline_n = baseline_n - OLD.baseline_present
   WHERE post_id = OLD.post_id;
END;

CREATE TRIGGER IF NOT EXISTS post_likes_stats_upd AFTER UPDATE OF active, baseline_present ON post_likes
BEGIN
  UPDATE post_like_stats SET
    active_n = active_n - CASE WHEN OLD.active = 1 THEN 1 ELSE 0 END + CASE WHEN NEW.active = 1 THEN 1 ELSE 0 END,
    baseline_n = baseline_n - OLD.baseline_present + NEW.baseline_present
   WHERE post_id = NEW.post_id;
END;

DROP VIEW IF EXISTS posts_visible;

CREATE VIEW posts_visible AS
SELECT
  s.id AS id,
  s.source_id_order AS source_id_order,
  coalesce(json_extract(e.payload_json, '$.title'), s.title) AS title,
  coalesce(json_extract(e.payload_json, '$.body'), s.body) AS body,
  coalesce(json_extract(e.payload_json, '$.author'), s.author) AS author,
  s.author_id AS author_id,
  s.pinned AS pinned,
  s.locked AS locked,
  coalesce(json_extract(e.payload_json, '$.category'), s.category) AS category,
  coalesce(json_extract(e.payload_json, '$.tags_json'), s.tags_json) AS tags_json,
  s.created_at AS created_at,
  coalesce(json_extract(e.payload_json, '$.updated_at'), s.updated_at) AS updated_at,
  s.comments AS comments,
  s.likes + coalesce(ls.active_n, 0) - coalesce(ls.baseline_n, 0) AS likes,
  s.snapshot_generation AS snapshot_generation
FROM posts_snapshot s
LEFT JOIN content_edits e ON e.kind = 'post' AND e.id = s.id
LEFT JOIN post_like_stats ls ON ls.post_id = s.id
WHERE NOT EXISTS (SELECT 1 FROM content_deletions d WHERE d.kind = 'post' AND d.id = s.id)
UNION ALL
SELECT
  p.id AS id,
  substr(hex(zeroblob(64)), 1, 128 - length(p.id)) || p.id AS source_id_order,
  coalesce(json_extract(e.payload_json, '$.title'), p.title) AS title,
  coalesce(json_extract(e.payload_json, '$.body'), p.body) AS body,
  coalesce(json_extract(e.payload_json, '$.author'), p.author) AS author,
  p.author_id AS author_id,
  p.pinned AS pinned,
  p.locked AS locked,
  coalesce(json_extract(e.payload_json, '$.category'), p.category) AS category,
  coalesce(json_extract(e.payload_json, '$.tags_json'), p.tags_json) AS tags_json,
  p.created_at AS created_at,
  coalesce(json_extract(e.payload_json, '$.updated_at'), p.updated_at) AS updated_at,
  (SELECT count(*) FROM post_comments c WHERE c.post_id = p.id AND NOT EXISTS (
     SELECT 1 FROM content_deletions d WHERE d.kind = 'post_comment' AND d.id = c.id)) AS comments,
  coalesce(ls.active_n, 0) AS likes,
  'local' AS snapshot_generation
FROM community_posts p
LEFT JOIN content_edits e ON e.kind = 'post' AND e.id = p.id
LEFT JOIN post_like_stats ls ON ls.post_id = p.id
WHERE NOT EXISTS (SELECT 1 FROM content_deletions d WHERE d.kind = 'post' AND d.id = p.id);

-- ---------------------------------------------------------------- 众筹认筹
CREATE TABLE IF NOT EXISTS crowd_pledge_stats (
  crowd_id TEXT PRIMARY KEY NOT NULL,
  joined_delta INTEGER NOT NULL DEFAULT 0
) STRICT;

INSERT INTO crowd_pledge_stats (crowd_id, joined_delta)
SELECT crowd_id,
       count(*) - coalesce(sum(baseline_present), 0)
  FROM crowd_airport_pledges GROUP BY crowd_id
ON CONFLICT(crowd_id) DO UPDATE SET joined_delta = excluded.joined_delta;

CREATE TRIGGER IF NOT EXISTS crowd_pledges_stats_ins AFTER INSERT ON crowd_airport_pledges
BEGIN
  INSERT INTO crowd_pledge_stats (crowd_id, joined_delta)
  VALUES (NEW.crowd_id, 1 - NEW.baseline_present)
  ON CONFLICT(crowd_id) DO UPDATE SET joined_delta = joined_delta + excluded.joined_delta;
END;

CREATE TRIGGER IF NOT EXISTS crowd_pledges_stats_del AFTER DELETE ON crowd_airport_pledges
BEGIN
  UPDATE crowd_pledge_stats SET joined_delta = joined_delta - (1 - OLD.baseline_present)
   WHERE crowd_id = OLD.crowd_id;
END;

CREATE TRIGGER IF NOT EXISTS crowd_pledges_stats_upd AFTER UPDATE OF baseline_present ON crowd_airport_pledges
BEGIN
  UPDATE crowd_pledge_stats SET
    joined_delta = joined_delta + OLD.baseline_present - NEW.baseline_present
   WHERE crowd_id = NEW.crowd_id;
END;

DROP VIEW IF EXISTS crowd_airports_visible;

CREATE VIEW crowd_airports_visible AS
SELECT
  s.id AS id,
  s.source_id_order AS source_id_order,
  s.name AS name,
  s.url AS url,
  s.summary AS summary,
  s.share AS share,
  s.author AS author,
  s.author_id AS author_id,
  s.target AS target,
  CASE WHEN s.status = 'open'
        AND s."joined" + coalesce(ps.joined_delta, 0) >= s.target
       THEN 'funded' ELSE s.status END AS status,
  s.created_at AS created_at,
  s.updated_at AS updated_at,
  s.period AS period,
  s.total_price AS total_price,
  s.details AS details,
  s.group_id AS group_id,
  s."joined" + coalesce(ps.joined_delta, 0) AS joined,
  s.snapshot_generation AS snapshot_generation
FROM crowd_airports_snapshot s
LEFT JOIN crowd_pledge_stats ps ON ps.crowd_id = s.id
WHERE NOT EXISTS (SELECT 1 FROM crowd_airports c WHERE c.id = s.id)
UNION ALL
SELECT
  c.id AS id,
  substr(hex(zeroblob(64)), 1, 128 - length(c.id)) || c.id AS source_id_order,
  c.name AS name,
  c.url AS url,
  c.summary AS summary,
  c.share AS share,
  c.author AS author,
  c.author_id AS author_id,
  c.target AS target,
  CASE WHEN c.status <> 'open' THEN c.status
       WHEN coalesce(s.status, 'open') <> 'open' THEN s.status
       WHEN coalesce(s."joined", 0) + coalesce(ps.joined_delta, 0) >= c.target
       THEN 'funded'
       ELSE 'open' END AS status,
  c.created_at AS created_at,
  c.updated_at AS updated_at,
  CASE WHEN c.period <> '' THEN c.period ELSE coalesce(s.period, '') END AS period,
  coalesce(c.total_price, s.total_price) AS total_price,
  CASE WHEN c.details <> '' THEN c.details ELSE coalesce(s.details, '') END AS details,
  coalesce(c.group_id, s.group_id) AS group_id,
  coalesce(s."joined", 0) + coalesce(ps.joined_delta, 0) AS joined,
  'local' AS snapshot_generation
FROM crowd_airports c
LEFT JOIN crowd_airports_snapshot s ON s.id = c.id
LEFT JOIN crowd_pledge_stats ps ON ps.crowd_id = c.id;
