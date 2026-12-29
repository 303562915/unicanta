import { describe, expect, it, vi } from "vitest";
import { createCipheriv, createDecipheriv, createHash, randomBytes } from "node:crypto";

const hoisted = vi.hoisted(() => ({ userId: "10003" }));

vi.mock("./user-email.js", () => ({
  ensureIdentity: async () => ({ userId: hoisted.userId, displayName: "" }),
}));

import { browserVault } from "./browser-vault.js";

function fakeDb(beforeBatch = null) {
  const rows = new Map();
  const legacyTokens = new Map();
  const vaultKeys = new Map();
  const throttle = new Map();
  return {
    rows,
    legacyTokens,
    vaultKeys,
    async batch(statements) {
      await beforeBatch?.(statements, rows, legacyTokens);
      const results = [];
      for (const statement of statements) results.push(await statement.run());
      return results;
    },
    prepare(sql) {
      let args = [];
      const stmt = {
        bind(...values) { args = values; return stmt; },
        async first() {
          if (sql.includes("SELECT payload, updated_at FROM browser_vault")) {
            return rows.get(args[0]) ?? null;
          }
          if (sql.includes("SELECT payload FROM browser_vault")) {
            return rows.get(args[0]) ? { payload: rows.get(args[0]).payload } : null;
          }
          if (sql.includes("SELECT token_ciphertext FROM browser_vault_legacy_token")) {
            return legacyTokens.get(args[0])
              ? { token_ciphertext: legacyTokens.get(args[0]) }
              : null;
          }
          if (sql.includes("SELECT key_ciphertext FROM browser_vault_keys")) {
            return vaultKeys.get(args[0])
              ? { key_ciphertext: vaultKeys.get(args[0]) }
              : null;
          }
          if (sql.includes("INSERT INTO write_throttle")) {
            const key = `${args[0]}\u0000${args[1]}`;
            const count = (throttle.get(key) ?? 0) + 1;
            throttle.set(key, count);
            return { count };
          }
          return null;
        },
        async run() {
          if (sql.includes("INSERT INTO browser_vault_keys")) {
            if (!vaultKeys.has(args[0])) vaultKeys.set(args[0], args[1]);
            return { meta: { changes: 1 } };
          }
          if (sql.includes("DELETE FROM browser_vault_keys")) {
            vaultKeys.delete(args[0]);
            return { meta: { changes: 1 } };
          }
          if (sql.includes("INSERT INTO browser_vault_legacy_token")) {
            if (sql.includes("WHERE EXISTS")) {
              const current = rows.get(args[3]);
              if (!current || current.payload !== args[4]
                  || (args.length > 5 && current.updated_at !== args[5])) {
                return { meta: { changes: 0 } };
              }
            }
            legacyTokens.set(args[0], args[1]);
            return { meta: { changes: 1 } };
          }
          if (sql.includes("INSERT INTO browser_vault (")) {
            rows.set(args[0], { payload: args[1], updated_at: args[2] });
            return { meta: { changes: 1 } };
          }
          if (sql.includes("UPDATE browser_vault SET payload")) {
            const current = rows.get(args[2]);
            if (args.length === 4) {
              if (!current || current.payload !== args[3]) return { meta: { changes: 0 } };
            } else if (!current || current.payload !== args[3] || current.updated_at !== args[4]) {
              return { meta: { changes: 0 } };
            }
            rows.set(args[2], { payload: args[0], updated_at: args[1] });
            return { meta: { changes: 1 } };
          }
          if (sql.includes("DELETE FROM browser_vault_legacy_token")) {
            legacyTokens.delete(args[0]);
            return { success: true };
          }
          if (sql.includes("DELETE FROM browser_vault")) {
            rows.delete(args[0]);
            return { success: true };
          }
          return { success: true };
        },
      };
      return stmt;
    },
  };
}

const envOf = (db) => ({ DB: db, IDENTITY_HMAC_SECRET: "secret" });

function request(method, body, token = "fixture-token") {
  return new Request("https://edge.test/api/v1/browser-vault", {
    method,
    headers: {
      Authorization: `Bearer ${token}`,
      ...(body ? { "Content-Type": "application/json" } : {}),
    },
    body: body ? JSON.stringify(body) : undefined,
  });
}

function encrypt(plain, key) {
  const iv = randomBytes(12);
  const cipher = createCipheriv("aes-256-gcm", key, iv);
  const ciphertext = Buffer.concat([cipher.update(plain, "utf8"), cipher.final()]);
  return Buffer.concat([iv, ciphertext, cipher.getAuthTag()]).toString("base64");
}

function decrypt(blob, key) {
  const bytes = Buffer.from(blob, "base64");
  const decipher = createDecipheriv("aes-256-gcm", key, bytes.subarray(0, 12));
  decipher.setAuthTag(bytes.subarray(bytes.length - 16));
  return Buffer.concat([
    decipher.update(bytes.subarray(12, bytes.length - 16)),
    decipher.final(),
  ]).toString("utf8");
}

async function decryptLegacyToken(ciphertext, env) {
  const key = createHash("sha256").update(`lv1:${env.IDENTITY_HMAC_SECRET}`, "utf8").digest();
  const blob = Buffer.from(ciphertext, "base64");
  const decipher = createDecipheriv("aes-256-gcm", key, blob.subarray(0, 12));
  decipher.setAuthTag(blob.subarray(blob.length - 16));
  return Buffer.concat([
    decipher.update(blob.subarray(12, blob.length - 16)),
    decipher.final(),
  ]).toString("utf8");
}

describe("browserVault D1 route", () => {
  it("saves, reads and clears encrypted payloads with their key token", async () => {
    const db = fakeDb();
    const env = envOf(db);
    const token = "fixture-token";

    const empty = await browserVault(request("GET", null, token), env);
    expect(await empty.json()).toEqual({ payload: null });

    const saved = await browserVault(request("POST", { payload: "ciphertext" }, token), env);
    expect(saved.status).toBe(200);
    expect(await saved.json()).toMatchObject({ ok: true });
    expect(db.rows.get("10003").payload).toBe("ciphertext");
    expect(await decryptLegacyToken(db.legacyTokens.get("10003"), env)).toBe(token);

    const loaded = await browserVault(request("GET", null, token), env);
    expect(await loaded.json()).toMatchObject({ payload: "ciphertext" });

    const cleared = await browserVault(request("DELETE", null, token), env);
    expect(await cleared.json()).toEqual({ ok: true });
    expect(db.rows.has("10003")).toBe(false);
    expect(db.legacyTokens.has("10003")).toBe(false);
  });

  it("remembers the current token after the client validates a restored vault", async () => {
    const db = fakeDb();
    const env = envOf(db);
    const token = "restored-device-token";
    db.rows.set("10003", { payload: "opaque-ciphertext", updated_at: "old" });

    const response = await browserVault(request("POST", {
      remember_token: true,
      expected_payload: "opaque-ciphertext",
    }, token), env);
    expect(response.status).toBe(200);
    expect(await decryptLegacyToken(db.legacyTokens.get("10003"), env)).toBe(token);
    expect(db.rows.get("10003").payload).toBe("opaque-ciphertext");
  });

  it("does not attach a restored token to a newer vault payload", async () => {
    const db = fakeDb();
    const env = envOf(db);
    const token = "restored-device-token";
    db.rows.set("10003", { payload: "newer-vault", updated_at: "new" });

    const response = await browserVault(request("POST", {
      remember_token: true,
      expected_payload: "older-vault",
    }, token), env);
    expect(response.status).toBe(409);
    expect(db.legacyTokens.has("10003")).toBe(false);
  });

  it("rejects an empty or oversized payload", async () => {
    const db = fakeDb();
    const env = envOf(db);
    expect((await browserVault(request("POST", { payload: "" }), env)).status).toBe(400);
    expect((await browserVault(request("POST", { payload: "x".repeat(200001) }), env)).status).toBe(413);
  });

  it("keeps a newer vault upload when it races a rekey", async () => {
    const db = fakeDb((_statements, rows) => {
      rows.set("10003", { payload: "newer-upload", updated_at: "newer" });
    });
    const env = envOf(db);
    const legacyToken = "original-device-token";
    const currentToken = "rotated-device-token";
    const legacyKey = createHash("sha256").update("lv1:secret", "utf8").digest();
    const oldVaultKey = createHash("sha256")
      .update(`unicanta-browser-vault-v1:${legacyToken}`, "utf8")
      .digest();
    db.rows.set("10003", {
      payload: encrypt('[{"host":"example.com","password":"pw"}]', oldVaultKey),
      updated_at: "old",
    });
    db.legacyTokens.set("10003", encrypt(legacyToken, legacyKey));

    const response = await browserVault(request("POST", { rekey: true }, currentToken), env);
    expect(response.status).toBe(409);
    expect(db.rows.get("10003").payload).toBe("newer-upload");
    expect(await decryptLegacyToken(db.legacyTokens.get("10003"), env)).toBe(legacyToken);
  });

  it("rekeys a legacy-token payload to the current token", async () => {
    const db = fakeDb();
    const env = envOf(db);
    const legacyToken = "12345678";
    const currentToken = "abcdefgh";
    const oldVaultKey = createHash("sha256")
      .update(`unicanta-browser-vault-v1:${legacyToken}`, "utf8")
      .digest();
    const currentVaultKey = createHash("sha256")
      .update(`unicanta-browser-vault-v1:${currentToken}`, "utf8")
      .digest();
    const originalPayload = encrypt('[{"host":"example.com","password":"pw"}]', oldVaultKey);
    const saved = await browserVault(request("POST", { payload: originalPayload }, legacyToken), env);
    expect(saved.status).toBe(200);

    const response = await browserVault(request("POST", { rekey: true }, currentToken), env);
    expect(response.status).toBe(200);

    const loaded = await browserVault(request("GET", null, currentToken), env);
    const body = await loaded.json();
    expect(decrypt(body.payload, currentVaultKey)).toBe('[{"host":"example.com","password":"pw"}]');
  });

  it("serves a saved vault after the device token changes", async () => {
    const db = fakeDb();
    const env = envOf(db);
    const oldToken = "old-device-token";
    const newToken = "new-device-token";
    const oldVaultKey = createHash("sha256")
      .update(`unicanta-browser-vault-v1:${oldToken}`, "utf8")
      .digest();
    const newVaultKey = createHash("sha256")
      .update(`unicanta-browser-vault-v1:${newToken}`, "utf8")
      .digest();
    const plain = '[{"host":"example.com","password":"pw"}]';
    const saved = await browserVault(request("POST", { payload: encrypt(plain, oldVaultKey) }, oldToken), env);
    expect(saved.status).toBe(200);
    expect(db.vaultKeys.has("10003")).toBe(true);

    const loaded = await browserVault(request("GET", null, newToken), env);
    const body = await loaded.json();
    expect(decrypt(body.payload, newVaultKey)).toBe(plain);

    const remembered = await browserVault(request("POST", {
      remember_token: true,
      expected_payload: body.payload,
    }, newToken), env);
    expect(remembered.status).toBe(200);
    expect(await decryptLegacyToken(db.legacyTokens.get("10003"), env)).toBe(newToken);
  });

  it("merges a new upload into the existing vault instead of replacing it", async () => {
    const db = fakeDb();
    const env = envOf(db);
    const oldToken = "old-device-token";
    const newToken = "new-device-token";
    const oldKey = createHash("sha256")
      .update(`unicanta-browser-vault-v1:${oldToken}`, "utf8")
      .digest();
    const newKey = createHash("sha256")
      .update(`unicanta-browser-vault-v1:${newToken}`, "utf8")
      .digest();
    const existing = JSON.stringify([
      { host: "a.example", username: "a", password: "1" },
      { host: "b.example", username: "b", password: "2" },
    ]);
    const incoming = JSON.stringify([
      { host: "c.example", username: "c", password: "3" },
    ]);
    expect((await browserVault(request("POST", { payload: encrypt(existing, oldKey) }, oldToken), env)).status).toBe(200);
    expect((await browserVault(request("POST", { payload: encrypt(incoming, newKey) }, newToken), env)).status).toBe(200);

    const loaded = await browserVault(request("GET", null, newToken), env);
    const body = await loaded.json();
    expect(JSON.parse(decrypt(body.payload, newKey)).map((entry) => entry.host).sort())
      .toEqual(["a.example", "b.example", "c.example"]);
  });

  it("deletes only the hosts explicitly listed by the client", async () => {
    const db = fakeDb();
    const env = envOf(db);
    const token = "device-token";
    const key = createHash("sha256")
      .update(`unicanta-browser-vault-v1:${token}`, "utf8")
      .digest();
    const existing = JSON.stringify([
      { host: "a.example", username: "a", password: "1" },
      { host: "b.example", username: "b", password: "2" },
      { host: "c.example", username: "c", password: "3" },
    ]);
    expect((await browserVault(request("POST", { payload: encrypt(existing, key) }, token), env)).status).toBe(200);
    const update = JSON.stringify([
      { host: "a.example", username: "a", password: "1" },
    ]);
    expect((await browserVault(request("POST", {
      payload: encrypt(update, key),
      deleted_hosts: ["b.example"],
    }, token), env)).status).toBe(200);

    const loaded = await browserVault(request("GET", null, token), env);
    const body = await loaded.json();
    expect(JSON.parse(decrypt(body.payload, key)).map((entry) => entry.host).sort())
      .toEqual(["a.example", "c.example"]);
  });
});
