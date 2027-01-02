import { auditEvent, canonicalUtc, cleanSearch, escapeLike, json, paged, readPaging, requireRole } from "../admin-core.js";

const STATUS = new Set(["pending", "approved", "rejected", "all"]);
const LEVEL_TITLE = { 1: "promotion_ambassador_l1", 2: "promotion_ambassador_l2", 3: "promotion_ambassador_l3" };

function claimId(value) {
  if (typeof value !== "number" && (typeof value !== "string" || !/^[1-9][0-9]*$/.test(value))) return null;
  const id = Number(value);
  return Number.isSafeInteger(id) && id > 0 ? id : null;
}

async function list(env, payload, ctx) {
  const denied = requireRole(ctx, ["sponsor"]);
  if (denied) return denied;
  const requestedId = payload.id === undefined ? null : claimId(payload.id);
  if (payload.id !== undefined && requestedId === null) return json({ error: "invalid_id" }, 400);
  const paging = readPaging(payload);
  const status = String(payload.status ?? "pending").toLowerCase();
  if (!STATUS.has(status)) return json({ error: "invalid_status" }, 400);
  const q = cleanSearch(payload.q);
  const where = [];
  const binds = [];
  if (requestedId !== null) { where.push("c.id = ?"); binds.push(requestedId); }
  if (status !== "all" && requestedId === null) { where.push("c.status = ?"); binds.push(status); }
  if (q && requestedId === null) {
    const like = `%${escapeLike(q)}%`;
    where.push("(c.owner = ? OR i.display_name LIKE ? ESCAPE '\\' OR c.post_url LIKE ? ESCAPE '\\')");
    binds.push(q, like, like);
  }
  const clause = where.length ? `WHERE ${where.join(" AND ")}` : "";
  try {
    const total = await env.DB.prepare(
      `SELECT count(*) AS n FROM promotion_ambassador_claims c LEFT JOIN identity_principal i ON i.user_id = c.owner ${clause}`,
    ).bind(...binds).first();
    const rows = await env.DB.prepare(
      `SELECT c.id, c.owner, coalesce(i.display_name, '') AS name, c.platform, c.post_url, c.evidence_url,
              c.views, c.favorites, c.likes, c.note, c.status, c.requested_level,
              c.reviewed_level, c.review_note, c.created_at, c.reviewed_at, c.reviewer
         FROM promotion_ambassador_claims c LEFT JOIN identity_principal i ON i.user_id = c.owner
         ${clause} ORDER BY CASE c.status WHEN 'pending' THEN 0 ELSE 1 END, c.created_at DESC, c.id DESC LIMIT ? OFFSET ?`,
    ).bind(...binds, paging.limit, paging.offset).all();
    const items = (rows.results ?? []).map((row) => ({ ...row, id: String(row.id), owner: String(row.owner) }));
    if (requestedId !== null) return items.length ? json(items[0]) : json({ error: "not_found" }, 404);
    return json(paged(items, Number(total?.n ?? 0), paging));
  } catch { return json({ error: "data_unavailable", available: false }, 503); }
}

async function review(env, payload, ctx) {
  const denied = requireRole(ctx, ["sponsor"]);
  if (denied) return denied;
  const id = claimId(payload.id);
  if (id === null) return json({ error: "invalid_id" }, 400);
  const action = String(payload.action ?? "").trim().toLowerCase();
  if (!["approve", "reject"].includes(action)) return json({ error: "invalid_action" }, 400);
  if (payload.note !== undefined && typeof payload.note !== "string") return json({ error: "invalid_note" }, 400);
  const note = (payload.note ?? "").trim();
  if (note.length > 500 || (action === "reject" && !note)) return json({ error: "invalid_note" }, 400);
  try {
    const row = await env.DB.prepare("SELECT id, owner, status, requested_level, reviewed_level FROM promotion_ambassador_claims WHERE id = ?").bind(id).first();
    if (!row) return json({ error: "not_found" }, 404);
    if (row.status !== "pending") return json({ error: "already_reviewed", status: row.status }, 409);
    let level = null;
    if (action === "approve") {
      level = payload.level === undefined ? Number(row.requested_level) : payload.level;
      if (!Number.isInteger(level) || level < 1 || level > Number(row.requested_level)) return json({ error: "invalid_level" }, 400);
    }
    const now = canonicalUtc();
    const title = level === null ? "" : LEVEL_TITLE[level];
    const actor = String(ctx?.actor ?? "admin").slice(0, 80);
    const statements = [env.DB.prepare(
      `UPDATE promotion_ambassador_claims SET status = ?, reviewed_level = ?, review_note = ?, reviewed_at = ?, reviewer = ?
        WHERE id = ? AND status = 'pending'`,
    ).bind(action === "approve" ? "approved" : "rejected", level, note, now, actor, id)];
    // D1 executes a batch sequentially in one transaction. Only the request whose
    // conditional UPDATE changed the pending row may grant or refresh its title.
    if (title) statements.push(env.DB.prepare(
      `INSERT INTO title_grant (owner, title, granted_at, expires_at)
       SELECT ?, ?, ?, NULL
        WHERE changes() = 1 AND EXISTS (
          SELECT 1 FROM promotion_ambassador_claims
           WHERE id = ? AND status = 'approved' AND reviewed_level = ? AND reviewed_at = ? AND reviewer = ?
        )
       ON CONFLICT(owner, title) DO UPDATE SET granted_at = excluded.granted_at, expires_at = NULL`,
    ).bind(String(row.owner), title, now, id, level, now, actor));
    const results = await env.DB.batch(statements);
    if (Number(results?.[0]?.meta?.changes ?? 0) !== 1 || (title && Number(results?.[1]?.meta?.changes ?? 0) !== 1)) return json({ error: "conflict" }, 409);
    await auditEvent(env, ctx, {
      action: `promotion-ambassador-${action}`, domain: "promotion-ambassadors", targetId: String(id),
      detail: note, before: { status: row.status, level: row.reviewed_level ?? null },
      after: { status: action === "approve" ? "approved" : "rejected", level, title },
    });
    return json({ ok: true, id: String(id), status: action === "approve" ? "approved" : "rejected", level, title, reviewed_at: now });
  } catch { return json({ error: "data_unavailable", available: false }, 503); }
}

export const actions = {
  "promotion-ambassador-claims": list,
  "promotion-ambassador-review": review,
};
