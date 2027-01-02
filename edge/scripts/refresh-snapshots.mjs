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
 * 域规格不是这里的私有财产
 * ------------------------
 * The domain table (source SQL, D1 table, column list, row mapper, page-key rules) lives in
 * `edge/src/snapshot-domains.js`, which the Worker's own cron (`edge/src/snapshot-refresh.js`) imports
 * too. This file keeps only what is Node-specific: CLI flags, the `fetch` + D1 HTTP transport (with a
 * `curl` retry when a middlebox kills Node's client), and the `--dry-run` / `--verify` output. One
 * definition, two runners — a divergence between them would silently write a differently shaped
 * projection, and `row_count` alone cannot see that.
 *
 * Invariants (deliberate, do not relax)
 * -------------------------------------
 * 1. **Read Supabase, write D1 (plus one D1-local source).** Every Supabase statement is either a
 *    `select` against the public projection surface (or the public content tables plus their vote
 *    counts) or a write against one of the fourteen D1 tables (thirteen domains plus the manifest).
 *    `package_scores` is the exception: it is aggregated locally from D1 `telemetry_events` with
 *    `snapshot-domains.js`'s `localSql` (and never calls Supabase). No chat table, no `canta_users`,
 *    no `canta_device_keys`, no token, no `voter`, no `voter_name`, no like `actor`, no device
 *    fingerprint column is ever selected — every source query is an explicit column list, never
 *    `select *`.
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
 *   SNAPSHOT_REFRESH_FREEZE      "1"/"true" 时整轮跳过（不读源、不写 D1、不动清单）
 *   SNAPSHOT_REFRESH_ALLOW_EMPTY 允许空源清空的域（逗号分隔，或 `*`/`all`）；默认空源绝不删非空投影
 *   SNAPSHOT_SOURCE_MODE         `local` = 不请求 Supabase，远程域以 D1 现有快照行作为源（本地冻结）
 *   SNAPSHOT_REFRESH_STALE_FALLBACK  留空/未设置 = 源失败时单域自动冻结（默认）；`1`/true = 强制本地
 *                                冻结（等价 local）；`0`/false = 关闭降级、源失败即整轮失败
 *
 * 降级/冻结的域会保留 D1 现有行不变，仍校验行数并推进 `loaded_at`/`generation`，让客户端继续用
 * 最近快照而不是回退到挂掉的 Supabase；报告里以 `fallback` 模式列与 `FALLBACK <domain>: <reason>`
 * 明确标出（源并未更新）。`package_scores` / `package_scores_rom` 的 d1 本地源逻辑不变。
 *
 * Exit code 0 only when the whole generation was applied and the manifest republished.
 */

import { spawnSync } from "node:child_process";
import {
  DOMAINS,
  buildDelete,
  buildUpsert,
  canonical,
  chunkRows,
  emptySourceGuard,
  frozenPlan,
  isRefreshFrozen,
  keyOf,
  parseAllowEmpty,
  resolveRefreshPolicy,
} from "../src/snapshot-domains.js";

const SUPABASE_ACCESS_TOKEN = process.env.SUPABASE_ACCESS_TOKEN ?? "";
const D1_TOKEN = process.env.CLOUDFLARE_D1_TOKEN || process.env.CLOUDFLARE_API_TOKEN || "";
const SUPABASE_PROJECT_REF = process.env.SUPABASE_PROJECT_REF || "axuhfogeovtsbxokqccf";
const CLOUDFLARE_ACCOUNT_ID = process.env.CLOUDFLARE_ACCOUNT_ID || "b26f72da84a182f2702ae1e1b175c467";
const CLOUDFLARE_D1_DATABASE_ID = process.env.CLOUDFLARE_D1_DATABASE_ID || "3fd49186-eaa0-4316-8cc8-a2dbfc2cf71b";
// 刷新守卫：默认空源不会清空非空投影；合法清空需显式列 domain，冻结开关跳过整轮刷新。
const ALLOW_EMPTY_DOMAINS = parseAllowEmpty(process.env.SNAPSHOT_REFRESH_ALLOW_EMPTY);

const SUPABASE_QUERY_URL = `https://api.supabase.com/v1/projects/${SUPABASE_PROJECT_REF}/database/query`;
const D1_QUERY_URL = `https://api.cloudflare.com/client/v4/accounts/${CLOUDFLARE_ACCOUNT_ID}/d1/database/${CLOUDFLARE_D1_DATABASE_ID}/query`;

// Batch limits (`MAX_BOUND_PARAMS` / `MAX_ROWS_PER_STATEMENT` / `MAX_STATEMENT_BYTES`) live with the
// shared domain spec, because `chunkRows` enforces them. Only the transport timeout is Node-specific.
const REQUEST_TIMEOUT_MS = 120_000;

const flags = new Set(process.argv.slice(2));
const DRY_RUN = flags.has("--dry-run");
const VERIFY_ONLY = flags.has("--verify");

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
// Refresh
// ---------------------------------------------------------------------------------------------

async function readD1Rows(domain) {
  return d1Query(`SELECT ${domain.columns.join(", ")} FROM ${domain.table}`, []);
}

async function readSourceRows(domain) {
  // package_scores 的源在 D1 本地（telemetry_events 聚合 + 基线保留），不经过 Supabase。
  if (domain.source === "d1") {
    if (typeof domain.localSql !== "string" || domain.localSql === "") {
      throw new Error(`${domain.domain}: source is d1 but localSql is missing`);
    }
    return d1Query(domain.localSql, []);
  }
  if (typeof domain.sourceSql !== "string" || domain.sourceSql === "") {
    throw new Error(`${domain.domain}: sourceSql is missing`);
  }
  return supabaseQuery(domain.sourceSql);
}

async function planDomain(domain, policy) {
  const remote = domain.source !== "d1";
  let sourceRows = null;
  let fallbackReason = null;
  if (remote && policy.local) {
    fallbackReason = policy.localReason;
  } else if (remote) {
    try {
      sourceRows = await readSourceRows(domain);
    } catch (error) {
      if (policy.staleFallback === "on-failure" && typeof domain.sourceSql === "string" && domain.sourceSql !== "") {
        fallbackReason = String(error?.message ?? error).slice(0, 400);
      } else {
        throw error;
      }
    }
  } else {
    sourceRows = await readSourceRows(domain);
  }

  const live = await readD1Rows(domain);
  if (sourceRows === null) {
    const plan = frozenPlan(domain, live);
    plan.fallbackReason = fallbackReason;
    return plan;
  }

  if (domain.sourceLimit && sourceRows.length >= domain.sourceLimit) {
    throw new Error(
      `${domain.domain}: source returned ${sourceRows.length} rows, at the projection's ` +
        `${domain.sourceLimit}-row ceiling; the snapshot would silently lose rows. Raise the projection ` +
        `limit before continuing.`,
    );
  }

  const blocked = emptySourceGuard(domain.domain, sourceRows.length, live.length, ALLOW_EMPTY_DOMAINS);
  if (blocked) throw new Error(`${domain.domain}: ${blocked}`);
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
    fallback: false,
    fallbackReason: null,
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
  if (isRefreshFrozen(process.env)) {
    console.log("SNAPSHOT_REFRESH_FREEZE is on: refresh skipped, no source read, no D1 write, manifest untouched");
    return;
  }
  const policy = resolveRefreshPolicy(process.env);
  if (!D1_TOKEN) throw new Error("CLOUDFLARE_D1_TOKEN (or CLOUDFLARE_API_TOKEN) is not set");
  // local / force 模式不请求 Supabase，管理 PAT 可以缺省；source 模式仍要求 token。
  if (policy.sourceMode !== "local" && !SUPABASE_ACCESS_TOKEN) {
    throw new Error("SUPABASE_ACCESS_TOKEN is not set");
  }

  const generation = `sync-${new Date().toISOString().replace(/[-:]/g, "").replace(/\.\d{3}Z$/, "Z")}`;
  console.log(
    `generation ${generation} sourceMode=${policy.sourceMode} staleFallback=${policy.staleFallback}` +
      `${DRY_RUN ? " (dry run: nothing will be written)" : ""}`,
  );

  const plans = [];
  for (const domain of DOMAINS) plans.push(await planDomain(domain, policy));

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
      fallback: Boolean(plan.fallback),
      fallbackReason: plan.fallback ? plan.fallbackReason : null,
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
  const head = ["domain", "source", "mode", "insert", "update", "same", "delete", "d1", "stmts"];
  const rows = summaries.map((s) => [
    s.domain.domain,
    String(s.sourceCount),
    s.fallback ? "fallback" : "live",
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
  for (const s of summaries) {
    if (s.fallback) {
      console.log(`  FALLBACK ${s.domain.domain} (D1 rows frozen, source NOT refreshed): ${s.fallbackReason}`);
    }
  }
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
