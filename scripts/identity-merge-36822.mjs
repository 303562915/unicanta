#!/usr/bin/env node
/**
 * One-off repair for 2026-12-29: fold the empty replacement identity 36822 back into
 * the original identity 18305, then leave every credential and metadata pointer on 18305.
 *
 * Defaults to dry-run; the manual workflow only applies after an explicit boolean input.
 * It refuses to run if 36822 owns user content or if its credentials belong elsewhere.
 */
const ACCOUNT = process.env.CLOUDFLARE_ACCOUNT_ID || "b26f72da84a182f2702ae1e1b175c467";
const DATABASE = process.env.CLOUDFLARE_D1_DATABASE_ID || "3fd49186-eaa0-4316-8cc8-a2dbfc2cf71b";
const TOKEN = (process.env.CLOUDFLARE_D1_TOKEN || process.env.CLOUDFLARE_API_TOKEN || "").trim();
const APPLY = process.argv.includes("--apply");
const URL = `https://api.cloudflare.com/client/v4/accounts/${ACCOUNT}/d1/database/${DATABASE}/query`;
const OLD = "18305";
const NEW = "36822";

if (!TOKEN) throw new Error("CLOUDFLARE_D1_TOKEN is not set");

async function d1(sql, params = []) {
  const res = await fetch(URL, {
    method: "POST",
    headers: { Authorization: `Bearer ${TOKEN}`, "Content-Type": "application/json" },
    body: JSON.stringify(params.length ? { sql, params } : { sql }),
  });
  const body = await res.json().catch(() => ({}));
  if (!res.ok || body.success === false) {
    throw new Error((body.errors || []).map((e) => e.message).join("; ") || `HTTP ${res.status}`);
  }
  return body.result?.[0]?.results ?? [];
}

async function rows(sql, params = []) {
  return d1(sql, params);
}

async function run(sql, params = []) {
  const out = await d1(sql, params);
  return Number(out?.[0]?.changes ?? 0);
}

const oldPrincipal = await rows("SELECT user_id, display_name, created_at, last_seen_at FROM identity_principal WHERE user_id = ?", [OLD]);
const newPrincipal = await rows("SELECT user_id, display_name, created_at, last_seen_at FROM identity_principal WHERE user_id = ?", [NEW]);
if (oldPrincipal.length !== 1) throw new Error("original principal 18305 must exist exactly once");
if (newPrincipal.length === 0) {
  const remaining = await rows("SELECT count(*) AS n FROM identity_credential_fingerprint WHERE user_id = ?", [NEW]);
  console.log(JSON.stringify({ mode: APPLY ? "apply" : "dry-run", alreadyMerged: true, remainingOnReplacement: Number(remaining[0]?.n ?? 0) }));
  process.exit(0);
}
if (newPrincipal.length !== 1) throw new Error("replacement principal 36822 must exist exactly once");

const newCredentials = await rows("SELECT fingerprint, kind, user_id FROM identity_credential_fingerprint WHERE user_id = ?", [NEW]);
const conflict = await rows(
  "SELECT fingerprint, kind, user_id FROM identity_credential_fingerprint WHERE user_id = ? AND fingerprint IN (SELECT fingerprint FROM identity_credential_fingerprint WHERE user_id NOT IN (?, ?))",
  [NEW, OLD, NEW],
);
if (conflict.length) throw new Error(`credential belongs to another identity: ${JSON.stringify(conflict)}`);

// This identity was created by clearing app data and must own no content. Refuse if that changes.
const checks = [
  ["plans", "owner"], ["plan_votes", "voter"], ["comments", "author_id"], ["comment_likes", "voter"],
  ["community_posts", "author_id"], ["post_comments", "author_id"], ["post_likes", "actor"], ["post_boosts", "author_id"],
  ["shared_plans", "author_id"], ["shared_plan_votes", "voter"], ["shared_plan_comments", "author_id"],
  ["recommend_suggestions", "author_id"], ["recommend_votes", "voter"], ["description_fixes", "author_id"],
  ["description_fix_votes", "voter"], ["airport_entries", "author_id"], ["airport_votes", "voter"],
  ["airport_ratings", "voter"], ["crowd_airports", "author_id"], ["crowd_airport_pledges", "owner"],
  ["level_fixes", "author_id"], ["level_fix_ballots", "voter"], ["level_fix_votes", "voter"],
  ["package_additions", "author_id"], ["package_addition_votes", "voter"], ["package_votes", "voter"],
  ["sponsor_entries", "owner"], ["package_stamp_votes", "voter"], ["airport_tag_votes", "voter"],
  ["deletion_records", "owner"], ["favorite_apps", "user_id"], ["favorite_airports", "user_id"],
  ["favorite_items", "user_id"], ["identity_follow", "follower"], ["identity_follow", "followee"],
  ["identity_recovery_code", "user_id"], ["identity_recovery_code_legacy", "user_id"], ["identity_ban", "user_id"],
  ["inbox_seen", "user_id"], ["title_grant", "owner"], ["points_ledger", "user_id"], ["points_checkins", "user_id"],
  ["point_offers", "seller_id"], ["point_orders", "buyer"], ["point_orders", "seller_id"],
  ["battery_reports", "user_id"], ["battery_report_device_details", "user_id"],
  ["content_deletions", "author_id"], ["content_edits", "author_id"], ["conversations", "created_by"],
  ["conversation_members", "member"], ["messages", "sender"], ["messages", "pinned_by"], ["message_hidden", "owner"],
  ["group_rename_log", "member"], ["group_avatar_log", "member"], ["chat_ai_jobs", "asked_by"],
  ["identity_principal_alias", "real_user_id"],
];
const owned = [];
for (const [table, col] of checks) {
  const [row] = await rows(`SELECT count(*) AS n FROM ${table} WHERE ${col} = ?`, [NEW]);
  if (Number(row?.n ?? 0) !== 0) owned.push(`${table}.${col}=${row?.n}`);
}
if (owned.length) throw new Error(`replacement identity owns content: ${owned.join(", ")}`);

const oldMeta = await rows("SELECT * FROM identity_device_meta WHERE user_id = ?", [OLD]);
const newMeta = await rows("SELECT * FROM identity_device_meta WHERE user_id = ?", [NEW]);
const oldProfile = await rows("SELECT * FROM identity_profile WHERE user_id = ?", [OLD]);
const newProfile = await rows("SELECT * FROM identity_profile WHERE user_id = ?", [NEW]);
const oldPublic = await rows("SELECT * FROM identity_public_device WHERE user_id = ?", [OLD]);
const newPublic = await rows("SELECT * FROM identity_public_device WHERE user_id = ?", [NEW]);
if (oldMeta.length !== 1 || newMeta.length !== 1 || oldProfile.length !== 1 || newProfile.length !== 1 || oldPublic.length !== 1 || newPublic.length !== 1) {
  throw new Error("expected one row in each profile/device table for both accounts");
}

const now = new Date().toISOString();
// D1 的若干设备/档案/版本表 CHECK 要求 27 位微秒时间戳；凭据表与 principal 要求 24 位毫秒。
const nowMicros = now.replace(/Z$/, "000Z");
const statements = [
  ["UPDATE identity_credential_fingerprint SET user_id = ?, last_seen_at = ? WHERE user_id = ?", [OLD, now, NEW]],
  ["UPDATE identity_device_meta SET rom = ?, rom_version = ?, rom_build = ?, ip_region = ?, market_name = ?, updated_at = ? WHERE user_id = ?", [newMeta[0].rom || "", Number(newMeta[0].rom_version || 0), newMeta[0].rom_build || "", newMeta[0].ip_region || "", newMeta[0].market_name || "", nowMicros, OLD]],
  ["UPDATE identity_profile SET model = ?, codename = ?, updated_at = ? WHERE user_id = ?", [newProfile[0].model || "", newProfile[0].codename || "", nowMicros, OLD]],
  ["UPDATE identity_public_device SET android_id = ?, device_key_short = ?, updated_at = ? WHERE user_id = ?", [newPublic[0].android_id || "", newPublic[0].device_key_short || "", nowMicros, OLD]],
  ["INSERT INTO identity_app_version (user_id, app_version, updated_at, app_channel, app_build) SELECT ?, app_version, ?, app_channel, app_build FROM identity_app_version WHERE user_id = ? ON CONFLICT(user_id) DO UPDATE SET app_version = excluded.app_version, updated_at = excluded.updated_at, app_channel = excluded.app_channel, app_build = excluded.app_build", [OLD, nowMicros, NEW]],
  ["UPDATE identity_principal SET last_seen_at = ? WHERE user_id = ?", [now, OLD]],
  ["DELETE FROM identity_credential_fingerprint WHERE user_id = ?", [NEW]],
  ["DELETE FROM identity_profile_extra WHERE user_id = ?", [NEW]],
  ["DELETE FROM identity_app_version WHERE user_id = ?", [NEW]],
  ["DELETE FROM identity_device_meta WHERE user_id = ?", [NEW]],
  ["DELETE FROM identity_profile WHERE user_id = ?", [NEW]],
  ["DELETE FROM identity_public_device WHERE user_id = ?", [NEW]],
  ["DELETE FROM identity_principal WHERE user_id = ?", [NEW]],
];

console.log(JSON.stringify({
  mode: APPLY ? "apply" : "dry-run",
  old: oldPrincipal[0].user_id,
  replacement: newPrincipal[0].user_id,
  credentialsToMove: newCredentials.length,
  oldMeta: oldMeta[0],
  replacementMeta: newMeta[0],
  oldPublic: oldPublic[0],
  replacementPublic: newPublic[0],
}, null, 2));

if (!APPLY) process.exit(0);

let changedRows = 0;
for (const [sql, params] of statements) changedRows += await run(sql, params);
const remaining = await rows("SELECT count(*) AS n FROM identity_credential_fingerprint WHERE user_id = ?", [NEW]);
const attached = await rows("SELECT count(*) AS n FROM identity_credential_fingerprint WHERE user_id = ?", [OLD]);
console.log(JSON.stringify({ applied: true, statements: statements.length, changedRows, remainingOnReplacement: Number(remaining[0]?.n ?? 0), attachedToOriginal: Number(attached[0]?.n ?? 0) }, null, 2));
