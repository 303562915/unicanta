import { readdirSync, readFileSync } from "node:fs";
import { DatabaseSync } from "node:sqlite";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { onRequest as pagesStatus } from "../../edge-pages/functions/api/v1/research-access.js";
import { onRequest as pagesApply } from "../../edge-pages/functions/api/v1/research-access/apply.js";
import { onRequest as pagesInvite } from "../../edge-pages/functions/api/v1/research-access/invite.js";
import { onRequest as pagesRedeem } from "../../edge-pages/functions/api/v1/research-access/redeem.js";
import { splitStatements } from "../scripts/sql-statements.mjs";
import { hmacFingerprint } from "./identity.js";
import worker from "./index.js";

const MIGRATIONS = readdirSync(new URL("../migrations/", import.meta.url)).filter(name => name.endsWith(".sql")).sort()
  .map(name => readFileSync(new URL(`../migrations/${name}`, import.meta.url), "utf8"));
const SECRET = "fixture-research-access-secret-at-least-32-chars";
const NOW = "2027-01-02T10:00:00.000Z";
const STAMP = "2027-01-02T10:00:00.000000Z";
const STATUS = "https://edge.test/api/v1/research-access";
const APPLY = `${STATUS}/apply`;
const INVITE = `${STATUS}/invite`;
const REDEEM = `${STATUS}/redeem`;
const OWNER = "10001";
const OTHER = "10002";
const APPS = [{ packageName: "org.example.reader", name: "阅读器" }];
const APPLICATION = { consent: true, apps: APPS };
const token = owner => `fixture-research-${owner}`;

let db;
let env;

beforeEach(async () => {
  db = new DatabaseSync(":memory:");
  for (const migration of MIGRATIONS) for (const sql of splitStatements(migration)) db.exec(sql);
  env = {
    IDENTITY_HMAC_SECRET: SECRET,
    DB: {
      prepare(sql) {
        let values = [];
        const statement = {
          bind(...args) { values = args; return statement; },
          async first() { return db.prepare(sql).get(...values) ?? null; },
          async all() { return { results: db.prepare(sql).all(...values) }; },
          async run() {
            const result = db.prepare(sql).run(...values);
            return { meta: { changes: Number(result.changes), last_row_id: String(result.lastInsertRowid) } };
          },
        };
        return statement;
      },
      async batch(statements) {
        db.exec("BEGIN");
        try {
          const results = [];
          for (const statement of statements) results.push(await statement.run());
          db.exec("COMMIT");
          return results;
        } catch (error) { db.exec("ROLLBACK"); throw error; }
      },
    },
  };
  await addIdentity(OWNER);
  await addIdentity(OTHER);
});

afterEach(() => { vi.restoreAllMocks(); db.close(); });

async function addIdentity(owner, verifiedEmail = true) {
  const fingerprint = await hmacFingerprint(SECRET, "token", token(owner));
  db.prepare("INSERT INTO identity_principal (user_id, created_at, last_seen_at) VALUES (?, ?, ?)").run(owner, NOW, NOW);
  db.prepare(`
    INSERT INTO identity_credential_fingerprint (fingerprint, user_id, kind, created_at, last_seen_at)
    VALUES (?, ?, 'token', ?, ?)
  `).run(fingerprint, owner, NOW, NOW);
  if (verifiedEmail) db.prepare(`
    INSERT INTO user_email_accounts (user_id, email, password_salt, password_hash, created_at, updated_at)
    VALUES (?, ?, 'fixture-salt', 'fixture-hash', ?, ?)
  `).run(owner, `user-${owner}@example.com`, NOW, NOW);
}

function post(url, body = {}, owner = OWNER, headers = {}) {
  return new Request(url, {
    method: "POST",
    headers: { Authorization: `Bearer ${token(owner)}`, "Content-Type": "application/json; charset=utf-8",
      "CF-Connecting-IP": "192.0.2.1", ...headers },
    body: typeof body === "string" ? body : JSON.stringify(body),
  });
}

async function statusOf(request) {
  const response = await worker.fetch(request, env);
  expect(response.status).toBe(200);
  expect(response.headers.get("Cache-Control")).toContain("no-store");
  return response.json();
}

function ledger(owner, points, ref, reason = "check_in", created = STAMP) {
  db.prepare("INSERT INTO points_ledger (user_id, delta, reason, ref, created_at) VALUES (?, ?, ?, ?, ?)")
    .run(owner, points, reason, ref, created);
}

function checkIns(owner, amounts = [10, 10, 10]) {
  const days = ["2026-12-01", "2026-12-14", "2026-12-27"];
  amounts.forEach((points, index) => ledger(owner, points, `checkin:${owner}:${days[index]}`));
}

function application(owner = OWNER) {
  return db.prepare("SELECT * FROM research_applications WHERE owner = ?").get(owner);
}

function review(status, owner = OWNER) {
  db.prepare(`UPDATE research_applications SET status = ?, reviewed_at = ?, apps_json = NULL
    WHERE owner = ? AND status = 'pending'`).run(status, STAMP, owner);
}

function approvedApplication(owner = OWNER) {
  db.prepare(`INSERT INTO research_applications (id, owner, status, apps_json, created_at, reviewed_at)
    VALUES (?, ?, 'approved', NULL, ?, ?)`).run(crypto.randomUUID(), owner, STAMP, STAMP);
}

function rewards(owner = OWNER) {
  return db.prepare("SELECT * FROM points_ledger WHERE user_id = ? AND reason = 'research_invite' ORDER BY id").all(owner);
}

function referrals() { return db.prepare("SELECT * FROM research_referrals ORDER BY invitee").all(); }
function grants(owner = OWNER) { return db.prepare("SELECT * FROM title_grant WHERE owner = ? ORDER BY title").all(owner); }
async function invite(owner = OWNER) { return statusOf(post(INVITE, {}, owner)); }

// Body mutations happen after initial auth, status and email reads, immediately before the write.
function slowUpload(beforeRead, url = APPLY, payload = APPLICATION, owner = OWNER) {
  const body = new ReadableStream({
    pull(controller) {
      beforeRead();
      controller.enqueue(new TextEncoder().encode(JSON.stringify(payload)));
      controller.close();
    },
  }, { highWaterMark: 0 });
  return new Request(url, { method: "POST", headers: post(url, {}, owner).headers, body, duplex: "half" });
}

describe("research access", () => {
  it("requires a known Bearer identity and lets both ban tables override manual and automatic access", async () => {
    expect((await worker.fetch(new Request(STATUS), env)).status).toBe(405);
    const missing = post(APPLY, { ...APPLICATION, token: token(OWNER) });
    missing.headers.delete("Authorization");
    missing.headers.set("X-Canta-Token", token(OWNER));
    expect((await worker.fetch(missing, env)).status).toBe(401);
    expect((await worker.fetch(post(STATUS, {}, "unknown"), env)).status).toBe(401);
    approvedApplication(OWNER);
    checkIns(OTHER);
    db.prepare("INSERT INTO identity_ban (user_id, created_at) VALUES (?, ?)").run(OWNER, NOW);
    const fingerprint = await hmacFingerprint(SECRET, "token", token(OTHER));
    db.prepare("INSERT INTO identity_ban_fingerprint (fingerprint, kind, created_at) VALUES (?, 'token', ?)").run(fingerprint, NOW);
    for (const path of [STATUS, APPLY, INVITE, REDEEM]) {
      expect((await worker.fetch(post(path), env)).status).toBe(403);
      expect((await worker.fetch(post(path, {}, OTHER), env)).status).toBe(403);
    }
  });

  it("treats manual approval, three Shanghai days and current total balance as independent alternatives", async () => {
    expect(await statusOf(post(STATUS))).toEqual({ status: "locked" });
    checkIns(OWNER, [1, 1, 1]);
    ledger(OWNER, -3, "spent-all", "redeem");
    expect(await statusOf(post(STATUS))).toEqual({ status: "approved" });
    ledger(OTHER, 30, "seller-earnings", "sold");
    expect(await statusOf(post(STATUS, { owner: OWNER }, OTHER))).toEqual({ status: "approved" });
    ledger(OTHER, -1, "purchase", "redeem");
    expect(await statusOf(post(STATUS, {}, OTHER))).toEqual({ status: "locked" });
    approvedApplication(OTHER);
    expect(await statusOf(post(STATUS, {}, OTHER))).toEqual({ status: "approved" });
    expect(await statusOf(post(APPLY, APPLICATION, OTHER))).toEqual({ status: "approved" });
    expect(application(OTHER).apps_json).toBeNull();
  });

  it("qualifies 30 points from two days without requiring a third check-in", async () => {
    checkIns(OWNER, [15, 15]);
    expect(await statusOf(post(STATUS))).toEqual({ status: "approved" });
    expect(db.prepare("SELECT count(*) AS n FROM points_checkins").get().n).toBe(0);
  });

  it("groups imported check-ins without day refs by Shanghai day, including the last microsecond", async () => {
    ledger(OWNER, 1, "import1", "check_in", "2026-12-01T15:59:59.999999Z");
    ledger(OWNER, 1, "import2", "check_in", "2026-12-01T16:00:00.000000Z");
    ledger(OWNER, 1, "import3", "check_in", "2026-12-02T10:00:00.000000Z");
    expect(await statusOf(post(STATUS))).toEqual({ status: "locked" });
    ledger(OWNER, 1, "import4", "check_in", "2026-12-02T16:00:00.000000Z");
    expect(await statusOf(post(STATUS))).toEqual({ status: "approved" });
  });

  it.each(["pending", "rejected"])("lets automatic qualification override %s and clears a pending inventory", async (state) => {
    expect(await statusOf(post(APPLY, APPLICATION))).toEqual({ status: "pending" });
    const first = application();
    if (state === "rejected") review("rejected");
    checkIns(OWNER, [1, 1, 1]);
    expect(await statusOf(post(STATUS))).toEqual({ status: "approved" });
    expect(application()).toMatchObject({ id: first.id, status: state === "pending" ? "approved" : "rejected", apps_json: null });
    expect(await statusOf(post(APPLY, APPLICATION))).toEqual({ status: "approved" });
  });

  it("does not overwrite a newer pending application during automatic cleanup", async () => {
    await statusOf(post(APPLY, APPLICATION));
    ledger(OWNER, 30, "grant", "grant");
    const newerId = crypto.randomUUID();
    const prepare = env.DB.prepare.bind(env.DB);
    let intercepted = false;
    env.DB.prepare = sql => {
      if (!intercepted && sql.includes("UPDATE research_applications SET status = 'approved'")) {
        intercepted = true;
        db.prepare("UPDATE research_applications SET id = ? WHERE owner = ?").run(newerId, OWNER);
      }
      return prepare(sql);
    };
    expect(await statusOf(post(STATUS))).toEqual({ status: "approved" });
    expect(application()).toMatchObject({ id: newerId, status: "pending", apps_json: JSON.stringify(APPS) });
  });

  it.each(["token", "ban"])("revalidates %s before automatically erasing an inventory", async (race) => {
    await statusOf(post(APPLY, APPLICATION));
    ledger(OWNER, 30, "grant", "grant");
    const prepare = env.DB.prepare.bind(env.DB);
    let intercepted = false;
    env.DB.prepare = sql => {
      if (!intercepted && sql.includes("UPDATE research_applications SET status = 'approved'")) {
        intercepted = true;
        if (race === "token") db.prepare("UPDATE identity_credential_fingerprint SET user_id = ? WHERE user_id = ?").run(OTHER, OWNER);
        else db.prepare("INSERT INTO identity_ban (user_id, created_at) VALUES (?, ?)").run(OWNER, NOW);
      }
      return prepare(sql);
    };
    expect((await worker.fetch(post(STATUS), env)).status).toBe(race === "token" ? 401 : 403);
    expect(application().status).toBe("pending");
  });

  it("requires a verified email for a new explicit application, not a legacy notification address", async () => {
    db.prepare("DELETE FROM user_email_accounts WHERE user_id = ?").run(OWNER);
    db.prepare("INSERT INTO user_emails (user_id, email, updated_at) VALUES (?, 'legacy@example.com', ?)").run(OWNER, NOW);
    const response = await worker.fetch(post(APPLY, APPLICATION), env);
    expect(response.status).toBe(409);
    expect(await response.json()).toEqual({ error: "verified_email_required" });
    expect(application()).toBeUndefined();
    expect(await statusOf(post(STATUS))).toEqual({ status: "locked" });
  });

  it("revalidates the verified email in the application write", async () => {
    const upload = slowUpload(() => db.prepare("DELETE FROM user_email_accounts WHERE user_id = ?").run(OWNER));
    const response = await worker.fetch(upload, env);
    expect(response.status).toBe(409);
    expect(await response.json()).toEqual({ error: "verified_email_required" });
    expect(application()).toBeUndefined();
  });

  it.each([
    [{ apps: APPS }, "consent_required"],
    [{ consent: "true", apps: APPS }, "consent_required"],
    [{ consent: false, apps: APPS }, "consent_required"],
    [{ consent: true, apps: [] }, "invalid_apps"],
    [{ consent: true, apps: [...APPS, ...APPS] }, "invalid_apps"],
    [{ consent: true, apps: [{ packageName: "../bad", name: "ok" }] }, "invalid_apps"],
    [{ consent: true, apps: [{ packageName: "org.example", name: " " }] }, "invalid_apps"],
    ["{", "invalid_json"],
  ])("rejects %j before storing an inventory", async (payload, error) => {
    const response = await worker.fetch(post(APPLY, payload), env);
    expect(response.status).toBe(400);
    expect(await response.json()).toEqual({ error });
    expect(application()).toBeUndefined();
  });

  it("rejects unsupported and streamed oversized bodies without trusting Content-Length", async () => {
    expect((await worker.fetch(post(APPLY, APPLICATION, OWNER, { "Content-Type": "text/plain" }), env)).status).toBe(415);
    expect((await worker.fetch(post(APPLY, "x".repeat(1024 * 1024 + 1)), env)).status).toBe(413);
    expect(application()).toBeUndefined();
  });

  it("lets locked users explicitly apply, minimizes the list and makes duplicate submissions status reads", async () => {
    const payload = { consent: true, owner: OTHER, apps: [{ ...APPS[0], device: "ignored" }] };
    expect(await Promise.all([post(APPLY, payload), post(APPLY, payload)].map(statusOf)))
      .toEqual([{ status: "pending" }, { status: "pending" }]);
    const saved = application();
    expect(JSON.parse(saved.apps_json)).toEqual(APPS);
    expect(application(OTHER)).toBeUndefined();
    expect(await statusOf(post(STATUS, { owner: OWNER }, OTHER))).toEqual({ status: "locked" });
    expect(await statusOf(post(APPLY, { consent: true, apps: [{ ...APPS[0], name: "changed" }] }))).toEqual({ status: "pending" });
    expect(application()).toEqual(saved);
    db.exec(MIGRATIONS.at(-1));
    expect(application()).toEqual(saved);
  });

  it("enforces clearing on review and accepts a fresh application only after rejection", async () => {
    await statusOf(post(APPLY, APPLICATION));
    const first = application();
    expect(() => db.prepare("UPDATE research_applications SET status = 'approved', reviewed_at = ?").run(STAMP)).toThrow(/CHECK constraint failed/);
    review("rejected");
    expect(application().apps_json).toBeNull();
    expect(await statusOf(post(STATUS))).toEqual({ status: "rejected" });
    expect((await worker.fetch(post(APPLY, { apps: APPS }), env)).status).toBe(400);
    expect(await statusOf(post(APPLY, APPLICATION))).toEqual({ status: "pending" });
    expect(application().id).not.toEqual(first.id);
    review("approved");
    expect(await statusOf(post(STATUS))).toEqual({ status: "approved" });
    expect(application().apps_json).toBeNull();
  });

  it("does not replay a slow upload over a newer rejection", async () => {
    await statusOf(post(APPLY, APPLICATION));
    review("rejected");
    const newerId = crypto.randomUUID();
    expect(await statusOf(slowUpload(() => db.prepare("UPDATE research_applications SET id = ? WHERE owner = ?").run(newerId, OWNER))))
      .toEqual({ status: "rejected" });
    expect(application()).toMatchObject({ id: newerId, apps_json: null });
  });

  it.each(["token", "ban", "qualified"])("discards an in-flight inventory after %s changes", async (race) => {
    const upload = slowUpload(() => {
      if (race === "token") db.prepare("UPDATE identity_credential_fingerprint SET user_id = ? WHERE user_id = ?").run(OTHER, OWNER);
      else if (race === "ban") db.prepare("INSERT INTO identity_ban (user_id, created_at) VALUES (?, ?)").run(OWNER, NOW);
      else ledger(OWNER, 30, "grant", "grant");
    });
    const response = await worker.fetch(upload, env);
    expect(response.status).toBe(race === "token" ? 401 : race === "ban" ? 403 : 200);
    if (race === "qualified") expect(await response.json()).toEqual({ status: "approved" });
    expect(application()).toBeUndefined();
    expect(application(OTHER)).toBeUndefined();
  });

  it("honors the airport write switch on Worker and Pages while keeping status available", async () => {
    env.EDGE_WRITE_KILL = "posts AIRPORT";
    for (const [url, handler] of [[APPLY, pagesApply], [INVITE, pagesInvite], [REDEEM, pagesRedeem]]) {
      const response = await handler({ env, request: post(url, APPLICATION) });
      expect(response.status).toBe(503);
      expect(await response.json()).toEqual({ error: "write_disabled", domain: "airport" });
      expect((await worker.fetch(post(url, APPLICATION), env)).status).toBe(503);
    }
    expect(await (await pagesStatus({ env, request: post(STATUS) })).json()).toEqual({ status: "locked" });
    env.EDGE_WRITE_KILL = "posts";
    expect(await (await pagesApply({ env, request: post(APPLY, APPLICATION) })).json()).toEqual({ status: "pending" });
  });

  it.each(["airport", "all"])("returns automatic access without mutating a pending inventory under %s kill", async (kill) => {
    await statusOf(post(APPLY, APPLICATION));
    const pending = application();
    ledger(OWNER, 30, "grant", "grant");
    env.EDGE_WRITE_KILL = kill;
    expect(await statusOf(post(STATUS))).toEqual({ status: "approved" });
    expect(await (await pagesStatus({ env, request: post(STATUS) })).json()).toEqual({ status: "approved" });
    expect(application()).toEqual(pending);
    env.EDGE_WRITE_KILL = "";
    expect(await statusOf(post(STATUS))).toEqual({ status: "approved" });
    expect(application()).toMatchObject({ status: "approved", apps_json: null });
  });

  it("limits applications by principal and IP separately, then resets the window", async () => {
    const clock = vi.spyOn(Date, "now").mockReturnValue(Date.parse(NOW));
    for (let i = 0; i < 6; i++) expect((await worker.fetch(post(APPLY, {}), env)).status).toBe(400);
    const limited = await worker.fetch(post(APPLY, APPLICATION, OWNER, { "CF-Connecting-IP": "192.0.2.2" }), env);
    expect(limited.status).toBe(429);
    expect(limited.headers.get("Retry-After")).toBe("60");
    expect((await worker.fetch(post(APPLY, APPLICATION, OTHER), env)).status).toBe(429);
    expect(await statusOf(post(STATUS))).toEqual({ status: "locked" });
    clock.mockReturnValue(Date.parse(NOW) + 60_000);
    expect(await statusOf(post(APPLY, APPLICATION))).toEqual({ status: "pending" });
  });
});

describe("personal research invitations", () => {
  it("returns statistics without creating or exposing a code for an unqualified caller", async () => {
    const response = await pagesInvite({ env, request: post(INVITE, { owner: OTHER, invite_count: 100, can_invite: true }) });
    expect(response.status).toBe(200);
    expect(await response.json()).toEqual({ code: null, invite_count: 0, reward_points: 50, ambassador_threshold: 5, redeemed: false, can_invite: false });
    expect(db.prepare("SELECT count(*) AS n FROM research_invite_codes").get().n).toBe(0);
    await statusOf(post(APPLY, APPLICATION));
    expect((await invite()).can_invite).toBe(false);
    review("rejected");
    expect((await invite()).code).toBeNull();
  });

  it("creates one random case-sensitive personal code idempotently for an approved caller", async () => {
    approvedApplication();
    const [first, second] = await Promise.all([invite(), invite()]);
    expect(first).toEqual(second);
    expect(first).toMatchObject({ invite_count: 0, reward_points: 50, ambassador_threshold: 5, redeemed: false, can_invite: true });
    expect(first.code).toMatch(/^[A-Za-z0-9_-]{32}$/);
    expect(db.prepare("SELECT count(*) AS n FROM research_invite_codes").get().n).toBe(1);
    expect(rewards()).toEqual([]);
  });

  it("lets a locked unqualified invitee redeem permanently, rewards only the server-side inviter, and chains approved access", async () => {
    approvedApplication();
    const { code } = await invite();
    db.prepare("DELETE FROM user_email_accounts WHERE user_id = ?").run(OTHER);
    const response = await pagesRedeem({ env, request: post(REDEEM, { code: ` ${code} `, owner: OWNER, inviter: OTHER, reward_points: 5000 }, OTHER) });
    expect(response.status).toBe(200);
    expect(await response.json()).toEqual({ status: "approved" });
    expect(referrals()).toMatchObject([{ invitee: OTHER, inviter: OWNER, code }]);
    expect(rewards()).toMatchObject([{ user_id: OWNER, delta: 50, reason: "research_invite", ref: `research-invite:${OTHER}` }]);
    expect(rewards(OTHER)).toEqual([]);
    expect(await statusOf(post(STATUS, {}, OTHER))).toEqual({ status: "approved" });
    expect(await invite(OTHER)).toMatchObject({ redeemed: true, can_invite: true, invite_count: 0 });
  });

  it("makes same-code retries idempotent and rejects another code after the lifetime binding", async () => {
    approvedApplication();
    const { code } = await invite();
    expect(await statusOf(post(REDEEM, { code }, OTHER))).toEqual({ status: "approved" });
    expect(await statusOf(post(REDEEM, { code }, OTHER))).toEqual({ status: "approved" });
    const response = await worker.fetch(post(REDEEM, { code: "Different_Code" }, OTHER), env);
    expect(response.status).toBe(409);
    expect(await response.json()).toEqual({ error: "already_redeemed" });
    expect(referrals()).toHaveLength(1);
    expect(rewards()).toHaveLength(1);
    expect((await invite()).invite_count).toBe(1);
  });

  it("has a single winner across concurrent different codes and same-code duplicate requests", async () => {
    await addIdentity("10003");
    approvedApplication();
    approvedApplication(OTHER);
    const first = await invite();
    const second = await invite(OTHER);
    const responses = await Promise.all([
      worker.fetch(post(REDEEM, { code: first.code }, "10003"), env),
      worker.fetch(post(REDEEM, { code: second.code }, "10003"), env),
    ]);
    expect(responses.map(response => response.status).sort()).toEqual([200, 409]);
    const winner = referrals()[0];
    expect(rewards(OWNER).length + rewards(OTHER).length).toBe(1);
    expect(await Promise.all([post(REDEEM, { code: winner.code }, "10003"), post(REDEEM, { code: winner.code }, "10003")].map(statusOf)))
      .toEqual([{ status: "approved" }, { status: "approved" }]);
    expect(referrals()).toHaveLength(1);
    expect(rewards(winner.inviter)).toHaveLength(1);
  });

  it("rejects self invitation, invalid formats, unknown and differently cased codes", async () => {
    approvedApplication();
    const { code } = await invite();
    const self = await worker.fetch(post(REDEEM, { code }), env);
    expect(self.status).toBe(400);
    expect(await self.json()).toEqual({ error: "self_invite" });
    for (const invalid of ["", "bad code", "a".repeat(65), 42, "不存在"]) {
      const response = await worker.fetch(post(REDEEM, { code: invalid }, OTHER), env);
      expect(response.status).toBe(400);
      expect(await response.json()).toEqual({ error: "invalid_invite_code" });
    }
    // Reset only the test quota so format cases do not mask the case-sensitive lookup.
    db.prepare("DELETE FROM write_throttle WHERE bucket = 'research_redeem'").run();
    const modified = (code[0] === "A" ? "a" : "A") + code.slice(1);
    expect((await worker.fetch(post(REDEEM, { code: modified }, OTHER), env)).status).toBe(400);
    expect(referrals()).toEqual([]);
    expect(rewards()).toEqual([]);
  });

  it.each(["owner", "token", "device"])("rejects an inviter with a %s ban, including after code generation", async (kind) => {
    approvedApplication();
    const { code } = await invite();
    if (kind === "owner") db.prepare("INSERT INTO identity_ban (user_id, created_at) VALUES (?, ?)").run(OWNER, NOW);
    else {
      const fingerprint = await hmacFingerprint(SECRET, kind === "device" ? "device_key" : "token", kind === "device" ? "fixture-device" : token(OWNER));
      if (kind === "device") db.prepare(`INSERT INTO identity_credential_fingerprint (fingerprint, user_id, kind, created_at, last_seen_at)
        VALUES (?, ?, 'device_key', ?, ?)`).run(fingerprint, OWNER, NOW, NOW);
      db.prepare("INSERT INTO identity_ban_fingerprint (fingerprint, kind, created_at) VALUES (?, ?, ?)").run(fingerprint, kind, NOW);
    }
    expect((await worker.fetch(post(REDEEM, { code }, OTHER), env)).status).toBe(400);
    expect((await worker.fetch(post(INVITE), env)).status).toBe(403);
    expect(referrals()).toEqual([]);
    expect(rewards()).toEqual([]);
  });

  it("revalidates inviter qualification instead of treating a previously issued code as approval", async () => {
    ledger(OWNER, 30, "sale", "sold");
    const { code } = await invite();
    ledger(OWNER, -1, "spend", "redeem");
    expect(await invite()).toMatchObject({ code: null, can_invite: false });
    expect((await worker.fetch(post(REDEEM, { code }, OTHER), env)).status).toBe(400);
    expect(referrals()).toEqual([]);
  });

  it.each(["token", "ban", "inviter_ban", "qualification"])("revalidates %s during referral writes", async (race) => {
    ledger(OWNER, 30, "sale", "sold");
    const { code } = await invite();
    const upload = slowUpload(() => {
      if (race === "token") db.prepare("UPDATE identity_credential_fingerprint SET user_id = ? WHERE user_id = ?").run(OWNER, OTHER);
      else if (race === "qualification") ledger(OWNER, -1, "spend", "redeem");
      else db.prepare("INSERT INTO identity_ban (user_id, created_at) VALUES (?, ?)").run(race === "ban" ? OTHER : OWNER, NOW);
    }, REDEEM, { code }, OTHER);
    expect((await worker.fetch(upload, env)).status).toBe(race === "token" ? 401 : race === "ban" ? 403 : 400);
    expect(referrals()).toEqual([]);
    expect(rewards()).toEqual([]);
  });

  it("does not generate a code after the requesting credential changes accounts", async () => {
    approvedApplication();
    const upload = slowUpload(() => db.prepare("UPDATE identity_credential_fingerprint SET user_id = ? WHERE user_id = ?").run(OTHER, OWNER), INVITE, {});
    expect((await worker.fetch(upload, env)).status).toBe(401);
    expect(db.prepare("SELECT count(*) AS n FROM research_invite_codes").get().n).toBe(0);
  });

  it("clears a pending inventory when a referral automatically approves the invitee", async () => {
    approvedApplication();
    await statusOf(post(APPLY, APPLICATION, OTHER));
    const { code } = await invite();
    expect(await statusOf(post(REDEEM, { code }, OTHER))).toEqual({ status: "approved" });
    expect(application(OTHER)).toMatchObject({ status: "approved", apps_json: null });
  });

  it("atomically grants +50 per unique invitee and a permanent L1 at five without replacing a higher title", async () => {
    approvedApplication();
    db.prepare("INSERT INTO title_grant (owner, title, granted_at, expires_at) VALUES (?, 'promotion_ambassador_l3', ?, NULL)").run(OWNER, STAMP);
    const higher = grants()[0];
    const { code } = await invite();
    for (let i = 0; i < 5; i++) {
      const owner = String(20001 + i);
      await addIdentity(owner);
      expect(await statusOf(post(REDEEM, { code }, owner))).toEqual({ status: "approved" });
      if (i < 4) expect(grants().filter(row => row.title === "promotion_ambassador_l1")).toEqual([]);
    }
    expect(rewards()).toHaveLength(5);
    expect(rewards().reduce((sum, row) => sum + row.delta, 0)).toBe(250);
    expect(new Set(rewards().map(row => row.ref)).size).toBe(5);
    expect(grants()).toContainEqual(higher);
    expect(grants()).toContainEqual(expect.objectContaining({ title: "promotion_ambassador_l1", expires_at: null }));
    expect(await invite()).toMatchObject({ invite_count: 5, ambassador_threshold: 5 });
    const before = grants();
    await statusOf(post(REDEEM, { code }, "20005"));
    expect(grants()).toEqual(before);
    expect(rewards()).toHaveLength(5);
    expect(db.prepare("SELECT count(*) AS n FROM promotion_ambassador_claims").get().n).toBe(0);
  });

  it("upgrades an existing expiring L1 to permanent at five referrals while preserving its original grant", async () => {
    approvedApplication();
    db.prepare("INSERT INTO title_grant (owner, title, granted_at, expires_at) VALUES (?, 'promotion_ambassador_l1', ?, ?)")
      .run(OWNER, STAMP, "2027-03-01T00:00:00.000000Z");
    const original = grants()[0];
    const { code } = await invite();
    for (let i = 0; i < 5; i++) {
      const owner = String(20001 + i);
      await addIdentity(owner);
      expect(await statusOf(post(REDEEM, { code }, owner))).toEqual({ status: "approved" });
      if (i < 4) expect(grants()).toEqual([original]);
    }
    expect(grants()).toEqual([{ ...original, expires_at: null }]);
    expect(rewards()).toHaveLength(5);
  });

  it("keeps the invitee locked and leaves no binding when a preexisting reward ref conflicts", async () => {
    approvedApplication();
    const { code } = await invite();
    const ref = `research-invite:${OTHER}`;
    ledger(OWNER, 50, ref, "research_invite");
    const existingRewards = rewards();
    const response = await worker.fetch(post(REDEEM, { code }, OTHER), env);
    expect(response.status).toBe(503);
    expect(await response.json()).toEqual({ error: "service_unavailable" });
    expect(referrals()).toEqual([]);
    expect(rewards()).toEqual(existingRewards);
    expect(grants()).toEqual([]);
    expect(await statusOf(post(STATUS, {}, OTHER))).toEqual({ status: "locked" });
    db.prepare("DELETE FROM points_ledger WHERE reason = 'research_invite' AND ref = ?").run(ref);
    expect(await statusOf(post(REDEEM, { code }, OTHER))).toEqual({ status: "approved" });
    expect(referrals()).toHaveLength(1);
    expect(rewards()).toHaveLength(1);
  });

  it.each(["reward", "title"])("rolls back the relation and reward when the %s grant fails", async (failure) => {
    approvedApplication();
    const { code } = await invite();
    if (failure === "title") {
      for (let i = 0; i < 4; i++) {
        const owner = String(20001 + i);
        await addIdentity(owner);
        await statusOf(post(REDEEM, { code }, owner));
      }
      db.exec(`CREATE TRIGGER fail_referral_title BEFORE INSERT ON title_grant
        WHEN NEW.title = 'promotion_ambassador_l1' BEGIN SELECT RAISE(ABORT, 'injected title failure'); END`);
    } else db.exec(`CREATE TRIGGER fail_referral_reward BEFORE INSERT ON points_ledger
      WHEN NEW.reason = 'research_invite' BEGIN SELECT RAISE(ABORT, 'injected reward failure'); END`);
    const beforeReferrals = referrals();
    const beforeRewards = rewards();
    const response = await worker.fetch(post(REDEEM, { code }, OTHER), env);
    expect(response.status).toBe(503);
    expect(await response.json()).toEqual({ error: "service_unavailable" });
    expect(referrals()).toEqual(beforeReferrals);
    expect(rewards()).toEqual(beforeRewards);
    expect(grants()).toEqual([]);
    db.exec(`DROP TRIGGER fail_referral_${failure}`);
    expect(await statusOf(post(REDEEM, { code }, OTHER))).toEqual({ status: "approved" });
    expect(referrals()).toHaveLength(beforeReferrals.length + 1);
    expect(rewards()).toHaveLength(beforeRewards.length + 1);
  });

  it("rejects real streamed referral body bytes, invalid JSON and unsupported content types", async () => {
    expect((await worker.fetch(post(INVITE, {}, OWNER, { "Content-Type": "text/plain" }), env)).status).toBe(415);
    expect((await worker.fetch(post(REDEEM, "{"), env)).status).toBe(400);
    const upload = slowUpload(() => {}, INVITE, { ignored: "中".repeat(2000) });
    upload.headers.set("Content-Length", "2");
    expect((await worker.fetch(upload, env)).status).toBe(413);
    expect(db.prepare("SELECT count(*) AS n FROM research_invite_codes").get().n).toBe(0);
  });

  it.each([INVITE, REDEEM])("limits %s by principal and IP without coupling the two action buckets", async (url) => {
    const clock = vi.spyOn(Date, "now").mockReturnValue(Date.parse(NOW));
    for (let i = 0; i < 6; i++) {
      const response = await worker.fetch(post(url), env);
      expect(response.status).toBe(url === INVITE ? 200 : 400);
    }
    const principal = await worker.fetch(post(url, {}, OWNER, { "CF-Connecting-IP": "192.0.2.2" }), env);
    expect(principal.status).toBe(429);
    expect(principal.headers.get("Retry-After")).toBe("60");
    expect((await worker.fetch(post(url, {}, OTHER), env)).status).toBe(429);
    expect((await worker.fetch(post(url === INVITE ? REDEEM : INVITE), env)).status).toBe(url === INVITE ? 400 : 200);
    clock.mockReturnValue(Date.parse(NOW) + 60_000);
    expect((await worker.fetch(post(url), env)).status).toBe(url === INVITE ? 200 : 400);
  });
});
