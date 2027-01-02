import {
  auditEvent,
  canonicalUtc,
  cleanSearch,
  escapeLike,
  json,
  maskSecret,
  paged,
  parseUserId,
  readPaging,
  requireRole,
  safeJsonParse,
} from "../admin-core.js";
import { titlesOfOwner } from "../title-read.js";

function unavailable() {
  return json({ error: "data_unavailable", available: false }, 503);
}

function dateBound(value, upper = false) {
  if (value === undefined || value === null || String(value).trim() === "") return { ok: true, value: "" };
  const raw = String(value).trim();
  const parsed = Date.parse(raw);
  if (!Number.isFinite(parsed)) return { ok: false };
  const ms = upper && /^\d{4}-\d{2}-\d{2}$/.test(raw) ? parsed + 86_399_999 : parsed;
  return { ok: true, value: canonicalUtc(ms).replace(/\.(\d{3})000Z$/, ".$1Z") };
}

function textLength(value) {
  return Array.from(String(value ?? "")).length;
}

function textPrefix(value, count) {
  return Array.from(String(value ?? "")).slice(0, count).join("");
}

function canonicalIdentityUtc() {
  return canonicalUtc().replace(/\.(\d{3})000Z$/, ".$1Z");
}

const STANDARD_TITLE_GRANT_KEYS = new Map([
  ["维护者", "staff"], ["赞助者", "sponsor"], ["元老", "founder"], ["方案作者", "author"],
  ["评价者", "reviewer_10"], ["评价家", "reviewer_50"], ["首席评测", "reviewer_200"],
]);

function canonicalTitleGrant(value) {
  const trimmed = value.trim();
  return STANDARD_TITLE_GRANT_KEYS.get(trimmed) ?? trimmed;
}

const FIX_SUBMISSION_EXISTS_SQL = `(EXISTS (SELECT 1 FROM description_fixes f WHERE f.author_id = u.user_id)
  OR EXISTS (SELECT 1 FROM description_fixes_snapshot f WHERE f.author_id = u.user_id)
  OR EXISTS (SELECT 1 FROM level_fixes f WHERE f.author_id = u.user_id)
  OR EXISTS (SELECT 1 FROM level_fixes_snapshot f WHERE f.author_id = u.user_id)
  OR EXISTS (SELECT 1 FROM package_additions f WHERE f.author_id = u.user_id)
  OR EXISTS (SELECT 1 FROM package_additions_snapshot f WHERE f.author_id = u.user_id))`;

function dateFilters(payload) {
  const from = dateBound(payload.from);
  const to = dateBound(payload.to, true);
  const activeFrom = dateBound(payload.active_from);
  const activeTo = dateBound(payload.active_to, true);
  return from.ok && to.ok && activeFrom.ok && activeTo.ok
    ? { ok: true, from: from.value, to: to.value, activeFrom: activeFrom.value, activeTo: activeTo.value }
    : { ok: false };
}

async function allRows(statement) {
  const result = await statement.all();
  return result.results ?? [];
}

async function countRows(env, sql, id) {
  try {
    const row = await env.DB.prepare(sql).bind(id).first();
    return Number(row?.n ?? 0);
  } catch {
    return null;
  }
}

async function usersV2(env, payload, ctx) {
  const paging = readPaging(payload);
  const q = cleanSearch(payload.q);
  const model = cleanSearch(payload.model);
  const codename = cleanSearch(payload.codename);
  const rom = cleanSearch(payload.rom);
  const region = cleanSearch(payload.region);
  const banned = String(payload.banned ?? "all").toLowerCase();
  const hasFix = String(payload.has_fix ?? "all").trim().toLowerCase() || "all";
  const sort = String(payload.sort ?? "created_desc").toLowerCase();
  if (!["all", "true", "false", "banned", "active"].includes(banned)) return json({ error: "invalid_banned" }, 400);
  if (!["all", "true", "false"].includes(hasFix)) return json({ error: "invalid_has_fix" }, 400);
  if (!["created_desc", "created_asc", "last_seen_desc", "last_seen_asc", "name_asc"].includes(sort)) {
    return json({ error: "invalid_sort" }, 400);
  }
  const dates = dateFilters(payload);
  if (!dates.ok) return json({ error: "invalid_date" }, 400);

  const where = [];
  const args = [];
  const add = (sql, ...values) => { where.push(sql); args.push(...values); };
  if (q) {
    const like = `%${escapeLike(q)}%`;
    const prefix = `${escapeLike(q)}%`;
    add("(u.user_id = ? OR u.user_id LIKE ? ESCAPE '\\' OR u.display_name LIKE ? ESCAPE '\\')", q, prefix, like);
  }
  if (model) add("coalesce(p.model, '') LIKE ? ESCAPE '\\'", `%${escapeLike(model)}%`);
  if (codename) add("coalesce(p.codename, '') LIKE ? ESCAPE '\\'", `%${escapeLike(codename)}%`);
  if (rom) add("coalesce(m.rom, '') LIKE ? ESCAPE '\\'", `%${escapeLike(rom)}%`);
  if (region) add("coalesce(m.ip_region, '') LIKE ? ESCAPE '\\'", `%${escapeLike(region)}%`);
  if (banned !== "all") add(
    `(b.user_id IS NOT NULL OR EXISTS (
       SELECT 1 FROM identity_ban_fingerprint f
       JOIN identity_credential_fingerprint c ON c.fingerprint = f.fingerprint
       WHERE c.user_id = u.user_id
     )) = ?`,
    banned === "true" || banned === "banned" ? 1 : 0,
  );
  if (hasFix !== "all") add(`${FIX_SUBMISSION_EXISTS_SQL} = ?`, hasFix === "true" ? 1 : 0);
  if (dates.from) add("u.created_at >= ?", dates.from);
  if (dates.to) add("u.created_at <= ?", dates.to);
  if (dates.activeFrom) add("u.last_seen_at >= ?", dates.activeFrom);
  if (dates.activeTo) add("u.last_seen_at <= ?", dates.activeTo);
  const fromSql = `FROM identity_principal u
    LEFT JOIN identity_profile p ON p.user_id = u.user_id
    LEFT JOIN identity_device_meta m ON m.user_id = u.user_id
    LEFT JOIN identity_ban b ON b.user_id = u.user_id
    LEFT JOIN identity_profile_extra x ON x.user_id = u.user_id`;
  const whereSql = where.length ? ` WHERE ${where.join(" AND ")}` : "";
  const orderSql = {
    created_desc: "u.created_at DESC, u.user_id DESC",
    created_asc: "u.created_at ASC, u.user_id ASC",
    last_seen_desc: "u.last_seen_at DESC, u.user_id DESC",
    last_seen_asc: "u.last_seen_at ASC, u.user_id ASC",
    name_asc: "u.display_name COLLATE NOCASE ASC, u.user_id ASC",
  }[sort];
  try {
    const totalRow = await env.DB.prepare(`SELECT count(*) AS n ${fromSql}${whereSql}`).bind(...args).first();
    const rows = await allRows(env.DB.prepare(
      `SELECT u.user_id AS id, u.display_name AS name, coalesce(p.model, '') AS model,
              coalesce(p.codename, '') AS codename, coalesce(m.rom, '') AS rom,
              coalesce(m.ip_region, '') AS ip_region, u.created_at, u.last_seen_at,
              CASE WHEN b.user_id IS NOT NULL OR EXISTS (
                SELECT 1 FROM identity_ban_fingerprint f
                JOIN identity_credential_fingerprint c ON c.fingerprint = f.fingerprint
                WHERE c.user_id = u.user_id
              ) THEN 1 ELSE 0 END AS banned,
              coalesce(x.bio, '') AS bio, coalesce(x.has_avatar, 0) AS has_avatar
         ${fromSql}${whereSql} ORDER BY ${orderSql} LIMIT ? OFFSET ?`,
    ).bind(...args, paging.limit, paging.offset));
    return json(paged(rows.map((row) => ({
      id: String(row.id), name: row.name ?? "", model: row.model ?? "", codename: row.codename ?? "",
      rom: row.rom ?? "", ip_region: row.ip_region ?? "", created_at: row.created_at ?? "",
      last_seen_at: row.last_seen_at ?? "", banned: Boolean(row.banned), bio: row.bio ?? "",
      has_avatar: Boolean(row.has_avatar),
    })), totalRow?.n ?? 0, paging));
  } catch {
    return unavailable();
  }
}

async function userDetailV2(env, payload, ctx) {
  const id = parseUserId(payload.id ?? payload.user_id);
  if (!id) return json({ error: "invalid_user_id" }, 400);
  let row;
  try {
    row = await env.DB.prepare(
      `SELECT u.user_id AS id, u.display_name AS name, u.created_at, u.last_seen_at,
              coalesce(p.model, '') AS model, coalesce(p.codename, '') AS codename,
              coalesce(m.rom, '') AS rom, coalesce(m.rom_version, 0) AS rom_version,
              coalesce(m.rom_build, '') AS rom_build, coalesce(m.ip_region, '') AS ip_region,
              coalesce(m.market_name, '') AS market_name, coalesce(x.bio, '') AS bio,
              coalesce(x.has_avatar, 0) AS has_avatar, coalesce(d.android_id, '') AS android_id,
              coalesce(d.device_key_short, '') AS device_key_short,
              CASE WHEN b.user_id IS NOT NULL OR EXISTS (
                SELECT 1 FROM identity_ban_fingerprint f
                JOIN identity_credential_fingerprint c ON c.fingerprint = f.fingerprint
                WHERE c.user_id = u.user_id
              ) THEN 1 ELSE 0 END AS banned
         FROM identity_principal u
         LEFT JOIN identity_profile p ON p.user_id = u.user_id
         LEFT JOIN identity_device_meta m ON m.user_id = u.user_id
         LEFT JOIN identity_profile_extra x ON x.user_id = u.user_id
         LEFT JOIN identity_public_device d ON d.user_id = u.user_id
         LEFT JOIN identity_ban b ON b.user_id = u.user_id
        WHERE u.user_id = ?`,
    ).bind(id).first();
  } catch {
    return unavailable();
  }
  if (!row) return json({ error: "not_found" }, 404);

  let credentials = [];
  let fpBans = [];
  let notes = null;
  let titleGrants = [];
  let audit = [];
  try {
    credentials = await allRows(env.DB.prepare(
      `SELECT kind, substr(fingerprint, 1, 12) AS fingerprint_short, created_at, last_seen_at
         FROM identity_credential_fingerprint WHERE user_id = ? ORDER BY kind, created_at DESC`,
    ).bind(id));
  } catch { /* optional credential table */ }
  try {
    fpBans = await allRows(env.DB.prepare(
      `SELECT f.kind, f.fingerprint, substr(f.fingerprint, 1, 12) AS fingerprint_short, f.reason, f.created_at
         FROM identity_ban_fingerprint f
         JOIN identity_credential_fingerprint c ON c.fingerprint = f.fingerprint
        WHERE c.user_id = ? ORDER BY f.created_at DESC`,
    ).bind(id));
  } catch { /* optional fingerprint ban tables */ }
  try {
    const note = await env.DB.prepare("SELECT note, tags_json, updated_at FROM admin_user_notes WHERE user_id = ?").bind(id).first();
    if (note) notes = { note: note.note ?? "", tags: safeJsonParse(note.tags_json, []), updated_at: note.updated_at ?? "" };
  } catch { /* 0110 may not be applied */ }
  try {
    titleGrants = await allRows(env.DB.prepare(
      `SELECT title FROM title_grant
        WHERE owner = ? AND (expires_at IS NULL OR expires_at > ?)
        ORDER BY granted_at, title`,
    ).bind(id, canonicalUtc()));
  } catch { /* 0019 may not be applied */ }
  try {
    audit = await allRows(env.DB.prepare(
      `SELECT id, action, domain, actor, role, result, reason, before_json, after_json, created_at
         FROM admin_audit_events WHERE target_id = ? ORDER BY created_at DESC, id DESC LIMIT 20`,
    ).bind(id));
  } catch { /* 0110 may not be applied */ }

  const contributionsSql = {
    comments: "SELECT count(*) AS n FROM comments WHERE author_id = ?",
    community_comments_shadow: "SELECT count(*) AS n FROM community_comments_shadow WHERE author_id = ?",
    community_posts: "SELECT count(*) AS n FROM community_posts WHERE author_id = ?",
    posts_snapshot: "SELECT count(*) AS n FROM posts_snapshot WHERE author_id = ?",
    plans: "SELECT count(*) AS n FROM plans WHERE owner = ?",
    plans_snapshot: "SELECT count(*) AS n FROM plans_snapshot WHERE owner = ?",
    shared_plans: "SELECT count(*) AS n FROM shared_plans WHERE author_id = ?",
    recommend_suggestions: "SELECT count(*) AS n FROM recommend_suggestions WHERE author_id = ?",
    description_fixes: "SELECT count(*) AS n FROM description_fixes WHERE author_id = ?",
  };
  const contributions = {};
  for (const [key, sql] of Object.entries(contributionsSql)) contributions[key] = await countRows(env, sql, id);

  let hasFingerprintBan = fpBans.length > 0;
  if (!hasFingerprintBan) {
    try {
      const result = await env.DB.prepare(
        `SELECT 1 AS found FROM identity_ban_fingerprint f
         JOIN identity_credential_fingerprint c ON c.fingerprint = f.fingerprint
         WHERE c.user_id = ? LIMIT 1`,
      ).bind(id).first();
      hasFingerprintBan = Boolean(result);
    } catch { /* unavailable optional table */ }
  }
  const androidId = String(row.android_id ?? "");
  const deviceKeyShort = String(row.device_key_short ?? "");
  const currentTitles = await titlesOfOwner(env, id);
  const credentialCounts = {};
  for (const credential of credentials) credentialCounts[credential.kind] = (credentialCounts[credential.kind] ?? 0) + 1;
  return json({
    id: String(row.id), name: row.name ?? "", model: row.model ?? "", codename: row.codename ?? "",
    rom: row.rom ?? "", rom_version: Number(row.rom_version ?? 0), rom_build: row.rom_build ?? "",
    ip_region: row.ip_region ?? "", market_name: row.market_name ?? "", bio: row.bio ?? "",
    has_avatar: Boolean(row.has_avatar), android_id: androidId ? maskSecret(androidId, 4) : "",
    device_key_short: deviceKeyShort ? maskSecret(deviceKeyShort, 4) : "",
    created_at: row.created_at ?? "", last_seen_at: row.last_seen_at ?? "",
    banned: Boolean(row.banned) || hasFingerprintBan,
    credentials: { items: credentials.map((item) => ({
      kind: item.kind, fingerprint_short: item.fingerprint_short, created_at: item.created_at,
      last_seen_at: item.last_seen_at,
    })), counts: credentialCounts },
    bans: {
      user: Boolean(row.banned), fingerprints: fpBans.map((item) => ({
        kind: item.kind, fingerprint_short: item.fingerprint_short, reason: item.reason ?? "", created_at: item.created_at ?? "",
      })),
    },
    notes,
    title_grants: titleGrants.map((grant) => String(grant.title ?? "")).filter(Boolean),
    current_titles: currentTitles,
    audit: audit.map((event) => ({
      id: event.id, action: event.action, domain: event.domain, actor: event.actor, role: event.role,
      result: event.result, reason: event.reason, before_json: event.before_json, after_json: event.after_json,
      created_at: event.created_at,
    })),
    contributions,
    resources: [
      { label: "用户评论", action: "content-list", domain: "comments", author_id: String(row.id) },
      { label: "帖子", action: "content-list", domain: "posts", author_id: String(row.id) },
      { label: "机场评价", action: "airport-comments-v2", author_id: String(row.id) },
      { label: "封禁记录", action: "bans-v2", user_id: String(row.id) },
    ],
  });
}

async function userNoteSave(env, payload, ctx) {
  const denied = requireRole(ctx, ["system"]);
  if (denied) return denied;
  const userId = parseUserId(payload.user_id);
  if (!userId) return json({ error: "invalid_user_id" }, 400);
  if (typeof payload.note !== "string" || textLength(payload.note) > 1000) return json({ error: "invalid_note" }, 400);
  const note = payload.note;
  let tags = payload.tags ?? [];
  if (!Array.isArray(tags) || tags.length > 10 || tags.some((tag) => typeof tag !== "string" || textLength(tag) > 30)) {
    return json({ error: "invalid_tags" }, 400);
  }
  tags = tags.map((tag) => tag.trim());
  try {
    const user = await env.DB.prepare("SELECT user_id FROM identity_principal WHERE user_id = ?").bind(userId).first();
    if (!user) return json({ error: "not_found" }, 404);
    const previous = await env.DB.prepare("SELECT note, tags_json FROM admin_user_notes WHERE user_id = ?").bind(userId).first();
    const now = canonicalUtc();
    const tagsJson = JSON.stringify(tags);
    await env.DB.prepare(
      `INSERT INTO admin_user_notes (user_id, note, tags_json, updated_at) VALUES (?, ?, ?, ?)
       ON CONFLICT(user_id) DO UPDATE SET note = excluded.note, tags_json = excluded.tags_json, updated_at = excluded.updated_at`,
    ).bind(userId, note, tagsJson, now).run();
    await auditEvent(env, ctx, {
      action: "user-note-save", domain: "users", targetId: userId,
      detail: `note_length=${textLength(note)}; note_prefix=${textPrefix(note, 80)}`,
      before: { tags: safeJsonParse(previous?.tags_json, []), note_length: textLength(previous?.note ?? "") },
      after: { tags, note_length: textLength(note) },
    });
    return json({ ok: true, user_id: userId, tags, updated_at: now });
  } catch {
    return unavailable();
  }
}

async function activeTitleGrants(env, userId, now) {
  const rows = await allRows(env.DB.prepare(
    `SELECT title FROM title_grant
      WHERE owner = ? AND (expires_at IS NULL OR expires_at > ?)
      ORDER BY granted_at, title`,
  ).bind(userId, now));
  return rows.map((row) => String(row.title ?? "")).filter(Boolean);
}

async function userTitleGrant(env, payload, ctx) {
  const denied = requireRole(ctx, ["system"]);
  if (denied) return denied;
  const userId = parseUserId(payload.user_id);
  if (!userId) return json({ error: "invalid_user_id" }, 400);
  if (typeof payload.title !== "string" || textLength(payload.title.trim()) < 1 || textLength(payload.title.trim()) > 32) {
    return json({ error: "invalid_title" }, 400);
  }
  const title = canonicalTitleGrant(payload.title);
  try {
    const user = await env.DB.prepare("SELECT user_id FROM identity_principal WHERE user_id = ?").bind(userId).first();
    if (!user) return json({ error: "not_found" }, 404);
    const now = canonicalUtc();
    const before = await activeTitleGrants(env, userId, now);
    const alreadyGranted = before.includes(title);
    if (!alreadyGranted) {
      await env.DB.prepare(
        `INSERT INTO title_grant (owner, title, granted_at, expires_at) VALUES (?, ?, ?, NULL)
         ON CONFLICT(owner, title) DO UPDATE SET granted_at = excluded.granted_at, expires_at = NULL`,
      ).bind(userId, title, now).run();
    }
    const titleGrants = alreadyGranted ? before : await activeTitleGrants(env, userId, now);
    if (!alreadyGranted) {
      await auditEvent(env, ctx, {
        action: "user-title-grant", domain: "users", targetId: userId,
        detail: title,
        before: { title_grants: before }, after: { title_grants: titleGrants },
      });
    }
    return json({ ok: true, user_id: userId, title, title_grants: titleGrants, already_granted: alreadyGranted, updated_at: now });
  } catch {
    return unavailable();
  }
}

async function userTitlesSave(env, payload, ctx) {
  const denied = requireRole(ctx, ["system"]);
  if (denied) return denied;
  const userId = parseUserId(payload.user_id);
  if (!userId) return json({ error: "invalid_user_id" }, 400);
  if (!Array.isArray(payload.title_grants) || payload.title_grants.length > 10 ||
      payload.title_grants.some((title) => typeof title !== "string" || textLength(title.trim()) < 1 || textLength(title.trim()) > 32)) {
    return json({ error: "invalid_title_grants" }, 400);
  }
  const titleGrants = [...new Set(payload.title_grants.map(canonicalTitleGrant))];
  try {
    const user = await env.DB.prepare("SELECT user_id FROM identity_principal WHERE user_id = ?").bind(userId).first();
    if (!user) return json({ error: "not_found" }, 404);
    const previousRows = await allRows(env.DB.prepare(
      "SELECT title FROM title_grant WHERE owner = ? ORDER BY granted_at, title",
    ).bind(userId));
    const before = previousRows.map((row) => String(row.title ?? "")).filter(Boolean);
    const now = canonicalUtc();
    const statements = [env.DB.prepare("DELETE FROM title_grant WHERE owner = ?").bind(userId)];
    for (const title of titleGrants) {
      statements.push(env.DB.prepare(
        "INSERT INTO title_grant (owner, title, granted_at, expires_at) VALUES (?, ?, ?, NULL)",
      ).bind(userId, title, now));
    }
    await env.DB.batch(statements);
    await auditEvent(env, ctx, {
      action: "user-titles-save", domain: "users", targetId: userId,
      before: { title_grants: before }, after: { title_grants: titleGrants },
    });
    return json({ ok: true, user_id: userId, title_grants: titleGrants, updated_at: now });
  } catch {
    return unavailable();
  }
}

async function bansV2(env, payload, ctx) {
  const paging = readPaging(payload);
  const kind = String(payload.kind ?? "all").toLowerCase();
  if (!["user", "device", "token", "all"].includes(kind)) return json({ error: "invalid_kind" }, 400);
  const q = cleanSearch(payload.q);
  const reason = cleanSearch(payload.reason);
  const from = dateBound(payload.from);
  const to = dateBound(payload.to, true);
  if (!from.ok || !to.ok) return json({ error: "invalid_date" }, 400);
  const where = [];
  const args = [];
  if (kind !== "all") { where.push("kind = ?"); args.push(kind); }
  if (q) {
    const like = `%${escapeLike(q)}%`;
    const prefix = `${escapeLike(q)}%`;
    where.push("(user_id LIKE ? ESCAPE '\\' OR name LIKE ? ESCAPE '\\' OR reason LIKE ? ESCAPE '\\')");
    args.push(prefix, like, like);
  }
  if (reason) { where.push("reason LIKE ? ESCAPE '\\'"); args.push(`%${escapeLike(reason)}%`); }
  if (from.value) { where.push("created_at >= ?"); args.push(from.value); }
  if (to.value) { where.push("created_at <= ?"); args.push(to.value); }
  const sql = `SELECT id, kind, user_id, name, reason, created_at, fingerprint_short FROM (
    SELECT 'user:' || b.user_id AS id, 'user' AS kind, b.user_id AS user_id,
           coalesce(p.display_name, '') AS name, b.reason AS reason, b.created_at AS created_at, '' AS fingerprint_short
      FROM identity_ban b LEFT JOIN identity_principal p ON p.user_id = b.user_id
    UNION ALL
    SELECT 'fp:' || f.fingerprint AS id, f.kind AS kind, coalesce(c.user_id, '') AS user_id,
           coalesce(p.display_name, '') AS name, f.reason AS reason, f.created_at AS created_at,
           substr(f.fingerprint, 1, 12) AS fingerprint_short
      FROM identity_ban_fingerprint f
      LEFT JOIN identity_credential_fingerprint c ON c.fingerprint = f.fingerprint
      LEFT JOIN identity_principal p ON p.user_id = c.user_id
  )`;
  const whereSql = where.length ? ` WHERE ${where.join(" AND ")}` : "";
  try {
    const total = await env.DB.prepare(`SELECT count(*) AS n FROM (${sql}${whereSql})`).bind(...args).first();
    const items = await allRows(env.DB.prepare(
      `${sql}${whereSql} ORDER BY created_at DESC, id DESC LIMIT ? OFFSET ?`,
    ).bind(...args, paging.limit, paging.offset));
    return json(paged(items.map((row) => ({
      id: String(row.id), kind: row.kind, user_id: row.user_id ?? "", name: row.name ?? "",
      reason: row.reason ?? "", created_at: row.created_at ?? "", fingerprint_short: row.fingerprint_short ?? "",
    })), total?.n ?? 0, paging));
  } catch {
    return unavailable();
  }
}

async function banV2(env, payload, ctx) {
  const denied = requireRole(ctx, ["system"]);
  if (denied) return denied;
  const userId = parseUserId(payload.user_id);
  if (!userId) return json({ error: "invalid_user_id" }, 400);
  const reason = typeof payload.reason === "string" ? payload.reason.trim() : "";
  if (reason.length > 200) return json({ error: "invalid_reason" }, 400);
  const kinds = payload.kinds === undefined ? ["user", "device", "token"] : payload.kinds;
  if (!Array.isArray(kinds) || kinds.length === 0 || kinds.some((value) => !["user", "device", "token"].includes(value))) {
    return json({ error: "invalid_kinds" }, 400);
  }
  const selected = [...new Set(kinds)];
  try {
    const user = await env.DB.prepare("SELECT user_id FROM identity_principal WHERE user_id = ?").bind(userId).first();
    if (!user) return json({ error: "not_found" }, 404);
    const beforeUser = await env.DB.prepare("SELECT reason FROM identity_ban WHERE user_id = ?").bind(userId).first();
    const beforeFingerprints = await env.DB.prepare(
      `SELECT f.kind, count(*) AS n FROM identity_ban_fingerprint f
       JOIN identity_credential_fingerprint c ON c.fingerprint = f.fingerprint
       WHERE c.user_id = ? GROUP BY f.kind`,
    ).bind(userId).all();
    const statements = [];
    if (selected.includes("user")) statements.push(env.DB.prepare(
      `INSERT INTO identity_ban (user_id, reason, created_at) VALUES (?, ?, ?)
       ON CONFLICT(user_id) DO UPDATE SET reason = excluded.reason`,
    ).bind(userId, reason, canonicalIdentityUtc()));
    const fpKinds = [];
    if (selected.includes("device")) fpKinds.push("device_key");
    if (selected.includes("token")) fpKinds.push("token");
    let fingerprintCount = 0;
    if (fpKinds.length) {
      const placeholders = fpKinds.map(() => "?").join(",");
      const count = await env.DB.prepare(
        `SELECT count(*) AS n FROM identity_credential_fingerprint WHERE user_id = ? AND kind IN (${placeholders})`,
      ).bind(userId, ...fpKinds).first();
      fingerprintCount = Number(count?.n ?? 0);
      statements.push(env.DB.prepare(
        `INSERT INTO identity_ban_fingerprint (fingerprint, kind, reason, created_at)
         SELECT fingerprint, CASE kind WHEN 'token' THEN 'token' ELSE 'device' END, ?, ?
           FROM identity_credential_fingerprint WHERE user_id = ? AND kind IN (${placeholders})
         ON CONFLICT(fingerprint) DO UPDATE SET kind = excluded.kind, reason = excluded.reason`,
      ).bind(reason, canonicalUtc(), userId, ...fpKinds));
    }
    if (statements.length) await env.DB.batch(statements);
    const beforeFp = (beforeFingerprints.results ?? []).map((item) => ({ kind: item.kind, count: Number(item.n ?? 0) }));
    await auditEvent(env, ctx, {
      action: "ban-v2", domain: "users", targetId: userId, detail: reason,
      before: { user_banned: Boolean(beforeUser), fingerprint_bans: beforeFp },
      after: { kinds: selected, fingerprint_count: fingerprintCount, reason },
    });
    return json({ ok: true, user_id: userId, banned_user: selected.includes("user"), banned_fingerprints: fingerprintCount });
  } catch {
    return unavailable();
  }
}

async function unbanV2(env, payload, ctx) {
  const denied = requireRole(ctx, ["system"]);
  if (denied) return denied;
  const raw = typeof payload.id === "string" || typeof payload.id === "number" ? String(payload.id).trim() : "";
  if (!raw) return json({ error: "invalid_id" }, 400);
  const kind = payload.kind === undefined ? "" : String(payload.kind).toLowerCase();
  if (kind && !["user", "device", "token"].includes(kind)) return json({ error: "invalid_kind" }, 400);
  const now = canonicalUtc();
  try {
    if (raw.startsWith("fp:")) {
      const fingerprint = raw.slice(3).toLowerCase();
      if (!/^[0-9a-f]{64}$/.test(fingerprint)) return json({ error: "invalid_id" }, 400);
      const existing = await env.DB.prepare("SELECT kind, reason FROM identity_ban_fingerprint WHERE fingerprint = ?").bind(fingerprint).first();
      if (!existing) return json({ error: "not_found" }, 404);
      if (kind && kind !== existing.kind) return json({ error: "not_found" }, 404);
      const result = await env.DB.prepare("DELETE FROM identity_ban_fingerprint WHERE fingerprint = ?").bind(fingerprint).run();
      const removed = Number(result?.meta?.changes ?? 0);
      if (!removed) return json({ error: "not_found" }, 404);
      await auditEvent(env, ctx, {
        action: "unban-v2", domain: "bans", targetId: `fp:${fingerprint.slice(0, 12)}`,
        before: { kind: existing.kind, fingerprint_short: fingerprint.slice(0, 12), reason: existing.reason ?? "" },
        after: { removed: 1 },
      });
      return json({ ok: true, removed });
    }
    const userId = parseUserId(raw.startsWith("user:") ? raw.slice(5) : raw);
    if (!userId) return json({ error: "invalid_id" }, 400);
    if (kind && kind !== "user") return json({ error: "invalid_kind" }, 400);
    const existing = await env.DB.prepare("SELECT reason FROM identity_ban WHERE user_id = ?").bind(userId).first();
    const includeFingerprints = payload.include_fingerprints === true;
    if (!existing && !includeFingerprints) return json({ error: "not_found" }, 404);
    const result = await env.DB.prepare("DELETE FROM identity_ban WHERE user_id = ?").bind(userId).run();
    let removed = Number(result?.meta?.changes ?? 0);
    if (includeFingerprints) {
      const fpResult = await env.DB.prepare(
        `DELETE FROM identity_ban_fingerprint WHERE fingerprint IN (
          SELECT fingerprint FROM identity_credential_fingerprint WHERE user_id = ? AND kind IN ('device_key', 'token')
        )`,
      ).bind(userId).run();
      removed += Number(fpResult?.meta?.changes ?? 0);
    }
    if (!removed) return json({ error: "not_found" }, 404);
    await auditEvent(env, ctx, {
      action: "unban-v2", domain: "users", targetId: userId,
      before: { user_banned: Boolean(existing), reason: existing?.reason ?? "", include_fingerprints: includeFingerprints },
      after: { removed },
    });
    return json({ ok: true, removed });
  } catch {
    return unavailable();
  }
}

export const actions = {
  "users-v2": usersV2,
  "user-detail-v2": userDetailV2,
  "user-note-save": userNoteSave,
  "user-title-grant": userTitleGrant,
  "user-titles-save": userTitlesSave,
  "bans-v2": bansV2,
  "ban-v2": banV2,
  "unban-v2": unbanV2,
};
