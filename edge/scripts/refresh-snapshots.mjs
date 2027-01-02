#!/usr/bin/env node
/**
 * Maintain the public D1 snapshots and their manifest. Existing content is preserved; only the
 * package score domains are recalculated from D1 telemetry. Planning and writes share the Worker's
 * implementation in snapshot-refresh.js, so both entry points enforce the same guards.
 *
 * Usage:
 *   CLOUDFLARE_API_TOKEN=… node edge/scripts/refresh-snapshots.mjs
 *   … --dry-run    plan changes without writing content or metadata
 *   … --verify     read-only count check against snapshot_metadata
 *
 * Env:
 *   CLOUDFLARE_D1_TOKEN          D1 Edit token; falls back to CLOUDFLARE_API_TOKEN
 *   CLOUDFLARE_ACCOUNT_ID        default b26f72da84a182f2702ae1e1b175c467
 *   CLOUDFLARE_D1_DATABASE_ID    default 3fd49186-eaa0-4316-8cc8-a2dbfc2cf71b
 *   SNAPSHOT_REFRESH_FREEZE      1/true skips maintenance without reading or writing D1
 *   SNAPSHOT_REFRESH_ALLOW_EMPTY domains allowed to clear a non-empty aggregate, or star/all
 */

import { spawnSync } from "node:child_process";
import { DOMAINS } from "../src/snapshot-domains.js";
import { refreshSnapshots } from "../src/snapshot-refresh.js";

const D1_TOKEN = process.env.CLOUDFLARE_D1_TOKEN || process.env.CLOUDFLARE_API_TOKEN || "";
const CLOUDFLARE_ACCOUNT_ID = process.env.CLOUDFLARE_ACCOUNT_ID || "b26f72da84a182f2702ae1e1b175c467";
const CLOUDFLARE_D1_DATABASE_ID = process.env.CLOUDFLARE_D1_DATABASE_ID || "3fd49186-eaa0-4316-8cc8-a2dbfc2cf71b";
const D1_QUERY_URL = `https://api.cloudflare.com/client/v4/accounts/${CLOUDFLARE_ACCOUNT_ID}/d1/database/${CLOUDFLARE_D1_DATABASE_ID}/query`;
const REQUEST_TIMEOUT_MS = 120_000;
const flags = new Set(process.argv.slice(2));

class HttpError extends Error {
  constructor(status, body) {
    super(`d1 failed with HTTP ${status}: ${body.slice(0, 600)}`);
    this.name = "HttpError";
  }
}

function isTransportFailure(error) {
  if (!(error instanceof TypeError)) return false;
  const code = error.cause?.code ?? "";
  return ["", "ECONNRESET", "ECONNREFUSED", "ETIMEDOUT", "ENOTFOUND", "EAI_AGAIN", "EPIPE", "UND_ERR_SOCKET"].includes(code);
}

async function postJson(body) {
  const headers = { Authorization: `Bearer ${D1_TOKEN}`, "Content-Type": "application/json" };
  try {
    const response = await fetch(D1_QUERY_URL, {
      method: "POST", headers, body: JSON.stringify(body), signal: AbortSignal.timeout(REQUEST_TIMEOUT_MS),
    });
    const raw = await response.text();
    if (!response.ok) throw new HttpError(response.status, raw);
    return JSON.parse(raw);
  } catch (error) {
    if (!isTransportFailure(error)) throw error;
    console.error(`  d1: fetch failed (${error.cause?.code || error.message}); retrying through curl`);
    const args = ["-sS", "--fail-with-body", "--noproxy", "*", "--max-time", String(Math.ceil(REQUEST_TIMEOUT_MS / 1000))];
    for (const [name, value] of Object.entries(headers)) args.push("-H", `${name}: ${value}`);
    args.push("-d", JSON.stringify(body), D1_QUERY_URL);
    const result = spawnSync("curl", args, { encoding: "utf8", maxBuffer: 256 * 1024 * 1024 });
    if (result.error) throw new Error(`d1: curl fallback unavailable (${result.error.message})`);
    if (result.status !== 0) {
      throw new Error(`d1: curl fallback failed (exit ${result.status}): ${(result.stderr || "").slice(0, 400)}`);
    }
    return JSON.parse(result.stdout);
  }
}

async function d1Query(sql, params = []) {
  const payload = await postJson({ sql, params });
  if (!payload?.success) {
    throw new Error(`d1 query failed: ${JSON.stringify(payload?.errors ?? payload).slice(0, 600)}`);
  }
  const first = Array.isArray(payload.result) ? payload.result[0] : payload.result;
  if (first?.success === false) throw new Error(`d1 statement failed: ${JSON.stringify(first.error ?? first).slice(0, 600)}`);
  if (!Array.isArray(first?.results)) throw new Error("d1: unexpected result shape");
  return first.results;
}

/** Adapt the D1 HTTP API to the binding protocol used by the shared maintenance runner. */
function d1Binding() {
  return {
    prepare(sql) {
      const statement = {
        params: [],
        bind(...params) { statement.params = params; return statement; },
        async all() { return { results: await d1Query(sql, statement.params), success: true }; },
        async run() { return statement.all(); },
        async first() { return (await d1Query(sql, statement.params))[0] ?? null; },
      };
      return statement;
    },
  };
}

function report(summary) {
  console.log(`generation ${summary.generation} source=d1${summary.dryRun ? " (dry run)" : ""}`);
  console.log("domain                  mode       insert update same delete d1");
  for (const entry of summary.domains) {
    console.log(
      `${entry.domain.padEnd(23)} ${String(entry.preserved ? "preserved" : "aggregate").padEnd(10)} ` +
      `${String(entry.inserted ?? "—").padStart(6)} ${String(entry.updated ?? "—").padStart(6)} ` +
      `${String(entry.unchanged ?? "—").padStart(4)} ${String(entry.deleted ?? "—").padStart(6)} ` +
      `${String(entry.finalCount ?? "—").padStart(4)}`,
    );
    if (entry.error) console.error(`  ${entry.domain}: ${entry.error}`);
  }
}

async function refresh() {
  const summary = await refreshSnapshots({
    DB: d1Binding(),
    SNAPSHOT_REFRESH_FREEZE: process.env.SNAPSHOT_REFRESH_FREEZE,
    SNAPSHOT_REFRESH_ALLOW_EMPTY: process.env.SNAPSHOT_REFRESH_ALLOW_EMPTY,
  }, { dryRun: flags.has("--dry-run"), budgetMs: 0 });
  if (summary.skipped) {
    console.log(`maintenance skipped: ${summary.reason}; manifest untouched`);
    return;
  }
  report(summary);
  if (!summary.ok) throw new Error(summary.error || `D1 snapshot maintenance failed (${summary.failed} domain(s))`);
  console.log(summary.dryRun ? "dry run: manifest untouched" : `manifest: ${DOMAINS.length} domains stamped ${summary.loadedAt}`);
}

async function verify() {
  const manifest = new Map(
    (await d1Query("SELECT domain, generation, row_count, source_updated_at, loaded_at FROM snapshot_metadata"))
      .map((row) => [row.domain, row]),
  );
  const problems = [];
  const now = Date.now();
  console.log("domain                 d1 rows  manifest  age(s)  generation");
  for (const domain of DOMAINS) {
    const rows = await d1Query(`SELECT count(*) AS n FROM ${domain.table}`);
    const live = Number(rows[0]?.n ?? 0);
    const meta = manifest.get(domain.domain);
    if (!meta) {
      problems.push(`${domain.domain}: no snapshot_metadata row`);
      console.log(`${domain.domain.padEnd(22)} ${String(live).padStart(7)}  (missing)`);
      continue;
    }
    const ageSeconds = Number.isFinite(Date.parse(meta.loaded_at))
      ? Math.max(0, Math.floor((now - Date.parse(meta.loaded_at)) / 1000)) : NaN;
    if (Number(meta.row_count) !== live) problems.push(`${domain.domain}: manifest row_count ${meta.row_count} != live ${live}`);
    console.log(
      `${domain.domain.padEnd(22)} ${String(live).padStart(7)}  ${String(meta.row_count).padStart(8)}  ` +
      `${String(ageSeconds).padStart(6)}  ${meta.generation}`,
    );
  }
  for (const domain of manifest.keys()) {
    if (!DOMAINS.some((candidate) => candidate.domain === domain)) problems.push(`${domain}: unknown manifest domain`);
  }
  if (problems.length > 0) throw new Error(problems.join("; "));
  console.log(`all ${DOMAINS.length} domains: live count(*) == snapshot_metadata.row_count`);
}

try {
  if (!D1_TOKEN) throw new Error("CLOUDFLARE_D1_TOKEN (or CLOUDFLARE_API_TOKEN) is not set");
  if (flags.has("--verify")) await verify();
  else await refresh();
} catch (error) {
  console.error(`\nFAILED: ${error.message}`);
  process.exitCode = 1;
}
