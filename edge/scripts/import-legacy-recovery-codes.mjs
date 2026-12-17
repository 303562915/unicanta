/**
 * Legacy recovery-code import: Supabase `private.identity_codes` (bcrypt) -> D1
 * `identity_recovery_code_legacy` (0051).
 *
 * Privacy rules:
 *   - The legacy plaintext code is not available to this script and is never synthesized.
 *   - Only the bcrypt verifier (`code_hash`) is copied to D1. The legacy `token` is used in
 *     memory to derive `hmacFingerprint(secret, "token", token)` and look up the existing D1
 *     `identity_credential_fingerprint` row; neither the token nor its fingerprint is printed.
 *   - Logs only carry counts, table names and changed-row totals.
 *   - Supabase is read-only here (`select` only).
 *
 * Idempotent: keyed by `code_hash`; the DO UPDATE touches the row only when a value differs, so a
 * second run reports 0 changes.
 *
 * Usage:
 *   node --use-env-proxy edge/scripts/import-legacy-recovery-codes.mjs --dry-run
 *   node --use-env-proxy edge/scripts/import-legacy-recovery-codes.mjs
 *   node --use-env-proxy edge/scripts/import-legacy-recovery-codes.mjs --verify
 *
 * Env (values are never logged):
 *   SUPABASE_ACCESS_TOKEN      fallback: parse `sbp_...` from SUPABASE.local.md
 *   CLOUDFLARE_D1_TOKEN        fallback: session-tasks/.cf-d1-token.local
 *   IDENTITY_HMAC_SECRET       fallback: session-tasks/.identity-hmac.local
 *   SUPABASE_PROJECT_REF       default axuhfogeovtsbxokqccf
 *   CLOUDFLARE_ACCOUNT_ID      default b26f72da84a182f2702ae1e1b175c467
 *   CLOUDFLARE_D1_DATABASE_ID  default 3fd49186-eaa0-4316-8cc8-a2dbfc2cf71b
 */
import { existsSync, readFileSync } from "node:fs";
import { dirname, resolve } from "node:path";
import { fileURLToPath } from "node:url";
import { hmacFingerprint } from "../src/identity.js";
import {
  LEGACY_BCRYPT_MAX_COST,
  LEGACY_BCRYPT_MIN_COST,
  LEGACY_IMPORT_UPSERT_SQL,
  LEGACY_RECOVERY_MAX_ROWS,
} from "../src/legacy-recovery-import.js";

const HERE = dirname(fileURLToPath(import.meta.url));
const ROOT = resolve(HERE, "../..");
const mode = process.argv.includes("--dry-run")
  ? "dry-run"
  : process.argv.includes("--verify")
    ? "verify"
    : "import";

function readLocal(relativePath) {
  const full = resolve(ROOT, relativePath);
  return existsSync(full) ? readFileSync(full, "utf8") : "";
}

const SUPABASE_ACCESS_TOKEN =
  process.env.SUPABASE_ACCESS_TOKEN ||
  /sbp_[0-9a-f]+/.exec(readLocal("SUPABASE.local.md"))?.[0] ||
  "";
const D1_TOKEN =
  process.env.CLOUDFLARE_D1_TOKEN ||
  process.env.CLOUDFLARE_API_TOKEN ||
  readLocal("session-tasks/.cf-d1-token.local").trim();
const HMAC_SECRET =
  process.env.IDENTITY_HMAC_SECRET ||
  readLocal(process.env.IDENTITY_HMAC_FILE || "session-tasks/.identity-hmac.local").trim();
const SUPABASE_PROJECT_REF = process.env.SUPABASE_PROJECT_REF || "axuhfogeovtsbxokqccf";
const CLOUDFLARE_ACCOUNT_ID = process.env.CLOUDFLARE_ACCOUNT_ID || "b26f72da84a182f2702ae1e1b175c467";
const CLOUDFLARE_D1_DATABASE_ID =
  process.env.CLOUDFLARE_D1_DATABASE_ID || "3fd49186-eaa0-4316-8cc8-a2dbfc2cf71b";
const SUPABASE_QUERY_URL = `https://api.supabase.com/v1/projects/${SUPABASE_PROJECT_REF}/database/query`;
const D1_QUERY_URL =
  `https://api.cloudflare.com/client/v4/accounts/${CLOUDFLARE_ACCOUNT_ID}` +
  `/d1/database/${CLOUDFLARE_D1_DATABASE_ID}/query`;

if (!SUPABASE_ACCESS_TOKEN) throw new Error("missing SUPABASE_ACCESS_TOKEN / SUPABASE.local.md");
if (!D1_TOKEN) throw new Error("missing CLOUDFLARE_D1_TOKEN / session-tasks/.cf-d1-token.local");
if (!HMAC_SECRET) throw new Error("missing IDENTITY_HMAC_SECRET / session-tasks/.identity-hmac.local");

async function postJson(label, url, headers, body) {
  const response = await fetch(url, {
    method: "POST",
    headers: { ...headers, "Content-Type": "application/json" },
    body: JSON.stringify(body),
    signal: AbortSignal.timeout(120_000),
  });
  const raw = await response.text();
  if (!response.ok) {
    // Never echo the request headers, SQL params or values.
    throw new Error(`${label}: HTTP ${response.status}`);
  }
  return JSON.parse(raw);
}

async function supabaseQuery(sql) {
  const payload = await postJson(
    "supabase",
    SUPABASE_QUERY_URL,
    { Authorization: `Bearer ${SUPABASE_ACCESS_TOKEN}` },
    { query: sql },
  );
  if (!Array.isArray(payload)) throw new Error("supabase: unexpected response shape");
  return payload;
}

async function d1Query(sql, params = []) {
  const payload = await postJson("d1", D1_QUERY_URL, { Authorization: `Bearer ${D1_TOKEN}` }, { sql, params });
  if (!payload?.success) {
    throw new Error(`d1 query failed: ${JSON.stringify(payload?.errors ?? {}).slice(0, 300)}`);
  }
  const first = Array.isArray(payload.result) ? payload.result[0] : payload.result;
  return first ?? {};
}

function canonicalStamp(value) {
  if (value === null || value === undefined) return null;
  const parsed = new Date(String(value).replace(" ", "T").replace(/\+00$/, "+00:00"));
  if (Number.isNaN(parsed.getTime())) throw new Error("bad legacy timestamp");
  const iso = parsed.toISOString();
  return `${iso.slice(0, 19)}${iso.slice(19, 23)}000Z`;
}

const BCRYPT_SHAPE = /^\$2[aby]\$\d{2}\$[./A-Za-z0-9]{53}$/;
const USER_ID_SHAPE = /^\d{1,20}$/;

const sourceRows = await supabaseQuery(
  "select code_hash, token, created_at, last_used_at from private.identity_codes order by created_at",
);
if (sourceRows.length > LEGACY_RECOVERY_MAX_ROWS) {
  throw new Error(
    `legacy import refused: source has ${sourceRows.length} rows, cap is ${LEGACY_RECOVERY_MAX_ROWS}`,
  );
}
const distinctTokens = new Set(sourceRows.map((row) => String(row.token ?? "")));
console.log(`source legacy rows: ${sourceRows.length}, distinct tokens: ${distinctTokens.size}`);

// Map tokens -> D1 user ids via the existing token fingerprints. Batches of 80 stay below D1's
// 100-bound-parameter limit for a single statement.
const tokens = [...distinctTokens];
const tokenFingerprints = new Map();
for (const token of tokens) {
  tokenFingerprints.set(token, await hmacFingerprint(HMAC_SECRET, "token", token));
}
const fingerprintToUserId = new Map();
const fingerprints = [...tokenFingerprints.values()];
for (let offset = 0; offset < fingerprints.length; offset += 80) {
  const chunk = fingerprints.slice(offset, offset + 80);
  const placeholders = chunk.map(() => "?").join(",");
  const result = await d1Query(
    `SELECT fingerprint, user_id FROM identity_credential_fingerprint WHERE kind = 'token' AND fingerprint IN (${placeholders})`,
    chunk,
  );
  for (const row of result.results ?? []) fingerprintToUserId.set(String(row.fingerprint), String(row.user_id));
}

const rows = [];
let skipped = 0;
for (const row of sourceRows) {
  const codeHash = String(row.code_hash ?? "");
  const token = String(row.token ?? "");
  const cost = Number(codeHash.slice(4, 6));
  if (
    !BCRYPT_SHAPE.test(codeHash) ||
    !Number.isInteger(cost) ||
    cost < LEGACY_BCRYPT_MIN_COST ||
    cost > LEGACY_BCRYPT_MAX_COST
  ) {
    skipped += 1;
    continue;
  }
  const userId = fingerprintToUserId.get(tokenFingerprints.get(token));
  if (!userId || !USER_ID_SHAPE.test(userId)) {
    skipped += 1;
    continue;
  }
  const createdAt = canonicalStamp(row.created_at);
  if (!createdAt) {
    skipped += 1;
    continue;
  }
  rows.push({ codeHash, userId, createdAt, lastUsedAt: canonicalStamp(row.last_used_at) });
}
console.log(`mappable rows: ${rows.length}, skipped: ${skipped}`);
if (rows.length > LEGACY_RECOVERY_MAX_ROWS) {
  throw new Error(
    `legacy import refused: ${rows.length} mappable rows exceed cap ${LEGACY_RECOVERY_MAX_ROWS}`,
  );
}

// 旧码表只允许一次导入：非空表再跑会把已消费（升级后删除）的旧行重新灌回来，让老口令复活。
// 表已冻结（迁移 0070 触发器是最后一道底线），所以写路径在非空表上直接拒绝；--dry-run / --verify 只读不受限。
if (mode === "import") {
  const before = await d1Query(`SELECT count(*) AS legacy_rows FROM identity_recovery_code_legacy`);
  const existingLegacyRows = Number(before.results?.[0]?.legacy_rows ?? 0);
  if (existingLegacyRows > 0) {
    throw new Error(
      `legacy import is frozen: table already has ${existingLegacyRows} rows; only --dry-run / --verify`,
    );
  }
}

let changes = 0;
if (mode === "import") {
  for (const row of rows) {
    const result = await d1Query(LEGACY_IMPORT_UPSERT_SQL, [row.codeHash, row.userId, row.createdAt, row.lastUsedAt]);
    changes += Number(result.meta?.changes ?? 0);
  }
}

const counts = await d1Query(
  `SELECT
     (SELECT count(*) FROM identity_recovery_code_legacy) AS legacy_rows,
     (SELECT count(DISTINCT user_id) FROM identity_recovery_code_legacy) AS legacy_users,
     (SELECT count(*) FROM identity_recovery_code) AS new_code_rows,
     (SELECT count(*) FROM identity_recovery_attempt) AS attempt_rows`,
);
console.log(
  `mode=${mode} source=${sourceRows.length} mapped=${rows.length} written=${changes} ` +
    `d1=${JSON.stringify(counts.results?.[0] ?? {})}`,
);

if (mode === "verify") {
  const stored = await d1Query(
    `SELECT code_hash, user_id, created_at, last_used_at FROM identity_recovery_code_legacy`,
  );
  const byHash = new Map((stored.results ?? []).map((row) => [String(row.code_hash), row]));
  let matched = 0;
  let mismatched = 0;
  for (const row of rows) {
    const got = byHash.get(row.codeHash);
    const same =
      got &&
      String(got.user_id) === row.userId &&
      String(got.created_at) === row.createdAt &&
      (got.last_used_at === null ? null : String(got.last_used_at)) === row.lastUsedAt;
    if (same) matched += 1;
    else mismatched += 1;
  }
  console.log(`verify matched=${matched} mismatched=${mismatched} d1_rows=${byHash.size}`);
  if (mismatched > 0 || byHash.size !== rows.length) process.exitCode = 1;
}
