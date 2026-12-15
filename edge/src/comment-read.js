const ALLOWED_KINDS = new Set(["plan", "app", "recommend", "airport"]);
// 两种写入权威：'supabase' 是同步来的影子行，'edge' 是 CF 直写进 `comments` 的行。
// 视图只产出这两个值，别的一律当坏行（下面仍然抛 invalid_shadow_row）。
const ALLOWED_SOURCE_SYSTEMS = new Set(["supabase", "edge"]);
const MAX_TARGET_LENGTH = 200;
const DEFAULT_LIMIT = 30;
const MAX_LIMIT = 100;
const MAX_CURSOR_LENGTH = 512;
const MAX_OUTBOX_LAG_SECONDS = 120;
const MAX_RECONCILE_AGE_MS = 15 * 60 * 1000;

function jsonResponse(value, status, headers = {}) {
  return new Response(JSON.stringify(value), {
    status,
    headers: {
      "Cache-Control": "private, no-store",
      "Content-Type": "application/json; charset=utf-8",
      "X-Content-Type-Options": "nosniff",
      ...headers,
    },
  });
}

function validTimestamp(value) {
  return typeof value === "string" && isCanonicalTimestamp(value);
}

function isCanonicalTimestamp(value) {
  if (typeof value !== "string" || !/^\d{4}-\d{2}-\d{2}T\d{2}:\d{2}:\d{2}\.\d{6}Z$/.test(value)) return false;
  const milliseconds = Date.parse(value);
  if (Number.isNaN(milliseconds)) return false;
  const prefix = new Date(milliseconds).toISOString().slice(0, 19);
  // Validate calendar/clock fields with Date, but preserve and accept all six
  // fractional digits instead of letting Date truncate the final three.
  return prefix === value.slice(0, 19);
}


function encodeCursor(createdAtOrder, sourceIdOrder) {
  return `${createdAtOrder}~${sourceIdOrder}`;
}

function decodeCursor(value) {
  if (typeof value !== "string" || value.length === 0 || value.length > MAX_CURSOR_LENGTH) return null;
  const separator = value.indexOf("~");
  if (separator <= 0 || separator !== value.lastIndexOf("~")) return null;
  const createdAtOrder = value.slice(0, separator);
  const sourceIdOrder = value.slice(separator + 1);
  if (!isCanonicalTimestamp(createdAtOrder) || !/^\d{128}$/.test(sourceIdOrder)) return null;
  return { createdAtOrder, sourceIdOrder };
}

function parseQuery(url) {
  const allowed = new Set(["kind", "target", "limit", "before"]);
  const values = new Map();
  for (const [key, value] of url.searchParams) {
    if (!allowed.has(key) || values.has(key)) return null;
    values.set(key, value);
  }

  const kind = values.get("kind");
  const target = values.get("target");
  if (!ALLOWED_KINDS.has(kind) || typeof target !== "string" || target.length === 0 || target.length > MAX_TARGET_LENGTH) {
    return null;
  }

  const rawLimit = values.get("limit");
  let limit = DEFAULT_LIMIT;
  if (rawLimit !== undefined) {
    if (!/^[1-9][0-9]{0,2}$/.test(rawLimit)) return null;
    limit = Number(rawLimit);
    if (limit > MAX_LIMIT) return null;
  }

  let before = null;
  if (values.has("before")) {
    before = decodeCursor(values.get("before"));
    if (!before) return null;
  }

  return { kind, target, limit, before };
}

// 查的是视图 `comments_visible`（迁移 0009），不是单张表：视图已经把「Supabase 影子」与
// 「CF 直写（0007 的 comments）」union 到同一组列、滤掉墓碑、并把 source_system 归一成
// 'supabase' / 'edge'。这里不再按 source_system 过滤 —— 再过滤就等于把本地写入又藏起来，
// 那正是这次要修的 bug。列的清单与顺序必须与视图逐字一致。
const FIRST_PAGE_SQL = `
  SELECT source_system, source_id, source_id_order, parent_source_id, kind, target, author, device_model, system_name, body, created_at, created_at_order, deleted_at
  FROM comments_visible
  WHERE kind = ? AND target = ? AND deleted_at IS NULL
  ORDER BY created_at_order DESC, source_id_order DESC
  LIMIT ?
`;
const NEXT_PAGE_SQL = `
  SELECT source_system, source_id, source_id_order, parent_source_id, kind, target, author, device_model, system_name, body, created_at, created_at_order, deleted_at
  FROM comments_visible
  WHERE kind = ? AND target = ? AND deleted_at IS NULL
    AND (created_at_order < ? OR (created_at_order = ? AND source_id_order < ?))
  ORDER BY created_at_order DESC, source_id_order DESC
  LIMIT ?
`;


const READINESS_SQL = `
  SELECT snapshot_generation, baseline_complete, outbox_caught_up, outbox_lag_seconds,
         last_reconciled_at, unexplained_diffs
  FROM comment_readiness_metadata WHERE singleton_id = 1
`;

export function validReadiness(metadata, now = Date.now()) {
  if (!metadata || typeof metadata.snapshot_generation !== "string" || metadata.snapshot_generation.length === 0) return false;
  if (Number(metadata.baseline_complete) !== 1 || Number(metadata.outbox_caught_up) !== 1) return false;
  if (!Number.isInteger(metadata.outbox_lag_seconds) || metadata.outbox_lag_seconds < 0 || metadata.outbox_lag_seconds > MAX_OUTBOX_LAG_SECONDS) return false;
  if (!Number.isInteger(metadata.unexplained_diffs) || metadata.unexplained_diffs !== 0) return false;
  if (!isCanonicalTimestamp(metadata.last_reconciled_at)) return false;
  const reconciledAt = Date.parse(metadata.last_reconciled_at);
  return reconciledAt <= now && now - reconciledAt <= MAX_RECONCILE_AGE_MS;
}

export async function readComments(request, env) {
  if (request.method !== "GET") {
    return jsonResponse({ error: "method_not_allowed" }, 405, { Allow: "GET" });
  }

  if (!env.DB || typeof env.DB.prepare !== "function") {
    return jsonResponse({ error: "service_unavailable" }, 503);
  }

  try {
    // Never trust a deploy-time boolean alone; readiness comes from reconciler metadata in D1.
    const readiness = await env.DB.prepare(READINESS_SQL).first();
    if (!validReadiness(readiness)) return jsonResponse({ error: "not_ready" }, 503);
  } catch {
    return jsonResponse({ error: "not_ready" }, 503);
  }

  const query = parseQuery(new URL(request.url));
  if (!query) return jsonResponse({ error: "invalid_query" }, 400);

  try {
    const fetchLimit = query.limit + 1;
    const statement = query.before
      ? env.DB.prepare(NEXT_PAGE_SQL).bind(
          query.kind, query.target, query.before.createdAtOrder, query.before.createdAtOrder, query.before.sourceIdOrder, fetchLimit,
        )
      : env.DB.prepare(FIRST_PAGE_SQL).bind(query.kind, query.target, fetchLimit);
    const result = await statement.all();
    if (!result || !Array.isArray(result.results)) return jsonResponse({ error: "read_failed" }, 503);

    const hasMore = result.results.length > query.limit;
    const visible = result.results.slice(0, query.limit).map((row) => {
      if (!ALLOWED_SOURCE_SYSTEMS.has(row.source_system) ||
          typeof row.source_id !== "string" || !/^[1-9][0-9]*$/.test(row.source_id) || row.source_id.length > 128 ||
          !/^\d{128}$/.test(row.source_id_order) || row.source_id_order !== row.source_id.padStart(128, "0") ||
          !ALLOWED_KINDS.has(row.kind) || typeof row.target !== "string" || row.target.length === 0 ||
          (row.parent_source_id !== null && (typeof row.parent_source_id !== "string" || row.parent_source_id.length === 0)) ||
          typeof row.author !== "string" || typeof row.device_model !== "string" || typeof row.system_name !== "string" ||
          typeof row.body !== "string" || !isCanonicalTimestamp(row.created_at) ||
          !isCanonicalTimestamp(row.created_at_order) || row.created_at_order !== row.created_at || row.deleted_at !== null) {
        throw new Error("invalid_shadow_row");
      }
      return {
        id: String(row.source_id),
        parentId: row.parent_source_id === null ? null : String(row.parent_source_id),
        kind: row.kind,
        target: row.target,
        author: row.author,
        deviceModel: row.device_model,
        systemName: row.system_name,
        body: row.body,
        createdAt: row.created_at,
        createdAtOrder: row.created_at_order,
        sourceIdOrder: row.source_id_order,
      };
    });
    const last = visible.at(-1);
    return jsonResponse({
      items: visible.map(({ createdAtOrder, sourceIdOrder, ...item }) => item),
      nextBefore: hasMore && last ? encodeCursor(last.createdAtOrder, last.sourceIdOrder) : null,
    }, 200);
  } catch {
    // Keep incomplete/unavailable data distinct from a legitimate empty result.
    return jsonResponse({ error: "read_failed" }, 503);
  }
}
