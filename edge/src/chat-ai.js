// 群 AI 的 D1 侧：入队（发消息时命中 @群聊AI）与客户端轮询（ai_poll）。
//
//   * 入队 = 写回执 + 任务行，并从 D1 读取提问者自己的卸载记录和本群明确分享的记录；
//   * 记录上下文随内部请求交给会话 Durable Object，模型用包名与故障描述做对应分析；
//   * 模型调用在 Durable Object（`chat-room.js` 的 `/ai-run`）里执行，密钥只放 Worker secret；
//   * `ai_poll` 只负责提醒客户端刷新消息。

import { notifyChatRoom, notifyChatAiRun } from "./chat-room.js";

/** 与原文 `body ~ '@\\s*群聊AI'` 同一条判据。 */
const AI_MENTION = /@\s*群聊AI/;
const ACK_TEXT = "收到，正在分析…";
const MAX_QUESTION_LENGTH = 1000;
const MAX_SHARED_OWNERS = 8;
const MAX_CONTEXT_CHARACTERS = 24_000;

function canonicalUtc(ms) {
  const iso = new Date(ms).toISOString();
  return `${iso.slice(0, 19)}${iso.slice(19, 23)}000Z`;
}

function parseList(value) {
  try {
    const parsed = typeof value === "string" ? JSON.parse(value || "[]") : value;
    // 只把合法 Android 包名放入模型上下文，避免名单里的任意文本被当成分析指令。
    return Array.isArray(parsed)
      ? parsed.filter((item) => typeof item === "string" && /^[A-Za-z0-9_]+(?:\.[A-Za-z0-9_]+)+$/.test(item))
      : [];
  } catch {
    return [];
  }
}

function ownerId(value) {
  const owner = String(value ?? "").trim();
  return /^[0-9]{1,20}$/.test(owner) ? owner : "";
}

function boundedSection(label, values, remaining) {
  const empty = `${label}无`;
  if (values.length === 0) return empty.length <= remaining ? empty : "";
  if (label.length >= remaining) return "";

  let used = label.length;
  const included = [];
  for (const value of values) {
    const separator = included.length === 0 ? "" : ", ";
    if (used + separator.length + value.length > remaining) break;
    included.push(value);
    used += separator.length + value.length;
  }
  const omitted = values.length - included.length;
  const suffix = omitted > 0 && used < remaining
    ? `${included.length ? ", " : ""}…(+${omitted})`.slice(0, remaining - used)
    : "";
  return `${label}${included.join(", ")}${suffix}`;
}

function safeDeviceField(value) {
  return String(value ?? "").replace(/[\r\n\u2028\u2029]/g, " ").replace(/[^\p{L}\p{N} _.,()\-+]/gu, "").trim().slice(0, 80);
}

function formatRecord(row, requester, budget) {
  if (budget <= 0) return "";
  const isRequester = String(row.owner) === requester;
  const role = isRequester
    ? `【提问者本人卸载记录 owner=${requester}】`
    : `【群内已分享记录 owner=${row.owner}；只作参考，不代表提问者】`;
  const device = [row.brand, row.rom, row.rom_version == null ? "" : `Android ${row.rom_version}`, row.model, row.codename]
    .map(safeDeviceField)
    .filter(Boolean)
    .join(" / ");
  const head = `${role}\n设备：${device || "未记录"}\n`;
  let remaining = Math.max(0, budget - head.length - 32);
  const uninstall = boundedSection("卸载包名：", parseList(row.uninstall_json), remaining);
  remaining -= uninstall.length + 1;
  const frozen = boundedSection("停用包名：", parseList(row.frozen_json), remaining);
  const truncated = uninstall.includes("…") || frozen.includes("…") ? "\n（记录较长，名单内容已截断）" : "";
  const text = `${head}${uninstall}\n${frozen}${truncated}`;
  return text.length <= budget ? text : `${text.slice(0, Math.max(0, budget - 1))}…`;
}

/** 读取本人记录和本群显式分享的卸载记录；读取失败时仍让模型明确报告数据状态。 */
export async function loadAiDeletionContext(env, conversationId, askedBy) {
  const requester = ownerId(askedBy);
  if (!requester) return "【卸载记录读取状态】提问者身份号格式无效；不要把其他人的记录当作提问者的。";

  try {
    const shares = await env.DB.prepare(
      `SELECT sender, body FROM messages
        WHERE conversation_id = ?1 AND kind = 'share' AND removed = 0
          AND json_valid(body) AND json_extract(body, '$.k') = 'deletion'
        ORDER BY id DESC LIMIT 100`,
    ).bind(conversationId).all();

    const sharedOwners = [];
    for (const message of shares?.results ?? []) {
      try {
        const card = JSON.parse(String(message.body ?? ""));
        const owner = card?.k === "deletion" ? ownerId(card.t) : "";
        // A deletion card grants record access only when its author shared their own record.
        if (owner && String(message.sender ?? "") === owner && owner !== requester && !sharedOwners.includes(owner)) {
          sharedOwners.push(owner);
        }
        if (sharedOwners.length >= MAX_SHARED_OWNERS) break;
      } catch {
        // 旧消息或损坏卡片不应阻断 AI 对问题的回答。
      }
    }

    const owners = [requester, ...sharedOwners];
    const recordFilter = sharedOwners.length > 0
      ? `owner = ? OR (owner IN (${sharedOwners.map(() => "?").join(", ")}) AND is_public = 1)`
      : "owner = ?";
    const rows = await env.DB.prepare(
      `SELECT owner, uninstall_json, frozen_json, is_public, brand, rom, rom_version, model, codename
         FROM deletion_records WHERE ${recordFilter}`,
    ).bind(...owners).all();
    const byOwner = new Map((rows?.results ?? []).map((row) => [String(row.owner), row]));
    const ownRecord = byOwner.get(requester);
    // Another member's card is not enough to expose their private list. The owner's own
    // deletion card is the normal path (the client requires is_public before sending it);
    // this explicit server-side gate also covers records changed to private before the AI runs.
    const otherRecords = sharedOwners
      .map((owner) => byOwner.get(owner))
      .filter((row) => row && Number(row.is_public) === 1);

    if (!ownRecord && otherRecords.length === 0) {
      return "【卸载记录查询结果】提问者本人还没有上传卸载/停用记录，本群也没有可用的已分享记录。请直接引导他打开 UniCanta 的「备份与恢复」页，点右上角的云朵图标「同步到云端」上传当前记录，上传后再 @ 我分析；不要让他分享卡片，也不要根据其他机型猜具体包名。";
    }

    const intro = "【D1 卸载记录分析依据】\n";
    const footer = "\n\n请优先按提问者本人设备与卸载包名匹配故障；群友记录只能作旁证，不能当作提问者卸载过的证据。若提问者本人记录缺失，直接引导他去「备份与恢复」页点右上角「同步到云端」上传，不要走旧的分享卡片流程。没有明确包名依据时说明不确定，不编造。";
    let remaining = Math.max(0, MAX_CONTEXT_CHARACTERS - intro.length - footer.length);
    const sections = [];
    if (ownRecord) {
      const own = formatRecord(ownRecord, requester, Math.min(remaining, 18_000));
      sections.push(own);
      remaining -= own.length + 2;
    } else {
      const missing = `【提问者本人卸载记录 owner=${requester}】没有找到上传记录；请引导提问者到「备份与恢复」页点右上角「同步到云端」上传，不得用群友清单代替。`;
      sections.push(missing);
      remaining -= missing.length + 2;
    }
    for (const row of otherRecords) {
      if (remaining < 256) break;
      const section = formatRecord(row, requester, Math.min(remaining, 3_000));
      sections.push(section);
      remaining -= section.length + 2;
    }
    const answer = `${intro}${sections.join("\n\n")}${footer}`;
    return answer.length <= MAX_CONTEXT_CHARACTERS ? answer : `${answer.slice(0, MAX_CONTEXT_CHARACTERS - 1)}…`;
  } catch (error) {
    console.warn(JSON.stringify({
      task: "chat_ai_deletion_context",
      ok: false,
      error: String(error?.message || error).slice(0, 160),
    }));
    return "【卸载记录查询结果】D1 记录读取暂时失败。请告知提问者当前读不到云端卸载记录，去「备份与恢复」页重新点右上角「同步到云端」上传，或稍后重试；不要推测具体包名。";
  }
}

export function mentionsAi(body) {
  return AI_MENTION.test(String(body ?? ""));
}

/** 一条 @群聊AI 的消息入队：回执、任务、卸载记录上下文、通知模型。 */
export async function queueAiJob(env, conversationId, askedBy, question) {
  const conversation = await env.DB.prepare(
    "SELECT kind FROM conversations WHERE id = ?1 LIMIT 1",
  ).bind(conversationId).first();
  if (!conversation || String(conversation.kind) !== "group") return null;

  const deletionContext = await loadAiDeletionContext(env, conversationId, askedBy);
  const at = canonicalUtc(Date.now());
  const row = await env.DB.prepare(
    `UPDATE chat_id_seq SET next_message = next_message + 1 WHERE singleton = 1 RETURNING next_message - 1 AS id`,
  ).first();
  const ackId = Number(row?.id);
  if (!Number.isSafeInteger(ackId) || ackId <= 0) throw new Error("chat_id_seq not initialised");

  const text = String(question ?? "").slice(0, MAX_QUESTION_LENGTH);

  await env.DB.batch([
    env.DB.prepare(
      `INSERT INTO messages (id, conversation_id, sender, sender_name, body, created_at, removed, kind, mentions_json, reply_to)
       VALUES (?1, ?2, 'ai', '群聊AI', ?3, ?4, 0, 'text', '[]', NULL)`,
    ).bind(ackId, conversationId, ACK_TEXT, at),
    env.DB.prepare("UPDATE conversations SET last_message_at = ?1 WHERE id = ?2").bind(at, conversationId),
    env.DB.prepare(
      `INSERT INTO chat_ai_jobs (ack_message_id, conversation_id, asked_by, question, outcome, created_at)
       VALUES (?1, ?2, ?3, ?4, 'pending', ?5)`,
    ).bind(ackId, conversationId, askedBy, text, at),
  ]);

  await notifyChatRoom(env, conversationId, { type: "message", conversation_id: conversationId, id: ackId });
  await notifyChatAiRun(env, conversationId, { ackId, conversationId, question: text, deletionContext });

  return ackId;
}

/** 客户端每 2 秒调的 `ai_poll`：把这个会话里已办完的任务数出来、标成已拉。 */
export async function aiPoll(env, me, conversationId) {
  if (!Number.isSafeInteger(conversationId) || conversationId <= 0) return 0;
  const member = await env.DB.prepare(
    "SELECT 1 AS ok FROM conversation_members WHERE conversation_id = ?1 AND member = ?2 LIMIT 1",
  ).bind(conversationId, me).first();
  if (!member?.ok) return 0;

  const at = canonicalUtc(Date.now());
  const result = await env.DB.prepare(
    `UPDATE chat_ai_jobs SET polled_at = ?1
      WHERE conversation_id = ?2 AND outcome <> 'pending' AND polled_at IS NULL`,
  ).bind(at, conversationId).run();

  return Number(result?.meta?.changes ?? 0) || 0;
}
