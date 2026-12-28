import { describe, expect, it, vi } from "vitest";

const hoisted = vi.hoisted(() => ({ userId: "10003", sent: [] }));

vi.mock("./identity.js", () => ({
  resolveIdentity: async () => ({ userId: hoisted.userId, displayName: "" }),
  identityConfigured: () => true,
  hmacFingerprint: async (_secret, kind, value) => `${kind}:${value}`,
  bannedFingerprint: async () => false,
  adoptToken: async () => true,
  adoptDeviceKey: async () => true,
  identityBindPublic: async () => new Response(
    JSON.stringify({ userId: hoisted.userId, displayName: "" }),
    { status: 200, headers: { "Content-Type": "application/json" } },
  ),
}));

vi.mock("./smtp.js", () => ({
  sendSmtpMail: async (_env, mail) => { hoisted.sent.push(mail); },
}));

import { emailOf, profileEmail } from "./user-email.js";
import { userEmailAuth } from "./user-email-auth.js";
import { hyperosSubscription } from "./hyperos-notify.js";

function fakeDb() {
  const state = { emails: new Map(), subs: new Map(), accounts: new Map() };
  return {
    state,
    prepare(sql) {
      let args = [];
      const stmt = {
        bind(...values) { args = values; return stmt; },
        async first() {
          if (sql.includes("SELECT user_id FROM user_email_accounts WHERE email =")) {
            const userId = state.accounts.get(String(args[0]).toLowerCase());
            return userId ? { user_id: userId } : null;
          }
          if (sql.includes("SELECT email FROM user_emails WHERE user_id = ?")) {
            const email = state.emails.get(args[0]);
            return email ? { email } : null;
          }
          if (sql.includes("FROM hyperos_subscriptions s")) {
            const sub = state.subs.get(args[0]);
            return sub ? { ...sub } : null;
          }
          return null;
        },
        async all() { return { results: [] }; },
        async run() {
          if (sql.includes("INTO user_emails")) {
            state.emails.set(args[0], args[1]);
            return { success: true, meta: { changes: 1 } };
          }
          if (sql.includes("UPDATE hyperos_subscriptions SET email")) {
            const sub = state.subs.get(args[2]);
            if (sub) {
              sub.email = args[0];
              sub.updated_at = args[1];
            }
            return { success: true, meta: { changes: sub ? 1 : 0 } };
          }
          if (sql.includes("INSERT INTO hyperos_subscriptions")) {
            const [user_id, email, codenames, enabled, notified, updated_at] = args;
            state.subs.set(user_id, { user_id, email, codenames, enabled, notified, updated_at });
            return { success: true, meta: { changes: 1 } };
          }
          return { success: true, meta: { changes: 0 } };
        },
      };
      return stmt;
    },
    async batch() { return []; },
  };
}

const envOf = (db) => ({ DB: db, IDENTITY_HMAC_SECRET: "secret" });

function request(path, method, body) {
  return new Request(`https://edge.test${path}`, {
    method,
    headers: body ? { "Content-Type": "application/json", Authorization: "Bearer fixture-token-0123456789" } : { Authorization: "Bearer fixture-token-0123456789" },
    body: body ? JSON.stringify(body) : undefined,
  });
}

describe("profileEmail", () => {
  it("reads an empty login account separately from legacy notification addresses", async () => {
    const db = fakeDb();
    const empty = await profileEmail(request("/api/v1/profile-email", "GET"), envOf(db));
    expect(await empty.json()).toEqual({ email: "", loginEnabled: false, loginEmail: "" });

    const saved = await profileEmail(
      request("/api/v1/profile-email", "POST", { email: "User@Example.com" }),
      envOf(db),
    );
    expect(saved.status).toBe(409);
    expect(await saved.json()).toEqual({ error: "verification_required" });
    expect(db.state.emails.size).toBe(0);

    const read = await profileEmail(request("/api/v1/profile-email", "GET"), envOf(db));
    expect(await read.json()).toEqual({ email: "", loginEnabled: false, loginEmail: "" });
  });

  it("rejects a malformed email without writing", async () => {
    const db = fakeDb();
    const response = await profileEmail(
      request("/api/v1/profile-email", "POST", { email: "not-an-email" }),
      envOf(db),
    );
    expect(response.status).toBe(400);
    expect(db.state.emails.size).toBe(0);
  });

  it("sends a test email without saving it", async () => {
    const db = fakeDb();
    hoisted.sent.length = 0;
    const response = await profileEmail(
      request("/api/v1/profile-email", "POST", { email: "test@example.com", test: true }),
      envOf(db),
    );
    expect(response.status).toBe(200);
    expect(hoisted.sent).toHaveLength(1);
    expect(hoisted.sent[0].to).toBe("test@example.com");
    expect(db.state.emails.size).toBe(0);
  });

  it("falls back to a legacy hyperos subscription email and backfills user_emails", async () => {
    const db = fakeDb();
    db.state.subs.set("10003", {
      user_id: "10003",
      email: "Old@Example.com",
      codenames: "[]",
      enabled: 1,
      notified: "{}",
      updated_at: "",
    });
    const response = await profileEmail(request("/api/v1/profile-email", "GET"), envOf(db));
    expect(response.status).toBe(200);
    expect(await response.json()).toEqual({ email: "old@example.com", loginEnabled: false, loginEmail: "" });
    expect(db.state.emails.get("10003")).toBe("old@example.com");
  });

  it("does not accept an unverified email as an account binding", async () => {
    const db = fakeDb();
    db.state.subs.set("10003", { user_id: "10003", email: "old@example.com", codenames: "[]", enabled: 1, notified: "{}", updated_at: "" });
    const response = await profileEmail(request("/api/v1/profile-email", "POST", { email: "new@example.com" }), envOf(db));
    expect(response.status).toBe(409);
    expect(db.state.subs.get("10003").email).toBe("old@example.com");
  });
});

describe("userEmailAuth", () => {
  it("does not send a bind code to an email already owned by another profile", async () => {
    const db = fakeDb();
    db.state.accounts.set("taken@example.com", "20004");
    hoisted.sent.length = 0;
    const response = await userEmailAuth(
      request("/api/v1/email-account", "POST", {
        action: "request_code",
        email: "taken@example.com",
        purpose: "bind",
      }),
      envOf(db),
    );
    expect(response.status).toBe(409);
    expect(await response.json()).toEqual({ error: "email_taken" });
    expect(hoisted.sent).toHaveLength(0);
  });
});

describe("hyperosSubscription uses the bound email", () => {
  it("returns the bound email on GET", async () => {
    const db = fakeDb();
    db.state.emails.set("10003", "bound@example.com");
    const response = await hyperosSubscription(request("/api/v1/hyperos-subscription", "GET"), envOf(db));
    expect(response.status).toBe(200);
    const body = await response.json();
    expect(body.subscription.email).toBe("bound@example.com");
  });

  it("refuses to save a subscription when no email is bound", async () => {
    const db = fakeDb();
    const response = await hyperosSubscription(
      request("/api/v1/hyperos-subscription", "POST", { email: "typed@example.com", codenames: ["houji"], enabled: true }),
      envOf(db),
    );
    expect(response.status).toBe(400);
    expect((await response.json()).error).toBe("email_not_bound");
    expect(db.state.subs.size).toBe(0);
  });

  it("saves the subscription with the bound email even if the payload carries another one", async () => {
    const db = fakeDb();
    db.state.emails.set("10003", "bound@example.com");
    const response = await hyperosSubscription(
      request("/api/v1/hyperos-subscription", "POST", { email: "typed@example.com", codenames: ["houji"], enabled: true }),
      envOf(db),
    );
    expect(response.status).toBe(200);
    expect(db.state.subs.get("10003").email).toBe("bound@example.com");
  });
});
