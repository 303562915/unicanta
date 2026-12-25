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
