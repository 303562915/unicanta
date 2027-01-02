// 评论举报后台：查看判官队列、查看投票明细，管理员可一键处理。
//
// 动作：
//   comment-reports-v2     举报单列表（status = pending / banned / all）
//   comment-report-detail  单条举报 + 判官投票明细
//   comment-report-action  管理员处理：
//     approve        一键封禁作者并标记已处理
//     delete_comment 删除/隐藏被举报评论，并删除举报单
//     revoke         撤销封禁（含关联指纹封禁）并删除举报单
//     delete_report  只删除举报单（保留封禁与评论）
//
// 管理员动作不受判官票数限制；即使赞成票已经超过 10 票、社区已自动封禁，
// 也可以删除评论 / 删除举报单 / 撤销封禁。

import {
  auditEvent,
  canonicalUtc,
  cleanSearch,
  escapeLike,
  json,
  paged,
  parseId,
  readPaging,
} from "../admin-core.js";

const STATUSES = new Set(["", "all", "pending", "banned", "processed"]);
const ACTIONS = new Set(["approve", "delete_comment", "revoke", "delete_report"]);

const REPORT_SELECT = `
  id, comment_source, comment_id, kind, target, comment_body, comment_author,
  comment_author_id, reporter_id, reporter_name, status, agree_count, disagree_count,
  created_at, resolved_at, resolved_user_id, resolved_user_name
`;

function mapReport(row) {
  return {
    id: String(row?.id ?? ""),
    comment_id: String(row?.comment_id ?? ""),
    comment_source: String(row?.comment_source ?? ""),
    kind: String(row?.kind ?? ""),
    target: String(row?.target ?? ""),
    comment_author: String(row?.comment_author ?? ""),
    comment_author_id: String(row?.comment_author_id ?? ""),
    comment_body: String(row?.comment_body ?? ""),
    reporter_id: String(row?.reporter_id ?? ""),
    reporter_name: String(row?.reporter_name ?? ""),
    status: String(row?.status ?? ""),
    agree_count: Number(row?.agree_count ?? 0),
    disagree_count: Number(row?.disagree_count ?? 0),
    created_at: String(row?.created_at ?? ""),
    resolved_at: row?.resolved_at === null || row?.resolved_at === undefined ? "" : String(row.resolved_at),
    resolved_user_id: row?.resolved_user_id === null || row?.resolved_user_id === undefined
      ? ""
      : String(row.resolved_user_id),
    resolved_user_name: String(row?.resolved_user_name ?? ""),
  };
}

async function listReports(env, payload) {
  const p = payload ?? {};
  const q = cleanSearch(p.q ?? p.search ?? p.p_search);
  const rawStatus = String(p.status ?? "all").trim().toLowerCase();
  if (!STATUSES.has(rawStatus)) return json({ error: "invalid_status" }, 400);
  const status = rawStatus === "processed" ? "banned" : rawStatus;
  const where = [];
  const binds = [];
  if (q !== "") {
    const like = `%${escapeLike(q)}%`;
    where.push(
      `(id = ? OR comment_id = ? OR comment_author LIKE ? ESCAPE '\\' OR comment_author_id = ? ` +
      `OR comment_body LIKE ? ESCAPE '\\' OR reporter_name LIKE ? ESCAPE '\\' OR reporter_id = ? ` +
      `OR resolved_user_id = ? OR resolved_user_name LIKE ? ESCAPE '\\' OR target LIKE ? ESCAPE '\\')`,
    );
    binds.push(q, q, like, q, like, like, q, q, like, like);
  }
  if (status === "pending" || status === "banned") {
    where.push("status = ?");
    binds.push(status);
  }
  const whereSql = where.length > 0 ? `WHERE ${where.join(" AND ")}` : "";
  const { limit, offset } = readPaging(p, { defaultLimit: 50, maxLimit: 200 });
  const rows = await env.DB.prepare(
    `SELECT ${REPORT_SELECT} FROM comment_reports
      ${whereSql}
      ORDER BY created_at DESC, id DESC
      LIMIT ? OFFSET ?`,
  ).bind(...binds, limit, offset).all();
  const count = await env.DB.prepare(
    `SELECT count(*) AS n FROM comment_reports ${whereSql}`,
  ).bind(...binds).first();
  return json(paged((rows.results ?? []).map(mapReport), Number(count?.n ?? 0), { limit, offset }));
}

async function reportDetail(env, payload) {
  const p = payload ?? {};
  const id = parseId(p.id ?? p.p_id ?? p.report_id);
  if (!id) return json({ error: "invalid_id" }, 400);
  const row = await env.DB.prepare(
    `SELECT ${REPORT_SELECT} FROM comment_reports WHERE id = ?`,
  ).bind(id).first();
  if (!row) return json({ error: "not_found" }, 404);
  const votes = await env.DB.prepare(
    `SELECT voter_id, voter_name, vote, created_at
       FROM comment_report_votes
      WHERE report_id = ?
      ORDER BY created_at ASC, voter_id ASC`,
  ).bind(id).all();
  return json({
    ...mapReport(row),
    votes: (votes.results ?? []).map((vote) => ({
      voter_id: String(vote.voter_id ?? ""),
      voter_name: String(vote.voter_name ?? ""),
      vote: Number(vote.vote ?? 0),
      created_at: String(vote.created_at ?? ""),
    })),
  });
}

function readReason(payload) {
  return String(payload?.reason ?? "").trim().slice(0, 200);
}

async function hideComment(env, report, now) {
  const reportId = String(report.comment_id);
  if (String(report.comment_source) === "edge") {
    await env.DB.prepare(
      "UPDATE comments SET deleted_at = ? WHERE id = ? AND deleted_at IS NULL",
    ).bind(now, reportId).run();
    return;
  }
  await env.DB.prepare(
    `INSERT INTO comment_hidden_overlay (source_system, source_id, owner_id, created_at)
     VALUES ('supabase', ?, 'admin', ?)
     ON CONFLICT(source_system, source_id) DO NOTHING`,
  ).bind(reportId, now).run();
}

async function deleteReportRows(env, reportId) {
  await env.DB.batch([
    env.DB.prepare("DELETE FROM comment_report_votes WHERE report_id = ?").bind(reportId),
    env.DB.prepare("DELETE FROM comment_reports WHERE id = ?").bind(reportId),
  ]);
}

async function applyAction(env, payload, ctx) {
  const p = payload ?? {};
  const id = parseId(p.id ?? p.p_id ?? p.report_id);
  if (!id) return json({ error: "invalid_id" }, 400);
  const action = String(p.action ?? "").trim().toLowerCase();
  if (!ACTIONS.has(action)) return json({ error: "invalid_action" }, 400);
  const report = await env.DB.prepare(
    `SELECT ${REPORT_SELECT} FROM comment_reports WHERE id = ?`,
  ).bind(id).first();
  if (!report) return json({ error: "not_found" }, 404);

  const now = canonicalUtc();
  const authorId = String(report.comment_author_id ?? "");
  const authorName = String(report.comment_author ?? "").slice(0, 64);
  const reason = readReason(p);

  if (action === "approve") {
    if (authorId.length === 0) return json({ error: "author_unavailable" }, 400);
    await env.DB.batch([
      env.DB.prepare(
        `INSERT INTO identity_ban (user_id, reason, created_at)
         VALUES (?, ?, ?)
         ON CONFLICT(user_id) DO NOTHING`,
      ).bind(
        authorId,
        reason || "管理员审核：评论违规",
        new Date().toISOString(),
      ),
      env.DB.prepare(
        `UPDATE comment_reports
            SET status = 'banned', resolved_at = ?, resolved_user_id = ?, resolved_user_name = ?
          WHERE id = ?`,
      ).bind(now, authorId, authorName, id),
    ]);
    await auditEvent(env, ctx, {
      action: "comment-report-approve",
      domain: "comments",
      targetId: id,
      reason,
      before: mapReport(report),
      after: { status: "banned", resolved_user_id: authorId },
    });
    return json({ ok: true, action, id, status: "banned", banned_user_id: authorId });
  }

  if (action === "delete_comment") {
    await hideComment(env, report, now);
    await deleteReportRows(env, id);
    await auditEvent(env, ctx, {
      action: "comment-report-delete-comment",
      domain: "comments",
      targetId: id,
      reason,
      before: mapReport(report),
      after: { comment_deleted: true, report_deleted: true },
    });
    return json({
      ok: true,
      action,
      id,
      comment_id: String(report.comment_id ?? ""),
      comment_deleted: true,
      report_deleted: true,
    });
  }

  if (action === "revoke") {
    const statements = [
      env.DB.prepare("DELETE FROM identity_ban WHERE user_id = ?").bind(authorId),
      env.DB.prepare(
        `DELETE FROM identity_ban_fingerprint
          WHERE fingerprint IN (
            SELECT fingerprint FROM identity_credential_fingerprint
             WHERE user_id = ? AND kind IN ('token', 'device_key')
          )`,
      ).bind(authorId),
      env.DB.prepare("DELETE FROM comment_report_votes WHERE report_id = ?").bind(id),
      env.DB.prepare("DELETE FROM comment_reports WHERE id = ?").bind(id),
    ];
    await env.DB.batch(statements);
    await auditEvent(env, ctx, {
      action: "comment-report-revoke",
      domain: "comments",
      targetId: id,
      reason,
      before: mapReport(report),
      after: { unbanned_user_id: authorId, report_deleted: true },
    });
    return json({ ok: true, action, id, unbanned_user_id: authorId, report_deleted: true });
  }

  // delete_report：只清掉这张举报单，保留封禁和评论现状。
  await deleteReportRows(env, id);
  await auditEvent(env, ctx, {
    action: "comment-report-delete-report",
    domain: "comments",
    targetId: id,
    reason,
    before: mapReport(report),
    after: { report_deleted: true },
  });
  return json({ ok: true, action, id, report_deleted: true });
}

export const actions = {
  "comment-reports-v2": (env, payload) => listReports(env, payload),
  "comment-report-detail": (env, payload) => reportDetail(env, payload),
  "comment-report-action": (env, payload, ctx) => applyAction(env, payload, ctx),
};
