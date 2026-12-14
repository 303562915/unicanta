// Reconciler tests (edge/src/comment-reconcile.js).
//
// These drive the module against a fake RPC and a stub D1, so they prove the verdict logic only:
// when the gate may open, when it must stay closed, and when the stored row must not be touched at
// all. They do not execute PostgREST, real D1 SQL, or Cloudflare Cron.
import { describe, expect, it } from "vitest";
import { canonicalNow, reconcileComments } from "./comment-reconcile.js";

const configured = {
  SUPABASE_RPC_URL: "https://rpc.test/rest/v1/rpc/",
  SUPABASE_SYNC_TOKEN: "fixture-sender-token-with-more-than-32-characters",
  SUPABASE_SERVICE_KEY: "fixture-service-key",
};

function fakeFetch(result) {
  const calls = [];
  const impl = async (url, init) => {
    calls.push({ url: String(url), init });
    if (result instanceof Error) throw result;
    return new Response(JSON.stringify(result.body ?? {}), { status: result.status ?? 200 });
  };
  return { impl, calls };
}

function fakeDb(n) {
  const writes = [];
  const db = {
    writes,
    prepare(sql) {
      const statement = {
        args: [],
        bind(...args) {
          statement.args = args;
          return statement;
        },
        async first() {
          if (/count/i.test(sql)) return { n };
          return null;
        },
        async run() {
          writes.push({ sql, args: statement.args });
          return { success: true };
        },
      };
      return statement;
    },
  };
  return db;
}

const measure = (comments, pending = 0, maxLagSeconds = 0) => ({ body: { comments, pending, maxLagSeconds } });

describe("comment reconciler", () => {
  it("does nothing until the reconciler is configured", async () => {
    const { impl, calls } = fakeFetch(measure(1));
    const result = await reconcileComments({ DB: fakeDb(1) }, { fetchImpl: impl });

    expect(result).toEqual({ skipped: true, reason: "not_configured" });
    expect(calls).toHaveLength(0);
  });

  it("leaves the readiness row untouched when the RPC refuses (402)", async () => {
    const db = fakeDb(1082);
    const { impl } = fakeFetch({ status: 402, body: { message: "exceed_egress_quota" } });
    const result = await reconcileComments({ ...configured, DB: db }, { fetchImpl: impl });

    expect(result).toMatchObject({ skipped: false, error: "measure_failed", status: 402 });
    expect(db.writes).toHaveLength(0);
  });

  it("leaves the readiness row untouched when the RPC is unreachable", async () => {
    const db = fakeDb(1082);
    const { impl } = fakeFetch(new Error("boom"));
    const result = await reconcileComments({ ...configured, DB: db }, { fetchImpl: impl });

    expect(result).toMatchObject({ skipped: false, error: "measure_unreachable" });
    expect(db.writes).toHaveLength(0);
  });

  it("rejects a malformed measurement instead of trusting it", async () => {
    const db = fakeDb(10);
    const { impl } = fakeFetch({ body: { comments: "many", pending: 0, maxLagSeconds: 0 } });
    const result = await reconcileComments({ ...configured, DB: db }, { fetchImpl: impl });

    expect(result).toMatchObject({ skipped: false, error: "measure_malformed" });
    expect(db.writes).toHaveLength(0);
  });

  it("opens the gate when counts match and the queue is drained", async () => {
    const db = fakeDb(1082);
    const { impl } = fakeFetch(measure(1082, 0, 2));
    const result = await reconcileComments({ ...configured, DB: db }, { fetchImpl: impl });

    expect(result).toMatchObject({ ready: true, comments: 1082, d1Live: 1082, diffs: 0, pending: 0 });
    expect(db.writes).toHaveLength(1);
    const args = db.writes[0].args;
    expect(args[1]).toBe(1); // outbox_caught_up
    expect(args[3]).toMatch(/^\d{4}-\d{2}-\d{2}T\d{2}:\d{2}:\d{2}\.\d{6}Z$/);
    expect(args[4]).toBe(0); // unexplained_diffs
  });

  it("keeps the gate closed when D1 has fewer rows than Supabase", async () => {
    const db = fakeDb(1079);
    const { impl } = fakeFetch(measure(1082));
    const result = await reconcileComments({ ...configured, DB: db }, { fetchImpl: impl });

    expect(result).toMatchObject({ ready: false, diffs: 3 });
    expect(db.writes[0].args[4]).toBe(3);
  });

  it("keeps the gate closed when D1 has more rows than Supabase", async () => {
    const db = fakeDb(1084);
    const { impl } = fakeFetch(measure(1082));
    const result = await reconcileComments({ ...configured, DB: db }, { fetchImpl: impl });

    expect(result).toMatchObject({ ready: false, diffs: 2 });
  });

  it("keeps the gate closed while the outbox still has pending events", async () => {
    const db = fakeDb(1082);
    const { impl } = fakeFetch(measure(1082, 4, 3));
    const result = await reconcileComments({ ...configured, DB: db }, { fetchImpl: impl });

    expect(result).toMatchObject({ ready: false, pending: 4 });
    expect(db.writes[0].args[1]).toBe(0); // outbox_caught_up
  });

  it("keeps the gate closed when outbox lag exceeds the budget", async () => {
    const db = fakeDb(1082);
    const { impl } = fakeFetch(measure(1082, 0, 600));
    const result = await reconcileComments({ ...configured, DB: db }, { fetchImpl: impl });

    expect(result.ready).toBe(false);
  });

  it("keeps the gate closed when D1 cannot be counted", async () => {
    const db = {
      prepare() {
        return {
          bind() {
            return this;
          },
          async first() {
            throw new Error("d1 down");
          },
          async run() {
            throw new Error("must not write");
          },
        };
      },
    };
    const { impl } = fakeFetch(measure(1082));
    const result = await reconcileComments({ ...configured, DB: db }, { fetchImpl: impl });

    expect(result).toMatchObject({ skipped: false, error: "d1_count_failed" });
  });

  it("formats the reconciliation timestamp with six fractional digits", () => {
    expect(canonicalNow(Date.parse("2026-12-14T18:00:00.123Z"))).toBe("2026-12-14T18:00:00.123000Z");
  });
});
