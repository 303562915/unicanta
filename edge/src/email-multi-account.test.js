import { readFileSync } from "node:fs";
import { DatabaseSync } from "node:sqlite";
import { describe, expect, it, vi } from "vitest";

const hoisted = vi.hoisted(() => ({
  sent: [],
  owners: {
    "token-a-0123456789": "10001",
    "token-b-0123456789": "10002",
  },
}));

vi.mock("./identity.js", () => ({
  resolveIdentity: async (request) => {
    const token = (request.headers.get("Authorization") || "").replace(/^Bearer\s+/i, "").trim();
    const userId = hoisted.owners[token] || "";
    return userId ? { userId, displayName: "" } : null;
  },
  identityBindPublic: async (request) => {
    const body = await request.json();
    const token = String(body?.token || "");
    const deviceKey = String(body?.deviceKey || "");
    let userId = hoisted.owners[token] || (deviceKey === "device-a" ? "10001" : "");
    if (!userId) return new Response(JSON.stringify({ error: "bind_failed" }), { status: 503 });
    hoisted.owners[token] = userId;
    return new Response(JSON.stringify({ userId }), { status: 200 });
  },
  identityConfigured: () => true,
  hmacFingerprint: async (_secret, kind, value) => `${kind}:${value}`,
  bannedFingerprint: async () => false,
  adoptToken: async (_env, { fingerprint, userId }) => {
    hoisted.owners[fingerprint.replace(/^token:/, "")] = String(userId);
    return true;
  },
  adoptDeviceKey: async () => true,
  syncDeviceSession: async () => {},
}));

vi.mock("./smtp.js", () => ({
  sendSmtpMail: async (_env, mail) => { hoisted.sent.push(mail); },
}));

import { userEmailAuth } from "./user-email-auth.js";

const MIGRATIONS = [
  "0005_identity_private.sql",
  "0007_comment_write_authority.sql",
  "0131_email_account_recovery.sql",
  "0143_email_multi_account.sql",
];

class SqliteD1 {
  constructor() {
    this.db = new DatabaseSync(":memory:");
    for (const name of MIGRATIONS) {
      this.db.exec(readFileSync(new URL(`../migrations/${name}`, import.meta.url), "utf8"));
    }
  }
  prepare(sql) {
    const db = this.db;
    let args = [];
    const stmt = {
      bind(...values) { args = values; return stmt; },
      async first() { return db.prepare(sql).get(...args) ?? null; },
      async all() { return { results: db.prepare(sql).all(...args) }; },
      async run() {
        const result = db.prepare(sql).run(...args);
        return { success: true, meta: { changes: Number(result.changes) } };
      },
      _sql: sql,
      _args: () => args,
    };
    return stmt;
  }
  async batch(statements) {
    this.db.exec("BEGIN");
    try {
      const results = [];
      for (const stmt of statements) results.push(await stmt.run());
      this.db.exec("COMMIT");
      return results;
    } catch (error) {
      this.db.exec("ROLLBACK");
      throw error;
    }
  }
}

const envOf = (db) => ({ DB: db, IDENTITY_HMAC_SECRET: "secret-for-email-multi-account-test" });

function request(token, body) {
  return new Request("https://edge.test/api/v1/email-account", {
    method: "POST",
    headers: {
      "Content-Type": "application/json",
      Authorization: `Bearer ${token}`,
    },
    body: JSON.stringify(body),
  });
}

async function sendCode(env, token, email, purpose) {
  hoisted.sent.length = 0;
  const response = await userEmailAuth(request(token, { action: "request_code", email, purpose }), env);
  expect(response.status).toBe(200);
  const code = /\d{6}/.exec(hoisted.sent[0]?.text || "")?.[0];
  expect(code).toBeTruthy();
  return code;
}

describe("one email with multiple accounts", () => {
  it("binds two accounts to one email and lets the user choose by password or code", async () => {
    const db = new SqliteD1();
    const env = envOf(db);
    const email = "shared@example.com";

    const codeA = await sendCode(env, "token-a-0123456789", email, "bind");
    const boundA = await userEmailAuth(
      request("token-a-0123456789", { action: "bind", email, code: codeA, password: "password-a" }),
      env,
    );
    expect(boundA.status).toBe(200);

    const codeB = await sendCode(env, "token-b-0123456789", email, "bind");
    const boundB = await userEmailAuth(
      request("token-b-0123456789", { action: "bind", email, code: codeB, password: "password-b" }),
      env,
    );
    expect(boundB.status).toBe(200);
    expect(db.db.prepare("SELECT count(*) AS n FROM user_email_accounts WHERE email = ?").get(email).n).toBe(2);

    const listed = await userEmailAuth(request("token-a-0123456789", { action: "accounts", email }), env);
    expect((await listed.json()).accounts).toHaveLength(2);

    const linked = await userEmailAuth(
      request("token-a-0123456789", { action: "linked_accounts", email }),
      env,
    );
    expect(linked.status).toBe(200);
    expect((await linked.json()).accounts).toHaveLength(2);

    const summary = await userEmailAuth(
      request("token-a-0123456789", { action: "linked_accounts" }),
      env,
    );
    expect(summary.status).toBe(200);
    const summaryBody = await summary.json();
    expect(summaryBody.email).toBe(email);
    expect(summaryBody.accounts).toHaveLength(2);
    expect(summaryBody.recoveryConfigured).toBe(false);

    const reinstalledToken = "token-reinstalled-0123456789";
    const reinstalled = await userEmailAuth(
      request(reinstalledToken, { action: "linked_accounts", deviceKey: "device-a" }),
      env,
    );
    expect(reinstalled.status).toBe(200);
    const reinstalledBody = await reinstalled.json();
    expect(reinstalledBody.currentUserId).toBe("10001");
    expect(reinstalledBody.email).toBe(email);
    expect(hoisted.owners[reinstalledToken]).toBe("10001");

    const foreign = await userEmailAuth(
      request("token-a-0123456789", { action: "linked_accounts", email: "other@example.com" }),
      env,
    );
    expect(foreign.status).toBe(403);

    const switched = await userEmailAuth(
      request("token-a-0123456789", { action: "switch", email, userId: "10002" }),
      env,
    );
    expect(switched.status).toBe(200);
    expect((await switched.json()).userId).toBe("10002");
    const switchedList = await userEmailAuth(
      request("token-a-0123456789", { action: "linked_accounts", email }),
      env,
    );
    expect((await switchedList.json()).currentUserId).toBe("10002");

    const notLinked = await userEmailAuth(
      request("token-a-0123456789", { action: "switch", email, userId: "10003" }),
      env,
    );
    expect(notLinked.status).toBe(404);

    const switchedBack = await userEmailAuth(
      request("token-a-0123456789", { action: "switch", email, userId: "10001" }),
      env,
    );
    expect(switchedBack.status).toBe(200);
    expect((await switchedBack.json()).userId).toBe("10001");

    const loginA = await userEmailAuth(
      request("token-a-0123456789", { action: "login", email, password: "password-a" }),
      env,
    );
    expect((await loginA.json()).userId).toBe("10001");
    const loginB = await userEmailAuth(
      request("token-b-0123456789", { action: "login", email, password: "password-b" }),
      env,
    );
    expect((await loginB.json()).userId).toBe("10002");

    const loginCode = await sendCode(env, "token-a-0123456789", email, "login");
    const selection = await userEmailAuth(
      request("token-a-0123456789", { action: "login_code", email, code: loginCode }),
      env,
    );
    expect(selection.status).toBe(409);
    const selectionBody = await selection.json();
    expect(selectionBody.error).toBe("account_selection_required");
    expect(selectionBody.accounts).toHaveLength(2);

    const chosen = await userEmailAuth(
      request("token-a-0123456789", { action: "login_code", email, code: loginCode, userId: "10002" }),
      env,
    );
    expect(chosen.status).toBe(200);
    expect((await chosen.json()).userId).toBe("10002");
  });
});
