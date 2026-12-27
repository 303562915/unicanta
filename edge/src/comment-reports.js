// 评论举报与社区判官：D1 是权威写入点。
//
// 三条动作：
//   GET  /api/v1/comment-reports?status=pending|processed   列表（含每位判官的投票明细）
//   POST /api/v1/comment-reports                            举报一条评论（举报人算第一张赞成票）
//   POST /api/v1/comment-reports/vote                       判官投赞成 / 不赞成；赞成满 10 票自动封禁作者
//
// 身份只认请求头里的 token；评论内容与作者在举报时做快照，之后原评论被删也能在评审页看到。

import { identityConfigured, resolveIdentity } from "./identity.js";

const COLLECTION = "/api/v1/comment-reports";
const VOTE = "/api/v1/comment-reports/vote";
const BAN_THRESHOLD = 10;
const REVIEW_WINDOW_MS = 24 * 60 * 60 * 1000;
const MAX_BODY_BYTES = 8 * 1024;
const MAX_ID_LENGTH = 20;
const MAX_TARGET_LENGTH = 200;
const MAX_COMMENT_BODY = 4000;
const MAX_LIST = 100;
const WINDOW_SECONDS = 60;
const QUOTA = new Map([
  ["comment_report_add", 10],
  ["comment_report_vote", 60],
]);
const COMMENT_KINDS = new Set(["plan", "app", "recommend", "airport"]);
const NO_STORE = {
  "Cache-Control": "private, no-store",
  "Content-Type": "application/json; charset=utf-8",
  "X-Content-Type-Options": "nosniff",
};

function reply(value, status = 200, headers = {}) {
  return new Response(value === null ? null : JSON.stringify(value), {
    status,
    headers: { ...NO_STORE, ...headers },
  });
}

function hasD1(env) {
  return Boolean(env) && typeof env.DB?.prepare === "function" && typeof env.DB?.batch === "function";
}

/** 与 comment-read.js / comment-write.js 同一个格式：UTC 六位微秒。 */
function canonicalUtc(now = Date.now()) {
  const iso = new Date(now).toISOString();
  return `${iso.slice(0, 19)}${iso.slice(19, 23)}000Z`;
}

function reviewCutoff(now = Date.now()) {
  return canonicalUtc(now - REVIEW_WINDOW_MS);
}

/** Clear votes and pending cases after the 24-hour review window. */
export async function cleanupExpiredCommentReports(env, now = Date.now()) {
  if (!hasD1(env)) return { deleted: 0 };
  const cutoff = reviewCutoff(now);
  const results = await env.DB.batch([
    env.DB.prepare(
      `DELETE FROM comment_report_votes
        WHERE report_id IN (
          SELECT id FROM comment_reports WHERE status = 'pending' AND created_at <= ?
        )`,
    ).bind(cutoff),
    env.DB.prepare(
      "DELETE FROM comment_reports WHERE status = 'pending' AND created_at <= ?",
    ).bind(cutoff),
  ]);
  return { deleted: Number(results?.[1]?.meta?.changes ?? 0) };
}

/** identity_ban.created_at 的既有格式：24 位毫秒 UTC。 */
function banStamp(now = Date.now()) {
  return new Date(now).toISOString();
}

function parseId(value) {
  if (typeof value === "number" && Number.isSafeInteger(value) && value > 0) return String(value);
  if (typeof value === "string" && /^[1-9][0-9]{0,19}$/.test(value.trim()) && value.trim().length <= MAX_ID_LENGTH) {
    return value.trim();
  }
  return null;
}

function newReportId(now = Date.now()) {
  const random = crypto.getRandomValues(new Uint32Array(1))[0] % 1000;
  return String(now * 1000 + random);
}

function clientIp(request) {
  const direct = request.headers.get("CF-Connecting-IP");
  if (typeof direct === "string" && direct.trim().length > 0) return direct.trim();
  const forwarded = (request.headers.get("x-forwarded-for") ?? "").split(",")[0].trim();
  return forwarded.length > 0 ? forwarded : "unknown";
}

function identityName(identity) {
  const name = typeof identity?.displayName === "string" ? identity.displayName.trim() : "";
  return (name || `#${identity.userId}`).slice(0, 64);
}

async function readJson(request) {
  const bytes = new Uint8Array(await request.arrayBuffer());
  if (bytes.byteLength > MAX_BODY_BYTES) return { tooLarge: true };
  try {
    const value = JSON.parse(new TextDecoder().decode(bytes));
    if (value === null || typeof value !== "object" || Array.isArray(value)) return { invalid: true };
    return { value };
  } catch {
    return { invalid: true };
  }
}

const THROTTLE_SQL = `
  INSERT INTO write_throttle (bucket, key, window_start, count)
  VALUES (?, ?, ?, 1)
  ON CONFLICT(bucket, key) DO UPDATE SET
    count = CASE WHEN write_throttle.window_start = excluded.window_start
                 THEN write_throttle.count + 1 ELSE 1 END,
    window_start = excluded.window_start
  RETURNING count
`;

async function throttle(env, bucket, keys, now) {
  const max = QUOTA.get(bucket) ?? 0;
  const windowStart = Math.floor(now / 1000 / WINDOW_SECONDS) * WINDOW_SECONDS;
  let retryAfter = 0;
  for (const key of keys) {
    const row = await env.DB.prepare(THROTTLE_SQL).bind(bucket, key, windowStart).first();
    if (Number(row?.count ?? 0) > max && retryAfter === 0) {
      retryAfter = Math.max(1, windowStart + WINDOW_SECONDS - Math.floor(now / 1000));
    }
  }
  return retryAfter;
}

async function identityOf(request, env) {
  if (!identityConfigured(env)) return null;
  try {
    return await resolveIdentity(request, env);
  } catch {
    return null;
  }
}

async function isBanned(env, userId) {
  try {
    const row = await env.DB.prepare("SELECT user_id FROM identity_ban WHERE user_id = ?").bind(userId).first();
    return Boolean(row);
  } catch {
    return false;
  }
}

async function loadComment(env, id) {
  const local = await env.DB.prepare(
    `SELECT id, kind, target, author, author_id, body, created_at, deleted_at
       FROM comments WHERE id = ?`,
  ).bind(id).first();
  if (local) {
    if (local.deleted_at) return null;
    return {
      source: "edge",
      id: String(local.id),
      kind: String(local.kind ?? ""),
      target: String(local.target ?? ""),
      author: String(local.author ?? ""),
      authorId: String(local.author_id ?? ""),
      body: String(local.body ?? ""),
    };
  }

  const shadow = await env.DB.prepare(
    `SELECT source_id AS id, kind, target, author, author_id, body, created_at, deleted_at
       FROM community_comments_shadow
      WHERE source_system = 'supabase' AND source_id = ?`,
  ).bind(id).first();
  if (!shadow || shadow.deleted_at) return null;
  try {
    const hidden = await env.DB.prepare(
      "SELECT 1 AS one FROM comment_hidden_overlay WHERE source_system = 'supabase' AND source_id = ?",
    ).bind(id).first();
    if (hidden) return null;
  } catch {
    // 覆盖表还没建时按没隐藏处理。
  }
  return {
    source: "supabase",
    id: String(shadow.id),
    kind: String(shadow.kind ?? ""),
    target: String(shadow.target ?? ""),
    author: String(shadow.author ?? ""),
    authorId: String(shadow.author_id ?? ""),
    body: String(shadow.body ?? ""),
  };
}

const REPORT_BY_COMMENT_SQL = `
  SELECT id, status, agree_count, disagree_count
    FROM comment_reports
   WHERE comment_source = ? AND comment_id = ?
`;
const REPORT_BY_COMMENT_ID_SQL = `
  SELECT id, status, agree_count, disagree_count
    FROM comment_reports
   WHERE comment_id = ?
   ORDER BY created_at DESC
   LIMIT 1
`;
const REPORT_GET_SQL = `
  SELECT id, comment_source, comment_id, kind, target, comment_body, comment_author,
         comment_author_id, reporter_id, reporter_name, status, agree_count, disagree_count,
         created_at, resolved_at, resolved_user_id, resolved_user_name
    FROM comment_reports
   WHERE id = ?
`;
const REPORT_INSERT_SQL = `
  INSERT INTO comment_reports (
    id, comment_source, comment_id, kind, target, comment_body, comment_author,
    comment_author_id, reporter_id, reporter_name, status, agree_count, disagree_count,
    created_at, resolved_at, resolved_user_id, resolved_user_name
  ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, 'pending', 1, 0, ?, NULL, NULL, '')
`;
const REPORT_VOTER_INSERT_SQL = `
  INSERT INTO comment_report_votes (report_id, voter_id, voter_name, vote, created_at)
  SELECT ?, ?, ?, ?, ?
   WHERE EXISTS (
     SELECT 1 FROM comment_reports
      WHERE id = ? AND status = 'pending' AND created_at > ?
   )
  ON CONFLICT(report_id, voter_id) DO UPDATE SET
    voter_name = excluded.voter_name,
    vote = excluded.vote,
    created_at = excluded.created_at
`;
const REPORT_UPDATE_COUNTS_SQL = `
  UPDATE comment_reports
     SET agree_count = (
           SELECT coalesce(sum(CASE WHEN vote = 1 THEN 1 ELSE 0 END), 0)
             FROM comment_report_votes WHERE report_id = ?
         ),
         disagree_count = (
           SELECT coalesce(sum(CASE WHEN vote = -1 THEN 1 ELSE 0 END), 0)
             FROM comment_report_votes WHERE report_id = ?
         )
   WHERE id = ? AND status = 'pending' AND created_at > ?
     AND EXISTS (
       SELECT 1 FROM comment_report_votes
        WHERE report_id = ? AND voter_id = ? AND created_at = ?
     )
`;
const REPORT_COUNTS_SQL = `
  SELECT agree_count AS agree, disagree_count AS disagree, status
    FROM comment_reports WHERE id = ?
`;
const BAN_INSERT_SQL = `
  INSERT INTO identity_ban (user_id, reason, created_at)
  SELECT ?, ?, ?
   WHERE EXISTS (
     SELECT 1 FROM comment_reports
      WHERE id = ? AND status = 'pending' AND created_at > ? AND agree_count >= ${BAN_THRESHOLD}
   )
  ON CONFLICT(user_id) DO NOTHING
`;
const REPORT_RESOLVE_SQL = `
  UPDATE comment_reports
     SET status = 'banned', resolved_at = ?, resolved_user_id = ?, resolved_user_name = ?
   WHERE id = ? AND status = 'pending' AND created_at > ? AND agree_count >= ${BAN_THRESHOLD}
`;

function parseCreatePayload(payload) {
  const id = parseId(payload.comment_id ?? payload.commentId ?? payload.id);
  if (!id) return { field: "comment_id" };
  let kind = null;
  if (payload.kind !== undefined && payload.kind !== null) {
    if (typeof payload.kind !== "string" || !COMMENT_KINDS.has(payload.kind)) return { field: "kind" };
    kind = payload.kind;
  }
  let target = null;
  if (payload.target !== undefined && payload.target !== null) {
    if (typeof payload.target !== "string" || payload.target.length === 0 || payload.target.length > MAX_TARGET_LENGTH) {
      return { field: "target" };
    }
    target = payload.target;
  }
  return { value: { id, kind, target } };
}

function parseVotePayload(payload) {
  const id = parseId(payload.report_id ?? payload.reportId ?? payload.id);
  if (!id) return { field: "report_id" };
  const raw = payload.vote;
  let vote = null;
  if (raw === 1 || raw === true) vote = 1;
  else if (raw === -1 || raw === false) vote = -1;
  else if (typeof raw === "string") {
    const value = raw.trim().toLowerCase();
    if (value === "agree" || value === "1" || value === "true") vote = 1;
    else if (value === "disagree" || value === "-1" || value === "false") vote = -1;
  }
  if (vote === null) return { field: "vote" };
  return { value: { id, vote } };
}

function existingReply(row, duplicate) {
  return {
    id: Number(row.id),
    status: String(row.status),
    duplicate,
    agree: Number(row.agree_count ?? 0),
    disagree: Number(row.disagree_count ?? 0),
  };
}

async function createReport(env, identity, parsed, now, request) {
  const { id, kind, target } = parsed.value;
  let retry = 0;
  try {
    retry = await throttle(env, "comment_report_add", [
      `principal:${identity.userId}`,
      `ip:${clientIp(request)}`,
    ], now);
  } catch {
    return reply({ error: "service_unavailable" }, 503);
  }
  if (retry > 0) return reply({ error: "rate_limited", retryAfter: retry }, 429);
  try {
    await cleanupExpiredCommentReports(env, now);
  } catch {
    return reply({ error: "service_unavailable" }, 503);
  }
  const comment = await loadComment(env, id);
  if (!comment) {
    const existing = await env.DB.prepare(REPORT_BY_COMMENT_ID_SQL).bind(id).first();
    if (existing) return reply(existingReply(existing, true), 200);
    return reply({ error: "comment_not_found" }, 404);
  }
  if (kind !== null && kind !== comment.kind) return reply({ error: "invalid_body", field: "kind" }, 400);
  if (target !== null && target !== comment.target) return reply({ error: "invalid_body", field: "target" }, 400);

  const authorId = comment.authorId.trim();
  if (authorId.length === 0) return reply({ error: "author_unavailable" }, 400);
  if (authorId === String(identity.userId)) return reply({ error: "cannot_report_own" }, 400);
  if (await isBanned(env, authorId)) return reply({ error: "author_already_banned" }, 409);

  const existing = await env.DB.prepare(REPORT_BY_COMMENT_SQL).bind(comment.source, comment.id).first();
  if (existing) return reply(existingReply(existing, true), 200);

  const createdAt = canonicalUtc(now);
  const reporterName = identityName(identity);
  const authorName = (comment.author || `#${authorId}`).slice(0, 60);
  const body = comment.body.slice(0, MAX_COMMENT_BODY);

  for (let attempt = 0; attempt < 3; attempt += 1) {
    const reportId = newReportId(now + attempt);
    try {
      const results = await env.DB.batch([
        env.DB.prepare(REPORT_INSERT_SQL).bind(
          reportId, comment.source, comment.id, comment.kind, comment.target,
          body, authorName, authorId, String(identity.userId), reporterName, createdAt,
        ),
        env.DB.prepare(REPORT_VOTER_INSERT_SQL).bind(reportId, String(identity.userId), reporterName, 1, createdAt),
      ]);
      if (Number(results?.[0]?.meta?.changes ?? 0) === 1) {
        return reply({ id: Number(reportId), status: "pending", duplicate: false, agree: 1, disagree: 0 }, 200);
      }
    } catch {
      try {
        const raced = await env.DB.prepare(REPORT_BY_COMMENT_SQL).bind(comment.source, comment.id).first();
        if (raced) return reply(existingReply(raced, true), 200);
      } catch {
        // 继续重试。
      }
    }
  }
  return reply({ error: "write_failed" }, 503);
}

async function voteReport(env, identity, parsed, now, request) {
  const { id, vote } = parsed.value;
  const report = await env.DB.prepare(REPORT_GET_SQL).bind(id).first();
  if (!report) return reply({ error: "not_found" }, 404);
  if (String(report.status) === "pending" && String(report.created_at) <= reviewCutoff(now)) {
    try {
      await cleanupExpiredCommentReports(env, now);
    } catch {
      return reply({ error: "service_unavailable" }, 503);
    }
    return reply({ error: "review_expired" }, 410);
  }
  if (String(report.status) !== "pending") {
    return reply({
      error: "already_resolved",
      status: String(report.status),
      agree: Number(report.agree_count ?? 0),
      disagree: Number(report.disagree_count ?? 0),
      myVote: 0,
    }, 409);
  }
  if (String(report.comment_author_id) === String(identity.userId)) {
    return reply({ error: "author_cannot_vote" }, 403);
  }
  if (await isBanned(env, String(identity.userId))) return reply({ error: "banned" }, 403);

  let retry = 0;
  try {
    retry = await throttle(env, "comment_report_vote", [
      `principal:${identity.userId}`,
      `ip:${clientIp(request)}`,
    ], now);
  } catch {
    return reply({ error: "service_unavailable" }, 503);
  }
  if (retry > 0) return reply({ error: "rate_limited", retryAfter: retry }, 429);

  const createdAt = canonicalUtc(now);
  const cutoff = reviewCutoff(now);
  const voterName = identityName(identity);
  try {
    const reportId = String(report.id);
    const voterId = String(identity.userId);
    const bannedUserId = String(report.comment_author_id);
    const results = await env.DB.batch([
      env.DB.prepare(REPORT_VOTER_INSERT_SQL).bind(
        reportId, voterId, voterName, vote, createdAt, reportId, cutoff,
      ),
      env.DB.prepare(REPORT_UPDATE_COUNTS_SQL).bind(
        reportId, reportId, reportId, cutoff, reportId, voterId, createdAt,
      ),
      env.DB.prepare(BAN_INSERT_SQL).bind(
        bannedUserId,
        `社区举报成立：评论违规（${BAN_THRESHOLD} 票赞成封禁）`,
        banStamp(now),
        reportId,
        cutoff,
      ),
      env.DB.prepare(REPORT_RESOLVE_SQL).bind(
        createdAt,
        bannedUserId,
        String(report.comment_author ?? ""),
        reportId,
        cutoff,
      ),
    ]);
    if (Number(results?.[0]?.meta?.changes ?? 0) === 0 || Number(results?.[1]?.meta?.changes ?? 0) === 0) {
      await cleanupExpiredCommentReports(env, now).catch(() => {});
      return reply({ error: "review_expired" }, 410);
    }
    const counts = await env.DB.prepare(REPORT_COUNTS_SQL).bind(reportId).first();
    const agree = Number(counts?.agree ?? 0);
    const disagree = Number(counts?.disagree ?? 0);
    if (String(counts?.status ?? "") === "banned") {
      return reply({
        id: Number(report.id),
        status: "banned",
        agree,
        disagree,
        myVote: vote,
        resolvedAt: createdAt,
        resolvedUserId: bannedUserId,
      }, 200);
    }
    return reply({
      id: Number(report.id),
      status: "pending",
      agree,
      disagree,
      myVote: vote,
      resolvedAt: null,
      resolvedUserId: null,
    }, 200);
  } catch {
    return reply({ error: "write_failed" }, 503);
  }
}

async function loadTargetTitles(env, rows) {
  const titles = new Map();
  const plans = [...new Set(rows.filter((r) => r.kind === "plan").map((r) => String(r.target)))];
  for (const chunk of chunksOf(plans, 80)) {
    for (const table of ["plans", "plans_snapshot"]) {
      try {
        const result = await env.DB.prepare(
          `SELECT id, title FROM ${table} WHERE id IN (${inClause(chunk.length)})`,
        ).bind(...chunk).all();
        for (const row of result?.results ?? []) {
          if (!titles.has(String(row.id))) titles.set(String(row.id), String(row.title ?? ""));
        }
      } catch {
        // 表不存在或读失败：回退显示原始 target。
      }
    }
  }
  const airports = [...new Set(rows.filter((r) => r.kind === "airport").map((r) => String(r.target)))];
  for (const chunk of chunksOf(airports, 80)) {
    try {
      const result = await env.DB.prepare(
        `SELECT id, name FROM airport_entries_visible WHERE id IN (${inClause(chunk.length)})`,
      ).bind(...chunk).all();
      for (const row of result?.results ?? []) {
        if (!titles.has(String(row.id))) titles.set(String(row.id), String(row.name ?? ""));
      }
    } catch {
      // 同上。
    }
  }
  return titles;
}

async function loadVotes(env, reportIds) {
  const votes = new Map();
  for (const chunk of chunksOf(reportIds, 60)) {
    try {
      const result = await env.DB.prepare(
        `SELECT report_id, voter_id, voter_name, vote, created_at
           FROM comment_report_votes
          WHERE report_id IN (${inClause(chunk.length)})
          ORDER BY created_at ASC, voter_id ASC`,
      ).bind(...chunk).all();
      for (const row of result?.results ?? []) {
        const reportId = String(row.report_id);
        const list = votes.get(reportId) ?? [];
        list.push({
          voterId: String(row.voter_id ?? ""),
          voterName: String(row.voter_name ?? ""),
          vote: Number(row.vote ?? 0),
          createdAt: String(row.created_at ?? ""),
        });
        votes.set(reportId, list);
      }
    } catch {
      // 明细读不到时列表仍返回计数。
    }
  }
  return votes;
}

function inClause(count) {
  return Array.from({ length: count }, () => "?").join(", ");
}

function chunksOf(items, size) {
  const out = [];
  for (let i = 0; i < items.length; i += size) out.push(items.slice(i, i + size));
  return out;
}

function targetLabel(kind, target, title) {
  if (title && title.trim().length > 0) return title.trim();
  return target;
}

async function listReports(request, env, url) {
  if (request.method !== "GET") return reply({ error: "method_not_allowed" }, 405, { Allow: "GET" });
  const rawStatus = (url.searchParams.get("status") ?? "pending").trim().toLowerCase();
  if (rawStatus !== "pending" && rawStatus !== "processed" && rawStatus !== "banned") {
    return reply({ error: "invalid_query" }, 400);
  }
  const processed = rawStatus !== "pending";
  const viewer = await identityOf(request, env);
  if (!processed && url.searchParams.get("countOnly") === "1") {
    if (!viewer) return reply({ error: "identity_required" }, 401);
    try {
      const row = await env.DB.prepare(
        "SELECT count(*) AS count, coalesce(max(cast(id as integer)), 0) AS latest_id FROM comment_reports WHERE status = 'pending' AND created_at > ?",
      ).bind(reviewCutoff()).first();
      return reply({
        count: Number(row?.count ?? 0),
        latestId: String(row?.latest_id ?? "0"),
      });
    } catch {
      return reply({ error: "read_failed" }, 503);
    }
  }
  const viewerId = viewer ? String(viewer.userId) : "";

  try {
    const sql = processed
      ? `SELECT id, comment_source, comment_id, kind, target, comment_body, comment_author,
                comment_author_id, reporter_id, reporter_name, status, agree_count, disagree_count,
                created_at, resolved_at, resolved_user_id, resolved_user_name
           FROM comment_reports
          WHERE status = 'banned'
          ORDER BY resolved_at DESC, id DESC
          LIMIT ?`
      : `SELECT id, comment_source, comment_id, kind, target, comment_body, comment_author,
                comment_author_id, reporter_id, reporter_name, status, agree_count, disagree_count,
                created_at, resolved_at, resolved_user_id, resolved_user_name
           FROM comment_reports
          WHERE status = 'pending'
          ORDER BY created_at ASC, id ASC
          LIMIT ?`;
    const result = await env.DB.prepare(sql).bind(MAX_LIST).all();
    const rows = result?.results ?? [];
    const titles = await loadTargetTitles(env, rows);
    const votes = await loadVotes(env, rows.map((row) => String(row.id)));
    const items = rows.map((row) => {
      const reportId = String(row.id);
      const authorId = String(row.comment_author_id ?? "");
      const list = votes.get(reportId) ?? [];
      const myVote = viewerId ? (list.find((v) => v.voterId === viewerId)?.vote ?? 0) : 0;
      return {
        id: Number(reportId),
        commentId: String(row.comment_id ?? ""),
        commentSource: String(row.comment_source ?? ""),
        kind: String(row.kind ?? ""),
        target: String(row.target ?? ""),
        targetTitle: targetLabel(String(row.kind ?? ""), String(row.target ?? ""), titles.get(String(row.target ?? ""))),
        commentBody: String(row.comment_body ?? ""),
        commentAuthor: String(row.comment_author ?? ""),
        commentAuthorId: authorId,
        reporterId: String(row.reporter_id ?? ""),
        reporterName: String(row.reporter_name ?? ""),
        status: String(row.status ?? ""),
        agree: Number(row.agree_count ?? 0),
        disagree: Number(row.disagree_count ?? 0),
        createdAt: String(row.created_at ?? ""),
        resolvedAt: row.resolved_at === null || row.resolved_at === undefined ? "" : String(row.resolved_at),
        resolvedUserId: row.resolved_user_id === null || row.resolved_user_id === undefined ? "" : String(row.resolved_user_id),
        resolvedUserName: String(row.resolved_user_name ?? ""),
        votes: list,
        myVote,
        canVote: Boolean(viewer) && String(row.status) === "pending" && authorId !== viewerId,
      };
    });
    return reply({ items }, 200);
  } catch {
    return reply({ error: "read_failed" }, 503);
  }
}

/**
 * 评论举报与判官入口。不认识的路径返回 null（与 commentWrite 同一约定）。
 */
export async function commentReports(request, env) {
  const url = new URL(request.url);
  if (url.pathname !== COLLECTION && url.pathname !== VOTE) return null;
  if (!hasD1(env)) return reply({ error: "service_unavailable" }, 503);

  if (url.pathname === COLLECTION && request.method === "GET") {
    return await listReports(request, env, url);
  }
  if (url.pathname === COLLECTION && request.method === "POST") {
    // 写请求继续往下走。
  } else if (url.pathname === VOTE && request.method === "POST") {
    // 写请求继续往下走。
  } else {
    return reply({ error: "method_not_allowed" }, 405, {
      Allow: url.pathname === COLLECTION ? "GET, POST" : "POST",
    });
  }

  if (!identityConfigured(env)) return reply({ error: "identity_not_configured" }, 503);
  if (!request.headers.get("Content-Type")?.toLowerCase().startsWith("application/json")) {
    return reply({ error: "unsupported_media_type" }, 415);
  }
  const parsedBody = await readJson(request);
  if (parsedBody.tooLarge) return reply({ error: "payload_too_large" }, 413);
  if (parsedBody.invalid) return reply({ error: "invalid_json" }, 400);

  const identity = await identityOf(request, env);
  if (!identity) return reply({ error: "identity_required" }, 401);
  if (await isBanned(env, String(identity.userId))) return reply({ error: "banned" }, 403);

  const now = Date.now();
  if (url.pathname === COLLECTION) {
    const parsed = parseCreatePayload(parsedBody.value);
    if (parsed.field) return reply({ error: "invalid_body", field: parsed.field }, 400);
    return await createReport(env, identity, parsed, now, request);
  }
  const parsed = parseVotePayload(parsedBody.value);
  if (parsed.field) return reply({ error: "invalid_body", field: parsed.field }, 400);
  return await voteReport(env, identity, parsed, now, request);
}
