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
  safeJsonParse,
} from "../admin-core.js";

const KINDS = new Set(["airport", "invite", "account", "other"]);
const ORDER_STATUSES = new Set(["completed", "refunded"]);
const CODE_STATUSES = new Set(["free", "claimed", "voided", "all"]);

function rowsOf(result) {
  return Array.isArray(result?.results) ? result.results : [];
}

async function all(db, sql, values = []) {
  return rowsOf(await db.prepare(sql).bind(...values).all());
}

async function first(db, sql, values = []) {
  return db.prepare(sql).bind(...values).first();
}

async function run(db, sql, values = []) {
  return db.prepare(sql).bind(...values).run();
}

function changes(result) {
  return Number(result?.meta?.changes ?? result?.changes ?? 0);
}

function error(message, status = 400) {
  return json({ error: message }, status);
}

function requiredRole(ctx) {
  return requireRole(ctx, ["system"]);
}

function intValue(value, min, max) {
  if (value === "" || value === null || value === undefined) return null;
  const n = Number(value);
  return Number.isSafeInteger(n) && n >= min && n <= max ? n : NaN;
}

function userId(value) {
  if (typeof value !== "string" && typeof value !== "number") return null;
  const text = String(value).trim();
  return /^[0-9]{1,20}$/.test(text) ? text : null;
}

async function adminRef(key) {
  // points_ledger.ref is capped at 80 chars. Preserve the specified literal form
  // where it fits; hash longer accepted idempotency keys into a fixed-length ref.
  if (key.length <= 74) return `admin:${key}`;
  const bytes = new TextEncoder().encode(key);
  const digest = new Uint8Array(await crypto.subtle.digest("SHA-256", bytes));
  return `admin:${Array.from(digest, (byte) => byte.toString(16).padStart(2, "0")).join("")}`;
}

function dateValue(value, endOfDay = false) {
  if (value === null || value === undefined || value === "") return { value: null };
  const text = String(value).trim();
  if (/^\d{4}-\d{2}-\d{2}$/.test(text)) {
    const ms = Date.parse(`${text}T00:00:00Z`);
    if (!Number.isFinite(ms) || new Date(ms).toISOString().slice(0, 10) !== text) return { invalid: true };
    return { value: canonicalUtc(ms + (endOfDay ? 86400000 : 0)), exclusiveEnd: endOfDay };
  }
  const ms = Date.parse(text);
  return Number.isFinite(ms) ? { value: canonicalUtc(ms) } : { invalid: true };
}

function dateFilters(payload, column, clauses, values) {
  for (const key of ["from", "to"]) {
    const parsed = dateValue(payload[key], key === "to");
    if (parsed.invalid) return false;
    if (parsed.value) {
      clauses.push(`${column} ${key === "to" && parsed.exclusiveEnd ? "<" : key === "from" ? ">=" : "<="} ?`);
      values.push(parsed.value);
    }
  }
  return true;
}

function likeClause(columns, raw, clauses, values) {
  const q = cleanSearch(raw);
  if (!q) return;
  const pattern = `%${escapeLike(q)}%`;
  clauses.push(`(${columns.map((column) => `${column} LIKE ? ESCAPE '\\'`).join(" OR ")})`);
  values.push(...columns.map(() => pattern));
}

async function pageQuery(db, selectSql, countSql, values, page, extra = {}) {
  const [items, count] = await Promise.all([
    all(db, `${selectSql} LIMIT ? OFFSET ?`, [...values, page.limit, page.offset]),
    first(db, countSql, values),
  ]);
  return json(paged(items, count?.total ?? 0, page, extra));
}

export const actions = {
  "points-accounts": async (env, payload = {}) => {
    try {
      const page = readPaging(payload);
      const clauses = [];
      const values = [];
      likeClause(["CAST(a.user_id AS TEXT)", "coalesce(p.display_name, '')"], payload.q, clauses, values);
      const min = intValue(payload.min_balance, -1000000000, 1000000000);
      const max = intValue(payload.max_balance, -1000000000, 1000000000);
      if (Number.isNaN(min) || Number.isNaN(max)) return error("invalid_balance_range");
      if (min !== null) { clauses.push("a.balance >= ?"); values.push(min); }
      if (max !== null) { clauses.push("a.balance <= ?"); values.push(max); }
      if (min !== null && max !== null && min > max) return error("invalid_balance_range");
      const where = clauses.length ? `WHERE ${clauses.join(" AND ")}` : "";
      const cte = `WITH a AS (
        SELECT user_id, coalesce(sum(delta), 0) AS balance,
          coalesce(sum(CASE WHEN delta > 0 THEN delta ELSE 0 END), 0) AS earned,
          coalesce(sum(CASE WHEN delta < 0 THEN -delta ELSE 0 END), 0) AS spent,
          count(*) AS ledger_count, max(created_at) AS last_at
        FROM points_ledger GROUP BY user_id
      )`;
      const sql = `${cte} SELECT a.user_id, coalesce(p.display_name, '') AS name,
        a.balance, a.earned, a.spent, a.ledger_count, a.last_at
        FROM a LEFT JOIN identity_principal p ON p.user_id = a.user_id ${where}
        ORDER BY a.balance DESC, a.user_id DESC`;
      const countSql = `${cte} SELECT count(*) AS total FROM a
        LEFT JOIN identity_principal p ON p.user_id = a.user_id ${where}`;
      return await pageQuery(env.DB, sql, countSql, values, page);
    } catch {
      return error("query_failed", 500);
    }
  },

  "points-ledger": async (env, payload = {}) => {
    try {
      const page = readPaging(payload);
      const clauses = [];
      const values = [];
      if (payload.user_id !== undefined && payload.user_id !== "") {
        const id = userId(payload.user_id);
        if (!id) return error("invalid_user_id");
        clauses.push("user_id = ?"); values.push(id);
      }
      if (payload.reason !== undefined && payload.reason !== "") {
        const reason = cleanSearch(payload.reason, 40);
        if (!reason) return error("invalid_reason");
        clauses.push("reason = ?"); values.push(reason);
      }
      if (!dateFilters(payload, "created_at", clauses, values)) return error("invalid_date");
      likeClause(["ref", "reason"], payload.q, clauses, values);
      const where = clauses.length ? `WHERE ${clauses.join(" AND ")}` : "";
      return await pageQuery(env.DB,
        `SELECT id, user_id, delta, reason, ref, created_at FROM points_ledger ${where} ORDER BY id DESC`,
        `SELECT count(*) AS total FROM points_ledger ${where}`, values, page);
    } catch {
      return error("query_failed", 500);
    }
  },

  "points-checkins": async (env, payload = {}) => {
    try {
      const page = readPaging(payload);
      const clauses = [];
      const values = [];
      if (payload.user_id !== undefined && payload.user_id !== "") {
        const id = userId(payload.user_id);
        if (!id) return error("invalid_user_id");
        clauses.push("user_id = ?"); values.push(id);
      }
      for (const key of ["from", "to"]) {
        if (payload[key] === undefined || payload[key] === "") continue;
        const day = String(payload[key]).trim();
        const dayMs = Date.parse(`${day}T00:00:00Z`);
        if (!/^\d{4}-\d{2}-\d{2}$/.test(day) || !Number.isFinite(dayMs) || new Date(dayMs).toISOString().slice(0, 10) !== day) return error("invalid_date");
        clauses.push(`day ${key === "from" ? ">=" : "<="} ?`); values.push(day);
      }
      const where = clauses.length ? `WHERE ${clauses.join(" AND ")}` : "";
      return await pageQuery(env.DB,
        `SELECT user_id, day, points, created_at FROM points_checkins ${where} ORDER BY day DESC, user_id DESC`,
        `SELECT count(*) AS total FROM points_checkins ${where}`, values, page);
    } catch {
      return error("query_failed", 500);
    }
  },

  "points-offers": async (env, payload = {}) => {
    try {
      const page = readPaging(payload);
      const clauses = [];
      const values = [];
      likeClause(["o.title", "o.seller", "CAST(o.id AS TEXT)"], payload.q, clauses, values);
      const active = payload.active === undefined ? "all" : String(payload.active);
      if (!["0", "1", "all"].includes(active)) return error("invalid_active");
      if (active !== "all") { clauses.push("o.active = ?"); values.push(Number(active)); }
      if (payload.kind !== undefined && payload.kind !== "") {
        if (!KINDS.has(String(payload.kind))) return error("invalid_kind");
        clauses.push("o.kind = ?"); values.push(String(payload.kind));
      }
      if (payload.seller_id !== undefined && payload.seller_id !== "") {
        const id = userId(payload.seller_id);
        if (!id) return error("invalid_seller_id");
        clauses.push("o.seller_id = ?"); values.push(id);
      }
      const where = clauses.length ? `WHERE ${clauses.join(" AND ")}` : "";
      const countSql = `SELECT count(*) AS total FROM point_offers o ${where}`;
      const selectSql = `SELECT o.id, o.title, o.detail, o.price, o.stock, o.kind, o.seller,
        o.seller_id, o.active, o.sold, o.created_at, o.updated_at,
        (SELECT count(*) FROM point_offer_codes c WHERE c.offer_id = o.id) AS code_total,
        (SELECT count(*) FROM point_offer_codes c LEFT JOIN admin_point_code_voids v ON v.code_id = c.id
          WHERE c.offer_id = o.id AND c.claimed_by IS NULL AND v.code_id IS NULL) AS free_count,
        (SELECT count(*) FROM point_offer_codes c WHERE c.offer_id = o.id AND c.claimed_by IS NOT NULL) AS claimed_count
        FROM point_offers o ${where} ORDER BY o.id DESC`;
      return await pageQuery(env.DB, selectSql, countSql, values, page);
    } catch {
      return error("query_failed", 500);
    }
  },

  "points-offer-save": async (env, payload = {}, ctx = {}) => {
    const denied = requiredRole(ctx); if (denied) return denied;
    const title = typeof payload.title === "string" ? payload.title.trim() : "";
    const detail = typeof payload.detail === "string" ? payload.detail.trim() : "";
    const price = intValue(payload.price, 1, 5000);
    const stock = intValue(payload.stock, 0, 999);
    const kind = String(payload.kind ?? "");
    const seller = typeof payload.seller === "string" ? payload.seller.trim() : "";
    const sellerId = userId(payload.seller_id);
    const active = payload.active === undefined ? 1 : intValue(payload.active, 0, 1);
    if (title.length < 1 || title.length > 80 || detail.length > 400 || price === null || Number.isNaN(price)
      || stock === null || Number.isNaN(stock) || !KINDS.has(kind) || seller.length > 60 || !sellerId
      || active === null || Number.isNaN(active)) return error("invalid_offer");
    try {
      const id = payload.id === undefined || payload.id === null || payload.id === "" ? null : parseId(payload.id);
      if (payload.id !== undefined && payload.id !== null && payload.id !== "" && !id) return error("invalid_id");
      const now = canonicalUtc();
      if (id) {
        const before = await first(env.DB, `SELECT id, title, detail, price, stock, kind, seller, seller_id, active, updated_at
          FROM point_offers WHERE id = ?`, [id]);
        if (!before) return error("not_found", 404);
        const result = await run(env.DB, `UPDATE point_offers SET title = ?, detail = ?, price = ?, stock = ?, kind = ?, seller = ?, seller_id = ?, active = ?, updated_at = ?
          WHERE id = ? AND active = ? AND updated_at = ?`,
          [title, detail, price, stock, kind, seller, sellerId, active, now, id, before.active, before.updated_at]);
        if (changes(result) !== 1) return error("conflict", 409);
        await auditEvent(env, ctx, { action: "points-offer-save", domain: "points", targetId: id, before,
          after: { title, detail, price, stock, kind, seller, seller_id: sellerId, active }, reason: "offer updated" });
        return json({ ok: true, id });
      }
      const result = await run(env.DB, `INSERT INTO point_offers (title, detail, price, stock, kind, seller, seller_id, active, created_at, updated_at)
        VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)`, [title, detail, price, stock, kind, seller, sellerId, active, now, now]);
      const newId = result?.meta?.last_row_id ?? result?.lastRowId;
      if (!newId) return error("write_failed", 500);
      await auditEvent(env, ctx, { action: "points-offer-save", domain: "points", targetId: String(newId), before: null,
        after: { title, detail, price, stock, kind, seller, seller_id: sellerId, active }, reason: "offer created" });
      return json({ ok: true, id: String(newId) });
    } catch {
      return error("write_failed", 500);
    }
  },

  "points-offer-toggle": async (env, payload = {}, ctx = {}) => {
    const denied = requiredRole(ctx); if (denied) return denied;
    const id = parseId(payload.id);
    const active = payload.active === true || payload.active === 1 || payload.active === "1" ? 1
      : payload.active === false || payload.active === 0 || payload.active === "0" ? 0 : null;
    const reason = typeof payload.reason === "string" ? payload.reason.trim() : "";
    if (!id || active === null || reason.length > 300) return error("invalid_input");
    try {
      const before = await first(env.DB, "SELECT id, active FROM point_offers WHERE id = ?", [id]);
      if (!before) return error("not_found", 404);
      const result = await run(env.DB, `UPDATE point_offers SET active = ?, updated_at = ?
        WHERE id = ? AND active = ? AND updated_at = ?`, [active, canonicalUtc(), id, before.active, before.updated_at]);
      if (changes(result) !== 1) return error("conflict", 409);
      await auditEvent(env, ctx, { action: "points-offer-toggle", domain: "points", targetId: id, before,
        after: { active }, reason });
      return json({ ok: true, id, active });
    } catch { return error("write_failed", 500); }
  },

  "points-orders": async (env, payload = {}) => {
    try {
      const page = readPaging(payload);
      const clauses = [];
      const values = [];
      likeClause(["o.title", "o.seller", "CAST(o.buyer AS TEXT)", "CAST(o.id AS TEXT)"], payload.q, clauses, values);
      const status = payload.status === undefined ? "all" : String(payload.status);
      if (!["completed", "refunded", "all"].includes(status)) return error("invalid_status");
      if (status !== "all") { clauses.push("o.status = ?"); values.push(status); }
      if (payload.kind !== undefined && payload.kind !== "") {
        if (!KINDS.has(String(payload.kind))) return error("invalid_kind");
        clauses.push("o.kind = ?"); values.push(String(payload.kind));
      }
      for (const [key, column] of [["buyer", "o.buyer"], ["seller_id", "o.seller_id"]]) {
        if (payload[key] !== undefined && payload[key] !== "") {
          const id = userId(payload[key]);
          if (!id) return error(`invalid_${key}`);
          clauses.push(`${column} = ?`); values.push(id);
        }
      }
      if (!dateFilters(payload, "o.created_at", clauses, values)) return error("invalid_date");
      const where = clauses.length ? `WHERE ${clauses.join(" AND ")}` : "";
      const selectSql = `SELECT o.id, o.offer_id, o.title, o.price, o.kind, o.seller, o.seller_id, o.buyer,
        o.status, o.created_at, o.source, o.code_id,
        CASE WHEN coalesce(o.deliverable, '') <> '' THEN 1 ELSE 0 END AS has_deliverable,
        CASE WHEN coalesce(o.deliverable, '') = '' THEN ''
          WHEN length(o.deliverable) <= 4 THEN '****'
          ELSE substr('********', 1, min(8, length(o.deliverable) - 4)) || substr(o.deliverable, -4) END AS deliverable_masked
        FROM point_orders o ${where} ORDER BY o.id DESC`;
      const response = await pageQuery(env.DB, selectSql, `SELECT count(*) AS total FROM point_orders o ${where}`, values, page);
      const data = await response.json();
      data.items = data.items.map((item) => ({ ...item, has_deliverable: Boolean(item.has_deliverable) }));
      return json(data);
    } catch { return error("query_failed", 500); }
  },

  "points-order-update": async (env, payload = {}, ctx = {}) => {
    const denied = requiredRole(ctx); if (denied) return denied;
    const id = parseId(payload.id);
    const status = String(payload.status ?? "");
    const reason = typeof payload.reason === "string" ? payload.reason.trim() : "";
    if (!id || !ORDER_STATUSES.has(status) || !reason || reason.length > 300) return error("invalid_input");
    try {
      const before = await first(env.DB, "SELECT id, status FROM point_orders WHERE id = ?", [id]);
      if (!before) return error("not_found", 404);
      if (before.status === status) return json({ ok: true, unchanged: true });
      if (!((before.status === "completed" && status === "refunded") || (before.status === "refunded" && status === "completed"))) return error("invalid_transition", 409);
      const result = await run(env.DB, "UPDATE point_orders SET status = ? WHERE id = ? AND status = ?", [status, id, before.status]);
      if (changes(result) !== 1) return error("conflict", 409);
      await auditEvent(env, ctx, { action: "points-order-update", domain: "points", targetId: id, before,
        after: { status }, reason: `${reason}; status only, points are not automatically refunded` });
      return json({ ok: true });
    } catch { return error("write_failed", 500); }
  },

  "points-codes": async (env, payload = {}) => {
    try {
      const page = readPaging(payload);
      const clauses = [];
      const values = [];
      likeClause(["o.title", "CAST(c.id AS TEXT)"], payload.q, clauses, values);
      if (payload.offer_id !== undefined && payload.offer_id !== "") {
        const id = parseId(payload.offer_id);
        if (!id) return error("invalid_offer_id");
        clauses.push("c.offer_id = ?"); values.push(id);
      }
      const status = payload.status === undefined ? "all" : String(payload.status);
      if (!CODE_STATUSES.has(status)) return error("invalid_status");
      if (status === "voided") clauses.push("v.code_id IS NOT NULL");
      if (status === "claimed") clauses.push("c.claimed_by IS NOT NULL AND v.code_id IS NULL");
      if (status === "free") clauses.push("c.claimed_by IS NULL AND v.code_id IS NULL");
      const where = clauses.length ? `WHERE ${clauses.join(" AND ")}` : "";
      const from = `FROM point_offer_codes c LEFT JOIN point_offers o ON o.id = c.offer_id LEFT JOIN admin_point_code_voids v ON v.code_id = c.id ${where}`;
      const sql = `SELECT c.id, c.offer_id, coalesce(o.title, '') AS offer_title,
        CASE WHEN length(c.code) <= 4 THEN substr('****', 1, length(c.code)) ELSE substr('********', 1, min(8, length(c.code) - 4)) || substr(c.code, -4) END AS code_masked,
        length(c.code) AS code_length, c.claimed_by, c.claimed_at,
        CASE WHEN v.code_id IS NULL THEN 0 ELSE 1 END AS voided, coalesce(v.reason, '') AS void_reason
        ${from} ORDER BY c.id DESC`;
      return await pageQuery(env.DB, sql, `SELECT count(*) AS total ${from}`, values, page);
    } catch { return error("query_failed", 500); }
  },

  "points-codes-import": async (env, payload = {}, ctx = {}) => {
    const denied = requiredRole(ctx); if (denied) return denied;
    const offerId = parseId(payload.offer_id);
    if (!offerId || !Array.isArray(payload.codes) || payload.codes.length < 1 || payload.codes.length > 200) return error("invalid_codes");
    const reason = typeof payload.reason === "string" ? payload.reason.trim() : "";
    if (reason.length > 300) return error("invalid_reason");
    const codes = [];
    const seen = new Set();
    const inputCount = payload.codes.length;
    for (const item of payload.codes) {
      if (typeof item !== "string") return error("invalid_code");
      const code = item.trim();
      if (code.length < 1 || code.length > 600) return error("invalid_code");
      if (!seen.has(code)) { seen.add(code); codes.push(code); }
    }
    try {
      const offer = await first(env.DB, "SELECT id FROM point_offers WHERE id = ?", [offerId]);
      if (!offer) return error("not_found", 404);
      const inserts = codes.map((code) => env.DB.prepare(
        "INSERT OR IGNORE INTO point_offer_codes (offer_id, code) VALUES (?, ?)",
      ).bind(offerId, code));
      let inserted = 0;
      for (let start = 0; start < inserts.length; start += 50) {
        const results = await env.DB.batch(inserts.slice(start, start + 50));
        for (const result of results ?? []) inserted += changes(result) === 1 ? 1 : 0;
      }
      if (inserted > 0) {
        await env.DB.prepare(
          "UPDATE point_offers SET stock = min(999, stock + ?), updated_at = ? WHERE id = ?",
        ).bind(inserted, canonicalUtc(), offerId).run();
      }
      const skipped = inputCount - inserted;
      await auditEvent(env, ctx, { action: "points-codes-import", domain: "points", targetId: offerId,
        before: { imported: 0 }, after: { inserted, skipped }, reason: reason || "code import" });
      return json({ ok: true, inserted, skipped });
    } catch { return error("write_failed", 500); }
  },

  "points-codes-void": async (env, payload = {}, ctx = {}) => {
    const denied = requiredRole(ctx); if (denied) return denied;
    const id = parseId(payload.id);
    const reason = typeof payload.reason === "string" ? payload.reason.trim() : "";
    if (!id || !reason || reason.length > 300) return error("invalid_input");
    try {
      const row = await first(env.DB, `SELECT c.id, c.offer_id, c.claimed_by, v.code_id AS voided
        FROM point_offer_codes c LEFT JOIN admin_point_code_voids v ON v.code_id = c.id WHERE c.id = ?`, [id]);
      if (!row) return error("not_found", 404);
      if (row.claimed_by !== null || row.voided !== null) return error("conflict", 409);
      const now = canonicalUtc();
      const results = await env.DB.batch([
        env.DB.prepare(`INSERT OR IGNORE INTO admin_point_code_voids (code_id, reason, voided_at)
          SELECT c.id, ?, ? FROM point_offer_codes c
          WHERE c.id = ? AND c.claimed_by IS NULL
            AND NOT EXISTS (SELECT 1 FROM admin_point_code_voids v WHERE v.code_id = c.id)`).bind(reason, now, id),
        env.DB.prepare(`UPDATE point_offers SET stock = CASE WHEN stock > 0 THEN stock - 1 ELSE 0 END, updated_at = ?
          WHERE id = ? AND EXISTS (SELECT 1 FROM admin_point_code_voids WHERE code_id = ?)`).bind(now, row.offer_id, id),
      ]);
      if (changes(results[0]) !== 1) return error("conflict", 409);
      await auditEvent(env, ctx, { action: "points-codes-void", domain: "points", targetId: id,
        before: { voided: false, claimed: false }, after: { voided: true }, reason });
      return json({ ok: true });
    } catch { return error("write_failed", 500); }
  },

  "points-adjust": async (env, payload = {}, ctx = {}) => {
    const denied = requiredRole(ctx); if (denied) return denied;
    const id = userId(payload.user_id);
    const delta = intValue(payload.delta, -100000, 100000);
    const reason = typeof payload.reason === "string" ? payload.reason.trim() : "";
    const key = typeof payload.idempotency_key === "string" ? payload.idempotency_key.trim() : "";
    if (!id || delta === null || Number.isNaN(delta) || delta === 0 || !reason || reason.length > 200 || key.length < 1 || key.length > 120) return error("invalid_input");
    try {
      const ref = await adminRef(key);
      const principal = await first(env.DB, "SELECT user_id FROM identity_principal WHERE user_id = ?", [id]);
      if (!principal) return error("user_not_found", 404);
      const existingKey = await first(env.DB, "SELECT action, result_json FROM admin_idempotency WHERE key = ?", [key]);
      if (existingKey) {
        if (existingKey.action !== "points-adjust") return error("idempotency_conflict", 409);
        const saved = safeJsonParse(existingKey.result_json, null);
        if (!saved || saved.user_id !== id || saved.delta !== delta) return error("idempotency_conflict", 409);
        return json({ ok: true, duplicate: true, result: { id: saved.id, balance_after: saved.balance_after } });
      }
      const now = canonicalUtc();
      // D1 batch executes transactionally: the key reservation and ledger row either both
      // commit or neither does, so concurrent retries cannot apply the delta twice.
      await env.DB.batch([
        env.DB.prepare(`INSERT OR IGNORE INTO points_ledger (user_id, delta, reason, ref, created_at)
          SELECT ?, ?, 'admin_adjust', ?, ?
          WHERE NOT EXISTS (SELECT 1 FROM admin_idempotency WHERE key = ?)
            AND (SELECT coalesce(sum(delta), 0) FROM points_ledger WHERE user_id = ?) + ? >= 0`)
          .bind(id, delta, ref, now, key, id, delta),
        env.DB.prepare(`INSERT OR IGNORE INTO admin_idempotency (key, action, result_json, created_at)
          SELECT ?, 'points-adjust', json_object(
            'id', (SELECT id FROM points_ledger WHERE ref = ? AND reason = 'admin_adjust' AND user_id = ? AND delta = ? AND created_at = ?),
            'balance_after', (SELECT coalesce(sum(delta), 0) FROM points_ledger WHERE user_id = ?),
            'user_id', ?, 'delta', ?), ?
          WHERE EXISTS (SELECT 1 FROM points_ledger WHERE ref = ? AND reason = 'admin_adjust'
            AND user_id = ? AND delta = ? AND created_at = ?)
            AND NOT EXISTS (SELECT 1 FROM admin_idempotency WHERE key = ?)`)
          .bind(key, ref, id, delta, now, id, id, delta, now, ref, id, delta, now, key),
      ]);
      const savedKey = await first(env.DB, "SELECT action, result_json FROM admin_idempotency WHERE key = ?", [key]);
      if (savedKey) {
        if (savedKey.action !== "points-adjust") return error("idempotency_conflict", 409);
        const saved = safeJsonParse(savedKey.result_json, null);
        if (!saved || saved.user_id !== id || saved.delta !== delta) return error("idempotency_conflict", 409);
        await auditEvent(env, ctx, { action: "points-adjust", domain: "points", targetId: id,
          before: { user_id: id }, after: { user_id: id, delta, reason: "admin_adjust", ref }, reason });
        return json({ ok: true, id: saved.id, balance_after: saved.balance_after });
      }
      const byRef = await first(env.DB, "SELECT id, user_id, delta FROM points_ledger WHERE ref = ? AND reason = 'admin_adjust'", [ref]);
      if (byRef) {
        if (byRef.user_id !== id || Number(byRef.delta) !== delta) return error("idempotency_conflict", 409);
        const balance = await first(env.DB, "SELECT coalesce(sum(delta), 0) AS balance_after FROM points_ledger WHERE user_id = ?", [id]);
        return json({ ok: true, duplicate: true, result: { id: byRef.id, balance_after: balance?.balance_after ?? 0 } });
      }
      return error("insufficient_balance");
    } catch { return error("write_failed", 500); }
  },
};
