// 聊天读侧：`/api/v1/chat` 上那 8 个只读 RPC 的 D1 版。
//
// 原文权威定义在 Supabase（`public.conversations_for` / `conversation_detail` / `conversation_live` /
// `messages_for` / `messages_before` / `messages_after` / `messages_pinned` / `messages_search`，
// 最后一次 `create or replace` 分散在 20261127~20261206 那七个迁移里）。这里逐条照抄它们的
// 判定口径与**返回形状**，只把数据源换成 D1 —— 客户端 `SocialRepository` 那边的 `rpc(name, body)`
// 原样发过来，形状差一个字段就会让聊天页画错，所以下面每个 builder 都注释了它对应原文哪一段。
//
// 走 POST 而不是 GET + 查询串，理由不是风格：这些函数都吃 `p_owner` / `p_conversation` /
// `p_offset` / `p_limit` / `p_query` 这类参数，并且**身份由 token 决定**。POST + JSON body 与
// 客户端现有的 `rpc(name, payload)` 一一对应，切流时那层仓储只需要换掉"发到哪儿"，不换"发什么"。
//
// 身份：一律要求认得出 token（`resolveIdentity`）。原文这些函数 `grant execute ... to anon`、
// `p_owner` 是普通参数，谁都能冒充谁；边缘这一侧不保留那个口子 —— 聊天内容不是公开数据，
// 认不出 token 就 401，`body.owner` 只当**校验**用（与 token 不一致直接 403），不当身份用。
//
// 限速：原文每个函数第一行 `private.throttle_write('<bucket>', <max>, 60)`。D1 侧同一个闸是
// `write_throttle` 表（见 0012），但那是**写**表的；读口按 IP 计数会把这台 Worker 的每个读变成
// 一次读+一次写。这里先不接限速，靠 Cloudflare 侧的速率规则兜（切流前确认规则已存在）。

import { resolveIdentity } from "./identity.js";
import { titlesOfOwners } from "./title-read.js";

export const CHAT_PATH = "/api/v1/chat";

/** 原文 `left(btrim(coalesce(p_owner,'')), 40)`，空串当没有。 */
const MAX_OWNER_LENGTH = 40;
const MAX_BODY_BYTES = 16 * 1024;
const MAX_QUERY_LENGTH = 80;
/** 「正在输入」的存活窗口：原文 `typing_at > now() - interval '8 seconds'`。 */
const TYPING_WINDOW_MS = 8_000;
const MAX_MEMBERS_IN_DETAIL = 200;

function jsonResponse(value, status, headers = {}) {
  return new Response(JSON.stringify(value), {
    status,
    headers: {
      // 每个答案都按身份算，同一 URL 对不同人不同 —— 不能被共享缓存。
      "Cache-Control": "private, no-store",
      "Content-Type": "application/json; charset=utf-8",
      "X-Content-Type-Options": "nosniff",
      ...headers,
    },
  });
}

function fail(status, error, message) {
  return jsonResponse({ error, message }, status);
}

function hasD1(env) {
  return Boolean(env) && typeof env.DB?.prepare === "function";
}

/** 27 位规范 UTC（六位小数 + Z），与写侧 canonicalUtc() 同一形状，文本序即时间序。 */
function canonicalUtc(ms) {
  const iso = new Date(ms).toISOString();
  return `${iso.slice(0, 19)}${iso.slice(19, 23)}000Z`;
}

function normalizeOwner(value) {
  if (typeof value !== "string") return "";
  return value.trim().slice(0, MAX_OWNER_LENGTH);
}

/** 会话号 / 消息号：正整数。原文是 bigint 参数，传字符串 PostgREST 也会转；这里显式转。 */
function toId(value, { allowNull = false } = {}) {
  if (value === null || value === undefined || value === "") return allowNull ? null : null;
  const n = typeof value === "number" ? value : Number(String(value).trim());
  return Number.isSafeInteger(n) && n > 0 ? n : null;
}

function toLimit(value, fallback, max) {
  const n = Number(value);
  if (!Number.isFinite(n)) return fallback;
  return Math.min(Math.max(Math.trunc(n), 1), max);
}

function toOffset(value) {
  const n = Number(value);
  if (!Number.isFinite(n)) return 0;
  return Math.max(Math.trunc(n), 0);
}

/** `mentions_json` 列 → 原文的 `text[]`。坏数据当空数组，不让一条脏行拖垮整页。 */
function parseMentions(raw) {
  if (typeof raw !== "string" || raw.length === 0) return [];
  try {
    const parsed = JSON.parse(raw);
    return Array.isArray(parsed) ? parsed.map((v) => String(v)) : [];
  } catch {
    return [];
  }
}

/** 原文 `coalesce(nullif(social_name(x),''), fallback, '')`。 */
function displayName(display, fallback) {
  const name = typeof display === "string" ? display.trim() : "";
  if (name !== "") return name;
  return typeof fallback === "string" ? fallback : "";
}

// ---------------------------------------------------------------------------------------------
// 公共小查询
// ---------------------------------------------------------------------------------------------

const MEMBER_SQL = `SELECT 1 AS ok FROM conversation_members WHERE conversation_id = ?1 AND member = ?2 LIMIT 1`;

const CONVERSATION_SQL = `SELECT id, kind, title, created_by, avatar, announcement, intro, allow_image, created_at
                            FROM conversations WHERE id = ?1 LIMIT 1`;

async function isMember(env, conversationId, me) {
  const row = await env.DB.prepare(MEMBER_SQL).bind(conversationId, me).first();
  return Boolean(row?.ok);
}

// ---------------------------------------------------------------------------------------------
// 1. conversations_for —— 消息列表那一屏
// ---------------------------------------------------------------------------------------------

// 原文用四个 `left join lateral` 现算：最后一条（跳过自己掩掉的）、未读数、@我数、成员数。
// SQLite 没有 lateral，但同一件事写成相关子查询等价；下面对「最后一条」用一次子查询取 id 再 join
// （原文也是同一个 `lm` 用在 body / created_at / sender / mentions 四处，这里必须只算一次，
// 否则大群里每格都要把消息倒着扫一遍）。
const CONVERSATIONS_FOR_SQL = `
SELECT
  c.id                AS id,
  c.kind              AS kind,
  c.title             AS title,
  c.avatar            AS avatar,
  mine.pinned_at      AS pinned_at,
  mine.muted          AS muted,
  mine.folded         AS folded,
  mine.last_read_at   AS last_read_at,
  (SELECT o.member FROM conversation_members o
    WHERE o.conversation_id = c.id AND o.member <> ?1
    ORDER BY o.member LIMIT 1)                       AS peer,
  (SELECT p.display_name FROM conversation_members o
     LEFT JOIN identity_principal p ON p.user_id = o.member
    WHERE o.conversation_id = c.id AND o.member <> ?1
    ORDER BY o.member LIMIT 1)                       AS peer_name,
  lm.body             AS last_body,
  lm.created_at       AS last_at,
  lm.sender           AS last_sender,
  lm.mentions_json    AS last_mentions,
  (SELECT count(*) FROM messages m
    WHERE m.conversation_id = c.id AND m.removed = 0 AND m.sender <> ?1
      AND m.created_at > mine.last_read_at
      AND NOT EXISTS (SELECT 1 FROM message_hidden h WHERE h.message_id = m.id AND h.owner = ?1))
                                                      AS unread,
  (SELECT count(*) FROM messages m
    WHERE m.conversation_id = c.id AND m.removed = 0 AND m.sender <> ?1
      AND m.created_at > mine.last_read_at
      AND EXISTS (SELECT 1 FROM json_each(m.mentions_json) j WHERE j.value = ?1 OR j.value = '*')
      AND NOT EXISTS (SELECT 1 FROM message_hidden h WHERE h.message_id = m.id AND h.owner = ?1))
                                                      AS unread_mentions,
  coalesce(mc.n, 0)   AS member_count
FROM conversation_members mine
JOIN conversations c ON c.id = mine.conversation_id
LEFT JOIN conversation_member_counts mc ON mc.conversation_id = c.id
LEFT JOIN messages lm ON lm.id = (
  SELECT m.id FROM messages m
   WHERE m.conversation_id = c.id AND m.removed = 0
     AND NOT EXISTS (SELECT 1 FROM message_hidden h WHERE h.message_id = m.id AND h.owner = ?1)
   ORDER BY m.id DESC LIMIT 1)
WHERE mine.member = ?1
  AND (?2 IS NULL OR c.last_message_at IS NULL OR c.last_message_at >= ?2)
ORDER BY (mine.pinned_at IS NOT NULL) DESC, c.last_message_at DESC, c.id DESC
LIMIT 200`;

async function conversationsFor(env, me, since) {
  const result = await env.DB.prepare(CONVERSATIONS_FOR_SQL).bind(me, since).all();
  const rows = Array.isArray(result?.results) ? result.results : [];
  return rows.map((row) => {
    const mentions = parseMentions(row.last_mentions);
    const mentioned =
      row.last_sender !== null
      && row.last_sender !== me
      && (mentions.includes(me) || mentions.includes("*"));
    return {
      id: Number(row.id),
      kind: String(row.kind ?? "dm"),
      title: String(row.title ?? ""),
      avatar: String(row.avatar ?? ""),
      peer: String(row.peer ?? ""),
      peer_name: String(row.peer_name ?? ""),
      last_body: String(row.last_body ?? ""),
      last_at: String(row.last_at ?? ""),
      unread: Number(row.unread ?? 0) || 0,
      members: Number(row.member_count ?? 0) || 0,
      pinned: row.pinned_at !== null && row.pinned_at !== undefined,
      muted: Number(row.muted ?? 0) === 1,
      folded: Number(row.folded ?? 0) === 1,
      unread_mentions: Number(row.unread_mentions ?? 0) || 0,
      last_mentions_me: mentioned,
    };
  });
}

// ---------------------------------------------------------------------------------------------
// 2. conversation_detail —— 群设置页 / 成员名单
// ---------------------------------------------------------------------------------------------

// 成员要带机型四件套：D1 里拆在 `identity_profile`（model / codename）与
// `identity_device_meta`（rom / rom_version / rom_build / market_name）两张表；营销名再退到
// `device_names`（原文是 `private.social_market_name`）。
const DETAIL_MEMBERS_SQL = `
SELECT k.member AS owner,
       k.member_name AS member_name,
       p.display_name AS display_name,
       prof.model AS model,
       coalesce(nullif(dm.market_name, ''), dn.market_name, '') AS market_name,
       coalesce(dm.rom, '') AS rom,
       coalesce(dm.rom_version, 0) AS rom_version,
       coalesce(dm.rom_build, '') AS rom_build
  FROM (
    SELECT m.member, m.member_name, m.joined_at
      FROM conversation_members m
     WHERE m.conversation_id = ?1
     ORDER BY m.joined_at ASC, m.member ASC
     LIMIT ${MAX_MEMBERS_IN_DETAIL}
  ) k
  LEFT JOIN identity_principal p ON p.user_id = k.member
  LEFT JOIN identity_profile prof ON prof.user_id = k.member
  LEFT JOIN identity_device_meta dm ON dm.user_id = k.member
  LEFT JOIN device_names dn ON dn.model = lower(prof.model)
 ORDER BY k.joined_at ASC, k.member ASC`;

async function conversationDetail(env, me, conversationId) {
  const empty = {};
  if (!(await isMember(env, conversationId, me))) return empty;

  const conversation = await env.DB.prepare(CONVERSATION_SQL).bind(conversationId).first();
  if (!conversation) return empty;

  const row = await env.DB.prepare(
    `SELECT pinned_at, muted, nickname, folded, last_read_at
       FROM conversation_members WHERE conversation_id = ?1 AND member = ?2 LIMIT 1`,
  ).bind(conversationId, me).first();

  const settings = await env.DB.prepare(
    "SELECT send_locked FROM conversation_settings WHERE conversation_id = ?1 LIMIT 1",
  ).bind(conversationId).first();

  const membersResult = await env.DB.prepare(DETAIL_MEMBERS_SQL)
    .bind(conversationId).all();
  const memberRows = Array.isArray(membersResult?.results) ? membersResult.results : [];

  const members = memberRows.map((m) => ({
    owner: String(m.owner),
    name: displayName(m.display_name, m.member_name),
    model: String(m.model ?? ""),
    market_name: String(m.market_name ?? ""),
    rom: String(m.rom ?? ""),
    rom_version: Number(m.rom_version ?? 0) || 0,
    rom_build: String(m.rom_build ?? ""),
  }));

  // 原文：群里只有群主能看到人数，别人拿 0（人数本身是"这个群多大"，不想让普通成员随便数）。
  const creator = String(conversation.created_by ?? "");
  const kind = String(conversation.kind ?? "dm");
  let memberCount;
  if (kind === "group" && creator !== me) {
    memberCount = 0;
  } else {
    const counted = await env.DB.prepare(
      "SELECT count(*) AS n FROM conversation_members WHERE conversation_id = ?1",
    ).bind(conversationId).first();
    memberCount = Number(counted?.n ?? 0) || 0;
  }

  return {
    id: Number(conversation.id),
    kind,
    title: String(conversation.title ?? ""),
    created_by: creator,
    announcement: String(conversation.announcement ?? ""),
    intro: String(conversation.intro ?? ""),
    avatar: String(conversation.avatar ?? ""),
    allow_image: Number(conversation.allow_image ?? 0) === 1,
    send_locked: Number(settings?.send_locked ?? 0) === 1,
    muted: Number(row?.muted ?? 0) === 1,
    my_nickname: String(row?.nickname ?? ""),
    my_folded: Number(row?.folded ?? 0) === 1,
    member_count: memberCount,
    members,
    created_at: String(conversation.created_at ?? ""),
  };
}

// ---------------------------------------------------------------------------------------------
// 3. 消息页：messages_for / messages_before / messages_after
// ---------------------------------------------------------------------------------------------

// 三个函数共用同一条取数骨架，差别只在一句 where 与排序方向：
//   messages_for    : 无 id 条件，`order by id desc offset N limit L`
//   messages_before : `id < p_before_id`，`order by id desc limit L`
//   messages_after  : `id > p_after_id`，`order by id asc limit L`
// 三者**返回时都按 id asc**（老到新），所以外层统一再排一次。
//
// 分页放在子查询里、join 放外面：先切出这一页，再回查被引用的那一条与被引用人的名字，
// 这样 `reply_to` 的 join 只碰这一页最多 100 行，不会把整个会话拉进来。
//
// 参数编号按分支分开写死，不用「多一个用不上的占位符」那种写法：D1 的 bind 是**按个数**校验的，
// 传了比占位符多的值会直接报 "too many bindings"。OFFSET 那个位置内联成数字字面量（已验过是
// 非负安全整数），避免为它多一个参数。
function messagePageSql({ direction, bound, offset }) {
  const order = direction === "after" ? "ASC" : "DESC";
  const boundClause = bound === "after" ? "AND m.id > ?3" : bound === "before" ? "AND m.id < ?3" : "";
  const limitParam = bound === "none" ? "?3" : "?4";
  const offsetClause = bound === "none" && offset > 0 ? `OFFSET ${offset}` : "";
  return `
SELECT
  page.id              AS id,
  page.conversation_id AS conversation_id,
  page.sender          AS sender,
  page.sender_name     AS sender_name,
  page.body            AS body,
  page.removed         AS removed,
  page.kind            AS kind,
  page.mentions_json   AS mentions_json,
  page.reply_to        AS reply_to,
  page.created_at      AS created_at,
  sp.display_name      AS sender_display,
  r.id                 AS reply_id,
  r.body               AS reply_body,
  r.removed            AS reply_removed,
  r.sender             AS reply_sender,
  r.sender_name        AS reply_sender_name,
  rp.display_name      AS reply_display
FROM (
  SELECT m.id, m.conversation_id, m.sender, m.sender_name, m.body, m.removed, m.kind,
         m.mentions_json, m.reply_to, m.created_at
    FROM messages m
   WHERE m.conversation_id = ?2
     ${boundClause}
     AND NOT EXISTS (SELECT 1 FROM message_hidden h WHERE h.message_id = m.id AND h.owner = ?1)
   ORDER BY m.id ${order}
   LIMIT ${limitParam}
   ${offsetClause}
) page
LEFT JOIN messages r ON r.id = page.reply_to
LEFT JOIN identity_principal sp ON sp.user_id = page.sender
LEFT JOIN identity_principal rp ON rp.user_id = r.sender
ORDER BY page.id ASC`;
}

async function messagePage(env, me, conversationId, { direction, bound, limit, offset = 0, boundId = 0 }) {
  // 成员校验与这一页的查询并发；不是成员就把结果丢掉（隐私仍由校验挡住）。
  const sql = messagePageSql({ direction, bound, offset });
  const stmt = env.DB.prepare(sql);
  const [member, result] = await Promise.all([
    isMember(env, conversationId, me),
    bound === "none"
      ? stmt.bind(me, conversationId, limit).all()
      : stmt.bind(me, conversationId, boundId, limit).all(),
  ]);
  if (!member) return [];
  const rows = Array.isArray(result?.results) ? result.results : [];
  // 一页可能有十几位发送者 —— 批量查一次称号（原来逐个串行调 titlesOfOwner，实测一页 4 秒）。
  const senders = [...new Set(rows.map((row) => String(row.sender ?? "")).filter((sender) => sender !== ""))];
  const titlesBySender = await titlesOfOwners(env, senders, canonicalUtc(Date.now()));
  const out = [];
  for (const row of rows) {
    const sender = String(row.sender ?? "");
    out.push({
      id: Number(row.id),
      sender,
      sender_name: displayName(row.sender_display, row.sender_name),
      sender_titles: titlesBySender.get(sender) ?? [],
      body: String(row.body ?? ""),
      removed: Number(row.removed ?? 0) === 1,
      kind: String(row.kind ?? "text"),
      mentions: parseMentions(row.mentions_json),
      reply_to: row.reply_to === null || row.reply_to === undefined ? null : Number(row.reply_to),
      reply_body: row.reply_id === null || row.reply_id === undefined
        ? ""
        : Number(row.reply_removed ?? 0) === 1
          ? ""
          : String(row.reply_body ?? "").slice(0, 60),
      reply_sender_name: row.reply_id === null || row.reply_id === undefined
        ? ""
        : displayName(row.reply_display, row.reply_sender_name),
      created_at: String(row.created_at ?? ""),
    });
  }
  return out;
}

// ---------------------------------------------------------------------------------------------
// 4. messages_pinned
// ---------------------------------------------------------------------------------------------

const PINNED_SQL = `
SELECT m.id, m.sender, m.sender_name, m.body, m.kind, m.created_at, m.pinned_at,
       p.display_name AS sender_display
  FROM messages m
  LEFT JOIN identity_principal p ON p.user_id = m.sender
 WHERE m.conversation_id = ?1
   AND m.pinned_at IS NOT NULL
   AND m.removed = 0
 ORDER BY m.pinned_at DESC
 LIMIT 50`;

async function messagesPinned(env, me, conversationId) {
  if (!(await isMember(env, conversationId, me))) return [];
  const result = await env.DB.prepare(PINNED_SQL).bind(conversationId).all();
  const rows = Array.isArray(result?.results) ? result.results : [];
  return rows.map((row) => ({
    id: Number(row.id),
    sender: String(row.sender ?? ""),
    sender_name: displayName(row.sender_display, row.sender_name),
    body: String(row.body ?? ""),
    kind: String(row.kind ?? "text"),
    created_at: String(row.created_at ?? ""),
  }));
}

// ---------------------------------------------------------------------------------------------
// 5. messages_search —— 跨会话搜自己看得见的文字消息
// ---------------------------------------------------------------------------------------------

// 原文 `m.body ilike pat`，pat 里把 `\` `%` `_` 三个字符转义。SQLite 的 LIKE 对 ASCII 大小写
// 不敏感、对中文不受影响，与 ilike 的行为在这一列上一致；`ESCAPE '\'` 保留原转义语义。
const SEARCH_SQL = `
SELECT m.id, m.conversation_id, m.sender, m.sender_name, m.body, m.created_at,
       c.title AS conversation_title, c.kind AS conversation_kind,
       p.display_name AS sender_display
  FROM messages m
  JOIN conversations c ON c.id = m.conversation_id
  LEFT JOIN identity_principal p ON p.user_id = m.sender
 WHERE EXISTS (SELECT 1 FROM conversation_members k
                WHERE k.conversation_id = m.conversation_id AND k.member = ?1)
   AND coalesce(m.kind, 'text') = 'text'
   AND m.removed = 0
   AND NOT EXISTS (SELECT 1 FROM message_hidden h WHERE h.message_id = m.id AND h.owner = ?1)
   AND m.body LIKE ?2 ESCAPE '\\'
 ORDER BY m.id DESC
 LIMIT ?3`;

function escapeLike(query) {
  return `%${query.replace(/\\/g, "\\\\").replace(/%/g, "\\%").replace(/_/g, "\\_")}%`;
}

async function messagesSearch(env, me, query, limit) {
  const q = String(query ?? "").trim().slice(0, MAX_QUERY_LENGTH);
  if (q === "") return [];
  const result = await env.DB.prepare(SEARCH_SQL).bind(me, escapeLike(q), limit).all();
  const rows = Array.isArray(result?.results) ? result.results : [];
  return rows.map((row) => ({
    id: Number(row.id),
    conversation_id: Number(row.conversation_id),
    conversation_title: String(row.conversation_title ?? "") || "群聊",
    conversation_kind: String(row.conversation_kind ?? "dm"),
    sender: String(row.sender ?? ""),
    sender_name: displayName(row.sender_display, row.sender_name),
    body: String(row.body ?? ""),
    created_at: String(row.created_at ?? ""),
  }));
}

// ---------------------------------------------------------------------------------------------
// 6. conversation_live —— 已读回执 + 正在输入
// ---------------------------------------------------------------------------------------------

const LIVE_READS_SQL = `
SELECT k.member AS member, k.last_read_at AS last_read_at
  FROM conversation_members k
 WHERE k.conversation_id = ?1 AND k.member <> ?2`;

const LIVE_TYPING_SQL = `
SELECT k.member AS member, p.display_name AS display_name
  FROM conversation_members k
  LEFT JOIN identity_principal p ON p.user_id = k.member
 WHERE k.conversation_id = ?1 AND k.member <> ?2
   AND k.typing_at IS NOT NULL AND k.typing_at > ?3
 ORDER BY k.typing_at`;

async function conversationLive(env, me, conversationId) {
  if (!(await isMember(env, conversationId, me))) return { is_member: false };
  const reads = await env.DB.prepare(LIVE_READS_SQL).bind(conversationId, me).all();
  const cutoff = canonicalUtc(Date.now() - TYPING_WINDOW_MS);
  const typing = await env.DB.prepare(LIVE_TYPING_SQL).bind(conversationId, me, cutoff).all();
  return {
    is_member: true,
    reads: (reads?.results ?? []).map((row) => ({
      member: String(row.member),
      last_read_at: String(row.last_read_at ?? ""),
    })),
    typing: (typing?.results ?? []).map((row) => {
      const name = displayName(row.display_name, "");
      return { member: String(row.member), name: name !== "" ? name : `#${row.member}` };
    }),
  };
}

// ---------------------------------------------------------------------------------------------
// 请求入口
// ---------------------------------------------------------------------------------------------

const READ_FUNCTIONS = new Set([
  "conversations_for",
  "conversation_detail",
  "conversation_live",
  "messages_for",
  "messages_before",
  "messages_after",
  "messages_pinned",
  "messages_search",
]);

async function readBody(request) {
  const raw = await request.text();
  if (raw.length > MAX_BODY_BYTES) return { error: "payload_too_large" };
  if (raw.trim() === "") return { value: {} };
  try {
    const parsed = JSON.parse(raw);
    if (parsed === null || typeof parsed !== "object" || Array.isArray(parsed)) return { error: "invalid_body" };
    return { value: parsed };
  } catch {
    return { error: "invalid_body" };
  }
}

/**
 * 读口分发。`me` 是入口已经校验过的身份号。
 *
 * 返回 `null` 表示「这个 fn 不是读口」，交给写侧继续判 —— 两侧共用一个入口，
 * 这样请求体只被读一次（`request.text()` 第二次调用会抛 "body already used"）。
 */
export async function readChatPayload(payload, env, me) {
  const fn = typeof payload?.fn === "string" ? payload.fn : "";
  if (!READ_FUNCTIONS.has(fn)) return null;

  try {
    if (fn === "conversations_for") {
      const sinceRaw = payload.since;
      const since = typeof sinceRaw === "string" && sinceRaw.trim() !== "" ? sinceRaw.trim() : null;
      return jsonResponse(await conversationsFor(env, me, since), 200);
    }

    if (fn === "conversation_live") {
      const conversationId = toId(payload.conversation);
      if (conversationId === null) return jsonResponse({ is_member: false }, 200);
      return jsonResponse(await conversationLive(env, me, conversationId), 200);
    }

    if (fn === "messages_search") {
      const limit = toLimit(payload.limit, 50, 100);
      return jsonResponse(await messagesSearch(env, me, payload.query, limit), 200);
    }

    const conversationId = toId(payload.conversation);
    if (conversationId === null) {
      // 原文对空会话号一律回空（不是报错）：客户端按空态画。
      return jsonResponse(fn === "conversation_detail" ? {} : [], 200);
    }

    if (fn === "conversation_detail") {
      return jsonResponse(await conversationDetail(env, me, conversationId), 200);
    }

    if (fn === "messages_pinned") {
      return jsonResponse(await messagesPinned(env, me, conversationId), 200);
    }

    if (fn === "messages_for") {
      return jsonResponse(await messagePage(env, me, conversationId, {
        direction: "desc",
        bound: "none",
        limit: toLimit(payload.limit, 30, 100),
        offset: toOffset(payload.offset),
      }), 200);
    }

    if (fn === "messages_before") {
      const beforeId = toId(payload.before_id);
      return jsonResponse(await messagePage(env, me, conversationId, {
        direction: "desc",
        bound: "before",
        limit: toLimit(payload.limit, 30, 100),
        boundId: beforeId ?? 0,
      }), 200);
    }

    // messages_after
    const afterId = toId(payload.after_id);
    return jsonResponse(await messagePage(env, me, conversationId, {
      direction: "asc",
      bound: "after",
      limit: toLimit(payload.limit, 50, 100),
      boundId: afterId ?? 0,
    }), 200);
  } catch (error) {
    const detail = String(error?.message || error).slice(0, 300);
    console.warn(JSON.stringify({ task: "chat_read", fn, ok: false, error: detail }));
    return fail(503, "read_failed", "读聊天数据失败，稍后再试");
  }
}

/**
 * 单模块入口：`POST /api/v1/chat` 的完整处理（方法、身份、请求体、分发）。
 *
 * 正式路由走 `chat-route.js`（它在读侧之外还要判写侧）；这个函数留在模块里，是给
 * 只关心读口的调用方与探针用的，两边共用同一份 `readChatPayload`，不会走岔。
 */
export async function readChat(request, env) {
  if (!hasD1(env)) return null;
  if (request.method !== "POST") {
    return fail(405, "method_not_allowed", "聊天读口只接受 POST");
  }

  const identity = await resolveIdentity(request, env);
  if (!identity) return fail(401, "identity_required", "没认出身份，登录一下再来");
  const me = identity.userId;

  const body = await readBody(request);
  if (body.error === "payload_too_large") return fail(413, "payload_too_large", "请求体太大");
  if (body.error) return fail(400, "invalid_body", "请求体不是 JSON 对象");

  const payload = body.value;

  // `owner` 只用来核对，不用来定身份：原文那是普通参数，谁都能冒充谁，边缘不保留那个口子。
  const claimed = normalizeOwner(payload.owner);
  if (claimed !== "" && claimed !== me) {
    return fail(403, "identity_mismatch", "请求里的身份与登录身份不一致");
  }

  const answered = await readChatPayload(payload, env, me);
  if (answered) return answered;

  const fn = typeof payload.fn === "string" ? payload.fn : "";
  return fail(400, "unknown_function", `不认识的聊天读口：${fn.slice(0, 40)}`);
}

/** 入口（`chat-route.js`）要用的两个小工具，避免它再抄一遍同样的校验。 */
export const chatRequestHelpers = {
  MAX_BODY_BYTES,
  hasD1,
  readBody,
  normalizeOwner,
  fail,
};


