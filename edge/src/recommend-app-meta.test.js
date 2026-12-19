import { DatabaseSync } from "node:sqlite";
import { readFileSync } from "node:fs";
import { dirname, resolve } from "node:path";
import { fileURLToPath } from "node:url";
import { describe, expect, it, vi } from "vitest";
import { recommendAppMeta, refreshRecommendAppMeta, canonicalRecommendProject } from "./recommend-app-meta.js";
import { hmacFingerprint } from "./identity.js";

const HERE = dirname(fileURLToPath(import.meta.url));
const MIGRATION = readFileSync(resolve(HERE, "../migrations/0082_recommend_app_meta.sql"), "utf8");
const SECRET = "recommend-meta-test-secret-which-is-long-enough";
const TOKEN = "recommend-meta-test-token-001";
const USER_ID = "81234";
const PROJECT = "https://github.com/RikkaApps/Shizuku";

class SqliteD1 {
  constructor() {
    this.db = new DatabaseSync(":memory:");
    this.db.exec(`CREATE TABLE identity_principal (user_id TEXT PRIMARY KEY, display_name TEXT DEFAULT '');
      CREATE TABLE identity_credential_fingerprint (fingerprint TEXT PRIMARY KEY, user_id TEXT, kind TEXT);
      CREATE TABLE identity_ban (user_id TEXT PRIMARY KEY, reason TEXT DEFAULT '', created_at TEXT DEFAULT '');
      CREATE TABLE identity_ban_fingerprint (fingerprint TEXT PRIMARY KEY, kind TEXT, reason TEXT DEFAULT '', created_at TEXT DEFAULT '');
      CREATE TABLE write_throttle (bucket TEXT, key TEXT, window_start INTEGER, count INTEGER DEFAULT 0, PRIMARY KEY(bucket,key));
      CREATE TABLE recommendations_visible (id TEXT, url TEXT, applied INTEGER);
      CREATE TABLE recommended_apps_catalog (id TEXT PRIMARY KEY, payload TEXT);
    `);
    this.db.exec(MIGRATION);
    this.lastBatch = null;
  }
  prepare(sql) {
    const db = this;
    let args = [];
    return {
      bind(...values) { args = values; return this; },
      async first() { return db.db.prepare(sql).get(...args) ?? null; },
      async all() { return { results: db.db.prepare(sql).all(...args) }; },
      async run() { const result = db.db.prepare(sql).run(...args); return { success: true, meta: { changes: Number(result.changes) } }; },
      _sql: sql,
      _args: () => args,
    };
  }
  async batch(statements) {
    this.lastBatch = statements.map((s) => s._sql);
    this.db.exec("BEGIN");
    try {
      const results = statements.map((s) => {
        const result = this.db.prepare(s._sql).run(...s._args());
        return { success: true, meta: { changes: Number(result.changes) }, results: [] };
      });
      const selected = statements[1];
      if (selected) results[1] = { success: true, results: [this.db.prepare(selected._sql).get(...selected._args())].filter(Boolean) };
      this.db.exec("COMMIT");
      return results;
    } catch (error) { this.db.exec("ROLLBACK"); throw error; }
  }
}
async function seededDb() {
  const DB = new SqliteD1();
  const fingerprint = await hmacFingerprint(SECRET, "token", TOKEN);
  DB.db.prepare("INSERT INTO identity_principal (user_id) VALUES (?)").run(USER_ID);
  DB.db.prepare("INSERT INTO identity_credential_fingerprint (fingerprint,user_id,kind) VALUES (?,?,'token')").run(fingerprint, USER_ID);
  return DB;
}
const req = (method, { project = PROJECT, eventId = "123e4567-e89b-42d3-a456-426614174000", token = TOKEN, query = "", body } = {}) => new Request(`https://edge.test/api/v1/recommend-app-meta${query}`, {
  method, headers: { "CF-Connecting-IP": "203.0.113.7", ...(token ? { Authorization: `Bearer ${token}` } : {}), ...(method === "POST" ? { "Content-Type": "application/json" } : {}) },
  ...(method === "POST" ? { body: JSON.stringify(body ?? { project, event_id: eventId }) } : {}),
});

describe("recommend-app-meta", () => {
  it("canonicalizes GitHub releases tails and rejects unsafe or arbitrary URLs", () => {
    expect(canonicalRecommendProject("https://github.com/RikkaApps/Shizuku/releases/latest?x=1")).toBe(PROJECT.toLowerCase());
    expect(canonicalRecommendProject("https://github.com.evil.test/user/repo")).toBeNull();
    expect(canonicalRecommendProject("http://evil.test/path")).toBeNull();
    expect(canonicalRecommendProject("https://user:pass@host.test/path")).toBeNull();
  });

  it("serves curated and approved community metadata from D1 in one batch map without fetching GitHub", async () => {
    const DB = await seededDb();
    DB.db.prepare("INSERT INTO recommend_app_meta(project,latest_version,prerelease,meta_checked_at,download_count) VALUES(?,?,0,?,?)").run(PROJECT.toLowerCase(), "v1.2", 0, 7);
    const fetchImpl = vi.fn();
    const response = await recommendAppMeta(req("GET", { query: `?projects=${encodeURIComponent(PROJECT + "/releases")},https%3A%2F%2Funknown.test%2Fapp` }), { DB, IDENTITY_HMAC_SECRET: SECRET }, { fetchImpl });
    expect(response.status).toBe(200);
    const body = await response.json();
    expect(body.projects[PROJECT.toLowerCase()]).toEqual({ project: PROJECT.toLowerCase(), latest_version: "v1.2", prerelease: false, download_count: 7 });
    expect(body.errors).toMatchObject({ "https://unknown.test/app": "not_found" });
    expect(fetchImpl).not.toHaveBeenCalled();
  });

  it("accepts only applied community GitHub projects as non-curated targets", async () => {
    const DB = await seededDb();
    DB.db.prepare("INSERT INTO recommendations_visible(url,applied) VALUES(?,1)").run("https://community.example/project");
    const response = await recommendAppMeta(req("GET", { query: `?project=${encodeURIComponent("https://github.com/not-curated/repo")}` }), { DB });
    expect((await response.json()).errors).toMatchObject({ "https://github.com/not-curated/repo": "not_found" });
    DB.db.exec("DELETE FROM recommendations_visible");
    DB.db.prepare("INSERT INTO recommendations_visible(url,applied) VALUES(?,1)").run("https://github.com/community/repo");
    const allowed = await recommendAppMeta(req("GET", { query: `?project=${encodeURIComponent("https://github.com/community/repo/releases")}` }), { DB });
    expect((await allowed.json()).projects["https://github.com/community/repo"].download_count).toBe(0);
  });

  it("enforces max 30 projects and validates URL-encoded batches", async () => {
    const DB = await seededDb();
    const tooMany = Array(31).fill(PROJECT).map(encodeURIComponent).join(",");
    expect((await recommendAppMeta(req("GET", { query: `?projects=${tooMany}` }), { DB })).status).toBe(400);
    expect((await recommendAppMeta(new Request("https://edge.test/api/v1/recommend-app-meta"), { DB })).status).toBe(400);
  });

  it("records only completed-download events once per user and project and rate limits writes", async () => {
    const DB = await seededDb();
    const env = { DB, IDENTITY_HMAC_SECRET: SECRET };
    const request = req("POST");
    expect((await recommendAppMeta(request, env, { now: 1_800_000_000_000 })).status).toBe(200);
    expect((await recommendAppMeta(req("POST"), env, { now: 1_800_000_000_000 })).status).toBe(200);
    let row = DB.db.prepare("SELECT download_count FROM recommend_app_meta WHERE project=?").get(PROJECT.toLowerCase());
    expect(row.download_count).toBe(1);
    expect(DB.db.prepare("SELECT count(*) AS n FROM recommend_app_download_events").get().n).toBe(1);
    expect(DB.lastBatch[0]).toContain("INSERT INTO recommend_app_download_events");
    expect(DB.db.prepare("SELECT download_count FROM recommend_app_meta WHERE project=?").get(PROJECT.toLowerCase()).download_count).toBe(1);
    for (let i = 0; i < 20; i++) await recommendAppMeta(req("POST", { eventId: `123e4567-e89b-42d3-a456-${String(i).padStart(12, "0")}` }), env, { now: 1_800_000_000_000 });
    const limited = await recommendAppMeta(req("POST", { eventId: "323e4567-e89b-42d3-a456-426614174000" }), env, { now: 1_800_000_000_000 });
    expect(limited.status).toBe(429);
  });

  it("requires known identity, denies banned users, and rejects unlisted project/event payloads", async () => {
    const DB = await seededDb();
    const env = { DB, IDENTITY_HMAC_SECRET: SECRET };
    expect((await recommendAppMeta(req("POST", { token: "unknown-token-12345" }), env)).status).toBe(401);
    expect((await recommendAppMeta(req("POST", { eventId: "bad" }), env)).status).toBe(400);
    expect((await recommendAppMeta(req("POST", { project: "https://github.com/unknown/repo" }), env)).status).toBe(404);
    DB.db.prepare("INSERT INTO identity_ban(user_id) VALUES(?)").run(USER_ID);
    expect((await recommendAppMeta(req("POST"), env)).status).toBe(403);
  });

  it("refreshes the newest eligible release with bounded fetch and a shared lease, retaining prior data on errors", async () => {
    const DB = await seededDb();
    const env = { DB };
    const fetchImpl = vi.fn(async () => Response.json({ draft: false, tag_name: "v4.0", prerelease: true, assets: [{ name: "app.apk" }] }));
    const result = await refreshRecommendAppMeta(env, PROJECT, { fetchImpl, now: 1_800_000_000_000 });
    expect(result).toMatchObject({ project: PROJECT.toLowerCase(), latest_version: "v4.0", prerelease: true, download_count: 0 });
    expect(fetchImpl).toHaveBeenCalledTimes(1);
    expect(fetchImpl.mock.calls[0][1].signal).toBeInstanceOf(AbortSignal);
    const noFetch = await refreshRecommendAppMeta(env, PROJECT, { fetchImpl, now: 1_800_000_001_000 });
    expect(noFetch.latest_version).toBe("v4.0");
    expect(fetchImpl).toHaveBeenCalledTimes(1);
    const failing = vi.fn(async () => { throw new Error("offline"); });
    const retained = await refreshRecommendAppMeta(env, PROJECT, { fetchImpl: failing, now: 1_800_000_000_000 + 7 * 60 * 60 * 1000 });
    expect(retained.latest_version).toBe("v4.0");
  });

  it("falls back from GitHub latest 404 to the newest non-draft APK release", async () => {
    const DB = await seededDb();
    const fetchImpl = vi.fn()
      .mockResolvedValueOnce(new Response("", { status: 404 }))
      .mockResolvedValueOnce(Response.json([
        { tag_name: "v9", draft: true, prerelease: false, published_at: "2026-01-03", assets: [{ name: "x.apk" }] },
        { tag_name: "v8-beta", draft: false, prerelease: true, published_at: "2026-01-02", assets: [{ name: "x.apk" }] },
        { tag_name: "v7", draft: false, prerelease: false, published_at: "2026-01-01", assets: [{ name: "x.apk" }] },
      ]));
    const result = await refreshRecommendAppMeta({ DB: await seededDb() }, PROJECT, { fetchImpl, now: 1_800_000_000_000 });
    expect(result.latest_version).toBe("v8-beta");
    expect(result.prerelease).toBe(true);
    expect(fetchImpl).toHaveBeenCalledTimes(2);
  });
});
