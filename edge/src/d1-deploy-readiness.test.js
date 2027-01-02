import { DatabaseSync } from "node:sqlite";
import { readdirSync, readFileSync } from "node:fs";
import { dirname, resolve } from "node:path";
import { fileURLToPath } from "node:url";
import { describe, expect, it, vi } from "vitest";
import {
  READINESS_PROBES, READINESS_SQL, REQUIRED_MIGRATION, REQUIRED_RESEARCH_MIGRATION,
  REQUIRED_PROMOTION_MIGRATION, waitForD1Readiness,
  REQUIRED_REFERRAL_MIGRATION, REQUIRED_NOTIFICATION_MIGRATION,
} from "../scripts/check-d1-readiness.mjs";
import { splitStatements } from "../scripts/sql-statements.mjs";

const ENV = {
  CLOUDFLARE_D1_TOKEN: "unit-test-d1-token",
  CLOUDFLARE_ACCOUNT_ID: "unit-test-account",
  CLOUDFLARE_D1_DATABASE_ID: "unit-test-database",
};
const readyFlags = () => ({
  migration_applied: 1, overrides_ready: 1, archive_ready: 1, admin_view_ready: 1, public_view_ready: 1,
  research_migration_applied: 1, research_table_ready: 1,
  promotion_migration_applied: 1, promotion_claims_ready: 1, promotion_pending_index_ready: 1,
  promotion_owner_index_ready: 1, promotion_status_index_ready: 1,
  research_referral_migration_applied: 1, research_invite_codes_ready: 1, research_referrals_ready: 1,
  research_referral_index_ready: 1, research_reward_index_ready: 1, research_reward_trigger_ready: 1,
  research_notification_migration_applied: 1, research_outbox_ready: 1, research_outbox_index_ready: 1,
  research_notification_trigger_ready: 1,
});
const apiResponse = (body, status = 200) => ({
  ok: status >= 200 && status < 300, status, json: async () => body,
});
const queryResponse = (results) => apiResponse({
  success: true, errors: [], result: [{ success: true, results }],
});
const readyFetch = () => vi.fn(async (_url, request) => queryResponse(
  JSON.parse(request.body).sql === READINESS_SQL ? [readyFlags()] : [],
));

function options(fetchImpl) {
  let clock = 0;
  return {
    env: ENV, fetchImpl, log: vi.fn(), now: () => clock,
    wait: vi.fn(async (milliseconds) => { clock += milliseconds; }),
    maxWaitMs: 30, pollIntervalMs: 10, requestTimeoutMs: 15,
  };
}

describe("D1 production deployment readiness gate", () => {
  it("requires all migration records, their schema and queryable columns, using SELECT only", async () => {
    const fetchImpl = readyFetch();
    const config = options(fetchImpl);
    await expect(waitForD1Readiness(config)).resolves.toEqual({ ready: true, attempts: 1 });
    expect(config.wait).not.toHaveBeenCalled();
    expect(fetchImpl).toHaveBeenCalledTimes(1 + READINESS_PROBES.length);
    expect(fetchImpl.mock.calls.map(([, request]) => JSON.parse(request.body).sql))
      .toEqual([READINESS_SQL, ...READINESS_PROBES.map((probe) => probe.sql)]);
    for (const [url, request] of fetchImpl.mock.calls) {
      expect(url).toBe("https://api.cloudflare.com/client/v4/accounts/unit-test-account/d1/database/unit-test-database/query");
      expect(request.method).toBe("POST");
      expect(request.headers.Authorization).toBe("Bearer unit-test-d1-token");
      expect(request.signal).toBeInstanceOf(AbortSignal);
      expect(JSON.parse(request.body).sql).toMatch(/^SELECT\b/);
    }
    for (const probe of READINESS_PROBES) expect(probe.sql).toMatch(/LIMIT 0$/);
    expect(config.log).toHaveBeenCalledWith(expect.stringContaining(REQUIRED_MIGRATION));
    expect(config.log).toHaveBeenCalledWith(expect.stringContaining(REQUIRED_RESEARCH_MIGRATION));
    expect(config.log).toHaveBeenCalledWith(expect.stringContaining(REQUIRED_PROMOTION_MIGRATION));
    expect(config.log).toHaveBeenCalledWith(expect.stringContaining(REQUIRED_REFERRAL_MIGRATION));
    expect(config.log).toHaveBeenCalledWith(expect.stringContaining(REQUIRED_NOTIFICATION_MIGRATION));
  });

  it.each([
    "migration_applied", "overrides_ready", "archive_ready", "admin_view_ready", "public_view_ready",
    "research_migration_applied", "research_table_ready",
    "promotion_migration_applied", "promotion_claims_ready", "promotion_pending_index_ready",
    "promotion_owner_index_ready", "promotion_status_index_ready",
    "research_referral_migration_applied", "research_invite_codes_ready", "research_referrals_ready",
    "research_referral_index_ready", "research_reward_index_ready", "research_reward_trigger_ready",
    "research_notification_migration_applied", "research_outbox_ready", "research_outbox_index_ready",
    "research_notification_trigger_ready",
  ])(
    "waits when %s is pending, then completes when the migration is ready", async (flag) => {
      const fetchImpl = readyFetch().mockResolvedValueOnce(queryResponse([{ ...readyFlags(), [flag]: 0 }]));
      const config = options(fetchImpl);
      await expect(waitForD1Readiness(config)).resolves.toEqual({ ready: true, attempts: 2 });
      expect(config.wait).toHaveBeenCalledTimes(1);
      expect(config.wait).toHaveBeenCalledWith(10);
      expect(fetchImpl).toHaveBeenCalledTimes(2 + READINESS_PROBES.length);
      expect(config.log.mock.calls[0][0]).toContain(flag);
    },
  );

  it.each([
    "migration_applied", "research_migration_applied", "research_table_ready",
    "promotion_migration_applied", "promotion_claims_ready",
  ])(
    "bounds polling and blocks deployment while %s is missing", async (flag) => {
      const fetchImpl = vi.fn(async () => queryResponse([{ ...readyFlags(), [flag]: 0 }]));
      const config = options(fetchImpl);
      await expect(waitForD1Readiness(config)).rejects.toThrow(`timed out after 30ms (pending: ${flag}); deployment blocked`);
      expect(fetchImpl).toHaveBeenCalledTimes(3);
      expect(config.wait.mock.calls).toEqual([[10], [10], [10]]);
      expect(fetchImpl.mock.calls.every(([, request]) => JSON.parse(request.body).sql === READINESS_SQL)).toBe(true);
    },
  );

  it.each([
    ["permission error", () => apiResponse({ success: false, errors: [{ code: 10000 }], result: null }, 403), /authentication\/permission error/],
    ["quota exhaustion on HTTP 200", () => apiResponse({ success: false, errors: [{ code: 7500, message: "D1 free tier daily row read limit exceeded" }], result: [] }), /quota error/],
    ["top-level API error", () => apiResponse({ success: false, errors: [{ code: 7500 }], result: [] }), /API error/],
    ["SQL result error on HTTP 200", () => apiResponse({ success: true, result: [{ success: false, error: "no such table", results: [] }] }), /API error/],
    ["missing top-level success", () => apiResponse({ result: [{ success: true, results: [readyFlags()] }] }), /API error/],
    ["missing statement success", () => apiResponse({ success: true, result: [{ results: [readyFlags()] }] }), /malformed API result/],
    ["missing results", () => apiResponse({ success: true, result: [{ success: true }] }), /malformed API result/],
    ["extra statement result", () => apiResponse({ success: true, result: [{ success: true, results: [] }, { success: true, results: [] }] }), /malformed API result/],
    ["invalid readiness flags", () => queryResponse([{ ...readyFlags(), migration_applied: null }]), /malformed readiness flags/],
  ])("fails immediately for %s without retrying", async (_label, response, expected) => {
    const fetchImpl = vi.fn(async () => response());
    const config = options(fetchImpl);
    await expect(waitForD1Readiness(config)).rejects.toThrow(expected);
    expect(fetchImpl).toHaveBeenCalledTimes(1);
    expect(config.wait).not.toHaveBeenCalled();
    expect(config.log).not.toHaveBeenCalled();
  });

  it.each([
    ["network failure", async () => { throw new Error("unit-test-d1-token"); }],
    ["request timeout", async () => { throw new DOMException("request timed out", "TimeoutError"); }],
    ["invalid JSON", async () => ({ ok: true, status: 200, json: async () => { throw new Error("invalid JSON"); } })],
  ])("fails closed on %s without exposing the response or credentials", async (_label, fetchImpl) => {
    const config = options(vi.fn(fetchImpl));
    await expect(waitForD1Readiness(config)).rejects.toThrow("request failed, timed out or returned invalid JSON; deployment blocked");
    expect(config.fetchImpl).toHaveBeenCalledTimes(1);
    expect(config.wait).not.toHaveBeenCalled();
    expect(config.log).not.toHaveBeenCalled();
  });

  it("does not accept a successful ledger check when a view cannot be queried", async () => {
    const fetchImpl = readyFetch().mockImplementation(async (_url, request) => {
      const sql = JSON.parse(request.body).sql;
      if (sql.includes("FROM crowd_airports_admin_visible LIMIT 0")) {
        return apiResponse({ success: true, result: [{ success: false, error: "circularly defined view", results: [] }] });
      }
      return queryResponse(sql === READINESS_SQL ? [readyFlags()] : []);
    });
    const config = options(fetchImpl);
    await expect(waitForD1Readiness(config)).rejects.toThrow(/crowd_airports_admin_visible: API error.*deployment blocked/);
    expect(fetchImpl).toHaveBeenCalledTimes(4);
    expect(config.wait).not.toHaveBeenCalled();
  });

  it("blocks deployment when a recorded promotion table is missing a required column", async () => {
    const fetchImpl = readyFetch().mockImplementation(async (_url, request) => {
      const sql = JSON.parse(request.body).sql;
      if (sql.includes("FROM promotion_ambassador_claims LIMIT 0")) {
        return apiResponse({ success: true, result: [{ success: false, error: "no such column: review_note", results: [] }] });
      }
      return queryResponse(sql === READINESS_SQL ? [readyFlags()] : []);
    });
    const config = options(fetchImpl);
    await expect(waitForD1Readiness(config)).rejects.toThrow(/promotion_ambassador_claims: API error.*deployment blocked/);
    expect(config.wait).not.toHaveBeenCalled();
    expect(config.log).not.toHaveBeenCalled();
  });

  it("rejects unexpected business rows from a LIMIT 0 probe without logging them", async () => {
    const fetchImpl = readyFetch().mockResolvedValueOnce(queryResponse([readyFlags()]))
      .mockResolvedValueOnce(queryResponse([{ name: "private business row" }]));
    const config = options(fetchImpl);
    await expect(waitForD1Readiness(config)).rejects.toThrow(/unexpected rows from LIMIT 0.*deployment blocked/);
    expect(config.log).not.toHaveBeenCalled();
    expect(config.wait).not.toHaveBeenCalled();
  });

  it("blocks deployment when an applicant inventory column is unavailable", async () => {
    const fetchImpl = readyFetch().mockImplementation(async (_url, request) => {
      const sql = JSON.parse(request.body).sql;
      if (sql.includes("FROM research_applications LIMIT 0")) {
        return apiResponse({ success: true, result: [{ success: false, error: "no such column: apps_json", results: [] }] });
      }
      return queryResponse(sql === READINESS_SQL ? [readyFlags()] : []);
    });
    const config = options(fetchImpl);
    await expect(waitForD1Readiness(config)).rejects.toThrow(/research_applications: API error.*deployment blocked/);
    expect(fetchImpl).toHaveBeenCalledTimes(2 + READINESS_PROBES.findIndex(probe => probe.name === "research_applications"));
    expect(config.wait).not.toHaveBeenCalled();
    expect(config.log).not.toHaveBeenCalled();
  });

  it("dry run never reads credentials or makes a production request", async () => {
    const env = new Proxy({}, { get() { throw new Error("dry run accessed credentials"); } });
    const fetchImpl = vi.fn();
    await expect(waitForD1Readiness({ dryRun: true, env, fetchImpl, log: vi.fn() }))
      .resolves.toEqual({ skipped: true });
    expect(fetchImpl).not.toHaveBeenCalled();
  });

  it("missing credentials block deployment before any request", async () => {
    const config = { ...options(vi.fn()), env: {} };
    await expect(waitForD1Readiness(config)).rejects.toThrow(/requires CLOUDFLARE_D1_TOKEN.*deployment blocked/);
    expect(config.fetchImpl).not.toHaveBeenCalled();
    expect(config.wait).not.toHaveBeenCalled();
  });

  it("supports the existing API-token fallback", async () => {
    const fetchImpl = readyFetch();
    await waitForD1Readiness({ ...options(fetchImpl), env: { CLOUDFLARE_API_TOKEN: "unit-test-api-token" } });
    expect(fetchImpl.mock.calls[0][1].headers.Authorization).toBe("Bearer unit-test-api-token");
  });

  it("resolves the probes against the actual migrated SQLite schema", async () => {
    const db = new DatabaseSync(":memory:");
    try {
      const migrations = resolve(dirname(fileURLToPath(import.meta.url)), "..", "migrations");
      for (const name of readdirSync(migrations).filter((file) => file.endsWith(".sql")).sort()) {
        for (const statement of splitStatements(readFileSync(resolve(migrations, name), "utf8"))) db.exec(statement);
      }
      db.exec("CREATE TABLE d1_migrations (name TEXT PRIMARY KEY)");
      const required = [
        [REQUIRED_MIGRATION, "migration_applied"],
        [REQUIRED_PROMOTION_MIGRATION, "promotion_migration_applied"],
        [REQUIRED_RESEARCH_MIGRATION, "research_migration_applied"],
        [REQUIRED_REFERRAL_MIGRATION, "research_referral_migration_applied"],
        [REQUIRED_NOTIFICATION_MIGRATION, "research_notification_migration_applied"],
      ];
      const expected = { ...readyFlags(), ...Object.fromEntries(required.map(([, flag]) => [flag, 0])) };
      expect(db.prepare(READINESS_SQL).get()).toMatchObject(expected);
      for (const [migration, flag] of required) {
        db.prepare("INSERT INTO d1_migrations (name) VALUES (?)").run(migration);
        expected[flag] = 1;
        expect(db.prepare(READINESS_SQL).get()).toMatchObject(expected);
      }
      expect(db.prepare(READINESS_SQL).get()).toMatchObject(readyFlags());
      for (const probe of READINESS_PROBES) expect(db.prepare(probe.sql).all()).toEqual([]);

      for (const [trigger, flag] of [
        ["research_referral_grants", "research_reward_trigger_ready"],
        ["research_review_notification", "research_notification_trigger_ready"],
      ]) {
        db.exec("SAVEPOINT missing_research_trigger");
        db.exec(`DROP TRIGGER ${trigger}`);
        expect(db.prepare(READINESS_SQL).get()).toMatchObject({ ...readyFlags(), [flag]: 0 });
        db.exec("ROLLBACK TO missing_research_trigger");
        db.exec("RELEASE missing_research_trigger");
      }

      const outboxProbe = READINESS_PROBES.find((probe) => probe.name === "research_notification_outbox");
      db.exec("ALTER TABLE research_notification_outbox RENAME COLUMN lease_until TO old_lease_until");
      expect(db.prepare(READINESS_SQL).get()).toMatchObject(readyFlags());
      expect(() => db.prepare(outboxProbe.sql).all()).toThrow(/lease_until/);
      db.exec("ALTER TABLE research_notification_outbox RENAME COLUMN old_lease_until TO lease_until");

      db.exec("ALTER TABLE research_applications RENAME COLUMN apps_json TO inventory");
      expect(db.prepare(READINESS_SQL).get()).toMatchObject(readyFlags());
      const researchProbe = READINESS_PROBES.find((probe) => probe.name === "research_applications");
      expect(() => db.prepare(researchProbe.sql).all()).toThrow(/apps_json/);
      db.exec("ALTER TABLE research_applications RENAME COLUMN inventory TO apps_json");

      const promotionProbe = READINESS_PROBES.find((probe) => probe.name === "promotion_ambassador_claims");
      db.exec("ALTER TABLE promotion_ambassador_claims RENAME COLUMN reviewed_level TO legacy_reviewed_level");
      expect(db.prepare(READINESS_SQL).get()).toMatchObject(readyFlags());
      expect(() => db.prepare(promotionProbe.sql).all()).toThrow(/no such column.*reviewed_level/i);
      db.exec("ALTER TABLE promotion_ambassador_claims RENAME COLUMN legacy_reviewed_level TO reviewed_level");

      db.exec("SAVEPOINT missing_promotion_schema");
      db.exec("DROP TABLE promotion_ambassador_claims");
      expect(db.prepare(READINESS_SQL).get()).toMatchObject({
        ...readyFlags(), promotion_claims_ready: 0, promotion_pending_index_ready: 0,
        promotion_owner_index_ready: 0, promotion_status_index_ready: 0,
      });
      db.exec("ROLLBACK TO missing_promotion_schema");
      db.exec("RELEASE missing_promotion_schema");

      db.exec("DROP VIEW crowd_airports_visible");
      db.exec("CREATE VIEW crowd_airports_visible AS SELECT * FROM crowd_airports_visible");
      expect(db.prepare(READINESS_SQL).get()).toMatchObject(readyFlags());
      const publicViewProbe = READINESS_PROBES.find((probe) => probe.name === "crowd_airports_visible");
      expect(() => db.prepare(publicViewProbe.sql).all()).toThrow(/circular/);
    } finally {
      db.close();
    }
  });
});
