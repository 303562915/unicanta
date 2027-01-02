// 个人资料与关注：`profile_get` / `user_profile` / `profile_mark_avatar` / `profile_set_bio` /
// `follow_set` / `followers_of` / `following_of` 的 D1 版。
//
// 背景同 account-write.js / title-read.js：Supabase 数据面整体 402，这七个函数客户端还在调
// （`PlanRepository.profile`、`SocialRepository.setFollow` / `userProfile` / `followersOf` /
// `followingOf` / `setBio` / `markAvatar`、`UserProfileScreen`），边缘没有入口 —— 现象是
// 签名读不到也写不了、头像设了等于没设、主页人数与关注按钮都不动。
//
// 七条路由（身份只认请求头 token，body 里的 `p_token` / `p_actor` / `p_owner` 允许出现但不用于认人）：
//
//   GET  /api/v1/profile?              ← `profile_get`        本人档案；首见建号（原文就这么做）
//   GET  /api/v1/user-profile?owner=&viewer=  ← `user_profile` 看别人 / 看自己
//   POST /api/v1/profile-avatar        ← `profile_mark_avatar` 置 has_avatar，回**裸布尔**
//   POST /api/v1/profile-bio           ← `profile_set_bio`     改签名，回**裸布尔**
//   POST /api/v1/follow                ← `follow_set`          关注 / 取关，回 `{following, followers}`
//   GET  /api/v1/followers?owner=       ← `followers_of`       回数组
//   GET  /api/v1/following?owner=       ← `following_of`       回数组
//
// 三条读路由同时接 POST + JSON body（`p_owner` / `p_viewer` 别名），因为客户端现有的传输层
// （`SocialRepository.call`）只会 POST 一个函数名 —— 接线的当天就能跑，不用先改客户端协议。
//
// ---------------------------------------------------------------- 隐私口径（本轮验收重点）
//
// 旧 `user_profile` 把 `android_id`（ANDROID_ID）与 `device_key`（设备键前 16 位）**发给所有人**，
// 还公开 `has_password`。按产品确认，主页重新显示前两格（与旧接口同口径，存 0059 的
// `identity_public_device`）；完整 `device_key` / token / 指纹仍一个字节都不下发：
//   * 只公开 `android_id` 与设备键哈希前 16 位，不能反推完整设备键或登录凭据；
//   * `has_password` 从 0026 起有了数据面（`identity_recovery_code` 里有没有这个人），所以它不再
//     恒缺席：真的设过就带 `true`，没设过只在本人档案里带 `false`（别人的档案不带这个键）。
//     早先「干脆不回」是因为 D1 根本没有恢复码表 —— 答 false 等于对设过的人说假话。
// 公开的是能给别人看的东西：名字、签名、有没有设过头像、四项计数、称号、机型（型号名）。
//
// 「本人 vs 别人」的差异（`publicProfileBody`）：本人额外拿到 `self: true` 与 `codename`
// （`identity_profile.codename`，设备诊断用；原文从不下发 codename）。
//
// 明文 token / device_key 不进 D1、不进日志、不回包：凭据唯一的落点仍是 0005 / 0021 的指纹表，
// 这里只调 `identity.js` 的 `resolveIdentity` / `hmacFingerprint` / `allocateUserId`，一个字节都不改它。

import {
  allocateUserId,
  hmacFingerprint,
  identityConfigured,
  resolveIdentity,
  TOKEN_MIN_LENGTH,
} from "./identity.js";
// 称号口径只有一份（`private.titles_of` 的 D1 版在 title-read.js）。主页那一行称号与称号页必须是
// 同一份答案，所以这里**在进程内**调一次读口，不复制判定逻辑。
import { readTitles } from "./title-read.js";

const PROFILE_PATH = "/api/v1/profile";
const USER_PROFILE_PATH = "/api/v1/user-profile";
const BANNED_IDENTITIES_PATH = "/api/v1/banned-identities";
const AVATAR_PATH = "/api/v1/profile-avatar";
const BIO_PATH = "/api/v1/profile-bio";
const FOLLOW_PATH = "/api/v1/follow";
const FOLLOWERS_PATH = "/api/v1/followers";
const FOLLOWING_PATH = "/api/v1/following";

const WINDOW_SECONDS = 60;

// 限速桶。带「原文」的是原文 `perform private.throttle_write(...)` 的数；原文没有限速的两条
// （`profile_get` / `profile_mark_avatar`）按本仓库口径给读 60、写 6。
const QUOTA = new Map([
  ["profile_get", 60],
  ["user_profile", 120], // 原文 120
  ["profile_avatar", 6],
  ["profile_bio", 20], // 原文 bucket `profile_bio` 20
  ["follow_set", 30], // 原文 30
  ["followers_of", 120], // 原文 120
  ["following_of", 120], // 原文 120
]);

// 长度口径照原函数：身份号 `left(btrim(...), 40)`，但真实身份号是 `canta_users.id`（数字），
// 0005 的列是 1..20 位数字，所以这里按 20 位数字收，非数字直接 400（不是「查无此人」）。
const MAX_ID_LENGTH = 20;
// 原文 `left(btrim(coalesce(p_bio,'')), 200)`：上限 200 字，空串 = 清除。
const MAX_BIO_LENGTH = 200;
// 上面那条是**截断**口径，不是拒绝口径。超过这个数说明调用方拿错了字段（或想灌大包），
// 直接 400，别陪着截断 —— 截断会让调用方以为写进去了。
const MAX_BIO_RAW_LENGTH = 2000;
// 原文 `limit 200`（`followers_of` / `following_of`）。
const MAX_LIST_ROWS = 200;
const MAX_BODY_BYTES = 8 * 1024;

// 头像地址是**算出来的**，不是存的：图床对象名固定 `unicanta/头像/<身份号>.jpg`（覆盖式写），
// 与客户端 `ImageBed.fileUrl(ImageBed.avatarId(owner))` 逐字同一个地址。`unicanta/头像` 已按
// UTF-8 百分号编码（头 = E5 A4 B4，像 = E5 83 8F）—— 改客户端那边的 `BASE_URL` / `AVATAR_FOLDER`
// 就必须同步这一行。
const AVATAR_URL_BASE = "https://cloudflare-imgbed-erh.pages.dev/file/unicanta/%E5%A4%B4%E5%83%8F";

const THROTTLE_SQL = `
  INSERT INTO write_throttle (bucket, key, window_start, count)
  VALUES (?, ?, ?, 1)
  ON CONFLICT(bucket, key) DO UPDATE SET
    count = CASE WHEN write_throttle.window_start = excluded.window_start
                 THEN write_throttle.count + 1 ELSE 1 END,
    window_start = excluded.window_start
  RETURNING count
`;

// 0021 那种「只填 token / device_key」的封禁走指纹表，由 identity-bind 挡在登录口；这里判的是
// 0005 按身份号记的封禁 —— 与 account-write.js / title-read.js 同一个口径。
const BAN_SELECT_SQL = `SELECT user_id FROM identity_ban WHERE user_id = ?`;

// 公开封禁名单（`public.banned_identities()` 的 D1 版，20261207010000 那条迁移）。
// 原文只出三列 `id / reason / at`，这篇投影同样只出三列 —— 但它用 D1 自己的列名
// （`user_id / reason / created_at`），客户端两套形状都读（`PlanRepository.parseBannedIdentities`）。
// `token` / `device_key` / 指纹一个字节都不在这张表里（0005 的硬红线），所以这里也没有可漏的东西。
// 排序与上限：`created_at desc`（原文 `order by at desc`），2000 行封顶（原文没有 limit，但这份名单
// 要整份发给每台手机，无界查询会让一次读变成几百 KB）。
const BANNED_IDENTITIES_SQL = `
  SELECT user_id, reason, created_at FROM identity_ban
   ORDER BY created_at DESC, user_id ASC LIMIT ?
`;
const MAX_BANNED_IDENTITIES = 2000;
const PRINCIPAL_SELECT_SQL = `SELECT display_name, created_at, last_seen_at FROM identity_principal WHERE user_id = ?`;
const APP_VERSION_SELECT_SQL = `
  SELECT app_version, app_channel, app_build FROM identity_app_version WHERE user_id = ?
`;
const DEVICE_SELECT_SQL = `SELECT model, codename FROM identity_profile WHERE user_id = ?`;
// 0045：设备 / 属地元数据（rom / rom_version / rom_build / ip_region / market_name）。
// token / 指纹不在这张表；主页公开的 ANDROID_ID 与设备键前 16 位另存 0059 的
// identity_public_device（旧 user_profile 本来就把这两格发给所有人）。
const DEVICE_META_SELECT_SQL = `
  SELECT rom, rom_version, rom_build, ip_region, market_name
    FROM identity_device_meta WHERE user_id = ?
`;
const PUBLIC_DEVICE_SELECT_SQL = `
  SELECT android_id, device_key_short FROM identity_public_device WHERE user_id = ?
`;
const EXTRA_SELECT_SQL = `SELECT bio, has_avatar FROM identity_profile_extra WHERE user_id = ?`;

// 签名写：不动 `has_avatar`（原文分开两个函数，改签名不该把头像标志抹掉）。
const BIO_UPSERT_SQL = `
  INSERT INTO identity_profile_extra (user_id, bio, has_avatar, updated_at)
  VALUES (?, ?, 0, ?)
  ON CONFLICT(user_id) DO UPDATE SET
    bio = excluded.bio,
    updated_at = excluded.updated_at
`;
// 头像写：只置 true（原文没有「取消头像」的分支，重复调等于 no-op）。
const AVATAR_UPSERT_SQL = `
  INSERT INTO identity_profile_extra (user_id, bio, has_avatar, avatar_at, updated_at)
  VALUES (?, '', 1, ?, ?)
  ON CONFLICT(user_id) DO UPDATE SET
    has_avatar = 1,
    avatar_at = excluded.avatar_at,
    updated_at = excluded.updated_at
`;

const FOLLOW_INSERT_SQL = `
  INSERT INTO identity_follow (follower, followee, created_at)
  VALUES (?, ?, ?)
  ON CONFLICT(follower, followee) DO NOTHING
`;
const FOLLOW_DELETE_SQL = `DELETE FROM identity_follow WHERE follower = ? AND followee = ?`;
const FOLLOW_HIDE_SQL = `
  INSERT INTO identity_follow_hidden (follower, followee, hidden_at)
  VALUES (?, ?, ?)
  ON CONFLICT(follower, followee) DO UPDATE SET hidden_at = excluded.hidden_at
`;
const FOLLOW_UNHIDE_SQL = `DELETE FROM identity_follow_hidden WHERE follower = ? AND followee = ?`;
const FOLLOW_STATE_SQL = `SELECT 1 AS hit FROM identity_follow_effective WHERE follower = ? AND followee = ?`;
const FANS_COUNT_SQL = `SELECT count(*) AS n FROM identity_follow_effective WHERE followee = ?`;

// 四项计数一次取完（都是等值收窄，没有一条整表扫）。口径与原函数对的不是同一张表，逐项说明：
//   plans   原文 `plans where owner = who`；本侧走 `plans_visible`（本地 ∪ 投影，已滤掉
//           `content_deletions(kind = 'plan')` 墓碑，与列表读同一口径）。
//   votes   同一张 `plans_visible` 的 `votes` 列：投影基线 + 本地增量 − 基线（与 0050 一致），
//           被删除的方案不再贡献票数，也不把看不见的方案的票算进主页。
//   comments 原文 `community_comments where author_id = who`；本侧 = 本地(0007) ∪ 影子(0022)。
//   followers / following 原文 `follows` 两张方向各 count 一次，这里同一张表两个方向。
const COUNTS_SQL = `
  SELECT
    (SELECT count(*) FROM plans_visible WHERE owner = ?) AS plans,
    (SELECT coalesce(sum(votes), 0) FROM plans_visible WHERE owner = ?) AS votes,
    (SELECT count(*) FROM comments WHERE author_id = ? AND deleted_at IS NULL) AS comments,
    (SELECT count(*) FROM identity_follow_effective WHERE followee = ?) AS followers,
    (SELECT count(*) FROM identity_follow_effective WHERE follower = ?) AS following
`;

// 影子评论里「本地 `comments` 没有的那部分」。读不出来只该少算（退回只数本地行的老口径），
// 不该让主页 503 —— 所以这条单独跑、单独吞异常（与 title-read.js 同一个写法）。
// `comment_hidden_overlay` 盖住的影子评论不算：用户删掉/管理员按住的旧评论从主页计数里消失。
const SHADOW_COMMENTS_SQL = `
  SELECT (SELECT count(*) FROM community_comments_shadow s
           WHERE s.author_id = ? AND s.deleted_at IS NULL
             AND NOT EXISTS (SELECT 1 FROM comment_hidden_overlay o
                              WHERE o.source_system = 'supabase' AND o.source_id = s.source_id)
             AND NOT EXISTS (SELECT 1 FROM comments c WHERE c.id = s.source_id)) AS extra
`;

// 「设过恢复码没有」：原文 `user_profile` 是 `exists (select 1 from private.identity_codes c
// where c.token = utoken)`；本侧同一件事 = `identity_recovery_code` 里有没有这个人（0026）。
// 只回答「有没有这一行」，**不读指纹也不下发**：那张表里能被读出来的列（指纹）一个都不出这个函数。
const RECOVERY_CODE_EXISTS_SQL = `
  SELECT 1 AS present FROM identity_recovery_code WHERE user_id = ? LIMIT 1
`;

// 两条关注边。`i_follow` = viewer 关注了 owner；`follows_me` = owner 关注了 viewer。
const EDGE_SQL = `
  SELECT
    EXISTS (SELECT 1 FROM identity_follow_effective WHERE follower = ? AND followee = ?) AS i_follow,
    EXISTS (SELECT 1 FROM identity_follow_effective WHERE follower = ? AND followee = ?) AS follows_me
`;

// 粉丝页 / 关注页。`i_follow` / `follows_me` 是**相对 owner** 的回关边（原文口径：`f.followee` 与
// `f.follower` 互换的那一条 exists），不是相对 viewer —— 原文没有 viewer 参数。
const FOLLOWERS_SQL = `
  SELECT f.follower AS owner,
         coalesce(p.display_name, '') AS name,
         EXISTS (SELECT 1 FROM identity_follow_effective b
                  WHERE b.follower = f.followee AND b.followee = f.follower) AS i_follow,
         f.created_at AS created_at
    FROM identity_follow_effective f
    LEFT JOIN identity_principal p ON p.user_id = f.follower
   WHERE f.followee = ?1
     AND (?2 IS NULL OR f.created_at > ?2)
   ORDER BY f.created_at DESC, f.follower DESC
   LIMIT ${MAX_LIST_ROWS}
`;
const FOLLOWING_SQL = `
  SELECT f.followee AS owner,
         coalesce(p.display_name, '') AS name,
         EXISTS (SELECT 1 FROM identity_follow_effective b
                  WHERE b.follower = f.followee AND b.followee = f.follower) AS follows_me,
         f.created_at AS created_at
    FROM identity_follow_effective f
    LEFT JOIN identity_principal p ON p.user_id = f.followee
   WHERE f.follower = ?
   ORDER BY f.created_at DESC, f.followee DESC
   LIMIT ${MAX_LIST_ROWS}
`;

// `profile_get` 的「首见建号」：与 account-write.js 里 `candidateIdentity` / `createIdentity` 同一套
// 写法（0008 别名优先，否则短号分配；分配表缺失时回退派生号；主键撞号就拒），一个号在不同入口必须是同一个号。
const ALIAS_SELECT_SQL = `SELECT real_user_id FROM identity_principal_alias WHERE fingerprint = ?`;
const TOKEN_OWNER_SQL = `
  SELECT fingerprint FROM identity_credential_fingerprint
   WHERE user_id = ? AND kind = 'token' LIMIT 1
`;
const FINGERPRINT_SELECT_SQL = `
  SELECT user_id FROM identity_credential_fingerprint WHERE fingerprint = ?
`;
const FINGERPRINT_INSERT_SQL = `
  INSERT INTO identity_credential_fingerprint (fingerprint, user_id, kind, created_at, last_seen_at)
  VALUES (?, ?, 'token', ?, ?)
  ON CONFLICT(fingerprint) DO NOTHING
`;
const PRINCIPAL_INSERT_SQL = `
  INSERT INTO identity_principal (user_id, display_name, created_at, last_seen_at)
  VALUES (?, ?, ?, ?)
  ON CONFLICT(user_id) DO NOTHING
`;
const PRINCIPAL_TOUCH_SQL = `UPDATE identity_principal SET last_seen_at = ? WHERE user_id = ?`;

// ---------------------------------------------------------------------------------------------
// 小工具
// ---------------------------------------------------------------------------------------------

function reply(value, status, headers = {}) {
  return new Response(value === null ? null : JSON.stringify(value), {
    status,
    headers: {
      // 每条路的答案都随身份变（`i_follow` / `follows_me` / 本人的额外字段），不能进共享缓存。
      "Cache-Control": "private, no-store",
      "Content-Type": "application/json; charset=utf-8",
      "X-Content-Type-Options": "nosniff",
      ...headers,
    },
  });
}

/** `profile_mark_avatar` / `profile_set_bio` 原文 `returns boolean`，PostgREST 吐的是裸布尔。 */
function booleanReply(value, status = 200) {
  return new Response(value ? "true" : "false", {
    status,
    headers: {
      "Cache-Control": "private, no-store",
      "Content-Type": "application/json; charset=utf-8",
      "X-Content-Type-Options": "nosniff",
    },
  });
}

function hasD1(env) {
  return Boolean(env) && typeof env.DB?.prepare === "function" && typeof env.DB?.batch === "function";
}

/** 0005 的表只认 24 位 ISO（`toISOString()`），`identity_principal` 走这个。 */
function utcMillis(now = Date.now()) {
  return new Date(now).toISOString();
}

/** 0024 / 0007 那套 27 位微秒形式；本文件新写的两张表都用它。 */
function canonicalUtc(now = Date.now()) {
  const iso = new Date(now).toISOString();
  return `${iso.slice(0, 19)}${iso.slice(19, 23)}000Z`;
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

/** 身份只认请求头：`Authorization: Bearer`，退回 `X-Canta-Token`（与 identity.js 同一顺序）。 */
function tokenFromRequest(request) {
  const authorization = request.headers.get("Authorization") ?? "";
  const bearer = /^Bearer\s+([^\s]+)$/i.exec(authorization.trim());
  if (bearer) return bearer[1];
  const header = request.headers.get("X-Canta-Token");
  return typeof header === "string" ? header.trim() : "";
}

function clientIp(request) {
  const direct = request.headers.get("CF-Connecting-IP");
  if (typeof direct === "string" && direct.trim().length > 0) return direct.trim();
  const forwarded = (request.headers.get("x-forwarded-for") ?? "").split(",")[0].trim();
  return forwarded.length > 0 ? forwarded : "unknown";
}

/**
 * 两条 key 各记一份（principal + IP）：任一超限即拒。两条都记 —— 否则换身份继续刷时
 * IP 那一格永远不累加。
 */
async function throttle(env, bucket, keys, now) {
  const max = QUOTA.get(bucket) ?? 0;
  const windowStart = Math.floor(now / 1000 / WINDOW_SECONDS) * WINDOW_SECONDS;
  let retryAfter = 0;
  for (const key of keys) {
    const row = await env.DB.prepare(THROTTLE_SQL).bind(bucket, key, windowStart).first();
    if (Number(row?.count ?? 0) > max && retryAfter === 0) {
      retryAfter = Math.max(1, windowStart + WINDOW_SECONDS - Math.floor(now / 1000));
    }
  }
  return retryAfter;
}

/**
 * 身份号规范化：`left(btrim(x), 40)` 之后，真实身份号只能是数字。
 *
 * 返回 `{ value }`（空串 = 参数没给）、`{ invalid }`（给了但不是身份号）。非数字直接 400 而不是
 * 「查无此人」：原文对任意字符串都返回 `{}`，那让调用方分不清「打错字」和「没这个人」。
 */
function normalizeId(value) {
  if (typeof value !== "string") return value === undefined || value === null ? { value: "" } : { invalid: true };
  const trimmed = value.trim();
  if (trimmed === "") return { value: "" };
  if (trimmed.length > MAX_ID_LENGTH || !/^[0-9]+$/.test(trimmed)) return { invalid: true };
  // `0` 不是任何身份号（Supabase 从 10000 起，派生号也不为 0）。
  if (/^0+$/.test(trimmed)) return { invalid: true };
  return { value: trimmed };
}

/**
 * 签名：`left(btrim(p_bio), 200)`。
 *
 * 返回 `{ value }`（已按原文截断）、`{ invalid }`（超长 / 含控制字符）。控制字符不进签名是因为
 * 签名会原样进他人的界面与日志，`\u0000` 这类东西既画不出来也给日志添乱；普通换行、制表符放行。
 */
function normalizeBio(value) {
  if (typeof value !== "string") return value === undefined || value === null ? { value: "" } : { invalid: true };
  if (value.length > MAX_BIO_RAW_LENGTH) return { invalid: true };
  if (/[\u0000-\u0008\u000b\u000c\u000e-\u001f\u007f]/.test(value)) return { invalid: true };
  return { value: value.trim().slice(0, MAX_BIO_LENGTH) };
}

/** 关注开关：原文 `p_follow` 默认 true，只认明确的 false / "false" / 0 为取关。 */
function normalizeFollowFlag(value) {
  if (value === undefined || value === null) return { value: true };
  if (typeof value === "boolean") return { value };
  if (typeof value === "number") return value === 0 ? { value: false } : { value: true };
  if (typeof value === "string") {
    const lowered = value.trim().toLowerCase();
    if (lowered === "false" || lowered === "0" || lowered === "no") return { value: false };
    if (lowered === "true" || lowered === "1" || lowered === "yes") return { value: true };
  }
  return { invalid: true };
}

/** 客户端发的是 Supabase 的函数式参数名，这里再认一遍短名。 */
function paramOf(payload, names) {
  for (const name of names) {
    const value = payload?.[name];
    if (value !== undefined && value !== null) return value;
  }
  return undefined;
}

/**
 * 读路由的参数来源：GET 走查询串（白名单），POST 走 JSON body 里的 Supabase 参数名。
 * 返回 `{ params }` 或 `{ response }`（已经该回给调用方的那种错误）。
 */
async function readParams(request, allowed) {
  if (request.method === "GET" || request.method === "HEAD") {
    const url = new URL(request.url);
    const canonicalKeys = Object.keys(allowed);
    const params = {};
    const seen = new Set();
    for (const [key, value] of url.searchParams) {
      if (!canonicalKeys.includes(key) || seen.has(key)) return { response: reply({ error: "invalid_query" }, 400) };
      seen.add(key);
      params[key] = value;
    }
    return { params };
  }

  const parsed = await readJson(request);
  if (parsed.tooLarge) return { response: reply({ error: "payload_too_large" }, 413) };
  if (parsed.invalid) return { response: reply({ error: "invalid_json" }, 400) };
  const payload = parsed.value;
  if (payload === null || typeof payload !== "object" || Array.isArray(payload)) {
    return { response: reply({ error: "invalid_body", field: "body" }, 400) };
  }
  const params = {};
  for (const [canonical, aliases] of Object.entries(allowed)) {
    const value = paramOf(payload, aliases);
    if (value !== undefined) params[canonical] = value;
  }
  return { params };
}

function requireJsonBody(request) {
  return (request.headers.get("Content-Type") ?? "").toLowerCase().startsWith("application/json");
}

/** 认人 + 封禁。`identity` 为空表示这条 token 认不出是谁（不是「没带 token」）。 */
async function gate(request, env) {
  if (!hasD1(env)) return { response: reply({ error: "service_unavailable" }, 503) };
  if (!identityConfigured(env)) return { response: reply({ error: "identity_not_configured" }, 503) };

  const token = tokenFromRequest(request);
  if (token === "") return { response: reply({ error: "identity_required" }, 401) };
  // 原文对短 token 是 `raise exception 'bad token'`（22023 → 400），不是「查无此人」。
  if (token.length < TOKEN_MIN_LENGTH) {
    return { response: reply({ error: "invalid_body", field: "token" }, 400) };
  }

  let identity = null;
  try {
    identity = await resolveIdentity(request, env);
  } catch {
    return { response: reply({ error: "identity_not_configured" }, 503) };
  }
  if (!identity) return { identity: null, response: null };

  try {
    const banned = await env.DB.prepare(BAN_SELECT_SQL).bind(identity.userId).first();
    if (banned) return { response: reply({ error: "banned" }, 403) };
  } catch {
    // 封禁表读不出来时不拦：与 title-read.js 同一个取舍（少一次封禁检查不是安全事件）。
  }
  return { identity: { userId: String(identity.userId) }, response: null };
}

/**
 * 限速。写口超限必须真的拒；限速表本身坏了才放行。
 *
 * 读口（`user_profile` / `followers_of` / `following_of`）连表坏了都放行：少一次限速不是安全事件，
 * 而主页打不开是。写口反过来 —— 计数不上就不能确认预算，宁可 503 让客户端回落。
 */
async function limited(request, env, bucket, userId, now, failOpen = false) {
  try {
    const keys = [`principal:${userId}`, `ip:${clientIp(request)}`];
    const retryAfter = await throttle(env, bucket, keys, now);
    if (retryAfter > 0) return reply({ error: "rate_limited", retryAfter }, 429, {
      "Retry-After": String(retryAfter),
    });
    return null;
  } catch {
    return failOpen ? null : reply({ error: "service_unavailable" }, 503);
  }
}

/**
 * `private.titles_of` 的等价值：进程内调一次称号读口（`?shape=compact`），回**数组**。
 * 失败一律空数组 —— 主页不该因为称号算不出来而画不出来。
 */
async function titlesOf(env, owner) {
  try {
    const request = new Request(
      `https://edge.internal/api/v1/titles?shape=compact&owner=${encodeURIComponent(owner)}`,
      { method: "GET" },
    );
    const response = await readTitles(request, env);
    if (!response || response.status !== 200) return [];
    const value = await response.json();
    return Array.isArray(value) ? value : [];
  } catch {
    return [];
  }
}

function avatarUrlOf(owner) {
  return owner === "" ? "" : `${AVATAR_URL_BASE}/${owner}.jpg`;
}

// ---------------------------------------------------------------------------------------------
// GET /api/v1/profile —— `profile_get`（本人）
// ---------------------------------------------------------------------------------------------

/**
 * 首见建号。原文 `profile_get` 对没见过的 token 会 insert 一行再回号，边缘照做 ——
 * 客户端第一次打开设置页/社区页拿的就是这个号（`PlanRepository.profile`）。
 *
 * 返回 `{ userId }` 或 `{ conflict }` / `{ failed }`。`userId` 为空串 = 没号。
 */
async function ensureIdentity(request, env) {
  const resolved = await resolveIdentity(request, env);
  if (resolved) return { userId: String(resolved.userId) };

  const token = tokenFromRequest(request);
  const fingerprint = await hmacFingerprint(env.IDENTITY_HMAC_SECRET, "token", token);
  let realId = null;
  try {
    const alias = await env.DB.prepare(ALIAS_SELECT_SQL).bind(fingerprint).first();
    realId = alias?.real_user_id ?? null;
  } catch {
    // 0008 还没应用：等价于「没有别名」，走短号分配（分配表也缺失时回退派生号）。
    realId = null;
  }
  const userId = realId !== null ? String(realId) : await allocateUserId(env, fingerprint);

  const existing = await env.DB.prepare(TOKEN_OWNER_SQL).bind(userId).first();
  if (existing && existing.fingerprint !== fingerprint) return { conflict: true };

  const now = utcMillis();
  await env.DB.batch([
    env.DB.prepare(PRINCIPAL_INSERT_SQL).bind(userId, "", now, now),
    env.DB.prepare(FINGERPRINT_INSERT_SQL).bind(fingerprint, userId, now, now),
  ]);
  // `ON CONFLICT DO NOTHING` 不告诉你谁赢了，只有回读才知道这个 token 归谁。
  const written = await env.DB.prepare(FINGERPRINT_SELECT_SQL).bind(fingerprint).first();
  if (!written) return { failed: true };
  return { userId: String(written.user_id) };
}

async function profileGet(request, env) {
  if (!hasD1(env)) return reply({ error: "service_unavailable" }, 503);
  if (!identityConfigured(env)) return reply({ error: "identity_not_configured" }, 503);

  const token = tokenFromRequest(request);
  if (token === "") return reply({ error: "identity_required" }, 401);
  if (token.length < TOKEN_MIN_LENGTH) return reply({ error: "invalid_body", field: "token" }, 400);

  let who;
  try {
    who = await ensureIdentity(request, env);
  } catch {
    return reply({ error: "identity_not_configured" }, 503);
  }
  if (who.conflict) return reply({ error: "identity_conflict" }, 409);
  if (!who.userId) return reply({ error: "write_failed" }, 503);

  // 封禁：原文 `profile_get` 不看封禁（它只是「我是谁」）。但边缘的写侧一律先挡 —— 被封的机器
  // 拿到号也做不了任何事，回 403 与其它写口一致。读侧（user-profile）不挡，见那边注释。
  try {
    const banned = await env.DB.prepare(BAN_SELECT_SQL).bind(who.userId).first();
    if (banned) return reply({ error: "banned" }, 403);
  } catch {
    // 同 gate()：表坏了不拦。
  }

  const now = Date.now();
  const throttled = await limited(request, env, "profile_get", who.userId, now, true);
  if (throttled) return throttled;

  const userId = who.userId;
  let principal = null;
  let extra = null;
  let device = null;
  try {
    principal = await env.DB.prepare(PRINCIPAL_SELECT_SQL).bind(userId).first();
    extra = await env.DB.prepare(EXTRA_SELECT_SQL).bind(userId).first();
    device = await env.DB.prepare(DEVICE_SELECT_SQL).bind(userId).first();
    // 原文末尾还有 `update canta_users set last_seen_at = now()`。
    await env.DB.prepare(PRINCIPAL_TOUCH_SQL).bind(utcMillis(now), userId).run();
  } catch {
    return reply({ error: "read_failed" }, 503);
  }

  // `id` 必须是 JSON 数字：客户端 `parseProfile` 读 `jsonPrimitive.longOrNull`，字符串读不出来。
  //
  // **不回 `token`**：客户端 `PlanRepository` 本来就手上有这把 token（是它传进来的），
  // 接线时按 `setName` 那句 `copy(token = token)` 补上即可；回显凭据是这一轮的硬红线。
  return reply({
    id: Number(userId),
    name: String(principal?.display_name ?? ""),
    has_avatar: Number(extra?.has_avatar ?? 0) === 1,
    bio: String(extra?.bio ?? ""),
    avatar_url: avatarUrlOf(userId),
    model: String(device?.model ?? ""),
    codename: String(device?.codename ?? ""),
  }, 200);
}

// ---------------------------------------------------------------------------------------------
// GET /api/v1/user-profile —— `user_profile`（本人 / 别人）
// ---------------------------------------------------------------------------------------------

/**
 * 一行主页。差异只有一处：`self` 为真时多 `codename` 与 `self` 标记（见文件头隐私口径）。
 *
 * 公开字段（与旧 `user_profile` 口径一致）：`model`、`market_name`、`rom`、`rom_version`、
 * `rom_build`、`ip_region`，以及 `android_id` / `device_key`（设备键前 16 位，来自 0059 的
 * `identity_public_device`；缺表或没记录时回空串）。另外返回 `last_seen_at`（最近一次成功登录）
 * 与 `app_version` / `app_channel` / `app_build`（最近一次登录上报的客户端版本、通道与开发版构建号）。完整 device_key、token、指纹仍不下发。
 * `ip_region` 只到省/州一级，原 RPC 也是对所有人公开的。
 *
 * `has_password` = 「这个人设过恢复码没有」（`identity_recovery_code` 里有没有他，0026）。
 * 口径：真的设过 → 恒带 `true`（本人与别人都带，客户端 `UserProfileScreen` 那枚「设过」标就靠它）；
 * 没设过 → 只在本人档案里显式带 `false`，别人的档案干脆不带这个键（读不到 = false）。
 * 为什么别人那份不带 false：既有口径是「别人的主页不给这一项」，不带键既不放宽也不说假话。
 */
function publicProfileBody({ owner, name, createdAt, lastSeenAt, bio, hasAvatar, counts, edges, titles, device, deviceMeta, publicDevice, appVersion, appChannel, appBuild, self, hasPassword }) {
  const body = {
    owner,
    name,
    bio,
    has_avatar: hasAvatar,
    avatar_url: avatarUrlOf(owner),
    plans: counts.plans,
    votes: counts.votes,
    comments: counts.comments,
    followers: counts.followers,
    following: counts.following,
    i_follow: edges.i_follow,
    follows_me: edges.follows_me,
    titles,
    created_at: createdAt,
    last_seen_at: String(lastSeenAt ?? createdAt ?? ""),
    app_version: String(appVersion ?? ""),
    app_channel: String(appChannel ?? ""),
    app_build: String(appBuild ?? ""),
    model: String(device?.model ?? ""),
    // 0045 的设备 / 属地投影。缺表 / 没回填 / 字段为空一律回空串（rom_version 回 0），
    // 客户端 `SocialRepository.userProfileOf` 对这些键有空值兜底，页面照旧画「未知」。
    market_name: String(deviceMeta?.market_name ?? ""),
    rom: String(deviceMeta?.rom ?? ""),
    rom_version: Math.max(0, Number(deviceMeta?.rom_version ?? 0) || 0),
    rom_build: String(deviceMeta?.rom_build ?? ""),
    ip_region: String(deviceMeta?.ip_region ?? ""),
    // 旧 user_profile 公开过的两格：ANDROID_ID 与设备键前 16 位（老客户端没有前者时的兜底）。
    // 完整 device_key / token / 指纹仍不在这里。0059 未迁移或没有记录时回空串。
    android_id: String(publicDevice?.android_id ?? ""),
    device_key: String(publicDevice?.device_key_short ?? ""),
    self,
  };
  if (self) body.codename = String(device?.codename ?? "");
  if (hasPassword) body.has_password = true;
  else if (self) body.has_password = false;
  return body;
}

async function userProfile(request, env) {
  if (!hasD1(env)) return reply({ error: "service_unavailable" }, 503);

  const parsed = await readParams(request, {
    owner: ["owner", "p_owner"],
    viewer: ["viewer", "p_viewer"],
  });
  if (parsed.response) return parsed.response;

  const owner = normalizeId(parsed.params.owner);
  const viewerParam = normalizeId(parsed.params.viewer);
  if (owner.invalid) return reply({ error: "invalid_query", field: "owner" }, 400);
  if (viewerParam.invalid) return reply({ error: "invalid_query", field: "viewer" }, 400);

  // 原文 `who is null` 直接 `{}`：没有 owner 就是「画不出主页」，不是错误。
  if (owner.value === "") return reply({}, 200);

  // viewer 优先取请求头认出的身份；认不出才用 `?viewer=`（原文 `p_viewer` 就是自报参数）。
  let identity = null;
  if (tokenFromRequest(request) !== "" && identityConfigured(env)) {
    try {
      const resolved = await resolveIdentity(request, env);
      if (resolved) identity = String(resolved.userId);
    } catch {
      // IDENTITY_HMAC_SECRET 缺失：按匿名处理，主页照样能看（原文 `grant ... to anon`）。
      identity = null;
    }
  }
  const viewer = identity || viewerParam.value;

  const now = Date.now();
  const throttled = await limited(request, env, "user_profile", identity ?? owner.value, now, true);
  if (throttled) return throttled;

  const who = owner.value;
  const isSelf = viewer !== "" && viewer === who;

  let principal;
  let counts;
  let edges;
  let extra = null;
  let device = null;
  try {
    principal = await env.DB.prepare(PRINCIPAL_SELECT_SQL).bind(who).first();
    // 原文 `uat is null` → `{}`（这个人不存在）。
    if (!principal) return reply({}, 200);
    counts = await env.DB.prepare(COUNTS_SQL).bind(who, who, who, who, who).first();
    edges = viewer === ""
      ? { i_follow: 0, follows_me: 0 }
      : await env.DB.prepare(EDGE_SQL).bind(viewer, who, who, viewer).first();
    extra = await env.DB.prepare(EXTRA_SELECT_SQL).bind(who).first();
    device = await env.DB.prepare(DEVICE_SELECT_SQL).bind(who).first();
  } catch {
    return reply({ error: "read_failed" }, 503);
  }

  // 影子评论那一格单独跑：读不出来只少算，不让主页挂掉。
  let shadowComments = 0;
  try {
    const row = await env.DB.prepare(SHADOW_COMMENTS_SQL).bind(who).first();
    shadowComments = Math.max(0, Number(row?.extra ?? 0) || 0);
  } catch {
    shadowComments = 0;
  }

  // 设备 / 属地元数据单独跑：0045 还没应用时退化成空串，不该让整页主页 503。
  let deviceMeta = null;
  try {
    deviceMeta = await env.DB.prepare(DEVICE_META_SELECT_SQL).bind(who).first();
  } catch {
    deviceMeta = null;
  }

  // 公开的 ANDROID_ID / 设备键前 16 位（0059）；表缺失或查询失败时回空串。
  let publicDevice = null;
  try {
    publicDevice = await env.DB.prepare(PUBLIC_DEVICE_SELECT_SQL).bind(who).first();
  } catch {
    publicDevice = null;
  }

  // 最近一次登录上报的客户端版本与通道（0106 / 0120）。表缺失或查询失败时回空串。
  let appVersion = null;
  try {
    appVersion = await env.DB.prepare(APP_VERSION_SELECT_SQL).bind(who).first();
  } catch {
    appVersion = null;
  }

  // 「设过恢复码没有」。同样单独跑：0026 还没应用时退化成「没设过」（不带这个键），
  // 一次漏跑的迁移不该让整页主页 503。
  let hasPassword = false;
  try {
    hasPassword = Boolean(await env.DB.prepare(RECOVERY_CODE_EXISTS_SQL).bind(who).first());
  } catch {
    hasPassword = false;
  }

  const titles = await titlesOf(env, who);

  return reply(publicProfileBody({
    owner: who,
    name: String(principal.display_name ?? ""),
    createdAt: String(principal.created_at ?? ""),
    lastSeenAt: String(principal.last_seen_at ?? principal.created_at ?? ""),
    bio: String(extra?.bio ?? ""),
    hasAvatar: Number(extra?.has_avatar ?? 0) === 1,
    counts: {
      plans: Math.max(0, Number(counts?.plans ?? 0) || 0),
      votes: Math.max(0, Number(counts?.votes ?? 0) || 0),
      comments: Math.max(0, Number(counts?.comments ?? 0) || 0) + shadowComments,
      followers: Math.max(0, Number(counts?.followers ?? 0) || 0),
      following: Math.max(0, Number(counts?.following ?? 0) || 0),
    },
    edges: {
      i_follow: Number(edges?.i_follow ?? 0) === 1,
      follows_me: Number(edges?.follows_me ?? 0) === 1,
    },
    titles,
    device,
    deviceMeta,
    publicDevice,
    appVersion: String(appVersion?.app_version ?? ""),
    appChannel: String(appVersion?.app_channel ?? ""),
    appBuild: String(appVersion?.app_build ?? ""),
    self: isSelf,
    hasPassword,
  }), 200);
}

// ---------------------------------------------------------------------------------------------
// POST /api/v1/profile-avatar —— `profile_mark_avatar`
// ---------------------------------------------------------------------------------------------

/**
 * 置 `has_avatar = true`，回裸布尔。
 *
 * 原文认不出 token 时 **返回 false 而不是报错**（客户端 `markAvatar` 见 false 就当「还是没设过」），
 * 所以这里认不出身份也回 200 `false`；只有**没带 token** 才是 401。
 */
async function profileAvatar(request, env) {
  if (!requireJsonBody(request)) return reply({ error: "unsupported_media_type" }, 415);
  const parsed = await readJson(request);
  if (parsed.tooLarge) return reply({ error: "payload_too_large" }, 413);
  if (parsed.invalid) return reply({ error: "invalid_json" }, 400);
  if (parsed.value !== null && (typeof parsed.value !== "object" || Array.isArray(parsed.value))) {
    return reply({ error: "invalid_body", field: "body" }, 400);
  }

  const gated = await gate(request, env);
  if (gated.response) return gated.response;
  if (!gated.identity) return booleanReply(false);

  const now = Date.now();
  const throttled = await limited(request, env, "profile_avatar", gated.identity.userId, now);
  if (throttled) return throttled;

  const stamp = canonicalUtc(now);
  try {
    // 原文不看 `changes`：置 true 是幂等的，重复调用与第一次等价。
    await env.DB.prepare(AVATAR_UPSERT_SQL).bind(gated.identity.userId, stamp, stamp).run();
  } catch {
    return reply({ error: "write_failed" }, 503);
  }
  return booleanReply(true);
}

// ---------------------------------------------------------------------------------------------
// POST /api/v1/profile-bio —— `profile_set_bio`
// ---------------------------------------------------------------------------------------------

/**
 * 改自己的签名，回裸布尔。
 *
 * 原文拿 `cost(p_owner)` 只是灰度期的自报兜底；边缘的写侧只认请求头 token，所以 `p_owner`
 * 收到也不用（发别人的号码只会改到自己身上，那比忽略它更让人困惑）。
 */
async function profileBio(request, env) {
  if (!requireJsonBody(request)) return reply({ error: "unsupported_media_type" }, 415);
  const parsed = await readJson(request);
  if (parsed.tooLarge) return reply({ error: "payload_too_large" }, 413);
  if (parsed.invalid) return reply({ error: "invalid_json" }, 400);
  const payload = parsed.value;
  if (payload === null || typeof payload !== "object" || Array.isArray(payload)) {
    return reply({ error: "invalid_body", field: "body" }, 400);
  }

  const raw = paramOf(payload, ["p_bio", "bio"]);
  const bio = normalizeBio(raw);
  if (bio.invalid) return reply({ error: "invalid_body", field: "p_bio" }, 400);

  const gated = await gate(request, env);
  if (gated.response) return gated.response;
  if (!gated.identity) return booleanReply(false);

  const now = Date.now();
  const throttled = await limited(request, env, "profile_bio", gated.identity.userId, now);
  if (throttled) return throttled;

  try {
    await env.DB.prepare(BIO_UPSERT_SQL).bind(gated.identity.userId, bio.value, canonicalUtc(now)).run();
  } catch {
    return reply({ error: "write_failed" }, 503);
  }
  // 原文 `return found`：身份存在就一定命中过（我们刚 upsert 了一行），所以是 true。
  return booleanReply(true);
}

// ---------------------------------------------------------------------------------------------
// POST /api/v1/follow —— `follow_set`
// ---------------------------------------------------------------------------------------------

/**
 * 关注 / 取关，回 `{following, followers}`。
 *
 * 三处照原文：**单向**（只写一行）、**重复关注是 no-op**（`ON CONFLICT DO NOTHING`）、
 * **关注自己不算错**（回 `following: false` + 对方现有粉丝数，客户端照旧画未关注态）。
 */
async function followSet(request, env) {
  if (!requireJsonBody(request)) return reply({ error: "unsupported_media_type" }, 415);
  const parsed = await readJson(request);
  if (parsed.tooLarge) return reply({ error: "payload_too_large" }, 413);
  if (parsed.invalid) return reply({ error: "invalid_json" }, 400);
  const payload = parsed.value;
  if (payload === null || typeof payload !== "object" || Array.isArray(payload)) {
    return reply({ error: "invalid_body", field: "body" }, 400);
  }

  const target = normalizeId(paramOf(payload, ["p_target", "target"]));
  if (target.invalid) return reply({ error: "invalid_body", field: "p_target" }, 400);
  const follow = normalizeFollowFlag(paramOf(payload, ["p_follow", "follow"]));
  if (follow.invalid) return reply({ error: "invalid_body", field: "p_follow" }, 400);

  const gated = await gate(request, env);
  if (gated.response) return gated.response;
  // 原文 actor 认不出就走「actor is null」那条分支：following=false + 对方粉丝数。
  if (!gated.identity) {
    if (target.value === "") return reply({ following: false, followers: 0 }, 200);
    return reply({ following: false, followers: await fansOf(env, target.value) }, 200);
  }

  const now = Date.now();
  const throttled = await limited(request, env, "follow_set", gated.identity.userId, now);
  if (throttled) return throttled;

  const actor = gated.identity.userId;
  if (target.value === "") return reply({ following: false, followers: 0 }, 200);
  // 自己关注自己：原文不抛异常，回 false + 现有粉丝数（不写行）。
  if (actor === target.value) {
    return reply({ following: false, followers: await fansOf(env, target.value) }, 200);
  }

  try {
    if (follow.value) {
      await env.DB.prepare(FOLLOW_INSERT_SQL).bind(actor, target.value, canonicalUtc(now)).run();
      await env.DB.prepare(FOLLOW_UNHIDE_SQL).bind(actor, target.value).run();
    } else {
      await env.DB.prepare(FOLLOW_DELETE_SQL).bind(actor, target.value).run();
      await env.DB.prepare(FOLLOW_HIDE_SQL).bind(actor, target.value, canonicalUtc(now)).run();
    }
  } catch {
    return reply({ error: "write_failed" }, 503);
  }

  let following = false;
  let followers = 0;
  try {
    // `following` 用回读判（插入可能被 CHECK / 冲突吃掉），粉丝数取当前值。
    const state = await env.DB.prepare(FOLLOW_STATE_SQL).bind(actor, target.value).first();
    following = Boolean(state);
    followers = await fansOf(env, target.value);
  } catch {
    return reply({ error: "read_failed" }, 503);
  }
  return reply({ following, followers }, 200);
}

async function fansOf(env, owner) {
  if (owner === "") return 0;
  try {
    const row = await env.DB.prepare(FANS_COUNT_SQL).bind(owner).first();
    return Math.max(0, Number(row?.n ?? 0) || 0);
  } catch {
    return 0;
  }
}

// ---------------------------------------------------------------------------------------------
// GET /api/v1/followers | /api/v1/following —— `followers_of` / `following_of`
// ---------------------------------------------------------------------------------------------

/**
 * 一人一行，`i_follow` / `follows_me` 是**相对被查的那个人**的回关边（原文口径）。
 *
 * 回**数组**：客户端 `rowsOf` 只认数组（单个对象它也认，但数组是原文的形状）。
 * 缺 owner 或 owner 不存在都回 `[]`（原文那个早退）。
 */
async function followList(request, env, direction) {
  if (!hasD1(env)) return reply({ error: "service_unavailable" }, 503);

  const parsed = await readParams(request, {
    owner: ["owner", "p_owner"],
    notifications: ["notifications", "p_notifications"],
  });
  if (parsed.response) return parsed.response;
  const owner = normalizeId(parsed.params.owner);
  if (owner.invalid) return reply({ error: "invalid_query", field: "owner" }, 400);
  if (owner.value === "") return reply([], 200);
  const rawNotifications = parsed.params.notifications;
  const notificationsOnly = direction === "followers_of"
    && (rawNotifications === true || rawNotifications === 1 || rawNotifications === "1" || rawNotifications === "true");
  if (rawNotifications !== undefined && direction !== "followers_of") {
    return reply({ error: "invalid_query", field: "notifications" }, 400);
  }

  let identity = null;
  if (tokenFromRequest(request) !== "" && identityConfigured(env)) {
    try {
      const resolved = await resolveIdentity(request, env);
      if (resolved) {
        identity = String(resolved.userId);
        const banned = await env.DB.prepare(BAN_SELECT_SQL).bind(identity).first();
        if (banned) return reply({ error: "banned" }, 403);
      }
    } catch {
      identity = null;
    }
  }

  if (notificationsOnly && identity === null) {
    return reply({ error: "identity_required" }, 401);
  }
  if (notificationsOnly && identity !== owner.value) {
    return reply({ error: "forbidden" }, 403);
  }

  const now = Date.now();
  const throttled = await limited(request, env, direction, identity ?? owner.value, now, true);
  if (throttled) return throttled;

  let rows = [];
  try {
    let clearedAt = null;
    if (notificationsOnly) {
      const marker = await env.DB.prepare(
        "SELECT cleared_at FROM inbox_clear WHERE user_id = ?1 LIMIT 1",
      ).bind(owner.value).first();
      clearedAt = typeof marker?.cleared_at === "string" && marker.cleared_at.length > 0
        ? marker.cleared_at
        : null;
    }
    const result = direction === "followers_of"
      ? await env.DB.prepare(FOLLOWERS_SQL).bind(owner.value, clearedAt).all()
      : await env.DB.prepare(FOLLOWING_SQL).bind(owner.value).all();
    rows = Array.isArray(result?.results) ? result.results : [];
  } catch {
    return reply({ error: "read_failed" }, 503);
  }

  return reply(rows.map((row) => {
    const id = String(row.owner ?? "");
    const entry = {
      owner: id,
      name: String(row.name ?? ""),
      created_at: String(row.created_at ?? ""),
    };
    if (direction === "followers_of") {
      // 他出现在「谁关注 A」里，本来就是因为他关注了 A。
      entry.follows_me = true;
      entry.i_follow = Number(row.i_follow ?? 0) === 1;
    } else {
      entry.i_follow = true;
      entry.follows_me = Number(row.follows_me ?? 0) === 1;
    }
    return entry;
  }), 200);
}

// ---------------------------------------------------------------------------------------------
// GET /api/v1/banned-identities —— `banned_identities()`
// ---------------------------------------------------------------------------------------------

/**
 * 社区的公开封禁名单：`[{ user_id, reason, created_at }]`，按 `created_at` 倒序、最多 2000 行。
 *
 * 这是**全站头像画红圈、评论与方案码住**的数据源（客户端 `PlanRepository.bannedIdentities` 启动拉一次、
 * 缓存 10 分钟）。以前只有 `rpc("banned_identities")` 一条路，Supabase 402 之后这个功能整个失效，
 * 只剩本机那份封禁可见。
 *
 * 这条读没有投影表、没有分页游标、也不需要按身份筛，一条 `SELECT` 就是全部，所以这个函数**只出数据**：
 * 拿不到 D1（或表还没应用）答 `null`，路由文件据此回 503、并决定 GET/HEAD 与 405。
 *
 * 隐私口径与 `account-write.js` / `identity.js` 逐字一致：只出这三列，列名写死 —— 以后 `identity_ban`
 * 加列也不会跟着漏出去（`token` / `device_key` / 指纹本来就不在这张表里，见 0005）。
 */
export async function readBannedIdentities(env) {
  if (!hasD1(env)) return null;
  try {
    const result = await env.DB.prepare(BANNED_IDENTITIES_SQL).bind(MAX_BANNED_IDENTITIES).all();
    const rows = Array.isArray(result?.results) ? result.results : [];
    return rows.map((row) => ({
      user_id: String(row.user_id ?? ""),
      reason: String(row.reason ?? ""),
      created_at: String(row.created_at ?? ""),
    }));
  } catch {
    // 表还不存在 / 读不出来：答 null，让客户端回落 RPC 并保留手上市那份名单（不清空）。
    return null;
  }
}

// ---------------------------------------------------------------------------------------------
// 入口
// ---------------------------------------------------------------------------------------------

/**
 * 七条路由的入口。返回 null = 「这条请求不归我」：未知路径、以及只读路径上的多余 method。
 */
export async function profileWrite(request, env) {
  const { pathname } = new URL(request.url);

  switch (pathname) {
    case PROFILE_PATH:
      if (request.method === "POST") return profileGet(request, env);
      if (request.method !== "GET" && request.method !== "HEAD") {
        return reply({ error: "method_not_allowed" }, 405, { Allow: "GET, HEAD, POST" });
      }
      return profileGet(request, env);

    case USER_PROFILE_PATH:
      if (request.method === "POST") return userProfile(request, env);
      if (request.method !== "GET" && request.method !== "HEAD") {
        return reply({ error: "method_not_allowed" }, 405, { Allow: "GET, HEAD, POST" });
      }
      return userProfile(request, env);

    case FOLLOWERS_PATH:
      if (request.method === "POST") return followList(request, env, "followers_of");
      if (request.method !== "GET" && request.method !== "HEAD") {
        return reply({ error: "method_not_allowed" }, 405, { Allow: "GET, HEAD, POST" });
      }
      return followList(request, env, "followers_of");

    case FOLLOWING_PATH:
      if (request.method === "POST") return followList(request, env, "following_of");
      if (request.method !== "GET" && request.method !== "HEAD") {
        return reply({ error: "method_not_allowed" }, 405, { Allow: "GET, HEAD, POST" });
      }
      return followList(request, env, "following_of");

    case AVATAR_PATH:
      if (request.method === "GET" || request.method === "HEAD") return null;
      if (request.method !== "POST") {
        return reply({ error: "method_not_allowed" }, 405, { Allow: "POST" });
      }
      return profileAvatar(request, env);

    case BIO_PATH:
      if (request.method === "GET" || request.method === "HEAD") return null;
      if (request.method !== "POST") {
        return reply({ error: "method_not_allowed" }, 405, { Allow: "POST" });
      }
      return profileBio(request, env);

    case FOLLOW_PATH:
      if (request.method === "GET" || request.method === "HEAD") return null;
      if (request.method !== "POST") {
        return reply({ error: "method_not_allowed" }, 405, { Allow: "POST" });
      }
      return followSet(request, env);

    default:
      return null;
  }
}
