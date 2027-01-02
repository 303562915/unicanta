// 推荐应用列表的独立元数据缓存。GET 只读 D1，不因滚动列表实时查询多个 GitHub 仓库。
// refreshRecommendAppMeta 是单项目按需/后台预热入口；所有外部请求都只到 api.github.com。
import { bannedFingerprint, bannedUserId, hmacFingerprint, identityConfigured, resolveIdentity } from "./identity.js";
import { CURATED_PROJECT_URLS } from "./recommend-app-projects.js";

const PATH = "/api/v1/recommend-app-meta";
const MAX_PROJECTS = 30;
const MAX_BODY_BYTES = 2048;
const MAX_QUERY_LENGTH = 32768;
const META_TTL_MS = 6 * 60 * 60 * 1000;
const REFRESH_FAILURE_COOLDOWN_MS = 15 * 60 * 1000;
const REFRESH_LEASE_MS = 30 * 1000;
const FETCH_TIMEOUT_MS = 5000;
const MAX_GITHUB_BYTES = 2 * 1024 * 1024;
const WINDOW_SECONDS = 60;
const WRITE_QUOTA = 20;
const UUID = /^[0-9a-f]{8}-[0-9a-f]{4}-[1-8][0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$/i;
const READ_HEADERS = { "Cache-Control": "no-store" };
const SELECT_META = "SELECT project, latest_version, prerelease, meta_checked_at, refresh_lease_until, refresh_retry_after, download_count FROM recommend_app_meta WHERE project = ?";
const THROTTLE = `INSERT INTO write_throttle (bucket, key, window_start, count)
 VALUES (?, ?, ?, 1) ON CONFLICT(bucket, key) DO UPDATE SET
 count = CASE WHEN write_throttle.window_start = excluded.window_start THEN write_throttle.count + 1 ELSE 1 END,
 window_start = excluded.window_start RETURNING count`;
const INSERT_EVENT = `INSERT INTO recommend_app_download_events (project, user_id, event_id, created_at)
 VALUES (?, ?, ?, ?) ON CONFLICT(project, user_id, event_id) DO NOTHING`;
const SELECT_LIVE_CATALOG = "SELECT payload FROM recommended_apps_catalog WHERE id = 'current'";
// The 0082 D1 trigger increments exactly once on a successful event INSERT; duplicate event ids do not fire it.
const CLAIM_REFRESH = `UPDATE recommend_app_meta
 SET refresh_lease_until = ?
 WHERE project = ? AND meta_checked_at <= ? AND refresh_lease_until <= ? AND refresh_retry_after <= ?`;
const RESERVE_GITHUB_BUDGET = `INSERT INTO recommend_app_meta_api_budget (window_start, used) VALUES (?, 2)
 ON CONFLICT(window_start) DO UPDATE SET used = recommend_app_meta_api_budget.used + 2
 WHERE recommend_app_meta_api_budget.used <= 28 RETURNING used`;
const FAIL_REFRESH = `UPDATE recommend_app_meta
 SET refresh_lease_until = 0, refresh_retry_after = ?
 WHERE project = ? AND refresh_lease_until = ?`;
const MARK_REFRESHED = `UPDATE recommend_app_meta
 SET latest_version = coalesce(?, latest_version),
 prerelease = CASE WHEN ? IS NOT NULL THEN ? ELSE prerelease END,
 meta_checked_at = ?, refresh_lease_until = 0, refresh_retry_after = 0
 WHERE project = ? AND refresh_lease_until = ?`;
const refreshes = new WeakMap();

function reply(body, status = 200, headers = {}) {
  return new Response(body === null ? null : JSON.stringify(body), { status, headers: {
    "Cache-Control": "private, no-store", "Content-Type": "application/json; charset=utf-8",
    "X-Content-Type-Options": "nosniff", ...headers,
  } });
}
function hasD1(env) { return typeof env?.DB?.prepare === "function" && typeof env?.DB?.batch === "function"; }

/** GitHub 不区分项目大小写；非 GitHub 只接受目录里逐条登记的 HTTPS URL。 */
export function canonicalRecommendProject(value) {
  if (typeof value !== "string" || value.length > 300 || value.trim() !== value || /[\\\s\u0000-\u001f]/.test(value)) return null;
  let url;
  try { url = new URL(value); } catch { return null; }
  if (url.username || url.password || url.port) return null;
  const host = url.hostname.toLowerCase();
  if (host.includes("github.com") && host !== "github.com" && host !== "www.github.com") return null;
  if (host === "github.com" || host === "www.github.com") {
    if (url.protocol !== "https:") return null;
    const segments = url.pathname.split("/").filter(Boolean);
    if (segments.length < 2 || !/^[a-z0-9](?:[a-z0-9-]*[a-z0-9])?$/i.test(segments[0])) return null;
    const repo = segments[1].replace(/\.git$/i, "");
    if (!repo || repo === "." || repo === ".." || repo.toLowerCase().endsWith(".git") || !/^[a-z0-9._-]+$/i.test(repo)) return null;
    return `https://github.com/${segments[0].toLowerCase()}/${repo.toLowerCase()}`;
  }
  if (url.protocol !== "https:") return null;
  url.hash = "";
  url.search = "";
  return url.toString().replace(/\/+$/, "");
}
const curated = new Set(CURATED_PROJECT_URLS.map(canonicalRecommendProject).filter(Boolean));

async function allowlistedGithubProjects(env, values) {
  const allowed = new Set(values.filter((p) => curated.has(p)));
  // 0083+ is the live catalog; the checked-in URL-only seed remains a compatible fallback.
  try {
    const row = await env.DB.prepare(SELECT_LIVE_CATALOG).first();
    if (typeof row?.payload === "string") {
      const payload = JSON.parse(row.payload);
      for (const item of payload.apps ?? []) {
        const project = canonicalRecommendProject(item?.url);
        if (project) allowed.add(project);
      }
    }
  } catch {
    // Older D1 schemas keep using the bundled allowlist.
  }
  const otherGithub = values.filter((p) => p.startsWith("https://github.com/") && !allowed.has(p));
  if (otherGithub.length === 0) return allowed;
  // Only match each requested project against an applied GitHub recommendation; no whole-view scan.
  const rows = await env.DB.prepare(
    `SELECT url FROM recommendations_visible WHERE applied = 1 AND (${otherGithub.map(() => "(lower(trim(url)) = ? OR lower(trim(url)) LIKE ?)").join(" OR ")}) LIMIT ${MAX_PROJECTS}`,
  ).bind(...otherGithub.flatMap((project) => [project, `${project}/%`])).all();
  const approved = new Set((rows.results ?? []).map((r) => canonicalRecommendProject(r.url)).filter(Boolean));
  for (const project of otherGithub) if (approved.has(project)) allowed.add(project);
  return allowed;
}
function publicMeta(project, row) {
  return { project, latest_version: typeof row?.latest_version === "string" && row.latest_version ? row.latest_version : null,
    prerelease: row?.prerelease === 1, download_count: Math.max(0, Number(row?.download_count ?? 0)) };
}
function isStale(row, now) {
  if (!row) return true;
  if (Number(row.refresh_retry_after ?? 0) > now || Number(row.refresh_lease_until ?? 0) > now) return false;
  return !row.meta_checked_at || now - Number(row.meta_checked_at) >= META_TTL_MS;
}
// Same header precedence as identity.js; this value is used only in memory for the ban fingerprint.
function credentialFromRequest(request) {
  const bearer = /^Bearer\s+([^\s]+)$/i.exec((request.headers.get("Authorization") ?? "").trim());
  if (bearer) return bearer[1];
  return (request.headers.get("X-Canta-Token") ?? "").trim();
}
function clientIp(request) {
  const direct = request.headers.get("CF-Connecting-IP")?.trim();
  return direct || (request.headers.get("x-forwarded-for") ?? "").split(",")[0].trim() || "unknown";
}
async function throttle(env, request, userId, now) {
  const start = Math.floor(now / 1000 / WINDOW_SECONDS) * WINDOW_SECONDS;
  let retry = 0;
  for (const key of [`principal:${userId}`, `ip:${clientIp(request)}`]) {
    const row = await env.DB.prepare(THROTTLE).bind("recommend_app_download", key, start).first();
    if (Number(row?.count ?? 0) > WRITE_QUOTA) retry = Math.max(1, start + WINDOW_SECONDS - Math.floor(now / 1000));
  }
  return retry;
}
async function boundedText(response, maxBytes) {
  const declared = response.headers.get("Content-Length");
  if (declared && Number(declared) > maxBytes) throw new Error("body_too_large");
  if (!response.body) return "";
  const reader = response.body.getReader();
  const chunks = [];
  let size = 0;
  try {
    while (true) {
      const { value, done } = await reader.read();
      if (done) break;
      size += value.byteLength;
      if (size > maxBytes) { await reader.cancel(); throw new Error("body_too_large"); }
      chunks.push(value);
    }
  } finally { reader.releaseLock(); }
  const bytes = new Uint8Array(size);
  let offset = 0;
  for (const chunk of chunks) { bytes.set(chunk, offset); offset += chunk.length; }
  return new TextDecoder().decode(bytes);
}

/** GET ?projects=url1,url2（最多30条）或 ?project=url。结果 map 按 canonical URL 索引。 */
export async function recommendAppMeta(request, env, options = {}) {
  const url = new URL(request.url);
  if (url.pathname !== PATH) return null;
  if (request.method !== "GET" && request.method !== "HEAD" && request.method !== "POST") return reply({ error: "method_not_allowed" }, 405, { Allow: "GET, HEAD, POST" });
  if (!hasD1(env)) return reply({ error: "service_unavailable" }, 503);
  if (request.method === "GET" || request.method === "HEAD") {
    if ([...url.searchParams.keys()].some((k) => k !== "project" && k !== "projects") || url.search.length > MAX_QUERY_LENGTH) return reply({ error: "invalid_query" }, 400);
    const raw = [...url.searchParams.getAll("project"), ...url.searchParams.getAll("projects").flatMap((v) => v.split(","))];
    if (raw.length < 1 || raw.length > MAX_PROJECTS) return reply({ error: "invalid_query", field: "projects" }, 400);
    const projects = Object.create(null);
    const errors = Object.create(null);
    const pairs = raw.map((p) => [p, canonicalRecommendProject(p)]);
    try {
      const valid = [...new Set(pairs.map(([, p]) => p).filter(Boolean))];
      const allowed = await allowlistedGithubProjects(env, valid);
      const selected = valid.filter((p) => allowed.has(p));
      // 单批读取现有缓存；不触发 GitHub，也不为未知版本编造值。
      if (selected.length) {
        const placeholders = selected.map(() => "?").join(",");
        const rows = await env.DB.prepare(`SELECT project, latest_version, prerelease, meta_checked_at, refresh_lease_until, refresh_retry_after, download_count FROM recommend_app_meta WHERE project IN (${placeholders})`).bind(...selected).all();
        const byProject = new Map((rows.results ?? []).map((r) => [r.project, r]));
        for (const project of selected) projects[project] = publicMeta(project, byProject.get(project));
        const stale = selected.filter((project) => project.startsWith("https://github.com/") && isStale(byProject.get(project), options.now ?? Date.now()));
        if (request.method === "GET" && options.ctx?.waitUntil) {
          for (const project of stale.slice(0, 3)) options.ctx.waitUntil(refreshRecommendAppMeta(env, project, { fetchImpl: options.fetchImpl, now: options.now }).catch(() => null));
        }
      }
      for (const [input, project] of pairs) if (!project || !allowed.has(project)) errors[input] = project ? "not_found" : "invalid_project";
      return reply(request.method === "HEAD" ? null : { projects, errors }, 200, READ_HEADERS);
    } catch { return reply({ error: "service_unavailable" }, 503); }
  }
  if (url.search) return reply({ error: "invalid_query" }, 400);
  if (!identityConfigured(env)) return reply({ error: "identity_not_configured" }, 503);
  if (!request.headers.get("Content-Type")?.toLowerCase().startsWith("application/json")) return reply({ error: "unsupported_media_type" }, 415);
  let body;
  try { body = JSON.parse(await boundedText(request, MAX_BODY_BYTES)); }
  catch (error) { return reply({ error: error.message === "body_too_large" ? "payload_too_large" : "invalid_json" }, error.message === "body_too_large" ? 413 : 400); }
  if (!body || typeof body !== "object" || Array.isArray(body) || Object.keys(body).some((k) => k !== "project" && k !== "event_id")) return reply({ error: "invalid_body" }, 400);
  const project = canonicalRecommendProject(body.project);
  if (!project) return reply({ error: "invalid_body", field: "project" }, 400);
  if (typeof body.event_id !== "string" || !UUID.test(body.event_id)) return reply({ error: "invalid_body", field: "event_id" }, 400);
  let identity;
  try { identity = await resolveIdentity(request, env); }
  catch { return reply({ error: "identity_not_configured" }, 503); }
  if (!identity) return reply({ error: "identity_required" }, 401);
  try {
    if (await bannedUserId(env, identity.userId)) return reply({ error: "banned" }, 403);
    const token = credentialFromRequest(request);
    if (token && await bannedFingerprint(env, [await hmacFingerprint(env.IDENTITY_HMAC_SECRET, "token", token)])) return reply({ error: "banned" }, 403);
    const now = options.now ?? Date.now();
    const retryAfter = await throttle(env, request, identity.userId, now);
    if (retryAfter) return reply({ error: "rate_limited", retryAfter }, 429, { "Retry-After": String(retryAfter) });
    if (!(await allowlistedGithubProjects(env, [project])).has(project)) return reply({ error: "not_found" }, 404);
    const results = await env.DB.batch([
      env.DB.prepare(INSERT_EVENT).bind(project, identity.userId, body.event_id.toLowerCase(), now),
      env.DB.prepare(SELECT_META).bind(project),
    ]);
    if (results.some((r) => r.success === false)) throw new Error("batch_failed");
    return reply(publicMeta(project, results[1]?.results?.[0]), 200);
  } catch { return reply({ error: "service_unavailable" }, 503); }
}

function releaseMeta(release) {
  if (!release || release.draft === true || typeof release.tag_name !== "string" || !release.tag_name.trim() || release.tag_name.length > 200) return null;
  return { latest_version: release.tag_name.trim(), prerelease: release.prerelease === true };
}
function latestReleaseMeta(release) {
  const meta = releaseMeta(release);
  if (!meta || !Array.isArray(release.assets) || !release.assets.some((a) => typeof a?.name === "string" && /\.apk$/i.test(a.name))) return null;
  return meta;
}
async function githubJson(fetchImpl, url, signal) {
  const response = await fetchImpl(url, { signal, redirect: "error", headers: { Accept: "application/vnd.github+json", "User-Agent": "UniCanta-Recommend-App-Meta" } });
  if (response.status === 404) return { status: 404, value: null };
  if (!response.ok) throw new Error("github_failed");
  return { status: response.status, value: JSON.parse(await boundedText(response, MAX_GITHUB_BYTES)) };
}

/** 单个已登记项目的6小时版本预热。失败/并发均保留已有值；D1 lease 同步 Workers 实例。 */
export async function refreshRecommendAppMeta(env, projectValue, { fetchImpl = fetch, now = Date.now(), timeoutMs = FETCH_TIMEOUT_MS } = {}) {
  const project = canonicalRecommendProject(projectValue);
  if (!hasD1(env) || !project || !project.startsWith("https://github.com/")) return null;
  if (!(await allowlistedGithubProjects(env, [project])).has(project)) return null;
  const previous = await env.DB.prepare(SELECT_META).bind(project).first();
  if (Number(previous?.meta_checked_at ?? 0) > 0 && now - Number(previous.meta_checked_at) < META_TTL_MS) return publicMeta(project, previous);
  if (Number(previous?.refresh_lease_until ?? 0) > now || Number(previous?.refresh_retry_after ?? 0) > now) return publicMeta(project, previous);
  let dbTasks = refreshes.get(env.DB);
  if (!dbTasks) { dbTasks = new Map(); refreshes.set(env.DB, dbTasks); }
  if (dbTasks.has(project)) return dbTasks.get(project);
  await env.DB.prepare("INSERT INTO recommend_app_meta (project) VALUES (?) ON CONFLICT(project) DO NOTHING").bind(project).run();
  const leaseUntil = now + REFRESH_LEASE_MS;
  const claim = await env.DB.prepare(CLAIM_REFRESH).bind(
    leaseUntil, project, now - META_TTL_MS, now, now,
  ).run();
  if (Number(claim.meta?.changes ?? 0) !== 1) return publicMeta(project, await env.DB.prepare(SELECT_META).bind(project).first());
  // Reserve worst-case two unauthenticated API calls (latest + fallback); cap 30 project refreshes/hour,
  // below GitHub's 60/hour anonymous limit and leaving half the budget to other app features.
  const bucketStart = Math.floor(now / 60 / 60_000) * 60 * 60_000;
  const reserved = await env.DB.prepare(RESERVE_GITHUB_BUDGET).bind(bucketStart).first();
  if (!reserved) {
    await env.DB.prepare(FAIL_REFRESH).bind(now + REFRESH_FAILURE_COOLDOWN_MS, project, leaseUntil).run();
    return publicMeta(project, await env.DB.prepare(SELECT_META).bind(project).first());
  }
  const task = (async () => {
    const controller = new AbortController();
    const timer = setTimeout(() => controller.abort(), Math.max(1, Math.min(timeoutMs, FETCH_TIMEOUT_MS)));
    try {
      const root = project.replace("https://github.com/", "https://api.github.com/repos/");
      const latest = await githubJson(fetchImpl, `${root}/releases/latest`, controller.signal);
      let picked = latest.status === 404 ? null : releaseMeta(latest.value);
      if (latest.status === 404) {
        const list = await githubJson(fetchImpl, `${root}/releases?per_page=20`, controller.signal);
        if (!Array.isArray(list.value)) throw new Error("invalid_github_answer");
        const ordered = [...list.value].filter((r) => !r?.draft)
          .sort((a, b) => String(b.published_at ?? b.created_at ?? "").localeCompare(String(a.published_at ?? a.created_at ?? "")));
        picked = ordered.map(latestReleaseMeta).find(Boolean) ?? null;
      }
      await env.DB.prepare(MARK_REFRESHED).bind(
        picked?.latest_version ?? null, picked?.latest_version ?? null, picked?.prerelease ? 1 : 0,
        now, project, leaseUntil,
      ).run();
    } catch {
      await env.DB.prepare(FAIL_REFRESH).bind(now + REFRESH_FAILURE_COOLDOWN_MS, project, leaseUntil).run().catch(() => null);
    } finally { clearTimeout(timer); }
    return publicMeta(project, await env.DB.prepare(SELECT_META).bind(project).first());
  })();
  dbTasks.set(project, task);
  try { return await task; } finally { dbTasks.delete(project); }
}
