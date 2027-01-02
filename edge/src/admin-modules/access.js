import {
  ADMIN_ROLES,
  auditEvent,
  canonicalUtc,
  cleanSearch,
  escapeLike,
  json,
  paged,
  readPaging,
  requireRole,
  roleAllowed,
} from "../admin-core.js";

const ROLE_DESCRIPTIONS = {
  superadmin: "完整管理权限；可管理后台凭据与角色。",
  system: "系统配置、诊断、积分和管理工具；不可管理管理员凭据。",
  content: "社区内容、推荐目录与修正审核。",
  airport: "机场目录、机场评价与科研助手申请审核（含非系统应用清单）。",
  sponsor: "赞助申报审核及赞助榜管理。",
  readonly: "只读查看后台数据与审计记录。",
};

function validateHash(value) {
  return typeof value === "string" && /^[0-9a-f]{64}$/.test(value);
}

function readReason(payload, fallback) {
  if (payload.reason === undefined || payload.reason === null || payload.reason === "") return fallback;
  if (typeof payload.reason !== "string" || payload.reason.length > 300) return null;
  return payload.reason.trim();
}

function requireSuperadmin(ctx, action) {
  const denied = requireRole(ctx, []);
  if (denied) return denied;
  if (ctx?.role !== "superadmin" || !roleAllowed(ctx.role, action)) return json({ error: "forbidden" }, 403);
  return null;
}

function changesOf(result) {
  return Number(result?.meta?.changes ?? result?.changes ?? 0);
}

async function allRows(statement) {
  const result = await statement.all();
  return Array.isArray(result) ? result : (result?.results ?? []);
}

export const actions = {
  "access-list": async (env, payload = {}) => {
    const rawQ = payload.q;
    if (rawQ !== undefined && rawQ !== null && typeof rawQ !== "string") return json({ error: "invalid_search" }, 400);
    if (typeof rawQ === "string" && rawQ.length > 80) return json({ error: "invalid_search" }, 400);
    const q = cleanSearch(rawQ);
    const status = payload.status ?? "";
    if (status !== "" && status !== "active" && status !== "revoked") return json({ error: "invalid_status" }, 400);
    const paging = readPaging(payload);
    const conditions = [];
    const params = [];
    if (q) {
      const pattern = `%${escapeLike(q)}%`;
      conditions.push("(c.label LIKE ? ESCAPE '\\' OR substr(c.token_sha256, 1, 8) LIKE ? ESCAPE '\\')");
      params.push(pattern, pattern);
    }
    if (status === "active") conditions.push("c.revoked_at IS NULL");
    if (status === "revoked") conditions.push("c.revoked_at IS NOT NULL");
    const where = conditions.length ? `WHERE ${conditions.join(" AND ")}` : "";
    try {
      const totalRow = await env.DB.prepare(`SELECT count(*) AS total FROM admin_credential c ${where}`).bind(...params).first();
      const items = await allRows(env.DB.prepare(
        `SELECT substr(c.token_sha256, 1, 8) AS short_hash, c.label, c.created_at, c.revoked_at,
                coalesce(r.role, 'superadmin') AS role
           FROM admin_credential c
           LEFT JOIN admin_credential_roles r ON r.token_sha256 = c.token_sha256
           ${where}
          ORDER BY c.created_at DESC, c.token_sha256 ASC
          LIMIT ? OFFSET ?`,
      ).bind(...params, paging.limit, paging.offset));
      return json(paged(items, totalRow?.total ?? 0, paging));
    } catch {
      return json({ error: "access_unavailable" }, 503);
    }
  },

  "access-roles": async () => json({
    roles: ADMIN_ROLES.map((role) => ({ role, description: ROLE_DESCRIPTIONS[role] })),
  }),

  "access-create": async (env, payload = {}, ctx = {}) => {
    const denied = requireSuperadmin(ctx, "access-create");
    if (denied) return denied;
    const label = typeof payload.label === "string" ? payload.label.trim() : null;
    const tokenHash = payload.token_sha256;
    const role = payload.role;
    const reason = readReason(payload, "创建管理员凭据");
    if (label === null || label.length > 64 || !validateHash(tokenHash) || !ADMIN_ROLES.includes(role) || reason === null) {
      return json({ error: "invalid_input" }, 400);
    }
    try {
      const existing = await env.DB.prepare(
        `SELECT c.label, c.created_at, c.revoked_at, r.role
           FROM admin_credential c
           LEFT JOIN admin_credential_roles r ON r.token_sha256 = c.token_sha256
          WHERE c.token_sha256 = ?`,
      ).bind(tokenHash).first();
      if (existing && existing.revoked_at === null) return json({ error: "conflict" }, 409);

      const now = canonicalUtc();
      const results = await env.DB.batch([
        env.DB.prepare(
          `INSERT INTO admin_credential (token_sha256, label, created_at, revoked_at)
           VALUES (?, ?, ?, NULL)
           ON CONFLICT(token_sha256) DO UPDATE SET label = excluded.label, created_at = excluded.created_at, revoked_at = NULL
           WHERE admin_credential.revoked_at IS NOT NULL`,
        ).bind(tokenHash, label, now),
        env.DB.prepare(
          `INSERT INTO admin_credential_roles (token_sha256, role, updated_at)
           SELECT ?, ?, ? WHERE EXISTS (
             SELECT 1 FROM admin_credential WHERE token_sha256 = ? AND revoked_at IS NULL AND created_at = ?
           )
           ON CONFLICT(token_sha256) DO UPDATE SET role = excluded.role, updated_at = excluded.updated_at
           WHERE EXISTS (
             SELECT 1 FROM admin_credential c
              WHERE c.token_sha256 = admin_credential_roles.token_sha256 AND c.revoked_at IS NULL AND c.created_at = ?
           )`,
        ).bind(tokenHash, role, now, tokenHash, now, now),
      ]);
      if (!Array.isArray(results) || changesOf(results[0]) === 0) return json({ error: "conflict" }, 409);
      await auditEvent(env, ctx, {
        action: "access-create",
        domain: "access",
        targetId: `sha256:${tokenHash.slice(0, 8)}`,
        reason,
        before: existing ? { label: existing.label, role: existing.role ?? "superadmin", revoked: true } : null,
        after: { label, role, revoked: false },
      });
      return json({ ok: true, token_sha256_short: tokenHash.slice(0, 8), label, role });
    } catch {
      return json({ error: "access_unavailable" }, 503);
    }
  },

  "access-revoke": async (env, payload = {}, ctx = {}) => {
    const denied = requireSuperadmin(ctx, "access-revoke");
    if (denied) return denied;
    const tokenHash = payload.token_sha256;
    const reason = readReason(payload, "吊销管理员凭据");
    if (!validateHash(tokenHash) || reason === null) return json({ error: "invalid_input" }, 400);
    const now = canonicalUtc();
    try {
      const result = await env.DB.prepare(
        "UPDATE admin_credential SET revoked_at = ? WHERE token_sha256 = ? AND revoked_at IS NULL",
      ).bind(now, tokenHash).run();
      if (changesOf(result) === 0) return json({ error: "not_found" }, 404);
      await auditEvent(env, ctx, {
        action: "access-revoke",
        domain: "access",
        targetId: `sha256:${tokenHash.slice(0, 8)}`,
        reason,
        before: { revoked: false },
        after: { revoked: true, revoked_at: now },
      });
      return json({ ok: true, revoked: true });
    } catch {
      return json({ error: "access_unavailable" }, 503);
    }
  },

  "access-role-set": async (env, payload = {}, ctx = {}) => {
    const denied = requireSuperadmin(ctx, "access-role-set");
    if (denied) return denied;
    const tokenHash = payload.token_sha256;
    const role = payload.role;
    const reason = readReason(payload, "调整管理员角色");
    if (!validateHash(tokenHash) || !ADMIN_ROLES.includes(role) || reason === null) return json({ error: "invalid_input" }, 400);
    const now = canonicalUtc();
    try {
      const prior = await env.DB.prepare(
        "SELECT r.role FROM admin_credential c LEFT JOIN admin_credential_roles r ON r.token_sha256 = c.token_sha256 WHERE c.token_sha256 = ? AND c.revoked_at IS NULL",
      ).bind(tokenHash).first();
      if (!prior) return json({ error: "not_found" }, 404);
      const result = await env.DB.prepare(
        `INSERT INTO admin_credential_roles (token_sha256, role, updated_at)
         SELECT ?, ?, ? WHERE EXISTS (
           SELECT 1 FROM admin_credential WHERE token_sha256 = ? AND revoked_at IS NULL
         )
         ON CONFLICT(token_sha256) DO UPDATE SET role = excluded.role, updated_at = excluded.updated_at
         WHERE EXISTS (
           SELECT 1 FROM admin_credential WHERE token_sha256 = excluded.token_sha256 AND revoked_at IS NULL
         )`,
      ).bind(tokenHash, role, now, tokenHash).run();
      if (changesOf(result) === 0) return json({ error: "not_found" }, 404);
      await auditEvent(env, ctx, {
        action: "access-role-set",
        domain: "access",
        targetId: `sha256:${tokenHash.slice(0, 8)}`,
        reason,
        before: { role: prior.role ?? "superadmin" },
        after: { role },
      });
      return json({ ok: true, role });
    } catch {
      return json({ error: "access_unavailable" }, 503);
    }
  },
};
