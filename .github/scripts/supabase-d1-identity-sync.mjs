#!/usr/bin/env node
/**
 * Supabase → D1 identity reconciliation.
 *
 * Chat stays on Supabase, so a phone that registers through the chat/identity RPC can exist in
 * `public.canta_users` without any D1 fingerprint or alias. The first non-chat request the phone
 * makes then derives a second (shadow) id, splitting its chat identity from its plans, votes and
 * deletion records. This job copies the public identity projection back into D1, stores only HMAC
 * fingerprints (never tokens or device keys), and records the token fingerprint → real id alias so
 * the next `identity-bind` answers with the same id as Supabase.
 *
 * Safe shadow merge: a derived id is moved onto the real id only when every fingerprint it owns
 * belongs to that Supabase user and no user-keyed content, ban, or recovery code points at it.
 * Anything else is reported and left untouched.
 *
 * Usage: node .github/scripts/supabase-d1-identity-sync.mjs --mode=dry-run|apply
 * Env: SUPABASE_ACCESS_TOKEN, CLOUDFLARE_D1_TOKEN, IDENTITY_HMAC_SECRET
 * Optional: SUPABASE_PROJECT_REF, CLOUDFLARE_ACCOUNT_ID, CLOUDFLARE_D1_DATABASE_ID,
 *           SUPABASE_MGMT_TRANSPORT=curl (local Windows transport), GITHUB_STEP_SUMMARY.
 */

import { createHmac } from "node:crypto";
import { execFileSync } from "node:child_process";
import { appendFileSync } from "node:fs";

const D1_ACCOUNT = process.env.CLOUDFLARE_ACCOUNT_ID || "b26f72da84a182f2702ae1e1b175c467";
const D1_DB = process.env.CLOUDFLARE_D1_DATABASE_ID || "3fd49186-eaa0-4316-8cc8-a2dbfc2cf71b";
const SUPABASE_REF = process.env.SUPABASE_PROJECT_REF || "axuhfogeovtsbxokqccf";
const D1_TOKEN = process.env.CLOUDFLARE_D1_TOKEN || "";
const SUPA_TOKEN = process.env.SUPABASE_ACCESS_TOKEN || "";
const HMAC_SECRET = process.env.IDENTITY_HMAC_SECRET || "";
const D1_URL = `https://api.cloudflare.com/client/v4/accounts/${D1_ACCOUNT}/d1/database/${D1_DB}/query`;
const SUPA_URL = `https://api.supabase.com/v1/projects/${SUPABASE_REF}/database/query`;
const TRANSPORT = process.env.SUPABASE_MGMT_TRANSPORT || "fetch";
const args = new Map(process.argv.slice(2).map((a) => {
  if (!a.startsWith("--")) return [a, "1"];
  const i = a.indexOf("=");
  return i === -1 ? [a.slice(2), "1"] : [a.slice(2, i), a.slice(i + 1)];
}));
const MODE = (args.get("mode") || "dry-run").replace(/_/g, "-");
if (!["dry-run", "apply"].includes(MODE)) { console.error("bad --mode"); process.exit(2); }
if (!D1_TOKEN || !SUPA_TOKEN) { console.error("missing D1/Supabase token"); process.exit(2); }
if (HMAC_SECRET.length < 32) { console.error("missing/short IDENTITY_HMAC_SECRET"); process.exit(2); }

const sleep = (ms) => new Promise((r) => setTimeout(r, ms));
const sanitize = (s) => String(s ?? "").replace(/sbp_[0-9a-f]+/g, "<redacted>").replace(/Bearer\s+\S+/g, "Bearer <redacted>").slice(0, 500);
const sqlLit = (v) => {
  if (v === null || v === undefined) return "null";
  if (typeof v === "number") { if (!Number.isFinite(v)) throw new Error("non-finite number"); return String(Math.trunc(v)); }
  if (typeof v === "boolean") return v ? "1" : "0";
  const s = String(v);
  if (s.includes("\u0000")) throw new Error("nul_char");
  return "'" + s.replace(/'/g, "''") + "'";
};
const clip = (v, n) => String(v ?? "").trim().slice(0, n);
const bool = (v) => v === true || v === 1 || v === "1" || v === "true";
const validId = (v) => /^[1-9][0-9]{0,19}$/.test(String(v ?? ""));
const isoMillis = (v, fallback) => {
  const ms = Date.parse(String(v ?? ""));
  return new Date(Number.isFinite(ms) ? ms : fallback).toISOString();
};
const isoMicros = (v, fallback) => {
  const ms = Date.parse(String(v ?? ""));
  return new Date(Number.isFinite(ms) ? ms : fallback).toISOString().replace(/Z$/, "000Z");
};
const epochMs = (v, fallback) => {
  const ms = Date.parse(String(v ?? ""));
  return Math.max(1, Math.floor(Number.isFinite(ms) ? ms : fallback));
};

// Same domain separation and trimming as edge/src/identity.js.
function fingerprint(kind, value) {
  const limit = kind === "token" ? 120 : 128;
  const trimmed = String(value ?? "").trim().slice(0, limit);
  return createHmac("sha256", HMAC_SECRET).update(`${kind}\u0000${trimmed}`).digest("hex");
}
function derivedUserId(fp) {
  const s = BigInt(`0x${fp.slice(0, 12)}`).toString(10);
  return s === "0" ? "1" : s;
}

async function httpRetry(url, opts, label, { retries = 4, timeoutMs = 45000 } = {}) {
  let last;
  for (let attempt = 0; attempt <= retries; attempt += 1) {
    try {
      const res = await fetch(url, { ...opts, signal: AbortSignal.timeout(timeoutMs) });
      const text = await res.text();
      if (res.status === 429 || res.status >= 500) {
        if (attempt === retries) throw new Error(`${label} HTTP ${res.status}: ${sanitize(text)}`);
        await sleep(Math.min(15000, 500 * 2 ** attempt + Math.floor(Math.random() * 400)));
        continue;
      }
      return { res, text };
    } catch (e) {
      last = e;
      if (attempt === retries) break;
      await sleep(Math.min(15000, 500 * 2 ** attempt + Math.floor(Math.random() * 400)));
    }
  }
  throw new Error(`${label} failed: ${sanitize(last?.message || last)}`);
}

async function d1(sql) {
  const { res, text } = await httpRetry(D1_URL, {
    method: "POST",
    headers: { Authorization: `Bearer ${D1_TOKEN}`, "Content-Type": "application/json" },
    body: JSON.stringify({ sql }),
  }, "d1");
  let body;
  try { body = JSON.parse(text); } catch { throw new Error(`d1 bad json HTTP ${res.status}`); }
  if (!res.ok || body.success === false) throw new Error(`d1 HTTP ${res.status}: ${sanitize(JSON.stringify(body.errors ?? body))}`);
  return body.result?.[0]?.results ?? [];
}

function supaViaCurl(sql) {
  const out = execFileSync("curl.exe", [
    "--noproxy", "*", "-sS", "--fail-with-body", "-X", "POST", SUPA_URL,
    "-H", `Authorization: Bearer ${SUPA_TOKEN}`,
    "-H", "Content-Type: application/json",
    "--data-binary", "@-",
  ], { input: JSON.stringify({ query: sql }), encoding: "utf8", maxBuffer: 512 * 1024 * 1024 });
  return JSON.parse(out);
}

async function supa(sql) {
  if (TRANSPORT === "curl") return supaViaCurl(sql);
  const { res, text } = await httpRetry(SUPA_URL, {
    method: "POST",
    headers: { Authorization: `Bearer ${SUPA_TOKEN}`, "Content-Type": "application/json" },
    body: JSON.stringify({ query: sql }),
  }, "supabase", { timeoutMs: 60000 });
  let body;
  try { body = JSON.parse(text); } catch { throw new Error(`supabase bad json HTTP ${res.status}`); }
  if (!res.ok || !Array.isArray(body)) throw new Error(`supabase HTTP ${res.status}: ${sanitize(text)}`);
  return body;
}

async function supaPages(sqlFor, key, pageSize = 1000) {
  const all = [];
  let last = "0";
  for (;;) {
    const rows = await supa(sqlFor(last, pageSize));
    all.push(...rows);
    if (rows.length < pageSize) break;
    last = String(rows[rows.length - 1][key]);
    if (!validId(last)) throw new Error(`supabase pagination key invalid for ${key}`);
    await sleep(80);
  }
  return all;
}

async function d1All(table, cols) {
  const rows = [];
  for (let offset = 0; ; offset += 5000) {
    const page = await d1(`SELECT ${cols} FROM ${table} ORDER BY 1 LIMIT 5000 OFFSET ${offset}`);
    rows.push(...page);
    if (page.length < 5000) break;
  }
  return rows;
}

// ---------------------------------------------------------------- read Supabase

const users = await supaPages((last, limit) => `
  SELECT id::text AS id, token, coalesce(name,'') AS name, coalesce(model,'') AS model,
         coalesce(codename,'') AS codename, coalesce(rom,'') AS rom,
         coalesce(rom_version,0) AS rom_version, coalesce(rom_build,'') AS rom_build,
         coalesce(ip_region,'') AS ip_region, coalesce(bio,'') AS bio,
         coalesce(has_avatar,false) AS has_avatar, created_at, last_seen_at
    FROM public.canta_users
   WHERE id > ${Number(last)}
   ORDER BY id ASC LIMIT ${Number(limit)}
`, "id");
if (users.length === 0) throw new Error("no Supabase users returned");

let deviceKeys = [];
async function supaTextPages(table, cols, orderCols = "token ASC") {
  const out = [];
  for (let offset = 0; ; offset += 1000) {
    const rows = await supa(`SELECT ${cols} FROM ${table} ORDER BY ${orderCols} LIMIT 1000 OFFSET ${offset}`);
    out.push(...rows);
    if (rows.length < 1000) break;
  }
  return out;
}
deviceKeys = await supaTextPages("public.canta_device_keys", "token, device_key, created_at, last_seen_at", "token ASC, device_key ASC");

let androidRows = [];
try {
  androidRows = await supaTextPages("private.identity_android", "token, android_id, updated_at");
} catch (e) {
  console.warn(`identity_android read skipped: ${sanitize(e.message)}`);
}

// ---------------------------------------------------------------- read D1

const fingerprints = await d1All("identity_credential_fingerprint", "fingerprint, user_id, kind, created_at, last_seen_at");
const aliases = await d1All("identity_principal_alias", "fingerprint, real_user_id, source, at");
const principals = await d1All("identity_principal", "user_id, display_name, created_at, last_seen_at");
const profiles = await d1All("identity_profile", "user_id, model, codename, updated_at");
const metas = await d1All("identity_device_meta", "user_id, rom, rom_version, rom_build, ip_region, market_name, updated_at");
const extras = await d1All("identity_profile_extra", "user_id, bio, has_avatar, avatar_at, updated_at");
const publicDevices = await d1All("identity_public_device", "user_id, android_id, device_key_short, updated_at");

const fpByKey = new Map(fingerprints.map((r) => [String(r.fingerprint), r]));
const fingerprintByUser = new Map();
for (const row of fingerprints) {
  const key = String(row.user_id);
  if (!fingerprintByUser.has(key)) fingerprintByUser.set(key, []);
  fingerprintByUser.get(key).push(String(row.fingerprint));
}
const aliasByKey = new Map(aliases.map((r) => [String(r.fingerprint), r]));
const aliasesByReal = new Map();
for (const row of aliases) {
  const key = String(row.real_user_id);
  aliasesByReal.set(key, (aliasesByReal.get(key) || 0) + 1);
}
const principalByUser = new Map(principals.map((r) => [String(r.user_id), r]));
const profileByUser = new Map(profiles.map((r) => [String(r.user_id), r]));
const metaByUser = new Map(metas.map((r) => [String(r.user_id), r]));
const extraByUser = new Map(extras.map((r) => [String(r.user_id), r]));
const publicDeviceByUser = new Map(publicDevices.map((r) => [String(r.user_id), r]));

const deviceKeysByToken = new Map();
for (const row of deviceKeys) {
  const token = String(row.token ?? "").trim().slice(0, 120);
  if (!deviceKeysByToken.has(token)) deviceKeysByToken.set(token, []);
  deviceKeysByToken.get(token).push(row);
}
const androidByToken = new Map(androidRows.map((r) => [String(r.token ?? "").trim().slice(0, 120), String(r.android_id ?? "").trim().slice(0, 64)]));

const supabaseIds = new Set(users.map((u) => String(u.id)));
const shadowSupabaseUsers = new Map();
for (const u of users) {
  const real = String(u.id);
  const token = String(u.token ?? "").trim().slice(0, 120);
  if (!validId(real) || token.length < 8) continue;
  const fps = [fingerprint("token", token)];
  for (const k of deviceKeysByToken.get(token) ?? []) {
    const dk = String(k.device_key ?? "").trim().slice(0, 128);
    if (dk.length >= 8) fps.push(fingerprint("device_key", dk));
  }
  for (const fp of new Set(fps)) {
    const owner = fpByKey.get(fp)?.user_id;
    if (owner === undefined || supabaseIds.has(String(owner))) continue;
    const key = String(owner);
    if (!shadowSupabaseUsers.has(key)) shadowSupabaseUsers.set(key, new Set());
    shadowSupabaseUsers.get(key).add(real);
  }
}

// User-keyed content that makes a derived id unsafe to merge automatically.
const CONTENT = [
  ["plans", "owner"], ["plan_votes", "voter"], ["comments", "author_id"], ["comment_likes", "voter"],
  ["community_posts", "author_id"], ["post_comments", "author_id"], ["post_likes", "actor"],
  ["post_boosts", "author_id"], ["post_comment_boosts", "author_id"],
  ["shared_plans", "author_id"], ["shared_plan_votes", "voter"], ["shared_plan_comments", "author_id"],
  ["recommend_suggestions", "author_id"], ["recommend_votes", "voter"], ["description_fixes", "author_id"],
  ["description_fix_votes", "voter"], ["airport_entries", "author_id"], ["airport_votes", "voter"],
  ["airport_ratings", "voter"], ["crowd_airports", "author_id"], ["crowd_airport_pledges", "owner"],
  ["level_fixes", "author_id"], ["level_fix_ballots", "voter"], ["level_fix_votes", "voter"],
  ["package_additions", "author_id"], ["package_addition_votes", "voter"], ["package_votes", "voter"],
  ["sponsor_entries", "owner"], ["package_stamp_votes", "voter"], ["airport_tag_votes", "voter"],
  ["deletion_records", "owner"], ["identity_follow", "follower"], ["identity_follow", "followee"],
  ["identity_recovery_code", "user_id"], ["identity_recovery_code_legacy", "user_id"], ["identity_ban", "user_id"],
  ["inbox_seen", "user_id"], ["title_grant", "owner"], ["points_ledger", "user_id"], ["points_checkins", "user_id"],
  ["point_offers", "seller_id"], ["point_orders", "buyer"], ["point_orders", "seller_id"],
  ["battery_reports", "user_id"], ["battery_report_device_details", "user_id"],
  ["content_deletions", "author_id"], ["content_edits", "author_id"],
  // Chat tables are keyed by D1 short ids too. Merging a shadow into its real id must move
  // chat rows as well, otherwise the old id is deleted while messages/members still point at it
  // and the group shows those senders without model/ROM/titles.
  ["conversations", "created_by"], ["conversation_members", "member"], ["messages", "sender"],
  ["messages", "pinned_by"], ["message_hidden", "owner"], ["group_rename_log", "member"],
  ["group_avatar_log", "member"], ["chat_ai_jobs", "asked_by"],
];
const contentByTable = new Map();
for (const [table, col] of CONTENT) {
  if (!contentByTable.has(table)) contentByTable.set(table, new Set());
  contentByTable.get(table).add(col);
}
// A table whose primary key includes an identity column can hit a duplicate when a shadow's row
// collides with the real user's row. UPDATE OR IGNORE moves safe rows; the remaining duplicate is
// the shadow copy, so delete it only for those tables after the move.
const contentPkIncludesUser = new Map();
for (const table of contentByTable.keys()) {
  const info = await d1(`PRAGMA table_info('${table}')`);
  const pk = new Set(info.filter((r) => Number(r.pk) > 0).map((r) => String(r.name)));
  const userCols = contentByTable.get(table);
  contentPkIncludesUser.set(table, [...userCols].some((c) => pk.has(c)));
}

async function shadowContentHits(uid) {
  const hits = [];
  for (let i = 0; i < CONTENT.length; i += 10) {
    const chunk = CONTENT.slice(i, i + 10);
    const cols = chunk.map(([table, col], n) => `(SELECT count(*) FROM ${table} WHERE ${col} = ${sqlLit(uid)}) AS c${n}`).join(", ");
    const [row] = await d1(`SELECT ${cols}`);
    chunk.forEach(([table, col], n) => {
      if (Number(row?.[`c${n}`] ?? 0) > 0) hits.push(`${table}.${col}`);
    });
  }
  const [aliasHit] = await d1(`SELECT count(*) AS n FROM identity_principal_alias WHERE real_user_id = ${sqlLit(uid)}`);
  if (Number(aliasHit?.n ?? 0) > 0) hits.push("identity_principal_alias.real_user_id");
  return hits;
}

// ---------------------------------------------------------------- plan

const seenReal = new Set();
const seenCred = new Set();
let mergeCount = 0;
let mergeWithContentCount = 0;
let conflictCount = 0;
let tokenMissing = 0;
let deviceMissing = 0;
let aliasMissing = 0;
const conflictExamples = [];
const mergeExamples = [];

const rowsToUpsert = {
  principal: [], profile: [], meta: [], extra: [], publicDevice: [], alias: [], fingerprint: [],
};
const mergeStatements = [];

for (const u of users) {
  const real = String(u.id);
  if (!validId(real)) continue;
  if (seenReal.has(real)) continue;
  seenReal.add(real);
  const now = Date.now();
  const createdAt = isoMillis(u.created_at, now);
  const lastSeenAt = isoMillis(u.last_seen_at, now);
  const updatedMicros = isoMicros(u.last_seen_at, now);
  const token = String(u.token ?? "").trim().slice(0, 120);
  if (token.length < 8) continue;

  const tokenFp = fingerprint("token", token);
  const keys = deviceKeysByToken.get(token) ?? [];
  const creds = [{ fp: tokenFp, kind: "token", created_at: createdAt, last_seen_at: lastSeenAt }];
  for (const k of keys) {
    const dk = String(k.device_key ?? "").trim().slice(0, 128);
    if (dk.length < 8) continue;
    const fp = fingerprint("device_key", dk);
    if (!creds.some((c) => c.fp === fp)) {
      creds.push({
        fp, kind: "device_key",
        created_at: isoMillis(k.created_at, now),
        last_seen_at: isoMillis(k.last_seen_at, now),
      });
    }
  }

  const owners = new Set();
  for (const c of creds) {
    const existing = fpByKey.get(c.fp);
    if (existing && String(existing.user_id) !== real) owners.add(String(existing.user_id));
  }
  let blocked = false;
  const shadowCandidates = [];
  for (const owner of owners) {
    if (supabaseIds.has(owner)) {
      conflictCount += 1;
      blocked = true;
      if (conflictExamples.length < 20) conflictExamples.push(`${real}: credential belongs to another Supabase id ${owner}`);
    } else {
      shadowCandidates.push(owner);
    }
  }
  if (blocked) continue;

  const shadowsToMerge = [];
  for (const shadow of new Set(shadowCandidates)) {
    const shadowUsers = shadowSupabaseUsers.get(shadow) ?? new Set();
    if (shadowUsers.size > 1) {
      conflictCount += 1;
      if (conflictExamples.length < 20) conflictExamples.push(`${real}: shadow ${shadow} is shared by Supabase ids ${[...shadowUsers].slice(0, 4).join(",")}`);
      shadowsToMerge.length = 0;
      break;
    }
    const hits = await shadowContentHits(shadow);
    if (hits.includes("identity_principal_alias.real_user_id")) {
      conflictCount += 1;
      if (conflictExamples.length < 20) conflictExamples.push(`${real}: shadow ${shadow} is referenced by an existing alias`);
      shadowsToMerge.length = 0;
      break;
    }
    shadowsToMerge.push({ shadow, hits });
  }

  const mergedShadowIds = new Set(shadowsToMerge.map((s) => s.shadow));

  for (const { shadow: mergeShadow, hits: mergeContentHits } of shadowsToMerge) {
    mergeCount += 1;
    if (mergeContentHits.length > 0) mergeWithContentCount += 1;
    if (mergeExamples.length < 20) mergeExamples.push(`${mergeShadow} -> ${real}`);
    if (mergeContentHits.length > 0) {
      const hitPairs = mergeContentHits
        .filter((s) => s.includes("."))
        .map((s) => s.split(".", 2));
      for (const [table, col] of hitPairs) {
        if (!contentByTable.get(table)?.has(col)) continue;
        mergeStatements.push(`UPDATE OR IGNORE ${table} SET ${col} = ${sqlLit(real)} WHERE ${col} = ${sqlLit(mergeShadow)}`);
        if (contentPkIncludesUser.get(table)) {
          mergeStatements.push(`DELETE FROM ${table} WHERE ${col} = ${sqlLit(mergeShadow)}`);
        }
      }
    }
    mergeStatements.push(`UPDATE identity_credential_fingerprint SET user_id = ${sqlLit(real)} WHERE user_id = ${sqlLit(mergeShadow)}`);
    mergeStatements.push(`INSERT OR IGNORE INTO identity_principal (user_id, display_name, created_at, last_seen_at) SELECT ${sqlLit(real)}, display_name, created_at, last_seen_at FROM identity_principal WHERE user_id = ${sqlLit(mergeShadow)}`);
    mergeStatements.push(`DELETE FROM identity_principal WHERE user_id = ${sqlLit(mergeShadow)}`);
    for (const table of ["identity_profile", "identity_device_meta", "identity_profile_extra", "identity_public_device"]) {
      const cols = {
        identity_profile: "user_id, model, codename, updated_at",
        identity_device_meta: "user_id, rom, rom_version, rom_build, ip_region, market_name, updated_at",
        identity_profile_extra: "user_id, bio, has_avatar, avatar_at, updated_at",
        identity_public_device: "user_id, android_id, device_key_short, updated_at",
      }[table];
      const selectCols = cols.replace("user_id", sqlLit(real));
      mergeStatements.push(`INSERT OR IGNORE INTO ${table} (${cols}) SELECT ${selectCols} FROM ${table} WHERE user_id = ${sqlLit(mergeShadow)}`);
      mergeStatements.push(`DELETE FROM ${table} WHERE user_id = ${sqlLit(mergeShadow)}`);
    }
  }

  const principal = principalByUser.get(real);
  const displayName = clip(u.name, 64);
  if (!principal || (String(principal.display_name ?? "") === "" && displayName !== "")) {
    rowsToUpsert.principal.push([real, displayName, createdAt, lastSeenAt]);
  }
  const profile = profileByUser.get(real);
  const model = clip(u.model, 80);
  const codename = clip(u.codename, 80);
  if ((!profile && (model !== "" || codename !== "")) ||
      (profile && ((String(profile.model ?? "") === "" && model !== "") || (String(profile.codename ?? "") === "" && codename !== "")))) {
    rowsToUpsert.profile.push([real, model, codename, updatedMicros]);
  }
  const meta = metaByUser.get(real);
  const rom = clip(u.rom, 80);
  const romBuild = clip(u.rom_build, 60);
  const ipRegion = clip(u.ip_region, 60);
  const romVersion = Math.max(0, Math.min(100000, Number(u.rom_version) || 0));
  if ((!meta && (rom !== "" || romVersion > 0 || romBuild !== "" || ipRegion !== "")) ||
      (meta && ((String(meta.rom ?? "") === "" && rom !== "") || (String(meta.rom_build ?? "") === "" && romBuild !== "") ||
                (String(meta.ip_region ?? "") === "" && ipRegion !== "") || (Number(meta.rom_version) === 0 && romVersion > 0)))) {
    rowsToUpsert.meta.push([real, rom, romVersion, romBuild, ipRegion, String(meta?.market_name ?? ""), updatedMicros]);
  }
  const extra = extraByUser.get(real);
  const bio = clip(u.bio, 200);
  const hasAvatar = bool(u.has_avatar) ? 1 : 0;
  if ((!extra && (bio !== "" || hasAvatar === 1)) ||
      (extra && ((String(extra.bio ?? "") === "" && bio !== "") || (Number(extra.has_avatar) === 0 && hasAvatar === 1)))) {
    rowsToUpsert.extra.push([real, bio, hasAvatar, hasAvatar ? updatedMicros : null, updatedMicros]);
  }
  const androidId = clip(androidByToken.get(token) ?? "", 64);
  const shortKey = clip(keys[0]?.device_key ?? "", 16);
  const pub = publicDeviceByUser.get(real);
  if ((!pub && (androidId !== "" || shortKey !== "")) ||
      (pub && ((String(pub.android_id ?? "") === "" && androidId !== "") ||
               (String(pub.device_key_short ?? "") === "" && shortKey !== "")))) {
    rowsToUpsert.publicDevice.push([real, androidId, shortKey, updatedMicros]);
  }

  const alias = aliasByKey.get(tokenFp);
  if (!alias || Number(alias.real_user_id) !== Number(real)) {
    aliasMissing += 1;
    rowsToUpsert.alias.push([tokenFp, Number(real), "supabase_sync", epochMs(u.created_at, now)]);
  }

  for (const c of creds) {
    const existing = fpByKey.get(c.fp);
    if (!existing) {
      rowsToUpsert.fingerprint.push([c.fp, real, c.kind, c.created_at, c.last_seen_at]);
      if (c.kind === "token") tokenMissing += 1; else deviceMissing += 1;
    } else if (String(existing.user_id) !== real && !mergedShadowIds.has(String(existing.user_id))) {
      // A device fingerprint may already belong to another real Supabase user. Never steal it.
      if (!supabaseIds.has(String(existing.user_id))) {
        conflictCount += 1;
        if (conflictExamples.length < 20) conflictExamples.push(`${real}: ${c.kind} fingerprint already on ${existing.user_id}`);
      }
    }
    seenCred.add(c.fp);
  }
}

// ---------------------------------------------------------------- write helpers

function insertStatements(table, cols, rows, conflict) {
  const out = [];
  const width = 50;
  for (let i = 0; i < rows.length; i += width) {
    const values = rows.slice(i, i + width).map((r) => `(${r.map(sqlLit).join(", ")})`).join(", ");
    out.push(`INSERT INTO ${table} (${cols}) VALUES ${values} ${conflict}`);
  }
  return out;
}

const statements = [];
statements.push(...mergeStatements);
statements.push(...insertStatements(
  "identity_principal", "user_id, display_name, created_at, last_seen_at", rowsToUpsert.principal,
  `ON CONFLICT(user_id) DO UPDATE SET display_name = CASE WHEN identity_principal.display_name = '' THEN excluded.display_name ELSE identity_principal.display_name END, last_seen_at = max(identity_principal.last_seen_at, excluded.last_seen_at)`,
));
statements.push(...insertStatements(
  "identity_profile", "user_id, model, codename, updated_at", rowsToUpsert.profile,
  `ON CONFLICT(user_id) DO UPDATE SET model = CASE WHEN identity_profile.model = '' THEN excluded.model ELSE identity_profile.model END, codename = CASE WHEN identity_profile.codename = '' THEN excluded.codename ELSE identity_profile.codename END, updated_at = excluded.updated_at`,
));
statements.push(...insertStatements(
  "identity_device_meta", "user_id, rom, rom_version, rom_build, ip_region, market_name, updated_at", rowsToUpsert.meta,
  `ON CONFLICT(user_id) DO UPDATE SET rom = CASE WHEN identity_device_meta.rom = '' THEN excluded.rom ELSE identity_device_meta.rom END, rom_version = CASE WHEN identity_device_meta.rom_version = 0 THEN excluded.rom_version ELSE identity_device_meta.rom_version END, rom_build = CASE WHEN identity_device_meta.rom_build = '' THEN excluded.rom_build ELSE identity_device_meta.rom_build END, ip_region = CASE WHEN identity_device_meta.ip_region = '' THEN excluded.ip_region ELSE identity_device_meta.ip_region END, updated_at = excluded.updated_at`,
));
statements.push(...insertStatements(
  "identity_profile_extra", "user_id, bio, has_avatar, avatar_at, updated_at", rowsToUpsert.extra,
  `ON CONFLICT(user_id) DO UPDATE SET bio = CASE WHEN identity_profile_extra.bio = '' THEN excluded.bio ELSE identity_profile_extra.bio END, has_avatar = max(identity_profile_extra.has_avatar, excluded.has_avatar), avatar_at = coalesce(identity_profile_extra.avatar_at, excluded.avatar_at), updated_at = excluded.updated_at`,
));
statements.push(...insertStatements(
  "identity_public_device", "user_id, android_id, device_key_short, updated_at", rowsToUpsert.publicDevice,
  `ON CONFLICT(user_id) DO UPDATE SET android_id = CASE WHEN identity_public_device.android_id = '' THEN excluded.android_id ELSE identity_public_device.android_id END, device_key_short = CASE WHEN identity_public_device.device_key_short = '' THEN excluded.device_key_short ELSE identity_public_device.device_key_short END, updated_at = excluded.updated_at`,
));
statements.push(...insertStatements(
  "identity_principal_alias", "fingerprint, real_user_id, source, at", rowsToUpsert.alias,
  `ON CONFLICT(fingerprint) DO UPDATE SET real_user_id = excluded.real_user_id, source = excluded.source, at = excluded.at WHERE identity_principal_alias.real_user_id <> excluded.real_user_id`,
));
statements.push(...insertStatements(
  "identity_credential_fingerprint", "fingerprint, user_id, kind, created_at, last_seen_at", rowsToUpsert.fingerprint,
  `ON CONFLICT(fingerprint) DO NOTHING`,
));

const summary = {
  mode: MODE, supabaseUsers: users.length, deviceKeys: deviceKeys.length, androidIds: androidRows.length,
  d1Fingerprints: fingerprints.length, shadowsMerged: mergeCount,
  shadowsMergedWithContent: mergeWithContentCount, conflicts: conflictCount,
  tokenFingerprintsMissing: tokenMissing, deviceFingerprintsMissing: deviceMissing, aliasesToWrite: aliasMissing,
  statements: statements.length, writes: {
    principal: rowsToUpsert.principal.length, profile: rowsToUpsert.profile.length,
    meta: rowsToUpsert.meta.length, extra: rowsToUpsert.extra.length,
    publicDevice: rowsToUpsert.publicDevice.length, alias: rowsToUpsert.alias.length,
  },
  mergeExamples, conflictExamples,
};

if (MODE === "apply") {
  let failed = 0;
  for (let i = 0; i < statements.length; i += 1) {
    try {
      await d1(statements[i]);
    } catch (e) {
      failed += 1;
      console.error(`statement ${i + 1} failed: ${sanitize(e.message)}`);
      if (failed >= 3) throw new Error("aborting after 3 failed statements");
    }
    if (i % 25 === 0) await sleep(30);
  }
  if (failed > 0) throw new Error(`${failed} statements failed`);
  summary.applied = true;
}

console.log(JSON.stringify(summary, null, 2));
if (process.env.GITHUB_STEP_SUMMARY) {
  const lines = [
    "## Supabase → D1 identity sync",
    `mode: **${MODE}**`,
    `supabase users: ${users.length}; D1 fingerprints: ${fingerprints.length}`,
    `shadows merged: ${mergeCount}; conflicts: ${conflictCount}; token fps missing: ${tokenMissing}; device fps missing: ${deviceMissing}; aliases to write: ${aliasMissing}`,
    `write rows: principal=${rowsToUpsert.principal.length} profile=${rowsToUpsert.profile.length} meta=${rowsToUpsert.meta.length} extra=${rowsToUpsert.extra.length} publicDevice=${rowsToUpsert.publicDevice.length} alias=${rowsToUpsert.alias.length}`,
    mergeExamples.length ? `merges: \`${mergeExamples.join(", ")}\`` : "",
    conflictExamples.length ? `conflicts: \`${conflictExamples.join("; ")}\`` : "",
  ].filter(Boolean);
  appendFileSync(process.env.GITHUB_STEP_SUMMARY, `${lines.join("\n")}\n`);
}
