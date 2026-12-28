import { describe, expect, it, vi } from "vitest";

const hoisted = vi.hoisted(() => ({ userId: "10003" }));

vi.mock("./user-email.js", () => ({
  ensureIdentity: async () => ({ userId: hoisted.userId, displayName: "" }),
}));

import { browserVault } from "./browser-vault.js";

function fakeDb() {
  const rows = new Map();
  const throttle = new Map();
  return {
    rows,
    prepare(sql) {
      let args = [];
      const stmt = {
        bind(...values) { args = values; return stmt; },
        async first() {
          if (sql.includes("SELECT payload, updated_at FROM browser_vault")) {
            return rows.get(args[0]) ?? null;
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

function request(method, body) {
  return new Request("https://edge.test/api/v1/browser-vault", {
    method,
    headers: {
      Authorization: "Bearer fixture-token",
      ...(body ? { "Content-Type": "application/json" } : {}),
    },
    body: body ? JSON.stringify(body) : undefined,
  });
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
});
