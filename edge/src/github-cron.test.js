import { describe, expect, it, vi } from "vitest";
import { dispatchBackendWatchdog, shouldDispatchBackendWatchdog } from "./github-cron.js";

describe("backend watchdog dispatch cron", () => {
  it("fires only on the 10-minute marks of the existing 5-minute cron", () => {
    expect(shouldDispatchBackendWatchdog(Date.UTC(2026, 11, 21, 0, 0))).toBe(true);
    expect(shouldDispatchBackendWatchdog(Date.UTC(2026, 11, 21, 0, 5))).toBe(false);
    expect(shouldDispatchBackendWatchdog(Date.UTC(2026, 11, 21, 0, 10))).toBe(true);
    expect(shouldDispatchBackendWatchdog(Date.UTC(2026, 11, 21, 0, 17))).toBe(false);
  });

  it("skips cleanly when the Worker secret is missing", async () => {
    const fetchImpl = vi.fn();
    expect(await dispatchBackendWatchdog({}, fetchImpl)).toEqual({
      ok: false,
      skipped: true,
      error: "token_missing",
    });
    expect(fetchImpl).not.toHaveBeenCalled();
  });

  it("sends an authenticated workflow_dispatch request", async () => {
    const fetchImpl = vi.fn(async () => new Response(null, { status: 204 }));
    const result = await dispatchBackendWatchdog({ GITHUB_DISPATCH_TOKEN: "fixture-token" }, fetchImpl);
    expect(result).toEqual({ ok: true, status: 204 });
    expect(fetchImpl).toHaveBeenCalledOnce();
    const [url, init] = fetchImpl.mock.calls[0];
    expect(url).toBe(
      "https://api.github.com/repos/303562915/unicanta/actions/workflows/backend-watchdog.yml/dispatches",
    );
    expect(init.method).toBe("POST");
    expect(init.headers.Authorization).toBe("Bearer fixture-token");
    expect(JSON.parse(init.body)).toEqual({ ref: "master" });
  });

  it("reports non-204 responses without leaking the token", async () => {
    const fetchImpl = vi.fn(async () => new Response("rate limited", { status: 403 }));
    const result = await dispatchBackendWatchdog({ GITHUB_DISPATCH_TOKEN: "fixture-token" }, fetchImpl);
    expect(result).toEqual({ ok: false, status: 403, error: "rate limited" });
  });
});
