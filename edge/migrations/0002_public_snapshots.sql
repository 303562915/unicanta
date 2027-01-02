-- Public community snapshots: read-only D1 projections of non-chat, non-identity content.
-- Supabase remains the write source of truth. These tables contain no users, device tokens,
-- voter identities, chat, messages, or private profile data. Snapshot rows are replaced by generation.
--
-- Live remote bootstrap was executed before this file was checked in. CI/local D1 therefore tests
-- the schema from scratch, while remote deployment sees the same tables and IF NOT EXISTS is safe.

-- `plans_snapshot`, `recommendations_snapshot`, `airport_entries_snapshot`, and
-- `crowd_airports_snapshot` were seeded with 450/58/72/1 rows respectively before migration 0002
-- existed. The shipped API depends on these exact column names and types; changing this migration
-- alone cannot alter an already-created remote table. See the maintained schema review in
-- `session-tasks/edge-public-snapshot-tests.md` and use a new numbered migration for future DDL edits.
-- `owner`/`author_id` are public IDs only; no user tokens or vote-owner rows are stored here.

CREATE TABLE IF NOT EXISTS plans_snapshot (
 id TEXT PRIMARY KEY CHECK(length(id)>0 AND id NOT GLOB '*[^0-9]*' AND substr(id,1,1) BETWEEN '1' AND '9'),
 source_id_order TEXT NOT NULL CHECK(length(source_id_order)=128 AND source_id_order NOT GLOB '*[^0-9]*'),
 title TEXT NOT NULL, note TEXT NOT NULL, brand TEXT NOT NULL, model TEXT NOT NULL,
 codename TEXT NOT NULL, rom TEXT NOT NULL, rom_version INTEGER NOT NULL, rom_build TEXT NOT NULL,
 sdk INTEGER NOT NULL, market_name TEXT NOT NULL, packages_json TEXT NOT NULL CHECK(json_valid(packages_json)),
 owner TEXT NOT NULL, owner_name TEXT NOT NULL, created_at TEXT NOT NULL, rebooted_at TEXT NOT NULL,
 is_test INTEGER NOT NULL CHECK(is_test IN (0,1)), votes INTEGER NOT NULL CHECK(votes>=0),
 comments INTEGER NOT NULL CHECK(comments>=0), snapshot_generation TEXT NOT NULL
) STRICT;

CREATE TABLE IF NOT EXISTS recommendations_snapshot (
 id TEXT PRIMARY KEY CHECK(length(id)>0 AND id NOT GLOB '*[^0-9]*' AND substr(id,1,1) BETWEEN '1' AND '9'),
 source_id_order TEXT NOT NULL CHECK(length(source_id_order)=128 AND source_id_order NOT GLOB '*[^0-9]*'),
 name TEXT NOT NULL, url TEXT NOT NULL, category TEXT NOT NULL, summary TEXT NOT NULL,
 license TEXT NOT NULL, author TEXT NOT NULL, author_id TEXT NOT NULL, icon TEXT NOT NULL,
 applied INTEGER NOT NULL CHECK(applied IN (0,1)), created_at TEXT NOT NULL, updated_at TEXT NOT NULL,
 agrees INTEGER NOT NULL CHECK(agrees>=0), disagrees INTEGER NOT NULL CHECK(disagrees>=0),
 snapshot_generation TEXT NOT NULL
) STRICT;

CREATE TABLE IF NOT EXISTS airport_entries_snapshot (
 id TEXT PRIMARY KEY CHECK(length(id)>0 AND id NOT GLOB '*[^0-9]*' AND substr(id,1,1) BETWEEN '1' AND '9'),
 source_id_order TEXT NOT NULL CHECK(length(source_id_order)=128 AND source_id_order NOT GLOB '*[^0-9]*'),
 name TEXT NOT NULL, url TEXT NOT NULL, summary TEXT NOT NULL, kind TEXT NOT NULL,
 author TEXT NOT NULL, author_id TEXT NOT NULL, created_at TEXT NOT NULL,
 approved INTEGER NOT NULL CHECK(approved IN (0,1)), agrees INTEGER NOT NULL CHECK(agrees>=0),
 disagrees INTEGER NOT NULL CHECK(disagrees>=0), stars REAL NOT NULL CHECK(stars>=0 AND stars<=5),
 rating_count INTEGER NOT NULL CHECK(rating_count>=0), detail_json TEXT NOT NULL CHECK(json_valid(detail_json)),
 snapshot_generation TEXT NOT NULL
) STRICT;

CREATE TABLE IF NOT EXISTS crowd_airports_snapshot (
 id TEXT PRIMARY KEY CHECK(length(id)>0 AND id NOT GLOB '*[^0-9]*' AND substr(id,1,1) BETWEEN '1' AND '9'),
 source_id_order TEXT NOT NULL CHECK(length(source_id_order)=128 AND source_id_order NOT GLOB '*[^0-9]*'),
 name TEXT NOT NULL, url TEXT NOT NULL, summary TEXT NOT NULL, share TEXT NOT NULL,
 author TEXT NOT NULL, author_id TEXT NOT NULL, target INTEGER NOT NULL CHECK(target>0), status TEXT NOT NULL,
 created_at TEXT NOT NULL, updated_at TEXT NOT NULL, period TEXT NOT NULL, total_price REAL,
 details TEXT NOT NULL, group_id TEXT, joined INTEGER NOT NULL CHECK(joined>=0),
 snapshot_generation TEXT NOT NULL
) STRICT;

CREATE TABLE IF NOT EXISTS snapshot_metadata (
 domain TEXT PRIMARY KEY CHECK(domain IN ('plans','recommendations','airport_entries','crowd_airports')),
 generation TEXT NOT NULL, row_count INTEGER NOT NULL CHECK(row_count>=0),
 source_updated_at TEXT NOT NULL, loaded_at TEXT NOT NULL
) STRICT;

CREATE INDEX IF NOT EXISTS plans_snapshot_model_idx ON plans_snapshot(brand,model,rom,rom_version);
CREATE INDEX IF NOT EXISTS recommendations_snapshot_order_idx ON recommendations_snapshot(category,applied,agrees DESC,source_id_order DESC);
CREATE INDEX IF NOT EXISTS airport_entries_snapshot_order_idx ON airport_entries_snapshot(approved,agrees DESC,source_id_order DESC);

-- Tables were bootstrapped in the remote D1 before this migration was checked in.
-- IF NOT EXISTS lets the local/CI database and that already-provisioned remote database converge safely.
