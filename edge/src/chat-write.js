// 聊天写侧：`/api/v1/chat` 上那 13 个写 RPC 的 D1 版。
//
// 原文权威定义在 Supabase（最后一次 `create or replace` 分散在 20261123~20261201 的迁移里），
// 这里逐条照抄判定与返回形状：
//
//   message_send              -> { id, created_at, mentions, reply_to }
//   message_send_image        -> { id, created_at }
//   message_forward           -> { id, created_at } | null
//   message_delete            -> boolean（自己 5 分钟内，或群主撤本群任意一条）
//   message_hide              -> boolean（只对自己生效）
//   message_pin               -> boolean
//   message_read              -> boolean
//   conversations_mark_all_read -> integer（自己的成员行里真的动了几行）
//   conversation_typing       -> boolean（2 秒内重复调用直接答 true，不写库）
//   conversation_pin/mute/fold/set_nickname -> boolean
//   conversation_clear_history-> integer（这次真的新藏了几条）
//
// 与原文的**两处有意偏离**，都在下面各自的注释里写明：
//   1. 原文身份是 `coalesce(identity_of(p_token), p_owner)`，认不出 token 就退回自报的 owner。
//      边缘只认 token：认不出直接 401。`owner` 与 token 不一致时 403，不当身份用。
//   2. 群 AI 在 Worker 侧入队并由会话 Durable Object 执行；当前实现把 D1 中提问者本人及群内已分享的
//      deletion_records 注入模型上下文（见 `chat-ai.js`），而不是由 Supabase pg_cron / pg_net 处理。
//
// 返回的错误形状照 `CommunityRpc` 的约定：4xx 正文带 `message`，客户端直接把那句话显示出来。

import { notifyChatRoom } from "./chat-room.js";
import { aiPoll, mentionsAi, queueAiJob } from "./chat-ai.js";

/** 原文 `left(btrim(coalesce(p_body,'')), 4000)`。 */
const MAX_BODY_LENGTH = 4000;
/** 原文 `left(btrim(coalesce(p_path,'')), 400)`，空或超长直接拒。 */
const MAX_IMAGE_PATH_LENGTH = 400;
/** 原文 `left(btrim(coalesce(p_nickname,'')), 20)`。 */
const MAX_NICKNAME_LENGTH = 20;
/** 一条消息最多点 20 个人（`*` 不受这条约束）。 */
const MAX_MENTIONS = 20;
/** 撤回窗口：自己发的消息 5 分钟内可以撤。 */
const RECALL_WINDOW_MS = 5 * 60_000;
/** 「正在输入」的重复调用抑制窗口。 */
const TYPING_DEBOUNCE_MS = 2_000;
/** 会话标题上限，与 0089 的 CHECK 一致。 */
const MAX_TITLE_LENGTH = 120;

const WRITE_FUNCTIONS = new Set([
  "message_send",
  "message_send_image",
  "ai_poll",
  "message_send_share",
  "message_send_card",
  "message_forward",
  "message_delete",
  "message_hide",
  "message_pin",
  "message_read",
  "conversations_mark_all_read",
  "conversation_typing",
  "conversation_pin",
  "conversation_mute",
  "conversation_fold",
  "conversation_set_nickname",
  "conversation_clear_history",
]);

export function isChatWriteFunction(name) {
  return WRITE_FUNCTIONS.has(name);
}

function jsonResponse(value, status, headers = {}) {
  return new Response(JSON.stringify(value), {
    status,
    headers: {
      "Cache-Control": "private, no-store",
      "Content-Type": "application/json; charset=utf-8",
      "X-Content-Type-Options": "nosniff",
      ...headers,
    },
  });
}

/** 原文 `raise exception '…' using errcode = '22023'` → PostgREST 答 400 + message。 */
function refusal(message, field) {
  return jsonResponse(field ? { error: "invalid_body", field, message } : { error: "invalid_body", message }, 400);
}

/** 27 位规范 UTC，与 0089 的 CHECK 同一形状。 */
function canonicalUtc(ms) {
  const iso = new Date(ms).toISOString();
  return `${iso.slice(0, 19)}${iso.slice(19, 23)}000Z`;
}

function toId(value) {
  if (value === null || value === undefined || value === "") return null;
  const n = typeof value === "number" ? value : Number(String(value).trim());
  return Number.isSafeInteger(n) && n > 0 ? n : null;
}

function toBool(value, fallback = false) {
  if (value === true || value === 1 || value === "1" || value === "true") return true;
  if (value === false || value === 0 || value === "0" || value === "false") return false;
  return fallback;
}

// ---------------------------------------------------------------------------------------------
// D1 小工具
// ---------------------------------------------------------------------------------------------

/** 从 `chat_id_seq` 领一个号。D1 是单写者，这条 UPDATE 本身就把并发串起来了。 */
async function allocateId(env, column) {
  const row = await env.DB.prepare(
    `UPDATE chat_id_seq SET ${column} = ${column} + 1 WHERE singleton = 1 RETURNING ${column} - 1 AS id`,
  ).first();
  const id = Number(row?.id);
  if (!Number.isSafeInteger(id) || id <= 0) throw new Error("chat_id_seq not initialised");
  return id;
}

async function memberRow(env, conversationId, me) {
  return env.DB.prepare(
    `SELECT last_read_at, pinned_at, muted, folded, nickname, typing_at
       FROM conversation_members WHERE conversation_id = ?1 AND member = ?2 LIMIT 1`,
  ).bind(conversationId, me).first();
}

/**
 * 群级禁言：`conversation_settings.send_locked = 1` 时，除群主（conversations.created_by）外的成员不能发消息。
 * 官方群（12/18）由迁移 0123 置为禁言；私聊没有这个开关。
 */
async function sendLocked(env, conversationId, me) {
  const row = await env.DB.prepare(
    `SELECT c.kind AS kind, c.created_by AS created_by, coalesce(s.send_locked, 0) AS send_locked
       FROM conversations c
       LEFT JOIN conversation_settings s ON s.conversation_id = c.id
      WHERE c.id = ?1 LIMIT 1`,
  ).bind(conversationId).first();
  if (!row || String(row.kind ?? "") !== "group") return false;
  if (Number(row.send_locked ?? 0) !== 1) return false;
  return String(row.created_by ?? "") !== String(me);
}

async function conversationRow(env, conversationId) {
  return env.DB.prepare(
    `SELECT id, kind, title, created_by, allow_image FROM conversations WHERE id = ?1 LIMIT 1`,
  ).bind(conversationId).first();
}

/** 发完一条消息之后的三处联动：会话活跃时间、自己的已读时间。原文三句 update 合成一条批量。 */
async function touchAfterSend(env, conversationId, me, at, messageId) {
  await env.DB.batch([
    env.DB.prepare("UPDATE conversations SET last_message_at = ?1 WHERE id = ?2").bind(at, conversationId),
    env.DB.prepare(
      "UPDATE conversation_members SET last_read_at = ?1 WHERE conversation_id = ?2 AND member = ?3",
    ).bind(at, conversationId, me),
  ]);
  // 实时：告诉这条会话的 DO「有新消息了」；广播失败不影响发送结果（客户端还有轮询）。
  await notifyChatRoom(env, conversationId, { type: "message", conversation_id: conversationId, id: messageId });
}

/**
 * 原文那段「只留这个会话里的人 + 去掉自己 + 最多 20 个」的点名清洗。
 * `*`（全体）单独一支：它不是成员号码，走成员校验会被筛掉。
 */
async function normalizeMentions(env, conversationId, me, raw) {
  const list = Array.isArray(raw) ? raw : [];
  if (list.some((v) => String(v ?? "").trim() === "*")) return ["*"];

  const candidates = [];
  for (const value of list.slice(0, 50)) {
    const trimmed = String(value ?? "").trim().slice(0, 40);
    if (trimmed !== "") candidates.push(trimmed);
  }
  if (candidates.length === 0) return [];

  const placeholders = candidates.map((_, index) => `?${index + 2}`).join(",");
  const result = await env.DB.prepare(
    `SELECT member FROM conversation_members
      WHERE conversation_id = ?1 AND member IN (${placeholders})`,
  ).bind(conversationId, ...candidates).all();
  const allowed = new Set((result?.results ?? []).map((row) => String(row.member)));

  // distinct + 去掉自己，顺序按客户端给的顺序（原文 `array_agg(distinct …)`，无序但那只是为了去重）。
  const heads = [];
  for (const candidate of candidates) {
    if (candidate === me) continue;
    if (!allowed.has(candidate)) continue;
    if (heads.includes(candidate)) continue;
    heads.push(candidate);
  }
  return heads.slice(0, MAX_MENTIONS);
}

// ---------------------------------------------------------------------------------------------
// 写口
// ---------------------------------------------------------------------------------------------

async function messageSend(env, me, displayName, payload, now) {
  const conversationId = toId(payload.conversation);
  const body = String(payload.body ?? "").slice(0, MAX_BODY_LENGTH);

  if (body.trim() === "") return refusal("消息不能为空", "body");
  if (conversationId === null) return refusal("会话号不对", "conversation");

  const member = await memberRow(env, conversationId, me);
  if (!member) return refusal("你不在这个会话里", "conversation");
  if (await sendLocked(env, conversationId, me)) return refusal("这个群已禁言", "conversation");

  const replyTo = toId(payload.reply_to);
  // 旧客户端/旧缓存里的消息可能只存在于 Supabase，D1 里没有这个 id（或同 id 是另一个会话的）。
  // 这种情况把引用丢掉照常发正文，不能因为引用校验把整条消息拒掉；引用只在同一会话里保留，
  // 读侧 join 因此不会带出别的会话正文。
  let replyLink = replyTo;
  if (replyTo !== null) {
    const target = await env.DB.prepare(
      "SELECT conversation_id FROM messages WHERE id = ?1 LIMIT 1",
    ).bind(replyTo).first();
    if (!target || Number(target.conversation_id) !== conversationId) replyLink = null;
  }

  const mentions = await normalizeMentions(env, conversationId, me, payload.mentions);
  const id = await allocateId(env, "next_message");
  const at = canonicalUtc(now);

  await env.DB.prepare(
    `INSERT INTO messages (id, conversation_id, sender, sender_name, body, created_at, removed, kind, mentions_json, reply_to)
     VALUES (?1, ?2, ?3, ?4, ?5, ?6, 0, 'text', ?7, ?8)`,
  ).bind(id, conversationId, me, displayName, body, at, JSON.stringify(mentions), replyLink).run();

  await touchAfterSend(env, conversationId, me, at, id);

  // @群聊AI：入队回执 + 让 DO 调模型；失败只记日志，不影响这条消息本身。
  if (mentionsAi(body)) {
    await queueAiJob(env, conversationId, me, body).catch((error) => {
      console.warn(JSON.stringify({ task: "chat_ai_queue", ok: false, error: String(error?.message || error).slice(0, 200) }));
    });
  }

  return jsonResponse({ id, created_at: at, mentions, reply_to: replyLink }, 200);
}

async function messageSendImage(env, me, displayName, payload, now) {
  const raw = String(payload.path ?? "").trim();
  const conversationId = toId(payload.conversation);

  if (raw.length === 0 || raw.length > MAX_IMAGE_PATH_LENGTH) return refusal("图片地址不对", "path");
  if (conversationId === null) return refusal("会话号不对", "conversation");

  const member = await memberRow(env, conversationId, me);
  if (!member) return refusal("你不在这个会话里", "conversation");
  if (await sendLocked(env, conversationId, me)) return refusal("这个群已禁言", "conversation");

  // 群主关掉的群，成员发图一律拒；群主自己不受限。私聊没有这个开关。
  const conversation = await conversationRow(env, conversationId);
  const kind = String(conversation?.kind ?? "dm");
  const creator = String(conversation?.created_by ?? "");
  const allowImage = Number(conversation?.allow_image ?? 0) === 1;
  if (kind === "group" && !(allowImage || creator === me)) {
    return refusal("这个群关掉了发图", "path");
  }

  const id = await allocateId(env, "next_message");
  const at = canonicalUtc(now);
  await env.DB.prepare(
    `INSERT INTO messages (id, conversation_id, sender, sender_name, body, created_at, removed, kind, mentions_json, reply_to)
     VALUES (?1, ?2, ?3, ?4, ?5, ?6, 0, 'image', '[]', NULL)`,
  ).bind(id, conversationId, me, displayName, raw.slice(0, MAX_IMAGE_PATH_LENGTH), at).run();

  await touchAfterSend(env, conversationId, me, at, id);
  return jsonResponse({ id, created_at: at }, 200);
}

// ---------------------------------------------------------------------------------------------
// message_send_share / message_send_card —— 分享卡片与名片
// ---------------------------------------------------------------------------------------------

/** 原文 `k not in ('app','plan','post','recommend','deletion')` 直接 return null。 */
const SHARE_KINDS = new Set(["app", "plan", "post", "recommend", "deletion"]);

async function messageSendShare(env, me, displayName, payload, now) {
  const kind = String(payload.kind ?? "").trim().toLowerCase();
  const target = String(payload.target ?? "").trim().slice(0, 400);
  const conversationId = toId(payload.conversation);

  // 别的值不是「再支持一种卡片」，是调用方写错了，直接拒绝而不是存个画不出来的东西。
  if (!SHARE_KINDS.has(kind)) return jsonResponse(null, 200);

  if (target === "" || conversationId === null) return refusal("分享目标为空", "target");
  const member = await memberRow(env, conversationId, me);
  if (!member) return refusal("你不在这个会话里", "conversation");
  if (await sendLocked(env, conversationId, me)) return refusal("这个群已禁言", "conversation");

  const body = JSON.stringify({
    k: kind,
    t: target,
    n: String(payload.title ?? "").slice(0, 80),
    d: String(payload.note ?? "").slice(0, 120),
  });

  const id = await allocateId(env, "next_message");
  const at = canonicalUtc(now);
  await env.DB.prepare(
    `INSERT INTO messages (id, conversation_id, sender, sender_name, body, created_at, removed, kind, mentions_json, reply_to)
     VALUES (?1, ?2, ?3, ?4, ?5, ?6, 0, 'share', '[]', NULL)`,
  ).bind(id, conversationId, me, displayName, body, at).run();

  await touchAfterSend(env, conversationId, me, at, id);
  return jsonResponse({ id, created_at: at }, 200);
}

async function messageSendCard(env, me, displayName, payload, now) {
  const target = String(payload.target ?? "").trim().slice(0, 40);
  const conversationId = toId(payload.conversation);

  if (target === "" || conversationId === null) return jsonResponse(null, 200);

  // 名片上必须有个人。号码是公开的，谁都能写一串进来，那样这张卡点开只会是个空主页。
  const person = await env.DB.prepare(
    "SELECT display_name FROM identity_principal WHERE user_id = ?1 LIMIT 1",
  ).bind(target).first();
  if (!person) return jsonResponse(null, 200);
  const who = String(person.display_name ?? "").trim() || target;

  const member = await memberRow(env, conversationId, me);
  if (!member) return refusal("你不在这个会话里", "conversation");
  if (await sendLocked(env, conversationId, me)) return refusal("这个群已禁言", "conversation");

  const body = JSON.stringify({ o: target, n: who.slice(0, 60) });
  const id = await allocateId(env, "next_message");
  const at = canonicalUtc(now);
  await env.DB.prepare(
    `INSERT INTO messages (id, conversation_id, sender, sender_name, body, created_at, removed, kind, mentions_json, reply_to)
     VALUES (?1, ?2, ?3, ?4, ?5, ?6, 0, 'card', '[]', NULL)`,
  ).bind(id, conversationId, me, displayName, body, at).run();

  await touchAfterSend(env, conversationId, me, at, id);
  return jsonResponse({ id, created_at: at }, 200);
}

async function messageForward(env, me, displayName, payload, now) {
  const messageId = toId(payload.message);
  const conversationId = toId(payload.conversation);
  if (messageId === null || conversationId === null) return jsonResponse(null, 200);

  const source = await env.DB.prepare(
    "SELECT conversation_id, body, kind, removed FROM messages WHERE id = ?1 LIMIT 1",
  ).bind(messageId).first();
  if (!source) return jsonResponse(null, 200);

  // 两边的成员身份都要：原件得看得见（不然就是转发别人的私聊），目标会话得进得去。
  const fromMember = await env.DB.prepare(
    "SELECT 1 AS ok FROM conversation_members WHERE conversation_id = ?1 AND member = ?2 LIMIT 1",
  ).bind(Number(source.conversation_id), me).first();
  if (!fromMember?.ok) return jsonResponse(null, 200);

  const toMember = await memberRow(env, conversationId, me);
  if (!toMember) return jsonResponse(null, 200);
  if (await sendLocked(env, conversationId, me)) return refusal("这个群已禁言", "conversation");

  // 撤回过的、过期的图片不转：转过去只会留下一条没有内容的消息。
  const kind = String(source.kind ?? "text");
  if (Number(source.removed ?? 0) === 1 || kind === "expired") return jsonResponse(null, 200);

  const id = await allocateId(env, "next_message");
  const at = canonicalUtc(now);
  await env.DB.prepare(
    `INSERT INTO messages (id, conversation_id, sender, sender_name, body, created_at, removed, kind, mentions_json, reply_to)
     VALUES (?1, ?2, ?3, ?4, ?5, ?6, 0, ?7, '[]', NULL)`,
  ).bind(id, conversationId, me, displayName, String(source.body ?? "").slice(0, MAX_BODY_LENGTH), at, kind).run();

  await touchAfterSend(env, conversationId, me, at, id);
  return jsonResponse({ id, created_at: at }, 200);
}

async function messageDelete(env, me, payload, now) {
  const messageId = toId(payload.message);
  if (messageId === null) return jsonResponse(false, 200);

  const row = await env.DB.prepare(
    "SELECT conversation_id, sender, created_at, removed FROM messages WHERE id = ?1 LIMIT 1",
  ).bind(messageId).first();
  if (!row) return jsonResponse(false, 200);
  if (Number(row.removed ?? 0) === 1) return jsonResponse(false, 200);

  // 自己的话 5 分钟内可撤；群主对自己的群任何一条都能撤（不含私聊）。
  let permitted = false;
  if (String(row.sender) === me) {
    const created = Date.parse(String(row.created_at));
    if (Number.isFinite(created) && now - created <= RECALL_WINDOW_MS) permitted = true;
  }
  if (!permitted) {
    const owner = await env.DB.prepare(
      `SELECT 1 AS ok FROM conversations
        WHERE id = ?1 AND kind = 'group' AND created_by = ?2 LIMIT 1`,
    ).bind(Number(row.conversation_id), me).first();
    permitted = Boolean(owner?.ok);
  }
  if (!permitted) return jsonResponse(false, 200);

  await env.DB.prepare("UPDATE messages SET removed = 1 WHERE id = ?1 AND removed = 0").bind(messageId).run();
  return jsonResponse(true, 200);
}

async function messageHide(env, me, payload, now) {
  const messageId = toId(payload.message);
  if (messageId === null) return jsonResponse(false, 200);

  const row = await env.DB.prepare(
    "SELECT conversation_id FROM messages WHERE id = ?1 LIMIT 1",
  ).bind(messageId).first();
  if (!row) return jsonResponse(false, 200);

  // 只能隐藏自己看得见的消息：必须是同一个会话的成员。不加这条，任何人都能往表里塞任意 id。
  const member = await memberRow(env, Number(row.conversation_id), me);
  if (!member) return jsonResponse(false, 200);

  await env.DB.prepare(
    "INSERT INTO message_hidden (message_id, owner, created_at) VALUES (?1, ?2, ?3) ON CONFLICT(message_id, owner) DO NOTHING",
  ).bind(messageId, me, canonicalUtc(now)).run();

  // 已经隐藏过也算成了：这个函数回答的是「现在它藏起来了吗」，不是「这次插入了一行吗」。
  return jsonResponse(true, 200);
}

async function messagePin(env, me, payload, now) {
  const messageId = toId(payload.message);
  const pin = toBool(payload.pin);
  if (messageId === null) return jsonResponse(false, 200);

  const row = await env.DB.prepare(
    "SELECT conversation_id, removed FROM messages WHERE id = ?1 LIMIT 1",
  ).bind(messageId).first();
  if (!row || Number(row.removed ?? 0) === 1) return jsonResponse(false, 200);

  const member = await memberRow(env, Number(row.conversation_id), me);
  if (!member) return jsonResponse(false, 200);

  await env.DB.prepare(
    "UPDATE messages SET pinned_at = ?1, pinned_by = ?2 WHERE id = ?3 AND removed = 0",
  ).bind(pin ? canonicalUtc(now) : null, pin ? me : "", messageId).run();

  return jsonResponse(true, 200);
}

async function messageRead(env, me, payload, now) {
  const conversationId = toId(payload.conversation);
  if (conversationId === null) return jsonResponse(false, 200);

  const result = await env.DB.prepare(
    "UPDATE conversation_members SET last_read_at = ?1 WHERE conversation_id = ?2 AND member = ?3",
  ).bind(canonicalUtc(now), conversationId, me).run();

  return jsonResponse(Number(result?.meta?.changes ?? 0) > 0, 200);
}

/**
 * 所有会话的已读位置一起推到现在，返回真的动了几行。
 *
 * 与 Supabase 的 `conversations_mark_all_read` 同一语义：只动自己的成员行（`member = me`），
 * 别人的读位置不受影响。聊天已切到 D1，这条以前漏在边缘之外、客户端会打到 Supabase 的旧库，
 * 结果本地先清 0、下一次刷新又按 D1 的旧 last_read_at 把未读算回来。
 */
async function conversationsMarkAllRead(env, me, payload, now) {
  const result = await env.DB.prepare(
    "UPDATE conversation_members SET last_read_at = ?1 WHERE member = ?2",
  ).bind(canonicalUtc(now), me).run();

  return jsonResponse(Number(result?.meta?.changes ?? 0) || 0, 200);
}

async function conversationTyping(env, me, payload, now) {
  const conversationId = toId(payload.conversation);
  if (conversationId === null) return jsonResponse(false, 200);

  const member = await memberRow(env, conversationId, me);
  if (!member) return jsonResponse(false, 200);

  // 2 秒内重复调用直接答 true，不写库：客户端 4 秒心跳一次，这条把无谓写入挡掉一半。
  const typingAt = member.typing_at === null || member.typing_at === undefined ? null : String(member.typing_at);
  if (typingAt !== null) {
    const parsed = Date.parse(typingAt);
    if (Number.isFinite(parsed) && now - parsed < TYPING_DEBOUNCE_MS) return jsonResponse(true, 200);
  }

  await env.DB.prepare(
    "UPDATE conversation_members SET typing_at = ?1 WHERE conversation_id = ?2 AND member = ?3",
  ).bind(canonicalUtc(now), conversationId, me).run();

  return jsonResponse(true, 200);
}

/**
 * 四个「改我自己那一行」的开关：pin / mute / fold / nickname 结构相同，只有列名与取值不同。
 *
 * 参数按分支分开绑：`pinned_at` 关掉时 SET 的是字面量 NULL，那条语句只有两个占位符，
 * 多绑一个就会被 D1 判成 "too many bindings"。
 */
async function memberToggle(env, me, payload, column, value, now) {
  const conversationId = toId(payload.conversation);
  if (conversationId === null) return jsonResponse(false, 200);

  let sql;
  let params;
  if (column === "pinned_at") {
    // 原文 `case when coalesce(p_pin,false) then now() else null end`。
    if (value === true) {
      sql = `UPDATE conversation_members SET pinned_at = ?1 WHERE conversation_id = ?2 AND member = ?3`;
      params = [canonicalUtc(now), conversationId, me];
    } else {
      sql = `UPDATE conversation_members SET pinned_at = NULL WHERE conversation_id = ?1 AND member = ?2`;
      params = [conversationId, me];
    }
  } else {
    sql = `UPDATE conversation_members SET ${column} = ?1 WHERE conversation_id = ?2 AND member = ?3`;
    params = [value === true ? 1 : 0, conversationId, me];
  }

  const result = await env.DB.prepare(sql).bind(...params).run();
  return jsonResponse(Number(result?.meta?.changes ?? 0) > 0, 200);
}

async function conversationSetNickname(env, me, payload) {
  const conversationId = toId(payload.conversation);
  if (conversationId === null) return jsonResponse(false, 200);
  const nickname = String(payload.nickname ?? "").trim().slice(0, MAX_NICKNAME_LENGTH);

  const result = await env.DB.prepare(
    "UPDATE conversation_members SET nickname = ?1 WHERE conversation_id = ?2 AND member = ?3",
  ).bind(nickname, conversationId, me).run();

  return jsonResponse(Number(result?.meta?.changes ?? 0) > 0, 200);
}

async function conversationClearHistory(env, me, payload, now) {
  const conversationId = toId(payload.conversation);
  if (conversationId === null) return jsonResponse(0, 200);

  // 不是成员就没有「聊天记录」可清；不加这条，任何人都能把别人会话的消息 id 塞进隐藏表。
  const member = await memberRow(env, conversationId, me);
  if (!member) return jsonResponse(0, 200);

  const at = canonicalUtc(now);
  const result = await env.DB.prepare(
    `INSERT INTO message_hidden (message_id, owner, created_at)
     SELECT m.id, ?1, ?2 FROM messages m WHERE m.conversation_id = ?3
     ON CONFLICT(message_id, owner) DO NOTHING`,
  ).bind(me, at, conversationId).run();

  return jsonResponse(Number(result?.meta?.changes ?? 0) || 0, 200);
}

// ---------------------------------------------------------------------------------------------
// 分发
// ---------------------------------------------------------------------------------------------

/**
 * 写口分发。`me` 是已经由入口校验过的身份号；`displayName` 是它当前的显示名
 * （原文 `private.social_name(me)`，D1 里就是 `identity_principal.display_name`）。
 *
 * 返回 `null` 表示「这个 fn 不是写口」，交给读侧继续判。
 */
export async function writeChatPayload(payload, env, me, displayName) {
  const fn = String(payload?.fn ?? "");
  if (!WRITE_FUNCTIONS.has(fn)) return null;

  const now = Date.now();
  if (fn === "ai_poll") return jsonResponse(await aiPoll(env, me, toId(payload.conversation) ?? 0), 200);
  if (fn === "message_send") return messageSend(env, me, displayName, payload, now);
  if (fn === "message_send_image") return messageSendImage(env, me, displayName, payload, now);
  if (fn === "message_send_share") return messageSendShare(env, me, displayName, payload, now);
  if (fn === "message_send_card") return messageSendCard(env, me, displayName, payload, now);
  if (fn === "message_forward") return messageForward(env, me, displayName, payload, now);
  if (fn === "message_delete") return messageDelete(env, me, payload, now);
  if (fn === "message_hide") return messageHide(env, me, payload, now);
  if (fn === "message_pin") return messagePin(env, me, payload, now);
  if (fn === "message_read") return messageRead(env, me, payload, now);
  if (fn === "conversations_mark_all_read") return conversationsMarkAllRead(env, me, payload, now);
  if (fn === "conversation_typing") return conversationTyping(env, me, payload, now);
  if (fn === "conversation_set_nickname") return conversationSetNickname(env, me, payload);

  if (fn === "conversation_pin") return memberToggle(env, me, payload, "pinned_at", toBool(payload.pin), now);
  if (fn === "conversation_mute") return memberToggle(env, me, payload, "muted", toBool(payload.muted), now);
  if (fn === "conversation_fold") return memberToggle(env, me, payload, "folded", toBool(payload.folded), now);

  return conversationClearHistory(env, me, payload, now);
}



