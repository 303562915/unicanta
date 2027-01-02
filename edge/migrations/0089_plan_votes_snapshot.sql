-- 0089: keep legacy Supabase plan votes available to CF-only inbox reads.
-- D1 plan_votes remains the live CF writer table (plus imported baseline rows); this is the
-- refreshed upstream baseline used to surface votes cast by older clients on Supabase.
CREATE TABLE IF NOT EXISTS plan_votes_snapshot (
  plan_id TEXT NOT NULL CHECK (length(plan_id) BETWEEN 1 AND 20 AND plan_id NOT GLOB '*[^0-9]*' AND substr(plan_id, 1, 1) <> '0'),
  voter TEXT NOT NULL CHECK (length(voter) BETWEEN 1 AND 60),
  created_at TEXT NOT NULL CHECK (length(created_at) = 27 AND substr(created_at, 20, 1) = '.'
    AND substr(created_at, 27, 1) = 'Z'
    AND replace(replace(replace(replace(replace(created_at, '-', ''), 'T', ''), ':', ''), '.', ''), 'Z', '')
        NOT GLOB '*[^0-9]*'),
  source_id_order TEXT NOT NULL UNIQUE CHECK (length(source_id_order) = 128 AND source_id_order NOT GLOB '*[^0-9]*'),
  snapshot_generation TEXT NOT NULL,
  PRIMARY KEY (plan_id, voter)
) STRICT;

CREATE INDEX IF NOT EXISTS plan_votes_snapshot_plan_idx
  ON plan_votes_snapshot(plan_id, created_at DESC, source_id_order DESC);

-- Widen the snapshot manifest domain check without losing existing domains.
CREATE TABLE IF NOT EXISTS snapshot_metadata_v7 (
  domain TEXT PRIMARY KEY CHECK (domain IN (
    'plans','recommendations','airport_entries','crowd_airports',
    'package_votes','description_fixes','level_fixes','level_fix_ballots',
    'posts','post_comments','post_boosts','sponsor_entries','package_additions',
    'package_scores','package_scores_rom','comment_likes','plan_votes'
  )),
  generation TEXT NOT NULL,
  row_count INTEGER NOT NULL CHECK (row_count >= 0),
  source_updated_at TEXT NOT NULL,
  loaded_at TEXT NOT NULL
) STRICT;

INSERT OR IGNORE INTO snapshot_metadata_v7 (domain, generation, row_count, source_updated_at, loaded_at)
SELECT domain, generation, row_count, source_updated_at, loaded_at FROM snapshot_metadata;
DROP TABLE snapshot_metadata;
ALTER TABLE snapshot_metadata_v7 RENAME TO snapshot_metadata;
