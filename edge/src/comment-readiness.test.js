// Tests for the readiness writer (edge/src/comment-readiness.js) and its effect on the read route.
//
// These run the real read route against a D1 double whose metadata row is written by the real
// writer, so the pair is verified together: what the writer stores is what the reader accepts.
// Still not a SQLite/D1 emulator: constraints and SQL syntax are not proven here.
import { describe, expect, it } from "vitest";
import worker from "./index.js";
import { canonicalUtcNow } from "./comment-readiness.js";

const SYNC_SECRET = "fixture-sync-secret-with-more-than-32-characters";

const verdict = (overrides = {}) => ({
  snapshotGeneration: "baseline-1",
  baselineComplete: true,
  outboxCaughtUp: true,
  outboxLagSeconds: 0,
  unexplainedDiffs: 0,
  ...overrides,
});

/** Minimal D1 double: one readiness row, one comment table. */
class ReadinessD1 {
  constructor(readiness = null, rows = []) {
    this.readiness = readiness;
    this.rows = rows;
    this.writes = [];
    this.queries = 0;
  }

  prepare(sql) {
    const db = this;
    return {
      _sql: sql,
      _args: null,
      bind(...args) {
        this._args = args;
        return this;
      },
      async first() {
        db.queries += 1;
        if (sql.includes("comment_readiness_metadata")) return db.readiness;
        return null;
      },
      async run() {
        db.writes.push({ sql, args: this._args });
        if (sql.includes("comment_readiness_metadata")) {
          const [generation, baseline, caughtUp, lag, reconciledAt, diffs] = this._args;
          db.readiness = {
            snapshot_generation: generation,
            baseline_complete: baseline,
            outbox_caught_up: caughtUp,
            outbox_lag_seconds: lag,
            last_reconciled_at: reconciledAt,
            unexplained_diffs: diffs,
          };
        }
        return { success: true };
      },
      async all() {
        db.queries += 1;
        return { results: db.rows };
      },
    };
  }
}

function readinessRequest(body, { secret = SYNC_SECRET, method = "POST" } = {}) {
  return worker.fetch(new Request("https://edge.test/internal/v1/comment-readiness", {
    method,
    headers: { "Content-Type": "application/json", "X-Comment-Sync-Secret": secret },
    body: method === "POST" ? JSON.stringify(body) : undefined,
  }), { SYNC_SECRET, DB: currentDb });
}

let currentDb = null;

describe("comment readiness writer", () => {
  it("stores the verdict in canonical UTC microsecond form", async () => {
    currentDb = new ReadinessD1();
    const response = await readinessRequest(verdict());

    expect(response.status).toBe(204);
    expect(response.headers.get("Cache-Control")).toBe("no-store");
    expect(await response.text()).toBe("");
    expect(currentDb.writes).toHaveLength(1);
    const stored = currentDb.readiness;
    expect(stored.last_reconciled_at).toMatch(/^\d{4}-\d{2}-\d{2}T\d{2}:\d{2}:\d{2}\.\d{6}Z$/);
    expect(stored.baseline_complete).toBe(1);
    expect(stored.unexplained_diffs).toBe(0);
  });

  it("opens the read route once a safe verdict is stored", async () => {
    currentDb = new ReadinessD1(null, []);
    const closed = await worker.fetch(new Request("https://edge.test/api/v1/comments?kind=plan&target=42"), { DB: currentDb });
    expect(closed.status).toBe(503);

    await readinessRequest(verdict());
    const open = await worker.fetch(new Request("https://edge.test/api/v1/comments?kind=plan&target=42"), { DB: currentDb });
    expect(open.status).toBe(200);
    expect(open.headers.get("Cache-Control")).toBe("private, no-store");
  });

  it("keeps the read route closed when the stored verdict is not safe", async () => {
    currentDb = new ReadinessD1();
    // 600s lag is recorded truthfully, but the reader only trusts <=120s.
    await readinessRequest(verdict({ outboxLagSeconds: 600 }));
    const response = await worker.fetch(new Request("https://edge.test/api/v1/comments?kind=plan&target=42"), { DB: currentDb });

    expect(response.status).toBe(503);
    expect(await response.json()).toEqual({ error: "not_ready" });
  });

  it("can close the read route again by recording a gap", async () => {
    currentDb = new ReadinessD1();
    await readinessRequest(verdict());
    await readinessRequest(verdict({ outboxCaughtUp: false, unexplainedDiffs: 3 }));

    const response = await worker.fetch(new Request("https://edge.test/api/v1/comments?kind=plan&target=42"), { DB: currentDb });
    expect(response.status).toBe(503);
  });

  it("refuses a wrong or short secret without writing", async () => {
    currentDb = new ReadinessD1();
    for (const secret of ["short", "x".repeat(SYNC_SECRET.length)]) {
      const response = await readinessRequest(verdict(), { secret });
      expect(response.status).toBe(401);
      expect(response.headers.get("Cache-Control")).toBe("no-store");
    }
    expect(currentDb.writes).toHaveLength(0);
  });

  it("rejects GET", async () => {
    currentDb = new ReadinessD1();
    const response = await readinessRequest(verdict(), { method: "GET" });
    expect(response.status).toBe(405);
    expect(response.headers.get("Allow")).toBe("POST");
    expect(currentDb.writes).toHaveLength(0);
  });

  it.each([
    ["missing key", { snapshotGeneration: "b", baselineComplete: true, outboxCaughtUp: true, outboxLagSeconds: 0 }],
    ["extra key", { ...verdict(), surprise: 1 }],
    ["empty generation", verdict({ snapshotGeneration: "" })],
    ["long generation", verdict({ snapshotGeneration: "x".repeat(65) })],
    ["unsafe generation", verdict({ snapshotGeneration: "baseline 1;drop" })],
    ["non-boolean flag", verdict({ baselineComplete: "yes" })],
    ["negative lag", verdict({ outboxLagSeconds: -1 })],
    ["lag above cap", verdict({ outboxLagSeconds: 3601 })],
    ["fractional lag", verdict({ outboxLagSeconds: 1.5 })],
    ["negative diffs", verdict({ unexplainedDiffs: -1 })],
  ])("rejects an invalid verdict (%s)", async (_label, body) => {
    currentDb = new ReadinessD1();
    const response = await readinessRequest(body);
    expect(response.status).toBe(400);
    expect(response.headers.get("Cache-Control")).toBe("no-store");
    expect(currentDb.writes).toHaveLength(0);
  });

  it("rejects a non-object body", async () => {
    currentDb = new ReadinessD1();
    const response = await worker.fetch(new Request("https://edge.test/internal/v1/comment-readiness", {
      method: "POST",
      headers: { "Content-Type": "application/json", "X-Comment-Sync-Secret": SYNC_SECRET },
      body: "[1,2,3]",
    }), { SYNC_SECRET, DB: currentDb });
    expect(response.status).toBe(400);
  });

  it("formats timestamps as six-digit UTC without a Date round-trip loss", () => {
    expect(canonicalUtcNow(Date.parse("2026-12-15T00:00:00.123Z"))).toBe("2026-12-15T00:00:00.123000Z");
    expect(canonicalUtcNow(0)).toBe("1970-01-01T00:00:00.000000Z");
  });
});
