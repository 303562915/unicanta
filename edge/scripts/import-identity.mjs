/**
 * Legacy identity import: Supabase credentials -> D1 HMAC fingerprints.
 *
 * `edge/migrations/0005_identity_private.sql` created three private tables and `src/identity.js`
 * defines how a credential becomes a fingerprint. Both were empty: no real user existed on the
 * Cloudflare side. This script fills them from the tables Supabase already has, so an old install
 * that upgrades into the Worker-era client is recognised as the same person.
 *
 * Iron rules this file obeys, and why:
 *
 * 1. **A token / device key never leaves this process in the clear.** The only thing written is
 *    `hmacFingerprint(secret, kind, value)` — computed by the *same* function the Worker runs
 *    (imported from `../src/identity.js`, never re-implemented), so the message
 *    `"<kind>\u0000<trimmed value>"`, the per-kind length caps (120 / 128 / 200) and the hex
 *    encoding cannot drift between the two sides.
 * 2. **Nothing prints a row.** Logs carry counts, table names, statement counts and `userId`s only.
 *    A failure prints the error class plus the row index inside the batch — never the value.
 * 3. **Supabase is read-only here.** The four source queries are `select`s; no Supabase row, schema
 *    or function is touched.
 * 4. **Writes are idempotent.** Every statement is an upsert whose `DO UPDATE` is guarded by "the
 *    value actually changed", so a second run writes nothing and `meta.changes` stays 0.
 *
 * Where the data goes:
 *
 * | source (Supabase, read-only)                                   | target (D1)                    |
 * |----------------------------------------------------------------|--------------------------------|
 * | `public.canta_users` (id, name, created_at, last_seen_at)       | `identity_principal`           |
 * | `public.canta_users` (id, token)                                | fingerprint, `kind='token'`    |
 * | `public.canta_users` (id, created_at)                           | `identity_principal_alias`     |
 * | `public.canta_device_keys` (device_key, token)                  | fingerprint, `kind='device_key'` |
 * | `private.canta_bans` (user_id, reason, created_at)              | `identity_ban`                 |
 *
 * The alias row is what keeps one person one id: `identity_principal_alias.real_user_id` is the
 * *original* `canta_users.id`, so `identityBind` answers the id that comments, plans and bans are
 * already keyed by instead of the derived shadow id (`deriveUserId`). Its `at` is the source
 * `created_at` in epoch milliseconds — never `now()` — so a re-run reproduces the same value and the
 * upsert reports `changes=0`.
 *
 * The device-key pass needs a `token -> user_id` map. It is built in memory from the *same* token
 * page pass (no second Supabase round-trip per device key); a device key whose token is not in
 * `canta_users` is counted and skipped, because there is no principal to attach it to.
 *
 * Batching limits are measured, not guessed (see session-tasks/edge-snapshot-refresh.md §4):
 *   * one statement may bind at most 100 `?` parameters (`too many SQL variables` at 101), so the
 *     rows per statement is `min(50, floor(100 / columnCount))`;
 *   * a request carrying `params` may hold exactly one statement (`params with multiple statements
 *     is not supported`) — hence multi-row `VALUES`, never `;`;
 *   * `POST /d1/database/<db>/batch` answers `404 Route not found`, so there is no batch endpoint.
 *
 * Usage
 * -----
 *   node edge/scripts/import-identity.mjs              # real import (writes D1)
 *   node edge/scripts/import-identity.mjs --dry-run    # read + compute + print counts, write nothing
 *   node edge/scripts/import-identity.mjs --verify     # read-only: source counts vs D1 counts
 *   node edge/scripts/import-identity.mjs --sample=3   # import, then the end-to-end sample check
 *   node edge/scripts/import-identity.mjs --verify --sample=3
 *   node edge/scripts/import-identity.mjs --since=2026-12-15T00:00:00Z
 *                                                      # delta only: users new or seen after the mark
 *
 * `--since` narrows every pass to "users whose `created_at` or `last_seen_at` is past the mark"
 * (`canta_users` has no `updated_at`; verified 2026-12-15). A delta run therefore writes far fewer
 * rows but cannot reconcile totals: use `--verify` (full counts) as the acceptance gate, and keep an
 * occasional full run as the repair path.
 *
 * Env:
 *   SUPABASE_ACCESS_TOKEN     Supabase management PAT (required; never logged)
 *   CLOUDFLARE_D1_TOKEN       D1 Edit token, falls back to CLOUDFLARE_API_TOKEN (required)
 *   IDENTITY_HMAC_SECRET      the Worker's secret; when unset it is read from
 *                             `session-tasks/.identity-hmac.local` (gitignored) — override the path
 *                             with IDENTITY_HMAC_FILE
 *   SUPABASE_PROJECT_REF      default axuhfogeovtsbxokqccf
 *   CLOUDFLARE_ACCOUNT_ID     default b26f72da84a182f2702ae1e1b175c467
 *   CLOUDFLARE_D1_DATABASE_ID default 3fd49186-eaa0-4316-8cc8-a2dbfc2cf71b
 *   WORKER_URL                default https://unicanta-edge.303562915.workers.dev
 *   SYNC_SECRET               service gate for /internal/v1/*; when unset it is read from
 *                             `session-tasks/.comment-sync-secrets.local` (key `SYNC_SECRET=`)
 *   IMPORTS_CONCURRENCY       in-flight D1 statements, default 4
 *
 * Node: written for Node 20 (global fetch + globalThis.crypto). `../src/identity.js` is an ES module
 * inside a package without `"type": "module"`, so Node has to detect its syntax: current Node does
 * that by default, Node 20 needs `--experimental-detect-module`. The failure mode is a single clear
 * line at startup, not a wrong fingerprint.
 */

import { spawnSync } from "node:child_process";
import { readFileSync } from "node:fs";
import { dirname, resolve } from "node:path";
import { fileURLToPath, pathToFileURL } from "node:url";

const HERE = dirname(fileURLToPath(import.meta.url));
const REPO_ROOT = resolve(HERE, "../..");

const SUPABASE_ACCESS_TOKEN = process.env.SUPABASE_ACCESS_TOKEN ?? "";
const D1_TOKEN = process.env.CLOUDFLARE_D1_TOKEN || process.env.CLOUDFLARE_API_TOKEN || "";
const SUPABASE_PROJECT_REF = process.env.SUPABASE_PROJECT_REF || "axuhfogeovtsbxokqccf";
const CLOUDFLARE_ACCOUNT_ID = process.env.CLOUDFLARE_ACCOUNT_ID || "b26f72da84a182f2702ae1e1b175c467";
const CLOUDFLARE_D1_DATABASE_ID = process.env.CLOUDFLARE_D1_DATABASE_ID || "3fd49186-eaa0-4316-8cc8-a2dbfc2cf71b";
const WORKER_URL = process.env.WORKER_URL || "https://unicanta-edge.303562915.workers.dev";
const CONCURRENCY = Math.max(1, Number(process.env.IMPORTS_CONCURRENCY || 4) || 4);

const SUPABASE_QUERY_URL = `https://api.supabase.com/v1/projects/${SUPABASE_PROJECT_REF}/database/query`;
const D1_QUERY_URL =
  `https://api.cloudflare.com/client/v4/accounts/${CLOUDFLARE_ACCOUNT_ID}` +
  `/d1/database/${CLOUDFLARE_D1_DATABASE_ID}/query`;

const MAX_BOUND_PARAMS = 100;
const MAX_ROWS_PER_STATEMENT = 50;
const REQUEST_TIMEOUT_MS = 120_000;
const WORKER_TIMEOUT_MS = 10_000;
const SOURCE_PAGE_SIZE = 1000;
const SECRET_MIN_LENGTH = 32;

const flags = new Set(process.argv.slice(2).filter((argument) => argument.startsWith("--")));
const DRY_RUN = flags.has("--dry-run");
const VERIFY_ONLY = flags.has("--verify");
const SAMPLE_INDEX = [...flags].find((flag) => flag.startsWith("--sample="));
const SAMPLE_COUNT = SAMPLE_INDEX ? Number(SAMPLE_INDEX.slice("--sample=".length)) : DRY_RUN || VERIFY_ONLY ? 3 : 0;
/** Raw `--since=` value; validated into a SQL literal in `sinceLiteral()`, never interpolated as-is. */
const SINCE_FLAG = [...flags].find((flag) => flag.startsWith("--since="));
const SINCE_RAW = SINCE_FLAG ? SINCE_FLAG.slice("--since=".length) : "";
const SINCE_PATTERN = /^\d{4}-\d{2}-\d{2}T\d{2}:\d{2}:\d{2}(\.\d{1,6})?(Z|[+-]\d{2}:\d{2})$/;

// Everything printed below goes through these two, and neither ever receives a row value.
function say(line) {
  process.stdout.write(`${line}\n`);
}

function fail(message) {
  process.stderr.write(`FAILED: ${message}\n`);
  process.exitCode = 1;
}

function pad(value, width) {
  return String(value).padStart(width, " ");
}

// ---------------------------------------------------------------------------------------------
// The one HMAC implementation, imported from the Worker
// ---------------------------------------------------------------------------------------------

/**
 * `src/identity.js` is what the Worker runs; importing it (instead of copying the HMAC) is the only
 * way to guarantee byte-identical fingerprints. It carries no Worker-only global at module scope, so
 * a plain Node process can load it — but only if the runtime treats `.js` inside `edge/` (a package
 * without `"type": "module"`) as an ES module. Node does that by syntax detection, which is default
 * on current releases and needs `--experimental-detect-module` on Node 20.
 */
async function loadIdentityModule() {
  try {
    return await import(pathToFileURL(resolve(HERE, "../src/identity.js")).href);
  } catch (error) {
    const code = error?.code ?? error?.name ?? "unknown";
    throw new Error(
      `cannot load ../src/identity.js as an ES module (${code}); ` +
        "on Node 20 run with --experimental-detect-module",
    );
  }
}

// ---------------------------------------------------------------------------------------------
// Transport — always direct, never through a proxy
// ---------------------------------------------------------------------------------------------

class HttpError extends Error {
  constructor(label, status, body) {
    super(`${label} failed with HTTP ${status}: ${String(body).slice(0, 400)}`);
    this.name = "HttpError";
    this.status = status;
  }
}

function isTransportFailure(error) {
  if (!(error instanceof TypeError)) return false;
  const code = error.cause?.code ?? "";
  return ["", "ECONNRESET", "ECONNREFUSED", "ETIMEDOUT", "ENOTFOUND", "EAI_AGAIN", "EPIPE", "UND_ERR_SOCKET"].includes(code);
}

function isRetryable(error) {
  if (isTransportFailure(error)) return true;
  if (error instanceof HttpError) return error.status >= 500 || error.status === 429;
  return /network connection lost|internal error|database is locked|storage operation/i.test(String(error?.message ?? ""));
}

const sleep = (ms) => new Promise((done) => setTimeout(done, ms));

/**
 * POST JSON with a bounded retry, and a `curl` fallback on transport errors.
 *
 * The proxies in this environment help the Cloudflare API and *break* `api.supabase.com` (TLS
 * handshake fails through it), so nothing here opts into a proxy: Node's `fetch` ignores
 * `HTTPS_PROXY` unless `NODE_USE_ENV_PROXY` is set, `curl` gets an explicit `--noproxy *`. If the
 * process was started with env proxy support enabled, this clears it before the first request —
 * otherwise the Supabase call would fail in a way that looks like a bad token.
 */
async function postJson(label, url, headers, body, { timeoutMs = REQUEST_TIMEOUT_MS, attempts = 3 } = {}) {
  let lastError;
  for (let attempt = 1; attempt <= attempts; attempt += 1) {
    try {
      return await postJsonOnce(label, url, headers, body, timeoutMs);
    } catch (error) {
      lastError = error;
      if (!isRetryable(error) || attempt === attempts) break;
      say(`  ${label}: ${error.name} on attempt ${attempt}, retrying`);
      await sleep(400 * attempt);
    }
  }
  throw lastError;
}

async function postJsonOnce(label, url, headers, body, timeoutMs) {
  try {
    const response = await fetch(url, {
      method: "POST",
      headers: { ...headers, "Content-Type": "application/json" },
      body: JSON.stringify(body),
      signal: AbortSignal.timeout(timeoutMs),
    });
    const raw = await response.text();
    if (!response.ok) throw new HttpError(label, response.status, raw);
    return JSON.parse(raw);
  } catch (error) {
    if (!isTransportFailure(error)) throw error;
    return postJsonViaCurl(label, url, headers, body, timeoutMs, error);
  }
}

function postJsonViaCurl(label, url, headers, body, timeoutMs, originalError) {
  say(`  ${label}: fetch failed (${originalError.cause?.code || originalError.message}); retrying through curl --noproxy`);
  const args = ["-sS", "--noproxy", "*", "--max-time", String(Math.ceil(timeoutMs / 1000))];
  for (const [name, value] of Object.entries(headers)) args.push("-H", `${name}: ${value}`);
  args.push("-H", "Content-Type: application/json", "-d", JSON.stringify(body), url);
  const result = spawnSync("curl", args, { encoding: "utf8", maxBuffer: 256 * 1024 * 1024 });
  if (result.error) throw new Error(`${label}: curl fallback unavailable (${result.error.message})`);
  if (result.status !== 0) throw new Error(`${label}: curl fallback failed (exit ${result.status})`);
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
    throw new Error(`d1 query failed: ${JSON.stringify(payload?.errors ?? payload).slice(0, 500)}`);
  }
  const first = Array.isArray(payload.result) ? payload.result[0] : payload.result;
  return Array.isArray(first?.results) ? first.results : [];
}

/** Same call, but also reports how many rows the statement actually changed. */
async function d1Write(sql, params = []) {
  const payload = await postJson("d1", D1_QUERY_URL, { Authorization: `Bearer ${D1_TOKEN}` }, { sql, params });
  if (!payload?.success) {
    throw new Error(`d1 write failed: ${JSON.stringify(payload?.errors ?? payload).slice(0, 500)}`);
  }
  const first = Array.isArray(payload.result) ? payload.result[0] : payload.result;
  return Number(first?.meta?.changes ?? 0);
}

// ---------------------------------------------------------------------------------------------
// Secret
// ---------------------------------------------------------------------------------------------

/**
 * The HMAC key, from the environment or from the gitignored local file.
 *
 * The value is never printed, never put in a message, and only its *path* is ever mentioned. A short
 * key is rejected here rather than at the Worker's `identity_not_configured` boundary, so a typo
 * cannot silently produce fingerprints the deployed Worker will not reproduce.
 */
function loadSecret() {
  const fromEnv = (process.env.IDENTITY_HMAC_SECRET ?? "").trim();
  if (fromEnv) {
    if (fromEnv.length < SECRET_MIN_LENGTH) throw new Error("IDENTITY_HMAC_SECRET is shorter than 32 characters");
    return { secret: fromEnv, source: "env IDENTITY_HMAC_SECRET" };
  }
  const file = process.env.IDENTITY_HMAC_FILE
    ? resolve(process.env.IDENTITY_HMAC_FILE)
    : resolve(REPO_ROOT, "session-tasks/.identity-hmac.local");
  let text;
  try {
    text = readFileSync(file, "utf8").trim();
  } catch (error) {
    throw new Error(`cannot read the HMAC secret file (${error.code ?? error.name}); set IDENTITY_HMAC_SECRET or IDENTITY_HMAC_FILE`);
  }
  if (text.length < SECRET_MIN_LENGTH) throw new Error("the HMAC secret file holds a value shorter than 32 characters");
  if (/\s/.test(text)) throw new Error("the HMAC secret file holds whitespace; it must be a single token");
  return { secret: text, source: "session-tasks/.identity-hmac.local" };
}

function loadSyncSecret() {
  const fromEnv = (process.env.SYNC_SECRET ?? "").trim();
  if (fromEnv) return fromEnv;
  try {
    const text = readFileSync(resolve(REPO_ROOT, "session-tasks/.comment-sync-secrets.local"), "utf8");
    for (const line of text.split(/\r?\n/)) {
      const match = /^\s*SYNC_SECRET\s*=\s*(.+?)\s*$/.exec(line);
      if (match) return match[1];
    }
  } catch {
    // No local file: the sample check simply skips the Worker call.
  }
  return "";
}

// ---------------------------------------------------------------------------------------------
// Source reads
// ---------------------------------------------------------------------------------------------

/**
 * ISO-8601 with exactly three fractional digits and a trailing `Z` (24 characters).
 *
 * The D1 tables CHECK the shape character by character, and Postgres' own text form
 * (`2026-11-24T02:14:59.676434+00:00`) fails it. Formatting happens in SQL so the conversion is in
 * one place and no `Date` ever rounds a timestamp.
 */
function utc(expression) {
  return `to_char(${expression} at time zone 'UTC', 'YYYY-MM-DD"T"HH24:MI:SS.MS"Z"')`;
}

const TIMESTAMP_SHAPE = /^\d{4}-\d{2}-\d{2}T\d{2}:\d{2}:\d{2}\.\d{3}Z$/;

function timestampOf(value, field, index) {
  const text = value === null || value === undefined ? "" : String(value);
  if (!TIMESTAMP_SHAPE.test(text)) throw new Error(`row ${index}: ${field} is not YYYY-MM-DDTHH:MM:SS.sssZ`);
  return text;
}

function userIdOf(value, index) {
  const text = value === null || value === undefined ? "" : String(value);
  if (!/^[0-9]{1,20}$/.test(text)) throw new Error(`row ${index}: user_id is not 1..20 digits`);
  return text;
}

/** `identity_principal.display_name` is `CHECK (length(…) <= 64)` characters. */
function displayNameOf(value) {
  const text = typeof value === "string" ? value.trim() : "";
  return text.length > 64 ? text.slice(0, 64) : text;
}

/** `identity_ban.reason` is `CHECK (length(…) <= 200)` characters. */
function reasonOf(value) {
  const text = typeof value === "string" ? value.trim() : "";
  return text.length > 200 ? text.slice(0, 200) : text;
}

/**
 * Epoch milliseconds for `identity_principal_alias.at`, or 0 when the source has no usable value.
 *
 * 0 means "no alias row" rather than an error: one odd row must not abort a 10-minute import, and the
 * derived shadow id is still a working identity without it.
 */
function optionalMillisOf(value) {
  const number = Number(value);
  return Number.isSafeInteger(number) && number > 0 ? number : 0;
}

/** A validated `--since` as a Postgres literal, or "" when the flag was not given. */
function sinceLiteral() {
  if (!SINCE_RAW) return "";
  if (!SINCE_PATTERN.test(SINCE_RAW)) {
    throw new Error("--since must be an ISO-8601 timestamp with a zone, e.g. 2026-12-15T00:00:00Z");
  }
  return `timestamptz '${SINCE_RAW}'`;
}

/**
 * "Changed since the mark" for `public.canta_users`.
 *
 * Measured against `information_schema` on 2026-12-15: the only timestamp columns are `created_at`
 * and `last_seen_at` — there is no `updated_at`. `identity_bind` / `user_login` push `last_seen_at`
 * on every login, so "new OR seen after the mark" is the delta that matters. A user who merely
 * changed their display name is not covered; the occasional full run repairs that.
 */
function changedSince(since) {
  return `(coalesce(created_at, to_timestamp(0)) > ${since}` +
    ` or coalesce(last_seen_at, to_timestamp(0)) > ${since})`;
}

/** Every source row page: `limit/offset` over a stable key, stopping on a short page. */
async function readPages(label, pageSize, buildSql) {
  const all = [];
  for (let offset = 0; ; offset += pageSize) {
    const page = await supabaseQuery(buildSql(pageSize, offset));
    all.push(...page);
    if (page.length < pageSize) break;
  }
  say(`  ${label}: ${all.length} rows read`);
  return all;
}

/** Same credential string under two different user ids: counted, never resolved silently. */
let tokenConflict = 0;

/** The four `select`s this script is allowed to run against Supabase. */
async function readSource(since = "") {
  say("reading Supabase (read-only)");
  const usersWhere = since ? `where ${changedSince(since)}` : "";
  // A changed user's tokens are the only device rows in scope: a device key appears when that person
  // binds, and binding also moves `canta_users.last_seen_at`, so the token filter is the same delta.
  const deviceWhere = since
    ? `where btrim(token) in (select btrim(token) from public.canta_users where ${changedSince(since)})`
    : "";
  const banWhere = since
    ? `where user_id is not null and user_id in (select id from public.canta_users where ${changedSince(since)})`
    : "where user_id is not null";

  const counts = (
    await supabaseQuery(`
      select
        (select count(*) from public.canta_users) as users,
        (select count(*) from public.canta_users where btrim(token) <> '' and length(btrim(token)) >= 8) as users_with_token,
        (select count(*) from public.canta_device_keys) as device_keys,
        (select count(*) from private.canta_bans) as bans,
        (select count(*) from private.canta_bans where user_id is null) as bans_without_user,
        (select count(distinct user_id) from private.canta_bans where user_id is not null) as bans_distinct_user
    `)
  )[0] ?? {};

  const changedUsers = since
    ? Number(
        (
          await supabaseQuery(`select count(*) as n from public.canta_users where ${changedSince(since)}`)
        )[0]?.n ?? 0,
      )
    : null;

  // Principal fields only. `token` is deliberately not part of this select: the display half of the
  // identity never sees a credential, so a bug here cannot leak one into `display_name`.
  // `created_at_ms` exists only to stamp the alias row; it is derived from the source, not from now().
  const principalRows = await readPages("canta_users (principal)", SOURCE_PAGE_SIZE, (limit, offset) => `
    select id::text as id,
           coalesce(name, '') as name,
           coalesce(model, '') as model,
           coalesce(codename, '') as codename,
           ${utc("created_at")} as created_at,
           ${utc("last_seen_at")} as last_seen_at,
           coalesce((extract(epoch from created_at) * 1000)::bigint, 0) as created_at_ms
      from public.canta_users
     ${usersWhere}
     order by id
     limit ${limit} offset ${offset}
  `);

  const principals = principalRows.map((row, index) => ({
    user_id: userIdOf(row.id, index),
    display_name: displayNameOf(row.name),
    created_at: timestampOf(row.created_at, "created_at", index),
    last_seen_at: timestampOf(row.last_seen_at, "last_seen_at", index),
    created_at_ms: optionalMillisOf(row.created_at_ms),
  }));

  // 机型档案（identity_profile）：Supabase 的 model / codename 以前没在 import 里搬，
  // 结果 D1 的「有型号」只剩 CF 时代新写的几百行，日报一换数据源就会掉一大截。
  // 只对非空字段做补填（见 PROFILE_CONFLICT），不会用旧的 Supabase 值盖掉 CF 侧更新的值。
  const profiles = [];
  principalRows.forEach((row, index) => {
    const model = String(row.model ?? "").trim().slice(0, 80);
    const codename = String(row.codename ?? "").trim().slice(0, 80);
    if (model === "" && codename === "") return;
    profiles.push({
      user_id: userIdOf(row.id, index),
      model,
      codename,
      // identity_profile 的 updated_at 是 27 位微秒形式（0017 的 CHECK）；源里是 24 位毫秒。
      updated_at: timestampOf(row.last_seen_at, "last_seen_at", index).replace(/\.(\d{3})Z$/, ".$1000Z"),
    });
  });

  // Credential pass: tokens stay in this array and in `tokenOwner`; nothing else holds them.
  const credentialRows = await readPages("canta_users (token)", SOURCE_PAGE_SIZE, (limit, offset) => `
    select id::text as id, token
      from public.canta_users
     ${usersWhere}
     order by id
     limit ${limit} offset ${offset}
  `);

  const tokenOwner = new Map();
  const tokenByUser = new Map();
  const tokenValues = [];
  let shortTokens = 0;
  credentialRows.forEach((row, index) => {
    const userId = userIdOf(row.id, index);
    const token = String(row.token ?? "").trim();
    if (token.length < 8) shortTokens += 1;
    const key = token.slice(0, 120);
    const existing = tokenOwner.get(key);
    if (existing !== undefined && existing !== userId) {
      // Same token under two ids: one fingerprint cannot answer two users. Keep the first, report.
      tokenConflict += 1;
      return;
    }
    tokenOwner.set(key, userId);
    tokenByUser.set(userId, key);
    tokenValues.push({ key, userId });
  });

  const deviceKeyRows = await readPages("canta_device_keys", SOURCE_PAGE_SIZE, (limit, offset) => `
    select btrim(device_key) as device_key,
           btrim(token) as token,
           ${utc("created_at")} as created_at,
           ${utc("last_seen_at")} as last_seen_at
      from public.canta_device_keys
     ${deviceWhere}
     order by device_key
     limit ${limit} offset ${offset}
  `);

  const deviceKeys = [];
  let deviceKeysWithoutUser = 0;
  deviceKeyRows.forEach((row, index) => {
    const deviceKey = String(row.device_key ?? "").trim().slice(0, 128);
    const token = String(row.token ?? "").trim().slice(0, 120);
    const owner = tokenOwner.get(token);
    if (!deviceKey || owner === undefined) {
      deviceKeysWithoutUser += 1;
      return;
    }
    deviceKeys.push({
      device_key: deviceKey,
      user_id: owner,
      created_at: timestampOf(row.created_at, "created_at", index),
      last_seen_at: timestampOf(row.last_seen_at, "last_seen_at", index),
    });
  });

  // `identity_ban.user_id` is the primary key, while `private.canta_bans` can hold several rows for
  // one person (re-banned after a token rotation) and rows that only carry a token/device_key.
  const banRows = await supabaseQuery(`
    select distinct on (user_id)
           user_id::text as user_id,
           reason,
           ${utc("created_at")} as created_at
      from private.canta_bans
     ${banWhere}
     order by user_id, created_at desc, id desc
  `);

  const bans = banRows.map((row, index) => ({
    user_id: userIdOf(row.user_id, index),
    reason: reasonOf(row.reason),
    created_at: timestampOf(row.created_at, "created_at", index),
  }));

  say(
    `  canta_users=${counts.users} device_keys=${counts.device_keys} bans=${counts.bans}` +
      ` (bans without user_id=${counts.bans_without_user}, distinct ban user_id=${counts.bans_distinct_user})`,
  );
  if (changedUsers !== null) say(`  --since: ${changedUsers} canta_users rows are in the delta`);
  say(
    `  planned: principals=${principals.length} profiles=${profiles.length}` +
      ` token fingerprints=${tokenValues.length}` +
      ` device_key fingerprints=${deviceKeys.length} bans=${bans.length}` +
      ` | skipped: short tokens=${shortTokens}, token collisions=${tokenConflict},` +
      ` device keys without a known token=${deviceKeysWithoutUser}`,
  );

  return { counts, changedUsers, principals, profiles, tokenValues, deviceKeys, bans };
}

// ---------------------------------------------------------------------------------------------
// D1 writes
// ---------------------------------------------------------------------------------------------

const PRINCIPAL_CONFLICT = `ON CONFLICT(user_id) DO UPDATE SET
         display_name = excluded.display_name,
         last_seen_at = excluded.last_seen_at
       WHERE identity_principal.display_name <> excluded.display_name
          OR identity_principal.last_seen_at <> excluded.last_seen_at`;

// `created_at` on a fingerprint row is written once and then left alone (first sight wins). The
// update only touches `last_seen_at`, and only when this credential's owner and timestamp still
// match what the source says — a row that some other process bound to a different user stays
// untouched instead of being silently rewritten (that would move an identity, not describe it).
const FINGERPRINT_CONFLICT = `ON CONFLICT(fingerprint) DO UPDATE SET
         last_seen_at = excluded.last_seen_at
       WHERE identity_credential_fingerprint.user_id = excluded.user_id
         AND identity_credential_fingerprint.kind = excluded.kind
         AND identity_credential_fingerprint.last_seen_at <> excluded.last_seen_at`;

const BAN_CONFLICT = `ON CONFLICT(user_id) DO UPDATE SET reason = excluded.reason
       WHERE identity_ban.reason <> excluded.reason`;

// 机型档案：只补空位（CF 侧 user_login 写进来的值优先），有变化才写，重跑 changes=0。
const PROFILE_CONFLICT = `ON CONFLICT(user_id) DO UPDATE SET
         model = CASE WHEN identity_profile.model = '' THEN excluded.model ELSE identity_profile.model END,
         codename = CASE WHEN identity_profile.codename = '' THEN excluded.codename ELSE identity_profile.codename END,
         updated_at = excluded.updated_at
       WHERE (identity_profile.model = '' AND excluded.model <> '')
          OR (identity_profile.codename = '' AND excluded.codename <> '')`;

// The real id is written once and then never moved: a source row that now points a token at a
// different person must not silently re-key the identity (that is what `identity_conflict` is for on
// the Worker side). Only the provenance stamp is refreshed, and only when it actually differs, so a
// second run reports `changes=0`.
const ALIAS_CONFLICT = `ON CONFLICT(fingerprint) DO UPDATE SET
         source = excluded.source,
         at = excluded.at
       WHERE identity_principal_alias.real_user_id = excluded.real_user_id
         AND (identity_principal_alias.source <> excluded.source
              OR identity_principal_alias.at <> excluded.at)`;

/** Rows per statement: the binding limit decides, 50 is only the ceiling. */
function rowsPerStatement(columnCount) {
  return Math.min(MAX_ROWS_PER_STATEMENT, Math.floor(MAX_BOUND_PARAMS / columnCount));
}

function buildUpsert(table, columns, rowCount, conflict) {
  const tuple = `(${columns.map(() => "?").join(", ")})`;
  const values = Array.from({ length: rowCount }, () => tuple).join(", ");
  return `INSERT INTO ${table} (${columns.join(", ")}) VALUES ${values}\n       ${conflict}`;
}

/** Bounded concurrency: D1 serialises writes anyway, this just keeps the round-trips busy. */
async function mapLimit(items, limit, worker) {
  let next = 0;
  let stopped = false;
  const runners = Array.from({ length: Math.min(limit, items.length) }, async () => {
    while (!stopped) {
      const index = next;
      next += 1;
      if (index >= items.length) return;
      try {
        await worker(items[index], index);
      } catch (error) {
        stopped = true;
        throw error;
      }
    }
  });
  await Promise.all(runners);
}

async function writeTable({ label, table, columns, rows, conflict }) {
  const size = rowsPerStatement(columns.length);
  const batches = [];
  for (let index = 0; index < rows.length; index += size) batches.push(rows.slice(index, index + size));

  let changed = 0;
  let done = 0;
  const startedAt = Date.now();
  await mapLimit(batches, CONCURRENCY, async (batch) => {
    const params = [];
    for (const row of batch) {
      for (const column of columns) params.push(row[column]);
    }
    try {
      // Two statements on purpose: `changed += await f()` would read `changed` before suspending and
      // lose every update that overlaps another in-flight statement (measured: 2616 of 10891 rows
      // counted at concurrency 4). Writes were always correct; only this tally was.
      const delta = await d1Write(buildUpsert(table, columns, batch.length, conflict), params);
      changed += delta;
    } catch (error) {
      // Never let a D1 message carry a bound value out: this returns the class and the batch only.
      throw new Error(`${table}: statement failed for the batch starting at row ${done} (${error.name})`);
    }
    done += batch.length;
    if (done % (size * 25) === 0 || done === rows.length) {
      say(`  ${label}: ${done}/${rows.length} rows, ${batches.length} statements, changes=${changed}`);
    }
  });
  say(`  ${label}: done in ${((Date.now() - startedAt) / 1000).toFixed(1)} s, ${batches.length} statements, changes=${changed}`);
  return changed;
}

// ---------------------------------------------------------------------------------------------
// Counters
// ---------------------------------------------------------------------------------------------

async function d1Counts() {
  const row = (
    await d1Query(`
      select
        (select count(*) from identity_principal) as principals,
        (select count(*) from identity_credential_fingerprint where kind = 'token') as token_fp,
        (select count(*) from identity_credential_fingerprint where kind = 'device_key') as device_fp,
        (select count(*) from identity_credential_fingerprint where kind = 'recovery') as recovery_fp,
        (select count(*) from identity_ban) as bans
    `)
  )[0];
  let aliases = -1;
  try {
    aliases = Number((await d1Query("select count(*) as n from identity_principal_alias"))[0]?.n ?? 0);
  } catch {
    // 0008 not applied yet: -1 reads as "table absent" instead of failing a read-only check.
    aliases = -1;
  }
  return {
    principals: Number(row?.principals ?? 0),
    token_fp: Number(row?.token_fp ?? 0),
    device_fp: Number(row?.device_fp ?? 0),
    recovery_fp: Number(row?.recovery_fp ?? 0),
    bans: Number(row?.bans ?? 0),
    aliases,
  };
}

async function sourceCounts() {
  const row = (
    await supabaseQuery(`
      select
        (select count(*) from public.canta_users) as users,
        (select count(*) from public.canta_users where btrim(token) <> '' and length(btrim(token)) >= 8) as users_with_token,
        (select count(*) from public.canta_device_keys) as device_keys,
        (select count(*) from private.canta_bans) as bans,
        (select count(*) from private.canta_bans where user_id is null) as bans_without_user,
        (select count(distinct user_id) from private.canta_bans where user_id is not null) as bans_distinct_user
    `)
  )[0] ?? {};
  return {
    users: Number(row.users ?? 0),
    users_with_token: Number(row.users_with_token ?? 0),
    device_keys: Number(row.device_keys ?? 0),
    bans: Number(row.bans ?? 0),
    bans_without_user: Number(row.bans_without_user ?? 0),
    bans_distinct_user: Number(row.bans_distinct_user ?? 0),
  };
}

function printComparison(source, d1) {
  const rows = [
    ["identity_principal", source.users, d1.principals, "canta_users rows"],
    ["fingerprint kind='token'", source.users_with_token, d1.token_fp, "canta_users with token"],
    ["identity_principal_alias", source.users_with_token, d1.aliases, "canta_users with token"],
    ["fingerprint kind='device_key'", source.device_keys, d1.device_fp, "canta_device_keys rows"],
    ["identity_ban", source.bans_distinct_user, d1.bans, "canta_bans distinct user_id"],
  ];
  say("");
  say(`${"target".padEnd(28)} ${pad("source", 8)} ${pad("d1", 8)} ${pad("Δ", 4)}  source column`);
  for (const [label, sourceValue, d1Value, note] of rows) {
    if (d1Value < 0) {
      // Only the alias count can be negative: -1 is "migration 0008 not applied in this database".
      say(`${label.padEnd(28)} ${pad(sourceValue, 8)} ${pad("n/a", 8)} ${pad("?", 4)}  ${note}`);
      continue;
    }
    const delta = d1Value - sourceValue;
    say(`${label.padEnd(28)} ${pad(sourceValue, 8)} ${pad(d1Value, 8)} ${pad(delta, 4)}  ${note}`);
  }
  say("");
}

// ---------------------------------------------------------------------------------------------
// Sample: prove a real token resolves to the same user id on both sides
// ---------------------------------------------------------------------------------------------

function prefixOf(userId) {
  return String(userId).slice(0, 4) + "..";
}

/**
 * A `D1Database`-shaped object whose statements go to the live database over the HTTP API.
 *
 * `identityResolve` only needs `prepare(...).bind(...).first()` (and `batch` for bind), so this is
 * enough to run the Worker's *own* handler in this process against the real rows. That matters when
 * the deployed Worker is behind an old build: the code path under test is still exactly the one that
 * will serve the client later, only the transport is local.
 */
function liveD1() {
  return {
    prepare(sql) {
      let params = [];
      const statement = {
        bind(...values) {
          params = values;
          return statement;
        },
        async first() {
          return (await d1Query(sql, params))[0] ?? null;
        },
        async all() {
          return { results: await d1Query(sql, params) };
        },
        async run() {
          return { success: true, meta: { changes: await d1Write(sql, params) } };
        },
      };
      return statement;
    },
    async batch(statements) {
      const results = [];
      for (const statement of statements) results.push(await statement.run());
      return results;
    },
  };
}

/**
 * Deliver one request to the deployed Worker.
 *
 * `workers.dev` is not reachable directly from this network (the TCP connect just times out), so when
 * `WORKER_PROXY` is set the request goes out through that proxy with `curl`. The credential is never
 * put on the command line: it travels in a `curl -K -` config blob on stdin, so it does not appear in
 * this machine's process list either.
 */
async function workerResolve(sampleToken, syncSecret) {
  const proxy = (process.env.WORKER_PROXY ?? "").trim();
  const url = `${WORKER_URL}/internal/v1/identity-resolve`;

  if (!proxy) {
    try {
      const response = await fetch(url, {
        method: "POST",
        headers: { "X-Comment-Sync-Secret": syncSecret, Authorization: `Bearer ${sampleToken}` },
        signal: AbortSignal.timeout(WORKER_TIMEOUT_MS),
      });
      return { status: response.status, payload: await response.json().catch(() => ({})) };
    } catch (error) {
      return { error: error.name };
    }
  }

  const config = [
    `url = "${url}"`,
    `request = "POST"`,
    `header = "X-Comment-Sync-Secret: ${syncSecret}"`,
    `header = "Authorization: Bearer ${sampleToken}"`,
    `proxy = "${proxy}"`,
    `silent`,
    `max-time = ${Math.ceil(WORKER_TIMEOUT_MS / 1000)}`,
    `write-out = "\\n%{http_code}"`,
  ].join("\n");
  const result = spawnSync("curl", ["-K", "-"], { input: config, encoding: "utf8", maxBuffer: 4 * 1024 * 1024 });
  if (result.error) return { error: result.error.message };
  if (result.status !== 0) return { error: `curl exit ${result.status}` };
  const cut = result.stdout.lastIndexOf("\n");
  const status = Number(result.stdout.slice(cut + 1).trim());
  let payload = {};
  try {
    payload = JSON.parse(result.stdout.slice(0, cut));
  } catch {
    payload = {};
  }
  return { status, payload };
}

/**
 * Three independent confirmations for `count` arbitrary real tokens:
 *
 *   d1      — the fingerprint computed here matches a `kind='token'` row with the same `user_id`;
 *   handler — `identityResolve` from `src/identity.js`, fed the real D1 through `liveD1()`, answers
 *             the same `user_id` (this is the exact handler the Worker will run once deployed);
 *   http    — the deployed Worker answers the same `user_id` over the wire, when it is reachable and
 *             the deployed build actually carries `/internal/v1/identity-resolve`.
 *
 * Only hit counts and a 4-character id prefix are ever printed — never a token, never a full id.
 */
async function sampleCheck(secret, identity, count) {
  if (!Number.isFinite(count) || count <= 0) return;
  say("");
  say(`sample check: ${count} random token(s)`);
  const samples = await supabaseQuery(`
    select id::text as id, token from public.canta_users order by random() limit ${Math.trunc(count)}
  `);
  const syncSecret = loadSyncSecret();
  const env = { IDENTITY_HMAC_SECRET: secret, SYNC_SECRET: syncSecret, DB: liveD1() };
  let hits = 0;
  let handlerHits = 0;
  let httpHits = 0;
  let httpReachable = true;

  for (const [index, sample] of samples.entries()) {
    const userId = String(sample.id);
    const token = String(sample.token ?? "");
    const fingerprint = await identity.hmacFingerprint(secret, "token", token);
    const rows = await d1Query(
      `select user_id from identity_credential_fingerprint where fingerprint = ? and kind = 'token'`,
      [fingerprint],
    );
    const hit = rows[0]?.user_id === userId;
    if (hit) hits += 1;

    let handler = "no SYNC_SECRET";
    if (syncSecret) {
      const request = new Request("https://worker.invalid/internal/v1/identity-resolve", {
        method: "POST",
        headers: { "X-Comment-Sync-Secret": syncSecret, Authorization: `Bearer ${token}` },
      });
      const response = await identity.identityResolve(request, env);
      const payload = await response.json().catch(() => ({}));
      if (response.status === 200 && payload.userId === userId) {
        handlerHits += 1;
        handler = `same ${prefixOf(payload.userId)}`;
      } else {
        handler = `HTTP ${response.status} ${payload.error ?? ""}`.trim();
      }
    }

    let http = "skipped";
    if (syncSecret) {
      const result = await workerResolve(token, syncSecret);
      if (result.error) {
        httpReachable = false;
        http = `unreachable (${result.error})`;
      } else if (result.status === 200 && result.payload?.userId === userId) {
        httpHits += 1;
        http = `same ${prefixOf(result.payload.userId)}`;
      } else if (result.status >= 500) {
        httpReachable = false;
        http = `HTTP ${result.status} ${result.payload?.error ?? ""}`.trim();
      } else {
        http = `HTTP ${result.status} ${result.payload?.error ?? ""}`.trim();
      }
    }

    say(`  #${index + 1} d1=${hit ? "hit" : "miss"} uid=${prefixOf(userId)} handler=${handler} http=${http}`);
  }

  say(`  d1: ${hits}/${samples.length} hit`);
  if (syncSecret) {
    say(`  handler(identityResolve + live D1): ${handlerHits}/${samples.length} returned the same user id`);
    say(
      httpReachable
        ? `  http(deployed worker): ${httpHits}/${samples.length} returned the same user id`
        : "  http(deployed worker): not usable (see the per-sample status above)",
    );
  }
}

// ---------------------------------------------------------------------------------------------
// Main
// ---------------------------------------------------------------------------------------------

async function main() {
  // The proxies here break `api.supabase.com`; nothing in this script may silently use one.
  if (process.env.NODE_USE_ENV_PROXY) {
    delete process.env.NODE_USE_ENV_PROXY;
    say("note: NODE_USE_ENV_PROXY was set and is ignored — this script is direct-connect only");
  }

  if (!SUPABASE_ACCESS_TOKEN) throw new Error("SUPABASE_ACCESS_TOKEN is not set");
  if (!D1_TOKEN) throw new Error("CLOUDFLARE_D1_TOKEN (or CLOUDFLARE_API_TOKEN) is not set");
  const { secret, source: secretSource } = loadSecret();
  const identity = await loadIdentityModule();
  const { hmacFingerprint } = identity;
  const since = sinceLiteral();

  say(`secrets: hmac key from ${secretSource}, D1 token from env`);
  say(
    `mode: ${VERIFY_ONLY ? "verify (read-only)" : DRY_RUN ? "dry-run (read-only)" : "import"}` +
      (since ? `, delta since ${SINCE_RAW}` : ", full scan"),
  );
  if (since && VERIFY_ONLY) say("note: --verify always counts everything; --since does not apply");
  say(`target: ${CLOUDFLARE_D1_DATABASE_ID}; source: ${SUPABASE_PROJECT_REF}`);
  say("");

  const before = await d1Counts();
  say(
    `d1 before: principals=${before.principals} token_fp=${before.token_fp}` +
      ` device_fp=${before.device_fp} bans=${before.bans}` +
      ` aliases=${before.aliases < 0 ? "n/a (0008 not applied)" : before.aliases}`,
  );

  // A delta run cannot reconcile totals, so it never prints the full comparison: a Δ table after an
  // incremental load would look like a failure while being the whole point.
  const compare = async (counts) => {
    if (since) {
      say("note: delta run — totals are not reconciled here; run --verify for the acceptance counts");
      return;
    }
    printComparison(await sourceCounts(), counts);
  };

  if (VERIFY_ONLY) {
    const source = await sourceCounts();
    printComparison(source, before);
    say("read-only: nothing written");
    await sampleCheck(secret, identity, SAMPLE_COUNT);
    return;
  }

  const plan = await readSource(since);
  say("");

  if (DRY_RUN) {
    say("dry-run: computed the rows, wrote nothing");
    say("");
    await compare(before);
    await sampleCheck(secret, identity, SAMPLE_COUNT);
    return;
  }

  // Principals first: a fingerprint row should never point at an id that has no principal. (Nothing
  // enforces it — D1/SQLite foreign keys are per-connection and cannot be relied on here — so the
  // order is the guarantee.)
  say("writing D1");
  await writeTable({
    label: "identity_principal",
    table: "identity_principal",
    columns: ["user_id", "display_name", "created_at", "last_seen_at"],
    rows: plan.principals,
    conflict: PRINCIPAL_CONFLICT,
  });

  await writeTable({
    label: "identity_profile",
    table: "identity_profile",
    columns: ["user_id", "model", "codename", "updated_at"],
    rows: plan.profiles,
    conflict: PROFILE_CONFLICT,
  });

  // A token fingerprint row carries the principal's own timestamps: `created_at` = when this identity
  // first appeared, `last_seen_at` = the last time the source saw it. Every column comes from the
  // same source row, so a re-run compares equal and writes nothing.
  const principalById = new Map(plan.principals.map((row) => [row.user_id, row]));
  const tokenRows = [];
  const aliasRows = [];
  let aliasSkipped = 0;
  for (const entry of plan.tokenValues) {
    const principal = principalById.get(entry.userId);
    const fingerprint = await hmacFingerprint(secret, "token", entry.key);
    tokenRows.push({
      fingerprint,
      user_id: entry.userId,
      kind: "token",
      created_at: principal.created_at,
      last_seen_at: principal.last_seen_at,
    });

    // The real id. Skipped (never guessed) when the source row has no usable id/timestamp: a missing
    // alias only means "fall back to the derived shadow id", which still works.
    const realUserId = Number(entry.userId);
    if (!Number.isSafeInteger(realUserId) || realUserId <= 0 || principal.created_at_ms <= 0) {
      aliasSkipped += 1;
      continue;
    }
    aliasRows.push({
      fingerprint,
      real_user_id: realUserId,
      source: "legacy_import",
      at: principal.created_at_ms,
    });
  }

  await writeTable({
    label: "fingerprint(token)",
    table: "identity_credential_fingerprint",
    columns: ["fingerprint", "user_id", "kind", "created_at", "last_seen_at"],
    rows: tokenRows,
    conflict: FINGERPRINT_CONFLICT,
  });

  // After the fingerprint rows: the alias answers "which real id does this token belong to", so the
  // fingerprint it is keyed by should already exist.
  await writeTable({
    label: "identity_principal_alias",
    table: "identity_principal_alias",
    columns: ["fingerprint", "real_user_id", "source", "at"],
    rows: aliasRows,
    conflict: ALIAS_CONFLICT,
  });
  if (aliasSkipped) say(`  identity_principal_alias: ${aliasSkipped} row(s) skipped (no usable real id/timestamp)`);

  const deviceRows = [];
  for (const entry of plan.deviceKeys) {
    deviceRows.push({
      fingerprint: await hmacFingerprint(secret, "device_key", entry.device_key),
      user_id: entry.user_id,
      kind: "device_key",
      created_at: entry.created_at,
      last_seen_at: entry.last_seen_at,
    });
  }

  await writeTable({
    label: "fingerprint(device_key)",
    table: "identity_credential_fingerprint",
    columns: ["fingerprint", "user_id", "kind", "created_at", "last_seen_at"],
    rows: deviceRows,
    conflict: FINGERPRINT_CONFLICT,
  });

  await writeTable({
    label: "identity_ban",
    table: "identity_ban",
    columns: ["user_id", "reason", "created_at"],
    rows: plan.bans,
    conflict: BAN_CONFLICT,
  });

  say("");
  const after = await d1Counts();
  say(
    `d1 after: principals=${after.principals} token_fp=${after.token_fp}` +
      ` device_fp=${after.device_fp} bans=${after.bans}` +
      ` aliases=${after.aliases < 0 ? "n/a (0008 not applied)" : after.aliases}`,
  );
  await compare(after);

  await sampleCheck(secret, identity, SAMPLE_COUNT);
}

main().catch((error) => {
  // One line, class + message. No row values, no credentials: the messages thrown above are built
  // to carry only a table name, a row index or a column name.
  fail(`${error.name}: ${error.message}`);
});
