import { describe, expect, it, vi } from "vitest";
import { DatabaseSync } from "node:sqlite";
import { runBackendWatchdog, shouldRunBackendWatchdog } from "./backend-watchdog.js";

function makeD1() {
  const sqlite = new DatabaseSync(":memory:");
  sqlite.exec(`
    CREATE TABLE backend_watchdog_state (
      id INTEGER PRIMARY KEY CHECK (id = 1),
      owner TEXT NOT NULL,
      lease_until INTEGER NOT NULL,
      cooldown_until INTEGER NOT NULL DEFAULT 0
    )
  `);
  return {
    prepare(sql) {
      let values = [];
      return {
        bind(...params) { values = params; return this; },
        async run() {
          const result = sqlite.prepare(sql).run(...values);
          return { meta: { changes: Number(result.changes) } };
        },
      };
    },
    sqlite,
  };
}

describe("Cloudflare backend watchdog", () => {
  it("runs on ten-minute marks of the five-minute Worker cron", () => {
    expect(shouldRunBackendWatchdog(Date.UTC(2026, 11, 25, 0, 0))).toBe(true);
    expect(shouldRunBackendWatchdog(Date.UTC(2026, 11, 25, 0, 5))).toBe(false);
    expect(shouldRunBackendWatchdog(Date.UTC(2026, 11, 25, 0, 10))).toBe(true);
    expect(shouldRunBackendWatchdog(Date.UTC(2026, 11, 25, 0, 17))).toBe(false);
  });

  it("skips without a Supabase access token", async () => {
    const fetchImpl = vi.fn();
    expect(await runBackendWatchdog({}, fetchImpl, vi.fn())).toEqual({
      state: "skipped",
      reason: "token_missing",
    });
    expect(fetchImpl).not.toHaveBeenCalled();
  });

  it("probes Supabase and checks checkpoint latency from the Worker", async () => {
    const db = makeD1();
    const fetchImpl = vi.fn()
      .mockResolvedValueOnce(new Response(JSON.stringify([{ ok: 1 }]), { status: 200 }))
      .mockResolvedValueOnce(new Response(JSON.stringify({ result: [] }), { status: 200 }));
    const result = await runBackendWatchdog(
      { DB: db, SUPABASE_ACCESS_TOKEN: "fixture-token", SUPABASE_PROJECT_REF: "fixture-ref" },
      fetchImpl,
      vi.fn(),
    );
    expect(result).toEqual({ state: "healthy", queryMs: expect.any(Number), worstCheckpointSeconds: 0 });
    expect(fetchImpl).toHaveBeenCalledTimes(2);
    expect(fetchImpl.mock.calls[0][0]).toContain("/projects/fixture-ref/database/query");
    expect(fetchImpl.mock.calls[1][0]).toContain("/projects/fixture-ref/analytics/endpoints/logs");
    expect(db.sqlite.prepare("SELECT lease_until, cooldown_until FROM backend_watchdog_state WHERE id = 1").get())
      .toEqual({ lease_until: 0, cooldown_until: 0 });
    db.sqlite.close();
  });

  it("prevents a second invocation from overlapping an active lease", async () => {
    const db = makeD1();
    db.sqlite.prepare("INSERT INTO backend_watchdog_state (id, owner, lease_until, cooldown_until) VALUES (1, 'other', ?, 0)")
      .run(Date.now() + 60_000);
    const fetchImpl = vi.fn();
    const result = await runBackendWatchdog(
      { DB: db, SUPABASE_ACCESS_TOKEN: "fixture-token", SUPABASE_PROJECT_REF: "fixture-ref" },
      fetchImpl,
      vi.fn(),
    );
    expect(result).toEqual({ state: "skipped", reason: "already_running_or_cooling_down" });
    expect(fetchImpl).not.toHaveBeenCalled();
    db.sqlite.close();
  });

  it("sets a cooldown after a restart and releases the lease", async () => {
    const db = makeD1();
    const fetchImpl = vi.fn()
      .mockResolvedValueOnce(new Response("down", { status: 503 }))
      .mockResolvedValueOnce(new Response("down", { status: 503 }))
      .mockResolvedValueOnce(new Response("down", { status: 503 }))
      .mockResolvedValueOnce(new Response("down", { status: 503 }))
      .mockResolvedValueOnce(new Response("{}", { status: 200 }))
      .mockResolvedValueOnce(new Response(JSON.stringify({ status: "ACTIVE_HEALTHY" }), { status: 200 }))
      .mockResolvedValueOnce(new Response("[]", { status: 200 }));
    const result = await runBackendWatchdog(
      { DB: db, SUPABASE_ACCESS_TOKEN: "fixture-token", SUPABASE_PROJECT_REF: "fixture-ref" },
      fetchImpl,
      vi.fn(async () => {}),
    );
    expect(result).toMatchObject({ state: "recovered", reason: "database_down", attempt: 1 });
    const state = db.sqlite.prepare("SELECT lease_until, cooldown_until FROM backend_watchdog_state WHERE id = 1").get();
    expect(state.lease_until).toBe(0);
    expect(state.cooldown_until).toBeGreaterThan(Date.now());
    db.sqlite.close();
  });
});
