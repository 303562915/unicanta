// 帖子域写侧：D1 是权威写入点。
//
// 背景与 comment-write.js / vote-write.js 完全一样：Supabase 数据面整体 402（`exceed_egress_quota`），
// `post_add` / `post_comment_add` / `post_boost_add` / `sponsor_add` 一起写不进去。所以照那两份的骨架
// 来：按 `method + pathname` 分发，身份只认请求头里的 token（`Authorization: Bearer` /
// `X-Canta-Token`），`identity_ban` 命中就 403，限速走 0007 的 `write_throttle`（principal + IP 双 key）。
//
// 四条路由（都是 POST；GET/HEAD 一律返回 null，好让 index.js 把读请求继续交给快照读侧）：
//   POST /api/v1/posts           ← `post_add`
//   POST /api/v1/post-comments   ← `post_comment_add`
//   POST /api/v1/post-boosts     ← `post_boost_add`
//   POST /api/v1/sponsor-entries ← `sponsor_add`
//
// 回包照 Supabase 原函数：**业务拒绝不是 HTTP 错误**，是 200 + `{ok:false,error}` / `{ok:false,reason}`
// —— 客户端 `CommunityRpc.post` 只在 2xx 时读正文，把它做成 4xx 会掉进"网络没通"那一支，用户就看不到
// 「正文太短」这种该显示给他的理由。只有请求本身畸形（字段类型不对）才 400。
//
// 票数/条数这类聚合沿用 vote-write 的口径：**快照基线 + 本机新行**。历史行拆不回逐个人，所以
// `posts_snapshot.comments` 是基线，加上本机 `post_comments` 里这条帖子的行数就是回帖总数。

import { identityConfigured, resolveIdentity } from "./identity.js";

const POSTS_PATH = "/api/v1/posts";
const POST_COMMENTS_PATH = "/api/v1/post-comments";
const POST_BOOSTS_PATH = "/api/v1/post-boosts";
const SPONSOR_PATH = "/api/v1/sponsor-entries";

// 路径 → 动作 + 限速桶。桶名沿用 Supabase 的 `private.throttle_write('<bucket>', max, 60)`。
const ROUTES = new Map([
  [POSTS_PATH, { action: "post", bucket: "post_add" }],
  [POST_COMMENTS_PATH, { action: "comment", bucket: "post_comment_add" }],
  [POST_BOOSTS_PATH, { action: "boost", bucket: "post_boost_add" }],
  [SPONSOR_PATH, { action: "sponsor", bucket: "sponsor_add" }],
]);

// 额度照 Supabase 原函数：`post_add` 3、`post_comment_add` 20、`sponsor_add` 6，每分钟；
// 「顶一下」的 `post_boost_add` 原文不在本地，取与 `post_like` 同档的 40。
const WINDOW_SECONDS = 60;
const QUOTA = new Map([
  ["post_add", 3],
  ["post_comment_add", 20],
  ["post_boost_add", 40],
  ["sponsor_add", 6],
]);

// 长度口径逐个对齐 Supabase 的 left()/CHECK：标题 120、正文 8000、署名 60、分类 20、标签 5×20；
// 回帖 4000；「顶一下」40（0006 的 `post_boosts_snapshot.body` 同一口径）；赞助署名 40、附言 200。
const MAX_TITLE_LENGTH = 120;
const MAX_POST_BODY_LENGTH = 8000;
const MAX_AUTHOR_LENGTH = 60;
const MAX_CATEGORY_LENGTH = 20;
const MAX_TAGS = 5;
const MAX_TAG_LENGTH = 20;
const MAX_COMMENT_LENGTH = 4000;
const MAX_BOOST_LENGTH = 40;
const MAX_SPONSOR_NAME_LENGTH = 40;
const MAX_SPONSOR_NOTE_LENGTH = 200;
const MAX_SPONSOR_AMOUNT = 100000;
const MAX_ID_LENGTH = 20;
const MAX_BODY_BYTES = 8 * 1024;
const ID_ATTEMPTS = 3;

// 反水帖：正文（文字部分）必须**大于** 100 字符 —— 用户明确要求过的硬规则，`post_add` 里是
// `char_length(btrim(body_text)) <= 100` 即拒。只挡发帖，不挡回帖。
const POST_BODY_MIN_CHARS = 100;
// 同一身份 60 秒内只收一帖（`post_add` 里那条按身份的闸，按 IP 的限速拦不住换代理连发）。
const POST_COOLDOWN_SECONDS = 60;
// 24 小时内同一笔同额赞助算重复（`sponsor_add` 里的 `created_at > now() - interval '24 hours'`）。
const DUPLICATE_WINDOW_SECONDS = 24 * 60 * 60;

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

const POST_LAST_SQL = `SELECT max(created_at) AS last_post FROM community_posts WHERE author_id = ?`;
const POST_INSERT_SQL = `
  INSERT INTO community_posts (
    id, title, body, author, author_id, category, tags_json, pinned, locked, origin, created_at, updated_at
  ) VALUES (?, ?, ?, ?, ?, ?, ?, 0, 0, 'local', ?, ?)
`;
const POST_LOCAL_SQL = `SELECT id, locked FROM community_posts WHERE id = ?`;

// 目标帖子可能在两张表里：本机新发的在 `community_posts`，历史帖子只有 0002/0006 的投影。
// 两个都查，否则「回复一条老帖」会被当成「这个帖子不在了」。
const POST_SNAPSHOT_SQL = `SELECT id, locked FROM posts_snapshot WHERE id = ?`;
const POST_SNAPSHOT_COMMENTS_SQL = `SELECT comments FROM posts_snapshot WHERE id = ?`;

const COMMENT_INSERT_SQL = `
  INSERT INTO post_comments (
    id, post_id, body, author, author_id, reply_to_id, reply_to_author, created_at, origin
  ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, 'local')
`;
// 被引用的那一楼同样可能在本地或投影里；两边都按 (id, post_id) 找，找不到就当没带引用。
const COMMENT_REPLY_LOCAL_SQL = `SELECT id, author FROM post_comments WHERE id = ? AND post_id = ?`;
const COMMENT_REPLY_SNAPSHOT_SQL = `SELECT id, author FROM post_comments_snapshot WHERE id = ? AND post_id = ?`;
const COMMENT_COUNT_SQL = `SELECT count(*) AS total FROM post_comments WHERE post_id = ?`;

// 一人一帖只有一条：`post_boosts(post_id, author_id)` 上的唯一索引就是幂等的全部。第二次发
// changes=0，回 `already`（与 Supabase 的唯一索引同一个语义）。
const BOOST_INSERT_SQL = `
  INSERT INTO post_boosts (id, post_id, body, author, author_id, created_at, origin)
  VALUES (?, ?, ?, ?, ?, ?, 'local')
  ON CONFLICT(post_id, author_id) DO NOTHING
`;
const BOOST_SNAPSHOT_SQL = `SELECT 1 AS one FROM post_boosts_snapshot WHERE post_id = ? AND author_id = ?`;

const SPONSOR_DUPLICATE_LOCAL_SQL = `
  SELECT id FROM sponsor_entries
   WHERE owner = ? AND kind = ? AND amount_yuan = ? AND hidden = 0 AND created_at > ?
   ORDER BY created_at DESC LIMIT 1
`;
const SPONSOR_DUPLICATE_SNAPSHOT_SQL = `
  SELECT id FROM sponsor_entries_snapshot
   WHERE owner = ? AND kind = ? AND amount_exact = ? AND created_at > ?
   ORDER BY created_at DESC LIMIT 1
`;
const SPONSOR_INSERT_SQL = `
  INSERT INTO sponsor_entries (id, owner, name, amount_yuan, token_count, kind, note, anonymous, hidden, source, created_at)
  VALUES (?, ?, ?, ?, 0, ?, ?, ?, 0, 'edge', ?)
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
 * 成功的字面量回包：`post_add` 认不出身份/标题空时回 JSON `null`，这里也一样。
 * 客户端读的是 `json.parseToJsonElement(text)`，所以包的形状必须逐字对准。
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

/** 业务拒绝：200 + `{ok:false,...}`，与原函数一样（客户端只在 2xx 时读正文）。 */
function refusal(body) {
  return reply({ ok: false, ...body }, 200);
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
 * 本地 id 与 comment-write.js 同一个做法：「毫秒 ×1000 + 三位随机数」。16 位十进制，客户端当 long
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

function charCount(value) {
  return Array.from(String(value ?? "")).length;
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

function invalid(field) {
  return reply({ error: "invalid_body", field }, 400);
}

/** 基线读失败当空：投影缺一行不该让这次写 503。 */
async function baselineFirst(env, sql, params) {
  try {
    return await env.DB.prepare(sql).bind(...params).first();
  } catch {
    return null;
  }
}

/**
 * 客户端现在发的是 Supabase 的函数式参数名（`p_title` / `p_body` / `p_post_id` / `p_amount_yuan` …），
 * 而这条端点自己用短名。做一层别名映射，端点就能直接顶替那四个 RPC：客户端只改 URL，body 一个字不用动。
 *
 * 只在短名缺席时才看长名，所以两种写法混发也不会打架。`p_owner` / `p_voter` / `p_author_id` 这类
 * 自报身份字段**不映射**：身份只认 token。
 */
const PARAM_ALIASES = {
  title: ["p_title"],
  body: ["p_body"],
  author: ["p_author"],
  category: ["p_category"],
  tags: ["p_tags"],
  postId: ["p_post_id"],
  replyToId: ["p_reply_to_id"],
  amount: ["p_amount_yuan", "p_amount"],
  kind: ["p_kind"],
  name: ["p_name"],
  note: ["p_note"],
  anonymous: ["p_anonymous"],
};

function normalizePayload(payload) {
  if (payload === null || typeof payload !== "object" || Array.isArray(payload)) return payload;
  const normalized = { ...payload };
  for (const [canonical, aliases] of Object.entries(PARAM_ALIASES)) {
    if (normalized[canonical] !== undefined && normalized[canonical] !== null) continue;
    const alias = aliases.find((name) => normalized[name] !== undefined && normalized[name] !== null);
    if (alias !== undefined) normalized[canonical] = normalized[alias];
  }
  if (normalized.replyToId === 0 || normalized.replyToId === "0") normalized.replyToId = null;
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

/** 金额：接受 JSON 数字与数字字符串；读不懂返回 null（调用方转 400）。 */
function parseAmount(value) {
  if (value === undefined || value === null) return 0;
  if (typeof value === "number" && Number.isFinite(value)) return value;
  if (typeof value === "string" && value.trim() !== "") {
    const parsed = Number(value);
    return Number.isFinite(parsed) ? parsed : null;
  }
  return null;
}

/** 标签：去空、去重、每个截 20 字、最多 5 个 —— 与 `post_add` 里那段 array(...) 一致，多的直接丢。 */
function normalizeTags(tags) {
  const seen = new Set();
  const result = [];
  for (const tag of tags) {
    const text = leftChars(String(tag).trim(), MAX_TAG_LENGTH);
    if (text === "" || seen.has(text)) continue;
    seen.add(text);
    result.push(text);
    if (result.length >= MAX_TAGS) break;
  }
  return result;
}

function parsePostPayload(payload) {
  for (const field of ["title", "body", "author", "category"]) {
    if (payload[field] !== undefined && payload[field] !== null && typeof payload[field] !== "string") {
      return { field };
    }
  }
  let tags = [];
  if (payload.tags !== undefined && payload.tags !== null) {
    if (!Array.isArray(payload.tags) || payload.tags.some((tag) => typeof tag !== "string")) {
      return { field: "tags" };
    }
    tags = normalizeTags(payload.tags);
  }
  return {
    value: {
      title: leftChars((payload.title ?? "").trim(), MAX_TITLE_LENGTH),
      // 正文只截不 trim：btrim 只用在 100 字门槛那一次判断上，存下去的是原文（与原函数一致）。
      body: leftChars(payload.body ?? "", MAX_POST_BODY_LENGTH),
      author: leftChars((payload.author ?? "").trim(), MAX_AUTHOR_LENGTH),
      category: leftChars((payload.category ?? "").trim(), MAX_CATEGORY_LENGTH),
      tags,
    },
  };
}

function parseCommentPayload(payload) {
  const postId = parseId(payload.postId);
  if (!postId) return { field: "postId" };
  if (payload.body !== undefined && payload.body !== null && typeof payload.body !== "string") {
    return { field: "body" };
  }
  if (payload.author !== undefined && payload.author !== null && typeof payload.author !== "string") {
    return { field: "author" };
  }
  let replyToId = null;
  if (payload.replyToId !== undefined && payload.replyToId !== null) {
    replyToId = parseId(payload.replyToId);
    if (!replyToId) return { field: "replyToId" };
  }
  return {
    value: {
      postId,
      body: leftChars((payload.body ?? "").trim(), MAX_COMMENT_LENGTH),
      author: leftChars((payload.author ?? "").trim(), MAX_AUTHOR_LENGTH),
      replyToId,
    },
  };
}

function parseBoostPayload(payload) {
  const postId = parseId(payload.postId);
  if (!postId) return { field: "postId" };
  if (payload.body !== undefined && payload.body !== null && typeof payload.body !== "string") {
    return { field: "body" };
  }
  if (payload.author !== undefined && payload.author !== null && typeof payload.author !== "string") {
    return { field: "author" };
  }
  return {
    value: {
      postId,
      body: (payload.body ?? "").trim(),
      author: leftChars((payload.author ?? "").trim(), MAX_AUTHOR_LENGTH),
    },
  };
}

function parseSponsorPayload(payload) {
  const amount = parseAmount(payload.amount);
  if (amount === null) return { field: "amount" };
  if (payload.kind !== undefined && payload.kind !== null && typeof payload.kind !== "string") {
    return { field: "kind" };
  }
  if (payload.name !== undefined && payload.name !== null && typeof payload.name !== "string") {
    return { field: "name" };
  }
  if (payload.note !== undefined && payload.note !== null && typeof payload.note !== "string") {
    return { field: "note" };
  }
  const anonymous = parseBool(payload.anonymous);
  if (anonymous === null) return { field: "anonymous" };

  let kind = String(payload.kind ?? "money").trim().toLowerCase();
  if (kind !== "money" && kind !== "ai" && kind !== "other") kind = "money";

  return {
    value: {
      amount,
      kind,
      name: leftChars((payload.name ?? "").trim(), MAX_SPONSOR_NAME_LENGTH),
      note: leftChars((payload.note ?? "").trim(), MAX_SPONSOR_NOTE_LENGTH),
      anonymous: anonymous === true,
    },
  };
}

/**
 * 目标帖子：本机权威表优先，其次投影。投影表可能还没建（0011 只建本机那张），读失败当没有。
 * 返回 `{id, locked}` 或 null。
 */
async function findPost(env, postId) {
  const local = await baselineFirst(env, POST_LOCAL_SQL, [postId]);
  if (local) return local;
  return baselineFirst(env, POST_SNAPSHOT_SQL, [postId]);
}

/** 发一帖：`{id}` / `null`（标题空）/ `{ok:false,error}`（水帖、一分钟一帖）。 */
async function addPost(env, identity, parsed, now) {
  if (parsed.title === "") return literalReply("null");

  // 顺序照原函数：先 100 字闸，再按身份的 60 秒闸。
  if (charCount(parsed.body.trim()) <= POST_BODY_MIN_CHARS) {
    return refusal({ error: "正文太短，至少写满 100 字再发" });
  }

  const last = await baselineFirst(env, POST_LAST_SQL, [identity.userId]);
  const lastPost = last?.last_post === undefined || last?.last_post === null ? "" : String(last.last_post);
  if (lastPost !== "" && lastPost > canonicalUtc(now - POST_COOLDOWN_SECONDS * 1000)) {
    return refusal({ error: "刚发过一帖，等一分钟再发" });
  }

  const createdAt = canonicalUtc(now);
  const tags = JSON.stringify(parsed.tags);
  for (let attempt = 0; attempt < ID_ATTEMPTS; attempt += 1) {
    const id = newLocalId(now);
    try {
      const result = await env.DB.prepare(POST_INSERT_SQL)
        .bind(id, parsed.title, parsed.body, parsed.author, identity.userId, parsed.category, tags, createdAt, createdAt)
        .run();
      if (Number(result?.meta?.changes ?? 0) === 1) return reply({ id: Number(id) }, 200);
    } catch {
      // id 撞了或约束拒绝：换个随机尾巴重试，超次数就报失败（不吞成 200）。
    }
  }
  return reply({ error: "write_failed" }, 503);
}

/** 回一帖：`{id, comments, reply_to_id, reply_to_author}`，`comments` 是回完之后的回帖总数。 */
async function addPostComment(env, identity, parsed, now) {
  const target = await findPost(env, parsed.postId);
  if (!target) return refusal({ error: "这个帖子不在了" });
  if (Number(target.locked ?? 0) === 1) return refusal({ error: "这个帖子已经锁了，回不了" });
  if (parsed.body === "") return refusal({ error: "回帖不能是空的" });

  // 引用目标必须属于同一条帖子；对不上就当没带（引用是附加信息，不值得为它扔掉整条回帖）。
  let replyToId = null;
  let replyToAuthor = "";
  if (parsed.replyToId) {
    const quoted = (await baselineFirst(env, COMMENT_REPLY_LOCAL_SQL, [parsed.replyToId, parsed.postId]))
      ?? (await baselineFirst(env, COMMENT_REPLY_SNAPSHOT_SQL, [parsed.replyToId, parsed.postId]));
    if (quoted) {
      replyToId = String(quoted.id);
      replyToAuthor = leftChars(quoted.author ?? "", MAX_AUTHOR_LENGTH);
    }
  }

  const createdAt = canonicalUtc(now);
  for (let attempt = 0; attempt < ID_ATTEMPTS; attempt += 1) {
    const id = newLocalId(now);
    try {
      const result = await env.DB.prepare(COMMENT_INSERT_SQL)
        .bind(id, parsed.postId, parsed.body, parsed.author, identity.userId, replyToId, replyToAuthor, createdAt)
        .run();
      if (Number(result?.meta?.changes ?? 0) !== 1) continue;
      const local = await baselineFirst(env, COMMENT_COUNT_SQL, [parsed.postId]);
      const base = await baselineFirst(env, POST_SNAPSHOT_COMMENTS_SQL, [parsed.postId]);
      const comments = Number(base?.comments ?? 0) + Number(local?.total ?? 0);
      return reply({
        id: Number(id),
        comments,
        reply_to_id: replyToId === null ? null : Number(replyToId),
        reply_to_author: replyToAuthor,
      }, 200);
    } catch {
      // 同上：撞 id 就重试，写不进去就报失败。
    }
  }
  return reply({ error: "write_failed" }, 503);
}

/** 顶一下：`{ok:true}` / `{ok:false,reason}`（`already` / `too_long` / `empty` / `no_post`）。 */
async function addPostBoost(env, identity, parsed, now) {
  const target = await findPost(env, parsed.postId);
  if (!target) return refusal({ reason: "no_post" });
  if (parsed.body === "") return refusal({ reason: "empty" });
  if (charCount(parsed.body) > MAX_BOOST_LENGTH) return refusal({ reason: "too_long" });

  // 投影里已经有这一条 = 他在 Supabase 时代顶过：唯一索引的语义要跨两边一起成立。
  const seen = await baselineFirst(env, BOOST_SNAPSHOT_SQL, [parsed.postId, identity.userId]);
  if (seen) return refusal({ reason: "already" });

  const createdAt = canonicalUtc(now);
  for (let attempt = 0; attempt < ID_ATTEMPTS; attempt += 1) {
    const id = newLocalId(now);
    try {
      const result = await env.DB.prepare(BOOST_INSERT_SQL)
        .bind(id, parsed.postId, parsed.body, parsed.author, identity.userId, createdAt)
        .run();
      const changes = Number(result?.meta?.changes ?? 0);
      // changes = 0 是 ON CONFLICT DO NOTHING 命中了 (post_id, author_id)：同一个人只留一条。
      return changes === 1 ? reply({ ok: true }, 200) : refusal({ reason: "already" });
    } catch {
      // 撞 id 就重试。
    }
  }
  return reply({ error: "write_failed" }, 503);
}

/** 记一笔赞助：`{id, duplicate}` / `null`（金额记成 0 的 money 那一笔）。 */
async function addSponsorEntry(env, identity, parsed, now) {
  // `ai` / `other` 不带钱，金额一律按 0；`money` 夹在 0..上限，并保留两位（8.8 记成 8.8，别让浮点尾巴进榜）。
  const amount = parsed.kind === "money"
    ? Math.round(Math.min(Math.max(parsed.amount, 0), MAX_SPONSOR_AMOUNT) * 100) / 100
    : 0;
  if (parsed.kind === "money" && amount === 0) return literalReply("null");

  const since = canonicalUtc(now - DUPLICATE_WINDOW_SECONDS * 1000);
  const duplicate = (await baselineFirst(env, SPONSOR_DUPLICATE_LOCAL_SQL, [identity.userId, parsed.kind, amount, since]))
    ?? (await baselineFirst(env, SPONSOR_DUPLICATE_SNAPSHOT_SQL, [identity.userId, parsed.kind, amount, since]));
  if (duplicate) return reply({ id: Number(duplicate.id), duplicate: true }, 200);

  const createdAt = canonicalUtc(now);
  for (let attempt = 0; attempt < ID_ATTEMPTS; attempt += 1) {
    const id = newLocalId(now);
    try {
      const result = await env.DB.prepare(SPONSOR_INSERT_SQL)
        .bind(id, identity.userId, parsed.name, amount, parsed.kind, parsed.note, parsed.anonymous ? 1 : 0, createdAt)
        .run();
      if (Number(result?.meta?.changes ?? 0) === 1) return reply({ id: Number(id), duplicate: false }, 200);
    } catch {
      // 撞 id 就重试。
    }
  }
  return reply({ error: "write_failed" }, 503);
}

/**
 * 四条写路由的入口。
 *
 * 返回 null 表示「这条请求不归我」：只有这四个路径上的 GET/HEAD 会这样，好让 index.js 把读请求
 * （快照读侧）照旧交出去。
 */
export async function postWrite(request, env) {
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

  const validated = route.action === "post"
    ? parsePostPayload(payload)
    : route.action === "comment"
      ? parseCommentPayload(payload)
      : route.action === "boost"
        ? parseBoostPayload(payload)
        : parseSponsorPayload(payload);
  if (validated.field) return invalid(validated.field);

  const now = Date.now();
  try {
    const retryAfter = await throttle(env, route.bucket, [
      `principal:${identity.userId}`,
      `ip:${clientIp(request)}`,
    ], now);
    if (retryAfter > 0) return reply({ error: "rate_limited", retryAfter }, 429);
  } catch {
    return reply({ error: "service_unavailable" }, 503);
  }

  try {
    if (route.action === "post") return await addPost(env, identity, validated.value, now);
    if (route.action === "comment") return await addPostComment(env, identity, validated.value, now);
    if (route.action === "boost") return await addPostBoost(env, identity, validated.value, now);
    return await addSponsorEntry(env, identity, validated.value, now);
  } catch {
    return reply({ error: "write_failed" }, 503);
  }
}
