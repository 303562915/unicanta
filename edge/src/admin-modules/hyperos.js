import {
  auditEvent,
  canonicalUtc,
  cleanSearch,
  escapeLike,
  json,
  paged,
  parseHidden,
  parseId,
  readPaging,
  requireRole,
  safeJsonParse,
} from "../admin-core.js";

function rowsOf(result) { return Array.isArray(result?.results) ? result.results : []; }
async function all(db, sql, values = []) { return rowsOf(await db.prepare(sql).bind(...values).all()); }
async function first(db, sql, values = []) { return db.prepare(sql).bind(...values).first(); }
async function run(db, sql, values = []) { return db.prepare(sql).bind(...values).run(); }
function changes(result) { return Number(result?.meta?.changes ?? result?.changes ?? 0); }
function error(message, status = 400) { return json({ error: message }, status); }
function requiredRole(ctx) { return requireRole(ctx, ["content"]); }

function likeClause(columns, raw, clauses, values) {
  const q = cleanSearch(raw);
  if (!q) return;
  const pattern = `%${escapeLike(q)}%`;
  clauses.push(`(${columns.map((column) => `${column} LIKE ? ESCAPE '\\'`).join(" OR ")})`);
  values.push(...columns.map(() => pattern));
}

async function pageQuery(db, selectSql, countSql, values, page) {
  const [items, count] = await Promise.all([
    all(db, `${selectSql} LIMIT ? OFFSET ?`, [...values, page.limit, page.offset]),
    first(db, countSql, values),
  ]);
  return json(paged(items, count?.total ?? 0, page));
}

function dateParam(value, endOfDay = false) {
  if (value === undefined || value === null || value === "") return { value: null };
  const text = String(value).trim();
  if (/^\d{4}-\d{2}-\d{2}$/.test(text)) {
    const ms = Date.parse(`${text}T00:00:00Z`);
    if (!Number.isFinite(ms) || new Date(ms).toISOString().slice(0, 10) !== text) return { invalid: true };
    return { value: canonicalUtc(ms + (endOfDay ? 86399999 : 0)) };
  }
  const ms = Date.parse(text);
  return Number.isFinite(ms) ? { value: canonicalUtc(ms) } : { invalid: true };
}

function emailMask(raw) {
  const email = String(raw ?? "").trim();
  const at = email.lastIndexOf("@");
  if (at <= 0 || at === email.length - 1) return "***";
  const local = email.slice(0, at);
  return `${local.slice(0, 1)}***@${email.slice(at + 1)}`;
}

function codenameList(value) {
  const parsed = safeJsonParse(value, []);
  if (!Array.isArray(parsed)) return [];
  return parsed.filter((item) => typeof item === "string").slice(0, 200);
}

export const actions = {
  "hyperos-metadata": async (env) => {
    try {
      const [rows, releases, devices] = await Promise.all([
        all(env.DB, "SELECT source, loaded_at, release_count, device_count, last_error FROM hyperos_catalog_metadata ORDER BY source"),
        first(env.DB, "SELECT count(*) AS total FROM hyperos_releases"),
        first(env.DB, "SELECT count(*) AS total FROM hyperos_devices"),
      ]);
      return json({ rows, counts: { releases: Number(releases?.total ?? 0), devices: Number(devices?.total ?? 0) } });
    } catch { return error("query_failed", 500); }
  },

  "hyperos-releases": async (env, payload = {}) => {
    try {
      const page = readPaging(payload);
      const clauses = [];
      const values = [];
      likeClause(["r.title", "r.update_version", "r.id"], payload.q, clauses, values);
      for (const key of ["release_type", "region"]) {
        if (payload[key] !== undefined && payload[key] !== "") {
          const value = cleanSearch(payload[key], 40);
          if (!value) return error(`invalid_${key}`);
          clauses.push(`r.${key} = ?`); values.push(value);
        }
      }
      if (payload.codename !== undefined && payload.codename !== "") {
        const codename = cleanSearch(payload.codename, 80);
        if (!codename) return error("invalid_codename");
        clauses.push("EXISTS (SELECT 1 FROM hyperos_release_devices rd WHERE rd.release_id = r.id AND rd.codename = ?)");
        values.push(codename);
      }
      for (const key of ["from", "to"]) {
        const parsed = dateParam(payload[key], key === "to");
        if (parsed.invalid) return error("invalid_date");
        if (parsed.value) {
          const cmp = key === "from" ? ">=" : "<=";
          clauses.push(`date(coalesce(nullif(r.release_date, ''), r.updated_at)) ${cmp} date(?)`);
          values.push(parsed.value);
        }
      }
      const where = clauses.length ? `WHERE ${clauses.join(" AND ")}` : "";
      const selectSql = `SELECT r.id, r.release_type, r.week, r.title, r.update_version, r.release_date,
        r.region, r.branch_name, r.android, r.recovery, r.fastboot, r.source_url, r.updated_at
        FROM hyperos_releases r ${where} ORDER BY coalesce(nullif(r.release_date, ''), r.updated_at) DESC, r.id DESC`;
      const result = await pageQuery(env.DB, selectSql, `SELECT count(*) AS total FROM hyperos_releases r ${where}`, values, page);
      const data = await result.json();
      if (data.items.length) {
        const ids = data.items.map((row) => row.id);
        const placeholders = ids.map(() => "?").join(",");
        const devices = await all(env.DB, `SELECT release_id, codename, device_name, android, recovery, fastboot
          FROM hyperos_release_devices WHERE release_id IN (${placeholders}) ORDER BY release_id, codename`, ids);
        const grouped = new Map(ids.map((id) => [String(id), []]));
        for (const device of devices) {
          const list = grouped.get(String(device.release_id));
          if (list && list.length < 50) list.push({ codename: device.codename, device_name: device.device_name,
            android: device.android, recovery: device.recovery, fastboot: device.fastboot });
        }
        data.items = data.items.map((item) => ({ ...item, devices: grouped.get(String(item.id)) ?? [] }));
      }
      return json(data);
    } catch { return error("query_failed", 500); }
  },

  "hyperos-devices": async (env, payload = {}) => {
    try {
      const page = readPaging(payload);
      const clauses = [];
      const values = [];
      likeClause(["codename", "device_name", "brand"], payload.q, clauses, values);
      if (payload.brand !== undefined && payload.brand !== "") {
        const brand = cleanSearch(payload.brand, 80);
        if (!brand) return error("invalid_brand");
        clauses.push("brand = ?"); values.push(brand);
      }
      const where = clauses.length ? `WHERE ${clauses.join(" AND ")}` : "";
      return await pageQuery(env.DB,
        `SELECT codename, device_name, brand, source_url, updated_at FROM hyperos_devices ${where} ORDER BY brand, device_name, codename`,
        `SELECT count(*) AS total FROM hyperos_devices ${where}`, values, page);
    } catch { return error("query_failed", 500); }
  },

  "hyperos-reviews": async (env, payload = {}) => {
    try {
      const page = readPaging(payload);
      const clauses = [];
      const values = [];
      likeClause(["r.body", "r.author_name", "r.author_id", "r.target_name", "r.target_key"], payload.q, clauses, values);
      const targetType = payload.target_type === undefined ? "all" : String(payload.target_type);
      if (!["device", "system", "all"].includes(targetType)) return error("invalid_target_type");
      if (targetType !== "all") { clauses.push("r.target_type = ?"); values.push(targetType); }
      if (payload.rating !== undefined && payload.rating !== "") {
        const rating = Number(payload.rating);
        if (!Number.isInteger(rating) || rating < 1 || rating > 5) return error("invalid_rating");
        clauses.push("r.rating = ?"); values.push(rating);
      }
      const hidden = payload.hidden === undefined ? "all" : String(payload.hidden);
      if (!["0", "1", "all"].includes(hidden)) return error("invalid_hidden");
      if (hidden !== "all") { clauses.push("coalesce(m.hidden, 0) = ?"); values.push(Number(hidden)); }
      for (const key of ["from", "to"]) {
        const parsed = dateParam(payload[key], key === "to");
        if (parsed.invalid) return error("invalid_date");
        if (parsed.value) { clauses.push(`r.created_at ${key === "from" ? ">=" : "<="} ?`); values.push(parsed.value); }
      }
      const where = clauses.length ? `WHERE ${clauses.join(" AND ")}` : "";
      const from = `FROM hyperos_reviews r LEFT JOIN admin_hyperos_review_moderation m ON m.review_id = r.id ${where}`;
      return await pageQuery(env.DB,
        `SELECT r.id, r.target_type, r.target_key, r.target_name, r.rating, r.body, r.author_id, r.author_name,
          r.device_model, r.system_name, r.created_at, r.updated_at, coalesce(m.hidden, 0) AS hidden,
          coalesce(m.reason, '') AS reason ${from} ORDER BY r.id DESC`,
        `SELECT count(*) AS total ${from}`, values, page);
    } catch { return error("query_failed", 500); }
  },

  "hyperos-review-moderate": async (env, payload = {}, ctx = {}) => {
    const denied = requiredRole(ctx); if (denied) return denied;
    const id = parseId(payload.id);
    const hidden = parseHidden(payload.hidden);
    const reason = typeof payload.reason === "string" ? payload.reason.trim() : "";
    if (!id || hidden === null || reason.length > 300) return error("invalid_input");
    try {
      const review = await first(env.DB, "SELECT id FROM hyperos_reviews WHERE id = ?", [id]);
      if (!review) return error("not_found", 404);
      const before = await first(env.DB, "SELECT hidden, reason FROM admin_hyperos_review_moderation WHERE review_id = ?", [id]);
      const after = { hidden: hidden ? 1 : 0, reason };
      const result = await run(env.DB, `INSERT INTO admin_hyperos_review_moderation (review_id, hidden, reason, updated_at)
        SELECT r.id, ?, ?, ? FROM hyperos_reviews r WHERE r.id = ?
        ON CONFLICT(review_id) DO UPDATE SET hidden = excluded.hidden, reason = excluded.reason, updated_at = excluded.updated_at`,
        [after.hidden, reason, canonicalUtc(), id]);
      if (changes(result) !== 1) return error("conflict", 409);
      await auditEvent(env, ctx, { action: "hyperos-review-moderate", domain: "hyperos", targetId: id,
        before: before ?? { hidden: 0, reason: "" }, after, reason });
      return json({ ok: true, id, hidden: after.hidden });
    } catch { return error("write_failed", 500); }
  },

  "hyperos-topics": async (env, payload = {}) => {
    try {
      const page = readPaging(payload);
      const clauses = [];
      const values = [];
      if (payload.user_id !== undefined && payload.user_id !== "") {
        const id = String(payload.user_id).trim();
        if (!/^\d{1,20}$/.test(id)) return error("invalid_user_id");
        clauses.push("user_id = ?"); values.push(id);
      }
      const where = clauses.length ? `WHERE ${clauses.join(" AND ")}` : "";
      return await pageQuery(env.DB,
        `SELECT user_id, weekly_progress, rom_announcements, hyperos_guides, updated_at
          FROM hyperos_subscription_topics ${where} ORDER BY user_id DESC`,
        `SELECT count(*) AS total FROM hyperos_subscription_topics ${where}`, values, page);
    } catch { return error("query_failed", 500); }
  },

  "hyperos-subscriptions": async (env, payload = {}) => {
    try {
      const page = readPaging(payload);
      const clauses = [];
      const values = [];
      if (payload.enabled !== undefined && payload.enabled !== "") {
        const enabled = String(payload.enabled);
        if (!["0", "1"].includes(enabled)) return error("invalid_enabled");
        clauses.push("s.enabled = ?"); values.push(Number(enabled));
      }
      const q = cleanSearch(payload.q);
      if (q) {
        const pattern = `%${escapeLike(q)}%`;
        clauses.push(`(s.user_id LIKE ? ESCAPE '\\' OR EXISTS (
          SELECT 1 FROM json_each(CASE WHEN json_valid(s.codenames) THEN s.codenames ELSE '[]' END) c
          WHERE CAST(c.value AS TEXT) LIKE ? ESCAPE '\\'))`);
        values.push(pattern, pattern);
      }
      const where = clauses.length ? `WHERE ${clauses.join(" AND ")}` : "";
      const selectSql = `SELECT s.user_id, s.email, s.enabled, s.codenames, s.updated_at
        FROM hyperos_subscriptions s ${where} ORDER BY s.updated_at DESC, s.user_id DESC`;
      const result = await pageQuery(env.DB, selectSql, `SELECT count(*) AS total FROM hyperos_subscriptions s ${where}`, values, page);
      const data = await result.json();
      data.items = data.items.map((row) => ({ user_id: row.user_id, email_masked: emailMask(row.email), enabled: row.enabled,
        codenames_count: codenameList(row.codenames).length, updated_at: row.updated_at }));
      return json(data);
    } catch { return error("query_failed", 500); }
  },
};
