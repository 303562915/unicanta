-- Public community snapshots, batch 2: the remaining non-chat, non-identity domains.
--
-- Everything here is a read-only D1 projection. Supabase stays the single write source of truth;
-- nothing in this file creates a writer. The three source tables behind these snapshots are
-- `public.package_votes` (5760 rows, 888 packages), `public.description_fixes` (159 rows,
-- votes aggregated from `public.description_fix_votes`), `public.level_fixes` (5 rows, votes
-- aggregated from `public.level_fix_votes`) and the level-fix ballots (332 rows, 284
-- pkg/dimension/choice buckets).
--
-- Privacy: the source rows carry `voter`, `voter_name`, and a per-vote device fingerprint
-- (`brand`/`model`/`codename`/`rom`/`rom_version`/`sdk`). None of those columns exist here. A
-- package vote only lands in D1 as three counts plus their sum; a level-fix ballot only as a count
-- per choice. Nothing in these tables identifies who voted, from which device, or with which token.
--
-- Ordering: the read API pages with `source_id_order` descending, exactly like the 0002 snapshots.
-- These rows have no upstream numeric primary key to sort on (they are aggregates), so
-- `source_id_order` is a dense, generation-local page key: the row the API returns first carries the
-- highest value. It is meaningless across generations and nothing may parse it as an upstream id.
--
-- Only additive DDL plus one widen-and-copy of `snapshot_metadata`: the four 0002 domains keep their
-- rows, and the domain CHECK grows to admit the new ones so the manifest stays the single source of
-- "is this projection complete". `plans`/`recommendations`/`airport_entries`/`crowd_airports` are
-- untouched, and 0002 is not edited.

-- ---------------------------------------------------------------- package votes (aggregate only)

CREATE TABLE IF NOT EXISTS package_votes_snapshot (
 pkg TEXT PRIMARY KEY CHECK(length(pkg)>0),
 source_id_order TEXT NOT NULL UNIQUE CHECK(length(source_id_order)=128 AND source_id_order NOT GLOB '*[^0-9]*'),
 -- can_remove is tri-state upstream: true / false / null ("saw it, not sure"). All three are counted
 -- separately and `unknown` never enters the yes/no ratio, which is why it is a column of its own
 -- instead of being folded into either side.
 yes_votes INTEGER NOT NULL CHECK(yes_votes>=0),
 no_votes INTEGER NOT NULL CHECK(no_votes>=0),
 unknown_votes INTEGER NOT NULL CHECK(unknown_votes>=0),
 total_votes INTEGER NOT NULL CHECK(total_votes=yes_votes+no_votes+unknown_votes),
 snapshot_generation TEXT NOT NULL
) STRICT;

-- ---------------------------------------------------------------- description rewrites

CREATE TABLE IF NOT EXISTS description_fixes_snapshot (
 id TEXT PRIMARY KEY CHECK(length(id)>0 AND id NOT GLOB '*[^0-9]*' AND substr(id,1,1) BETWEEN '1' AND '9'),
 source_id_order TEXT NOT NULL UNIQUE CHECK(length(source_id_order)=128 AND source_id_order NOT GLOB '*[^0-9]*'),
 pkg TEXT NOT NULL CHECK(length(pkg)>0),
 body TEXT NOT NULL, note TEXT NOT NULL, author TEXT NOT NULL, author_id TEXT NOT NULL,
 applied INTEGER NOT NULL CHECK(applied IN (0,1)),
 agrees INTEGER NOT NULL CHECK(agrees>=0), disagrees INTEGER NOT NULL CHECK(disagrees>=0),
 created_at TEXT NOT NULL, updated_at TEXT NOT NULL,
 snapshot_generation TEXT NOT NULL
) STRICT;

-- ---------------------------------------------------------------- level fixes (accepted + pending)

CREATE TABLE IF NOT EXISTS level_fixes_snapshot (
 id TEXT PRIMARY KEY CHECK(length(id)>0 AND id NOT GLOB '*[^0-9]*' AND substr(id,1,1) BETWEEN '1' AND '9'),
 source_id_order TEXT NOT NULL UNIQUE CHECK(length(source_id_order)=128 AND source_id_order NOT GLOB '*[^0-9]*'),
 pkg TEXT NOT NULL CHECK(length(pkg)>0),
 removal TEXT NOT NULL,
 -- `impact` and `system_app` are still empty on every upstream row today; they are kept nullable
 -- instead of defaulted so an unjudged dimension stays distinguishable from a judged one.
 impact TEXT NOT NULL, system_app INTEGER CHECK(system_app IN (0,1)),
 notes_json TEXT NOT NULL CHECK(json_valid(notes_json)),
 author TEXT NOT NULL, author_id TEXT NOT NULL,
 applied INTEGER NOT NULL CHECK(applied IN (0,1)),
 applied_at TEXT, superseded_at TEXT,
 created_at TEXT NOT NULL, updated_at TEXT NOT NULL,
 agrees INTEGER NOT NULL CHECK(agrees>=0), disagrees INTEGER NOT NULL CHECK(disagrees>=0),
 snapshot_generation TEXT NOT NULL
) STRICT;

-- ---------------------------------------------------------------- level fix ballots (tally only)

CREATE TABLE IF NOT EXISTS level_fix_ballots_snapshot (
 pkg TEXT NOT NULL CHECK(length(pkg)>0),
 dimension TEXT NOT NULL, choice TEXT NOT NULL,
 votes INTEGER NOT NULL CHECK(votes>=0),
 source_id_order TEXT NOT NULL UNIQUE CHECK(length(source_id_order)=128 AND source_id_order NOT GLOB '*[^0-9]*'),
 snapshot_generation TEXT NOT NULL,
 PRIMARY KEY (pkg, dimension, choice)
) STRICT;

CREATE INDEX IF NOT EXISTS description_fixes_snapshot_pkg_idx
  ON description_fixes_snapshot(pkg, applied DESC, agrees DESC);
CREATE INDEX IF NOT EXISTS level_fixes_snapshot_pkg_idx ON level_fixes_snapshot(pkg);

-- ---------------------------------------------------------------- manifest: admit the new domains

-- 0002 fixed the domain list at four values. The manifest is what the read routes consult to decide
-- "this projection is complete", so a new domain has to be able to register itself there. SQLite
-- cannot alter a CHECK, hence the rebuild: same columns, same STRICT, wider domain list, rows copied
-- across, then swapped in. Re-running is safe (INSERT OR IGNORE) and every 0002 row survives.
CREATE TABLE IF NOT EXISTS snapshot_metadata_v2 (
 domain TEXT PRIMARY KEY CHECK(domain IN (
   'plans','recommendations','airport_entries','crowd_airports',
   'package_votes','description_fixes','level_fixes','level_fix_ballots'
 )),
 generation TEXT NOT NULL, row_count INTEGER NOT NULL CHECK(row_count>=0),
 source_updated_at TEXT NOT NULL, loaded_at TEXT NOT NULL
) STRICT;

INSERT OR IGNORE INTO snapshot_metadata_v2 (domain, generation, row_count, source_updated_at, loaded_at)
 SELECT domain, generation, row_count, source_updated_at, loaded_at FROM snapshot_metadata;

DROP TABLE IF EXISTS snapshot_metadata;

ALTER TABLE snapshot_metadata_v2 RENAME TO snapshot_metadata;
