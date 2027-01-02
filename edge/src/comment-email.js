const KIND_LABELS = {
  plan: "方案",
  app: "应用",
  recommend: "推荐条目",
  airport: "机场",
  post: "帖子",
};

async function defaultSendMail(env, mail) {
  const { sendSmtpMail } = await import("./smtp.js");
  return sendSmtpMail(env, mail);
}

function mailReady(env, options) {
  return Boolean(options.sendMail || (env?.FOXMAIL_USER && env?.FOXMAIL_AUTH_CODE));
}

export async function recentCommentDetails(env, kind, target, limit = 20) {
  if (!env?.DB?.prepare || !KIND_LABELS[kind]) return [];
  const max = Math.max(1, Math.min(100, Number(limit) || 20));
  const rows = await env.DB.prepare(
    `SELECT v.source_id, v.author, v.body, v.created_at,
            CASE WHEN v.source_system = 'edge'
                 THEN (SELECT c.author_id FROM comments c WHERE c.id = v.source_id)
                 ELSE (SELECT s.author_id FROM community_comments_shadow s
                        WHERE s.source_system = v.source_system AND s.source_id = v.source_id)
            END AS author_id
       FROM comments_visible v
      WHERE v.kind = ? AND v.target = ?
      ORDER BY v.created_at DESC, v.source_id_order DESC
      LIMIT ?`,
  ).bind(kind, String(target), max).all();
  return (rows?.results || []).slice().reverse().map((row) => ({
    id: String(row.source_id || ""),
    author: String(row.author || "有人").trim() || "有人",
    authorId: String(row.author_id || ""),
    body: String(row.body || "").trim(),
    createdAt: String(row.created_at || "").trim(),
  }));
}

/** 直接评论回复邮件：发给被回复评论的作者，内容包含原评论与本次回复。 */
export async function notifyCommentReply(env = {}, info = {}, options = {}) {
  const kind = String(info.kind || "");
  const target = String(info.target || "").trim();
  const parentAuthorId = String(info.parentAuthorId || "").trim();
  const replyAuthorId = String(info.replyAuthorId || "").trim();
  if (!env?.DB?.prepare || !KIND_LABELS[kind] || !parentAuthorId || parentAuthorId === replyAuthorId) {
    return { ok: true, skipped: true, reason: "not_a_notifiable_reply" };
  }
  if (!mailReady(env, options)) return { ok: true, skipped: true, reason: "smtp_not_configured" };

  const recipient = await env.DB.prepare(
    "SELECT email FROM user_emails WHERE user_id = ? AND email <> ''",
  ).bind(parentAuthorId).first();
  const email = String(recipient?.email || "").trim();
  if (!email) return { ok: true, skipped: true, reason: "email_not_bound" };

  const label = KIND_LABELS[kind];
  const item = String(info.itemTitle || "").trim() || `${label} #${target}`;
  const replyAuthor = String(info.replyAuthor || "有人").trim() || "有人";
  const replyBody = String(info.replyBody || "").trim();
  const parentAuthor = String(info.parentAuthor || "对方").trim() || "对方";
  const parentBody = String(info.parentBody || "").trim();
  const subject = `UniCanta：有人回复了你在「${item}」下的评论`;
  const text = [
    `有人回复了你在「${item}」下的评论：`,
    "",
    `原评论（${parentAuthor}）：`,
    parentBody || "（原评论内容为空）",
    "",
    `新回复（${replyAuthor}）：`,
    replyBody || "（回复内容为空）",
    "",
    "打开 UniCanta 查看完整评论对话。",
  ].join("\r\n");

  try {
    await (options.sendMail ?? defaultSendMail)(env, { to: email, subject, text });
    return { ok: true, checked: 1, sent: 1, failed: 0 };
  } catch (error) {
    console.warn(JSON.stringify({
      task: "comment_reply_notify",
      ok: false,
      error: String(error?.message || error).slice(0, 200),
    }));
    return { ok: true, checked: 1, sent: 0, failed: 1 };
  }
}

/** 反馈有新回复时通知反馈人：站内回复由客户端下一次刷新读取，邮箱作为可选提醒。 */
export async function notifyBugReportReply(env = {}, info = {}, options = {}) {
  const userId = String(info.userId || "").trim();
  const body = String(info.body || "").trim();
  if (!env?.DB?.prepare || !userId || !body) return { ok: true, skipped: true, reason: "invalid_reply" };
  if (!mailReady(env, options)) return { ok: true, skipped: true, reason: "smtp_not_configured" };
  const recipient = await env.DB.prepare(
    "SELECT email FROM user_emails WHERE user_id = ? AND email <> ''",
  ).bind(userId).first();
  const email = String(recipient?.email || "").trim();
  if (!email) return { ok: true, skipped: true, reason: "email_not_bound" };
  const title = String(info.title || "软件反馈").trim() || "软件反馈";
  const author = String(info.authorName || "UniCanta 管理员").trim() || "UniCanta 管理员";
  const subject = `UniCanta：你的软件反馈「${title}」有新回复`;
  const text = [
    `你的软件反馈「${title}」有新回复：`,
    "",
    `${author}：`,
    body,
    "",
    "打开 UniCanta，在「关于 → 软件反馈 → 我的反馈」中查看并继续留言。",
  ].join("\r\n");
  try {
    await (options.sendMail ?? defaultSendMail)(env, { to: email, subject, text });
    return { ok: true, checked: 1, sent: 1, failed: 0 };
  } catch (error) {
    console.warn(JSON.stringify({ task: "bug_report_reply_notify", ok: false, error: String(error?.message || error).slice(0, 200) }));
    return { ok: true, checked: 1, sent: 0, failed: 1 };
  }
}

/** 反馈人补充留言后，给后台维护邮箱发提醒（未配置时静默跳过）。 */
export async function notifyBugReportUserReply(env = {}, info = {}, options = {}) {
  const body = String(info.body || "").trim();
  const adminEmail = String(env?.BUG_REPORT_ADMIN_EMAIL || env?.FOXMAIL_USER || "").trim();
  if (!body || !adminEmail) return { ok: true, skipped: true, reason: "admin_email_not_configured" };
  if (!mailReady(env, options)) return { ok: true, skipped: true, reason: "smtp_not_configured" };
  const title = String(info.title || "软件反馈").trim() || "软件反馈";
  const userId = String(info.userId || "").trim() || "未知用户";
  const subject = `UniCanta：软件反馈「${title}」有新的用户留言`;
  const text = [
    `软件反馈「${title}」（用户 ${userId}）有新的留言：`,
    "",
    body,
    "",
    "打开 UniCanta 管理后台 → 社区与聊天 → 软件反馈 查看并回复。",
  ].join("\r\n");
  try {
    await (options.sendMail ?? defaultSendMail)(env, { to: adminEmail, subject, text });
    return { ok: true, checked: 1, sent: 1, failed: 0 };
  } catch (error) {
    console.warn(JSON.stringify({ task: "bug_report_user_reply_notify", ok: false, error: String(error?.message || error).slice(0, 200) }));
    return { ok: true, checked: 1, sent: 0, failed: 1 };
  }
}

export function formatCommentDetails(items, expectedCount = items.length) {
  if (!items.length) return ["  （评论正文暂不可用，请打开 UniCanta 查看）"];
  const lines = [];
  for (const item of items) {
    const body = String(item.body || "").trim();
    const time = item.createdAt ? ` · ${item.createdAt}` : "";
    lines.push(`  ${item.author || "有人"}${time}：`, `  ${body || "（评论内容为空）"}`);
  }
  const omitted = Math.max(0, Number(expectedCount) - items.length);
  if (omitted) lines.push(`  还有 ${omitted} 条新评论未在本邮件展开。`);
  return lines;
}
