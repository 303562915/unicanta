// Private identity half on the edge.
//
// The old identity is two things: a random 32-hex token the phone keeps (DeviceIdentity.kt) and a
// device key it computes from ANDROID_ID + build fingerprint. Supabase stores both in the clear and
// answers `identity_bind` / `private.identity_of` from them. D1 must never do that: the projection
// it will eventually serve is public, and a leaked token is the account. So the only thing that
// crosses into D1 is an HMAC-SHA-256 fingerprint keyed by a Worker secret, and the only thing that
// comes back out is a user id plus a display name.
//
// The internal routes stay behind `SYNC_SECRET`; `identityBindPublic` / `identityResolvePublic` are the
// same handlers for the phone itself, guarded by a per-IP budget and the ban list instead of a shared
// secret (Supabase answers 402 for the whole data plane, so `public.identity_bind` is gone and the
// phone has to come here).
//
// Identity is D1-only now: no Supabase mirror is attempted on bind. The plaintext token only ever
// lives in that request's memory: it is never stored in D1 and never logged.
//
// The three operations are idempotent: `hmacFingerprint` is a pure function of (secret, kind, value),
// `resolveIdentity` only reads, and `identityBind` writes with `ON CONFLICT ... DO NOTHING` and then
// re-reads the winner, so a repeated call cannot create a second row or a second user id.

import { syncIdentityDeviceMeta } from "./identity-device-meta.js";
import { syncIdentityAppVersion } from "./identity-app-version.js";

/** Supabase refuses tokens shorter than 8 (`identity_bind`, `user_login`, `identity_code_set`). */
export const TOKEN_MIN_LENGTH = 8;
/** Supabase stores `left(p_token, 120)`; hashing more than that would split one identity in two. */
export const TOKEN_STORED_LENGTH = 120;
/** Supabase stores `left(btrim(p_device_key), 128)`. */
export const DEVICE_KEY_STORED_LENGTH = 128;
/** A recovery code is user-chosen; Supabase only requires 8. The cap keeps a paste bounded. */
export const RECOVERY_CODE_STORED_LENGTH = 200;
/** Same floor as `SYNC_SECRET`: a short HMAC key is a guessable HMAC key. */
export const IDENTITY_SECRET_MIN_LENGTH = 32;
/** How many fingerprint hex characters the derived shadow user id is built from. */
export const DERIVED_ID_HEX_LENGTH = 12;
const MAX_BODY_BYTES = 8 * 1024;

const INTERNAL_BIND_KEYS = new Set(["token", "deviceKey"]);
// 公开 bind 额外收客户端的设备字段（0045 持续同步）；内部 bind 的契约保持原样。
const PUBLIC_BIND_KEYS = new Set([
  ...INTERNAL_BIND_KEYS,
  "model",
  "codename",
  "brand",
  "rom",
  "rom_version",
  "rom_build",
  "market_name",
  "romVersion",
  "romBuild",
  "marketName",
  "app_version",
  "appVersion",
  "p_app_version",
  "app_channel",
  "appChannel",
  "p_app_channel",
  "app_build",
  "appBuild",
  "p_app_build",
  // 主页公开的 ANDROID_ID（旧 user_profile 同口径）；只随公开 bind 接收。
  "android_id",
  "androidId",
  "p_android_id",
]);

const KIND_LENGTHS = new Map([
  ["token", TOKEN_STORED_LENGTH],
  ["device_key", DEVICE_KEY_STORED_LENGTH],
  ["recovery", RECOVERY_CODE_STORED_LENGTH],
]);

const FINGERPRINT_SELECT_SQL = `
  SELECT fingerprint, user_id, kind FROM identity_credential_fingerprint WHERE fingerprint = ?
`;
const FINGERPRINT_INSERT_SQL = `
  INSERT INTO identity_credential_fingerprint (fingerprint, user_id, kind, created_at, last_seen_at)
  VALUES (?, ?, ?, ?, ?)
  ON CONFLICT(fingerprint) DO NOTHING
`;
const FINGERPRINT_TOUCH_SQL = `
  UPDATE identity_credential_fingerprint SET last_seen_at = ? WHERE fingerprint = ?
`;
// 「把已经绑过的 token 改指到另一个 principal」。只有恢复码那条路用它（0026）：口令是用户自己设的
// 那把钥匙，认出来就等于本人，而这台新机的 token 此前已经绑在派生影子号上了。
// `WHERE kind = 'token'` 是硬条件：这条语句永远不该把一条 device_key 行当成 token 挪走。
const FINGERPRINT_MOVE_SQL = `
  UPDATE identity_credential_fingerprint
     SET user_id = ?1, last_seen_at = ?2
   WHERE fingerprint = ?3 AND kind = 'token'
     AND NOT EXISTS (
       SELECT 1 FROM identity_principal_alias a
        WHERE a.fingerprint = ?3 AND a.real_user_id <> CAST(?1 AS INTEGER)
     )
`;
const DEVICE_KEY_MOVE_SQL = `
  UPDATE identity_credential_fingerprint SET user_id = ?, last_seen_at = ?
   WHERE fingerprint = ? AND kind = 'device_key'
`;
const OTHER_CREDENTIAL_SELECT_SQL = `
  SELECT 1 AS present FROM identity_credential_fingerprint
   WHERE user_id = ? AND kind = ? LIMIT 1
`;
const RECOVERY_SELECT_SQL = `
  SELECT 1 AS present FROM identity_recovery_code WHERE user_id = ? LIMIT 1
`;
const DEVICE_TOKEN_REPAIR_SQL = `
  UPDATE identity_credential_fingerprint SET user_id = ?, last_seen_at = ?
   WHERE fingerprint = ? AND kind = 'token' AND user_id = ?
`;
const PRINCIPAL_SELECT_SQL = `
  SELECT user_id, display_name, created_at FROM identity_principal WHERE user_id = ?
`;
const PRINCIPAL_INSERT_SQL = `
  INSERT INTO identity_principal (user_id, display_name, created_at, last_seen_at)
  VALUES (?, ?, ?, ?)
  ON CONFLICT(user_id) DO NOTHING
`;
const PRINCIPAL_TOUCH_SQL = `
  UPDATE identity_principal SET last_seen_at = ? WHERE user_id = ?
`;
const TOKEN_OWNER_SQL = `
  SELECT fingerprint FROM identity_credential_fingerprint
   WHERE user_id = ? AND kind = 'token' LIMIT 1
`;
const RESOLVE_SQL = `
  SELECT f.user_id AS user_id, coalesce(p.display_name, '') AS display_name
    FROM identity_credential_fingerprint f
    LEFT JOIN identity_principal p ON p.user_id = f.user_id
   WHERE f.fingerprint = ? AND f.kind = 'token'
`;
// Token fingerprint -> the real Supabase `canta_users.id` (migration 0008). No row means the real id
// is unknown and the caller must fall back to `deriveUserId`.
const ALIAS_SELECT_SQL = `
  SELECT real_user_id FROM identity_principal_alias WHERE fingerprint = ?
`;
const ALIAS_BY_USER_SQL = `
  SELECT 1 AS present FROM identity_principal_alias WHERE real_user_id = ? LIMIT 1
`;
// 新身份的短号分配：单行计数器原子自增，返回自增前的值。迁移 0075 建表并把起点放在
// 现有短号 / Supabase 真号最大值之后；表还没应用时 allocateUserId 退回旧派生号，保持兼容。
const ALLOCATE_USER_ID_SQL = `
  UPDATE identity_id_seq
     SET next_value = next_value + 1
   WHERE singleton = 1
  RETURNING next_value - 1 AS user_id
`;
// `identity_ban` is the ban list; keyed by user id, so it is only answerable once the resolved id is
// the real one (alias hit) or a shadow id that was banned explicitly.
const BAN_SELECT_SQL = `
  SELECT user_id FROM identity_ban WHERE user_id = ?
`;
// 0005 的 `identity_ban` 只认 user_id，而 Supabase 的封禁可以只填 token / device_key。0021 是那一半的
// 落点：按凭据指纹记，主键等值查（没有别的访问路径，所以不扫表）。
const BAN_FINGERPRINT_SELECT_SQL = `
  SELECT kind, reason, created_at FROM identity_ban_fingerprint WHERE fingerprint = ?
`;
// Public-route budget: 30 requests per minute per IP per bucket. `write_throttle` comes from
// migrations/0007; the UPSERT is the same one `comment-write.js` runs, fixed window aligned to 60 s.
const PUBLIC_WINDOW_SECONDS = 60;
const PUBLIC_QUOTA = 30;
const PUBLIC_THROTTLE_SQL = `
  INSERT INTO write_throttle (bucket, key, window_start, count)
  VALUES (?, ?, ?, 1)
  ON CONFLICT(bucket, key) DO UPDATE SET
    count = CASE WHEN write_throttle.window_start = excluded.window_start
                 THEN write_throttle.count + 1 ELSE 1 END,
    window_start = excluded.window_start
  RETURNING count
`;

/** No usable `IDENTITY_HMAC_SECRET`. Every identity route must answer 503 and do nothing else. */
export class IdentityNotConfiguredError extends Error {
  constructor() {
    super("identity_not_configured");
    this.name = "IdentityNotConfiguredError";
    this.code = "identity_not_configured";
  }
}

function replyJson(value, status, headers = {}) {
  return new Response(value === null ? null : JSON.stringify(value), {
    status,
    headers: {
      "Cache-Control": "no-store",
      "Content-Type": "application/json; charset=utf-8",
      "X-Content-Type-Options": "nosniff",
      ...headers,
    },
  });
}

function hasD1(env) {
  return Boolean(env) && typeof env.DB?.prepare === "function" && typeof env.DB?.batch === "function";
}

/**
 * Whether the HMAC key is usable at all.
 *
 * Missing, empty, non-string or shorter than IDENTITY_SECRET_MIN_LENGTH all count as unconfigured.
 * There is deliberately no fallback: an empty key would still produce a stable "fingerprint" that
 * anybody can compute, which is strictly worse than failing closed.
 */
export function identityConfigured(env) {
  const secret = env?.IDENTITY_HMAC_SECRET;
  return typeof secret === "string" && secret.length >= IDENTITY_SECRET_MIN_LENGTH;
}

function secretOf(env) {
  if (!identityConfigured(env)) throw new IdentityNotConfiguredError();
  return env.IDENTITY_HMAC_SECRET;
}

/**
 * HMAC-SHA-256(secret, "<kind>\u0000<trimmed value>") as 64 lowercase hex characters.
 *
 * The value is trimmed and capped per kind before hashing, mirroring the truncation Supabase applies
 * when it stores the credential. The kind is part of the message, so the same string used as a token
 * and as a device key produces two unrelated digests (no cross-kind lookup).
 *
 * Throws IdentityNotConfiguredError when the secret is unusable — never hashes with an empty key.
 */
export async function hmacFingerprint(secret, kind, value) {
  if (typeof secret !== "string" || secret.length < IDENTITY_SECRET_MIN_LENGTH) {
    throw new IdentityNotConfiguredError();
  }
  const limit = KIND_LENGTHS.get(kind);
  if (!limit) throw new TypeError(`unknown credential kind: ${String(kind)}`);

  const trimmed = String(value ?? "").trim().slice(0, limit);
  const encoder = new TextEncoder();
  const key = await crypto.subtle.importKey(
    "raw",
    encoder.encode(secret),
    { name: "HMAC", hash: "SHA-256" },
    false,
    ["sign"],
  );
  const signature = await crypto.subtle.sign("HMAC", key, encoder.encode(`${kind}\u0000${trimmed}`));
  return Array.from(new Uint8Array(signature), (byte) => byte.toString(16).padStart(2, "0")).join("");
}

/**
 * The shadow user id for a token fingerprint: the first 12 hex characters read as a number.
 *
 * This exists only so the shadow table has a stable key without inventing a second sequence and
 * without rewriting any Supabase id. It is 48 bits, so two different tokens could in principle land
 * on the same id; `identityBind` refuses that case (409) instead of silently merging two people.
 * It is the *fallback*: an imported identity answers from `identity_principal_alias` instead, so the
 * id keeps matching `canta_users.id` on both sides. Deleting this would strand every identity that
 * was never imported (a fresh install), which is why it stays.
 */
export function deriveUserId(fingerprint) {
  if (typeof fingerprint !== "string" || !/^[0-9a-f]{64}$/.test(fingerprint)) return "";
  const head = fingerprint.slice(0, DERIVED_ID_HEX_LENGTH);
  const value = BigInt(`0x${head}`);
  // "0" is not a user id anywhere in this system (Supabase starts at 10000), and the STRICT CHECK
  // wants at least one digit. The odds are 2^-48; this is just so the row is always representable.
  return (value === 0n ? 1n : value).toString(10);
}

/**
 * Allocate a short sequential user id for a new CF-side identity.
 *
 * `identity_id_seq` is created by migration 0075. If it is not present yet (older D1 or the
 * FakeD1 doubles in unit tests), fall back to the deterministic derived id so the existing shadow
 * rows remain addressable. Production has the table, so new accounts get the next short number.
 */
export async function allocateUserId(env, fingerprint = "") {
  try {
    const row = await env.DB.prepare(ALLOCATE_USER_ID_SQL).first();
    if (row && row.user_id !== undefined && row.user_id !== null) return String(row.user_id);
  } catch {
    // Table not applied yet: keep the old fallback.
  }
  return typeof fingerprint === "string" ? deriveUserId(fingerprint) : "";
}

function credentialFromRequest(request) {
  const authorization = request.headers.get("Authorization") ?? "";
  const bearer = /^Bearer\s+([^\s]+)$/i.exec(authorization.trim());
  if (bearer) return bearer[1];
  const header = request.headers.get("X-Canta-Token");
  return typeof header === "string" ? header.trim() : "";
}

async function constantTimeSecretEqual(left, right) {
  const encoder = new TextEncoder();
  const [leftDigest, rightDigest] = await Promise.all([
    crypto.subtle.digest("SHA-256", encoder.encode(left)),
    crypto.subtle.digest("SHA-256", encoder.encode(right)),
  ]);
  const a = new Uint8Array(leftDigest);
  const b = new Uint8Array(rightDigest);
  let difference = 0;
  for (let index = 0; index < a.length; index += 1) difference |= a[index] ^ b[index];
  return difference === 0 && left.length === right.length;
}

/**
 * The same service gate as `POST /internal/v1/comment-events`: `SYNC_SECRET` plus a matching
 * `X-Comment-Sync-Secret` header. These routes are for service callers only; nothing reachable from
 * a client app and nothing under `/api/v1/*`.
 */
async function serviceAuthorized(request, env) {
  const configured = env?.SYNC_SECRET;
  const supplied = request.headers.get("X-Comment-Sync-Secret");
  if (typeof configured !== "string" || configured.length < 32) return false;
  if (typeof supplied !== "string" || supplied.length < 32) return false;
  return constantTimeSecretEqual(supplied, configured);
}

async function readJson(request) {
  const bytes = new Uint8Array(await request.arrayBuffer());
  if (bytes.byteLength > MAX_BODY_BYTES) return { tooLarge: true };
  try {
    return { value: JSON.parse(new TextDecoder().decode(bytes)) };
  } catch {
    return { invalid: true };
  }
}

/** 导出给 `identity-code.js`：恢复码那条路的回包形状自己定，但名字的读法只能有一份。 */
export async function displayNameOf(env, userId) {
  const row = await env.DB.prepare(PRINCIPAL_SELECT_SQL).bind(userId).first();
  return row?.display_name ?? "";
}

/** Whether this id is a real imported one. Answers the `derived` flag; a read, never a write. */
export async function aliasPresent(env, userId) {
  try {
    const row = await env.DB.prepare(ALIAS_BY_USER_SQL).bind(userId).first();
    return Boolean(row);
  } catch {
    // 0008 not applied: nothing is aliased, so every id is a derived one.
    return false;
  }
}

/**
 * Whether `identity_ban` holds this id.
 *
 * The ban list is keyed by the *real* user id, which is why the alias table matters for it too: a
 * banned person is only recognised once their token maps to a real id. A shadow (derived) id can be
 * banned as well, for an identity that only ever existed on this side.
 */
export async function bannedUserId(env, userId) {
  const row = await env.DB.prepare(BAN_SELECT_SQL).bind(userId).first();
  return Boolean(row);
}

/**
 * 命中 `identity_ban_fingerprint` 的那一行（0021），没有就 null。
 *
 * 为什么按指纹判：Supabase 一行封禁可以只填 token 或 device_key，而 `identity_ban` 只认 user_id。
 * 只按号判的话那类封禁在边缘完全无效，被封的人换个 token 重装就能拿到新身份；指纹是这两个凭据在
 * D1 里唯一的形状，所以命中判的就是这张表。每个指纹各查一次主键等值。
 *
 * 表不存在（0021 没应用）或查询报错一律当「没被封」：这条判断是新增的收紧，一次迁移没跑不该把
 * 整条身份路径变成 503（那等于全员登不上，比漏放一个封禁糟得多）。
 *
 * 导出给 `account-write.js` 的 ban-status 用：同一个判读口径只能有一份。
 */
export async function bannedFingerprint(env, fingerprints) {
  try {
    for (const fingerprint of fingerprints) {
      if (!fingerprint) continue;
      const row = await env.DB.prepare(BAN_FINGERPRINT_SELECT_SQL).bind(fingerprint).first();
      if (row) return row;
    }
    return null;
  } catch {
    return null;
  }
}

/**
 * The one success answer both bind routes use: `{ userId, displayName, source, via, derived }`.
 *
 * A banned id answers `403 {"error":"banned"}` here, so every path — token, fresh device, device
 * winner, race loser — is gated in one place.
 *
 * `tokenAdopted` is only present on the "device already bound" path, where it says whether this
 * request's token now resolves to the answered principal. Other paths keep the older, smaller shape
 * so a client that predates the field sees exactly what it used to.
 */
async function answerIdentity(env, userId, via, derived, tokenAdopted) {
  if (await bannedUserId(env, userId)) return replyJson({ error: "banned" }, 403);
  const body = { userId, displayName: await displayNameOf(env, userId), source: "cloudflare", via, derived };
  if (tokenAdopted !== undefined) body.tokenAdopted = tokenAdopted;
  return replyJson(body, 200);
}

/**
 * Point this token fingerprint at `userId` — but never move one that is already bound.
 *
 * Returns true when the token is (now) resolvable as this principal, including the "it already was"
 * case, which is what makes a repeated bind report `changes=0` instead of erroring. Returns false when
 * the fingerprint already belongs to someone else: a device must not steal a credential, because that
 * would silently move a person's whole account onto this phone.
 *
 * `created_at` / `last_seen_at` are the 24-character form 0005 CHECKs (`…sssZ`, exactly what
 * `Date.now()` -> `toISOString()` produces) — not the 27-digit microsecond form `comments` uses.
 *
 * 恢复码与邮箱密码找回都要把当前 token 挂到已有 principal 上，这段逻辑只能有一份 —— 尤其是
 * 「不许抢别人凭据」与「回读才知道谁赢了」这两条。普通 bind 仍不允许 move。
 */
export async function adoptToken(env, { fingerprint, userId, now, move = false }) {
  const existing = await env.DB.prepare(FINGERPRINT_SELECT_SQL).bind(fingerprint).first();
  if (existing) {
    if (existing.kind !== "token") return false;
    if (existing.user_id === userId) return true;
    // 已经挂在**别的** principal 上。bind 那条路只回 false（一根凭据不许被偷走）；
    // 恢复码或邮箱密码登录已经证明了账号归属，而这台新机的 token 此前
    // 绑在派生影子号上，不改指的话「换机找回」等于认回一个自己都拿不到的号。
    if (!move) return false;
    // Imported principals keep their original token mapping. Moving such a token during a
    // recovery/email login would detach the imported account from its own credential.
    try {
      const aliased = await env.DB.prepare(ALIAS_SELECT_SQL).bind(fingerprint).first();
      if (aliased?.real_user_id) return false;
    } catch {
      // Older D1 schemas may not have the alias table; continue with the normal ownership guard.
    }
    await env.DB.prepare(FINGERPRINT_MOVE_SQL).bind(userId, now, fingerprint).run();
    const moved = await env.DB.prepare(FINGERPRINT_SELECT_SQL).bind(fingerprint).first();
    return Boolean(moved) && moved.kind === "token" && moved.user_id === userId;
  }
  await env.DB.prepare(FINGERPRINT_INSERT_SQL).bind(fingerprint, userId, "token", now, now).run();
  // `ON CONFLICT(fingerprint) DO NOTHING` says nothing about who won a race, so re-read and answer
  // from the stored row: if another principal claimed it first, this bind adopted nothing.
  const written = await env.DB.prepare(FINGERPRINT_SELECT_SQL).bind(fingerprint).first();
  return Boolean(written) && written.kind === "token" && written.user_id === userId;
}

export async function adoptDeviceKey(env, { fingerprint, userId, now }) {
  const existing = await env.DB.prepare(FINGERPRINT_SELECT_SQL).bind(fingerprint).first();
  if (existing) {
    if (existing.kind !== "device_key") return false;
    if (String(existing.user_id) !== String(userId)) {
      await env.DB.prepare(DEVICE_KEY_MOVE_SQL).bind(String(userId), now, fingerprint).run();
    } else {
      await touch(env, { fingerprint, userId: String(userId), now });
    }
    const moved = await env.DB.prepare(FINGERPRINT_SELECT_SQL).bind(fingerprint).first();
    return Boolean(moved) && moved.kind === "device_key" && String(moved.user_id) === String(userId);
  }
  await env.DB.prepare(FINGERPRINT_INSERT_SQL)
    .bind(fingerprint, String(userId), "device_key", now, now)
    .run();
  const written = await env.DB.prepare(FINGERPRINT_SELECT_SQL).bind(fingerprint).first();
  return Boolean(written) && written.kind === "device_key" && String(written.user_id) === String(userId);
}

/**
 * 修掉清数据/重装留下的「设备键是旧号，token 却被绑到新号」的裂开状态。
 *
 * 只处理能证明是自动建出来的临时号：它比设备号晚建、没有设备键、没有恢复码、名字为空或与设备号
 * 同名。满足这些条件时把 token 挪回设备号，并把聊天域里挂在临时号上的行一并迁移；临时号本身和
 * 其他业务数据保留，不做整号删除。锁、恢复码、或名字不同的账号不碰，避免把另一个真实账号抢过来。
 */
async function repairDeviceTokenDuplicate(env, { fingerprint, userId, now }) {
  try {
    const tokenRow = await env.DB.prepare(FINGERPRINT_SELECT_SQL).bind(fingerprint).first();
    if (!tokenRow || tokenRow.kind !== "token" || String(tokenRow.user_id) === String(userId)) return false;
    const duplicateId = String(tokenRow.user_id);
    const targetId = String(userId);
    const [duplicate, target] = await Promise.all([
      env.DB.prepare(PRINCIPAL_SELECT_SQL).bind(duplicateId).first(),
      env.DB.prepare(PRINCIPAL_SELECT_SQL).bind(targetId).first(),
    ]);
    if (!duplicate || !target) return false;
    if (!(String(duplicate.created_at ?? "") > String(target.created_at ?? ""))) return false;
    const duplicateName = String(duplicate.display_name ?? "").trim();
    const targetName = String(target.display_name ?? "").trim();
    if (duplicateName !== "" && duplicateName !== targetName) return false;
    if (await env.DB.prepare(OTHER_CREDENTIAL_SELECT_SQL).bind(duplicateId, "device_key").first()) return false;
    if (await env.DB.prepare(RECOVERY_SELECT_SQL).bind(duplicateId).first()) return false;
    if (await bannedUserId(env, duplicateId)) return false;

    const quote = (value) => `"${value}"`;
    const duplicateMention = quote(duplicateId);
    const targetMention = quote(targetId);
    const statements = [
      // 群成员：先复制临时号的状态，再删除临时号的成员行（目标号已有的行保持不动）。
      env.DB.prepare(
        `INSERT OR IGNORE INTO conversation_members
           (conversation_id, member, member_name, joined_at, last_read_at, pinned_at, muted, nickname, folded, typing_at)
         SELECT conversation_id, ?1, member_name, joined_at, last_read_at, pinned_at, muted, nickname, folded, typing_at
           FROM conversation_members WHERE member = ?2`,
      ).bind(targetId, duplicateId),
      env.DB.prepare("DELETE FROM conversation_members WHERE member = ?1").bind(duplicateId),
      // 消息作者、置顶人、@ 名单全部改挂到旧号上，历史消息不丢。
      env.DB.prepare("UPDATE messages SET sender = ?1 WHERE sender = ?2").bind(targetId, duplicateId),
      env.DB.prepare("UPDATE messages SET pinned_by = ?1 WHERE pinned_by = ?2").bind(targetId, duplicateId),
      env.DB.prepare(
        "UPDATE messages SET mentions_json = replace(mentions_json, ?1, ?2) WHERE mentions_json LIKE ?3",
      ).bind(duplicateMention, targetMention, `%${duplicateMention}%`),
      env.DB.prepare(
        `INSERT OR IGNORE INTO message_hidden (message_id, owner, created_at)
         SELECT message_id, ?1, created_at FROM message_hidden WHERE owner = ?2`,
      ).bind(targetId, duplicateId),
      env.DB.prepare("DELETE FROM message_hidden WHERE owner = ?1").bind(duplicateId),
      env.DB.prepare("UPDATE conversations SET created_by = ?1 WHERE created_by = ?2").bind(targetId, duplicateId),
      env.DB.prepare("UPDATE group_rename_log SET member = ?1 WHERE member = ?2").bind(targetId, duplicateId),
      env.DB.prepare("UPDATE group_avatar_log SET member = ?1 WHERE member = ?2").bind(targetId, duplicateId),
      env.DB.prepare("UPDATE chat_ai_jobs SET asked_by = ?1 WHERE asked_by = ?2").bind(targetId, duplicateId),
      // 同一批里把 token 指向旧号；D1 batch 原子执行，不会出现「消息搬了、token 还没搬」的中间态。
      env.DB.prepare(DEVICE_TOKEN_REPAIR_SQL).bind(targetId, now, fingerprint, duplicateId),
      env.DB.prepare("UPDATE identity_principal SET last_seen_at = ?1 WHERE user_id = ?2").bind(now, targetId),
    ];
    await env.DB.batch(statements);
    const moved = await env.DB.prepare(FINGERPRINT_SELECT_SQL).bind(fingerprint).first();
    return Boolean(moved) && moved.kind === "token" && String(moved.user_id) === targetId;
  } catch {
    return false;
  }
}

/** Same order as the comment routes: `CF-Connecting-IP`, then the first `x-forwarded-for` hop. */
function clientIp(request) {
  const direct = request.headers.get("CF-Connecting-IP");
  if (typeof direct === "string" && direct.trim().length > 0) return direct.trim();
  const forwarded = (request.headers.get("x-forwarded-for") ?? "").split(",")[0].trim();
  return forwarded.length > 0 ? forwarded : "unknown";
}

/**
 * Per-IP budget for the public identity routes, in the table 0007 already introduced.
 *
 * Returns the seconds to wait when the caller is over budget, 0 otherwise. Shares one bucket per
 * route so a caller cannot spend the bind budget on resolve.
 *
 * A missing/failing counter answers 0 (allow) on purpose: while Supabase is 402 this route is the
 * only way a phone can get an identity, and a throttle-table error must not turn into a total
 * identity outage. The 30/minute cap is load protection, not authentication — the token itself is
 * 128 bits of randomness and cannot be brute-forced through this endpoint anyway.
 */
async function publicThrottle(env, bucket, request) {
  if (!hasD1(env)) return 0;
  const key = `ip:${clientIp(request)}`;
  const windowStart = Math.floor(Date.now() / 1000 / PUBLIC_WINDOW_SECONDS) * PUBLIC_WINDOW_SECONDS;
  try {
    const row = await env.DB.prepare(PUBLIC_THROTTLE_SQL).bind(bucket, key, windowStart).first();
    const count = Number(row?.count ?? 0);
    if (count <= PUBLIC_QUOTA) return 0;
    return Math.max(1, windowStart + PUBLIC_WINDOW_SECONDS - Math.floor(Date.now() / 1000));
  } catch {
    return 0;
  }
}

async function touch(env, { fingerprint, userId, now }) {
  if (fingerprint) await env.DB.prepare(FINGERPRINT_TOUCH_SQL).bind(now, fingerprint).run();
  if (userId) await env.DB.prepare(PRINCIPAL_TOUCH_SQL).bind(now, userId).run();
}

/** The rows for one identity, written in one D1 batch so a principal never half-exists. */
function bindStatements(env, { userId, fingerprint, now }) {
  return [
    env.DB.prepare(PRINCIPAL_INSERT_SQL).bind(userId, "", now, now),
    env.DB.prepare(FINGERPRINT_INSERT_SQL).bind(fingerprint, userId, "token", now, now),
  ];
}

/**
 * Which identity this request speaks for, or null when the credential is unknown.
 *
 * Reads `Authorization: Bearer <token>` (falling back to `X-Canta-Token`), hashes it, and looks the
 * fingerprint up as a `token`. A token shorter than 8 characters cannot be one we issued, so it is
 * "unknown" rather than an error — the same answer `private.identity_of` gives. A known token with
 * no principal row still resolves: the fingerprint row is the binding.
 *
 * Throws IdentityNotConfiguredError when the secret is missing. There is no fallback path that
 * answers "unknown" for a misconfigured Worker, because a caller cannot tell that apart from a
 * genuinely unknown token.
 */
export async function resolveIdentity(request, env) {
  const secret = secretOf(env);
  if (!hasD1(env)) return null;

  const token = credentialFromRequest(request);
  if (token.length < TOKEN_MIN_LENGTH) return null;

  const fingerprint = await hmacFingerprint(secret, "token", token);
  const row = await env.DB.prepare(RESOLVE_SQL).bind(fingerprint).first();
  if (!row) return null;
  return { userId: row.user_id, displayName: row.display_name ?? "" };
}

function randomDeviceId() {
  return Array.from(crypto.getRandomValues(new Uint8Array(16)), (byte) => byte.toString(16).padStart(2, "0")).join("");
}

/** Record one account/device association without persisting or returning any credential fingerprint. */
async function syncDeviceSession(env, { userId, deviceFingerprint, tokenFingerprint, payload, now }) {
  const owner = String(userId);
  if (!tokenFingerprint) return;
  const clean = (value, max) => {
    if (typeof value !== "string") return "";
    const text = value.trim();
    return text && text.toLowerCase() !== "unknown" ? text.slice(0, max) : "";
  };
  const model = clean(payload.model, 100);
  const rom = clean(payload.rom, 80);
  const romVersionValue = Number(payload.rom_version ?? payload.romVersion ?? 0);
  const romVersion = Number.isSafeInteger(romVersionValue) && romVersionValue > 0 ? romVersionValue : 0;
  const platform = clean(payload.platform ?? payload.client_platform, 40);
  const name = clean(payload.market_name ?? payload.marketName, 100)
    || model
    || clean(payload.brand, 80)
    || clean(payload.codename, 80)
    || (platform ? `Canta · ${platform}` : "Canta 设备");

  // A revoked or moved token must never be recreated by a stale bind that raced revocation. The
  // actual credential row is authoritative; the session index is only its private display mapping.
  const actualToken = await env.DB.prepare(
    "SELECT user_id FROM identity_credential_fingerprint WHERE fingerprint = ? AND kind = 'token'",
  ).bind(tokenFingerprint).first();
  if (!actualToken || String(actualToken.user_id) !== owner) return;
  if (deviceFingerprint) {
    const actualDevice = await env.DB.prepare(
      "SELECT user_id FROM identity_credential_fingerprint WHERE fingerprint = ? AND kind = 'device_key'",
    ).bind(deviceFingerprint).first();
    if (!actualDevice || String(actualDevice.user_id) !== owner) return;
  }

  const tokenMapping = await env.DB.prepare(
    "SELECT device_id, user_id FROM identity_device_session_credential WHERE fingerprint = ? AND kind = 'token'",
  ).bind(tokenFingerprint).first();
  if (tokenMapping && String(tokenMapping.user_id) !== owner) return;
  const deviceMapping = deviceFingerprint
    ? await env.DB.prepare(
        "SELECT device_id, user_id FROM identity_device_session_credential WHERE fingerprint = ? AND kind = 'device_key'",
      ).bind(deviceFingerprint).first()
    : null;
  if (deviceMapping && String(deviceMapping.user_id) !== owner) return;

  const ownedSession = async (deviceId) => deviceId && await env.DB.prepare(
    "SELECT 1 AS present FROM identity_device_session WHERE device_id = ? AND user_id = ?",
  ).bind(deviceId, owner).first();
  let deviceId = "";
  if (tokenMapping?.device_id && await ownedSession(tokenMapping.device_id)) deviceId = tokenMapping.device_id;
  if (!deviceId && deviceMapping?.device_id && await ownedSession(deviceMapping.device_id)) deviceId = deviceMapping.device_id;
  const fresh = !deviceId;
  if (fresh) deviceId = randomDeviceId();

  // One D1 batch is the ownership boundary: a concurrent revoke or a second bind cannot observe a
  // half-created session or move a credential between accounts. Stale mappings are removed only
  // when their session no longer exists; live mappings are left alone.
  const statements = [];
  const staleCleanup = (fingerprint, kind) => env.DB.prepare(
    `DELETE FROM identity_device_session_credential
      WHERE fingerprint = ? AND kind = ?
        AND NOT EXISTS (
          SELECT 1 FROM identity_device_session s
           WHERE s.device_id = identity_device_session_credential.device_id
             AND s.user_id = identity_device_session_credential.user_id
        )`,
  ).bind(fingerprint, kind);
  statements.push(staleCleanup(tokenFingerprint, "token"));
  if (deviceFingerprint) statements.push(staleCleanup(deviceFingerprint, "device_key"));

  if (fresh) {
    statements.push(env.DB.prepare(
      `INSERT INTO identity_device_session
         (device_id, user_id, device_name, model, rom, rom_version, platform, last_seen_at)
       SELECT ?, ?, ?, ?, ?, ?, ?, ?
        WHERE NOT EXISTS (
          SELECT 1 FROM identity_device_session_credential
           WHERE fingerprint = ? AND kind = 'token'
        )
          AND NOT EXISTS (
          SELECT 1 FROM identity_device_session_credential
           WHERE fingerprint = ? AND kind = 'device_key'
        )`,
    ).bind(
      deviceId, owner, name, model, rom, romVersion, platform, now,
      tokenFingerprint, deviceFingerprint ?? "",
    ));
  } else {
    statements.push(env.DB.prepare(
      `UPDATE identity_device_session
          SET device_name = ?, model = CASE WHEN ? <> '' THEN ? ELSE model END,
              rom = CASE WHEN ? <> '' THEN ? ELSE rom END,
              rom_version = CASE WHEN ? > 0 THEN ? ELSE rom_version END,
              platform = CASE WHEN ? <> '' THEN ? ELSE platform END,
              last_seen_at = ?
        WHERE device_id = ? AND user_id = ?`,
    ).bind(
      name, model, model, rom, rom, romVersion, romVersion, platform, platform, now,
      deviceId, owner,
    ));
  }

  if (deviceFingerprint) {
    statements.push(env.DB.prepare(
      `INSERT INTO identity_device_session_credential (fingerprint, kind, device_id, user_id)
       SELECT ?, 'device_key', ?, ?
        WHERE EXISTS (SELECT 1 FROM identity_device_session WHERE device_id = ? AND user_id = ?)
       ON CONFLICT(fingerprint) DO UPDATE SET device_id = excluded.device_id, user_id = excluded.user_id
        WHERE identity_device_session_credential.kind = 'device_key'
          AND identity_device_session_credential.user_id = excluded.user_id`,
    ).bind(deviceFingerprint, deviceId, owner, deviceId, owner));
  }
  statements.push(env.DB.prepare(
    `INSERT INTO identity_device_session_credential (fingerprint, kind, device_id, user_id)
     SELECT ?, 'token', ?, ?
      WHERE EXISTS (SELECT 1 FROM identity_device_session WHERE device_id = ? AND user_id = ?)
     ON CONFLICT(fingerprint) DO UPDATE SET device_id = excluded.device_id, user_id = excluded.user_id
      WHERE identity_device_session_credential.kind = 'token'
        AND identity_device_session_credential.user_id = excluded.user_id`,
  ).bind(tokenFingerprint, deviceId, owner, deviceId, owner));
  await env.DB.batch(statements);
  await forgetStaleSessionCredentials(env);
}

/** Remove session mappings whose real credential was revoked or changed owner. */
async function forgetStaleSessionCredentials(env) {
  try {
    await env.DB.prepare(
      `DELETE FROM identity_device_session_credential
        WHERE NOT EXISTS (
          SELECT 1 FROM identity_credential_fingerprint f
           WHERE f.fingerprint = identity_device_session_credential.fingerprint
             AND f.kind = identity_device_session_credential.kind
             AND f.user_id = identity_device_session_credential.user_id
        )`,
    ).run();
    await env.DB.prepare(
      `DELETE FROM identity_device_session
        WHERE NOT EXISTS (
          SELECT 1 FROM identity_device_session_credential c
           WHERE c.device_id = identity_device_session.device_id
             AND c.user_id = identity_device_session.user_id
        )`,
    ).run();
  } catch {
    // Session management is additive; a missing migration must not break login.
  }
}

/**
 * `POST /internal/v1/identity-bind` — body `{ "token": "...", "deviceKey": "..." }` (deviceKey
 * optional), both from the body, never from a query string.
 *
 * Semantics copied from `public.identity_bind` in `20261119110000_device_identity.sql`, minus
 * everything that returns a credential:
 *   * device key already bound -> the device decides who this is. The token in this request is then
 *     adopted into that principal (`tokenAdopted: true`) so it stays resolvable: the client keeps its
 *     own new token, and resolve only knows tokens, so dropping it here meant "who am I" was lost on
 *     the next launch. A token already bound to *another* principal is left where it is and the
 *     answer says `tokenAdopted: false` instead of silently moving someone's credential.
 *   * fresh device key -> bound to the fingerprint of the current token, then the identity is
 *     returned. Two installs racing: the insert that wins is what the loser re-reads, so both get
 *     the same answer.
 *   * no device key -> identify by token alone (web builds have no stable device value).
 *
 * One addition Supabase also had: a banned id answers `403 {"error":"banned"}` and no row is written,
 * so a banned device cannot acquire a fresh identity through either route.
 *
 * The response is `{ userId, displayName, source: "cloudflare", via, derived }` — plus `tokenAdopted`
 * on the device-hit path — and never contains the token, the device key, a fingerprint or a hash.
 * `source` tells the client this is a shadow identity that Supabase does not know about yet; `derived`
 * is `false` when `userId` is the real `canta_users.id` (aliased by the import) and `true` when it is
 * the shadow id `deriveUserId` produced. Nothing else about the id changes: an alias hit and an alias
 * miss both answer the same principal, one row per token either way.
 */
export async function identityBind(request, env) {
  return bindHandler(request, env, { allowHeaderCredential: false });
}

/**
 * `POST /api/v1/identity-bind` — the same bind, reachable without `SYNC_SECRET` because it is the
 * phone's own request. Supabase answers 402 for the whole data plane (egress quota), so
 * `public.identity_bind` is gone; this is the replacement path and it must not need a server secret.
 *
 * Differences from the internal route, and nothing else:
 *   * the token may also come from `Authorization: Bearer <token>` / `X-Canta-Token` (body `token`
 *     still wins), because a client may only send a header;
 *   * a per-`CF-Connecting-IP` budget of 30 requests per minute, shared with `identityResolvePublic`
 *     through `write_throttle` (the table 0007 introduced, same discipline as the comment writes);
 *   * a banned id answers `403 {"error":"banned"}` — `identity_ban` is the ban list, and this is the
 *     first route that actually enforces it on the identity path.
 *
 * Response shape (200): `{"userId":"<digits>","displayName":"<string>","source":"cloudflare",
 * "via":"token"|"device","derived":true|false}`.
 */
export async function identityBindPublic(request, env) {
  return bindHandler(request, env, { allowHeaderCredential: true });
}

async function bindHandler(request, env, { allowHeaderCredential }) {
  if (request.method !== "POST") {
    return replyJson({ error: "method_not_allowed" }, 405, { Allow: "POST" });
  }
  if (!allowHeaderCredential) {
    if (!(await serviceAuthorized(request, env))) return replyJson({ error: "unauthorized" }, 401);
  } else {
    // Before anything touches the token: this route has no shared secret, so the IP budget is the
    // only thing standing between the internet and the bind path.
    const retryAfter = await publicThrottle(env, "identity_bind", request);
    if (retryAfter > 0) {
      return replyJson({ error: "rate_limited", retryAfter }, 429, { "Retry-After": String(retryAfter) });
    }
  }
  if (!hasD1(env)) return replyJson({ error: "service_unavailable" }, 503);
  if (!identityConfigured(env)) return replyJson({ error: "identity_not_configured" }, 503);

  if (!request.headers.get("Content-Type")?.toLowerCase().startsWith("application/json")) {
    return replyJson({ error: "unsupported_media_type" }, 415);
  }

  const body = await readJson(request);
  if (body.tooLarge) return replyJson({ error: "payload_too_large" }, 413);
  if (body.invalid) return replyJson({ error: "invalid_json" }, 400);
  const payload = body.value;
  if (payload === null || typeof payload !== "object" || Array.isArray(payload)) {
    return replyJson({ error: "invalid_body" }, 400);
  }
  const keys = Object.keys(payload);
  const allowedKeys = allowHeaderCredential ? PUBLIC_BIND_KEYS : INTERNAL_BIND_KEYS;
  if (keys.some((key) => !allowedKeys.has(key))) {
    return replyJson({ error: "invalid_body" }, 400);
  }
  const bodyToken = typeof payload.token === "string" ? payload.token : "";
  // The internal route keeps its exact contract: a body without a string `token` is `invalid_body`.
  if (!allowHeaderCredential && typeof payload.token !== "string") {
    return replyJson({ error: "invalid_body" }, 400);
  }
  if (payload.deviceKey !== undefined && typeof payload.deviceKey !== "string") {
    return replyJson({ error: "invalid_body" }, 400);
  }

  // Body first, then the header, for the public route only.
  const token = (bodyToken.trim() || (allowHeaderCredential ? credentialFromRequest(request) : "")).trim();
  if (allowHeaderCredential && token === "") return replyJson({ error: "token_required" }, 400);
  if (token.length < TOKEN_MIN_LENGTH) return replyJson({ error: "token_too_short" }, 400);
  // Supabase trims and caps the device key; doing the same keeps "the same device" meaning the same
  // thing on both sides.
  const deviceKey = (payload.deviceKey ?? "").trim().slice(0, DEVICE_KEY_STORED_LENGTH);

  const secret = secretOf(env);
  const tokenFingerprint = await hmacFingerprint(secret, "token", token);
  const deviceFingerprint = deviceKey === "" ? null : await hmacFingerprint(secret, "device_key", deviceKey);
  const now = new Date().toISOString();

  /**
   * 成功回号后的唯一出口：返回 D1 身份，并附带设备/版本元数据同步。
   * 不再把 token 镜像到 Supabase。
   */
  const answer = async (userId, via, derived, tokenAdopted) => {
    const response = await answerIdentity(env, userId, via, derived, tokenAdopted);
    if (!allowHeaderCredential || response.status !== 200) return response;
    // Email/recovery login may have moved this token after bindHandler's initial cleanup. Remove
    // its old-account session mapping again before sync, so the newly authenticated account can
    // establish this device while all actual credentials remain owner-guarded.
    await forgetStaleSessionCredentials(env);
    // 每次成功绑定顺手维护设备会话：账号页据此展示设备并允许撤销某一台。
    try {
      await syncDeviceSession(env, {
        userId: String(userId),
        deviceFingerprint,
        tokenFingerprint,
        payload,
        now,
      });
    } catch {
      // 会话索引是账号管理的附属数据，短暂写失败不改变登录结果。
    }
    // 0045 设备 / 属地元数据的持续同步：老客户端只带 token/deviceKey 时，本次缺的字段保留旧值；
    // 带了的字段（含 CF 地区）更新。表缺失 / 写失败不改变 bind 结果。
    try {
      await syncIdentityDeviceMeta(env, String(userId), payload, request, now);
    } catch {
      // 元数据是附属投影，不能把一次建号 / 登录变成 503。
    }
    try {
      await syncIdentityAppVersion(env, String(userId), payload, now);
    } catch {
      // 版本统计同样不能影响登录。
    }
    return response;
  };

  await forgetStaleSessionCredentials(env);

  try {
    // 封禁先于任何写入判（0021）：token 与 deviceKey 的指纹各查一次，任一命中就拒，一行都不写。
    // 同一台设备换个新 token 也一样被拒 —— 设备指纹还在这张表里，这正是它存在的理由。
    // 表不存在时 bannedFingerprint 答 null（= 没被封），所以这里不会把一次漏跑的迁移变成 503。
    if (await bannedFingerprint(env, [tokenFingerprint, deviceFingerprint])) {
      return replyJson({ error: "banned" }, 403);
    }

    // The device key already bound wins before we allocate anything: a returning install must not
    // consume a fresh short id just to be told who it already is.
    if (deviceFingerprint) {
      const existing = await env.DB.prepare(FINGERPRINT_SELECT_SQL).bind(deviceFingerprint).first();
      if (existing?.kind === "device_key") {
        // The device decides who this is; the token it brought is this install's own credential and
        // has to become resolvable, or the next `identity-resolve` (token only) forgets the user.
        const tokenAdopted = await adoptToken(env, {
          fingerprint: tokenFingerprint,
          userId: existing.user_id,
          now,
        });
        const tokenRepaired = tokenAdopted || await repairDeviceTokenDuplicate(env, {
          fingerprint: tokenFingerprint,
          userId: existing.user_id,
          now,
        });
        await touch(env, { fingerprint: deviceFingerprint, userId: existing.user_id, now });
        // Only touch the token row when it really is this principal's: touching someone else's row
        // would be a write on a credential this request does not own.
        if (tokenRepaired) await touch(env, { fingerprint: tokenFingerprint, userId: existing.user_id, now });
        return answer(
          existing.user_id,
          "device",
          !(await aliasPresent(env, existing.user_id)),
          tokenRepaired,
        );
      }
    }

    // A known token keeps its existing principal. Only a genuinely new token gets a new number.
    const existingToken = await env.DB.prepare(FINGERPRINT_SELECT_SQL).bind(tokenFingerprint).first();
    let realUserId = null;
    if (!existingToken) {
      // Imported people have an alias to their original Supabase `canta_users.id`; keep that id
      // so comments/plans/bans split by a cutover cannot land on two accounts.
      try {
        const alias = await env.DB.prepare(ALIAS_SELECT_SQL).bind(tokenFingerprint).first();
        realUserId = alias?.real_user_id ?? null;
      } catch {
        realUserId = null;
      }
    }

    let userId;
    let derived;
    if (existingToken?.kind === "token") {
      userId = String(existingToken.user_id);
      derived = !(await aliasPresent(env, userId));
    } else if (realUserId !== null) {
      userId = String(realUserId);
      derived = false;
    } else {
      userId = await allocateUserId(env, tokenFingerprint);
      derived = true;
    }
    if (!userId) return replyJson({ error: "bind_failed" }, 503);

    if (deviceFingerprint) {
      // Fresh device key. Claim it with this token's identity, then re-read: if another install won
      // the insert, its identity is the answer and this token's fingerprint is never written (the
      // loser must not leave a token resolving to a ghost user).
      await env.DB.prepare(FINGERPRINT_INSERT_SQL)
        .bind(deviceFingerprint, userId, "device_key", now, now)
        .run();
      const claimed = await env.DB.prepare(FINGERPRINT_SELECT_SQL).bind(deviceFingerprint).first();
      if (!claimed) return replyJson({ error: "bind_failed" }, 503);
      if (claimed.user_id !== userId) {
        await touch(env, { fingerprint: deviceFingerprint, userId: claimed.user_id, now });
        return answer(claimed.user_id, "device", !(await aliasPresent(env, claimed.user_id)));
      }
    }

    // Fail closed on a derived/allocated-id collision: the same numeric id already holds a
    // different token. A token that already resolved above is not a collision — one principal
    // may legitimately own more than one token fingerprint.
    if (!existingToken) {
      const owner = await env.DB.prepare(TOKEN_OWNER_SQL).bind(userId).first();
      if (owner && owner.fingerprint !== tokenFingerprint) {
        return replyJson({ error: "identity_conflict" }, 409);
      }
    }

    // A ban is enforced before the write: a banned device must not get a fresh principal or a fresh
    // fingerprint row that would later resolve.
    if (await bannedUserId(env, userId)) return replyJson({ error: "banned" }, 403);

    await env.DB.batch(bindStatements(env, { userId, fingerprint: tokenFingerprint, now }));

    const written = await env.DB.prepare(FINGERPRINT_SELECT_SQL).bind(tokenFingerprint).first();
    if (!written || written.user_id !== userId) {
      // Someone else claimed this fingerprint between the read and the write: their answer stands.
      return written
        ? answer(
            written.user_id,
            deviceFingerprint ? "device" : "token",
            !(await aliasPresent(env, written.user_id)),
          )
        : replyJson({ error: "bind_failed" }, 503);
    }

    await touch(env, { userId, now });
    return answer(userId, deviceFingerprint ? "device" : "token", derived);
  } catch {
    // Never echo the D1 exception: it can carry SQL text and bound values.
    return replyJson({ error: "bind_failed" }, 503);
  }
}

/**
 * `GET|POST /internal/v1/identity-resolve` — the read side, for a service caller that already holds
 * the credential. Answer is `{ userId, displayName, source }` or `404 identity_not_found`.
 *
 * It exists so the shadow table can be exercised end to end from the service side; the phone-facing
 * equivalent is `identityResolvePublic`, which differs only by its gate (per-IP budget + ban list
 * instead of `SYNC_SECRET`).
 */
export async function identityResolve(request, env) {
  return resolveHandler(request, env, { publicRoute: false });
}

/**
 * `GET|POST /api/v1/identity-resolve` — the same lookup for the phone itself: no `SYNC_SECRET`, and
 * the token comes from `Authorization: Bearer <token>` or `X-Canta-Token` (there is no body).
 *
 * Answers `{ userId, displayName, source: "cloudflare" }` exactly like the internal route, plus:
 *   * `400 {"error":"token_required"}` when neither header carries a token;
 *   * `403 {"error":"banned"}` when `identity_ban` holds the resolved id;
 *   * `429 {"error":"rate_limited","retryAfter":<seconds>}` over the per-IP budget.
 *
 * `derived` is deliberately absent here: the resolve contract is the older, smaller one and the bind
 * call is where a client learns whether an id is real.
 */
export async function identityResolvePublic(request, env) {
  return resolveHandler(request, env, { publicRoute: true });
}

async function resolveHandler(request, env, { publicRoute }) {
  if (request.method !== "GET" && request.method !== "POST") {
    return replyJson({ error: "method_not_allowed" }, 405, { Allow: "GET, POST" });
  }
  if (!publicRoute) {
    if (!(await serviceAuthorized(request, env))) return replyJson({ error: "unauthorized" }, 401);
  } else {
    const retryAfter = await publicThrottle(env, "identity_resolve", request);
    if (retryAfter > 0) {
      return replyJson({ error: "rate_limited", retryAfter }, 429, { "Retry-After": String(retryAfter) });
    }
  }
  if (!hasD1(env)) return replyJson({ error: "service_unavailable" }, 503);
  if (!identityConfigured(env)) return replyJson({ error: "identity_not_configured" }, 503);

  if (publicRoute && credentialFromRequest(request) === "") {
    return replyJson({ error: "token_required" }, 400);
  }

  let identity;
  try {
    identity = await resolveIdentity(request, env);
  } catch {
    return replyJson({ error: "identity_not_configured" }, 503);
  }
  if (!identity) return replyJson({ error: "identity_not_found" }, 404);

  // Only the public route enforces the ban list here: the internal one is a service probe, and its
  // answer shape must stay exactly what it was (the importer's sample check relies on it).
  //
  // 两条都判：先判按凭据指纹记的封禁（0021，只填了 token 的那些行只有它能命中），再判按 user_id 记的
  // `identity_ban`。指纹在这里重算一次是故意的 —— `resolveIdentity` 的回包形状是两个字段的契约，
  // 不能为了少算一次 HMAC 往里加字段。
  if (publicRoute) {
    const tokenFingerprint = await hmacFingerprint(secretOf(env), "token", credentialFromRequest(request));
    if (await bannedFingerprint(env, [tokenFingerprint])) return replyJson({ error: "banned" }, 403);
    if (await bannedUserId(env, identity.userId)) return replyJson({ error: "banned" }, 403);
  }

  return replyJson(
    { userId: identity.userId, displayName: identity.displayName, source: "cloudflare" },
    200,
  );
}
