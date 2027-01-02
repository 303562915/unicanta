// 机场域写侧：D1 是权威写入点。
//
// 背景与前几份完全一样：Supabase 数据面整体 402（`exceed_egress_quota`），`airport_add` /
// `airport_vote` / `airport_rate` / `airport_subscription` / `crowd_airport_add` /
// `crowd_airport_pledge` / `airport_comment_add` 一起写不进去。所以照 `post-write.js` 的骨架来：
// 按 `method + pathname` 分发，身份只认请求头里的 token（`Authorization: Bearer` /
// `X-Canta-Token`），`identity_ban` 命中就 403，限速走 0007 的 `write_throttle`（principal + IP 双 key）。
//
// 七条路由（都是 POST；GET/HEAD 一律返回 null，好让 index.js 把读请求继续交给快照读侧）：
//   POST /api/v1/airport-entries        ← `airport_add`（读写同路：现在是纯快照读）
//   POST /api/v1/airport-votes          ← `airport_vote`
//   POST /api/v1/airport-ratings        ← `airport_rate`
//   POST /api/v1/airport-subscriptions  ← `airport_subscription`
//   POST /api/v1/crowd-airports         ← `crowd_airport_add`（读写同路）
//   POST /api/v1/crowd-airport-pledges  ← `crowd_airport_pledge`
//   POST /api/v1/airport-comments       ← `airport_comment_add`
//
// 回包照 Supabase 原函数逐字对齐：找不到条目 / 名字空 / 订阅没解锁这些**业务拒绝**是 200 + JSON
// `null`（或 `{unlocked:false,...}`），不是 HTTP 错误——客户端读的是 `jsonPrimitive.longOrNull` /
// `jsonObject["id"]`，做成 4xx 它会当成「这次没通」。只有请求本身畸形（字段类型不对、id 不是数字）
// 才 400；原函数用 `raise exception` 的那两处（官网 / 订阅链接协议、父评论不存在）同样是 400，
// 并带上 `message` —— 客户端 `CommunityRpc.post` 就是从 4xx 正文的 `message` 里取理由给表单看的。
//
// 票数 / 星数 / 认筹数与 0044 的读回视图同一口径：**快照基线 + 当前 local 聚合 − 基线 local 行**。
// 快照基线已经包含 Supabase 时代的旧逐人票/星/认筹；这些旧行导入本机表时只打 baseline 标记
// （`baseline_agree` / `baseline_stars` / `baseline_present`），所以计数时必须把属于快照基线的
// local 行减掉，否则同一票会被算两次。本机新写的行没有基线标记，仍是纯增量。
// 订阅解锁（`SUBSCRIPTION_SEEN_SQL`）依旧只按 local 表看有没有这个人的票或星：旧行导入后
// 老用户本机有行，自然解锁；标记不影响「看没看过」。
//
// 机场评论不建新表：写进 0007 的 `comments`（它的 kind 白名单本来就含 'airport'），与评论域共用
// 一条读链路和一份审计；`comment_local_writes` 同时记一行，免得 `comment-sync.js` 下次把它当成
// 上游没有的行。

import { identityConfigured, resolveIdentity } from "./identity.js";
import { notifyFavoriteAirportComment } from "./favorite-airports.js";
import { notifyCommentReply } from "./comment-email.js";

const ENTRY_PATH = "/api/v1/airport-entries";
const VOTE_PATH = "/api/v1/airport-votes";
const RATING_PATH = "/api/v1/airport-ratings";
const SUBSCRIPTION_PATH = "/api/v1/airport-subscriptions";
const CROWD_PATH = "/api/v1/crowd-airports";
const PLEDGE_PATH = "/api/v1/crowd-airport-pledges";
const COMMENT_PATH = "/api/v1/airport-comments";
const TAG_PATH = "/api/v1/airport-tags";

// 路径 → 动作 + 限速桶。桶名沿用 Supabase 的 `private.throttle_write('<bucket>', max, 60)`。
const ROUTES = new Map([
  [ENTRY_PATH, { action: "entry", bucket: "airport_add" }],
  [VOTE_PATH, { action: "vote", bucket: "airport_vote" }],
  [RATING_PATH, { action: "rating", bucket: "airport_rate" }],
  [SUBSCRIPTION_PATH, { action: "subscription", bucket: "airport_subscription" }],
  [CROWD_PATH, { action: "crowd", bucket: "crowd_airport_add" }],
  [PLEDGE_PATH, { action: "pledge", bucket: "crowd_airport_pledge" }],
  [COMMENT_PATH, { action: "comment", bucket: "airport_comment_add" }],
  [TAG_PATH, { action: "tag", bucket: "airport_tag" }],
]);

// 额度照 Supabase 原函数：airport_add 6、airport_vote / airport_rate 40、crowd_airport_add 5、
// crowd_airport_pledge 30、airport_comment_add 20，每分钟。
// `airport_subscription` 原文没有 throttle_write（它是个 stable 读），这里按 20 起步：它是唯一
// 会按身份发订阅链接的口子，不限速等于给了一把抓取钥匙。
const WINDOW_SECONDS = 60;
const QUOTA = new Map([
  ["airport_add", 6],
  ["airport_vote", 40],
  ["airport_rate", 40],
  ["airport_subscription", 20],
  ["crowd_airport_add", 5],
  ["crowd_airport_pledge", 30],
  ["airport_comment_add", 20],
  ["airport_tag", 60],
]);

// 长度口径逐个对齐 Supabase 的 left()/CHECK：机场名 60、官网 400、订阅 600、介绍 400、署名 60；
// 众筹名 80、分摊 80、介绍 600、细节 2000；评论 1000（原函数 `left(btrim(p_body), 1000)`）、
// 机型 80、系统名 60。
const MAX_NAME_LENGTH = 60;
const MAX_CROWD_NAME_LENGTH = 80;
const MAX_URL_LENGTH = 400;
const MAX_SUBSCRIBE_LENGTH = 600;
const MAX_SUMMARY_LENGTH = 400;
const MAX_CROWD_SUMMARY_LENGTH = 600;
const MAX_SHARE_LENGTH = 80;
const MAX_DETAILS_LENGTH = 2000;
const MAX_AUTHOR_LENGTH = 60;
const MAX_COMMENT_LENGTH = 1000;
const MAX_MODEL_LENGTH = 80;
const MAX_SYSTEM_LENGTH = 60;
const MAX_ID_LENGTH = 20;
const MAX_BODY_BYTES = 8 * 1024;
const ID_ATTEMPTS = 3;

// 星只收 1–5，界外的按边界夹住（原函数 `greatest(1, least(5, coalesce(p_stars, 0)))`）。
const MIN_STARS = 1;
const MAX_STARS = 5;
// 开团人数：1–999（原函数 `greatest(1, least(coalesce(p_target, 10), 999))`）。
const MIN_CROWD_TARGET = 1;
const MAX_CROWD_TARGET = 999;
const DEFAULT_CROWD_TARGET = 10;

// 「45 票、其中 80% 认同」——`private.airport_settle` 的门槛，客户端 `AirportBallot` 也是这两个数。
// 用整数比较（agrees*5 >= total*4），不用 0.8 乘出来比，避免浮点尾巴让边界忽左忽右。
const NEEDED_VOTES = 45;
const NEEDED_SHARE_NUMERATOR = 4;
const NEEDED_SHARE_DENOMINATOR = 5;

// 20261211120000 之后的白名单：VPN 那一档已取消，旧客户端带上来的一律落到 airport。
const KINDS = new Set(["airport", "self", "residential"]);
const PERIODS = new Set(["month", "quarter", "half", "year", "once"]);

// 官网只收 http(s)；订阅既能是 http(s) 订阅，也能是单个节点链接（两种都有人贴）。
const URL_PATTERN = /^https?:\/\/\S+$/i;
const SUBSCRIBE_PATTERN =
  /^(https?:\/\/|ss:\/\/|ssr:\/\/|vmess:\/\/|vless:\/\/|trojan:\/\/|hysteria:\/\/|hysteria2:\/\/|hy2:\/\/|tuic:\/\/)\S+$/i;

// 投影里的 created_at 不保证是规范串（0002 对这一列只有 NOT NULL）；认领老条目时先验一遍，
// 不合规范就用当前时间，否则会撞上 0016 的定长 CHECK、把一次正常的「改介绍」变成 503。
const UTC_MICROS_PATTERN = /^\d{4}-\d{2}-\d{2}T\d{2}:\d{2}:\d{2}\.\d{6}Z$/;

const THROTTLE_SQL = `
  INSERT INTO write_throttle (bucket, key, window_start, count)
  VALUES (?, ?, ?, 1)
  ON CONFLICT(bucket, key) DO UPDATE SET
    count = CASE WHEN write_throttle.window_start = excluded.window_start
                 THEN write_throttle.count + 1 ELSE 1 END,
    window_start = excluded.window_start
  RETURNING count
`;
const BAN_SQL = `SELECT user_id FROM identity_ban WHERE user_id = ?`;

// 目标机场可能在两张表里：本机写的在 `airport_entries`，历史条目只有 0002 的投影。
// 一次把两边都查出来 —— 读回并集、结算门槛、订阅门槛都要同时用到「本机那行」与「投影基线」。
const ENTRY_LOCAL_SQL = `
  SELECT id, name, approved, subscribe_url FROM airport_entries WHERE id = ?
`;
const ENTRY_SNAPSHOT_SQL = `
  SELECT id, name, approved, created_at, agrees, disagrees, stars, rating_count
    FROM airport_entries_snapshot WHERE id = ?
`;
// 同一个身份、同一个名字再提交一次是「改」：原函数按 (lower(name), author_id) 先查后写。
const ENTRY_BY_NAME_SQL = `
  SELECT id FROM airport_entries
   WHERE author_id = ? AND lower(name) = lower(?)
   ORDER BY created_at DESC LIMIT 1
`;
const ENTRY_HISTORICAL_SQL = `
  SELECT id, created_at FROM airport_entries_snapshot
   WHERE author_id = ? AND lower(name) = lower(?)
   ORDER BY created_at DESC LIMIT 1
`;
const ENTRY_INSERT_SQL = `
  INSERT INTO airport_entries (
    id, name, kind, url, subscribe_url, summary, author, author_id, approved, detail_json,
    created_at, updated_at
  ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, 0, '{}', ?, ?)
`;
// 留空的栏位是「这次不动它」，不是「清空它」：只改一句介绍的提交不该顺手把订阅链接擦掉。
const ENTRY_UPDATE_SQL = `
  UPDATE airport_entries
     SET url = CASE WHEN ? = '' THEN url ELSE ? END,
         subscribe_url = CASE WHEN ? = '' THEN subscribe_url ELSE ? END,
         kind = ?, summary = ?, author = ?, updated_at = ?
   WHERE id = ?
`;
const ENTRY_SETTLE_SQL = `
  UPDATE airport_entries SET approved = 1, updated_at = ? WHERE id = ? AND approved = 0
`;

// 主键 (entry_id, voter) 就是幂等的全部：同边重复按 changes 不变，反向则原地改这一行。
const VOTE_UPSERT_SQL = `
  INSERT INTO airport_votes (entry_id, voter, agree, created_at) VALUES (?, ?, ?, ?)
  ON CONFLICT(entry_id, voter) DO UPDATE SET agree = excluded.agree, created_at = excluded.created_at
`;
// 返回的是「local 净增量」：当前 local 票数减去属于快照基线的 local 票数。
// agrees 减 baseline_agree = 1 的行，disagrees 减 baseline_agree = 0 的行；用户改票时
// `agree` 被覆盖、`baseline_agree` 保留旧值，净增量正好是这次改票的影响。
const VOTE_COUNTS_SQL = `
  SELECT coalesce(sum(CASE WHEN agree = 1 THEN 1 ELSE 0 END), 0)
           - coalesce(sum(CASE WHEN baseline_agree = 1 THEN 1 ELSE 0 END), 0) AS agrees,
         coalesce(sum(CASE WHEN agree = 0 THEN 1 ELSE 0 END), 0)
           - coalesce(sum(CASE WHEN baseline_agree = 0 THEN 1 ELSE 0 END), 0) AS disagrees
    FROM airport_votes WHERE entry_id = ?
`;
const RATING_UPSERT_SQL = `
  INSERT INTO airport_ratings (entry_id, voter, stars, created_at) VALUES (?, ?, ?, ?)
  ON CONFLICT(entry_id, voter) DO UPDATE SET stars = excluded.stars, created_at = excluded.created_at
`;
// 同样返回「local 净增量」：当前星和 / 行数减去基线星和 / 基线行数。
// 用户改分时 `stars` 被覆盖、`baseline_stars` 保留旧值，净增量正好是旧分→新分的差。
const RATING_SUM_SQL = `
  SELECT coalesce(sum(stars), 0) - coalesce(sum(baseline_stars), 0) AS stars_sum,
         count(*) - count(baseline_stars) AS rating_count
    FROM airport_ratings WHERE entry_id = ?
`;
// 解锁门槛：这个身份给这条投过票，或者打过分（`airport_subscription` 原文的两个 exists）。
const SUBSCRIPTION_SEEN_SQL = `
  SELECT
    (SELECT count(*) FROM airport_votes WHERE entry_id = ? AND voter = ?) AS voted,
    (SELECT count(*) FROM airport_ratings WHERE entry_id = ? AND voter = ?) AS rated
`;

const CROWD_LOCAL_SQL = `SELECT id, name, author_id, status, target, group_id, created_at FROM crowd_airports WHERE id = ?`;
const CROWD_STATE_SQL = `
  SELECT id, name, author_id, status, target, joined, group_id, created_at
    FROM crowd_airports_visible WHERE id = ?
`;
const CROWD_NAME_MATCH = `(lower(c.name) = lower(?)
  OR EXISTS (SELECT 1 FROM crowd_airports raw WHERE raw.id = c.id AND lower(raw.name) = lower(?))
  OR EXISTS (SELECT 1 FROM crowd_airports_snapshot raw WHERE raw.id = c.id AND lower(raw.name) = lower(?)))`;
const CROWD_BY_NAME_SQL = `
  SELECT c.id, c.group_id, c.created_at, c.archived,
         EXISTS (SELECT 1 FROM crowd_airport_admin_overrides o WHERE o.crowd_id = c.id) AS managed
    FROM crowd_airports_admin_visible c
   WHERE c.author_id = ? AND ${CROWD_NAME_MATCH}
     AND EXISTS (SELECT 1 FROM crowd_airports local WHERE local.id = c.id)
   ORDER BY c.created_at DESC LIMIT 1
`;
const CROWD_HISTORICAL_SQL = `
  SELECT c.id, c.group_id, c.created_at, c.archived,
         EXISTS (SELECT 1 FROM crowd_airport_admin_overrides o WHERE o.crowd_id = c.id) AS managed
    FROM crowd_airports_admin_visible c
   WHERE c.author_id = ? AND ${CROWD_NAME_MATCH}
     AND NOT EXISTS (SELECT 1 FROM crowd_airports local WHERE local.id = c.id)
   ORDER BY c.created_at DESC LIMIT 1
`;
// 合买群在 D1 的 `conversations` 里（见下面 createCrowdGroup）；这里存 `group_id`。
const CROWD_INSERT_SQL = `
  INSERT INTO crowd_airports (
    id, name, url, share, summary, author, author_id, target, status, period, total_price,
    details, group_id, created_at, updated_at
  ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, 'open', ?, ?, ?, ?, ?, ?)
`;
const CROWD_CLAIM_SQL = `
  INSERT INTO crowd_airports (
    id, name, url, share, summary, author, author_id, target, status, period, total_price,
    details, group_id, created_at, updated_at
  ) SELECT ?, ?, ?, ?, ?, ?, ?, ?, 'open', ?, ?, ?, ?, ?, ?
     WHERE NOT EXISTS (SELECT 1 FROM crowd_airport_admin_overrides o WHERE o.crowd_id = ?)
       AND NOT EXISTS (SELECT 1 FROM crowd_airport_admin_archive a WHERE a.crowd_id = ? AND a.archived = 1)
`;
const CROWD_SET_GROUP_SQL = `UPDATE crowd_airports SET group_id = ? WHERE id = ?`;
const CROWD_UPDATE_SQL = `
  UPDATE crowd_airports
     SET url = ?, share = ?, summary = ?, author = ?, target = ?, period = ?,
         total_price = coalesce(?, total_price), details = ?, updated_at = ?
   WHERE id = ?
     AND NOT EXISTS (SELECT 1 FROM crowd_airport_admin_overrides o WHERE o.crowd_id = crowd_airports.id)
     AND NOT EXISTS (SELECT 1 FROM crowd_airport_admin_archive a WHERE a.crowd_id = crowd_airports.id AND a.archived = 1)
`;
// 旧同步桥读取原表。只固化未托管团的成团状态，写入时再次确认可见性和人数。
const CROWD_FUND_SQL = `
  UPDATE crowd_airports SET status = 'funded', updated_at = ?
   WHERE id = ? AND status = 'open'
     AND NOT EXISTS (SELECT 1 FROM crowd_airport_admin_overrides o WHERE o.crowd_id = crowd_airports.id)
     AND EXISTS (SELECT 1 FROM crowd_airports_visible c
                  WHERE c.id = crowd_airports.id AND c.status = 'funded' AND c.joined >= c.target)
`;
const PLEDGE_INSERT_SQL = `
  INSERT INTO crowd_airport_pledges (crowd_id, owner, created_at)
  SELECT ?, ?, ? WHERE EXISTS (
    SELECT 1 FROM crowd_airports_visible c
     WHERE c.id = ? AND c.status <> 'closed'
  )
  ON CONFLICT(crowd_id, owner) DO NOTHING
`;

// 父评论可能在本地 `comments`，也可能只在上游影子表里（机场评论在 Supabase 时代就有人写过）。
// 两边都按 (id, kind, target) 找，并且与原函数一样把「回复的回复」摊到线程根。
const COMMENT_PARENT_LOCAL_SQL = `
  SELECT id, coalesce(parent_id, id) AS thread_root, author_id, author, body
    FROM comments
   WHERE id = ? AND kind = 'airport' AND target = ? AND deleted_at IS NULL
`;
const COMMENT_PARENT_SHADOW_SQL = `
  SELECT source_id AS id, coalesce(parent_source_id, source_id) AS thread_root, author_id, author, body
    FROM community_comments_shadow
   WHERE source_id = ? AND kind = 'airport' AND target = ? AND deleted_at IS NULL
     AND NOT EXISTS (
       SELECT 1 FROM comment_hidden_overlay o
        WHERE o.source_system = 'supabase' AND o.source_id = community_comments_shadow.source_id
     )
`;
const COMMENT_INSERT_SQL = `
  INSERT INTO comments (
    id, kind, target, parent_id, author, author_id, device_model, system_name, body,
    created_at, deleted_at, origin
  ) VALUES (?, 'airport', ?, ?, ?, ?, ?, ?, ?, ?, NULL, 'local')
`;
const COMMENT_AUDIT_SQL = `
  INSERT INTO comment_local_writes (id, app, op, principal, at) VALUES (?, ?, 'insert', ?, ?)
`;

function reply(value, status, headers = {}) {
  return new Response(value === null ? null : JSON.stringify(value), {
    status,
    headers: {
      "Cache-Control": "private, no-store",
      "Content-Type": "application/json; charset=utf-8",
      "X-Content-Type-Options": "nosniff",
      ...headers,
    },
  });
}

/**
 * 成功的字面量回包：原函数认不出身份 / 名字空 / 目标不存在时回 JSON `null`，
 * `airport_comment_add` 回一个 bigint。客户端读的是 `jsonPrimitive.longOrNull` / 整个正文的
 * `jsonObject["id"]`，包成对象它就读不出来了。
 */
function literalReply(literal, status = 200) {
  return new Response(literal, {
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

/** 与 comment-write.js / vote-write.js 同一个格式：UTC 六位微秒定长。 */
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

/** 数字 id 同时接受 JSON 数字与十进制字符串；不合法返回 null。 */
function parseId(value) {
  if (typeof value === "number" && Number.isSafeInteger(value) && value > 0) return String(value);
  if (typeof value === "string" && /^[1-9][0-9]{0,19}$/.test(value) && value.length <= MAX_ID_LENGTH) return value;
  return null;
}

/**
 * 本地 id 与 post-write.js 同一个做法：「毫秒 ×1000 + 三位随机数」。16 位十进制，客户端当 long
 * 读得动，又远高于 Supabase bigserial 的当前量级，将来回灌不会撞号。
 */
function newLocalId(now = Date.now()) {
  const random = crypto.getRandomValues(new Uint32Array(1))[0] % 1000;
  return String(now * 1000 + random);
}

/** 按**字符**截断（与 PostgreSQL 的 left() 一致）：`slice` 会把代理对劈开，D1 的 length() 又不数代理对。 */
function leftChars(value, max) {
  const chars = Array.from(String(value ?? ""));
  return chars.length <= max ? chars.join("") : chars.slice(0, max).join("");
}

function clientIp(request) {
  const direct = request.headers.get("CF-Connecting-IP");
  if (typeof direct === "string" && direct.trim().length > 0) return direct.trim();
  const forwarded = (request.headers.get("x-forwarded-for") ?? "").split(",")[0].trim();
  return forwarded.length > 0 ? forwarded : "unknown";
}

async function isBanned(env, userId) {
  const row = await env.DB.prepare(BAN_SQL).bind(userId).first();
  return Boolean(row);
}

/**
 * 两条 key 各记一份：principal 与来源 IP。任一超限即拒，返回 retryAfter 秒数；未超限返回 0。
 * 两条都记（而不是超了就提前返回），否则换身份继续刷时 IP 计数永远不会累加。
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
 * 请求本身畸形。原函数用 `raise exception` 的两处（协议不对、父评论不存在）也走这里，
 * 并把那句人话放进 `message`：客户端只在 4xx 正文的 `message` 里找死因。
 */
function invalid(field, message) {
  return reply(message === undefined
    ? { error: "invalid_body", field }
    : { error: "invalid_body", field, message }, 400);
}

/** 基线读失败当空：投影缺一行不该让这次写 503。 */
async function baselineFirst(env, sql, params) {
  try {
    return await env.DB.prepare(sql).bind(...params).first();
  } catch {
    return null;
  }
}

function normalizeUtc(value, fallback) {
  return typeof value === "string" && UTC_MICROS_PATTERN.test(value) ? value : fallback;
}

/**
 * 客户端现在发的是 Supabase 的函数式参数名（`p_name` / `p_subscribe_url` / `p_id` / `p_voter` /
 * `p_agree` / `p_stars` / `p_target` / `p_parent` …），而这几条端点自己用短名。做一层别名映射，
 * 端点就能直接顶替那七个 RPC：客户端只改 URL，body 一个字不用动。
 *
 * 只在短名缺席时才看长名，所以两种写法混发也不会打架。`p_voter` / `p_owner` / `p_author_id`
 * 这类自报身份字段**不映射**：身份只认 token。
 */
const PARAM_ALIASES = {
  id: ["p_id"],
  name: ["p_name"],
  url: ["p_url"],
  subscribeUrl: ["p_subscribe_url", "p_subscribe"],
  kind: ["p_kind"],
  summary: ["p_summary"],
  author: ["p_author"],
  agree: ["p_agree"],
  stars: ["p_stars"],
  target: ["p_target"],
  parent: ["p_parent"],
  body: ["p_body"],
  model: ["p_model"],
  system: ["p_system"],
  share: ["p_share"],
  period: ["p_period"],
  total: ["p_total"],
  details: ["p_details"],
  makeGroup: ["p_make_group"],
  tag: ["p_tag"],
  voted: ["p_voted"],
};

function normalizePayload(payload) {
  if (payload === null || typeof payload !== "object" || Array.isArray(payload)) return payload;
  const normalized = { ...payload };
  for (const [canonical, aliases] of Object.entries(PARAM_ALIASES)) {
    if (normalized[canonical] !== undefined && normalized[canonical] !== null) continue;
    const alias = aliases.find((name) => normalized[name] !== undefined && normalized[name] !== null);
    if (alias !== undefined) normalized[canonical] = normalized[alias];
  }
  // `p_parent = 0` 是客户端的「不是回复」（`replyTo > 0L` 才发，老客户端会发 0）。
  if (normalized.parent === 0 || normalized.parent === "0") normalized.parent = null;
  return normalized;
}

/** 三态布尔：`true` / `false` 之外还认 1 / 0 与 "true"/"false"。读不懂返回 null。 */
function parseBool(value) {
  if (value === undefined || value === null) return undefined;
  if (typeof value === "boolean") return value;
  if (value === 1 || value === 0) return value === 1;
  if (typeof value === "string") {
    const text = value.trim().toLowerCase();
    if (text === "true" || text === "1" || text === "yes") return true;
    if (text === "false" || text === "0" || text === "no") return false;
  }
  return null;
}

/** 整数参数（星数、开团人数）：接受 JSON 数字与十进制字符串；读不懂返回 null（调用方转 400）。 */
function parseIntValue(value) {
  if (value === undefined || value === null) return null;
  if (typeof value === "number" && Number.isSafeInteger(value)) return value;
  if (typeof value === "string" && /^-?[0-9]{1,9}$/.test(value.trim())) return Number(value.trim());
  return null;
}

/** 金额（众筹整单总价）：接受 JSON 数字与数字字符串；读不懂返回 null（调用方转 400）。 */
function parseAmount(value) {
  if (value === undefined || value === null || value === "") return undefined;
  if (typeof value === "number" && Number.isFinite(value)) return value;
  if (typeof value === "string" && value.trim() !== "") {
    const parsed = Number(value);
    return Number.isFinite(parsed) ? parsed : null;
  }
  return null;
}

/** 空串也算「没填」：`airport_add` 的 `case when url_text = '' then url else url_text end`。 */
function textField(payload, key, max) {
  return leftChars(String(payload[key] ?? "").trim(), max);
}

function parseEntryPayload(payload) {
  for (const field of ["name", "url", "subscribeUrl", "kind", "summary", "author"]) {
    if (payload[field] !== undefined && payload[field] !== null && typeof payload[field] !== "string") {
      return { field };
    }
  }
  const kind = leftChars(String(payload.kind ?? "").trim(), 20).toLowerCase();
  return {
    value: {
      name: textField(payload, "name", MAX_NAME_LENGTH),
      url: textField(payload, "url", MAX_URL_LENGTH),
      subscribeUrl: textField(payload, "subscribeUrl", MAX_SUBSCRIBE_LENGTH),
      // `vpn` 那一档已取消：旧客户端带上来的一律落到 airport。
      kind: KINDS.has(kind) ? kind : "airport",
      summary: textField(payload, "summary", MAX_SUMMARY_LENGTH),
      author: textField(payload, "author", MAX_AUTHOR_LENGTH),
    },
  };
}

function parseIdPayload(payload) {
  const id = parseId(payload.id);
  return id ? { value: { id } } : { field: "id" };
}

/** `coalesce(p_agree, true)`：原函数没传就当认同，这里照做（不自己收紧成必填）。 */
function parseVotePayload(payload) {
  const id = parseId(payload.id);
  if (!id) return { field: "id" };
  const agree = parseBool(payload.agree);
  if (agree === null) return { field: "agree" };
  return { value: { id, agree: agree !== false } };
}

const TAG_KEYS = new Set(["pure", "value", "cheap", "fast", "backup", "ai"]);

function parseTagPayload(payload) {
  const id = parseId(payload.id);
  if (!id) return { field: "id" };
  const tag = typeof payload.tag === "string" ? payload.tag.trim().toLowerCase() : "";
  if (!TAG_KEYS.has(tag)) return { field: "tag" };
  const voted = parseBool(payload.voted);
  if (typeof voted !== "boolean") return { field: "voted" };
  return { value: { id, tag, voted } };
}

function parseRatingPayload(payload) {
  const id = parseId(payload.id);
  if (!id) return { field: "id" };
  // 缺省按 0，再夹到 1–5：手指滑到边上不该报错（原函数就是这么夹的）。
  // 但读不懂的值（"abc" / 4.5）要 400：PG 那边 `p_stars integer` 也会直接拒。
  let stars = 0;
  if (payload.stars !== undefined && payload.stars !== null && payload.stars !== "") {
    const parsed = parseIntValue(payload.stars);
    if (parsed === null) return { field: "stars" };
    stars = parsed;
  }
  return { value: { id, stars: Math.min(Math.max(stars, MIN_STARS), MAX_STARS) } };
}

function parseCrowdPayload(payload) {
  for (const field of ["name", "url", "share", "summary", "author", "period", "details"]) {
    if (payload[field] !== undefined && payload[field] !== null && typeof payload[field] !== "string") {
      return { field };
    }
  }
  const target = parseIntValue(payload.target);
  if (target === null && payload.target !== undefined && payload.target !== null) return { field: "target" };
  const total = parseAmount(payload.total);
  if (total === null) return { field: "total" };
  const makeGroup = parseBool(payload.makeGroup);
  if (makeGroup === null) return { field: "makeGroup" };

  const period = textField(payload, "period", MAX_SHARE_LENGTH).toLowerCase();
  return {
    value: {
      name: textField(payload, "name", MAX_CROWD_NAME_LENGTH),
      url: textField(payload, "url", MAX_URL_LENGTH),
      share: textField(payload, "share", MAX_SHARE_LENGTH),
      summary: textField(payload, "summary", MAX_CROWD_SUMMARY_LENGTH),
      target: Math.min(Math.max(target ?? DEFAULT_CROWD_TARGET, MIN_CROWD_TARGET), MAX_CROWD_TARGET),
      author: textField(payload, "author", MAX_AUTHOR_LENGTH),
      period: PERIODS.has(period) ? period : "",
      total: total ?? null,
      details: textField(payload, "details", MAX_DETAILS_LENGTH),
      // 本机建不了群（`conversations` 不在 D1），解析出来只为类型校验，行为上按 false 处理。
      makeGroup: makeGroup === true,
    },
  };
}

function parseCommentPayload(payload) {
  if (payload.body !== undefined && payload.body !== null && typeof payload.body !== "string") {
    return { field: "body" };
  }
  for (const field of ["author", "model", "system"]) {
    if (payload[field] !== undefined && payload[field] !== null && typeof payload[field] !== "string") {
      return { field };
    }
  }
  // `p_target` 是字符串（客户端发 `airportId.toString()`）；空白当没给（原函数回 null）。
  const rawTarget = payload.target;
  let target = null;
  if (rawTarget !== undefined && rawTarget !== null && String(rawTarget).trim() !== "") {
    target = parseId(rawTarget);
    if (!target) return { field: "target" };
  }
  let parent = null;
  if (payload.parent !== undefined && payload.parent !== null) {
    parent = parseId(payload.parent);
    if (!parent) return { field: "parent" };
  }
  return {
    value: {
      target,
      body: leftChars(String(payload.body ?? "").trim(), MAX_COMMENT_LENGTH),
      author: textField(payload, "author", MAX_AUTHOR_LENGTH),
      parent,
      model: leftChars(String(payload.model ?? ""), MAX_MODEL_LENGTH),
      system: leftChars(String(payload.system ?? ""), MAX_SYSTEM_LENGTH),
    },
  };
}

/**
 * 目标机场：本机权威表优先，其次投影（两个都要，结算与订阅门槛要投影那份基线）。
 * 返回 `{id, local, snapshot}`，两边都没有时 null。
 */
async function findEntry(env, id) {
  const local = await baselineFirst(env, ENTRY_LOCAL_SQL, [id]);
  const snapshot = await baselineFirst(env, ENTRY_SNAPSHOT_SQL, [id]);
  if (!local && !snapshot) return null;
  return { id, local, snapshot };
}

/** `private.airport_settle` 的门槛：45 票 + 80% 认同。 */
function settled(agrees, disagrees) {
  const total = Math.max(agrees + disagrees, 1);
  return agrees >= NEEDED_VOTES && agrees * NEEDED_SHARE_DENOMINATOR >= total * NEEDED_SHARE_NUMERATOR;
}

/**
 * 分享一个机场：`{id}` / `null`（名字空）/ 400（协议不对）。
 *
 * 同一个身份、同一个名字再提交一次是**改**，不是又挂一条。这条老条目如果只在投影里
 * （Supabase 时代贴的），本机写不动那张表，就"认领"它的 id：写一行同 id 的本机行，读侧的并集
 * 视图（0016）会用本机这行盖住投影那条，票数/星数仍取投影基线。
 */
async function addEntry(env, identity, parsed, now) {
  if (parsed.name === "") return literalReply("null");
  // 两处校验照原函数：`raise exception` 之后 PostgREST 回 400 + message，客户端从 message 取理由。
  if (parsed.url !== "" && !URL_PATTERN.test(parsed.url)) {
    return invalid("url", "官网地址要以 http:// 或 https:// 开头");
  }
  if (parsed.subscribeUrl !== "" && !SUBSCRIBE_PATTERN.test(parsed.subscribeUrl)) {
    return invalid("subscribeUrl", "订阅链接要以 http(s) 或节点协议开头");
  }

  const stamp = canonicalUtc(now);
  const existing = await baselineFirst(env, ENTRY_BY_NAME_SQL, [identity.userId, parsed.name]);
  if (existing) {
    const id = String(existing.id);
    await env.DB.prepare(ENTRY_UPDATE_SQL).bind(
      parsed.url, parsed.url, parsed.subscribeUrl, parsed.subscribeUrl,
      parsed.kind, parsed.summary, parsed.author, stamp, id,
    ).run();
    return reply({ id: Number(id) });
  }

  const historical = await baselineFirst(env, ENTRY_HISTORICAL_SQL, [identity.userId, parsed.name]);
  if (historical) {
    const id = String(historical.id);
    try {
      const result = await env.DB.prepare(ENTRY_INSERT_SQL).bind(
        id, parsed.name, parsed.kind, parsed.url, parsed.subscribeUrl, parsed.summary, parsed.author,
        identity.userId, normalizeUtc(historical.created_at, stamp), stamp,
      ).run();
      if (Number(result?.meta?.changes ?? 0) === 1) return reply({ id: Number(id) });
    } catch {
      // 认领失败（id 撞了 / 约束拒绝）就照新条目走：总比这次修改什么都没写强。
    }
  }

  for (let attempt = 0; attempt < ID_ATTEMPTS; attempt += 1) {
    const id = newLocalId(now);
    try {
      const result = await env.DB.prepare(ENTRY_INSERT_SQL).bind(
        id, parsed.name, parsed.kind, parsed.url, parsed.subscribeUrl, parsed.summary, parsed.author,
        identity.userId, stamp, stamp,
      ).run();
      if (Number(result?.meta?.changes ?? 0) === 1) return reply({ id: Number(id) });
    } catch {
      // id 撞了或约束拒绝：换个随机尾巴重试，超次数就报失败（不吞成 200）。
    }
  }
  return reply({ error: "write_failed" }, 503);
}

/** 认同 / 不认同：`{agrees, disagrees, mine, approved}`，票数 = 投影基线 + local 净增量（0044 基线抵扣）。 */
async function writeVote(env, identity, parsed, now) {
  const target = await findEntry(env, parsed.id);
  if (!target) return literalReply("null");

  await env.DB.prepare(VOTE_UPSERT_SQL)
    .bind(parsed.id, identity.userId, parsed.agree ? 1 : 0, canonicalUtc(now)).run();

  const local = await env.DB.prepare(VOTE_COUNTS_SQL).bind(parsed.id).first();
  const base = target.snapshot;
  const agrees = Number(base?.agrees ?? 0) + Number(local?.agrees ?? 0);
  const disagrees = Number(base?.disagrees ?? 0) + Number(local?.disagrees ?? 0);

  const alreadyApproved = Number(target.local?.approved ?? 0) === 1 || Number(base?.approved ?? 0) === 1;
  const approved = alreadyApproved || settled(agrees, disagrees);
  // 结算只落在本机那条上：投影表不归我们改（它的 approved 由上游算）。已经是就不重复写。
  if (approved && !alreadyApproved) {
    try {
      await env.DB.prepare(ENTRY_SETTLE_SQL).bind(canonicalUtc(now), parsed.id).run();
    } catch {
      // 结算写不进去不该让这一票看起来没投上：回包里仍然说 approved=true。
    }
  }

  return reply({ agrees, disagrees, mine: parsed.agree, approved }, 200);
}

const TAG_INSERT_SQL = `INSERT OR IGNORE INTO airport_tag_votes (entry_id, voter, tag, created_at) VALUES (?, ?, ?, ?)`;
const TAG_DELETE_SQL = `DELETE FROM airport_tag_votes WHERE entry_id = ? AND voter = ? AND tag = ?`;
const TAG_COUNTS_SQL = `SELECT tag, count(*) AS n FROM airport_tag_votes WHERE entry_id = ? GROUP BY tag`;
const TAG_MINE_SQL = `SELECT tag FROM airport_tag_votes WHERE entry_id = ? AND voter = ?`;

async function writeTag(env, identity, parsed, now) {
  const target = await findEntry(env, parsed.id);
  if (!target) return literalReply("null");
  if (parsed.voted) {
    await env.DB.prepare(TAG_INSERT_SQL)
      .bind(parsed.id, identity.userId, parsed.tag, canonicalUtc(now)).run();
  } else {
    await env.DB.prepare(TAG_DELETE_SQL).bind(parsed.id, identity.userId, parsed.tag).run();
  }
  const counts = await env.DB.prepare(TAG_COUNTS_SQL).bind(parsed.id).all();
  const mine = await env.DB.prepare(TAG_MINE_SQL).bind(parsed.id, identity.userId).all();
  const map = {};
  for (const row of counts.results ?? []) map[String(row.tag)] = Number(row.n ?? 0);
  return reply({
    counts: map,
    mine: (mine.results ?? []).map((row) => String(row.tag)),
    voted: parsed.voted,
  }, 200);
}

/** GET /api/v1/airport-tags：所有条目的标签票数；带 target 只取一条，带 token 时附上本人投过哪些。 */
export async function readAirportTags(request, env) {
  if (request.method !== "GET" && request.method !== "HEAD") return null;
  if (!hasD1(env)) return reply({ error: "service_unavailable" }, 503);
  const url = new URL(request.url);
  const targetParam = url.searchParams.get("target");
  let targetId = null;
  if (targetParam !== null) {
    targetId = parseId(targetParam);
    if (!targetId) return reply({ error: "invalid_query" }, 400);
  }
  let identity = null;
  try {
    identity = await resolveIdentity(request, env);
  } catch {
    identity = null;
  }
  let countRows = [];
  let mineRows = [];
  try {
    const stmt = targetId
      ? env.DB.prepare(`SELECT entry_id, tag, count(*) AS n FROM airport_tag_votes WHERE entry_id = ? GROUP BY entry_id, tag`).bind(targetId)
      : env.DB.prepare(`SELECT entry_id, tag, count(*) AS n FROM airport_tag_votes GROUP BY entry_id, tag`);
    const result = await stmt.all();
    countRows = result.results ?? [];
  } catch {
    countRows = [];
  }
  if (identity) {
    try {
      const stmt = targetId
        ? env.DB.prepare(`SELECT entry_id, tag FROM airport_tag_votes WHERE voter = ? AND entry_id = ?`).bind(identity.userId, targetId)
        : env.DB.prepare(`SELECT entry_id, tag FROM airport_tag_votes WHERE voter = ?`).bind(identity.userId);
      const result = await stmt.all();
      mineRows = result.results ?? [];
    } catch {
      mineRows = [];
    }
  }
  const byId = new Map();
  const itemOf = (id) => {
    let item = byId.get(id);
    if (!item) {
      item = { id, counts: {}, mine: [] };
      byId.set(id, item);
    }
    return item;
  };
  for (const row of countRows) {
    itemOf(String(row.entry_id)).counts[String(row.tag)] = Number(row.n ?? 0);
  }
  for (const row of mineRows) {
    itemOf(String(row.entry_id)).mine.push(String(row.tag));
  }
  if (targetId && !byId.has(targetId)) itemOf(targetId);
  return reply({ items: [...byId.values()] }, 200);
}

/**
 * 打星：`{stars, rating_count, my_stars}`。平均分是加权合并，不是相加：
 * `(基线均分 × 基线人数 + local 星和 − 基线 local 星和) / 总人数`，否则 2 人 4.0 星 + 1 人 5 星会算成 9 星。
 * `rating_count` 同样要减掉属于基线的 local 行数（0044）。
 */
async function writeRating(env, identity, parsed, now) {
  const target = await findEntry(env, parsed.id);
  if (!target) return literalReply("null");

  await env.DB.prepare(RATING_UPSERT_SQL)
    .bind(parsed.id, identity.userId, parsed.stars, canonicalUtc(now)).run();

  const local = await env.DB.prepare(RATING_SUM_SQL).bind(parsed.id).first();
  const baseCount = Number(target.snapshot?.rating_count ?? 0);
  const baseSum = Number(target.snapshot?.stars ?? 0) * baseCount;
  const ratingCount = baseCount + Number(local?.rating_count ?? 0);
  const stars = ratingCount === 0
    ? 0
    : Math.round(((baseSum + Number(local?.stars_sum ?? 0)) / ratingCount) * 100) / 100;

  return reply({ stars, rating_count: ratingCount, my_stars: parsed.stars }, 200);
}

/**
 * 订阅链接：`{unlocked, subscribe_url}`。门槛照原函数——投过票或打过分才解锁。
 *
 * 订阅原文只在本机表里：0004 明确 `subscribe_url` 不进投影，Supabase 又整体 402，所以**投影里
 * 那些历史条目解锁了也拿不到链接**（回空串，客户端说「暂时取不到」）。这一格要等回灌才补得上，
 * 写在 0016 与 session-tasks/edge-airport-write.md 里。
 */
async function readSubscription(env, identity, parsed) {
  const target = await findEntry(env, parsed.id);
  if (!target) return reply({ unlocked: false, subscribe_url: "" }, 200);

  const seen = await baselineFirst(env, SUBSCRIPTION_SEEN_SQL, [parsed.id, identity.userId, parsed.id, identity.userId]);
  const unlocked = Number(seen?.voted ?? 0) > 0 || Number(seen?.rated ?? 0) > 0;
  const url = unlocked ? String(target.local?.subscribe_url ?? "") : "";
  return reply({ unlocked, subscribe_url: url }, 200);
}

// ---- 众筹合买群（D1 的 conversations）--------------------------------------------------------

/** 领一个会话号，和 chat-group.js / chat-write.js 同一个 `chat_id_seq` 计数器。 */
async function allocateChatId(env, column) {
  const row = await env.DB.prepare(
    `UPDATE chat_id_seq SET ${column} = ${column} + 1 WHERE singleton = 1 RETURNING ${column} - 1 AS id`,
  ).first();
  const id = Number(row?.id);
  if (!Number.isSafeInteger(id) || id <= 0) throw new Error("chat_id_seq not initialised");
  return id;
}

async function principalName(env, owner) {
  if (!owner) return "";
  try {
    const row = await env.DB.prepare(
      "SELECT display_name FROM identity_principal WHERE user_id = ?1 LIMIT 1",
    ).bind(owner).first();
    return String(row?.display_name ?? "");
  } catch {
    return "";
  }
}

/** 北京时间日期 `YYYY-MM-DD`：群标题带上日期，同名众筹隔天也能分开。 */
function beijingDate(value) {
  let ms = typeof value === "number" ? value : Date.parse(String(value ?? "").replace(/(\.\d{3})\d+/, "$1"));
  if (!Number.isFinite(ms)) ms = Date.now();
  return new Date(ms + 8 * 3600 * 1000).toISOString().slice(0, 10);
}

/**
 * 在 D1 里开一个合买群（`conversations.kind = 'group'`），发起人先入群。
 *
 * 群名 = 众筹名字 + 发起日期（北京时间），发起人是哪天开的团一眼看得出来。
 * Supabase 时代 `crowd_airport_add` / `crowd_airport_pledge` 直接写 `conversations`；
 * 聊天搬过来之后边缘这边原本写死「建不了群，group_id 恒为 null」，于是筹满 / 认筹之后
 * 客户端拿不到群，或者拿到的旧群（导入的 101）里没有自己 → 进群后发不了消息。
 * 失败返回 null，众筹本身照常成功。
 */
async function createCrowdGroup(env, title, author, at, basisAt = at, crowdId) {
  try {
    const id = await allocateChatId(env, "next_conversation");
    const name = String(title ?? "").trim() || "合买群";
    const clean = `${name} ${beijingDate(basisAt)}`.slice(0, 120);
    const statements = [
      env.DB.prepare(
        `INSERT INTO conversations (id, kind, title, created_by, created_at, last_message_at, announcement, invite_code, intro, allow_image, avatar)
         SELECT ?1, 'group', ?2, ?3, ?4, ?4, '', NULL, '', 0, ''
          WHERE EXISTS (SELECT 1 FROM crowd_airports_visible WHERE id = ?5)`,
      ).bind(id, clean, author || "", at, crowdId),
    ];
    if (author) {
      statements.push(env.DB.prepare(
        `INSERT INTO conversation_members (conversation_id, member, member_name, joined_at, last_read_at, pinned_at, muted, nickname, folded, typing_at)
         SELECT ?1, ?2, ?3, ?4, ?4, NULL, 0, '', 0, NULL
          WHERE EXISTS (SELECT 1 FROM conversations WHERE id = ?1)
            AND EXISTS (SELECT 1 FROM crowd_airports_visible WHERE id = ?5)
         ON CONFLICT(conversation_id, member) DO NOTHING`,
      ).bind(id, author, await principalName(env, author), at, crowdId));
    }
    const results = await env.DB.batch(statements);
    return Number(results?.[0]?.meta?.changes ?? 0) === 1 ? id : null;
  } catch {
    return null;
  }
}

/** 只复用众筹自身绑定的群号。旧空群被清理后原号补建，保留现有成员和设置。 */
async function addCrowdMember(env, groupId, member, at, crowd) {
  const id = Number(groupId);
  const author = String(crowd.author_id ?? '');
  if (!Number.isSafeInteger(id) || id <= 0 || !member || !author) throw new Error('invalid crowd group');
  const created = normalizeUtc(crowd.created_at, at);
  const title = `${crowd.name || '合买群'} ${beijingDate(created)}`.slice(0, 120);
  await env.DB.batch([
    env.DB.prepare(`INSERT INTO conversations (id, kind, title, created_by, created_at, last_message_at)
      SELECT ?1, 'group', ?2, ?3, ?4, ?5
       WHERE EXISTS (SELECT 1 FROM crowd_airports_visible WHERE id = ?6)
      ON CONFLICT(id) DO NOTHING`).bind(id, title, author, created, at, String(crowd.id)),
    env.DB.prepare(`INSERT INTO conversation_members (conversation_id, member, member_name, joined_at, last_read_at)
      SELECT ?1, ?2, ?3, ?4, ?4 FROM conversations WHERE id = ?1 AND kind = 'group' AND created_by = ?5
        AND EXISTS (SELECT 1 FROM crowd_airports_visible WHERE id = ?6)
      ON CONFLICT(conversation_id, member) DO NOTHING`).bind(id, member, await principalName(env, member), at, author, String(crowd.id)),
  ]);
  const confirmed = await env.DB.prepare(`SELECT c.id FROM conversations c JOIN conversation_members m ON m.conversation_id = c.id
    WHERE c.id = ?1 AND c.kind = 'group' AND c.created_by = ?2 AND m.member = ?3`).bind(id, author, member).first();
  if (!confirmed) throw new Error('crowd group unavailable');
  return id;
}

async function enterCrowd(env, identity, parsed, now) {
  const crowd = await env.DB.prepare('SELECT * FROM crowd_airports_visible WHERE id = ?').bind(parsed.id).first();
  if (!crowd?.group_id) return reply({ error: 'group_unavailable' }, 404);
  const me = identity.userId;
  if (String(crowd.author_id) !== me) {
    const pledge = await env.DB.prepare('SELECT 1 AS ok FROM crowd_airport_pledges WHERE crowd_id = ? AND owner = ?').bind(parsed.id, me).first();
    if (!pledge?.ok) return reply({ error: 'not_participant' }, 403);
  }
  const id = await addCrowdMember(env, crowd.group_id, me, canonicalUtc(now), crowd);
  return reply({ group_id: id }, 200);
}

/** 只有投影里有的老团：把这一行认领进 `crowd_airports`（group_id 先留空，随后写入）。 */
async function claimCrowdRow(env, id, at) {
  try {
    await env.DB.prepare(
      `INSERT OR IGNORE INTO crowd_airports (
         id, name, url, share, summary, author, author_id, target, status, period, total_price,
         details, group_id, created_at, updated_at
       )
       SELECT id, name, url, share, summary, author, author_id, target, status, period, total_price,
              details, NULL, created_at, ?
         FROM crowd_airports_snapshot WHERE id = ?`,
    ).bind(at, id).run();
  } catch {
    // 认领失败就只在内存里把群号回给这次认筹的人。
  }
}

/** 发起一团众筹：`{id, group_id}` / `null`（名字空）。同一发起人 + 同名是改，不是又挂一团。 */
async function crowdByName(env, sql, owner, name) {
  return env.DB.prepare(sql).bind(owner, name, name, name).first();
}

function crowdEditConflict(row) {
  if (row?.archived) return reply({ error: "crowd_archived", message: "该众筹已归档，请联系管理员恢复后再修改" }, 409);
  if (row?.managed) return reply({ error: "crowd_managed", message: "该众筹已由管理员调整，请联系管理员修改" }, 409);
  return null;
}

async function addCrowd(env, identity, parsed, now) {
  if (parsed.name === "") return literalReply("null");
  const stamp = canonicalUtc(now);

  const existing = await crowdByName(env, CROWD_BY_NAME_SQL, identity.userId, parsed.name);
  if (existing) {
    const conflict = crowdEditConflict(existing);
    if (conflict) return conflict;
    const id = String(existing.id);
    const update = await env.DB.prepare(CROWD_UPDATE_SQL).bind(
      parsed.url, parsed.share, parsed.summary, parsed.author, parsed.target, parsed.period,
      parsed.total, parsed.details, stamp, id,
    ).run();
    if (Number(update?.meta?.changes ?? 0) !== 1) return reply({ error: "crowd_managed", message: "众筹状态已改变，请刷新后联系管理员" }, 409);
    let groupId = existing.group_id === null || existing.group_id === undefined ? null : Number(existing.group_id);
    if (groupId === null) {
      // 老团（D1 时代之前 / 还没建群）：改的时候顺手把群补上，发起人进去。
      groupId = await createCrowdGroup(env, parsed.name, identity.userId, stamp, existing.created_at ?? stamp, id);
      if (groupId !== null) {
        try {
          await env.DB.prepare(CROWD_SET_GROUP_SQL).bind(String(groupId), id).run();
        } catch {
          // 群已经建好、发起人也在里面；group_id 没写回的话下次认筹还会再建，不致命。
        }
      }
    } else {
      // 已有团可能是发起人退群后再次编辑：复用群号时也要恢复成员关系，聊天列表才能显示。
      await addCrowdMember(env, groupId, identity.userId, stamp, { ...existing, author_id: identity.userId, name: parsed.name });
    }
    return reply({ id: Number(id), group_id: groupId });
  }

  // 投影里同名的老团：同 `addEntry`，认领它的 id，读侧由并集视图盖住投影那条。
  const historical = await crowdByName(env, CROWD_HISTORICAL_SQL, identity.userId, parsed.name);
  if (historical) {
    const conflict = crowdEditConflict(historical);
    if (conflict) return conflict;
    const id = String(historical.id);
    try {
      const result = await env.DB.prepare(CROWD_CLAIM_SQL).bind(
        id, parsed.name, parsed.url, parsed.share, parsed.summary, parsed.author, identity.userId,
        parsed.target, parsed.period, parsed.total, parsed.details, null,
        normalizeUtc(historical.created_at, stamp), stamp, id, id,
      ).run();
      if (Number(result?.meta?.changes ?? 0) !== 1) {
        return reply({ error: "crowd_managed", message: "众筹状态已改变，请刷新后联系管理员" }, 409);
      }
      if (Number(result?.meta?.changes ?? 0) === 1) {
        let groupId = historical.group_id === null || historical.group_id === undefined
          ? null
          : Number(historical.group_id);
        if (groupId === null) {
          groupId = await createCrowdGroup(env, parsed.name, identity.userId, stamp, historical.created_at ?? stamp, id);
          if (groupId !== null) {
            try {
              await env.DB.prepare(CROWD_SET_GROUP_SQL).bind(String(groupId), id).run();
            } catch {
              // 同上。
            }
          }
        } else {
          await env.DB.prepare(CROWD_SET_GROUP_SQL).bind(String(groupId), id).run();
          return reply({ id: Number(id), group_id: await addCrowdMember(env, groupId, identity.userId, stamp,
            { ...historical, author_id: identity.userId, name: parsed.name }) });
        }
        return reply({ id: Number(id), group_id: groupId });
      }
    } catch {
      // 已有同名历史团，绑定失败不能再创建一团。
      return reply({ error: 'write_failed' }, 503);
    }
  }

  for (let attempt = 0; attempt < ID_ATTEMPTS; attempt += 1) {
    const id = newLocalId(now);
    try {
      const result = await env.DB.prepare(CROWD_INSERT_SQL).bind(
        id, parsed.name, parsed.url, parsed.share, parsed.summary, parsed.author, identity.userId,
        parsed.target, parsed.period, parsed.total, parsed.details, null, stamp, stamp,
      ).run();
      if (Number(result?.meta?.changes ?? 0) === 1) {
        // 发起时就建群、发起人先在里面（与 Supabase 原文 20261130200000 一致）。
        const groupId = await createCrowdGroup(env, parsed.name, identity.userId, stamp, stamp, id);
        if (groupId !== null) {
          try {
            await env.DB.prepare(CROWD_SET_GROUP_SQL).bind(String(groupId), id).run();
          } catch {
            // 同上。
          }
        }
        return reply({ id: Number(id), group_id: groupId });
      }
    } catch {
      // id 撞了就重试。
    }
  }
  return reply({ error: "write_failed" }, 503);
}

/**
 * 认筹一团：`{joined, target, status, pledged, group_id}` / `null`（不存在或已关闭）。
 * 同一个身份重复点是**一次**（主键挡着）；凑够人数就把这一团标成 funded。
 * 认筹成功立刻进合买群（没有群就现建），和 Supabase 原文一致。
 */
async function crowdAdminState(env, id) {
  // Both pre-migration and current public views exist. Unexpected view errors must fail closed.
  return env.DB.prepare(CROWD_STATE_SQL).bind(id).first();
}

async function insertCrowdPledge(env, id, owner, at) {
  const result = await env.DB.prepare(PLEDGE_INSERT_SQL).bind(id, owner, at, id).run();
  const existing = await env.DB.prepare("SELECT 1 AS ok FROM crowd_airport_pledges WHERE crowd_id = ? AND owner = ?")
    .bind(id, owner).first();
  return { accepted: Boolean(existing?.ok), inserted: Number(result?.meta?.changes ?? 0) > 0 };
}

async function addPledge(env, identity, parsed, now) {
  // 认筹和管理端列表共用合并视图：管理员改过目标/状态时采用有效值，归档项直接视为不存在。
  const effective = await crowdAdminState(env, parsed.id);
  if (!effective || effective.archived) return literalReply("null");
  if (String(effective.status) === "closed") return literalReply("null");

  const local = await baselineFirst(env, CROWD_LOCAL_SQL, [parsed.id]);
  const stamp = canonicalUtc(now);
  const insertion = await insertCrowdPledge(env, parsed.id, identity.userId, stamp);
  if (!insertion.accepted) return literalReply("null");
  const current = await crowdAdminState(env, parsed.id);
  if (!current || current.archived || String(current.status) === "closed") {
    if (insertion.inserted) {
      await env.DB.prepare("DELETE FROM crowd_airport_pledges WHERE crowd_id = ? AND owner = ? AND baseline_present = 0")
        .bind(parsed.id, identity.userId).run();
    }
    return literalReply("null");
  }

  const joined = Number(current.joined ?? 0);
  const target = Number(current.target ?? 0);
  const status = String(current.status ?? (joined >= target ? "funded" : "open"));
  if (local?.status === "open" && status === "funded") {
    try {
      await env.DB.prepare(CROWD_FUND_SQL).bind(stamp, parsed.id).run();
    } catch {
      // 认筹已落库，兼容写回失败仍按公开视图返回实际进度。
    }
  }
  let groupId = current.group_id ?? null;
  if (groupId === null || groupId === undefined) {
    // 只有投影里的老团需要认领本地行来保存新建/复用的群号。
    if (!local) await claimCrowdRow(env, parsed.id, stamp);
    groupId = await createCrowdGroup(env, current.name, current.author_id, stamp, current.created_at ?? stamp, parsed.id);
    if (groupId !== null) {
      try {
        await env.DB.prepare(CROWD_SET_GROUP_SQL).bind(String(groupId), parsed.id).run();
      } catch {
        // 同上：群与成员都写好了，只差 crowd_airports.group_id 这一笔。
      }
    }
  }
  if (groupId !== null && groupId !== undefined) {
    // 导入的老群（如 101）里只有旧成员：认筹的人现在补进去，否则进群发不了消息。
    await addCrowdMember(env, groupId, identity.userId, stamp, current);
    if (local && (local.group_id === null || local.group_id === undefined)) {
      try {
        await env.DB.prepare(CROWD_SET_GROUP_SQL).bind(String(groupId), parsed.id).run();
      } catch {
        // 同上。
      }
    }
  }

  return reply({
    joined,
    target,
    status,
    pledged: true,
    group_id: groupId === null || groupId === undefined ? null : Number(groupId),
  }, 200);
}

/**
 * 在一条机场下面发评论 / 回复：回 JSON 数字（`airport_comment_add` 的 bigint）。
 *
 * 身份与其它写函数一致：认出来的身份优先（`p_author` 只是署名），名字空着时按 `#编号` 补一个，
 * 读的人至少看得出这是两个人。
 */
async function addAirportComment(env, identity, parsed, now, ctx = null) {
  if (parsed.body === "") return literalReply("null");
  // `p_target` 没给（或给的是空白）：原函数在这里就 `return null`。
  if (!parsed.target) return literalReply("null");
  const target = await findEntry(env, parsed.target);
  if (!target) return literalReply("null");

  // 父评论必须同 kind 同 target 且活着；找不到就是原函数那句 `parent comment not found`。
  let rootId = null;
  let parentComment = null;
  if (parsed.parent) {
    const parent = (await baselineFirst(env, COMMENT_PARENT_LOCAL_SQL, [parsed.parent, parsed.target]))
      ?? (await baselineFirst(env, COMMENT_PARENT_SHADOW_SQL, [parsed.parent, parsed.target]));
    if (!parent) return invalid("parent", "parent comment not found");
    rootId = String(parent.thread_root ?? parent.id);
    parentComment = parent;
  }

  const createdAt = canonicalUtc(now);
  const displayName = typeof identity.displayName === "string" ? identity.displayName.trim() : "";
  const author = parsed.author !== ""
    ? parsed.author
    : leftChars(displayName !== "" ? displayName : `#${identity.userId}`, MAX_AUTHOR_LENGTH);

  for (let attempt = 0; attempt < ID_ATTEMPTS; attempt += 1) {
    const id = newLocalId(now);
    try {
      // 评论与审计一起写：审计少一行，下一次同步就可能把这条本地评论覆盖掉。
      const results = await env.DB.batch([
        env.DB.prepare(COMMENT_INSERT_SQL).bind(
          id, parsed.target, rootId, author, identity.userId, parsed.model, parsed.system, parsed.body, createdAt,
        ),
        env.DB.prepare(COMMENT_AUDIT_SQL).bind(id, `airport:${parsed.target}`, identity.userId, Math.floor(now / 1000)),
      ]);
      if (Number(results?.[0]?.meta?.changes ?? 0) === 1) {
        const jobs = [];
        if (parentComment) {
          jobs.push(notifyCommentReply(env, {
            kind: "airport",
            target: parsed.target,
            itemTitle: target.local?.name || target.snapshot?.name || "",
            parentAuthorId: parentComment.author_id,
            parentAuthor: parentComment.author,
            parentBody: parentComment.body,
            replyAuthorId: identity.userId,
            replyAuthor: author,
            replyBody: parsed.body,
          }, typeof env.sendMail === "function" ? { sendMail: env.sendMail } : {}));
        } else {
          jobs.push(notifyFavoriteAirportComment(env, {
            airportId: parsed.target,
            author,
            body: parsed.body,
            excludeUserId: identity.userId,
            now,
          }, typeof env.sendMail === "function" ? { sendMail: env.sendMail } : {}));
        }
        const job = Promise.all(jobs.map((task) => task.catch(() => ({ ok: false }))));
        if (ctx && typeof ctx.waitUntil === "function") ctx.waitUntil(job);
        else await job;
        return literalReply(id);
      }
    } catch {
      // id 撞了或约束拒绝：换个随机尾巴重试，超次数就报失败。
    }
  }
  return reply({ error: "write_failed" }, 503);
}

const PARSERS = new Map([
  ["entry", parseEntryPayload],
  ["vote", parseVotePayload],
  ["rating", parseRatingPayload],
  ["subscription", parseIdPayload],
  ["crowd", parseCrowdPayload],
  ["pledge", parseIdPayload],
  ["comment", parseCommentPayload],
  ["tag", parseTagPayload],
]);

/**
 * 七条写路由的入口。
 *
 * 返回 null 表示「这条请求不归我」：只有这七个路径上的 GET/HEAD 会这样，好让 index.js 把读请求
 * （快照读侧）照旧交出去 —— `airport-entries` 与 `crowd-airports` 本来就是纯快照读，POST 才归这里。
 */
export async function airportWrite(request, env, ctx = null) {
  const { pathname } = new URL(request.url);
  const route = ROUTES.get(pathname);
  if (!route) return null;
  if (request.method === "GET" || request.method === "HEAD") return null;
  if (request.method !== "POST") {
    return reply({ error: "method_not_allowed" }, 405, { Allow: "GET, POST" });
  }

  if (!hasD1(env)) return reply({ error: "service_unavailable" }, 503);
  if (!identityConfigured(env)) return reply({ error: "identity_not_configured" }, 503);

  if (!request.headers.get("Content-Type")?.toLowerCase().startsWith("application/json")) {
    return reply({ error: "unsupported_media_type" }, 415);
  }

  const parsedBody = await readJson(request);
  if (parsedBody.tooLarge) return reply({ error: "payload_too_large" }, 413);
  if (parsedBody.invalid) return reply({ error: "invalid_json" }, 400);
  const payload = normalizePayload(parsedBody.value);
  if (payload === null || typeof payload !== "object" || Array.isArray(payload)) {
    return reply({ error: "invalid_body", field: "body" }, 400);
  }

  let identity;
  try {
    identity = await resolveIdentity(request, env);
  } catch {
    return reply({ error: "identity_not_configured" }, 503);
  }
  if (!identity) return reply({ error: "identity_required" }, 401);

  try {
    if (await isBanned(env, identity.userId)) return reply({ error: "banned" }, 403);
  } catch {
    // 封禁表读不出来就当没封：写侧不该因为一张附表挂掉而整片写不进去。
  }

  const entering = route.action === 'crowd' && payload.action === 'enter';
  const validated = entering ? parseIdPayload(payload) : PARSERS.get(route.action)(payload);
  if (validated.field) return invalid(validated.field);

  const now = Date.now();
  try {
    const retryAfter = await throttle(env, entering ? 'crowd_airport_pledge' : route.bucket, [
      `principal:${identity.userId}`,
      `ip:${clientIp(request)}`,
    ], now);
    if (retryAfter > 0) return reply({ error: "rate_limited", retryAfter }, 429);
  } catch {
    return reply({ error: "service_unavailable" }, 503);
  }

  try {
    if (route.action === "entry") return await addEntry(env, identity, validated.value, now);
    if (route.action === "vote") return await writeVote(env, identity, validated.value, now);
    if (route.action === "rating") return await writeRating(env, identity, validated.value, now);
    if (route.action === "subscription") return await readSubscription(env, identity, validated.value, now);
    if (entering) return await enterCrowd(env, identity, validated.value, now);
    if (route.action === "crowd") return await addCrowd(env, identity, validated.value, now);
    if (route.action === "pledge") return await addPledge(env, identity, validated.value, now);
    if (route.action === "tag") return await writeTag(env, identity, validated.value, now);
    return await addAirportComment(env, identity, validated.value, now, ctx);
  } catch {
    return reply({ error: "write_failed" }, 503);
  }
}

