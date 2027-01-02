import {
  json,
  canonicalUtc,
  cleanSearch,
  escapeLike,
  readPaging,
  paged,
  auditEvent,
  requireRole,
  safeJsonParse,
} from "../admin-core.js";
import { RESEARCH_CONFIG_KEY, readResearchEntryConfig, validResearchConfig } from "../research-config.js";

const CONFIG_KEY_RE = /^[a-z0-9_.-]{1,80}$/;
const MAX_CONFIG_JSON_LENGTH = 20_000;
const MAX_NOTE_LENGTH = 300;
const configConsumption = key => key === RESEARCH_CONFIG_KEY
  ? { consumed_by_client: true, note: "客户端在线同步入口资格限制；断网保留上次成功状态" }
  : { consumed_by_client: false, note: "需客户端接入后才会生效" };
const RELEASE_URLS = [
  "https://raw.githubusercontent.com/303562915/unicanta/gh-pages/latest.json",
  "https://raw.githubusercontent.com/303562915/unicanta/gh-pages/development.json",
  "https://303562915.github.io/unicanta/latest.json",
  "https://303562915.github.io/unicanta/development.json",
  "https://cloudflare-imgbed-erh.pages.dev/file/unicanta/download/latest.json",
  "https://cloudflare-imgbed-erh.pages.dev/file/unicanta/download/development.json",
];
const RELEASE_FIELDS = new Set([
  "version", "version_name", "version_code", "tag", "tag_name", "published_at", "commit", "sha",
  "url", "download", "file", "mirror", "file_bed", "size", "sha256", "name", "channel",
  "build_number", "build", "updated_at", "release_url", "download_url",
]);

function validKey(value) {
  return typeof value === "string" && CONFIG_KEY_RE.test(value);
}

function readNote(value) {
  if (value === undefined || value === null) return "";
  if (typeof value !== "string") return null;
  const note = value.trim();
  return note.length <= MAX_NOTE_LENGTH ? note : null;
}

function safeReleaseFields(value, source) {
  if (!value || typeof value !== "object" || Array.isArray(value)) return null;
  const safe = {};
  for (const [key, field] of Object.entries(value)) {
    if (!RELEASE_FIELDS.has(key) || field === null) continue;
    if (typeof field === "string" || typeof field === "number" || typeof field === "boolean") safe[key] = field;
  }
  return Object.keys(safe).length ? { ...safe, source } : null;
}

async function fetchReleaseSource(url) {
  try {
    const response = await fetch(url, { cf: { cacheTtl: 300 } });
    if (!response.ok) return { url, ok: false, error: `http_${response.status}` };
    let value;
    try {
      value = await response.json();
    } catch {
      return { url, ok: false, error: "invalid_json" };
    }
    const safe = safeReleaseFields(value, url);
    return safe
      ? { url, ok: true, value: safe }
      : { url, ok: false, error: "invalid_manifest" };
  } catch {
    return { url, ok: false, error: "fetch_failed" };
  }
}

async function releaseInfo() {
  const sources = [];
  let stable = null;
  let development = null;
  // 三个来源都由 pages.yml 从同一份 _site 生成/发布：gh-pages 原始文件、GitHub Pages、
  // 图床镜像。这里并行检查全部来源，便于在后台看到各来源是否同步；某个来源失败时仍用其它来源的值。
  const results = await Promise.all(RELEASE_URLS.map((url) => fetchReleaseSource(url)));
  for (let index = 0; index < results.length; index += 1) {
    const channel = index % 2 === 0 ? "stable" : "development";
    const source = results[index];
    if (source.ok) {
      sources.push({ url: source.url, ok: true });
      if (channel === "stable" && stable === null) stable = source.value;
      if (channel === "development" && development === null) development = source.value;
    } else {
      sources.push({ url: source.url, ok: false, error: source.error });
    }
  }
  return json({ stable, development, fetched_at: canonicalUtc(), sources_ok: sources });
}

async function listSystemConfig(env, payload) {
  const q = cleanSearch(payload.q);
  const publishedRaw = payload.published === undefined ? "all" : String(payload.published).trim().toLowerCase();
  if (!["0", "1", "all"].includes(publishedRaw)) return json({ error: "invalid_published" }, 400);
  const published = publishedRaw === "all" ? null : Number(publishedRaw);
  const paging = readPaging(payload);
  const like = `%${escapeLike(q)}%`;
  const where = `(? IS NULL OR published = ?) AND (? = '' OR key LIKE ? ESCAPE '\\' OR description LIKE ? ESCAPE '\\')`;
  const totalRow = await env.DB.prepare(`SELECT count(*) AS total FROM admin_system_configs WHERE ${where}`)
    .bind(published, published, q, like, like)
    .first();
  const result = await env.DB.prepare(
    `SELECT key, value_json, description, published, updated_at
       FROM admin_system_configs
      WHERE ${where}
      ORDER BY key ASC
      LIMIT ? OFFSET ?`,
  ).bind(published, published, q, like, like, paging.limit, paging.offset).all();
  const items = (result.results ?? []).map((row) => ({
    key: String(row.key ?? ""),
    value: safeJsonParse(row.value_json, null),
    description: String(row.description ?? ""),
    published: Number(row.published) === 1,
    updated_at: row.updated_at ?? null,
    ...configConsumption(row.key),
  }));
  return json(paged(items, totalRow?.total ?? 0, paging, {
    ...configConsumption(items.some(item => item.key === RESEARCH_CONFIG_KEY) ? RESEARCH_CONFIG_KEY : null),
  }));
}

async function listSystemConfigHistory(env, payload) {
  const key = payload.key;
  if (!validKey(key)) return json({ error: "invalid_key" }, 400);
  const paging = readPaging(payload, { defaultLimit: 50, maxLimit: 200 });
  const totalRow = await env.DB.prepare(
    "SELECT count(*) AS total FROM admin_system_config_versions WHERE key = ?",
  ).bind(key).first();
  const result = await env.DB.prepare(
    `SELECT id, key, value_json, actor, note, created_at
       FROM admin_system_config_versions
      WHERE key = ?
      ORDER BY created_at DESC, id DESC
      LIMIT ? OFFSET ?`,
  ).bind(key, paging.limit, paging.offset).all();
  const items = (result.results ?? []).map((row) => ({
    id: String(row.id),
    key: String(row.key),
    value: safeJsonParse(row.value_json, null),
    actor: String(row.actor ?? ""),
    note: String(row.note ?? ""),
    created_at: row.created_at ?? null,
  }));
  return json(paged(items, totalRow?.total ?? 0, paging));
}

async function saveSystemConfig(env, payload, ctx) {
  const denied = requireRole(ctx, ["system"]);
  if (denied) return denied;
  const key = payload.key;
  if (!validKey(key)) return json({ error: "invalid_key" }, 400);
  const value = payload.value;
  if (key === RESEARCH_CONFIG_KEY && !validResearchConfig(value)) return json({ error: "invalid_research_config" }, 400);
  if (value === null || typeof value !== "object") return json({ error: "invalid_value" }, 400);
  let valueJson;
  try {
    valueJson = JSON.stringify(value);
  } catch {
    return json({ error: "invalid_value" }, 400);
  }
  if (typeof valueJson !== "string" || valueJson.length > MAX_CONFIG_JSON_LENGTH) {
    return json({ error: "value_too_large" }, 413);
  }
  const description = payload.description === undefined ? null : payload.description;
  if (description !== null && (typeof description !== "string" || description.length > 300)) return json({ error: "invalid_description" }, 400);
  const note = readNote(payload.note);
  if (note === null) return json({ error: "invalid_note" }, 400);
  const now = canonicalUtc();
  try {
    await env.DB.batch([
      env.DB.prepare(
        `INSERT INTO admin_system_configs (key, value_json, description, published, updated_at)
         VALUES (?, ?, coalesce(?, ''), 0, ?)
         ON CONFLICT(key) DO UPDATE SET
           value_json = excluded.value_json,
           description = coalesce(?, admin_system_configs.description),
           updated_at = excluded.updated_at`,
      ).bind(key, valueJson, description, now, description),
      env.DB.prepare(
        `INSERT INTO admin_system_config_versions (key, value_json, actor, note, created_at)
         VALUES (?, ?, ?, ?, ?)`,
      ).bind(key, valueJson, String(ctx?.actor ?? "admin").slice(0, 80), note, now),
    ]);
  } catch {
    return json({ error: "write_failed" }, 500);
  }
  const digest = await crypto.subtle.digest("SHA-256", new TextEncoder().encode(valueJson));
  const hash = Array.from(new Uint8Array(digest), (byte) => byte.toString(16).padStart(2, "0")).join("").slice(0, 16);
  await auditEvent(env, ctx, {
    action: "system-config-save", domain: "system-config", targetId: key,
    detail: `key=${key}; version_sha256=${hash}; bytes=${valueJson.length}; note_present=${Boolean(note)}`,
    after: { key, version_sha256: hash, bytes: valueJson.length },
  });
  const row = await env.DB.prepare("SELECT published, updated_at FROM admin_system_configs WHERE key = ?").bind(key).first();
  return json({ ok: true, key, published: Number(row?.published) === 1, updated_at: row?.updated_at ?? now });
}

async function publishSystemConfig(env, payload, ctx) {
  const denied = requireRole(ctx, ["system"]);
  if (denied) return denied;
  const key = payload.key;
  if (!validKey(key)) return json({ error: "invalid_key" }, 400);
  if (typeof payload.published !== "boolean") return json({ error: "invalid_published" }, 400);
  const note = readNote(payload.note);
  if (note === null) return json({ error: "invalid_note" }, 400);
  const current = await env.DB.prepare(
    "SELECT value_json FROM admin_system_configs WHERE key = ?",
  ).bind(key).first();
  if (!current) return json({ error: "not_found" }, 404);
  if (key === RESEARCH_CONFIG_KEY && payload.published && !validResearchConfig(safeJsonParse(current.value_json, null))) {
    return json({ error: "invalid_research_config" }, 400);
  }
  const now = canonicalUtc();
  try {
    const results = await env.DB.batch([
      env.DB.prepare("UPDATE admin_system_configs SET published = ?, updated_at = ? WHERE key = ?")
        .bind(payload.published ? 1 : 0, now, key),
      env.DB.prepare(
        `INSERT INTO admin_system_config_versions (key, value_json, actor, note, created_at)
         SELECT key, value_json, ?, ?, ? FROM admin_system_configs WHERE key = ?`,
      ).bind(String(ctx?.actor ?? "admin").slice(0, 80), note || `published=${payload.published}`, now, key),
    ]);
    if (Number(results[0]?.meta?.changes ?? 0) !== 1 || Number(results[1]?.meta?.changes ?? 0) !== 1) {
      return json({ error: "not_found" }, 404);
    }
  } catch {
    return json({ error: "write_failed" }, 500);
  }
  await auditEvent(env, ctx, {
    action: "system-config-publish", domain: "system-config", targetId: key,
    detail: `key=${key}; published=${payload.published}; note_present=${Boolean(note)}`,
    after: { key, published: payload.published },
  });
  return json({ ok: true, key, published: payload.published, ...configConsumption(key) });
}

async function rollbackSystemConfig(env, payload, ctx) {
  const denied = requireRole(ctx, ["system"]);
  if (denied) return denied;
  const key = payload.key;
  if (!validKey(key)) return json({ error: "invalid_key" }, 400);
  const versionId = Number(payload.version_id);
  if (!Number.isSafeInteger(versionId) || versionId <= 0) return json({ error: "invalid_version_id" }, 400);
  const note = readNote(payload.note);
  if (note === null) return json({ error: "invalid_note" }, 400);
  const version = await env.DB.prepare(
    "SELECT value_json FROM admin_system_config_versions WHERE key = ? AND id = ?",
  ).bind(key, versionId).first();
  if (!version) return json({ error: "version_not_found" }, 404);
  if (key === RESEARCH_CONFIG_KEY && !validResearchConfig(safeJsonParse(version.value_json, null))) {
    return json({ error: "invalid_research_config" }, 400);
  }
  const current = await env.DB.prepare("SELECT published FROM admin_system_configs WHERE key = ?").bind(key).first();
  if (!current) return json({ error: "not_found" }, 404);
  const now = canonicalUtc();
  const rollbackNote = `rollback from version_id=${versionId}${note ? `; ${note}` : ""}`.slice(0, MAX_NOTE_LENGTH);
  try {
    await env.DB.batch([
      env.DB.prepare(
        `UPDATE admin_system_configs SET value_json = ?, updated_at = ? WHERE key = ?`,
      ).bind(version.value_json, now, key),
      env.DB.prepare(
        `INSERT INTO admin_system_config_versions (key, value_json, actor, note, created_at)
         VALUES (?, ?, ?, ?, ?)`,
      ).bind(key, version.value_json, String(ctx?.actor ?? "admin").slice(0, 80), rollbackNote, now),
    ]);
  } catch {
    return json({ error: "write_failed" }, 500);
  }
  const digest = await crypto.subtle.digest("SHA-256", new TextEncoder().encode(String(version.value_json)));
  const hash = Array.from(new Uint8Array(digest), (byte) => byte.toString(16).padStart(2, "0")).join("").slice(0, 16);
  await auditEvent(env, ctx, {
    action: "system-config-rollback", domain: "system-config", targetId: key,
    detail: `key=${key}; version_id=${versionId}; version_sha256=${hash}`,
    after: { key, rollback_from_version_id: versionId, version_sha256: hash },
  });
  return json({ ok: true, key, published: Number(current.published) === 1, version_id: versionId,
    updated_at: now, ...configConsumption(key) });
}

async function configInventory() {
  return json({ items: [
    {
      key: RESEARCH_CONFIG_KEY,
      label: "机场入口资格限制",
      authority: "D1 已发布配置；客户端优先同步网络，断网保留上次成功状态",
      source: "admin_system_configs / /api/v1/research-access/config",
      editable: true,
      consumed: true,
      note: "关闭时正常开放；开启时按统一账号资格开放，已获授权的用户继续访问。",
    },
    {
      key: "recommended_apps_catalog",
      label: "推荐软件目录",
      authority: "Cloudflare D1 当前目录文档；客户端在线优先，缓存/随包数据作回退",
      source: "recommended_apps_catalog (id='current') / /api/v1/recommended-apps",
      editable: false,
      consumed: true,
      note: "推荐目录由其专属管理流程维护；此通用配置区不改目录。",
    },
    {
      key: "airport_entries",
      label: "机场目录",
      authority: "D1 airport_entries 与 airport_entries_snapshot 的可见投影；邀请链接还与站点目录并存",
      source: "airport_entries / airport_entries_snapshot / site/airports/catalog.json / airport_admin_approval",
      editable: true,
      consumed: true,
      note: "D1 管理写入可消费；站点 catalog 与 D1 的注册链接冲突由 W6 解决。",
    },
    {
      key: "release_manifests",
      label: "稳定版与开发版发布信息",
      authority: "gh-pages、GitHub Pages 与图床镜像同源发布",
      source: "gh-pages/latest.json · GitHub Pages · 图床 unicanta/download",
      editable: false,
      consumed: true,
      note: "本模块只读抓取发布清单，不触发发布、不写 GitHub；三个来源由同一次 pages.yml 发布同步生成。",
    },
    {
      key: "admin_credentials",
      label: "管理后台凭据",
      authority: "D1 凭据摘要与部署环境摘要共同校验",
      source: "admin_credential.token_sha256 / ADMIN_TOKEN_SHA256",
      editable: false,
      consumed: true,
      note: "只显示安全状态；本模块不读取或回显凭据原文。",
    },
    {
      key: "announcement",
      label: "公告/群公告",
      authority: "D1 聊天群公告字段",
      source: "conversations.announcement",
      editable: true,
      consumed: true,
      note: "由群管理动作维护并由聊天客户端读取，不属于通用配置表。",
    },
  ] });
}

async function saveResearchEntryConfig(env, payload, ctx) {
  const denied = requireRole(ctx, ["system"]);
  if (denied) return denied;
  if (typeof payload.restricted !== "boolean") return json({ error: "invalid_restricted" }, 400);
  const now = canonicalUtc();
  const value = JSON.stringify({ restricted: payload.restricted });
  await env.DB.batch([
    env.DB.prepare(`
      INSERT INTO admin_system_configs (key, value_json, description, published, updated_at)
      VALUES (?, ?, '机场入口资格限制', 1, ?)
      ON CONFLICT(key) DO UPDATE SET value_json = excluded.value_json, published = 1, updated_at = excluded.updated_at
    `).bind(RESEARCH_CONFIG_KEY, value, now),
    env.DB.prepare(`INSERT INTO admin_system_config_versions (key, value_json, actor, note, created_at)
      VALUES (?, ?, ?, '机场入口开关', ?)`
    ).bind(RESEARCH_CONFIG_KEY, value, String(ctx?.actor ?? "admin").slice(0, 80), now),
  ]);
  await auditEvent(env, ctx, {
    action: "research-entry-config-save", domain: "system-config", targetId: RESEARCH_CONFIG_KEY,
    after: { restricted: payload.restricted }, at: now,
  });
  return json({ restricted: payload.restricted, updated_at: now });
}

export const actions = {
  "research-entry-config": async env => json(await readResearchEntryConfig(env)),
  "research-entry-config-save": saveResearchEntryConfig,
  "release-info": async () => releaseInfo(),
  "system-config": async (env, payload) => listSystemConfig(env, payload),
  "system-config-history": async (env, payload) => listSystemConfigHistory(env, payload),
  "system-config-save": async (env, payload, ctx) => saveSystemConfig(env, payload, ctx),
  "system-config-publish": async (env, payload, ctx) => publishSystemConfig(env, payload, ctx),
  "system-config-rollback": async (env, payload, ctx) => rollbackSystemConfig(env, payload, ctx),
  "config-inventory": async () => configInventory(),
};
