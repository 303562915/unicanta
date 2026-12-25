import { ensureIdentity } from "./user-email.js";

const KINDS = [
  ["plans", "plan"],
  ["posts", "post"],
  ["sharedPlans", "shared_plan"],
];
const MAX_ITEMS = 300;

function json(body, status = 200) {
  return new Response(JSON.stringify(body), {
    status,
    headers: {
      "Cache-Control": "no-store",
      "Content-Type": "application/json; charset=utf-8",
      "X-Content-Type-Options": "nosniff",
    },
  });
}

/** 只收正整数编号，去重、保序、限长。 */
function parseIds(value) {
  const raw = Array.isArray(value) ? value : [];
  const ids = [];
  const seen = new Set();
  for (const item of raw) {
    const id = String(item ?? "").trim();
    if (!/^[1-9][0-9]{0,19}$/.test(id) || seen.has(id)) continue;
    seen.add(id);
    ids.push(id);
    if (ids.length >= MAX_ITEMS) break;
  }
  return ids;
}

/**
 * GET/POST /api/v1/favorites —— 这个账号收藏的方案 / 帖子 / 分享集（重装后恢复用）。
 *
 * GET  : `{ plans: ["12",...], posts: [...], sharedPlans: [...] }`（按收藏顺序，最近在前）
 * POST : `{ plans: [...], posts: [...], sharedPlans: [...] }` 整份替换。
 * 应用与机场分别走 `/api/v1/favorite-apps` / `/api/v1/favorite-airports`（那边带邮件开关）。
 */
export async function favoritesSync(request, env = {}) {
  if (request.method !== "GET" && request.method !== "POST") {
    return json({ error: "method_not_allowed" }, 405);
  }
  if (!env.DB?.prepare) return json({ error: "not_ready" }, 503);
  if (!env.IDENTITY_HMAC_SECRET) return json({ error: "identity_unavailable" }, 503);

  const identity = await ensureIdentity(request, env);
  if (!identity?.userId) return json({ error: "unauthorized" }, 401);
  const userId = String(identity.userId);

  if (request.method === "GET") {
    try {
      const rows = await env.DB.prepare(
        `SELECT kind, item_id FROM favorite_items
          WHERE user_id = ?
          ORDER BY kind ASC, position ASC`,
      ).bind(userId).all();
      const result = { plans: [], posts: [], sharedPlans: [] };
      const keyOf = Object.fromEntries(KINDS.map(([key, kind]) => [kind, key]));
      for (const row of rows?.results || []) {
        const key = keyOf[String(row.kind || "")];
        if (key) result[key].push(String(row.item_id || ""));
      }
      return json(result);
    } catch (error) {
      return json({ error: "favorites_read_failed", message: String(error?.message || error).slice(0, 160) }, 503);
    }
  }

  let payload;
  try {
    payload = await request.json();
  } catch {
    return json({ error: "invalid_json" }, 400);
  }
  const now = new Date().toISOString();
  const statements = [];
  const counts = {};
  for (const [key, kind] of KINDS) {
    const ids = parseIds(payload?.[key]);
    counts[key] = ids.length;
    statements.push(
      env.DB.prepare("DELETE FROM favorite_items WHERE user_id = ? AND kind = ?").bind(userId, kind),
    );
    ids.forEach((id, index) => {
      statements.push(
        env.DB.prepare(
          `INSERT INTO favorite_items (user_id, kind, item_id, position, created_at, updated_at)
           VALUES (?,?,?,?,?,?)`,
        ).bind(userId, kind, id, index, now, now),
      );
    });
  }
  try {
    await env.DB.batch(statements);
  } catch (error) {
    return json({ error: "favorites_write_failed", message: String(error?.message || error).slice(0, 160) }, 503);
  }
  return json({ ok: true, counts });
}

const KIND_LABELS = {
  plan: "方案",
  post: "帖子",
  shared_plan: "分享集",
};

const TITLE_SQL = {
  plan: "SELECT title FROM plans WHERE id = ?",
  post: "SELECT title FROM community_posts WHERE id = ?",
  shared_plan: "SELECT title FROM shared_plans WHERE id = ?",
};

async function titleOf(env, kind, itemId) {
  try {
    const row = await env.DB.prepare(TITLE_SQL[kind]).bind(itemId).first();
    return String(row?.title || "").trim();
  } catch {
    return "";
  }
}

async function defaultSendMail(env, mail) {
  const { sendSmtpMail } = await import("./smtp.js");
  return sendSmtpMail(env, mail);
}

/**
 * 方案 / 帖子 / 分享集有新评论落库后，立刻通知收藏了它的用户（与收藏应用 / 机场的即时提醒同一套）。
 *
 * 只发给收藏了这一条、绑定了邮箱、且不是评论作者的人。这几个收藏没有单独的邮件开关，
 * 默认都通知；发送失败只记日志，不影响评论写入。
 */
export async function notifyFavoriteItemComment(env, info, options = {}) {
  const kind = String(info?.kind ?? "");
  const itemId = String(info?.itemId ?? "").trim();
  if (!env?.DB?.prepare || !KIND_LABELS[kind] || !/^[1-9][0-9]{0,19}$/.test(itemId)) {
    return { ok: false, skipped: true, reason: "invalid_target" };
  }
  const sendMail = options.sendMail ?? defaultSendMail;
  if (!options.sendMail && (!env.FOXMAIL_USER || !env.FOXMAIL_AUTH_CODE)) {
    return { ok: true, skipped: true, reason: "smtp_not_configured" };
  }

  const excludeUserId = String(info?.excludeUserId ?? "");
  const rows = await env.DB.prepare(
    `SELECT f.user_id, e.email
       FROM favorite_items f
       JOIN user_emails e ON e.user_id = f.user_id
      WHERE f.kind = ? AND f.item_id = ? AND e.email <> '' AND f.user_id <> ?`,
  ).bind(kind, itemId, excludeUserId).all();
  const targets = rows?.results || [];
  if (!targets.length) return { ok: true, checked: 0, sent: 0, failed: 0 };

  const label = KIND_LABELS[kind];
  const title = String(info?.title ?? "").trim() || await titleOf(env, kind, itemId);
  const name = title || `#${itemId}`;
  const excerpt = String(info?.body ?? "").replace(/\s+/g, " ").trim().slice(0, 200);
  const author = String(info?.author ?? "").trim() || "有人";
  const subject = `UniCanta 收藏的${label}有新评论：${name}`;
  const text = [
    `你收藏的${label}有新评论：`,
    "",
    `${name}（#${itemId}）`,
    `${author}：${excerpt}`,
    "",
    "打开 UniCanta，在「我的 → 收藏」里查看最新评论。",
    "不想再收到提醒：在该条详情页取消收藏即可。",
  ].join("\r\n");

  let sent = 0;
  let failed = 0;
  for (const row of targets) {
    try {
      await sendMail(env, { to: String(row.email || "").trim(), subject, text });
      sent++;
    } catch (error) {
      failed++;
      console.warn(JSON.stringify({
        task: "favorite_item_comment_notify",
        ok: false,
        error: String(error?.message || error).slice(0, 200),
      }));
    }
  }
  return { ok: true, checked: targets.length, sent, failed };
}
