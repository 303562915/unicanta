-- 0090: keep legacy Supabase follows available to CF-only follower reads.
-- D1 identity_follow remains the live CF writer table; this is the refreshed upstream baseline.
CREATE TABLE IF NOT EXISTS follows_snapshot (
  follower TEXT NOT NULL CHECK (length(follower) BETWEEN 1 AND 20 AND follower NOT GLOB '*[^0-9]*'),
  followee TEXT NOT NULL CHECK (length(followee) BETWEEN 1 AND 20 AND followee NOT GLOB '*[^0-9]*'),
  created_at TEXT NOT NULL CHECK (length(created_at) = 27 AND substr(created_at, 20, 1) = '.'
    AND substr(created_at, 27, 1) = 'Z'
    AND replace(replace(replace(replace(replace(created_at, '-', ''), 'T', ''), ':', ''), '.', ''), 'Z', '')
        NOT GLOB '*[^0-9]*'),
  source_id_order TEXT NOT NULL UNIQUE CHECK (length(source_id_order) = 128 AND source_id_order NOT GLOB '*[^0-9]*'),
  snapshot_generation TEXT NOT NULL,
  PRIMARY KEY (follower, followee),
  CHECK (follower <> followee)
) STRICT;

CREATE TABLE IF NOT EXISTS identity_follow_hidden (
  follower TEXT NOT NULL CHECK (length(follower) BETWEEN 1 AND 20 AND follower NOT GLOB '*[^0-9]*'),
  followee TEXT NOT NULL CHECK (length(followee) BETWEEN 1 AND 20 AND followee NOT GLOB '*[^0-9]*'),
  hidden_at TEXT NOT NULL CHECK (length(hidden_at) = 27 AND substr(hidden_at, 20, 1) = '.'
    AND substr(hidden_at, 27, 1) = 'Z'
    AND replace(replace(replace(replace(replace(hidden_at, '-', ''), 'T', ''), ':', ''), '.', ''), 'Z', '')
        NOT GLOB '*[^0-9]*'),
  PRIMARY KEY (follower, followee)
) STRICT;

CREATE INDEX IF NOT EXISTS follows_snapshot_followee_idx
  ON follows_snapshot(followee, created_at DESC, source_id_order DESC);
CREATE INDEX IF NOT EXISTS follows_snapshot_follower_idx
  ON follows_snapshot(follower, created_at DESC, source_id_order DESC);

-- Effective follows: a local CF row overrides the snapshot for the same key, and an unfollow
-- leaves a tombstone that suppresses the snapshot row until the user follows again.
CREATE VIEW IF NOT EXISTS identity_follow_effective AS
  SELECT s.follower, s.followee, s.created_at
    FROM follows_snapshot s
   WHERE NOT EXISTS (
           SELECT 1 FROM identity_follow f
            WHERE f.follower = s.follower AND f.followee = s.followee)
     AND NOT EXISTS (
           SELECT 1 FROM identity_follow_hidden h
            WHERE h.follower = s.follower AND h.followee = s.followee AND h.hidden_at >= s.created_at)
  UNION ALL
  SELECT f.follower, f.followee, f.created_at
    FROM identity_follow f
   WHERE NOT EXISTS (
           SELECT 1 FROM identity_follow_hidden h
            WHERE h.follower = f.follower AND h.followee = f.followee AND h.hidden_at >= f.created_at);

-- Widen the snapshot manifest domain check without losing existing domains.
CREATE TABLE IF NOT EXISTS snapshot_metadata_v8 (
  domain TEXT PRIMARY KEY CHECK (domain IN (
    'plans','recommendations','airport_entries','crowd_airports',
    'package_votes','description_fixes','level_fixes','level_fix_ballots',
    'posts','post_comments','post_boosts','sponsor_entries','package_additions',
    'package_scores','package_scores_rom','comment_likes','plan_votes','follows'
  )),
  generation TEXT NOT NULL,
  row_count INTEGER NOT NULL CHECK (row_count >= 0),
  source_updated_at TEXT NOT NULL,
  loaded_at TEXT NOT NULL
) STRICT;

INSERT OR IGNORE INTO snapshot_metadata_v8 (domain, generation, row_count, source_updated_at, loaded_at)
SELECT domain, generation, row_count, source_updated_at, loaded_at FROM snapshot_metadata;
DROP TABLE snapshot_metadata;
ALTER TABLE snapshot_metadata_v8 RENAME TO snapshot_metadata;
