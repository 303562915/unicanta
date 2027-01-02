import {
  auditEvent,
  canonicalUtc,
  cleanSearch,
  escapeLike,
  json,
  paged,
  readPaging,
  safeJsonParse,
} from "../admin-core.js";

function validApplicationId(id) {
  return typeof id === "string" && /^[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$/.test(id);
}

async function listApplications(env, payload) {
  const paging = readPaging(payload, { defaultLimit: 20 });
  const query = cleanSearch(payload.q);
  const params = query ? [query, query, `%${escapeLike(query)}%`] : [];
  const from = `
    FROM research_applications a
    LEFT JOIN identity_principal p ON p.user_id = a.owner
    WHERE a.status = 'pending'
    ${query ? "AND (a.id = ? OR a.owner = ? OR p.display_name LIKE ? ESCAPE '\\')" : ""}
  `;
  // 清单只在单条详情中读取，列表和搜索都不查询 apps_json。
  const rows = await env.DB.prepare(`
    SELECT a.id, a.owner, p.display_name, a.created_at ${from}
    ORDER BY a.created_at, a.id LIMIT ? OFFSET ?
  `).bind(...params, paging.limit, paging.offset).all();
  const count = await env.DB.prepare(`SELECT count(*) AS total ${from}`).bind(...params).first();
  return json(paged(rows.results ?? [], count.total, paging));
}

async function applicationDetail(env, { id }) {
  if (!validApplicationId(id)) return json({ error: "invalid_id" }, 400);
  const row = await env.DB.prepare(
    "SELECT apps_json FROM research_applications WHERE id = ? AND status = 'pending'",
  ).bind(id).first();
  if (!row) return json({ error: "application_not_pending" }, 409);
  const apps = safeJsonParse(row.apps_json);
  if (!Array.isArray(apps) || !apps.every(app => typeof app?.name === "string" && typeof app.packageName === "string")) {
    return json({ error: "invalid_apps" }, 500);
  }
  return json({ id, apps: apps.map(({ name, packageName }) => ({ name, packageName })) });
}

async function reviewApplication(env, { id, action }, ctx) {
  if (!validApplicationId(id)) return json({ error: "invalid_id" }, 400);
  if (action !== "approve" && action !== "reject") return json({ error: "invalid_action" }, 400);
  const status = action === "approve" ? "approved" : "rejected";
  const now = canonicalUtc();
  // 重申会更换 id。只认审核员打开的那次申请，并在同一次写入中清除清单。
  const result = await env.DB.prepare(`
    UPDATE research_applications
       SET status = ?, reviewed_at = ?, apps_json = NULL
     WHERE id = ? AND status = 'pending'
  `).bind(status, now, id).run();
  if (result.meta?.changes !== 1) return json({ error: "application_not_pending" }, 409);
  await auditEvent(env, ctx, {
    action: "research-application-review", domain: "research", targetId: id,
    before: { status: "pending" }, after: { status }, at: now,
  });
  return json({ ok: true, id, status, notification: "queued" });
}

export const actions = {
  "research-applications": listApplications,
  "research-application-detail": applicationDetail,
  "research-application-review": reviewApplication,
};
