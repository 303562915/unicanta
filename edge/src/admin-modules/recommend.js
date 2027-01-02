// W8：推荐软件目录与推荐申请的后台动作。
//
// 目录是 recommended_apps_catalog 里 id='current' 的单行 JSON 文档（version/updated/apps），
// 在线读取仍由 recommended-apps.js 负责；这里只提供后台读写，不改打包 JSON seed。
// 推荐申请读 recommendations_visible（或本地表 + 快照的并集），审核状态存 admin_recommend_reviews。
// 所有写动作只动 applied / 审核记录，不碰用户投票明细。

import {
  json,
  canonicalUtc,
  parseId,
  cleanSearch,
  escapeLike,
  readPaging,
  paged,
  auditEvent,
  requireRole,
  safeJsonParse,
} from "../admin-core.js";

const CATALOG_ROW_SQL =
  "SELECT version, updated, payload, updated_at FROM recommended_apps_catalog WHERE id = 'current'";
const MAX_CATALOG_JSON = 200000;

// 客户端 Recommendations.CATEGORIES 的全部键 + 后台兜底的 other。
const BASE_CATEGORIES = new Set([
  "vpn", "ai", "root", "privilege", "system", "store", "privacy", "files",
  "tools", "browser", "input", "office", "dev", "connect", "video", "audio",
  "media", "reading", "other",
]);

const SUGGESTION_STATUSES = new Set(["pending", "approved", "rejected", "merged", "all"]);
const CATALOG_STATUSES = new Set(["all", "enabled", "disabled", "hidden", "visible", "active", "inactive"]);

const SUGGESTION_VIEW_FROM = `
  recommendations_visible v
  LEFT JOIN admin_recommend_reviews r ON r.suggestion_id = v.id
`;

// 视图不存在时的兜底：快照 + 本地提交。票数口径照 0023/0050 的可见视图。
const SUGGESTION_UNION_FROM = `
  (
    SELECT
      s.id AS id,
      s.name AS name,
      s.url AS url,
      s.category AS category,
      s.summary AS summary,
      s.license AS license,
      s.author AS author,
      s.author_id AS author_id,
      s.applied AS applied,
      s.created_at AS created_at,
      s.updated_at AS updated_at,
      s.agrees + (SELECT count(*) FROM recommend_votes rv WHERE rv.suggestion_id = s.id AND rv.agree = 1) AS agrees,
      s.disagrees + (SELECT count(*) FROM recommend_votes rv WHERE rv.suggestion_id = s.id AND rv.agree = 0) AS disagrees
    FROM recommendations_snapshot s
    WHERE NOT EXISTS (
      SELECT 1 FROM recommend_suggestions l WHERE lower(l.url) = lower(s.url)
    )
    UNION ALL
    SELECT
      l.id AS id,
      l.name AS name,
      l.url AS url,
      l.category AS category,
      l.summary AS summary,
      l.license AS license,
      l.author AS author,
      l.author_id AS author_id,
      l.applied AS applied,
      l.created_at AS created_at,
      l.updated_at AS updated_at,
      (SELECT count(*) FROM recommend_votes rv WHERE rv.suggestion_id = l.id AND rv.agree = 1) AS agrees,
      (SELECT count(*) FROM recommend_votes rv WHERE rv.suggestion_id = l.id AND rv.agree = 0) AS disagrees
    FROM recommend_suggestions l
  ) v
  LEFT JOIN admin_recommend_reviews r ON r.suggestion_id = v.id
`;

const SUGGESTION_SELECT = `
  v.id AS id,
  v.name AS name,
  v.url AS url,
  v.category AS category,
  v.summary AS summary,
  v.license AS license,
  v.author AS author,
  v.author_id AS author_id,
  v.agrees AS agrees,
  v.disagrees AS disagrees,
  v.applied AS applied,
  v.created_at AS created_at,
  v.updated_at AS updated_at,
  coalesce(r.status, 'pending') AS review_status,
  coalesce(r.reason, '') AS review_reason,
  coalesce(r.merged_into, '') AS merged_into
`;

function parseTimeBound(value) {
  if (value === undefined || value === null || value === "") return { ok: true, value: null };
  const ms = typeof value === "number" ? value : Date.parse(String(value));
  if (!Number.isFinite(ms)) return { ok: false };
  return { ok: true, value: canonicalUtc(ms) };
}

function normalizeUrl(value) {
  return String(value ?? "").trim().replace(/\/+$/, "").toLowerCase();
}

function readCatalog(row) {
  const parsed = safeJsonParse(row?.payload, null);
  const raw = parsed && typeof parsed === "object" && !Array.isArray(parsed) ? parsed : {};
  const apps = Array.isArray(raw.apps) ? raw.apps : [];
  return {
    version: Number(row?.version ?? 0) || 0,
    updated: typeof row?.updated === "string" ? row.updated : "",
    updated_at: Number(row?.updated_at ?? 0) || 0,
    apps,
    raw,
  };
}

function catalogMatchesQuery(app, needle) {
  if (needle === "") return true;
  const lower = needle.toLowerCase();
  const fields = [
    app?.id,
    app?.name,
    app?.packageName,
    app?.package,
    app?.repo,
    app?.url,
    app?.author,
  ];
  if (fields.some((value) => String(value ?? "").toLowerCase().includes(lower))) return true;
  const aliases = Array.isArray(app?.aliases) ? app.aliases : [];
  return aliases.some((alias) => String(alias ?? "").toLowerCase().includes(lower));
}

function catalogMatchesStatus(app, status) {
  if (status === "all") return true;
  const hidden = app?.hidden === true || app?.hidden === 1 || app?.hidden === "1" || app?.hidden === "true";
  const disabled = app?.enabled === false || app?.enabled === 0 || app?.enabled === "0" || app?.enabled === "false";
  if (status === "hidden") return hidden;
  if (status === "visible") return !hidden;
  if (status === "disabled") return disabled;
  if (status === "enabled") return !disabled && !hidden;
  if (status === "active") return !disabled && !hidden;
  if (status === "inactive") return disabled || hidden;
  return true;
}

function validateCatalogApps(apps, allowedCategories) {
  if (!Array.isArray(apps)) return { error: "invalid_apps" };
  const seen = new Set();
  for (const app of apps) {
    if (!app || typeof app !== "object" || Array.isArray(app)) return { error: "invalid_app" };
    const id = typeof app.id === "string" || typeof app.id === "number" ? String(app.id).trim() : "";
    if (id === "" || id.length > 120) return { error: "invalid_app_id" };
    if (seen.has(id)) return { error: "duplicate_app_id" };
    seen.add(id);
    if (typeof app.name !== "string" || app.name.trim() === "" || app.name.length > 200) {
      return { error: "invalid_app_name" };
    }
    if (typeof app.category !== "string" || !allowedCategories.has(app.category)) {
      return { error: "invalid_category" };
    }
    if (app.url !== undefined && app.url !== null) {
      if (typeof app.url !== "string") return { error: "invalid_url" };
      const url = app.url.trim();
      if (url.length > 600) return { error: "invalid_url" };
      if (url !== "" && !/^https?:\/\/\S+$/i.test(url)) return { error: "invalid_url" };
    }
    if (app.icon !== undefined && app.icon !== null) {
      if (typeof app.icon !== "string") return { error: "invalid_icon" };
      const icon = app.icon.trim();
      if (icon.length > 600) return { error: "invalid_icon" };
      const looksLikeUrl = /^[a-z][a-z0-9+.-]*:/i.test(icon) || icon.startsWith("//");
      if (icon !== "" && looksLikeUrl && !/^https?:\/\/\S+$/i.test(icon)) {
        return { error: "invalid_icon" };
      }
    }
  }
  return { ok: true };
}

function mapSuggestion(row) {
  return {
    id: String(row?.id ?? ""),
    name: row?.name ?? "",
    url: row?.url ?? "",
    category: row?.category ?? "",
    summary: row?.summary ?? "",
    license: row?.license ?? "",
    author: row?.author ?? "",
    author_id: row?.author_id ?? "",
    agrees: Number(row?.agrees ?? 0),
    disagrees: Number(row?.disagrees ?? 0),
    applied: Boolean(row?.applied),
    created_at: row?.created_at ?? "",
    updated_at: row?.updated_at ?? "",
    review_status: row?.review_status ?? "pending",
    review_reason: row?.review_reason ?? "",
    merged_into: row?.merged_into ?? "",
  };
}

async function findSuggestionRow(env, id) {
  try {
    return await env.DB.prepare(
      `SELECT ${SUGGESTION_SELECT} FROM ${SUGGESTION_VIEW_FROM} WHERE v.id = ? LIMIT 1`,
    ).bind(id).first();
  } catch {
    return await env.DB.prepare(
      `SELECT ${SUGGESTION_SELECT} FROM ${SUGGESTION_UNION_FROM} WHERE v.id = ? LIMIT 1`,
    ).bind(id).first();
  }
}

async function findSuggestionAny(env, id) {
  const local = await env.DB.prepare("SELECT id FROM recommend_suggestions WHERE id = ?").bind(id).first();
  if (local) return local;
  try {
    return await env.DB.prepare("SELECT id FROM recommendations_visible WHERE id = ?").bind(id).first();
  } catch {
    return await env.DB.prepare(
      `SELECT id FROM recommendations_snapshot WHERE id = ?
       UNION ALL
       SELECT id FROM recommend_suggestions WHERE id = ?
       LIMIT 1`,
    ).bind(id, id).first();
  }
}

async function findCatalogEntryByUrl(env, url) {
  try {
    const row = await env.DB.prepare("SELECT payload FROM recommended_apps_catalog WHERE id = 'current'").first();
    if (!row) return null;
    const parsed = safeJsonParse(row.payload, null);
    const apps = Array.isArray(parsed?.apps) ? parsed.apps : [];
    const key = normalizeUrl(url);
    if (key === "") return null;
    return apps.find((app) => normalizeUrl(app?.url) === key) ?? null;
  } catch {
    return null;
  }
}

async function recommendCatalog(env, payload) {
  const p = payload ?? {};
  const row = await env.DB.prepare(CATALOG_ROW_SQL).first();
  if (!row) {
    return json({ version: 0, updated: "", apps: [] });
  }
  const catalog = readCatalog(row);
  const status = String(p.status ?? "all").trim().toLowerCase();
  if (!CATALOG_STATUSES.has(status)) return json({ error: "invalid_status" }, 400);
  const q = cleanSearch(p.q ?? p.search ?? p.p_search);
  const category = cleanSearch(p.category, 40);
  const apps = catalog.apps.filter((app) => {
    if (category !== "" && String(app?.category ?? "") !== category) return false;
    if (!catalogMatchesStatus(app, status)) return false;
    return catalogMatchesQuery(app, q);
  });
  return json({
    version: catalog.version,
    updated: catalog.updated,
    updated_at: catalog.updated_at,
    apps,
    total: apps.length,
  });
}

async function recommendCatalogSave(env, payload, ctx) {
  const roleError = requireRole(ctx, ["content"]);
  if (roleError) return roleError;
  const p = payload ?? {};

  let inner;
  if (p.payload !== undefined) {
    if (!p.payload || typeof p.payload !== "object" || Array.isArray(p.payload)) {
      return json({ error: "invalid_payload" }, 400);
    }
    inner = p.payload;
  } else if (Array.isArray(p.apps)) {
    inner = { apps: p.apps };
  } else {
    return json({ error: "invalid_payload" }, 400);
  }
  if (!Array.isArray(inner.apps)) return json({ error: "invalid_apps" }, 400);

  let requestedVersion = null;
  const rawVersion = p.version !== undefined ? p.version : inner.version;
  if (rawVersion !== undefined && rawVersion !== null && rawVersion !== "") {
    requestedVersion = Number(rawVersion);
    if (!Number.isFinite(requestedVersion)) return json({ error: "invalid_version" }, 400);
  }

  const existing = await env.DB.prepare(CATALOG_ROW_SQL).first();
  const existingCatalog = existing ? readCatalog(existing) : null;
  const existingVersion = existingCatalog ? existingCatalog.version : 0;
  if (existingCatalog && requestedVersion !== null && requestedVersion !== existingVersion) {
    return json({ error: "version_conflict", version: existingVersion }, 409);
  }

  const allowedCategories = new Set(BASE_CATEGORIES);
  for (const app of existingCatalog?.apps ?? []) {
    if (typeof app?.category === "string" && app.category !== "") allowedCategories.add(app.category);
  }
  const validation = validateCatalogApps(inner.apps, allowedCategories);
  if (validation.error) return json({ error: validation.error }, 400);

  const nextVersion = existingVersion + 1;
  const updated = canonicalUtc();
  const updatedAt = Date.now();
  const outPayload = { ...inner, version: nextVersion, updated, apps: inner.apps };
  const payloadText = JSON.stringify(outPayload);
  if (payloadText.length > MAX_CATALOG_JSON) return json({ error: "payload_too_large" }, 413);

  const note = cleanSearch(p.note, 300);
  const actor = String(ctx?.actor ?? "admin").slice(0, 80);
  const versionInsert = () => env.DB.prepare(
    `INSERT INTO recommended_apps_catalog_versions (version, updated, payload, actor, note, created_at)
     SELECT ?, ?, ?, ?, ?, ?
      WHERE EXISTS (
        SELECT 1 FROM recommended_apps_catalog
         WHERE id = 'current' AND version = ? AND updated = ?
      )`,
  ).bind(nextVersion, updated, payloadText, actor, note, updated, nextVersion, updated);
  let result;
  if (existingCatalog) {
    const results = await env.DB.batch([
      env.DB.prepare(
        `UPDATE recommended_apps_catalog
            SET version = ?, updated = ?, payload = ?, updated_at = ?
          WHERE id = 'current' AND version = ?`,
      ).bind(nextVersion, updated, payloadText, updatedAt, existingVersion),
      versionInsert(),
    ]);
    result = results[0];
    if (Number(result?.meta?.changes ?? 0) !== 1) {
      return json({ error: "version_conflict", version: existingVersion }, 409);
    }
  } else {
    const results = await env.DB.batch([
      env.DB.prepare(
        `INSERT INTO recommended_apps_catalog (id, version, updated, payload, updated_at)
         VALUES ('current', ?, ?, ?, ?)
         ON CONFLICT(id) DO NOTHING`,
      ).bind(nextVersion, updated, payloadText, updatedAt),
      versionInsert(),
    ]);
    result = results[0];
    if (Number(result?.meta?.changes ?? 0) !== 1) {
      return json({ error: "version_conflict" }, 409);
    }
  }

  await auditEvent(env, ctx, {
    action: "recommend-catalog-save",
    domain: "recommend",
    targetId: "current",
    detail: `version=${nextVersion} apps=${inner.apps.length}${note ? ` note=${note}` : ""}`,
    reason: note,
    before: { version: existingVersion, apps: existingCatalog ? existingCatalog.apps.length : 0 },
    after: { version: nextVersion, apps: inner.apps.length },
  });
  return json({
    ok: true,
    version: nextVersion,
    updated,
    updated_at: updatedAt,
    count: inner.apps.length,
  });
}

async function recommendCatalogDelete(env, payload, ctx) {
  const roleError = requireRole(ctx, ["content"]);
  if (roleError) return roleError;
  const p = payload ?? {};
  const id = typeof p.id === "string" || typeof p.id === "number" ? String(p.id).trim() : "";
  if (id === "" || id.length > 120) return json({ error: "invalid_id" }, 400);

  const row = await env.DB.prepare(CATALOG_ROW_SQL).first();
  if (!row) return json({ error: "not_found" }, 404);
  const catalog = readCatalog(row);
  const index = catalog.apps.findIndex((app) => String(app?.id ?? "").trim() === id);
  if (index < 0) return json({ error: "not_found" }, 404);

  const apps = catalog.apps.slice();
  apps.splice(index, 1);
  const nextVersion = catalog.version + 1;
  const updated = canonicalUtc();
  const updatedAt = Date.now();
  const outPayload = { ...catalog.raw, version: nextVersion, updated, apps };
  const payloadText = JSON.stringify(outPayload);
  if (payloadText.length > MAX_CATALOG_JSON) return json({ error: "payload_too_large" }, 413);

  const note = `deleted ${id}`.slice(0, 300);
  const actor = String(ctx?.actor ?? "admin").slice(0, 80);
  const results = await env.DB.batch([
    env.DB.prepare(
      `UPDATE recommended_apps_catalog
          SET version = ?, updated = ?, payload = ?, updated_at = ?
        WHERE id = 'current' AND version = ?`,
    ).bind(nextVersion, updated, payloadText, updatedAt, catalog.version),
    env.DB.prepare(
      `INSERT INTO recommended_apps_catalog_versions (version, updated, payload, actor, note, created_at)
       SELECT ?, ?, ?, ?, ?, ?
        WHERE EXISTS (
          SELECT 1 FROM recommended_apps_catalog
           WHERE id = 'current' AND version = ? AND updated = ?
        )`,
    ).bind(nextVersion, updated, payloadText, actor, note, updated, nextVersion, updated),
  ]);
  if (Number(results[0]?.meta?.changes ?? 0) !== 1) {
    return json({ error: "version_conflict", version: catalog.version }, 409);
  }

  await auditEvent(env, ctx, {
    action: "recommend-catalog-delete",
    domain: "recommend",
    targetId: "current",
    detail: `version=${nextVersion} apps=${apps.length} removed=${id}`,
    before: { version: catalog.version, apps: catalog.apps.length },
    after: { version: nextVersion, apps: apps.length },
  });
  return json({ ok: true, version: nextVersion, count: apps.length });
}

async function recommendSuggestions(env, payload) {
  const p = payload ?? {};
  const where = [];
  const binds = [];
  const q = cleanSearch(p.q ?? p.search ?? p.p_search);
  if (q !== "") {
    const like = `%${escapeLike(q)}%`;
    where.push(
      `(v.id = ? OR v.id LIKE ? ESCAPE '\\' OR v.name LIKE ? ESCAPE '\\'
        OR v.url LIKE ? ESCAPE '\\' OR v.author LIKE ? ESCAPE '\\'
        OR v.author_id LIKE ? ESCAPE '\\')`,
    );
    binds.push(q, like, like, like, like, like);
  }
  const status = String(p.status ?? "all").trim().toLowerCase();
  if (!SUGGESTION_STATUSES.has(status)) return json({ error: "invalid_status" }, 400);
  if (status !== "all") {
    where.push("coalesce(r.status, 'pending') = ?");
    binds.push(status);
  }
  const category = cleanSearch(p.category, 40);
  if (category !== "") {
    where.push("v.category = ?");
    binds.push(category);
  }
  const from = parseTimeBound(p.from);
  if (!from.ok) return json({ error: "invalid_from" }, 400);
  if (from.value) {
    where.push("v.created_at >= ?");
    binds.push(from.value);
  }
  const to = parseTimeBound(p.to);
  if (!to.ok) return json({ error: "invalid_to" }, 400);
  if (to.value) {
    where.push("v.created_at <= ?");
    binds.push(to.value);
  }
  const whereSql = where.length > 0 ? where.join(" AND ") : "1=1";
  const { limit, offset } = readPaging(p);

  let rows;
  let total;
  try {
    const result = await env.DB.prepare(
      `SELECT ${SUGGESTION_SELECT} FROM ${SUGGESTION_VIEW_FROM}
        WHERE ${whereSql}
        ORDER BY v.created_at DESC, v.id DESC
        LIMIT ? OFFSET ?`,
    ).bind(...binds, limit, offset).all();
    const count = await env.DB.prepare(
      `SELECT count(*) AS n FROM ${SUGGESTION_VIEW_FROM} WHERE ${whereSql}`,
    ).bind(...binds).first();
    rows = result.results ?? [];
    total = Number(count?.n ?? 0);
  } catch {
    const result = await env.DB.prepare(
      `SELECT ${SUGGESTION_SELECT} FROM ${SUGGESTION_UNION_FROM}
        WHERE ${whereSql}
        ORDER BY v.created_at DESC, v.id DESC
        LIMIT ? OFFSET ?`,
    ).bind(...binds, limit, offset).all();
    const count = await env.DB.prepare(
      `SELECT count(*) AS n FROM ${SUGGESTION_UNION_FROM} WHERE ${whereSql}`,
    ).bind(...binds).first();
    rows = result.results ?? [];
    total = Number(count?.n ?? 0);
  }
  return json(paged(rows.map(mapSuggestion), total, { limit, offset }));
}

async function recommendSuggestionDetail(env, payload) {
  const p = payload ?? {};
  const id = parseId(p.id);
  if (!id) return json({ error: "invalid_id" }, 400);
  const row = await findSuggestionRow(env, id);
  if (!row) return json({ error: "not_found" }, 404);

  const review = await env.DB.prepare(
    `SELECT suggestion_id, status, reason, merged_into, reviewed_at
       FROM admin_recommend_reviews WHERE suggestion_id = ?`,
  ).bind(id).first();
  const votes = await env.DB.prepare(
    `SELECT coalesce(sum(CASE WHEN agree = 1 THEN 1 ELSE 0 END), 0) AS agree,
            coalesce(sum(CASE WHEN agree = 0 THEN 1 ELSE 0 END), 0) AS disagree,
            count(*) AS total
       FROM recommend_votes WHERE suggestion_id = ?`,
  ).bind(id).first();
  const catalogEntry = await findCatalogEntryByUrl(env, row.url);

  return json({
    suggestion: mapSuggestion(row),
    review: review
      ? {
        suggestion_id: String(review.suggestion_id),
        status: review.status ?? "pending",
        reason: review.reason ?? "",
        merged_into: review.merged_into ?? "",
        reviewed_at: review.reviewed_at ?? "",
      }
      : null,
    votes: {
      agree: Number(votes?.agree ?? 0),
      disagree: Number(votes?.disagree ?? 0),
      total: Number(votes?.total ?? 0),
    },
    in_catalog: Boolean(catalogEntry),
    catalog_entry: catalogEntry,
  });
}

async function recommendSuggestionReview(env, payload, ctx) {
  const roleError = requireRole(ctx, ["content"]);
  if (roleError) return roleError;
  const p = payload ?? {};
  const id = parseId(p.id);
  if (!id) return json({ error: "invalid_id" }, 400);
  const action = String(p.action ?? "").trim().toLowerCase();
  if (!["approve", "reject", "merge", "reopen"].includes(action)) {
    return json({ error: "invalid_action" }, 400);
  }
  const reason = cleanSearch(p.reason, 300);

  let mergedInto = "";
  if (action === "merge") {
    mergedInto = parseId(p.merged_into);
    if (!mergedInto || mergedInto === id) return json({ error: "invalid_merged_into" }, 400);
    const target = await findSuggestionAny(env, mergedInto);
    if (!target) return json({ error: "merged_into_not_found" }, 400);
  }

  const local = await env.DB.prepare(
    "SELECT id, applied, updated_at FROM recommend_suggestions WHERE id = ?",
  ).bind(id).first();
  if (!local) {
    const visible = await findSuggestionAny(env, id);
    if (!visible) return json({ error: "not_found" }, 404);
    return json({ error: "snapshot_readonly" }, 400);
  }

  const beforeReview = await env.DB.prepare(
    "SELECT status, reason, merged_into FROM admin_recommend_reviews WHERE suggestion_id = ?",
  ).bind(id).first();
  const status = action === "approve"
    ? "approved"
    : action === "reject"
      ? "rejected"
      : action === "merge"
        ? "merged"
        : "pending";
  const applied = action === "approve" ? 1 : 0;
  const now = canonicalUtc();

  const update = await env.DB.prepare(
    "UPDATE recommend_suggestions SET applied = ?, updated_at = ? WHERE id = ?",
  ).bind(applied, now, id).run();
  if (Number(update?.meta?.changes ?? 0) !== 1) return json({ error: "conflict" }, 409);

  await env.DB.prepare(
    `INSERT INTO admin_recommend_reviews (suggestion_id, status, reason, merged_into, reviewed_at)
     VALUES (?, ?, ?, ?, ?)
     ON CONFLICT(suggestion_id) DO UPDATE SET
       status = excluded.status,
       reason = excluded.reason,
       merged_into = excluded.merged_into,
       reviewed_at = excluded.reviewed_at`,
  ).bind(id, status, reason, mergedInto, now).run();

  await auditEvent(env, ctx, {
    action: "recommend-suggestion-review",
    domain: "recommend",
    targetId: id,
    detail: reason || `action=${action}`,
    reason,
    before: {
      applied: Boolean(local.applied),
      review_status: beforeReview?.status ?? "pending",
      reason: beforeReview?.reason ?? "",
      merged_into: beforeReview?.merged_into ?? "",
    },
    after: {
      applied: Boolean(applied),
      review_status: status,
      reason,
      merged_into: mergedInto,
    },
  });
  return json({ ok: true, id, status });
}

async function recommendCatalogHistory(env, payload) {
  const paging = readPaging(payload, { defaultLimit: 20, maxLimit: 100 });
  try {
    const totalRow = await env.DB.prepare("SELECT count(*) AS total FROM recommended_apps_catalog_versions").first();
    const result = await env.DB.prepare(
      `SELECT id, version, updated, payload, actor, note, created_at
         FROM recommended_apps_catalog_versions
        ORDER BY id DESC LIMIT ? OFFSET ?`,
    ).bind(paging.limit, paging.offset).all();
    const items = (result.results ?? []).map((row) => {
      const parsed = safeJsonParse(row.payload, null);
      return {
        id: row.id,
        version: Number(row.version ?? 0),
        updated: row.updated ?? "",
        actor: row.actor ?? "",
        note: row.note ?? "",
        created_at: row.created_at ?? "",
        apps_count: Array.isArray(parsed?.apps) ? parsed.apps.length : 0,
      };
    });
    return json(paged(items, Number(totalRow?.total ?? 0), paging));
  } catch {
    return json({ error: "history_unavailable" }, 503);
  }
}

async function recommendCatalogRollback(env, payload, ctx) {
  const roleError = requireRole(ctx, ["content"]);
  if (roleError) return roleError;
  const p = payload ?? {};
  const versionId = parseId(p.version_id ?? p.id);
  if (!versionId) return json({ error: "invalid_version_id" }, 400);
  const note = cleanSearch(p.note, 300);
  const versionRow = await env.DB.prepare(
    "SELECT id, version, updated, payload FROM recommended_apps_catalog_versions WHERE id = ?",
  ).bind(versionId).first();
  if (!versionRow) return json({ error: "not_found" }, 404);
  const old = safeJsonParse(versionRow.payload, null);
  if (!old || typeof old !== "object" || Array.isArray(old) || !Array.isArray(old.apps)) {
    return json({ error: "invalid_version_payload" }, 400);
  }
  const currentRow = await env.DB.prepare(CATALOG_ROW_SQL).first();
  const currentCatalog = currentRow ? readCatalog(currentRow) : null;
  const existingVersion = currentCatalog ? currentCatalog.version : 0;
  const nextVersion = existingVersion + 1;
  const updated = canonicalUtc();
  const updatedAt = Date.now();
  const outPayload = { ...old, version: nextVersion, updated };
  const payloadText = JSON.stringify(outPayload);
  if (payloadText.length > MAX_CATALOG_JSON) return json({ error: "payload_too_large" }, 413);
  const actor = String(ctx?.actor ?? "admin").slice(0, 80);
  const versionInsert = env.DB.prepare(
    `INSERT INTO recommended_apps_catalog_versions (version, updated, payload, actor, note, created_at)
     SELECT ?, ?, ?, ?, ?, ?
      WHERE EXISTS (
        SELECT 1 FROM recommended_apps_catalog
         WHERE id = 'current' AND version = ? AND updated = ?
      )`,
  ).bind(nextVersion, updated, payloadText, actor, note || `rollback from version_id=${versionId}`, updated, nextVersion, updated);
  const results = currentCatalog
    ? await env.DB.batch([
      env.DB.prepare(
        `UPDATE recommended_apps_catalog
            SET version = ?, updated = ?, payload = ?, updated_at = ?
          WHERE id = 'current' AND version = ?`,
      ).bind(nextVersion, updated, payloadText, updatedAt, existingVersion),
      versionInsert,
    ])
    : await env.DB.batch([
      env.DB.prepare(
        `INSERT INTO recommended_apps_catalog (id, version, updated, payload, updated_at)
         VALUES ('current', ?, ?, ?, ?)
         ON CONFLICT(id) DO NOTHING`,
      ).bind(nextVersion, updated, payloadText, updatedAt),
      versionInsert,
    ]);
  if (Number(results[0]?.meta?.changes ?? 0) !== 1) {
    return json({ error: "version_conflict", version: existingVersion }, 409);
  }
  await auditEvent(env, ctx, {
    action: "recommend-catalog-rollback",
    domain: "recommend",
    targetId: "current",
    detail: `version=${nextVersion} rolled_back_from=${versionId}${note ? ` note=${note}` : ""}`,
    reason: note,
    before: { version: existingVersion, apps: currentCatalog ? currentCatalog.apps.length : 0 },
    after: { version: nextVersion, apps: old.apps.length },
  });
  return json({ ok: true, version: nextVersion, rolled_back_from: versionId, count: old.apps.length });
}

export const actions = {
  "recommend-catalog": async (env, payload) => recommendCatalog(env, payload),
  "recommend-catalog-save": async (env, payload, ctx) => recommendCatalogSave(env, payload, ctx),
  "recommend-catalog-delete": async (env, payload, ctx) => recommendCatalogDelete(env, payload, ctx),
  "recommend-catalog-history": async (env, payload) => recommendCatalogHistory(env, payload),
  "recommend-catalog-rollback": async (env, payload, ctx) => recommendCatalogRollback(env, payload, ctx),
  "recommend-suggestions": async (env, payload) => recommendSuggestions(env, payload),
  "recommend-suggestion-detail": async (env, payload) => recommendSuggestionDetail(env, payload),
  "recommend-suggestion-review": async (env, payload, ctx) => recommendSuggestionReview(env, payload, ctx),
};
