import { readdirSync, readFileSync } from "node:fs";
import { DatabaseSync } from "node:sqlite";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { splitStatements } from "../scripts/sql-statements.mjs";
import { notifyResearchApplicants } from "./research-notifications.js";

const MIGRATIONS = readdirSync(new URL("../migrations/", import.meta.url))
  .filter(name => name.endsWith(".sql")).sort()
  .map(name => readFileSync(new URL(`../migrations/${name}`, import.meta.url), "utf8"));
const NOW = Date.parse("2027-01-02T10:00:00.000Z");
const APPLICATION_CREATED = "2027-01-02T10:00:00.000Z";
const STAMP = "2027-01-02T10:00:00.000000Z";
const OWNER = "10001";
const APPS = [{ name: "私人文献阅读器", packageName: "org.example.private.reader" }];
const idFor = owner => `00000000-0000-4000-8000-${owner.padStart(12, "0")}`;
const afterMinutes = minutes => new Date(NOW + minutes * 60_000).toISOString().replace(".000Z", ".000000Z");
let db;
let env;

beforeEach(() => {
  db = new DatabaseSync(":memory:");
  for (const migration of MIGRATIONS) for (const sql of splitStatements(migration)) db.exec(sql);
  env = { DB: {
    prepare(sql) {
      let values = [];
      const statement = {
        bind(...args) { values = args; return statement; },
        async first() { return db.prepare(sql).get(...values) ?? null; },
        async all() { return { results: db.prepare(sql).all(...values) }; },
        async run() {
          const result = db.prepare(sql).run(...values);
          return { meta: { changes: Number(result.changes) } };
        },
      };
      return statement;
    },
  } };
});

afterEach(() => { vi.restoreAllMocks(); db.close(); });

function account(owner = OWNER, email = `verified-${owner}@example.com`) {
  db.prepare(`INSERT INTO user_email_accounts
    (user_id, email, password_salt, password_hash, created_at, updated_at)
    VALUES (?, ?, 'fixture-salt', 'fixture-hash', ?, ?)
    ON CONFLICT(user_id) DO UPDATE SET email = excluded.email, updated_at = excluded.updated_at`)
    .run(owner, email, STAMP, STAMP);
}

function pending(owner = OWNER) {
  db.prepare(`INSERT INTO research_applications (id, owner, apps_json, created_at) VALUES (?, ?, ?, ?)` )
    .run(idFor(owner), owner, JSON.stringify(APPS), STAMP);
}

function review(status = "approved", owner = OWNER) {
  db.prepare(`UPDATE research_applications SET status = ?, apps_json = NULL, reviewed_at = ?
    WHERE id = ? AND status = 'pending'`).run(status, STAMP, idFor(owner));
}

function decided(status = "approved", owner = OWNER) { pending(owner); review(status, owner); }
function outbox(owner = OWNER) {
  return db.prepare("SELECT * FROM research_notification_outbox WHERE application_id = ?").get(idFor(owner));
}
const deliver = (sendMail, now = NOW) => notifyResearchApplicants(env, { sendMail, now });

function deferred() {
  let resolve;
  const promise = new Promise(done => { resolve = done; });
  return { promise, resolve };
}

describe("research review notifications — real migrated SQLite", () => {
  it.each(["approved", "rejected"])("atomically erases the inventory and queues a %s decision without email or apps", async status => {
    account();
    pending();
    expect(outbox()).toBeUndefined();
    review(status);
    expect(db.prepare("SELECT status, apps_json, reviewed_at FROM research_applications WHERE owner = ?").get(OWNER))
      .toEqual({ status, apps_json: null, reviewed_at: STAMP });
    expect(outbox()).toEqual({
      application_id: idFor(OWNER), owner: OWNER, status, created_at: STAMP, sent_at: null,
      attempts: 0, next_attempt_at: STAMP, lease_until: null, cancelled: 0,
    });
    expect(JSON.stringify(outbox())).not.toContain(APPS[0].name);
    expect(JSON.stringify(outbox())).not.toContain(APPS[0].packageName);
    expect(JSON.stringify(outbox())).not.toContain("@example.com");
    review(status);
    expect(db.prepare("SELECT count(*) AS n FROM research_notification_outbox").get().n).toBe(1);

    const sendMail = vi.fn().mockResolvedValue(undefined);
    expect(await deliver(sendMail)).toEqual({ sent: 1, failed: 0 });
    expect(sendMail).toHaveBeenCalledTimes(1);
    expect(sendMail).toHaveBeenCalledWith(env, {
      to: `verified-${OWNER}@example.com`,
      subject: status === "approved" ? "UniCanta 申请已通过" : "UniCanta 申请审核结果",
      text: expect.stringContaining("申请时提交的应用清单已删除"),
    });
    expect(JSON.stringify(sendMail.mock.calls)).not.toContain(APPS[0].packageName);
    expect(JSON.stringify(sendMail.mock.calls)).not.toContain(APPS[0].name);
    expect(outbox()).toMatchObject({ attempts: 1, sent_at: STAMP, lease_until: null });
    expect(await deliver(sendMail)).toEqual({ sent: 0, failed: 0 });
    expect(sendMail).toHaveBeenCalledTimes(1);
  });

  it("rolls back the decision and inventory erasure when the durable enqueue fails", () => {
    pending();
    db.exec(`CREATE TRIGGER fixture_reject_notification BEFORE INSERT ON research_notification_outbox
      BEGIN SELECT RAISE(ABORT, 'fixture_queue_unavailable'); END;`);
    expect(() => review()).toThrow("fixture_queue_unavailable");
    expect(db.prepare("SELECT status, apps_json, reviewed_at FROM research_applications WHERE owner = ?").get(OWNER))
      .toEqual({ status: "pending", apps_json: JSON.stringify(APPS), reviewed_at: null });
    expect(outbox()).toBeUndefined();
    db.exec("DROP TRIGGER fixture_reject_notification");
    review();
    expect(outbox().status).toBe("approved");
  });

  it("resolves the current verified account address at delivery and ignores the legacy notification address", async () => {
    account(OWNER, "old-verified@example.com");
    decided();
    db.prepare("INSERT INTO user_emails (user_id, email, updated_at) VALUES (?, ?, ?)")
      .run(OWNER, "legacy-notification@example.com", STAMP);
    account(OWNER, "current-verified@example.com");
    const sendMail = vi.fn().mockResolvedValue(undefined);
    expect(await deliver(sendMail)).toEqual({ sent: 1, failed: 0 });
    expect(sendMail.mock.calls[0][1].to).toBe("current-verified@example.com");
    expect(JSON.stringify(outbox())).not.toContain("@");
  });

  it.each(["missing", "blank", "header_injection", "banned"])("does not use legacy mail when the current verified account is %s", async condition => {
    decided();
    db.prepare("INSERT INTO user_emails (user_id, email, updated_at) VALUES (?, ?, ?)")
      .run(OWNER, "legacy-notification@example.com", STAMP);
    if (condition !== "missing") account(OWNER, condition === "blank" ? "   "
      : condition === "header_injection" ? "user@example.com\r\nBcc: other@example.com" : "verified@example.com");
    if (condition === "banned") db.prepare("INSERT INTO identity_ban (user_id, created_at) VALUES (?, ?)").run(OWNER, APPLICATION_CREATED);
    const sendMail = vi.fn();
    expect(await deliver(sendMail)).toEqual({ sent: 0, failed: 1 });
    expect(sendMail).not.toHaveBeenCalled();
    expect(outbox()).toMatchObject({ attempts: 1, sent_at: null, lease_until: null, next_attempt_at: afterMinutes(5) });
  });

  it.each(["replaced", "removed", "owner_changed", "status_changed"])("cancels a stale decision when its application was %s", async change => {
    account();
    decided();
    if (change === "removed") db.prepare("DELETE FROM research_applications WHERE owner = ?").run(OWNER);
    if (change === "replaced") db.prepare(`UPDATE research_applications
      SET id = ?, status = 'pending', reviewed_at = NULL, apps_json = ? WHERE owner = ?`)
      .run("11111111-1111-4111-8111-111111111111", JSON.stringify(APPS), OWNER);
    if (change === "owner_changed") db.prepare("UPDATE research_applications SET owner = '10002' WHERE owner = ?").run(OWNER);
    if (change === "status_changed") db.prepare("UPDATE research_applications SET status = 'rejected' WHERE owner = ?").run(OWNER);
    const sendMail = vi.fn();
    expect(await deliver(sendMail)).toEqual({ sent: 0, failed: 0 });
    expect(sendMail).not.toHaveBeenCalled();
    expect(outbox()).toMatchObject({ cancelled: 1, attempts: 0, sent_at: null });
  });

  it("checks the application again after leasing, so a newly replaced application receives no obsolete mail", async () => {
    account();
    decided();
    const prepare = env.DB.prepare.bind(env.DB);
    let replaced = false;
    env.DB.prepare = sql => {
      const statement = prepare(sql);
      if (sql.includes("SELECT e.email")) {
        const first = statement.first;
        statement.first = async () => {
          if (!replaced) {
            replaced = true;
            db.prepare(`UPDATE research_applications SET id = ?, status = 'pending', reviewed_at = NULL, apps_json = ?
              WHERE owner = ?`).run("11111111-1111-4111-8111-111111111111", JSON.stringify(APPS), OWNER);
          }
          return first();
        };
      }
      return statement;
    };
    const sendMail = vi.fn();
    expect(await deliver(sendMail)).toEqual({ sent: 0, failed: 1 });
    expect(sendMail).not.toHaveBeenCalled();
    expect(await deliver(sendMail, NOW + 5 * 60_000)).toEqual({ sent: 0, failed: 0 });
    expect(outbox().cancelled).toBe(1);
  });

  it("lets only one concurrent invocation claim a row even when both selected it before the lease", async () => {
    account();
    decided();
    const selected = deferred();
    const prepare = env.DB.prepare.bind(env.DB);
    let reads = 0;
    env.DB.prepare = sql => {
      const statement = prepare(sql);
      if (sql.includes("SELECT application_id FROM research_notification_outbox")) {
        const all = statement.all;
        statement.all = async () => {
          const result = await all();
          if (++reads === 2) selected.resolve();
          await selected.promise;
          return result;
        };
      }
      return statement;
    };
    const sendMail = vi.fn().mockResolvedValue(undefined);
    const results = await Promise.all([deliver(sendMail), deliver(sendMail)]);
    expect(results.map(result => result.sent).sort()).toEqual([0, 1]);
    expect(results.every(result => result.failed === 0)).toBe(true);
    expect(sendMail).toHaveBeenCalledTimes(1);
    expect(outbox()).toMatchObject({ attempts: 1, sent_at: STAMP, lease_until: null });
  });

  it("keeps an in-flight lease exclusive and retries a crashed sender only after expiry", async () => {
    account();
    decided();
    db.prepare("UPDATE research_notification_outbox SET lease_until = ?, attempts = 1 WHERE application_id = ?")
      .run(afterMinutes(10), idFor(OWNER));
    const sendMail = vi.fn().mockResolvedValue(undefined);
    expect(await deliver(sendMail, NOW + 10 * 60_000 - 1)).toEqual({ sent: 0, failed: 0 });
    expect(sendMail).not.toHaveBeenCalled();
    expect(await deliver(sendMail, NOW + 10 * 60_000)).toEqual({ sent: 1, failed: 0 });
    expect(outbox()).toMatchObject({ attempts: 2, sent_at: afterMinutes(10), lease_until: null });
  });

  it("retries failed mail when due, increases backoff to a one-hour cap, and marks only success as sent", async () => {
    account();
    decided();
    const errorLog = vi.spyOn(console, "error").mockImplementation(() => {});
    const sendMail = vi.fn().mockRejectedValue(new Error("smtp refused recipient verified-10001@example.com"));
    expect(await deliver(sendMail)).toEqual({ sent: 0, failed: 1 });
    expect(outbox()).toMatchObject({ attempts: 1, sent_at: null, lease_until: null, next_attempt_at: afterMinutes(5) });
    expect(await deliver(sendMail, NOW + 5 * 60_000 - 1)).toEqual({ sent: 0, failed: 0 });
    expect(sendMail).toHaveBeenCalledTimes(1);
    expect(await deliver(sendMail, NOW + 5 * 60_000)).toEqual({ sent: 0, failed: 1 });
    expect(outbox()).toMatchObject({ attempts: 2, sent_at: null, next_attempt_at: afterMinutes(15) });
    db.prepare("UPDATE research_notification_outbox SET attempts = 12 WHERE application_id = ?").run(idFor(OWNER));
    expect(await deliver(sendMail, NOW + 15 * 60_000)).toEqual({ sent: 0, failed: 1 });
    expect(outbox()).toMatchObject({ attempts: 13, sent_at: null, next_attempt_at: afterMinutes(75) });
    sendMail.mockResolvedValue(undefined);
    expect(await deliver(sendMail, NOW + 75 * 60_000)).toEqual({ sent: 1, failed: 0 });
    expect(outbox()).toMatchObject({ attempts: 14, sent_at: afterMinutes(75), lease_until: null });
    expect(await deliver(sendMail, NOW + 76 * 60_000)).toEqual({ sent: 0, failed: 0 });
    expect(sendMail).toHaveBeenCalledTimes(4);
    expect(errorLog).not.toHaveBeenCalled();
  });

  it("drains at most twenty due applications in each invocation", async () => {
    for (let index = 0; index < 21; index++) {
      const owner = String(10001 + index);
      account(owner);
      decided("approved", owner);
    }
    const sendMail = vi.fn().mockResolvedValue(undefined);
    expect(await deliver(sendMail)).toEqual({ sent: 20, failed: 0 });
    expect(db.prepare("SELECT count(*) AS n FROM research_notification_outbox WHERE sent_at IS NULL").get().n).toBe(1);
    expect(await deliver(sendMail)).toEqual({ sent: 1, failed: 0 });
    expect(sendMail).toHaveBeenCalledTimes(21);
  });

  it("does not touch the database when SMTP credentials are not configured", async () => {
    const prepare = vi.fn(() => { throw new Error("database must not be accessed"); });
    expect(await notifyResearchApplicants({ DB: { prepare } }, { now: NOW }))
      .toEqual({ sent: 0, failed: 0, skipped: "mail_not_configured" });
    expect(await notifyResearchApplicants({ DB: { prepare }, FOXMAIL_USER: "fixture@example.com" }, { now: NOW }))
      .toEqual({ sent: 0, failed: 0, skipped: "mail_not_configured" });
    expect(prepare).not.toHaveBeenCalled();
  });
});
