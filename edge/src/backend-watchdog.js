const DEFAULT_PROJECT_REF = "axuhfogeovtsbxokqccf";
const PROBE_TIMEOUT_MS = 15_000;
const RESTART_TIMEOUT_MS = 90_000;
const RECOVERY_TIMEOUT_MS = 10_000;
const PROBE_ATTEMPTS = 4;
const RECOVERY_ATTEMPTS = 24;
const RECOVERY_INTERVAL_MS = 15_000;
const LOCK_LEASE_MS = 12 * 60_000;
const RESTART_COOLDOWN_MS = 12 * 60_000;

const wait = (ms) => new Promise((resolve) => setTimeout(resolve, ms));

async function claimRun(db, owner, now) {
  if (!db?.prepare) return { claimed: true, skipped: false };
  const leaseUntil = now + LOCK_LEASE_MS;
  const result = await db.prepare(
    `INSERT INTO backend_watchdog_state (id, owner, lease_until, cooldown_until)
     VALUES (1, ?, ?, 0)
     ON CONFLICT(id) DO UPDATE SET owner = excluded.owner, lease_until = excluded.lease_until
     WHERE backend_watchdog_state.lease_until <= ? AND backend_watchdog_state.cooldown_until <= ?`,
  ).bind(owner, leaseUntil, now, now).run();
  return { claimed: Number(result?.meta?.changes ?? 0) > 0, leaseUntil };
}

async function markRestartCooldown(db, owner, now) {
  if (!db?.prepare) return;
  await db.prepare(
    "UPDATE backend_watchdog_state SET cooldown_until = ? WHERE id = 1 AND owner = ?",
  ).bind(now + RESTART_COOLDOWN_MS, owner).run();
}

async function releaseRun(db, owner, cooldownUntil = 0) {
  if (!db?.prepare) return;
  await db.prepare(
    "UPDATE backend_watchdog_state SET lease_until = 0, cooldown_until = ? WHERE id = 1 AND owner = ?",
  ).bind(cooldownUntil, owner).run();
}

/** Run every ten minutes on the existing five-minute Worker Cron Trigger. */
export function shouldRunBackendWatchdog(scheduledTime) {
  const minute = new Date(scheduledTime).getUTCMinutes();
  return Number.isFinite(minute) && minute % 10 === 0;
}

function queryUrl(ref) {
  return `https://api.supabase.com/v1/projects/${ref}/database/query`;
}

function projectUrl(ref) {
  return `https://api.supabase.com/v1/projects/${ref}`;
}

function headers(token) {
  return {
    Authorization: `Bearer ${token}`,
    "Content-Type": "application/json",
  };
}

async function probeDatabase(ref, token, fetchImpl, waitImpl) {
  for (let attempt = 1; attempt <= PROBE_ATTEMPTS; attempt += 1) {
    const startedAt = Date.now();
    let status = 0;
    try {
      const response = await fetchImpl(queryUrl(ref), {
        method: "POST",
        headers: headers(token),
        body: JSON.stringify({ query: "select 1 as ok" }),
        signal: AbortSignal.timeout(PROBE_TIMEOUT_MS),
      });
      status = response.status;
      const elapsedMs = Date.now() - startedAt;
      if (status === 200 || status === 201) {
        return { state: elapsedMs >= 10_000 ? "slow" : "ok", elapsedMs, attempt };
      }
    } catch {
      status = 0;
    }
    console.log(JSON.stringify({ task: "backend_watchdog_probe", attempt, status, elapsedMs: Date.now() - startedAt }));
    if (attempt < PROBE_ATTEMPTS) await waitImpl(8_000);
  }
  return { state: "down", attempt: PROBE_ATTEMPTS };
}

async function readWorstCheckpointSeconds(ref, token, fetchImpl) {
  const end = new Date();
  end.setUTCSeconds(0, 0);
  const start = new Date(end.getTime() - 15 * 60_000);
  const url = `https://api.supabase.com/v1/projects/${ref}/analytics/endpoints/logs`;
  const sql = "select event_message from logs where source='postgres_logs' and event_message like '%checkpoint complete%' order by timestamp desc limit 5";
  const response = await fetchImpl(url, {
    method: "POST",
    headers: headers(token),
    body: JSON.stringify({
      sql,
      iso_timestamp_start: start.toISOString(),
      iso_timestamp_end: end.toISOString(),
    }),
    signal: AbortSignal.timeout(60_000),
  });
  if (!response.ok) return { ok: false, status: response.status };
  let payload;
  try {
    payload = await response.json();
  } catch {
    return { ok: false, error: "invalid_json" };
  }
  const values = (Array.isArray(payload?.result) ? payload.result : [])
    .map((row) => /write=([0-9.]+) s/.exec(String(row?.event_message ?? ""))?.[1])
    .map(Number)
    .filter(Number.isFinite);
  return { ok: true, worstSeconds: values.length ? Math.max(...values) : 0 };
}

async function restartAndWait(ref, token, reason, fetchImpl, waitImpl, onRestart) {
  let requestStatus = 0;
  await onRestart?.();
  try {
    const response = await fetchImpl(`${projectUrl(ref)}/restart`, {
      method: "POST",
      headers: headers(token),
      body: "{}",
      signal: AbortSignal.timeout(RESTART_TIMEOUT_MS),
    });
    requestStatus = response.status;
  } catch {
    // Continue recovery polling: a timed-out request can still have reached Supabase.
  }
  console.log(JSON.stringify({ task: "backend_watchdog_restart_requested", reason, status: requestStatus }));

  for (let attempt = 1; attempt <= RECOVERY_ATTEMPTS; attempt += 1) {
    await waitImpl(RECOVERY_INTERVAL_MS);
    const [project, query] = await Promise.all([
      fetchImpl(projectUrl(ref), {
        headers: { Authorization: `Bearer ${token}` },
        signal: AbortSignal.timeout(RECOVERY_TIMEOUT_MS),
      }).catch(() => null),
      fetchImpl(queryUrl(ref), {
        method: "POST",
        headers: headers(token),
        body: JSON.stringify({ query: "select 1" }),
        signal: AbortSignal.timeout(RECOVERY_TIMEOUT_MS),
      }).catch(() => null),
    ]);
    let projectStatus = "?";
    try {
      if (project?.ok) projectStatus = (await project.json())?.status ?? "?";
    } catch {
      projectStatus = "?";
    }
    const queryStatus = query?.status ?? 0;
    console.log(JSON.stringify({ task: "backend_watchdog_recovery", attempt, projectStatus, queryStatus }));
    if (projectStatus === "ACTIVE_HEALTHY" && (queryStatus === 200 || queryStatus === 201)) {
      return { state: "recovered", reason, attempt, requestStatus };
    }
  }
  return { state: "recovery_timeout", reason, requestStatus };
}

/** Runs the former backend-watchdog workflow directly from the Cloudflare Cron Trigger. */
export async function runBackendWatchdog(env, fetchImpl = fetch, waitImpl = wait) {
  const token = String(env?.SUPABASE_ACCESS_TOKEN ?? "").trim();
  if (!token) return { state: "skipped", reason: "token_missing" };
  const ref = String(env?.SUPABASE_PROJECT_REF ?? DEFAULT_PROJECT_REF).trim();
  if (!ref) return { state: "skipped", reason: "project_ref_missing" };

  const owner = crypto.randomUUID();
  const now = Date.now();
  const claim = await claimRun(env?.DB, owner, now).catch((error) => ({
    claimed: false,
    error: String(error?.message ?? error).slice(0, 120),
  }));
  if (!claim.claimed) return { state: "skipped", reason: claim.error ?? "already_running_or_cooling_down" };

  let restartCooldownUntil = 0;
  try {
    const restart = (reason) => restartAndWait(
      ref,
      token,
      reason,
      fetchImpl,
      waitImpl,
      async () => {
        restartCooldownUntil = Date.now() + RESTART_COOLDOWN_MS;
        await markRestartCooldown(env?.DB, owner, Date.now()).catch(() => {});
      },
    );

    const probe = await probeDatabase(ref, token, fetchImpl, waitImpl);
    console.log(JSON.stringify({ task: "backend_watchdog_probe_result", ...probe }));
    if (probe.state === "down") return await restart("database_down");
    if (probe.state === "slow") return await restart("slow_query");

    let disk;
    try {
      disk = await readWorstCheckpointSeconds(ref, token, fetchImpl);
    } catch {
      disk = { ok: false, error: "request_failed" };
    }
    if (!disk.ok) {
      console.log(JSON.stringify({ task: "backend_watchdog_disk_check", ...disk }));
      return { state: "disk_check_failed", status: disk.status };
    }
    console.log(JSON.stringify({ task: "backend_watchdog_disk_check", worstSeconds: disk.worstSeconds }));
    if (disk.worstSeconds > 120) return await restart("checkpoint_over_120s");
    return { state: "healthy", queryMs: probe.elapsedMs, worstCheckpointSeconds: disk.worstSeconds };
  } finally {
    await releaseRun(env?.DB, owner, restartCooldownUntil).catch(() => {});
  }
}
