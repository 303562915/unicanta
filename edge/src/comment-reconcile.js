// The reconciler: the piece that is allowed to open or close the comment read route.
//
// The read gate (comment-read.js) does not trust a deploy flag, an operator, or this Worker's own
// optimism. It trusts one D1 row that must claim, in measured numbers, that the shadow copy is
// complete and current. Something has to measure; that something is this module.
//
// What it measures, and nothing else:
//   * `comments` from Supabase (`public.comment_sync_measure`) — the authoritative live count.
//   * `pending` / `maxLagSeconds` from `private.comment_sync_outbox` — whether the queue is drained.
//   * `count(*) where deleted_at is null` from D1 — what the shadow copy would actually serve.
//
// The diff is `|comments - d1Live|`, not a signed difference: too few rows means the shadow is behind,
// too many means it kept rows Supabase no longer has. Either way the gate must stay closed.
//
// Failure to measure is not readiness. If the RPC 402s, times out, or returns a shape this module
// does not understand, the stored row is left exactly as it was — and because a stale row expires on
// its own, the route falls back to `503 not_ready` instead of serving a guess.

const REQUEST_TIMEOUT_MS = 20_000;
const MAX_OUTBOX_LAG_SECONDS = 120;

const READINESS_UPSERT = `
  INSERT OR REPLACE INTO comment_readiness_metadata
    (singleton_id, snapshot_generation, baseline_complete, outbox_caught_up,
     outbox_lag_seconds, last_reconciled_at, unexplained_diffs)
  VALUES (1, ?, 1, ?, ?, ?, ?)
`;

const LIVE_COUNT_SQL = `
  SELECT count(*) AS n FROM community_comments_shadow WHERE deleted_at IS NULL
`;

/** Six fractional digits, exactly as the read gate re-validates them. */
export function canonicalNow(ms = Date.now()) {
  return new Date(ms).toISOString().replace(/\.(\d{3})Z$/, ".$1000Z");
}

function shapeOf(value) {
  if (!value || typeof value !== "object" || Array.isArray(value)) return null;
  const comments = value.comments;
  const pending = value.pending;
  const lag = value.maxLagSeconds;
  if (!Number.isInteger(comments) || comments < 0) return null;
  if (!Number.isInteger(pending) || pending < 0) return null;
  if (!Number.isInteger(lag) || lag < 0) return null;
  return { comments, pending, maxLagSeconds: lag };
}

async function measure(env, fetchImpl) {
  const controller = new AbortController();
  const timer = setTimeout(() => controller.abort(), REQUEST_TIMEOUT_MS);
  try {
    const response = await fetchImpl(`${env.SUPABASE_RPC_URL}comment_sync_measure`, {
      method: "POST",
      headers: {
        "Content-Type": "application/json",
        apikey: env.SUPABASE_SERVICE_KEY ?? "",
        "x-comment-sync-token": env.SUPABASE_SYNC_TOKEN,
      },
      body: "{}",
      signal: controller.signal,
    });
    if (!response.ok) return { error: "measure_failed", status: response.status };
    return { body: await response.json().catch(() => null) };
  } catch {
    return { error: "measure_unreachable" };
  } finally {
    clearTimeout(timer);
  }
}

/**
 * Measure Supabase against D1 and record the verdict. Returns counters only.
 *
 * `changed: false` means the row was deliberately left untouched because the measurement failed;
 * that is what keeps a broken Supabase from opening the read route by accident.
 */
export async function reconcileComments(env, options = {}) {
  const fetchImpl = options.fetchImpl ?? fetch;
  if (!env.SUPABASE_RPC_URL || !env.SUPABASE_SYNC_TOKEN || !env.DB) {
    return { skipped: true, reason: "not_configured" };
  }

  const measured = await measure(env, fetchImpl);
  if (measured.error) return { skipped: false, error: measured.error, status: measured.status };

  const shape = shapeOf(measured.body);
  if (!shape) return { skipped: false, error: "measure_malformed" };

  let d1Live;
  try {
    const row = await env.DB.prepare(LIVE_COUNT_SQL).first();
    d1Live = Number(row?.n ?? -1);
  } catch {
    return { skipped: false, error: "d1_count_failed" };
  }
  if (!Number.isInteger(d1Live) || d1Live < 0) return { skipped: false, error: "d1_count_malformed" };

  const diffs = Math.abs(shape.comments - d1Live);
  const caughtUp = shape.pending === 0 ? 1 : 0;
  const lag = Math.min(shape.maxLagSeconds, MAX_OUTBOX_LAG_SECONDS * 1000);
  const generation = `measure-${shape.comments}-${d1Live}-${Date.now()}`;
  const now = canonicalNow();

  try {
    await env.DB.prepare(READINESS_UPSERT)
      .bind(generation, caughtUp, lag, now, diffs)
      .run();
  } catch {
    return { skipped: false, error: "readiness_write_failed" };
  }

  return {
    skipped: false,
    comments: shape.comments,
    d1Live,
    diffs,
    pending: shape.pending,
    maxLagSeconds: shape.maxLagSeconds,
    ready: caughtUp === 1 && diffs === 0 && lag <= MAX_OUTBOX_LAG_SECONDS,
  };
}
