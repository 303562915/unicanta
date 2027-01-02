import { bannedUserId, identityConfigured, resolveIdentity } from "./identity.js";
import { notifyBugReportUserReply } from "./comment-email.js";

export const BUG_REPORT_STATUSES = new Set(["pending", "accepted", "fixed", "rejected"]);
export const BUG_REPORT_COLUMNS =
  "CAST(id AS TEXT) AS id, title, body, images, status, created_at, updated_at, deleted_at, permanent_deleting_at";

const SCOPES = new Set(["all", "fixed", "mine"]);
const UUID = /^[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$/;
const IMAGE_FILE_PREFIX = "https://cloudflare-imgbed-erh.pages.dev/file/";
const IMAGE_PREFIX = IMAGE_FILE_PREFIX + "unicanta/bug-feedback/";
const IMAGE_NAME = /^[0-9a-f]{64}[.](jpg|png|gif|webp)$/;
const MAX_BODY_BYTES = 32 * 1024;
const MAX_IMAGES = 5;
const MAX_LIST = 50;
const CREATE_QUOTA = 5;
const RESPONSE_HEADERS = {
  "Access-Control-Allow-Origin": "*",
  "Cache-Control": "private, no-store",
  "Content-Type": "application/json; charset=utf-8",
  "X-Content-Type-Options": "nosniff",
};

function json(value, status = 200, headers = {}) {
  return new Response(JSON.stringify(value), { status, headers: { ...RESPONSE_HEADERS, ...headers } });
}

export function bugReportId(value) {
  if (typeof value !== "string" || !/^[1-9][0-9]{0,18}$/.test(value)) return null;
  return value.length < 19 || value <= "9223372036854775807" ? value : null;
}

export function bugReportImages(row) {
  return JSON.parse(row.images);
}

export function bugReportImageId(value) {
  if (typeof value !== "string" || !value.startsWith(IMAGE_PREFIX)) return null;
  const relative = value.slice(IMAGE_FILE_PREFIX.length);
  const parts = relative.slice("unicanta/bug-feedback/".length).split("/");
  if (parts.length !== 2 || !UUID.test(parts[0]) || !IMAGE_NAME.test(parts[1])) return null;
  return relative;
}

function publicItem(row, replies = []) {
  return {
    id: row.id,
    title: row.title,
    body: row.body,
    images: bugReportImages(row),
    status: row.status,
    createdAt: row.created_at,
    updatedAt: row.updated_at,
    replies,
  };
}

export function bugReportPublicReply(row) {
  return {
    id: String(row.id),
    authorType: row.author_type,
    authorName: row.author_name || (row.author_type === "admin" ? "UniCanta 管理员" : "反馈用户"),
    body: row.body,
    createdAt: row.created_at,
  };
}

export async function bugReportRepliesFor(env, reportId) {
  const result = await env.DB.prepare(
    `SELECT id, author_type, author_name, body, created_at
       FROM bug_report_replies
      WHERE report_id = ?
      ORDER BY id ASC
      LIMIT 200`,
  ).bind(reportId).all();
  return (result?.results ?? []).map(bugReportPublicReply);
}

async function authenticated(request, env) {
  if (!identityConfigured(env)) return json({ error: "service_unavailable" }, 503);
  const identity = await resolveIdentity(request, env);
  if (!identity) return json({ error: "identity_required" }, 401);
  if (await bannedUserId(env, identity.userId)) return json({ error: "banned" }, 403);
  return identity.userId;
}

async function listReports(request, env) {
  const query = new URL(request.url).searchParams;
  const scope = query.get("scope") ?? "all";
  const limit = Number(query.get("limit") ?? "30");
  const before = query.get("before");
  if (!SCOPES.has(scope) || !Number.isInteger(limit) || limit < 1 || limit > MAX_LIST ||
      (before !== null && !bugReportId(before))) {
    return json({ error: "invalid_query" }, 400);
  }

  const where = ["deleted_at IS NULL"];
  const binds = [];
  if (scope === "mine") {
    const userId = await authenticated(request, env);
    if (userId instanceof Response) return userId;
    where.push("user_id = ?");
    binds.push(userId);
  } else if (scope === "fixed") {
    where.push("status = 'fixed'");
  } else {
    where.push("status <> 'fixed'");
  }
  if (before !== null) {
    where.push("id < CAST(? AS INTEGER)");
    binds.push(before);
  }
  const filter = where.length ? `WHERE ${where.join(" AND ")}` : "";
  const { results } = await env.DB.prepare(
    `SELECT ${BUG_REPORT_COLUMNS} FROM bug_reports ${filter} ORDER BY bug_reports.id DESC LIMIT ?`,
  ).bind(...binds, limit + 1).all();
  const rows = results.slice(0, limit);
  const items = await Promise.all(rows.map(async (row) => publicItem(row, await bugReportRepliesFor(env, row.id))));
  return json({ items, nextBefore: results.length > limit ? items.at(-1).id : null });
}

async function readPayload(request) {
  const reader = request.body?.getReader();
  if (!reader) return null;
  const decoder = new TextDecoder("utf-8", { fatal: true });
  let length = 0;
  let text = "";
  try {
    while (true) {
      const { done, value } = await reader.read();
      if (done) break;
      length += value.byteLength;
      if (length > MAX_BODY_BYTES) {
        await reader.cancel();
        return null;
      }
      text += decoder.decode(value, { stream: true });
    }
    return JSON.parse(text + decoder.decode());
  } catch {
    return null;
  } finally {
    reader.releaseLock();
  }
}

function validate(payload) {
  const { requestId, title, body, images } = payload ?? {};
  if (typeof requestId !== "string" || requestId.length !== 36 || !UUID.test(requestId) ||
      typeof title !== "string" || typeof body !== "string" || !Array.isArray(images) ||
      images.length > MAX_IMAGES || new Set(images).size !== images.length) return null;
  const cleanTitle = title.trim();
  const cleanBody = body.trim();
  if (!cleanTitle || cleanTitle.length > 100 || !cleanBody || cleanBody.length > 4000 ||
      cleanTitle.includes("\0") || cleanBody.includes("\0")) return null;
  const folder = `${IMAGE_PREFIX}${requestId}/`;
  if (!images.every((url) => typeof url === "string" && url === url.trim() &&
      url.startsWith(folder) && IMAGE_NAME.test(url.slice(folder.length)))) return null;
  return { requestId, title: cleanTitle, body: cleanBody, images: JSON.stringify(images) };
}

function replay(row, input) {
  if (!row || row.deleted_at) return json({ error: "not_found" }, 404);
  if (row.title !== input.title || row.body !== input.body || row.images !== input.images) {
    return json({ error: "request_id_conflict" }, 409);
  }
  return json({ item: publicItem(row) });
}

function replyPayload(payload) {
  const reportId = bugReportId(payload?.reportId ?? payload?.report_id);
  const body = typeof payload?.body === "string" ? payload.body.trim() : "";
  if (!reportId || !body || body.length > 4000 || body.includes("\0")) return null;
  return { reportId, body };
}

async function createReply(request, env, rawPayload = null) {
  const userId = await authenticated(request, env);
  if (userId instanceof Response) return userId;
  const payload = replyPayload(rawPayload ?? await readPayload(request));
  if (!payload) return json({ error: "invalid_reply" }, 400);
  const report = await env.DB.prepare(
    `SELECT id, user_id, title, deleted_at FROM bug_reports WHERE id = CAST(? AS INTEGER)`,
  ).bind(payload.reportId).first();
  if (!report || report.deleted_at || String(report.user_id) !== String(userId)) return json({ error: "not_found" }, 404);
  const count = await env.DB.prepare(
    "SELECT COUNT(*) AS n FROM bug_report_replies WHERE report_id = ? AND author_type = 'user'",
  ).bind(payload.reportId).first();
  if (Number(count?.n ?? 0) >= 100) return json({ error: "reply_limit" }, 429);
  const nowMs = Date.now();
  const windowStart = Math.floor(nowMs / 60000) * 60;
  const quota = await env.DB.prepare(`
    INSERT INTO write_throttle (bucket, key, window_start, count) VALUES ('bug_report_reply', ?, ?, 1)
    ON CONFLICT(bucket, key) DO UPDATE SET
      count = CASE WHEN write_throttle.window_start = excluded.window_start THEN count + 1 ELSE 1 END,
      window_start = excluded.window_start
    RETURNING count
  `).bind(userId, windowStart).first();
  if (Number(quota?.count ?? 0) > 20) {
    return json({ error: "rate_limited" }, 429, { "Retry-After": String(windowStart + 60 - Math.floor(nowMs / 1000)) });
  }
  const now = new Date(nowMs).toISOString();
  const row = await env.DB.prepare(
    `INSERT INTO bug_report_replies (report_id, author_type, author_id, author_name, body, created_at)
     VALUES (?, 'user', ?, '反馈用户', ?, ?)
     RETURNING id, author_type, author_name, body, created_at`,
  ).bind(payload.reportId, userId, payload.body, now).first();
  if (!row) return json({ error: "write_failed" }, 503);
  await env.DB.prepare("UPDATE bug_reports SET updated_at = ? WHERE id = CAST(? AS INTEGER)").bind(now, payload.reportId).run();
  await notifyBugReportUserReply(env, {
    userId,
    title: report.title,
    body: payload.body,
  }, typeof env.sendMail === "function" ? { sendMail: env.sendMail } : {}).catch(() => ({ ok: false }));
  return json({ reply: bugReportPublicReply(row) }, 201);
}

async function createReport(request, env, rawPayload = null) {
  const userId = await authenticated(request, env);
  if (userId instanceof Response) return userId;
  const payload = validate(rawPayload ?? await readPayload(request));
  if (!payload) return json({ error: "invalid_report" }, 400);

  const lookup = env.DB.prepare(
    `SELECT ${BUG_REPORT_COLUMNS} FROM bug_reports WHERE user_id = ? AND request_id = ?`,
  ).bind(userId, payload.requestId);
  const existing = await lookup.first();
  if (existing) return replay(existing, payload);

  const now = Date.now();
  const windowStart = Math.floor(now / 60000) * 60;
  const quota = await env.DB.prepare(`
    INSERT INTO write_throttle (bucket, key, window_start, count) VALUES ('bug_report_add', ?, ?, 1)
    ON CONFLICT(bucket, key) DO UPDATE SET
      count = CASE WHEN write_throttle.window_start = excluded.window_start THEN count + 1 ELSE 1 END,
      window_start = excluded.window_start
    RETURNING count
  `).bind(userId, windowStart).first();
  if (quota.count > CREATE_QUOTA) {
    return json({ error: "rate_limited" }, 429, { "Retry-After": String(windowStart + 60 - Math.floor(now / 1000)) });
  }

  const time = new Date(now).toISOString();
  const row = await env.DB.prepare(`
    INSERT INTO bug_reports (user_id, request_id, title, body, images, created_at, updated_at)
    VALUES (?, ?, ?, ?, ?, ?, ?)
    ON CONFLICT(user_id, request_id) DO NOTHING
    RETURNING ${BUG_REPORT_COLUMNS}
  `).bind(userId, payload.requestId, payload.title, payload.body, payload.images, time, time).first();
  return row ? json({ item: publicItem(row) }, 201) : replay(await lookup.first(), payload);
}

export async function bugReports(request, env) {
  if (request.method === "OPTIONS") {
    return new Response(null, { status: 204, headers: {
      "Access-Control-Allow-Origin": "*",
      "Access-Control-Allow-Methods": "GET, POST",
      "Access-Control-Allow-Headers": "Authorization, Content-Type, X-Canta-Token",
    } });
  }
  if (request.method !== "GET" && request.method !== "POST") {
    return json({ error: "method_not_allowed" }, 405, { Allow: "GET, POST, OPTIONS" });
  }
  if (request.method === "POST") {
    const disabled = String(env?.EDGE_WRITE_KILL ?? "").trim().toLowerCase().split(/[\s,]+/);
    if (disabled.includes("all") || disabled.includes("bug-reports")) {
      return json({ error: "write_disabled", domain: "bug-reports" }, 503);
    }
  }
  if (!env?.DB?.prepare) return json({ error: "service_unavailable" }, 503);
  try {
    if (request.method === "GET") return await listReports(request, env);
    const payload = await readPayload(request);
    if (payload?.action === "reply") return await createReply(request, env, payload);
    return await createReport(request, env, payload);
  } catch {
    return json({ error: "service_unavailable" }, 503);
  }
}
