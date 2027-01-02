// 管理后台模块共享工具：响应、参数校验、分页、角色判定与审计。
// 所有模块只通过本文件使用这些工具，避免各域重复实现。

export const ADMIN_ROLES = ["superadmin", "system", "content", "airport", "sponsor", "readonly"];

export const MAX_LIMIT = 200;
export const MAX_OFFSET = 100000;
export const MAX_SEARCH_LENGTH = 80;
export const MAX_REASON_LENGTH = 300;
export const MAX_DETAIL_LENGTH = 2000;
export const MAX_BODY_BYTES = 16 * 1024;

export const BASE_HEADERS = {
  "Cache-Control": "no-store",
  "Content-Type": "application/json; charset=utf-8",
  "X-Content-Type-Options": "nosniff",
  "Referrer-Policy": "no-referrer",
};

export function json(value, status = 200, headers = {}) {
  return new Response(JSON.stringify(value), {
    status,
    headers: { ...BASE_HEADERS, ...headers },
  });
}

export function canonicalUtc(now = Date.now()) {
  const iso = new Date(now).toISOString();
  return `${iso.slice(0, 19)}${iso.slice(19, 23)}000Z`;
}

export function parseId(value) {
  if (typeof value === "number" && Number.isSafeInteger(value) && value > 0) return String(value);
  if (typeof value === "string" && /^[1-9][0-9]{0,19}$/.test(value.trim())) return value.trim();
  return null;
}

export function parseUserId(value) {
  return parseId(value);
}

export function parseHidden(value) {
  if (value === true || value === 1 || value === "1" || value === "true") return true;
  if (value === false || value === 0 || value === "0" || value === "false") return false;
  return null;
}

export function clampInt(value, fallback, min, max) {
  const number = Number(value);
  if (!Number.isFinite(number)) return fallback;
  return Math.min(max, Math.max(min, Math.trunc(number)));
}

export function cleanSearch(value, max = MAX_SEARCH_LENGTH) {
  return String(value ?? "").trim().slice(0, max);
}

export function escapeLike(value) {
  return value.replace(/[\\%_]/g, (char) => `\\${char}`);
}

export function readPaging(payload, { defaultLimit = 50, maxLimit = MAX_LIMIT } = {}) {
  const limit = clampInt(payload.limit ?? payload.p_limit, defaultLimit, 1, maxLimit);
  const offset = clampInt(payload.offset ?? payload.p_offset, 0, 0, MAX_OFFSET);
  return { limit, offset };
}

export function paged(items, total, { limit, offset }, extra = {}) {
  const count = Number(total ?? 0);
  return {
    items,
    total: count,
    limit,
    offset,
    has_more: offset + items.length < count,
    ...extra,
  };
}

export function normalizeIso(value, fallback = null) {
  if (typeof value !== "string" && typeof value !== "number") return fallback;
  const ms = typeof value === "number" ? value : Date.parse(value);
  if (!Number.isFinite(ms)) return fallback;
  return canonicalUtc(ms);
}

export function safeJsonParse(value, fallback = null) {
  if (typeof value !== "string" || value.trim() === "") return fallback;
  try {
    return JSON.parse(value);
  } catch {
    return fallback;
  }
}

export function maskSecret(value, visible = 4) {
  const text = String(value ?? "");
  if (text.length <= visible) return "*".repeat(text.length);
  return `${"*".repeat(Math.min(8, text.length - visible))}${text.slice(-visible)}`;
}

export function csvCell(value) {
  let text = value === null || value === undefined ? "" : String(value);
  if (/^[=+\-@\t\r]/.test(text)) text = `'${text}`;
  return `"${text.replace(/"/g, '""')}"`;
}

export function toCsv(rows, columns) {
  const header = columns.map((column) => csvCell(column.label)).join(",");
  const lines = rows.map((row) => columns.map((column) => csvCell(column.get(row))).join(","));
  return [header, ...lines].join("\r\n");
}

// 只读动作：任何有效管理员角色都可执行。
const READ_ACTIONS = new Set([
  "check", "admin-me", "stats", "dashboard", "users", "user-detail", "bans",
  "users-v2", "user-detail-v2", "bans-v2",
  "airports-v2", "airports-archived", "airport-detail", "airport-comments-v2", "airport-comment-detail",
  "airport-review-airports-v2", "airport-comment-history",
  "crowd-airports-v2",
  "content", "content-list", "content-detail", "content-context",
  "comment-reports-v2", "comment-report-detail",
  "bug-reports-list", "bug-report-detail",
  "shared-plans", "shared-plan-detail", "shared-plan-comments",
  "chat-groups", "chat-group-detail", "chat-group-members", "chat-messages",
  "airport-comments", "airport-review-airports", "airports", "airport-catalog-signups",
  "sponsor-claims", "sponsor-claims-v2", "sponsor-claim-detail", "sponsor-entries", "sponsor-entry-detail",
  "promotion-ambassador-claims",
  "recommend-catalog", "recommend-catalog-history", "recommend-suggestions", "recommend-suggestion-detail",
  "fixes-description", "fixes-level", "fixes-packages", "fixes-level-ballots",
  "points-accounts", "points-ledger", "points-offers", "points-orders", "points-codes", "points-checkins",
  "hyperos-releases", "hyperos-devices", "hyperos-reviews", "hyperos-topics", "hyperos-subscriptions", "hyperos-metadata",
  "diagnostics-list", "diagnostics-summary", "diagnostics-detail",
  "audit-log", "audit-detail", "audit-stats",
  "system-config", "system-config-history", "release-info", "config-inventory",
  "research-entry-config",
  "access-list", "access-roles",
  "tools-quality", "tools-export", "tools-batch-preview",
]);

// 写动作 -> 允许的角色（superadmin 始终允许）。
const WRITE_ROLES = new Map();

function allow(action, roles) {
  WRITE_ROLES.set(action, new Set(roles));
}

for (const action of [
  "content-moderate", "shared-plan-moderate", "shared-plan-comment-moderate",
  "chat-group-update", "chat-message-moderate", "chat-member-remove", "chat-member-restore",
  "recommend-catalog-save", "recommend-catalog-delete", "recommend-catalog-rollback", "recommend-suggestion-review",
  "fix-review", "hyperos-review-moderate",
]) allow(action, ["content"]);

for (const action of [
  "airport-save", "airport-copy", "airport-order", "airport-approve", "airport-votes-set",
  "airport-comment-visibility", "airport-comment-visibility-v2",
  "airport-soft-delete", "airport-restore",
  "crowd-airport-save", "crowd-airport-archive", "crowd-airport-restore",
  // 私密申请的列表和详情也要求审核权限，不放入所有角色可读的 READ_ACTIONS。
  "research-applications", "research-application-detail", "research-application-review",
]) allow(action, ["airport"]);

for (const action of ["sponsor-claim-review", "sponsor-claim-review-v2", "sponsor-entry-update", "sponsor-entry-delete", "sponsor-claim-reopen", "promotion-ambassador-review"]) {
  allow(action, ["sponsor"]);
}

for (const action of [
  "ban", "unban", "ban-v2", "unban-v2", "user-note-save", "user-title-grant", "user-titles-save",
  "points-adjust", "points-offer-save", "points-offer-toggle", "points-codes-import",
  "points-codes-void", "points-order-update",
  "diagnostics-note-save",
  "system-config-save", "system-config-publish", "system-config-rollback",
  "research-entry-config-save",
  "access-create", "access-revoke", "access-role-set",
  "tools-batch", "tools-quality-fix",
]) allow(action, ["system"]);

for (const action of ["access-create", "access-revoke", "access-role-set"]) {
  allow(action, []);
}
allow("comment-report-action", ["content", "system"]);
allow("bug-report-status", ["content", "system"]);
allow("bug-report-reply", ["content", "system"]);
allow("bug-report-soft-delete", ["content", "system"]);
allow("bug-report-restore", ["content", "system"]);
allow("bug-report-permanent-delete", ["system"]);

export function roleAllowed(role, action) {
  if (role === "superadmin") return true;
  if (action === "access-list") return role === "system";
  if (READ_ACTIONS.has(action)) return true;
  const allowed = WRITE_ROLES.get(action);
  if (!allowed) return false;
  return allowed.has(role);
}

export function requireRole(ctx, roles = []) {
  const role = ctx?.role ?? "readonly";
  if (role === "superadmin") return null;
  if (roles.length === 0) return json({ error: "forbidden" }, 403);
  if (!roles.includes(role)) return json({ error: "forbidden" }, 403);
  return null;
}

export async function roleForHash(env, hash, { strict = false, environmentAdmin = false } = {}) {
  try {
    const row = await env.DB.prepare("SELECT role FROM admin_credential_roles WHERE token_sha256 = ?")
      .bind(hash)
      .first();
    if (row && ADMIN_ROLES.includes(String(row.role))) return String(row.role);
    // 只有环境管理员可不经角色初始化直接审核私密申请。
    if (strict && (row || !environmentAdmin)) return null;
  } catch {
    if (strict) return null;
    // 角色表尚未建时退回 superadmin（与旧行为一致）。
  }
  return "superadmin";
}

export async function auditEvent(env, ctx, entry) {
  const now = entry.at ?? canonicalUtc();
  const action = String(entry.action ?? "").slice(0, 60);
  const domain = String(entry.domain ?? "").slice(0, 40);
  const targetId = String(entry.targetId ?? entry.target_id ?? "").slice(0, 120);
  const detail = String(entry.detail ?? entry.reason ?? "").slice(0, 300);
  const actor = String(entry.actor ?? ctx?.actor ?? "admin").slice(0, 80);
  const role = String(entry.role ?? ctx?.role ?? "").slice(0, 40);
  const result = entry.result === "failed" || entry.result === "partial" ? entry.result : "ok";
  const before = entry.before === undefined ? "" : String(typeof entry.before === "string" ? entry.before : JSON.stringify(entry.before)).slice(0, 2000);
  const after = entry.after === undefined ? "" : String(typeof entry.after === "string" ? entry.after : JSON.stringify(entry.after)).slice(0, 2000);
  const statements = [];
  try {
    statements.push(
      env.DB.prepare(
        "INSERT INTO admin_audit_log (action, domain, target_id, detail, created_at) VALUES (?, ?, ?, ?, ?)",
      ).bind(action.slice(0, 40), domain, targetId.slice(0, 80), detail, now),
    );
  } catch {
    // ignore prepare failure
  }
  try {
    statements.push(
      env.DB.prepare(
        `INSERT INTO admin_audit_events
           (action, domain, target_id, actor, role, result, reason, before_json, after_json, created_at)
         VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)`,
      ).bind(action, domain, targetId, actor, role, result, detail, before, after, now),
    );
  } catch {
    // ignore prepare failure
  }
  if (statements.length === 0) return;
  try {
    await env.DB.batch(statements);
  } catch {
    // 审计失败不改变已完成的动作结果。
  }
}

export function registerModuleActions(registry, actions) {
  for (const [name, handler] of Object.entries(actions)) {
    if (typeof handler !== "function") continue;
    registry.set(name, handler);
  }
}
