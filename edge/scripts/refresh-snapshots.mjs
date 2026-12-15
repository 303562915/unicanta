#!/usr/bin/env node
/**
 * Refresh the thirteen public D1 snapshots from Supabase, then republish the manifest.
 *
 * Why this exists
 * ---------------
 * `edge/migrations/0002` … `0006` project non-chat public content into D1, and the read routes
 * (`edge/src/snapshot-read.js`) publish `X-Snapshot-Age-Seconds` from `snapshot_metadata.loaded_at`.
 * The client drops a snapshot older than its freshness budget and reads Supabase instead, so a
 * projection that was imported once and then left alone degrades into "the static import went stale
 * overnight" — correct but pointless. This script is the missing writer: it re-reads the source,
 * applies the delta to D1, and only then moves `loaded_at` forward.
 *
 * Invariants (deliberate, do not relax)
 * -------------------------------------
 * 1. **Read Supabase, write D1, nothing else.** Every statement is either a `select` against the
 *    public projection surface (or the public content tables plus their vote counts) or a write
 *    against one of the fourteen D1 tables (thirteen domains plus the manifest). No chat table, no
 *    `canta_users`, no `canta_device_keys`, no token, no `voter`, no `voter_name`, no like `actor`,
 *    no device fingerprint column is ever selected — every source query below is an explicit column
 *    list, never `select *`.
 * 2. **`loaded_at` is the commit marker.** Nothing is written to `snapshot_metadata` until all thirteen
 *    domains have been applied *and* every live row count has been re-read and matches the source.
 *    A failure halfway leaves the old `loaded_at` in place, so the published age keeps growing and
 *    the client falls back to the source. A half-applied generation must never be advertised as
 *    fresh: the reader judges freshness from that one timestamp alone.
 * 3. **Params, never interpolation.** Every value travels as a bound parameter. D1 caps a statement
 *    at 100 bound parameters and takes one statement per HTTP request (a multi-statement request
 *    rejects `params` outright), so a batch is "as many rows as fit under 100 params", also capped
 *    at 50 rows and ~100 KB per statement.
 * 4. **Ghost rows are deleted.** A row that disappeared upstream is removed from D1 in the same run;
 *    without that the projection keeps serving content the source no longer has.
 * 5. **A page key never changes.** `source_id_order` is the keyset cursor; the read API pages with
 *    `source_id_order < before`. Rows already in D1 keep whatever key they have, so nothing is
 *    renumbered (renumbering would also race the `UNIQUE(source_id_order)` constraint mid-batch).
 *    Only rows new to the projection are given a key.
 *
 * Usage
 * -----
 *   SUPABASE_ACCESS_TOKEN=… CLOUDFLARE_D1_TOKEN=… node edge/scripts/refresh-snapshots.mjs
 *   … --dry-run    read both sides, print the plan, write nothing
 *   … --verify     read-only: every table's count(*) must equal the manifest's row_count
 *
 * Env (all optional except the two tokens):
 *   SUPABASE_ACCESS_TOKEN        Supabase management PAT (never logged)
 *   CLOUDFLARE_D1_TOKEN          D1 Edit token; falls back to CLOUDFLARE_API_TOKEN
 *   SUPABASE_PROJECT_REF         default axuhfogeovtsbxokqccf
 *   CLOUDFLARE_ACCOUNT_ID        default b26f72da84a182f2702ae1e1b175c467
 *   CLOUDFLARE_D1_DATABASE_ID    default 3fd49186-eaa0-4316-8cc8-a2dbfc2cf71b
 *
 * Exit code 0 only when the whole generation was applied and the manifest republished.
 */

import { createHash } from "node:crypto";
import { spawnSync } from "node:child_process";

const SUPABASE_ACCESS_TOKEN = process.env.SUPABASE_ACCESS_TOKEN ?? "";
const D1_TOKEN = process.env.CLOUDFLARE_D1_TOKEN || process.env.CLOUDFLARE_API_TOKEN || "";
const SUPABASE_PROJECT_REF = process.env.SUPABASE_PROJECT_REF || "axuhfogeovtsbxokqccf";
const CLOUDFLARE_ACCOUNT_ID = process.env.CLOUDFLARE_ACCOUNT_ID || "b26f72da84a182f2702ae1e1b175c467";
const CLOUDFLARE_D1_DATABASE_ID = process.env.CLOUDFLARE_D1_DATABASE_ID || "3fd49186-eaa0-4316-8cc8-a2dbfc2cf71b";

const SUPABASE_QUERY_URL = `https://api.supabase.com/v1/projects/${SUPABASE_PROJECT_REF}/database/query`;
const D1_QUERY_URL = `https://api.cloudflare.com/client/v4/accounts/${CLOUDFLARE_ACCOUNT_ID}/d1/database/${CLOUDFLARE_D1_DATABASE_ID}/query`;

// Verified against the live database, not guessed: `select ?` with 100 params succeeds and 101
// fails with `too many SQL variables`; a multi-statement request carrying `params` is rejected
// outright ("params with multiple statements is not supported"), so one request = one statement.
const MAX_BOUND_PARAMS = 100;
const MAX_ROWS_PER_STATEMENT = 50;
const MAX_STATEMENT_BYTES = 100_000;
const REQUEST_TIMEOUT_MS = 120_000;

const flags = new Set(process.argv.slice(2));
const DRY_RUN = flags.has("--dry-run");
const VERIFY_ONLY = flags.has("--verify");

// Source timestamps are formatted in SQL so both sides compare byte-for-byte and the wire format
// stays the one the snapshots already shipped with (microseconds + `Z`).
function utc(expr) {
  return `to_char(${expr} at time zone 'UTC', 'YYYY-MM-DD"T"HH24:MI:SS.US"Z"')`;
}

// ---------------------------------------------------------------------------------------------
// Value shaping
// ---------------------------------------------------------------------------------------------

function int(value) {
  const n = Number(value);
  if (!Number.isFinite(n)) throw new Error(`expected a number, got ${JSON.stringify(value)}`);
  return Math.trunc(n);
}

function text(value) {
  return value === null || value === undefined ? "" : String(value);
}

function optText(value) {
  return value === null || value === undefined ? null : String(value);
}

function bit(value) {
  return value ? 1 : 0;
}

function num(value) {
  if (value === null || value === undefined) return null;
  const n = Number(value);
  if (!Number.isFinite(n)) throw new Error(`expected a number, got ${JSON.stringify(value)}`);
  return n;
}

/** 128-digit zero-padded page key for a row that has an upstream numeric id. */
function idOrder(value) {
  const id = String(value);
  if (!/^[1-9][0-9]*$/.test(id)) throw new Error(`not a positive integer id: ${JSON.stringify(value)}`);
  return id.padStart(128, "0");
}

/**
 * 128-digit page key for a tally row that has no upstream id.
 *
 * Derived from the row's identity, so it is stable across generations and sorts far away from the
 * small dense keys the first manual import used (`source_id_order` is documented as meaningless
 * across generations; clients filter these tables by package and never list them whole).
 */
function hashOrder(seed) {
  const digest = createHash("sha256").update(seed, "utf8").digest("hex");
  return BigInt(`0x${digest}`).toString().padStart(128, "0");
}

// ---------------------------------------------------------------------------------------------
// Transport
// ---------------------------------------------------------------------------------------------

class HttpError extends Error {
  constructor(label, status, body) {
    super(`${label} failed with HTTP ${status}: ${body.slice(0, 600)}`);
    this.name = "HttpError";
  }
}

function isTransportFailure(error) {
  if (!(error instanceof TypeError)) return false;
  const code = error.cause?.code ?? "";
  return ["", "ECONNRESET", "ECONNREFUSED", "ETIMEDOUT", "ENOTFOUND", "EAI_AGAIN", "EPIPE", "UND_ERR_SOCKET"].includes(code);
}

/**
 * `fetch`, with a `curl` retry when the connection dies before any response arrives.
 *
 * Some machines sit behind a middlebox that resets Node's client for particular hosts while `curl`
 * against the same URL succeeds. That is a local networking quirk, not a code path worth carrying
 * everywhere: the retry only fires on a transport error (never on an HTTP status), says so in the
 * log, and fails just as loudly when `curl` cannot reach the host either.
 */
async function postJson(label, url, headers, body) {
  try {
    const response = await fetch(url, {
      method: "POST",
      headers: { ...headers, "Content-Type": "application/json" },
      body: JSON.stringify(body),
      signal: AbortSignal.timeout(REQUEST_TIMEOUT_MS),
    });
    const raw = await response.text();
    if (!response.ok) throw new HttpError(label, response.status, raw);
    return JSON.parse(raw);
  } catch (error) {
    if (!isTransportFailure(error)) throw error;
    return postJsonViaCurl(label, url, headers, body, error);
  }
}

function postJsonViaCurl(label, url, headers, body, originalError) {
  console.error(`  ${label}: fetch failed (${originalError.cause?.code || originalError.message}); retrying through curl`);
  const args = ["-sS", "--noproxy", "*", "--max-time", String(Math.ceil(REQUEST_TIMEOUT_MS / 1000))];
  for (const [name, value] of Object.entries(headers)) args.push("-H", `${name}: ${value}`);
  args.push("-H", "Content-Type: application/json", "-d", JSON.stringify(body), url);
  const result = spawnSync("curl", args, { encoding: "utf8", maxBuffer: 256 * 1024 * 1024 });
  if (result.error) throw new Error(`${label}: curl fallback unavailable (${result.error.message})`);
  if (result.status !== 0) {
    throw new Error(`${label}: curl fallback failed (exit ${result.status}): ${(result.stderr || "").slice(0, 400)}`);
  }
  return JSON.parse(result.stdout);
}

async function supabaseQuery(sql) {
  const payload = await postJson(
    "supabase",
    SUPABASE_QUERY_URL,
    { Authorization: `Bearer ${SUPABASE_ACCESS_TOKEN}` },
    { query: sql },
  );
  if (!Array.isArray(payload)) {
    throw new Error(`supabase: unexpected response shape ${JSON.stringify(payload).slice(0, 300)}`);
  }
  return payload;
}

async function d1Query(sql, params = []) {
  const payload = await postJson("d1", D1_QUERY_URL, { Authorization: `Bearer ${D1_TOKEN}` }, { sql, params });
  if (!payload?.success) {
    throw new Error(`d1 query failed: ${JSON.stringify(payload?.errors ?? payload).slice(0, 600)}`);
  }
  const first = Array.isArray(payload.result) ? payload.result[0] : payload.result;
  return Array.isArray(first?.results) ? first.results : [];
}

// ---------------------------------------------------------------------------------------------
// Domains
// ---------------------------------------------------------------------------------------------
//
// One entry per projection. `columns` is the D1 column list, written out by hand in the order the
// migrations declare; `map` turns one source row into exactly those columns. The generation is
// excluded from the change comparison (it changes every run, so comparing it would rewrite every
// row every 30 minutes and make the counters meaningless); rows that really change are stamped
// with the new generation as part of their update.

const DOMAINS = [
  {
    domain: "plans",
    table: "plans_snapshot",
    key: ["id"],
    columns: [
      "id", "source_id_order", "title", "note", "brand", "model", "codename", "rom", "rom_version",
      "rom_build", "sdk", "market_name", "packages_json", "owner", "owner_name", "created_at",
      "rebooted_at", "is_test", "votes", "comments", "snapshot_generation",
    ],
    // `plans_all` is the public, security-definer projection the app itself reads: that is where
    // `owner_name` and the vote/comment counts come from, and it keeps `canta_users` (the identity
    // table) out of this script's SQL entirely. It does not carry `codename`, so the one public
    // content column it lacks is joined back from `public.plans` by id. It caps at 500 rows, so a
    // `>= limit` result is a hard error instead of a silently truncated generation.
    sourceLimit: 500,
    sourceSql: `
      select f.id, f.title, f.note, f.brand, f.model, p.codename, f.rom, f.rom_version,
             coalesce(f.rom_build, '') as rom_build, f.sdk,
             coalesce(f.market_name, '') as market_name, f.packages,
             coalesce(f.owner, '') as owner, coalesce(f.owner_name, '') as owner_name,
             f.is_test, f.votes, f.comments,
             ${utc("f.created_at")} as created_at,
             coalesce(${utc("f.rebooted_at")}, '') as rebooted_at
        from public.plans_all(500) f
        join public.plans p on p.id = f.id
       order by f.id`,
    map: (r) => ({
      id: text(r.id),
      source_id_order: idOrder(r.id),
      title: text(r.title),
      note: text(r.note),
      brand: text(r.brand),
      model: text(r.model),
      codename: text(r.codename),
      rom: text(r.rom),
      rom_version: int(r.rom_version),
      rom_build: text(r.rom_build),
      sdk: int(r.sdk),
      market_name: text(r.market_name),
      packages_json: JSON.stringify(Array.isArray(r.packages) ? r.packages : []),
      owner: text(r.owner),
      owner_name: text(r.owner_name),
      created_at: text(r.created_at),
      rebooted_at: text(r.rebooted_at),
      is_test: bit(r.is_test),
      votes: int(r.votes),
      comments: int(r.comments),
    }),
  },
  {
    domain: "recommendations",
    table: "recommendations_snapshot",
    key: ["id"],
    columns: [
      "id", "source_id_order", "name", "url", "category", "summary", "license", "author",
      "author_id", "icon", "applied", "created_at", "updated_at", "agrees", "disagrees",
      "snapshot_generation",
    ],
    // Votes are counted, never listed: `recommend_suggestion_votes.voter` stays in Supabase.
    sourceSql: `
      select s.id, s.name, s.url, s.category, s.summary, s.license, s.author, s.author_id, s.icon,
             s.applied,
             ${utc("s.created_at")} as created_at,
             ${utc("s.updated_at")} as updated_at,
             (select count(*) from public.recommend_suggestion_votes v
               where v.suggestion_id = s.id and v.agree) as agrees,
             (select count(*) from public.recommend_suggestion_votes v
               where v.suggestion_id = s.id and not v.agree) as disagrees
        from public.recommend_suggestions s
       order by s.id`,
    map: (r) => ({
      id: text(r.id),
      source_id_order: idOrder(r.id),
      name: text(r.name),
      url: text(r.url),
      category: text(r.category),
      summary: text(r.summary),
      license: text(r.license),
      author: text(r.author),
      author_id: text(r.author_id),
      icon: text(r.icon),
      applied: bit(r.applied),
      created_at: text(r.created_at),
      updated_at: text(r.updated_at),
      agrees: int(r.agrees),
      disagrees: int(r.disagrees),
    }),
  },
  {
    domain: "airport_entries",
    table: "airport_entries_snapshot",
    key: ["id"],
    columns: [
      "id", "source_id_order", "name", "url", "summary", "kind", "author", "author_id",
      "created_at", "approved", "agrees", "disagrees", "stars", "rating_count", "detail_json",
      "snapshot_generation", "has_subscription",
    ],
    // `has_subscription` is `(btrim(subscribe_url) <> '')` — the same expression the list RPC
    // returns, and the only thing the detail screen's 「获取订阅」 block gates on. The subscription
    // URL itself never enters the projection.
    sourceSql: `
      select e.id, e.name, e.url, e.summary, e.kind, e.author, e.author_id,
             ${utc("e.created_at")} as created_at,
             e.approved,
             (select count(*) from public.airport_votes v
               where v.entry_id = e.id and v.agree) as agrees,
             (select count(*) from public.airport_votes v
               where v.entry_id = e.id and not v.agree) as disagrees,
             coalesce((select round(avg(rr.stars)::numeric, 2)
                         from public.airport_ratings rr where rr.entry_id = e.id), 0)::float8 as stars,
             (select count(*) from public.airport_ratings rr where rr.entry_id = e.id) as rating_count,
             json_build_object(
               'price', e.detail_price, 'traffic', e.detail_traffic, 'speed', e.detail_speed,
               'devices', e.detail_devices, 'protocols', e.detail_protocols, 'note', e.detail_note
             )::text as detail_json,
             (btrim(e.subscribe_url) <> '')::int as has_subscription
        from public.airport_entries e
       order by e.id`,
    map: (r) => ({
      id: text(r.id),
      source_id_order: idOrder(r.id),
      name: text(r.name),
      url: text(r.url),
      summary: text(r.summary),
      kind: text(r.kind),
      author: text(r.author),
      author_id: text(r.author_id),
      created_at: text(r.created_at),
      approved: bit(r.approved),
      agrees: int(r.agrees),
      disagrees: int(r.disagrees),
      stars: num(r.stars) ?? 0,
      rating_count: int(r.rating_count),
      detail_json: text(r.detail_json),
      has_subscription: bit(r.has_subscription),
    }),
  },
  {
    domain: "crowd_airports",
    table: "crowd_airports_snapshot",
    key: ["id"],
    columns: [
      "id", "source_id_order", "name", "url", "summary", "share", "author", "author_id",
      "target", "status", "created_at", "updated_at", "period", "total_price", "details",
      "group_id", "joined", "snapshot_generation",
    ],
    // `joined` is a count of pledges; the pledge owners (one identity per row) stay in Supabase.
    sourceSql: `
      select e.id, e.name, e.url, e.summary, e.share, e.author, e.author_id, e.target, e.status,
             ${utc("e.created_at")} as created_at,
             ${utc("e.updated_at")} as updated_at,
             e.period, e.total_price::float8 as total_price, e.details, e.group_id::text as group_id,
             (select count(*) from public.crowd_airport_pledges pp where pp.crowd_id = e.id) as joined
        from public.crowd_airports e
       order by e.id`,
    map: (r) => ({
      id: text(r.id),
      source_id_order: idOrder(r.id),
      name: text(r.name),
      url: text(r.url),
      summary: text(r.summary),
      share: text(r.share),
      author: text(r.author),
      author_id: text(r.author_id),
      target: int(r.target),
      status: text(r.status),
      created_at: text(r.created_at),
      updated_at: text(r.updated_at),
      period: text(r.period),
      total_price: num(r.total_price),
      details: text(r.details),
      group_id: optText(r.group_id),
      joined: int(r.joined),
    }),
  },
  {
    domain: "package_votes",
    table: "package_votes_snapshot",
    key: ["pkg"],
    columns: [
      "pkg", "source_id_order", "yes_votes", "no_votes", "unknown_votes", "total_votes",
      "snapshot_generation",
    ],
    // Aggregate only: three counts plus their sum, per package. `can_remove` is tri-state upstream
    // (true / false / null = "not sure"), and `unknown` never enters the yes/no ratio, so it keeps a
    // column of its own. No voter, no device, no per-vote timestamp.
    sourceSql: `
      select pkg,
             count(*) filter (where can_remove) as yes_votes,
             count(*) filter (where not can_remove) as no_votes,
             count(*) filter (where can_remove is null) as unknown_votes,
             count(*) as total_votes
        from public.package_votes
       group by pkg
       order by pkg`,
    map: (r) => ({
      pkg: text(r.pkg),
      source_id_order: hashOrder(`package_votes\u0000${text(r.pkg)}`),
      yes_votes: int(r.yes_votes),
      no_votes: int(r.no_votes),
      unknown_votes: int(r.unknown_votes),
      total_votes: int(r.total_votes),
    }),
  },
  {
    domain: "description_fixes",
    table: "description_fixes_snapshot",
    key: ["id"],
    columns: [
      "id", "source_id_order", "pkg", "body", "note", "author", "author_id", "applied",
      "agrees", "disagrees", "created_at", "updated_at", "snapshot_generation",
    ],
    sourceSql: `
      select f.id, f.pkg, f.body, f.note, f.author, f.author_id, f.applied,
             (select count(*) from public.description_fix_votes v
               where v.fix_id = f.id and v.agree) as agrees,
             (select count(*) from public.description_fix_votes v
               where v.fix_id = f.id and not v.agree) as disagrees,
             ${utc("f.created_at")} as created_at,
             ${utc("f.updated_at")} as updated_at
        from public.description_fixes f
       order by f.id`,
    map: (r) => ({
      id: text(r.id),
      source_id_order: hashOrder(`description_fixes\u0000${text(r.id)}`),
      pkg: text(r.pkg),
      body: text(r.body),
      note: text(r.note),
      author: text(r.author),
      author_id: text(r.author_id),
      applied: bit(r.applied),
      agrees: int(r.agrees),
      disagrees: int(r.disagrees),
      created_at: text(r.created_at),
      updated_at: text(r.updated_at),
    }),
  },
  {
    domain: "level_fixes",
    table: "level_fixes_snapshot",
    key: ["id"],
    columns: [
      "id", "source_id_order", "pkg", "removal", "impact", "system_app", "notes_json", "author",
      "author_id", "applied", "applied_at", "superseded_at", "created_at", "updated_at",
      "agrees", "disagrees", "snapshot_generation",
    ],
    // `system_app` stays tri-state: null is "nobody judged it", which is not `false`.
    sourceSql: `
      select f.id, f.pkg, f.removal, coalesce(f.impact, '') as impact, f.system_app,
             f.notes::text as notes_json, f.author, f.author_id, f.applied,
             ${utc("f.applied_at")} as applied_at,
             ${utc("f.superseded_at")} as superseded_at,
             ${utc("f.created_at")} as created_at,
             ${utc("f.updated_at")} as updated_at,
             (select count(*) from public.level_fix_votes v
               where v.fix_id = f.id and v.agree) as agrees,
             (select count(*) from public.level_fix_votes v
               where v.fix_id = f.id and not v.agree) as disagrees
        from public.level_fixes f
       order by f.id`,
    map: (r) => ({
      id: text(r.id),
      source_id_order: hashOrder(`level_fixes\u0000${text(r.id)}`),
      pkg: text(r.pkg),
      removal: text(r.removal),
      impact: text(r.impact),
      system_app: r.system_app === null || r.system_app === undefined ? null : bit(r.system_app),
      notes_json: text(r.notes_json),
      author: text(r.author),
      author_id: text(r.author_id),
      applied: bit(r.applied),
      applied_at: optText(r.applied_at),
      superseded_at: optText(r.superseded_at),
      created_at: text(r.created_at),
      updated_at: text(r.updated_at),
      agrees: int(r.agrees),
      disagrees: int(r.disagrees),
    }),
  },
  {
    domain: "level_fix_ballots",
    table: "level_fix_ballots_snapshot",
    key: ["pkg", "dimension", "choice"],
    columns: ["pkg", "dimension", "choice", "votes", "source_id_order", "snapshot_generation"],
    // Tally only: `(pkg, dimension, choice) → count`. Upstream also carries `voter`, `voter_name`,
    // `note` and per-ballot timestamps; none of those are selected here.
    sourceSql: `
      select pkg, dimension, choice, count(*) as votes
        from public.level_fix_ballots
       group by pkg, dimension, choice
       order by pkg, dimension, choice`,
    map: (r) => ({
      pkg: text(r.pkg),
      dimension: text(r.dimension),
      choice: text(r.choice),
      votes: int(r.votes),
      source_id_order: hashOrder(
        `level_fix_ballots\u0000${text(r.pkg)}\u0000${text(r.dimension)}\u0000${text(r.choice)}`,
      ),
    }),
  },
  {
    domain: "posts",
    table: "posts_snapshot",
    key: ["id"],
    columns: [
      "id", "source_id_order", "title", "body", "author", "author_id", "pinned", "locked",
      "category", "tags_json", "created_at", "updated_at", "comments", "likes",
      "snapshot_generation",
    ],
    // The two counts are the only thing `post_likes` / `post_comments` contribute: neither the like
    // `actor` nor a per-reply device column is selected, and the reply text lives in its own domain.
    sourceSql: `
      select p.id, p.title, p.body, coalesce(p.author, '') as author,
             coalesce(p.author_id, '') as author_id, p.pinned, p.locked,
             coalesce(p.category, '') as category, to_jsonb(p.tags)::text as tags_json,
             ${utc("p.created_at")} as created_at,
             ${utc("p.updated_at")} as updated_at,
             (select count(*) from public.post_comments c where c.post_id = p.id) as comments,
             (select count(*) from public.post_likes l where l.post_id = p.id) as likes
        from public.community_posts p
       order by p.id`,
    map: (r) => ({
      id: text(r.id),
      source_id_order: idOrder(r.id),
      title: text(r.title),
      body: text(r.body),
      author: text(r.author),
      author_id: text(r.author_id),
      pinned: bit(r.pinned),
      locked: bit(r.locked),
      category: text(r.category),
      tags_json: text(r.tags_json),
      created_at: text(r.created_at),
      updated_at: text(r.updated_at),
      comments: int(r.comments),
      likes: int(r.likes),
    }),
  },
  {
    domain: "post_comments",
    table: "post_comments_snapshot",
    key: ["id"],
    columns: [
      "id", "source_id_order", "post_id", "body", "author", "author_id", "reply_to_id",
      "reply_to_author", "created_at", "snapshot_generation",
    ],
    // `reply_to_id` stays nullable: a top-level reply answers the post, not another reply.
    sourceSql: `
      select c.id, c.post_id, c.body, coalesce(c.author, '') as author,
             coalesce(c.author_id, '') as author_id, c.reply_to_id,
             coalesce(c.reply_to_author, '') as reply_to_author,
             ${utc("c.created_at")} as created_at
        from public.post_comments c
       order by c.id`,
    map: (r) => ({
      id: text(r.id),
      source_id_order: idOrder(r.id),
      post_id: text(r.post_id),
      body: text(r.body),
      author: text(r.author),
      author_id: text(r.author_id),
      reply_to_id: optText(r.reply_to_id),
      reply_to_author: text(r.reply_to_author),
      created_at: text(r.created_at),
    }),
  },
  {
    domain: "post_boosts",
    table: "post_boosts_snapshot",
    key: ["id"],
    columns: [
      "id", "source_id_order", "post_id", "body", "author", "author_id", "created_at",
      "snapshot_generation",
    ],
    // One short public line per (post, identity) — `post_boosts_for(post_id)` serves exactly these
    // columns to anyone, and nothing here identifies a device or a token.
    sourceSql: `
      select b.id, b.post_id, b.body, coalesce(b.author, '') as author,
             coalesce(b.author_id, '') as author_id,
             ${utc("b.created_at")} as created_at
        from public.post_boosts b
       order by b.id`,
    map: (r) => ({
      id: text(r.id),
      source_id_order: idOrder(r.id),
      post_id: text(r.post_id),
      body: text(r.body),
      author: text(r.author),
      author_id: text(r.author_id),
      created_at: text(r.created_at),
    }),
  },
  {
    domain: "sponsor_entries",
    table: "sponsor_entries_snapshot",
    key: ["id"],
    columns: [
      "id", "source_id_order", "owner", "name", "amount_yuan", "amount_exact", "token_count",
      "kind", "anonymous", "created_at", "snapshot_generation",
    ],
    // Mirrors `public.sponsor_wall()`'s public row: the amount pair it emits (`floor` + exact), the
    // token count, and the name exactly as the wall draws it — anonymous entries arrive as an empty
    // string here, and a nameless entry falls back to the public display name, then to `#<owner>`.
    // `private.social_name` only reads a display name (the same one `plans.owner_name` publishes); no
    // token, device key or credential column is touched. Hidden rows are excluded: a withdrawn
    // sponsorship must disappear from the projection, not sit there invisible.
    sourceSql: `
      select e.id, coalesce(e.owner, '') as owner,
             case
               when e.anonymous then ''
               when btrim(e.name) <> '' then btrim(e.name)
               when btrim(e.owner) <> '' then
                 coalesce(nullif(private.social_name(e.owner), ''), '#' || btrim(e.owner))
               else ''
             end as name,
             floor(e.amount_yuan)::bigint as amount_yuan,
             e.amount_yuan::float8 as amount_exact,
             e.token_count, e.kind, e.anonymous,
             ${utc("e.created_at")} as created_at
        from public.sponsor_entries e
       where not e.hidden
       order by e.id`,
    map: (r) => ({
      id: text(r.id),
      source_id_order: idOrder(r.id),
      owner: text(r.owner),
      name: text(r.name),
      amount_yuan: int(r.amount_yuan),
      amount_exact: num(r.amount_exact) ?? 0,
      token_count: int(r.token_count),
      kind: text(r.kind),
      anonymous: bit(r.anonymous),
      created_at: text(r.created_at),
    }),
  },
  {
    domain: "package_additions",
    table: "package_additions_snapshot",
    key: ["id"],
    columns: [
      "id", "source_id_order", "pkg", "name", "removal", "notes", "author", "author_id",
      "applied", "published", "applied_at", "published_at", "agrees", "disagrees", "created_at",
      "updated_at", "snapshot_generation",
    ],
    // Tally only: `package_addition_votes.voter` stays in Supabase. `device` is deliberately absent —
    // it is free text a submitter typed, and free text can carry personal detail.
    sourceSql: `
      select a.id, a.pkg, a.name, a.removal, a.notes,
             coalesce(a.author, '') as author, coalesce(a.author_id, '') as author_id,
             a.applied, a.published,
             ${utc("a.applied_at")} as applied_at,
             ${utc("a.published_at")} as published_at,
             (select count(*) from public.package_addition_votes v
               where v.addition_id = a.id and v.agree) as agrees,
             (select count(*) from public.package_addition_votes v
               where v.addition_id = a.id and not v.agree) as disagrees,
             ${utc("a.created_at")} as created_at,
             ${utc("a.updated_at")} as updated_at
        from public.package_additions a
       order by a.id`,
    map: (r) => ({
      id: text(r.id),
      source_id_order: idOrder(r.id),
      pkg: text(r.pkg),
      name: text(r.name),
      removal: text(r.removal),
      notes: text(r.notes),
      author: text(r.author),
      author_id: text(r.author_id),
      applied: bit(r.applied),
      published: bit(r.published),
      applied_at: optText(r.applied_at),
      published_at: optText(r.published_at),
      agrees: int(r.agrees),
      disagrees: int(r.disagrees),
      created_at: text(r.created_at),
      updated_at: text(r.updated_at),
    }),
  },
];

const COMPARE = new Map(DOMAINS.map((d) => [d.domain, d.columns.filter((c) => c !== "snapshot_generation")]));

// ---------------------------------------------------------------------------------------------
// Statements
// ---------------------------------------------------------------------------------------------

function estimateRowBytes(values) {
  let bytes = 0;
  for (const value of Object.values(values)) {
    bytes += value === null ? 4 : Buffer.byteLength(String(value), "utf8") + 2;
  }
  return bytes;
}

function buildUpsert(domain, rows, generation) {
  const columns = domain.columns;
  const updateColumns = columns.filter((c) => !domain.key.includes(c));
  const tuples = rows.map(() => `(${columns.map(() => "?").join(", ")})`).join(", ");
  const params = [];
  for (const row of rows) {
    for (const column of columns) params.push(column === "snapshot_generation" ? generation : row[column]);
  }
  const sql =
    `INSERT INTO ${domain.table} (${columns.join(", ")}) VALUES ${tuples} ` +
    `ON CONFLICT(${domain.key.join(", ")}) DO UPDATE SET ` +
    updateColumns.map((c) => `${c} = excluded.${c}`).join(", ");
  return { sql, params };
}

function buildDelete(domain, rows) {
  const keyColumns = domain.key;
  const predicate =
    keyColumns.length === 1
      ? `${keyColumns[0]} IN (${rows.map(() => "?").join(", ")})`
      : rows.map(() => `(${keyColumns.map((c) => `${c} = ?`).join(" AND ")})`).join(" OR ");
  const params = [];
  for (const row of rows) for (const column of keyColumns) params.push(row[column]);
  return { sql: `DELETE FROM ${domain.table} WHERE ${predicate}`, params };
}

/** Split rows into statements that respect the 100-param ceiling, the 50-row rule and 100 KB. */
function chunkRows(rows, paramsPerRow) {
  const byParams = Math.max(1, Math.min(MAX_ROWS_PER_STATEMENT, Math.floor(MAX_BOUND_PARAMS / paramsPerRow)));
  const batches = [];
  let batch = [];
  let bytes = 0;
  for (const row of rows) {
    const rowBytes = estimateRowBytes(row.values);
    if (batch.length > 0 && (batch.length >= byParams || bytes + rowBytes > MAX_STATEMENT_BYTES)) {
      batches.push(batch);
      batch = [];
      bytes = 0;
    }
    batch.push(row);
    bytes += rowBytes;
  }
  if (batch.length > 0) batches.push(batch);
  return batches;
}

// ---------------------------------------------------------------------------------------------
// Refresh
// ---------------------------------------------------------------------------------------------

function keyOf(domain, row) {
  return domain.key.map((c) => String(row[c])).join("\u0000");
}

function canonical(domain, row) {
  return JSON.stringify(COMPARE.get(domain.domain).map((c) => (row[c] === undefined ? null : row[c])));
}

async function readD1Rows(domain) {
  return d1Query(`SELECT ${domain.columns.join(", ")} FROM ${domain.table}`, []);
}

async function planDomain(domain) {
  const sourceRows = await supabaseQuery(domain.sourceSql);
  if (domain.sourceLimit && sourceRows.length >= domain.sourceLimit) {
    throw new Error(
      `${domain.domain}: source returned ${sourceRows.length} rows, at the projection's ` +
        `${domain.sourceLimit}-row ceiling; the snapshot would silently lose rows. Raise the projection ` +
        `limit before continuing.`,
    );
  }

  const live = await readD1Rows(domain);
  const liveByKey = new Map(live.map((row) => [keyOf(domain, row), row]));

  const inserts = [];
  const updates = [];
  const sourceKeys = new Set();
  let unchanged = 0;
  let sourceUpdatedAt = "";
  for (const sourceRow of sourceRows) {
    const values = domain.map(sourceRow);
    const key = keyOf(domain, values);
    sourceKeys.add(key);
    const existing = liveByKey.get(key);
    // A row already in the projection keeps the page key it has. Renumbering is what would make two
    // rows in one batch fight over `UNIQUE(source_id_order)`, and it would also move a cursor that a
    // client is in the middle of paging through.
    if (existing) values.source_id_order = existing.source_id_order;
    const at = values.updated_at || values.created_at || "";
    if (at > sourceUpdatedAt) sourceUpdatedAt = at;
    if (!existing) {
      inserts.push({ key, values });
    } else if (canonical(domain, existing) !== canonical(domain, values)) {
      updates.push({ key, values });
    } else {
      unchanged += 1;
    }
  }

  const deletions = live
    .filter((row) => !sourceKeys.has(keyOf(domain, row)))
    .map((row) => {
      const keyValues = {};
      for (const column of domain.key) keyValues[column] = row[column];
      return { key: keyOf(domain, row), values: keyValues };
    });

  return {
    domain,
    sourceCount: sourceRows.length,
    d1CountBefore: live.length,
    inserts,
    updates,
    deletions,
    unchanged,
    sourceUpdatedAt,
  };
}

async function applyPlan(plan, generation) {
  const domain = plan.domain;
  let statements = 0;
  for (const batch of chunkRows([...plan.inserts, ...plan.updates], domain.columns.length)) {
    const { sql, params } = buildUpsert(domain, batch.map((row) => row.values), generation);
    await d1Query(sql, params);
    statements += 1;
  }
  for (const batch of chunkRows(plan.deletions, domain.key.length)) {
    const { sql, params } = buildDelete(domain, batch.map((row) => row.values));
    await d1Query(sql, params);
    statements += 1;
  }
  return statements;
}

async function countD1(domain) {
  const rows = await d1Query(`SELECT count(*) AS n FROM ${domain.table}`, []);
  return Number(rows[0]?.n ?? 0);
}

async function publishManifest(summaries) {
  const now = new Date().toISOString();
  for (const summary of summaries) {
    await d1Query(
      `INSERT INTO snapshot_metadata (domain, generation, row_count, source_updated_at, loaded_at)
       VALUES (?, ?, ?, ?, ?)
       ON CONFLICT(domain) DO UPDATE SET
         generation = excluded.generation,
         row_count = excluded.row_count,
         source_updated_at = excluded.source_updated_at,
         loaded_at = excluded.loaded_at`,
      [summary.domain.domain, summary.generation, summary.finalCount, summary.sourceUpdatedAt || now, now],
    );
  }
  return now;
}

async function refresh() {
  if (!SUPABASE_ACCESS_TOKEN) throw new Error("SUPABASE_ACCESS_TOKEN is not set");
  if (!D1_TOKEN) throw new Error("CLOUDFLARE_D1_TOKEN (or CLOUDFLARE_API_TOKEN) is not set");

  const generation = `sync-${new Date().toISOString().replace(/[-:]/g, "").replace(/\.\d{3}Z$/, "Z")}`;
  console.log(`generation ${generation}${DRY_RUN ? " (dry run: nothing will be written)" : ""}`);

  const plans = [];
  for (const domain of DOMAINS) plans.push(await planDomain(domain));

  for (const plan of plans) {
    if (plan.sourceCount === 0 && plan.d1CountBefore > 0) {
      throw new Error(
        `${plan.domain.domain}: source returned 0 rows while D1 holds ${plan.d1CountBefore}. An empty ` +
          `source looks like a broken query far more often than a real wipe; refusing to delete the projection.`,
      );
    }
  }

  const summaries = [];
  for (const plan of plans) {
    const statements = DRY_RUN ? 0 : await applyPlan(plan, generation);
    const finalCount = DRY_RUN
      ? plan.d1CountBefore - plan.deletions.length + plan.inserts.length
      : await countD1(plan.domain);
    summaries.push({
      domain: plan.domain,
      generation,
      sourceCount: plan.sourceCount,
      inserts: plan.inserts.length,
      updates: plan.updates.length,
      unchanged: plan.unchanged,
      deletions: plan.deletions.length,
      finalCount,
      statements,
      sourceUpdatedAt: plan.sourceUpdatedAt,
    });
  }

  // Every domain is applied; prove the projections agree with the source before advertising them.
  // Anything that fails here leaves `loaded_at` untouched, which is exactly the wanted behaviour:
  // the published age keeps growing and the client falls back to the source instead of trusting a
  // generation that does not add up.
  for (const summary of summaries) {
    if (summary.finalCount !== summary.sourceCount) {
      throw new Error(
        `${summary.domain.domain}: D1 holds ${summary.finalCount} rows after the run but the source has ` +
          `${summary.sourceCount}. The projection is inconsistent; the manifest was not republished.`,
      );
    }
  }

  report(summaries);

  if (!DRY_RUN) {
    const loadedAt = await publishManifest(summaries);
    console.log(`manifest: thirteen domains now stamped ${loadedAt}`);
  } else {
    console.log("dry run: manifest left untouched");
  }
}

function report(summaries) {
  const head = ["domain", "source", "insert", "update", "same", "delete", "d1", "stmts"];
  const rows = summaries.map((s) => [
    s.domain.domain,
    String(s.sourceCount),
    String(s.inserts),
    String(s.updates),
    String(s.unchanged),
    String(s.deletions),
    String(s.finalCount),
    String(s.statements),
  ]);
  const widths = head.map((h, i) => Math.max(h.length, ...rows.map((r) => r[i].length)));
  const line = (cells) => cells.map((c, i) => c.padEnd(widths[i])).join("  ");
  console.log("");
  console.log(line(head));
  console.log(line(widths.map((w) => "-".repeat(w))));
  for (const row of rows) console.log(line(row));
  console.log("");
}

// ---------------------------------------------------------------------------------------------
// Verify (read-only)
// ---------------------------------------------------------------------------------------------

async function verify() {
  if (!D1_TOKEN) throw new Error("CLOUDFLARE_D1_TOKEN (or CLOUDFLARE_API_TOKEN) is not set");
  const manifest = new Map(
    (
      await d1Query(`SELECT domain, generation, row_count, source_updated_at, loaded_at FROM snapshot_metadata`, [])
    ).map((row) => [row.domain, row]),
  );
  const problems = [];
  const now = Date.now();
  console.log("domain                 d1 rows  manifest  age(s)  generation");
  for (const domain of DOMAINS) {
    const live = await countD1(domain);
    const meta = manifest.get(domain.domain);
    if (!meta) {
      problems.push(`${domain.domain}: no snapshot_metadata row`);
      console.log(`${domain.domain.padEnd(22)} ${String(live).padStart(7)}  ${"—".padStart(8)}  ${"—".padStart(6)}  (missing)`);
      continue;
    }
    const ageSeconds = Number.isFinite(Date.parse(meta.loaded_at))
      ? Math.max(0, Math.floor((now - Date.parse(meta.loaded_at)) / 1000))
      : NaN;
    if (Number(meta.row_count) !== live) {
      problems.push(`${domain.domain}: manifest row_count ${meta.row_count} != live ${live}`);
    }
    console.log(
      `${domain.domain.padEnd(22)} ${String(live).padStart(7)}  ${String(meta.row_count).padStart(8)}  ` +
        `${String(ageSeconds).padStart(6)}  ${meta.generation}`,
    );
  }
  for (const domain of manifest.keys()) {
    if (!DOMAINS.some((d) => d.domain === domain)) problems.push(`${domain}: manifest row for an unknown domain`);
  }
  if (problems.length > 0) {
    console.error("");
    for (const problem of problems) console.error(`  ${problem}`);
    throw new Error(`snapshot manifest does not match the projections (${problems.length} problem(s))`);
  }
  console.log("");
  console.log("all thirteen domains: live count(*) == snapshot_metadata.row_count");
}

// ---------------------------------------------------------------------------------------------

try {
  if (VERIFY_ONLY) await verify();
  else await refresh();
} catch (error) {
  console.error(`\nFAILED: ${error.message}`);
  process.exitCode = 1;
}
