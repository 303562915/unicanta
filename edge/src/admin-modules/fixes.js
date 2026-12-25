// W9：描述修正、级别修正、包新增与三维度选票的后台动作。
//
// 读侧优先用既有并集视图（description_fixes_visible / level_fixes_visible /
// level_fix_ballots_visible / package_additions_visible），视图不存在时回退到本地表 + 快照的并集。
// 写侧只允许操作本地可写表（description_fixes / level_fixes / package_additions），快照行只读。
// 审核状态存 admin_fix_reviews；不碰任何投票明细，unknown 选票单独计数、不折叠成赞/踩。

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

const FIX_STATUSES = new Set(["pending", "approved", "rejected", "all"]);
const FIX_DOMAINS = new Set(["description", "level", "package"]);
const BALLOT_DIMENSIONS = new Set(["level", "impact", "system"]);

const DESCRIPTION_VIEW_FROM = `
  description_fixes_visible v
  LEFT JOIN admin_fix_reviews r ON r.domain = 'description' AND r.target_id = v.id
`;
const DESCRIPTION_UNION_FROM = `
  (
    SELECT
      s.id AS id, s.pkg AS pkg, s.body AS body, s.note AS note,
      s.author AS author, s.author_id AS author_id, s.applied AS applied,
      s.agrees + (SELECT count(*) FROM description_fix_votes rv WHERE rv.fix_id = s.id AND rv.agree = 1) AS agrees,
      s.disagrees + (SELECT count(*) FROM description_fix_votes rv WHERE rv.fix_id = s.id AND rv.agree = 0) AS disagrees,
      s.created_at AS created_at, s.updated_at AS updated_at
    FROM description_fixes_snapshot s
    WHERE NOT EXISTS (SELECT 1 FROM description_fixes l WHERE l.id = s.id)
    UNION ALL
    SELECT
      l.id AS id, l.pkg AS pkg, l.body AS body, l.note AS note,
      l.author AS author, l.author_id AS author_id, l.applied AS applied,
      (SELECT count(*) FROM description_fix_votes rv WHERE rv.fix_id = l.id AND rv.agree = 1) AS agrees,
      (SELECT count(*) FROM description_fix_votes rv WHERE rv.fix_id = l.id AND rv.agree = 0) AS disagrees,
      l.created_at AS created_at, l.updated_at AS updated_at
    FROM description_fixes l
  ) v
  LEFT JOIN admin_fix_reviews r ON r.domain = 'description' AND r.target_id = v.id
`;
const DESCRIPTION_SELECT = `
  v.id AS id, v.pkg AS pkg, v.body AS body, v.note AS note,
  v.author AS author, v.author_id AS author_id,
  v.agrees AS agrees, v.disagrees AS disagrees, v.applied AS applied,
  v.created_at AS created_at, v.updated_at AS updated_at,
  coalesce(r.status, 'pending') AS review_status,
  coalesce(r.reason, '') AS review_reason
`;

const LEVEL_VIEW_FROM = `
  level_fixes_visible v
  LEFT JOIN admin_fix_reviews r ON r.domain = 'level' AND r.target_id = v.id
`;
const LEVEL_UNION_FROM = `
  (
    SELECT
      s.id AS id, s.pkg AS pkg, s.removal AS removal, s.impact AS impact,
      s.system_app AS system_app, s.notes_json AS notes_json,
      s.author AS author, s.author_id AS author_id, s.applied AS applied,
      s.applied_at AS applied_at, s.created_at AS created_at, s.updated_at AS updated_at
    FROM level_fixes_snapshot s
    WHERE NOT EXISTS (SELECT 1 FROM level_fixes l WHERE l.id = s.id)
    UNION ALL
    SELECT
      l.id AS id, l.pkg AS pkg, l.removal AS removal, l.impact AS impact,
      l.system_app AS system_app,
      CASE WHEN l.note = '' THEN '{}' ELSE json_object('zh', l.note, 'en', l.note) END AS notes_json,
      l.author AS author, l.author_id AS author_id, l.applied AS applied,
      l.applied_at AS applied_at, l.created_at AS created_at, l.updated_at AS updated_at
    FROM level_fixes l
  ) v
  LEFT JOIN admin_fix_reviews r ON r.domain = 'level' AND r.target_id = v.id
`;
const LEVEL_SELECT = `
  v.id AS id, v.pkg AS pkg, v.removal AS removal, v.impact AS impact,
  v.system_app AS system_app, v.notes_json AS notes_json,
  v.author AS author, v.author_id AS author_id, v.applied AS applied,
  v.applied_at AS applied_at, v.created_at AS created_at, v.updated_at AS updated_at,
  coalesce(r.status, 'pending') AS review_status,
  coalesce(r.reason, '') AS review_reason
`;

const PACKAGE_VIEW_FROM = `
  package_additions_visible v
  LEFT JOIN admin_fix_reviews r ON r.domain = 'package' AND r.target_id = v.id
`;
const PACKAGE_UNION_FROM = `
  (
    SELECT
      s.id AS id, s.pkg AS pkg, s.name AS name, s.removal AS removal, s.notes AS notes,
      s.author AS author, s.author_id AS author_id, s.applied AS applied,
      s.applied_at AS applied_at, s.published AS published, s.published_at AS published_at,
      s.created_at AS created_at, s.updated_at AS updated_at
    FROM package_additions_snapshot s
    WHERE NOT EXISTS (SELECT 1 FROM package_additions a WHERE a.pkg = s.pkg)
    UNION ALL
    SELECT
      a.id AS id, a.pkg AS pkg, a.name AS name, a.removal AS removal, a.notes AS notes,
      a.author AS author, a.author_id AS author_id, a.applied AS applied,
      a.applied_at AS applied_at, a.published AS published, a.published_at AS published_at,
      a.created_at AS created_at, a.updated_at AS updated_at
    FROM package_additions a
  ) v
  LEFT JOIN admin_fix_reviews r ON r.domain = 'package' AND r.target_id = v.id
`;
const PACKAGE_SELECT = `
  v.id AS id, v.pkg AS pkg, v.name AS name, v.removal AS removal, v.notes AS notes,
  v.author AS author, v.author_id AS author_id, v.applied AS applied,
  v.applied_at AS applied_at, v.published AS published, v.published_at AS published_at,
  v.created_at AS created_at, v.updated_at AS updated_at,
  coalesce(r.status, 'pending') AS review_status,
  coalesce(r.reason, '') AS review_reason
`;

const FIX_TABLES = {
  description: { table: "description_fixes", snapshot: "description_fixes_snapshot" },
  level: { table: "level_fixes", snapshot: "level_fixes_snapshot" },
  package: { table: "package_additions", snapshot: "package_additions_snapshot" },
};

function parseTimeBound(value) {
  if (value === undefined || value === null || value === "") return { ok: true, value: null };
  const ms = typeof value === "number" ? value : Date.parse(String(value));
  if (!Number.isFinite(ms)) return { ok: false };
  return { ok: true, value: canonicalUtc(ms) };
}

function readStatus(value, allowed = FIX_STATUSES) {
  const status = String(value ?? "all").trim().toLowerCase();
  if (!allowed.has(status)) return null;
  return status;
}

function noteFromJson(value) {
  const parsed = safeJsonParse(value, null);
  if (typeof parsed === "string") return parsed;
  if (parsed && typeof parsed === "object") {
    for (const key of ["zh", "en"]) {
      if (typeof parsed[key] === "string" && parsed[key] !== "") return parsed[key];
    }
    for (const entry of Object.values(parsed)) {
      if (typeof entry === "string") return entry;
    }
  }
  return "";
}

function mapDescription(row) {
  return {
    id: String(row?.id ?? ""),
    pkg: row?.pkg ?? "",
    body: row?.body ?? "",
    note: row?.note ?? "",
    author: row?.author ?? "",
    author_id: row?.author_id ?? "",
    agrees: Number(row?.agrees ?? 0),
    disagrees: Number(row?.disagrees ?? 0),
    applied: Boolean(row?.applied),
    created_at: row?.created_at ?? "",
    updated_at: row?.updated_at ?? "",
    review_status: row?.review_status ?? "pending",
    review_reason: row?.review_reason ?? "",
  };
}

function mapLevel(row) {
  return {
    id: String(row?.id ?? ""),
    pkg: row?.pkg ?? "",
    removal: row?.removal ?? "",
    impact: row?.impact ?? "",
    system_app: row?.system_app === null || row?.system_app === undefined ? null : Number(row.system_app),
    note: noteFromJson(row?.notes_json),
    author: row?.author ?? "",
    author_id: row?.author_id ?? "",
    applied: Boolean(row?.applied),
    applied_at: row?.applied_at ?? null,
    created_at: row?.created_at ?? "",
    updated_at: row?.updated_at ?? "",
    review_status: row?.review_status ?? "pending",
    review_reason: row?.review_reason ?? "",
  };
}

function mapPackage(row) {
  return {
    id: String(row?.id ?? ""),
    pkg: row?.pkg ?? "",
    name: row?.name ?? "",
    removal: row?.removal ?? "",
    notes: row?.notes ?? "",
    author: row?.author ?? "",
    author_id: row?.author_id ?? "",
    applied: Boolean(row?.applied),
    applied_at: row?.applied_at ?? null,
    published: Boolean(row?.published),
    published_at: row?.published_at ?? null,
    created_at: row?.created_at ?? "",
    updated_at: row?.updated_at ?? "",
    review_status: row?.review_status ?? "pending",
    review_reason: row?.review_reason ?? "",
  };
}

function descriptionFilters(p) {
  const where = [];
  const binds = [];
  const q = cleanSearch(p.q ?? p.search ?? p.p_search);
  if (q !== "") {
    const like = `%${escapeLike(q)}%`;
    where.push(
      `(v.id = ? OR v.id LIKE ? ESCAPE '\\' OR v.pkg LIKE ? ESCAPE '\\'
        OR v.body LIKE ? ESCAPE '\\' OR v.author LIKE ? ESCAPE '\\')`,
    );
    binds.push(q, like, like, like, like);
  }
  const status = readStatus(p.status);
  if (status === null) return { error: "invalid_status" };
  if (status !== "all") {
    where.push("coalesce(r.status, 'pending') = ?");
    binds.push(status);
  }
  const pkg = cleanSearch(p.pkg, 200);
  if (pkg !== "") {
    where.push("v.pkg = ?");
    binds.push(pkg);
  }
  const from = parseTimeBound(p.from);
  if (!from.ok) return { error: "invalid_from" };
  if (from.value) {
    where.push("v.created_at >= ?");
    binds.push(from.value);
  }
  const to = parseTimeBound(p.to);
  if (!to.ok) return { error: "invalid_to" };
  if (to.value) {
    where.push("v.created_at <= ?");
    binds.push(to.value);
  }
  return { whereSql: where.length > 0 ? where.join(" AND ") : "1=1", binds };
}

async function listFixes(env, p, viewFrom, unionFrom, selectSql, filters, mapper, orderBy = "v.created_at DESC, v.id DESC") {
  if (filters.error) return json({ error: filters.error }, 400);
  const { limit, offset } = readPaging(p);
  let rows;
  let total;
  try {
    const result = await env.DB.prepare(
      `SELECT ${selectSql} FROM ${viewFrom} WHERE ${filters.whereSql} ORDER BY ${orderBy} LIMIT ? OFFSET ?`,
    ).bind(...filters.binds, limit, offset).all();
    const count = await env.DB.prepare(
      `SELECT count(*) AS n FROM ${viewFrom} WHERE ${filters.whereSql}`,
    ).bind(...filters.binds).first();
    rows = result.results ?? [];
    total = Number(count?.n ?? 0);
  } catch {
    const result = await env.DB.prepare(
      `SELECT ${selectSql} FROM ${unionFrom} WHERE ${filters.whereSql} ORDER BY ${orderBy} LIMIT ? OFFSET ?`,
    ).bind(...filters.binds, limit, offset).all();
    const count = await env.DB.prepare(
      `SELECT count(*) AS n FROM ${unionFrom} WHERE ${filters.whereSql}`,
    ).bind(...filters.binds).first();
    rows = result.results ?? [];
    total = Number(count?.n ?? 0);
  }
  return json(paged(rows.map(mapper), total, { limit, offset }));
}

async function fixesDescription(env, payload) {
  const p = payload ?? {};
  return listFixes(
    env,
    p,
    DESCRIPTION_VIEW_FROM,
    DESCRIPTION_UNION_FROM,
    DESCRIPTION_SELECT,
    descriptionFilters(p),
    mapDescription,
  );
}

async function fixesLevel(env, payload) {
  const p = payload ?? {};
  const where = [];
  const binds = [];
  const q = cleanSearch(p.q ?? p.search ?? p.p_search);
  if (q !== "") {
    const like = `%${escapeLike(q)}%`;
    where.push(
      `(v.id = ? OR v.id LIKE ? ESCAPE '\\' OR v.pkg LIKE ? ESCAPE '\\'
        OR v.notes_json LIKE ? ESCAPE '\\' OR v.author LIKE ? ESCAPE '\\')`,
    );
    binds.push(q, like, like, like, like);
  }
  const status = readStatus(p.status);
  if (status === null) return json({ error: "invalid_status" }, 400);
  if (status !== "all") {
    where.push("coalesce(r.status, 'pending') = ?");
    binds.push(status);
  }
  const pkg = cleanSearch(p.pkg, 200);
  if (pkg !== "") {
    where.push("v.pkg = ?");
    binds.push(pkg);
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
  return listFixes(
    env,
    p,
    LEVEL_VIEW_FROM,
    LEVEL_UNION_FROM,
    LEVEL_SELECT,
    { whereSql: where.length > 0 ? where.join(" AND ") : "1=1", binds },
    mapLevel,
  );
}

function ballotSourceSql(useView) {
  if (useView) return "level_fix_ballots_visible";
  return `(
    SELECT
      s.pkg AS pkg, s.dimension AS dimension, s.choice AS choice,
      s.votes
        + (SELECT count(*) FROM level_fix_ballots b
            WHERE b.pkg = s.pkg AND b.dimension = s.dimension AND b.choice = s.choice)
        - (SELECT count(*) FROM level_fix_ballots b
            WHERE b.pkg = s.pkg AND b.dimension = s.dimension AND b.baseline_choice = s.choice) AS votes
    FROM level_fix_ballots_snapshot s
    UNION ALL
    SELECT
      b.pkg AS pkg, b.dimension AS dimension, b.choice AS choice,
      count(*) - coalesce(sum(CASE WHEN b.baseline_choice = b.choice THEN 1 ELSE 0 END), 0) AS votes
    FROM level_fix_ballots b
    WHERE NOT EXISTS (
      SELECT 1 FROM level_fix_ballots_snapshot s
       WHERE s.pkg = b.pkg AND s.dimension = b.dimension AND s.choice = b.choice
    )
    GROUP BY b.pkg, b.dimension, b.choice
  )`;
}

async function readBallotGroups(env, sourceSql, pkg, dimension, limit, offset) {
  const grouped = `
    SELECT pkg, dimension, choice, SUM(votes) AS votes
      FROM ${sourceSql}
     WHERE (? = '' OR pkg = ?) AND (? = '' OR dimension = ?)
     GROUP BY pkg, dimension, choice
  `;
  const result = await env.DB.prepare(
    `SELECT pkg, dimension, json_group_object(choice, votes) AS choices_json
       FROM (${grouped}) grouped
      GROUP BY pkg, dimension
      ORDER BY pkg ASC, dimension ASC
      LIMIT ? OFFSET ?`,
  ).bind(pkg, pkg, dimension, dimension, limit, offset).all();
  const count = await env.DB.prepare(
    `SELECT count(*) AS n
       FROM (
         SELECT 1 FROM ${sourceSql}
          WHERE (? = '' OR pkg = ?) AND (? = '' OR dimension = ?)
          GROUP BY pkg, dimension
       )`,
  ).bind(pkg, pkg, dimension, dimension).first();
  return { rows: result.results ?? [], total: Number(count?.n ?? 0) };
}

async function fixesLevelBallots(env, payload) {
  const p = payload ?? {};
  const pkg = cleanSearch(p.pkg, 200);
  const dimension = cleanSearch(p.dimension, 20).toLowerCase();
  if (dimension !== "" && !BALLOT_DIMENSIONS.has(dimension)) {
    return json({ error: "invalid_dimension" }, 400);
  }
  const { limit, offset } = readPaging(p);
  let data;
  try {
    data = await readBallotGroups(env, ballotSourceSql(true), pkg, dimension, limit, offset);
  } catch {
    data = await readBallotGroups(env, ballotSourceSql(false), pkg, dimension, limit, offset);
  }
  const items = data.rows.map((row) => {
    const parsed = safeJsonParse(row.choices_json, null);
    const choices = {};
    if (parsed && typeof parsed === "object" && !Array.isArray(parsed)) {
      for (const [choice, votes] of Object.entries(parsed)) {
        const n = Number(votes);
        choices[choice] = Number.isFinite(n) ? n : 0;
      }
    }
    choices.unknown = Number.isFinite(Number(choices.unknown)) ? Number(choices.unknown) : 0;
    const total = Object.values(choices).reduce((sum, n) => sum + Number(n || 0), 0);
    const unknown = Number(choices.unknown ?? 0);
    return {
      pkg: row.pkg ?? "",
      dimension: row.dimension ?? "",
      choices,
      total,
      decided_total: total - unknown,
      unknown,
    };
  });
  return json(paged(items, data.total, { limit, offset }));
}

async function fixesPackages(env, payload) {
  const p = payload ?? {};
  const where = [];
  const binds = [];
  const q = cleanSearch(p.q ?? p.search ?? p.p_search);
  if (q !== "") {
    const like = `%${escapeLike(q)}%`;
    where.push(
      `(v.id = ? OR v.id LIKE ? ESCAPE '\\' OR v.pkg LIKE ? ESCAPE '\\'
        OR v.name LIKE ? ESCAPE '\\' OR v.author LIKE ? ESCAPE '\\')`,
    );
    binds.push(q, like, like, like, like);
  }
  const status = readStatus(p.status);
  if (status === null) return json({ error: "invalid_status" }, 400);
  if (status !== "all") {
    where.push("coalesce(r.status, 'pending') = ?");
    binds.push(status);
  }
  const pkg = cleanSearch(p.pkg, 200);
  if (pkg !== "") {
    where.push("v.pkg = ?");
    binds.push(pkg);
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
  return listFixes(
    env,
    p,
    PACKAGE_VIEW_FROM,
    PACKAGE_UNION_FROM,
    PACKAGE_SELECT,
    { whereSql: where.length > 0 ? where.join(" AND ") : "1=1", binds },
    mapPackage,
  );
}

async function fixReview(env, payload, ctx) {
  const roleError = requireRole(ctx, ["content"]);
  if (roleError) return roleError;
  const p = payload ?? {};
  const domain = String(p.domain ?? "").trim().toLowerCase();
  if (!FIX_DOMAINS.has(domain)) return json({ error: "invalid_domain" }, 400);
  const id = parseId(p.id);
  if (!id) return json({ error: "invalid_id" }, 400);
  const action = String(p.action ?? "").trim().toLowerCase();
  if (!["approve", "reject", "reopen"].includes(action)) {
    return json({ error: "invalid_action" }, 400);
  }
  const reason = cleanSearch(p.reason, 300);
  const conf = FIX_TABLES[domain];

  // description_fixes 没有 applied_at 列；level_fixes / package_additions 才有。
  const target = domain === "description"
    ? await env.DB.prepare(
      "SELECT id, applied FROM description_fixes WHERE id = ?",
    ).bind(id).first()
    : await env.DB.prepare(
      `SELECT id, applied, applied_at FROM ${conf.table} WHERE id = ?`,
    ).bind(id).first();
  if (!target) {
    const snapshot = await env.DB.prepare(
      `SELECT id FROM ${conf.snapshot} WHERE id = ?`,
    ).bind(id).first();
    if (snapshot) return json({ error: "snapshot_readonly" }, 400);
    return json({ error: "not_found" }, 404);
  }

  const beforeReview = await env.DB.prepare(
    "SELECT status, reason FROM admin_fix_reviews WHERE domain = ? AND target_id = ?",
  ).bind(domain, id).first();
  const now = canonicalUtc();
  let result;
  if (action === "approve") {
    if (domain === "level") {
      result = await env.DB.prepare(
        "UPDATE level_fixes SET applied = 1, applied_at = ? WHERE id = ?",
      ).bind(now, id).run();
    } else {
      result = await env.DB.prepare(
        `UPDATE ${conf.table} SET applied = 1 WHERE id = ?`,
      ).bind(id).run();
    }
  } else {
    result = await env.DB.prepare(
      `UPDATE ${conf.table} SET applied = 0 WHERE id = ?`,
    ).bind(id).run();
  }
  if (Number(result?.meta?.changes ?? 0) !== 1) return json({ error: "conflict" }, 409);

  const status = action === "approve" ? "approved" : action === "reject" ? "rejected" : "pending";
  await env.DB.prepare(
    `INSERT INTO admin_fix_reviews (domain, target_id, status, reason, reviewed_at)
     VALUES (?, ?, ?, ?, ?)
     ON CONFLICT(domain, target_id) DO UPDATE SET
       status = excluded.status,
       reason = excluded.reason,
       reviewed_at = excluded.reviewed_at`,
  ).bind(domain, id, status, reason, now).run();

  await auditEvent(env, ctx, {
    action: "fix-review",
    domain: "fixes",
    targetId: `${domain}:${id}`,
    detail: reason || `action=${action}`,
    reason,
    before: {
      applied: Boolean(target.applied),
      applied_at: target.applied_at ?? null,
      review_status: beforeReview?.status ?? "pending",
      reason: beforeReview?.reason ?? "",
    },
    after: {
      applied: action === "approve",
      applied_at: domain === "level" && action === "approve" ? now : (target.applied_at ?? null),
      review_status: status,
      reason,
    },
  });
  return json({ ok: true, domain, id, status });
}

export const actions = {
  "fixes-description": async (env, payload) => fixesDescription(env, payload),
  "fixes-level": async (env, payload) => fixesLevel(env, payload),
  "fixes-level-ballots": async (env, payload) => fixesLevelBallots(env, payload),
  "fixes-packages": async (env, payload) => fixesPackages(env, payload),
  "fix-review": async (env, payload, ctx) => fixReview(env, payload, ctx),
};
