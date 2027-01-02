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

const DOMAIN_SOURCES = {
  comments: ["local", "shadow"],
  posts: ["local", "snapshot"],
  post_comments: ["local", "snapshot"],
  plans: ["local", "snapshot"],
  shared_plan_comments: ["local"],
  shared_plans: ["local", "snapshot"],
};
const CONTENT_DOMAINS = Object.keys(DOMAIN_SOURCES);

// 统一列序，避免跨来源 UNION 改变输出结构。所有表名、列名均为源码常量。
const DOMAIN_SQL = {
  comments: `
    SELECT id, source, title, body, author, author_id, created_at, hidden,
           parent_id, post_id, plan_id, target, kind, model, device_model, system_name,
           category, reply_to_id, reply_to_author, apps_json, summary, rom
      FROM (
        SELECT id, 'local' AS source, '' AS title, body, author, author_id, created_at,
               CASE WHEN deleted_at IS NULL THEN 0 ELSE 1 END AS hidden,
               parent_id, NULL AS post_id, NULL AS plan_id, target, kind, '' AS model,
               device_model, system_name, '' AS category, NULL AS reply_to_id,
               '' AS reply_to_author, '' AS apps_json, '' AS summary, '' AS rom
          FROM comments
        UNION ALL
        SELECT source_id AS id, 'shadow' AS source, '' AS title, body, author, author_id, created_at,
               CASE WHEN deleted_at IS NOT NULL OR EXISTS (
                 SELECT 1 FROM comment_hidden_overlay o
                  WHERE o.source_system = 'supabase' AND o.source_id = community_comments_shadow.source_id
               ) THEN 1 ELSE 0 END AS hidden,
               parent_source_id AS parent_id, NULL AS post_id, NULL AS plan_id, target, kind, '' AS model,
               device_model, system_name, '' AS category, NULL AS reply_to_id,
               '' AS reply_to_author, '' AS apps_json, '' AS summary, '' AS rom
          FROM community_comments_shadow
         WHERE source_system = 'supabase'
      )
     WHERE kind <> 'airport'
  `,
  posts: `
    SELECT id, source, title, body, author, author_id, created_at, hidden,
           parent_id, post_id, plan_id, target, kind, model, device_model, system_name,
           category, reply_to_id, reply_to_author, apps_json, summary, rom
      FROM (
        SELECT id, 'local' AS source, title, body, author, author_id, created_at,
               CASE WHEN EXISTS (
                 SELECT 1 FROM content_deletions d WHERE d.kind = 'post' AND d.id = community_posts.id
               ) THEN 1 ELSE 0 END AS hidden,
               NULL AS parent_id, id AS post_id, NULL AS plan_id, '' AS target, 'post' AS kind,
               '' AS model, '' AS device_model, '' AS system_name, category, NULL AS reply_to_id,
               '' AS reply_to_author, '' AS apps_json, '' AS summary, '' AS rom
          FROM community_posts
        UNION ALL
        SELECT id, 'snapshot' AS source, title, body, author, author_id, created_at,
               CASE WHEN EXISTS (
                 SELECT 1 FROM content_deletions d WHERE d.kind = 'post' AND d.id = posts_snapshot.id
               ) THEN 1 ELSE 0 END AS hidden,
               NULL AS parent_id, id AS post_id, NULL AS plan_id, '' AS target, 'post' AS kind,
               '' AS model, '' AS device_model, '' AS system_name, category, NULL AS reply_to_id,
               '' AS reply_to_author, '' AS apps_json, '' AS summary, '' AS rom
          FROM posts_snapshot
      )
  `,
  post_comments: `
    SELECT id, source, title, body, author, author_id, created_at, hidden,
           parent_id, post_id, plan_id, target, kind, model, device_model, system_name,
           category, reply_to_id, reply_to_author, apps_json, summary, rom
      FROM (
        SELECT id, 'local' AS source, '' AS title, body, author, author_id, created_at,
               CASE WHEN EXISTS (
                 SELECT 1 FROM content_deletions d WHERE d.kind = 'post_comment' AND d.id = post_comments.id
               ) THEN 1 ELSE 0 END AS hidden,
               reply_to_id AS parent_id, post_id, NULL AS plan_id, '' AS target, 'post_comment' AS kind,
               '' AS model, '' AS device_model, '' AS system_name, '' AS category,
               reply_to_id, reply_to_author, '' AS apps_json, '' AS summary, '' AS rom
          FROM post_comments
        UNION ALL
        SELECT id, 'snapshot' AS source, '' AS title, body, author, author_id, created_at,
               CASE WHEN EXISTS (
                 SELECT 1 FROM content_deletions d WHERE d.kind = 'post_comment' AND d.id = post_comments_snapshot.id
               ) THEN 1 ELSE 0 END AS hidden,
               reply_to_id AS parent_id, post_id, NULL AS plan_id, '' AS target, 'post_comment' AS kind,
               '' AS model, '' AS device_model, '' AS system_name, '' AS category,
               reply_to_id, reply_to_author, '' AS apps_json, '' AS summary, '' AS rom
          FROM post_comments_snapshot
      )
  `,
  plans: `
    SELECT id, source, title, body, author, author_id, created_at, hidden,
           parent_id, post_id, plan_id, target, kind, model, device_model, system_name,
           category, reply_to_id, reply_to_author, apps_json, summary, rom
      FROM (
        SELECT id, 'local' AS source, title, note AS body, owner AS author, owner AS author_id, created_at,
               CASE WHEN EXISTS (
                 SELECT 1 FROM content_deletions d WHERE d.kind = 'plan' AND d.id = plans.id
               ) THEN 1 ELSE 0 END AS hidden,
               NULL AS parent_id, NULL AS post_id, id AS plan_id, '' AS target, 'plan' AS kind,
               model, '' AS device_model, '' AS system_name, '' AS category, NULL AS reply_to_id,
               '' AS reply_to_author, packages_json AS apps_json, '' AS summary, rom
          FROM plans
        UNION ALL
        SELECT id, 'snapshot' AS source, title, note AS body, owner_name AS author, owner AS author_id, created_at,
               CASE WHEN EXISTS (
                 SELECT 1 FROM content_deletions d WHERE d.kind = 'plan' AND d.id = plans_snapshot.id
               ) THEN 1 ELSE 0 END AS hidden,
               NULL AS parent_id, NULL AS post_id, id AS plan_id, '' AS target, 'plan' AS kind,
               model, '' AS device_model, '' AS system_name, '' AS category, NULL AS reply_to_id,
               '' AS reply_to_author, packages_json AS apps_json, '' AS summary, rom
          FROM plans_snapshot
      )
  `,
  shared_plan_comments: `
    SELECT id, 'local' AS source, '' AS title, body, author, author_id, created_at, hidden,
           NULL AS parent_id, NULL AS post_id, plan_id, '' AS target, 'shared_plan_comment' AS kind,
           model, '' AS device_model, '' AS system_name, '' AS category, NULL AS reply_to_id,
           '' AS reply_to_author, '' AS apps_json, '' AS summary, '' AS rom
      FROM shared_plan_comments
  `,
  shared_plans: `
    SELECT p.id,
           CASE WHEN p.origin = 'local' THEN 'local' ELSE 'snapshot' END AS source,
           p.title, p.summary AS body, p.author, p.author_id, p.created_at,
           coalesce(m.hidden, 0) AS hidden,
           NULL AS parent_id, NULL AS post_id, p.id AS plan_id, '' AS target,
           'shared_plan' AS kind, p.model, '' AS device_model, '' AS system_name,
           '' AS category, NULL AS reply_to_id, '' AS reply_to_author,
           p.apps_json, p.summary, p.rom
      FROM shared_plans p
      LEFT JOIN admin_shared_plan_moderation m ON m.plan_id = p.id
  `,
};

function isMissingTable(error) {
  return /no such table|does not exist/i.test(String(error?.message ?? error));
}

function parseDateFilter(value) {
  if (value === undefined || value === null || String(value).trim() === "") return { value: "" };
  const ms = Date.parse(String(value));
  if (!Number.isFinite(ms)) return { error: "invalid_date" };
  return { value: canonicalUtc(ms) };
}

function parseListFilters(payload, domain) {
  const status = String(payload.status ?? "all").trim().toLowerCase();
  if (!["visible", "hidden", "all"].includes(status)) return { error: "invalid_status" };
  const source = String(payload.source ?? "all").trim().toLowerCase();
  if (![...DOMAIN_SOURCES[domain], "all"].includes(source)) return { error: "invalid_source" };
  const from = parseDateFilter(payload.from);
  const to = parseDateFilter(payload.to);
  if (from.error || to.error) return { error: "invalid_date" };
  if (from.value && to.value && from.value > to.value) return { error: "invalid_date_range" };
  const authorId = cleanSearch(payload.author_id);
  return {
    value: {
      status,
      source,
      author_id: authorId,
      q: cleanSearch(payload.q),
      from: from.value,
      to: to.value,
    },
  };
}

function contentItem(row) {
  const extra = {};
  for (const key of [
    "parent_id", "post_id", "plan_id", "target", "kind", "model", "device_model", "system_name",
    "category", "reply_to_id", "reply_to_author", "summary", "rom",
  ]) {
    if (row[key] !== null && row[key] !== undefined && row[key] !== "") extra[key] = row[key];
  }
  if (row.apps_json) extra.apps = safeJsonParse(row.apps_json, []);
  return {
    id: String(row.id),
    domain: row.kind === "shared_plan" ? "shared_plans" : row.kind === "shared_plan_comment" ? "shared_plan_comments" : "",
    title: String(row.title ?? ""),
    body: String(row.body ?? ""),
    author: String(row.author ?? ""),
    author_id: String(row.author_id ?? ""),
    source: String(row.source ?? ""),
    hidden: Boolean(row.hidden),
    created_at: String(row.created_at ?? ""),
    extra,
  };
}

function mapContentRow(row, domain) {
  return { ...contentItem(row), domain };
}

function whereFor(filters, { id = "", extraSql = "", extraBindings = [] } = {}) {
  const { q, status, source, from, to } = filters;
  const authorId = filters.author_id ?? "";
  const like = `%${escapeLike(q)}%`;
  const clauses = [
    "(? = '' OR id = ? OR (coalesce(title, '') || ' ' || coalesce(body, '') || ' ' || coalesce(author, '') || ' ' || coalesce(author_id, '') || ' ' || coalesce(target, '')) LIKE ? ESCAPE '\\')",
    "(? = 'all' OR hidden = ?)",
    "(? = 'all' OR source = ?)",
    "(? = '' OR created_at >= ?)",
    "(? = '' OR created_at <= ?)",
    "(? = '' OR author_id = ?)",
  ];
  const bindings = [q, q, like, status, status === "hidden" ? 1 : 0, source, source, from, from, to, to, authorId, authorId];
  if (id !== "") {
    clauses.push("id = ?");
    bindings.push(id);
  }
  if (extraSql) {
    clauses.push(extraSql);
    bindings.push(...extraBindings);
  }
  return { sql: clauses.join(" AND "), bindings };
}

async function contentRows(env, domain, filters, { id = "", extraSql = "", extraBindings = [], limit = 50, offset = 0 } = {}) {
  const where = whereFor(filters, { id, extraSql, extraBindings });
  const count = await env.DB.prepare(`SELECT count(*) AS n FROM (${DOMAIN_SQL[domain]}) content WHERE ${where.sql}`)
    .bind(...where.bindings).first();
  const result = await env.DB.prepare(
    `SELECT * FROM (${DOMAIN_SQL[domain]}) content WHERE ${where.sql}
      ORDER BY created_at DESC, id DESC LIMIT ? OFFSET ?`,
  ).bind(...where.bindings, limit, offset).all();
  return { total: Number(count?.n ?? 0), rows: result.results ?? [] };
}

function allContentFilters() {
  return { q: "", status: "all", source: "all", author_id: "", from: "", to: "" };
}

async function listContent(env, payload) {
  const domain = String(payload.domain ?? "").trim();
  if (!CONTENT_DOMAINS.includes(domain)) return json({ error: "invalid_domain" }, 400);
  const parsed = parseListFilters(payload, domain);
  if (parsed.error) return json({ error: parsed.error }, 400);
  const paging = readPaging(payload);
  try {
    const result = await contentRows(env, domain, parsed.value, paging);
    return json(paged(result.rows.map((row) => mapContentRow(row, domain)), result.total, paging, { available: true }));
  } catch (error) {
    if (isMissingTable(error)) return json(paged([], 0, paging, { available: false }));
    return json({ error: "database_unavailable" }, 503);
  }
}

async function getContentRow(env, domain, id, source = "all") {
  const filters = allContentFilters();
  filters.source = source;
  const result = await contentRows(env, domain, filters, { id, limit: 1, offset: 0 });
  return result.rows[0] ?? null;
}

async function contextFor(env, domain, row) {
  const context = { parent: null, replies: [], target: null };
  const filters = allContentFilters();
  const id = String(row.id);
  if (domain === "comments") {
    if (row.parent_id) {
      const parent = await getContentRow(env, "comments", String(row.parent_id), row.source);
      if (parent) context.parent = mapContentRow(parent, "comments");
    }
    if (row.kind && row.target) {
      const nearby = await contentRows(env, "comments", filters, {
        extraSql: "kind = ? AND target = ?",
        extraBindings: [row.kind, row.target],
        limit: 50,
        offset: 0,
      });
      context.replies = nearby.rows.map((entry) => mapContentRow(entry, "comments"));
      context.target = { kind: String(row.kind), id: String(row.target) };
    }
  } else if (domain === "posts") {
    const nearby = await contentRows(env, "post_comments", filters, {
      extraSql: "post_id = ?",
      extraBindings: [id],
      limit: 50,
      offset: 0,
    });
    context.replies = nearby.rows.map((entry) => mapContentRow(entry, "post_comments"));
  } else if (domain === "post_comments") {
    const parent = await getContentRow(env, "posts", String(row.post_id ?? ""));
    if (parent) context.parent = mapContentRow(parent, "posts");
    const nearby = await contentRows(env, "post_comments", filters, {
      extraSql: "post_id = ?",
      extraBindings: [String(row.post_id ?? "")],
      limit: 50,
      offset: 0,
    });
    context.replies = nearby.rows.map((entry) => mapContentRow(entry, "post_comments"));
  } else if (domain === "plans") {
    const nearby = await contentRows(env, "comments", filters, {
      extraSql: "kind = ? AND target = ?",
      extraBindings: ["plan", id],
      limit: 50,
      offset: 0,
    });
    context.replies = nearby.rows.map((entry) => mapContentRow(entry, "comments"));
    context.target = { kind: "plan", id };
  } else if (domain === "shared_plan_comments") {
    const parent = await getContentRow(env, "shared_plans", String(row.plan_id ?? ""));
    if (parent) context.parent = mapContentRow(parent, "shared_plans");
    const nearby = await contentRows(env, "shared_plan_comments", filters, {
      extraSql: "plan_id = ?",
      extraBindings: [String(row.plan_id ?? "")],
      limit: 50,
      offset: 0,
    });
    context.replies = nearby.rows.map((entry) => mapContentRow(entry, "shared_plan_comments"));
  } else if (domain === "shared_plans") {
    const nearby = await contentRows(env, "shared_plan_comments", filters, {
      extraSql: "plan_id = ?",
      extraBindings: [id],
      limit: 50,
      offset: 0,
    });
    context.replies = nearby.rows.map((entry) => mapContentRow(entry, "shared_plan_comments"));
  }
  return context;
}

async function contentDetail(env, payload, contextOnly = false) {
  const domain = String(payload.domain ?? "").trim();
  if (!CONTENT_DOMAINS.includes(domain)) return json({ error: "invalid_domain" }, 400);
  const id = parseId(payload.id);
  if (!id) return json({ error: "invalid_id" }, 400);
  const source = String(payload.source ?? "all").trim().toLowerCase();
  if (![...DOMAIN_SOURCES[domain], "all"].includes(source)) return json({ error: "invalid_source" }, 400);
  try {
    const row = await getContentRow(env, domain, id, source);
    if (!row) return json({ error: "not_found" }, 404);
    const context = await contextFor(env, domain, row);
    if (contextOnly) return json({ id, domain, context });
    return json({ item: mapContentRow(row, domain), context });
  } catch (error) {
    if (isMissingTable(error)) return json({ error: "content_unavailable" }, 503);
    return json({ error: "database_unavailable" }, 503);
  }
}

function sharedPlanItem(row) {
  return {
    id: String(row.id),
    title: String(row.title ?? ""),
    summary: String(row.summary ?? ""),
    author: String(row.author ?? ""),
    author_id: String(row.author_id ?? ""),
    source: row.origin === "local" ? "local" : "snapshot",
    created_at: String(row.created_at ?? ""),
    apps_count: Number(row.apps_count ?? 0),
    vote_count: Number(row.vote_count ?? 0),
    comment_count: Number(row.comment_count ?? 0),
    hidden: Boolean(row.hidden),
    model: String(row.model ?? ""),
    rom: String(row.rom ?? ""),
  };
}

const SHARED_PLAN_FROM = `
  FROM shared_plans p
  LEFT JOIN admin_shared_plan_moderation m ON m.plan_id = p.id
  LEFT JOIN (
    SELECT plan_id, count(*) AS vote_count FROM shared_plan_votes GROUP BY plan_id
  ) v ON v.plan_id = p.id
  LEFT JOIN (
    SELECT plan_id, count(*) AS comment_count FROM shared_plan_comments WHERE hidden = 0 GROUP BY plan_id
  ) c ON c.plan_id = p.id
`;

function sharedPlanWhere(payload) {
  const q = cleanSearch(payload.q);
  const like = `%${escapeLike(q)}%`;
  const status = String(payload.status ?? "all").trim().toLowerCase();
  if (!["visible", "hidden", "all"].includes(status)) return { error: "invalid_status" };
  const authorId = String(payload.author_id ?? "").trim().slice(0, 60);
  const from = parseDateFilter(payload.from);
  const to = parseDateFilter(payload.to);
  if (from.error || to.error) return { error: "invalid_date" };
  if (from.value && to.value && from.value > to.value) return { error: "invalid_date_range" };
  return {
    sql: `(? = '' OR p.title LIKE ? ESCAPE '\\' OR p.summary LIKE ? ESCAPE '\\' OR p.author LIKE ? ESCAPE '\\' OR p.author_id LIKE ? ESCAPE '\\')
      AND (? = '' OR p.author_id = ?) AND (? = 'all' OR coalesce(m.hidden, 0) = ?)
      AND (? = '' OR p.created_at >= ?) AND (? = '' OR p.created_at <= ?)`,
    bindings: [q, like, like, like, like, authorId, authorId, status, status === "hidden" ? 1 : 0,
      from.value, from.value, to.value, to.value],
  };
}

async function sharedPlans(env, payload) {
  const filters = sharedPlanWhere(payload);
  if (filters.error) return json({ error: filters.error }, 400);
  const paging = readPaging(payload, { defaultLimit: 50, maxLimit: 200 });
  try {
    const count = await env.DB.prepare(`SELECT count(*) AS n ${SHARED_PLAN_FROM} WHERE ${filters.sql}`)
      .bind(...filters.bindings).first();
    const result = await env.DB.prepare(
      `SELECT p.id, p.title, p.summary, p.author, p.author_id, p.origin, p.created_at,
              json_array_length(p.apps_json) AS apps_count,
              coalesce(v.vote_count, 0) AS vote_count,
              coalesce(c.comment_count, 0) AS comment_count,
              coalesce(m.hidden, 0) AS hidden, p.model, p.rom
         ${SHARED_PLAN_FROM} WHERE ${filters.sql}
        ORDER BY p.created_at DESC, p.id DESC LIMIT ? OFFSET ?`,
    ).bind(...filters.bindings, paging.limit, paging.offset).all();
    return json(paged((result.results ?? []).map(sharedPlanItem), Number(count?.n ?? 0), paging, { available: true }));
  } catch (error) {
    if (isMissingTable(error)) return json(paged([], 0, paging, { available: false }));
    return json({ error: "database_unavailable" }, 503);
  }
}

async function sharedPlanDetail(env, payload) {
  const id = parseId(payload.id);
  if (!id) return json({ error: "invalid_id" }, 400);
  const paging = readPaging(payload, { defaultLimit: 100, maxLimit: 100 });
  try {
    const row = await env.DB.prepare(
      `SELECT p.*, coalesce(m.hidden, 0) AS hidden, coalesce(m.reason, '') AS reason,
              (SELECT count(*) FROM shared_plan_votes v WHERE v.plan_id = p.id) AS vote_count,
              (SELECT count(*) FROM shared_plan_comments c WHERE c.plan_id = p.id AND c.hidden = 0) AS comment_count
         FROM shared_plans p LEFT JOIN admin_shared_plan_moderation m ON m.plan_id = p.id
        WHERE p.id = ?`,
    ).bind(id).first();
    if (!row) return json({ error: "not_found" }, 404);
    const count = await env.DB.prepare("SELECT count(*) AS n FROM shared_plan_comments WHERE plan_id = ?")
      .bind(id).first();
    const commentsResult = await env.DB.prepare(
      `SELECT id, plan_id, author, author_id, body, model, created_at, hidden
         FROM shared_plan_comments WHERE plan_id = ?
        ORDER BY created_at DESC, id DESC LIMIT ? OFFSET ?`,
    ).bind(id, paging.limit, paging.offset).all();
    const comments = paged((commentsResult.results ?? []).map((comment) => ({
      id: String(comment.id), plan_id: String(comment.plan_id), author: comment.author ?? "",
      author_id: String(comment.author_id ?? ""), body: comment.body ?? "", model: comment.model ?? "",
      created_at: comment.created_at ?? "", hidden: Boolean(comment.hidden),
    })), Number(count?.n ?? 0), paging);
    const apps = safeJsonParse(row.apps_json, []);
    return json({
      id: String(row.id), title: row.title, summary: row.summary, apps: Array.isArray(apps) ? apps : [],
      author: row.author, author_id: String(row.author_id), source: row.origin === "local" ? "local" : "snapshot",
      model: row.model, rom: row.rom, created_at: row.created_at, updated_at: row.updated_at,
      vote_count: Number(row.vote_count ?? 0), comment_count: Number(row.comment_count ?? 0),
      hidden: Boolean(row.hidden), reason: row.reason ?? "", comments,
    });
  } catch (error) {
    if (isMissingTable(error)) return json({ error: "shared_plans_unavailable" }, 503);
    return json({ error: "database_unavailable" }, 503);
  }
}

async function sharedPlanComments(env, payload) {
  const q = cleanSearch(payload.q);
  const like = `%${escapeLike(q)}%`;
  const status = String(payload.status ?? "all").trim().toLowerCase();
  if (!["visible", "hidden", "all"].includes(status)) return json({ error: "invalid_status" }, 400);
  const rawPlanId = String(payload.plan_id ?? "").trim();
  const planId = rawPlanId === "" ? "" : parseId(rawPlanId);
  if (rawPlanId !== "" && !planId) return json({ error: "invalid_plan_id" }, 400);
  const from = parseDateFilter(payload.from);
  const to = parseDateFilter(payload.to);
  if (from.error || to.error) return json({ error: "invalid_date" }, 400);
  if (from.value && to.value && from.value > to.value) return json({ error: "invalid_date_range" }, 400);
  const paging = readPaging(payload);
  const where = `(? = '' OR c.id = ? OR (coalesce(c.body, '') || ' ' || coalesce(c.author, '') || ' ' || c.author_id) LIKE ? ESCAPE '\\')
    AND (? = '' OR c.plan_id = ?) AND (? = 'all' OR c.hidden = ?)
    AND (? = '' OR c.created_at >= ?) AND (? = '' OR c.created_at <= ?)`;
  const bindings = [q, q, like, planId ?? "", planId ?? "", status, status === "hidden" ? 1 : 0,
    from.value, from.value, to.value, to.value];
  try {
    const count = await env.DB.prepare(`SELECT count(*) AS n FROM shared_plan_comments c WHERE ${where}`)
      .bind(...bindings).first();
    const result = await env.DB.prepare(
      `SELECT c.id, c.plan_id, c.author, c.author_id, c.body, c.model, c.created_at, c.hidden
         FROM shared_plan_comments c WHERE ${where}
        ORDER BY c.created_at DESC, c.id DESC LIMIT ? OFFSET ?`,
    ).bind(...bindings, paging.limit, paging.offset).all();
    return json(paged((result.results ?? []).map((row) => ({
      id: String(row.id), plan_id: String(row.plan_id), author: String(row.author ?? ""),
      author_id: String(row.author_id ?? ""), body: String(row.body ?? ""), model: String(row.model ?? ""),
      created_at: String(row.created_at ?? ""), hidden: Boolean(row.hidden),
    })), Number(count?.n ?? 0), paging, { available: true }));
  } catch (error) {
    if (isMissingTable(error)) return json(paged([], 0, paging, { available: false }));
    return json({ error: "database_unavailable" }, 503);
  }
}

async function moderateContent(env, payload, ctx) {
  const denied = requireRole(ctx, ["content"]);
  if (denied) return denied;
  const domain = String(payload.domain ?? "").trim();
  if (!CONTENT_DOMAINS.includes(domain)) return json({ error: "invalid_domain" }, 400);
  const id = parseId(payload.id);
  if (!id) return json({ error: "invalid_id" }, 400);
  const hidden = parseHidden(payload.hidden);
  if (hidden === null) return json({ error: "invalid_hidden" }, 400);
  const reason = String(payload.reason ?? "").trim();
  if (reason.length > 300) return json({ error: "invalid_reason" }, 400);
  const source = String(payload.source ?? "all").trim().toLowerCase();
  if (![...DOMAIN_SOURCES[domain], "all"].includes(source)) return json({ error: "invalid_source" }, 400);
  try {
    const row = await getContentRow(env, domain, id, source);
    if (!row) return json({ error: "not_found" }, 404);
    if (domain === "comments") {
      if (String(row.kind ?? "") === "airport") return json({ error: "airport_comment_uses_airport_review" }, 400);
      const beforeHidden = Boolean(row.hidden);
      if (String(row.source) === "local") {
        await env.DB.prepare("UPDATE comments SET deleted_at = ? WHERE id = ?")
          .bind(hidden ? canonicalUtc() : null, id).run();
      } else if (hidden) {
        await env.DB.prepare(
          `INSERT INTO comment_hidden_overlay (source_system, source_id, owner_id, created_at)
           VALUES ('supabase', ?, 'admin', ?)
           ON CONFLICT(source_system, source_id) DO NOTHING`,
        ).bind(id, canonicalUtc()).run();
      } else {
        await env.DB.prepare(
          "DELETE FROM comment_hidden_overlay WHERE source_system = 'supabase' AND source_id = ?",
        ).bind(id).run();
      }
      await auditEvent(env, ctx, {
        action: hidden ? "content-hide" : "content-restore", domain, targetId: id, reason,
        before: { source: row.source, hidden: beforeHidden }, after: { source: row.source, hidden },
      });
      return json({ ok: true, domain, id, source: row.source, hidden });
    }
    if (domain === "posts" || domain === "post_comments" || domain === "plans") {
      const kind = domain === "posts" ? "post" : domain === "post_comments" ? "post_comment" : "plan";
      const beforeHidden = Boolean(row.hidden);
      if (hidden) {
        await env.DB.prepare(
          `INSERT INTO content_deletions (kind, id, author_id, created_at)
           VALUES (?, ?, 'admin', ?)
           ON CONFLICT(kind, id) DO NOTHING`,
        ).bind(kind, id, canonicalUtc()).run();
      } else {
        await env.DB.prepare("DELETE FROM content_deletions WHERE kind = ? AND id = ?").bind(kind, id).run();
      }
      await auditEvent(env, ctx, {
        action: hidden ? "content-hide" : "content-restore", domain, targetId: id, reason,
        before: { source: row.source, hidden: beforeHidden }, after: { source: row.source, hidden },
      });
      return json({ ok: true, domain, id, source: row.source, hidden });
    }
    if (domain === "shared_plan_comments") {
      const beforeHidden = Boolean(row.hidden);
      const result = await env.DB.prepare("UPDATE shared_plan_comments SET hidden = ? WHERE id = ?")
        .bind(hidden ? 1 : 0, id).run();
      if (Number(result?.meta?.changes ?? 0) === 0) return json({ error: "not_found" }, 404);
      await auditEvent(env, ctx, {
        action: hidden ? "content-hide" : "content-restore", domain, targetId: id, reason,
        before: { hidden: beforeHidden }, after: { hidden },
      });
      return json({ ok: true, domain, id, hidden });
    }
    return json({ error: "use_shared_plan_moderate" }, 400);
  } catch (error) {
    if (isMissingTable(error)) return json({ error: "content_unavailable" }, 503);
    return json({ error: "database_unavailable" }, 503);
  }
}

async function sharedPlanModerate(env, payload, ctx) {
  const denied = requireRole(ctx, ["content"]);
  if (denied) return denied;
  const id = parseId(payload.id);
  if (!id) return json({ error: "invalid_id" }, 400);
  const hidden = parseHidden(payload.hidden);
  if (hidden === null) return json({ error: "invalid_hidden" }, 400);
  const reason = String(payload.reason ?? "").trim();
  if (reason.length > 300) return json({ error: "invalid_reason" }, 400);
  const existing = await env.DB.prepare(
    "SELECT id, title, author_id FROM shared_plans WHERE id = ?",
  ).bind(id).first();
  if (!existing) return json({ error: "not_found" }, 404);
  const before = await env.DB.prepare(
    "SELECT hidden, reason FROM admin_shared_plan_moderation WHERE plan_id = ?",
  ).bind(id).first();
  const now = canonicalUtc();
  await env.DB.prepare(
    `INSERT INTO admin_shared_plan_moderation (plan_id, hidden, reason, updated_at)
     VALUES (?, ?, ?, ?)
     ON CONFLICT(plan_id) DO UPDATE SET hidden = excluded.hidden, reason = excluded.reason, updated_at = excluded.updated_at`,
  ).bind(id, hidden ? 1 : 0, reason, now).run();
  await auditEvent(env, ctx, {
    action: hidden ? "shared-plan-hide" : "shared-plan-restore", domain: "shared_plans", targetId: id,
    reason, before: { hidden: Boolean(before?.hidden), reason: before?.reason ?? "" },
    after: { hidden, reason, title: String(existing.title ?? "").slice(0, 60) },
  });
  return json({ ok: true, id, hidden, note: "客户端读路径的隐藏接入由主代理处理；本动作仅写后台审核表。" });
}

async function sharedPlanCommentModerate(env, payload, ctx) {
  const denied = requireRole(ctx, ["content"]);
  if (denied) return denied;
  const id = parseId(payload.id);
  if (!id) return json({ error: "invalid_id" }, 400);
  const hidden = parseHidden(payload.hidden);
  if (hidden === null) return json({ error: "invalid_hidden" }, 400);
  const reason = String(payload.reason ?? "").trim();
  if (reason.length > 300) return json({ error: "invalid_reason" }, 400);
  const before = await env.DB.prepare(
    "SELECT id, plan_id, hidden FROM shared_plan_comments WHERE id = ?",
  ).bind(id).first();
  if (!before) return json({ error: "not_found" }, 404);
  const result = await env.DB.prepare("UPDATE shared_plan_comments SET hidden = ? WHERE id = ?")
    .bind(hidden ? 1 : 0, id).run();
  if (Number(result?.meta?.changes ?? 0) === 0) return json({ error: "not_found" }, 404);
  await auditEvent(env, ctx, {
    action: hidden ? "shared-plan-comment-hide" : "shared-plan-comment-restore",
    domain: "shared_plan_comments", targetId: id, reason,
    before: { plan_id: String(before.plan_id), hidden: Boolean(before.hidden) },
    after: { plan_id: String(before.plan_id), hidden },
  });
  return json({ ok: true, id, hidden });
}

export const actions = {
  "content-list": async (env, payload) => listContent(env, payload),
  "content-detail": async (env, payload) => contentDetail(env, payload, false),
  "content-context": async (env, payload) => contentDetail(env, payload, true),
  "content-moderate": async (env, payload, ctx) => moderateContent(env, payload, ctx),
  "shared-plans": async (env, payload) => sharedPlans(env, payload),
  "shared-plan-detail": async (env, payload) => sharedPlanDetail(env, payload),
  "shared-plan-comments": async (env, payload) => sharedPlanComments(env, payload),
  "shared-plan-moderate": async (env, payload, ctx) => sharedPlanModerate(env, payload, ctx),
  "shared-plan-comment-moderate": async (env, payload, ctx) => sharedPlanCommentModerate(env, payload, ctx),
};
