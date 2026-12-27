import { describe, expect, it } from "vitest";
import worker from "./index.js";
import {
  deriveUserId,
  hmacFingerprint,
  identityBindPublic,
  identityConfigured,
  identityResolvePublic,
  resolveIdentity,
} from "./identity.js";
import { LEGACY_RECOVERY_MAX_ROWS } from "./legacy-recovery-import.js";
import { hashSync } from "./vendor/bcryptjs.js";

const SYNC_SECRET = "fixture-sync-secret-with-more-than-32-characters";
const HMAC_SECRET = "fixture-identity-hmac-secret-at-least-32-chars";
// Synthetic credentials. Never a real token, device key or recovery code.
const TOKEN_A = "0123456789abcdef0123456789abcdef";
const TOKEN_B = "fedcba9876543210fedcba9876543210";
const TOKEN_C = "aaaabbbbccccddddeeeeffff00001111";
const DEVICE_KEY = "fixture-device-key-hash-value";
const OTHER_DEVICE_KEY = "fixture-device-key-hash-value-2";

// FakeD1 is a protocol/state-machine double, not a SQLite emulator: substring dispatch over two
// Maps. It proves orchestration, idempotency and what gets bound as SQL parameters. It proves
// nothing about SQL syntax, STRICT/CHECK enforcement or indexes — the CI workflow applies
// migrations/0005 to a real local D1 shim for that.
class FakeD1 {
  principals = new Map();
  fingerprints = new Map();
  statements = [];
  failNextBatch = false;
  deviceMeta = new Map();
  appVersions = new Map();
  planMarketNames = new Map();
  recoveryUsers = new Set();

  prepare(sql) {
    const db = this;
    let args = [];
    if (sql.includes("INSERT INTO identity_device_meta")) {
      const statement = {
        bind(...values) {
          args = values;
          return statement;
        },
        async run() {
          db.statements.push({ sql, args });
          const [userId, rom, romVersion, romBuild, ipRegion, marketName, updatedAt] = args;
          const previous = db.deviceMeta.get(userId) ?? {
            user_id: userId, rom: "", rom_version: 0, rom_build: "", ip_region: "", market_name: "", updated_at: "",
          };
          const changed = (rom !== "" && rom !== previous.rom)
            || (Number(romVersion) > 0 && Number(romVersion) !== previous.rom_version)
            || (romBuild !== "" && romBuild !== previous.rom_build)
            || (ipRegion !== "" && ipRegion !== previous.ip_region)
            || (marketName !== "" && marketName !== previous.market_name);
          if (!changed) return { success: true, meta: { changes: 0 } };
          db.deviceMeta.set(userId, {
            user_id: userId,
            rom: rom !== "" ? rom : previous.rom,
            rom_version: Number(romVersion) > 0 ? Number(romVersion) : previous.rom_version,
            rom_build: romBuild !== "" ? romBuild : previous.rom_build,
            ip_region: ipRegion !== "" ? ipRegion : previous.ip_region,
            market_name: marketName !== "" ? marketName : previous.market_name,
            updated_at: updatedAt,
          });
          return { success: true, meta: { changes: 1 } };
        },
        _sql: sql,
        _args: () => args,
      };
      return statement;
    }
    if (sql.includes("trim(market_name)")) {
      const statement = {
        bind(...values) {
          args = values;
          return statement;
        },
        async first() {
          db.statements.push({ sql, args });
          const key = String(args[0]).toLowerCase();
          const marketName = db.planMarketNames.get(key);
          return marketName ? { market_name: marketName } : null;
        },
        _sql: sql,
        _args: () => args,
      };
      return statement;
    }
    return this.prepareRest(sql);
  }

  prepareRest(sql) {
    const db = this;
    let args = [];
    return {
      bind(...values) {
        args = values;
        return this;
      },
      async first() {
        db.statements.push({ sql, args });
        if (sql.includes("LEFT JOIN identity_principal")) {
          const row = db.fingerprints.get(args[0]);
          if (!row || row.kind !== "token") return null;
          return {
            user_id: row.user_id,
            display_name: db.principals.get(row.user_id)?.display_name ?? "",
          };
        }
        if (sql.includes("kind = 'token' LIMIT 1")) {
          for (const row of db.fingerprints.values()) {
            if (row.user_id === args[0] && row.kind === "token") return { fingerprint: row.fingerprint };
          }
          return null;
        }
        if (sql.includes("SELECT 1 AS present FROM identity_credential_fingerprint")) {
          for (const row of db.fingerprints.values()) {
            if (row.user_id === args[0] && row.kind === args[1]) return { present: 1 };
          }
          return null;
        }
        if (sql.includes("SELECT 1 AS present FROM identity_recovery_code")) {
          return db.recoveryUsers.has(args[0]) ? { present: 1 } : null;
        }
        if (sql.includes("SELECT user_id, display_name, created_at FROM identity_principal")) {
          return db.principals.get(args[0]) ?? null;
        }
        if (sql.includes("SELECT fingerprint, user_id, kind FROM identity_credential_fingerprint")) {
          return db.fingerprints.get(args[0]) ?? null;
        }
        if (sql.includes("SELECT user_id, display_name FROM identity_principal")) {
          return db.principals.get(args[0]) ?? null;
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
  }

  async batch(statements) {
    if (this.failNextBatch) {
      this.failNextBatch = false;
      throw new Error("fixture D1 batch failure");
    }
    for (const statement of statements) {
      this.statements.push({ sql: statement._sql, args: statement._args() });
      this.apply(statement._sql, statement._args());
    }
    return statements.map(() => ({ success: true }));
  }

  apply(sql, args) {
    if (sql.includes("INSERT INTO identity_app_version")) {
      const [userId, appVersion, appChannel, appBuild, updatedAt] = args;
      const previous = this.appVersions.get(userId);
      const channelChanged = appChannel !== "" && previous?.app_channel !== appChannel;
      const buildChanged = appBuild !== "" && previous?.app_build !== appBuild;
      if (!previous || previous.app_version !== appVersion || channelChanged || buildChanged) {
        this.appVersions.set(userId, {
          app_version: appVersion,
          app_channel: appChannel || previous?.app_channel || "",
          app_build: appBuild || previous?.app_build || "",
          updated_at: updatedAt,
        });
      }
      return;
    }
    if (sql.includes("INSERT INTO identity_credential_fingerprint")) {
      const [fingerprint, userId, kind, createdAt, lastSeenAt] = args;
      if (!this.fingerprints.has(fingerprint)) {
        this.fingerprints.set(fingerprint, {
          fingerprint, user_id: userId, kind, created_at: createdAt, last_seen_at: lastSeenAt,
        });
      }
      return;
    }
    if (sql.includes("INSERT INTO identity_principal")) {
      const [userId, displayName, createdAt, lastSeenAt] = args;
      if (!this.principals.has(userId)) {
        this.principals.set(userId, {
          user_id: userId, display_name: displayName, created_at: createdAt, last_seen_at: lastSeenAt,
        });
      }
      return;
    }
    if (sql.includes("UPDATE identity_credential_fingerprint SET user_id")) {
      const [userId, lastSeenAt, fingerprint, previousUserId] = args;
      const row = this.fingerprints.get(fingerprint);
      if (row && row.kind === "token" && row.user_id === previousUserId) {
        row.user_id = userId;
        row.last_seen_at = lastSeenAt;
      }
      return;
    }
    if (sql.includes("UPDATE identity_credential_fingerprint")) {
      const row = this.fingerprints.get(args[1]);
      if (row) row.last_seen_at = args[0];
      return;
    }
    if (sql.includes("UPDATE identity_principal")) {
      const row = this.principals.get(args[1]);
      if (row) row.last_seen_at = args[0];
    }
  }

  /** Every string handed to bind(), for the "no plaintext credential reached D1" assertions. */
  boundStrings() {
    return this.statements.flatMap((entry) => entry.args.filter((value) => typeof value === "string"));
  }
}

const configured = (db, extra = {}) => ({ SYNC_SECRET, IDENTITY_HMAC_SECRET: HMAC_SECRET, DB: db, ...extra });

function bindRequest(body, { secret = SYNC_SECRET, method = "POST" } = {}) {
  return new Request("https://edge.test/internal/v1/identity-bind", {
    method,
    headers: { "Content-Type": "application/json", "X-Comment-Sync-Secret": secret },
    body: method === "POST" ? JSON.stringify(body) : undefined,
  });
}

function resolveRequest(token, { secret = SYNC_SECRET, method = "GET" } = {}) {
  const headers = { "X-Comment-Sync-Secret": secret };
  if (token) headers.Authorization = `Bearer ${token}`;
  return new Request("https://edge.test/internal/v1/identity-resolve", { method, headers });
}

const bind = (body, env, options) => worker.fetch(bindRequest(body, options), env);

describe("identity fingerprints", () => {
  it("is 64 lowercase hex characters and stable for the same input", async () => {
    const first = await hmacFingerprint(HMAC_SECRET, "token", TOKEN_A);
    const second = await hmacFingerprint(HMAC_SECRET, "token", TOKEN_A);
    expect(first).toMatch(/^[0-9a-f]{64}$/);
    expect(first).toBe(second);
    expect(first).not.toContain(TOKEN_A);
  });

  it("trims before hashing and never hashes with a missing secret", async () => {
    const plain = await hmacFingerprint(HMAC_SECRET, "token", TOKEN_A);
    const padded = await hmacFingerprint(HMAC_SECRET, "token", `  ${TOKEN_A}  `);
    expect(padded).toBe(plain);

    await expect(hmacFingerprint("", "token", TOKEN_A)).rejects.toMatchObject({
      code: "identity_not_configured",
    });
    expect(identityConfigured({ IDENTITY_HMAC_SECRET: "too-short" })).toBe(false);
  });

  it("separates kinds, so a token and a device key never collide", async () => {
    const asToken = await hmacFingerprint(HMAC_SECRET, "token", DEVICE_KEY);
    const asDevice = await hmacFingerprint(HMAC_SECRET, "device_key", DEVICE_KEY);
    expect(asToken).not.toBe(asDevice);
  });

  it("derives a numeric shadow id from the fingerprint prefix", async () => {
    const fingerprint = await hmacFingerprint(HMAC_SECRET, "token", TOKEN_A);
    const userId = deriveUserId(fingerprint);
    expect(userId).toMatch(/^[1-9][0-9]{0,19}$/);
    expect(deriveUserId(fingerprint)).toBe(userId);
    expect(deriveUserId("not-a-fingerprint")).toBe("");
  });
});

describe("POST /internal/v1/identity-bind", () => {
  it("answers 503 identity_not_configured when IDENTITY_HMAC_SECRET is absent", async () => {
    const db = new FakeD1();
    const response = await bind({ token: TOKEN_A }, { SYNC_SECRET, DB: db });
    expect(response.status).toBe(503);
    expect(await response.json()).toEqual({ error: "identity_not_configured" });
    expect(db.statements).toEqual([]);
  });

  it("requires the same service secret as the comment routes", async () => {
    const db = new FakeD1();
    const response = await bind({ token: TOKEN_A }, configured(db), { secret: "wrong-secret-wrong-secret-wrong!" });
    expect(response.status).toBe(401);
    expect(await response.json()).toEqual({ error: "unauthorized" });
  });

  it("rejects a token shorter than 8 characters the way Supabase does", async () => {
    const response = await bind({ token: "short" }, configured(new FakeD1()));
    expect(response.status).toBe(400);
    expect(await response.json()).toEqual({ error: "token_too_short" });
  });

  it("returns the same user id for the same token, and writes one row per table", async () => {
    const db = new FakeD1();
    const first = await bind({ token: TOKEN_A }, configured(db));
    const second = await bind({ token: TOKEN_A }, configured(db));

    expect(first.status).toBe(200);
    const firstBody = await first.json();
    const secondBody = await second.json();
    expect(firstBody).toEqual(secondBody);
    expect(firstBody.userId).toMatch(/^[1-9][0-9]{0,19}$/);
    expect(firstBody.source).toBe("cloudflare");

    expect(db.fingerprints.size).toBe(1);
    expect(db.principals.size).toBe(1);
    expect(firstBody.userId).toBe(deriveUserId(await hmacFingerprint(HMAC_SECRET, "token", TOKEN_A)));
  });

  it("lets the token already bound to a device win over a new one", async () => {
    const db = new FakeD1();
    const first = await bind({ token: TOKEN_A, deviceKey: DEVICE_KEY }, configured(db));
    const firstBody = await first.json();

    const second = await bind({ token: TOKEN_B, deviceKey: DEVICE_KEY }, configured(db));
    const secondBody = await second.json();

    expect(second.status).toBe(200);
    expect(secondBody.userId).toBe(firstBody.userId);
    expect(secondBody.via).toBe("device");
    expect(secondBody.tokenAdopted).toBe(true);
    // The device decides who this is, and the new token is adopted into the same principal (so a
    // later token-only resolve still finds the user): device key + both tokens, one principal.
    expect(db.fingerprints.size).toBe(3);
    const kinds = [...db.fingerprints.values()].map((row) => row.kind).sort();
    expect(kinds).toEqual(["device_key", "token", "token"]);
    const storedTokens = [...db.fingerprints.values()].filter((row) => row.kind === "token");
    expect(storedTokens).toHaveLength(2);
    for (const row of storedTokens) expect(row.user_id).toBe(firstBody.userId);
    // And repeat binding is still one row each.
    const again = await (await bind({ token: TOKEN_B, deviceKey: DEVICE_KEY }, configured(db))).json();
    expect(again.userId).toBe(firstBody.userId);
    expect(db.fingerprints.size).toBe(3);
    expect(db.principals.size).toBe(1);
  });

  it("keeps two devices apart when they bind different device keys", async () => {
    const db = new FakeD1();
    const a = await (await bind({ token: TOKEN_A, deviceKey: DEVICE_KEY }, configured(db))).json();
    const b = await (await bind({ token: TOKEN_C, deviceKey: OTHER_DEVICE_KEY }, configured(db))).json();
    expect(a.userId).not.toBe(b.userId);
    expect(db.principals.size).toBe(2);
  });

  it("never binds the raw token or device key as a SQL parameter", async () => {
    const db = new FakeD1();
    await bind({ token: TOKEN_A, deviceKey: DEVICE_KEY }, configured(db));
    const bound = db.boundStrings();
    expect(bound.length).toBeGreaterThan(0);
    for (const value of bound) {
      expect(value).not.toContain(TOKEN_A);
      expect(value).not.toContain(DEVICE_KEY);
    }
    // Everything that looks like a credential is a 64-character lowercase hex digest, and there are
    // exactly two of them: the token's and the device key's.
    const digests = new Set(bound.filter((value) => value.length === 64 && /^[0-9a-f]+$/.test(value)));
    expect(digests.size).toBe(2);
  });

  it("never puts a credential in the response body", async () => {
    const db = new FakeD1();
    for (const body of [{ token: TOKEN_A }, { token: TOKEN_A, deviceKey: DEVICE_KEY }]) {
      const text = await (await bind(body, configured(db))).text();
      expect(text).not.toContain(TOKEN_A);
      expect(text).not.toContain(DEVICE_KEY);
      expect(text).toMatch(/^\{"userId":"[0-9]+","displayName":"","source":"cloudflare","via":"(token|device)","derived":(true|false)\}$/);
    }
  });

  it("fails closed when the derived id already holds a different token", async () => {
    const db = new FakeD1();
    const userId = deriveUserId(await hmacFingerprint(HMAC_SECRET, "token", TOKEN_A));
    const otherFingerprint = await hmacFingerprint(HMAC_SECRET, "token", TOKEN_C);
    db.principals.set(userId, {
      user_id: userId, display_name: "", created_at: new Date().toISOString(), last_seen_at: new Date().toISOString(),
    });
    db.fingerprints.set(otherFingerprint, {
      fingerprint: otherFingerprint, user_id: userId, kind: "token",
      created_at: new Date().toISOString(), last_seen_at: new Date().toISOString(),
    });

    const response = await bind({ token: TOKEN_A }, configured(db));
    expect(response.status).toBe(409);
    expect(await response.json()).toEqual({ error: "identity_conflict" });
  });

  it("does not echo a D1 failure", async () => {
    const db = new FakeD1();
    db.failNextBatch = true;
    const response = await bind({ token: TOKEN_A }, configured(db));
    expect(response.status).toBe(503);
    expect(await response.json()).toEqual({ error: "bind_failed" });
  });

  it("rejects unknown body keys and non-POST verbs", async () => {
    const db = new FakeD1();
    const extra = await bind({ token: TOKEN_A, userId: "1" }, configured(db));
    expect(extra.status).toBe(400);

    const get = await worker.fetch(bindRequest({}, { method: "GET" }), configured(db));
    expect(get.status).toBe(405);
  });
});

describe("resolveIdentity", () => {
  it("returns null for an unknown token instead of throwing", async () => {
    const db = new FakeD1();
    expect(await resolveIdentity(resolveRequest(TOKEN_B), configured(db))).toBeNull();
    expect(await resolveIdentity(resolveRequest(""), configured(db))).toBeNull();
    expect(await resolveIdentity(resolveRequest("short"), configured(db))).toBeNull();
  });

  it("resolves a bound token to its user id and display name", async () => {
    const db = new FakeD1();
    await bind({ token: TOKEN_A }, configured(db));
    const fingerprint = await hmacFingerprint(HMAC_SECRET, "token", TOKEN_A);
    const userId = deriveUserId(fingerprint);
    db.principals.get(userId).display_name = "fixture-name";

    const identity = await resolveIdentity(resolveRequest(TOKEN_A), configured(db));
    expect(identity).toEqual({ userId, displayName: "fixture-name" });
  });

  it("refuses to resolve with an unusable secret rather than answering unknown", async () => {
    const db = new FakeD1();
    await expect(resolveIdentity(resolveRequest(TOKEN_A), { DB: db, SYNC_SECRET })).rejects.toMatchObject({
      code: "identity_not_configured",
    });
  });

  it("is reachable only behind the service gate and cannot reveal a token's existence publicly", async () => {
    const db = new FakeD1();
    await bind({ token: TOKEN_A }, configured(db));

    const ok = await worker.fetch(resolveRequest(TOKEN_A), configured(db));
    expect(ok.status).toBe(200);
    const body = await ok.json();
    expect(body.source).toBe("cloudflare");
    expect(JSON.stringify(body)).not.toContain(TOKEN_A);

    const unknown = await worker.fetch(resolveRequest(TOKEN_B), configured(db));
    expect(unknown.status).toBe(404);
    expect(await unknown.json()).toEqual({ error: "identity_not_found" });

    const unauthorized = await worker.fetch(resolveRequest(TOKEN_A, { secret: "nope-nope-nope-nope-nope-nope-!" }), configured(db));
    expect(unauthorized.status).toBe(401);
  });
});

// ---------------------------------------------------------------------------------------------
// Real-id aliases (migrations/0008): an imported user must keep the `canta_users.id` that comments,
// plans and bans are keyed by. A subclass of FakeD1 so the 19 tests above keep the exact double they
// were written against — with an empty `aliases` map every alias query answers null, i.e. "nothing
// imported yet", which is also the degradation path.
// ---------------------------------------------------------------------------------------------

class AliasD1 extends FakeD1 {
  /** token fingerprint -> real `canta_users.id`. */
  aliases = new Map();

  prepare(sql) {
    if (!sql.includes("identity_principal_alias")) return super.prepare(sql);
    const db = this;
    let args = [];
    const statement = {
      bind(...values) {
        args = values;
        return statement;
      },
      async first() {
        db.statements.push({ sql, args });
        if (sql.includes("real_user_id = ?")) {
          // Real D1 compares the INTEGER column against a TEXT parameter through column affinity;
          // the double has to do the same, so compare as text.
          return [...db.aliases.values()].some((value) => String(value) === String(args[0]))
            ? { present: 1 }
            : null;
        }
        const real = db.aliases.get(args[0]);
        return real === undefined ? null : { real_user_id: real };
      },
      async run() {
        db.statements.push({ sql, args });
        return { success: true, meta: { changes: 0 } };
      },
      _sql: sql,
      _args: () => args,
    };
    return statement;
  }
}

/** A database where `token` already has a real (imported) id. */
async function aliasedDb(token, realUserId) {
  const db = new AliasD1();
  db.aliases.set(await hmacFingerprint(HMAC_SECRET, "token", token), realUserId);
  return db;
}

describe("identity bind with a real-id alias", () => {
  const REAL_ID = 10042;

  it("answers the real canta_users.id with derived:false", async () => {
    const db = await aliasedDb(TOKEN_A, REAL_ID);
    const response = await bind({ token: TOKEN_A }, configured(db));
    expect(response.status).toBe(200);
    const body = await response.json();
    expect(body.userId).toBe(String(REAL_ID));
    expect(body.derived).toBe(false);
    expect(body.source).toBe("cloudflare");

    // The principal and the token fingerprint both carry the real id, not the derived one.
    expect([...db.principals.keys()]).toEqual([String(REAL_ID)]);
    expect(db.fingerprints.size).toBe(1);
    expect([...db.fingerprints.values()][0].user_id).toBe(String(REAL_ID));

    // Repeat binds stay one row and keep answering the real id.
    const again = await (await bind({ token: TOKEN_A }, configured(db))).json();
    expect(again).toEqual(body);
    expect(db.principals.size).toBe(1);

    // The alias never shows up in the response body.
    const text = await (await bind({ token: TOKEN_A }, configured(db))).text();
    expect(text).not.toContain("alias");
    expect(text).not.toContain(await hmacFingerprint(HMAC_SECRET, "token", TOKEN_A));
  });

  it("falls back to the derived id with derived:true when the alias misses", async () => {
    const db = new FakeD1();
    const fingerprint = await hmacFingerprint(HMAC_SECRET, "token", TOKEN_B);
    const body = await (await bind({ token: TOKEN_B }, configured(db))).json();
    expect(body.userId).toBe(deriveUserId(fingerprint));
    expect(body.derived).toBe(true);
  });

  it("answers the device owner's real id when a second install binds the same device", async () => {
    const db = await aliasedDb(TOKEN_A, REAL_ID);
    const first = await (await bind({ token: TOKEN_A, deviceKey: DEVICE_KEY }, configured(db))).json();
    expect(first.userId).toBe(String(REAL_ID));
    expect(first.derived).toBe(false);

    // Different, unknown token on the same device: the winner's id answers, no second principal.
    const second = await (await bind({ token: TOKEN_C, deviceKey: DEVICE_KEY }, configured(db))).json();
    expect(second.userId).toBe(String(REAL_ID));
    expect(second.via).toBe("device");
    expect(second.derived).toBe(false);
    expect(db.principals.size).toBe(1);
  });

  it("still refuses two different tokens claiming one real id", async () => {
    const db = await aliasedDb(TOKEN_A, REAL_ID);
    await bind({ token: TOKEN_A }, configured(db));
    db.aliases.set(await hmacFingerprint(HMAC_SECRET, "token", TOKEN_C), REAL_ID);

    const response = await bind({ token: TOKEN_C }, configured(db));
    expect(response.status).toBe(409);
    expect(await response.json()).toEqual({ error: "identity_conflict" });
  });

  it("keeps identity-resolve's answer for an aliased token unchanged", async () => {
    const db = await aliasedDb(TOKEN_A, REAL_ID);
    await bind({ token: TOKEN_A }, configured(db));
    const identity = await resolveIdentity(resolveRequest(TOKEN_A), configured(db));
    expect(identity).toEqual({ userId: String(REAL_ID), displayName: "" });
  });
});

// ---------------------------------------------------------------------------------------------
// Public identity routes: Supabase answers 402 for the whole data plane, so the phone has to be able
// to bind / resolve straight through the Worker. No SYNC_SECRET, per-IP budget, ban list enforced.
// FakeD1 plus the two objects those paths touch: `write_throttle` (from migrations/0007) and
// `identity_ban` (from migrations/0005).
// ---------------------------------------------------------------------------------------------

class PublicD1 extends AliasD1 {
  bans = new Set();
  throttle = new Map();

  prepare(sql) {
    if (sql.includes("write_throttle")) {
      const db = this;
      let args = [];
      const statement = {
        bind(...values) {
          args = values;
          return statement;
        },
        async first() {
          const [bucket, key, windowStart] = args;
          const id = `${bucket}\u0000${key}`;
          const previous = db.throttle.get(id);
          const count = previous && previous.window_start === windowStart ? previous.count + 1 : 1;
          db.throttle.set(id, { window_start: windowStart, count });
          return { count };
        },
        _sql: sql,
        _args: () => args,
      };
      return statement;
    }
    if (sql.includes("FROM identity_ban")) {
      const db = this;
      let args = [];
      const statement = {
        bind(...values) {
          args = values;
          return statement;
        },
        async first() {
          return db.bans.has(String(args[0])) ? { user_id: String(args[0]) } : null;
        },
        _sql: sql,
        _args: () => args,
      };
      return statement;
    }
    return super.prepare(sql);
  }
}

const PUBLIC_IP = "203.0.113.7";

function publicBindRequest(body, { ip = PUBLIC_IP, headers = {}, cf } = {}) {
  const request = new Request("https://edge.test/api/v1/identity-bind", {
    method: "POST",
    headers: { "Content-Type": "application/json", "CF-Connecting-IP": ip, ...headers },
    body: JSON.stringify(body),
  });
  if (cf !== undefined) Object.defineProperty(request, "cf", { value: cf });
  return request;
}

function publicResolveRequest(token, { ip = PUBLIC_IP, header = "Authorization" } = {}) {
  const headers = { "CF-Connecting-IP": ip };
  if (header === "Authorization") headers.Authorization = `Bearer ${token}`;
  else headers["X-Canta-Token"] = token;
  return new Request("https://edge.test/api/v1/identity-resolve", { method: "POST", headers });
}

const publicBind = (body, env, options) => identityBindPublic(publicBindRequest(body, options), env);

describe("public identity routes", () => {
  it("answers 400 token_required without a token, and accepts one from a header", async () => {
    const db = new PublicD1();
    const missing = await publicBind({}, configured(db));
    expect(missing.status).toBe(400);
    expect(await missing.json()).toEqual({ error: "token_required" });

    const fromHeader = await publicBind(
      {},
      configured(db),
      { headers: { Authorization: `Bearer ${TOKEN_A}` } },
    );
    expect(fromHeader.status).toBe(200);
    const body = await fromHeader.json();
    expect(body.userId).toBe(deriveUserId(await hmacFingerprint(HMAC_SECRET, "token", TOKEN_A)));
    expect(body.via).toBe("token");
    expect(body.derived).toBe(true);
  });

  it("returns the existing principal when the device key is already bound", async () => {
    const db = new PublicD1();
    const first = await (await publicBind({ token: TOKEN_A, deviceKey: DEVICE_KEY }, configured(db))).json();
    const second = await (await publicBind({ token: TOKEN_B, deviceKey: DEVICE_KEY }, configured(db))).json();
    expect(second.userId).toBe(first.userId);
    expect(second.via).toBe("device");
    expect(second.tokenAdopted).toBe(true);
    expect(db.principals.size).toBe(1);
    // The device decides who this is, and the second token is adopted into that same principal.
    const tokens = [...db.fingerprints.values()].filter((row) => row.kind === "token");
    expect(tokens).toHaveLength(2);
    for (const row of tokens) expect(row.user_id).toBe(first.userId);
  });

  it("refuses a banned identity with 403 and writes nothing", async () => {
    const db = new PublicD1();
    const userId = deriveUserId(await hmacFingerprint(HMAC_SECRET, "token", TOKEN_A));
    db.bans.add(userId);

    const response = await publicBind({ token: TOKEN_A }, configured(db));
    expect(response.status).toBe(403);
    expect(await response.json()).toEqual({ error: "banned" });
    expect(db.principals.size).toBe(0);
    expect(db.fingerprints.size).toBe(0);
  });

  it("refuses a ban keyed by the real id, which is how identity_ban is actually written", async () => {
    // The 2 imported rows carry a real `canta_users.id`, so a ban only bites once the token resolves
    // to that id — i.e. only after the alias import. That is the case that has to work in production.
    const db = new PublicD1();
    db.aliases.set(await hmacFingerprint(HMAC_SECRET, "token", TOKEN_A), 10362);
    db.bans.add("10362");

    const denied = await publicBind({ token: TOKEN_A, deviceKey: DEVICE_KEY }, configured(db));
    expect(denied.status).toBe(403);
    expect(await denied.json()).toEqual({ error: "banned" });
    expect(db.principals.size).toBe(0);
  });

  it("refuses a banned identity on resolve too", async () => {
    const db = new PublicD1();
    await publicBind({ token: TOKEN_A }, configured(db));
    const userId = deriveUserId(await hmacFingerprint(HMAC_SECRET, "token", TOKEN_A));
    db.bans.add(userId);

    const response = await identityResolvePublic(publicResolveRequest(TOKEN_A), configured(db));
    expect(response.status).toBe(403);
    expect(await response.json()).toEqual({ error: "banned" });

    const unauth = await identityResolvePublic(publicResolveRequest(""), configured(db));
    expect(unauth.status).toBe(400);
    expect(await unauth.json()).toEqual({ error: "token_required" });

    db.bans.clear();
    const ok = await identityResolvePublic(publicResolveRequest(TOKEN_A, { header: "X-Canta-Token" }), configured(db));
    expect(ok.status).toBe(200);
    expect(await ok.json()).toEqual({ userId, displayName: "", source: "cloudflare" });
  });

  it("rate limits the 31st request in a minute, per IP", async () => {
    const db = new PublicD1();
    for (let index = 0; index < 30; index += 1) {
      const ok = await publicBind({ token: TOKEN_A }, configured(db));
      expect(ok.status).toBe(200);
    }

    const limited = await publicBind({ token: TOKEN_A }, configured(db));
    expect(limited.status).toBe(429);
    const body = await limited.json();
    expect(body.error).toBe("rate_limited");
    expect(body.retryAfter).toBeGreaterThan(0);
    expect(limited.headers.get("Retry-After")).toBe(String(body.retryAfter));

    // Another source IP has its own budget, so one busy NAT does not lock everyone out.
    const other = await publicBind({ token: TOKEN_B }, configured(db), { ip: "198.51.100.9" });
    expect(other.status).toBe(200);
  });

  it("never puts a credential in the public response body", async () => {
    const db = new PublicD1();
    const text = await (await publicBind({ token: TOKEN_A, deviceKey: DEVICE_KEY }, configured(db))).text();
    expect(text).not.toContain(TOKEN_A);
    expect(text).not.toContain(DEVICE_KEY);
    expect(text).toMatch(
      /^\{"userId":"[0-9]+","displayName":"","source":"cloudflare","via":"(token|device)","derived":(true|false)\}$/,
    );
  });

  it("writes identity_device_meta on public bind and keeps old fields when an older client omits them", async () => {
    const db = new PublicD1();
    const first = await publicBind({
      token: TOKEN_A,
      deviceKey: DEVICE_KEY,
      model: "23013RK75C",
      codename: "marble",
      brand: "Xiaomi",
      rom: "hyperos",
      rom_version: 2,
      rom_build: "OS2.0.1.0.VMNCNXM",
      market_name: "Redmi Note 12 Turbo",
    }, configured(db), { cf: { region: "Guangdong", country: "CN" } });
    expect(first.status).toBe(200);
    const { userId } = await first.json();

    expect(db.deviceMeta.get(userId)).toMatchObject({
      rom: "hyperos",
      rom_version: 2,
      rom_build: "OS2.0.1.0.VMNCNXM",
      ip_region: "Guangdong",
      market_name: "Redmi Note 12 Turbo",
    });

    // 旧客户端只发 token/deviceKey（没有 CF 地区）：全部旧值保留，不清空。
    const second = await publicBind({ token: TOKEN_A, deviceKey: DEVICE_KEY }, configured(db));
    expect(second.status).toBe(200);
    expect(db.deviceMeta.get(userId)).toMatchObject({
      rom: "hyperos",
      rom_version: 2,
      rom_build: "OS2.0.1.0.VMNCNXM",
      ip_region: "Guangdong",
      market_name: "Redmi Note 12 Turbo",
    });

    // 新上报只覆盖带来的字段，其余保持。
    const third = await publicBind({
      token: TOKEN_A,
      deviceKey: DEVICE_KEY,
      rom: "oneui",
      rom_version: 3,
    }, configured(db), { cf: { country: "JP" } });
    expect(third.status).toBe(200);
    expect(db.deviceMeta.get(userId)).toMatchObject({
      rom: "oneui",
      rom_version: 3,
      rom_build: "OS2.0.1.0.VMNCNXM",
      ip_region: "JP",
      market_name: "Redmi Note 12 Turbo",
    });
  });

  it("stores app_version/app_channel/app_build on public bind and keeps the last values when omitted", async () => {
    const db = new PublicD1();
    const first = await publicBind({ token: TOKEN_A, app_version: "4.3.62", app_channel: "dev", app_build: "2466" }, configured(db));
    expect(first.status).toBe(200);
    const { userId } = await first.json();
    expect(db.appVersions.get(userId)?.app_version).toBe("4.3.62");
    expect(db.appVersions.get(userId)?.app_channel).toBe("dev");
    expect(db.appVersions.get(userId)?.app_build).toBe("2466");

    const second = await publicBind({ token: TOKEN_A }, configured(db));
    expect(second.status).toBe(200);
    expect(db.appVersions.get(userId)?.app_version).toBe("4.3.62");
    expect(db.appVersions.get(userId)?.app_channel).toBe("dev");
    expect(db.appVersions.get(userId)?.app_build).toBe("2466");

    const third = await publicBind({ token: TOKEN_A, appVersion: "4.3.63", appChannel: "stable", appBuild: "0" }, configured(db));
    expect(third.status).toBe(200);
    expect(db.appVersions.get(userId)?.app_version).toBe("4.3.63");
    expect(db.appVersions.get(userId)?.app_channel).toBe("stable");
    expect(db.appVersions.get(userId)?.app_build).toBe("0");
  });

  it("resolves market_name from existing plans and accepts CF country header fallback", async () => {
    const db = new PublicD1();
    db.planMarketNames.set("sm-f9710", "Galaxy Z Fold8");
    const response = await publicBind({
      token: TOKEN_A,
      model: "SM-F9710",
      codename: "b5q",
      rom: "oneui",
      rom_version: 8,
    }, configured(db), { headers: { "CF-IPCountry": "KR" } });
    expect(response.status).toBe(200);
    const { userId } = await response.json();
    expect(db.deviceMeta.get(userId)).toMatchObject({
      rom: "oneui",
      rom_version: 8,
      ip_region: "KR",
      market_name: "Galaxy Z Fold8",
    });
  });

  it("keeps binding when 0045 identity_device_meta is not applied yet", async () => {
    class DeviceMetaPendingD1 extends PublicD1 {
      prepare(sql) {
        if (sql.includes("identity_device_meta")) throw new Error("no such table: identity_device_meta");
        return super.prepare(sql);
      }
    }
    const db = new DeviceMetaPendingD1();
    const response = await publicBind({
      token: TOKEN_A,
      deviceKey: DEVICE_KEY,
      rom: "hyperos",
      rom_version: 2,
    }, configured(db), { cf: { region: "Guangdong" } });
    expect(response.status).toBe(200);
    expect((await response.json()).via).toBe("device");
  });

  it("still binds while 0008 / 0007 are not applied yet", async () => {
    // Supabase is down (402), so a bind that 503s because a new table is missing would leave phones
    // without any identity. Both new dependencies must degrade: no alias table -> derived id, no
    // throttle table -> no limiting.
    class MigrationsPendingD1 extends FakeD1 {
      prepare(sql) {
        if (sql.includes("identity_principal_alias")) throw new Error("no such table: identity_principal_alias");
        if (sql.includes("write_throttle")) throw new Error("no such table: write_throttle");
        return super.prepare(sql);
      }
    }
    const db = new MigrationsPendingD1();
    const response = await publicBind({ token: TOKEN_A, deviceKey: DEVICE_KEY }, configured(db));
    expect(response.status).toBe(200);
    const body = await response.json();
    expect(body.userId).toBe(deriveUserId(await hmacFingerprint(HMAC_SECRET, "token", TOKEN_A)));
    expect(body.derived).toBe(true);
    expect(db.principals.size).toBe(1);
  });
});

// ---------------------------------------------------------------------------------------------
// Token adoption on a known device.
//
// The client generates its own token and binds with a stable device key. Answering only the device
// owner's id and keeping none of the new token's fingerprints left the client holding a credential
// D1 had never seen, so the next token-only resolve answered 404 ("who am I" lost after a restart).
// CF never returns a plaintext token, so the fix is to register the token, not to hand one back.
// ---------------------------------------------------------------------------------------------

class AdoptionD1 extends PublicD1 {
  /** How many fingerprint rows an INSERT actually created — `changes` at the row level. */
  tokenRowsWritten = 0;

  apply(sql, args) {
    const before = this.fingerprints.size;
    super.apply(sql, args);
    if (!sql.includes("INSERT INTO identity_credential_fingerprint")) return;
    const row = this.fingerprints.get(args[0]);
    if (this.fingerprints.size > before && row?.kind === "token") this.tokenRowsWritten += 1;
  }
}

describe("token adoption on a known device", () => {
  it("registers the new token under the device's principal", async () => {
    const db = new AdoptionD1();
    const owner = await (await publicBind({ token: TOKEN_A, deviceKey: DEVICE_KEY }, configured(db))).json();

    const response = await publicBind({ token: TOKEN_B, deviceKey: DEVICE_KEY }, configured(db));
    expect(response.status).toBe(200);
    const body = await response.json();
    expect(body.userId).toBe(owner.userId);
    expect(body.via).toBe("device");
    expect(body.tokenAdopted).toBe(true);

    const tokenFingerprint = await hmacFingerprint(HMAC_SECRET, "token", TOKEN_B);
    expect(db.fingerprints.get(tokenFingerprint).user_id).toBe(owner.userId);
    expect(db.tokenRowsWritten).toBe(2); // TOKEN_A on the first bind, TOKEN_B now
    expect(db.principals.size).toBe(1);
  });

  it("is idempotent: a repeat bind creates no row", async () => {
    const db = new AdoptionD1();
    await publicBind({ token: TOKEN_A, deviceKey: DEVICE_KEY }, configured(db));
    await publicBind({ token: TOKEN_B, deviceKey: DEVICE_KEY }, configured(db));
    const rows = db.fingerprints.size;
    const writes = db.tokenRowsWritten;

    const again = await publicBind({ token: TOKEN_B, deviceKey: DEVICE_KEY }, configured(db));
    expect(again.status).toBe(200);
    expect((await again.json()).tokenAdopted).toBe(true);
    expect(db.fingerprints.size).toBe(rows);
    expect(db.tokenRowsWritten).toBe(writes); // nothing inserted -> the upsert reported changes=0
    expect(db.principals.size).toBe(1);
  });

  it("never steals a token that already belongs to another principal", async () => {
    const db = new AdoptionD1();
    const owner = await (await publicBind({ token: TOKEN_A, deviceKey: DEVICE_KEY }, configured(db))).json();
    const other = await (await publicBind({ token: TOKEN_B }, configured(db))).json();
    expect(other.userId).not.toBe(owner.userId);
    // 这个号有自己的名字，不是当前设备自动产生的空名临时号，必须保留原归属。
    db.principals.get(other.userId).display_name = "另一个用户";

    const response = await publicBind({ token: TOKEN_B, deviceKey: DEVICE_KEY }, configured(db));
    expect(response.status).toBe(200);
    const body = await response.json();
    expect(body.userId).toBe(owner.userId);
    expect(body.tokenAdopted).toBe(false);

    // The other principal's credential row was not rewritten, and still resolves to them.
    const tokenFingerprint = await hmacFingerprint(HMAC_SECRET, "token", TOKEN_B);
    expect(db.fingerprints.get(tokenFingerprint).user_id).toBe(other.userId);
    const resolved = await identityResolvePublic(publicResolveRequest(TOKEN_B), configured(db));
    expect(resolved.status).toBe(200);
    expect((await resolved.json()).userId).toBe(other.userId);
  });

  it("repairs a newer token-only duplicate back onto the device account without deleting it", async () => {
    const db = new AdoptionD1();
    const owner = await (await publicBind({ token: TOKEN_A, deviceKey: DEVICE_KEY }, configured(db))).json();
    db.principals.get(owner.userId).created_at = "2026-01-01T00:00:00.000Z";
    const duplicate = await (await publicBind({ token: TOKEN_B }, configured(db))).json();
    expect(duplicate.userId).not.toBe(owner.userId);

    const response = await publicBind({ token: TOKEN_B, deviceKey: DEVICE_KEY }, configured(db));
    expect(response.status).toBe(200);
    const body = await response.json();
    expect(body.userId).toBe(owner.userId);
    expect(body.via).toBe("device");
    expect(body.tokenAdopted).toBe(true);

    const tokenFingerprint = await hmacFingerprint(HMAC_SECRET, "token", TOKEN_B);
    expect(db.fingerprints.get(tokenFingerprint).user_id).toBe(owner.userId);
    const resolved = await identityResolvePublic(publicResolveRequest(TOKEN_B), configured(db));
    expect(resolved.status).toBe(200);
    expect((await resolved.json()).userId).toBe(owner.userId);
    // 临时号本身留下，历史数据不靠删除来清理。
    expect(db.principals.has(duplicate.userId)).toBe(true);
    expect(db.principals.size).toBe(2);
  });

  it("does not absorb a duplicate that has its own device key", async () => {
    const db = new AdoptionD1();
    const owner = await (await publicBind({ token: TOKEN_A, deviceKey: DEVICE_KEY }, configured(db))).json();
    const other = await (await publicBind({ token: TOKEN_B, deviceKey: OTHER_DEVICE_KEY }, configured(db))).json();
    db.principals.get(owner.userId).created_at = "2026-01-01T00:00:00.000Z";

    const response = await publicBind({ token: TOKEN_B, deviceKey: DEVICE_KEY }, configured(db));
    expect(response.status).toBe(200);
    const body = await response.json();
    expect(body.userId).toBe(owner.userId);
    expect(body.tokenAdopted).toBe(false);
    const tokenFingerprint = await hmacFingerprint(HMAC_SECRET, "token", TOKEN_B);
    expect(db.fingerprints.get(tokenFingerprint).user_id).toBe(other.userId);
  });

  it("does not absorb a token-only duplicate that has a recovery code", async () => {
    const db = new AdoptionD1();
    const owner = await (await publicBind({ token: TOKEN_A, deviceKey: DEVICE_KEY }, configured(db))).json();
    db.principals.get(owner.userId).created_at = "2026-01-01T00:00:00.000Z";
    const duplicate = await (await publicBind({ token: TOKEN_B }, configured(db))).json();
    db.recoveryUsers.add(duplicate.userId);

    const response = await publicBind({ token: TOKEN_B, deviceKey: DEVICE_KEY }, configured(db));
    expect(response.status).toBe(200);
    const body = await response.json();
    expect(body.userId).toBe(owner.userId);
    expect(body.tokenAdopted).toBe(false);
    const tokenFingerprint = await hmacFingerprint(HMAC_SECRET, "token", TOKEN_B);
    expect(db.fingerprints.get(tokenFingerprint).user_id).toBe(duplicate.userId);
  });

  it("makes the adopted token resolve to the same user afterwards", async () => {
    const db = new AdoptionD1();
    const owner = await (await publicBind({ token: TOKEN_A, deviceKey: DEVICE_KEY }, configured(db))).json();
    const adopted = await (await publicBind({ token: TOKEN_B, deviceKey: DEVICE_KEY }, configured(db))).json();
    expect(adopted.userId).toBe(owner.userId);

    const resolved = await identityResolvePublic(publicResolveRequest(TOKEN_B), configured(db));
    expect(resolved.status).toBe(200);
    expect((await resolved.json()).userId).toBe(owner.userId);
  });
});

// ---------------------------------------------------------------------------------------------
// 按凭据指纹记的封禁（migrations/0021）。
//
// Supabase 的 `private.canta_bans` 一行封一个目标，可以只填 token 或 device_key；0005 的
// `identity_ban` 只按 user_id 判，所以那些行搬过来本来完全无效 —— 只填 token 的封禁在这里查不到
// 任何人，被封的人换个 token 重装又能拿到一个新身份。这张表就是那些行的落点。
//
// 下面最重要的一条是「同一台设备换个新 token 仍被拒」：那是这轮要修的真问题。
// ---------------------------------------------------------------------------------------------

class FingerprintBanD1 extends PublicD1 {
  /** 指纹 -> 那一行。键是 `hmacFingerprint` 的结果，永远是 64 位十六进制，不是明文凭据。 */
  fingerprintBans = new Map();

  prepare(sql) {
    // 先认更长的那个名字：`FROM identity_ban` 是 `FROM identity_ban_fingerprint` 的前缀，父类会抢走，
    // 然后拿指纹去 user_id 集合里查，永远查不到。
    if (sql.includes("identity_ban_fingerprint")) {
      const db = this;
      let args = [];
      const statement = {
        bind(...values) {
          args = values;
          return statement;
        },
        async first() {
          db.statements.push({ sql, args });
          return db.fingerprintBans.get(String(args[0])) ?? null;
        },
        _sql: sql,
        _args: () => args,
      };
      return statement;
    }
    return super.prepare(sql);
  }

  /** 封一个凭据：只把它的指纹记进这张表，与运营侧写 D1 的方式一致。 */
  async ban(kind, value, reason = "社区违规：探针") {
    const fingerprint = await hmacFingerprint(HMAC_SECRET, kind, value);
    this.fingerprintBans.set(fingerprint, {
      kind: kind === "device_key" ? "device" : "token",
      reason,
      created_at: "2026-12-16T00:00:00.000Z",
    });
    return fingerprint;
  }
}

describe("fingerprint bans (0021)", () => {
  it("refuses a bind whose token fingerprint is banned, and writes nothing", async () => {
    const db = new FingerprintBanD1();
    const fingerprint = await db.ban("token", TOKEN_A);

    const response = await publicBind({ token: TOKEN_A, deviceKey: DEVICE_KEY }, configured(db));
    const text = await response.text();
    expect(response.status).toBe(403);
    expect(JSON.parse(text)).toEqual({ error: "banned" });
    // 封禁先于写入：图谱里一行都没有，所以这次请求没留下任何能解析的新身份。
    expect(db.principals.size).toBe(0);
    expect(db.fingerprints.size).toBe(0);
    // 回包与绑定参数里都不出现明文凭据，也不出现指纹本身。
    expect(text).not.toContain(TOKEN_A);
    expect(text).not.toContain(DEVICE_KEY);
    expect(text).not.toContain(fingerprint);
    for (const value of db.boundStrings()) {
      expect(value).not.toContain(TOKEN_A);
      expect(value).not.toContain(DEVICE_KEY);
    }
  });

  it("still refuses the same device when it comes back with a brand new token", async () => {
    const db = new FingerprintBanD1();
    const owner = await (await publicBind({ token: TOKEN_A, deviceKey: DEVICE_KEY }, configured(db))).json();
    expect(db.fingerprints.size).toBe(2); // token + device

    // 只封设备指纹，就按运营封「换号重装的人」的那种记法。
    await db.ban("device_key", DEVICE_KEY, "社区违规：换号重装");

    const response = await publicBind({ token: TOKEN_C, deviceKey: DEVICE_KEY }, configured(db));
    expect(response.status).toBe(403);
    expect(await response.json()).toEqual({ error: "banned" });
    // 新 token 没有被收养，一个 principal 还是那一个：重装也拿不到身份。
    expect(db.fingerprints.size).toBe(2);
    expect(db.principals.size).toBe(1);
    const tokens = [...db.fingerprints.values()].filter((row) => row.kind === "token");
    expect(tokens).toHaveLength(1);
    expect(tokens[0].user_id).toBe(owner.userId);
  });

  it("refuses a resolve whose token fingerprint is banned", async () => {
    const db = new FingerprintBanD1();
    await publicBind({ token: TOKEN_A }, configured(db));
    await db.ban("token", TOKEN_A);

    const response = await identityResolvePublic(publicResolveRequest(TOKEN_A), configured(db));
    expect(response.status).toBe(403);
    expect(await response.json()).toEqual({ error: "banned" });
  });

  it("lets the same credential through once its ban row is gone", async () => {
    const db = new FingerprintBanD1();
    const fingerprint = await db.ban("token", TOKEN_A);
    expect((await publicBind({ token: TOKEN_A }, configured(db))).status).toBe(403);

    db.fingerprintBans.delete(fingerprint);
    const after = await publicBind({ token: TOKEN_A }, configured(db));
    expect(after.status).toBe(200);
    expect((await after.json()).userId).toBe(deriveUserId(await hmacFingerprint(HMAC_SECRET, "token", TOKEN_A)));
  });

  it("binds as usual while 0021 is not applied", async () => {
    // 一次漏跑的迁移不能变成全员登不上：表不在就当「没被封」，与这张表存在之前的行为一致。
    class BanTablePendingD1 extends PublicD1 {
      prepare(sql) {
        if (sql.includes("identity_ban_fingerprint")) throw new Error("no such table: identity_ban_fingerprint");
        return super.prepare(sql);
      }
    }
    const db = new BanTablePendingD1();
    const response = await publicBind({ token: TOKEN_A, deviceKey: DEVICE_KEY }, configured(db));
    expect(response.status).toBe(200);
    expect((await response.json()).userId).toBe(deriveUserId(await hmacFingerprint(HMAC_SECRET, "token", TOKEN_A)));

    const resolved = await identityResolvePublic(publicResolveRequest(TOKEN_A), configured(db));
    expect(resolved.status).toBe(200);
  });
});

// ---------------------------------------------------------------------------------------------
// 恢复码（migrations/0026）。
//
// 原文：server/supabase/migrations/20261207120000_identity_recovery.sql（bcrypt + canta_users）。
// 边缘只存指纹：`hmacFingerprint(secret, "recovery", code)`。下面每条都盯两件事 —— 分支对不对，
// 以及「明文口令有没有在某个地方留下来」（D1 参数、回包、控制台，三处都断言）。
//
// RecoveryD1 只补两张新表（0026）的读写与两条「改指」语句，其余仍走父类的状态机。
// ---------------------------------------------------------------------------------------------

import { identityCodeRecover, identityCodeSet, identityCodeWrite } from "./identity-code.js";

// 明显是假值的口令：任何一条断言里出现它们都说明口令泄露了。
const CODE_A = "fixture-recovery-code-alpha-0001";
const CODE_B = "fixture-recovery-code-beta-0002";
const WRONG_CODE = "fixture-recovery-code-wrong-9999";

class RecoveryD1 extends FingerprintBanD1 {
  /** user_id -> 一行 `identity_recovery_code`（一个身份只有一行）。 */
  codes = new Map();
  /** subject -> 一行 `identity_recovery_attempt`。 */
  attempts = new Map();
  /** code_hash -> 一行 `identity_recovery_code_legacy`（0051 的旧 bcrypt 记录）。 */
  legacy = new Map();
  /** 0051 表尚未应用时的降级模拟。 */
  legacyMissing = false;
  /** 记录所有打到旧码表的语句（验证「带 token 先按 user_id 收窄」等分支）。 */
  legacyQueries = [];

  prepare(sql) {
    if (
      sql.includes("identity_recovery_code") ||
      sql.includes("identity_recovery_attempt") ||
      sql.includes("SELECT user_id FROM identity_credential_fingerprint WHERE fingerprint = ? AND kind =")
    ) {
      return this.recoveryStatement(sql);
    }
    return super.prepare(sql);
  }

  recoveryStatement(sql) {
    const db = this;
    let args = [];
    const statement = {
      bind(...values) {
        args = values;
        return statement;
      },
      async first() {
        db.statements.push({ sql, args });
        return db.selectRecovery(sql, args);
      },
      async all() {
        db.statements.push({ sql, args });
        if (sql.includes("FROM identity_recovery_code_legacy")) {
          db.legacyQueries.push({ sql, args });
          if (db.legacyMissing) throw new Error("no such table: identity_recovery_code_legacy");
          let rows = [...db.legacy.values()];
          if (sql.includes("WHERE user_id = ?")) {
            rows = rows.filter((row) => row.user_id === String(args[0]));
          }
          rows.sort((left, right) => String(right.created_at).localeCompare(String(left.created_at)));
          const limit = Number(args[args.length - 1]);
          if (Number.isFinite(limit) && limit >= 0) rows = rows.slice(0, limit);
          return { results: rows };
        }
        return { results: [] };
      },
      async run() {
        db.statements.push({ sql, args });
        if (sql.includes("identity_recovery_code_legacy")) {
          db.legacyQueries.push({ sql, args });
          if (db.legacyMissing) throw new Error("no such table: identity_recovery_code_legacy");
        }
        db.apply(sql, args);
        return { success: true, meta: { changes: 1 } };
      },
      _sql: sql,
      _args: () => args,
    };
    return statement;
  }

  selectRecovery(sql, args) {
    if (sql.includes("SELECT user_id FROM identity_credential_fingerprint WHERE fingerprint = ? AND kind =")) {
      const kind = sql.includes("'device_key'") ? "device_key" : "token";
      const row = this.fingerprints.get(args[0]);
      return row && row.kind === kind ? { user_id: row.user_id } : null;
    }
    if (sql.includes("SELECT user_id FROM identity_recovery_code")) {
      for (const row of this.codes.values()) {
        if (row.code_fingerprint === args[0]) return { user_id: row.user_id };
      }
      return null;
    }
    if (sql.includes("SELECT failures, locked_until FROM identity_recovery_attempt")) {
      const row = this.attempts.get(String(args[0]));
      return row ? { failures: row.failures, locked_until: row.locked_until } : null;
    }
    return null;
  }

  apply(sql, args) {
    if (sql.includes("DELETE FROM identity_recovery_code_legacy")) {
      for (const [codeHash, row] of this.legacy) {
        if (row.user_id === String(args[0])) this.legacy.delete(codeHash);
      }
      return;
    }
    if (sql.includes("INSERT INTO identity_recovery_code")) {
      const [userId, codeFingerprint, createdAt, updatedAt] = args;
      const existing = this.codes.get(userId);
      const guarded = sql.includes("WHERE identity_recovery_code.code_fingerprint = excluded.code_fingerprint");
      if (guarded) {
        // 0051 旧码升级：目标行不存在才插入；已存在时只在同指纹时刷新 updated_at，
        // 并发写入的另一把新码（不同指纹）保持原样。
        if (!existing) {
          this.codes.set(userId, {
            user_id: userId,
            code_fingerprint: codeFingerprint,
            created_at: createdAt,
            updated_at: updatedAt,
            last_used_at: null,
            use_count: 0,
          });
        } else if (existing.code_fingerprint === codeFingerprint) {
          existing.updated_at = updatedAt;
        }
        return;
      }
      // 0026 设/换码：覆盖指纹并清计数 / last_used_at，但**不覆盖 created_at**（真实 SQL 同样不更新它）。
      if (existing) {
        existing.code_fingerprint = codeFingerprint;
        existing.updated_at = updatedAt;
        existing.last_used_at = null;
        existing.use_count = 0;
      } else {
        this.codes.set(userId, {
          user_id: userId,
          code_fingerprint: codeFingerprint,
          created_at: createdAt,
          updated_at: updatedAt,
          last_used_at: null,
          use_count: 0,
        });
      }
      return;
    }
    if (sql.includes("UPDATE identity_recovery_code SET last_used_at")) {
      const [stamp, userId, fingerprint] = args;
      const row = this.codes.get(userId);
      if (row && row.code_fingerprint === fingerprint) {
        row.last_used_at = stamp;
        row.use_count += 1;
      }
      return;
    }
    if (sql.includes("INSERT INTO identity_recovery_attempt")) {
      const [subject, firstAt, lastAt] = args;
      const row = this.attempts.get(subject);
      if (row) {
        row.failures += 1;
        row.last_at = lastAt;
      } else {
        this.attempts.set(subject, {
          subject, failures: 1, first_at: firstAt, last_at: lastAt, locked_until: null,
        });
      }
      return;
    }
    if (sql.includes("UPDATE identity_recovery_attempt")) {
      const [until, subject] = args;
      const row = this.attempts.get(subject);
      if (row) row.locked_until = until;
      return;
    }
    if (sql.includes("DELETE FROM identity_recovery_attempt")) {
      this.attempts.delete(String(args[0]));
      return;
    }
    // 设备键：`('device_key', ?, ?)` 只出现在 0026 的两条插入里（设口令 do nothing / 认回 do update）。
    if (sql.includes("'device_key', ?, ?")) {
      const [fingerprint, userId, createdAt, lastSeenAt] = args;
      const row = this.fingerprints.get(fingerprint);
      if (!row) {
        this.fingerprints.set(fingerprint, {
          fingerprint, user_id: userId, kind: "device_key", created_at: createdAt, last_seen_at: lastSeenAt,
        });
      } else if (row.kind === "device_key" && sql.includes("DO UPDATE SET")) {
        row.user_id = userId;
        row.last_seen_at = lastSeenAt;
      }
      return;
    }
    // token 改指（`adoptToken` 的 move 分支，只有恢复码那条路会走）。
    if (sql.includes("SET user_id = ?")) {
      const [userId, lastSeenAt, fingerprint] = args;
      const row = this.fingerprints.get(fingerprint);
      if (row && row.kind === "token") {
        row.user_id = userId;
        row.last_seen_at = lastSeenAt;
      }
      return;
    }
    super.apply(sql, args);
  }
}

class LegacyMissingD1 extends RecoveryD1 {
  constructor() {
    super();
    this.legacyMissing = true;
  }
}

function codeRequest(path, { body, token, ip = PUBLIC_IP } = {}) {
  const headers = { "Content-Type": "application/json", "CF-Connecting-IP": ip };
  if (token) headers.Authorization = `Bearer ${token}`;
  return new Request(`https://edge.test${path}`, {
    method: "POST",
    headers,
    body: body === undefined ? undefined : JSON.stringify(body),
  });
}

const setCode = (body, env, options = {}) => identityCodeSet(codeRequest("/api/v1/identity-code", { body, ...options }), env);
const recoverCode = (body, env, options = {}) => identityCodeRecover(codeRequest("/api/v1/identity-code/recover", { body, ...options }), env);

/** 建一个号、给它设好恢复码，返回那个号。 */
async function seededCode(db, { token = TOKEN_A, deviceKey = DEVICE_KEY, code = CODE_A } = {}) {
  const owner = await (await publicBind({ token, deviceKey }, configured(db))).json();
  const response = await setCode({ p_code: code, p_device_key: deviceKey }, configured(db), { token });
  expect(response.status).toBe(200);
  return owner.userId;
}

describe("recovery codes (0026)", () => {
  it("设码：D1 里只有 64 位指纹，回包与绑定参数里都没有明文", async () => {
    const db = new RecoveryD1();
    const owner = await (await publicBind({ token: TOKEN_A, deviceKey: DEVICE_KEY }, configured(db))).json();

    const response = await setCode({ p_code: CODE_A, p_device_key: DEVICE_KEY }, configured(db), { token: TOKEN_A });
    const text = await response.text();
    expect(response.status).toBe(200);
    const body = JSON.parse(text);
    expect(body.userId).toBe(owner.userId);
    expect(body.has_password).toBe(true);
    expect(body.via).toBe("code");

    // 一个身份一行，存的是口令的 HMAC 指纹。
    expect(db.codes.size).toBe(1);
    const [row] = [...db.codes.values()];
    expect(row.user_id).toBe(owner.userId);
    expect(row.code_fingerprint).toBe(await hmacFingerprint(HMAC_SECRET, "recovery", CODE_A));
    // 回包 / D1 参数里都不出现明文口令，也不出现 token、设备键、指纹。
    for (const secret of [CODE_A, TOKEN_A, DEVICE_KEY, row.code_fingerprint]) {
      expect(text).not.toContain(secret);
    }
    for (const value of db.boundStrings()) expect(value).not.toContain(CODE_A);
  });

  it("设了再改：旧口令立刻失效，表里还是一行", async () => {
    const db = new RecoveryD1();
    const userId = await seededCode(db);
    const changed = await setCode({ p_code: CODE_B }, configured(db), { token: TOKEN_A });
    expect(changed.status).toBe(200);

    expect(db.codes.size).toBe(1);
    const [row] = [...db.codes.values()];
    expect(row.code_fingerprint).toBe(await hmacFingerprint(HMAC_SECRET, "recovery", CODE_B));
    expect(row.code_fingerprint).not.toBe(await hmacFingerprint(HMAC_SECRET, "recovery", CODE_A));

    // 老口令已经不在表里 —— 认回来是「没认出来」，不是「认成了别人」。
    const old = await recoverCode({ p_code: CODE_A }, configured(db), { token: TOKEN_B });
    expect(old.status).toBe(404);
    const fresh = await recoverCode({ p_code: CODE_B }, configured(db), { token: TOKEN_B });
    expect(fresh.status).toBe(200);
    expect((await fresh.json()).userId).toBe(userId);
  });

  it("用正确口令找回：新设备的 token 拿到同一个号，设备键也改指过去", async () => {
    const db = new RecoveryD1();
    const ownerId = await seededCode(db);

    // 换机：这台自己生成 token，绑出来是**另一个**影子号。
    const fresh = await (await publicBind({ token: TOKEN_C, deviceKey: OTHER_DEVICE_KEY }, configured(db))).json();
    expect(fresh.userId).not.toBe(ownerId);

    const recovered = await recoverCode({ p_code: CODE_A, p_device_key: OTHER_DEVICE_KEY }, configured(db), { token: TOKEN_C });
    expect(recovered.status).toBe(200);
    const body = await recovered.json();
    expect(body.userId).toBe(ownerId);
    expect(body.via).toBe("recovery");
    expect(body.has_password).toBe(true);

    // 新 token 现在解析成老号（复用 adoptToken 的 move 分支）。
    const tokenFingerprint = await hmacFingerprint(HMAC_SECRET, "token", TOKEN_C);
    expect(db.fingerprints.get(tokenFingerprint).user_id).toBe(ownerId);
    const resolved = await identityResolvePublic(publicResolveRequest(TOKEN_C), configured(db));
    expect((await resolved.json()).userId).toBe(ownerId);

    // 设备键跟着改指：下次启动即便不带口令，也是本人。
    const deviceFingerprint = await hmacFingerprint(HMAC_SECRET, "device_key", OTHER_DEVICE_KEY);
    expect(db.fingerprints.get(deviceFingerprint).user_id).toBe(ownerId);
    const reboot = await (await publicBind({ token: TOKEN_C, deviceKey: OTHER_DEVICE_KEY }, configured(db))).json();
    expect(reboot.userId).toBe(ownerId);

    // 记账：用了一次、最近使用时间有值、失败计数清零。
    const [row] = [...db.codes.values()];
    expect(row.use_count).toBe(1);
    expect(row.last_used_at).toMatch(/^\d{4}-\d{2}-\d{2}T\d{2}:\d{2}:\d{2}\.\d{6}Z$/);
    expect(db.attempts.size).toBe(0);
  });

  it("错误口令：404、记一次失败，且明文不落库", async () => {
    const db = new RecoveryD1();
    await seededCode(db);

    const response = await recoverCode({ p_code: WRONG_CODE, p_device_key: OTHER_DEVICE_KEY }, configured(db), { token: TOKEN_C });
    expect(response.status).toBe(404);
    const body = await response.json();
    expect(body.error).toBe("code_not_found");
    expect(body.attemptsLeft).toBe(4);

    // 失败记在请求 token 的指纹前缀上（不可逆），不是明文、也不是号。
    const subject = `req:${(await hmacFingerprint(HMAC_SECRET, "token", TOKEN_C)).slice(0, 16)}`;
    expect(db.attempts.get(subject).failures).toBe(1);
    expect(db.attempts.get(subject).locked_until).toBe(null);
    for (const key of db.attempts.keys()) expect(key).not.toContain(TOKEN_C);
    for (const value of db.boundStrings()) expect(value).not.toContain(WRONG_CODE);
  });

  it("连错 5 次锁 15 分钟：第 6 次直接 429，锁着的时候连正确口令都不再比对", async () => {
    const db = new RecoveryD1();
    await seededCode(db);

    for (let index = 0; index < 4; index += 1) {
      const wrong = await recoverCode({ p_code: WRONG_CODE }, configured(db), { token: TOKEN_C });
      expect(wrong.status).toBe(404);
    }
    const fifth = await recoverCode({ p_code: WRONG_CODE }, configured(db), { token: TOKEN_C });
    expect(fifth.status).toBe(404);
    expect((await fifth.json()).attemptsLeft).toBe(0);

    const locked = await recoverCode({ p_code: CODE_A }, configured(db), { token: TOKEN_C });
    expect(locked.status).toBe(429);
    const body = await locked.json();
    expect(body.error).toBe("too_many_attempts");
    expect(body.retryAfter).toBeGreaterThan(0);
    expect(locked.headers.get("Retry-After")).toBe(String(body.retryAfter));

    // 另一台设备（另一根 token）有自己的计数，不受牵连。
    const other = await recoverCode({ p_code: CODE_A }, configured(db), { token: TOKEN_B, ip: "198.51.100.9" });
    expect(other.status).toBe(200);
  });

  it("不带 token 连续猜错也会锁：每次换一个口令不能把计数冲掉", async () => {
    // 这条盯的是一个真漏洞：锁定键早先没带 token 时退化成**口令指纹**，于是「每换一个口令开一个新桶」，
    // 5 次锁定形同不存在 —— 而找回这条路绝大多数请求恰恰不带 token（口令就是钥匙）。
    // 现在没 token 时按来源 IP 记，所以同一个 IP 换 5 个不同的错口令也必须被锁住。
    const db = new RecoveryD1();
    await seededCode(db);
    const ip = "203.0.113.77";

    for (let index = 0; index < 5; index += 1) {
      const wrong = await recoverCode({ p_code: `${WRONG_CODE}-${index}` }, configured(db), { ip });
      expect(wrong.status).toBe(404);
    }
    // 第 6 次：换一个全新的口令（新指纹），仍然要被挡住。
    const locked = await recoverCode({ p_code: `${WRONG_CODE}-six` }, configured(db), { ip });
    expect(locked.status).toBe(429);
    expect((await locked.json()).error).toBe("too_many_attempts");

    // 另一个 IP 不受牵连（不能因为一个出口被人乱试就把整片锁死）。
    const otherIp = await recoverCode({ p_code: CODE_A }, configured(db), { ip: "203.0.113.99" });
    expect(otherIp.status).toBe(200);
  });
  it("没设过口令的人找回：404，不是 403 也不是 500", async () => {
    const db = new RecoveryD1();
    await publicBind({ token: TOKEN_A }, configured(db));
    const response = await recoverCode({ p_code: CODE_A }, configured(db), { token: TOKEN_C });
    expect(response.status).toBe(404);
    expect((await response.json()).error).toBe("code_not_found");
    expect(db.codes.size).toBe(0);
  });

  it("口令已被别的身份占用：409 code_taken，一行都不改", async () => {
    const db = new RecoveryD1();
    await seededCode(db);
    await publicBind({ token: TOKEN_B }, configured(db));
    const [before] = [...db.codes.values()];

    const taken = await setCode({ p_code: CODE_A }, configured(db), { token: TOKEN_B });
    expect(taken.status).toBe(409);
    expect(await taken.json()).toEqual({ error: "code_taken" });
    expect(db.codes.size).toBe(1);
    expect([...db.codes.values()][0].user_id).toBe(before.user_id);
  });

  it("没有任何口令经控制台漏出去", async () => {
    const db = new RecoveryD1();
    await seededCode(db);
    const written = [];
    const originals = { log: console.log, warn: console.warn, error: console.error, info: console.info };
    for (const key of Object.keys(originals)) {
      console[key] = (...parts) => { written.push(parts.map((part) => String(part)).join(" ")); };
    }
    try {
      await recoverCode({ p_code: WRONG_CODE }, configured(db), { token: TOKEN_C });
      await recoverCode({ p_code: CODE_A, p_device_key: OTHER_DEVICE_KEY }, configured(db), { token: TOKEN_C });
      await setCode({ p_code: CODE_B }, configured(db), { token: TOKEN_A });
    } finally {
      Object.assign(console, originals);
    }
    const logs = written.join("\n");
    expect(logs).not.toContain(CODE_A);
    expect(logs).not.toContain(CODE_B);
    expect(logs).not.toContain(WRONG_CODE);
  });

  it("没带 token 设码 → 401；认不出的 token → 400；太短的口令 → 400", async () => {
    const db = new RecoveryD1();
    await publicBind({ token: TOKEN_A }, configured(db));

    expect((await setCode({ p_code: CODE_A }, configured(db))).status).toBe(401);
    const unknown = await setCode({ p_code: CODE_A }, configured(db), { token: TOKEN_C });
    expect(unknown.status).toBe(400);
    expect(await unknown.json()).toEqual({ error: "unknown_identity" });

    const shortCode = await setCode({ p_code: "short" }, configured(db), { token: TOKEN_A });
    expect(shortCode.status).toBe(400);
    expect(await shortCode.json()).toEqual({ error: "code_too_short" });
    expect(db.codes.size).toBe(0);
  });

  it("入口只认这两条路径，别的路径让给后面的路由表", async () => {
    const db = new RecoveryD1();
    const env = configured(db);
    expect(await identityCodeWrite(new Request("https://edge.test/api/v1/nope"), env)).toBeNull();
    expect(await identityCodeSet(new Request("https://edge.test/api/v1/identity-code/recover"), env)).toBeNull();
    const get = await identityCodeWrite(new Request("https://edge.test/api/v1/identity-code", { method: "GET" }), env);
    expect(get.status).toBe(405);
    expect(get.headers.get("Allow")).toBe("POST");
  });
});

// ---------------------------------------------------------------------------------------------
// 旧恢复码兼容（migrations/0051）：Supabase `private.identity_codes` 的历史 bcrypt 记录。
//
// 旧表是 `(code_hash = bcrypt($2a$06$...), token, created_at, last_used_at)`，一个 token 可以有
// 多条旧码。导入时已经用 HMAC(token) 换成 user_id（token 不进 D1）。校验成功后必须：消费旧行
// （不能重放）→ 升级为 0026 的 HMAC 指纹行 → 走既有 token 收养 / 设备键改指 / 计数语义。
// ---------------------------------------------------------------------------------------------

const LEGACY_CODE_A = "fixture-legacy-code-old-0001";
const LEGACY_CODE_B = "fixture-legacy-code-old-0002";
// 用固定盐生成的真实 $2a$06$ bcrypt 验证器（仅测试夹具，不是任何真实用户的码）。
const LEGACY_HASH_A = "$2a$06$abcdefghijklmnopqrstuuGu6V1jpeKq4DPNDtuic2uxfHADkpGK.";
const LEGACY_HASH_B = "$2a$06$abcdefghijklmnopqrstuu7G36ZGEEofAIgiWLQhjd7r6Csjgan52";
const LEGACY_STAMP = "2026-12-08T01:02:03.000000Z";
// 边缘 tab 的旧码（Supabase `btrim` 只去空格，tab 属于码本身）与超过 200 字符的旧码。
const LEGACY_CODE_TAB = "\tfixture-legacy-tab-code-0001\t";
const LEGACY_HASH_TAB = "$2a$04$abcdefghijklmnopqrstuuoC0n7U3hJRzBBJUtedzRpEuCjwTSLW6";
const LEGACY_CODE_LONG = "fixture-legacy-long-" + "x".repeat(201);
const LEGACY_HASH_LONG = "$2a$04$abcdefghijklmnopqrstuuDaL83x/R1xZ672U3knn/VCt0GMEKJG6";

async function seedLegacy(
  db,
  { token = TOKEN_A, deviceKey = DEVICE_KEY, codeHash = LEGACY_HASH_A, createdAt = LEGACY_STAMP } = {},
) {
  const owner = await (await publicBind({ token, deviceKey }, configured(db))).json();
  const userId = String(owner.userId);
  db.legacy.set(codeHash, {
    code_hash: codeHash,
    user_id: userId,
    created_at: createdAt,
    last_used_at: null,
  });
  return userId;
}

describe("legacy recovery codes (0051)", () => {
  it("旧 bcrypt 码成功：消费旧行、升级为 0026 指纹、新设备 token / 设备键改指", async () => {
    const db = new RecoveryD1();
    const ownerId = await seedLegacy(db);

    // 换机：新 token 先绑成另一个影子号。
    const fresh = await (await publicBind({ token: TOKEN_C, deviceKey: OTHER_DEVICE_KEY }, configured(db))).json();
    expect(String(fresh.userId)).not.toBe(ownerId);

    const response = await recoverCode(
      { p_code: LEGACY_CODE_A, p_device_key: OTHER_DEVICE_KEY },
      configured(db),
      { token: TOKEN_C },
    );
    const text = await response.text();
    expect(response.status).toBe(200);
    const body = JSON.parse(text);
    expect(String(body.userId)).toBe(ownerId);
    expect(body.via).toBe("recovery");
    expect(body.has_password).toBe(true);
    // 回包里没有明文、没有 bcrypt 哈希。
    expect(text).not.toContain(LEGACY_CODE_A);
    expect(text).not.toContain(LEGACY_HASH_A);

    // 旧行被消费；升级出来的新行是同一个明文的 HMAC 指纹。
    expect(db.legacy.size).toBe(0);
    const row = db.codes.get(ownerId);
    expect(row.code_fingerprint).toBe(await hmacFingerprint(HMAC_SECRET, "recovery", LEGACY_CODE_A));
    expect(row.created_at).toBe(LEGACY_STAMP);
    expect(row.use_count).toBe(1);
    expect(row.last_used_at).toMatch(/^\d{4}-\d{2}-\d{2}T\d{2}:\d{2}:\d{2}\.\d{6}Z$/);

    // 新 token / 设备键都指向老号。
    const tokenFingerprint = await hmacFingerprint(HMAC_SECRET, "token", TOKEN_C);
    expect(db.fingerprints.get(tokenFingerprint).user_id).toBe(ownerId);
    const deviceFingerprint = await hmacFingerprint(HMAC_SECRET, "device_key", OTHER_DEVICE_KEY);
    expect(db.fingerprints.get(deviceFingerprint).user_id).toBe(ownerId);
    const reboot = await (await publicBind({ token: TOKEN_C, deviceKey: OTHER_DEVICE_KEY }, configured(db))).json();
    expect(String(reboot.userId)).toBe(ownerId);

    // 绑定参数里也没有明文或 bcrypt 哈希（哈希只从库里读出来做比较）。
    for (const value of db.boundStrings()) {
      expect(value).not.toContain(LEGACY_CODE_A);
      expect(value).not.toContain(LEGACY_HASH_A);
    }
  });

  it("旧码错：404、计一次失败，旧行不被消费", async () => {
    const db = new RecoveryD1();
    await seedLegacy(db);

    const response = await recoverCode(
      { p_code: WRONG_CODE, p_device_key: OTHER_DEVICE_KEY },
      configured(db),
      { token: TOKEN_C },
    );
    expect(response.status).toBe(404);
    expect(await response.json()).toEqual({ error: "code_not_found", attemptsLeft: 4 });
    expect(db.legacy.size).toBe(1);
    expect(db.codes.size).toBe(0);
    const subject = `req:${(await hmacFingerprint(HMAC_SECRET, "token", TOKEN_C)).slice(0, 16)}`;
    expect(db.attempts.get(subject).failures).toBe(1);
    for (const value of db.boundStrings()) {
      expect(value).not.toContain(WRONG_CODE);
      expect(value).not.toContain(LEGACY_HASH_A);
    }
  });

  it("已消费：升级后删掉新行，旧 bcrypt 码不能重放", async () => {
    const db = new RecoveryD1();
    const ownerId = await seedLegacy(db);

    const first = await recoverCode({ p_code: LEGACY_CODE_A }, configured(db), { token: TOKEN_C });
    expect(first.status).toBe(200);
    expect(db.legacy.size).toBe(0);

    // 模拟新行也不存在了（例如身份被改码覆盖）——旧 bcrypt 记录已经被消费，不能再认回。
    db.codes.delete(ownerId);
    const replay = await recoverCode(
      { p_code: LEGACY_CODE_A },
      configured(db),
      { token: TOKEN_B, ip: "198.51.100.66" },
    );
    expect(replay.status).toBe(404);
    expect((await replay.json()).error).toBe("code_not_found");
    expect(db.codes.size).toBe(0);
  });

  it("升级后再次使用走 0026 新码语义：不查旧 bcrypt，use_count 递增", async () => {
    const db = new RecoveryD1();
    const ownerId = await seedLegacy(db);

    const first = await recoverCode({ p_code: LEGACY_CODE_A }, configured(db), { token: TOKEN_C });
    expect(first.status).toBe(200);
    expect(db.legacy.size).toBe(0);

    const second = await recoverCode({ p_code: LEGACY_CODE_A }, configured(db), { token: TOKEN_B });
    expect(second.status).toBe(200);
    expect(String((await second.json()).userId)).toBe(ownerId);
    expect(db.codes.get(ownerId).use_count).toBe(2);
    expect(db.legacy.size).toBe(0);
  });

  it("整体恢复口仍保留 20/min/IP 限速（新码命中也不例外）", async () => {
    const db = new RecoveryD1();
    const ownerId = await seededCode(db, { code: CODE_B });
    const ip = "198.51.100.140";
    for (let index = 0; index < 20; index += 1) {
      const ok = await recoverCode({ p_code: CODE_B }, configured(db), { ip });
      expect(ok.status).toBe(200);
      expect(String((await ok.json()).userId)).toBe(String(ownerId));
    }
    const limited = await recoverCode({ p_code: CODE_B }, configured(db), { ip });
    expect(limited.status).toBe(429);
    expect((await limited.json()).error).toBe("rate_limited");
  });

  it("旧码同样受 5 次失败 / 15 分钟锁定约束：第 6 次正确旧码也 429", async () => {
    const db = new RecoveryD1();
    await seedLegacy(db);

    for (let index = 0; index < 5; index += 1) {
      const wrong = await recoverCode({ p_code: `${WRONG_CODE}-${index}` }, configured(db), { token: TOKEN_C });
      expect(wrong.status).toBe(404);
    }
    const locked = await recoverCode({ p_code: LEGACY_CODE_A }, configured(db), { token: TOKEN_C });
    expect(locked.status).toBe(429);
    const body = await locked.json();
    expect(body.error).toBe("too_many_attempts");
    expect(body.retryAfter).toBeGreaterThan(0);
    // 锁着期间旧行不能被消费。
    expect(db.legacy.size).toBe(1);
    expect(db.codes.size).toBe(0);
  });

  it("旧码扫描另受更紧的 IP 预算（8/min）约束；新码路径不消耗这份预算", async () => {
    const db = new RecoveryD1();
    await seedLegacy(db);
    const ip = "198.51.100.77";
    for (let index = 0; index < 8; index += 1) {
      const token = `fixture-ip-throttle-token-0000${String(index).padStart(2, "0")}`;
      const response = await recoverCode({ p_code: WRONG_CODE }, configured(db), { token, ip });
      expect(response.status).toBe(404);
    }
    const limited = await recoverCode(
      { p_code: LEGACY_CODE_A },
      configured(db),
      { token: "fixture-ip-throttle-token-last", ip },
    );
    expect(limited.status).toBe(429);
    expect((await limited.json()).error).toBe("rate_limited");
    expect(db.legacy.size).toBe(1);

    // 同一 IP 的新码命中在 legacy 闸门之前返回，既不被旧码 IP 预算拦住，也不碰旧码表。
    await seededCode(db, { token: TOKEN_C, deviceKey: OTHER_DEVICE_KEY, code: CODE_B });
    const before = db.legacyQueries.length;
    const fresh = await recoverCode({ p_code: CODE_B }, configured(db), { token: TOKEN_C, ip });
    expect(fresh.status).toBe(200);
    expect(db.legacyQueries.length).toBe(before);
  });

  it("一个身份有多条旧码：任一旧码成功会清光该身份的全部旧行", async () => {
    const db = new RecoveryD1();
    const ownerId = await seedLegacy(db);
    db.legacy.set(LEGACY_HASH_B, {
      code_hash: LEGACY_HASH_B,
      user_id: ownerId,
      created_at: "2026-12-09T01:02:03.000000Z",
      last_used_at: null,
    });

    const recovered = await recoverCode({ p_code: LEGACY_CODE_B }, configured(db), { token: TOKEN_C });
    expect(recovered.status).toBe(200);
    expect(db.legacy.size).toBe(0);
    expect(db.codes.get(ownerId).code_fingerprint).toBe(
      await hmacFingerprint(HMAC_SECRET, "recovery", LEGACY_CODE_B),
    );

    // 另一个旧码随旧行一起失效（一个身份只有一个活码，与 0026 口径一致）。
    const stale = await recoverCode({ p_code: LEGACY_CODE_A }, configured(db), { token: TOKEN_B, ip: "198.51.100.88" });
    expect(stale.status).toBe(404);
  });

  it("设了新码：旧 bcrypt 行立即清掉，旧码失效，新码成功", async () => {
    const db = new RecoveryD1();
    const ownerId = await seedLegacy(db);

    const changed = await setCode({ p_code: CODE_B }, configured(db), { token: TOKEN_A });
    expect(changed.status).toBe(200);
    expect(db.legacy.size).toBe(0);

    const old = await recoverCode(
      { p_code: LEGACY_CODE_A },
      configured(db),
      { token: TOKEN_C, ip: "198.51.100.89" },
    );
    expect(old.status).toBe(404);

    const fresh = await recoverCode(
      { p_code: CODE_B },
      configured(db),
      { token: TOKEN_C, ip: "198.51.100.90" },
    );
    expect(fresh.status).toBe(200);
    expect(String((await fresh.json()).userId)).toBe(ownerId);
  });

  it("带 token 恢复：先按 token 当前 user_id 只扫该用户的旧行", async () => {
    const db = new RecoveryD1();
    await seedLegacy(db);
    // 另一个用户的旧行也在表里；带 token A 时应该直接命中 A 的行、不做全局扫描。
    const other = await (await publicBind({ token: TOKEN_B, deviceKey: OTHER_DEVICE_KEY }, configured(db))).json();
    db.legacy.set(LEGACY_HASH_B, {
      code_hash: LEGACY_HASH_B,
      user_id: String(other.userId),
      created_at: "2026-12-09T01:02:03.000000Z",
      last_used_at: null,
    });

    const response = await recoverCode({ p_code: LEGACY_CODE_A }, configured(db), { token: TOKEN_A });
    expect(response.status).toBe(200);
    expect(db.legacyQueries.some((query) => query.sql.includes("WHERE user_id = ?"))).toBe(true);
    const globalQueries = db.legacyQueries.filter(
      (query) => query.sql.includes("ORDER BY created_at DESC LIMIT ?") && !query.sql.includes("WHERE user_id = ?"),
    );
    expect(globalQueries).toHaveLength(0);
  });

  it("旧码表超过扫描上限：旧码路径 503、不记失败，新码路径不受影响", async () => {
    const db = new RecoveryD1();
    await seedLegacy(db);
    // 再塞 MAX 行（与已有 1 行合计 > 上限）。fake 不校验 CHECK，只需唯一 code_hash。
    for (let index = 0; index < LEGACY_RECOVERY_MAX_ROWS; index += 1) {
      const hash = "$2a$06$" + String(index).padStart(53, "0");
      db.legacy.set(hash, {
        code_hash: hash,
        user_id: "10001",
        created_at: `2026-12-08T01:02:03.${String(index).padStart(6, "0")}Z`,
        last_used_at: null,
      });
    }
    const overflow = await recoverCode({ p_code: LEGACY_CODE_A }, configured(db), { ip: "198.51.100.120" });
    expect(overflow.status).toBe(503);
    expect((await overflow.json()).error).toBe("recovery_unavailable");
    expect(db.attempts.size).toBe(0);

    // 设码在旧表过大时 fail-closed（避免跳过的碰撞检查）。
    const set = await setCode({ p_code: CODE_B }, configured(db), { token: TOKEN_A });
    expect(set.status).toBe(503);
    expect((await set.json()).error).toBe("write_failed");

    // 另一份库里只有新码、旧表也过大：新码恢复应先命中新指纹，不触碰旧表上限。
    const fresh = new RecoveryD1();
    const newOwner = await seededCode(fresh, { code: CODE_B });
    for (let index = 0; index < LEGACY_RECOVERY_MAX_ROWS; index += 1) {
      const hash = "$2a$06$" + String(index).padStart(53, "0");
      fresh.legacy.set(hash, {
        code_hash: hash,
        user_id: "10002",
        created_at: `2026-12-08T01:02:03.${String(index).padStart(6, "0")}Z`,
        last_used_at: null,
      });
    }
    const ok = await recoverCode({ p_code: CODE_B }, configured(fresh), { token: TOKEN_C, ip: "198.51.100.121" });
    expect(ok.status).toBe(200);
    expect(String((await ok.json()).userId)).toBe(String(newOwner));
  });

  it("旧码表正好在上限内仍可恢复（96 行边界）", async () => {
    const db = new RecoveryD1();
    const ownerId = await seedLegacy(db, { createdAt: "2026-12-10T00:00:00.000000Z" });
    for (let index = 0; index < LEGACY_RECOVERY_MAX_ROWS - 1; index += 1) {
      const hash = "$2a$06$" + String(index).padStart(53, "0");
      db.legacy.set(hash, {
        code_hash: hash,
        user_id: "10002",
        created_at: `2026-12-08T01:02:03.${String(index).padStart(6, "0")}Z`,
        last_used_at: null,
      });
    }
    expect(db.legacy.size).toBe(LEGACY_RECOVERY_MAX_ROWS);
    const response = await recoverCode({ p_code: LEGACY_CODE_A }, configured(db), { ip: "198.51.100.122" });
    expect(response.status).toBe(200);
    expect(String((await response.json()).userId)).toBe(ownerId);
    // 只消费了老身份那一行，其它身份的旧行不动。
    expect(db.legacy.size).toBe(LEGACY_RECOVERY_MAX_ROWS - 1);
  });

  it("带影子 token + 旧设备键：按设备键指向的老身份收窄，不做全局扫描", async () => {
    const db = new RecoveryD1();
    const ownerId = await seedLegacy(db); // 旧身份: TOKEN_A + DEVICE_KEY
    const shadow = await (await publicBind({ token: TOKEN_C, deviceKey: OTHER_DEVICE_KEY }, configured(db))).json();
    expect(String(shadow.userId)).not.toBe(ownerId);

    const response = await recoverCode(
      { p_code: LEGACY_CODE_A, p_device_key: DEVICE_KEY },
      configured(db),
      { token: TOKEN_C, ip: "198.51.100.130" },
    );
    expect(response.status).toBe(200);
    expect(String((await response.json()).userId)).toBe(ownerId);
    const userQueries = db.legacyQueries.filter((query) => query.sql.includes("WHERE user_id = ?"));
    expect(userQueries.length).toBeGreaterThanOrEqual(2); // token 影子号 + device_key 老身份
    const globalQueries = db.legacyQueries.filter(
      (query) => query.sql.includes("ORDER BY created_at DESC LIMIT ?") && !query.sql.includes("WHERE user_id = ?"),
    );
    expect(globalQueries).toHaveLength(0);
  });

  it("匿名 + 旧设备键：同样按设备键收窄，旧码可恢复", async () => {
    const db = new RecoveryD1();
    const ownerId = await seedLegacy(db);
    const response = await recoverCode(
      { p_code: LEGACY_CODE_A, p_device_key: DEVICE_KEY },
      configured(db),
      { ip: "198.51.100.131" },
    );
    expect(response.status).toBe(200);
    expect(String((await response.json()).userId)).toBe(ownerId);
    const globalQueries = db.legacyQueries.filter(
      (query) => query.sql.includes("ORDER BY created_at DESC LIMIT ?") && !query.sql.includes("WHERE user_id = ?"),
    );
    expect(globalQueries).toHaveLength(0);
  });

  it("异常 cost 的旧行不做 bcrypt（直接跳过，不拖死 Worker）", async () => {
    const db = new RecoveryD1();
    const owner = await (await publicBind({ token: TOKEN_A, deviceKey: DEVICE_KEY }, configured(db))).json();
    db.legacy.set("$2a$31$" + "0".repeat(53), {
      code_hash: "$2a$31$" + "0".repeat(53),
      user_id: String(owner.userId),
      created_at: LEGACY_STAMP,
      last_used_at: null,
    });
    const response = await recoverCode({ p_code: WRONG_CODE }, configured(db), { ip: "198.51.100.132" });
    expect(response.status).toBe(404);
    expect((await response.json()).error).toBe("code_not_found");
  });

  it("超过 72 字节且尾部带空白的旧码：trimmed/raw 只比一次，仍能匹配", async () => {
    const db = new RecoveryD1();
    const longCode = "fixture-legacy-long-" + "y".repeat(80) + "   ";
    const trimmed = longCode.trim();
    const hash = hashSync(trimmed, 4);
    const owner = await (await publicBind({ token: TOKEN_A, deviceKey: DEVICE_KEY }, configured(db))).json();
    db.legacy.set(hash, {
      code_hash: hash,
      user_id: String(owner.userId),
      created_at: LEGACY_STAMP,
      last_used_at: null,
    });
    const response = await recoverCode({ p_code: longCode }, configured(db), { ip: "198.51.100.133" });
    expect(response.status).toBe(200);
    expect(String((await response.json()).userId)).toBe(String(owner.userId));
  });

  it("设新码撞上别人的旧 bcrypt 明文：409 code_taken，不泄露、不改行；撞自己的旧码允许", async () => {
    const db = new RecoveryD1();
    const ownerId = await seedLegacy(db);
    await publicBind({ token: TOKEN_B, deviceKey: OTHER_DEVICE_KEY }, configured(db));

    const taken = await setCode({ p_code: LEGACY_CODE_A }, configured(db), { token: TOKEN_B });
    expect(taken.status).toBe(409);
    expect(await taken.json()).toEqual({ error: "code_taken" });
    expect(db.legacy.size).toBe(1);
    expect(db.codes.size).toBe(0);

    // 同一个身份把自己的旧码重新设一遍：允许，并顺手消费旧行。
    const own = await setCode({ p_code: LEGACY_CODE_A }, configured(db), { token: TOKEN_A });
    expect(own.status).toBe(200);
    expect(db.legacy.size).toBe(0);
    expect(db.codes.get(ownerId).code_fingerprint).toBe(
      await hmacFingerprint(HMAC_SECRET, "recovery", LEGACY_CODE_A),
    );
  });

  it("0051 表缺失：新码设置 / 恢复照常，旧码按未命中 404", async () => {
    const db = new LegacyMissingD1();
    const ownerId = await seedLegacy(db);
    const fresh = await (await publicBind({ token: TOKEN_C, deviceKey: OTHER_DEVICE_KEY }, configured(db))).json();
    expect(String(fresh.userId)).not.toBe(ownerId);

    const old = await recoverCode({ p_code: LEGACY_CODE_A }, configured(db), { token: TOKEN_C });
    expect(old.status).toBe(404);
    expect((await old.json()).error).toBe("code_not_found");

    const set = await setCode({ p_code: CODE_B }, configured(db), { token: TOKEN_A });
    expect(set.status).toBe(200);
    const recovered = await recoverCode({ p_code: CODE_B }, configured(db), { token: TOKEN_C });
    expect(recovered.status).toBe(200);
    expect(String((await recovered.json()).userId)).toBe(ownerId);
  });

  it("旧码边缘 tab 空白：raw 候选也能匹配（btrim 只去空格）", async () => {
    const db = new RecoveryD1();
    const owner = await (await publicBind({ token: TOKEN_A, deviceKey: DEVICE_KEY }, configured(db))).json();
    db.legacy.set(LEGACY_HASH_TAB, {
      code_hash: LEGACY_HASH_TAB,
      user_id: String(owner.userId),
      created_at: LEGACY_STAMP,
      last_used_at: null,
    });
    const response = await recoverCode({ p_code: LEGACY_CODE_TAB }, configured(db), { token: TOKEN_C });
    expect(response.status).toBe(200);
    expect(String((await response.json()).userId)).toBe(String(owner.userId));
  });

  it("旧码超过 200 字符：recover 兼容并可升级复用；新码设置仍拒绝", async () => {
    const db = new RecoveryD1();
    const ownerId = await seedLegacy(db, { codeHash: LEGACY_HASH_LONG });

    const tooLong = await setCode({ p_code: LEGACY_CODE_LONG }, configured(db), { token: TOKEN_A });
    expect(tooLong.status).toBe(400);
    expect((await tooLong.json()).error).toBe("code_too_long");

    const first = await recoverCode({ p_code: LEGACY_CODE_LONG }, configured(db), { token: TOKEN_C });
    expect(first.status).toBe(200);
    const second = await recoverCode({ p_code: LEGACY_CODE_LONG }, configured(db), { token: TOKEN_B });
    expect(second.status).toBe(200);
    expect(db.codes.get(ownerId).use_count).toBe(2);
  });

  it("并发：新码已写入后旧码恢复不覆盖新指纹、也不把使用计到新码上", async () => {
    const db = new RecoveryD1();
    const ownerId = await seedLegacy(db);
    const changed = await setCode({ p_code: CODE_B }, configured(db), { token: TOKEN_A });
    expect(changed.status).toBe(200);
    // 模拟旧码恢复在 codeSet 提交前就读到了旧行、之后才落 batch 的竞态。
    db.legacy.set(LEGACY_HASH_A, {
      code_hash: LEGACY_HASH_A,
      user_id: ownerId,
      created_at: LEGACY_STAMP,
      last_used_at: null,
    });

    const recovered = await recoverCode({ p_code: LEGACY_CODE_A }, configured(db), { token: TOKEN_C });
    expect(recovered.status).toBe(200);
    expect(db.legacy.size).toBe(0);
    const row = db.codes.get(ownerId);
    expect(row.code_fingerprint).toBe(await hmacFingerprint(HMAC_SECRET, "recovery", CODE_B));
    expect(row.use_count).toBe(0);
  });

  it("换码不覆盖 created_at（fake 与真实 ON CONFLICT 语义一致）", async () => {
    const db = new RecoveryD1();
    const ownerId = await seedLegacy(db);
    await setCode({ p_code: CODE_A }, configured(db), { token: TOKEN_A });
    const created = db.codes.get(ownerId).created_at;
    await new Promise((resolve) => setTimeout(resolve, 2));
    await setCode({ p_code: CODE_B }, configured(db), { token: TOKEN_A });
    const row = db.codes.get(ownerId);
    expect(row.created_at).toBe(created);
    expect(row.code_fingerprint).toBe(await hmacFingerprint(HMAC_SECRET, "recovery", CODE_B));
  });

  it("旧码明文与 bcrypt 哈希都不经控制台 / 回包泄漏", async () => {
    const db = new RecoveryD1();
    await seedLegacy(db);
    const written = [];
    const originals = { log: console.log, warn: console.warn, error: console.error, info: console.info };
    for (const key of Object.keys(originals)) {
      console[key] = (...parts) => { written.push(parts.map((part) => String(part)).join(" ")); };
    }
    let texts = "";
    try {
      const wrong = await recoverCode({ p_code: WRONG_CODE }, configured(db), { token: TOKEN_C });
      texts += await wrong.text();
      const right = await recoverCode({ p_code: LEGACY_CODE_A }, configured(db), { token: TOKEN_C });
      texts += await right.text();
    } finally {
      Object.assign(console, originals);
    }
    expect(written.join("\n")).not.toContain(LEGACY_CODE_A);
    expect(written.join("\n")).not.toContain(LEGACY_HASH_A);
    expect(texts).not.toContain(LEGACY_CODE_A);
    expect(texts).not.toContain(LEGACY_HASH_A);
  });
});
