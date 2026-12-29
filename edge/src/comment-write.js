// 评论写侧：D1 是权威写入点。
//
// 为什么单独一个文件：读侧（comment-read.js）只服务已同步的影子副本，写侧要反过来——先落 D1，
// 再靠 comment_local_writes 告诉 comment-sync.js「这一行是本地权威，别被 Supabase 回灌覆盖」。
//
// 身份只认请求头里的 token（`Authorization: Bearer` / `X-Canta-Token`），不读 body 里的自报字段：
// body 里的身份是客户端随便填的，凭它授权等于没有授权。identity.js 只被调用，不在这里改。
//
// 三条路由：
//   POST   /api/v1/comments       新建
//   DELETE /api/v1/comments       删自己的
//   POST   /api/v1/comments/like  点赞 / 取消（幂等）

import { identityConfigured, resolveIdentity } from "./identity.js";
import { notifyFavoriteAppComment } from "./favorite-apps.js";
import { notifyFavoriteAirportComment } from "./favorite-airports.js";
import { notifyFavoriteItemComment } from "./favorites.js";
import { notifyCommentReply } from "./comment-email.js";

const COLLECTION = "/api/v1/comments";
const LIKE = "/api/v1/comments/like";

const COMMENT_KINDS = new Set(["plan", "app", "recommend", "airport"]);
// 与 comment-read.js 的 MAX_TARGET_LENGTH、Supabase `left(p_target, 200)` 同一个口径。
const MAX_TARGET_LENGTH = 200;
// 0007 里 `comments.body` 的 CHECK 是唯一真相。Supabase 那一列本来没有上限（20261121180000 去掉了
// left(p_body,1000)），这里是边缘的第一道上限，取帖子正文同一个数（community_posts.body ≤ 4000）。
const MAX_BODY_LENGTH = 4000;
const MAX_DEVICE_MODEL_LENGTH = 80;
const MAX_SYSTEM_NAME_LENGTH = 60;
const MAX_ID_LENGTH = 20;
const MAX_BODY_BYTES = 8 * 1024;
const ID_ATTEMPTS = 3;

// 配额照 Supabase 的 private.throttle_write：comment_add 20、comment_delete 20、comment_like 40，每分钟。
const WINDOW_SECONDS = 60;
const QUOTA = new Map([
  ["comment_add", 20],
  ["comment_delete", 20],
  ["comment_like", 40],
]);

const THROTTLE_SQL = `
  INSERT INTO write_throttle (bucket, key, window_start, count)
  VALUES (?, ?, ?, 1)
  ON CONFLICT(bucket, key) DO UPDATE SET
    count = CASE WHEN write_throttle.window_start = excluded.window_start
                 THEN write_throttle.count + 1 ELSE 1 END,
    window_start = excluded.window_start
  RETURNING count
`;
const BAN_SQL = `SELECT user_id FROM identity_ban WHERE user_id = ?`;
const PARENT_SQL = `
  SELECT id, coalesce(parent_id, id) AS thread_root, author_id, author, body FROM comments
   WHERE id = ? AND kind = ? AND target = ? AND deleted_at IS NULL
  UNION ALL
  SELECT source_id AS id, coalesce(parent_source_id, source_id) AS thread_root, author_id, author, body
    FROM community_comments_shadow
   WHERE source_system = 'supabase' AND source_id = ? AND kind = ? AND target = ? AND deleted_at IS NULL
  LIMIT 1
`;
const COMMENT_INSERT_SQL = `
  INSERT INTO comments (
    id, kind, target, parent_id, author, author_id, device_model, system_name, body, created_at, deleted_at, origin
  ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, NULL, 'local')
`;
// 一个 id 只留一行（主键就是 id）：同步侧只关心「这个 id 是本地写的」，最新一次操作覆盖旧值即可。
const AUDIT_INSERT_SQL = `
  INSERT INTO comment_local_writes (id, app, op, principal, at) VALUES (?, ?, ?, ?, ?)
  ON CONFLICT(id) DO UPDATE SET
    app = excluded.app, op = excluded.op, principal = excluded.principal, at = excluded.at
`;
const COMMENT_SELECT_SQL = `
  SELECT id, kind, target, author_id, deleted_at FROM comments WHERE id = ?
`;
const COMMENT_TOMBSTONE_SQL = `
  UPDATE comments SET deleted_at = ? WHERE id = ? AND author_id = ? AND deleted_at IS NULL
`;
// 影子行（Supabase 时代同步来的老评论）：它们不在 `comments` 里，只能按 0032 的覆盖表按住。
const COMMENT_SHADOW_SELECT_SQL = `
  SELECT kind, target, author_id, deleted_at FROM community_comments_shadow WHERE source_id = ?
`;
const COMMENT_HIDE_OVERLAY_SQL = `
  INSERT INTO comment_hidden_overlay (source_system, source_id, owner_id, created_at)
  VALUES (?, ?, ?, ?)
  ON CONFLICT(source_system, source_id) DO NOTHING
`;
const LIKE_INSERT_SQL = `
  INSERT INTO comment_likes (comment_id, voter, created_at) VALUES (?, ?, ?)
  ON CONFLICT(comment_id, voter) DO UPDATE SET created_at = excluded.created_at
`;
const LIKE_DELETE_SQL = `DELETE FROM comment_likes WHERE comment_id = ? AND voter = ?`;
const LIKE_UNLIKE_MARK_SQL = `
  INSERT INTO comment_likes_hidden (comment_id, voter, hidden_at)
  SELECT ?, ?, ? WHERE EXISTS (
    SELECT 1 FROM comment_likes_snapshot s WHERE s.comment_id = ? AND s.voter = ?
  )
  ON CONFLICT(comment_id, voter) DO UPDATE SET hidden_at = excluded.hidden_at
`;
const LIKE_CLEAR_MARK_SQL = `DELETE FROM comment_likes_hidden WHERE comment_id = ? AND voter = ?`;
const LIKE_COUNT_SQL = `SELECT count(*) AS likes FROM (
  SELECT s.comment_id, s.voter FROM comment_likes_snapshot s
   WHERE s.comment_id = ?
     AND NOT EXISTS (SELECT 1 FROM comment_likes l WHERE l.comment_id = s.comment_id AND l.voter = s.voter)
     AND NOT EXISTS (SELECT 1 FROM comment_likes_hidden h WHERE h.comment_id = s.comment_id AND h.voter = s.voter)
  UNION ALL
  SELECT l.comment_id, l.voter FROM comment_likes l
   WHERE l.comment_id = ?
     AND NOT EXISTS (SELECT 1 FROM comment_likes_hidden h WHERE h.comment_id = l.comment_id AND h.voter = l.voter)
)`;
const LIKE_MINE_SQL = `SELECT 1 AS one WHERE
  EXISTS (SELECT 1 FROM comment_likes l WHERE l.comment_id = ? AND l.voter = ?)
  OR (EXISTS (SELECT 1 FROM comment_likes_snapshot s WHERE s.comment_id = ? AND s.voter = ?)
      AND NOT EXISTS (SELECT 1 FROM comment_likes_hidden h WHERE h.comment_id = ? AND h.voter = ?))`;

function reply(value, status, headers = {}) {
  return new Response(value === null ? null : JSON.stringify(value), {
    status,
    headers: {
      "Cache-Control": "private, no-store",
      "Content-Type": "application/json; charset=utf-8",
      "X-Content-Type-Options": "nosniff",
      ...headers,
    },
  });
}

function hasD1(env) {
  return Boolean(env) && typeof env.DB?.prepare === "function" && typeof env.DB?.batch === "function";
}

/** 与 comment-read.js / comment-readiness.js 同一个格式：UTC 六位微秒。 */
function canonicalUtc(now = Date.now()) {
  const iso = new Date(now).toISOString();
  return `${iso.slice(0, 19)}${iso.slice(19, 23)}000Z`;
}

async function readJson(request) {
  const bytes = new Uint8Array(await request.arrayBuffer());
  if (bytes.byteLength > MAX_BODY_BYTES) return { tooLarge: true };
  try {
    return { value: JSON.parse(new TextDecoder().decode(bytes)) };
  } catch {
    return { invalid: true };
  }
}

/** 数字 id 同时接受 JSON 数字与十进制字符串；不合法返回 null。 */
function parseId(value) {
  if (typeof value === "number" && Number.isSafeInteger(value) && value > 0) return String(value);
  if (typeof value === "string" && /^[1-9][0-9]{0,19}$/.test(value) && value.length <= MAX_ID_LENGTH) return value;
  return null;
}

/**
 * 本地 id 用「毫秒 ×1000 + 三位随机数」：16 位十进制，客户端当 long 读得动，
 * 又远高于 Supabase bigserial 的当前量级（~1.8e3），回灌时不会撞号。
 */
function newCommentId(now = Date.now()) {
  const random = crypto.getRandomValues(new Uint32Array(1))[0] % 1000;
  return String(now * 1000 + random);
}

function clientIp(request) {
  const direct = request.headers.get("CF-Connecting-IP");
  if (typeof direct === "string" && direct.trim().length > 0) return direct.trim();
  const forwarded = (request.headers.get("x-forwarded-for") ?? "").split(",")[0].trim();
  return forwarded.length > 0 ? forwarded : "unknown";
}

async function isBanned(env, userId) {
  const row = await env.DB.prepare(BAN_SQL).bind(userId).first();
  return Boolean(row);
}

/**
 * 两条 key 各记一份：principal 与来源 IP。任一超限即拒，返回 retryAfter 秒数；未超限返回 0。
 *
 * 两条都记（而不是超了就提前返回），否则换身份继续刷时 IP 计数永远不会累加。
 */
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

function invalid(field) {
  return reply({ error: "invalid_body", field }, 400);
}

/**
 * 成功时照抄 Supabase 的标量返回：`comment_add` 是 bigint、`comment_delete` 是 boolean。
 * 客户端读的是 `jsonPrimitive.longOrNull`，把 id 包成对象它就读不出来了。
 * 调用方传进来的必须是已经合法的 JSON 字面量（数字 / true）。
 */
function scalarReply(literal, status = 200) {
  return new Response(literal, {
    status,
    headers: {
      "Cache-Control": "private, no-store",
      "Content-Type": "application/json; charset=utf-8",
      "X-Content-Type-Options": "nosniff",
    },
  });
}

function parseAddPayload(payload) {
  const kind = payload.kind === undefined ? "plan" : payload.kind;
  if (typeof kind !== "string" || !COMMENT_KINDS.has(kind)) return { field: "kind" };

  if (typeof payload.app !== "string") return { field: "app" };
  const target = payload.app.trim();
  if (target.length === 0 || target.length > MAX_TARGET_LENGTH) return { field: "app" };

  if (typeof payload.body !== "string" || payload.body.trim().length === 0) return { field: "body" };
  if (payload.body.length > MAX_BODY_LENGTH) return { field: "body" };

  let parentId = null;
  if (payload.parentId !== undefined && payload.parentId !== null) {
    parentId = parseId(payload.parentId);
    if (!parentId) return { field: "parentId" };
  }

  // 机型 / 系统是自报的展示字段，不是身份：截断，与 Supabase 的 left() 一致，不报错。
  for (const key of ["deviceModel", "systemName"]) {
    if (payload[key] !== undefined && payload[key] !== null && typeof payload[key] !== "string") {
      return { field: key };
    }
  }

  return {
    value: {
      kind,
      target,
      body: payload.body,
      parentId,
      deviceModel: (payload.deviceModel ?? "").trim().slice(0, MAX_DEVICE_MODEL_LENGTH),
      systemName: (payload.systemName ?? "").trim().slice(0, MAX_SYSTEM_NAME_LENGTH),
    },
  };
}

/**
 * 客户端现在发的是 Supabase 的函数式参数名（`p_kind` / `p_target` / `p_body` / `p_parent` / `p_voter`），
 * 而这条端点自己用短名。做一层别名映射，端点就能直接顶替 `comment_add` / `comment_delete` /
 * `comment_like`：客户端只改 URL，body 一个字不用动。
 *
 * 只在短名缺席时才看长名，所以两种写法混发也不会打架；`p_parent = 0` 是客户端的「不是回复」，
 * 等价于不传（`parseAddPayload` 只认 `null` / 数字 id）。
 */
const PARAM_ALIASES = {
  kind: ["p_kind"],
  app: ["p_target", "p_app"],
  body: ["p_body"],
  parentId: ["p_parent"],
  id: ["p_id"],
  liked: ["p_liked"],
  deviceModel: ["p_model"],
  systemName: ["p_system"],
};

function normalizePayload(payload) {
  if (payload === null || typeof payload !== "object" || Array.isArray(payload)) return payload;
  const normalized = { ...payload };
  for (const [canonical, aliases] of Object.entries(PARAM_ALIASES)) {
    if (normalized[canonical] !== undefined && normalized[canonical] !== null) continue;
    const alias = aliases.find((name) => normalized[name] !== undefined && normalized[name] !== null);
    if (alias !== undefined) normalized[canonical] = normalized[alias];
  }
  if (normalized.parentId === 0 || normalized.parentId === "0") normalized.parentId = null;
  return normalized;
}

function parseDeletePayload(payload) {
  const id = parseId(payload.id);
  if (!id) return { field: "id" };
  if (payload.kind !== undefined && (typeof payload.kind !== "string" || !COMMENT_KINDS.has(payload.kind))) {
    return { field: "kind" };
  }
  if (payload.app !== undefined && typeof payload.app !== "string") return { field: "app" };
  return {
    value: {
      id,
      kind: payload.kind ?? null,
      app: typeof payload.app === "string" ? payload.app.trim() : null,
    },
  };
}

function parseLikePayload(payload) {
  const id = parseId(payload.id);
  if (!id) return { field: "id" };
  if (typeof payload.liked !== "boolean") return { field: "liked" };
  return { value: { id, liked: payload.liked } };
}

/**
 * 新评论：父评论必须同 kind 同 target 且活着；回复的回复挂到线程根（Supabase 也是这么摊平的）。
 */
async function addComment(env, identity, parsed, now, ctx = null) {
  const { kind, target, body, parentId, deviceModel, systemName } = parsed;
  let rootId = null;
  let parentComment = null;
  if (parentId) {
    const parent = await env.DB.prepare(PARENT_SQL).bind(parentId, kind, target, parentId, kind, target).first();
    if (!parent) return invalid("parentId");
    rootId = String(parent.thread_root ?? parent.id);
    parentComment = parent;
  }

  const createdAt = canonicalUtc(now);
  const author = identity.displayName && identity.displayName.length > 0 ? identity.displayName : `#${identity.userId}`;

  for (let attempt = 0; attempt < ID_ATTEMPTS; attempt += 1) {
    const id = newCommentId(now);
    try {
      // 评论与审计一起写：审计少一行，下一次同步就可能把这条本地评论覆盖掉。
      const results = await env.DB.batch([
        env.DB.prepare(COMMENT_INSERT_SQL).bind(
          id, kind, target, rootId, author, identity.userId, deviceModel, systemName, body, createdAt,
        ),
        env.DB.prepare(AUDIT_INSERT_SQL).bind(id, `${kind}:${target}`, "insert", identity.userId, Math.floor(now / 1000)),
      ]);
      if (Number(results?.[0]?.meta?.changes ?? 0) === 1) {
        // 评论收藏邮件与直接回复邮件在评论落库后触发；邮件失败不影响评论写入。
        const jobs = [];
        if (!parentComment && kind === "app") {
          jobs.push(notifyFavoriteAppComment(env, {
            packageName: target,
            author,
            body,
            excludeUserId: identity.userId,
            now,
          }));
        } else if (!parentComment && kind === "airport") {
          jobs.push(notifyFavoriteAirportComment(env, {
            airportId: target,
            author,
            body,
            excludeUserId: identity.userId,
            now,
          }));
        } else if (!parentComment && kind === "plan") {
          jobs.push(notifyFavoriteItemComment(env, {
            kind: "plan",
            itemId: target,
            author,
            body,
            excludeUserId: identity.userId,
            now,
          }));
        }
        if (parentComment) {
          jobs.push(notifyCommentReply(env, {
            kind,
            target,
            parentAuthorId: parentComment.author_id,
            parentAuthor: parentComment.author,
            parentBody: parentComment.body,
            replyAuthorId: identity.userId,
            replyAuthor: author,
            replyBody: body,
          }, typeof env.sendMail === "function" ? { sendMail: env.sendMail } : {}));
        }
        const job = Promise.all(jobs.map((task) => task.catch(() => ({ ok: false }))));
        if (ctx && typeof ctx.waitUntil === "function") ctx.waitUntil(job);
        else await job;
        // 与 `public.comment_add` 一样只回一个 id；客户端 longOrNull 拿得到就是成功。
        return scalarReply(id);
      }
    } catch {
      // id 撞了或约束拒绝：换个随机尾巴重试，超次数就报失败（不吞成 200）。
    }
  }
  return reply({ error: "write_failed" }, 503);
}

async function deleteComment(env, identity, parsed, now) {
  const row = await env.DB.prepare(COMMENT_SELECT_SQL).bind(parsed.id).first();
  if (!row) {
    // 本地没有这一行不代表「不存在」：Supabase 时代写的评论活在影子表里（0032）。
    // 以前这里直接 404，客户端只好回退 Supabase，而那边整体 402 ——
    // 表现就是「自己几天前发的评论永远删不掉」。
    return deleteShadowComment(env, identity, parsed, now);
  }
  if (String(row.author_id) !== String(identity.userId)) return reply({ error: "forbidden" }, 403);
  if (parsed.app !== null && String(row.target) !== parsed.app) return reply({ error: "forbidden" }, 403);
  if (parsed.kind !== null && String(row.kind) !== parsed.kind) return reply({ error: "forbidden" }, 403);

  // 已经删过：重放同一个删除不报错，也不再写第二行审计。
  if (row.deleted_at) return scalarReply("true");

  try {
    await env.DB.batch([
      env.DB.prepare(COMMENT_TOMBSTONE_SQL).bind(canonicalUtc(now), parsed.id, identity.userId),
      env.DB.prepare(AUDIT_INSERT_SQL).bind(
        parsed.id, `${row.kind}:${row.target}`, "delete", identity.userId, Math.floor(now / 1000),
      ),
    ]);
  } catch {
    return reply({ error: "write_failed" }, 503);
  }
  // `comment_delete` 回 boolean。
  return scalarReply("true");
}

/**
 * 删一条**影子**评论（Supabase 时代同步来的，只在 `community_comments_shadow` 里）。
 *
 * 影子表每轮刷新是整表覆盖，往里写 `deleted_at` 下一轮就没了，所以按 0032 的
 * `comment_hidden_overlay` 记一笔，`comments_visible` 负责把盖掉的滤出去。
 *
 * 语义照抄本机那条：不是自己的 403、已经盖过的重放回 true、写失败 503、
 * 影子表里也没有才 404。审计行照写，方便对账。
 */
async function deleteShadowComment(env, identity, parsed, now) {
  const shadow = await env.DB.prepare(COMMENT_SHADOW_SELECT_SQL).bind(parsed.id).first();
  if (!shadow) return reply({ error: "not_found" }, 404);
  if (String(shadow.author_id) !== String(identity.userId)) return reply({ error: "forbidden" }, 403);
  if (parsed.app !== null && String(shadow.target) !== parsed.app) return reply({ error: "forbidden" }, 403);
  if (parsed.kind !== null && String(shadow.kind) !== parsed.kind) return reply({ error: "forbidden" }, 403);
  if (shadow.deleted_at) return scalarReply("true");

  try {
    await env.DB.batch([
      env.DB.prepare(COMMENT_HIDE_OVERLAY_SQL).bind("supabase", parsed.id, identity.userId, canonicalUtc(now)),
      env.DB.prepare(AUDIT_INSERT_SQL).bind(
        parsed.id, `${shadow.kind}:${shadow.target}`, "delete", identity.userId, Math.floor(now / 1000),
      ),
    ]);
  } catch {
    return reply({ error: "write_failed" }, 503);
  }
  return scalarReply("true");
}

async function likeComment(env, identity, parsed, now) {
  const row = await env.DB.prepare(COMMENT_SELECT_SQL).bind(parsed.id).first();
  if (!row || row.deleted_at) return reply({ error: "not_found" }, 404);

  try {
    if (parsed.liked) {
      await env.DB.batch([
        env.DB.prepare(LIKE_INSERT_SQL).bind(parsed.id, identity.userId, canonicalUtc(now)),
        env.DB.prepare(LIKE_CLEAR_MARK_SQL).bind(parsed.id, identity.userId),
      ]);
    } else {
      await env.DB.batch([
        env.DB.prepare(LIKE_DELETE_SQL).bind(parsed.id, identity.userId),
        env.DB.prepare(LIKE_UNLIKE_MARK_SQL).bind(parsed.id, identity.userId, canonicalUtc(now), parsed.id, identity.userId),
      ]);
    }
    const total = await env.DB.prepare(LIKE_COUNT_SQL).bind(parsed.id, parsed.id).first();
    const mine = await env.DB.prepare(LIKE_MINE_SQL).bind(parsed.id, identity.userId, parsed.id, identity.userId, parsed.id, identity.userId).first();
    return reply({ likes: Number(total?.likes ?? 0), liked: Boolean(mine) }, 200);
  } catch {
    return reply({ error: "write_failed" }, 503);
  }
}

/**
 * 三条写路由的入口。
 *
 * 返回 null 表示「这条请求不归我」——只有 `GET`/`HEAD /api/v1/comments` 会这样，
 * 好让 index.js 把读请求继续交给 comment-read.js。
 */
export async function commentWrite(request, env, ctx = null) {
  const { pathname } = new URL(request.url);
  if (pathname !== COLLECTION && pathname !== LIKE) return null;
  if (pathname === COLLECTION && (request.method === "GET" || request.method === "HEAD")) return null;

  let action = null;
  if (pathname === COLLECTION && request.method === "POST") action = "add";
  else if (pathname === COLLECTION && request.method === "DELETE") action = "delete";
  else if (pathname === LIKE && request.method === "POST") action = "like";
  else {
    return reply({ error: "method_not_allowed" }, 405, {
      Allow: pathname === LIKE ? "POST" : "GET, POST, DELETE",
    });
  }

  if (!hasD1(env)) return reply({ error: "service_unavailable" }, 503);
  if (!identityConfigured(env)) return reply({ error: "identity_not_configured" }, 503);

  if (!request.headers.get("Content-Type")?.toLowerCase().startsWith("application/json")) {
    return reply({ error: "unsupported_media_type" }, 415);
  }

  const parsed = await readJson(request);
  if (parsed.tooLarge) return reply({ error: "payload_too_large" }, 413);
  if (parsed.invalid) return reply({ error: "invalid_json" }, 400);
  const payload = normalizePayload(parsed.value);
  if (payload === null || typeof payload !== "object" || Array.isArray(payload)) {
    return reply({ error: "invalid_body", field: "body" }, 400);
  }

  let identity;
  try {
    identity = await resolveIdentity(request, env);
  } catch {
    return reply({ error: "identity_not_configured" }, 503);
  }
  if (!identity) return reply({ error: "identity_required" }, 401);

  try {
    if (await isBanned(env, identity.userId)) return reply({ error: "banned" }, 403);
  } catch {
    // 封禁表读不出来就当没封：写侧不该因为一张附表挂掉而全站写不进去。
  }

  const validated = action === "add"
    ? parseAddPayload(payload)
    : action === "delete"
      ? parseDeletePayload(payload)
      : parseLikePayload(payload);
  if (validated.field) return invalid(validated.field);

  const now = Date.now();
  try {
    const retryAfter = await throttle(env, action === "add" ? "comment_add" : action === "delete" ? "comment_delete" : "comment_like", [
      `principal:${identity.userId}`,
      `ip:${clientIp(request)}`,
    ], now);
    if (retryAfter > 0) return reply({ error: "rate_limited", retryAfter }, 429);
  } catch {
    return reply({ error: "service_unavailable" }, 503);
  }

  try {
    if (action === "add") return await addComment(env, identity, validated.value, now, ctx);
    if (action === "delete") return await deleteComment(env, identity, validated.value, now);
    return await likeComment(env, identity, validated.value, now);
  } catch {
    return reply({ error: "write_failed" }, 503);
  }
}
