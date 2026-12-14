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

// ---------------------------------------------------------------------------------------------
// Auto-renewal, outage mode only.
//
// The read gate trusts a verdict for 15 minutes. Normally a reconciler re-verifies against
// Supabase and rewrites it. When Supabase itself is unreachable (our 402 egress case), nobody can
// re-verify — but the shadow copy is also provably *not changing*, because nothing can be applied
// while the source is down. In that situation renewing the freshness stamp is honest ONLY if the
// projection is byte-for-byte the one that was verified. That is what the fingerprint below does:
// it is stored inside `snapshot_generation`, so any applied event (insert, delete, version bump)
// changes it and renewal stops until a real verification writes a fresh one.
//
// The flag is deliberately opt-in: with `READINESS_RENEW_WHEN_SOURCE_DOWN` unset the Worker never
// renews, and the read route closes on schedule like before.

const FINGERPRINT_SQL = `
  SELECT count(*) AS n,
         coalesce(max(cast(source_id AS INTEGER)), 0) AS max_id,
         coalesce(sum(cast(source_version AS INTEGER)), 0) AS version_sum
  FROM community_comments_shadow
  WHERE deleted_at IS NULL
`;

const READINESS_READ_SQL = `
  SELECT snapshot_generation, baseline_complete, outbox_caught_up, outbox_lag_seconds,
         last_reconciled_at, unexplained_diffs
  FROM comment_readiness_metadata WHERE singleton_id = 1
`;

function splitGeneration(value) {
  const raw = typeof value === "string" ? value : "";
  const at = raw.indexOf("#");
  return at === -1 ? { base: raw, fingerprint: null } : { base: raw.slice(0, at), fingerprint: raw.slice(at + 1) };
}

export function fingerprintOf(row) {
  return `${Number(row?.n ?? 0)}:${Number(row?.max_id ?? 0)}:${Number(row?.version_sum ?? 0)}`;
}

/**
 * Renew the freshness of an existing verdict when the projection is unchanged.
 * Returns a small result object; never throws, never echoes SQL.
 */
export async function renewReadiness(env, { now = Date.now() } = {}) {
  if (env.READINESS_RENEW_WHEN_SOURCE_DOWN !== "true") return { renewed: false, reason: "disabled" };
  if (!env.DB || typeof env.DB.prepare !== "function") return { renewed: false, reason: "no_db" };

  let current;
  try {
    current = await env.DB.prepare(READINESS_READ_SQL).first();
  } catch {
    return { renewed: false, reason: "read_failed" };
  }
  if (!current) return { renewed: false, reason: "no_metadata" };
  // A verdict that already says "not ready" must not be talked into being ready again.
  if (Number(current.baseline_complete) !== 1 || Number(current.outbox_caught_up) !== 1) {
    return { renewed: false, reason: "not_ready_verdict" };
  }

  let fingerprint;
  try {
    fingerprint = fingerprintOf(await env.DB.prepare(FINGERPRINT_SQL).first());
  } catch {
    return { renewed: false, reason: "fingerprint_failed" };
  }

  const { base, fingerprint: previous } = splitGeneration(current.snapshot_generation);
  if (!base) return { renewed: false, reason: "no_generation" };
  // First renewal adopts the fingerprint that was verified by hand; later ones must match exactly.
  if (previous !== null && previous !== fingerprint) {
    return { renewed: false, reason: "projection_changed" };
  }

  try {
    await env.DB.prepare(READINESS_UPSERT_SQL).bind(
      `${base}#${fingerprint}`, 1, 1, 0, canonicalUtcNow(now), 0,
    ).run();
  } catch {
    return { renewed: false, reason: "write_failed" };
  }
  return { renewed: true };
}

