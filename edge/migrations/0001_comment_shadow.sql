-- Local/isolated D1 shadow projection only. No public read route is defined.
-- Source IDs stay TEXT to preserve PostgreSQL bigint values without JS precision loss.
CREATE TABLE IF NOT EXISTS comment_events_processed (
  event_id TEXT PRIMARY KEY,
  payload_hash TEXT NOT NULL,
  processed_at TEXT
) STRICT;

CREATE TABLE IF NOT EXISTS community_comments_shadow (
  source_system TEXT NOT NULL CHECK (source_system = 'supabase'),
  source_id TEXT NOT NULL CHECK (length(source_id) > 0 AND source_id NOT GLOB '*[^0-9]*' AND substr(source_id, 1, 1) BETWEEN '1' AND '9'),
  source_id_order TEXT NOT NULL CHECK (length(source_id_order) = 128 AND source_id_order NOT GLOB '*[^0-9]*'),
  source_version TEXT NOT NULL CHECK (length(source_version) > 0 AND source_version NOT GLOB '*[^0-9]*'),
  source_version_order TEXT NOT NULL CHECK (length(source_version_order) = 128 AND source_version_order NOT GLOB '*[^0-9]*'),
  created_at_order TEXT CHECK (created_at_order IS NULL OR (length(created_at_order) = 27 AND substr(created_at_order, 5, 1) = '-' AND substr(created_at_order, 8, 1) = '-' AND substr(created_at_order, 11, 1) = 'T' AND substr(created_at_order, 14, 1) = ':' AND substr(created_at_order, 17, 1) = ':' AND substr(created_at_order, 20, 1) = '.' AND substr(created_at_order, 27, 1) = 'Z' AND replace(replace(replace(replace(replace(created_at_order, '-', ''), 'T', ''), ':', ''), '.', ''), 'Z', '') NOT GLOB '*[^0-9]*')), 
  kind TEXT CHECK (kind IN ('plan', 'app', 'recommend', 'airport')),
  target TEXT,
  parent_source_id TEXT,
  author TEXT,
  device_model TEXT,
  system_name TEXT,
  body TEXT,
  created_at TEXT,
  deleted_at TEXT,
  PRIMARY KEY (source_system, source_id)
) STRICT;

CREATE TABLE IF NOT EXISTS comment_readiness_metadata (
  singleton_id INTEGER PRIMARY KEY CHECK (singleton_id = 1),
  snapshot_generation TEXT NOT NULL,
  baseline_complete INTEGER NOT NULL CHECK (baseline_complete IN (0, 1)),
  outbox_caught_up INTEGER NOT NULL CHECK (outbox_caught_up IN (0, 1)),
  outbox_lag_seconds INTEGER NOT NULL CHECK (outbox_lag_seconds >= 0),
  last_reconciled_at TEXT NOT NULL,
  unexplained_diffs INTEGER NOT NULL CHECK (unexplained_diffs >= 0)
) STRICT;

-- Deliberately insert no readiness row. A separate verified backfill/reconciler must
-- maintain this metadata; absent row means the read route remains closed.

CREATE INDEX IF NOT EXISTS comment_shadow_thread_idx
  ON community_comments_shadow(kind, target, created_at_order DESC, source_id_order DESC)
  WHERE deleted_at IS NULL;
CREATE INDEX IF NOT EXISTS comment_shadow_parent_idx
  ON community_comments_shadow(source_system, parent_source_id)
  WHERE parent_source_id IS NOT NULL AND deleted_at IS NULL;
