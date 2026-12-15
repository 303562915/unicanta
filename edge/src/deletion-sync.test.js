import { describe, expect, it } from "vitest";
import { deletionSyncWrite } from "./deletion-sync.js";
import { hmacFingerprint } from "./identity.js";

// 这个替身只验证「分支、参数绑定、返回形状」，不证明 SQL 本身 ——
// 表结构、CHECK、去重与可见性口径由 session-tasks/edge-deletion-sync-probe.mjs 用真实 SQLite
// （node:sqlite，与 D1 同引擎）跑 0001…0028 来验。

const HMAC_SECRET = "fixture-identity-hmac-secret-at-least-32-chars";
const TOKEN = "0123456789abcdef0123456789abcdef";
const OTHER_TOKEN = "fedcba9876543210fedcba9876543210";
const USER = "1755300000000001";
const OTHER_USER = "1755300000000002";
const IP = "203.0.113.7";

class FakeDeletionD1 {
  /** rows: owner -> { uninstall_json, frozen_json, is_public, updated_at, brand, rom, rom_version, model, codename } */
  constructor({ rows = new Map(), fingerprints = new Map(), banned = [], throttleCount = 1, failUpsert = false } = {}) {
    this.rows = rows;
    this.fingerprints = fingerprints;
    this.banned = new Set(banned);
    this.throttleCount = throttleCount;
    this.failUpsert = failUpsert;
    this.calls = [];
  }

  get sql() {
    return this.calls.map((call) => call.sql);
  }

  prepare(sql) {
    const db = this;
    let args = [];
    return {
      _sql: sql,
      bind(...values) {
        args = values;
        return this;
      },
      async first() {
        db.calls.push({ sql, args });
        if (sql.includes("LEFT JOIN identity_principal")) {
          const row = db.fingerprints.get(args[0]);
          if (!row || row.kind !== "token") return null;
          return { user_id: row.user_id, display_name: "" };
        }
        if (sql.includes("FROM identity_ban")) {
          return db.banned.has(args[0]) ? { user_id: args[0] } : null;
        }
        if (sql.includes("INSERT INTO write_throttle")) {
          return { count: db.throttleCount };
        }
        if (sql.includes("FROM deletion_records")) {
          const [owner, viewer] = args;
          const row = db.rows.get(owner);
          if (!row) return null;
          // 原文 `d.is_public or d.owner = coalesce(private.identity_of(p_token), '')`。
          if (Number(row.is_public) === 1 || owner === viewer) return { owner, ...row };
          return null;
        }
        return null;
      },
      async all() {
        db.calls.push({ sql, args });
        return { results: [] };
      },
      async run() {
        db.calls.push({ sql, args });
        if (sql.includes("INSERT INTO deletion_records")) {
          if (db.failUpsert) throw new Error("fixture upsert failure");
          const [owner, uninstall, frozen, isPublic, updatedAt, brand, rom, romVersion, model, codename] = args;
          db.rows.set(owner, {
            uninstall_json: uninstall,
            frozen_json: frozen,
            is_public: isPublic,
            updated_at: updatedAt,
            brand,
            rom,
            rom_version: romVersion,
            model,
            codename,
          });
        }
        return { success: true, meta: { changes: 1 } };
      },
    };
  }

  async batch() {
    return [];
  }
}

const envOf = (db, overrides = {}) => ({ DB: db, IDENTITY_HMAC_SECRET: HMAC_SECRET, ...overrides });

async function boundDb(options = {}) {
  const fingerprints = new Map([
    [await hmacFingerprint(HMAC_SECRET, "token", TOKEN), { user_id: USER, kind: "token" }],
    [await hmacFingerprint(HMAC_SECRET, "token", OTHER_TOKEN), { user_id: OTHER_USER, kind: "token" }],
  ]);
  return new FakeDeletionD1({ ...options, fingerprints });
}

function jsonRequest(path, { method = "POST", body, token, ip = IP, contentType = "application/json" } = {}) {
  const headers = {};
  if (contentType !== null) headers["Content-Type"] = contentType;
  if (token) headers.Authorization = `Bearer ${token}`;
  if (ip !== null) headers["CF-Connecting-IP"] = ip;
  return new Request(`https://edge.test${path}`, {
    method,
    headers,
    body: body === undefined ? undefined : JSON.stringify(body),
  });
}

async function send(db, path, options = {}) {
  const response = await deletionSyncWrite(jsonRequest(path, options), envOf(db, options.env));
  const text = response === null ? null : await response.text();
  let json = null;
  try { json = text && text.length ? JSON.parse(text) : null; } catch { /* 非 JSON */ }
  return { response, status: response?.status, text, json };
}

const SYNC = "/api/v1/deletion-sync";
const GET = "/api/v1/deletion-get";

const syncBody = (overrides = {}) => ({
  p_owner: USER,
  p_token: "ignored-by-the-edge",
  p_uninstall: ["com.foo", "com.bar"],
  p_frozen: ["com.baz"],
  p_is_public: true,
  p_brand: "xiaomi",
  p_rom: "hyperos",
  p_rom_version: 2,
  p_model: "2211133C",
  p_codename: "fuxi",
  ...overrides,
});

describe("deletion routing", () => {
  it("returns null for a path it does not own", async () => {
    const db = await boundDb();
    for (const path of ["/api/v1/plans", "/api/v1/deletion", "/api/v1/deletion-syncs"]) {
      expect(await deletionSyncWrite(jsonRequest(path), envOf(db))).toBeNull();
    }
    expect(db.calls).toHaveLength(0);
  });

  it("answers 405 for a method each route does not serve", async () => {
    const db = await boundDb();
    const sync = await send(db, SYNC, { method: "GET" });
    expect(sync.status).toBe(405);
    expect(sync.response.headers.get("Allow")).toBe("POST");
    const get = await send(db, GET, { method: "DELETE" });
    expect(get.status).toBe(405);
    expect(get.response.headers.get("Allow")).toBe("GET, HEAD, POST");
  });

  it("answers 503 when D1 or the identity secret is missing", async () => {
    expect((await send(await boundDb(), SYNC, { body: syncBody(), token: TOKEN, env: { DB: null } })).status).toBe(503);
    expect((await send(await boundDb(), GET, { method: "GET", env: { IDENTITY_HMAC_SECRET: "" } })).status)
      .toBe(200);
    const noSecret = await boundDb();
    expect((await deletionSyncWrite(
      jsonRequest(SYNC, { body: syncBody(), token: TOKEN }),
      { DB: noSecret, IDENTITY_HMAC_SECRET: "" },
    )).status).toBe(503);
  });
});

describe("deletion_sync write", () => {
  it("answers 401 without a resolvable identity and writes nothing", async () => {
    const db = await boundDb();
    const anonymous = await send(db, SYNC, { body: syncBody({ p_owner: "" }) });
    expect(anonymous.status).toBe(401);
    expect(db.rows.size).toBe(0);
    // 认不出的 token 同样是 401（原文那条 `canta_users` 匹配不上）。
    expect((await send(db, SYNC, { body: syncBody(), token: OTHER_TOKEN.slice(0, 8) })).status).toBe(401);
    expect(db.rows.size).toBe(0);
  });

  it("answers 415 / 400 for a body it cannot read", async () => {
    const db = await boundDb();
    expect((await send(db, SYNC, { body: syncBody(), token: TOKEN, contentType: "text/plain" })).status).toBe(415);
    expect((await send(db, SYNC, { token: TOKEN, body: undefined })).status).toBe(400);
  });

  it("writes the whole list in one statement and answers a bare true", async () => {
    const db = await boundDb();
    const result = await send(db, SYNC, { body: syncBody(), token: TOKEN });
    expect(result.status).toBe(200);
    expect(result.text).toBe("true");

    const upserts = db.calls.filter((call) => call.sql.includes("INSERT INTO deletion_records"));
    expect(upserts).toHaveLength(1);
    expect(upserts[0].sql).toContain("ON CONFLICT(owner) DO UPDATE");

    // 绑定顺序：owner 只认请求头认出的身份；`p_owner` 对得上就照样写。
    const [owner, uninstall, frozen, isPublic, updatedAt, brand, rom, romVersion, model, codename] = upserts[0].args;
    expect(owner).toBe(USER);
    expect(JSON.parse(uninstall)).toEqual(["com.foo", "com.bar"]);
    expect(JSON.parse(frozen)).toEqual(["com.baz"]);
    expect(isPublic).toBe(1);
    expect(updatedAt).toMatch(/^\d{4}-\d{2}-\d{2}T\d{2}:\d{2}:\d{2}\.\d{6}Z$/);
    expect([brand, rom, romVersion, model, codename]).toEqual(["xiaomi", "hyperos", 2, "2211133C", "fuxi"]);
  });

  it("is idempotent: reporting the same list twice leaves one row, reporting a new one replaces it", async () => {
    const db = await boundDb();
    expect((await send(db, SYNC, { body: syncBody(), token: TOKEN })).text).toBe("true");
    expect((await send(db, SYNC, { body: syncBody(), token: TOKEN })).text).toBe("true");
    expect(db.rows.size).toBe(1);
    expect(JSON.parse(db.rows.get(USER).uninstall_json)).toEqual(["com.foo", "com.bar"]);

    // 全量覆盖（原文 `on conflict do update` 把整份名单换掉），不是合并。
    expect((await send(db, SYNC, { body: syncBody({ p_uninstall: ["com.qux"], p_frozen: [] }), token: TOKEN })).text)
      .toBe("true");
    expect(db.rows.size).toBe(1);
    expect(JSON.parse(db.rows.get(USER).uninstall_json)).toEqual(["com.qux"]);
    expect(JSON.parse(db.rows.get(USER).frozen_json)).toEqual([]);
  });

  it("answers false when p_owner is not the caller and writes nothing", async () => {
    const db = await boundDb();
    const result = await send(db, SYNC, { body: syncBody({ p_owner: OTHER_USER }), token: TOKEN });
    expect(result.status).toBe(200);
    expect(result.text).toBe("false");
    expect(db.rows.size).toBe(0);
  });

  it("answers 400 for more than 2000 packages, a 201-character name, or a non-string entry", async () => {
    const db = await boundDb();
    const many = Array.from({ length: 2001 }, (_, i) => `com.foo.p${i}`);
    const tooMany = await send(db, SYNC, { body: syncBody({ p_uninstall: many }), token: TOKEN });
    expect(tooMany.status).toBe(400);
    expect(tooMany.json).toEqual({ error: "invalid_body", field: "uninstall", max: 2000 });

    const tooLong = await send(db, SYNC, { body: syncBody({ p_frozen: ["a".repeat(201)] }), token: TOKEN });
    expect(tooLong.status).toBe(400);
    expect(tooLong.json).toEqual({ error: "invalid_body", field: "frozen" });

    const wrongType = await send(db, SYNC, { body: syncBody({ p_uninstall: [1] }), token: TOKEN });
    expect(wrongType.status).toBe(400);
    expect(wrongType.json).toEqual({ error: "invalid_body", field: "uninstall" });

    expect(db.rows.size).toBe(0);
  });

  it("drops blanks and duplicates, and keeps the first occurrence's order", async () => {
    const db = await boundDb();
    await send(db, SYNC, {
      body: syncBody({ p_uninstall: ["  com.foo  ", "com.bar", "com.foo", "", "com.bar"] }),
      token: TOKEN,
    });
    expect(JSON.parse(db.rows.get(USER).uninstall_json)).toEqual(["com.foo", "com.bar"]);
  });

  it("answers 429 once the per-principal or per-IP budget is spent", async () => {
    const db = await boundDb({ throttleCount: 21 });
    const limited = await send(db, SYNC, { body: syncBody(), token: TOKEN });
    expect(limited.status).toBe(429);
    expect(limited.json.error).toBe("rate_limited");
    expect(limited.json.retryAfter).toBeGreaterThan(0);
    // 两条 key 都记：principal 与来源 IP（换 token 也绕不过 IP）。
    const keys = db.calls
      .filter((call) => call.sql.includes("INSERT INTO write_throttle"))
      .map((call) => call.args[1]);
    expect(keys).toEqual([`principal:${USER}`, `ip:${IP}`]);
    expect(db.rows.size).toBe(0);
  });

  it("answers 403 for a banned identity and 503 when the write itself fails", async () => {
    const banned = await boundDb({ banned: [USER] });
    expect((await send(banned, SYNC, { body: syncBody(), token: TOKEN })).status).toBe(403);

    const failing = await boundDb({ failUpsert: true });
    expect((await send(failing, SYNC, { body: syncBody(), token: TOKEN })).status).toBe(503);
  });
});

describe("deletion_get read", () => {
  const rowOf = (overrides = {}) => ({
    uninstall_json: JSON.stringify(["com.foo", "com.bar"]),
    frozen_json: JSON.stringify([]),
    is_public: 1,
    updated_at: "2026-12-16T00:00:00.000000Z",
    brand: "xiaomi",
    rom: "hyperos",
    rom_version: 2,
    model: "2211133C",
    codename: "fuxi",
    ...overrides,
  });

  it("returns [] for an empty owner without touching the database", async () => {
    const db = await boundDb();
    const anonymous = await send(db, GET, { method: "GET" });
    expect(anonymous.status).toBe(200);
    expect(anonymous.json).toEqual([]);
    expect(db.calls).toHaveLength(0);
    expect((await send(db, "/api/v1/deletion-get?owner=%20", { method: "GET" })).json).toEqual([]);
  });

  it("returns [] for an owner that never synced", async () => {
    const db = await boundDb();
    expect((await send(db, `${GET}?owner=${OTHER_USER}`, { method: "GET" })).json).toEqual([]);
  });

  it("serves a public record to anyone, in the PostgREST array shape", async () => {
    const db = await boundDb({ rows: new Map([[USER, rowOf()]]) });
    const result = await send(db, `${GET}?owner=${USER}`, { method: "GET" });
    expect(result.status).toBe(200);
    expect(Array.isArray(result.json)).toBe(true);
    expect(result.json).toHaveLength(1);
    expect(result.json[0]).toEqual({
      owner: USER,
      uninstall: ["com.foo", "com.bar"],
      frozen: [],
      is_public: true,
      updated_at: "2026-12-16T00:00:00.000000Z",
      brand: "xiaomi",
      rom: "hyperos",
      rom_version: 2,
      model: "2211133C",
      codename: "fuxi",
    });
  });

  it("hides a private record from others but shows it to its owner", async () => {
    const db = await boundDb({ rows: new Map([[USER, rowOf({ is_public: 0 })]]) });
    // 匿名：原文 `d.is_public or d.owner = identity_of('')` —— 前者 false，后者 '' 匹配不到。
    expect((await send(db, `${GET}?owner=${USER}`, { method: "GET" })).json).toEqual([]);
    // 别人带 token：也不是本人。
    expect((await send(db, `${GET}?owner=${USER}`, { method: "GET", token: OTHER_TOKEN })).json).toEqual([]);
    // 本人带 token：能看到。
    const own = await send(db, `${GET}?owner=${USER}`, { method: "GET", token: TOKEN });
    expect(own.json).toHaveLength(1);
    expect(own.json[0].is_public).toBe(false);
  });

  it("accepts the client's RPC body shape and ignores p_token", async () => {
    const db = await boundDb({ rows: new Map([[USER, rowOf({ is_public: 0 })]]) });
    // 客户端发的是 `{"p_owner":…,"p_token":…}`。body 里的 token 不当作凭据。
    const anonymous = await send(db, GET, { body: { p_owner: USER, p_token: TOKEN } });
    expect(anonymous.json).toEqual([]);
    // 凭据在请求头里才算。
    const authorised = await send(db, GET, { body: { p_owner: USER, p_token: "spoofed" }, token: TOKEN });
    expect(authorised.json).toHaveLength(1);
  });

  it("answers 400 for an unknown or repeated query parameter", async () => {
    const db = await boundDb();
    expect((await send(db, `${GET}?owner=1&owner=2`, { method: "GET" })).status).toBe(400);
    expect((await send(db, `${GET}?token=abc`, { method: "GET" })).status).toBe(400);
  });

  it("survives a corrupt list column instead of failing the page", async () => {
    const db = await boundDb({
      rows: new Map([[USER, rowOf({ uninstall_json: "not json", frozen_json: '{"a":1}' })]]),
    });
    const result = await send(db, `${GET}?owner=${USER}`, { method: "GET" });
    expect(result.status).toBe(200);
    expect(result.json[0].uninstall).toEqual([]);
    expect(result.json[0].frozen).toEqual([]);
  });

  it("answers 503 when the read itself fails", async () => {
    const db = await boundDb();
    const broken = {
      prepare() {
        return { bind() { return this; }, async first() { throw new Error("boom"); } };
      },
    };
    const response = await deletionSyncWrite(
      jsonRequest(`${GET}?owner=${USER}`, { method: "GET", ip: null }),
      { DB: broken, IDENTITY_HMAC_SECRET: HMAC_SECRET },
    );
    expect(response.status).toBe(503);
    expect(db.rows.size).toBe(0);
  });
});

// 0030：名单上限 200 → 2000。Supabase 原文没有条数上限，200 会让「装过 200+ 应用」的正常
// 用户点同步就 400，所以这里钉住三条边界（上限之上 / 上限 / 旧上限之上）。
describe("deletion_sync list limit (0030)", () => {
  const packages = (count) => Array.from({ length: count }, (_, i) => `com.foo.p${i}`);

  it("rejects 2001 packages and states the limit in the 400 body", async () => {
    const db = await boundDb();
    const result = await send(db, SYNC, { body: syncBody({ p_uninstall: packages(2001) }), token: TOKEN });
    expect(result.status).toBe(400);
    expect(result.json).toEqual({ error: "invalid_body", field: "uninstall", max: 2000 });
    // frozen 同一条上限、同样报上限。
    const frozen = await send(db, SYNC, { body: syncBody({ p_frozen: packages(2001) }), token: TOKEN });
    expect(frozen.status).toBe(400);
    expect(frozen.json).toEqual({ error: "invalid_body", field: "frozen", max: 2000 });
    expect(db.rows.size).toBe(0);
  });

  it("accepts exactly 2000 packages and writes the whole list", async () => {
    const db = await boundDb();
    const list = packages(2000);
    const result = await send(db, SYNC, { body: syncBody({ p_uninstall: list }), token: TOKEN });
    expect(result.status).toBe(200);
    expect(result.text).toBe("true");
    expect(JSON.parse(db.rows.get(USER).uninstall_json)).toEqual(list);
  });

  it("accepts 201 packages (above the old limit of 200)", async () => {
    const db = await boundDb();
    const list = packages(201);
    const result = await send(db, SYNC, { body: syncBody({ p_uninstall: list }), token: TOKEN });
    expect(result.status).toBe(200);
    expect(result.text).toBe("true");
    expect(JSON.parse(db.rows.get(USER).uninstall_json)).toHaveLength(201);
  });
});
