// `identity-mirror.js` 的验收：镜像要么成功、要么安静地失败，绝不影响建号。
//
// 夹具一律是合成凭据（`TOKEN_A` 之类），不写任何真实 token / device_key。

import { afterEach, describe, expect, it, vi } from "vitest";
import { hmacFingerprint } from "./identity.js";
import {
  MIRROR_ALIAS_SOURCE,
  mirrorIdentityToSupabase,
} from "./identity-mirror.js";

const HMAC_SECRET = "fixture-identity-hmac-secret-at-least-32-chars";
const SERVICE_KEY = "fixture-supabase-service-key";
const RPC_URL = "https://supabase.test/rest/v1/rpc/";
const TOKEN_A = "0123456789abcdef0123456789abcdef";
const DEVICE_KEY = "fixture-device-key-hash-value";
const SUPABASE_ID = 10042;

function envOf(db, extra = {}) {
  return {
    DB: db,
    IDENTITY_HMAC_SECRET: HMAC_SECRET,
    SUPABASE_RPC_URL: RPC_URL,
    SUPABASE_SERVICE_KEY: SERVICE_KEY,
    ...extra,
  };
}

/** 只认镜像这一步用到的两条 SQL：查本地 principal、写 alias。 */
class MirrorD1 {
  /** token 指纹 -> D1 里的 user_id（文本）。 */
  locals = new Map();
  /** 指纹 -> alias 行，模拟 `ON CONFLICT(fingerprint) DO NOTHING`。 */
  aliases = new Map();
  statements = [];
  aliasTableMissing = false;

  prepare(sql) {
    const db = this;
    let args = [];
    const statement = {
      bind(...values) {
        args = values;
        return statement;
      },
      async first() {
        db.statements.push({ sql, args });
        if (sql.includes("identity_principal_alias")) throw new Error("no such table: identity_principal_alias");
        const userId = db.locals.get(args[0]);
        return userId === undefined ? null : { user_id: userId };
      },
      async run() {
        db.statements.push({ sql, args });
        if (db.aliasTableMissing) throw new Error("no such table: identity_principal_alias");
        if (sql.includes("INSERT INTO identity_principal_alias")) {
          const [fingerprint, realUserId, source, at] = args;
          if (!db.aliases.has(fingerprint)) db.aliases.set(fingerprint, { real_user_id: realUserId, source, at });
        }
        return { success: true, meta: { changes: 1 } };
      },
    };
    return statement;
  }
}

/** 打桩 fetch：记录每次调用的 url / init / body，回什么由 handler 决定。 */
function stubFetch(handler) {
  const calls = [];
  const stub = async (url, init) => {
    calls.push({ url, init, body: init?.body });
    return handler(url, init);
  };
  stub.calls = calls;
  return stub;
}

const okResponse = (payload) =>
  new Response(JSON.stringify(payload), { status: 200, headers: { "Content-Type": "application/json" } });

/** 永不成功、只等 abort 的 fetch：用来验证超时，不用真的等 2 秒（靠注入的 timeoutMs）。 */
const hangingFetch = (_url, init) =>
  new Promise((_resolve, reject) => {
    init.signal.addEventListener("abort", () => reject(new Error("aborted")));
  });

afterEach(() => {
  vi.restoreAllMocks();
});

describe("mirrorIdentityToSupabase", () => {
  it("skips without sending anything when the Supabase env is absent", async () => {
    const db = new MirrorD1();
    const fetchImpl = stubFetch(() => okResponse({ id: SUPABASE_ID }));

    for (const extra of [
      { SUPABASE_RPC_URL: undefined, SUPABASE_SERVICE_KEY: undefined },
      { SUPABASE_RPC_URL: undefined, SUPABASE_SERVICE_KEY: SERVICE_KEY },
      { SUPABASE_RPC_URL: RPC_URL, SUPABASE_SERVICE_KEY: "" },
    ]) {
      const result = await mirrorIdentityToSupabase(envOf(db, extra), TOKEN_A, DEVICE_KEY, { fetchImpl });
      expect(result).toEqual({ skipped: "not_configured" });
    }
    expect(fetchImpl.calls).toHaveLength(0);
    expect(db.statements).toHaveLength(0);
  });

  it("reports a 402 as ok:false and never throws", async () => {
    const db = new MirrorD1();
    const fetchImpl = stubFetch(() => new Response("payment required", { status: 402 }));

    await expect(
      mirrorIdentityToSupabase(envOf(db), TOKEN_A, DEVICE_KEY, { fetchImpl }),
    ).resolves.toEqual({ ok: false, reason: "http_402" });
    expect(fetchImpl.calls).toHaveLength(1);
    expect(db.aliases.size).toBe(0);
  });

  it("gives up at the timeout without throwing, and never waits the full 2 s in tests", async () => {
    const db = new MirrorD1();
    const started = Date.now();
    // 注入 20 ms 的预算：走的是同一条 AbortController 路径，不必真的等 2 s。
    const result = await mirrorIdentityToSupabase(envOf(db), TOKEN_A, DEVICE_KEY, {
      fetchImpl: hangingFetch,
      timeoutMs: 20,
    });
    expect(result).toEqual({ ok: false, reason: "timeout" });
    expect(Date.now() - started).toBeLessThan(1_000);
    expect(db.aliases.size).toBe(0);
  });

  it("mirrors nothing it cannot parse or reach", async () => {
    const db = new MirrorD1();
    const notJson = stubFetch(() => new Response("<html>", { status: 200 }));
    expect(await mirrorIdentityToSupabase(envOf(db), TOKEN_A, DEVICE_KEY, { fetchImpl: notJson })).toEqual({
      ok: false,
      reason: "malformed",
    });

    const noId = stubFetch(() => okResponse({ token: "x", name: "" }));
    expect(await mirrorIdentityToSupabase(envOf(db), TOKEN_A, DEVICE_KEY, { fetchImpl: noId })).toEqual({
      ok: false,
      reason: "malformed",
    });

    const unreachable = stubFetch(() => {
      throw new Error("offline");
    });
    expect(await mirrorIdentityToSupabase(envOf(db), TOKEN_A, DEVICE_KEY, { fetchImpl: unreachable })).toEqual({
      ok: false,
      reason: "unreachable",
    });
  });

  it("returns the id Supabase answered and records the alias when the two ids diverge", async () => {
    const db = new MirrorD1();
    const fingerprint = await hmacFingerprint(HMAC_SECRET, "token", TOKEN_A);
    // D1 这边是派生影子 id；Supabase 那边是真实 canta_users.id —— 正是要在 alias 里对齐的情形。
    db.locals.set(fingerprint, "9143726501");

    const fetchImpl = stubFetch(() => okResponse({ token: TOKEN_A, id: SUPABASE_ID, name: "" }));
    const result = await mirrorIdentityToSupabase(envOf(db), TOKEN_A, DEVICE_KEY, { fetchImpl });

    expect(result).toEqual({ ok: true, supabaseUserId: String(SUPABASE_ID) });
    expect(db.aliases.get(fingerprint)).toMatchObject({
      real_user_id: SUPABASE_ID,
      source: MIRROR_ALIAS_SOURCE,
    });
    expect(db.aliases.get(fingerprint).at).toBeGreaterThan(0);
  });

  it("does not write an alias when both sides already agree", async () => {
    const db = new MirrorD1();
    db.locals.set(await hmacFingerprint(HMAC_SECRET, "token", TOKEN_A), String(SUPABASE_ID));

    const fetchImpl = stubFetch(() => okResponse({ id: SUPABASE_ID }));
    const result = await mirrorIdentityToSupabase(envOf(db), TOKEN_A, DEVICE_KEY, { fetchImpl });

    expect(result.ok).toBe(true);
    expect(db.aliases.size).toBe(0);
  });

  it("keeps the success answer when the alias table is missing (0008 not applied)", async () => {
    const db = new MirrorD1();
    db.aliasTableMissing = true;
    db.locals.set(await hmacFingerprint(HMAC_SECRET, "token", TOKEN_A), "9143726501");

    const fetchImpl = stubFetch(() => okResponse({ id: SUPABASE_ID }));
    await expect(
      mirrorIdentityToSupabase(envOf(db), TOKEN_A, DEVICE_KEY, { fetchImpl }),
    ).resolves.toEqual({ ok: true, supabaseUserId: String(SUPABASE_ID) });
  });

  it("sends the token in the body but never returns it, and never logs it", async () => {
    const warn = vi.spyOn(console, "warn").mockImplementation(() => {});
    const db = new MirrorD1();
    db.locals.set(await hmacFingerprint(HMAC_SECRET, "token", TOKEN_A), "9143726501");

    // 成功分支：Supabase 会把 token 原样回显（线上那一版就带 'token' 键），返回对象里不能有。
    const echo = stubFetch(() => okResponse({ token: TOKEN_A, id: SUPABASE_ID, name: "" }));
    const success = await mirrorIdentityToSupabase(envOf(db), TOKEN_A, DEVICE_KEY, { fetchImpl: echo });
    expect(echo.calls[0].url).toBe(`${RPC_URL}identity_bind`);
    expect(JSON.parse(echo.calls[0].body)).toEqual({ p_token: TOKEN_A, p_device_key: DEVICE_KEY });
    expect(JSON.stringify(success)).not.toContain(TOKEN_A);
    expect(warn).not.toHaveBeenCalled();

    // 失败分支：warn 是别人的事（identity.js 只写 reason），但即便调用也不许带 token。
    const failing = stubFetch(() => new Response("", { status: 402 }));
    await mirrorIdentityToSupabase(envOf(db), TOKEN_A, DEVICE_KEY, { fetchImpl: failing });
    for (const call of warn.mock.calls) expect(JSON.stringify(call)).not.toContain(TOKEN_A);
    expect(failing.calls[0].url).not.toContain(TOKEN_A);
  });
});

// ---------------------------------------------------------------------------------------------
// 接到公开口上：只在成功回号之后镜像一次，响应一字不变；内部口不镜像。
// ---------------------------------------------------------------------------------------------

class BindD1 {
  principals = new Map();
  fingerprints = new Map();
  aliases = new Map();
  throttle = new Map();
  statements = [];

  prepare(sql) {
    const db = this;
    let args = [];
    const statement = {
      bind(...values) {
        args = values;
        return statement;
      },
      async first() {
        db.statements.push({ sql, args });
        if (sql.includes("write_throttle")) {
          const [bucket, key, windowStart] = args;
          const id = `${bucket}\u0000${key}`;
          const previous = db.throttle.get(id);
          const count = previous && previous.window_start === windowStart ? previous.count + 1 : 1;
          db.throttle.set(id, { window_start: windowStart, count });
          return { count };
        }
        if (sql.includes("FROM identity_ban")) return null;
        if (sql.includes("identity_principal_alias")) return null;
        if (sql.includes("SELECT user_id FROM identity_credential_fingerprint")) {
          const row = db.fingerprints.get(args[0]);
          return row && row.kind === "token" ? { user_id: row.user_id } : null;
        }
        if (sql.includes("SELECT fingerprint, user_id, kind FROM identity_credential_fingerprint")) {
          return db.fingerprints.get(args[0]) ?? null;
        }
        if (sql.includes("SELECT user_id, display_name FROM identity_principal")) {
          return db.principals.get(args[0]) ?? null;
        }
        if (sql.includes("kind = 'token' LIMIT 1")) {
          for (const row of db.fingerprints.values()) {
            if (row.user_id === args[0] && row.kind === "token") return { fingerprint: row.fingerprint };
          }
          return null;
        }
        return null;
      },
      async run() {
        db.statements.push({ sql, args });
        db.apply(sql, args);
        return { success: true, meta: { changes: 1 } };
      },
      _sql: sql,
      _args: () => args,
    };
    return statement;
  }

  async batch(statements) {
    for (const statement of statements) {
      this.statements.push({ sql: statement._sql, args: statement._args() });
      this.apply(statement._sql, statement._args());
    }
    return statements.map(() => ({ success: true }));
  }

  apply(sql, args) {
    // alias 必须先判：`INSERT INTO identity_principal_alias` 里含 `INSERT INTO identity_principal`。
    if (sql.includes("INSERT INTO identity_principal_alias")) {
      const [fingerprint, realUserId, source, at] = args;
      if (!this.aliases.has(fingerprint)) this.aliases.set(fingerprint, { real_user_id: realUserId, source, at });
      return;
    }
    if (sql.includes("INSERT INTO identity_credential_fingerprint")) {
      const [fingerprint, userId, kind, createdAt, lastSeenAt] = args;
      if (!this.fingerprints.has(fingerprint)) {
        this.fingerprints.set(fingerprint, { fingerprint, user_id: userId, kind, created_at: createdAt, last_seen_at: lastSeenAt });
      }
      return;
    }
    if (sql.includes("INSERT INTO identity_principal")) {
      const [userId, displayName, createdAt, lastSeenAt] = args;
      if (!this.principals.has(userId)) {
        this.principals.set(userId, { user_id: userId, display_name: displayName, created_at: createdAt, last_seen_at: lastSeenAt });
      }
    }
  }
}

const IP = "203.0.113.7";

function publicBindRequest(body) {
  return new Request("https://edge.test/api/v1/identity-bind", {
    method: "POST",
    headers: { "Content-Type": "application/json", "CF-Connecting-IP": IP },
    body: JSON.stringify(body),
  });
}

describe("public bind mirrors once, and only there", () => {
  it("keeps the response byte-identical and reports the token exactly once", async () => {
    const { identityBind, identityBindPublic } = await import("./identity.js");

    const bare = new BindD1();
    const without = await identityBindPublic(publicBindRequest({ token: TOKEN_A, deviceKey: DEVICE_KEY }), envOf(bare, {
      SUPABASE_RPC_URL: undefined,
      SUPABASE_SERVICE_KEY: undefined,
    }));
    const withoutText = await without.text();

    const db = new BindD1();
    const fetchImpl = stubFetch(() => okResponse({ id: SUPABASE_ID }));
    vi.spyOn(globalThis, "fetch").mockImplementation(fetchImpl);

    const mirrored = await identityBindPublic(publicBindRequest({ token: TOKEN_A, deviceKey: DEVICE_KEY }), envOf(db));
    const mirroredText = await mirrored.text();

    expect(mirrored.status).toBe(200);
    expect(mirroredText).toBe(withoutText);
    expect(fetchImpl.calls).toHaveLength(1);
    expect(JSON.parse(fetchImpl.calls[0].body).p_token).toBe(TOKEN_A);
    // 两边 id 不同（Supabase 回 10042，D1 是派生影子 id），所以 alias 必须落下来。
    const tokenFingerprint = await hmacFingerprint(HMAC_SECRET, "token", TOKEN_A);
    expect(db.aliases.get(tokenFingerprint)).toMatchObject({ real_user_id: SUPABASE_ID, source: MIRROR_ALIAS_SOURCE });

    // 内部口：同一份 env、同一个 fetch 桩，不该再发一次请求。
    const internal = await identityBind(
      new Request("https://edge.test/internal/v1/identity-bind", {
        method: "POST",
        headers: {
          "Content-Type": "application/json",
          "X-Comment-Sync-Secret": "fixture-sync-secret-with-more-than-32-characters",
        },
        body: JSON.stringify({ token: TOKEN_A }),
      }),
      { ...envOf(new BindD1()), SYNC_SECRET: "fixture-sync-secret-with-more-than-32-characters" },
    );
    expect(internal.status).toBe(200);
    expect(fetchImpl.calls).toHaveLength(1);
  });

  it("answers 200 unchanged when the mirror fails or times out", async () => {
    const { identityBindPublic } = await import("./identity.js");
    const warn = vi.spyOn(console, "warn").mockImplementation(() => {});

    for (const fetchImpl of [
      stubFetch(() => new Response("payment required", { status: 402 })),
      stubFetch(() => {
        throw new Error("offline");
      }),
    ]) {
      vi.spyOn(globalThis, "fetch").mockImplementation(fetchImpl);
      const db = new BindD1();
      const response = await identityBindPublic(publicBindRequest({ token: TOKEN_A, deviceKey: DEVICE_KEY }), envOf(db));
      expect(response.status).toBe(200);
      const body = await response.json();
      expect(body.source).toBe("cloudflare");
      expect(JSON.stringify(body)).not.toContain(TOKEN_A);
      expect(db.principals.size).toBe(1);
    }

    // 失败确实留了一行 warn，且不含 token。
    expect(warn).toHaveBeenCalledTimes(2);
    for (const call of warn.mock.calls) expect(JSON.stringify(call)).not.toContain(TOKEN_A);
  });

  it("does not mirror a rejected bind", async () => {
    const { identityBindPublic } = await import("./identity.js");
    const fetchImpl = stubFetch(() => okResponse({ id: SUPABASE_ID }));
    vi.spyOn(globalThis, "fetch").mockImplementation(fetchImpl);

    const response = await identityBindPublic(publicBindRequest({ token: "short" }), envOf(new BindD1()));
    expect(response.status).toBe(400);
    expect(fetchImpl.calls).toHaveLength(0);
  });
});
