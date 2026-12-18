#!/usr/bin/env node
/**
 * One-off: renumber CF-side shadow identities (long derived ids) to short sequential ids.
 *
 * Why a script and not a migration: the rekey must update every table that stores a user id,
 * and D1's migration runner has no transaction across those statements. This script is
 * idempotent (the mapping lives in `identity_rekey_map`), defaults to a dry run, and is only
 * wired to a manual workflow dispatch.
 *
 * Usage:
 *   node edge/scripts/rekey-shadow-identities.mjs            # dry run, writes nothing
 *   node edge/scripts/rekey-shadow-identities.mjs --apply    # write the rekey
 *
 * Env:
 *   CLOUDFLARE_D1_TOKEN or CLOUDFLARE_API_TOKEN (D1 Edit)
 *   CLOUDFLARE_ACCOUNT_ID, CLOUDFLARE_D1_DATABASE_ID (optional; defaults below)
 */

const ACCOUNT_ID = process.env.CLOUDFLARE_ACCOUNT_ID || "b26f72da84a182f2702ae1e1b175c467";
const DATABASE_ID = process.env.CLOUDFLARE_D1_DATABASE_ID || "3fd49186-eaa0-4316-8cc8-a2dbfc2cf71b";
const TOKEN = (process.env.CLOUDFLARE_D1_TOKEN || process.env.CLOUDFLARE_API_TOKEN || "").trim();
const APPLY = process.argv.includes("--apply");
const QUERY_URL = `https://api.cloudflare.com/client/v4/accounts/${ACCOUNT_ID}/d1/database/${DATABASE_ID}/query`;
const IDENTIFIER = /^[A-Za-z_][A-Za-z0-9_]*$/;

// Columns that hold a user id in the D1 schema. `title_read_cache.key` and throttle keys are
// derived/transient and intentionally not rewritten; those caches expire on their own.
const ID_COLUMNS = new Set([
  "user_id", "owner", "author_id", "voter", "actor", "follower", "followee",
  "seller_id", "buyer", "claimed_by", "owner_id", "real_user_id", "principal",
]);

// Display-name fallbacks stored as `#<id>` when the account has no nickname. Only the exact
// `#<old>` value is rewritten; a real nickname that happens to contain digits is left alone.
const DISPLAY_COLUMNS = new Set(["author", "voter_name", "owner_name", "seller", "reply_to_author"]);

const MAP_TABLE_SQL = `
  CREATE TABLE IF NOT EXISTS identity_rekey_map (
    old_id TEXT PRIMARY KEY NOT NULL
      CHECK (length(old_id) BETWEEN 1 AND 20 AND old_id NOT GLOB '*[^0-9]*'),
    new_id TEXT NOT NULL UNIQUE
      CHECK (length(new_id) BETWEEN 1 AND 20 AND new_id NOT GLOB '*[^0-9]*'),
    created_at TEXT NOT NULL DEFAULT ''
  ) STRICT
`;

const SEQ_TABLE_SQL = `
  CREATE TABLE IF NOT EXISTS identity_id_seq (
    singleton INTEGER PRIMARY KEY NOT NULL CHECK (singleton = 1),
    next_value INTEGER NOT NULL CHECK (next_value >= 10000)
  ) STRICT
`;

async function d1(sql, params = []) {
  const body = params.length > 0 ? { sql, params } : { sql };
  const response = await fetch(QUERY_URL, {
    method: "POST",
    headers: { Authorization: `Bearer ${TOKEN}`, "Content-Type": "application/json" },
    body: JSON.stringify(body),
  });
  const payload = await response.json().catch(() => ({}));
  if (!response.ok || payload.success === false) {
    const message = payload?.errors?.map((error) => error.message).join("; ") || `HTTP ${response.status}`;
    throw new Error(message);
  }
  return payload.result ?? [];
}

async function rows(sql, params = []) {
  const result = await d1(sql, params);
  return result?.[0]?.results ?? [];
}

async function run(sql, params = []) {
  const result = await d1(sql, params);
  return Number(result?.[0]?.meta?.changes ?? 0);
}

function quote(name) {
  if (!IDENTIFIER.test(name)) throw new Error(`unsafe identifier: ${name}`);
  return `"${name}"`;
}

async function main() {
  if (!TOKEN) throw new Error("CLOUDFLARE_D1_TOKEN (or CLOUDFLARE_API_TOKEN) is not set");

  const tableRows = await rows("SELECT name FROM sqlite_master WHERE type = 'table' AND name NOT LIKE 'sqlite_%'");
  const tableNames = tableRows.map((row) => String(row.name));
  const tableSet = new Set(tableNames);
  for (const required of ["identity_principal", "identity_credential_fingerprint", "identity_principal_alias"]) {
    if (!tableSet.has(required)) throw new Error(`missing required table: ${required}`);
  }

  let existingMap = [];
  if (tableSet.has("identity_rekey_map")) {
    existingMap = await rows("SELECT old_id, new_id FROM identity_rekey_map ORDER BY old_id");
  }

  // Shadow ids are the long derived ids. Existing short ids (10000+ / imported Supabase ids) are
  // never touched. The threshold is above the observed legacy range and below CF's 48-bit ids.
  const shadowRows = await rows(`
    SELECT user_id, created_at
      FROM identity_principal
     WHERE length(user_id) > 8
     ORDER BY created_at, user_id
  `);
  const map = new Map(existingMap.map((row) => [String(row.old_id), String(row.new_id)]));

  const maxShort = Number((await rows(`
    SELECT coalesce(max(CAST(user_id AS INTEGER)), 9999) AS m
      FROM identity_principal
     WHERE length(user_id) <= 8 AND user_id NOT GLOB '*[^0-9]*'
  `))[0]?.m ?? 9999);
  const maxAlias = Number((await rows(
    "SELECT coalesce(max(real_user_id), 9999) AS m FROM identity_principal_alias",
  ))[0]?.m ?? 9999);
  const maxMapped = map.size > 0
    ? Number((await rows("SELECT coalesce(max(CAST(new_id AS INTEGER)), 9999) AS m FROM identity_rekey_map"))[0]?.m ?? 9999)
    : 9999;
  let seqNext = 10000;
  if (tableSet.has("identity_id_seq")) {
    seqNext = Number((await rows("SELECT next_value FROM identity_id_seq WHERE singleton = 1"))[0]?.next_value ?? 10000);
  }
  let nextId = Math.max(maxShort, maxAlias, maxMapped, seqNext) + 1;

  for (const row of shadowRows) {
    const oldId = String(row.user_id);
    if (!map.has(oldId)) {
      map.set(oldId, String(nextId));
      nextId += 1;
    }
  }

  const mappings = [...map.entries()].map(([oldId, newId]) => ({ oldId, newId }));
  if (mappings.length === 0) {
    console.log("no shadow identities found; nothing to do");
    return;
  }

  console.log(`${APPLY ? "apply" : "dry-run"}: ${mappings.length} shadow identity mapping(s)`);
  for (const { oldId, newId } of mappings) console.log(`  ${oldId} -> ${newId}`);

  const schema = [];
  for (const table of tableNames) {
    if (table.startsWith("sqlite_") || table === "identity_rekey_map") continue;
    const columns = await rows(`PRAGMA table_info(${quote(table)})`);
    for (const column of columns) {
      const name = String(column.name);
      if (ID_COLUMNS.has(name) || DISPLAY_COLUMNS.has(name)) {
        schema.push({ table, column: name, type: String(column.type || "").toUpperCase() });
      }
    }
  }
  console.log(`schema: ${schema.length} identity/display column(s) in ${new Set(schema.map((entry) => entry.table)).size} table(s)`);
  if (!APPLY) return;

  await d1(MAP_TABLE_SQL);
  await d1(SEQ_TABLE_SQL);

  const now = new Date().toISOString();
  for (const { oldId, newId } of mappings) {
    await run(
      "INSERT OR IGNORE INTO identity_rekey_map (old_id, new_id, created_at) VALUES (?, ?, ?)",
      [oldId, newId, now],
    );
  }

  const oldIds = mappings.map((entry) => entry.oldId);
  const newIds = mappings.map((entry) => entry.newId);
  const oldPlaceholders = oldIds.map(() => "?").join(",");

  // Alias rows are keyed by credential fingerprint, not by user id. Re-point the alias to the
  // new id before fingerprints move, or the next bind would read the old imported id back.
  const aliasCases = mappings.map(() => "WHEN ? THEN ?").join(" ");
  const aliasParams = mappings.flatMap(({ oldId, newId }) => [oldId, Number(newId)]);
  const aliasChanges = await run(
    `UPDATE identity_principal_alias
        SET real_user_id = CASE (
              SELECT f.user_id FROM identity_credential_fingerprint f
               WHERE f.fingerprint = identity_principal_alias.fingerprint
            ) ${aliasCases} ELSE real_user_id END
      WHERE fingerprint IN (
            SELECT fingerprint FROM identity_credential_fingerprint
             WHERE user_id IN (${oldPlaceholders})
      )`,
    [...aliasParams, ...oldIds],
  );
  if (aliasChanges > 0) console.log(`identity_principal_alias.real_user_id: ${aliasChanges} row(s)`);

  let failed = false;
  for (const { table, column, type } of schema) {
    if (table === "identity_principal") continue; // updated last, after every child reference
    const changes = DISPLAY_COLUMNS.has(column)
      ? await updateDisplayColumn(table, column, mappings)
      : await updateColumn(table, column, type, mappings);
    if (changes > 0) console.log(`${table}.${column}: ${changes} row(s)`);
  }

  // Principal rows are the anchor; move them after all references point at the new ids.
  const principalChanges = await updateColumn("identity_principal", "user_id", "TEXT", mappings);
  console.log(`identity_principal.user_id: ${principalChanges} row(s)`);

  const nextAfter = Math.max(maxShort, maxAlias, ...newIds.map(Number)) + 1;
  const seqRows = await rows("SELECT next_value FROM identity_id_seq WHERE singleton = 1");
  if (seqRows.length === 0) {
    await run("INSERT INTO identity_id_seq (singleton, next_value) VALUES (1, ?)", [nextAfter]);
  } else if (Number(seqRows[0].next_value) < nextAfter) {
    await run("UPDATE identity_id_seq SET next_value = ? WHERE singleton = 1", [nextAfter]);
  }

  // Small verification pass: every mapped new id exists and no mapped old id remains in the two
  // anchor tables. If anything is off, the exit code tells the operator to stop and inspect.
  for (const { oldId, newId } of mappings) {
    const [oldPrincipal] = await rows("SELECT count(*) AS n FROM identity_principal WHERE user_id = ?", [oldId]);
    const [newPrincipal] = await rows("SELECT count(*) AS n FROM identity_principal WHERE user_id = ?", [newId]);
    const [oldFingerprints] = await rows(
      "SELECT count(*) AS n FROM identity_credential_fingerprint WHERE user_id = ?",
      [oldId],
    );
    if (Number(oldPrincipal?.n ?? 0) !== 0 || Number(newPrincipal?.n ?? 0) !== 1 || Number(oldFingerprints?.n ?? 0) !== 0) {
      console.error(`verification failed for ${oldId} -> ${newId}`);
      failed = true;
    }
  }
  if (failed) process.exitCode = 1;
  else console.log("rekey complete; verification passed");
}

async function updateColumn(table, column, type, mappings) {
  const cases = mappings.map(() => "WHEN ? THEN ?").join(" ");
  const where = mappings.map(() => "?").join(",");
  const isInteger = type === "INTEGER";
  const params = [];
  for (const { oldId, newId } of mappings) {
    params.push(isInteger ? Number(oldId) : oldId, isInteger ? Number(newId) : newId);
  }
  for (const { oldId } of mappings) params.push(isInteger ? Number(oldId) : oldId);
  return run(
    `UPDATE ${quote(table)} SET ${quote(column)} = CASE ${quote(column)} ${cases} ELSE ${quote(column)} END ` +
      `WHERE ${quote(column)} IN (${where})`,
    params,
  );
}

async function updateDisplayColumn(table, column, mappings) {
  const cases = mappings.map(() => "WHEN ? THEN ?").join(" ");
  const where = mappings.map(() => "?").join(",");
  const params = [];
  for (const { oldId, newId } of mappings) {
    params.push(`#${oldId}`, `#${newId}`);
  }
  for (const { oldId } of mappings) params.push(`#${oldId}`);
  return run(
    `UPDATE ${quote(table)} SET ${quote(column)} = CASE ${quote(column)} ${cases} ELSE ${quote(column)} END ` +
      `WHERE ${quote(column)} IN (${where})`,
    params,
  );
}

try {
  await main();
} catch (error) {
  console.error(`FAILED: ${error.message}`);
  process.exitCode = 1;
}
