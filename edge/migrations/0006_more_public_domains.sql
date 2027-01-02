-- Public community snapshots, batch 4: posts, replies, post boosts, the sponsor wall, package additions.
--
-- Everything here is a read-only D1 projection of content that Supabase already serves through a
-- public RPC. Supabase stays the single write source of truth; nothing in this file creates a writer,
-- and 0002–0005 are not touched.
--
-- Source tables (verified against the live database, not guessed):
--   * `public.community_posts`   10 rows → `posts_snapshot`
--   * `public.post_comments`     26 rows → `post_comments_snapshot`
--   * `public.post_boosts`        1 row  → `post_boosts_snapshot`
--   * `public.sponsor_entries`   34 visible rows (0 hidden) → `sponsor_entries_snapshot`
--   * `public.package_additions` 57 rows (+ 59 rows in `public.package_addition_votes`) →
--                                `package_additions_snapshot`
--
-- Privacy — what is deliberately *not* here:
--   * `post_likes.actor` (who liked a post) never enters D1. The like count is folded into
--     `posts_snapshot.likes`, and the per-like row stays in Supabase. Same for the reply rows: only
--     the public author name / public author id are projected, never a token or device column.
--   * `package_addition_votes.voter` never enters D1; only `agrees` / `disagrees` are aggregated, the
--     same way 0003 handles the package-vote and level-fix tallies.
--   * `package_additions.device` is *not* projected: it is free text a submitter typed in ("机型/ROM，
--     一句话"), and free text can carry personal detail. It stays in Supabase.
--   * `sponsor_entries.note` / `source` / `hidden` are not projected. The wall shows the amount, the
--     token count and the (optionally blanked) name; the note is free text attached to a person.
--     `hidden` rows are filtered out in the refresh script, so a withdrawn sponsorship disappears
--     from the projection instead of lingering as "invisible".
--
-- Amounts are public on purpose: `public.sponsor_wall()` already returns `amount_yuan`, `amount_exact`
-- and `token_count` to anyone, and the wall prints them. `amount_yuan` is the floor (integer) and
-- `amount_exact` the decimal, exactly the pair that RPC emits — kept as two columns so the projection
-- cannot silently change what an older client parses.
--
-- Page keys: `source_id_order` is the keyset cursor and pages with `source_id_order DESC`, like every
-- snapshot since 0002. Row order inside one generation is upstream id order; a pinned post is *not*
-- hoisted to the top of the projection (its key would then have to change whenever `pinned` flipped,
-- and a page key may never change mid-paging — see `edge/scripts/refresh-snapshots.mjs` invariant 5).
-- Clients that want pinned-first sort the page they hold by `pinned`, which is projected for exactly
-- that reason.

-- ---------------------------------------------------------------- community posts

CREATE TABLE IF NOT EXISTS posts_snapshot (
 id TEXT PRIMARY KEY CHECK(length(id)>0 AND id NOT GLOB '*[^0-9]*' AND substr(id,1,1) BETWEEN '1' AND '9'),
 source_id_order TEXT NOT NULL UNIQUE CHECK(length(source_id_order)=128 AND source_id_order NOT GLOB '*[^0-9]*'),
 title TEXT NOT NULL CHECK(length(title)<=120),
 body TEXT NOT NULL CHECK(length(body)<=8000),
 author TEXT NOT NULL, author_id TEXT NOT NULL,
 pinned INTEGER NOT NULL CHECK(pinned IN (0,1)),
 locked INTEGER NOT NULL CHECK(locked IN (0,1)),
 category TEXT NOT NULL,
 tags_json TEXT NOT NULL CHECK(json_valid(tags_json)),
 created_at TEXT NOT NULL, updated_at TEXT NOT NULL,
 -- Aggregates, never the rows behind them: `post_comments` count and `post_likes` count.
 comments INTEGER NOT NULL CHECK(comments>=0),
 likes INTEGER NOT NULL CHECK(likes>=0),
 snapshot_generation TEXT NOT NULL
) STRICT;

CREATE INDEX IF NOT EXISTS posts_snapshot_category_idx ON posts_snapshot(category, source_id_order DESC);

-- ---------------------------------------------------------------- post replies

CREATE TABLE IF NOT EXISTS post_comments_snapshot (
 id TEXT PRIMARY KEY CHECK(length(id)>0 AND id NOT GLOB '*[^0-9]*' AND substr(id,1,1) BETWEEN '1' AND '9'),
 source_id_order TEXT NOT NULL UNIQUE CHECK(length(source_id_order)=128 AND source_id_order NOT GLOB '*[^0-9]*'),
 post_id TEXT NOT NULL CHECK(length(post_id)>0 AND post_id NOT GLOB '*[^0-9]*' AND substr(post_id,1,1) BETWEEN '1' AND '9'),
 body TEXT NOT NULL CHECK(length(body)<=4000),
 author TEXT NOT NULL, author_id TEXT NOT NULL,
 -- `reply_to_id` is nullable: a top-level reply answers the post, not another reply. Nullable on
 -- purpose rather than 0, so "answers nobody in particular" stays distinguishable.
 reply_to_id TEXT CHECK(reply_to_id IS NULL OR (
   length(reply_to_id)>0 AND reply_to_id NOT GLOB '*[^0-9]*' AND substr(reply_to_id,1,1) BETWEEN '1' AND '9')),
 reply_to_author TEXT NOT NULL,
 created_at TEXT NOT NULL,
 snapshot_generation TEXT NOT NULL
) STRICT;

CREATE INDEX IF NOT EXISTS post_comments_snapshot_post_idx
  ON post_comments_snapshot(post_id, source_id_order DESC);

-- ---------------------------------------------------------------- post boosts (「顶一下」)

-- `public.post_boosts`: one short line ("顶一下", ≤40 chars, enforced by `post_boost_add`) per
-- (post, identity). Public on the source through `post_boosts_for(post_id)`, and only the public
-- author name / public author id are projected — no token, no device column.
CREATE TABLE IF NOT EXISTS post_boosts_snapshot (
 id TEXT PRIMARY KEY CHECK(length(id)>0 AND id NOT GLOB '*[^0-9]*' AND substr(id,1,1) BETWEEN '1' AND '9'),
 source_id_order TEXT NOT NULL UNIQUE CHECK(length(source_id_order)=128 AND source_id_order NOT GLOB '*[^0-9]*'),
 post_id TEXT NOT NULL CHECK(length(post_id)>0 AND post_id NOT GLOB '*[^0-9]*' AND substr(post_id,1,1) BETWEEN '1' AND '9'),
 body TEXT NOT NULL CHECK(length(body)<=40),
 author TEXT NOT NULL, author_id TEXT NOT NULL,
 created_at TEXT NOT NULL,
 snapshot_generation TEXT NOT NULL
) STRICT;

CREATE INDEX IF NOT EXISTS post_boosts_snapshot_post_idx
  ON post_boosts_snapshot(post_id, source_id_order DESC);

-- ---------------------------------------------------------------- sponsor wall

CREATE TABLE IF NOT EXISTS sponsor_entries_snapshot (
 id TEXT PRIMARY KEY CHECK(length(id)>0 AND id NOT GLOB '*[^0-9]*' AND substr(id,1,1) BETWEEN '1' AND '9'),
 source_id_order TEXT NOT NULL UNIQUE CHECK(length(source_id_order)=128 AND source_id_order NOT GLOB '*[^0-9]*'),
 owner TEXT NOT NULL,
 -- Already shaped the way the wall shows it: an anonymous entry carries an empty name here, so the
 -- projection cannot leak the name that the RPC blanks out.
 name TEXT NOT NULL,
 amount_yuan INTEGER NOT NULL CHECK(amount_yuan>=0),
 amount_exact REAL NOT NULL CHECK(amount_exact>=0),
 token_count INTEGER NOT NULL CHECK(token_count>=0),
 kind TEXT NOT NULL CHECK(kind IN ('money','ai','other')),
 anonymous INTEGER NOT NULL CHECK(anonymous IN (0,1)),
 created_at TEXT NOT NULL,
 snapshot_generation TEXT NOT NULL
) STRICT;

-- ---------------------------------------------------------------- package additions

CREATE TABLE IF NOT EXISTS package_additions_snapshot (
 id TEXT PRIMARY KEY CHECK(length(id)>0 AND id NOT GLOB '*[^0-9]*' AND substr(id,1,1) BETWEEN '1' AND '9'),
 source_id_order TEXT NOT NULL UNIQUE CHECK(length(source_id_order)=128 AND source_id_order NOT GLOB '*[^0-9]*'),
 -- One row per package upstream (`package_additions_pkg_key`), so the projection keeps that shape.
 pkg TEXT NOT NULL UNIQUE CHECK(length(pkg)>0),
 name TEXT NOT NULL,
 removal TEXT NOT NULL CHECK(removal IN ('Recommended','Advanced','Expert','Unsafe','System')),
 notes TEXT NOT NULL,
 author TEXT NOT NULL, author_id TEXT NOT NULL,
 applied INTEGER NOT NULL CHECK(applied IN (0,1)),
 published INTEGER NOT NULL CHECK(published IN (0,1)),
 applied_at TEXT, published_at TEXT,
 -- Vote tally only; `package_addition_votes.voter` stays in Supabase.
 agrees INTEGER NOT NULL CHECK(agrees>=0),
 disagrees INTEGER NOT NULL CHECK(disagrees>=0),
 created_at TEXT NOT NULL, updated_at TEXT NOT NULL,
 snapshot_generation TEXT NOT NULL
) STRICT;

CREATE INDEX IF NOT EXISTS package_additions_snapshot_removal_idx
  ON package_additions_snapshot(removal, applied, agrees DESC);

-- ---------------------------------------------------------------- manifest: admit the new domains

-- 0003 fixed the domain list at eight values. The manifest is what the read routes consult to decide
-- "this projection is complete", so a new domain has to register itself there. SQLite cannot alter a
-- CHECK, hence the same widen-and-copy rebuild 0003 already used: same columns, same STRICT, wider
-- list, rows copied across, then swapped in. The copy runs *before* the DROP, so all eight existing
-- rows survive the swap; re-running is safe (`INSERT OR IGNORE`).
CREATE TABLE IF NOT EXISTS snapshot_metadata_v3 (
 domain TEXT PRIMARY KEY CHECK(domain IN (
   'plans','recommendations','airport_entries','crowd_airports',
   'package_votes','description_fixes','level_fixes','level_fix_ballots',
   'posts','post_comments','post_boosts','sponsor_entries','package_additions'
 )),
 generation TEXT NOT NULL, row_count INTEGER NOT NULL CHECK(row_count>=0),
 source_updated_at TEXT NOT NULL, loaded_at TEXT NOT NULL
) STRICT;

INSERT OR IGNORE INTO snapshot_metadata_v3 (domain, generation, row_count, source_updated_at, loaded_at)
 SELECT domain, generation, row_count, source_updated_at, loaded_at FROM snapshot_metadata;

DROP TABLE IF EXISTS snapshot_metadata;

ALTER TABLE snapshot_metadata_v3 RENAME TO snapshot_metadata;

-- 0006 was applied to the remote database through the D1 HTTP API before it was checked in (the
-- ledger was then backfilled with this file's name so `wrangler d1 migrations apply --remote` does not
-- replay it). CI/local sees a fresh database and runs this file once.
