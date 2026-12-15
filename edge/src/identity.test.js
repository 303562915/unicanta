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

  prepare(sql) {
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

function publicBindRequest(body, { ip = PUBLIC_IP, headers = {} } = {}) {
  return new Request("https://edge.test/api/v1/identity-bind", {
    method: "POST",
    headers: { "Content-Type": "application/json", "CF-Connecting-IP": ip, ...headers },
    body: JSON.stringify(body),
  });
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
