// 账号资料写侧（edge/src/account-write.js）的套件，与其余 edge 测试一样用 vitest（CI 跑 `npm test`）。
//
// FakeD1 和 comment-write.test.js / levelfix-write.test.js 里那个同源，是「协议/状态机替身」，
// 不是 SQLite 模拟器：它只证明 Worker 的分支与参数绑定，不证明真实 D1 的 SQL 语法与约束。
// 真引擎上的那一遍在 `edge/scripts/verify-writes-sqlite.mjs`（迁移 0017 会被它整套应用）。
import { describe, expect, it } from "vitest";

import { hmacFingerprint, deriveUserId } from "./identity.js";
import { accountWrite } from "./account-write.js";

const SECRET = "fixture-identity-hmac-secret-with-more-than-32-characters";
const TOKEN = "fixture-token-0123456789";
const OTHER_TOKEN = "fixture-token-other-987654321";
const UNBOUND_TOKEN = "fixture-token-unbound-111111";
const USER_ID = "10003";
const IP = "203.0.113.7";
const SEP = "\u0000";

const FINGERPRINT = await hmacFingerprint(SECRET, "token", TOKEN);
const OTHER_FINGERPRINT = await hmacFingerprint(SECRET, "token", OTHER_TOKEN);
const UNBOUND_FINGERPRINT = await hmacFingerprint(SECRET, "token", UNBOUND_TOKEN);

function windowStartOf(now = Date.now()) {
  return Math.floor(now / 1000 / 60) * 60;
}

class FakeD1 {
  constructor({ banned = false, failDeviceMeta = false } = {}) {
    this.fingerprints = new Map();
    this.principals = new Map();
    this.profiles = new Map();
    this.bans = new Map();
    this.throttle = new Map();
    this.deviceMeta = new Map();
    this.planMarketNames = new Map();
    this.failDeviceMeta = failDeviceMeta;
    if (banned) {
      this.bans.set(USER_ID, { user_id: USER_ID, reason: "社区违规：探针", created_at: "2026-12-15T00:00:00.000Z" });
    }
  }

  prepare(sql) {
    const db = this;
    let args = [];
    return {
      _sql: sql,
      _args: () => args,
      bind(...values) {
        args = values;
        return this;
      },
      async first() {
        return db.exec(sql, args).rows[0] ?? null;
      },
      async run() {
        const result = db.exec(sql, args);
        return { success: true, meta: { changes: result.changes } };
      },
      async all() {
        return { results: db.exec(sql, args).rows };
      },
    };
  }

  async batch(statements) {
    return statements.map((statement) => {
      const result = this.exec(statement._sql, statement._args());
      return { success: true, meta: { changes: result.changes }, results: result.rows };
    });
  }

  exec(sql, args) {
    if (sql.includes("identity_device_meta")) {
      if (this.failDeviceMeta) throw new Error("no such table: identity_device_meta");
      const [userId, rom, romVersion, romBuild, ipRegion, marketName, updatedAt] = args;
      const previous = this.deviceMeta.get(userId) ?? {
        user_id: userId, rom: "", rom_version: 0, rom_build: "", ip_region: "", market_name: "", updated_at: "",
      };
      this.deviceMeta.set(userId, {
        user_id: userId,
        rom: rom !== "" ? rom : previous.rom,
        rom_version: Number(romVersion) > 0 ? Number(romVersion) : previous.rom_version,
        rom_build: romBuild !== "" ? romBuild : previous.rom_build,
        ip_region: ipRegion !== "" ? ipRegion : previous.ip_region,
        market_name: marketName !== "" ? marketName : previous.market_name,
        updated_at: updatedAt,
      });
      return { rows: [], changes: 1 };
    }
    if (sql.includes("trim(market_name)")) {
      const marketName = this.planMarketNames.get(String(args[0]).toLowerCase());
      return { rows: marketName ? [{ market_name: marketName }] : [], changes: 0 };
    }
    // 别名表必须排在 identity_principal 之前判断：`identity_principal_alias` 含同一段子串。
    if (sql.includes("identity_principal_alias")) return { rows: [], changes: 0 };

    if (sql.includes("FROM identity_ban")) {
      const row = this.bans.get(args[0]);
      return { rows: row ? [row] : [], changes: 0 };
    }

    // identity.js 的 RESOLVE_SQL：指纹（kind 必须是 token）LEFT JOIN 身份主表。
    if (sql.includes("LEFT JOIN identity_principal")) {
      const fingerprint = this.fingerprints.get(args[0]);
      if (!fingerprint || fingerprint.kind !== "token") return { rows: [], changes: 0 };
      const principal = this.principals.get(fingerprint.user_id);
      return {
        rows: [{ user_id: fingerprint.user_id, display_name: principal?.display_name ?? "" }],
        changes: 0,
      };
    }

    if (sql.includes("INSERT INTO write_throttle")) {
      const [bucket, key, windowStart] = args;
      const id = `${bucket}${SEP}${key}`;
      const previous = this.throttle.get(id);
      const count = previous && previous.window_start === Number(windowStart) ? previous.count + 1 : 1;
      this.throttle.set(id, { window_start: Number(windowStart), count });
      return { rows: [{ count }], changes: 1 };
    }

    if (sql.includes("INSERT INTO identity_credential_fingerprint")) {
      const [fingerprint, userId, createdAt, lastSeenAt] = args;
      if (this.fingerprints.has(fingerprint)) return { rows: [], changes: 0 };
      this.fingerprints.set(fingerprint, {
        fingerprint, user_id: userId, kind: "token", created_at: createdAt, last_seen_at: lastSeenAt,
      });
      return { rows: [], changes: 1 };
    }
    if (sql.includes("SELECT fingerprint FROM identity_credential_fingerprint")) {
      const row = [...this.fingerprints.values()]
        .find((entry) => entry.user_id === args[0] && entry.kind === "token");
      return { rows: row ? [{ fingerprint: row.fingerprint }] : [], changes: 0 };
    }
    if (sql.includes("SELECT fingerprint, user_id, kind FROM identity_credential_fingerprint")) {
      const row = this.fingerprints.get(args[0]);
      return { rows: row ? [row] : [], changes: 0 };
    }

    if (sql.includes("INSERT INTO identity_principal")) {
      const [userId, displayName, createdAt, lastSeenAt] = args;
      if (this.principals.has(userId)) return { rows: [], changes: 0 };
      this.principals.set(userId, {
        user_id: userId, display_name: displayName, created_at: createdAt, last_seen_at: lastSeenAt,
      });
      return { rows: [], changes: 1 };
    }
    if (sql.includes("UPDATE identity_principal SET display_name")) {
      const [displayName, lastSeenAt, userId] = args;
      const row = this.principals.get(userId);
      if (!row) return { rows: [], changes: 0 };
      row.display_name = displayName;
      row.last_seen_at = lastSeenAt;
      return { rows: [], changes: 1 };
    }
    if (sql.includes("UPDATE identity_principal SET last_seen_at")) {
      const [lastSeenAt, userId] = args;
      const row = this.principals.get(userId);
      if (!row) return { rows: [], changes: 0 };
      row.last_seen_at = lastSeenAt;
      return { rows: [], changes: 1 };
    }
    if (sql.includes("SELECT display_name FROM identity_principal")) {
      const row = this.principals.get(args[0]);
      return { rows: row ? [{ display_name: row.display_name }] : [], changes: 0 };
    }

    if (sql.includes("INSERT INTO identity_profile")) {
      const [userId, model, codename, updatedAt] = args;
      const previous = this.profiles.get(userId);
      this.profiles.set(userId, {
        user_id: userId,
        model: model !== "" ? model : (previous?.model ?? ""),
        codename: codename !== "" ? codename : (previous?.codename ?? ""),
        updated_at: updatedAt,
      });
      return { rows: [], changes: 1 };
    }

    return { rows: [], changes: 0 };
  }

  /** 已绑定的身份：指纹行 + 身份主表（与 identity-bind 落库后的状态一致）。 */
  seedIdentity({ userId = USER_ID, fingerprint = FINGERPRINT, displayName = "" } = {}) {
    this.fingerprints.set(fingerprint, {
      fingerprint, user_id: userId, kind: "token",
      created_at: "2026-12-15T00:00:00.000Z", last_seen_at: "2026-12-15T00:00:00.000Z",
    });
    this.principals.set(userId, {
      user_id: userId, display_name: displayName,
      created_at: "2026-12-15T00:00:00.000Z", last_seen_at: "2026-12-15T00:00:00.000Z",
    });
  }

  seedThrottle(bucket, key, count) {
    this.throttle.set(`${bucket}${SEP}${key}`, { window_start: windowStartOf(), count });
  }
}

function env(db, overrides = {}) {
  return { DB: db, IDENTITY_HMAC_SECRET: SECRET, ...overrides };
}

function call(db, path, {
  method = "POST", token = TOKEN, body, ip = IP, opts = {}, contentType = "application/json", header,
} = {}) {
  const headers = {};
  if (contentType !== null) headers["Content-Type"] = contentType;
  if (token !== null) headers.Authorization = `Bearer ${token}`;
  if (header !== undefined) headers["X-Canta-Token"] = header;
  if (ip !== null) headers["CF-Connecting-IP"] = ip;
  const request = new Request(`https://edge.test${path}`, {
    method,
    headers,
    body: body === undefined ? undefined : JSON.stringify(body),
  });
  return Promise.resolve(accountWrite(request, env(db, opts)));
}

const USER_LOGIN = "/api/v1/user-login";
const PROFILE_NAME = "/api/v1/profile-name";
const BAN_STATUS = "/api/v1/ban-status";

describe("user login", () => {
  it("refuses a request without a token header", async () => {
    const db = new FakeD1();
    db.seedIdentity();
    const response = await call(db, USER_LOGIN, { token: null, body: { p_token: TOKEN } });

    expect(response.status).toBe(401);
    expect(await response.json()).toEqual({ error: "identity_required" });
    expect(db.principals.get(USER_ID).display_name).toBe("");
  });

  it("refuses a short token the way the original raises 'bad token'", async () => {
    const db = new FakeD1();
    db.seedIdentity();
    const response = await call(db, USER_LOGIN, { token: "short", body: {} });

    expect(response.status).toBe(400);
    expect(await response.json()).toEqual({ error: "invalid_body", field: "token" });
  });

  it("refuses a body that is not an object and a name that is not a string", async () => {
    const db = new FakeD1();
    db.seedIdentity();
    const array = await call(db, USER_LOGIN, { body: [] });
    expect(array.status).toBe(400);
    expect(await array.json()).toEqual({ error: "invalid_body", field: "body" });

    const badName = await call(db, USER_LOGIN, { body: { p_name: 42 } });
    expect(badName.status).toBe(400);
    expect(await badName.json()).toEqual({ error: "invalid_body", field: "name" });
  });

  it("refuses a banned principal before writing anything", async () => {
    const db = new FakeD1({ banned: true });
    db.seedIdentity();
    const response = await call(db, USER_LOGIN, { body: { p_name: "新名字" } });

    expect(response.status).toBe(403);
    expect(await response.json()).toEqual({ error: "banned" });
    expect(db.principals.get(USER_ID).display_name).toBe("");
    expect(db.profiles.size).toBe(0);
  });

  it("answers 429 over the per-minute budget and writes nothing", async () => {
    const db = new FakeD1();
    db.seedIdentity();
    db.seedThrottle("user_login", `principal:${USER_ID}`, 21);
    const response = await call(db, USER_LOGIN, { body: { p_name: "新名字" } });

    expect(response.status).toBe(429);
    expect((await response.json()).error).toBe("rate_limited");
    expect(db.principals.get(USER_ID).display_name).toBe("");
  });

  it("renames, reports the device and answers the bare user id", async () => {
    const db = new FakeD1();
    db.seedIdentity();
    const response = await call(db, USER_LOGIN, {
      // p_token 故意给别人的：身份只认请求头，body 里那一串不能改到别人名字上。
      body: { p_token: OTHER_TOKEN, p_name: "  新名字  ", p_model: "Pixel 9", p_codename: "tokay" },
    });

    expect(response.status).toBe(200);
    // 裸数字：客户端按 `jsonPrimitive.longOrNull` 读。
    expect(await response.text()).toBe(USER_ID);
    expect(db.principals.get(USER_ID).display_name).toBe("新名字");
    expect(db.profiles.get(USER_ID)).toMatchObject({ model: "Pixel 9", codename: "tokay" });
    expect(db.principals.get(USER_ID).last_seen_at).toMatch(/^\d{4}-\d{2}-\d{2}T\d{2}:\d{2}:\d{2}\.\d{3}Z$/);
  });

  it("keeps the second identical rename idempotent (one row, same answer)", async () => {
    const db = new FakeD1();
    db.seedIdentity();
    const first = await call(db, USER_LOGIN, { body: { p_name: "同名", p_model: "Pixel 9", p_codename: "tokay" } });
    const second = await call(db, USER_LOGIN, { body: { p_name: "同名", p_model: "Pixel 9", p_codename: "tokay" } });

    expect(await first.text()).toBe(USER_ID);
    expect(await second.text()).toBe(USER_ID);
    expect(db.principals.get(USER_ID).display_name).toBe("同名");
    expect(db.profiles.size).toBe(1);
    expect(db.fingerprints.size).toBe(1);
  });

  it("truncates the name to 24 characters and clears it on an empty string", async () => {
    const db = new FakeD1();
    db.seedIdentity({ displayName: "旧名字" });
    await call(db, USER_LOGIN, { body: { p_name: "一二三四五六七八九十一二三四五六七八九十一二三四五" } });
    // 原函数是 `left(btrim(p_name), 24)`：25 个字符截成 24 个。
    expect(db.principals.get(USER_ID).display_name).toBe("一二三四五六七八九十一二三四五六七八九十一二三四");

    await call(db, USER_LOGIN, { body: { p_name: "" } });
    expect(db.principals.get(USER_ID).display_name).toBe("");
  });

  it("does not overwrite the device model with an empty report", async () => {
    const db = new FakeD1();
    db.seedIdentity();
    await call(db, USER_LOGIN, { body: { p_model: "Pixel 9", p_codename: "tokay" } });
    await call(db, USER_LOGIN, { body: { p_name: "只改名" } });

    expect(db.profiles.get(USER_ID)).toMatchObject({ model: "Pixel 9", codename: "tokay" });
  });

  it("syncs identity_device_meta from user_login and keeps old fields when an older client omits them", async () => {
    const db = new FakeD1();
    db.seedIdentity();
    const first = await call(db, USER_LOGIN, {
      body: {
        p_model: "SM-F9710",
        p_codename: "b5q",
        p_brand: "Samsung",
        p_rom: "oneui",
        p_rom_version: 8,
        p_rom_build: "UP1A.231005.007",
        p_market_name: "Galaxy Z Fold8",
      },
    });
    expect(first.status).toBe(200);
    expect(db.deviceMeta.get(USER_ID)).toMatchObject({
      rom: "oneui",
      rom_version: 8,
      rom_build: "UP1A.231005.007",
      market_name: "Galaxy Z Fold8",
    });

    // 旧客户端只报 model/codename：meta 里已有的 rom/版本/市场名不能被清空。
    const second = await call(db, USER_LOGIN, { body: { p_model: "SM-F9710", p_codename: "b5q" } });
    expect(second.status).toBe(200);
    expect(db.deviceMeta.get(USER_ID)).toMatchObject({
      rom: "oneui",
      rom_version: 8,
      rom_build: "UP1A.231005.007",
      market_name: "Galaxy Z Fold8",
    });
  });

  it("resolves market_name from existing D1 plans when an older client only sends the model", async () => {
    const db = new FakeD1();
    db.seedIdentity();
    db.planMarketNames.set("sm-f9710", "Galaxy Z Fold8");
    const response = await call(db, USER_LOGIN, { body: { p_model: "SM-F9710", p_codename: "b5q" } });
    expect(response.status).toBe(200);
    expect(db.deviceMeta.get(USER_ID)).toMatchObject({ market_name: "Galaxy Z Fold8" });
  });

  it("keeps login successful when 0045 identity_device_meta is not applied yet", async () => {
    const db = new FakeD1({ failDeviceMeta: true });
    db.seedIdentity();
    const response = await call(db, USER_LOGIN, {
      body: { p_model: "Pixel 9", p_rom: "hyperos", p_rom_version: 2 },
    });
    expect(response.status).toBe(200);
    expect(await response.text()).toBe(USER_ID);
  });

  it("creates the identity on first sight like the original, from the token alone", async () => {
    const db = new FakeD1();
    const response = await call(db, USER_LOGIN, { token: UNBOUND_TOKEN, body: { p_model: "Fresh Phone" } });

    expect(response.status).toBe(200);
    const derived = deriveUserId(UNBOUND_FINGERPRINT);
    expect(await response.text()).toBe(derived);
    expect(db.fingerprints.get(UNBOUND_FINGERPRINT).user_id).toBe(derived);
    expect(db.principals.get(derived).display_name).toBe("");
    expect(db.profiles.get(derived).model).toBe("Fresh Phone");
  });

  it("does not take over a token that already belongs to somebody else", async () => {
    const db = new FakeD1();
    db.seedIdentity({ userId: USER_ID, fingerprint: FINGERPRINT });
    // 派生号撞上已有身份，但那把 token 不是它的：拒绝，不合并两个人（与 bind 的 409 一致）。
    const collision = deriveUserId(OTHER_FINGERPRINT);
    db.seedIdentity({ userId: collision, fingerprint: FINGERPRINT });

    const response = await call(db, USER_LOGIN, { token: OTHER_TOKEN, body: {} });

    expect(response.status).toBe(409);
    expect(await response.json()).toEqual({ error: "identity_conflict" });
  });

  it("lets GET fall through instead of taking the path over", async () => {
    const db = new FakeD1();
    const response = await call(db, USER_LOGIN, { method: "GET" });
    expect(response).toBeNull();
  });

  it("answers 405 for an unsupported method", async () => {
    const db = new FakeD1();
    const response = await call(db, USER_LOGIN, { method: "DELETE" });
    expect(response.status).toBe(405);
  });

  it("returns null for a path it does not serve", async () => {
    const db = new FakeD1();
    expect(await call(db, "/api/v1/nope", { body: {} })).toBeNull();
  });

  it("accepts the X-Canta-Token header and the short parameter names", async () => {
    const db = new FakeD1();
    db.seedIdentity();
    const response = await call(db, USER_LOGIN, {
      token: null, header: TOKEN, body: { displayName: "短名", model: "Pixel 9" },
    });

    expect(await response.text()).toBe(USER_ID);
    expect(db.principals.get(USER_ID).display_name).toBe("短名");
    expect(db.profiles.get(USER_ID).model).toBe("Pixel 9");
  });
});

describe("profile name", () => {
  it("answers {id, name} in the shape the client parses", async () => {
    const db = new FakeD1();
    db.seedIdentity();
    const response = await call(db, PROFILE_NAME, { body: { p_token: TOKEN, p_name: " 新昵称 " } });

    expect(response.status).toBe(200);
    expect(await response.json()).toEqual({ id: Number(USER_ID), name: "新昵称" });
    expect(db.principals.get(USER_ID).display_name).toBe("新昵称");
  });

  it("requires a name and a token", async () => {
    const db = new FakeD1();
    db.seedIdentity();
    const noName = await call(db, PROFILE_NAME, { body: { p_token: TOKEN } });
    expect(noName.status).toBe(400);
    expect(await noName.json()).toEqual({ error: "invalid_body", field: "name" });

    const noToken = await call(db, PROFILE_NAME, { token: null, body: { p_name: "x" } });
    expect(noToken.status).toBe(401);
  });

  it("is idempotent and keeps the device model", async () => {
    const db = new FakeD1();
    db.seedIdentity();
    await call(db, PROFILE_NAME, { body: { p_name: "同名", p_model: "Pixel 9" } });
    const again = await call(db, PROFILE_NAME, { body: { p_name: "同名" } });

    expect(await again.json()).toEqual({ id: Number(USER_ID), name: "同名" });
    expect(db.profiles.size).toBe(1);
    expect(db.profiles.get(USER_ID).model).toBe("Pixel 9");
  });
});

describe("ban status", () => {
  it("refuses a request without a token header", async () => {
    const db = new FakeD1();
    db.seedIdentity();
    const response = await call(db, BAN_STATUS, { method: "GET", token: null });

    expect(response.status).toBe(401);
    expect(await response.json()).toEqual({ error: "identity_required" });
  });

  it("answers 503 while the HMAC secret is missing", async () => {
    const db = new FakeD1();
    db.seedIdentity();
    for (const path of [BAN_STATUS, USER_LOGIN, PROFILE_NAME]) {
      const response = await call(db, path, {
        method: path === BAN_STATUS ? "GET" : "POST",
        body: path === BAN_STATUS ? undefined : { p_name: "x" },
        opts: { IDENTITY_HMAC_SECRET: undefined },
      });
      expect(response.status).toBe(503);
      expect(await response.json()).toEqual({ error: "identity_not_configured" });
    }
  });

  it("answers {banned:false} for a phone nobody banned", async () => {
    const db = new FakeD1();
    db.seedIdentity();
    const response = await call(db, BAN_STATUS, { method: "GET" });

    expect(response.status).toBe(200);
    expect(await response.json()).toEqual({ banned: false });
  });

  it("answers the matching ban without echoing any credential", async () => {
    const db = new FakeD1({ banned: true });
    db.seedIdentity({ displayName: "被封的人" });
    const response = await call(db, BAN_STATUS, { method: "GET" });
    const json = await response.json();

    expect(response.status).toBe(200);
    expect(json).toEqual({
      banned: true,
      user_id: USER_ID,
      name: "被封的人",
      reason: "社区违规：探针",
      at: "2026-12-15T00:00:00.000Z",
    });
    // 不回 token / 指纹：客户端 `status.token.ifEmpty { token }` 会用它自己手上那个。
    expect(Object.keys(json)).not.toContain("token");
    expect(Object.keys(json)).not.toContain("device_key");
    expect(JSON.stringify(json)).not.toContain(TOKEN);
    expect(JSON.stringify(json)).not.toContain(FINGERPRINT);
  });

  it("answers {banned:false} for a token that resolves to nobody", async () => {
    const db = new FakeD1({ banned: true });
    const response = await call(db, BAN_STATUS, { method: "GET", token: UNBOUND_TOKEN });

    expect(await response.json()).toEqual({ banned: false });
  });

  it("answers 429 over the per-minute read budget", async () => {
    const db = new FakeD1();
    db.seedIdentity();
    db.seedThrottle("ban_status", `ip:${IP}`, 61);
    const response = await call(db, BAN_STATUS, { method: "GET" });

    expect(response.status).toBe(429);
    expect((await response.json()).error).toBe("rate_limited");
  });

  it("accepts the client's POST + body token, and refuses a method it truly does not support", async () => {
    // 客户端 `PlanRepository.banStatus` 现在就是 `POST` + `{"p_token":…}`（走 rpc 的形状）。
    // 这条读口必须收它，否则线上就是 405 —— 真正的「读口」语义由 GET/HEAD 那几条用例保证。
    const db = new FakeD1();
    const post = await call(db, BAN_STATUS, { method: "POST", body: { p_token: TOKEN } });
    expect(post.status).toBe(200);
    expect((await post.json()).banned).toBe(false);

    // PUT 这类没人用的方法仍然拒绝。
    const put = await call(db, BAN_STATUS, { method: "PUT" });
    expect(put.status).toBe(405);
  });
});

// ---------------------------------------------------------------------------------------------
// 0021 的指纹封禁：Supabase 的 `private.canta_bans` 可以只填 token 或 device_key，那种行
// `identity_ban`（按 user_id 记）永远命中不了，所以 `ban-status` 还要按请求里两个凭据的指纹查一次。
// ---------------------------------------------------------------------------------------------

class FingerprintBanD1 extends FakeD1 {
  /** 指纹 -> 那一行；键永远是 hmacFingerprint 的 64 位十六进制结果。 */
  fingerprintBans = new Map();

  exec(sql, args) {
    // 必须先认更长的名字：`FROM identity_ban` 是 `FROM identity_ban_fingerprint` 的前缀，
    // 父类会把指纹当 user_id 去查，永远查不到。
    if (sql.includes("identity_ban_fingerprint")) {
      const row = this.fingerprintBans.get(String(args[0]));
      return { rows: row ? [row] : [], changes: 0 };
    }
    return super.exec(sql, args);
  }

  async ban(kind, value, reason = "社区违规：探针", at = "2026-12-16T00:00:00.000Z") {
    const fingerprint = await hmacFingerprint(SECRET, kind, value);
    this.fingerprintBans.set(fingerprint, {
      kind: kind === "device_key" ? "device" : "token",
      reason,
      created_at: at,
    });
    return fingerprint;
  }
}

const DEVICE_KEY = "fixture-device-key-value";

describe("ban status with a fingerprint ban (0021)", () => {
  it("answers the ban recorded against the token fingerprint, without echoing any credential", async () => {
    const db = new FingerprintBanD1();
    db.seedIdentity({ displayName: "被封的人" });
    const fingerprint = await db.ban("token", TOKEN);

    const response = await call(db, BAN_STATUS, { method: "GET" });
    const json = await response.json();
    expect(response.status).toBe(200);
    expect(json).toEqual({
      banned: true,
      user_id: USER_ID,
      name: "被封的人",
      reason: "社区违规：探针",
      at: "2026-12-16T00:00:00.000Z",
    });
    // 隐私红线（`BANNED_REPLY`）：不回 token / device_key，连指纹也不回。
    expect(Object.keys(json)).not.toContain("token");
    expect(Object.keys(json)).not.toContain("device_key");
    const text = JSON.stringify(json);
    expect(text).not.toContain(TOKEN);
    expect(text).not.toContain(DEVICE_KEY);
    expect(text).not.toContain(fingerprint);
  });

  it("answers a device ban even though the token is brand new and resolves to nobody", async () => {
    // 这是本轮的核心：只封了设备的人换 token 重装，`identity_ban` 一个号都命中不了，
    // 只有按请求里的 device_key 指纹才能判出来。原文 `ban_status` 也不看身份。
    const db = new FingerprintBanD1();
    const deviceFingerprint = await db.ban("device_key", DEVICE_KEY, "封的是这台机器", "2026-12-16T00:00:00.000Z");

    const response = await call(db, BAN_STATUS, {
      method: "POST",
      token: UNBOUND_TOKEN,
      body: { p_token: UNBOUND_TOKEN, p_device_key: DEVICE_KEY },
    });
    const json = await response.json();
    expect(response.status).toBe(200);
    expect(json.banned).toBe(true);
    expect(json.reason).toBe("封的是这台机器");
    // 认不出身份，所以号是空串（客户端 `BanStatus.userId` 允许空）；凭据与指纹都不回。
    expect(json.user_id).toBe("");
    expect(Object.keys(json)).not.toContain("device_key");
    const text = JSON.stringify(json);
    expect(text).not.toContain(DEVICE_KEY);
    expect(text).not.toContain(UNBOUND_TOKEN);
    expect(text).not.toContain(deviceFingerprint);
  });

  it("answers {banned:false} while 0021 is not applied", async () => {
    // 漏跑一次迁移不能把这条读口变成 503：表不在就当「没被封」，与现在线上一致。
    class BanTablePendingD1 extends FakeD1 {
      exec(sql, args) {
        if (sql.includes("identity_ban_fingerprint")) throw new Error("no such table: identity_ban_fingerprint");
        return super.exec(sql, args);
      }
    }
    const db = new BanTablePendingD1();
    db.seedIdentity();
    const response = await call(db, BAN_STATUS, { method: "GET" });
    expect(response.status).toBe(200);
    expect(await response.json()).toEqual({ banned: false });
  });

  it("keeps answering the user-id ban from identity_ban", async () => {
    // 两条判断都要在：指纹那一步不命中也得继续按号判（这里一个指纹都没封）。
    const db = new FingerprintBanD1({ banned: true });
    db.seedIdentity();
    const response = await call(db, BAN_STATUS, { method: "GET" });
    expect((await response.json()).banned).toBe(true);
  });
});
