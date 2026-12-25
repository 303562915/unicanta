import {
  auditEvent,
  canonicalUtc,
  cleanSearch,
  escapeLike,
  json,
  paged,
  parseId,
  readPaging,
  requireRole,
} from "../admin-core.js";

const DOMAIN_CONFIG = {
  update: {
    table: "update_reports", time: "received_at", version: "canta_version", model: "model",
    system: ["platform", "brand", "rom", "rom_version", "sdk"],
    code: "code", stage: "stage", outcome: "outcome",
    q: ["code", "reason", "detail", "canta_version", "channel", "model", "rom"],
    summary: ["code", "reason"],
    detail: ["platform", "stage", "outcome", "channel", "version", "code", "reason", "progress", "bytes", "elapsed_ms", "brand", "rom", "rom_version", "sdk", "model", "codename"],
    long: ["detail"],
  },
  crash: {
    table: "crash_reports", time: "received_at", version: "canta_version", model: "model",
    system: ["platform", "os", "brand", "rom", "rom_version", "sdk"],
    code: "signature", stage: null, outcome: null,
    q: ["signature", "stack", "os", "version", "model", "rom"],
    summary: ["signature"],
    detail: ["platform", "canta_version", "os", "crashed_at", "signature", "brand", "rom", "rom_version", "sdk", "model", "codename"],
    long: ["stack"],
  },
  tweak: {
    table: "tweak_reports", time: "received_at", version: "canta_version", model: "model",
    system: ["platform", "brand", "rom", "rom_version", "sdk"],
    code: "code", stage: "stage", outcome: "outcome",
    q: ["tweak", "code", "level", "config_path", "diagnostics", "output", "model", "rom"],
    summary: ["tweak", "code", "level"],
    detail: ["platform", "tweak", "stage", "outcome", "code", "level", "config_path", "entries", "installed", "canta_version", "brand", "rom", "rom_version", "sdk", "model", "codename"],
    long: ["diagnostics", "output"],
  },
  operation: {
    table: "operation_failures", time: "received_at", version: "canta_version", model: "model",
    system: ["platform", "brand", "rom", "rom_version", "sdk"],
    code: "status", stage: "kind", outcome: null,
    q: ["pkg", "kind", "privilege", "status", "message", "reason", "advice", "app_version", "model", "rom"],
    summary: ["kind", "pkg", "status", "reason"],
    detail: ["platform", "privilege", "kind", "pkg", "status", "message", "reason", "advice", "system_app", "batch_index", "batch_size", "android_user", "app_version", "canta_version", "brand", "rom", "rom_version", "sdk", "model", "codename"],
    long: [],
  },
  telemetry: {
    table: "telemetry_events", time: "received_at", version: null, model: null,
    system: ["platform", "brand", "rom", "rom_version", "sdk"],
    code: null, stage: null, outcome: null,
    q: ["pkg", "kind", "cohort_week", "batch_bucket", "rom"],
    summary: ["kind", "pkg", "cohort_week"],
    detail: ["platform", "pkg", "kind", "cohort_week", "batch_bucket", "brand", "rom", "rom_version", "sdk"],
    long: [],
  },
};
const STATUSES = new Set(["open", "processing", "resolved", "ignored", "all"]);
const DOMAINS = Object.keys(DOMAIN_CONFIG);

function rowsOf(result) { return Array.isArray(result?.results) ? result.results : []; }
async function all(db, sql, values = []) { return rowsOf(await db.prepare(sql).bind(...values).all()); }
async function first(db, sql, values = []) { return db.prepare(sql).bind(...values).first(); }
async function run(db, sql, values = []) { return db.prepare(sql).bind(...values).run(); }
function changes(result) { return Number(result?.meta?.changes ?? result?.changes ?? 0); }
function error(message, status = 400) { return json({ error: message }, status); }
function requiredRole(ctx) { return requireRole(ctx, ["system"]); }

function dateFilter(raw, op) {
  if (raw === undefined || raw === null || raw === "") return { value: null };
  const text = String(raw).trim();
  if (/^\d{4}-\d{2}-\d{2}$/.test(text)) {
    const ms = Date.parse(`${text}T00:00:00Z`);
    if (!Number.isFinite(ms) || new Date(ms).toISOString().slice(0, 10) !== text) return { invalid: true };
    return { value: canonicalUtc(ms + (op === "<=" ? 86399999 : 0)), op };
  }
  const ms = Date.parse(text);
  if (!Number.isFinite(ms)) return { invalid: true };
  return { value: canonicalUtc(ms), op };
}

function addFilters(config, payload, clauses, values, { includeStatus = true } = {}) {
  const from = dateFilter(payload.from, ">=");
  const to = dateFilter(payload.to, "<=");
  if (from.invalid || to.invalid) return "invalid_date";
  for (const filter of [from, to]) {
    if (filter.value) { clauses.push(`r.${config.time} ${filter.op} ?`); values.push(filter.value); }
  }
  const q = cleanSearch(payload.q);
  if (q) {
    const pattern = `%${escapeLike(q)}%`;
    const cols = config.q.map((column) => column === "version" ? config.version : column).filter(Boolean);
    clauses.push(`(${cols.map((column) => `CAST(r.${column} AS TEXT) LIKE ? ESCAPE '\\'`).join(" OR ")})`);
    values.push(...cols.map(() => pattern));
  }
  for (const [key, column] of [["canta_version", config.version], ["model", config.model], ["stage", config.stage], ["outcome", config.outcome], ["code", config.code]]) {
    if (payload[key] === undefined || payload[key] === "" || !column) continue;
    const value = cleanSearch(payload[key], key === "canta_version" ? 40 : 120);
    if (!value) return `invalid_${key}`;
    clauses.push(`CAST(r.${column} AS TEXT) = ?`); values.push(value);
  }
  if (includeStatus) {
    const status = payload.status === undefined ? "all" : String(payload.status);
    if (!STATUSES.has(status)) return "invalid_status";
    if (status !== "all") { clauses.push("coalesce(n.status, 'open') = ?"); values.push(status); }
  }
  return null;
}

function limitedText(value, max = 200) {
  const text = String(value ?? "");
  return text.length > max ? `${text.slice(0, max)}…` : text;
}

async function topGroups(db, config, column, from, to, limit) {
  if (!column) return [];
  const clauses = [];
  const values = [];
  if (from) { clauses.push(`${config.time} >= ?`); values.push(from); }
  if (to) { clauses.push(`${config.time} <= ?`); values.push(to); }
  const where = clauses.length ? `WHERE ${clauses.join(" AND ")}` : "";
  return await all(db, `SELECT CAST(${column} AS TEXT) AS value, count(*) AS total FROM ${config.table}
    ${where} GROUP BY ${column} ORDER BY total DESC, value LIMIT ?`, [...values, limit]);
}

async function tableAvailable(db, table) {
  return await first(db, "SELECT 1 AS yes FROM sqlite_master WHERE type = 'table' AND name = ?", [table]);
}

export const actions = {
  "diagnostics-list": async (env, payload = {}) => {
    const domain = String(payload.domain ?? "");
    const config = DOMAIN_CONFIG[domain];
    if (!config) return error("invalid_domain");
    try {
      const page = readPaging(payload);
      const clauses = [];
      const values = [];
      const invalid = addFilters(config, payload, clauses, values);
      if (invalid) return error(invalid);
      const where = clauses.length ? `WHERE ${clauses.join(" AND ")}` : "";
      const systemExpr = config.system.map((column) => `coalesce(CAST(r.${column} AS TEXT), '')`).join(" || ' · ' || ");
      const versionExpr = config.version ? `coalesce(CAST(r.${config.version} AS TEXT), '')` : "''";
      const modelExpr = config.model ? `coalesce(CAST(r.${config.model} AS TEXT), '')` : "''";
      const summaryExpr = config.summary.map((column) => `coalesce(CAST(r.${column} AS TEXT), '')`).join(" || ' · ' || ");
      const fromSql = `FROM ${config.table} r LEFT JOIN admin_diagnostic_notes n ON n.domain = ? AND n.target_id = CAST(r.id AS TEXT) ${where}`;
      const queryValues = [domain, ...values];
      const selectSql = `SELECT r.id, r.${config.time} AS received_at, ${versionExpr} AS canta_version,
        ${modelExpr} AS model, ${systemExpr} AS system_summary, ${summaryExpr} AS error_summary,
        coalesce(n.status, 'open') AS status, coalesce(n.note, '') AS note ${fromSql}
        ORDER BY r.${config.time} DESC, r.id DESC`;
      const [rawItems, count] = await Promise.all([
        all(env.DB, `${selectSql} LIMIT ? OFFSET ?`, [...queryValues, page.limit, page.offset]),
        first(env.DB, `SELECT count(*) AS total ${fromSql}`, queryValues),
      ]);
      const items = rawItems.map((row) => ({ id: row.id, domain, received_at: row.received_at,
        canta_version: limitedText(row.canta_version, 80), model: limitedText(row.model, 120),
        system_summary: limitedText(row.system_summary, 200), error_summary: limitedText(row.error_summary, 200),
        status: row.status, note: limitedText(row.note, 1000) }));
      return json(paged(items, count?.total ?? 0, page));
    } catch { return error("query_failed", 500); }
  },

  "diagnostics-detail": async (env, payload = {}) => {
    const domain = String(payload.domain ?? "");
    const config = DOMAIN_CONFIG[domain];
    const id = parseId(payload.id);
    if (!config || !id) return error("invalid_input");
    try {
      const columns = ["id", config.time, ...config.detail];
      for (const key of config.long) columns.push(key);
      const unique = [...new Set(columns)];
      const row = await first(env.DB, `SELECT ${unique.join(", ")} FROM ${config.table} WHERE id = ?`, [id]);
      if (!row) return error("not_found", 404);
      const note = await first(env.DB, "SELECT status, note FROM admin_diagnostic_notes WHERE domain = ? AND target_id = ?", [domain, id]);
      const report = {};
      for (const key of unique) {
        if (config.long.includes(key)) {
          const raw = String(row[key] ?? "");
          const truncated = raw.length > 2000;
          report[key] = { text: truncated ? `${raw.slice(0, 1000)}\n…[truncated]…\n${raw.slice(-1000)}` : raw, truncated };
        } else {
          report[key] = typeof row[key] === "string" ? limitedText(row[key], 2000) : row[key];
        }
      }
      return json({ item: { ...report, domain, status: note?.status ?? "open", note: limitedText(note?.note ?? "", 1000) } });
    } catch { return error("query_failed", 500); }
  },

  "diagnostics-summary": async (env, payload = {}) => {
    const requested = payload.domain === undefined || payload.domain === "" ? DOMAINS : [String(payload.domain)];
    if (requested.some((domain) => !DOMAIN_CONFIG[domain])) return error("invalid_domain");
    const fromParam = dateFilter(payload.from, ">=");
    const toParam = dateFilter(payload.to, "<=");
    if (fromParam.invalid || toParam.invalid) return error("invalid_date");
    const from = fromParam.value;
    const to = toParam.value;
    try {
      const domains = {};
      for (const domain of requested) {
        const config = DOMAIN_CONFIG[domain];
        try {
          if (!await tableAvailable(env.DB, config.table)) { domains[domain] = { available: false }; continue; }
          const dateClauses = [];
          const dateValues = [];
          if (from) { dateClauses.push(`${config.time} >= ?`); dateValues.push(from); }
          if (to) { dateClauses.push(`${config.time} <= ?`); dateValues.push(to); }
          const where = dateClauses.length ? `WHERE ${dateClauses.join(" AND ")}` : "";
          const totalRow = await first(env.DB, `SELECT count(*) AS total FROM ${config.table} ${where}`, dateValues);
          const groups = {};
          const mapping = { outcome: config.outcome, error_code: config.code, stage: config.stage,
            canta_version: config.version, model: config.model };
          for (const [key, column] of Object.entries(mapping)) {
            groups[key] = column ? await topGroups(env.DB, config, column, from, to,
              key === "canta_version" || key === "model" ? 10 : 20) : [];
          }
          domains[domain] = { available: true, total: Number(totalRow?.total ?? 0), ...groups };
        } catch {
          domains[domain] = { available: false };
        }
      }
      return json({ generated_at: canonicalUtc(), range: { from, to }, domains });
    } catch { return error("query_failed", 500); }
  },

  "diagnostics-note-save": async (env, payload = {}, ctx = {}) => {
    const denied = requiredRole(ctx); if (denied) return denied;
    const domain = String(payload.domain ?? "");
    const config = DOMAIN_CONFIG[domain];
    const id = parseId(payload.id);
    const status = String(payload.status ?? "");
    const note = typeof payload.note === "string" ? payload.note.trim() : "";
    if (!config || !id || !["open", "processing", "resolved", "ignored"].includes(status) || note.length > 1000) return error("invalid_input");
    try {
      const target = await first(env.DB, `SELECT id FROM ${config.table} WHERE id = ?`, [id]);
      if (!target) return error("not_found", 404);
      const before = await first(env.DB, "SELECT status, note FROM admin_diagnostic_notes WHERE domain = ? AND target_id = ?", [domain, id]);
      const after = { status, note };
      const result = await run(env.DB, `INSERT INTO admin_diagnostic_notes (domain, target_id, status, note, updated_at)
        SELECT ?, CAST(r.id AS TEXT), ?, ?, ? FROM ${config.table} r WHERE r.id = ?
        ON CONFLICT(domain, target_id) DO UPDATE SET status = excluded.status,
        note = excluded.note, updated_at = excluded.updated_at`, [domain, status, note, canonicalUtc(), id]);
      if (changes(result) !== 1) return error("conflict", 409);
      await auditEvent(env, ctx, { action: "diagnostics-note-save", domain: "diagnostics", targetId: `${domain}:${id}`,
        before: before ?? { status: "open", note: "" }, after, reason: "diagnostic note/status updated" });
      return json({ ok: true });
    } catch { return error("write_failed", 500); }
  },
};
