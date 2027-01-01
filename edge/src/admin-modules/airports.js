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

function dateBound(value, upper = false) {
  if (value === undefined || value === null || String(value).trim() === "") return { ok: true, value: "" };
  const raw = String(value).trim();
  const time = Date.parse(raw);
  if (!Number.isFinite(time)) return { ok: false };
  const dateOnlyUpper = upper && /^\d{4}-\d{2}-\d{2}$/.test(raw);
  const bound = dateOnlyUpper ? time + 86_399_999 : time;
  const canonical = canonicalUtc(bound);
  return { ok: true, value: dateOnlyUpper ? canonical.replace(/\.999000Z$/, ".999999Z") : canonical };
}

function parseBinary(value, fallback = "all") {
  if (value === undefined || value === null || value === "") return { ok: true, value: fallback };
  if (value === true || value === 1 || value === "1") return { ok: true, value: "1" };
  if (value === false || value === 0 || value === "0") return { ok: true, value: "0" };
  if (String(value).toLowerCase() === "all") return { ok: true, value: "all" };
  return { ok: false };
}

function airportInviteExpr(alias = "v") {
  const url = `lower(coalesce(${alias}.url, ''))`;
  return `(instr(${url}, 'code=') > 0 OR instr(${url}, 'aff=') > 0 OR instr(${url}, 'invite=') > 0 OR instr(${url}, 'invite_code=') > 0 OR instr(${url}, '/i/') > 0 OR instr(${url}, '/r/') > 0 OR instr(${url}, '/r?c=') > 0)`;
}

function airportFrom() {
  return `FROM airport_entries_visible v
    LEFT JOIN airport_entries e ON e.id = v.id
    LEFT JOIN airport_entry_order o ON o.entry_id = v.id
    LEFT JOIN airport_admin_approval a ON a.entry_id = v.id`;
}

function airportWhere(payload, options = {}) {
  const where = [];
  const args = [];
  const add = (sql, ...values) => { where.push(sql); args.push(...values); };
  const q = cleanSearch(payload.q);
  if (q) add("(v.id = ? OR v.id LIKE ? ESCAPE '\\' OR v.name LIKE ? ESCAPE '\\' OR coalesce(v.author, '') LIKE ? ESCAPE '\\')",
    q, `${escapeLike(q)}%`, `%${escapeLike(q)}%`, `%${escapeLike(q)}%`);
  if (options.kind !== false) {
    const kind = String(payload.kind ?? "all").toLowerCase();
    if (!["airport", "self", "residential", "all"].includes(kind)) return { error: "invalid_kind" };
    if (kind !== "all") add("v.kind = ?", kind);
  }
  if (options.filters !== false) {
    const approved = parseBinary(payload.approved);
    const subscription = parseBinary(payload.has_subscription);
    const invite = parseBinary(payload.has_invite);
    if (!approved.ok) return { error: "invalid_approved" };
    if (!subscription.ok) return { error: "invalid_has_subscription" };
    if (!invite.ok) return { error: "invalid_has_invite" };
    const effectiveApproved = "CASE WHEN a.entry_id IS NOT NULL THEN a.approved ELSE v.approved END";
    if (approved.value !== "all") add(`${effectiveApproved} = ?`, Number(approved.value));
    if (subscription.value !== "all") add("coalesce(v.has_subscription, 0) = ?", Number(subscription.value));
    if (invite.value !== "all") add(`${airportInviteExpr("v")} = ?`, Number(invite.value));
    const source = String(payload.source ?? "all").toLowerCase();
    if (!["local", "snapshot", "all"].includes(source)) return { error: "invalid_source" };
    if (source === "local") add("e.id IS NOT NULL");
    if (source === "snapshot") add("e.id IS NULL");
    const from = dateBound(payload.from);
    const to = dateBound(payload.to, true);
    if (!from.ok || !to.ok) return { error: "invalid_date" };
    if (from.value) add("v.created_at >= ?", from.value);
    if (to.value) add("v.created_at <= ?", to.value);
  }
  return { where, args };
}

async function airportsV2(env, payload, ctx) {
  const paging = readPaging(payload);
  const filter = airportWhere(payload);
  if (filter.error) return json({ error: filter.error }, 400);
  const sort = String(payload.sort ?? "order").toLowerCase();
  if (!["order", "agrees", "disagrees", "name", "created_desc"].includes(sort)) {
    return json({ error: "invalid_sort" }, 400);
  }
  const order = {
    order: "CASE WHEN o.position IS NULL THEN 1 ELSE 0 END ASC, o.position ASC, v.source_id_order DESC, v.id DESC",
    agrees: "v.agrees DESC, CASE WHEN o.position IS NULL THEN 1 ELSE 0 END ASC, o.position ASC, v.id DESC",
    disagrees: "v.disagrees DESC, CASE WHEN o.position IS NULL THEN 1 ELSE 0 END ASC, o.position ASC, v.id DESC",
    name: "v.name COLLATE NOCASE ASC, v.id ASC",
    created_desc: "v.created_at DESC, v.id DESC",
  }[sort];
  const whereSql = filter.where.length ? ` WHERE ${filter.where.join(" AND ")}` : "";
  const fromSql = airportFrom();
  try {
    const total = await env.DB.prepare(`SELECT count(*) AS n ${fromSql}${whereSql}`).bind(...filter.args).first();
    const result = await env.DB.prepare(
      `SELECT v.id, v.name, v.kind, v.url, coalesce(e.subscribe_url, '') AS subscribe_url,
              v.summary, v.author, v.author_id,
              CASE WHEN a.entry_id IS NOT NULL THEN a.approved ELSE v.approved END AS approved,
              v.detail_json, v.has_subscription, v.agrees, v.disagrees, v.stars, v.rating_count,
              CASE WHEN e.id IS NOT NULL THEN 'local' ELSE 'snapshot' END AS source,
              v.created_at, coalesce(e.updated_at, v.created_at) AS updated_at, o.position AS position
         ${fromSql}${whereSql} ORDER BY ${order} LIMIT ? OFFSET ?`,
    ).bind(...filter.args, paging.limit, paging.offset).all();
    return json(paged((result.results ?? []).map((row) => ({
      id: String(row.id), name: row.name ?? "", kind: row.kind ?? "", url: row.url ?? "",
      subscribe_url: row.subscribe_url ?? "", summary: row.summary ?? "", author: row.author ?? "",
      author_id: row.author_id ?? "", approved: Boolean(row.approved), detail_json: row.detail_json ?? "{}",
      has_subscription: Boolean(row.has_subscription), agrees: Number(row.agrees ?? 0), disagrees: Number(row.disagrees ?? 0),
      stars: Number(row.stars ?? 0), rating_count: Number(row.rating_count ?? 0), source: row.source,
      created_at: row.created_at ?? "", updated_at: row.updated_at ?? "",
      position: row.position === null || row.position === undefined ? null : Number(row.position),
    })), total?.n ?? 0, paging, { meta: { invite_detection: "仅按 url 字段匹配 code=/aff=/invite=/invite_code= 或 /i/ /r/ /r?c=" } }));
  } catch {
    return unavailable();
  }
}

async function optionalCount(env, sql, id) {
  try {
    const row = await env.DB.prepare(sql).bind(id).first();
    return Number(row?.n ?? 0);
  } catch { return null; }
}

async function airportDetail(env, payload, ctx) {
  const id = parseId(payload.id);
  if (!id) return json({ error: "invalid_id" }, 400);
  let row;
  try {
    row = await env.DB.prepare(
      `SELECT v.id, v.name, v.kind, v.url, coalesce(e.subscribe_url, '') AS subscribe_url,
              v.summary, v.author, v.author_id,
              CASE WHEN a.entry_id IS NOT NULL THEN a.approved ELSE v.approved END AS approved,
              v.detail_json, v.has_subscription, v.agrees, v.disagrees, v.stars, v.rating_count,
              CASE WHEN e.id IS NOT NULL THEN 'local' ELSE 'snapshot' END AS source,
              v.created_at, coalesce(e.updated_at, v.created_at) AS updated_at,
              o.position AS position
         FROM airport_entries_visible v
         LEFT JOIN airport_entries e ON e.id = v.id
         LEFT JOIN airport_entry_order o ON o.entry_id = v.id
         LEFT JOIN airport_admin_approval a ON a.entry_id = v.id
        WHERE v.id = ?`,
    ).bind(id).first();
  } catch { return unavailable(); }
  if (!row) return json({ error: "not_found" }, 404);
  const [voteCount, ratingCount, commentCount] = await Promise.all([
    optionalCount(env, "SELECT count(*) AS n FROM airport_votes WHERE entry_id = ?", id),
    optionalCount(env, "SELECT count(*) AS n FROM airport_ratings WHERE entry_id = ?", id),
    (async () => {
      try {
        const count = await env.DB.prepare(
          `SELECT (SELECT count(*) FROM comments WHERE kind = 'airport' AND target = ?)
                + (SELECT count(*) FROM community_comments_shadow WHERE source_system = 'supabase' AND kind = 'airport' AND target = ?) AS n`,
        ).bind(id, id).first();
        return Number(count?.n ?? 0);
      } catch { return null; }
    })(),
  ]);
  let events = [];
  try {
    const result = await env.DB.prepare(
      `SELECT id, action, actor, role, result, reason, before_json, after_json, created_at
         FROM admin_audit_events WHERE domain = 'airports' AND target_id = ?
        ORDER BY created_at DESC, id DESC LIMIT 10`,
    ).bind(id).all();
    events = result.results ?? [];
  } catch { /* optional audit table */ }
  return json({
    id: String(row.id), name: row.name ?? "", kind: row.kind ?? "", url: row.url ?? "",
    subscribe_url: row.subscribe_url ?? "", summary: row.summary ?? "", author: row.author ?? "",
    author_id: row.author_id ?? "", approved: Boolean(row.approved), detail_json: row.detail_json ?? "{}",
    has_subscription: Boolean(row.has_subscription), agrees: Number(row.agrees ?? 0), disagrees: Number(row.disagrees ?? 0),
    stars: Number(row.stars ?? 0), rating_count: Number(row.rating_count ?? 0), source: row.source,
    created_at: row.created_at ?? "", updated_at: row.updated_at ?? "", detail_json: row.detail_json ?? "{}",
    position: row.position === null || row.position === undefined ? null : Number(row.position),
    votes_count: voteCount, ratings_count: ratingCount, comments_count: commentCount,
    management_events: events,
  });
}

const COMMENT_UNION = `
  SELECT 'edge:' || c.id AS id, 'edge' AS source, c.id AS source_id, c.target AS airport_id,
         c.author, c.author_id, c.body, c.created_at,
         CASE WHEN EXISTS (SELECT 1 FROM airport_comment_hidden_overlay o WHERE o.source_system = 'edge' AND o.source_id = c.id) THEN 1 ELSE 0 END AS author_only,
         CASE WHEN c.deleted_at IS NULL THEN 0 ELSE 1 END AS hidden
    FROM comments c WHERE c.kind = 'airport'
  UNION ALL
  SELECT 'supabase:' || s.source_id AS id, 'supabase' AS source, s.source_id,
         s.target AS airport_id, s.author, s.author_id, s.body, s.created_at,
         CASE WHEN EXISTS (SELECT 1 FROM airport_comment_hidden_overlay o WHERE o.source_system = 'supabase' AND o.source_id = s.source_id) THEN 1 ELSE 0 END AS author_only,
         CASE WHEN s.deleted_at IS NOT NULL OR EXISTS (
           SELECT 1 FROM comment_hidden_overlay o WHERE o.source_system = 'supabase' AND o.source_id = s.source_id
         ) THEN 1 ELSE 0 END AS hidden
    FROM community_comments_shadow s WHERE s.source_system = 'supabase' AND s.kind = 'airport'`;

function commentFilter(payload) {
  const where = [];
  const args = [];
  const add = (sql, ...values) => { where.push(sql); args.push(...values); };
  const q = cleanSearch(payload.q);
  if (q) {
    const like = `%${escapeLike(q)}%`;
    const prefix = `${escapeLike(q)}%`;
    add("(c.airport_id = ? OR c.airport_id LIKE ? ESCAPE '\\' OR coalesce(c.body, '') LIKE ? ESCAPE '\\' OR coalesce(c.author, '') LIKE ? ESCAPE '\\')",
      q, prefix, like, like);
  }
  const airportIdRaw = payload.airport_id;
  if (airportIdRaw !== undefined && airportIdRaw !== null && String(airportIdRaw).trim() !== "") {
    const airportId = parseId(airportIdRaw);
    if (!airportId) return { error: "invalid_airport_id" };
    add("c.airport_id = ?", airportId);
  }
  const category = String(payload.kind ?? "all").toLowerCase();
  if (!["airport", "self", "residential", "all"].includes(category)) return { error: "invalid_kind" };
  if (category !== "all") add("a.kind = ?", category);
  const author = cleanSearch(payload.author);
  if (author) add("coalesce(c.author, '') LIKE ? ESCAPE '\\'", `%${escapeLike(author)}%`);
  if (payload.author_id !== undefined && payload.author_id !== null && String(payload.author_id).trim() !== "") {
    const authorId = parseId(payload.author_id);
    if (!authorId) return { error: "invalid_author_id" };
    add("c.author_id = ?", authorId);
  }
  const visibility = String(payload.visibility ?? "all").toLowerCase();
  if (!["visible", "author_only", "hidden", "all"].includes(visibility)) return { error: "invalid_visibility" };
  if (visibility === "visible") add("c.author_only = 0 AND c.hidden = 0");
  if (visibility === "author_only") add("c.author_only = 1");
  if (visibility === "hidden") add("c.author_only = 0 AND c.hidden = 1");
  const source = String(payload.source ?? "all").toLowerCase();
  if (!["edge", "supabase", "all"].includes(source)) return { error: "invalid_source" };
  if (source !== "all") add("c.source = ?", source);
  const from = dateBound(payload.from);
  const to = dateBound(payload.to);
  if (!from.ok || !to.ok) return { error: "invalid_date" };
  if (from.value) add("c.created_at >= ?", from.value);
  if (to.value) add("c.created_at <= ?", to.value);
  return { where, args };
}

async function airportCommentsV2(env, payload, ctx) {
  const paging = readPaging(payload);
  const sort = String(payload.sort ?? "created_desc").toLowerCase();
  if (!["created_desc", "created_asc"].includes(sort)) return json({ error: "invalid_sort" }, 400);
  const filter = commentFilter(payload);
  if (filter.error) return json({ error: filter.error }, 400);
  const whereSql = filter.where.length ? ` WHERE ${filter.where.join(" AND ")}` : "";
  try {
    const total = await env.DB.prepare(
      `SELECT count(*) AS n FROM (${COMMENT_UNION}) c LEFT JOIN airport_entries_visible a ON a.id = c.airport_id${whereSql}`,
    ).bind(...filter.args).first();
    const result = await env.DB.prepare(
      `SELECT c.id, c.source, c.airport_id, coalesce(a.name, '') AS airport_name,
              coalesce(a.kind, '') AS airport_kind, c.author, c.author_id, c.body, c.created_at,
              c.author_only, c.hidden
         FROM (${COMMENT_UNION}) c LEFT JOIN airport_entries_visible a ON a.id = c.airport_id
         ${whereSql} ORDER BY c.created_at ${sort === "created_asc" ? "ASC" : "DESC"}, c.id ${sort === "created_asc" ? "ASC" : "DESC"}
         LIMIT ? OFFSET ?`,
    ).bind(...filter.args, paging.limit, paging.offset).all();
    return json(paged((result.results ?? []).map((row) => ({
      id: String(row.id), source: row.source, airport_id: String(row.airport_id ?? ""),
      airport_name: row.airport_name ?? "", airport_kind: row.airport_kind ?? "", author: row.author ?? "",
      author_id: row.author_id ?? "", body: row.body ?? "", created_at: row.created_at ?? "",
      author_only: Boolean(row.author_only), hidden: Boolean(row.hidden),
    })), total?.n ?? 0, paging));
  } catch { return unavailable(); }
}

async function findComment(env, source, id) {
  if (source === "edge") {
    return env.DB.prepare(
      `SELECT 'edge:' || c.id AS id, 'edge' AS source, c.id AS source_id, c.target AS airport_id,
              c.author, c.author_id, c.body, c.created_at, c.deleted_at,
              CASE WHEN EXISTS (SELECT 1 FROM airport_comment_hidden_overlay o WHERE o.source_system = 'edge' AND o.source_id = c.id) THEN 1 ELSE 0 END AS author_only,
              CASE WHEN c.deleted_at IS NULL THEN 0 ELSE 1 END AS hidden
         FROM comments c WHERE c.id = ? AND c.kind = 'airport'`,
    ).bind(id).first();
  }
  return env.DB.prepare(
    `SELECT 'supabase:' || s.source_id AS id, 'supabase' AS source, s.source_id,
            s.target AS airport_id, s.author, s.author_id, s.body, s.created_at, s.deleted_at,
            CASE WHEN EXISTS (SELECT 1 FROM airport_comment_hidden_overlay o WHERE o.source_system = 'supabase' AND o.source_id = s.source_id) THEN 1 ELSE 0 END AS author_only,
            CASE WHEN s.deleted_at IS NOT NULL OR EXISTS (
              SELECT 1 FROM comment_hidden_overlay o WHERE o.source_system = 'supabase' AND o.source_id = s.source_id
            ) THEN 1 ELSE 0 END AS hidden
       FROM community_comments_shadow s
      WHERE s.source_system = 'supabase' AND s.source_id = ? AND s.kind = 'airport'`,
  ).bind(id).first();
}

async function airportCommentDetail(env, payload, ctx) {
  const raw = String(payload.id ?? "").trim();
  const match = /^(edge|supabase):([1-9][0-9]{0,19})$/.exec(raw);
  if (!match && !parseId(raw)) return json({ error: "invalid_id" }, 400);
  let row;
  let source;
  try {
    if (match) {
      source = match[1];
      row = await findComment(env, source, match[2]);
    } else {
      row = await findComment(env, "edge", raw);
      source = row ? "edge" : "supabase";
      if (!row) row = await findComment(env, "supabase", raw);
    }
  } catch { return unavailable(); }
  if (!row) return json({ error: "not_found" }, 404);
  let airport = null;
  let context = [];
  try {
    airport = await env.DB.prepare(
      `SELECT v.id, v.name, v.kind, v.url, coalesce(e.subscribe_url, '') AS subscribe_url,
              CASE WHEN a.entry_id IS NOT NULL THEN a.approved ELSE v.approved END AS approved,
              CASE WHEN e.id IS NOT NULL THEN 'local' ELSE 'snapshot' END AS source
         FROM airport_entries_visible v LEFT JOIN airport_entries e ON e.id = v.id
         LEFT JOIN airport_admin_approval a ON a.entry_id = v.id WHERE v.id = ?`,
    ).bind(row.airport_id).first();
    const result = await env.DB.prepare(
      `SELECT c.id, c.source, c.author, c.author_id, c.body, c.created_at,
              c.author_only, c.hidden
         FROM (${COMMENT_UNION}) c
        WHERE c.airport_id = ? AND coalesce(c.author_id, '') = coalesce(?, '')
          AND NOT (c.source = ? AND c.source_id = ?)
        ORDER BY c.created_at DESC, c.id DESC LIMIT 10`,
    ).bind(row.airport_id, row.author_id ?? "", source, match ? match[2] : raw).all();
    context = result.results ?? [];
  } catch { return unavailable(); }
  return json({
    id: row.id, source, airport_id: String(row.airport_id),
    airport: airport ? {
      id: String(airport.id), name: airport.name ?? "", kind: airport.kind ?? "", url: airport.url ?? "",
      subscribe_url: airport.subscribe_url ?? "", approved: Boolean(airport.approved), source: airport.source,
    } : null,
    author: row.author ?? "", author_id: row.author_id ?? "", body: row.body ?? "", created_at: row.created_at ?? "",
    visibility: row.author_only ? "author_only" : row.hidden ? "hidden" : "visible",
    author_only: Boolean(row.author_only), hidden: Boolean(row.hidden),
    context: context.map((item) => ({
      id: item.id, source: item.source, author: item.author ?? "", author_id: item.author_id ?? "",
      body: item.body ?? "", created_at: item.created_at ?? "", author_only: Boolean(item.author_only), hidden: Boolean(item.hidden),
    })),
  });
}

async function airportsArchived(env, payload = {}) {
  const paging = readPaging(payload);
  const q = cleanSearch(payload.q);
  const like = `%${escapeLike(q)}%`;
  try {
    const base = `FROM airport_admin_archive x
      JOIN (
        SELECT id, name, kind, url, summary, author, author_id, created_at FROM airport_entries
        UNION ALL
        SELECT s.id, s.name, s.kind, s.url, s.summary, s.author, s.author_id, s.created_at
          FROM airport_entries_snapshot s WHERE NOT EXISTS (SELECT 1 FROM airport_entries e WHERE e.id = s.id)
      ) a ON a.id = x.entry_id
      WHERE x.archived = 1 AND (? = '' OR a.id = ? OR (a.name || ' ' || a.author || ' ' || x.reason) LIKE ? ESCAPE '\\')`;
    const args = [q, q, like];
    const total = await env.DB.prepare(`SELECT count(*) AS n ${base}`).bind(...args).first();
    const result = await env.DB.prepare(
      `SELECT a.id, a.name, a.kind, a.url, a.summary, a.author, a.author_id,
              a.created_at, x.reason, x.actor, x.updated_at AS archived_at
         ${base} ORDER BY x.updated_at DESC, a.id DESC LIMIT ? OFFSET ?`,
    ).bind(...args, paging.limit, paging.offset).all();
    return json(paged(result.results ?? [], Number(total?.n ?? 0), paging));
  } catch {
    return unavailable();
  }
}

async function setAirportArchived(env, payload, ctx, archived) {
  const denied = requireRole(ctx, ["airport"]);
  if (denied) return denied;
  const id = parseId(payload.id);
  const reason = typeof payload.reason === "string" ? payload.reason.trim() : "";
  if (!id || reason.length > 300 || (archived && !reason)) return json({ error: "invalid_input" }, 400);
  try {
    const existing = await env.DB.prepare(
      `SELECT id, name, url FROM (
         SELECT id, name, url FROM airport_entries
         UNION ALL SELECT id, name, url FROM airport_entries_snapshot
       ) WHERE id = ? LIMIT 1`,
    ).bind(id).first();
    if (!existing) return json({ error: "not_found" }, 404);
    const before = await env.DB.prepare(
      "SELECT archived, reason FROM airport_admin_archive WHERE entry_id = ?",
    ).bind(id).first();
    const now = canonicalUtc();
    const result = await env.DB.prepare(
      `INSERT INTO airport_admin_archive (entry_id, archived, reason, actor, updated_at)
       VALUES (?, ?, ?, ?, ?)
       ON CONFLICT(entry_id) DO UPDATE SET archived = excluded.archived, reason = excluded.reason,
         actor = excluded.actor, updated_at = excluded.updated_at`,
    ).bind(id, archived ? 1 : 0, archived ? reason : "", String(ctx?.actor ?? "admin").slice(0, 80), now).run();
    if (Number(result?.meta?.changes ?? 0) !== 1) return json({ error: "conflict" }, 409);
    await auditEvent(env, ctx, {
      action: archived ? "airport-archive" : "airport-restore",
      domain: "airports",
      targetId: id,
      reason,
      before: before ?? { archived: 0, reason: "" },
      after: { archived: archived ? 1 : 0, reason: archived ? reason : "", name: String(existing.name ?? "").slice(0, 60) },
    });
    return json({ ok: true, id, archived });
  } catch {
    return json({ error: "write_failed" }, 500);
  }
}

export const actions = {
  "airports-v2": airportsV2,
  "airports-archived": airportsArchived,
  "airport-soft-delete": (env, payload, ctx) => setAirportArchived(env, payload, ctx, true),
  "airport-restore": (env, payload, ctx) => setAirportArchived(env, payload, ctx, false),
  "airport-detail": airportDetail,
  "airport-comments-v2": airportCommentsV2,
  "airport-comment-detail": airportCommentDetail,
};
