import {
  auditEvent,
  canonicalUtc,
  cleanSearch,
  escapeLike,
  json,
  paged,
  readPaging,
  requireRole,
} from "../admin-core.js";

function unavailable() {
  return json({ error: "data_unavailable", available: false }, 503);
}

async function readComment(env, source, id) {
  if (source === "edge") {
    return env.DB.prepare(
      `SELECT id, kind, target AS airport_id, author_id, deleted_at,
              CASE WHEN EXISTS (SELECT 1 FROM airport_comment_hidden_overlay o WHERE o.source_system = 'edge' AND o.source_id = comments.id) THEN 1 ELSE 0 END AS author_only
         FROM comments WHERE id = ?`,
    ).bind(id).first();
  }
  return env.DB.prepare(
    `SELECT source_id AS id, kind, target AS airport_id, author_id, deleted_at,
            CASE WHEN EXISTS (SELECT 1 FROM airport_comment_hidden_overlay o WHERE o.source_system = 'supabase' AND o.source_id = community_comments_shadow.source_id) THEN 1 ELSE 0 END AS author_only
       FROM community_comments_shadow WHERE source_system = 'supabase' AND source_id = ?`,
  ).bind(id).first();
}

function parseCommentId(value) {
  const raw = String(value ?? "").trim();
  const match = /^(edge|supabase):([1-9][0-9]{0,19})$/.exec(raw);
  return match ? { raw, source: match[1], id: match[2] } : null;
}

async function airportCommentVisibilityV2(env, payload, ctx) {
  const denied = requireRole(ctx, ["airport"]);
  if (denied) return denied;
  const parsed = parseCommentId(payload.id);
  if (!parsed) return json({ error: "invalid_id" }, 400);
  const visibility = String(payload.visibility ?? "").toLowerCase();
  if (!["author_only", "public", "hidden"].includes(visibility)) return json({ error: "invalid_visibility" }, 400);
  const reason = typeof payload.reason === "string" ? payload.reason.trim() : "";
  if (reason.length > 300) return json({ error: "invalid_reason" }, 400);
  const now = canonicalUtc();

  try {
    const row = await readComment(env, parsed.source, parsed.id);
    if (!row || row.kind !== "airport") return json({ error: "not_found" }, 404);
    const before = {
      visibility: row.author_only ? "author_only" : row.deleted_at ? "hidden" : "public",
      deleted: Boolean(row.deleted_at),
      author_only: Boolean(row.author_only),
    };
    if (visibility === "author_only") {
      const ownerId = String(row.author_id ?? "").trim();
      if (!ownerId) return json({ error: "author_unavailable" }, 400);
      await env.DB.prepare(
        `INSERT INTO airport_comment_hidden_overlay (source_system, source_id, owner_id, created_at)
         VALUES (?, ?, ?, ?)
         ON CONFLICT(source_system, source_id) DO UPDATE SET owner_id = excluded.owner_id, created_at = excluded.created_at`,
      ).bind(parsed.source, parsed.id, ownerId, now).run();
      if (parsed.source === "edge") {
        await env.DB.prepare("UPDATE comments SET deleted_at = NULL WHERE id = ?").bind(parsed.id).run();
      } else {
        await env.DB.prepare(
          "UPDATE community_comments_shadow SET deleted_at = NULL WHERE source_system = 'supabase' AND source_id = ?",
        ).bind(parsed.id).run();
        await env.DB.prepare("DELETE FROM comment_hidden_overlay WHERE source_system = 'supabase' AND source_id = ?")
          .bind(parsed.id).run();
      }
    } else if (visibility === "public") {
      await env.DB.prepare("DELETE FROM airport_comment_hidden_overlay WHERE source_system = ? AND source_id = ?")
        .bind(parsed.source, parsed.id).run();
      if (parsed.source === "edge") {
        await env.DB.prepare("UPDATE comments SET deleted_at = NULL WHERE id = ?").bind(parsed.id).run();
      } else {
        await env.DB.prepare(
          "UPDATE community_comments_shadow SET deleted_at = NULL WHERE source_system = 'supabase' AND source_id = ?",
        ).bind(parsed.id).run();
        await env.DB.prepare("DELETE FROM comment_hidden_overlay WHERE source_system = 'supabase' AND source_id = ?")
          .bind(parsed.id).run();
      }
    } else if (parsed.source === "edge") {
      await env.DB.prepare("DELETE FROM airport_comment_hidden_overlay WHERE source_system = 'edge' AND source_id = ?")
        .bind(parsed.id).run();
      await env.DB.prepare("UPDATE comments SET deleted_at = ? WHERE id = ?").bind(now, parsed.id).run();
    } else {
      await env.DB.prepare("DELETE FROM airport_comment_hidden_overlay WHERE source_system = 'supabase' AND source_id = ?")
        .bind(parsed.id).run();
      await env.DB.prepare(
        `INSERT INTO comment_hidden_overlay (source_system, source_id, owner_id, created_at)
         VALUES ('supabase', ?, 'admin', ?)
         ON CONFLICT(source_system, source_id) DO UPDATE SET owner_id = excluded.owner_id, created_at = excluded.created_at`,
      ).bind(parsed.id, now).run();
      try {
        await env.DB.prepare(
          "UPDATE community_comments_shadow SET deleted_at = ? WHERE source_system = 'supabase' AND source_id = ?",
        ).bind(now, parsed.id).run();
      } catch {
        // Shadow 迁移若尚无 deleted_at 列，comment_hidden_overlay 仍能保证隐藏。
      }
    }
    await auditEvent(env, ctx, {
      action: visibility === "public" ? "airport-comment-restore" : visibility === "hidden" ? "airport-comment-hide" : "airport-comment-author-only",
      domain: "airport-comments", targetId: parsed.raw, detail: reason,
      before,
      after: { visibility, source: parsed.source, reason },
    });
    return json({ ok: true, id: parsed.raw, visibility });
  } catch {
    return unavailable();
  }
}

async function airportCommentHistory(env, payload, ctx) {
  const parsed = parseCommentId(payload.id);
  if (!parsed) return json({ error: "invalid_id" }, 400);
  try {
    const result = await env.DB.prepare(
      `SELECT id, action, domain, target_id, actor, role, result, reason,
              before_json, after_json, created_at
         FROM admin_audit_events
        WHERE target_id IN (?, ?) AND (domain = 'airport-comments' OR lower(action) LIKE '%hide%' OR lower(action) LIKE '%restore%')
        ORDER BY created_at DESC, id DESC LIMIT 20`,
    ).bind(parsed.raw, parsed.id).all();
    return json(result.results ?? []);
  } catch {
    return unavailable();
  }
}

async function airportReviewAirportsV2(env, payload, ctx) {
  const paging = readPaging(payload);
  const q = cleanSearch(payload.q);
  const kind = String(payload.kind ?? "all").toLowerCase();
  if (!["airport", "self", "residential", "all"].includes(kind)) return json({ error: "invalid_kind" }, 400);
  const where = [];
  const args = [];
  if (q) {
    const like = `%${escapeLike(q)}%`;
    where.push("(g.airport_id = ? OR g.airport_id LIKE ? ESCAPE '\\' OR coalesce(a.name, '') LIKE ? ESCAPE '\\')");
    args.push(q, `${escapeLike(q)}%`, like);
  }
  if (kind !== "all") {
    where.push("a.kind = ?");
    args.push(kind);
  }
  const whereSql = where.length ? ` WHERE ${where.join(" AND ")}` : "";
  try {
    const source = `
      SELECT airport_id, count(*) AS comment_count FROM (
        SELECT target AS airport_id FROM comments WHERE kind = 'airport'
        UNION ALL
        SELECT target AS airport_id FROM community_comments_shadow WHERE source_system = 'supabase' AND kind = 'airport'
      ) GROUP BY airport_id`;
    const total = await env.DB.prepare(
      `SELECT count(*) AS n FROM (${source}) g LEFT JOIN airport_entries_visible a ON a.id = g.airport_id${whereSql}`,
    ).bind(...args).first();
    const result = await env.DB.prepare(
      `SELECT g.airport_id AS id,
              coalesce(a.name, '机场 #' || g.airport_id) AS name,
              coalesce(a.kind, '') AS kind, g.comment_count
         FROM (${source}) g LEFT JOIN airport_entries_visible a ON a.id = g.airport_id
         ${whereSql} ORDER BY name COLLATE NOCASE ASC, g.airport_id ASC LIMIT ? OFFSET ?`,
    ).bind(...args, paging.limit, paging.offset).all();
    return json(paged((result.results ?? []).map((row) => ({
      id: String(row.id), name: String(row.name ?? ""), kind: String(row.kind ?? ""),
      comment_count: Number(row.comment_count ?? 0),
    })), total?.n ?? 0, paging));
  } catch {
    return unavailable();
  }
}

export const actions = {
  "airport-comment-visibility-v2": airportCommentVisibilityV2,
  "airport-comment-history": airportCommentHistory,
  "airport-review-airports-v2": airportReviewAirportsV2,
};
