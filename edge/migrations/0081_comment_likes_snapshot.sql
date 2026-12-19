-- 0081: keep legacy Supabase comment likes available to CF-only inbox reads.
-- D1 comment_likes remains the live CF writer table; this is the refreshed upstream baseline.
CREATE TABLE IF NOT EXISTS comment_likes_snapshot (
  comment_id TEXT NOT NULL CHECK (length(comment_id) BETWEEN 1 AND 20 AND comment_id NOT GLOB '*[^0-9]*'),
  voter TEXT NOT NULL CHECK (length(voter) BETWEEN 1 AND 60),
  created_at TEXT NOT NULL CHECK (length(created_at) = 27 AND substr(created_at, 20, 1) = '.'
    AND substr(created_at, 27, 1) = 'Z'
    AND replace(replace(replace(replace(replace(created_at, '-', ''), 'T', ''), ':', ''), '.', ''), 'Z', '')
        NOT GLOB '*[^0-9]*'),
  source_id_order TEXT NOT NULL UNIQUE CHECK (length(source_id_order) = 128 AND source_id_order NOT GLOB '*[^0-9]*'),
  snapshot_generation TEXT NOT NULL,
  PRIMARY KEY (comment_id, voter)
) STRICT;

CREATE TABLE IF NOT EXISTS comment_likes_hidden (
  comment_id TEXT NOT NULL CHECK (length(comment_id) BETWEEN 1 AND 20 AND comment_id NOT GLOB '*[^0-9]*'),
  voter TEXT NOT NULL CHECK (length(voter) BETWEEN 1 AND 60),
  hidden_at TEXT NOT NULL CHECK (length(hidden_at) = 27 AND substr(hidden_at, 20, 1) = '.'
    AND substr(hidden_at, 27, 1) = 'Z'
    AND replace(replace(replace(replace(replace(hidden_at, '-', ''), 'T', ''), ':', ''), '.', ''), 'Z', '')
        NOT GLOB '*[^0-9]*'),
  PRIMARY KEY (comment_id, voter)
) STRICT;

CREATE INDEX IF NOT EXISTS comment_likes_snapshot_comment_idx
  ON comment_likes_snapshot(comment_id, created_at DESC, source_id_order DESC);
CREATE INDEX IF NOT EXISTS comment_likes_local_comment_idx
  ON comment_likes(comment_id, created_at DESC);

-- Widen the snapshot manifest domain check without losing existing domains.
CREATE TABLE IF NOT EXISTS snapshot_metadata_v6 (
  domain TEXT PRIMARY KEY CHECK (domain IN (
    'plans','recommendations','airport_entries','crowd_airports',
    'package_votes','description_fixes','level_fixes','level_fix_ballots',
    'posts','post_comments','post_boosts','sponsor_entries','package_additions',
    'package_scores','package_scores_rom','comment_likes'
  )),
  generation TEXT NOT NULL,
  row_count INTEGER NOT NULL CHECK (row_count >= 0),
  source_updated_at TEXT NOT NULL,
  loaded_at TEXT NOT NULL
) STRICT;

INSERT OR IGNORE INTO snapshot_metadata_v6 (domain, generation, row_count, source_updated_at, loaded_at)
SELECT domain, generation, row_count, source_updated_at, loaded_at FROM snapshot_metadata;
DROP TABLE snapshot_metadata;
ALTER TABLE snapshot_metadata_v6 RENAME TO snapshot_metadata;
