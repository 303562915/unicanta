import { describe, expect, it } from "vitest";
import worker from "./index.js";
import { deriveUserId, hmacFingerprint, identityConfigured, resolveIdentity } from "./identity.js";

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
    // The loser's token is not recorded: only the device binding plus the winner's token exist.
    expect(db.fingerprints.size).toBe(2);
    const kinds = [...db.fingerprints.values()].map((row) => row.kind).sort();
    expect(kinds).toEqual(["device_key", "token"]);
    const storedTokens = [...db.fingerprints.values()].filter((row) => row.kind === "token");
    expect(storedTokens).toHaveLength(1);
    expect(storedTokens[0].user_id).toBe(firstBody.userId);
    // And repeat binding is still one row.
    await bind({ token: TOKEN_B, deviceKey: DEVICE_KEY }, configured(db));
    expect(db.fingerprints.size).toBe(2);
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
      expect(text).toMatch(/^\{"userId":"[0-9]+","displayName":"","source":"cloudflare","via":"(token|device)"\}$/);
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
