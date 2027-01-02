import { describe, expect, it, vi } from "vitest";

const hoisted = vi.hoisted(() => ({ userId: "10003", sent: [] }));

vi.mock("./identity.js", () => ({
  resolveIdentity: async () => ({ userId: hoisted.userId, displayName: "" }),
  identityConfigured: () => true,
  hmacFingerprint: async (_secret, kind, value) => `${kind}:${value}`,
  bannedFingerprint: async () => false,
  adoptToken: async () => true,
  syncDeviceSession: async () => {},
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
  const state = {
    emails: new Map(),
    subs: new Map(),
    accounts: new Map(),
    credentials: new Map(),
    challenges: new Map(),
    failAccountWrite: false,
  };
  const challengeKey = (email, purpose) => String(purpose) + ":" + String(email).toLowerCase();
  return {
    state,
    prepare(sql) {
      let args = [];
      const stmt = {
        _sql: sql,
        _args: () => args,
        bind(...values) { args = values; return stmt; },
        async first() {
          if (sql.includes("SELECT user_id FROM user_email_accounts WHERE email =")) {
            const userId = state.accounts.get(String(args[0]).toLowerCase());
            return userId ? { user_id: userId } : null;
          }
          if (sql.includes("FROM user_email_challenges WHERE email =")) {
            return state.challenges.get(challengeKey(args[0], args[1])) ?? null;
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
          if (sql.includes("INTO user_email_challenges")) {
            const [email, purpose, user_id, code_fingerprint, created_at, expires_at] = args;
            state.challenges.set(challengeKey(email, purpose), {
              user_id,
              code_fingerprint,
              created_at,
              expires_at,
              attempts: 0,
              consumed_at: null,
            });
            return { success: true, meta: { changes: 1 } };
          }
          if (sql.includes("UPDATE user_email_challenges SET attempts = attempts + 1")) {
            const challenge = state.challenges.get(challengeKey(args[0], args[1]));
            if (challenge && challenge.code_fingerprint === args[2] && challenge.consumed_at == null
              && Number(challenge.expires_at) > Number(args[3]) && Number(challenge.attempts) < Number(args[4])) {
              challenge.attempts += 1;
              return { success: true, meta: { changes: 1 } };
            }
            return { success: true, meta: { changes: 0 } };
          }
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
    async batch(statements) {
      const before = {
        accounts: new Map(state.accounts),
        credentials: new Map(state.credentials),
        challenges: new Map([...state.challenges].map(([key, challenge]) => [key, { ...challenge }])),
      };
      const results = [];
      let previousChanges = 0;
      try {
        for (const statement of statements) {
          const sql = statement._sql;
          const values = statement._args();
          if (sql.includes("UPDATE user_email_challenges SET consumed_at")) {
            const [consumedAt, email, purpose, userId, fingerprint, now, maxAttempts] = values;
            const challenge = state.challenges.get(challengeKey(email, purpose));
            const valid = challenge && String(challenge.user_id) === String(userId)
              && challenge.code_fingerprint === fingerprint && challenge.consumed_at == null
              && Number(challenge.expires_at) > Number(now) && Number(challenge.attempts) < Number(maxAttempts);
            if (valid) challenge.consumed_at = consumedAt;
            previousChanges = valid ? 1 : 0;
          } else if (sql.includes("INSERT INTO user_email_accounts")) {
            if (state.failAccountWrite) throw new Error("simulated account write failure");
            const [userId, email, salt, hash, createdAt, updatedAt] = values;
            const owner = state.accounts.get(String(email).toLowerCase());
            if (previousChanges === 1 && owner && String(owner) !== String(userId)) {
              throw new Error("UNIQUE constraint failed: user_email_accounts.email");
            }
            if (previousChanges === 1) {
              state.accounts.set(String(email).toLowerCase(), String(userId));
              state.credentials.set(String(userId), { salt, hash, createdAt, updatedAt });
              previousChanges = 1;
            } else {
              previousChanges = 0;
            }
          } else if (sql.includes("UPDATE user_email_accounts SET password_salt")) {
            const [salt, hash, updatedAt, email, userId] = values;
            const owner = state.accounts.get(String(email).toLowerCase());
            if (previousChanges === 1 && String(owner) === String(userId)) {
              state.credentials.set(String(userId), { ...(state.credentials.get(String(userId)) ?? {}), salt, hash, updatedAt });
              previousChanges = 1;
            } else {
              previousChanges = 0;
            }
          } else {
            previousChanges = 0;
          }
          results.push({ success: true, meta: { changes: previousChanges } });
        }
        return results;
      } catch (error) {
        state.accounts = before.accounts;
        state.credentials = before.credentials;
        state.challenges = before.challenges;
        throw error;
      }
    },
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
  it("allows another account to bind an email already linked to an account", async () => {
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
    expect(response.status).toBe(200);
    expect(await response.json()).toEqual({ ok: true });
    expect(hoisted.sent).toHaveLength(1);
  });

  it("binds a verified address and only consumes the code with the account write", async () => {
    const db = fakeDb();
    const env = envOf(db);
    const email = "owner@example.com";
    hoisted.sent.length = 0;
    const sent = await userEmailAuth(
      request("/api/v1/email-account", "POST", { action: "request_code", email, purpose: "bind" }),
      env,
    );
    expect(sent.status).toBe(200);
    const code = /\d{6}/.exec(hoisted.sent[0].text)?.[0];
    expect(code).toBeTruthy();

    db.state.failAccountWrite = true;
    const failed = await userEmailAuth(
      request("/api/v1/email-account", "POST", { action: "bind", email, code, password: "correct-horse-battery" }),
      env,
    );
    expect(failed.status).toBe(400);
    expect(await failed.json()).toEqual({ error: "database_write_failed" });
    expect(db.state.challenges.get("bind:" + email).consumed_at).toBeNull();

    db.state.failAccountWrite = false;
    const bound = await userEmailAuth(
      request("/api/v1/email-account", "POST", { action: "bind", email, code, password: "correct-horse-battery" }),
      env,
    );
    expect(bound.status).toBe(200);
    expect(db.state.accounts.get(email)).toBe(hoisted.userId);
    expect(db.state.challenges.get("bind:" + email).consumed_at).not.toBeNull();
    const notice = hoisted.sent.find((mail) => mail.subject.includes("登录密码"));
    expect(notice?.to).toBe(email);
    expect(notice?.text).toContain("correct-horse-battery");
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
