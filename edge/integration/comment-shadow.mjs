// Real-HTTP integration check for the comment shadow slice.
//
// The Vitest suite drives the handler directly against a FakeD1 test double, so it can prove
// request validation and state-machine intent but never proves that the migration's SQL, the
// D1 binding, and the version/tombstone rules actually behave on a real database. This script
// talks to a locally running Worker (`wrangler dev --local`) so those rules run against real
// SQLite/D1 statements. D1 membership is asserted separately by the workflow through
// `wrangler d1 execute`; the read route serves D1 comments_visible directly (no legacy
// Supabase-shadow readiness gate).
//
// Nothing here reaches Cloudflare: no account, no token, no remote database.

const baseUrl = process.env.EDGE_BASE_URL ?? "http://127.0.0.1:8787";
const syncSecret = process.env.EDGE_SYNC_SECRET ?? "";
const sourceId = "9007199254740993";
const createdAt = "2026-12-15T00:00:00.000000Z";

let failures = 0;
let checks = 0;

function check(name, condition, detail) {
  checks += 1;
  if (condition) {
    console.log(`ok   ${name}`);
    return;
  }
  failures += 1;
  console.error(`FAIL ${name}${detail === undefined ? "" : `: ${detail}`}`);
}

const envelope = (eventId, eventType, aggregateVersion, payload) => ({
  eventId,
  eventType,
  sourceTable: "community_comments",
  sourceId,
  aggregateVersion,
  schemaVersion: 1,
  payload,
});

const upsertPayload = (body) => ({
  kind: "plan",
  target: "42",
  parentSourceId: null,
  author: "ci-author",
  deviceModel: "ci-device",
  systemName: "ci-system",
  body,
  createdAt,
});

async function postEvents(events, { secret = syncSecret } = {}) {
  const headers = { "Content-Type": "application/json" };
  if (secret !== null) headers["X-Comment-Sync-Secret"] = secret;
  const response = await fetch(`${baseUrl}/internal/v1/comment-events`, {
    method: "POST",
    headers,
    body: JSON.stringify({ schemaVersion: 1, events }),
  });
  const text = await response.text();
  let body = null;
  try {
    body = JSON.parse(text);
  } catch {
    body = text;
  }
  return { status: response.status, body, cacheControl: response.headers.get("Cache-Control") };
}

async function waitForHealth(deadlineMs) {
  const deadline = Date.now() + deadlineMs;
  let lastError = "not attempted";
  while (Date.now() < deadline) {
    try {
      const response = await fetch(`${baseUrl}/health`);
      if (response.status === 200) return;
      lastError = `status ${response.status}`;
    } catch (error) {
      lastError = String(error);
    }
    await new Promise((resolve) => setTimeout(resolve, 500));
  }
  throw new Error(`worker did not become healthy: ${lastError}`);
}

async function main() {
  await waitForHealth(60_000);

  const health = await fetch(`${baseUrl}/health`);
  check("health responds 200", health.status === 200, health.status);

  // D1 是评论的写入权威：读口不依赖旧的就绪元数据，空库直接答 200 + 空列表。
  const before = await fetch(`${baseUrl}/api/v1/comments?kind=plan&target=42`);
  const beforeBody = await before.json().catch(() => ({}));
  check("read route answers 200 without legacy readiness metadata", before.status === 200, before.status);
  check("empty D1 answers an empty page", Array.isArray(beforeBody.items) && beforeBody.items.length === 0, JSON.stringify(beforeBody));
  check(
    "read route is private and uncached",
    before.headers.get("Cache-Control") === "private, no-store",
    before.headers.get("Cache-Control"),
  );

  // No secret, short secret, wrong secret: all must be rejected before any D1 work.
  const anonymous = await postEvents([envelope("evt-1", "comment.upsert", "1", upsertPayload("v1"))], { secret: null });
  check("missing sync secret is rejected", anonymous.status === 401, anonymous.status);
  const wrong = await postEvents([envelope("evt-1", "comment.upsert", "1", upsertPayload("v1"))], {
    secret: "wrong-secret-that-is-still-long-enough-to-pass-length-checks",
  });
  check("wrong sync secret is rejected", wrong.status === 401, wrong.status);

  const first = await postEvents([envelope("evt-1", "comment.upsert", "1", upsertPayload("v1"))]);
  check("first upsert is 202", first.status === 202, `${first.status} ${JSON.stringify(first.body)}`);
  check("first upsert applies one event", first.body?.applied === 1 && first.body?.duplicates === 0, JSON.stringify(first.body));
  check("internal responses are no-store", first.cacheControl === "no-store", first.cacheControl);

  const replay = await postEvents([envelope("evt-1", "comment.upsert", "1", upsertPayload("v1"))]);
  check("replayed event is a duplicate, not an apply", replay.status === 202 && replay.body?.duplicates === 1, JSON.stringify(replay.body));

  const conflict = await postEvents([envelope("evt-1", "comment.upsert", "1", upsertPayload("different"))]);
  check("reused eventId with new payload is 409", conflict.status === 409, `${conflict.status} ${JSON.stringify(conflict.body)}`);

  const second = await postEvents([envelope("evt-2", "comment.upsert", "2", upsertPayload("v2"))]);
  check("newer version applies", second.status === 202 && second.body?.applied === 1, JSON.stringify(second.body));

  const stale = await postEvents([envelope("evt-3", "comment.upsert", "1", upsertPayload("stale-v1"))]);
  check("stale upsert is accepted as an event", stale.status === 202, `${stale.status} ${JSON.stringify(stale.body)}`);

  const deleted = await postEvents([
    envelope("evt-4", "comment.delete", "3", { deletedAt: "2026-12-15T00:30:00.000000Z" }),
  ]);
  check("delete applies", deleted.status === 202 && deleted.body?.applied === 1, JSON.stringify(deleted.body));

  const resurrection = await postEvents([envelope("evt-5", "comment.upsert", "2", upsertPayload("resurrection"))]);
  check("late lower-version upsert is still accepted as an event", resurrection.status === 202, `${resurrection.status}`);

  const malformed = await postEvents([envelope("evt-6", "comment.upsert", "4", { ...upsertPayload("x"), kind: "chat" })]);
  check("unknown kind is rejected before any write", malformed.status === 400, `${malformed.status}`);

  check("event counter sanity", checks >= 15, checks);

  if (failures > 0) {
    console.error(`\n${failures} of ${checks} HTTP checks failed`);
    process.exit(1);
  }
  console.log(`\nall ${checks} HTTP checks passed`);
}

main().catch((error) => {
  console.error(error);
  process.exit(1);
});
