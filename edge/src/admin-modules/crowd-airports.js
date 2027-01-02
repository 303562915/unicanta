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

function unavailable() {
  return json({ error: "data_unavailable", available: false }, 503);
}

function crowdFilter(payload) {
  const where = [];
  const args = [];
  const add = (sql, ...values) => { where.push(sql); args.push(...values); };
  const q = cleanSearch(payload.q);
  if (q) {
    const like = `%${escapeLike(q)}%`;
    add("(c.id = ? OR c.id LIKE ? ESCAPE '\\' OR c.name LIKE ? ESCAPE '\\' OR coalesce(c.author, '') LIKE ? ESCAPE '\\' OR coalesce(c.author_id, '') LIKE ? ESCAPE '\\' OR coalesce(c.summary, '') LIKE ? ESCAPE '\\')",
      q, `${escapeLike(q)}%`, like, like, like, like);
  }
  const status = String(payload.status ?? "all").toLowerCase();
  if (!["all", "open", "funded", "closed"].includes(status)) return { error: "invalid_status" };
  if (status !== "all") add("c.status = ?", status);
  const archived = String(payload.archived ?? "active").toLowerCase();
  if (!["active", "archived", "all"].includes(archived)) return { error: "invalid_archived" };
  if (archived !== "all") add("c.archived = ?", archived === "archived" ? 1 : 0);
  return { where, args };
}

async function crowdAirportsV2(env, payload) {
  const paging = readPaging(payload);
  const filter = crowdFilter(payload);
  if (filter.error) return json({ error: filter.error }, 400);
  const sort = String(payload.sort ?? "created_desc").toLowerCase();
  if (!["created_desc", "created_asc", "name", "joined"].includes(sort)) return json({ error: "invalid_sort" }, 400);
  const order = {
    created_desc: "c.created_at DESC, c.id DESC",
    created_asc: "c.created_at ASC, c.id ASC",
    name: "c.name COLLATE NOCASE ASC, c.id DESC",
    joined: "c.joined DESC, c.id DESC",
  }[sort];
  const whereSql = filter.where.length ? ` WHERE ${filter.where.join(" AND ")}` : "";
  try {
    const total = await env.DB.prepare(`SELECT count(*) AS n FROM crowd_airports_admin_visible c${whereSql}`)
      .bind(...filter.args).first();
    const result = await env.DB.prepare(
      `SELECT c.id, c.name, c.url, c.summary, c.share, c.author, c.author_id, c.target, c.status,
              c.created_at, c.updated_at, c.period, c.total_price, c.details, c.group_id, c.joined, c.archived,
              c.archive_reason, c.archived_at
         FROM crowd_airports_admin_visible c${whereSql}
        ORDER BY ${order} LIMIT ? OFFSET ?`,
    ).bind(...filter.args, paging.limit, paging.offset).all();
    return json(paged((result.results ?? []).map((row) => ({
      id: String(row.id ?? ""), name: String(row.name ?? ""), url: String(row.url ?? ""),
      summary: String(row.summary ?? ""), share: String(row.share ?? ""), author: String(row.author ?? ""),
      author_id: String(row.author_id ?? ""), target: Number(row.target ?? 0), status: String(row.status ?? "open"),
      created_at: String(row.created_at ?? ""), updated_at: String(row.updated_at ?? ""), period: String(row.period ?? ""),
      total_price: row.total_price === null || row.total_price === undefined ? null : Number(row.total_price),
      details: String(row.details ?? ""), group_id: row.group_id === null || row.group_id === undefined ? "" : String(row.group_id),
      joined: Number(row.joined ?? 0), archived: Boolean(row.archived),
      archive_reason: String(row.archive_reason ?? ""), archived_at: String(row.archived_at ?? ""),
    })), Number(total?.n ?? 0), paging));
  } catch {
    return unavailable();
  }
}

function parseCrowdInput(payload) {
  const name = typeof payload.name === "string" ? payload.name.trim() : "";
  const url = typeof payload.url === "string" ? payload.url.trim() : "";
  const share = typeof payload.share === "string" ? payload.share.trim() : "";
  const summary = typeof payload.summary === "string" ? payload.summary.trim() : "";
  const details = typeof payload.details === "string" ? payload.details.trim() : "";
  const period = typeof payload.period === "string" ? payload.period.trim().toLowerCase() : "";
  const target = Number(payload.target);
  const status = String(payload.status ?? "open").trim().toLowerCase();
  const rawTotal = payload.total_price;
  const totalPrice = rawTotal === null || rawTotal === "" || rawTotal === undefined ? null : Number(rawTotal);
  if (!name || name.length > 80) return { error: "invalid_name" };
  if (url.length > 400 || (url !== "" && !/^https?:\/\/\S+$/i.test(url))) return { error: "invalid_url" };
  if (share.length > 80 || summary.length > 600 || details.length > 2000) return { error: "invalid_text" };
  if (!Number.isInteger(target) || target < 1 || target > 999) return { error: "invalid_target" };
  if (!["open", "funded", "closed"].includes(status)) return { error: "invalid_status" };
  if (!["", "month", "quarter", "half", "year", "once"].includes(period)) return { error: "invalid_period" };
  if (totalPrice !== null && (!Number.isFinite(totalPrice) || totalPrice < 0 || totalPrice > 100000000)) return { error: "invalid_total_price" };
  return { value: { name, url, share, summary, details, period, target, status, totalPrice } };
}

async function saveCrowdAirport(env, payload, ctx) {
  const denied = requireRole(ctx, ["airport"]);
  if (denied) return denied;
  const id = parseId(payload.id);
  if (!id) return json({ error: "invalid_id" }, 400);
  const parsed = parseCrowdInput(payload);
  if (parsed.error) return json({ error: parsed.error }, 400);
  try {
    const existing = await env.DB.prepare(
      `SELECT id, name, url, share, summary, target, status, period, total_price, details,
              author, author_id, created_at, group_id, archived
         FROM crowd_airports_admin_visible WHERE id = ?`,
    ).bind(id).first();
    if (!existing) return json({ error: "not_found" }, 404);
    const value = parsed.value;
    const now = canonicalUtc();
    const result = await env.DB.prepare(
      `INSERT INTO crowd_airport_admin_overrides (
         crowd_id, name, url, share, summary, target, status, period, total_price, details, updated_at
       ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
       ON CONFLICT(crowd_id) DO UPDATE SET name = excluded.name, url = excluded.url, share = excluded.share,
         summary = excluded.summary, target = excluded.target, status = excluded.status, period = excluded.period,
         total_price = excluded.total_price, details = excluded.details, updated_at = excluded.updated_at`,
    ).bind(id, value.name, value.url, value.share, value.summary, value.target, value.status, value.period,
      value.totalPrice, value.details, now).run();
    if (Number(result?.meta?.changes ?? 0) !== 1) return json({ error: "conflict" }, 409);
    await auditEvent(env, ctx, {
      action: "crowd-airport-update", domain: "crowd-airports", targetId: id,
      before: existing, after: { ...value, id },
    });
    return json({ ok: true, id });
  } catch {
    return unavailable();
  }
}

async function setCrowdAirportArchived(env, payload, ctx, archived) {
  const denied = requireRole(ctx, ["airport"]);
  if (denied) return denied;
  const id = parseId(payload.id);
  const reason = typeof payload.reason === "string" ? payload.reason.trim() : "";
  if (!id || reason.length > 300 || (archived && !reason)) return json({ error: "invalid_input" }, 400);
  try {
    const existing = await env.DB.prepare(
      "SELECT id, name, status, joined, target, archived FROM crowd_airports_admin_visible WHERE id = ?",
    ).bind(id).first();
    if (!existing) return json({ error: "not_found" }, 404);
    const now = canonicalUtc();
    const result = await env.DB.prepare(
      `INSERT INTO crowd_airport_admin_archive (crowd_id, archived, reason, actor, updated_at)
       VALUES (?, ?, ?, ?, ?)
       ON CONFLICT(crowd_id) DO UPDATE SET archived = excluded.archived, reason = excluded.reason,
         actor = excluded.actor, updated_at = excluded.updated_at`,
    ).bind(id, archived ? 1 : 0, archived ? reason : "", String(ctx?.actor ?? "admin").slice(0, 80), now).run();
    if (Number(result?.meta?.changes ?? 0) !== 1) return json({ error: "conflict" }, 409);
    await auditEvent(env, ctx, {
      action: archived ? "crowd-airport-archive" : "crowd-airport-restore",
      domain: "crowd-airports", targetId: id, reason,
      before: { ...existing, archived: Boolean(existing.archived) },
      after: { archived, reason: archived ? reason : "" },
    });
    return json({ ok: true, id, archived });
  } catch {
    return unavailable();
  }
}

export const actions = {
  "crowd-airports-v2": crowdAirportsV2,
  "crowd-airport-save": saveCrowdAirport,
  "crowd-airport-archive": (env, payload, ctx) => setCrowdAirportArchived(env, payload, ctx, true),
  "crowd-airport-restore": (env, payload, ctx) => setCrowdAirportArchived(env, payload, ctx, false),
};
