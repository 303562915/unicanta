// Readiness writer: the only supported way to open (or close) the private comment read route.
//
// Why this exists: `comment-read.js` refuses to serve anything unless D1 says the shadow copy is
// complete and recently reconciled. Before this file, the only way to write that verdict was a
// hand-run SQL statement, which is unrepeatable and would silently stay "fresh" for 15 minutes
// after the last human ran it. Now a reconciler updates it over an authenticated route, and the
// same route can put the read path back into the closed state.
//
// Deliberate limit: this endpoint does not try to discover whether the shadow is complete. The
// caller must pass the numbers it measured (coverage, lag, diff count). Self-certifying readiness
// would defeat the gate, so nothing here infers a verdict from its own success.

const MAX_SNAPSHOT_GENERATION = 64;
const MAX_OUTBOX_LAG_SECONDS = 3600;
const MAX_DIFFS = 1_000_000;

const READINESS_UPSERT_SQL = `
  INSERT INTO comment_readiness_metadata (
    singleton_id, snapshot_generation, baseline_complete, outbox_caught_up,
    outbox_lag_seconds, last_reconciled_at, unexplained_diffs
  ) VALUES (1, ?, ?, ?, ?, ?, ?)
  ON CONFLICT(singleton_id) DO UPDATE SET
    snapshot_generation = excluded.snapshot_generation,
    baseline_complete = excluded.baseline_complete,
    outbox_caught_up = excluded.outbox_caught_up,
    outbox_lag_seconds = excluded.outbox_lag_seconds,
    last_reconciled_at = excluded.last_reconciled_at,
    unexplained_diffs = excluded.unexplained_diffs
`;

function reply(value, status, headers = {}) {
  return new Response(status === 204 ? null : JSON.stringify(value), {
    status,
    headers: {
      "Cache-Control": "no-store",
      "Content-Type": "application/json; charset=utf-8",
      "X-Content-Type-Options": "nosniff",
      ...headers,
    },
  });
}

/** Canonical UTC with six fractional digits, matching what the read route accepts. */
export function canonicalUtcNow(now = Date.now()) {
  const iso = new Date(now).toISOString();
  return `${iso.slice(0, 19)}${iso.slice(19, 23)}000Z`;
}

function flag(value) {
  if (value === true || value === 1) return 1;
  if (value === false || value === 0) return 0;
  return null;
}

function parseVerdict(body) {
  if (!body || typeof body !== "object" || Array.isArray(body)) return null;
  const allowed = new Set([
    "snapshotGeneration", "baselineComplete", "outboxCaughtUp", "outboxLagSeconds", "unexplainedDiffs",
  ]);
  if (Object.keys(body).some((key) => !allowed.has(key)) || Object.keys(body).length !== allowed.size) return null;

  const generation = body.snapshotGeneration;
  if (typeof generation !== "string" || generation.length === 0 || generation.length > MAX_SNAPSHOT_GENERATION) return null;
  if (!/^[A-Za-z0-9._:-]+$/.test(generation)) return null;

  const baseline = flag(body.baselineComplete);
  const caughtUp = flag(body.outboxCaughtUp);
  if (baseline === null || caughtUp === null) return null;

  const lag = body.outboxLagSeconds;
  if (!Number.isInteger(lag) || lag < 0 || lag > MAX_OUTBOX_LAG_SECONDS) return null;

  const diffs = body.unexplainedDiffs;
  if (!Number.isInteger(diffs) || diffs < 0 || diffs > MAX_DIFFS) return null;

  return { generation, baseline, caughtUp, lag, diffs };
}

export async function writeReadiness(request, env) {
  if (request.method !== "POST") {
    return reply({ error: "method_not_allowed" }, 405, { Allow: "POST" });
  }

  const configuredSecret = env.SYNC_SECRET;
  const suppliedSecret = request.headers.get("X-Comment-Sync-Secret");
  if (typeof configuredSecret !== "string" || configuredSecret.length < 32 ||
      typeof suppliedSecret !== "string" || suppliedSecret.length !== configuredSecret.length ||
      suppliedSecret !== configuredSecret) {
    return reply({ error: "unauthorized" }, 401);
  }

  if (!env.DB || typeof env.DB.prepare !== "function") {
    return reply({ error: "service_unavailable" }, 503);
  }

  let body;
  try {
    body = await request.json();
  } catch {
    return reply({ error: "invalid_json" }, 400);
  }

  const verdict = parseVerdict(body);
  if (!verdict) return reply({ error: "invalid_verdict" }, 400);

  try {
    await env.DB.prepare(READINESS_UPSERT_SQL).bind(
      verdict.generation, verdict.baseline, verdict.caughtUp, verdict.lag,
      canonicalUtcNow(), verdict.diffs,
    ).run();
  } catch {
    // Never echo the D1 error: it can carry SQL text.
    return reply({ error: "write_failed" }, 503);
  }

  // 204: nothing to read back. The verdict is observable through the read route itself.
  return reply(null, 204);
}
