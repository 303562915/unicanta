// 后台全量管理扩展（W0–W19 后端动作）集成测试。
// 用真实 SQLite + 全部 edge/migrations 验证：角色授权、审计、内容/分享/群聊审核、
// 推荐/修正/赞助、积分幂等与脱敏、HyperOS 隐藏读路径、诊断备注、配置与导出工具。
import { DatabaseSync } from "node:sqlite";
import { readdirSync, readFileSync } from "node:fs";
import { dirname, resolve } from "node:path";
import { fileURLToPath } from "node:url";
import { createHash } from "node:crypto";
import { describe, expect, it } from "vitest";

import { adminConsole } from "./admin-console.js";
import { readTitles } from "./title-read.js";
import { splitStatements } from "../scripts/sql-statements.mjs";
import { hyperosReviews } from "./hyperos-reviews.js";
import { hmacFingerprint } from "./identity.js";
import { onRequest as bugReportsRoute } from "../../edge-pages/functions/api/v1/bug-reports.js";

const HERE = dirname(fileURLToPath(import.meta.url));
const MIGRATIONS_DIR = resolve(HERE, "..", "migrations");
const ADMIN_TOKEN = "fixture-admin-token-0123456789";
const ADMIN_SHA = createHash("sha256").update(ADMIN_TOKEN, "utf8").digest("hex");
const IP = "203.0.113.9";
const S = "2026-12-16T00:00:00.000000Z";
const S24 = "2026-12-16T00:00:00.000Z";

function applyAllMigrations(db) {
  const files = readdirSync(MIGRATIONS_DIR).filter((name) => name.endsWith(".sql")).sort();
  for (const name of files) {
    for (const statement of splitStatements(readFileSync(resolve(MIGRATIONS_DIR, name), "utf8"))) {
      try {
        db.exec(statement);
      } catch (error) {
        throw new Error(`${name}: ${error.message}`);
      }
    }
  }
}

class SqliteD1 {
  constructor() {
    this.db = new DatabaseSync(":memory:");
    applyAllMigrations(this.db);
  }

  prepare(sql) {
    const db = this.db;
    let bound = [];
    const statement = {
      bind(...values) { bound = values; return statement; },
      async first() { return db.prepare(sql).get(...bound) ?? null; },
      async all() { return { results: db.prepare(sql).all(...bound) }; },
      async run() {
        const result = db.prepare(sql).run(...bound);
        return { success: true, meta: { changes: Number(result.changes) } };
      },
    };
    return statement;
  }

  async batch(statements) {
    const results = [];
    this.db.exec("BEGIN");
    try {
      for (const statement of statements) results.push(await statement.run());
      this.db.exec("COMMIT");
    } catch (error) {
      this.db.exec("ROLLBACK");
      throw error;
    }
    return results;
  }

  run(sql, ...params) { return this.db.prepare(sql).run(...params); }
  get(sql, ...params) { return this.db.prepare(sql).get(...params) ?? null; }
}

function makeEnv(extra = {}) {
  return { DB: new SqliteD1(), ADMIN_TOKEN_SHA256: ADMIN_SHA, ...extra };
}

function makeRequest(action, { token, body = {}, method = "POST" } = {}) {
  const headers = { "Content-Type": "application/json", "CF-Connecting-IP": IP };
  if (token !== undefined) headers["X-Admin-Token"] = token;
  return new Request(`https://edge.test/api/v1/admin/${action}`, {
    method,
    headers,
    body: method === "GET" ? undefined : JSON.stringify(body),
  });
}

async function api(env, action, options = {}) {
  const response = await adminConsole(makeRequest(action, options), env, action);
  const text = await response.text();
  let json = null;
  try { json = text ? JSON.parse(text) : null; } catch { json = null; }
  return { status: response.status, json, text, headers: response.headers };
}

const authed = (env, action, body = {}, token = ADMIN_TOKEN) => api(env, action, { token, body });

function seedCredential(env, token, role) {
  const hash = createHash("sha256").update(token, "utf8").digest("hex");
  env.DB.run("INSERT INTO admin_credential (token_sha256, label, created_at) VALUES (?, ?, ?)", hash, role, S);
  env.DB.run("INSERT INTO admin_credential_roles (token_sha256, role, updated_at) VALUES (?, ?, ?)", hash, role, S);
  return hash;
}

function seedUser(env, id = "10001", name = "Alice") {
  env.DB.run(
    "INSERT INTO identity_principal (user_id, display_name, created_at, last_seen_at) VALUES (?, ?, ?, ?)",
    id, name, S24, S24,
  );
  env.DB.run(
    "INSERT INTO identity_profile (user_id, model, codename, updated_at) VALUES (?, 'Pixel', 'pixel', ?)",
    id, S,
  );
  env.DB.run(
    "INSERT INTO identity_credential_fingerprint (fingerprint, user_id, kind, created_at, last_seen_at) VALUES (?, ?, 'token', ?, ?)",
    "a".repeat(64), id, S24, S24,
  );
}

describe("admin management — 机场众筹", () => {
  const crowdId = "1798788737114236";
  const airportToken = "crowd-airport-token-123456";
  const archiveReason = "清理测试项目，保留认筹历史";
  const editPayload = {
    id: crowdId, name: "Managed crowd", url: "https://airport.example/signup", share: "¥6 / 人 / 月",
    summary: "管理页测试", target: 8, status: "open", period: "month", total_price: 48, details: "保留认筹",
  };

  function seedCrowd(env, source = "local") {
    env.DB.run(
      `INSERT INTO crowd_airports_snapshot
         (id, source_id_order, name, url, summary, share, author, author_id, target, status,
          created_at, updated_at, period, total_price, details, group_id, joined, snapshot_generation)
       VALUES (?, ?, 'Snapshot crowd', 'https://snapshot.example/signup', '原始简介', '原始人均',
               'Alice', '40785', 4, 'funded', ?, ?, 'month', 30, '原始说明', '138', 2, 'g1')`,
      crowdId, crowdId.padStart(128, "0"), S, S,
    );
    if (source === "local") {
      env.DB.run(
        `INSERT INTO crowd_airports
           (id, name, url, summary, share, author, author_id, target, status,
            created_at, updated_at, period, total_price, details, group_id)
         VALUES (?, 'Local crowd', 'https://local.example/signup', '本地简介', '本地人均',
                 'Alice', '40785', 4, 'funded', ?, ?, 'month', 30, '本地说明', '138')`,
        crowdId, S, S,
      );
    }
    // 快照已有 2 人；基线认筹不重复计入，两条新认筹使最终人数为 4。
    for (const [owner, baseline] of [["40785", 1], ["40786", 0], ["40787", 0]]) {
      env.DB.run(
        "INSERT INTO crowd_airport_pledges (crowd_id, owner, created_at, baseline_present) VALUES (?, ?, ?, ?)",
        crowdId, owner, S, baseline,
      );
    }
  }

  function originalStorage(env) {
    return {
      snapshot: env.DB.get("SELECT * FROM crowd_airports_snapshot WHERE id = ?", crowdId),
      local: env.DB.get("SELECT * FROM crowd_airports WHERE id = ?", crowdId),
      pledges: env.DB.db.prepare("SELECT * FROM crowd_airport_pledges WHERE crowd_id = ? ORDER BY owner").all(crowdId),
      pledgeStats: env.DB.get("SELECT * FROM crowd_pledge_stats WHERE crowd_id = ?", crowdId),
    };
  }

  async function listCrowd(env, body = {}, token = airportToken) {
    return authed(env, "crowd-airports-v2", { q: crowdId, archived: "all", limit: 20, ...body }, token);
  }

  it("readonly、content、system 和 sponsor 可读，但三个众筹写动作均为 403", async () => {
    const env = makeEnv();
    seedCrowd(env);
    const before = originalStorage(env);
    for (const role of ["readonly", "content", "system", "sponsor"]) {
      const token = `crowd-${role}-token-123456`;
      seedCredential(env, token, role);
      const listed = await listCrowd(env, {}, token);
      expect(listed.status, role).toBe(200);
      expect(listed.json.items).toHaveLength(1);
      expect(listed.json.items[0]).toMatchObject({ id: crowdId, joined: 4, target: 4, status: "funded", archived: false });

      for (const [action, body] of [
        ["crowd-airport-save", editPayload],
        ["crowd-airport-archive", { id: crowdId, reason: archiveReason }],
        ["crowd-airport-restore", { id: crowdId }],
      ]) {
        const denied = await authed(env, action, body, token);
        expect(denied.status, `${role}: ${action}`).toBe(403);
        expect(denied.json).toMatchObject({ error: "forbidden" });
      }
    }
    expect(originalStorage(env)).toEqual(before);
    expect(env.DB.get("SELECT * FROM crowd_airport_admin_overrides WHERE crowd_id = ?", crowdId)).toBeNull();
    expect(env.DB.get("SELECT * FROM crowd_airport_admin_archive WHERE crowd_id = ?", crowdId)).toBeNull();
  });

  it.each(["snapshot", "local"])("airport 可编辑、归档和恢复 %s 项目，返回归档元数据并写审计，保留原表、真实认筹与群号", async (source) => {
    const env = makeEnv();
    seedCrowd(env, source);
    const airportHash = seedCredential(env, airportToken, "airport");
    const actor = `admin:airport:${airportHash.slice(0, 8)}`;
    const before = originalStorage(env);
    expect(before.pledges).toHaveLength(3);
    expect((await listCrowd(env)).json.items[0]).toMatchObject({
      joined: 4, group_id: "138", archived: false, archive_reason: "", archived_at: "",
    });

    const edited = await authed(env, "crowd-airport-save", editPayload, airportToken);
    expect(edited.status).toBe(200);
    expect(edited.json).toMatchObject({ ok: true, id: crowdId });
    const saved = await listCrowd(env);
    expect(saved.status).toBe(200);
    expect(saved.json.items[0]).toMatchObject({ ...editPayload, joined: 4, group_id: "138", archived: false });
    expect(originalStorage(env)).toEqual(before);

    const archived = await authed(env, "crowd-airport-archive", { id: crowdId, reason: `  ${archiveReason}  ` }, airportToken);
    expect(archived.status).toBe(200);
    expect(archived.json).toMatchObject({ ok: true, id: crowdId, archived: true });
    const archiveRecord = env.DB.get("SELECT * FROM crowd_airport_admin_archive WHERE crowd_id = ?", crowdId);
    expect(archiveRecord).toMatchObject({ crowd_id: crowdId, archived: 1, reason: archiveReason, actor });
    expect(archiveRecord.updated_at).toMatch(/^\d{4}-\d{2}-\d{2}T\d{2}:\d{2}:\d{2}\.\d{6}Z$/);
    expect(Number.isFinite(Date.parse(archiveRecord.updated_at))).toBe(true);
    const active = await listCrowd(env, { archived: "active" });
    expect(active.status).toBe(200);
    expect(active.json).toMatchObject({ total: 0, items: [] });
    const archivedList = await listCrowd(env, { archived: "archived" });
    expect(archivedList.status).toBe(200);
    expect(archivedList.json.items[0]).toMatchObject({
      archived: true, archive_reason: archiveReason, archived_at: archiveRecord.updated_at, joined: 4, group_id: "138",
    });
    expect(env.DB.get("SELECT id FROM crowd_airports_visible WHERE id = ?", crowdId)).toBeNull();
    expect(originalStorage(env)).toEqual(before);

    // 恢复理由允许省略，归档元数据仍由归档表保留更新时间。
    const restored = await authed(env, "crowd-airport-restore", { id: crowdId }, airportToken);
    expect(restored.status).toBe(200);
    expect(restored.json).toMatchObject({ ok: true, id: crowdId, archived: false });
    const restoredRecord = env.DB.get("SELECT * FROM crowd_airport_admin_archive WHERE crowd_id = ?", crowdId);
    expect(restoredRecord).toMatchObject({ archived: 0, reason: "", actor });
    const restoredList = await listCrowd(env, { archived: "active" });
    expect(restoredList.status).toBe(200);
    expect(restoredList.json.items[0]).toMatchObject({
      ...editPayload, joined: 4, group_id: "138", archived: false, archive_reason: "", archived_at: restoredRecord.updated_at,
    });
    expect(env.DB.get("SELECT joined, group_id FROM crowd_airports_visible WHERE id = ?", crowdId))
      .toMatchObject({ joined: 4, group_id: "138" });
    expect(originalStorage(env)).toEqual(before);

    const audit = env.DB.db.prepare("SELECT * FROM admin_audit_events WHERE domain = 'crowd-airports' AND target_id = ? ORDER BY id").all(crowdId);
    expect(audit.map((event) => event.action)).toEqual(["crowd-airport-update", "crowd-airport-archive", "crowd-airport-restore"]);
    for (const event of audit) expect(event).toMatchObject({ role: "airport", actor, result: "ok", target_id: crowdId });
    expect(JSON.parse(audit[0].before_json)).toMatchObject({
      name: before.local?.name ?? before.snapshot.name, target: 4, status: "funded", group_id: "138",
    });
    expect(JSON.parse(audit[0].after_json)).toMatchObject({ id: crowdId, name: editPayload.name, target: 8, status: "open" });
    expect(audit[1].reason).toBe(archiveReason);
    expect(JSON.parse(audit[1].before_json)).toMatchObject({ joined: 4, target: 8, archived: false });
    expect(JSON.parse(audit[1].after_json)).toEqual({ archived: true, reason: archiveReason });
    expect(JSON.parse(audit[2].before_json)).toMatchObject({ joined: 4, archived: true });
    expect(JSON.parse(audit[2].after_json)).toEqual({ archived: false, reason: "" });
    expect(env.DB.get("SELECT count(*) AS n FROM admin_audit_log WHERE domain = 'crowd-airports' AND target_id = ?", crowdId).n).toBe(3);
  });

  it.each(["snapshot", "local"])("%s 项目可清空可选字段、调高目标并重新开放，同时尊重管理状态", async (source) => {
    const env = makeEnv();
    seedCrowd(env, source);
    seedCredential(env, airportToken, "airport");
    const before = originalStorage(env);
    const cleared = { ...editPayload, url: "", share: "", summary: "", period: "", total_price: null, details: "" };
    const saved = await authed(env, "crowd-airport-save", cleared, airportToken);
    expect(saved.status).toBe(200);
    const listed = await listCrowd(env);
    expect(listed.status).toBe(200);
    expect(listed.json.items[0]).toMatchObject({ ...cleared, joined: 4, group_id: "138", archived: false });
    expect(env.DB.get("SELECT * FROM crowd_airport_admin_overrides WHERE crowd_id = ?", crowdId))
      .toMatchObject({ period: "", total_price: null, details: "", target: 8, status: "open" });

    for (const nextStatus of ["funded", "closed", "open"]) {
      expect((await authed(env, "crowd-airport-save", { ...cleared, status: nextStatus }, airportToken)).status).toBe(200);
      expect((await listCrowd(env, { status: nextStatus })).json.items[0]).toMatchObject({ status: nextStatus, target: 8, joined: 4 });
    }
    expect((await authed(env, "crowd-airport-save", { ...cleared, target: 4 }, airportToken)).status).toBe(200);
    expect((await listCrowd(env)).json.items[0]).toMatchObject({ status: "funded", target: 4, joined: 4 });
    expect((await authed(env, "crowd-airport-save", cleared, airportToken)).status).toBe(200);
    expect(env.DB.get("SELECT target, status, joined FROM crowd_airports_visible WHERE id = ?", crowdId))
      .toMatchObject({ target: 8, status: "open", joined: 4 });
    expect(originalStorage(env)).toEqual(before);
  });

  it("拒绝无效筛选、项目字段和归档参数并返回 400，且不改变项目", async () => {
    const env = makeEnv();
    seedCrowd(env);
    seedCredential(env, airportToken, "airport");
    const before = originalStorage(env);
    for (const [body, error] of [
      [{ status: "unknown" }, "invalid_status"],
      [{ archived: "unknown" }, "invalid_archived"],
      [{ sort: "unknown" }, "invalid_sort"],
    ]) {
      const result = await listCrowd(env, body);
      expect(result.status, error).toBe(400);
      expect(result.json).toMatchObject({ error });
    }
    for (const [patch, error] of [
      [{ id: "not-an-id" }, "invalid_id"],
      [{ name: "   " }, "invalid_name"],
      [{ name: "x".repeat(81) }, "invalid_name"],
      [{ url: "javascript:alert(1)" }, "invalid_url"],
      [{ url: "https://airport.example/a b" }, "invalid_url"],
      [{ url: `https://${"x".repeat(400)}` }, "invalid_url"],
      [{ share: "x".repeat(81) }, "invalid_text"],
      [{ summary: "x".repeat(601) }, "invalid_text"],
      [{ details: "x".repeat(2001) }, "invalid_text"],
      [{ target: 0 }, "invalid_target"],
      [{ target: 1000 }, "invalid_target"],
      [{ target: 1.5 }, "invalid_target"],
      [{ target: "NaN" }, "invalid_target"],
      [{ status: "unknown" }, "invalid_status"],
      [{ period: "weekly" }, "invalid_period"],
      [{ total_price: -1 }, "invalid_total_price"],
      [{ total_price: 100000001 }, "invalid_total_price"],
      [{ total_price: "NaN" }, "invalid_total_price"],
    ]) {
      const result = await authed(env, "crowd-airport-save", { ...editPayload, ...patch }, airportToken);
      expect(result.status, JSON.stringify(patch)).toBe(400);
      expect(result.json).toMatchObject({ error });
    }
    for (const [action, body] of [
      ["crowd-airport-archive", { id: "not-an-id", reason: archiveReason }],
      ["crowd-airport-archive", { id: crowdId }],
      ["crowd-airport-archive", { id: crowdId, reason: "   " }],
      ["crowd-airport-archive", { id: crowdId, reason: "x".repeat(301) }],
      ["crowd-airport-restore", { id: "not-an-id" }],
      ["crowd-airport-restore", { id: crowdId, reason: "x".repeat(301) }],
    ]) {
      const result = await authed(env, action, body, airportToken);
      expect(result.status, `${action}: ${JSON.stringify(body)}`).toBe(400);
      expect(result.json).toMatchObject({ error: "invalid_input" });
    }
    expect(originalStorage(env)).toEqual(before);
    expect(env.DB.get("SELECT * FROM crowd_airport_admin_overrides WHERE crowd_id = ?", crowdId)).toBeNull();
    expect(env.DB.get("SELECT * FROM crowd_airport_admin_archive WHERE crowd_id = ?", crowdId)).toBeNull();
    expect(env.DB.get("SELECT count(*) AS n FROM admin_audit_events WHERE domain = 'crowd-airports' AND target_id = ?", crowdId).n).toBe(0);
  });
});

describe("admin management — 角色与授权", () => {
  it("按角色限制写操作，readonly 只读，吊销后 401", async () => {
    const env = makeEnv();
    seedUser(env);
    const readonlyHash = seedCredential(env, "readonly-token-123456", "readonly");
    const contentHash = seedCredential(env, "content-token-123456", "content");
    const systemHash = seedCredential(env, "system-token-123456", "system");

    expect((await authed(env, "stats", {}, "readonly-token-123456")).status).toBe(200);
    expect((await authed(env, "ban-v2", { user_id: "10001", kinds: ["user"], reason: "x" }, "readonly-token-123456")).status).toBe(403);
    expect((await authed(env, "access-list", {}, "readonly-token-123456")).status).toBe(403);

    expect((await authed(env, "ban-v2", { user_id: "10001", kinds: ["user"], reason: "x" }, "content-token-123456")).status).toBe(403);
    expect((await authed(env, "access-list", {}, "content-token-123456")).status).toBe(403);
    expect((await authed(env, "access-list", {}, "system-token-123456")).status).toBe(200);
    expect((await authed(env, "ban-v2", { user_id: "10001", kinds: ["user"], reason: "x" }, "system-token-123456")).status).toBe(200);

    const created = await authed(env, "access-create", {
      label: "readonly-2",
      token_sha256: createHash("sha256").update("another-token-123456", "utf8").digest("hex"),
      role: "readonly",
    });
    expect(created.status).toBe(200);
    expect(created.text).not.toContain("another-token-123456");
    const list = await authed(env, "access-list");
    expect(list.status).toBe(200);
    expect(list.text).not.toContain(readonlyHash);
    expect(list.text).not.toContain(contentHash);
    expect(list.text).not.toContain(systemHash);

    env.DB.run("UPDATE admin_credential SET revoked_at = ? WHERE token_sha256 = ?", S, contentHash);
    expect((await authed(env, "stats", {}, "content-token-123456")).status).toBe(401);
  });
});

describe("admin management — 科研助手申请", () => {
  const id = "23a938b2-1942-45c0-b94a-30c8f51cf383";
  const apps = [
    { name: "海外文献", packageName: "org.example.papers" },
    { name: "阅读器", packageName: "org.example.reader" },
  ];

  function pendingApplication() {
    const env = makeEnv();
    seedUser(env);
    env.DB.run(
      "INSERT INTO research_applications (id, owner, apps_json, created_at) VALUES (?, '10001', ?, ?)",
      id, JSON.stringify(apps), S24,
    );
    return env;
  }

  it("未登录、只读及非审核角色均无法查看或处理申请，角色查询失败时拒绝访问", async () => {
    const env = pendingApplication();
    const reader = "fixture-research-reader";
    const editor = "fixture-research-editor";
    seedCredential(env, reader, "readonly");
    const editorHash = seedCredential(env, editor, "content");
    const payload = { id, action: "approve" };
    for (const action of ["research-applications", "research-application-detail", "research-application-review"]) {
      expect((await api(env, action, { body: payload })).status).toBe(401);
      expect((await authed(env, action, payload, reader)).status).toBe(403);
      expect((await authed(env, action, payload, editor)).status).toBe(403);
    }
    env.DB.run("DELETE FROM admin_credential_roles WHERE token_sha256 = ?", editorHash);
    expect((await authed(env, "research-application-detail", { id }, editor)).status).toBe(503);
    expect((await authed(env, "research-application-detail", { id })).json).toEqual({ id, apps });
    env.DB.run("DROP TABLE admin_credential_roles");
    expect((await authed(env, "research-application-detail", { id }, reader)).status).toBe(503);
  });

  it("只向审核人员返回指定待审申请的完整清单，通过后清空并拒绝重复操作", async () => {
    const env = pendingApplication();
    const reviewer = "fixture-research-reviewer";
    seedCredential(env, reviewer, "airport");
    const list = await authed(env, "research-applications", { q: "Alice" }, reviewer);
    expect(list.json).toMatchObject({ total: 1, items: [{ id, owner: "10001", display_name: "Alice" }] });
    expect(list.text).not.toContain("apps");
    expect(list.text).not.toContain(apps[0].packageName);
    expect((await authed(env, "research-applications", { q: "%" })).json.total).toBe(0);
    const detail = await authed(env, "research-application-detail", { id }, reviewer);
    expect(detail.headers.get("Cache-Control")).toBe("no-store");
    expect(detail.json).toEqual({ id, apps });
    expect((await authed(env, "research-application-review", { id, action: "other" })).status).toBe(400);
    expect((await authed(env, "research-application-review", { id: "10001", action: "approve" })).status).toBe(400);
    const decision = await authed(env, "research-application-review", {
      id, action: "approve", reason: JSON.stringify(apps),
    }, reviewer);
    expect(decision.json).toEqual({ ok: true, status: "approved", id, notification: "queued" });
    expect(env.DB.get("SELECT status, reviewed_at, apps_json FROM research_applications WHERE id = ?", id))
      .toEqual({ status: "approved", reviewed_at: expect.any(String), apps_json: null });
    const queued = env.DB.get("SELECT * FROM research_notification_outbox WHERE application_id = ?", id);
    expect(queued).toEqual({
      application_id: id, owner: "10001", status: "approved",
      created_at: env.DB.get("SELECT reviewed_at FROM research_applications WHERE id = ?", id).reviewed_at,
      next_attempt_at: expect.any(String), attempts: 0, sent_at: null, lease_until: null, cancelled: 0,
    });
    expect(queued.next_attempt_at).toBe(queued.created_at);
    expect(JSON.stringify(queued)).not.toContain(apps[0].packageName);
    expect(JSON.stringify(queued)).not.toContain(apps[0].name);
    expect((await authed(env, "research-applications")).json.total).toBe(0);
    expect((await authed(env, "research-application-detail", { id })).status).toBe(409);
    expect((await authed(env, "research-application-review", { id, action: "reject" })).status).toBe(409);
    expect(env.DB.get("SELECT * FROM research_notification_outbox WHERE application_id = ?", id)).toEqual(queued);
    expect(env.DB.get("SELECT count(*) AS n FROM research_notification_outbox WHERE application_id = ?", id).n).toBe(1);
    for (const table of ["admin_audit_log", "admin_audit_events"]) {
      const audit = env.DB.get(`SELECT count(*) AS n, * FROM ${table} WHERE target_id = ?`, id);
      expect(audit.n).toBe(1);
      expect(JSON.stringify(audit)).not.toContain(apps[0].packageName);
      expect(JSON.stringify(audit)).not.toContain(apps[0].name);
    }
  });

  it("驳回时清空清单，重申后旧申请 ID 无法读取或通过新清单", async () => {
    const env = pendingApplication();
    const decision = await authed(env, "research-application-review", { id, action: "reject" });
    expect(decision.json).toEqual({ ok: true, status: "rejected", id, notification: "queued" });
    expect(env.DB.get("SELECT status, apps_json FROM research_applications WHERE id = ?", id))
      .toEqual({ status: "rejected", apps_json: null });
    expect(env.DB.get("SELECT owner, status, attempts, sent_at FROM research_notification_outbox WHERE application_id = ?", id))
      .toEqual({ owner: "10001", status: "rejected", attempts: 0, sent_at: null });
    const newId = "79dbd7ef-4fcb-425b-a04a-29c4db4cb004";
    const newApps = [apps[1]];
    env.DB.run(
      "UPDATE research_applications SET id = ?, status = 'pending', reviewed_at = NULL, apps_json = ? WHERE owner = '10001'",
      newId, JSON.stringify(newApps),
    );
    expect((await authed(env, "research-application-detail", { id })).status).toBe(409);
    expect((await authed(env, "research-application-review", { id, action: "approve" })).status).toBe(409);
    expect((await authed(env, "research-application-detail", { id: newId })).json).toEqual({ id: newId, apps: newApps });
    expect(env.DB.get("SELECT count(*) AS n FROM research_notification_outbox WHERE application_id = ?", newId).n).toBe(0);
    expect(env.DB.get("SELECT status FROM research_notification_outbox WHERE application_id = ?", id).status).toBe("rejected");
  });

  it.each(["approve", "reject"])("通知持久队列写入失败时 %s 不会改变决定或删除待审清单", async action => {
    const env = pendingApplication();
    env.DB.run(`CREATE TRIGGER fixture_research_queue_failure BEFORE INSERT ON research_notification_outbox
      BEGIN SELECT RAISE(ABORT, 'fixture_queue_unavailable'); END;`);
    const failed = await authed(env, "research-application-review", { id, action });
    expect(failed.status).toBe(500);
    expect(failed.json).toEqual({ error: "internal_error" });
    expect(failed.text).not.toContain("fixture_queue_unavailable");
    expect(env.DB.get("SELECT status, apps_json, reviewed_at FROM research_applications WHERE id = ?", id))
      .toEqual({ status: "pending", apps_json: JSON.stringify(apps), reviewed_at: null });
    expect(env.DB.get("SELECT count(*) AS n FROM research_notification_outbox WHERE application_id = ?", id).n).toBe(0);
    expect(env.DB.get("SELECT count(*) AS n FROM admin_audit_events WHERE target_id = ?", id).n).toBe(0);
    env.DB.run("DROP TRIGGER fixture_research_queue_failure");
    expect((await authed(env, "research-application-review", { id, action })).json.notification).toBe("queued");
  });
});

describe("admin management — 机场入口配置", () => {
  const key = "research_access";
  const stored = env => env.DB.get("SELECT value_json, published FROM admin_system_configs WHERE key = ?", key);
  const historyCount = env => env.DB.get("SELECT count(*) AS n FROM admin_system_config_versions WHERE key = ?", key).n;

  it("有效管理员均可读开关，只有系统角色可改，缺少角色时研究动作拒绝访问", async () => {
    const env = makeEnv();
    expect((await api(env, "research-entry-config")).status).toBe(401);
    expect((await api(env, "research-entry-config-save", { body: { restricted: true } })).status).toBe(401);
    const hashes = {};
    for (const role of ["readonly", "airport", "content", "sponsor", "system"]) {
      const token = `fixture-entry-config-${role}`;
      hashes[role] = seedCredential(env, token, role);
      const read = await authed(env, "research-entry-config", {}, token);
      expect(read.status).toBe(200);
      expect(read.json).toEqual({ restricted: false, updated_at: null });
      if (role !== "system") {
        expect((await authed(env, "research-entry-config-save", { restricted: true }, token)).status).toBe(403);
      }
    }
    expect(stored(env)).toBeNull();
    const changed = await authed(env, "research-entry-config-save", { restricted: true }, "fixture-entry-config-system");
    expect(changed.status).toBe(200);
    expect(changed.json).toEqual({ restricted: true, updated_at: expect.any(String) });
    expect(stored(env)).toEqual({ value_json: '{"restricted":true}', published: 1 });
    expect((await authed(env, "research-entry-config", {}, "fixture-entry-config-readonly")).json).toEqual(changed.json);
    env.DB.run("DELETE FROM admin_credential_roles WHERE token_sha256 = ?", hashes.readonly);
    for (const action of ["research-entry-config", "research-entry-config-save"]) {
      expect((await authed(env, action, { restricted: false }, "fixture-entry-config-readonly")).status).toBe(503);
    }
    expect(stored(env).value_json).toBe('{"restricted":true}');
  });

  it("专属开关严格要求布尔值，并在保存时同时发布、留版本和审计", async () => {
    const env = makeEnv();
    for (const restricted of [undefined, null, 0, 1, "false", "true", {}, []]) {
      const response = await authed(env, "research-entry-config-save", { restricted });
      expect(response.status).toBe(400);
      expect(response.json).toEqual({ error: "invalid_restricted" });
    }
    expect(stored(env)).toBeNull();
    for (const restricted of [true, false]) {
      const saved = await authed(env, "research-entry-config-save", { restricted });
      expect(saved.status).toBe(200);
      expect(saved.json.restricted).toBe(restricted);
      expect(stored(env)).toEqual({ value_json: JSON.stringify({ restricted }), published: 1 });
      expect((await authed(env, "research-entry-config")).json).toEqual(saved.json);
    }
    expect(historyCount(env)).toBe(2);
    const history = await authed(env, "system-config-history", { key });
    expect(history.json.items.map(row => row.value)).toEqual(expect.arrayContaining([{ restricted: true }, { restricted: false }]));
    expect(env.DB.get("SELECT count(*) AS n FROM admin_audit_events WHERE action = 'research-entry-config-save' AND target_id = ?", key).n)
      .toBe(2);
  });

  it("版本记录失败会回滚专属开关写入", async () => {
    const env = makeEnv();
    env.DB.run(`CREATE TRIGGER fixture_research_config_failure BEFORE INSERT ON admin_system_config_versions
      WHEN NEW.key = 'research_access' BEGIN SELECT RAISE(ABORT, 'fixture_config_history_unavailable'); END;`);
    expect((await authed(env, "research-entry-config-save", { restricted: true })).status).toBe(500);
    expect(stored(env)).toBeNull();
    expect(historyCount(env)).toBe(0);
    expect(env.DB.get("SELECT count(*) AS n FROM admin_audit_events WHERE action = 'research-entry-config-save' AND target_id = ?", key).n)
      .toBe(0);
  });

  it("通用配置保存、发布与回滚维持布尔结构，并标明已被客户端使用的配置", async () => {
    const env = makeEnv();
    for (const value of [null, [], {}, { restricted: "false" }, { restricted: true, extra: true }]) {
      const invalid = await authed(env, "system-config-save", { key, value });
      expect(invalid.status).toBe(400);
      expect(invalid.json).toEqual({ error: "invalid_research_config" });
    }
    expect(stored(env)).toBeNull();
    expect((await authed(env, "system-config-save", { key, value: { restricted: true } })).status).toBe(200);
    expect(stored(env)).toEqual({ value_json: '{"restricted":true}', published: 0 });
    expect((await authed(env, "research-entry-config")).json.restricted).toBe(false);
    const originalVersion = env.DB.get("SELECT id FROM admin_system_config_versions WHERE key = ? ORDER BY id LIMIT 1", key).id;
    expect((await authed(env, "system-config-publish", { key, published: true })).json)
      .toMatchObject({ ok: true, key, published: true, consumed_by_client: true });
    expect((await authed(env, "research-entry-config")).json.restricted).toBe(true);
    expect((await authed(env, "system-config-save", { key, value: { restricted: false } })).status).toBe(200);
    expect((await authed(env, "research-entry-config")).json.restricted).toBe(false);
    expect((await authed(env, "system-config-rollback", { key, version_id: originalVersion })).json)
      .toMatchObject({ ok: true, key, published: true, consumed_by_client: true });
    expect((await authed(env, "research-entry-config")).json.restricted).toBe(true);

    const otherKey = "fixture_unconsumed_setting";
    expect((await authed(env, "system-config-save", { key: otherKey, value: { anything: true } })).status).toBe(200);
    expect((await authed(env, "system-config-publish", { key: otherKey, published: true })).json.consumed_by_client).toBe(false);
    const list = await authed(env, "system-config");
    expect(list.json.consumed_by_client).toBe(true);
    expect(list.json.items.find(row => row.key === key).consumed_by_client).toBe(true);
    expect(list.json.items.find(row => row.key === otherKey).consumed_by_client).toBe(false);
    const filtered = await authed(env, "system-config", { q: otherKey });
    expect(filtered.json.consumed_by_client).toBe(false);
    const inventory = await authed(env, "config-inventory");
    expect(inventory.json.items.find(row => row.key === key)).toMatchObject({ editable: true, consumed: true });
  });

  it("恶意旧版本无法回滚成坏值，坏的未发布配置无法发布但可下线", async () => {
    const env = makeEnv();
    await authed(env, "research-entry-config-save", { restricted: true });
    env.DB.run(`INSERT INTO admin_system_config_versions (key, value_json, actor, note, created_at)
      VALUES (?, ?, 'legacy', '', ?)`, key, '{"restricted":"false"}', S);
    const badId = env.DB.get("SELECT max(id) AS id FROM admin_system_config_versions WHERE key = ?", key).id;
    const before = historyCount(env);
    const rollback = await authed(env, "system-config-rollback", { key, version_id: badId });
    expect(rollback.status).toBe(400);
    expect(rollback.json).toEqual({ error: "invalid_research_config" });
    expect(stored(env)).toEqual({ value_json: '{"restricted":true}', published: 1 });
    expect(historyCount(env)).toBe(before);
    env.DB.run("UPDATE admin_system_configs SET value_json = ?, published = 0 WHERE key = ?", '{"restricted":"false"}', key);
    const publish = await authed(env, "system-config-publish", { key, published: true });
    expect(publish.status).toBe(400);
    expect(publish.json).toEqual({ error: "invalid_research_config" });
    expect(stored(env).published).toBe(0);
    expect(historyCount(env)).toBe(before);
    expect((await authed(env, "system-config-publish", { key, published: false })).status).toBe(200);
    expect((await authed(env, "research-entry-config")).json.restricted).toBe(false);
  });
});

describe("admin management — 仪表盘与审计", () => {
  it("仪表盘读取真实表；写操作写入审计并可查询详情", async () => {
    const env = makeEnv();
    seedUser(env);
    env.DB.run(
      `INSERT INTO update_reports (received_at, stage, outcome, canta_version, platform, model, rom, rom_version, sdk)
       VALUES (?, 'check', 'ok', '1', 'android', 'Pixel', '', 0, 34)`,
      S,
    );
    env.DB.run(
      "INSERT INTO discovery_source_surveys (id, source, source_link, created_at) VALUES (?, 'coolapk', '', ?)",
      "a".repeat(32), S24,
    );
    env.DB.run(
      "INSERT INTO discovery_source_surveys (id, source, source_link, created_at) VALUES (?, 'other', 'https://b23.tv/test', ?)",
      "b".repeat(32), S24,
    );
    env.DB.run(
      "INSERT INTO discovery_source_surveys (id, source, source_link, created_at) VALUES (?, 'skipped', '', ?)",
      "c".repeat(32), S24,
    );
    const dash = await authed(env, "dashboard", { range: "week" });
    expect(dash.status).toBe(200);
    expect(Array.isArray(dash.json.cards)).toBe(true);
    expect(dash.json.cards.find((card) => card.key === "users").value).toBe(8);
    expect(Array.isArray(dash.json.queues)).toBe(true);
    expect(dash.json.discovery_sources).toMatchObject({
      available: true,
      total: 3,
      valid: 2,
      skipped: 1,
      links: 1,
      recent_links_available: true,
    });
    expect(dash.json.discovery_sources.items).toEqual([
      { source: "coolapk", count: 1, links: 0 },
      { source: "other", count: 1, links: 1 },
      { source: "skipped", count: 1, links: 0 },
    ]);
    expect(dash.json.discovery_sources.recent_links).toEqual([
      { id: "b".repeat(32), source: "other", source_link: "https://b23.tv/test", created_at: S24 },
    ]);

    await authed(env, "user-note-save", { user_id: "10001", note: "vip", tags: ["vip"] });
    const audit = await authed(env, "audit-log", { q: "user-note-save", limit: 10, offset: 0 });
    expect(audit.status).toBe(200);
    expect(audit.json.items.length).toBeGreaterThan(0);
    const id = audit.json.items[0].id;
    const detail = await authed(env, "audit-detail", { id });
    expect(detail.status).toBe(200);
    expect(detail.json).toBeTruthy();
    expect(detail.text).not.toContain(ADMIN_TOKEN);
  });

  it("来源问卷表不可用时仪表盘仍返回且标记不可用", async () => {
    const env = makeEnv();
    env.DB.run("DROP TABLE discovery_source_surveys");
    const dash = await authed(env, "dashboard", { range: "week" });
    expect(dash.status).toBe(200);
    expect(dash.json.discovery_sources).toMatchObject({
      available: false,
      total: 0,
      valid: 0,
      skipped: 0,
      links: 0,
      items: [],
      recent_links: [],
      recent_links_available: false,
    });
  });
});

describe("admin management — 用户勋章与称号", () => {
  it("系统管理员可一次保存多个称号、自定义名称，覆盖删除旧授予并写入审计", async () => {
    const env = makeEnv();
    seedUser(env);
    const readonly = "title-readonly-token-123456";
    seedCredential(env, readonly, "readonly");

    const payload = { user_id: "10001", title_grants: ["staff", "元老", "founder", "热心协管", "热心协管"] };
    expect((await authed(env, "user-titles-save", payload, readonly)).status).toBe(403);
    const saved = await authed(env, "user-titles-save", payload);
    expect(saved.status).toBe(200);
    expect(saved.json.title_grants).toEqual(["staff", "founder", "热心协管"]);
    expect(env.DB.db.prepare("SELECT title FROM title_grant WHERE owner = ? ORDER BY title").all("10001").map((row) => row.title))
      .toEqual(["founder", "staff", "热心协管"]);

    const detail = await authed(env, "user-detail-v2", { id: "10001" });
    expect(detail.status).toBe(200);
    expect(detail.json.title_grants).toEqual(["founder", "staff", "热心协管"]);
    expect(detail.json.current_titles.map((title) => title.label)).toEqual(["元老", "维护者", "热心协管"]);

    const replaced = await authed(env, "user-titles-save", { user_id: "10001", title_grants: ["特别贡献者"] });
    expect(replaced.json.title_grants).toEqual(["特别贡献者"]);
    expect(env.DB.db.prepare("SELECT title FROM title_grant WHERE owner = ?").all("10001").map((row) => row.title))
      .toEqual(["特别贡献者"]);
    expect(env.DB.get("SELECT count(*) AS n FROM admin_audit_events WHERE action = 'user-titles-save'").n).toBe(2);

    expect((await authed(env, "user-titles-save", { user_id: "10001", title_grants: ["x".repeat(33)] })).status).toBe(400);
    expect((await authed(env, "user-titles-save", { user_id: "10001", title_grants: Array(11).fill("称号") })).status).toBe(400);
    expect((await authed(env, "user-titles-save", { user_id: "99999", title_grants: [] })).status).toBe(404);
  });

  it("快捷授予维护者保留原有称号、重复点击幂等，并写入审计", async () => {
    const env = makeEnv();
    seedUser(env);
    await authed(env, "user-titles-save", { user_id: "10001", title_grants: ["社区之星"] });

    const first = await authed(env, "user-title-grant", { user_id: "10001", title: "维护者" });
    expect(first.status).toBe(200);
    expect(first.json).toMatchObject({ ok: true, title: "staff", already_granted: false });
    expect(first.json.title_grants).toEqual(expect.arrayContaining(["staff", "社区之星"]));
    expect(first.json.title_grants).toHaveLength(2);

    const second = await authed(env, "user-title-grant", { user_id: "10001", title: "staff" });
    expect(second.status).toBe(200);
    expect(second.json).toMatchObject({ ok: true, title: "staff", already_granted: true });
    expect(second.json.title_grants).toHaveLength(2);
    expect(env.DB.get("SELECT count(*) AS n FROM title_grant WHERE owner = '10001'").n).toBe(2);
    expect(env.DB.get("SELECT count(*) AS n FROM admin_audit_events WHERE action = 'user-title-grant'").n).toBe(1);
    expect((await authed(env, "user-title-grant", { user_id: "10001", title: " " })).status).toBe(400);
  });
});

describe("admin management — 用户修正提交筛选", () => {
  it("按本地修正与快照修正筛选用户，并支持反向筛选", async () => {
    const env = makeEnv();
    seedUser(env);
    env.DB.run("INSERT INTO identity_principal (user_id, display_name, created_at, last_seen_at) VALUES (?, ?, ?, ?)", "10002", "Bob", S24, S24);
    env.DB.run("INSERT INTO identity_principal (user_id, display_name, created_at, last_seen_at) VALUES (?, ?, ?, ?)", "10003", "Carol", S24, S24);
    env.DB.run(
      `INSERT INTO description_fixes (id, pkg, body, note, author, author_id, applied, created_at, updated_at)
       VALUES ('9001', 'com.a', 'body', '', 'Alice', '10001', 0, ?, ?)`,
      S, S,
    );
    env.DB.run(
      `INSERT INTO description_fixes_snapshot
         (id, source_id_order, pkg, body, note, author, author_id, applied, agrees, disagrees,
          created_at, updated_at, snapshot_generation)
       VALUES ('9002', ?, 'com.b', 'body', '', 'Bob', '10002', 0, 0, 0, ?, ?, 'g1')`,
      "0".repeat(127) + "2", S, S,
    );

    const submitted = await authed(env, "users-v2", { has_fix: "true", limit: 50, offset: 0 });
    expect(submitted.status).toBe(200);
    const submittedIds = submitted.json.items.map((row) => row.id);
    expect(submittedIds).toEqual(expect.arrayContaining([
      "10001", "10002", "39700", "39701", "39702", "39703", "39704", "39705", "39706",
    ]));
    expect(submittedIds).not.toContain("10003");
    expect(submitted.json.total).toBe(submittedIds.length);

    const notSubmitted = await authed(env, "users-v2", { has_fix: "false", limit: 50, offset: 0 });
    expect(notSubmitted.json.items.map((row) => row.id)).toEqual(["10003"]);
    expect((await authed(env, "users-v2", { has_fix: "maybe" })).status).toBe(400);
  });
});

describe("admin management — 称号贡献排行榜", () => {
  it("个人名次覆盖前 20 名之外，公开榜不泄露榜外记录，也不为零分编造排名", async () => {
    const env = makeEnv({ IDENTITY_HMAC_SECRET: "fixture-title-ranking-identity-secret-12345" });
    seedUser(env);
    const token = "fixture-ranking-viewer-token";
    const fingerprint = await hmacFingerprint(env.IDENTITY_HMAC_SECRET, "token", token);
    env.DB.run("UPDATE identity_credential_fingerprint SET fingerprint = ? WHERE user_id = '10001'", fingerprint);
    const board = async (signed = true) => {
      const response = await readTitles(new Request("https://edge.test/api/v1/title-leaderboard", {
        headers: signed ? { "X-Canta-Token": token } : {},
      }), env);
      expect(response.status).toBe(200);
      return response.json();
    };
    const empty = await board();
    expect(empty.me).toMatchObject({ owner: "10001", name: "Alice", rank: 0, score: 0 });
    expect(empty.weights).toEqual({
      plans: 4, comments: 1, fixes: 3, posts: 2, sponsors: 5,
      feedback: 5, shared_plans: 4, recommendations: 3, post_replies: 1,
    });
    env.DB.run(`INSERT INTO comments (id, kind, target, author, author_id, device_model, system_name, body, created_at, origin)
                VALUES ('990001', 'plan', '1', 'Alice', '10001', 'Pixel', 'Android', 'hello', ?, 'local')`, S);
    const listed = await board();
    expect(listed.me).toEqual(listed.items.find((item) => item.owner === "10001"));
    expect(listed.me).toMatchObject({ score: 1, comments: 1 });
    for (let i = 0; i < 24; i++) {
      const owner = String(80000 + i);
      env.DB.run("INSERT INTO identity_principal (user_id, display_name, created_at, last_seen_at) VALUES (?, ?, ?, ?)",
        owner, i === 0 ? "   " : `Person ${i}`, S24, S24);
      env.DB.run(`INSERT INTO description_fixes (id, pkg, body, note, author, author_id, applied, created_at, updated_at)
                  VALUES (?, ?, 'body', '', 'Person', ?, 0, ?, ?)`, owner, `pkg.${i}`, owner, S, S);
    }
    const outside = await board();
    expect(outside.me).toMatchObject({ rank: listed.me.rank + 23, score: 1, comments: 1 });
    expect(outside.items).toHaveLength(20);
    expect(outside.items.some((item) => item.owner === "10001")).toBe(false);
    const anonymous = await board(false);
    expect(anonymous.me).toBeNull();
    expect(anonymous.items).toEqual(outside.items);
    expect(outside.total).toBe(listed.total + 23);
    expect(anonymous.total).toBe(outside.total);
    env.DB.run("UPDATE identity_principal SET display_name = '　' WHERE user_id = '10001'");
    const unnamed = await board();
    expect(unnamed.me).toMatchObject({ rank: 0, comments: 1, score: 1 });
    expect(unnamed.total).toBe(outside.total - 1);
    expect(unnamed.items).toEqual(outside.items);
  });

  it("真实 D1 schema 上聚合贡献者并混入榜单示例账号", async () => {
    const env = makeEnv();
    seedUser(env);
    env.DB.run(
      `INSERT INTO comments (id, kind, target, author, author_id, device_model, system_name, body, created_at, deleted_at, origin)
       VALUES ('990001', 'plan', '1', 'Alice', '10001', 'Pixel', 'Android', 'hello', ?, NULL, 'local')`,
      S,
    );
    env.DB.run(
      "INSERT INTO title_grant (owner, title, granted_at, expires_at) VALUES (?, ?, ?, NULL)",
      "10001", "staff", S,
    );
    const response = await readTitles(new Request("https://edge.test/api/v1/title-leaderboard"), env);
    expect(response.status).toBe(200);
    const body = await response.json();
    expect(body.items.length).toBeGreaterThanOrEqual(8);
    expect(body.items.some((item) => item.name === "Alice" && item.comments === 1)).toBe(true);
    expect(body.items.find((item) => item.name === "林深")).toMatchObject({
      owner: "39700", plans: 0, comments: 0, fixes: 34, posts: 9, sponsors: 0, score: 120, demo: false,
    });
    expect(body.items.map((item) => item.rank)).toEqual(body.items.map((_, index) => index + 1));
    expect(body.recent_grants).toContainEqual(expect.objectContaining({ name: "Alice", label: "维护者" }));
  });
});

describe("软件反馈 — 客户端与后台共用同一份状态", () => {
  const token = "fixture-bug-reporter-token";
  const requestId = "b829632b-ef08-46c1-879a-6bbf1c446dff";
  const folder = "https://cloudflare-imgbed-erh.pages.dev/file/unicanta/bug-feedback/" + requestId + "/";
  const images = Array.from({ length: 5 }, (_, index) => folder + String(index).repeat(64) + ".png");
  const report = { title: "电池页面", body: "下拉后进度卡在 50%", requestId, images };

  async function setup(extra = {}) {
    const env = makeEnv({ IDENTITY_HMAC_SECRET: "fixture-bug-reports-identity-secret-12345", ...extra });
    seedUser(env);
    const fingerprint = await hmacFingerprint(env.IDENTITY_HMAC_SECRET, "token", token);
    env.DB.run("UPDATE identity_credential_fingerprint SET fingerprint = ? WHERE user_id = '10001'", fingerprint);
    return env;
  }

  async function call(env, { query = "", body, identity = "" } = {}) {
    const request = new Request("https://edge.test/api/v1/bug-reports" + query, {
      method: body ? "POST" : "GET",
      headers: identity ? { "X-Canta-Token": identity } : {},
      body: body ? JSON.stringify(body) : undefined,
    });
    const response = await bugReportsRoute({ request, env });
    return { status: response.status, json: await response.json() };
  }

  it("限制五张同一反馈目录的图片，身份来自账号，断网重试只新增一条", async () => {
    const env = await setup();
    const preflight = await bugReportsRoute({ env, request: new Request("https://edge.test/api/v1/bug-reports", {
      method: "OPTIONS",
      headers: { Origin: "https://303562915.github.io", "Access-Control-Request-Method": "POST" },
    }) });
    expect(preflight.status).toBe(204);
    expect(preflight.headers.get("Access-Control-Allow-Headers")).toContain("X-Canta-Token");
    expect((await call(env, { body: report })).status).toBe(401);
    expect((await call(env, { query: "?scope=mine" })).status).toBe(401);
    for (const invalid of [
      { title: "  " }, { body: "" }, { body: "x".repeat(4001) },
      { images: [...images, folder + "a".repeat(64) + ".jpg"] },
      { images: [images[0].replace("/bug-feedback/", "/other/")] },
      { images: [images[0].replace(requestId, crypto.randomUUID())] },
    ]) {
      expect((await call(env, { body: { ...report, ...invalid }, identity: token })).status).toBe(400);
    }
    const created = await call(env, { body: { ...report, status: "fixed", user_id: "999" }, identity: token });
    expect(created.status).toBe(201);
    expect(created.json.item).toMatchObject({ status: "pending", images, id: "1", replies: [] });
    expect(created.json.item).not.toHaveProperty("user_id");
    const repeated = await call(env, { body: report, identity: token });
    expect(repeated).toEqual({ status: 200, json: created.json });
    expect((await call(env, { body: { ...report, body: "编辑后的正文" }, identity: token })).status).toBe(409);
    expect(env.DB.get("SELECT count(*) AS n FROM bug_reports").n).toBe(1);
  });

  it("按账号和状态分页，管理员可更新状态并防止过时操作覆盖新状态", async () => {
    const env = await setup();
    const { json: { item } } = await call(env, { body: report, identity: token });
    env.DB.run(
      "INSERT INTO bug_reports(user_id, request_id, title, body, images, created_at, updated_at) VALUES (?, ?, ?, ?, ?, ?, ?)",
      "10002", crypto.randomUUID(), "另一个问题", "详情", "[]", S24, S24,
    );
    const firstPage = await call(env, { query: "?scope=all&limit=1" });
    expect(firstPage.json.nextBefore).toBe("2");
    expect((await call(env, { query: "?before=2" })).json).toEqual({ items: [item], nextBefore: null });
    expect((await call(env, { query: "?scope=mine", identity: token })).json.items).toEqual([item]);
    expect((await call(env, { query: "?scope=fixed" })).json.items).toEqual([]);
    const reader = "fixture-readonly-1234567";
    const editor = "fixture-content-1234567";
    seedCredential(env, reader, "readonly");
    seedCredential(env, editor, "content");
    const list = await authed(env, "bug-reports-list", { status: "pending", q: "50%" }, reader);
    expect(list.json).toMatchObject({ total: 1, items: [{ id: item.id, user_id: "10001", images }] });
    const change = { id: item.id, status: "accepted", expected_status: "pending" };
    expect((await authed(env, "bug-report-status", change, reader)).status).toBe(403);
    expect((await authed(env, "bug-report-status", change, editor)).json.item.status).toBe("accepted");
    expect((await authed(env, "bug-report-status", { ...change, status: "rejected" }, editor)).status).toBe(409);
    expect((await call(env, { query: "?scope=fixed" })).json.items).toEqual([]);
    const fixed = { ...change, status: "fixed", expected_status: "accepted" };
    expect((await authed(env, "bug-report-status", fixed, editor)).status).toBe(200);
    expect((await call(env, { query: "?scope=fixed" })).json.items).toMatchObject([{ id: item.id, status: "fixed" }]);
    expect((await authed(env, "bug-report-detail", { id: item.id }, reader)).json.status).toBe("fixed");
    expect(env.DB.get("SELECT count(*) AS n FROM admin_audit_events WHERE action = 'bug-report-status'").n).toBe(2);
  });

  it("软删除从客户端隐藏，后台可筛选和恢复，删除期间禁止改状态", async () => {
    const env = await setup();
    const { json: { item } } = await call(env, { body: report, identity: token });
    const reader = "fixture-readonly-delete-123";
    const editor = "fixture-content-delete-123";
    seedCredential(env, reader, "readonly");
    seedCredential(env, editor, "content");

    expect((await authed(env, "bug-report-status", {
      id: item.id, status: "accepted", expected_status: "pending",
    }, editor)).status).toBe(200);
    expect((await authed(env, "bug-report-status", {
      id: item.id, status: "fixed", expected_status: "accepted",
    }, editor)).status).toBe(200);

    expect((await authed(env, "bug-report-soft-delete", { id: item.id }, reader)).status).toBe(403);
    const deleted = await authed(env, "bug-report-soft-delete", { id: item.id }, editor);
    expect(deleted.status).toBe(200);
    expect(deleted.json.item.deleted_at).toBeTruthy();

    expect((await call(env, { query: "?scope=all" })).json.items).toEqual([]);
    expect((await call(env, { query: "?scope=fixed" })).json.items).toEqual([]);
    expect((await call(env, { query: "?scope=mine", identity: token })).json.items).toEqual([]);

    expect((await authed(env, "bug-reports-list", {}, reader)).json.total).toBe(0);
    const deletedList = await authed(env, "bug-reports-list", { deleted: "deleted" }, reader);
    expect(deletedList.json).toMatchObject({ total: 1, items: [{ id: item.id, deleted_at: deleted.json.item.deleted_at }] });
    expect((await authed(env, "bug-reports-list", { deleted: "all" }, reader)).json.total).toBe(1);
    expect((await authed(env, "bug-reports-list", { deleted: "bad" }, reader)).json.error).toBe("invalid_deleted_scope");

    const statusWhileDeleted = await authed(env, "bug-report-status", {
      id: item.id, status: "rejected", expected_status: "fixed",
    }, editor);
    expect(statusWhileDeleted.status).toBe(409);
    expect(statusWhileDeleted.json.error).toBe("report_deleted");

    expect((await authed(env, "bug-report-restore", { id: item.id }, reader)).status).toBe(403);
    expect((await authed(env, "bug-report-permanent-delete", { id: item.id }, reader)).status).toBe(403);
    expect((await authed(env, "bug-report-permanent-delete", { id: item.id }, editor)).status).toBe(403);
    expect((await authed(env, "bug-report-restore", { id: item.id }, editor)).status).toBe(200);

    expect((await call(env, { query: "?scope=all" })).json.items).toEqual([]);
    expect((await call(env, { query: "?scope=fixed" })).json.items).toMatchObject([{ id: item.id }]);
    expect((await call(env, { query: "?scope=mine", identity: token })).json.items).toMatchObject([{ id: item.id }]);
    expect((await authed(env, "bug-reports-list", {}, reader)).json.total).toBe(1);
    expect((await authed(env, "bug-reports-list", { deleted: "deleted" }, reader)).json.total).toBe(0);

    expect(env.DB.get("SELECT count(*) AS n FROM admin_audit_events WHERE action = 'bug-report-soft-delete'").n).toBe(1);
    expect(env.DB.get("SELECT count(*) AS n FROM admin_audit_events WHERE action = 'bug-report-restore'").n).toBe(1);
  });

  it("后台可回复反馈并通知邮箱，反馈人可继续留言", async () => {
    const sent = [];
    const env = await setup({ sendMail: async (_env, mail) => { sent.push(mail); } });
    env.DB.run("INSERT INTO user_emails (user_id, email, updated_at) VALUES (?, ?, ?)", "10001", "owner@example.com", S24);
    const { json: { item } } = await call(env, { body: report, identity: token });
    const editor = "fixture-content-reply-123";
    const reader = "fixture-readonly-reply-123";
    seedCredential(env, editor, "content");
    seedCredential(env, reader, "readonly");

    expect((await authed(env, "bug-report-reply", { id: item.id, body: "已定位" }, reader)).status).toBe(403);
    const adminReply = await authed(env, "bug-report-reply", { id: item.id, body: "已定位，正在修复" }, editor);
    expect(adminReply.status).toBe(200);
    expect(adminReply.json.reply).toMatchObject({ authorType: "admin", body: "已定位，正在修复" });
    expect(sent).toHaveLength(1);
    expect(sent[0].to).toBe("owner@example.com");
    expect(sent[0].subject).toContain("电池页面");

    const userReply = await call(env, { body: { action: "reply", reportId: item.id, body: "补充：只在下拉后出现" }, identity: token });
    expect(userReply.status).toBe(201);
    expect(userReply.json.reply).toMatchObject({ authorType: "user", body: "补充：只在下拉后出现" });

    const detail = await authed(env, "bug-report-detail", { id: item.id }, reader);
    expect(detail.json.replies).toMatchObject([
      { authorType: "admin", body: "已定位，正在修复" },
      { authorType: "user", body: "补充：只在下拉后出现" },
    ]);
    const listed = await call(env, { query: "?scope=mine", identity: token });
    expect(listed.json.items[0].replies).toHaveLength(2);
  });

  it("永久删除成功后删除全部截图和 D1 记录", async () => {
    const calls = [];
    const env = await setup({
      IMAGE_BED_FETCH: async (url, init) => {
        calls.push({ url, init });
        return new Response(JSON.stringify({ code: 0, msg: "ok" }), {
          status: 200,
          headers: { "Content-Type": "application/json" },
        });
      },
    });
    const { json: { item } } = await call(env, { body: report, identity: token });
    const editor = "fixture-content-permanent-1";
    const system = "fixture-system-permanent-1";
    seedCredential(env, editor, "content");
    seedCredential(env, system, "system");
    expect((await authed(env, "bug-report-soft-delete", { id: item.id }, editor)).status).toBe(200);

    const result = await authed(env, "bug-report-permanent-delete", { id: item.id }, system);
    expect(result).toMatchObject({ status: 200, json: { ok: true, deleted: true } });
    expect(calls).toHaveLength(images.length);

    const imagePrefix = "https://cloudflare-imgbed-erh.pages.dev/file/";
    const expectedIds = images.map((url) => url.slice(imagePrefix.length)).sort();
    const requestedIds = calls.map(({ url }) => new URL(url).searchParams.get("id")).sort();
    expect(requestedIds).toEqual(expectedIds);
    for (const { url, init } of calls) {
      const endpoint = new URL(url);
      expect(endpoint.origin + endpoint.pathname).toBe("https://cloudflare-imgbed-erh.pages.dev/api/delete");
      expect(init.method).toBe("DELETE");
      expect(init.headers.Authorization).toMatch(/^Bearer\s+\S+$/);
      expect(init.headers["User-Agent"]).toBe("UniCanta-Bug-Report-Delete");
    }

    expect(env.DB.get("SELECT count(*) AS n FROM bug_reports").n).toBe(0);
    expect(env.DB.get("SELECT count(*) AS n FROM admin_audit_events WHERE action = 'bug-report-permanent-delete' AND result = 'ok'").n).toBe(1);
  });

  it("永久删除认领期间拒绝恢复，完成后物理删除记录", async () => {
    let markStarted;
    let releaseDelete;
    const started = new Promise((resolve) => { markStarted = resolve; });
    const gate = new Promise((resolve) => { releaseDelete = resolve; });
    const env = await setup({
      IMAGE_BED_FETCH: async () => {
        markStarted();
        await gate;
        return new Response(JSON.stringify({ code: 0, msg: "ok" }), {
          status: 200,
          headers: { "Content-Type": "application/json" },
        });
      },
    });
    const { json: { item } } = await call(env, { body: report, identity: token });
    const editor = "fixture-content-delete-race-1";
    const system = "fixture-system-delete-race-1";
    seedCredential(env, editor, "content");
    seedCredential(env, system, "system");
    expect((await authed(env, "bug-report-soft-delete", { id: item.id }, editor)).status).toBe(200);

    const deletion = authed(env, "bug-report-permanent-delete", { id: item.id }, system);
    await started;
    expect(env.DB.get(
      "SELECT permanent_deleting_at AS at FROM bug_reports WHERE id = ?",
      Number(item.id),
    ).at).toBeTruthy();

    const blockedRestore = await authed(env, "bug-report-restore", { id: item.id }, editor);
    expect(blockedRestore.status).toBe(409);
    expect(blockedRestore.json.error).toBe("delete_in_progress");
    releaseDelete();

    expect(await deletion).toMatchObject({ status: 200, json: { ok: true, deleted: true } });
    expect(env.DB.get("SELECT count(*) AS n FROM bug_reports").n).toBe(0);
  });

  it("图床删除通知失败时保留反馈记录供重试", async () => {
    const failures = [
      async () => new Response("failed", { status: 500 }),
      async () => new Response(JSON.stringify({ code: 1, msg: "failed" }), {
        status: 200, headers: { "Content-Type": "application/json" },
      }),
      async () => { throw new Error("network_down"); },
    ];

    for (const [index, fetchImpl] of failures.entries()) {
      const env = await setup({ IMAGE_BED_FETCH: fetchImpl });
      const { json: { item } } = await call(env, { body: report, identity: token });
      const editor = `fixture-content-failure-${index}`;
      const system = `fixture-system-failure-${index}`;
      seedCredential(env, editor, "content");
      seedCredential(env, system, "system");
      expect((await authed(env, "bug-report-soft-delete", { id: item.id }, editor)).status).toBe(200);

      const result = await authed(env, "bug-report-permanent-delete", { id: item.id }, system);
      expect(result.status).toBe(502);
      expect(result.json.error).toBe("image_delete_failed");
      expect(env.DB.get("SELECT count(*) AS n FROM bug_reports WHERE id = ? AND deleted_at IS NOT NULL", Number(item.id)).n).toBe(1);
      expect(env.DB.get(
        "SELECT permanent_deleting_at AS at FROM bug_reports WHERE id = ?",
        Number(item.id),
      ).at).toBeNull();
      expect(env.DB.get(
        "SELECT count(*) AS n FROM admin_audit_events WHERE action = 'bug-report-permanent-delete' AND result = 'failed' AND reason = 'image_delete_failed'",
      ).n).toBe(1);

      env.IMAGE_BED_FETCH = async () => new Response(JSON.stringify({ code: 0, msg: "ok" }), {
        status: 200, headers: { "Content-Type": "application/json" },
      });
      expect(await authed(env, "bug-report-permanent-delete", { id: item.id }, system))
        .toMatchObject({ status: 200, json: { ok: true, deleted: true } });
      expect(env.DB.get("SELECT count(*) AS n FROM bug_reports").n).toBe(0);
    }
  });
});

describe("admin management — 内容、分享方案与群聊", () => {
  it("评论隐藏/恢复、分享方案审核与群聊成员/消息操作闭环", async () => {
    const env = makeEnv();
    seedUser(env);
    env.DB.run(
      `INSERT INTO comments (id, kind, target, author, author_id, body, created_at, origin)
       VALUES ('9001', 'plan', '1', 'Alice', '10001', 'hello world', ?, 'local')`, S,
    );
    const listed = await authed(env, "content-list", { domain: "comments", q: "hello" });
    expect(listed.status).toBe(200);
    expect(listed.json.items[0].id).toBe("9001");
    expect((await authed(env, "content-moderate", { domain: "comments", id: "9001", hidden: true, reason: "test" })).status).toBe(200);
    expect(env.DB.get("SELECT deleted_at FROM comments WHERE id = '9001'").deleted_at).toBeTruthy();
    expect((await authed(env, "content-moderate", { domain: "comments", id: "9001", hidden: false, reason: "ok" })).status).toBe(200);

    env.DB.run(
      `INSERT INTO shared_plans (id, title, summary, apps_json, author, author_id, created_at, updated_at, origin)
       VALUES ('9201', 'SP', 'sum', '[{"package":"com.x"}]', 'Alice', '10001', ?, ?, 'local')`, S, S,
    );
    env.DB.run(
      `INSERT INTO shared_plan_comments (id, plan_id, author_id, author, body, created_at, hidden)
       VALUES ('9301', '9201', '10001', 'Alice', 'nice', ?, 0)`, S,
    );
    expect((await authed(env, "shared-plan-moderate", { id: "9201", hidden: true, reason: "test" })).status).toBe(200);
    const plans = await authed(env, "shared-plans", { status: "hidden" });
    expect(plans.status).toBe(200);
    expect(plans.json.items[0].hidden).toBe(true);
    expect((await authed(env, "shared-plan-comment-moderate", { id: "9301", hidden: true, reason: "test" })).status).toBe(200);
    expect(env.DB.get("SELECT hidden FROM shared_plan_comments WHERE id = '9301'").hidden).toBe(1);

    env.DB.run(
      `INSERT INTO conversations (id, kind, title, created_by, created_at, last_message_at, announcement, invite_code, intro, allow_image, avatar)
       VALUES (1, 'group', 'G', '10001', ?, ?, '', 'inv', '', 0, '')`, S, S,
    );
    env.DB.run(
      `INSERT INTO conversation_members (conversation_id, member, member_name, joined_at, last_read_at)
       VALUES (1, '10001', 'Alice', ?, ?)`, S, S,
    );
    env.DB.run(
      `INSERT INTO messages (id, conversation_id, sender, sender_name, body, created_at, removed, kind)
       VALUES (1, 1, '10001', 'Alice', 'hi', ?, 0, 'text')`, S,
    );
    expect((await authed(env, "chat-group-update", { id: 1, title: "G2", announcement: "ann", allow_image: true })).status).toBe(200);
    expect(env.DB.get("SELECT title, announcement FROM conversations WHERE id = 1")).toMatchObject({ title: "G2", announcement: "ann" });
    expect((await authed(env, "chat-message-moderate", { id: 1, removed: true, reason: "test" })).status).toBe(200);
    expect(env.DB.get("SELECT removed FROM messages WHERE id = 1").removed).toBe(1);
    const removed = await authed(env, "chat-member-remove", { conversation_id: 1, member: "10001", reason: "test" });
    expect(removed.status).toBe(200);
    expect(env.DB.get("SELECT count(*) AS n FROM conversation_members WHERE conversation_id = 1").n).toBe(0);
    const restoration = await authed(env, "chat-member-restore", { removal_id: removed.json.removal_id, reason: "ok" });
    expect(restoration.status).toBe(200);
    expect(env.DB.get("SELECT count(*) AS n FROM conversation_members WHERE conversation_id = 1").n).toBe(1);
  });
});

describe("admin management — 推荐、修正与赞助", () => {
  it("目录保存/删除、修正审核与赞助审核幂等", async () => {
    const env = makeEnv();
    seedUser(env);
    const saved = await authed(env, "recommend-catalog-save", {
      payload: { apps: [{ id: "demo", name: "Demo", category: "tools", url: "https://example.com" }] },
      note: "test",
    });
    expect(saved.status).toBe(200);
    const catalog = await authed(env, "recommend-catalog", {});
    expect(catalog.json.apps.some((app) => app.id === "demo")).toBe(true);
    expect((await authed(env, "recommend-catalog-delete", { id: "demo" })).status).toBe(200);
    const history = await authed(env, "recommend-catalog-history", {});
    expect(history.status).toBe(200);
    expect(history.json.items.length).toBeGreaterThan(0);
    const first = history.json.items[history.json.items.length - 1];
    expect((await authed(env, "recommend-catalog-rollback", { version_id: first.id, note: "test rollback" })).status).toBe(200);
    const rolled = await authed(env, "recommend-catalog", {});
    expect(rolled.json.apps.some((app) => app.id === "demo")).toBe(true);

    env.DB.run(
      `INSERT INTO recommend_suggestions (id, name, url, category, summary, license, author, author_id, applied, created_at, updated_at)
       VALUES ('9401', 'App', 'https://github.com/a/b', 'tools', '', '', 'Alice', '10001', 0, ?, ?)`, S, S,
    );
    expect((await authed(env, "recommend-suggestion-review", { id: "9401", action: "approve", reason: "ok" })).status).toBe(200);
    expect(env.DB.get("SELECT applied FROM recommend_suggestions WHERE id = '9401'").applied).toBe(1);

    env.DB.run(
      `INSERT INTO description_fixes (id, pkg, body, note, author, author_id, applied, created_at, updated_at)
       VALUES ('9501', 'com.x', 'new', '', 'Alice', '10001', 0, ?, ?)`, S, S,
    );
    expect((await authed(env, "fix-review", { domain: "description", id: "9501", action: "approve", reason: "ok" })).status).toBe(200);
    expect(env.DB.get("SELECT applied FROM description_fixes WHERE id = '9501'").applied).toBe(1);

    env.DB.run(
      `INSERT INTO sponsor_claims (id, owner, claimed_amount, name, anonymous, created_at, status)
       VALUES ('9801', '10001', 10, 'Alice', 0, ?, 'pending')`, S,
    );
    const approved = await authed(env, "sponsor-claim-review-v2", {
      id: "9801", action: "approve", confirmed_amount: 10, payment_time: "2026-12-16T00:00:00Z", note: "ok",
    });
    expect(approved.status).toBe(200);
    expect(approved.json.status).toBe("approved");
    const entryCount = env.DB.get("SELECT count(*) AS n FROM sponsor_entries WHERE owner = '10001'").n;
    expect(entryCount).toBe(1);
    const again = await authed(env, "sponsor-claim-review-v2", {
      id: "9801", action: "approve", confirmed_amount: 10, payment_time: "2026-12-16T00:00:00Z",
    });
    expect(again.status).toBe(409);
    expect(env.DB.get("SELECT count(*) AS n FROM sponsor_entries WHERE owner = '10001'").n).toBe(1);
    expect((await authed(env, "sponsor-claim-reopen", { id: "9801", reason: "fix" })).status).toBe(200);
    expect(env.DB.get("SELECT status FROM sponsor_claims WHERE id = '9801'").status).toBe("pending");

    const entry = env.DB.get("SELECT id FROM sponsor_entries WHERE owner = '10001'");
    seedCredential(env, "sponsor-token-123456", "sponsor");
    seedCredential(env, "readonly-token-123456", "readonly");
    env.DB.run(
      `INSERT INTO sponsor_entries_snapshot (id, source_id_order, owner, name, amount_yuan, amount_exact, token_count, kind, anonymous, created_at, snapshot_generation)
       VALUES (?, ?, '10001', 'Alice', 10, 10, 0, 'money', 0, ?, 'test')`,
      entry.id, entry.id.padStart(128, "0"), S,
    );
    expect((await authed(env, "sponsor-entry-delete", { id: entry.id }, "readonly-token-123456")).status).toBe(403);
    const deleted = await authed(env, "sponsor-entry-delete", { id: entry.id }, "sponsor-token-123456");
    expect(deleted.status).toBe(200);
    expect(env.DB.get("SELECT count(*) AS n FROM sponsor_entries WHERE id = ?", entry.id).n).toBe(0);
    expect(env.DB.get("SELECT count(*) AS n FROM sponsor_entries_snapshot WHERE id = ?", entry.id).n).toBe(1);
    expect(env.DB.get("SELECT count(*) AS n FROM sponsor_hidden_overlay WHERE source_system = 'supabase' AND source_id = ?", entry.id).n).toBe(1);
    expect(env.DB.get("SELECT count(*) AS n FROM admin_audit_events WHERE action = 'sponsor-entry-delete'").n).toBe(1);
    expect(env.DB.get("SELECT before_json FROM admin_audit_events WHERE action = 'sponsor-entry-delete'").before_json).toContain('"owner":"10001"');
    expect((await authed(env, "sponsor-entry-delete", { id: entry.id }, "sponsor-token-123456")).status).toBe(404);
  });
});

describe("admin management — 机场归档与恢复", () => {
  it("软归档从用户端可见视图移除但保留原行，恢复后重新显示", async () => {
    const env = makeEnv();
    env.DB.run(
      `INSERT INTO airport_entries (id, name, kind, url, subscribe_url, summary, author, author_id, approved, detail_json, created_at, updated_at)
       VALUES ('9901', 'Archive Test', 'airport', 'https://example.com', '', '', 'admin', 'admin', 1, '{}', ?, ?)`,
      S, S,
    );
    const before = await authed(env, "airports-v2", { q: "9901" });
    expect(before.status).toBe(200);
    expect(before.json.items.some((row) => row.id === "9901")).toBe(true);
    expect((await authed(env, "airport-soft-delete", { id: "9901", reason: "test archive" })).status).toBe(200);
    expect(env.DB.get("SELECT id FROM airport_entries WHERE id = '9901'")).toBeTruthy();
    expect((await authed(env, "airports-v2", { q: "9901" })).json.items.some((row) => row.id === "9901")).toBe(false);
    const archived = await authed(env, "airports-archived", { q: "9901" });
    expect(archived.status).toBe(200);
    expect(archived.json.items[0].reason).toBe("test archive");
    expect((await authed(env, "airport-restore", { id: "9901", reason: "restore" })).status).toBe(200);
    expect((await authed(env, "airports-v2", { q: "9901" })).json.items.some((row) => row.id === "9901")).toBe(true);
  });

  it("机场评价详情同时返回评论与机场摘要", async () => {
    const env = makeEnv();
    env.DB.run(
      `INSERT INTO airport_entries (id, name, kind, url, subscribe_url, summary, author, author_id, approved, detail_json, created_at, updated_at)
       VALUES ('9901', 'Detail Test', 'airport', 'https://example.com', '', '', 'admin', 'admin', 1, '{}', ?, ?)`,
      S, S,
    );
    env.DB.run(
      `INSERT INTO comments (id, kind, target, author, author_id, device_model, system_name, body, created_at, deleted_at, origin)
       VALUES ('9911', 'airport', '9901', 'Bob', '10002', 'Pixel', 'Android', 'nice airport', ?, NULL, 'local')`,
      S,
    );
    const detail = await authed(env, "airport-comment-detail", { id: "edge:9911" });
    expect(detail.status).toBe(200);
    expect(detail.json).toMatchObject({
      id: "edge:9911", source: "edge", airport_id: "9901", body: "nice airport", visibility: "visible",
      airport: { id: "9901", name: "Detail Test", source: "local" },
    });
  });
});

describe("admin management — 积分、HyperOS、诊断与工具", () => {
  it("积分调整幂等、码导入/作废与脱敏；HyperOS 隐藏读路径；诊断备注与导出", async () => {
    const env = makeEnv();
    seedUser(env);
    env.DB.run(
      `INSERT INTO point_offers (title, detail, price, stock, kind, deliverable, seller, seller_id, active, sold, created_at, updated_at)
       VALUES ('Offer', '', 10, 0, 'other', '', 'S', '10001', 1, 0, ?, ?)`, S, S,
    );
    const imported = await authed(env, "points-codes-import", { offer_id: 1, codes: ["CODE-1", "CODE-2"], reason: "stock" });
    expect(imported.status).toBe(200);
    expect(imported.json.inserted).toBe(2);
    const codes = await authed(env, "points-codes", {});
    expect(codes.status).toBe(200);
    expect(codes.text).not.toContain("CODE-1");
    expect(codes.text).not.toContain("CODE-2");
    const firstCode = codes.json.items[0];
    expect((await authed(env, "points-codes-void", { id: firstCode.id, reason: "bad" })).status).toBe(200);

    const adjust = await authed(env, "points-adjust", { user_id: "10001", delta: 50, reason: "grant", idempotency_key: "k1" });
    expect(adjust.status).toBe(200);
    const duplicate = await authed(env, "points-adjust", { user_id: "10001", delta: 50, reason: "grant", idempotency_key: "k1" });
    expect(duplicate.status).toBe(200);
    expect(duplicate.json.duplicate).toBe(true);
    expect(env.DB.get("SELECT coalesce(sum(delta),0) AS n FROM points_ledger WHERE user_id = '10001'").n).toBe(50);
    expect((await authed(env, "points-adjust", { user_id: "10001", delta: -1000, reason: "too much", idempotency_key: "k2" })).status).toBe(400);

    env.DB.run(
      `INSERT INTO hyperos_reviews (target_type, target_key, target_name, rating, body, author_id, author_name, device_model, system_name, created_at, updated_at)
       VALUES ('device', 'houji', 'Mi', 5, 'good', '10001', 'Alice', '', '', ?, ?)`, S, S,
    );
    expect((await authed(env, "hyperos-review-moderate", { id: 1, hidden: true, reason: "test" })).status).toBe(200);
    const read = await hyperosReviews(new Request("https://edge.test/api/v1/hyperos-reviews?type=device"), env);
    expect((await read.json()).items).toHaveLength(0);

    env.DB.run(
      `INSERT INTO update_reports (received_at, stage, outcome, canta_version, platform, model, rom, rom_version, sdk)
       VALUES (?, 'check', 'ok', '1', 'android', 'Pixel', '', 0, 34)`, S,
    );
    const diag = await authed(env, "diagnostics-list", { domain: "update", limit: 10, offset: 0 });
    expect(diag.status).toBe(200);
    expect(diag.json.items.length).toBe(1);
    expect((await authed(env, "diagnostics-note-save", { domain: "update", id: String(diag.json.items[0].id), status: "resolved", note: "fixed" })).status).toBe(200);

    const quality = await authed(env, "tools-quality", {});
    expect(quality.status).toBe(200);
    expect(Array.isArray(quality.json.checks)).toBe(true);

    const exported = await authed(env, "tools-export", { domain: "users", format: "json" });
    expect(exported.status).toBe(200);
    expect(exported.headers.get("content-disposition")).toContain("attachment");
    expect(exported.text).toContain("Alice");
    expect(exported.text).not.toContain("a".repeat(64));

    env.DB.run(
      `INSERT INTO community_posts (id, title, body, author, author_id, created_at, updated_at)
       VALUES ('9601', 'Hello', 'World body', 'Alice', '10001', ?, ?)`, S, S,
    );
    const contentExported = await authed(env, "tools-export", { domain: "content", format: "json", content_domain: "posts" });
    expect(contentExported.status).toBe(200);
    expect(contentExported.text).toContain("Hello");
    const contentAll = await authed(env, "tools-export", { domain: "content", format: "csv" });
    expect(contentAll.status).toBe(200);
    expect(contentAll.text).toContain("Hello");
    const diagExported = await authed(env, "tools-export", { domain: "diagnostics-summary", format: "json" });
    expect(diagExported.status).toBe(200);
    expect(diagExported.text).toContain("update");
  });
});
