import {
  json,
  canonicalUtc,
  parseId,
  parseHidden,
  cleanSearch,
  escapeLike,
  readPaging,
  paged,
  auditEvent,
  requireRole,
  toCsv,
} from "../admin-core.js";

const EXPORT_MAX_ROWS = 5000;
const MAX_BATCH_ITEMS = 100;
const MAX_REASON_LENGTH = 300;
const INVITE_PATTERN = /[?&#](?:code|aff|invite|invite_code)=/i;
const EXPORT_ROLES = {
  users: ["system", "readonly"],
  airports: ["airport", "system", "readonly"],
  "airport-comments": ["airport", "content", "system", "readonly"],
  sponsors: ["sponsor", "system", "readonly"],
  audit: ["system", "readonly"],
  "diagnostics-summary": ["system", "readonly"],
  content: ["content", "system", "readonly"],
};
const CATALOG_URLS = [
  "https://raw.githubusercontent.com/303562915/unicanta/master/site/airports/catalog.json",
  "https://303562915.github.io/unicanta/airports/catalog.json",
];

const DOMAIN_COLUMNS = {
  users: [
    { label: "id", key: "id" }, { label: "name", key: "name" }, { label: "model", key: "model" },
    { label: "codename", key: "codename" }, { label: "ip_region", key: "ip_region" },
    { label: "created_at", key: "created_at" }, { label: "last_seen_at", key: "last_seen_at" },
    { label: "banned", key: "banned" },
  ],
  airports: [
    { label: "id", key: "id" }, { label: "name", key: "name" }, { label: "kind", key: "kind" },
    { label: "url", key: "url" }, { label: "approved", key: "approved" },
    { label: "has_subscription", key: "has_subscription" }, { label: "created_at", key: "created_at" },
    { label: "updated_at", key: "updated_at" },
  ],
  "airport-comments": [
    { label: "id", key: "id" }, { label: "source", key: "source" }, { label: "airport_id", key: "airport_id" },
    { label: "airport_name", key: "airport_name" }, { label: "author", key: "author" },
    { label: "author_id", key: "author_id" }, { label: "body", key: "body" },
    { label: "created_at", key: "created_at" }, { label: "author_only", key: "author_only" },
    { label: "hidden", key: "hidden" },
  ],
  sponsors: [
    { label: "id", key: "id" }, { label: "owner", key: "owner" }, { label: "name", key: "name" },
    { label: "claimed_amount", key: "claimed_amount" }, { label: "confirmed_amount", key: "confirmed_amount" },
    { label: "status", key: "status" }, { label: "created_at", key: "created_at" },
    { label: "reviewed_at", key: "reviewed_at" },
  ],
  audit: [
    { label: "id", key: "id" }, { label: "action", key: "action" }, { label: "domain", key: "domain" },
    { label: "target_id", key: "target_id" }, { label: "actor", key: "actor" }, { label: "role", key: "role" },
    { label: "result", key: "result" }, { label: "reason_summary", key: "reason_summary" },
    { label: "created_at", key: "created_at" },
  ],
  "diagnostics-summary": [
    { label: "domain", key: "domain" }, { label: "stage", key: "stage" }, { label: "outcome", key: "outcome" },
    { label: "code", key: "code" }, { label: "model", key: "model" }, { label: "rom", key: "rom" },
    { label: "canta_version", key: "canta_version" }, { label: "count", key: "count" },
    { label: "first_seen", key: "first_seen" }, { label: "last_seen", key: "last_seen" },
  ],
  content: [
    { label: "id", key: "id" }, { label: "domain", key: "domain" }, { label: "title", key: "title" },
    { label: "body", key: "body" }, { label: "author", key: "author" }, { label: "author_id", key: "author_id" },
    { label: "hidden", key: "hidden" }, { label: "created_at", key: "created_at" },
  ],
};

function safeLike(value) {
  return `%${escapeLike(value)}%`;
}

function parseDateFilter(value) {
  if (value === undefined || value === null || value === "") return { value: "" };
  const ms = typeof value === "number" ? value : Date.parse(String(value));
  if (!Number.isFinite(ms)) return { error: true };
  const canonical = canonicalUtc(ms);
  return { value: canonical, upper: canonical.replace(/000Z$/, "999Z") };
}

function baseFilters(payload) {
  const q = cleanSearch(payload.q);
  const from = parseDateFilter(payload.from);
  const to = parseDateFilter(payload.to);
  if (from.error || to.error) return { error: "invalid_date_range" };
  if (from.value && to.value && from.value > to.value) return { error: "invalid_date_range" };
  return { q, like: safeLike(q), from: from.value, to: to.upper ?? to.value, status: cleanSearch(payload.status, 40).toLowerCase() };
}

function filteredQuery(domain, filters, { count = false } = {}) {
  const { q, like, from, to, status } = filters;
  switch (domain) {
    case "users": {
      const base = `SELECT u.user_id AS id, u.display_name AS name,
          coalesce(p.model, '') AS model, coalesce(p.codename, '') AS codename,
          coalesce(m.ip_region, '') AS ip_region, u.created_at, u.last_seen_at,
          CASE WHEN b.user_id IS NULL THEN 0 ELSE 1 END AS banned
        FROM identity_principal u
        LEFT JOIN identity_profile p ON p.user_id = u.user_id
        LEFT JOIN identity_device_meta m ON m.user_id = u.user_id
        LEFT JOIN identity_ban b ON b.user_id = u.user_id
       WHERE (? = '' OR u.user_id = ? OR (u.display_name || ' ' || coalesce(p.model, '') || ' ' || coalesce(p.codename, '') || ' ' || coalesce(m.ip_region, '')) LIKE ? ESCAPE '\\')
         AND (? = '' OR u.created_at >= ?) AND (? = '' OR u.created_at <= ?)
         AND (? = '' OR (? = 'banned' AND b.user_id IS NOT NULL) OR (? = 'active' AND b.user_id IS NULL))`;
      const binds = [q, q, like, from, from, to, to, status, status, status];
      return { sql: count ? `SELECT count(*) AS total FROM (${base}) rows` : `${base} ORDER BY u.created_at DESC, u.user_id DESC LIMIT ? OFFSET ?`, binds };
    }
    case "airports": {
      const base = `SELECT v.id, v.name, v.kind, v.url, v.approved, v.has_subscription,
          v.created_at, coalesce(e.updated_at, v.created_at) AS updated_at
        FROM airport_entries_visible v LEFT JOIN airport_entries e ON e.id = v.id
       WHERE (? = '' OR v.id = ? OR (v.name || ' ' || v.kind || ' ' || v.url) LIKE ? ESCAPE '\\')
         AND (? = '' OR v.created_at >= ?) AND (? = '' OR v.created_at <= ?)
         AND (? = '' OR (? = 'approved' AND v.approved = 1) OR (? = 'pending' AND v.approved = 0))`;
      const binds = [q, q, like, from, from, to, to, status, status, status];
      return { sql: count ? `SELECT count(*) AS total FROM (${base}) rows` : `${base} ORDER BY v.created_at DESC, v.id DESC LIMIT ? OFFSET ?`, binds };
    }
    case "airport-comments": {
      const base = `SELECT c.id, c.source, c.airport_id, coalesce(a.name, '') AS airport_name,
          c.author, c.author_id, c.body, c.created_at, c.author_only, c.hidden
        FROM (
          SELECT 'edge:' || c.id AS id, 'edge' AS source, c.target AS airport_id, c.author, c.author_id,
                 c.body, c.created_at,
                 CASE WHEN EXISTS (SELECT 1 FROM airport_comment_hidden_overlay o WHERE o.source_system = 'edge' AND o.source_id = c.id) THEN 1 ELSE 0 END AS author_only,
                 CASE WHEN c.deleted_at IS NULL THEN 0 ELSE 1 END AS hidden
            FROM comments c WHERE c.kind = 'airport'
          UNION ALL
          SELECT 'supabase:' || s.source_id AS id, 'supabase' AS source, s.target AS airport_id, s.author, s.author_id,
                 s.body, s.created_at,
                 CASE WHEN EXISTS (SELECT 1 FROM airport_comment_hidden_overlay o WHERE o.source_system = 'supabase' AND o.source_id = s.source_id) THEN 1 ELSE 0 END AS author_only,
                 CASE WHEN s.deleted_at IS NOT NULL OR EXISTS (SELECT 1 FROM comment_hidden_overlay o WHERE o.source_system = 'supabase' AND o.source_id = s.source_id) THEN 1 ELSE 0 END AS hidden
            FROM community_comments_shadow s WHERE s.source_system = 'supabase' AND s.kind = 'airport'
        ) c LEFT JOIN airport_entries_visible a ON a.id = c.airport_id
       WHERE (? = '' OR c.id LIKE ? ESCAPE '\\' OR c.airport_id = ? OR (coalesce(c.body, '') || ' ' || coalesce(c.author, '') || ' ' || coalesce(a.name, '')) LIKE ? ESCAPE '\\')
         AND (? = '' OR c.created_at >= ?) AND (? = '' OR c.created_at <= ?)
         AND (? = '' OR (? = 'hidden' AND c.hidden = 1) OR (? = 'visible' AND c.hidden = 0) OR (? = 'author_only' AND c.author_only = 1))`;
      const binds = [q, like, q, like, from, from, to, to, status, status, status, status];
      return { sql: count ? `SELECT count(*) AS total FROM (${base}) rows` : `${base} ORDER BY c.created_at DESC, c.id DESC LIMIT ? OFFSET ?`, binds };
    }
    case "sponsors": {
      const base = `SELECT id, owner, name, claimed_amount, confirmed_amount, status, created_at, reviewed_at
        FROM sponsor_claims
       WHERE (? = '' OR id = ? OR status = ? OR (owner || ' ' || name) LIKE ? ESCAPE '\\')
         AND (? = '' OR created_at >= ?) AND (? = '' OR created_at <= ?)
         AND (? = '' OR status = ?)`;
      const binds = [q, q, q, like, from, from, to, to, status, status];
      return { sql: count ? `SELECT count(*) AS total FROM (${base}) rows` : `${base} ORDER BY created_at DESC, id DESC LIMIT ? OFFSET ?`, binds };
    }
    case "audit": {
      const base = `SELECT id, action, domain, target_id, actor, role, result,
          substr(coalesce(reason, ''), 1, 160) AS reason_summary, created_at
        FROM admin_audit_events
       WHERE (? = '' OR action = ? OR domain = ? OR target_id = ? OR actor = ?)
         AND (? = '' OR created_at >= ?) AND (? = '' OR created_at <= ?)
         AND (? = '' OR domain = ? OR action = ? OR result = ?)`;
      const binds = [q, q, q, q, q, from, from, to, to, status, status, status, status];
      return { sql: count ? `SELECT count(*) AS total FROM (${base}) rows` : `${base} ORDER BY created_at DESC, id DESC LIMIT ? OFFSET ?`, binds };
    }
    case "diagnostics-summary": {
      const base = `WITH diagnostic_rows AS (
        SELECT 'update' AS domain, stage, outcome, code, model, rom, canta_version, received_at
          FROM update_reports
        UNION ALL
        SELECT 'crash' AS domain, 'crash' AS stage, 'reported' AS outcome, signature AS code,
               model, rom, canta_version, received_at FROM crash_reports
        UNION ALL
        SELECT 'tweak' AS domain, stage, outcome, tweak || CASE WHEN code = '' THEN '' ELSE ':' || code END AS code,
               model, rom, canta_version, received_at FROM tweak_reports
        UNION ALL
        SELECT 'operation' AS domain, kind AS stage, 'failed' AS outcome,
               kind || ':' || CAST(status AS TEXT) AS code, model, rom, canta_version, received_at
          FROM operation_failures
        UNION ALL
        SELECT 'telemetry' AS domain, 'event' AS stage, kind AS outcome, pkg AS code,
               '' AS model, rom, '' AS canta_version, received_at FROM telemetry_events
        UNION ALL
        SELECT 'battery' AS domain, 'battery' AS stage, 'reported' AS outcome,
               system_version AS code, phone_brand AS model, '' AS rom, '' AS canta_version, created_at AS received_at
          FROM battery_reports
        UNION ALL
        SELECT 'challenge' AS domain, 'challenge' AS stage,
               CASE WHEN used_at IS NULL THEN 'open' ELSE 'used' END AS outcome,
               '' AS code, '' AS model, '' AS rom, '' AS canta_version, created_at AS received_at
          FROM telemetry_challenges
      )
      SELECT domain, stage, outcome, code, model, rom, canta_version,
             count(*) AS count, min(received_at) AS first_seen, max(received_at) AS last_seen
        FROM diagnostic_rows
       WHERE (? = '' OR domain = ? OR stage = ? OR outcome = ? OR code = ?
              OR model LIKE ? ESCAPE '\\' OR rom LIKE ? ESCAPE '\\' OR canta_version LIKE ? ESCAPE '\\')
         AND (? = '' OR received_at >= ?) AND (? = '' OR received_at <= ?)
         AND (? = '' OR domain = ? OR outcome = ? OR stage = ? OR code = ?)
       GROUP BY domain, stage, outcome, code, model, rom, canta_version`;
      const binds = [q, q, q, q, q, like, like, like, from, from, to, to, status, status, status, status, status];
      return { sql: count ? `SELECT count(*) AS total FROM (${base}) rows` : `${base} ORDER BY count DESC, domain ASC, code ASC LIMIT ? OFFSET ?`, binds };
    }
    default:
      return null;
  }
}

function contentQuery(filters, count = false, contentDomain = "all") {
  const { q, like, from, to, status } = filters;
  const base = `SELECT id, domain, title, body, author, author_id, hidden, created_at
    FROM (
      SELECT c.id, 'comments' AS domain, '' AS title, c.body, c.author, c.author_id,
             CASE WHEN c.deleted_at IS NULL THEN 0 ELSE 1 END AS hidden, c.created_at,
             c.body || ' ' || c.author || ' ' || c.target AS search_text
        FROM comments c WHERE c.kind <> 'airport'
      UNION ALL
      SELECT s.source_id AS id, 'comments' AS domain, '' AS title, s.body, s.author, s.author_id,
             CASE WHEN s.deleted_at IS NOT NULL OR EXISTS (SELECT 1 FROM comment_hidden_overlay o WHERE o.source_system = 'supabase' AND o.source_id = s.source_id) THEN 1 ELSE 0 END AS hidden,
             s.created_at, coalesce(s.body, '') || ' ' || coalesce(s.author, '') || ' ' || coalesce(s.target, '') AS search_text
        FROM community_comments_shadow s WHERE s.source_system = 'supabase' AND coalesce(s.kind, '') <> 'airport'
      UNION ALL
      SELECT p.id, 'posts' AS domain, p.title, p.body, p.author, p.author_id,
             CASE WHEN EXISTS (SELECT 1 FROM content_deletions d WHERE d.kind = 'post' AND d.id = p.id) THEN 1 ELSE 0 END AS hidden,
             p.created_at, p.title || ' ' || p.body || ' ' || p.author AS search_text
        FROM community_posts p
      UNION ALL
      SELECT p.id, 'posts' AS domain, p.title, p.body, p.author, p.author_id,
             CASE WHEN EXISTS (SELECT 1 FROM content_deletions d WHERE d.kind = 'post' AND d.id = p.id) THEN 1 ELSE 0 END AS hidden,
             p.created_at, p.title || ' ' || p.body || ' ' || p.author AS search_text
        FROM posts_snapshot p
      UNION ALL
      SELECT p.id, 'post_comments' AS domain, '' AS title, p.body, p.author, p.author_id,
             CASE WHEN EXISTS (SELECT 1 FROM content_deletions d WHERE d.kind = 'post_comment' AND d.id = p.id) THEN 1 ELSE 0 END AS hidden,
             p.created_at, p.body || ' ' || p.author AS search_text
        FROM post_comments p
      UNION ALL
      SELECT p.id, 'post_comments' AS domain, '' AS title, p.body, p.author, p.author_id,
             CASE WHEN EXISTS (SELECT 1 FROM content_deletions d WHERE d.kind = 'post_comment' AND d.id = p.id) THEN 1 ELSE 0 END AS hidden,
             p.created_at, p.body || ' ' || p.author AS search_text
        FROM post_comments_snapshot p
      UNION ALL
      SELECT p.id, 'plans' AS domain, p.title, p.note AS body, p.owner AS author, p.owner AS author_id,
             CASE WHEN EXISTS (SELECT 1 FROM content_deletions d WHERE d.kind = 'plan' AND d.id = p.id) THEN 1 ELSE 0 END AS hidden,
             p.created_at, p.title || ' ' || p.note || ' ' || p.owner AS search_text
        FROM plans p
      UNION ALL
      SELECT p.id, 'plans' AS domain, p.title, p.note AS body, p.owner_name AS author, p.owner AS author_id,
             CASE WHEN EXISTS (SELECT 1 FROM content_deletions d WHERE d.kind = 'plan' AND d.id = p.id) THEN 1 ELSE 0 END AS hidden,
             p.created_at, p.title || ' ' || p.note || ' ' || p.owner_name AS search_text
        FROM plans_snapshot p
      UNION ALL
      SELECT c.id, 'shared_plan_comments' AS domain, '' AS title, c.body, c.author, c.author_id,
             c.hidden, c.created_at, c.body || ' ' || c.author AS search_text
        FROM shared_plan_comments c
    ) all_content
   WHERE (? = 'all' OR domain = ?)
     AND (? = '' OR id = ? OR domain = ? OR search_text LIKE ? ESCAPE '\\')
     AND (? = '' OR created_at >= ?) AND (? = '' OR created_at <= ?)
     AND (? = '' OR (? = 'hidden' AND hidden = 1) OR (? = 'visible' AND hidden = 0))`;
  const binds = [contentDomain, contentDomain, q, q, q, like, from, from, to, to, status, status, status];
  return {
    sql: count ? `SELECT count(*) AS total FROM (${base}) rows` : `${base} ORDER BY created_at DESC, id DESC LIMIT ? OFFSET ?`,
    binds,
  };
}

function exportColumns(domain) {
  return DOMAIN_COLUMNS[domain]?.map((column) => ({ label: column.label, get: (row) => row[column.key] })) ?? [];
}

function attachmentResponse(domain, format, rows) {
  const stamp = canonicalUtc().replace(/[^0-9]/g, "").slice(0, 17);
  const filename = `unicanta-${domain}-${stamp}.${format}`;
  const headers = {
    "Cache-Control": "no-store",
    "X-Content-Type-Options": "nosniff",
    "Content-Disposition": `attachment; filename="${filename}"`,
  };
  if (format === "csv") {
    headers["Content-Type"] = "text/csv; charset=utf-8";
    return new Response(toCsv(rows, exportColumns(domain)), { status: 200, headers });
  }
  headers["Content-Type"] = "application/json; charset=utf-8";
  return new Response(JSON.stringify({ domain, count: rows.length, items: rows }), { status: 200, headers });
}

// D1 的 SQLite 对复合 SELECT（UNION ALL）有项数上限，导出的跨表合并改为分域查询后在 JS 中汇总。
const CONTENT_EXPORT_SQL = {
  comments: `SELECT id, 'comments' AS domain, '' AS title, body, author, author_id, hidden, created_at, search_text FROM (
      SELECT c.id, c.body, c.author, c.author_id,
             CASE WHEN c.deleted_at IS NULL THEN 0 ELSE 1 END AS hidden,
             c.created_at,
             coalesce(c.body, '') || ' ' || coalesce(c.author, '') || ' ' || coalesce(c.target, '') AS search_text
        FROM comments c WHERE c.kind <> 'airport'
      UNION ALL
      SELECT s.source_id AS id, s.body, s.author, s.author_id,
             CASE WHEN s.deleted_at IS NOT NULL OR EXISTS (
               SELECT 1 FROM comment_hidden_overlay o
                WHERE o.source_system = 'supabase' AND o.source_id = s.source_id
             ) THEN 1 ELSE 0 END AS hidden,
             s.created_at,
             coalesce(s.body, '') || ' ' || coalesce(s.author, '') || ' ' || coalesce(s.target, '') AS search_text
        FROM community_comments_shadow s
       WHERE s.source_system = 'supabase' AND coalesce(s.kind, '') <> 'airport'
    ) all_content`,
  posts: `SELECT id, 'posts' AS domain, title, body, author, author_id, hidden, created_at, search_text FROM (
      SELECT p.id, p.title, p.body, p.author, p.author_id,
             CASE WHEN EXISTS (SELECT 1 FROM content_deletions d WHERE d.kind = 'post' AND d.id = p.id) THEN 1 ELSE 0 END AS hidden,
             p.created_at, p.title || ' ' || p.body || ' ' || p.author AS search_text
        FROM community_posts p
      UNION ALL
      SELECT p.id, p.title, p.body, p.author, p.author_id,
             CASE WHEN EXISTS (SELECT 1 FROM content_deletions d WHERE d.kind = 'post' AND d.id = p.id) THEN 1 ELSE 0 END AS hidden,
             p.created_at, p.title || ' ' || p.body || ' ' || p.author AS search_text
        FROM posts_snapshot p
    ) all_content`,
  post_comments: `SELECT id, 'post_comments' AS domain, '' AS title, body, author, author_id, hidden, created_at, search_text FROM (
      SELECT p.id, p.body, p.author, p.author_id,
             CASE WHEN EXISTS (SELECT 1 FROM content_deletions d WHERE d.kind = 'post_comment' AND d.id = p.id) THEN 1 ELSE 0 END AS hidden,
             p.created_at, p.body || ' ' || p.author AS search_text
        FROM post_comments p
      UNION ALL
      SELECT p.id, p.body, p.author, p.author_id,
             CASE WHEN EXISTS (SELECT 1 FROM content_deletions d WHERE d.kind = 'post_comment' AND d.id = p.id) THEN 1 ELSE 0 END AS hidden,
             p.created_at, p.body || ' ' || p.author AS search_text
        FROM post_comments_snapshot p
    ) all_content`,
  plans: `SELECT id, 'plans' AS domain, title, note AS body, author, author_id, hidden, created_at, search_text FROM (
      SELECT p.id, p.title, p.note, p.owner AS author, p.owner AS author_id,
             CASE WHEN EXISTS (SELECT 1 FROM content_deletions d WHERE d.kind = 'plan' AND d.id = p.id) THEN 1 ELSE 0 END AS hidden,
             p.created_at, p.title || ' ' || p.note || ' ' || p.owner AS search_text
        FROM plans p
      UNION ALL
      SELECT p.id, p.title, p.note, p.owner_name AS author, p.owner AS author_id,
             CASE WHEN EXISTS (SELECT 1 FROM content_deletions d WHERE d.kind = 'plan' AND d.id = p.id) THEN 1 ELSE 0 END AS hidden,
             p.created_at, p.title || ' ' || p.note || ' ' || p.owner_name AS search_text
        FROM plans_snapshot p
    ) all_content`,
  shared_plan_comments: `SELECT id, 'shared_plan_comments' AS domain, '' AS title, body, author, author_id, hidden, created_at, search_text FROM (
      SELECT c.id, c.body, c.author, c.author_id, c.hidden, c.created_at, c.body || ' ' || c.author AS search_text
        FROM shared_plan_comments c
    ) all_content`,
};
const CONTENT_EXPORT_DOMAINS = Object.keys(CONTENT_EXPORT_SQL);
function contentExportBinds(filters) {
  return [filters.q, filters.q, filters.like, filters.from, filters.from, filters.to, filters.to, filters.status, filters.status, filters.status];
}
async function contentExportRows(env, filters, contentDomain) {
  const normalized = { ...filters, status: filters.status === "all" ? "" : filters.status };
  const domains = contentDomain === "all" ? CONTENT_EXPORT_DOMAINS : [contentDomain];
  const where = ` WHERE (? = '' OR id = ? OR search_text LIKE ? ESCAPE '\\')
      AND (? = '' OR created_at >= ?) AND (? = '' OR created_at <= ?)
      AND (? = '' OR (? = 'hidden' AND hidden = 1) OR (? = 'visible' AND hidden = 0))`;
  const binds = contentExportBinds(normalized);
  const queries = domains.map((domain) => `${CONTENT_EXPORT_SQL[domain]}${where}`);
  let total = 0;
  for (const sql of queries) {
    const row = await env.DB.prepare(`SELECT count(*) AS total FROM (${sql}) count_rows`).bind(...binds).first();
    total += Number(row?.total ?? 0);
    if (total > EXPORT_MAX_ROWS) return { tooLarge: true, rowCount: total };
  }
  const rows = [];
  for (const sql of queries) {
    const result = await env.DB.prepare(`${sql} ORDER BY created_at DESC, id DESC LIMIT ? OFFSET ?`).bind(...binds, EXPORT_MAX_ROWS + 1, 0).all();
    rows.push(...(result.results ?? []));
  }
  rows.sort((a, b) => {
    const left = String(a.created_at ?? ""), right = String(b.created_at ?? "");
    if (left !== right) return left < right ? 1 : -1;
    const aId = String(a.id ?? ""), bId = String(b.id ?? "");
    return aId === bId ? 0 : aId < bId ? 1 : -1;
  });
  if (rows.length > EXPORT_MAX_ROWS) return { tooLarge: true, rowCount: rows.length };
  return { rows };
}

const DIAGNOSTIC_EXPORT_SOURCES = [
  "SELECT 'update' AS domain, stage, outcome, code, model, rom, canta_version, received_at FROM update_reports",
  "SELECT 'crash' AS domain, 'crash' AS stage, 'reported' AS outcome, signature AS code, model, rom, canta_version, received_at FROM crash_reports",
  "SELECT 'tweak' AS domain, stage, outcome, tweak || CASE WHEN code = '' THEN '' ELSE ':' || code END AS code, model, rom, canta_version, received_at FROM tweak_reports",
  "SELECT 'operation' AS domain, kind AS stage, 'failed' AS outcome, kind || ':' || CAST(status AS TEXT) AS code, model, rom, canta_version, received_at FROM operation_failures",
  "SELECT 'telemetry' AS domain, 'event' AS stage, kind AS outcome, pkg AS code, '' AS model, rom, '' AS canta_version, received_at FROM telemetry_events",
  "SELECT 'battery' AS domain, 'battery' AS stage, 'reported' AS outcome, system_version AS code, phone_brand AS model, '' AS rom, '' AS canta_version, created_at AS received_at FROM battery_reports",
  "SELECT 'challenge' AS domain, 'challenge' AS stage, CASE WHEN used_at IS NULL THEN 'open' ELSE 'used' END AS outcome, '' AS code, '' AS model, '' AS rom, '' AS canta_version, created_at AS received_at FROM telemetry_challenges",
];
async function diagnosticsSummaryRows(env, filters) {
  const normalized = { ...filters, status: filters.status === "all" ? "" : filters.status };
  const where = ` WHERE (? = '' OR domain = ? OR stage = ? OR outcome = ? OR code = ?
      OR model LIKE ? ESCAPE '\\' OR rom LIKE ? ESCAPE '\\' OR canta_version LIKE ? ESCAPE '\\')
    AND (? = '' OR received_at >= ?) AND (? = '' OR received_at <= ?)
    AND (? = '' OR domain = ? OR outcome = ? OR stage = ? OR code = ?)
    GROUP BY domain, stage, outcome, code, model, rom, canta_version`;
  const binds = [normalized.q, normalized.q, normalized.q, normalized.q, normalized.q,
    normalized.like, normalized.like, normalized.like,
    normalized.from, normalized.from, normalized.to, normalized.to,
    normalized.status, normalized.status, normalized.status, normalized.status, normalized.status];
  const rows = [];
  for (const source of DIAGNOSTIC_EXPORT_SOURCES) {
    const sql = `SELECT domain, stage, outcome, code, model, rom, canta_version,
        count(*) AS count, min(received_at) AS first_seen, max(received_at) AS last_seen
      FROM (${source}) r${where} LIMIT ?`;
    const result = await env.DB.prepare(sql).bind(...binds, EXPORT_MAX_ROWS + 1).all();
    rows.push(...(result.results ?? []));
    if (rows.length > EXPORT_MAX_ROWS) return { tooLarge: true, rowCount: rows.length };
  }
  rows.sort((a, b) => {
    const countDiff = Number(b.count ?? 0) - Number(a.count ?? 0);
    if (countDiff !== 0) return countDiff;
    const domainDiff = String(a.domain ?? "").localeCompare(String(b.domain ?? ""));
    if (domainDiff !== 0) return domainDiff;
    return String(a.code ?? "").localeCompare(String(b.code ?? ""));
  });
  return { rows };
}

async function exportRows(env, payload, ctx) {
  const domain = String(payload.domain ?? "").trim().toLowerCase();
  const format = String(payload.format ?? "").trim().toLowerCase();
  const contentDomain = domain === "content" ? String(payload.content_domain ?? payload.subdomain ?? "all").trim().toLowerCase() : "";
  if (!DOMAIN_COLUMNS[domain] || !["csv", "json"].includes(format) || (domain === "content" && contentDomain !== "all" && !["comments", "posts", "post_comments", "plans", "shared_plan_comments"].includes(contentDomain))) {
    return json({ error: "invalid_export_request" }, 400);
  }
  const denied = requireRole(ctx, EXPORT_ROLES[domain]);
  if (denied) return denied;
  const filters = baseFilters(payload);
  if (filters.error) return json({ error: filters.error }, 400);
  let rows;
  if (domain === "content" || domain === "diagnostics-summary") {
    const result = domain === "content"
      ? await contentExportRows(env, filters, contentDomain)
      : await diagnosticsSummaryRows(env, filters);
    if (result.tooLarge) {
      await auditEvent(env, ctx, {
        action: "tools-export", domain, targetId: "", result: "failed",
        detail: `format=${format}; row_count=${result.rowCount}; too_many_rows=true; filter_q=${filters.q.slice(0, 40)}; status=${filters.status}`,
      });
      return json({ error: "export_too_large", row_count: result.rowCount, max_rows: EXPORT_MAX_ROWS, message: "请缩小筛选条件后重试" }, 413);
    }
    rows = result.rows;
  } else {
    const query = filteredQuery(domain, filters, { count: true });
    if (!query) return json({ error: "unsupported_domain" }, 400);
    const countRow = await env.DB.prepare(query.sql).bind(...query.binds).first();
    const rowCount = Number(countRow?.total ?? 0);
    if (rowCount > EXPORT_MAX_ROWS) {
      await auditEvent(env, ctx, {
        action: "tools-export", domain, targetId: "", result: "failed",
        detail: `format=${format}; row_count=${rowCount}; too_many_rows=true; filter_q=${filters.q.slice(0, 40)}; status=${filters.status}`,
      });
      return json({ error: "export_too_large", row_count: rowCount, max_rows: EXPORT_MAX_ROWS, message: "请缩小筛选条件后重试" }, 413);
    }
    const dataQuery = filteredQuery(domain, filters, { count: false });
    const dataResult = await env.DB.prepare(dataQuery.sql).bind(...dataQuery.binds, EXPORT_MAX_ROWS + 1, 0).all();
    rows = dataResult.results ?? [];
    if (rows.length > EXPORT_MAX_ROWS) {
      await auditEvent(env, ctx, {
        action: "tools-export", domain, targetId: "", result: "failed",
        detail: `format=${format}; row_count=over_limit; filter_q=${filters.q.slice(0, 40)}; status=${filters.status}`,
      });
      return json({ error: "export_too_large", max_rows: EXPORT_MAX_ROWS, message: "请缩小筛选条件后重试" }, 413);
    }
  }
  const safeRows = domain === "content"
    ? rows.map((row) => ({ ...row, body: String(row.body ?? "").slice(0, 200) }))
    : domain === "audit"
      ? rows.map((row) => ({ ...row, reason_summary: String(row.reason_summary ?? "").slice(0, 160) }))
      : rows;
  await auditEvent(env, ctx, {
    action: "tools-export", domain, targetId: "", result: "ok",
    detail: `format=${format}; row_count=${safeRows.length}; filter_q=${filters.q.slice(0, 40)}; status=${filters.status}; from=${filters.from}; to=${filters.to}${contentDomain ? `; content_domain=${contentDomain}` : ""}`,
  });
  return attachmentResponse(domain, format, safeRows);
}

async function contentCurrent(env, domain, id) {
  if (domain === "comments") {
    const local = await env.DB.prepare("SELECT id, deleted_at FROM comments WHERE id = ?").bind(id).first();
    if (local) return { found: true, current: { hidden: local.deleted_at !== null }, source: "local" };
    const shadow = await env.DB.prepare(
      `SELECT s.source_id, s.deleted_at,
              EXISTS (SELECT 1 FROM comment_hidden_overlay o WHERE o.source_system = 'supabase' AND o.source_id = s.source_id) AS overlaid
         FROM community_comments_shadow s WHERE s.source_system = 'supabase' AND s.source_id = ?`,
    ).bind(id).first();
    return shadow ? { found: true, current: { hidden: shadow.deleted_at !== null || Number(shadow.overlaid) === 1 }, source: "shadow" } : { found: false, current: null };
  }
  if (domain === "posts" || domain === "post_comments" || domain === "plans") {
    const config = domain === "posts"
      ? { local: "community_posts", snapshot: "posts_snapshot", kind: "post" }
      : domain === "post_comments"
        ? { local: "post_comments", snapshot: "post_comments_snapshot", kind: "post_comment" }
        : { local: "plans", snapshot: "plans_snapshot", kind: "plan" };
    const row = await env.DB.prepare(
      `SELECT id FROM ${config.local} WHERE id = ? UNION ALL SELECT id FROM ${config.snapshot} WHERE id = ? LIMIT 1`,
    ).bind(id, id).first();
    if (!row) return { found: false, current: null };
    const deletion = await env.DB.prepare("SELECT id FROM content_deletions WHERE kind = ? AND id = ?").bind(config.kind, id).first();
    return { found: true, current: { hidden: Boolean(deletion) }, kind: config.kind };
  }
  if (domain === "shared_plan_comments") {
    const row = await env.DB.prepare("SELECT id, hidden FROM shared_plan_comments WHERE id = ?").bind(id).first();
    return row ? { found: true, current: { hidden: Number(row.hidden) === 1 } } : { found: false, current: null };
  }
  return { found: false, current: null };
}

async function sharedPlanCurrent(env, id) {
  const row = await env.DB.prepare(
    `SELECT s.id, coalesce(m.hidden, 0) AS hidden
       FROM shared_plans s LEFT JOIN admin_shared_plan_moderation m ON m.plan_id = s.id
      WHERE s.id = ?`,
  ).bind(id).first();
  return row ? { found: true, current: { hidden: Number(row.hidden) === 1 } } : { found: false, current: null };
}

async function airportCurrent(env, id) {
  const row = await env.DB.prepare("SELECT id, approved FROM airport_entries_visible WHERE id = ?").bind(id).first();
  return row ? { found: true, current: { approved: Number(row.approved) === 1 } } : { found: false, current: null };
}

function normalizeBatchItems(raw) {
  if (!Array.isArray(raw) || raw.length === 0 || raw.length > MAX_BATCH_ITEMS) return null;
  const items = [];
  for (const entry of raw) {
    if (!entry || typeof entry !== "object" || Array.isArray(entry)) return null;
    const domain = String(entry.domain ?? "").trim().toLowerCase();
    const id = parseId(entry.id);
    if (!id) return null;
    items.push({ domain, id });
  }
  return items;
}

function validBatchAction(action, domain) {
  if (action === "content-hide" || action === "content-restore") {
    return ["comments", "posts", "post_comments", "plans", "shared_plan_comments"].includes(domain);
  }
  if (action === "shared-plan-hide" || action === "shared-plan-restore") return domain === "shared_plans";
  if (action === "airport-approve" || action === "airport-unapprove") return domain === "airports";
  return false;
}

async function getBatchState(env, action, domain, id) {
  if (action.startsWith("shared-plan-")) return sharedPlanCurrent(env, id);
  if (action.startsWith("airport-")) return airportCurrent(env, id);
  return contentCurrent(env, domain, id);
}

async function batchPreview(env, payload) {
  const action = String(payload.action ?? "").trim();
  const rawItems = normalizeBatchItems(payload.items);
  if (!rawItems) return json({ error: "invalid_items" }, 400);
  if (![
    "content-hide", "content-restore", "shared-plan-hide", "shared-plan-restore", "airport-approve", "airport-unapprove",
  ].includes(action)) return json({ error: "invalid_action" }, 400);
  const items = [];
  for (const item of rawItems) {
    if (!validBatchAction(action, item.domain)) {
      items.push({ ...item, found: false, current: null, will_change: false, error: "invalid_domain" });
      continue;
    }
    try {
      const state = await getBatchState(env, action, item.domain, item.id);
      const target = action.endsWith("restore") || action.endsWith("unapprove") ? false : true;
      const currentValue = state.current ? ("hidden" in state.current ? state.current.hidden : state.current.approved) : null;
      items.push({ ...item, found: state.found, current: state.current, will_change: state.found && currentValue !== target });
    } catch {
      items.push({ ...item, found: false, current: null, will_change: false, error: "lookup_failed" });
    }
  }
  return json({
    ok: true,
    action,
    items,
    counts: {
      total: items.length,
      found: items.filter((item) => item.found).length,
      will_change: items.filter((item) => item.will_change).length,
    },
  });
}

async function setContentHidden(env, domain, id, hidden, now) {
  if (domain === "comments") {
    const local = await env.DB.prepare("SELECT id FROM comments WHERE id = ?").bind(id).first();
    if (local) {
      const result = await env.DB.prepare("UPDATE comments SET deleted_at = ? WHERE id = ?")
        .bind(hidden ? now : null, id).run();
      return Number(result?.meta?.changes ?? 0) === 1;
    }
    const shadow = await env.DB.prepare(
      "SELECT source_id FROM community_comments_shadow WHERE source_system = 'supabase' AND source_id = ?",
    ).bind(id).first();
    if (!shadow) return false;
    if (hidden) {
      await env.DB.prepare(
        `INSERT INTO comment_hidden_overlay (source_system, source_id, owner_id, created_at)
         VALUES ('supabase', ?, 'admin', ?) ON CONFLICT(source_system, source_id) DO NOTHING`,
      ).bind(id, now).run();
    } else {
      await env.DB.prepare("DELETE FROM comment_hidden_overlay WHERE source_system = 'supabase' AND source_id = ?").bind(id).run();
    }
    return true;
  }
  if (domain === "shared_plan_comments") {
    const result = await env.DB.prepare("UPDATE shared_plan_comments SET hidden = ? WHERE id = ?")
      .bind(hidden ? 1 : 0, id).run();
    return Number(result?.meta?.changes ?? 0) === 1;
  }
  const config = domain === "posts"
    ? { local: "community_posts", snapshot: "posts_snapshot", kind: "post" }
    : domain === "post_comments"
      ? { local: "post_comments", snapshot: "post_comments_snapshot", kind: "post_comment" }
      : { local: "plans", snapshot: "plans_snapshot", kind: "plan" };
  const exists = await env.DB.prepare(
    `SELECT id FROM ${config.local} WHERE id = ? UNION ALL SELECT id FROM ${config.snapshot} WHERE id = ? LIMIT 1`,
  ).bind(id, id).first();
  if (!exists) return false;
  if (hidden) {
    await env.DB.prepare(
      `INSERT INTO content_deletions (kind, id, author_id, created_at)
       VALUES (?, ?, 'admin', ?) ON CONFLICT(kind, id) DO NOTHING`,
    ).bind(config.kind, id, now).run();
  } else {
    await env.DB.prepare("DELETE FROM content_deletions WHERE kind = ? AND id = ?").bind(config.kind, id).run();
  }
  return true;
}

async function setBatchAction(env, action, domain, id, now, reason) {
  if (action.startsWith("airport-")) {
    const exists = await airportCurrent(env, id);
    if (!exists.found) return { ok: false, error: "not_found" };
    const approved = action === "airport-approve";
    await env.DB.prepare(
      `INSERT INTO airport_admin_approval (entry_id, approved, updated_at) VALUES (?, ?, ?)
       ON CONFLICT(entry_id) DO UPDATE SET approved = excluded.approved, updated_at = excluded.updated_at`,
    ).bind(id, approved ? 1 : 0, now).run();
    return { ok: true, approved };
  }
  if (action.startsWith("shared-plan-")) {
    const exists = await sharedPlanCurrent(env, id);
    if (!exists.found) return { ok: false, error: "not_found" };
    const hidden = action === "shared-plan-hide";
    await env.DB.prepare(
      `INSERT INTO admin_shared_plan_moderation (plan_id, hidden, reason, updated_at) VALUES (?, ?, ?, ?)
       ON CONFLICT(plan_id) DO UPDATE SET hidden = excluded.hidden, reason = excluded.reason, updated_at = excluded.updated_at`,
    ).bind(id, hidden ? 1 : 0, reason, now).run();
    return { ok: true, hidden };
  }
  const hidden = action === "content-hide";
  const changed = await setContentHidden(env, domain, id, hidden, now);
  return changed ? { ok: true, hidden } : { ok: false, error: "not_found" };
}

async function batchExecute(env, payload, ctx) {
  const denied = requireRole(ctx, ["system"]);
  if (denied) return denied;
  const action = String(payload.action ?? "").trim();
  const rawItems = normalizeBatchItems(payload.items);
  if (!rawItems) return json({ error: "invalid_items" }, 400);
  if (!["content-hide", "content-restore", "shared-plan-hide", "shared-plan-restore", "airport-approve", "airport-unapprove"].includes(action)) {
    return json({ error: "invalid_action" }, 400);
  }
  const reason = typeof payload.reason === "string" ? payload.reason.trim() : "";
  if (!reason || reason.length > MAX_REASON_LENGTH) return json({ error: "invalid_reason" }, 400);
  const now = canonicalUtc();
  const results = [];
  for (const item of rawItems) {
    if (!validBatchAction(action, item.domain)) {
      results.push({ ...item, ok: false, error: "invalid_domain" });
      continue;
    }
    try {
      const result = await setBatchAction(env, action, item.domain, item.id, now, reason);
      results.push({ ...item, ...result });
    } catch {
      results.push({ ...item, ok: false, error: "operation_failed" });
    }
  }
  const succeeded = results.filter((item) => item.ok).length;
  const failed = results.length - succeeded;
  const resultStatus = failed === 0 ? "ok" : "partial";
  await auditEvent(env, ctx, {
    action: "tools-batch", domain: "batch", targetId: action, result: resultStatus,
    detail: `action=${action}; total=${results.length}; succeeded=${succeeded}; failed=${failed}; reason=${reason.slice(0, 220)}`,
  });
  return json({ ok: failed === 0, action, results, counts: { total: results.length, succeeded, failed } });
}

async function fetchAirportCatalog() {
  for (const url of CATALOG_URLS) {
    try {
      const response = await fetch(url, { cf: { cacheTtl: 300 } });
      if (!response.ok) continue;
      const body = await response.json();
      if (!Array.isArray(body?.entries)) continue;
      return body.entries;
    } catch {
      // Continue to the second public source.
    }
  }
  return null;
}

async function rows(env, sql, binds = []) {
  const result = await env.DB.prepare(sql).bind(...binds).all();
  return result.results ?? [];
}

async function qualityCheck(checks, env, definition) {
  try {
    const result = await env.DB.prepare(definition.sql).bind(...(definition.binds ?? [])).all();
    const list = result.results ?? [];
    const countRow = await env.DB.prepare(definition.countSql ?? `SELECT count(*) AS count FROM (${definition.sql}) quality_rows`)
      .bind(...(definition.binds ?? [])).first();
    checks.push({
      key: definition.key,
      label: definition.label,
      count: Number(countRow?.count ?? list.length),
      items: list.slice(0, 20).map((item) => definition.map ? definition.map(item) : item),
      severity: definition.severity ?? "warning",
      ...(definition.note ? { note: definition.note } : {}),
    });
  } catch {
    checks.push({ key: definition.key, label: definition.label, count: null, items: [], severity: definition.severity ?? "warning", error: "query_failed" });
  }
}

async function qualityAirports(env) {
  const catalogEntries = await fetchAirportCatalog();
  const catalogAvailable = Array.isArray(catalogEntries);
  const catalogSignup = new Map();
  if (catalogAvailable) {
    for (const entry of catalogEntries) {
      const name = String(entry?.name ?? "").trim().toLocaleLowerCase();
      const signupUrl = String(entry?.signupUrl ?? "").trim();
      if (name && signupUrl) catalogSignup.set(name, signupUrl);
    }
  }
  const airportRows = await rows(env,
    "SELECT v.id, v.name, v.url FROM airport_entries_visible v ORDER BY v.name ASC, v.id ASC");
  const missing = airportRows.filter((item) => {
    const url = String(item.url ?? "").trim();
    if (INVITE_PATTERN.test(url)) return false;
    if (!catalogAvailable) return true;
    return !catalogSignup.has(String(item.name ?? "").trim().toLocaleLowerCase());
  });
  return {
    key: "airport_missing_invite",
    label: "机场缺少邀请注册链接",
    count: missing.length,
    items: missing.slice(0, 20).map((item) => ({ id: String(item.id), name: item.name, url_present: Boolean(String(item.url ?? "").trim()) })),
    severity: "warning",
    note: catalogAvailable
      ? "按 D1 URL 与 site/airports/catalog.json 的同名 signupUrl 检查；机场链接可能因同步冲突而偏差。"
      : "目录抓取不可用，按 D1 url 字段判断；仅将含 code=/aff=/invite=/invite_code= 或 /i/ 的 URL 视为邀请链接。",
  };
}

async function toolsQuality(env) {
  const checks = [];
  try {
    checks.push(await qualityAirports(env));
  } catch {
    checks.push({ key: "airport_missing_invite", label: "机场缺少邀请注册链接", count: null, items: [], severity: "warning", error: "query_failed" });
  }
  const definitions = [
    {
      key: "airport_duplicate_name", label: "重复机场名称", severity: "warning",
      sql: `SELECT lower(trim(name)) AS normalized_name, count(*) AS duplicate_count, group_concat(id, ',') AS ids
              FROM airport_entries_visible GROUP BY lower(trim(name)) HAVING count(*) > 1
              ORDER BY duplicate_count DESC, normalized_name ASC LIMIT 20`,
      countSql: `SELECT count(*) AS count FROM (SELECT 1 FROM airport_entries_visible GROUP BY lower(trim(name)) HAVING count(*) > 1) duplicate_names`,
      map: (row) => ({ name: row.normalized_name, count: Number(row.duplicate_count), ids: String(row.ids ?? "").split(",").slice(0, 20) }),
    },
    {
      key: "airport_duplicate_url", label: "重复机场 URL", severity: "warning",
      sql: `SELECT lower(trim(url)) AS normalized_url, count(*) AS duplicate_count, group_concat(id, ',') AS ids
              FROM airport_entries_visible WHERE trim(url) <> ''
             GROUP BY lower(trim(url)) HAVING count(*) > 1
             ORDER BY duplicate_count DESC, normalized_url ASC LIMIT 20`,
      countSql: `SELECT count(*) AS count FROM (SELECT 1 FROM airport_entries_visible WHERE trim(url) <> '' GROUP BY lower(trim(url)) HAVING count(*) > 1) duplicate_urls`,
      map: (row) => ({ url: String(row.normalized_url).slice(0, 240), count: Number(row.duplicate_count), ids: String(row.ids ?? "").split(",").slice(0, 20) }),
    },
    {
      key: "airport_orphan_votes_ratings", label: "孤立机场投票/评分", severity: "warning",
      sql: `SELECT 'vote' AS kind, v.entry_id AS id FROM airport_votes v
             WHERE NOT EXISTS (SELECT 1 FROM airport_entries e WHERE e.id = v.entry_id)
               AND NOT EXISTS (SELECT 1 FROM airport_entries_snapshot s WHERE s.id = v.entry_id)
             UNION ALL
             SELECT 'rating' AS kind, r.entry_id AS id FROM airport_ratings r
             WHERE NOT EXISTS (SELECT 1 FROM airport_entries e WHERE e.id = r.entry_id)
               AND NOT EXISTS (SELECT 1 FROM airport_entries_snapshot s WHERE s.id = r.entry_id)
             ORDER BY kind, id LIMIT 20`,
      countSql: `SELECT count(*) AS count FROM (
          SELECT v.entry_id FROM airport_votes v WHERE NOT EXISTS (SELECT 1 FROM airport_entries e WHERE e.id = v.entry_id) AND NOT EXISTS (SELECT 1 FROM airport_entries_snapshot s WHERE s.id = v.entry_id)
          UNION ALL SELECT r.entry_id FROM airport_ratings r WHERE NOT EXISTS (SELECT 1 FROM airport_entries e WHERE e.id = r.entry_id) AND NOT EXISTS (SELECT 1 FROM airport_entries_snapshot s WHERE s.id = r.entry_id)
        ) orphan_airport_rows`,
      map: (row) => ({ kind: row.kind, id: String(row.id) }),
    },
    {
      key: "plan_orphan_votes", label: "孤立方案投票", severity: "warning",
      sql: `SELECT v.plan_id AS id, count(*) AS votes FROM plan_votes v
             WHERE NOT EXISTS (SELECT 1 FROM plans p WHERE p.id = v.plan_id)
               AND NOT EXISTS (SELECT 1 FROM plans_snapshot s WHERE s.id = v.plan_id)
             GROUP BY v.plan_id ORDER BY votes DESC, v.plan_id ASC LIMIT 20`,
      countSql: `SELECT count(*) AS count FROM (SELECT v.plan_id FROM plan_votes v WHERE NOT EXISTS (SELECT 1 FROM plans p WHERE p.id = v.plan_id) AND NOT EXISTS (SELECT 1 FROM plans_snapshot s WHERE s.id = v.plan_id) GROUP BY v.plan_id) orphan_plans`,
      map: (row) => ({ plan_id: String(row.id), votes: Number(row.votes) }),
    },
    {
      key: "shared_plan_orphan_comment", label: "孤立分享方案评论", severity: "warning",
      sql: `SELECT c.id, c.plan_id, substr(c.body, 1, 120) AS body_summary, c.created_at
              FROM shared_plan_comments c
             WHERE NOT EXISTS (SELECT 1 FROM shared_plans p WHERE p.id = c.plan_id)
             ORDER BY c.created_at DESC, c.id DESC LIMIT 20`,
      countSql: `SELECT count(*) AS count FROM shared_plan_comments c WHERE NOT EXISTS (SELECT 1 FROM shared_plans p WHERE p.id = c.plan_id)`,
      map: (row) => ({ id: String(row.id), plan_id: String(row.plan_id), body_summary: String(row.body_summary ?? ""), created_at: row.created_at }),
    },
    {
      key: "sponsor_claim_missing_entry", label: "已批准赞助申报缺少关联榜单条目", severity: "high",
      sql: `SELECT c.id, c.owner, c.name, c.status, c.sponsor_entry_id, c.confirmed_amount, c.created_at
              FROM sponsor_claims c
             WHERE c.status = 'approved' AND (c.sponsor_entry_id IS NULL OR NOT EXISTS (SELECT 1 FROM sponsor_entries e WHERE e.id = c.sponsor_entry_id))
             ORDER BY c.reviewed_at DESC, c.id DESC LIMIT 20`,
      countSql: `SELECT count(*) AS count FROM sponsor_claims c WHERE c.status = 'approved' AND (c.sponsor_entry_id IS NULL OR NOT EXISTS (SELECT 1 FROM sponsor_entries e WHERE e.id = c.sponsor_entry_id))`,
      map: (row) => ({ id: String(row.id), owner: String(row.owner), name: String(row.name ?? ""), status: row.status, sponsor_entry_id: row.sponsor_entry_id, confirmed_amount: row.confirmed_amount, created_at: row.created_at }),
    },
  ];
  for (const definition of definitions) await qualityCheck(checks, env, definition);
  return json({ generated_at: canonicalUtc(), checks });
}

function sponsorEntryId() {
  const random = crypto.getRandomValues(new Uint32Array(1))[0] % 10_000_000;
  return `${Date.now()}${String(random).padStart(7, "0")}`;
}

async function qualityFix(env, payload, ctx) {
  const denied = requireRole(ctx, ["system"]);
  if (denied) return denied;
  const check = String(payload.check ?? "").trim();
  const dryRun = payload.dry_run === undefined ? true : payload.dry_run;
  if (typeof dryRun !== "boolean") return json({ error: "invalid_dry_run" }, 400);
  if (!["sponsor_claim_missing_entry", "shared_plan_orphan_comment"].includes(check)) {
    return json({ error: "unsupported_fix" }, 400);
  }
  const reason = typeof payload.reason === "string" ? payload.reason.trim() : "";
  if (!dryRun && (!reason || reason.length > MAX_REASON_LENGTH)) return json({ error: "invalid_reason" }, 400);

  let candidates;
  if (check === "sponsor_claim_missing_entry") {
    candidates = await rows(env,
      `SELECT c.id, c.owner, c.name, c.anonymous, c.confirmed_amount, c.payment_time, c.created_at, c.sponsor_entry_id
         FROM sponsor_claims c
        WHERE c.status = 'approved' AND (c.sponsor_entry_id IS NULL OR NOT EXISTS (SELECT 1 FROM sponsor_entries e WHERE e.id = c.sponsor_entry_id))
        ORDER BY c.reviewed_at DESC, c.id DESC`);
  } else {
    candidates = await rows(env,
      `SELECT c.id, c.plan_id, c.hidden, c.created_at
         FROM shared_plan_comments c
        WHERE c.hidden = 0 AND NOT EXISTS (SELECT 1 FROM shared_plans p WHERE p.id = c.plan_id)
        ORDER BY c.created_at DESC, c.id DESC`);
  }
  const items = candidates.map((row) => ({
    id: String(row.id),
    ...(check === "sponsor_claim_missing_entry"
      ? { action: "create_sponsor_entry_and_link", sponsor_entry_id_current: row.sponsor_entry_id ?? null }
      : { action: "hide_orphan_comment", plan_id: String(row.plan_id), current_hidden: Number(row.hidden) === 1 }),
    will_change: true,
  }));
  if (dryRun) return json({ ok: true, dry_run: true, actioned: 0, failed: 0, items });

  const now = canonicalUtc();
  const resultItems = [];
  for (const row of candidates) {
    try {
      if (check === "shared_plan_orphan_comment") {
        const result = await env.DB.prepare(
          `UPDATE shared_plan_comments SET hidden = 1 WHERE id = ? AND hidden = 0
           AND NOT EXISTS (SELECT 1 FROM shared_plans p WHERE p.id = shared_plan_comments.plan_id)`,
        ).bind(String(row.id)).run();
        resultItems.push({ id: String(row.id), ok: Number(result?.meta?.changes ?? 0) === 1,
          ...(Number(result?.meta?.changes ?? 0) === 1 ? { action: "hidden" } : { error: "stale_or_changed" }) });
      } else {
        const newId = sponsorEntryId();
        const results = await env.DB.batch([
          env.DB.prepare(
            `INSERT INTO sponsor_entries (id, owner, name, amount_yuan, token_count, kind, note, anonymous, hidden, source, created_at)
             SELECT ?, owner, name, coalesce(confirmed_amount, claimed_amount), 0, 'money', 'verified sponsorship', anonymous, 0, 'admin', coalesce(payment_time, created_at)
               FROM sponsor_claims
              WHERE id = ? AND status = 'approved'
                AND (sponsor_entry_id IS NULL OR NOT EXISTS (SELECT 1 FROM sponsor_entries e WHERE e.id = sponsor_claims.sponsor_entry_id))
                AND NOT EXISTS (SELECT 1 FROM sponsor_entries WHERE id = ?)`,
          ).bind(newId, String(row.id), newId),
          env.DB.prepare(
            `UPDATE sponsor_claims SET sponsor_entry_id = ?
              WHERE id = ? AND status = 'approved'
                AND (sponsor_entry_id IS NULL OR NOT EXISTS (SELECT 1 FROM sponsor_entries e WHERE e.id = sponsor_claims.sponsor_entry_id))
                AND EXISTS (SELECT 1 FROM sponsor_entries e WHERE e.id = ?)`,
          ).bind(newId, String(row.id), newId),
        ]);
        const inserted = Number(results[0]?.meta?.changes ?? 0) === 1;
        const changed = Number(results[1]?.meta?.changes ?? 0) === 1;
        resultItems.push({ id: String(row.id), ok: inserted && changed,
          ...(inserted && changed ? { action: "created_and_linked" } : { error: "stale_or_changed" }) });
      }
    } catch {
      resultItems.push({ id: String(row.id), ok: false, error: "repair_failed" });
    }
  }
  const actioned = resultItems.filter((item) => item.ok).length;
  const failed = resultItems.length - actioned;
  await auditEvent(env, ctx, {
    action: "tools-quality-fix", domain: "quality", targetId: check,
    result: failed === 0 ? "ok" : "partial",
    detail: `check=${check}; actioned=${actioned}; failed=${failed}; reason=${reason.slice(0, 220)}`,
  });
  return json({ ok: failed === 0, dry_run: false, actioned, failed, items: resultItems });
}

export const actions = {
  "tools-export": async (env, payload, ctx) => exportRows(env, payload, ctx),
  "tools-batch-preview": async (env, payload) => batchPreview(env, payload),
  "tools-batch": async (env, payload, ctx) => batchExecute(env, payload, ctx),
  "tools-quality": async (env) => toolsQuality(env),
  "tools-quality-fix": async (env, payload, ctx) => qualityFix(env, payload, ctx),
};
