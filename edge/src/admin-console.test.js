// 边缘版管理后台（edge/src/admin-console.js + Pages 路由）的套件。
//
// 用真实 SQLite（node:sqlite，与 D1 同引擎）把 edge/migrations 全量应用一遍，这样 0069 的表、
// 各 CHECK 约束和视图都按生产形状参与测试。token 只以摘要出现；测试里断言响应不回显 token。
import { DatabaseSync } from "node:sqlite";
import { readdirSync, readFileSync } from "node:fs";
import { dirname, resolve } from "node:path";
import { fileURLToPath } from "node:url";
import { createHash } from "node:crypto";
import { describe, expect, it } from "vitest";

import { adminConsole } from "./admin-console.js";
import { onRequest as adminRoute } from "../../edge-pages/functions/api/v1/admin/[action].js";
import { splitStatements } from "../scripts/sql-statements.mjs";

const MIGRATIONS_DIR = resolve(dirname(fileURLToPath(import.meta.url)), "..", "migrations");
const ADMIN_TOKEN = "fixture-admin-token-0123456789";
const ADMIN_SHA = createHash("sha256").update(ADMIN_TOKEN, "utf8").digest("hex");
const IP = "203.0.113.9";
const STAMP27 = "2026-12-16T00:00:00.000000Z";
const STAMP24 = "2026-12-16T00:00:00.000Z";

function applyMigrations(db) {
  // 只应用 0069（本套件依赖的最后一版）；后续迁移由其他会话并行添加，形状可能变化。
  const files = readdirSync(MIGRATIONS_DIR)
    .filter((name) => name.endsWith(".sql") && (name <= "0069_admin_console.sql" || name === "0100_airport_comment_visibility.sql" || name === "0101_airport_manage_order.sql" || name === "0102_airport_approval.sql" || name === "0103_airport_admin_votes.sql" || name === "0104_airport_signup_links.sql" || name === "0105_airport_no_signup_unapproved.sql" || name === "0110_admin_management.sql"))
    .sort();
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
    applyMigrations(this.db);
  }

  prepare(sql) {
    const db = this.db;
    let bound = [];
    const statement = {
      _sql: sql,
      _bound: () => bound,
      bind(...values) {
        bound = values;
        return statement;
      },
      async first() {
        return db.prepare(sql).get(...bound) ?? null;
      },
      async all() {
        return { results: db.prepare(sql).all(...bound) };
      },
      async run() {
        const result = db.prepare(sql).run(...bound);
        return { success: true, meta: { changes: Number(result.changes) } };
      },
    };
    return statement;
  }

  async batch(statements) {
    const results = [];
    for (const statement of statements) results.push(await statement.run());
    return results;
  }

  run(sql, ...params) {
    return this.db.prepare(sql).run(...params);
  }

  get(sql, ...params) {
    return this.db.prepare(sql).get(...params) ?? null;
  }

  all(sql, ...params) {
    return this.db.prepare(sql).all(...params);
  }
}

function makeEnv(extra = {}) {
  return { DB: new SqliteD1(), ADMIN_TOKEN_SHA256: ADMIN_SHA, ...extra };
}

function makeRequest(action, { token, body = {}, ip = IP, method = "POST" } = {}) {
  const headers = { "Content-Type": "application/json", "CF-Connecting-IP": ip };
  if (token !== undefined) headers["X-Admin-Token"] = token;
  return new Request(`https://edge.test/api/v1/admin/${action}`, {
    method,
    headers,
    body: method === "GET" ? undefined : JSON.stringify(body),
  });
}

async function api(env, action, options = {}) {
  const request = makeRequest(action, options);
  const response = await adminConsole(request, env, action);
  const text = await response.text();
  return { status: response.status, json: text ? JSON.parse(text) : null, text, headers: response.headers };
}

async function authed(env, action, body = {}, extra = {}) {
  return api(env, action, { token: ADMIN_TOKEN, body, ...extra });
}

function seedUser(db, id, name = "Alice") {
  db.run(
    "INSERT INTO identity_principal (user_id, display_name, created_at, last_seen_at) VALUES (?, ?, ?, ?)",
    String(id), name, STAMP24, STAMP24,
  );
}

function seedFingerprint(db, user, fingerprint, kind) {
  db.run(
    `INSERT INTO identity_credential_fingerprint (fingerprint, user_id, kind, created_at, last_seen_at)
     VALUES (?, ?, ?, ?, ?)`,
    fingerprint, String(user), kind, STAMP24, STAMP24,
  );
}

const HEX_A = "a".repeat(64);
const HEX_B = "b".repeat(64);
const HEX_C = "c".repeat(64);

describe("admin console — 鉴权与限速", () => {
  it("拒绝缺失/错误 token，且响应不回显 token", async () => {
    const env = makeEnv();
    const missing = await api(env, "users", { body: {} });
    expect(missing.status).toBe(401);
    expect(missing.json.error).toBe("unauthorized");
    expect(missing.text).not.toContain(ADMIN_TOKEN);

    const wrong = await api(env, "users", { token: "wrong-token-123", body: {} });
    expect(wrong.status).toBe(401);
  });

  it("接受 header 与 body 两种 token 位置，check 返回 true", async () => {
    const env = makeEnv();
    expect((await api(env, "check", { token: ADMIN_TOKEN, body: {} })).json).toBe(true);
    expect((await api(env, "check", { body: { p_admin_token: ADMIN_TOKEN } })).json).toBe(true);
    expect((await api(env, "check", { body: { token: ADMIN_TOKEN } })).json).toBe(true);
  });

  it("未配置任何摘要时 fail-closed 503 admin_not_configured", async () => {
    const env = makeEnv({ ADMIN_TOKEN_SHA256: "" });
    const res = await api(env, "check", { token: ADMIN_TOKEN, body: {} });
    expect(res.status).toBe(503);
    expect(res.json.error).toBe("admin_not_configured");
  });

  it("支持 D1 admin_credential 摘要，吊销后失效", async () => {
    const env = makeEnv({ ADMIN_TOKEN_SHA256: "f".repeat(64) });
    env.DB.run("INSERT INTO admin_credential (token_sha256, label, created_at) VALUES (?, ?, ?)", ADMIN_SHA, "admin", STAMP27);
    expect((await api(env, "check", { token: ADMIN_TOKEN, body: {} })).json).toBe(true);
    env.DB.run("UPDATE admin_credential SET revoked_at = ? WHERE token_sha256 = ?", STAMP27, ADMIN_SHA);
    expect((await api(env, "check", { token: ADMIN_TOKEN, body: {} })).status).toBe(401);
  });

  it("没有 D1 时 503 service_unavailable；非 POST 405", async () => {
    expect((await api({}, "users", { token: ADMIN_TOKEN })).status).toBe(503);
    const env = makeEnv();
    const get = await api(env, "users", { method: "GET" });
    expect(get.status).toBe(405);
    expect(get.headers.get("Allow")).toBe("POST");
    expect((await api(env, "nope", { token: ADMIN_TOKEN })).status).toBe(404);
  });

  it("失败次数超过每分钟上限后 429", async () => {
    const env = makeEnv();
    let last = null;
    for (let i = 0; i < 11; i += 1) {
      last = await api(env, "check", { token: "wrong-token-123", body: {}, ip: "198.51.100.7" });
    }
    expect(last.status).toBe(429);
    expect(last.json.error).toBe("rate_limited");
  });
});

describe("admin console — 用户与封禁", () => {
  it("users 搜索名字/id 返回机型、属地与封禁标记", async () => {
    const env = makeEnv();
    seedUser(env.DB, 10001, "Alice");
    seedUser(env.DB, 10002, "Bob");
    env.DB.run("INSERT INTO identity_profile (user_id, model, codename, updated_at) VALUES (?, ?, ?, ?)", "10001", "Pixel", "pixel", STAMP27);
    env.DB.run(
      "INSERT INTO identity_device_meta (user_id, ip_region, updated_at) VALUES (?, ?, ?)",
      "10001", "CN", STAMP27,
    );
    env.DB.run("INSERT INTO identity_ban (user_id, reason, created_at) VALUES (?, ?, ?)", "10002", "广告", STAMP24);

    const byName = await authed(env, "users", { p_search: "Ali", p_limit: 50, p_offset: 0 });
    expect(byName.status).toBe(200);
    expect(byName.json).toHaveLength(1);
    expect(byName.json[0]).toMatchObject({ id: "10001", name: "Alice", model: "Pixel", ip_region: "CN", banned: false });

    const byId = await authed(env, "users", { p_search: "10002" });
    expect(byId.json[0]).toMatchObject({ id: "10002", banned: true });

    const limited = await authed(env, "users", { p_search: "", p_limit: 1 });
    expect(limited.json).toHaveLength(1);
  });

  it("user-detail 只返回指纹前缀，不返回完整指纹/token", async () => {
    const env = makeEnv();
    seedUser(env.DB, 10003, "Carol");
    env.DB.run("INSERT INTO identity_profile (user_id, model, codename, updated_at) VALUES (?, ?, ?, ?)", "10003", "Mi", "mi", STAMP27);
    env.DB.run("INSERT INTO identity_profile_extra (user_id, bio, has_avatar, updated_at) VALUES (?, ?, ?, ?)", "10003", "hello", 1, STAMP27);
    env.DB.run(
      "INSERT INTO identity_public_device (user_id, android_id, device_key_short, updated_at) VALUES (?, ?, ?, ?)",
      "10003", "android-xyz", "0123456789abcdef", STAMP27,
    );
    seedFingerprint(env.DB, 10003, HEX_A, "token");
    seedFingerprint(env.DB, 10003, HEX_B, "device_key");
    seedFingerprint(env.DB, 10003, HEX_C, "recovery");

    const res = await authed(env, "user-detail", { p_user_id: 10003 });
    expect(res.status).toBe(200);
    expect(res.json).toMatchObject({
      id: "10003", name: "Carol", model: "Mi", codename: "mi", bio: "hello",
      has_avatar: true, device_keys: ["0123456789abcdef"], groups: [], banned: false,
    });
    expect(res.json.credentials).toHaveLength(3);
    expect(res.json.credentials.find((entry) => entry.kind === "token").fingerprint_short).toBe("a".repeat(12));
    expect(res.json.credentials.find((entry) => entry.kind === "device_key").fingerprint_short).toBe("b".repeat(12));
    expect(res.json.token).toBeUndefined();
    expect(res.text).not.toContain(HEX_A);
    expect(res.text).not.toContain(ADMIN_TOKEN);

    expect((await authed(env, "user-detail", { p_user_id: 99999 })).json).toEqual({});
    expect((await authed(env, "user-detail", { p_user_id: "abc" })).status).toBe(400);
  });

  it("ban 写入用户封禁 + token/device 指纹封禁并写审计；不封 recovery", async () => {
    const env = makeEnv();
    seedUser(env.DB, 10004, "Dave");
    seedFingerprint(env.DB, 10004, HEX_A, "token");
    seedFingerprint(env.DB, 10004, HEX_B, "device_key");
    seedFingerprint(env.DB, 10004, HEX_C, "recovery");

    const res = await authed(env, "ban", { p_user_id: 10004, p_reason: "  刷屏  " });
    expect(res.status).toBe(200);
    expect(res.json).toMatchObject({ banned: true, user_id: "10004", fingerprints: 2 });

    expect(env.DB.get("SELECT reason FROM identity_ban WHERE user_id = ?", "10004")).toEqual({ reason: "刷屏" });
    const fpBans = env.DB.all("SELECT fingerprint, kind FROM identity_ban_fingerprint ORDER BY kind");
    expect(fpBans).toEqual([{ fingerprint: HEX_B, kind: "device" }, { fingerprint: HEX_A, kind: "token" }]);
    expect(env.DB.get("SELECT count(*) AS n FROM admin_audit_log WHERE action = 'ban'").n).toBe(1);

    const detail = await authed(env, "user-detail", { p_user_id: 10004 });
    expect(detail.json.banned).toBe(true);
    const missing = await authed(env, "ban", { p_user_id: 99999 });
    expect(missing.json).toEqual({ banned: false, reason: "user not found" });
  });

  it("bans 同时列出用户封禁与指纹封禁；unban 按 user/fp 删除", async () => {
    const env = makeEnv();
    seedUser(env.DB, 10005, "Eve");
    seedFingerprint(env.DB, 10005, HEX_A, "token");
    env.DB.run("INSERT INTO identity_ban (user_id, reason, created_at) VALUES (?, ?, ?)", "10005", "违规", STAMP24);
    env.DB.run("INSERT INTO identity_ban_fingerprint (fingerprint, kind, reason, created_at) VALUES (?, 'token', ?, ?)", HEX_A, "违规", STAMP24);

    const list = await authed(env, "bans", {});
    expect(list.status).toBe(200);
    expect(list.json.map((entry) => entry.id)).toEqual(expect.arrayContaining(["user:10005", `fp:${HEX_A}`]));
    expect(list.json.find((entry) => entry.id === "user:10005").name).toBe("Eve");

    const unbanUser = await authed(env, "unban", { p_ban_id: "user:10005" });
    expect(unbanUser.json).toBe(true);
    expect(env.DB.get("SELECT count(*) AS n FROM identity_ban").n).toBe(0);
    expect(env.DB.get("SELECT count(*) AS n FROM identity_ban_fingerprint").n).toBe(0);

    env.DB.run("INSERT INTO identity_ban_fingerprint (fingerprint, kind, reason, created_at) VALUES (?, 'token', ?, ?)", HEX_A, "违规", STAMP24);
    expect((await authed(env, "unban", { p_ban_id: `fp:${HEX_A}` })).json).toBe(true);
    expect((await authed(env, "unban", { p_ban_id: "bad" })).status).toBe(400);
  });
});

describe("admin console — 内容审核与统计", () => {
  function seedComments(db) {
    db.run(
      `INSERT INTO comments (id, kind, target, author, author_id, device_model, system_name, body, created_at, deleted_at, origin)
       VALUES ('101', 'plan', 'target-1', 'Alice', '10001', 'Pixel', 'Android', 'local bad comment', ?, NULL, 'local')`,
      STAMP27,
    );
    db.run(
      `INSERT INTO community_comments_shadow
         (source_system, source_id, source_id_order, source_version, source_version_order, created_at_order,
          kind, target, author, author_id, device_model, system_name, body, created_at, deleted_at)
       VALUES ('supabase', '102', ?, '1', ?, ?, 'plan', 'target-2', 'Bob', '10002', 'Mi', 'Android',
               'shadow bad comment', ?, NULL)`,
      "0".repeat(128), "0".repeat(128), STAMP27, STAMP27,
    );
  }

  it("comments 可搜索本地与影子评论，hide/restore 两套都生效", async () => {
    const env = makeEnv();
    seedComments(env.DB);

    const all = await authed(env, "content", { domain: "comments", q: "bad", limit: 50 });
    expect(all.status).toBe(200);
    expect(all.json.map((row) => row.id).sort()).toEqual(["101", "102"]);
    expect(all.json.every((row) => row.hidden === false)).toBe(true);

    // 本地评论：软删 / 恢复
    expect((await authed(env, "content-moderate", { domain: "comments", id: "101", hidden: true })).json)
      .toMatchObject({ ok: true, hidden: true });
    expect(env.DB.get("SELECT deleted_at FROM comments WHERE id = '101'").deleted_at).toBeTruthy();
    const hiddenLocal = await authed(env, "content", { domain: "comments", q: "local", limit: 50 });
    expect(hiddenLocal.json[0].hidden).toBe(true);
    await authed(env, "content-moderate", { domain: "comments", id: "101", hidden: false });
    expect(env.DB.get("SELECT deleted_at FROM comments WHERE id = '101'").deleted_at).toBeNull();

    // 影子评论：overlay 按住 / 恢复
    await authed(env, "content-moderate", { domain: "comments", id: "102", hidden: true });
    expect(env.DB.get("SELECT count(*) AS n FROM comment_hidden_overlay WHERE source_id = '102'").n).toBe(1);
    expect((await authed(env, "content", { domain: "comments", q: "shadow", limit: 50 })).json[0].hidden).toBe(true);
    await authed(env, "content-moderate", { domain: "comments", id: "102", hidden: false });
    expect(env.DB.get("SELECT count(*) AS n FROM comment_hidden_overlay").n).toBe(0);

    expect((await authed(env, "content-moderate", { domain: "comments", id: "999", hidden: true })).status).toBe(404);
    expect((await authed(env, "content", { domain: "bad", q: "" })).status).toBe(400);
  });

  it("posts / post_comments / plans 通过 content_deletions 隐藏与恢复；shared_plan_comments 用 hidden 列", async () => {
    const env = makeEnv();
    env.DB.run(
      `INSERT INTO community_posts (id, title, body, author, author_id, category, tags_json, origin, created_at, updated_at)
       VALUES ('201', 'post title', 'post body', 'Alice', '10001', '', '[]', 'local', ?, ?)`,
      STAMP27, STAMP27,
    );
    env.DB.run(
      `INSERT INTO post_comments (id, post_id, body, author, author_id, origin, created_at)
       VALUES ('301', '201', 'reply body', 'Bob', '10002', 'local', ?)`,
      STAMP27,
    );
    env.DB.run(
      `INSERT INTO plans_snapshot
         (id, source_id_order, title, note, brand, model, codename, rom, rom_version, rom_build, sdk, market_name,
          packages_json, owner, owner_name, created_at, rebooted_at, is_test, votes, comments, snapshot_generation)
       VALUES ('401', ?, 'plan title', 'plan note', 'Xiaomi', 'Mi 14', 'houji', 'HyperOS', 1, '', 34, '',
               '[]', '10001', 'Alice', ?, ?, 0, 0, 0, 'g1')`,
      "0".repeat(127) + "1", STAMP27, STAMP27,
    );
    env.DB.run(
      `INSERT INTO shared_plan_comments (id, plan_id, author_id, author, body, created_at, hidden)
       VALUES ('501', '900', '10003', 'Carol', 'shared plan comment', ?, 0)`,
      STAMP27,
    );

    for (const [domain, id] of [["posts", "201"], ["post_comments", "301"], ["plans", "401"]]) {
      const listed = await authed(env, "content", { domain, q: "", limit: 50 });
      expect(listed.status).toBe(200);
      expect(listed.json.find((row) => row.id === id)).toBeTruthy();
      await authed(env, "content-moderate", { domain, id, hidden: true });
      const afterHide = await authed(env, "content", { domain, q: "", limit: 50 });
      expect(afterHide.json.find((row) => row.id === id).hidden).toBe(true);
      await authed(env, "content-moderate", { domain, id, hidden: false });
      const afterRestore = await authed(env, "content", { domain, q: "", limit: 50 });
      expect(afterRestore.json.find((row) => row.id === id).hidden).toBe(false);
    }

    await authed(env, "content-moderate", { domain: "shared_plan_comments", id: "501", hidden: true });
    expect(env.DB.get("SELECT hidden FROM shared_plan_comments WHERE id = '501'").hidden).toBe(1);
    await authed(env, "content-moderate", { domain: "shared_plan_comments", id: "501", hidden: false });
    expect(env.DB.get("SELECT hidden FROM shared_plan_comments WHERE id = '501'").hidden).toBe(0);
    expect((await authed(env, "content-moderate", { domain: "shared_plan_comments", id: "999", hidden: true })).status).toBe(404);
  });

  it("机场评价可设为仅作者可见并恢复，列表返回可见性", async () => {
    const env = makeEnv();
    env.DB.run(
      `INSERT INTO comments (id, kind, target, author, author_id, device_model, system_name, body, created_at, deleted_at, origin)
       VALUES ('901', 'airport', '32', 'Alice', '10001', '', '', '太垃圾了', ?, NULL, 'local')`,
      STAMP27,
    );
    const listed = await authed(env, "airport-comments", { q: "太垃圾了", airport_id: "32", limit: 50 });
    expect(listed.status).toBe(200);
    expect(listed.json[0]).toMatchObject({ id: "edge:901", airport_id: "32", author: "Alice", author_only: false });

    const airports = await authed(env, "airport-review-airports", {});
    expect(airports.status).toBe(200);
    expect(airports.json.find((item) => item.id === "32").comment_count).toBeGreaterThan(0);
    const filtered = await authed(env, "airport-comments", { q: "", airport_id: "32", limit: 100 });
    expect(filtered.json.every((item) => item.airport_id === "32")).toBe(true);
    expect((await authed(env, "airport-comments", { airport_id: "99999", limit: 100 })).json).toEqual([]);
    expect((await authed(env, "airport-comments", { airport_id: "bad", limit: 100 })).status).toBe(400);

    const hidden = await authed(env, "airport-comment-visibility", { id: "edge:901", author_only: true });
    expect(hidden.json).toMatchObject({ ok: true, author_only: true });
    expect(env.DB.get("SELECT owner_id FROM airport_comment_hidden_overlay WHERE source_system = 'edge' AND source_id = '901'").owner_id).toBe("10001");
    const after = await authed(env, "airport-comments", { q: "太垃圾了", limit: 50 });
    expect(after.json[0].author_only).toBe(true);

    await authed(env, "airport-comment-visibility", { id: "edge:901", author_only: false });
    expect(env.DB.get("SELECT count(*) AS n FROM airport_comment_hidden_overlay").n).toBe(0);
    expect((await authed(env, "airport-comment-visibility", { id: "bad", author_only: true })).status).toBe(400);
  });

  it("机场管理可新增、编辑、复制并调整顺序", async () => {
    const env = makeEnv();
    env.DB.run(
      `INSERT INTO airport_entries (id, name, kind, url, subscribe_url, summary, author, author_id, approved, detail_json, created_at, updated_at)
       VALUES ('701', '原机场', 'airport', 'https://a.example', 'https://sub.example', '简介', '管理员', 'admin', 1, '{}', ?, ?)`,
      STAMP27, STAMP27,
    );
    env.DB.run(
      `INSERT INTO airport_entries_snapshot
         (id, source_id_order, name, url, summary, kind, author, author_id, created_at, approved,
          agrees, disagrees, stars, rating_count, detail_json, snapshot_generation, has_subscription)
       VALUES ('702', ?, '快照机场', '', '', 'self', '作者', '10001', ?, 1, 0, 0, 0, 0, '{}', 'g1', 0)`,
      "0".repeat(127) + "2", STAMP27,
    );

    const list = await authed(env, "airports", { q: "", limit: 100 });
    expect(list.status).toBe(200);
    expect(list.json.map((item) => item.id)).toEqual(expect.arrayContaining(["701", "702"]));

    const updateSnapshot = await authed(env, "airport-save", {
      id: "702", name: "快照机场改", kind: "self", url: "https://b.example", subscribe_url: "",
      summary: "改", author: "作者", author_id: "10001", approved: true, detail_json: "{}",
    });
    expect(updateSnapshot.json).toMatchObject({ ok: true, id: "702" });
    expect(env.DB.get("SELECT name FROM airport_entries WHERE id = '702'").name).toBe("快照机场改");

    const added = await authed(env, "airport-save", {
      name: "新机场", kind: "airport", url: "https://c.example", subscribe_url: "",
      summary: "新", author: "管理员", author_id: "admin", detail_json: "{}",
    });
    expect(added.json.ok).toBe(true);
    const newId = String(added.json.id);
    expect(env.DB.get("SELECT approved FROM airport_entries WHERE id = ?", newId).approved).toBe(1);
    expect(env.DB.get("SELECT approved FROM airport_admin_approval WHERE entry_id = ?", newId).approved).toBe(1);

    env.DB.run("INSERT INTO airport_votes (entry_id, voter, agree, created_at) VALUES ('701', 'v1', 1, ?)", STAMP27);
    env.DB.run("INSERT INTO airport_votes (entry_id, voter, agree, created_at) VALUES ('701', 'v2', 0, ?)", STAMP27);
    const withVotes = await authed(env, "airports", { q: "", limit: 100 });
    expect(withVotes.json.find((item) => item.id === "701")).toMatchObject({ agrees: 1, disagrees: 1, approved: true });

    const votesSet = await authed(env, "airport-votes-set", { id: "701", agrees: 10, disagrees: 3 });
    expect(votesSet.json).toMatchObject({ ok: true, id: "701", agrees: 10, disagrees: 3 });
    expect((await authed(env, "airports", { q: "", limit: 100 })).json.find((item) => item.id === "701"))
      .toMatchObject({ agrees: 10, disagrees: 3 });
    expect((await authed(env, "airport-votes-set", { id: "701", agrees: -1, disagrees: 3 })).status).toBe(400);

    const off = await authed(env, "airport-approve", { id: "701", approved: false });
    expect(off.json).toMatchObject({ ok: true, id: "701", approved: false });
    expect((await authed(env, "airports", { q: "", limit: 100 })).json.find((item) => item.id === "701").approved).toBe(false);
    const on = await authed(env, "airport-approve", { id: "701", approved: true });
    expect(on.json).toMatchObject({ ok: true, approved: true });
    expect((await authed(env, "airports", { q: "", limit: 100 })).json.find((item) => item.id === "701").approved).toBe(true);

    const copied = await authed(env, "airport-copy", { id: "701" });
    expect(copied.json.ok).toBe(true);
    expect(env.DB.get("SELECT name FROM airport_entries WHERE id = ?", String(copied.json.id)).name).toBe("原机场（副本）");

    const ordered = await authed(env, "airport-order", { ids: ["702", "701", newId] });
    expect(ordered.json).toMatchObject({ ok: true, count: 3 });
    const after = await authed(env, "airports", { q: "", limit: 100 });
    expect(after.json[0].id).toBe("701");
    expect((await authed(env, "airport-order", { ids: ["bad"] })).status).toBe(400);
  });

  it("stats 返回有上限的表计数并标明未覆盖项", async () => {
    const env = makeEnv();
    seedUser(env.DB, 10009, "Stat");
    const res = await authed(env, "stats", {});
    expect(res.status).toBe(200);
    expect(res.json.cap).toBe(10000);
    expect(res.json.tables.users).toBe(1);
    expect(res.json.tables.bans).toBe(0);
    expect(res.json.uncovered).toEqual([]);
  });
});

describe("admin console — Pages Function 路由转发", () => {
  it("params.action 转发到 adminConsole，并按方法/token 返回", async () => {
    const env = makeEnv();
    const get = await adminRoute({
      request: makeRequest("stats", { method: "GET" }),
      env,
      params: { action: "stats" },
    });
    expect(get.status).toBe(405);

    const noToken = await adminRoute({
      request: makeRequest("stats", { body: {} }),
      env,
      params: { action: "stats" },
    });
    expect(noToken.status).toBe(401);

    const ok = await adminRoute({
      request: makeRequest("stats", { token: ADMIN_TOKEN, body: {} }),
      env,
      params: { action: "stats" },
    });
    expect(ok.status).toBe(200);
    expect((await ok.json()).tables.users).toBe(0);
  });
});
