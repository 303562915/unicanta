import { auditEvent, canonicalUtc, cleanSearch, escapeLike, json, paged, readPaging } from "../admin-core.js";
import { BUG_REPORT_COLUMNS, BUG_REPORT_STATUSES, bugReportId, bugReportImages } from "../bug-reports.js";

const COLUMNS = BUG_REPORT_COLUMNS + ", user_id";

function mapReport(row) {
  return { ...row, images: bugReportImages(row) };
}

async function listReports(env, payload = {}) {
  const status = payload.status ?? "all";
  if (status !== "all" && !BUG_REPORT_STATUSES.has(status)) return json({ error: "invalid_status" }, 400);
  const where = [];
  const binds = [];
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
  return json(paged(rows.results.map(mapReport), count.n, paging));
}

function lookup(env, id) {
  return env.DB.prepare("SELECT " + COLUMNS + " FROM bug_reports WHERE id = CAST(? AS INTEGER)").bind(id).first();
}

async function reportDetail(env, payload = {}) {
  const id = bugReportId(payload.id);
  if (!id) return json({ error: "invalid_id" }, 400);
  const row = await lookup(env, id);
  return row ? json(mapReport(row)) : json({ error: "not_found" }, 404);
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
    "UPDATE bug_reports SET status = ?, updated_at = ? WHERE id = CAST(? AS INTEGER) AND status = ? AND status <> ? " +
    "RETURNING " + COLUMNS,
  ).bind(status, at, id, expectedStatus, status).first();
  if (!updated) {
    const current = await lookup(env, id);
    if (!current) return json({ error: "not_found" }, 404);
    if (current.status !== status) return json({ error: "status_conflict", status: current.status }, 409);
    return json({ ok: true, item: mapReport(current) });
  }

  await auditEvent(env, ctx, {
    action: "bug-report-status",
    domain: "bug-reports",
    targetId: id,
    before: { status: expectedStatus },
    after: { status },
    at,
  });
  return json({ ok: true, item: mapReport(updated) });
}

export const actions = {
  "bug-reports-list": listReports,
  "bug-report-detail": reportDetail,
  "bug-report-status": updateStatus,
};
