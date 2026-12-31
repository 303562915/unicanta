import { auditEvent, canonicalUtc, cleanSearch, escapeLike, json, paged, readPaging } from "../admin-core.js";
import {
  BUG_REPORT_COLUMNS,
  BUG_REPORT_STATUSES,
  bugReportId,
  bugReportImageId,
  bugReportImages,
  bugReportPublicReply,
  bugReportRepliesFor,
} from "../bug-reports.js";
import { deleteImageBedFile } from "../recommend-icon.js";
import { notifyBugReportReply } from "../comment-email.js";

const COLUMNS = BUG_REPORT_COLUMNS + ", user_id";
const DELETED_SCOPES = new Set(["active", "deleted", "all"]);
const PERMANENT_DELETE_LEASE_MS = 2 * 60 * 1000;

function permanentDeleteInProgress(row, now = Date.now()) {
  if (!row?.permanent_deleting_at) return false;
  return row.permanent_deleting_at > canonicalUtc(now - PERMANENT_DELETE_LEASE_MS);
}

async function mapReport(env, row) {
  return {
    ...row,
    images: bugReportImages(row),
    replies: await bugReportRepliesFor(env, row.id),
  };
}

async function listReports(env, payload = {}) {
  const status = payload.status ?? "all";
  const deleted = payload.deleted ?? "active";
  if (status !== "all" && !BUG_REPORT_STATUSES.has(status)) return json({ error: "invalid_status" }, 400);
  if (!DELETED_SCOPES.has(deleted)) return json({ error: "invalid_deleted_scope" }, 400);
  const where = [];
  const binds = [];
  if (deleted === "active") {
    where.push("deleted_at IS NULL");
  } else if (deleted === "deleted") {
    where.push("deleted_at IS NOT NULL");
  }
  if (status !== "all") {
    where.push("status = ?");
    binds.push(status);
  }
  const query = cleanSearch(payload.q);
  if (query) {
    const term = "%" + escapeLike(query) + "%";
    where.push("(CAST(id AS TEXT) = ? OR user_id = ? OR title LIKE ? ESCAPE '\\' OR body LIKE ? ESCAPE '\\')");
    binds.push(query, query, term, term);
  }
  const filter = where.length ? "WHERE " + where.join(" AND ") : "";
  const paging = readPaging(payload, { maxLimit: 100 });
  const [rows, count] = await Promise.all([
    env.DB.prepare(
      "SELECT " + COLUMNS + " FROM bug_reports " + filter + " ORDER BY bug_reports.id DESC LIMIT ? OFFSET ?",
    ).bind(...binds, paging.limit, paging.offset).all(),
    env.DB.prepare("SELECT COUNT(*) AS n FROM bug_reports " + filter).bind(...binds).first(),
  ]);
  return json(paged(await Promise.all(rows.results.map((row) => mapReport(env, row))), count.n, paging));
}

function lookup(env, id) {
  return env.DB.prepare("SELECT " + COLUMNS + " FROM bug_reports WHERE id = CAST(? AS INTEGER)").bind(id).first();
}

async function reportDetail(env, payload = {}) {
  const id = bugReportId(payload.id);
  if (!id) return json({ error: "invalid_id" }, 400);
  const row = await lookup(env, id);
  return row ? json(await mapReport(env, row)) : json({ error: "not_found" }, 404);
}

async function updateStatus(env, payload = {}, ctx) {
  const id = bugReportId(payload.id);
  const { status, expected_status: expectedStatus } = payload;
  if (!id) return json({ error: "invalid_id" }, 400);
  if (!BUG_REPORT_STATUSES.has(status) || !BUG_REPORT_STATUSES.has(expectedStatus)) {
    return json({ error: "invalid_status" }, 400);
  }

  const at = canonicalUtc();
  const updated = await env.DB.prepare(
    "UPDATE bug_reports SET status = ?, updated_at = ? " +
    "WHERE id = CAST(? AS INTEGER) AND status = ? AND status <> ? AND deleted_at IS NULL " +
    "RETURNING " + COLUMNS,
  ).bind(status, at, id, expectedStatus, status).first();
  if (!updated) {
    const current = await lookup(env, id);
    if (!current) return json({ error: "not_found" }, 404);
    if (current.deleted_at) return json({ error: "report_deleted" }, 409);
    if (current.status !== status) return json({ error: "status_conflict", status: current.status }, 409);
    return json({ ok: true, item: await mapReport(env, current) });
  }

  await auditEvent(env, ctx, {
    action: "bug-report-status",
    domain: "bug-reports",
    targetId: id,
    before: { status: expectedStatus },
    after: { status },
    at,
  });
  return json({ ok: true, item: await mapReport(env, updated) });
}

async function replyToReport(env, payload = {}, ctx) {
  const id = bugReportId(payload.id);
  const body = typeof payload.body === "string" ? payload.body.trim() : "";
  if (!id) return json({ error: "invalid_id" }, 400);
  if (!body || body.length > 4000 || body.includes("\0")) return json({ error: "invalid_reply" }, 400);
  const report = await lookup(env, id);
  if (!report) return json({ error: "not_found" }, 404);
  if (report.deleted_at) return json({ error: "report_deleted" }, 409);
  const at = canonicalUtc();
  const row = await env.DB.prepare(
    `INSERT INTO bug_report_replies (report_id, author_type, author_id, author_name, body, created_at)
     VALUES (?, 'admin', ?, 'UniCanta 管理员', ?, ?)
     RETURNING id, author_type, author_name, body, created_at`,
  ).bind(id, ctx?.actor || "admin", body, at).first();
  if (!row) return json({ error: "write_failed" }, 503);
  await env.DB.prepare("UPDATE bug_reports SET updated_at = ? WHERE id = CAST(? AS INTEGER)").bind(at, id).run();
  await auditEvent(env, ctx, {
    action: "bug-report-reply",
    domain: "bug-reports",
    targetId: id,
    after: { body },
    at,
  });
  const notify = notifyBugReportReply(env, {
    userId: report.user_id,
    title: report.title,
    body,
    authorName: "UniCanta 管理员",
  }, typeof env.sendMail === "function" ? { sendMail: env.sendMail } : {});
  if (ctx && typeof ctx.waitUntil === "function") ctx.waitUntil(notify.catch(() => ({ ok: false })));
  else await notify.catch(() => ({ ok: false }));
  const latest = await lookup(env, id);
  return json({ ok: true, reply: bugReportPublicReply(row), item: await mapReport(env, latest) });
}

async function softDelete(env, payload = {}, ctx) {
  const id = bugReportId(payload.id);
  if (!id) return json({ error: "invalid_id" }, 400);
  const at = canonicalUtc();
  const updated = await env.DB.prepare(
    "UPDATE bug_reports SET deleted_at = ?, updated_at = ?, permanent_deleting_at = NULL " +
    "WHERE id = CAST(? AS INTEGER) AND deleted_at IS NULL RETURNING " + COLUMNS,
  ).bind(at, at, id).first();
  if (!updated) {
    const current = await lookup(env, id);
    if (!current) return json({ error: "not_found" }, 404);
    return json({ ok: true, item: await mapReport(env, current) });
  }

  await auditEvent(env, ctx, {
    action: "bug-report-soft-delete",
    domain: "bug-reports",
    targetId: id,
    before: { deleted: false },
    after: { deleted: true, deleted_at: at },
    at,
  });
  return json({ ok: true, item: await mapReport(env, updated) });
}

async function restore(env, payload = {}, ctx) {
  const id = bugReportId(payload.id);
  if (!id) return json({ error: "invalid_id" }, 400);
  const now = Date.now();
  const at = canonicalUtc(now);
  const leaseCutoff = canonicalUtc(now - PERMANENT_DELETE_LEASE_MS);
  const updated = await env.DB.prepare(
    "UPDATE bug_reports SET deleted_at = NULL, permanent_deleting_at = NULL, updated_at = ? " +
    "WHERE id = CAST(? AS INTEGER) AND deleted_at IS NOT NULL " +
    "AND (permanent_deleting_at IS NULL OR permanent_deleting_at <= ?) RETURNING " + COLUMNS,
  ).bind(at, id, leaseCutoff).first();
  if (!updated) {
    const current = await lookup(env, id);
    if (!current) return json({ error: "not_found" }, 404);
    if (!current.deleted_at) return json({ ok: true, item: await mapReport(env, current) });
    if (permanentDeleteInProgress(current, now)) return json({ error: "delete_in_progress" }, 409);
    return json({ ok: true, item: await mapReport(env, current) });
  }

  await auditEvent(env, ctx, {
    action: "bug-report-restore",
    domain: "bug-reports",
    targetId: id,
    before: { deleted: true },
    after: { deleted: false },
    at,
  });
  return json({ ok: true, item: await mapReport(env, updated) });
}

async function permanentDelete(env, payload = {}, ctx) {
  const id = bugReportId(payload.id);
  if (!id) return json({ error: "invalid_id" }, 400);
  const current = await lookup(env, id);
  if (!current) return json({ error: "not_found" }, 404);
  if (!current.deleted_at) return json({ error: "soft_delete_required" }, 409);

  const imageIds = bugReportImages(current).map(bugReportImageId);
  if (imageIds.some((imageId) => !imageId)) {
    return json({ error: "invalid_image" }, 409);
  }
  const now = Date.now();
  if (permanentDeleteInProgress(current, now)) return json({ error: "delete_in_progress" }, 409);
  const claimAt = canonicalUtc(now);
  const claimed = await env.DB.prepare(
    "UPDATE bug_reports SET permanent_deleting_at = ? " +
    "WHERE id = CAST(? AS INTEGER) AND deleted_at = ? AND permanent_deleting_at IS ? " +
    "RETURNING " + COLUMNS,
  ).bind(claimAt, id, current.deleted_at, current.permanent_deleting_at).first();
  if (!claimed) {
    const latest = await lookup(env, id);
    if (!latest) return json({ ok: true, deleted: true });
    if (!latest.deleted_at) return json({ error: "soft_delete_required" }, 409);
    if (permanentDeleteInProgress(latest, now)) return json({ error: "delete_in_progress" }, 409);
    return json({ error: "delete_conflict" }, 409);
  }

  const fetchImpl = typeof env.IMAGE_BED_FETCH === "function" ? env.IMAGE_BED_FETCH : globalThis.fetch;
  const deletedImages = await Promise.all(
    imageIds.map((imageId) => deleteImageBedFile(imageId, { fetchImpl })),
  );
  if (deletedImages.some((deleted) => !deleted)) {
    await env.DB.prepare(
      "UPDATE bug_reports SET permanent_deleting_at = NULL " +
      "WHERE id = CAST(? AS INTEGER) AND deleted_at = ? AND permanent_deleting_at = ?",
    ).bind(id, claimed.deleted_at, claimAt).run();
    const at = canonicalUtc();
    await auditEvent(env, ctx, {
      action: "bug-report-permanent-delete",
      domain: "bug-reports",
      targetId: id,
      reason: "image_delete_failed",
      result: "failed",
      before: { deleted_at: current.deleted_at, images: imageIds.length },
      at,
    });
    return json({ error: "image_delete_failed" }, 502);
  }

  const at = canonicalUtc();
  const result = await env.DB.prepare(
    "DELETE FROM bug_reports WHERE id = CAST(? AS INTEGER) AND deleted_at = ? AND permanent_deleting_at = ?",
  ).bind(id, claimed.deleted_at, claimAt).run();
  if (Number(result?.meta?.changes ?? 0) !== 1) {
    const latest = await lookup(env, id);
    if (!latest) return json({ ok: true, deleted: true });
    await auditEvent(env, ctx, {
      action: "bug-report-permanent-delete",
      domain: "bug-reports",
      targetId: id,
      reason: "delete_conflict",
      result: "failed",
      before: { deleted_at: current.deleted_at },
      at,
    });
    return json({ error: "delete_conflict" }, 409);
  }

  await env.DB.prepare(
    "DELETE FROM bug_report_replies WHERE report_id = CAST(? AS INTEGER)",
  ).bind(id).run();
  await auditEvent(env, ctx, {
    action: "bug-report-permanent-delete",
    domain: "bug-reports",
    targetId: id,
    before: { deleted_at: current.deleted_at, images: imageIds.length },
    after: { deleted: true },
    at,
  });
  return json({ ok: true, deleted: true });
}

export const actions = {
  "bug-reports-list": listReports,
  "bug-report-detail": reportDetail,
  "bug-report-status": updateStatus,
  "bug-report-reply": replyToReport,
  "bug-report-soft-delete": softDelete,
  "bug-report-restore": restore,
  "bug-report-permanent-delete": permanentDelete,
};
