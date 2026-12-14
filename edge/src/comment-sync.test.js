// Orchestration tests for the comment sender (edge/src/comment-sync.js).
//
// These use a fake fetch and a stub apply function, so they prove the control flow only:
// claim -> chunk -> apply -> ack/nack. They do not execute PostgREST, D1 SQL, or Cloudflare Cron.
import { describe, expect, it } from "vitest";
import { chunkEnvelopes, runCommentSync } from "./comment-sync.js";

const SYNC_SECRET = "fixture-sync-secret-with-more-than-32-characters";
const SYNC_TOKEN = "fixture-sender-token-with-more-than-32-characters";

const row = (id, version = "1") => ({
  event_id: `00000000-0000-0000-0000-00000000000${id}`,
  event_type: "comment.upsert",
  source_table: "community_comments",
  source_id: String(100 + id),
  aggregate_version: version,
  schema_version: 1,
  payload: {
    kind: "plan",
    target: "42",
    parentSourceId: null,
    author: "a",
    deviceModel: "m",
    systemName: "s",
    body: `body-${id}`,
    createdAt: "2026-12-14T12:00:00.000001Z",
  },
});

function fakeFetch(routes) {
  const calls = [];
  const impl = async (url, init) => {
    const body = init?.body ? JSON.parse(init.body) : null;
    calls.push({ url: String(url), body, headers: init?.headers ?? {} });
    const name = String(url).split("/").pop();
    const handler = routes[name];
    if (!handler) return new Response(JSON.stringify({ message: "missing" }), { status: 404 });
    const result = typeof handler === "function" ? handler(body) : handler;
    return new Response(JSON.stringify(result.body ?? {}), { status: result.status ?? 200 });
  };
  return { impl, calls };
}

const configured = { DB: {}, SYNC_SECRET, SUPABASE_RPC_URL: "https://rpc.test/rest/v1/rpc/", SUPABASE_SYNC_TOKEN: SYNC_TOKEN };

describe("comment sync sender", () => {
  it("does nothing until the sender is configured", async () => {
    const { impl, calls } = fakeFetch({});
    const result = await runCommentSync({ DB: {}, SYNC_SECRET }, { fetchImpl: impl });

    expect(result).toEqual({ skipped: true, reason: "not_configured" });
    expect(calls).toHaveLength(0);
  });

  it("reports an empty pass without touching the ack path", async () => {
    const { impl, calls } = fakeFetch({ comment_outbox_claim: { body: [] } });
    const result = await runCommentSync(configured, { fetchImpl: impl, applyEvents: () => { throw new Error("must not apply"); } });

    expect(result).toEqual({ skipped: false, claimed: 0, applied: 0, duplicates: 0, failed: 0 });
    expect(calls.map((call) => call.url.split("/").pop())).toEqual(["comment_outbox_claim"]);
  });

  it("returns claim_failed and never applies when the claim call errors", async () => {
    const { impl, calls } = fakeFetch({ comment_outbox_claim: { status: 500, body: {} } });
    const result = await runCommentSync(configured, { fetchImpl: impl, applyEvents: () => { throw new Error("must not apply"); } });

    expect(result).toEqual({ skipped: false, error: "claim_failed", status: 500 });
    expect(calls).toHaveLength(1);
  });

  it("acks a fully applied batch and counts it", async () => {
    const { impl, calls } = fakeFetch({
      comment_outbox_claim: { body: [row(1), row(2)] },
      comment_outbox_ack: { body: 2 },
    });
    const applied = [];
    const result = await runCommentSync(configured, {
      fetchImpl: impl,
      applyEvents: (events) => {
        applied.push(events.map((event) => event.eventId));
        return { status: 202, body: { accepted: 2, applied: 2, duplicates: 0 } };
      },
    });

    expect(result).toEqual({ skipped: false, claimed: 2, applied: 2, duplicates: 0, failed: 0 });
    expect(applied).toHaveLength(1);
    expect(applied[0]).toHaveLength(2);
    const ack = calls.find((call) => call.url.endsWith("comment_outbox_ack"));
    expect(ack.body.p_events).toHaveLength(2);
    expect(ack.body.p_worker).toContain("cf-cron");
    // The sender token authenticates the RPC; it must never appear in a returned summary.
    expect(JSON.stringify(result)).not.toContain(SYNC_TOKEN);
  });

  it("acks duplicates too: D1 already had them, so the source row is settled", async () => {
    const { impl, calls } = fakeFetch({
      comment_outbox_claim: { body: [row(1), row(2)] },
      comment_outbox_ack: { body: 2 },
    });
    const result = await runCommentSync(configured, {
      fetchImpl: impl,
      applyEvents: () => ({ status: 202, body: { accepted: 2, applied: 0, duplicates: 2 } }),
    });

    expect(result).toMatchObject({ claimed: 2, applied: 0, duplicates: 2, failed: 0 });
    expect(calls.some((call) => call.url.endsWith("comment_outbox_ack"))).toBe(true);
  });

  it("releases a partially applied batch instead of acking it", async () => {
    const { impl, calls } = fakeFetch({
      comment_outbox_claim: { body: [row(1), row(2)] },
      comment_outbox_nack: { body: 2 },
    });
    const result = await runCommentSync(configured, {
      fetchImpl: impl,
      applyEvents: () => ({ status: 202, body: { accepted: 2, applied: 1, duplicates: 0 } }),
    });

    expect(result).toMatchObject({ claimed: 2, applied: 0, duplicates: 0, failed: 2 });
    const nack = calls.find((call) => call.url.endsWith("comment_outbox_nack"));
    expect(nack.body.p_error).toBe("apply_incomplete");
    expect(calls.some((call) => call.url.endsWith("comment_outbox_ack"))).toBe(false);
  });

  it("releases the batch when the apply step reports a retryable failure", async () => {
    const { impl, calls } = fakeFetch({
      comment_outbox_claim: { body: [row(1)] },
      comment_outbox_nack: { body: 1 },
    });
    const result = await runCommentSync(configured, {
      fetchImpl: impl,
      applyEvents: () => ({ status: 503, body: { error: "apply_failed" } }),
    });

    expect(result).toMatchObject({ failed: 1 });
    expect(calls.find((call) => call.url.endsWith("comment_outbox_nack")).body.p_error).toBe("apply_failed");
  });

  it("releases the batch when the apply step throws", async () => {
    const { impl, calls } = fakeFetch({
      comment_outbox_claim: { body: [row(1)] },
      comment_outbox_nack: { body: 1 },
    });
    const result = await runCommentSync(configured, {
      fetchImpl: impl,
      applyEvents: () => { throw new Error("boom"); },
    });

    expect(result).toMatchObject({ failed: 1 });
    expect(calls.find((call) => call.url.endsWith("comment_outbox_nack")).body.p_error).toBe("apply_threw");
  });

  it("splits by event count", () => {
    const events = Array.from({ length: 150 }, (_, index) => ({ eventId: `e${index}` }));
    const chunks = chunkEnvelopes(events);

    expect(chunks.map((chunk) => chunk.events.length)).toEqual([100, 50]);
  });

  it("isolates a single oversized event instead of blocking the ones behind it", () => {
    const huge = { eventId: "huge", body: "x".repeat(500_000) };
    const chunks = chunkEnvelopes([{ eventId: "first" }, huge, { eventId: "last" }]);

    expect(chunks.map((chunk) => (chunk.oversized ? chunk.oversized : chunk.events.map((event) => event.eventId))))
      .toEqual([["first"], "huge", ["last"]]);
  });

  it("releases an oversized event with a code and applies the rest", async () => {
    const hugeRow = { ...row(9), payload: { ...row(9).payload, body: "x".repeat(500_000) } };
    const { impl, calls } = fakeFetch({
      comment_outbox_claim: { body: [hugeRow, row(1)] },
      comment_outbox_ack: { body: 1 },
      comment_outbox_nack: { body: 1 },
    });
    const result = await runCommentSync(configured, {
      fetchImpl: impl,
      applyEvents: () => ({ status: 202, body: { accepted: 1, applied: 1, duplicates: 0 } }),
    });

    expect(result).toMatchObject({ claimed: 2, applied: 1, failed: 1 });
    expect(calls.find((call) => call.url.endsWith("comment_outbox_nack")).body.p_error).toBe("event_too_large");
  });
});
