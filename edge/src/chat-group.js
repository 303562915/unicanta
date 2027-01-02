// 群与会话管理：`/api/v1/chat` 上另外十三个 RPC 的 D1 版。
//
// 原文权威定义在 Supabase（`20261123`~`20261130` 那批迁移），这里逐条照抄判定与返回形状：
//
//   dm_open                    -> { conversation_id }（自己/空 peer/自己找自己 → 0）
//   group_create               -> { conversation_id: 0, reason: 'group_create_disabled' }
//   group_add_members          -> { conversation_id, members }（最多 100 人）
//   group_kick_member          -> boolean（只有群主能踢，不能踢自己）
//   group_rename               -> boolean（只有群主；同名算成功但不写审计行）
//   group_set_announcement     -> boolean（只有群主；1000 字）
//   group_set_intro            -> boolean（只有群主；200 字）
//   group_set_avatar           -> boolean（只有群主；只收 http(s)，400 字，写审计行）
//   group_set_allow_image      -> boolean（只有群主）
//   conversation_leave         -> boolean（最后一人走掉时连会话带消息一起删）
//   group_invite_create        -> text | null（成员才能拿；12 位十六进制）
//   group_invite_join          -> bigint | null（大小写不敏感；已进群算成功）
//   chat_purge_images          -> { deleted_objects: 0, expired_messages }（只打标记）
//
// 一处必须照抄的**现状**：`group_create` 在原文里是**关掉的** —— 函数体第一行就
// `return jsonb_build_object('conversation_id', 0, 'reason', 'group_create_disabled')`。
// 这不是我加的闸，是 20261126 之后线上真实行为（只有官方群存在）。照抄它，别顺手把建群打开。
//
// 一处与原文的差异：`private.request_ip()` 在 D1 里没有等价物，这里用
// `cf-connecting-ip` 头；拿不到就是空串（原文同样容忍空 ip）。

import { notifyChatRoom } from "./chat-room.js";

const MAX_MEMBERS = 100;
const MAX_TITLE_LENGTH = 120;
const MAX_ANNOUNCEMENT_LENGTH = 1000;
const MAX_INTRO_LENGTH = 200;
const MAX_AVATAR_LENGTH = 400;
const INVITE_CODE_LENGTH = 12;
const INVITE_CODE_TRIES = 4;

// 官方群（12 灰度测试群 / 18 Bug 反馈群）的入群门槛：积分满 30（签到每天 +10，3 天），
// 且群成员上限 1000 人。非官方群不受这两条限制。
const OFFICIAL_GROUP_IDS = new Set([12, 18]);
const OFFICIAL_JOIN_MIN_POINTS = 30;
const OFFICIAL_JOIN_MAX_MEMBERS = 1000;

const GROUP_FUNCTIONS = new Set([
  "dm_open",
  "group_create",
  "group_add_members",
  "group_kick_member",
  "group_rename",
  "group_set_announcement",
  "group_set_intro",
  "group_set_avatar",
  "group_set_allow_image",
  "group_set_send_locked",
  "conversation_leave",
  "conversation_hide",
  "group_invite_create",
  "group_invite_join",
  "chat_purge_images",
]);

export function isChatGroupFunction(name) {
  return GROUP_FUNCTIONS.has(name);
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

function canonicalUtc(ms) {
  const iso = new Date(ms).toISOString();
  return `${iso.slice(0, 19)}${iso.slice(19, 23)}000Z`;
}

function toId(value) {
  if (value === null || value === undefined || value === "") return null;
  const n = typeof value === "number" ? value : Number(String(value).trim());
  return Number.isSafeInteger(n) && n > 0 ? n : null;
}

function toBool(value) {
  return value === true || value === 1 || value === "1" || value === "true";
}

function normalizeOwner(value) {
  if (typeof value !== "string") return "";
  return value.trim().slice(0, 40);
}

/** 原文 `private.social_name(id)`：D1 里就是 `identity_principal.display_name`，取不到空串。 */
async function socialName(env, owner) {
  const row = await env.DB.prepare(
    "SELECT display_name FROM identity_principal WHERE user_id = ?1 LIMIT 1",
  ).bind(owner).first();
  return String(row?.display_name ?? "");
}

async function isMember(env, conversationId, member) {
  const row = await env.DB.prepare(
    "SELECT 1 AS ok FROM conversation_members WHERE conversation_id = ?1 AND member = ?2 LIMIT 1",
  ).bind(conversationId, member).first();
  return Boolean(row?.ok);
}

// Match the source precedence used by crowd_airports_visible, including a local row whose
// group_id is still supplied by its snapshot. A group may be shared by several projects.
function crowdGroupReferencesSql(conversation) {
  // Numeric bindings may be REAL (138.0); normalize the validated integer ID before TEXT.
  const groupId = `CAST(CAST(${conversation} AS INTEGER) AS TEXT)`;
  return `SELECT c.id FROM crowd_airports c
    LEFT JOIN crowd_airports_snapshot s ON s.id = c.id
    WHERE coalesce(c.group_id, s.group_id) = ${groupId}
    UNION ALL
    SELECT s.id FROM crowd_airports_snapshot s
    WHERE s.group_id = ${groupId}
      AND NOT EXISTS (SELECT 1 FROM crowd_airports c WHERE c.id = s.id)`;
}

function crowdGroupOpenSql(conversation) {
  // The public view exists before and after the archive migration. Keep this check in the
  // mutation itself so an archive or closure between the read and write cannot admit a member.
  // Shared groups stay open while any visible project accepts participants.
  // A view/database error must fail the operation rather than retry an unguarded write.
  const groupId = `CAST(CAST(${conversation} AS INTEGER) AS TEXT)`;
  return `(NOT EXISTS (${crowdGroupReferencesSql(conversation)})
    OR EXISTS (SELECT 1 FROM crowd_airports_visible WHERE group_id = ${groupId} AND status <> 'closed'))`;
}

async function allocateId(env, column) {
  const row = await env.DB.prepare(
    `UPDATE chat_id_seq SET ${column} = ${column} + 1 WHERE singleton = 1 RETURNING ${column} - 1 AS id`,
  ).first();
  const id = Number(row?.id);
  if (!Number.isSafeInteger(id) || id <= 0) throw new Error("chat_id_seq not initialised");
  return id;
}

// ---------------------------------------------------------------------------------------------
// dm_open
// ---------------------------------------------------------------------------------------------

// 原文用 `pg_advisory_xact_lock(least(me,peer)|greatest(me,peer))` 把同一对身份的并发串起来，
// 避免两个人同时点开同一个私聊时建出两条 dm。D1 没有咨询锁，这里靠「先查、没有就建、建完再查」
// 把窗口压到最小：真正同时发生的概率极低，而多出来的那条 dm 不会丢消息（两边都能读到）。
async function dmOpen(env, me, payload) {
  const peer = normalizeOwner(payload.peer);
  if (me === "" || peer === "" || me === peer) return jsonResponse({ conversation_id: 0 }, 200);

  const existing = await env.DB.prepare(
    `SELECT c.id FROM conversations c
       JOIN conversation_members a ON a.conversation_id = c.id AND a.member = ?1
       JOIN conversation_members b ON b.conversation_id = c.id AND b.member = ?2
      WHERE c.kind = 'dm'
      ORDER BY c.id LIMIT 1`,
  ).bind(me, peer).first();
  if (existing?.id) return jsonResponse({ conversation_id: Number(existing.id) }, 200);

  const id = await allocateId(env, "next_conversation");
  const at = canonicalUtc(Date.now());
  const [myName, peerName] = [await socialName(env, me), await socialName(env, peer)];

  await env.DB.batch([
    env.DB.prepare(
      `INSERT INTO conversations (id, kind, title, created_by, created_at, last_message_at, announcement, invite_code, intro, allow_image, avatar)
       VALUES (?1, 'dm', '', ?2, ?3, ?3, '', NULL, '', 0, '')`,
    ).bind(id, me, at),
    env.DB.prepare(
      `INSERT INTO conversation_members (conversation_id, member, member_name, joined_at, last_read_at, pinned_at, muted, nickname, folded, typing_at)
       VALUES (?1, ?2, ?3, ?4, ?4, NULL, 0, '', 0, NULL) ON CONFLICT(conversation_id, member) DO NOTHING`,
    ).bind(id, me, myName, at),
    env.DB.prepare(
      `INSERT INTO conversation_members (conversation_id, member, member_name, joined_at, last_read_at, pinned_at, muted, nickname, folded, typing_at)
       VALUES (?1, ?2, ?3, ?4, ?4, NULL, 0, '', 0, NULL) ON CONFLICT(conversation_id, member) DO NOTHING`,
    ).bind(id, peer, peerName, at),
  ]);

  return jsonResponse({ conversation_id: id }, 200);
}

// ---------------------------------------------------------------------------------------------
// group_create —— 线上现状就是关着的，照抄
// ---------------------------------------------------------------------------------------------

function groupCreate() {
  return jsonResponse({ conversation_id: 0, reason: "group_create_disabled" }, 200);
}

// ---------------------------------------------------------------------------------------------
// group_add_members
// ---------------------------------------------------------------------------------------------

async function groupAddMembers(env, me, payload) {
  const conversationId = toId(payload.conversation);
  if (conversationId === null) return jsonResponse({ conversation_id: 0, members: 0 }, 200);
  if (!(await isMember(env, conversationId, me))) return jsonResponse({ conversation_id: 0, members: 0 }, 200);

  const conversation = await env.DB.prepare(
    "SELECT kind FROM conversations WHERE id = ?1 LIMIT 1",
  ).bind(conversationId).first();
  if (!conversation || String(conversation.kind) !== "group") {
    return jsonResponse({ conversation_id: 0, members: 0 }, 200);
  }

  const requested = Array.isArray(payload.members) ? payload.members : [];
  const cleaned = [...new Set(requested.map((v) => String(v ?? "").trim()).filter((v) => v !== ""))];

  // 已经在群里的人：刷新一下显示名就够了，不报错。
  for (const member of cleaned) {
    const name = await socialName(env, member);
    await env.DB.prepare(
      "UPDATE conversation_members SET member_name = ?1 WHERE conversation_id = ?2 AND member = ?3",
    ).bind(name, conversationId, member).run();
  }

  // 新人：只补到 100 人（含现有成员），去重去空。
  const countRow = await env.DB.prepare(
    "SELECT count(*) AS n FROM conversation_members WHERE conversation_id = ?1",
  ).bind(conversationId).first();
  const current = Number(countRow?.n ?? 0) || 0;
  const room = Math.max(MAX_MEMBERS - current, 0);

  const newMembers = [];
  for (const member of cleaned.sort()) {
    if (newMembers.length >= room) break;
    if (await isMember(env, conversationId, member)) continue;
    newMembers.push(member);
  }

  if (newMembers.length > 0) {
    const at = canonicalUtc(Date.now());
    const statements = [];
    for (const member of newMembers) {
      statements.push(env.DB.prepare(
        `INSERT INTO conversation_members (conversation_id, member, member_name, joined_at, last_read_at, pinned_at, muted, nickname, folded, typing_at)
         SELECT ?1, ?2, ?3, ?4, ?4, NULL, 0, '', 0, NULL
          WHERE ${crowdGroupOpenSql("?1")}
         ON CONFLICT(conversation_id, member) DO UPDATE SET member_name = excluded.member_name`,
      ).bind(conversationId, member, await socialName(env, member), at));
    }
    await env.DB.batch(statements);
  }

  const after = await env.DB.prepare(
    "SELECT count(*) AS n FROM conversation_members WHERE conversation_id = ?1",
  ).bind(conversationId).first();

  return jsonResponse({ conversation_id: conversationId, members: Number(after?.n ?? 0) || 0 }, 200);
}

// ---------------------------------------------------------------------------------------------
// group_kick_member
// ---------------------------------------------------------------------------------------------

async function groupKickMember(env, me, payload) {
  const conversationId = toId(payload.conversation);
  const whom = normalizeOwner(payload.member);
  if (conversationId === null || whom === "" || whom === me) return jsonResponse(false, 200);

  const owner = await env.DB.prepare(
    "SELECT 1 AS ok FROM conversations WHERE id = ?1 AND kind = 'group' AND created_by = ?2 LIMIT 1",
  ).bind(conversationId, me).first();
  if (!owner?.ok) return jsonResponse(false, 200);

  const result = await env.DB.prepare(
    "DELETE FROM conversation_members WHERE conversation_id = ?1 AND member = ?2",
  ).bind(conversationId, whom).run();
  return jsonResponse(Number(result?.meta?.changes ?? 0) > 0, 200);
}

// ---------------------------------------------------------------------------------------------
// group_rename / group_set_avatar（带审计行）
// ---------------------------------------------------------------------------------------------

async function groupRename(env, me, payload, ip) {
  const conversationId = toId(payload.conversation);
  const title = String(payload.title ?? "").trim().slice(0, MAX_TITLE_LENGTH);
  if (conversationId === null || title === "") return jsonResponse(false, 200);

  const conversation = await env.DB.prepare(
    "SELECT created_by, title FROM conversations WHERE id = ?1 AND kind = 'group' LIMIT 1",
  ).bind(conversationId).first();
  if (!conversation || String(conversation.created_by ?? "") !== me) return jsonResponse(false, 200);

  const previous = String(conversation.title ?? "");
  // 改成同一个名字：算成功，但不写审计行，免得列表里全是空改动。
  if (title === previous) return jsonResponse(true, 200);

  const logId = await allocateId(env, "next_rename_log");
  const at = canonicalUtc(Date.now());
  await env.DB.batch([
    env.DB.prepare("UPDATE conversations SET title = ?1 WHERE id = ?2").bind(title, conversationId),
    env.DB.prepare(
      `INSERT INTO group_rename_log (id, conversation_id, member, old_title, new_title, at, ip)
       VALUES (?1, ?2, ?3, ?4, ?5, ?6, ?7)`,
    ).bind(logId, conversationId, me, previous, title, at, ip),
  ]);
  return jsonResponse(true, 200);
}

async function groupSetAvatar(env, me, payload, ip) {
  const conversationId = toId(payload.conversation);
  const url = String(payload.url ?? "").trim().slice(0, MAX_AVATAR_LENGTH);
  // 只收 http(s)：这串会被客户端直接塞进图片加载器，别的协议一律当没给。
  if (conversationId === null || url === "" || !(url.startsWith("https://") || url.startsWith("http://"))) {
    return jsonResponse(false, 200);
  }

  const conversation = await env.DB.prepare(
    "SELECT created_by, avatar FROM conversations WHERE id = ?1 AND kind = 'group' LIMIT 1",
  ).bind(conversationId).first();
  if (!conversation || String(conversation.created_by ?? "") !== me) return jsonResponse(false, 200);

  const previous = String(conversation.avatar ?? "");
  if (url === previous) return jsonResponse(true, 200);

  const logId = await allocateId(env, "next_avatar_log");
  const at = canonicalUtc(Date.now());
  await env.DB.batch([
    env.DB.prepare("UPDATE conversations SET avatar = ?1 WHERE id = ?2").bind(url, conversationId),
    env.DB.prepare(
      `INSERT INTO group_avatar_log (id, conversation_id, member, old_url, new_url, at, ip)
       VALUES (?1, ?2, ?3, ?4, ?5, ?6, ?7)`,
    ).bind(logId, conversationId, me, previous, url, at, ip),
  ]);
  return jsonResponse(true, 200);
}

// ---------------------------------------------------------------------------------------------
// 群主开关：全员禁言（conversation_settings.send_locked）
// ---------------------------------------------------------------------------------------------

async function groupSetSendLocked(env, me, payload) {
  const conversationId = toId(payload.conversation);
  if (conversationId === null) return jsonResponse(false, 200);

  const owner = await env.DB.prepare(
    "SELECT 1 AS ok FROM conversations WHERE id = ?1 AND kind = 'group' AND created_by = ?2 LIMIT 1",
  ).bind(conversationId, me).first();
  if (!owner?.ok) return jsonResponse(false, 200);

  const locked = toBool(payload.locked) ? 1 : 0;
  const current = await env.DB.prepare(
    "SELECT send_locked FROM conversation_settings WHERE conversation_id = ?1 LIMIT 1",
  ).bind(conversationId).first();
  const wasLocked = Number(current?.send_locked ?? 0) === 1 ? 1 : 0;
  if (wasLocked === locked) return jsonResponse(true, 200);

  const at = canonicalUtc(Date.now());
  const messageId = await allocateId(env, "next_message");
  const body = locked
    ? "群主开启了全员禁言\n全群禁言，仅群主可发言"
    : "群主关闭了全员禁言\n群成员可以发言";
  await env.DB.batch([
    env.DB.prepare(
      `INSERT INTO conversation_settings (conversation_id, send_locked) VALUES (?1, ?2)
       ON CONFLICT(conversation_id) DO UPDATE SET send_locked = excluded.send_locked`,
    ).bind(conversationId, locked),
    env.DB.prepare(
      `INSERT INTO messages (id, conversation_id, sender, sender_name, body, created_at, removed, kind, mentions_json, reply_to)
       VALUES (?1, ?2, ?3, ?4, ?5, ?6, 0, 'system', '[]', NULL)`,
    ).bind(messageId, conversationId, me, "系统", body, at),
    env.DB.prepare("UPDATE conversations SET last_message_at = ?1 WHERE id = ?2").bind(at, conversationId),
  ]);
  await notifyChatRoom(env, conversationId, { type: "message", conversation_id: conversationId, id: messageId });
  return jsonResponse(true, 200);
}

// ---------------------------------------------------------------------------------------------
// 其余群主开关
// ---------------------------------------------------------------------------------------------

/** 只有群主能改，改的是 conversations 上的一列。`value` 已经按原文截断/清洗过。 */
async function ownerSetColumn(env, me, payload, column, value) {
  const conversationId = toId(payload.conversation);
  if (conversationId === null) return jsonResponse(false, 200);

  const result = await env.DB.prepare(
    `UPDATE conversations SET ${column} = ?1 WHERE id = ?2 AND kind = 'group' AND created_by = ?3`,
  ).bind(value, conversationId, me).run();

  return jsonResponse(Number(result?.meta?.changes ?? 0) > 0, 200);
}

// ---------------------------------------------------------------------------------------------
// conversation_leave
// ---------------------------------------------------------------------------------------------

async function crowdStillReferencesGroup(env, conversationId) {
  try {
    const row = await env.DB.prepare(
      `SELECT 1 AS ok FROM (${crowdGroupReferencesSql("?1")}) LIMIT 1`,
    ).bind(String(conversationId)).first();
    return Boolean(row?.ok);
  } catch {
    // An unavailable reference lookup is not evidence that deleting chat history is safe.
    return true;
  }
}

async function conversationLeave(env, me, payload) {
  const conversationId = toId(payload.conversation);
  if (conversationId === null) return jsonResponse(false, 200);

  const removed = await env.DB.prepare(
    "DELETE FROM conversation_members WHERE conversation_id = ?1 AND member = ?2",
  ).bind(conversationId, me).run();
  if (Number(removed?.meta?.changes ?? 0) === 0) return jsonResponse(false, 200);

  // 最后一个人走了：会话连同它的消息、隐藏掩码、审计日志一起收掉（原文靠外键 on delete cascade，
  // D1 不写外键，所以这里显式删）。
  const remaining = await env.DB.prepare(
    "SELECT count(*) AS n FROM conversation_members WHERE conversation_id = ?1",
  ).bind(conversationId).first();
  if ((Number(remaining?.n ?? 0) || 0) === 0) {
    // 众筹仍引用这个群号：只退出本人，保留空群、设置和历史消息。
    if (await crowdStillReferencesGroup(env, conversationId)) return jsonResponse(true, 200);
    await env.DB.batch([
      env.DB.prepare("DELETE FROM message_hidden WHERE message_id IN (SELECT id FROM messages WHERE conversation_id = ?1)").bind(conversationId),
      env.DB.prepare("DELETE FROM messages WHERE conversation_id = ?1").bind(conversationId),
      env.DB.prepare("DELETE FROM group_rename_log WHERE conversation_id = ?1").bind(conversationId),
      env.DB.prepare("DELETE FROM group_avatar_log WHERE conversation_id = ?1").bind(conversationId),
      env.DB.prepare("DELETE FROM conversations WHERE id = ?1").bind(conversationId),
    ]);
  }

  return jsonResponse(true, 200);
}

// ---------------------------------------------------------------------------------------------
// group_invite_create / group_invite_join
// ---------------------------------------------------------------------------------------------

async function groupInviteCreate(env, me, payload) {
  const conversationId = toId(payload.conversation);
  if (conversationId === null) return jsonResponse(null, 200);

  // 只有成员能拿邀请码；而且只给群，私聊没有「邀请」这回事。
  const member = await env.DB.prepare(
    `SELECT 1 AS ok FROM conversations c
       JOIN conversation_members k ON k.conversation_id = c.id
      WHERE c.id = ?1 AND c.kind = 'group' AND k.member = ?2 LIMIT 1`,
  ).bind(conversationId, me).first();
  if (!member?.ok) return jsonResponse(null, 200);
  const existing = await env.DB.prepare(
    `SELECT invite_code FROM conversations WHERE id = ?1 AND coalesce(invite_code, '') <> ''
       AND ${crowdGroupOpenSql("?1")} LIMIT 1`,
  ).bind(conversationId).first();
  if (existing?.invite_code) return jsonResponse(String(existing.invite_code), 200);

  for (let attempt = 0; attempt < INVITE_CODE_TRIES; attempt += 1) {
    const code = crypto.randomUUID().replace(/-/g, "").slice(0, INVITE_CODE_LENGTH);
    try {
      const result = await env.DB.prepare(
        `UPDATE conversations SET invite_code = ?1 WHERE id = ?2 AND coalesce(invite_code, '') = ''
           AND ${crowdGroupOpenSql("?2")}`,
      ).bind(code, conversationId).run();
      if (Number(result?.meta?.changes ?? 0) > 0) return jsonResponse(code, 200);
      // 已经有别人抢先写进去了，读回来就是。
      const row = await env.DB.prepare(
        `SELECT invite_code FROM conversations WHERE id = ?1
           AND ${crowdGroupOpenSql("?1")} LIMIT 1`,
      ).bind(conversationId).first();
      return jsonResponse(row?.invite_code ? String(row.invite_code) : null, 200);
    } catch (error) {
      // 只有邀请码的唯一索引冲突才重抽；故障不能降级成无门禁的写入。
      if (!/UNIQUE constraint failed: conversations\.invite_code/i.test(String(error?.message ?? error))) throw error;
      if (attempt === INVITE_CODE_TRIES - 1) return jsonResponse(null, 200);
    }
  }
  return jsonResponse(null, 200);
}

async function groupInviteJoin(env, me, payload) {
  const code = String(payload.code ?? "").trim().toLowerCase();
  if (code === "") return jsonResponse(null, 200);

  const conversation = await env.DB.prepare(
    `SELECT id FROM conversations
      WHERE lower(coalesce(invite_code, '')) = ?1 AND kind = 'group' LIMIT 1`,
  ).bind(code).first();
  if (!conversation?.id) return jsonResponse(null, 200);
  const conversationId = Number(conversation.id);

  // 已经是成员就直接返回（幂等）；门槛只拦「新进群」，不挡已有成员。
  const already = await env.DB.prepare(
    "SELECT 1 AS ok FROM conversation_members WHERE conversation_id = ?1 AND member = ?2 LIMIT 1",
  ).bind(conversationId, me).first();
  if (already?.ok) return jsonResponse(conversationId, 200);
  // 官方群入群条件：积分满 30（签到 3 天）+ 成员上限 1000。
  if (OFFICIAL_GROUP_IDS.has(conversationId)) {
    const members = await env.DB.prepare(
      "SELECT coalesce(n, 0) AS n FROM conversation_member_counts WHERE conversation_id = ?1",
    ).bind(conversationId).first();
    if (Number(members?.n ?? 0) >= OFFICIAL_JOIN_MAX_MEMBERS) {
      return jsonResponse({ error: "group_full", message: "群成员已满 1000 人，暂时进不来了" }, 403);
    }
    const wallet = await env.DB.prepare(
      "SELECT coalesce(sum(delta), 0) AS balance FROM points_ledger WHERE user_id = ?1",
    ).bind(me).first();
    if (Number(wallet?.balance ?? 0) < OFFICIAL_JOIN_MIN_POINTS) {
      return jsonResponse({
        error: "points_required",
        message: "入群需要满 30 积分（每天签到 +10，签到 3 天）",
      }, 403);
    }
  }

  // 已经在群里就当作成功：点两次链接不该报错。
  const at = canonicalUtc(Date.now());
  const result = await env.DB.prepare(
    `INSERT INTO conversation_members (conversation_id, member, member_name, joined_at, last_read_at, pinned_at, muted, nickname, folded, typing_at)
     SELECT ?1, ?2, ?3, ?4, ?4, NULL, 0, '', 0, NULL
      WHERE ${crowdGroupOpenSql("?1")}
     ON CONFLICT(conversation_id, member) DO NOTHING`,
  ).bind(conversationId, me, await socialName(env, me), at).run();

  const joined = Number(result?.meta?.changes ?? 0) > 0 || await isMember(env, conversationId, me);
  return jsonResponse(joined ? conversationId : null, 200);
}

// ---------------------------------------------------------------------------------------------
// chat_purge_images —— 只打标记，不删行
// ---------------------------------------------------------------------------------------------

async function chatPurgeImages(env, payload) {
  const days = Math.max(1, Math.trunc(Number(payload.days ?? 10)) || 10);
  const cutoff = canonicalUtc(Date.now() - days * 24 * 60 * 60 * 1000);

  // 只做标记，不碰存储表：删对象由另一支负责（原文是 cron 走 Storage API），这里如果删行，
  // 那一支就选不到对象，字节会永远留在对象存储里。
  const result = await env.DB.prepare(
    "UPDATE messages SET kind = 'expired' WHERE kind = 'image' AND created_at < ?1",
  ).bind(cutoff).run();

  return jsonResponse({ deleted_objects: 0, expired_messages: Number(result?.meta?.changes ?? 0) || 0 }, 200);
}

// ---------------------------------------------------------------------------------------------
// 分发
// ---------------------------------------------------------------------------------------------

export async function groupChatPayload(payload, env, me, ip = "") {
  const fn = String(payload?.fn ?? "");
  if (!GROUP_FUNCTIONS.has(fn)) return null;

  if (fn === "dm_open") return dmOpen(env, me, payload);
  if (fn === "group_create") return groupCreate();
  if (fn === "group_add_members") return groupAddMembers(env, me, payload);
  if (fn === "group_kick_member") return groupKickMember(env, me, payload);
  if (fn === "group_rename") return groupRename(env, me, payload, ip);
  if (fn === "group_set_avatar") return groupSetAvatar(env, me, payload, ip);

  if (fn === "group_set_announcement") {
    return ownerSetColumn(env, me, payload, "announcement",
      String(payload.text ?? "").trim().slice(0, MAX_ANNOUNCEMENT_LENGTH));
  }
  if (fn === "group_set_intro") {
    return ownerSetColumn(env, me, payload, "intro",
      String(payload.text ?? "").slice(0, MAX_INTRO_LENGTH).trim());
  }
  if (fn === "group_set_allow_image") {
    return ownerSetColumn(env, me, payload, "allow_image", toBool(payload.allowed) ? 1 : 0);
  }
  if (fn === "group_set_send_locked") return groupSetSendLocked(env, me, payload);

  if (fn === "conversation_leave") return conversationLeave(env, me, payload);
  // 原文 `conversation_hide` 与 `conversation_leave` 函数体逐字相同：删掉自己那行成员，最后一人走了连会话一起删。
  if (fn === "conversation_hide") return conversationLeave(env, me, payload);
  if (fn === "group_invite_create") return groupInviteCreate(env, me, payload);
  if (fn === "group_invite_join") return groupInviteJoin(env, me, payload);

  return chatPurgeImages(env, payload);
}
