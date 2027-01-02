import { canonicalUtc } from "./admin-core.js";
import { sendSmtpMail } from "./smtp.js";

/** At-least-once delivery. A lease prevents concurrent cron invocations sending the same row. */
export async function notifyResearchApplicants(env, options = {}) {
  const sendMail = options.sendMail ?? sendSmtpMail;
  if (!options.sendMail && (!env.FOXMAIL_USER || !env.FOXMAIL_AUTH_CODE)) {
    return { sent: 0, failed: 0, skipped: "mail_not_configured" };
  }
  const nowMs = options.now ?? Date.now();
  const now = canonicalUtc(nowMs);
  const lease = canonicalUtc(nowMs + 10 * 60_000);
  // An application can be withdrawn/replaced. Never deliver an obsolete review result.
  await env.DB.prepare(`UPDATE research_notification_outbox SET cancelled = 1
    WHERE sent_at IS NULL AND cancelled = 0 AND NOT EXISTS (
      SELECT 1 FROM research_applications a
       WHERE a.id = research_notification_outbox.application_id
         AND a.owner = research_notification_outbox.owner AND a.status = research_notification_outbox.status
    )`).run();
  const pending = await env.DB.prepare(`SELECT application_id FROM research_notification_outbox
    WHERE sent_at IS NULL AND cancelled = 0 AND next_attempt_at <= ?
      AND (lease_until IS NULL OR lease_until <= ?) ORDER BY created_at, application_id LIMIT 20`
  ).bind(now, now).all();
  let sent = 0;
  let failed = 0;
  for (const { application_id: id } of pending.results ?? []) {
    const row = await env.DB.prepare(`UPDATE research_notification_outbox
       SET lease_until = ?, attempts = attempts + 1
     WHERE application_id = ? AND sent_at IS NULL AND cancelled = 0 AND next_attempt_at <= ?
       AND (lease_until IS NULL OR lease_until <= ?)
     RETURNING owner, status, attempts`
    ).bind(lease, id, now, now).first();
    if (!row) continue;
    try {
      // Legacy user_emails is notification-only and is deliberately not consulted.
      const account = await env.DB.prepare(`SELECT e.email FROM user_email_accounts e
        WHERE e.user_id = ? AND trim(e.email) <> ''
          AND EXISTS (SELECT 1 FROM research_applications a WHERE a.id = ? AND a.owner = e.user_id AND a.status = ?)
          AND NOT EXISTS (SELECT 1 FROM identity_ban b WHERE b.user_id = e.user_id)`
      ).bind(row.owner, id, row.status).first();
      if (!account || /[\r\n]/.test(account.email)) throw new Error("verified_email_unavailable");
      const approved = row.status === "approved";
      await sendMail(env, {
        to: account.email,
        subject: approved ? "UniCanta 申请已通过" : "UniCanta 申请审核结果",
        text: approved
          ? "你的 UniCanta 申请已通过。请打开应用查看。申请时提交的应用清单已删除。"
          : "你的 UniCanta 申请暂未通过。你可以在应用中查看当前状态。申请时提交的应用清单已删除。",
      });
      await env.DB.prepare(`UPDATE research_notification_outbox SET sent_at = ?, lease_until = NULL
        WHERE application_id = ? AND lease_until = ? AND sent_at IS NULL`
      ).bind(now, id, lease).run();
      sent++;
    } catch {
      // Log only aggregate counts at the caller. Mail providers may include recipients in errors.
      const retry = canonicalUtc(nowMs + Math.min(60, 5 * Math.max(1, row.attempts)) * 60_000);
      await env.DB.prepare(`UPDATE research_notification_outbox SET lease_until = NULL, next_attempt_at = ?
        WHERE application_id = ? AND lease_until = ? AND sent_at IS NULL`
      ).bind(retry, id, lease).run();
      failed++;
    }
  }
  return { sent, failed };
}
