// The sender that actually moves comment events from Supabase into D1.
//
// Until this file existed the two sides only knew how to talk: Supabase could record changes in
// private.comment_sync_outbox, and the Worker could apply an envelope to D1. Nothing drove the
// traffic. This is that driver, run from a Cloudflare Cron trigger:
//
//   1. claim a leased batch from Supabase (public.comment_outbox_claim)
//   2. hand it to the same handler the internal endpoint uses (applyCommentEvents)
//   3. ack what D1 accepted, nack what it did not
//
// Guarantees and non-guarantees, stated plainly:
//   * D1 commit happens before the ACK. A crash between them replays the batch; D1 dedupes on
//     eventId + payload hash, so a replay is a no-op.
//   * The batch is committed to D1 event by event; the ACK therefore only happens when the whole
//     chunk reported applied + duplicates. A partially applied chunk is replayed, not acked.
//   * No user token and no service key ever leaves this module in a response or a log line.
//   * This is not deployed and has never run against a real Supabase project.

import { applyCommentEvents } from "./comment-events.js";

const DEFAULT_CLAIM_LIMIT = 50;
const MAX_CHUNK_EVENTS = 100;
const MAX_CHUNK_BYTES = 450_000;
const REQUEST_TIMEOUT_MS = 20_000;
const CLAIM_LEASE_SECONDS = 60;
const WORKER_ID_PREFIX = "cf-cron";

function summarize(value) {
  return new Response(JSON.stringify(value), {
    status: 200,
    headers: { "Cache-Control": "no-store", "Content-Type": "application/json; charset=utf-8" },
  });
}

async function postJson(url, body, headers, fetchImpl) {
  const controller = new AbortController();
  const timer = setTimeout(() => controller.abort(), REQUEST_TIMEOUT_MS);
  try {
    return await fetchImpl(url, {
      method: "POST",
      headers: { "Content-Type": "application/json", ...headers },
      body: JSON.stringify(body),
      signal: controller.signal,
    });
  } finally {
    clearTimeout(timer);
  }
}

/** Map one outbox row to the envelope the internal handler already validates and applies. */
function toEnvelope(row) {
  return {
    eventId: String(row.event_id),
    eventType: row.event_type,
    sourceTable: row.source_table,
    sourceId: String(row.source_id),
    aggregateVersion: String(row.aggregate_version),
    schemaVersion: Number(row.schema_version),
    payload: row.payload,
  };
}

/**
 * Split by both count and encoded size: the internal handler refuses batches over 100 events or
 * 512 KB, and one oversized event must not block the events behind it.
 */
export function chunkEnvelopes(envelopes) {
  const chunks = [];
  let current = [];
  let bytes = 0;
  const flush = () => {
    if (current.length > 0) chunks.push({ events: current });
    current = [];
    bytes = 0;
  };
  for (const envelope of envelopes) {
    const size = new TextEncoder().encode(JSON.stringify(envelope)).length;
    if (size > MAX_CHUNK_BYTES) {
      // Keep the surrounding events in their original order: flush what came before it first.
      flush();
      chunks.push({ events: [], oversized: envelope.eventId });
      continue;
    }
    if (current.length > 0 && (current.length >= MAX_CHUNK_EVENTS || bytes + size > MAX_CHUNK_BYTES)) {
      flush();
    }
    current.push(envelope);
    bytes += size;
  }
  flush();
  return chunks;
}

function internalRequest(envelopes, secret) {
  return new Request("https://edge.internal/internal/v1/comment-events", {
    method: "POST",
    headers: { "Content-Type": "application/json", "X-Comment-Sync-Secret": secret },
    body: JSON.stringify({ schemaVersion: 1, events: envelopes }),
  });
}

async function defaultApply(env, envelopes) {
  const response = await applyCommentEvents(internalRequest(envelopes, env.SYNC_SECRET), env);
  const body = await response.json().catch(() => ({}));
  return { status: response.status, body };
}

/**
 * Run one sync pass. Returns counters only: no payloads, no ids beyond counts, so a cron log line
 * is safe to keep.
 */
export async function runCommentSync(env, options = {}) {
  const fetchImpl = options.fetchImpl ?? fetch;
  const apply = options.applyEvents ?? ((events) => defaultApply(env, events));
  const rpcUrl = env.SUPABASE_RPC_URL;
  const syncToken = env.SUPABASE_SYNC_TOKEN;

  if (!rpcUrl || !syncToken || typeof env.SYNC_SECRET !== "string" || !env.DB) {
    return { skipped: true, reason: "not_configured" };
  }

  const workerId = options.workerId ?? `${WORKER_ID_PREFIX}-${env.COMMENT_SYNC_WORKER_ID ?? "default"}`;
  const rpcHeaders = { apikey: env.SUPABASE_SERVICE_KEY ?? "", "x-comment-sync-token": syncToken };

  let claimed;
  try {
    const response = await postJson(
      `${rpcUrl}comment_outbox_claim`,
      { p_worker: workerId, p_limit: options.claimLimit ?? DEFAULT_CLAIM_LIMIT, p_lease_seconds: CLAIM_LEASE_SECONDS },
      rpcHeaders,
      fetchImpl,
    );
    if (!response.ok) return { skipped: false, error: "claim_failed", status: response.status };
    claimed = await response.json();
  } catch {
    return { skipped: false, error: "claim_unreachable" };
  }

  if (!Array.isArray(claimed) || claimed.length === 0) {
    return { skipped: false, claimed: 0, applied: 0, duplicates: 0, failed: 0 };
  }

  const envelopes = claimed.map(toEnvelope);
  const tick = { skipped: false, claimed: envelopes.length, applied: 0, duplicates: 0, failed: 0 };

  // 本地权威保护：D1 已经是评论的权威写入点，comment_local_writes 里出现过的 id 不能再被 Supabase
  // 的旧值覆盖回来。这些事件直接 ack（settle）而不是 nack，否则它们会被无限重放。
  let pending = envelopes;
  const localIds = await localAuthorityIds(env, envelopes.map((event) => event.eventId));
  if (localIds.size > 0) {
    const shadowed = envelopes.filter((event) => localIds.has(event.eventId));
    pending = envelopes.filter((event) => !localIds.has(event.eventId));
    tick.skippedLocal = shadowed.length;
    await confirm(env, fetchImpl, rpcHeaders, shadowed.map((event) => event.eventId), workerId);
  }

  for (const chunk of chunkEnvelopes(pending)) {
    if (chunk.oversized) {
      // One unappliably large event: release it with a code instead of stalling the queue behind it.
      tick.failed += 1;
      await release(env, fetchImpl, rpcHeaders, [chunk.oversized], workerId, "event_too_large");
      continue;
    }
    const ids = chunk.events.map((event) => event.eventId);
    let result;
    try {
      result = await apply(chunk.events);
    } catch {
      tick.failed += ids.length;
      await release(env, fetchImpl, rpcHeaders, ids, workerId, "apply_threw");
      continue;
    }

    const accepted = result?.status === 202 ? result.body ?? {} : null;
    const settled = accepted ? Number(accepted.applied ?? 0) + Number(accepted.duplicates ?? 0) : -1;
    if (settled === ids.length) {
      tick.applied += Number(accepted.applied ?? 0);
      tick.duplicates += Number(accepted.duplicates ?? 0);
      await confirm(env, fetchImpl, rpcHeaders, ids, workerId);
    } else {
      tick.failed += ids.length;
      await release(env, fetchImpl, rpcHeaders, ids, workerId, result?.body?.error ?? "apply_incomplete");
    }
  }

  return tick;
}

/**
 * 哪些 id 已经由边缘自己写过（comment_local_writes）。
 *
 * 读不到就当空集合：0007 还没上、或 DB 绑的是旧库时，行为和这一层不存在时一样，
 * 不会因为一张附表让整轮同步失败。
 */
async function localAuthorityIds(env, ids) {
  if (ids.length === 0) return new Set();
  if (typeof env?.DB?.prepare !== "function") return new Set();
  try {
    const placeholders = ids.map(() => "?").join(", ");
    const result = await env.DB.prepare(`SELECT id FROM comment_local_writes WHERE id IN (${placeholders})`)
      .bind(...ids)
      .all();
    const rows = Array.isArray(result?.results) ? result.results : [];
    return new Set(rows.map((row) => String(row.id)));
  } catch {
    return new Set();
  }
}

async function confirm(env, fetchImpl, rpcHeaders, ids, workerId) {
  try {
    await postJson(`${env.SUPABASE_RPC_URL}comment_outbox_ack`, { p_events: ids, p_worker: workerId }, rpcHeaders, fetchImpl);
  } catch {
    // The lease expires and the batch replays; D1 dedupes. Nothing to repair here.
  }
}

async function release(env, fetchImpl, rpcHeaders, ids, workerId, code) {
  try {
    await postJson(
      `${env.SUPABASE_RPC_URL}comment_outbox_nack`,
      { p_events: ids, p_worker: workerId, p_error: String(code).slice(0, 200) },
      rpcHeaders,
      fetchImpl,
    );
  } catch {
    // Same as above: an unreleased event is only delayed until its lease runs out.
  }
}

export async function handleScheduled(controller, env, ctx) {
  const task = runCommentSync(env).catch(() => ({ skipped: false, error: "sync_crashed" }));
  if (ctx && typeof ctx.waitUntil === "function") {
    ctx.waitUntil(task);
    return summarize({ scheduled: true });
  }
  return summarize(await task);
}
