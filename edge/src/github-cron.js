const BACKEND_WATCHDOG_DISPATCH_URL =
  "https://api.github.com/repos/303562915/unicanta/actions/workflows/backend-watchdog.yml/dispatches";

/**
 * 2026-12-22：看门狗停用。
 *
 * 聊天、身份、主要读写都已经迁到 Cloudflare D1，Supabase 只剩备份与同步；继续让看门狗每 10 分钟
 * 探一次库、慢盘时自动重启项目并发钉钉，只剩打扰和消耗。外部 cron 那份 dispatch 由 GitHub 侧的
 * `gh workflow disable backend-watchdog.yml` 挡住，这里把 Worker cron 这一路也关掉。
 */
export const BACKEND_WATCHDOG_ENABLED = false;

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
