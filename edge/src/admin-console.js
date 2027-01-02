// Cloudflare 边缘版管理后台（Pages Functions 的 `/api/v1/admin/*` 共用实现）。
//
// 原来的 site/admin.html 直连 Supabase REST/RPC（admin_* 共 9 个函数）。Supabase 数据面 402 后
// 控制台整体不可用。这里在 D1（`env.DB`）上重建管理操作：
//
//   check / users / user-detail / bans / ban / unban / stats / content / content-moderate
//   sponsor-claims / sponsor-claim-review
//
// 鉴权：每次请求都验管理员 token。token 只以 `SHA-256(token)` 的形式参与比较：
//   * 候选摘要来自 `env.ADMIN_TOKEN_SHA256`（逗号/空白分隔的 64 位小写 hex）与 D1 `admin_credential`
//     表（未吊销的行）——两处都只放摘要，不放明文；
//   * 一次加载全部候选后，对每个候选做逐字符异或累积，长度固定、不提前 return；
//   * 没有配置任何摘要时 fail-closed 返回 503 `admin_not_configured`，绝不使用默认值；
//   * 限速复用 `write_throttle`（固定 60 秒窗口）：`admin_api` 240 次/分钟/IP，失败 `admin_auth_fail`
//     10 次/分钟/IP；IP 先用 SHA-256 摘要再当 key，不把原始 IP 落库；
//   * 本文件没有任何 console.* 调用，响应里也不回显 token、digest 或 SQL 错误文本。
//
// 未覆盖（D1 没有对应表，无法在边缘重建）：
//   * `admin_groups` / `admin_messages` / `admin_remove_message`：聊天域（conversations / messages）
//     没搬到 D1，见 edge/COVERAGE.md 第 1 节；控制台里明确标为不可用；
//   * token 明文、设备键明文：D1 只有 HMAC 指纹与设备键前 16 位（identity_credential_fingerprint /
//     identity_public_device）；用户详情只展示指纹前缀与设备键前 16 位；
//   * 旧 admin_ban 的「硬删 canta_users + 移出群聊」：D1 版保留 principal 以便审计与解封，
//     封禁靠 identity_ban + identity_ban_fingerprint（identity.js 的 bind/resolve 会拒绝）。

// 后台全量管理扩展：域模块与共享角色/审计工具。
import { adminModules } from "./admin-modules/index.js";
import { roleAllowed, roleForHash } from "./admin-core.js";

const MAX_BODY_BYTES = 16 * 1024;
const MIN_TOKEN_LENGTH = 8;
const MAX_TOKEN_LENGTH = 512;
const MAX_SEARCH_LENGTH = 80;
const MAX_REASON_LENGTH = 200;
const MAX_LIMIT = 200;
const CONTENT_LIMIT_MAX = 100;
const MAX_OFFSET = 100000;
const STATS_CAP = 10000;
const WINDOW_SECONDS = 60;
const API_LIMIT_PER_MINUTE = 240;
const AUTH_FAIL_LIMIT_PER_MINUTE = 10;

const BASE_HEADERS = {
  "Cache-Control": "no-store",
  "Content-Type": "application/json; charset=utf-8",
  "X-Content-Type-Options": "nosniff",
  "Referrer-Policy": "no-referrer",
};

const ACTIONS = new Set([
  "check",
  "users",
  "user-detail",
  "bans",
  "ban",
  "unban",
  "stats",
  "content",
  "content-moderate",
  "airport-comments",
  "airport-comment-visibility",
  "airport-review-airports",
  "airports",
  "airport-save",
  "airport-copy",
  "airport-order",
  "airport-approve",
  "airport-votes-set",
  "airport-catalog-signups",
  "sponsor-claims",
  "sponsor-claim-review",
]);
for (const action of adminModules.keys()) ACTIONS.add(action);

const CONTENT_DOMAINS = new Set(["comments", "posts", "post_comments", "plans", "shared_plan_comments", "groups", "messages"]);

// ---------------------------------------------------------------- D1 SQL

const THROTTLE_SQL = `
  INSERT INTO write_throttle (bucket, key, window_start, count)
  VALUES (?, ?, ?, 1)
  ON CONFLICT(bucket, key) DO UPDATE SET
    count = CASE WHEN write_throttle.window_start = excluded.window_start
                 THEN write_throttle.count + 1 ELSE 1 END,
    window_start = excluded.window_start
  RETURNING count
`;

const ADMIN_HASHES_SQL = `
  SELECT token_sha256 FROM admin_credential WHERE revoked_at IS NULL LIMIT 200
`;

const USERS_SQL = `
  SELECT u.user_id AS id,
         u.display_name AS name,
         coalesce(p.model, '') AS model,
         coalesce(p.codename, '') AS codename,
         coalesce(m.ip_region, '') AS ip_region,
         u.created_at AS created_at,
         u.last_seen_at AS last_seen_at,
         CASE WHEN b.user_id IS NOT NULL THEN 1 ELSE 0 END AS banned
    FROM identity_principal u
    LEFT JOIN identity_profile p ON p.user_id = u.user_id
    LEFT JOIN identity_device_meta m ON m.user_id = u.user_id
    LEFT JOIN identity_ban b ON b.user_id = u.user_id
   WHERE ? = ''
      OR u.display_name LIKE ? ESCAPE '\\'
      OR u.user_id = ?
      OR u.user_id LIKE ? ESCAPE '\\'
   ORDER BY length(u.user_id) DESC, u.user_id DESC
   LIMIT ? OFFSET ?
`;

const USER_DETAIL_SQL = `
  SELECT u.user_id AS id,
         u.display_name AS name,
         coalesce(p.model, '') AS model,
         coalesce(p.codename, '') AS codename,
         coalesce(m.ip_region, '') AS ip_region,
         coalesce(m.rom, '') AS rom,
         coalesce(m.rom_version, 0) AS rom_version,
         coalesce(e.bio, '') AS bio,
         coalesce(e.has_avatar, 0) AS has_avatar,
         coalesce(d.android_id, '') AS android_id,
         coalesce(d.device_key_short, '') AS device_key_short,
         u.created_at AS created_at,
         u.last_seen_at AS last_seen_at,
         CASE WHEN b.user_id IS NOT NULL THEN 1 ELSE 0 END AS banned
    FROM identity_principal u
    LEFT JOIN identity_profile p ON p.user_id = u.user_id
    LEFT JOIN identity_device_meta m ON m.user_id = u.user_id
    LEFT JOIN identity_profile_extra e ON e.user_id = u.user_id
    LEFT JOIN identity_public_device d ON d.user_id = u.user_id
    LEFT JOIN identity_ban b ON b.user_id = u.user_id
   WHERE u.user_id = ?
`;

const USER_CREDENTIALS_SQL = `
  SELECT kind, substr(fingerprint, 1, 12) AS fingerprint_short, created_at, last_seen_at
    FROM identity_credential_fingerprint
   WHERE user_id = ?
   ORDER BY kind, created_at
   LIMIT 100
`;

const USER_FP_BAN_COUNT_SQL = `
  SELECT count(*) AS n
    FROM identity_ban_fingerprint f
    JOIN identity_credential_fingerprint c ON c.fingerprint = f.fingerprint
   WHERE c.user_id = ?
`;

const PRINCIPAL_EXISTS_SQL = `SELECT user_id FROM identity_principal WHERE user_id = ?`;
const USER_FINGERPRINT_COUNT_SQL = `
  SELECT count(*) AS n FROM identity_credential_fingerprint
   WHERE user_id = ? AND kind IN ('token', 'device_key')
`;
const BAN_UPSERT_SQL = `
  INSERT INTO identity_ban (user_id, reason, created_at)
  VALUES (?, ?, ?)
  ON CONFLICT(user_id) DO UPDATE SET reason = excluded.reason
`;
const FP_BAN_UPSERT_SQL = `
  INSERT INTO identity_ban_fingerprint (fingerprint, kind, reason, created_at)
  SELECT fingerprint,
         CASE kind WHEN 'token' THEN 'token' ELSE 'device' END,
         ?, ?
    FROM identity_credential_fingerprint
   WHERE user_id = ? AND kind IN ('token', 'device_key')
  ON CONFLICT(fingerprint) DO UPDATE SET reason = excluded.reason
`;
const USER_BANS_SQL = `
  SELECT b.user_id, b.reason, b.created_at, coalesce(p.display_name, '') AS name
    FROM identity_ban b
    LEFT JOIN identity_principal p ON p.user_id = b.user_id
   ORDER BY b.created_at DESC
   LIMIT 500
`;
const FP_BANS_SQL = `
  SELECT f.fingerprint, f.kind, f.reason, f.created_at,
         coalesce(c.user_id, '') AS user_id,
         coalesce(p.display_name, '') AS name
    FROM identity_ban_fingerprint f
    LEFT JOIN identity_credential_fingerprint c ON c.fingerprint = f.fingerprint
    LEFT JOIN identity_principal p ON p.user_id = c.user_id
   ORDER BY f.created_at DESC
   LIMIT 500
`;
const AUDIT_SQL = `
  INSERT INTO admin_audit_log (action, domain, target_id, detail, created_at)
  VALUES (?, ?, ?, ?, ?)
`;

const SPONSOR_CLAIMS_LIST_SQL = `
  SELECT id, owner, claimed_amount, name, anonymous, created_at, status,
         confirmed_amount, payment_time, reviewed_at, reviewer, sponsor_entry_id
    FROM sponsor_claims
   WHERE (? = '' OR status = ?)
   ORDER BY created_at DESC
   LIMIT ?
`;
const SPONSOR_CLAIM_GET_SQL = `
  SELECT id, owner, claimed_amount, name, anonymous, created_at, status,
         confirmed_amount, payment_time, reviewed_at, reviewer, sponsor_entry_id
    FROM sponsor_claims
   WHERE id = ?
`;
const SPONSOR_CLAIM_INSERT_ENTRY_SQL = `
  INSERT INTO sponsor_entries (
    id, owner, name, amount_yuan, token_count, kind, note, anonymous, hidden, source, created_at
  )
  SELECT ?, owner, name, ?, 0, 'money', ?, anonymous, 0, 'admin', ?
    FROM sponsor_claims
   WHERE id = ? AND status = 'pending'
`;
const SPONSOR_CLAIM_APPROVE_SQL = `
  UPDATE sponsor_claims
     SET status = 'approved', confirmed_amount = ?, payment_time = ?, reviewed_at = ?,
         reviewer = ?, sponsor_entry_id = ?
   WHERE id = ? AND status = 'pending'
`;
const SPONSOR_CLAIM_REJECT_SQL = `
  UPDATE sponsor_claims
     SET status = 'rejected', reviewed_at = ?, reviewer = ?
   WHERE id = ? AND status = 'pending'
`;

const CONTENT_SQL = {
  comments: `
    SELECT id, source, kind, target, author, author_id, device_model, body, created_at, hidden
      FROM (
        SELECT id, 'local' AS source, kind, target, author, author_id, device_model, body, created_at,
               CASE WHEN deleted_at IS NULL THEN 0 ELSE 1 END AS hidden,
               body || ' ' || author || ' ' || target AS search_text
          FROM comments
        UNION ALL
        SELECT source_id AS id, 'shadow' AS source, kind, target, author, author_id,
               device_model, body, created_at,
               CASE WHEN deleted_at IS NOT NULL OR EXISTS (
                 SELECT 1 FROM comment_hidden_overlay o
                  WHERE o.source_system = 'supabase' AND o.source_id = community_comments_shadow.source_id
               ) THEN 1 ELSE 0 END AS hidden,
               body || ' ' || author || ' ' || target AS search_text
          FROM community_comments_shadow
         WHERE source_system = 'supabase'
      )
     WHERE ? = '' OR id = ? OR search_text LIKE ? ESCAPE '\\'
     ORDER BY created_at DESC, id DESC
     LIMIT ? OFFSET ?
  `,
  posts: `
    SELECT id, source, title, body, author, author_id, created_at, hidden
      FROM (
        SELECT id, 'local' AS source, title, body, author, author_id, created_at,
               CASE WHEN EXISTS (
                 SELECT 1 FROM content_deletions d WHERE d.kind = 'post' AND d.id = community_posts.id
               ) THEN 1 ELSE 0 END AS hidden,
               title || ' ' || body || ' ' || author AS search_text
          FROM community_posts
        UNION ALL
        SELECT id, 'supabase' AS source, title, body, author, author_id, created_at,
               CASE WHEN EXISTS (
                 SELECT 1 FROM content_deletions d WHERE d.kind = 'post' AND d.id = posts_snapshot.id
               ) THEN 1 ELSE 0 END AS hidden,
               title || ' ' || body || ' ' || author AS search_text
          FROM posts_snapshot
      )
     WHERE ? = '' OR id = ? OR search_text LIKE ? ESCAPE '\\'
     ORDER BY created_at DESC, id DESC
     LIMIT ? OFFSET ?
  `,
  post_comments: `
    SELECT id, source, post_id, body, author, author_id, created_at, hidden
      FROM (
        SELECT id, 'local' AS source, post_id, body, author, author_id, created_at,
               CASE WHEN EXISTS (
                 SELECT 1 FROM content_deletions d WHERE d.kind = 'post_comment' AND d.id = post_comments.id
               ) THEN 1 ELSE 0 END AS hidden,
               body || ' ' || author AS search_text
          FROM post_comments
        UNION ALL
        SELECT id, 'supabase' AS source, post_id, body, author, author_id, created_at,
               CASE WHEN EXISTS (
                 SELECT 1 FROM content_deletions d WHERE d.kind = 'post_comment' AND d.id = post_comments_snapshot.id
               ) THEN 1 ELSE 0 END AS hidden,
               body || ' ' || author AS search_text
          FROM post_comments_snapshot
      )
     WHERE ? = '' OR id = ? OR search_text LIKE ? ESCAPE '\\'
     ORDER BY created_at DESC, id DESC
     LIMIT ? OFFSET ?
  `,
  plans: `
    SELECT id, source, title, body, author, author_id, model, created_at, hidden
      FROM (
        SELECT id, 'local' AS source, title, note AS body, owner AS author, owner AS author_id,
               model, created_at,
               CASE WHEN EXISTS (
                 SELECT 1 FROM content_deletions d WHERE d.kind = 'plan' AND d.id = plans.id
               ) THEN 1 ELSE 0 END AS hidden,
               title || ' ' || note || ' ' || owner AS search_text
          FROM plans
        UNION ALL
        SELECT id, 'supabase' AS source, title, note AS body, owner_name AS author, owner AS author_id,
               model, created_at,
               CASE WHEN EXISTS (
                 SELECT 1 FROM content_deletions d WHERE d.kind = 'plan' AND d.id = plans_snapshot.id
               ) THEN 1 ELSE 0 END AS hidden,
               title || ' ' || note || ' ' || owner_name AS search_text
          FROM plans_snapshot
      )
     WHERE ? = '' OR id = ? OR search_text LIKE ? ESCAPE '\\'
     ORDER BY created_at DESC, id DESC
     LIMIT ? OFFSET ?
  `,
  shared_plan_comments: `
    SELECT id, 'local' AS source, plan_id, body, author, author_id, model, created_at, hidden
      FROM shared_plan_comments
     WHERE ? = '' OR id = ? OR (body || ' ' || author) LIKE ? ESCAPE '\\'
     ORDER BY created_at DESC, id DESC
     LIMIT ? OFFSET ?
  `,
  groups: `
    SELECT id, kind, title, created_by AS author, created_at, last_message_at, 0 AS hidden
      FROM conversations
     WHERE ? = '' OR CAST(id AS TEXT) = ? OR (title || ' ' || kind || ' ' || coalesce(created_by, '')) LIKE ? ESCAPE '\\'
     ORDER BY last_message_at DESC, id DESC
     LIMIT ? OFFSET ?
  `,
  messages: `
    SELECT m.id, m.conversation_id, coalesce(c.title, '') AS conversation_title,
           m.sender AS author, m.sender_name, m.body, m.kind, m.created_at, m.removed AS hidden
      FROM messages m
      LEFT JOIN conversations c ON c.id = m.conversation_id
     WHERE ? = '' OR CAST(m.id AS TEXT) = ? OR (m.body || ' ' || coalesce(m.sender_name, '') || ' ' || m.sender) LIKE ? ESCAPE '\\'
     ORDER BY m.id DESC
     LIMIT ? OFFSET ?
  `,
};

const AIRPORT_COMMENTS_SQL = `
  SELECT c.id, c.source, c.airport_id, c.author, c.author_id, c.body, c.created_at,
         c.author_only, c.hidden, coalesce(a.name, '') AS airport_name, coalesce(a.kind, '') AS airport_kind
    FROM (
      SELECT 'edge:' || c.id AS id, 'edge' AS source, c.target AS airport_id,
             c.author AS author, c.author_id AS author_id, c.body AS body, c.created_at AS created_at,
             CASE WHEN EXISTS (
               SELECT 1 FROM airport_comment_hidden_overlay o
                WHERE o.source_system = 'edge' AND o.source_id = c.id
             ) THEN 1 ELSE 0 END AS author_only,
             CASE WHEN c.deleted_at IS NULL THEN 0 ELSE 1 END AS hidden
        FROM comments c
       WHERE c.kind = 'airport'
      UNION ALL
      SELECT 'supabase:' || s.source_id AS id, 'supabase' AS source, s.target AS airport_id,
             s.author AS author, s.author_id AS author_id, s.body AS body, s.created_at AS created_at,
             CASE WHEN EXISTS (
               SELECT 1 FROM airport_comment_hidden_overlay o
                WHERE o.source_system = 'supabase' AND o.source_id = s.source_id
             ) THEN 1 ELSE 0 END AS author_only,
             CASE WHEN s.deleted_at IS NOT NULL OR EXISTS (
               SELECT 1 FROM comment_hidden_overlay o
                WHERE o.source_system = 'supabase' AND o.source_id = s.source_id
             ) THEN 1 ELSE 0 END AS hidden
        FROM community_comments_shadow s
       WHERE s.source_system = 'supabase' AND s.kind = 'airport'
    ) c
    LEFT JOIN airport_entries_visible a ON a.id = c.airport_id
   WHERE (? = '' OR c.airport_id = ?)
     AND (? = '' OR c.airport_id = ? OR (coalesce(c.body, '') || ' ' || coalesce(c.author, '')) LIKE ? ESCAPE '\\')
   ORDER BY c.created_at DESC, c.id DESC
   LIMIT ? OFFSET ?
`;

const AIRPORT_REVIEW_AIRPORTS_SQL = `
  SELECT c.airport_id AS id,
         coalesce((SELECT a.name FROM airport_entries_visible a WHERE a.id = c.airport_id LIMIT 1), '机场 #' || c.airport_id) AS name,
         coalesce((SELECT a.kind FROM airport_entries_visible a WHERE a.id = c.airport_id LIMIT 1), '') AS kind,
         count(*) AS comment_count
    FROM (
      SELECT target AS airport_id FROM comments WHERE kind = 'airport'
      UNION ALL
      SELECT target AS airport_id FROM community_comments_shadow
       WHERE source_system = 'supabase' AND kind = 'airport'
    ) c
   GROUP BY c.airport_id
   ORDER BY name, c.airport_id
`;

const AIRPORTS_SQL = `
  SELECT v.id, v.name, v.kind, v.url, coalesce(e.subscribe_url, '') AS subscribe_url,
         v.summary, v.author, v.author_id, v.approved, v.detail_json, v.has_subscription,
         v.agrees, v.disagrees,
         CASE WHEN e.id IS NOT NULL THEN 'local' ELSE 'snapshot' END AS source,
         v.created_at, coalesce(e.updated_at, v.created_at) AS updated_at,
         o.position AS position
    FROM airport_entries_visible v
    LEFT JOIN airport_entries e ON e.id = v.id
    LEFT JOIN airport_entry_order o ON o.entry_id = v.id
   WHERE ? = '' OR v.id = ? OR (v.name || ' ' || v.author) LIKE ? ESCAPE '\\'
   ORDER BY v.agrees DESC, CASE WHEN o.position IS NULL THEN 1 ELSE 0 END, coalesce(o.position, 0) ASC, v.source_id_order DESC
   LIMIT ? OFFSET ?
`;

const AIRPORT_MANAGE_ROW_SQL = `
  SELECT id, name, kind, url, subscribe_url, summary, author, author_id, approved, detail_json, created_at, updated_at
    FROM airport_entries WHERE id = ?
`;
const AIRPORT_MANAGE_SNAPSHOT_SQL = `
  SELECT id, name, kind, url, '' AS subscribe_url, summary, author, author_id, approved, detail_json, created_at
    FROM airport_entries_snapshot WHERE id = ?
`;

const STATS_TABLES = [
  ["users", "identity_principal"],
  ["credentials", "identity_credential_fingerprint"],
  ["bans", "identity_ban"],
  ["fingerprint_bans", "identity_ban_fingerprint"],
  ["comments_local", "comments"],
  ["comments_shadow", "community_comments_shadow"],
  ["posts_local", "community_posts"],
  ["post_comments_local", "post_comments"],
  ["plans_local", "plans"],
  ["shared_plans", "shared_plans"],
  ["shared_plan_comments", "shared_plan_comments"],
  ["battery_reports", "battery_reports"],
  ["update_reports", "update_reports"],
  ["crash_reports", "crash_reports"],
  ["tweak_reports", "tweak_reports"],
  ["operation_failures", "operation_failures"],
];

// ---------------------------------------------------------------- helpers

function json(value, status = 200, headers = {}) {
  return new Response(JSON.stringify(value), {
    status,
    headers: { ...BASE_HEADERS, ...headers },
  });
}

function hasD1(env) {
  return Boolean(env) && typeof env.DB?.prepare === "function" && typeof env.DB?.batch === "function";
}

function canonicalUtc(now = Date.now()) {
  const iso = new Date(now).toISOString();
  return `${iso.slice(0, 19)}${iso.slice(19, 23)}000Z`;
}

function toHex(buffer) {
  const bytes = new Uint8Array(buffer);
  let out = "";
  for (const byte of bytes) out += byte.toString(16).padStart(2, "0");
  return out;
}

async function sha256Hex(value) {
  const digest = await crypto.subtle.digest("SHA-256", new TextEncoder().encode(String(value)));
  return toHex(digest);
}

/** 固定长度摘要的常数时间比较（累积异或，不提前 return）。 */
function digestMatches(digest, candidates) {
  let accumulator = 0;
  for (const candidate of candidates) {
    if (typeof candidate !== "string" || candidate.length !== 64) continue;
    let diff = 0;
    for (let i = 0; i < 64; i += 1) {
      diff |= digest.charCodeAt(i) ^ candidate.charCodeAt(i);
    }
    accumulator |= diff === 0 ? 1 : 0;
  }
  return accumulator === 1;
}

async function readJsonBody(request, maxBytes = MAX_BODY_BYTES) {
  const declared = Number(request.headers.get("content-length") || 0);
  if (Number.isFinite(declared) && declared > maxBytes) return { tooLarge: true };
  const text = await request.text();
  if (text.length > maxBytes) return { tooLarge: true };
  if (text.trim() === "") return { value: {} };
  try {
    const value = JSON.parse(text);
    if (value === null || typeof value !== "object" || Array.isArray(value)) return { invalid: true };
    return { value };
  } catch {
    return { invalid: true };
  }
}

function tokenFromRequest(request, payload) {
  const headerToken = request.headers.get("x-admin-token");
  if (typeof headerToken === "string" && headerToken.trim() !== "") return headerToken.trim();
  const authorization = request.headers.get("authorization");
  if (typeof authorization === "string") {
    const match = /^Bearer\s+(.+)$/i.exec(authorization.trim());
    if (match) return match[1].trim();
  }
  const bodyToken = payload?.p_admin_token ?? payload?.token;
  if (typeof bodyToken === "string") return bodyToken.trim();
  return "";
}

async function ipKey(request) {
  const direct = request.headers.get("cf-connecting-ip");
  const forwarded = request.headers.get("x-forwarded-for");
  const raw = (direct || (forwarded ? forwarded.split(",")[0] : "") || "unknown").trim();
  const digest = await sha256Hex(`admin-ip:${raw}`);
  return digest.slice(0, 32);
}

async function hitThrottle(env, bucket, key, limit) {
  const windowStart = Math.floor(Date.now() / 1000 / WINDOW_SECONDS) * WINDOW_SECONDS;
  const row = await env.DB.prepare(THROTTLE_SQL).bind(bucket, key, windowStart).first();
  return Number(row?.count ?? 0) <= limit;
}

async function loadCredentialHashes(env) {
  const environmentHashes = new Set();
  const configured = typeof env?.ADMIN_TOKEN_SHA256 === "string" ? env.ADMIN_TOKEN_SHA256 : "";
  for (const part of configured.split(/[\s,]+/)) {
    const hash = part.trim().toLowerCase();
    if (/^[0-9a-f]{64}$/.test(hash)) environmentHashes.add(hash);
  }
  const hashes = new Set(environmentHashes);
  try {
    const result = await env.DB.prepare(ADMIN_HASHES_SQL).all();
    for (const row of result.results ?? []) {
      const hash = String(row.token_sha256 ?? "").toLowerCase();
      if (/^[0-9a-f]{64}$/.test(hash)) hashes.add(hash);
    }
  } catch {
    // admin_credential 还没建（0069 未应用）时仍可用环境摘要；两处都没有则 fail-closed。
  }
  return { hashes: [...hashes], environmentHashes };
}

async function verifyAdminToken(token, hashes) {
  if (typeof token !== "string") return false;
  if (token.length < MIN_TOKEN_LENGTH || token.length > MAX_TOKEN_LENGTH) return false;
  const digest = await sha256Hex(token);
  return digestMatches(digest, hashes);
}

function parseUserId(value) {
  if (typeof value === "number" && Number.isSafeInteger(value) && value > 0) return String(value);
  if (typeof value === "string" && /^[1-9][0-9]{0,19}$/.test(value.trim())) return value.trim();
  return null;
}

function parseId(value) {
  if (typeof value === "number" && Number.isSafeInteger(value) && value > 0) return String(value);
  if (typeof value === "string" && /^[1-9][0-9]{0,19}$/.test(value.trim())) return value.trim();
  return null;
}

function clampInt(value, fallback, min, max) {
  const number = Number(value);
  if (!Number.isFinite(number)) return fallback;
  return Math.min(max, Math.max(min, Math.trunc(number)));
}

function cleanSearch(value) {
  return String(value ?? "").trim().slice(0, MAX_SEARCH_LENGTH);
}

function escapeLike(value) {
  return value.replace(/[\\%_]/g, (char) => `\\${char}`);
}

function parseHidden(value) {
  if (value === true || value === 1 || value === "1" || value === "true") return true;
  if (value === false || value === 0 || value === "0" || value === "false") return false;
  return null;
}

async function audit(env, action, domain, targetId, detail = "", now = canonicalUtc()) {
  try {
    const statements = [
      env.DB.prepare(AUDIT_SQL)
        .bind(action, domain, String(targetId).slice(0, 80), String(detail).slice(0, 300), now),
    ];
    try {
      statements.push(env.DB.prepare(
        `INSERT INTO admin_audit_events
           (action, domain, target_id, actor, role, result, reason, before_json, after_json, created_at)
         VALUES (?, ?, ?, 'admin', '', 'ok', ?, '', '', ?)`,
      ).bind(String(action).slice(0, 60), String(domain).slice(0, 40), String(targetId).slice(0, 120), String(detail).slice(0, 300), now));
    } catch {
      // 事件表不存在时只写旧审计表。
    }
    await env.DB.batch(statements);
  } catch {
    // 审计写入失败不改变已完成的管理动作结果。
  }
}

// ---------------------------------------------------------------- actions

async function listUsers(env, payload) {
  const q = cleanSearch(payload.p_search ?? payload.search ?? payload.q);
  const like = `%${escapeLike(q)}%`;
  const prefix = `${escapeLike(q)}%`;
  const limit = clampInt(payload.p_limit ?? payload.limit, 50, 1, MAX_LIMIT);
  const offset = clampInt(payload.p_offset ?? payload.offset, 0, 0, MAX_OFFSET);
  const result = await env.DB.prepare(USERS_SQL).bind(q, like, q, prefix, limit, offset).all();
  const rows = (result.results ?? []).map((row) => ({
    id: String(row.id),
    name: row.name ?? "",
    model: row.model ?? "",
    codename: row.codename ?? "",
    ip_region: row.ip_region ?? "",
    created_at: row.created_at ?? "",
    last_seen_at: row.last_seen_at ?? "",
    banned: Boolean(row.banned),
  }));
  return json(rows);
}

async function userDetail(env, payload) {
  const userId = parseUserId(payload.p_user_id ?? payload.user_id ?? payload.id);
  if (!userId) return json({ error: "invalid_user_id" }, 400);
  const row = await env.DB.prepare(USER_DETAIL_SQL).bind(userId).first();
  if (!row) return json({});
  const credentials = await env.DB.prepare(USER_CREDENTIALS_SQL).bind(userId).all();
  const fpBans = await env.DB.prepare(USER_FP_BAN_COUNT_SQL).bind(userId).first();
  const deviceKeyShort = String(row.device_key_short ?? "");
  return json({
    id: String(row.id),
    name: row.name ?? "",
    model: row.model ?? "",
    codename: row.codename ?? "",
    ip_region: row.ip_region ?? "",
    rom: row.rom ?? "",
    rom_version: Number(row.rom_version ?? 0),
    bio: row.bio ?? "",
    has_avatar: Boolean(row.has_avatar),
    android_id: row.android_id ?? "",
    device_keys: deviceKeyShort ? [deviceKeyShort] : [],
    groups: [],
    credentials: (credentials.results ?? []).map((entry) => ({
      kind: entry.kind,
      fingerprint_short: entry.fingerprint_short,
      created_at: entry.created_at,
      last_seen_at: entry.last_seen_at,
    })),
    banned: Boolean(row.banned) || Number(fpBans?.n ?? 0) > 0,
    created_at: row.created_at ?? "",
    last_seen_at: row.last_seen_at ?? "",
  });
}

async function listBans(env) {
  const userBans = await env.DB.prepare(USER_BANS_SQL).all();
  const fpBans = await env.DB.prepare(FP_BANS_SQL).all();
  const entries = [];
  for (const row of userBans.results ?? []) {
    entries.push({
      id: `user:${row.user_id}`,
      kind: "user",
      user_id: String(row.user_id),
      name: row.name ?? "",
      reason: row.reason ?? "",
      created_at: row.created_at ?? "",
      token: "",
      device_key: "",
      fingerprint_short: "",
    });
  }
  for (const row of fpBans.results ?? []) {
    entries.push({
      id: `fp:${row.fingerprint}`,
      kind: row.kind === "device" ? "device" : "token",
      user_id: row.user_id ?? "",
      name: row.name ?? "",
      reason: row.reason ?? "",
      created_at: row.created_at ?? "",
      token: "",
      device_key: "",
      fingerprint_short: String(row.fingerprint).slice(0, 12),
    });
  }
  entries.sort((a, b) => String(b.created_at).localeCompare(String(a.created_at)));
  return json(entries.slice(0, 1000));
}

async function banUser(env, payload) {
  const userId = parseUserId(payload.p_user_id ?? payload.user_id);
  if (!userId) return json({ error: "invalid_user_id" }, 400);
  const reason = String(payload.p_reason ?? payload.reason ?? "").trim().slice(0, MAX_REASON_LENGTH);
  const principal = await env.DB.prepare(PRINCIPAL_EXISTS_SQL).bind(userId).first();
  if (!principal) return json({ banned: false, reason: "user not found" });
  const fingerprintCount = await env.DB.prepare(USER_FINGERPRINT_COUNT_SQL).bind(userId).first();
  const now = new Date().toISOString();
  const auditNow = canonicalUtc();
  await env.DB.batch([
    env.DB.prepare(BAN_UPSERT_SQL).bind(userId, reason, now),
    env.DB.prepare(FP_BAN_UPSERT_SQL).bind(reason, now, userId),
    env.DB.prepare(AUDIT_SQL).bind("ban", "users", userId, reason, auditNow),
  ]);
  return json({ banned: true, user_id: userId, fingerprints: Number(fingerprintCount?.n ?? 0) });
}

async function unban(env, payload) {
  const raw = payload.p_ban_id ?? payload.ban_id ?? payload.id;
  const value = typeof raw === "number" ? String(raw) : typeof raw === "string" ? raw.trim() : "";
  if (value === "") return json({ error: "invalid_ban_id" }, 400);
  const now = canonicalUtc();
  if (value.startsWith("fp:")) {
    const fingerprint = value.slice(3).toLowerCase();
    if (!/^[0-9a-f]{64}$/.test(fingerprint)) return json({ error: "invalid_ban_id" }, 400);
    const result = await env.DB.batch([
      env.DB.prepare("DELETE FROM identity_ban_fingerprint WHERE fingerprint = ?").bind(fingerprint),
      env.DB.prepare(AUDIT_SQL).bind("unban", "bans", fingerprint.slice(0, 12), "", now),
    ]);
    return json(Number(result[0]?.meta?.changes ?? 0) > 0);
  }
  const userId = parseUserId(value.startsWith("user:") ? value.slice(5) : value);
  if (!userId) return json({ error: "invalid_ban_id" }, 400);
  const result = await env.DB.batch([
    env.DB.prepare("DELETE FROM identity_ban WHERE user_id = ?").bind(userId),
    env.DB.prepare(
      `DELETE FROM identity_ban_fingerprint WHERE fingerprint IN (
         SELECT fingerprint FROM identity_credential_fingerprint
          WHERE user_id = ? AND kind IN ('token', 'device_key')
       )`,
    ).bind(userId),
    env.DB.prepare(AUDIT_SQL).bind("unban", "users", userId, "", now),
  ]);
  const changed = Number(result[0]?.meta?.changes ?? 0) + Number(result[1]?.meta?.changes ?? 0);
  return json(changed > 0);
}

async function stats(env) {
  const tables = {};
  for (const [name, table] of STATS_TABLES) {
    try {
      const row = await env.DB.prepare(`SELECT count(*) AS n FROM (SELECT 1 FROM ${table} LIMIT ?)`)
        .bind(STATS_CAP)
        .first();
      tables[name] = Number(row?.n ?? 0);
    } catch {
      tables[name] = null;
    }
  }
  return json({
    generated_at: new Date().toISOString(),
    cap: STATS_CAP,
    tables,
    uncovered: [],
  });
}

async function listContent(env, payload) {
  const domain = String(payload.domain ?? payload.p_domain ?? "").trim();
  if (!CONTENT_DOMAINS.has(domain)) return json({ error: "invalid_domain" }, 400);
  const q = cleanSearch(payload.q ?? payload.p_search);
  const like = `%${escapeLike(q)}%`;
  const limit = clampInt(payload.limit ?? payload.p_limit, 50, 1, CONTENT_LIMIT_MAX);
  const offset = clampInt(payload.offset ?? payload.p_offset, 0, 0, 10000);
  const result = await env.DB.prepare(CONTENT_SQL[domain]).bind(q, q, like, limit, offset).all();
  const rows = (result.results ?? []).map((row) => ({ ...row, hidden: Boolean(row.hidden) }));
  return json(rows);
}

async function moderateContent(env, payload) {
  const domain = String(payload.domain ?? payload.p_domain ?? "").trim();
  if (!CONTENT_DOMAINS.has(domain)) return json({ error: "invalid_domain" }, 400);
  const id = parseId(payload.id ?? payload.p_content_id);
  if (!id) return json({ error: "invalid_id" }, 400);
  const hidden = parseHidden(payload.hidden ?? payload.p_hidden);
  if (hidden === null) return json({ error: "invalid_hidden" }, 400);
  const now = canonicalUtc();

  if (domain === "comments") {
    const local = await env.DB.prepare("SELECT id FROM comments WHERE id = ?").bind(id).first();
    if (local) {
      await env.DB.prepare("UPDATE comments SET deleted_at = ? WHERE id = ?").bind(hidden ? now : null, id).run();
    } else {
      const shadow = await env.DB.prepare(
        "SELECT source_id FROM community_comments_shadow WHERE source_id = ? AND source_system = 'supabase'",
      ).bind(id).first();
      if (!shadow) return json({ error: "not_found" }, 404);
      if (hidden) {
        await env.DB.prepare(
          `INSERT INTO comment_hidden_overlay (source_system, source_id, owner_id, created_at)
           VALUES ('supabase', ?, 'admin', ?)
           ON CONFLICT(source_system, source_id) DO NOTHING`,
        ).bind(id, now).run();
      } else {
        await env.DB.prepare(
          "DELETE FROM comment_hidden_overlay WHERE source_system = 'supabase' AND source_id = ?",
        ).bind(id).run();
      }
    }
  } else if (domain === "posts" || domain === "post_comments" || domain === "plans") {
    const kind = domain === "posts" ? "post" : domain === "plans" ? "plan" : "post_comment";
    const exists = domain === "posts"
      ? await env.DB.prepare(
        "SELECT id FROM community_posts WHERE id = ? UNION ALL SELECT id FROM posts_snapshot WHERE id = ? LIMIT 1",
      ).bind(id, id).first()
      : domain === "plans"
        ? await env.DB.prepare(
          "SELECT id FROM plans WHERE id = ? UNION ALL SELECT id FROM plans_snapshot WHERE id = ? LIMIT 1",
        ).bind(id, id).first()
        : await env.DB.prepare(
          `SELECT id FROM post_comments WHERE id = ?
           UNION ALL SELECT id FROM post_comments_snapshot WHERE id = ? LIMIT 1`,
        ).bind(id, id).first();
    if (!exists) return json({ error: "not_found" }, 404);
    if (hidden) {
      await env.DB.prepare(
        `INSERT INTO content_deletions (kind, id, author_id, created_at)
         VALUES (?, ?, 'admin', ?)
         ON CONFLICT(kind, id) DO NOTHING`,
      ).bind(kind, id, now).run();
    } else {
      await env.DB.prepare("DELETE FROM content_deletions WHERE kind = ? AND id = ?").bind(kind, id).run();
    }
  } else if (domain === "messages") {
    // 聊天消息的「隐藏」就是原文 `message_delete` 的撤回：把 removed 置 1。只动这一列，
    // 不删行 —— 客户端的 message_hidden 掩码与回执消息都按 id 引用它。
    const row = await env.DB.prepare("SELECT id FROM messages WHERE id = ?").bind(id).first();
    if (!row) return json({ error: "not_found" }, 404);
    await env.DB.prepare("UPDATE messages SET removed = ? WHERE id = ?").bind(hidden ? 1 : 0, id).run();
  } else if (domain === "groups") {
    // 群本身没有「隐藏」这个动作：群管理是改名/公告/踢人那一套，不在内容审核这条路里。
    return json({ error: "not_moderatable" }, 400);
  } else {
    const result = await env.DB.prepare("UPDATE shared_plan_comments SET hidden = ? WHERE id = ?")
      .bind(hidden ? 1 : 0, id)
      .run();
    if (Number(result?.meta?.changes ?? 0) === 0) return json({ error: "not_found" }, 404);
  }

  await audit(env, hidden ? "hide" : "restore", domain, id, "", now);
  return json({ ok: true, domain, id, hidden });
}

async function listAirportComments(env, payload) {
  const q = cleanSearch(payload.q ?? payload.p_search);
  const airportId = String(payload.airport_id ?? payload.p_airport_id ?? "").trim();
  if (airportId !== "" && !/^[1-9][0-9]{0,19}$/.test(airportId)) return json({ error: "invalid_airport_id" }, 400);
  const like = `%${escapeLike(q)}%`;
  const limit = clampInt(payload.limit ?? payload.p_limit, 50, 1, CONTENT_LIMIT_MAX);
  const offset = clampInt(payload.offset ?? payload.p_offset, 0, 0, 10000);
  const result = await env.DB.prepare(AIRPORT_COMMENTS_SQL)
    .bind(airportId, airportId, q, q, like, limit, offset)
    .all();
  return json((result.results ?? []).map((row) => ({
    ...row,
    author_only: Boolean(row.author_only),
    hidden: Boolean(row.hidden),
  })));
}

async function listAirportReviewAirports(env) {
  const result = await env.DB.prepare(AIRPORT_REVIEW_AIRPORTS_SQL).all();
  return json((result.results ?? []).map((row) => ({
    id: String(row.id ?? ""),
    name: String(row.name ?? ""),
    kind: String(row.kind ?? ""),
    comment_count: Number(row.comment_count ?? 0),
  })));
}

async function moderateAirportComment(env, payload) {
  const raw = String(payload.id ?? payload.p_comment_id ?? "").trim();
  const match = /^(edge|supabase):([1-9][0-9]{0,19})$/.exec(raw);
  if (!match) return json({ error: "invalid_id" }, 400);
  const source = match[1];
  const id = match[2];
  const authorOnly = parseHidden(payload.author_only ?? payload.p_author_only ?? payload.hidden);
  if (authorOnly === null) return json({ error: "invalid_visibility" }, 400);

  const row = source === "edge"
    ? await env.DB.prepare("SELECT id, kind, author_id FROM comments WHERE id = ?").bind(id).first()
    : await env.DB.prepare(
      "SELECT source_id AS id, kind, author_id FROM community_comments_shadow WHERE source_system = 'supabase' AND source_id = ?",
    ).bind(id).first();
  if (!row || String(row.kind) !== "airport") return json({ error: "not_found" }, 404);

  const now = canonicalUtc();
  if (authorOnly) {
    const owner = String(row.author_id ?? "").trim();
    if (owner === "") return json({ error: "author_unavailable" }, 400);
    await env.DB.prepare(
      `INSERT INTO airport_comment_hidden_overlay (source_system, source_id, owner_id, created_at)
       VALUES (?, ?, ?, ?)
       ON CONFLICT(source_system, source_id) DO UPDATE SET owner_id = excluded.owner_id, created_at = excluded.created_at`,
    ).bind(source, id, owner, now).run();
  } else {
    await env.DB.prepare(
      "DELETE FROM airport_comment_hidden_overlay WHERE source_system = ? AND source_id = ?",
    ).bind(source, id).run();
  }
  await audit(env, authorOnly ? "hide-author-only" : "restore", "airport-comments", raw, "", now);
  return json({ ok: true, id: raw, author_only: authorOnly });
}

async function listAirports(env, payload) {
  const q = cleanSearch(payload.q ?? payload.p_search);
  const like = `%${escapeLike(q)}%`;
  const limit = clampInt(payload.limit ?? payload.p_limit, 100, 1, 500);
  const offset = clampInt(payload.offset ?? payload.p_offset, 0, 0, 10000);
  const result = await env.DB.prepare(AIRPORTS_SQL).bind(q, q, like, limit, offset).all();
  return json((result.results ?? []).map((row) => ({
    ...row,
    approved: Boolean(row.approved),
    has_subscription: Boolean(row.has_subscription),
    position: row.position === null || row.position === undefined ? null : Number(row.position),
  })));
}

function newAirportId() {
  const random = crypto.getRandomValues(new Uint32Array(1))[0] % 1000;
  return String(Date.now() * 1000 + random);
}

function canonicalAirportTime(value, fallback) {
  return typeof value === "string" && /^\d{4}-\d{2}-\d{2}T\d{2}:\d{2}:\d{2}\.\d{6}Z$/.test(value)
    ? value
    : fallback;
}

function parseAirportInput(payload, existing = null) {
  const name = String(payload.name ?? existing?.name ?? "").trim().slice(0, 60);
  if (name === "") return { error: "invalid_name" };
  const kindRaw = String(payload.kind ?? existing?.kind ?? "airport").trim();
  if (!["airport", "self", "residential"].includes(kindRaw)) return { error: "invalid_kind" };
  const url = String(payload.url ?? existing?.url ?? "").trim();
  if (url.length > 400) return { error: "invalid_url" };
  if (url !== "" && !/^https?:\/\/\S+$/i.test(url)) return { error: "invalid_url" };
  const subscribeUrl = String(payload.subscribe_url ?? existing?.subscribe_url ?? "").trim();
  if (subscribeUrl.length > 600) return { error: "invalid_subscribe_url" };
  if (subscribeUrl !== "" && !/^(https?:\/\/|ss:\/\/|ssr:\/\/|vmess:\/\/|vless:\/\/|trojan:\/\/|hysteria:\/\/|hysteria2:\/\/|hy2:\/\/|tuic:\/\/)\S+$/i.test(subscribeUrl)) {
    return { error: "invalid_subscribe_url" };
  }
  const summary = String(payload.summary ?? existing?.summary ?? "").trim().slice(0, 400);
  const author = String(payload.author ?? existing?.author ?? "").trim().slice(0, 60);
  const authorId = String(payload.author_id ?? existing?.author_id ?? "admin").trim().slice(0, 60) || "admin";
  const approved = payload.approved === undefined
    ? (existing ? Number(existing.approved ?? 0) : 1)
    : Number(parseHidden(payload.approved) ?? 0);
  let detail = payload.detail_json ?? payload.detail;
  if (detail === undefined || detail === null) detail = existing?.detail_json ?? "{}";
  if (typeof detail !== "string") detail = JSON.stringify(detail);
  try {
    const parsed = JSON.parse(detail);
    if (!parsed || typeof parsed !== "object" || Array.isArray(parsed)) return { error: "invalid_detail_json" };
    detail = JSON.stringify(parsed);
  } catch {
    return { error: "invalid_detail_json" };
  }
  return {
    value: { name, kind: kindRaw, url, subscribeUrl, summary, author, authorId, approved, detail },
  };
}

async function setAirportApproval(env, id, approved, now) {
  await env.DB.prepare(
    `INSERT INTO airport_admin_approval (entry_id, approved, updated_at)
     VALUES (?, ?, ?)
     ON CONFLICT(entry_id) DO UPDATE SET approved = excluded.approved, updated_at = excluded.updated_at`,
  ).bind(id, approved ? 1 : 0, now).run();
}

async function saveAirport(env, payload) {
  const rawId = payload.id ?? payload.p_id;
  let id = null;
  if (rawId !== undefined && rawId !== null && String(rawId).trim() !== "") {
    id = parseId(rawId);
    if (!id) return json({ error: "invalid_id" }, 400);
  }
  let existing = null;
  let local = null;
  if (id) {
    local = await env.DB.prepare(AIRPORT_MANAGE_ROW_SQL).bind(id).first();
    existing = local ?? await env.DB.prepare(AIRPORT_MANAGE_SNAPSHOT_SQL).bind(id).first();
    if (!existing) return json({ error: "not_found" }, 404);
  }
  const parsed = parseAirportInput(payload, existing);
  if (parsed.error) return json({ error: parsed.error }, 400);
  const value = parsed.value;
  const now = canonicalUtc();

  if (existing) {
    if (local) {
      await env.DB.prepare(
        `UPDATE airport_entries
            SET name = ?, kind = ?, url = ?, subscribe_url = ?, summary = ?, author = ?,
                author_id = ?, approved = ?, detail_json = ?, updated_at = ?
          WHERE id = ?`,
      ).bind(value.name, value.kind, value.url, value.subscribeUrl, value.summary, value.author,
        value.authorId, value.approved, value.detail, now, id).run();
    } else {
      const createdAt = canonicalAirportTime(existing.created_at, now);
      await env.DB.prepare(
        `INSERT INTO airport_entries (
           id, name, kind, url, subscribe_url, summary, author, author_id, approved, detail_json, created_at, updated_at
         ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)`,
      ).bind(id, value.name, value.kind, value.url, value.subscribeUrl, value.summary, value.author,
        value.authorId, value.approved, value.detail, createdAt, now).run();
    }
    await setAirportApproval(env, id, value.approved, now);
    await audit(env, "airport-update", "airports", id, value.name, now);
    return json({ ok: true, id, created: !local });
  }

  for (let attempt = 0; attempt < 3; attempt += 1) {
    const newId = newAirportId();
    try {
      const result = await env.DB.prepare(
        `INSERT INTO airport_entries (
           id, name, kind, url, subscribe_url, summary, author, author_id, approved, detail_json, created_at, updated_at
         ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)`,
      ).bind(newId, value.name, value.kind, value.url, value.subscribeUrl, value.summary, value.author,
        value.authorId, value.approved, value.detail, now, now).run();
      if (Number(result?.meta?.changes ?? 0) === 1) {
        await setAirportApproval(env, newId, value.approved, now);
        await audit(env, "airport-create", "airports", newId, value.name, now);
        return json({ ok: true, id: newId, created: true });
      }
    } catch {
      // id 撞了就换一个随机尾巴重试。
    }
  }
  return json({ error: "write_failed" }, 503);
}

async function copyAirport(env, payload) {
  const id = parseId(payload.id ?? payload.p_id);
  if (!id) return json({ error: "invalid_id" }, 400);
  const local = await env.DB.prepare(AIRPORT_MANAGE_ROW_SQL).bind(id).first();
  const row = local ?? await env.DB.prepare(AIRPORT_MANAGE_SNAPSHOT_SQL).bind(id).first();
  if (!row) return json({ error: "not_found" }, 404);
  const customName = typeof payload.name === "string" ? payload.name.trim() : "";
  const name = (customName || `${row.name}（副本）`).slice(0, 60);
  if (name === "") return json({ error: "invalid_name" }, 400);
  const now = canonicalUtc();
  for (let attempt = 0; attempt < 3; attempt += 1) {
    const newId = newAirportId();
    try {
      const result = await env.DB.prepare(
        `INSERT INTO airport_entries (
           id, name, kind, url, subscribe_url, summary, author, author_id, approved, detail_json, created_at, updated_at
         ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)`,
      ).bind(newId, name, row.kind, row.url, row.subscribe_url ?? "", row.summary, row.author,
        row.author_id, 1, row.detail_json ?? "{}", now, now).run();
      if (Number(result?.meta?.changes ?? 0) === 1) {
        await setAirportApproval(env, newId, true, now);
        await audit(env, "airport-copy", "airports", newId, `from=${id}`, now);
        return json({ ok: true, id: newId });
      }
    } catch {
      // 换随机尾巴重试。
    }
  }
  return json({ error: "write_failed" }, 503);
}

async function saveAirportOrder(env, payload) {
  const raw = payload.ids ?? payload.order;
  if (!Array.isArray(raw) || raw.length === 0 || raw.length > 500) {
    return json({ error: "invalid_order" }, 400);
  }
  const ids = [];
  const seen = new Set();
  for (const item of raw) {
    const id = parseId(item);
    if (!id || seen.has(id)) return json({ error: "invalid_order" }, 400);
    seen.add(id);
    ids.push(id);
  }
  const now = canonicalUtc();
  const statements = [env.DB.prepare("DELETE FROM airport_entry_order")];
  ids.forEach((id, index) => {
    statements.push(env.DB.prepare(
      "INSERT INTO airport_entry_order (entry_id, position) VALUES (?, ?)",
    ).bind(id, index));
  });
  await env.DB.batch(statements);
  await audit(env, "airport-order", "airports", "order", `count=${ids.length}`, now);
  return json({ ok: true, count: ids.length });
}

async function moderateAirportApproval(env, payload) {
  const id = parseId(payload.id ?? payload.p_id);
  if (!id) return json({ error: "invalid_id" }, 400);
  const approved = parseHidden(payload.approved ?? payload.p_approved);
  if (approved === null) return json({ error: "invalid_approved" }, 400);
  const local = await env.DB.prepare("SELECT id FROM airport_entries WHERE id = ?").bind(id).first();
  const snapshot = local ? null : await env.DB.prepare("SELECT id FROM airport_entries_snapshot WHERE id = ?").bind(id).first();
  if (!local && !snapshot) return json({ error: "not_found" }, 404);
  const now = canonicalUtc();
  await setAirportApproval(env, id, approved, now);
  await audit(env, approved ? "airport-approve" : "airport-unapprove", "airports", id, "", now);
  return json({ ok: true, id, approved });
}

async function setAirportVotes(env, payload) {
  const id = parseId(payload.id ?? payload.p_id);
  if (!id) return json({ error: "invalid_id" }, 400);
  const agrees = Number(payload.agrees ?? payload.p_agrees);
  const disagrees = Number(payload.disagrees ?? payload.p_disagrees);
  if (!Number.isInteger(agrees) || !Number.isInteger(disagrees) ||
      agrees < 0 || disagrees < 0 || agrees > 1000000000 || disagrees > 1000000000) {
    return json({ error: "invalid_votes" }, 400);
  }
  const local = await env.DB.prepare("SELECT id FROM airport_entries WHERE id = ?").bind(id).first();
  const snapshot = local ? null : await env.DB.prepare("SELECT id FROM airport_entries_snapshot WHERE id = ?").bind(id).first();
  if (!local && !snapshot) return json({ error: "not_found" }, 404);
  const now = canonicalUtc();
  await env.DB.prepare(
    `INSERT INTO airport_admin_votes (entry_id, agrees, disagrees, updated_at)
     VALUES (?, ?, ?, ?)
     ON CONFLICT(entry_id) DO UPDATE SET agrees = excluded.agrees, disagrees = excluded.disagrees, updated_at = excluded.updated_at`,
  ).bind(id, agrees, disagrees, now).run();
  await audit(env, "airport-votes", "airports", id, `${agrees}/${disagrees}`, now);
  return json({ ok: true, id, agrees, disagrees });
}

async function airportCatalogSignups(env) {
  const urls = [
    "https://raw.githubusercontent.com/303562915/unicanta/master/site/airports/catalog.json",
    "https://cdn.jsdelivr.net/gh/303562915/unicanta@master/site/airports/catalog.json",
    "https://303562915.github.io/unicanta/airports/catalog.json",
  ];
  for (const url of urls) {
    try {
      const response = await fetch(url, { cf: { cacheTtl: 300 } });
      if (!response.ok) continue;
      const data = await response.json();
      const entries = Array.isArray(data?.entries) ? data.entries : [];
      const map = {};
      for (const entry of entries) {
        const name = String(entry?.name ?? "").trim().toLowerCase();
        const signupUrl = String(entry?.signupUrl ?? "").trim();
        if (name !== "" && signupUrl !== "") map[name] = signupUrl;
      }
      // D1 管理端写回的邀请链接是权威源：同名条目只要 D1 url 已是邀请链接，
      // 目录 signupUrl 就不再作为回退返回，避免后台列表/客户端被旧目录覆盖。
      try {
        const rows = await env?.DB?.prepare("SELECT name, url FROM airport_entries_visible").all();
        for (const row of rows?.results ?? []) {
          const name = String(row?.name ?? "").trim().toLowerCase();
          const own = String(row?.url ?? "").trim();
          if (name && /([?&#](code|aff|invite|invite_code)=|\/i\/|\/r\/)/i.test(own)) delete map[name];
        }
      } catch {
        // 读 D1 失败时保留目录回退，不阻断目录查询。
      }
      if (Object.keys(map).length > 0) return json(map);
    } catch {
      // 换下一个源。
    }
  }
  return json({});
}

function canonicalPaymentTime(value) {
  if (typeof value !== "string" && typeof value !== "number") return null;
  const ms = typeof value === "number" ? value : Date.parse(value);
  if (!Number.isFinite(ms)) return null;
  return canonicalUtc(ms);
}

function newSponsorEntryId() {
  const random = crypto.getRandomValues(new Uint32Array(1))[0] % 1000;
  return String(Date.now() * 1000 + random);
}

async function listSponsorClaims(env, payload) {
  const raw = String(payload.status ?? "pending").trim().toLowerCase();
  const status = raw === "all" ? "" : raw;
  if (!["", "pending", "approved", "rejected"].includes(status)) {
    return json({ error: "invalid_status" }, 400);
  }
  const result = await env.DB.prepare(SPONSOR_CLAIMS_LIST_SQL)
    .bind(status, status, MAX_LIMIT)
    .all();
  return json(result.results ?? []);
}

async function reviewSponsorClaim(env, payload) {
  const id = parseId(payload.id ?? payload.p_claim_id);
  if (!id) return json({ error: "invalid_id" }, 400);
  const decision = String(payload.action ?? payload.decision ?? "").trim().toLowerCase();
  if (decision !== "approve" && decision !== "reject") {
    return json({ error: "invalid_action" }, 400);
  }
  const claim = await env.DB.prepare(SPONSOR_CLAIM_GET_SQL).bind(id).first();
  if (!claim) return json({ error: "not_found" }, 404);
  if (claim.status !== "pending") return json({ error: "already_reviewed", status: claim.status }, 409);

  const now = canonicalUtc();
  const reviewer = "admin";

  if (decision === "reject") {
    const result = await env.DB.prepare(SPONSOR_CLAIM_REJECT_SQL)
      .bind(now, reviewer, id)
      .run();
    if (Number(result?.meta?.changes ?? 0) !== 1) {
      return json({ error: "already_reviewed" }, 409);
    }
    await audit(env, "sponsor-claim-reject", "sponsors", id, "", now);
    return json({ ok: true, status: "rejected", id });
  }

  const amount = Number(payload.confirmed_amount ?? payload.amount ?? claim.claimed_amount);
  if (!Number.isFinite(amount) || amount <= 0 || amount > 100000) {
    return json({ error: "invalid_amount" }, 400);
  }
  const confirmed = Math.round(amount * 100) / 100;
  const paymentTime = canonicalPaymentTime(payload.payment_time ?? payload.paid_at);
  if (!paymentTime) return json({ error: "invalid_payment_time" }, 400);

  const entryId = newSponsorEntryId();
  const results = await env.DB.batch([
    env.DB.prepare(SPONSOR_CLAIM_INSERT_ENTRY_SQL)
      .bind(entryId, confirmed, "verified sponsorship", paymentTime, id),
    env.DB.prepare(SPONSOR_CLAIM_APPROVE_SQL)
      .bind(confirmed, paymentTime, now, reviewer, entryId, id),
  ]);
  if (Number(results[0]?.meta?.changes ?? 0) !== 1) {
    return json({ error: "already_reviewed" }, 409);
  }
  await audit(
    env,
    "sponsor-claim-approve",
    "sponsors",
    id,
    `amount=${confirmed} time=${paymentTime}`,
    now,
  );
  return json({ ok: true, status: "approved", id: Number(entryId) });
}

async function dispatch(env, action, payload, ctx) {
  if (adminModules.has(action)) {
    return adminModules.get(action)(env, payload, ctx);
  }
  switch (action) {
    case "check":
      return json(true);
    case "users":
      return listUsers(env, payload);
    case "user-detail":
      return userDetail(env, payload);
    case "bans":
      return listBans(env);
    case "ban":
      return banUser(env, payload);
    case "unban":
      return unban(env, payload);
    case "stats":
      return stats(env);
    case "content":
      return listContent(env, payload);
    case "content-moderate":
      return moderateContent(env, payload);
    case "airport-comments":
      return listAirportComments(env, payload);
    case "airport-comment-visibility":
      return moderateAirportComment(env, payload);
    case "airport-review-airports":
      return listAirportReviewAirports(env);
    case "airports":
      return listAirports(env, payload);
    case "airport-save":
      return saveAirport(env, payload);
    case "airport-copy":
      return copyAirport(env, payload);
    case "airport-order":
      return saveAirportOrder(env, payload);
    case "airport-approve":
      return moderateAirportApproval(env, payload);
    case "airport-votes-set":
      return setAirportVotes(env, payload);
    case "airport-catalog-signups":
      return airportCatalogSignups(env);
    case "sponsor-claims":
      return listSponsorClaims(env, payload);
    case "sponsor-claim-review":
      return reviewSponsorClaim(env, payload);
    default:
      return json({ error: "not_found" }, 404);
  }
}

/**
 * 管理员接口总入口。`action` 是 `/api/v1/admin/<action>` 的最后一段。
 */
export async function adminConsole(request, env, action) {
  if (request.method !== "POST") {
    return json({ error: "method_not_allowed" }, 405, { Allow: "POST" });
  }
  if (typeof action !== "string" || !ACTIONS.has(action)) {
    return json({ error: "not_found" }, 404);
  }
  if (!hasD1(env)) return json({ error: "service_unavailable" }, 503);

  const parsed = await readJsonBody(request, action === "recommend-catalog-save" ? 262144 : MAX_BODY_BYTES);
  if (parsed.tooLarge) return json({ error: "payload_too_large" }, 413);
  if (parsed.invalid) return json({ error: "invalid_json" }, 400);
  const payload = parsed.value ?? {};

  let ipDigest;
  try {
    ipDigest = await ipKey(request);
  } catch {
    return json({ error: "service_unavailable" }, 503);
  }

  try {
    const withinBudget = await hitThrottle(env, "admin_api", ipDigest, API_LIMIT_PER_MINUTE);
    if (!withinBudget) return json({ error: "rate_limited" }, 429, { "Retry-After": String(WINDOW_SECONDS) });
  } catch {
    return json({ error: "service_unavailable" }, 503);
  }

  const { hashes, environmentHashes } = await loadCredentialHashes(env);
  if (hashes.length === 0) return json({ error: "admin_not_configured" }, 503);

  const token = tokenFromRequest(request, payload);
  const allowed = await verifyAdminToken(token, hashes);
  if (!allowed) {
    let overLimit = false;
    try {
      overLimit = !(await hitThrottle(env, "admin_auth_fail", ipDigest, AUTH_FAIL_LIMIT_PER_MINUTE));
    } catch {
      overLimit = false;
    }
    return overLimit
      ? json({ error: "rate_limited" }, 429, { "Retry-After": String(WINDOW_SECONDS) })
      : json({ error: "unauthorized" }, 401);
  }

  let matchedHash = "";
  try {
    const digest = await sha256Hex(token);
    matchedHash = hashes.find((hash) => hash === digest) ?? "";
  } catch {
    matchedHash = "";
  }
  const strict = action.startsWith("research-");
  if (strict && !matchedHash) return json({ error: "service_unavailable" }, 503);
  const role = matchedHash ? await roleForHash(env, matchedHash, {
    strict, environmentAdmin: environmentHashes.has(matchedHash),
  }) : "superadmin";
  if (!role) return json({ error: "service_unavailable" }, 503);
  const ctx = {
    role,
    actor: `admin:${role}:${(matchedHash || "env").slice(0, 8)}`,
    tokenHash: matchedHash,
  };
  if (!roleAllowed(role, action)) {
    return json({ error: "forbidden" }, 403);
  }

  try {
    return await dispatch(env, action, payload, ctx);
  } catch {
    return json({ error: "internal_error" }, 500);
  }
}

