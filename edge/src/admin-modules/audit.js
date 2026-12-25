import {
  canonicalUtc,
  cleanSearch,
  escapeLike,
  json,
  paged,
  parseId,
  readPaging,
} from "../admin-core.js";

function readText(payload, key, maxLength, { trim = true } = {}) {
  const value = payload?.[key];
  if (value === undefined || value === null || value === "") return "";
  if (typeof value !== "string") return null;
  const text = trim ? value.trim() : value;
  return text.length <= maxLength ? text : null;
}

function parseDateBound(value, end = false) {
  if (value === undefined || value === null || value === "") return { value: "", operator: "" };
  if (typeof value !== "string" || value.length > 50) return null;
  const dateOnly = /^\d{4}-\d{2}-\d{2}$/.test(value);
  const isoDateTime = /^\d{4}-\d{2}-\d{2}T\d{2}:\d{2}(?::\d{2}(?:\.\d{1,9})?)?(?:Z|[+-]\d{2}:\d{2})$/i.test(value);
  if (!dateOnly && !isoDateTime) return null;
  const milliseconds = Date.parse(dateOnly && end ? `${value}T23:59:59.999Z` : value);
  if (!Number.isFinite(milliseconds)) return null;
  return { value: canonicalUtc(milliseconds), operator: end ? "<=" : ">=" };
}

const AUDIT_ROWS_SQL = `
  SELECT id, action, domain, target_id, actor, role, result, reason, before_json, after_json, created_at,
         0 AS legacy, id AS legacy_id
    FROM admin_audit_events
  UNION ALL
  SELECT 'log-' || l.id AS id, l.action, l.domain, l.target_id, '' AS actor, '' AS role,
         'ok' AS result, l.detail AS reason, '' AS before_json, '' AS after_json, l.created_at,
         1 AS legacy, l.id AS legacy_id
    FROM admin_audit_log l
   WHERE NOT EXISTS (
     SELECT 1 FROM admin_audit_events e
      WHERE e.action = l.action AND e.domain = l.domain AND e.target_id = l.target_id
        AND e.created_at = l.created_at
   )
`;

function safeAuditJson(value) {
  const raw = String(value ?? "");
  if (!raw) return "";
  try {
    return JSON.parse(raw);
  } catch {
    return raw.slice(0, 2000);
  }
}

async function allRows(statement) {
  const result = await statement.all();
  return Array.isArray(result) ? result : (result?.results ?? []);
}

export const actions = {
  "audit-log": async (env, payload = {}) => {
    const q = cleanSearch(payload.q);
    const domain = readText(payload, "domain", 40);
    const action = readText(payload, "action", 60);
    const actor = readText(payload, "actor", 80);
    const targetId = readText(payload, "target_id", 120);
    const result = readText(payload, "result", 10);
    if ([domain, action, actor, targetId, result].includes(null)) return json({ error: "invalid_filter" }, 400);
    if (result && !["ok", "failed", "partial"].includes(result)) return json({ error: "invalid_result" }, 400);

    const from = parseDateBound(payload.from, false);
    const to = parseDateBound(payload.to, true);
    if (!from || !to) return json({ error: "invalid_date" }, 400);
    if (from.value && to.value && from.value > to.value) return json({ error: "invalid_date_range" }, 400);

    const paging = readPaging(payload);
    const where = [];
    const params = [];
    if (q) {
      const pattern = `%${escapeLike(q)}%`;
      where.push("(action LIKE ? ESCAPE '\\' OR domain LIKE ? ESCAPE '\\' OR target_id LIKE ? ESCAPE '\\' OR actor LIKE ? ESCAPE '\\' OR reason LIKE ? ESCAPE '\\')");
      params.push(pattern, pattern, pattern, pattern, pattern);
    }
    for (const [column, value] of [["domain", domain], ["action", action], ["actor", actor], ["target_id", targetId], ["result", result]]) {
      if (value) {
        where.push(`${column} = ?`);
        params.push(value);
      }
    }
    if (from.value) {
      where.push(`created_at ${from.operator} ?`);
      params.push(from.value);
    }
    if (to.value) {
      where.push(`created_at ${to.operator} ?`);
      params.push(to.value);
    }
    const clause = where.length ? `WHERE ${where.join(" AND ")}` : "";
    try {
      const totalRow = await env.DB.prepare(`WITH audit_rows AS (${AUDIT_ROWS_SQL}) SELECT count(*) AS total FROM audit_rows ${clause}`)
        .bind(...params).first();
      const items = await allRows(env.DB.prepare(
        `WITH audit_rows AS (${AUDIT_ROWS_SQL})
         SELECT id, action, domain, target_id, actor, role, result, reason, created_at
           FROM audit_rows ${clause}
          ORDER BY created_at DESC, legacy ASC, legacy_id DESC, id DESC
          LIMIT ? OFFSET ?`,
      ).bind(...params, paging.limit, paging.offset));
      return json(paged(items, totalRow?.total ?? 0, paging));
    } catch {
      return json({ error: "audit_unavailable" }, 503);
    }
  },

  "audit-detail": async (env, payload = {}) => {
    const rawId = payload.id;
    const legacy = typeof rawId === "string" && rawId.startsWith("log-");
    const id = parseId(legacy ? rawId.slice(4) : rawId);
    if (!id) return json({ error: "invalid_id" }, 400);
    try {
      const row = legacy
        ? await env.DB.prepare(
          "SELECT 'log-' || id AS id, action, domain, target_id, '' AS actor, '' AS role, 'ok' AS result, detail AS reason, '' AS before_json, '' AS after_json, created_at FROM admin_audit_log WHERE id = ?",
        ).bind(id).first()
        : await env.DB.prepare(
          "SELECT id, action, domain, target_id, actor, role, result, reason, before_json, after_json, created_at FROM admin_audit_events WHERE id = ?",
        ).bind(id).first();
      if (!row) return json({ error: "not_found" }, 404);
      return json({
        ...row,
        actor: row.actor ?? "",
        role: row.role ?? "",
        result: row.result || "ok",
        before_json: safeAuditJson(row.before_json),
        after_json: safeAuditJson(row.after_json),
      });
    } catch {
      return json({ error: "audit_unavailable" }, 503);
    }
  },

  "audit-stats": async (env, payload = {}) => {
    const from = parseDateBound(payload.from, false);
    const to = parseDateBound(payload.to, true);
    if (!from || !to) return json({ error: "invalid_date" }, 400);
    if (from.value && to.value && from.value > to.value) return json({ error: "invalid_date_range" }, 400);
    const conditions = [];
    const params = [];
    if (from.value) {
      conditions.push(`created_at ${from.operator} ?`);
      params.push(from.value);
    }
    if (to.value) {
      conditions.push(`created_at ${to.operator} ?`);
      params.push(to.value);
    }
    const clause = conditions.length ? `WHERE ${conditions.join(" AND ")}` : "";
    try {
      const rows = await allRows(env.DB.prepare(
        `WITH audit_rows AS (${AUDIT_ROWS_SQL})
         SELECT 'domain' AS dimension, domain AS name, count(*) AS count FROM audit_rows ${clause} GROUP BY domain
         UNION ALL
         SELECT 'result' AS dimension, result AS name, count(*) AS count FROM audit_rows ${clause} GROUP BY result
         UNION ALL
         SELECT 'action' AS dimension, action AS name, count(*) AS count FROM audit_rows ${clause} GROUP BY action`,
      ).bind(...params, ...params, ...params));
      const byDomain = [];
      const byResult = [];
      const byAction = [];
      let total = 0;
      for (const row of rows) {
        const item = { key: String(row.name ?? ""), count: Number(row.count ?? 0) };
        if (row.dimension === "domain") {
          byDomain.push(item);
          total += item.count;
        } else if (row.dimension === "result") byResult.push(item);
        else if (row.dimension === "action") byAction.push(item);
      }
      byDomain.sort((a, b) => b.count - a.count || a.key.localeCompare(b.key));
      byResult.sort((a, b) => b.count - a.count || a.key.localeCompare(b.key));
      byAction.sort((a, b) => b.count - a.count || a.key.localeCompare(b.key));
      return json({ total, by_domain: byDomain, by_result: byResult, by_action: byAction.slice(0, 20) });
    } catch {
      return json({ error: "audit_unavailable" }, 503);
    }
  },

  "admin-me": async (_env, _payload, ctx = {}) => json({
    role: ctx.role ?? "readonly",
    actor: ctx.actor ?? "",
    hash_short: String(ctx.tokenHash ?? "").slice(0, 8),
  }),
};
