// 官方群（12 灰度测试群、18 Bug 反馈群）的每日清空任务。
//
// 运营要求：两个官方群已禁言、成员已清空、不再自动入群（迁移 0123），并且每天清空一次聊天记录，
// 避免群里攒着历史消息继续占用 D1 读取量。由 index.js 的 scheduled() 在每 5 分钟的 cron 里调用：
// 北京时间 04:00（UTC 20:00）之后的第一轮执行，用 chat_purge_state 记下当天日期，当天只清一次。

/** 需要每日清空的官方群会话号，与 0123 迁移、客户端 OfficialGroups 保持一致。 */
export const DAILY_PURGE_CONVERSATIONS = Object.freeze([12, 18]);

/** 每日清空的 UTC 小时（20 = 北京时间次日 04:00）。 */
const PURGE_UTC_HOUR = 20;

function canonicalUtc(ms) {
  const iso = new Date(ms).toISOString();
  return `${iso.slice(0, 19)}${iso.slice(19, 23)}000Z`;
}

/**
 * 每天清一次官方群的聊天记录。返回计数，不抛异常（调用方还会再兜一层）。
 * 非目标时段 / 当天已清过直接跳过。
 */
export async function purgeOfficialChatsDaily(env, scheduledAt) {
  const at = new Date(Number(scheduledAt) || Date.now());
  if (at.getUTCHours() < PURGE_UTC_HOUR) return { skipped: true, reason: "before_window" };
  const day = at.toISOString().slice(0, 10);
  const state = await env.DB.prepare("SELECT day FROM chat_purge_state WHERE id = 1 LIMIT 1").first();
  if (state?.day === day) return { skipped: true, reason: "already", day };

  const ids = DAILY_PURGE_CONVERSATIONS;
  const marks = ids.map(() => "?").join(",");
  const before = await env.DB.prepare(
    `SELECT count(*) AS n FROM messages WHERE conversation_id IN (${marks})`,
  ).bind(...ids).first();
  const now = canonicalUtc(at.getTime());
  await env.DB.batch([
    env.DB.prepare(
      `DELETE FROM message_hidden
        WHERE message_id IN (SELECT id FROM messages WHERE conversation_id IN (${marks}))`,
    ).bind(...ids),
    env.DB.prepare(`DELETE FROM messages WHERE conversation_id IN (${marks})`).bind(...ids),
    env.DB.prepare(`DELETE FROM group_rename_log WHERE conversation_id IN (${marks})`).bind(...ids),
    env.DB.prepare(`DELETE FROM group_avatar_log WHERE conversation_id IN (${marks})`).bind(...ids),
    env.DB.prepare(
      "INSERT INTO chat_purge_state (id, day, updated_at) VALUES (1, ?, ?) " +
      "ON CONFLICT(id) DO UPDATE SET day = excluded.day, updated_at = excluded.updated_at",
    ).bind(day, now),
  ]);
  return { purged: Number(before?.n ?? 0) || 0, day };
}
