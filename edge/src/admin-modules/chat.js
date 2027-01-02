import {
  auditEvent,
  canonicalUtc,
  cleanSearch,
  escapeLike,
  json,
  paged,
  parseHidden,
  parseId,
  readPaging,
  requireRole,
  safeJsonParse,
} from "../admin-core.js";

function parseDateFilter(value) {
  if (value === undefined || value === null || String(value).trim() === "") return { value: "" };
  const ms = Date.parse(String(value));
  if (!Number.isFinite(ms)) return { error: "invalid_date" };
  return { value: canonicalUtc(ms) };
}

function dateRange(payload) {
  const from = parseDateFilter(payload.from);
  const to = parseDateFilter(payload.to);
  if (from.error || to.error) return { error: "invalid_date" };
  if (from.value && to.value && from.value > to.value) return { error: "invalid_date_range" };
  return { value: { from: from.value, to: to.value } };
}

function parseConversationId(value) {
  return parseId(value);
}

function groupWhere(payload) {
  const q = cleanSearch(payload.q);
  const like = `%${escapeLike(q)}%`;
  const status = String(payload.status ?? "all").trim().toLowerCase();
  if (!["all", "active", "has_announcement", "invite"].includes(status)) return { error: "invalid_status" };
  const dates = dateRange(payload);
  if (dates.error) return { error: dates.error };
  return {
    sql: `c.kind = 'group'
      AND (? = '' OR CAST(c.id AS TEXT) = ? OR c.title LIKE ? ESCAPE '\\' OR c.created_by LIKE ? ESCAPE '\\')
      AND (? = 'all' OR (? = 'active' AND EXISTS (SELECT 1 FROM messages ma WHERE ma.conversation_id = c.id))
        OR (? = 'has_announcement' AND c.announcement <> '') OR (? = 'invite' AND c.invite_code IS NOT NULL))
      AND (? = '' OR c.created_at >= ?) AND (? = '' OR c.created_at <= ?)`,
    bindings: [q, q, like, like, status, status, status, status,
      dates.value.from, dates.value.from, dates.value.to, dates.value.to],
  };
}

function groupItem(row) {
  return {
    id: String(row.id),
    title: String(row.title ?? ""),
    intro: String(row.intro ?? ""),
    announcement: String(row.announcement ?? ""),
    created_by: String(row.created_by ?? ""),
    created_at: String(row.created_at ?? ""),
    last_message_at: String(row.last_message_at ?? ""),
    has_invite: row.invite_code !== null && row.invite_code !== undefined && String(row.invite_code) !== "",
    allow_image: Boolean(row.allow_image),
    member_count: Number(row.member_count ?? 0),
    message_count: Number(row.message_count ?? 0),
  };
}

async function chatGroups(env, payload) {
  const filters = groupWhere(payload);
  if (filters.error) return json({ error: filters.error }, 400);
  const paging = readPaging(payload);
  const from = `FROM conversations c
    LEFT JOIN (SELECT conversation_id, count(*) AS member_count FROM conversation_members GROUP BY conversation_id) mc ON mc.conversation_id = c.id
    LEFT JOIN (SELECT conversation_id, count(*) AS message_count FROM messages GROUP BY conversation_id) msg ON msg.conversation_id = c.id`;
  const count = await env.DB.prepare(`SELECT count(*) AS n ${from} WHERE ${filters.sql}`)
    .bind(...filters.bindings).first();
  const result = await env.DB.prepare(
    `SELECT c.id, c.title, c.intro, c.announcement, c.created_by, c.created_at, c.last_message_at,
            c.invite_code, c.allow_image, coalesce(mc.member_count, 0) AS member_count,
            coalesce(msg.message_count, 0) AS message_count
       ${from} WHERE ${filters.sql}
      ORDER BY c.last_message_at DESC, c.id DESC LIMIT ? OFFSET ?`,
  ).bind(...filters.bindings, paging.limit, paging.offset).all();
  return json(paged((result.results ?? []).map(groupItem), Number(count?.n ?? 0), paging));
}

async function getGroup(env, id) {
  return env.DB.prepare(
    `SELECT c.id, c.kind, c.title, c.intro, c.announcement, c.created_by, c.created_at,
            c.last_message_at, c.invite_code, c.allow_image,
            (SELECT count(*) FROM conversation_members cm WHERE cm.conversation_id = c.id) AS member_count,
            (SELECT count(*) FROM messages m WHERE m.conversation_id = c.id) AS message_count
       FROM conversations c WHERE c.id = ?`,
  ).bind(id).first();
}

async function chatGroupDetail(env, payload) {
  const id = parseConversationId(payload.id);
  if (!id) return json({ error: "invalid_id" }, 400);
  const group = await getGroup(env, id);
  if (!group) return json({ error: "not_found" }, 404);
  if (group.kind !== "group") return json({ error: "not_group" }, 400);
  const messages = await env.DB.prepare(
    `SELECT id, conversation_id, sender, sender_name,
            CASE WHEN removed = 1 THEN '' ELSE body END AS body,
            kind, created_at, removed, reply_to
       FROM messages WHERE conversation_id = ? ORDER BY id DESC LIMIT 20`,
  ).bind(id).all();
  return json({
    ...groupItem(group),
    messages: (messages.results ?? []).map((row) => ({
      id: String(row.id), conversation_id: String(row.conversation_id), sender: String(row.sender ?? ""),
      sender_name: String(row.sender_name ?? ""), body: String(row.body ?? ""), kind: String(row.kind ?? ""),
      created_at: String(row.created_at ?? ""), removed: Boolean(row.removed),
      reply_to: row.reply_to === null || row.reply_to === undefined ? null : String(row.reply_to),
    })),
  });
}

async function chatGroupMembers(env, payload) {
  const id = parseConversationId(payload.id);
  if (!id) return json({ error: "invalid_id" }, 400);
  const group = await getGroup(env, id);
  if (!group) return json({ error: "not_found" }, 404);
  if (group.kind !== "group") return json({ error: "not_group" }, 400);
  const q = cleanSearch(payload.q);
  const like = `%${escapeLike(q)}%`;
  const paging = readPaging(payload);
  const where = `conversation_id = ? AND (? = '' OR member = ? OR member_name LIKE ? ESCAPE '\\' OR nickname LIKE ? ESCAPE '\\')`;
  const bindings = [id, q, q, like, like];
  const count = await env.DB.prepare(`SELECT count(*) AS n FROM conversation_members WHERE ${where}`)
    .bind(...bindings).first();
  const result = await env.DB.prepare(
    `SELECT member, member_name, joined_at, last_read_at, muted, folded, pinned_at, nickname
       FROM conversation_members WHERE ${where}
      ORDER BY joined_at DESC, member ASC LIMIT ? OFFSET ?`,
  ).bind(...bindings, paging.limit, paging.offset).all();
  const removals = await env.DB.prepare(
    `SELECT id, conversation_id, member, member_name, reason, removed_at
       FROM admin_chat_member_removals WHERE conversation_id = ? AND active = 1
      ORDER BY removed_at DESC, id DESC LIMIT 200`,
  ).bind(id).all();
  return json(paged((result.results ?? []).map((row) => ({
    member: String(row.member), member_name: String(row.member_name ?? ""),
    joined_at: String(row.joined_at ?? ""), last_read_at: String(row.last_read_at ?? ""),
    muted: Boolean(row.muted), folded: Boolean(row.folded), pinned: row.pinned_at !== null,
    nickname: String(row.nickname ?? ""),
  })), Number(count?.n ?? 0), paging, {
    active_removals: (removals.results ?? []).map((row) => ({
      id: String(row.id), conversation_id: String(row.conversation_id), member: String(row.member),
      member_name: String(row.member_name ?? ""), reason: String(row.reason ?? ""), removed_at: String(row.removed_at ?? ""),
    })),
  }));
}

async function chatMessages(env, payload) {
  const rawGroupId = String(payload.group_id ?? "").trim();
  const groupId = rawGroupId === "" ? "" : parseConversationId(rawGroupId);
  if (rawGroupId !== "" && !groupId) return json({ error: "invalid_group_id" }, 400);
  if (groupId) {
    const group = await getGroup(env, groupId);
    if (!group) return json({ error: "not_found" }, 404);
    if (group.kind !== "group") return json({ error: "not_group" }, 400);
  }
  const q = cleanSearch(payload.q);
  const like = `%${escapeLike(q)}%`;
  const status = String(payload.status ?? "all").trim().toLowerCase();
  if (!["all", "visible", "removed"].includes(status)) return json({ error: "invalid_status" }, 400);
  const dates = dateRange(payload);
  if (dates.error) return json({ error: dates.error }, 400);
  const paging = readPaging(payload);
  const where = `c.kind = 'group' AND (? = '' OR m.conversation_id = ?)
    AND (? = '' OR CAST(m.id AS TEXT) = ? OR m.body LIKE ? ESCAPE '\\' OR m.sender LIKE ? ESCAPE '\\' OR m.sender_name LIKE ? ESCAPE '\\')
    AND (? = 'all' OR (? = 'removed' AND m.removed = 1) OR (? = 'visible' AND m.removed = 0))
    AND (? = '' OR m.created_at >= ?) AND (? = '' OR m.created_at <= ?)`;
  const bindings = [groupId ?? "", groupId ?? "", q, q, like, like, like,
    status, status, status, dates.value.from, dates.value.from, dates.value.to, dates.value.to];
  const from = "FROM messages m JOIN conversations c ON c.id = m.conversation_id";
  const count = await env.DB.prepare(`SELECT count(*) AS n ${from} WHERE ${where}`)
    .bind(...bindings).first();
  const result = await env.DB.prepare(
    `SELECT m.id, m.conversation_id, m.sender, m.sender_name,
            CASE WHEN m.removed = 1 THEN '' ELSE m.body END AS body,
            m.kind, m.created_at, m.removed, m.reply_to
       ${from} WHERE ${where} ORDER BY m.id DESC LIMIT ? OFFSET ?`,
  ).bind(...bindings, paging.limit, paging.offset).all();
  return json(paged((result.results ?? []).map((row) => ({
    id: String(row.id), conversation_id: String(row.conversation_id), sender: String(row.sender ?? ""),
    sender_name: String(row.sender_name ?? ""), body: String(row.body ?? ""), kind: String(row.kind ?? ""),
    created_at: String(row.created_at ?? ""), removed: Boolean(row.removed),
    reply_to: row.reply_to === null || row.reply_to === undefined ? null : String(row.reply_to),
  })), Number(count?.n ?? 0), paging));
}

async function chatGroupUpdate(env, payload, ctx) {
  const denied = requireRole(ctx, ["content"]);
  if (denied) return denied;
  const id = parseConversationId(payload.id);
  if (!id) return json({ error: "invalid_id" }, 400);
  const before = await getGroup(env, id);
  if (!before) return json({ error: "not_found" }, 404);
  if (before.kind !== "group") return json({ error: "not_group" }, 400);
  const updates = {};
  for (const [field, max] of [["title", 120], ["announcement", 2000], ["intro", 600]]) {
    if (Object.hasOwn(payload, field)) {
      if (typeof payload[field] !== "string" || payload[field].length > max) return json({ error: `invalid_${field}` }, 400);
      updates[field] = payload[field].trim();
    }
  }
  if (Object.hasOwn(payload, "allow_image")) {
    const allowImage = parseHidden(payload.allow_image);
    if (allowImage === null) return json({ error: "invalid_allow_image" }, 400);
    updates.allow_image = allowImage ? 1 : 0;
  }
  if (Object.keys(updates).length === 0) return json({ error: "no_fields" }, 400);
  const fields = Object.keys(updates);
  const assignments = fields.map((field) => `${field} = ?`).join(", ");
  await env.DB.prepare(`UPDATE conversations SET ${assignments} WHERE id = ? AND kind = 'group'`)
    .bind(...fields.map((field) => updates[field]), id).run();
  const after = await getGroup(env, id);
  const summary = (row) => ({
    title: row.title, announcement: row.announcement, intro: row.intro, allow_image: Boolean(row.allow_image),
  });
  await auditEvent(env, ctx, {
    action: "chat-group-update", domain: "chat-groups", targetId: id,
    reason: String(payload.reason ?? "").trim().slice(0, 300), before: summary(before), after: summary(after),
  });
  return json({ ok: true, id, title: after.title, announcement: after.announcement,
    allow_image: Boolean(after.allow_image), intro: after.intro });
}

async function chatMessageModerate(env, payload, ctx) {
  const denied = requireRole(ctx, ["content"]);
  if (denied) return denied;
  const id = parseConversationId(payload.id);
  if (!id) return json({ error: "invalid_id" }, 400);
  const removed = parseHidden(payload.removed);
  if (removed === null) return json({ error: "invalid_removed" }, 400);
  const reason = String(payload.reason ?? "").trim();
  if (reason.length > 300) return json({ error: "invalid_reason" }, 400);
  const before = await env.DB.prepare(
    `SELECT m.id, m.conversation_id, m.removed FROM messages m
      JOIN conversations c ON c.id = m.conversation_id WHERE m.id = ? AND c.kind = 'group'`,
  ).bind(id).first();
  if (!before) {
    const message = await env.DB.prepare("SELECT id FROM messages WHERE id = ?").bind(id).first();
    return message ? json({ error: "not_group_message" }, 400) : json({ error: "not_found" }, 404);
  }
  const result = await env.DB.prepare(
    `UPDATE messages SET removed = ? WHERE id = ?
       AND conversation_id IN (SELECT id FROM conversations WHERE kind = 'group')`,
  ).bind(removed ? 1 : 0, id).run();
  if (Number(result?.meta?.changes ?? 0) === 0) return json({ error: "not_found" }, 404);
  await auditEvent(env, ctx, {
    action: removed ? "chat-message-remove" : "chat-message-restore", domain: "chat-messages",
    targetId: id, reason,
    before: { conversation_id: String(before.conversation_id), removed: Boolean(before.removed) },
    after: { conversation_id: String(before.conversation_id), removed },
  });
  return json({ ok: true, id, removed });
}

async function chatMemberRemove(env, payload, ctx) {
  const denied = requireRole(ctx, ["content"]);
  if (denied) return denied;
  const conversationId = parseConversationId(payload.conversation_id);
  if (!conversationId) return json({ error: "invalid_conversation_id" }, 400);
  const member = String(payload.member ?? "").trim();
  if (!member || member.length > 60) return json({ error: "invalid_member" }, 400);
  const reason = String(payload.reason ?? "").trim();
  if (reason.length > 300) return json({ error: "invalid_reason" }, 400);
  const group = await getGroup(env, conversationId);
  if (!group) return json({ error: "not_found" }, 404);
  if (group.kind !== "group") return json({ error: "not_group" }, 400);
  const active = await env.DB.prepare(
    "SELECT id FROM admin_chat_member_removals WHERE conversation_id = ? AND member = ? AND active = 1 LIMIT 1",
  ).bind(conversationId, member).first();
  if (active) return json({ error: "active_removal_exists" }, 409);
  const snapshot = await env.DB.prepare(
    `SELECT conversation_id, member, member_name, joined_at, last_read_at, pinned_at,
            muted, nickname, folded, typing_at
       FROM conversation_members WHERE conversation_id = ? AND member = ?`,
  ).bind(conversationId, member).first();
  if (!snapshot) return json({ error: "member_not_found" }, 404);
  const now = canonicalUtc();
  const snapshotJson = JSON.stringify(snapshot);
  try {
    const results = await env.DB.batch([
      env.DB.prepare(
        `INSERT INTO admin_chat_member_removals
           (conversation_id, member, member_name, snapshot_json, reason, removed_at, restored_at, active)
         SELECT ?, ?, ?, ?, ?, ?, NULL, 1
          WHERE EXISTS (SELECT 1 FROM conversation_members WHERE conversation_id = ? AND member = ?)
            AND NOT EXISTS (SELECT 1 FROM admin_chat_member_removals WHERE conversation_id = ? AND member = ? AND active = 1)`,
      ).bind(conversationId, member, String(snapshot.member_name ?? ""), snapshotJson, reason, now,
        conversationId, member, conversationId, member),
      env.DB.prepare(
        `DELETE FROM conversation_members
          WHERE conversation_id = ? AND member = ?
            AND EXISTS (
              SELECT 1 FROM admin_chat_member_removals
               WHERE conversation_id = ? AND member = ? AND active = 1
                 AND removed_at = ? AND snapshot_json = ? AND reason = ?
            )`,
      ).bind(conversationId, member, conversationId, member, now, snapshotJson, reason),
    ]);
    const inserted = Number(results[0]?.meta?.changes ?? 0);
    const deleted = Number(results[1]?.meta?.changes ?? 0);
    if (inserted !== 1 || deleted !== 1) {
      // 竞争下成员可能已被移除；清理本次孤立的 active 快照，避免产生不可恢复的假记录。
      if (inserted === 1 && deleted === 0) {
        await env.DB.prepare(
          "DELETE FROM admin_chat_member_removals WHERE conversation_id = ? AND member = ? AND active = 1 AND removed_at = ?",
        ).bind(conversationId, member, now).run();
      }
      const activeNow = await env.DB.prepare(
        "SELECT id FROM admin_chat_member_removals WHERE conversation_id = ? AND member = ? AND active = 1 LIMIT 1",
      ).bind(conversationId, member).first();
      return activeNow ? json({ error: "active_removal_exists" }, 409) : json({ error: "member_not_found" }, 404);
    }
    const removal = await env.DB.prepare(
      "SELECT id FROM admin_chat_member_removals WHERE conversation_id = ? AND member = ? AND active = 1 ORDER BY id DESC LIMIT 1",
    ).bind(conversationId, member).first();
    await auditEvent(env, ctx, {
      action: "chat-member-remove", domain: "chat-group-members", targetId: `${conversationId}:${member}`,
      reason, before: { member: snapshot, active_removal: false },
      after: { member: null, removal_id: removal?.id ?? null, active: true },
    });
    return json({ ok: true, conversation_id: conversationId, member, removal_id: removal?.id ?? null });
  } catch {
    return json({ error: "database_unavailable" }, 503);
  }
}

async function findActiveRemoval(env, payload) {
  const removalId = payload.removal_id === undefined || payload.removal_id === null || String(payload.removal_id).trim() === ""
    ? null : parseId(payload.removal_id);
  const rawConversation = payload.conversation_id;
  const rawMember = payload.member;
  if (payload.removal_id !== undefined && payload.removal_id !== null && String(payload.removal_id).trim() !== "" && !removalId) {
    return { error: "invalid_removal_id" };
  }
  if (removalId) {
    const row = await env.DB.prepare(
      "SELECT id, conversation_id, member, member_name, snapshot_json, reason FROM admin_chat_member_removals WHERE id = ? AND active = 1",
    ).bind(removalId).first();
    return row ? { row } : { error: "not_found", status: 404 };
  }
  const conversationId = parseConversationId(rawConversation);
  const member = String(rawMember ?? "").trim();
  if (!conversationId || !member || member.length > 60) return { error: "invalid_restore_target" };
  const row = await env.DB.prepare(
    `SELECT id, conversation_id, member, member_name, snapshot_json, reason
       FROM admin_chat_member_removals
      WHERE conversation_id = ? AND member = ? AND active = 1 ORDER BY id DESC LIMIT 1`,
  ).bind(conversationId, member).first();
  return row ? { row } : { error: "not_found", status: 404 };
}

async function chatMemberRestore(env, payload, ctx) {
  const denied = requireRole(ctx, ["content"]);
  if (denied) return denied;
  const reason = String(payload.reason ?? "").trim();
  if (reason.length > 300) return json({ error: "invalid_reason" }, 400);
  const found = await findActiveRemoval(env, payload);
  if (found.error) return json({ error: found.error }, found.status ?? 400);
  const removal = found.row;
  const group = await getGroup(env, String(removal.conversation_id));
  if (!group) return json({ error: "not_found" }, 404);
  if (group.kind !== "group") return json({ error: "not_group" }, 400);
  const snapshot = safeJsonParse(removal.snapshot_json, null);
  if (!snapshot || typeof snapshot !== "object" || Array.isArray(snapshot) ||
      String(snapshot.conversation_id) !== String(removal.conversation_id) || String(snapshot.member) !== String(removal.member)) {
    return json({ error: "invalid_snapshot" }, 503);
  }
  const already = await env.DB.prepare(
    "SELECT member FROM conversation_members WHERE conversation_id = ? AND member = ?",
  ).bind(removal.conversation_id, removal.member).first();
  const restoredAt = canonicalUtc();
  try {
    if (!already) {
      await env.DB.prepare(
        `INSERT OR IGNORE INTO conversation_members
           (conversation_id, member, member_name, joined_at, last_read_at, pinned_at, muted, nickname, folded, typing_at)
         VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)`,
      ).bind(
        removal.conversation_id, removal.member, String(snapshot.member_name ?? ""), String(snapshot.joined_at ?? restoredAt),
        String(snapshot.last_read_at ?? restoredAt), snapshot.pinned_at ?? null, Number(snapshot.muted ?? 0),
        String(snapshot.nickname ?? ""), Number(snapshot.folded ?? 0), snapshot.typing_at ?? null,
      ).run();
    }
    await env.DB.prepare(
      "UPDATE admin_chat_member_removals SET active = 0, restored_at = ? WHERE id = ? AND active = 1",
    ).bind(restoredAt, removal.id).run();
  } catch {
    return json({ error: "database_unavailable" }, 503);
  }
  await auditEvent(env, ctx, {
    action: "chat-member-restore", domain: "chat-group-members", targetId: `${removal.conversation_id}:${removal.member}`,
    reason: reason || String(removal.reason ?? ""),
    before: { removal_id: String(removal.id), active: true, already_member: Boolean(already) },
    after: { removal_id: String(removal.id), active: false, restored_at: restoredAt },
  });
  return json({ ok: true, conversation_id: String(removal.conversation_id), member: String(removal.member), already_member: Boolean(already) });
}

export const actions = {
  "chat-groups": async (env, payload) => chatGroups(env, payload),
  "chat-group-detail": async (env, payload) => chatGroupDetail(env, payload),
  "chat-group-members": async (env, payload) => chatGroupMembers(env, payload),
  "chat-messages": async (env, payload) => chatMessages(env, payload),
  "chat-group-update": async (env, payload, ctx) => chatGroupUpdate(env, payload, ctx),
  "chat-message-moderate": async (env, payload, ctx) => chatMessageModerate(env, payload, ctx),
  "chat-member-remove": async (env, payload, ctx) => chatMemberRemove(env, payload, ctx),
  "chat-member-restore": async (env, payload, ctx) => chatMemberRestore(env, payload, ctx),
};
