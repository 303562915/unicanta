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
      error: "disabled",
    });
    expect(fetchImpl).not.toHaveBeenCalled();
  });

  it("stays disabled even when the Worker secret is present", async () => {
    const fetchImpl = vi.fn(async () => new Response(null, { status: 204 }));
    const result = await dispatchBackendWatchdog({ GITHUB_DISPATCH_TOKEN: "fixture-token" }, fetchImpl);
    expect(result).toEqual({ ok: false, skipped: true, error: "disabled" });
    expect(fetchImpl).not.toHaveBeenCalled();
  });
});
