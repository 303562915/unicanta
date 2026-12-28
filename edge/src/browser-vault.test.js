import { describe, expect, it, vi } from "vitest";
import { createCipheriv, createHash, randomBytes } from "node:crypto";

const hoisted = vi.hoisted(() => ({ userId: "10003" }));

vi.mock("./user-email.js", () => ({
  ensureIdentity: async () => ({ userId: hoisted.userId, displayName: "" }),
}));

import { browserVault } from "./browser-vault.js";

function fakeDb() {
  const rows = new Map();
  const legacyTokens = new Map();
  const throttle = new Map();
  return {
    rows,
    legacyTokens,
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
          if (sql.includes("INSERT INTO write_throttle")) {
            const key = `${args[0]}\u0000${args[1]}`;
            const count = (throttle.get(key) ?? 0) + 1;
            throttle.set(key, count);
            return { count };
          }
          return null;
        },
        async run() {
          if (sql.includes("INSERT INTO browser_vault")) {
            rows.set(args[0], { payload: args[1], updated_at: args[2] });
            return { success: true };
          }
          if (sql.includes("UPDATE browser_vault SET payload")) {
            rows.set(args[2], { payload: args[0], updated_at: args[1] });
            return { success: true };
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

describe("browserVault D1 route", () => {
  it("saves, reads and clears encrypted payloads", async () => {
    const db = fakeDb();
    const env = envOf(db);

    const empty = await browserVault(request("GET"), env);
    expect(await empty.json()).toEqual({ payload: null });

    const saved = await browserVault(request("POST", { payload: "ciphertext" }), env);
    expect(saved.status).toBe(200);
    expect(await saved.json()).toMatchObject({ ok: true });
    expect(db.rows.get("10003").payload).toBe("ciphertext");

    const loaded = await browserVault(request("GET"), env);
    expect(await loaded.json()).toMatchObject({ payload: "ciphertext" });

    const cleared = await browserVault(request("DELETE"), env);
    expect(await cleared.json()).toEqual({ ok: true });
    expect(db.rows.has("10003")).toBe(false);
  });

  it("rejects an empty or oversized payload", async () => {
    const db = fakeDb();
    const env = envOf(db);
    expect((await browserVault(request("POST", { payload: "" }), env)).status).toBe(400);
    expect((await browserVault(request("POST", { payload: "x".repeat(200001) }), env)).status).toBe(413);
  });

  it("rekeys a legacy-token payload to the current token", async () => {
    const db = fakeDb();
    const env = envOf(db);
    const legacyToken = "12345678";
    const currentToken = "abcdefgh";
    const legacyKey = createHash("sha256").update(`lv1:secret`, "utf8").digest();
    const oldVaultKey = createHash("sha256")
      .update(`unicanta-browser-vault-v1:${legacyToken}`, "utf8")
      .digest();
    const currentVaultKey = createHash("sha256")
      .update(`unicanta-browser-vault-v1:${currentToken}`, "utf8")
      .digest();

    db.rows.set("10003", {
      payload: encrypt('[{"host":"example.com","password":"pw"}]', oldVaultKey),
      updated_at: "old",
    });
    db.legacyTokens.set("10003", encrypt(legacyToken, legacyKey));

    const response = await browserVault(request("POST", { rekey: true }, currentToken), env);
    expect(response.status).toBe(200);
    expect(db.legacyTokens.has("10003")).toBe(false);

    const stored = Buffer.from(db.rows.get("10003").payload, "base64");
    const decipher = await crypto.subtle.importKey("raw", currentVaultKey, "AES-GCM", false, ["decrypt"]);
    const plain = await crypto.subtle.decrypt(
      { name: "AES-GCM", iv: stored.subarray(0, 12), tagLength: 128 },
      decipher,
      stored.subarray(12),
    );
    expect(new TextDecoder().decode(plain)).toBe('[{"host":"example.com","password":"pw"}]');
  });
});
