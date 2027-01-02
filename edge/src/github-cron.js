const BACKEND_WATCHDOG_DISPATCH_URL =
  "https://api.github.com/repos/303562915/unicanta/actions/workflows/backend-watchdog.yml/dispatches";

/**
 * 2026-12-22：看门狗保留自愈（探测 + 慢盘自动重启），只是不再发钉钉通知。
 * 之前一度把派发整个关掉；现在恢复派发，通知步骤已从 backend-watchdog.yml 移除。
 */
export const BACKEND_WATCHDOG_ENABLED = true;

/** Dispatch the backend watchdog at most once per 10 minutes from the existing 5-minute Worker cron. */
export function shouldDispatchBackendWatchdog(scheduledTime) {
  const minute = new Date(scheduledTime).getUTCMinutes();
  return Number.isFinite(minute) && minute % 10 === 0;
}

/**
 * Trigger the monitoring workflow with a GitHub token stored as a Worker secret.
 * GitHub answers 204 No Content on a successful workflow_dispatch.
 */
export async function dispatchBackendWatchdog(env, fetchImpl = fetch) {
  if (!BACKEND_WATCHDOG_ENABLED) return { ok: false, skipped: true, error: "disabled" };
  const token = String(env?.GITHUB_DISPATCH_TOKEN ?? "").trim();
  if (!token) return { ok: false, skipped: true, error: "token_missing" };
  const response = await fetchImpl(BACKEND_WATCHDOG_DISPATCH_URL, {
    method: "POST",
    headers: {
      Authorization: `Bearer ${token}`,
      Accept: "application/vnd.github+json",
      "X-GitHub-Api-Version": "2022-11-28",
      "Content-Type": "application/json",
      "User-Agent": "unicanta-edge-cron",
    },
    body: JSON.stringify({ ref: "master" }),
  });
  if (response.status === 204) return { ok: true, status: 204 };
  const text = await response.text().catch(() => "");
  return { ok: false, status: response.status, error: text.slice(0, 200) };
}
