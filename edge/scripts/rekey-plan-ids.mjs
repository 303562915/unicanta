#!/usr/bin/env node
/**
 * One-off: renumber CF-side long plan ids (16-digit `newLocalId`) to short sequential ids.
 *
 * Why a script and not a migration: the rekey touches several tables and D1's HTTP query API runs
 * one statement per request (no cross-statement transaction), so this is idempotent through the
 * `plan_rekey_map` table — re-running after an apply is a no-op for rows already mapped. Like
 * rekey-shadow-identities.mjs it defaults to a dry run; pass --apply to write.
 *
 * What gets renumbered: every all-digit plan id longer than 8 digits found in any of the tables
 * that reference a community plan:
 *   plans.id, plans_snapshot.id (+ source_id_order), plan_votes.plan_id,
 *   comments(kind='plan').target, community_comments_shadow(kind='plan').target,
 *   content_edits(kind='plan').id, content_deletions(kind='plan').id.
 * New ids continue after the largest existing short plan id (and after any previous mapping).
 *
 * Usage:
 *   node edge/scripts/rekey-plan-ids.mjs            # dry run, writes nothing
 *   node edge/scripts/rekey-plan-ids.mjs --apply    # write the rekey
 *
 * Env: CLOUDFLARE_D1_TOKEN or CLOUDFLARE_API_TOKEN, optional
 *      CLOUDFLARE_ACCOUNT_ID, CLOUDFLARE_D1_DATABASE_ID.
 */

const ACCOUNT_ID = process.env.CLOUDFLARE_ACCOUNT_ID || "b26f72da84a182f2702ae1e1b175c467";
const DATABASE_ID = process.env.CLOUDFLARE_D1_DATABASE_ID || "3fd49186-eaa0-4316-8cc8-a2dbfc2cf71b";
const TOKEN = (process.env.CLOUDFLARE_D1_TOKEN || process.env.CLOUDFLARE_API_TOKEN || "").trim();
const APPLY = process.argv.includes("--apply");
const QUERY_URL = `https://api.cloudflare.com/client/v4/accounts/${ACCOUNT_ID}/d1/database/${DATABASE_ID}/query`;

const MAP_TABLE_SQL = `
  CREATE TABLE IF NOT EXISTS plan_rekey_map (
    old_id TEXT PRIMARY KEY NOT NULL
      CHECK (length(old_id) BETWEEN 1 AND 20 AND old_id NOT GLOB '*[^0-9]*'),
    new_id TEXT NOT NULL UNIQUE
      CHECK (length(new_id) BETWEEN 1 AND 20 AND new_id NOT GLOB '*[^0-9]*'),
    created_at TEXT NOT NULL DEFAULT ''
  ) STRICT
`;
const SEQ_TABLE_SQL = `
  CREATE TABLE IF NOT EXISTS plan_id_seq (
    singleton INTEGER PRIMARY KEY NOT NULL CHECK (singleton = 1),
    next_value INTEGER NOT NULL CHECK (next_value >= 1000)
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

async function count(sql) {
  const row = await rows(sql);
  return Number(row?.[0]?.n ?? 0);
}

function numericSort(left, right) {
  const a = BigInt(left);
  const b = BigInt(right);
  return a < b ? -1 : a > b ? 1 : 0;
}

async function main() {
  if (!TOKEN) throw new Error("CLOUDFLARE_D1_TOKEN (or CLOUDFLARE_API_TOKEN) is not set");

  const tableRows = await rows(
    "SELECT name FROM sqlite_master WHERE type = 'table' AND name NOT LIKE 'sqlite_%'",
  );
  const tableSet = new Set(tableRows.map((row) => String(row.name)));
  for (const required of ["plans", "plans_snapshot", "plan_votes", "comments", "content_edits", "content_deletions"]) {
    if (!tableSet.has(required)) throw new Error(`missing required table: ${required}`);
  }
  const hasShadow = tableSet.has("community_comments_shadow");
  const hasMap = tableSet.has("plan_rekey_map");
  const hasSeq = tableSet.has("plan_id_seq");

  const LONG = (column) =>
    `length(${column}) > 8 AND ${column} NOT GLOB '*[^0-9]*' AND substr(${column}, 1, 1) <> '0'`;

  // 1) Every long id that any table currently references (not just the plans anchor: a deleted
  //    plan can still have comments / tombstones / votes under its 16-digit id).
  const idQueries = [
    `SELECT id FROM plans WHERE ${LONG("id")}`,
    `SELECT id FROM plans_snapshot WHERE ${LONG("id")}`,
    `SELECT plan_id AS id FROM plan_votes WHERE ${LONG("plan_id")}`,
    `SELECT target AS id FROM comments WHERE kind = 'plan' AND ${LONG("target")}`,
    `SELECT id FROM content_edits WHERE kind = 'plan' AND ${LONG("id")}`,
    `SELECT id FROM content_deletions WHERE kind = 'plan' AND ${LONG("id")}`,
  ];
  if (hasShadow) idQueries.push(`SELECT target AS id FROM community_comments_shadow WHERE kind = 'plan' AND ${LONG("target")}`);
  const longIds = new Set();
  for (const query of idQueries) {
    for (const row of await rows(query)) {
      if (row?.id !== null && row?.id !== undefined) longIds.add(String(row.id));
    }
  }

  const existing = hasMap ? await rows("SELECT old_id, new_id FROM plan_rekey_map") : [];
  const map = new Map(existing.map((row) => [String(row.old_id), String(row.new_id)]));

  const maxShort = Number((await rows(`
    SELECT coalesce(max(CAST(id AS INTEGER)), 999) AS m FROM (
      SELECT id FROM plans WHERE length(id) <= 8 AND id NOT GLOB '*[^0-9]*'
      UNION ALL
      SELECT id FROM plans_snapshot WHERE length(id) <= 8 AND id NOT GLOB '*[^0-9]*'
    )
  `))[0]?.m ?? 999);
  const maxMapped = hasMap
    ? Number((await rows("SELECT coalesce(max(CAST(new_id AS INTEGER)), 999) AS m FROM plan_rekey_map"))[0]?.m ?? 999)
    : 999;
  const seqNext = hasSeq
    ? Number((await rows("SELECT next_value FROM plan_id_seq WHERE singleton = 1"))[0]?.next_value ?? 0)
    : 0;
  let nextId = Math.max(maxShort + 1, maxMapped + 1, seqNext > 0 ? seqNext : 1000);

  const newLongIds = [...longIds].filter((id) => !map.has(id)).sort(numericSort);
  for (const oldId of newLongIds) {
    map.set(oldId, String(nextId));
    nextId += 1;
  }
  const mappings = [...map.entries()].map(([oldId, newId]) => ({ oldId, newId }));

  // 2) Dry-run summary: what would move, and how many rows per table point at those long ids.
  const counts = {
    "plans.id": await count(`SELECT count(*) AS n FROM plans WHERE ${LONG("id")}`),
    "plans_snapshot.id": await count(`SELECT count(*) AS n FROM plans_snapshot WHERE ${LONG("id")}`),
    "plan_votes.plan_id": await count(`SELECT count(*) AS n FROM plan_votes WHERE ${LONG("plan_id")}`),
    "comments.target": await count(`SELECT count(*) AS n FROM comments WHERE kind = 'plan' AND ${LONG("target")}`),
    "content_edits.id": await count(`SELECT count(*) AS n FROM content_edits WHERE kind = 'plan' AND ${LONG("id")}`),
    "content_deletions.id": await count(`SELECT count(*) AS n FROM content_deletions WHERE kind = 'plan' AND ${LONG("id")}`),
  };
  if (hasShadow) {
    counts["community_comments_shadow.target"] = await count(
      `SELECT count(*) AS n FROM community_comments_shadow WHERE kind = 'plan' AND ${LONG("target")}`,
    );
  }

  console.log(`${APPLY ? "apply" : "dry-run"}: long ids=${longIds.size}, already mapped=${longIds.size - newLongIds.length}, new mappings=${newLongIds.length}`);
  console.log(`next short id starts at ${Math.max(maxShort + 1, maxMapped + 1, seqNext > 0 ? seqNext : 1000)} (maxShort=${maxShort}, maxMapped=${maxMapped}, seqNext=${seqNext})`);
  console.log(`rows with long ids: ${JSON.stringify(counts)}`);
  const sample = mappings.slice(0, 8);
  for (const { oldId, newId } of sample) console.log(`  ${oldId} -> ${newId}`);
  if (mappings.length > sample.length) {
    console.log(`  ... (${mappings.length - sample.length} more; last ${mappings.at(-1).oldId} -> ${mappings.at(-1).newId})`);
  }
  if (!APPLY) {
    console.log("dry-run: nothing written");
    return;
  }
  if (mappings.length === 0) {
    console.log("no plan ids to renumber");
    return;
  }

  // 3) Apply. DDL first; then the mapping, then every reference, the two anchors last.
  await d1(MAP_TABLE_SQL);
  await d1(SEQ_TABLE_SQL);
  const now = new Date().toISOString();
  for (let start = 0; start < mappings.length; start += 30) {
    const chunk = mappings.slice(start, start + 30);
    const values = chunk.map(() => "(?, ?, ?)").join(", ");
    const params = chunk.flatMap(({ oldId, newId }) => [oldId, newId, now]);
    await run(`INSERT OR IGNORE INTO plan_rekey_map (old_id, new_id, created_at) VALUES ${values}`, params);
  }

  const remap = (table, column, extraWhere = "") =>
    run(`UPDATE ${table}
            SET ${column} = (SELECT m.new_id FROM plan_rekey_map m WHERE m.old_id = ${table}.${column})
          WHERE ${column} IN (SELECT old_id FROM plan_rekey_map)${extraWhere}`);

  console.log(`plan_votes.plan_id: ${await remap("plan_votes", "plan_id")} row(s)`);
  console.log(`comments.target: ${await remap("comments", "target", " AND kind = 'plan'")} row(s)`);
  if (hasShadow) {
    console.log(`community_comments_shadow.target: ${await remap("community_comments_shadow", "target", " AND kind = 'plan'")} row(s)`);
  }
  console.log(`content_edits.id: ${await remap("content_edits", "id", " AND kind = 'plan'")} row(s)`);
  console.log(`content_deletions.id: ${await remap("content_deletions", "id", " AND kind = 'plan'")} row(s)`);

  // plans_snapshot carries source_id_order = 128-digit zero-padded id; keep it consistent with the
  // new id before moving the id itself (two statements so each reads the old id it maps).
  const snapOrder = await run(`
    UPDATE plans_snapshot
       SET source_id_order = (
             SELECT substr(hex(zeroblob(64)), 1, 128 - length(m.new_id)) || m.new_id
               FROM plan_rekey_map m WHERE m.old_id = plans_snapshot.id
           )
     WHERE id IN (SELECT old_id FROM plan_rekey_map)
  `);
  console.log(`plans_snapshot.source_id_order: ${snapOrder} row(s)`);
  const snapChanged = await run(`
    UPDATE plans_snapshot
       SET id = (SELECT m.new_id FROM plan_rekey_map m WHERE m.old_id = plans_snapshot.id)
     WHERE id IN (SELECT old_id FROM plan_rekey_map)
  `);
  console.log(`plans_snapshot.id: ${snapChanged} row(s)`);
  const planChanged = await run(`
    UPDATE plans
       SET id = (SELECT m.new_id FROM plan_rekey_map m WHERE m.old_id = plans.id)
     WHERE id IN (SELECT old_id FROM plan_rekey_map)
  `);
  console.log(`plans.id: ${planChanged} row(s)`);

  const maxNew = Number((await rows("SELECT coalesce(max(CAST(new_id AS INTEGER)), 999) AS m FROM plan_rekey_map"))[0]?.m ?? 999);
  const nextAfter = Math.max(maxShort + 1, maxNew + 1);
  const seqRows = await rows("SELECT next_value FROM plan_id_seq WHERE singleton = 1");
  if (seqRows.length === 0) {
    await run("INSERT INTO plan_id_seq (singleton, next_value) VALUES (1, ?)", [nextAfter]);
  } else if (Number(seqRows[0].next_value) < nextAfter) {
    await run("UPDATE plan_id_seq SET next_value = ? WHERE singleton = 1", [nextAfter]);
  }
  console.log(`plan_id_seq.next_value >= ${nextAfter}`);

  // 4) Verification: no mapped old id may remain in any reference column, and every old id that
  //    still has a plan row in either anchor table must have its new id row present.
  const remaining = {
    "plans.id": await count("SELECT count(*) AS n FROM plans WHERE id IN (SELECT old_id FROM plan_rekey_map)"),
    "plans_snapshot.id": await count("SELECT count(*) AS n FROM plans_snapshot WHERE id IN (SELECT old_id FROM plan_rekey_map)"),
    "plan_votes.plan_id": await count("SELECT count(*) AS n FROM plan_votes WHERE plan_id IN (SELECT old_id FROM plan_rekey_map)"),
    "comments.target": await count("SELECT count(*) AS n FROM comments WHERE kind = 'plan' AND target IN (SELECT old_id FROM plan_rekey_map)"),
    "content_edits.id": await count("SELECT count(*) AS n FROM content_edits WHERE kind = 'plan' AND id IN (SELECT old_id FROM plan_rekey_map)"),
    "content_deletions.id": await count("SELECT count(*) AS n FROM content_deletions WHERE kind = 'plan' AND id IN (SELECT old_id FROM plan_rekey_map)"),
  };
  if (hasShadow) {
    remaining["community_comments_shadow.target"] = await count(
      "SELECT count(*) AS n FROM community_comments_shadow WHERE kind = 'plan' AND target IN (SELECT old_id FROM plan_rekey_map)",
    );
  }
  const leftovers = Object.entries(remaining).filter(([, value]) => value !== 0);
  // Some mapped ids only ever lived in a tombstone / comment / vote (the plan row was already
  // deleted before the rekey), so "no anchor row" is not an error — just report how many.
  const tombstoneOnly = await count(`
    SELECT count(*) AS n FROM plan_rekey_map m
     WHERE NOT EXISTS (SELECT 1 FROM plans p WHERE p.id = m.new_id)
       AND NOT EXISTS (SELECT 1 FROM plans_snapshot s WHERE s.id = m.new_id)
  `);
  if (leftovers.length > 0) {
    console.error(`verification failed: remaining=${JSON.stringify(remaining)}`);
    process.exitCode = 1;
    return;
  }
  const after = {
    "plans": await count("SELECT count(*) AS n FROM plans WHERE length(id) > 8"),
    "plans_snapshot": await count("SELECT count(*) AS n FROM plans_snapshot WHERE length(id) > 8"),
  };
  console.log(`verification passed; remaining long-id anchors=${JSON.stringify(after)}; mappings without anchor (tombstone/comment/vote only)=${tombstoneOnly}`);
}

main().catch((error) => {
  console.error(`FAILED: ${error.message}`);
  process.exitCode = 1;
});
