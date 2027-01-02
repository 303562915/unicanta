import { canonicalUtc, json } from "../admin-core.js";

function parseInputDate(value, endOfDay = false) {
  if (typeof value !== "string" || value.length > 50) return null;
  const dateOnly = /^\d{4}-\d{2}-\d{2}$/.test(value);
  const iso = dateOnly
    ? `${value}T${endOfDay ? "23:59:59.999" : "00:00:00.000"}Z`
    : value;
  if (!/^\d{4}-\d{2}-\d{2}T\d{2}:\d{2}(?::\d{2}(?:\.\d{1,9})?)?(?:Z|[+-]\d{2}:\d{2})$/i.test(iso)) return null;
  const ms = Date.parse(iso);
  return Number.isFinite(ms) ? ms : null;
}

function dashboardRange(payload, now = Date.now()) {
  const range = payload.range ?? "week";
  if (!["day", "week", "month", "custom"].includes(range)) return null;
  const today = new Date(now);
  const endDefault = new Date(Date.UTC(today.getUTCFullYear(), today.getUTCMonth(), today.getUTCDate(), 23, 59, 59, 999));
  let startDefault;
  if (range === "day") startDefault = new Date(Date.UTC(today.getUTCFullYear(), today.getUTCMonth(), today.getUTCDate()));
  else if (range === "month") startDefault = new Date(Date.UTC(today.getUTCFullYear(), today.getUTCMonth(), 1));
  else startDefault = new Date(Date.UTC(today.getUTCFullYear(), today.getUTCMonth(), today.getUTCDate() - 6));

  const fromMs = payload.from === undefined || payload.from === ""
    ? startDefault.getTime()
    : parseInputDate(payload.from, false);
  const toMs = payload.to === undefined || payload.to === ""
    ? endDefault.getTime()
    : parseInputDate(payload.to, /^\d{4}-\d{2}-\d{2}$/.test(String(payload.to)));
  if (fromMs === null || toMs === null || fromMs > toMs) return null;
  return { name: range, from: canonicalUtc(fromMs), to: canonicalUtc(toMs) };
}

async function countMetric(env, sql, params = []) {
  try {
    const row = await env.DB.prepare(sql).bind(...params).first();
    return { value: Number(row?.value ?? 0), available: true, note: "精确计数" };
  } catch {
    return { value: null, available: false, note: "数据源不可用或尚未接入" };
  }
}

async function dailyMetric(env, sql, params) {
  try {
    const result = await env.DB.prepare(sql).bind(...params).all();
    const rows = Array.isArray(result) ? result : (result?.results ?? []);
    return rows.map((row) => ({ day: String(row.day), count: Number(row.count ?? 0) }));
  } catch {
    return null;
  }
}

const UTC_FILTER = "created_at >= ? AND created_at <= ?";
const POSTS_COUNT_SQL = `
  SELECT count(*) AS value FROM (
    SELECT id FROM community_posts
    UNION
    SELECT id FROM posts_snapshot
  )
`;
const COMMENTS_COUNT_SQL = `
  SELECT count(*) AS value FROM (
    SELECT id FROM comments WHERE deleted_at IS NULL
    UNION
    SELECT source_id AS id FROM community_comments_shadow WHERE deleted_at IS NULL
  )
`;
const AIRPORTS_COUNT_SQL = `
  SELECT count(*) AS value FROM (
    SELECT id FROM airport_entries
    UNION
    SELECT id FROM airport_entries_snapshot
  )
`;
const AIRPORT_COMMENTS_COUNT_SQL = `
  SELECT count(*) AS value FROM (
    SELECT id FROM comments WHERE kind = 'airport' AND deleted_at IS NULL
    UNION
    SELECT source_id AS id FROM community_comments_shadow WHERE kind = 'airport' AND deleted_at IS NULL
  )
`;

function card(key, label, metric, noteOverride = "") {
  return {
    key,
    label,
    value: metric.available ? metric.value : null,
    available: metric.available,
    note: noteOverride || metric.note,
  };
}

async function discoverySourceStats(env) {
  try {
    const result = await env.DB.prepare(`
      SELECT source, count(*) AS count,
             sum(CASE WHEN source_link <> '' THEN 1 ELSE 0 END) AS links
        FROM discovery_source_surveys
       GROUP BY source
       ORDER BY count DESC, source
    `).all();
    const items = (result.results ?? []).map((row) => ({
      source: String(row.source),
      count: Number(row.count ?? 0),
      links: Number(row.links ?? 0),
    }));
    const total = items.reduce((sum, item) => sum + item.count, 0);
    const skipped = items.find((item) => item.source === "skipped")?.count ?? 0;
    const links = items.reduce((sum, item) => sum + item.links, 0);

    let recentLinks = [];
    let recentLinksAvailable = true;
    try {
      const linkResult = await env.DB.prepare(`
        SELECT id, source, source_link, created_at
          FROM discovery_source_surveys
         WHERE source_link <> ''
         ORDER BY created_at DESC, id DESC
         LIMIT 20
      `).all();
      recentLinks = (linkResult.results ?? []).map((row) => ({
        id: String(row.id),
        source: String(row.source),
        source_link: String(row.source_link),
        created_at: String(row.created_at),
      }));
    } catch {
      recentLinks = [];
      recentLinksAvailable = false;
    }

    return {
      available: true,
      total,
      valid: total - skipped,
      skipped,
      links,
      items,
      recent_links: recentLinks,
      recent_links_available: recentLinksAvailable,
    };
  } catch {
    return {
      available: false,
      total: 0,
      valid: 0,
      skipped: 0,
      links: 0,
      items: [],
      recent_links: [],
      recent_links_available: false,
    };
  }
}

export const actions = {
  dashboard: async (env, payload = {}) => {
    const range = dashboardRange(payload);
    if (!range) return json({ error: "invalid_range" }, 400);
    const timeParams = [range.from, range.to];

    const metricDefinitions = [
      ["users", "用户", "SELECT count(*) AS value FROM identity_principal"],
      ["bans", "封禁", "SELECT count(*) AS value FROM identity_ban"],
      ["posts", "帖子", POSTS_COUNT_SQL],
      ["comments", "评论", COMMENTS_COUNT_SQL],
      ["airports", "机场目录", AIRPORTS_COUNT_SQL],
      ["airport_comments", "机场评价", AIRPORT_COMMENTS_COUNT_SQL],
      ["sponsor_pending", "待审核赞助", "SELECT count(*) AS value FROM sponsor_claims WHERE status = 'pending'"],
      ["recommend_pending", "待处理推荐", "SELECT count(*) AS value FROM recommend_suggestions WHERE applied = 0"],
      ["fixes_pending", "待处理描述修正", "SELECT count(*) AS value FROM description_fixes WHERE applied = 0"],
      ["update_reports", "更新诊断报告", "SELECT count(*) AS value FROM update_reports"],
      ["crash_reports", "崩溃诊断报告", "SELECT count(*) AS value FROM crash_reports"],
      ["tweak_reports", "调整诊断报告", "SELECT count(*) AS value FROM tweak_reports"],
      ["operation_failures", "操作失败报告", "SELECT count(*) AS value FROM operation_failures"],
    ];
    const metrics = await Promise.all(metricDefinitions.map(([, , sql]) => countMetric(env, sql)));
    const cards = metricDefinitions.map(([key, label], index) => card(key, label, metrics[index]));
    const diagnosticsMetric = await countMetric(
      env,
      "SELECT ((SELECT count(*) FROM update_reports) + (SELECT count(*) FROM crash_reports)) AS value",
    );

    const trendQueries = [
      ["users", `SELECT substr(created_at, 1, 10) AS day, count(*) AS count FROM identity_principal WHERE ${UTC_FILTER} GROUP BY day`, timeParams],
      ["posts", `SELECT substr(created_at, 1, 10) AS day, count(*) AS count FROM community_posts WHERE ${UTC_FILTER} GROUP BY day`, timeParams],
      ["comments", `SELECT substr(created_at, 1, 10) AS day, count(*) AS count FROM comments WHERE ${UTC_FILTER} GROUP BY day`, timeParams],
      ["reviews", `SELECT substr(created_at, 1, 10) AS day, count(*) AS count FROM comments WHERE kind = 'airport' AND ${UTC_FILTER} GROUP BY day`, timeParams],
    ];
    const trendData = await Promise.all(trendQueries.map(([, sql, params]) => dailyMetric(env, sql, params)));
    const trendByDay = new Map();
    for (let i = 0; i < trendQueries.length; i += 1) {
      const key = trendQueries[i][0];
      const values = trendData[i];
      if (!values) continue;
      for (const entry of values) {
        const current = trendByDay.get(entry.day) ?? { day: entry.day, users: 0, posts: 0, comments: 0, reviews: 0 };
        current[key] = entry.count;
        trendByDay.set(entry.day, current);
      }
    }
    const trend = [...trendByDay.values()].sort((a, b) => a.day.localeCompare(b.day));

    const queueDefs = [
      ["sponsors", "待审核赞助", "sponsor_pending", "/sponsors"],
      ["recommendations", "待处理推荐", "recommend_pending", "/recommendations"],
      ["fixes", "待处理描述修正", "fixes_pending", "/fixes"],
    ];
    const queues = queueDefs.map(([key, label, metricKey, route]) => {
      const index = metricDefinitions.findIndex(([metricName]) => metricName === metricKey);
      const metric = metrics[index];
      return { key, label, count: metric.available ? metric.value : null, route, available: metric.available };
    });
    queues.push({
      key: "diagnostics",
      label: "待处理更新/崩溃诊断",
      count: diagnosticsMetric.available ? diagnosticsMetric.value : null,
      route: "/diagnostics",
      available: diagnosticsMetric.available,
    });

    let recentAudit = [];
    try {
      const result = await env.DB.prepare(`
        SELECT id, action, domain, target_id, actor, role, result, reason, created_at
          FROM admin_audit_events ORDER BY created_at DESC, id DESC LIMIT 20
      `).all();
      recentAudit = Array.isArray(result) ? result : (result?.results ?? []);
    } catch {
      recentAudit = [];
    }

    const sources = metricDefinitions.map(([key, label], index) => ({
      key,
      label,
      available: metrics[index].available,
      note: metrics[index].note,
    }));
    const discoverySources = await discoverySourceStats(env);
    return json({
      generated_at: canonicalUtc(),
      range: { from: range.from, to: range.to },
      cards,
      queues,
      trend,
      recent_audit: recentAudit,
      sources,
      discovery_sources: discoverySources,
    });
  },
};
