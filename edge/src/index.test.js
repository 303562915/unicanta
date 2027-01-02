import { describe, expect, it, vi } from "vitest";
import worker from "./index.js";

const SYNC_SECRET = "fixture-sync-secret-with-more-than-32-characters";
const AI_CONTEXT_TOKEN = "fixture-ai-context-token-with-more-than-32-characters";
const VALID_UPSERT = {
  eventId: "evt-1",
  eventType: "comment.upsert",
  sourceTable: "community_comments",
  sourceId: "9007199254740993",
  aggregateVersion: "1",
  schemaVersion: 1,
  payload: {
    kind: "plan",
    target: "42",
    parentSourceId: null,
    author: "fixture-author",
    deviceModel: "fixture-model",
    systemName: "fixture-system",
    body: "fixture body",
    createdAt: "2026-12-14T00:00:00.000000Z",
  },
};
const envelope = (overrides = {}) => ({ ...VALID_UPSERT, ...overrides });
const batch = (...events) => ({ schemaVersion: 1, events });
const deleteEnvelope = (overrides = {}) => ({
  eventId: "evt-delete",
  eventType: "comment.delete",
  sourceTable: "community_comments",
  sourceId: VALID_UPSERT.sourceId,
  aggregateVersion: "3",
  schemaVersion: 1,
  payload: { deletedAt: "2026-12-14T01:00:00.000000Z" },
  ...overrides,
});

// FakeD1 is a protocol/state-machine test double, not a SQLite/D1 emulator. Its SQL substring
// dispatch and cloned Maps can verify Worker orchestration and replay assertions only; they do not
// prove SQL syntax, D1 transaction/isolation semantics, constraints, indexes, or concurrency.
function numericOrderKey(value) { return String(value).padStart(128, "0"); }
function fixedTimestampOrder(value) { return value; }
const fixedSixDigitUtcNow = () => {
  const now = new Date();
  const iso = now.toISOString();
  return `${iso.slice(0, 19)}.${iso.slice(20, 23)}000Z`;
};
const readyMetadata = () => ({
  snapshot_generation: "baseline-1",
  baseline_complete: 1,
  outbox_caught_up: 1,
  outbox_lag_seconds: 0,
  last_reconciled_at: fixedSixDigitUtcNow(),
  unexplained_diffs: 0,
});

class FakeD1 {
  events = new Map();
  comments = new Map();
  readiness = null;
  failBatchCalls = new Set();
  batchCalls = 0;

  prepare(sql) {
    const db = this;
    let args = [];
    return {
      bind(...values) {
        args = values;
        return this;
      },
      async first() {
        if (sql.includes("comment_readiness_metadata")) return db.readiness;
        if (sql.includes("SELECT payload_hash, processed_at")) {
          const row = db.events.get(args[0]);
          return row ? { payload_hash: row.payload_hash, processed_at: row.processed_at } : null;
        }
        return null;
      },
      async run() {
        return { success: true };
      },
      _sql: sql,
      _args: () => args,
    };
  }

  async batch(statements) {
    this.batchCalls += 1;
    if (this.failBatchCalls.has(this.batchCalls)) throw new Error("fixture D1 batch failure");
    const events = new Map(this.events);
    const comments = new Map(this.comments);
    for (const statement of statements) {
      const sql = statement._sql;
      const args = statement._args();
      if (sql.includes("INSERT INTO comment_events_processed")) {
        if (!events.has(args[0])) events.set(args[0], { payload_hash: args[1], processed_at: null });
      } else if (sql.includes("INSERT INTO community_comments_shadow") && sql.includes("SELECT")) {
        const eventId = args.at(-2);
        const expectedHash = args.at(-1);
        const event = events.get(eventId);
        if (!event || event.payload_hash !== expectedHash || event.processed_at !== null) continue;
        // Distinguish the two projection statements by what they set: only the
        // upsert clears the tombstone (`deleted_at = NULL`), while the delete
        // branch assigns `deleted_at = excluded.deleted_at`.
        if (sql.includes("deleted_at = NULL")) {
          const [sourceSystem, sourceId, sourceIdOrder, version, versionOrder, kind, target, parent, author, device, system, body, createdAt, createdAtOrder] = args;
          const key = `${sourceSystem}:${sourceId}`;
          const previous = comments.get(key);
          if (!previous || versionOrder > previous.source_version_order) {
            comments.set(key, { source_system: sourceSystem, source_id: sourceId, source_id_order: sourceIdOrder,
              source_version: version, source_version_order: versionOrder, kind, target, parent_source_id: parent, author,
              device_model: device, system_name: system, body, created_at: createdAt, created_at_order: createdAtOrder, deleted_at: null });
          }
        } else {
          const [sourceSystem, sourceId, sourceIdOrder, version, versionOrder, deletedAt] = args;
          const key = `${sourceSystem}:${sourceId}`;
          const previous = comments.get(key);
          if (!previous || versionOrder > previous.source_version_order) {
            comments.set(key, { source_system: sourceSystem, source_id: sourceId, source_version: version, source_version_order: versionOrder, deleted_at: deletedAt });
          }
        }
      } else if (sql.includes("UPDATE comment_events_processed")) {
        const [processedAt, eventId, payloadHash] = args;
        const event = events.get(eventId);
        if (event?.payload_hash === payloadHash) event.processed_at = processedAt;
      }
    }
    this.events = events;
    this.comments = comments;
    return statements.map(() => ({ success: true }));
  }
}

function internalRequest(body, { secret = SYNC_SECRET, method = "POST" } = {}) {
  return new Request("https://edge.test/internal/v1/comment-events", {
    method,
    headers: { "Content-Type": "application/json", "X-Comment-Sync-Secret": secret },
    body: method === "POST" ? JSON.stringify(body) : undefined,
  });
}

function request(path, method = "GET", headers = {}, env = {}) {
  return worker.fetch(new Request(`https://edge.test${path}`, { method, headers }), env);
}

class FakeReadD1 {
  constructor(rows, readiness = null) { this.rows = rows; this.readiness = readiness; this.calls = []; }
  prepare(sql) {
    const db = this;
    let args = [];
    return {
      bind(...values) { args = values; return this; },
      async first() {
        db.calls.push({ sql, args });
        if (sql.includes("comment_readiness_metadata")) return db.readiness;
        return null;
      },
      async all() {
        db.calls.push({ sql, args });
        if (!sql.includes("FROM comments_visible")) return { results: [] };
        // 线程读的 SELECT 里多了当前查看者（replies / liked）与机场可见性绑定；没有这些列的老查询按无 viewer 处理。
        const enriched = sql.includes("AS replies") && sql.includes("AS liked");
        const offset = enriched ? 2 : 0;
        const kind = args[offset];
        const target = args[offset + 1];
        const hasCursor = enriched ? args.length - offset === 7 : args.length - offset === 6;
        const page = hasCursor
          ? db.rows.filter((row) => row.kind === kind && row.target === target && row.deleted_at === null &&
              (row.created_at_order < args[offset + 2] ||
                (row.created_at_order === args[offset + 3] && row.source_id_order < args[offset + 4])))
          : db.rows.filter((row) => row.kind === kind && row.target === target && row.deleted_at === null);
        // Text order is valid only for the fixed-width numeric and canonical UTC microsecond keys.
        page.sort((a, b) => b.created_at_order.localeCompare(a.created_at_order) || b.source_id_order.localeCompare(a.source_id_order));
        return { results: page.slice(0, args.at(-1)) };
      },
    };
  }
}

describe("远端总闸 EDGE_WRITE_KILL", () => {
  // 一个写域上线后行为不对时，除了回滚部署没有第二个刹车。这几条钉住闸的口径：
  // 关掉的域当场 503、读口不受影响、`all` 也不会把人挡在白屏前。
  it("kills the named write domain only", async () => {
    const env = { EDGE_WRITE_KILL: "comments" };
    const killed = await request("/api/v1/comments", "POST", {}, env);
    expect(killed.status).toBe(503);
    expect(await killed.json()).toEqual({ error: "write_disabled", domain: "comments" });
  });

  it.each([
    "/api/v1/post-comment-boosts",
    "/api/v1/post-comment-boost-deletes",
  ])("kills the post comment boost write route %s with the posts domain", async (path) => {
    const response = await request(path, "POST", {}, { EDGE_WRITE_KILL: "posts" });
    expect(response.status).toBe(503);
    expect(response.headers.get("Cache-Control")).toBe("no-store");
    expect(await response.json()).toEqual({ error: "write_disabled", domain: "posts" });
  });

  it.each(["posts", "all"])("keeps post comment boost GET and HEAD readable when %s writes are killed", async (domain) => {
    const getDb = new FakeReadD1([], readyMetadata());
    const get = await request("/api/v1/post-comment-boosts?post=7", "GET", {}, {
      EDGE_WRITE_KILL: domain,
      DB: getDb,
    });
    expect(get.status).toBe(200);
    expect(get.headers.get("Cache-Control")).toBe("no-store");
    expect(await get.json()).toEqual({ items: [], nextBefore: null });
    expect(getDb.calls).toHaveLength(1);

    const headDb = new FakeReadD1([], readyMetadata());
    const head = await request("/api/v1/post-comment-boosts?post=7", "HEAD", {}, {
      EDGE_WRITE_KILL: domain,
      DB: headDb,
    });
    expect(head.status).toBe(200);
    expect(head.headers.get("Cache-Control")).toBe("no-store");
    expect(await head.text()).toBe("");
    expect(headDb.calls).toHaveLength(1);
  });

  it("does not touch reads, and does not touch other domains", async () => {
    const env = { EDGE_WRITE_KILL: "comments" };
    // 读口不是写路径，`domainOfPath` 认不出来，闸对它无效。
    // 断言看**错误码**而不是状态码：没有 D1 的测试环境里读口本来就答 503，用状态码会误判。
    expect((await (await request("/api/v1/plans", "GET", {}, env)).json()).error).not.toBe("write_disabled");
    // 别的写域照旧。
    expect((await (await request("/api/v1/points-check-in", "POST", {}, env)).json()).error).not.toBe("write_disabled");
  });

  it("accepts a list and `all`, and still leaves reads alone under `all`", async () => {
    const list = { EDGE_WRITE_KILL: "points, posts" };
    expect((await request("/api/v1/points-check-in", "POST", {}, list)).status).toBe(503);
    expect((await request("/api/v1/posts", "POST", {}, list)).status).toBe(503);

    const all = { EDGE_WRITE_KILL: "all" };
    const post = await request("/api/v1/posts", "POST", {}, all);
    expect(post.status).toBe(503);
    expect((await post.json()).domain).toBe("posts");
    // GET/HEAD 一律不走闸：`all` 也不该把读口关掉。
    expect((await (await request("/api/v1/titles?owner=1", "GET", {}, all)).json()).error).not.toBe("write_disabled");
  });

  it("is a no-op when the variable is empty or missing", async () => {
    for (const env of [{}, { EDGE_WRITE_KILL: "" }, { EDGE_WRITE_KILL: "   " }]) {
      const response = await request("/api/v1/points-check-in", "POST", {}, env);
      // 没配闸就该走到真正的处理逻辑（这里没有 D1，所以是 503 service_unavailable 而不是 write_disabled）。
      const body = await response.json();
      expect(body.error).not.toBe("write_disabled");
    }
  });
});
describe("总闸覆盖面", () => {
  // 这个用例的目的不是「测总闸能不能关」，而是**测它关得全不全**：
  // 新加一条写路由却忘了登记 `domainOfPath`，止血时就会发现关不掉、只能回滚部署。
  // 所以下面这张表必须与 `index.js` 的写路由一一对应 —— 加路由时一起加。
  const WRITE_PATHS = [
    "/api/v1/identity-bind",
    "/api/v1/identity-resolve",
    "/api/v1/identity-code",
    "/api/v1/identity-code/recover",
    "/api/v1/comments",
    "/api/v1/comments/like",
    "/api/v1/update-reports",
    "/api/v1/level-fixes",
    "/api/v1/level-fixes/vote",
    "/api/v1/level-fix-ballots",
    "/api/v1/package-addition-votes",
    "/api/v1/plan-votes",
    "/api/v1/package-votes",
    "/api/v1/description-fixes/vote",
    "/api/v1/recommendations/vote",
    "/api/v1/posts",
    "/api/v1/post-comments",
    "/api/v1/post-boosts",
    "/api/v1/post-comment-boosts",
    "/api/v1/sponsor-entries",
    "/api/v1/promotion-ambassadors",
    "/api/v1/post-likes",
    "/api/v1/post-deletes",
    "/api/v1/post-comment-deletes",
    "/api/v1/post-boost-deletes",
    "/api/v1/post-comment-boost-deletes",
    "/api/v1/package-additions",
    "/api/v1/stamps",
    "/api/v1/plan-submits",
    "/api/v1/plan-usage",
    "/api/v1/upload-challenge",
    "/api/v1/plans",
    "/api/v1/plan-note",
    "/api/v1/plan-deletes",
    "/api/v1/user-login",
    "/api/v1/profile-name",
    "/api/v1/profile-avatar",
    "/api/v1/profile-bio",
    "/api/v1/follow",
    "/api/v1/airport-entries",
    "/api/v1/research-access/apply",
    "/api/v1/airport-votes",
    "/api/v1/airport-ratings",
    "/api/v1/airport-subscriptions",
    "/api/v1/crowd-airports",
    "/api/v1/crowd-airport-pledges",
    "/api/v1/airport-comments",
    "/api/v1/recommendations",
    "/api/v1/description-fixes",
    "/api/v1/points-account",
    "/api/v1/points-check-in",
    "/api/v1/point-offers",
    "/api/v1/point-offers/publish",
    "/api/v1/point-offers/redeem",
    "/api/v1/point-my-codes",
    "/api/v1/shared-plans",
    "/api/v1/shared-plans/add",
    "/api/v1/shared-plans/vote",
    "/api/v1/shared-plans/voters",
    "/api/v1/shared-plans/update",
    "/api/v1/shared-plans/delete",
    "/api/v1/deletion-sync",
    "/api/v1/crash-reports",
    "/api/v1/tweak-reports",
    "/api/v1/operation-failures",
    "/api/v1/telemetry-challenges",
    "/api/v1/telemetry-events",
  ];

  it("kills every write route under `all`", async () => {
    const env = { EDGE_WRITE_KILL: "all" };
    const missed = [];
    for (const path of WRITE_PATHS) {
      const response = await request(path, "POST", {}, env);
      const body = await response.json().catch(() => ({}));
      if (response.status !== 503 || body.error !== "write_disabled") missed.push(`${path} -> ${response.status} ${body.error}`);
    }
    expect(missed).toEqual([]);
  });

  it("leaves every read route alone under `all`", async () => {
    // 读口一律不走闸（全站一起关等于所有人白屏）。这里只验「没被 write_disabled 挡掉」，
    // 至于它自己因为没 D1 而回 503 service_unavailable，是另一回事。
    for (const path of ["/api/v1/plans", "/api/v1/posts", "/api/v1/airport-entries", "/api/v1/comments?kind=plan&target=1",
      "/api/v1/titles?owner=1", "/api/v1/promotion-ambassadors", "/api/v1/inbox", "/api/v1/profile", "/api/v1/followers?owner=1", "/health"]) {
      const response = await request(path, "GET", {}, { EDGE_WRITE_KILL: "all" });
      const body = await response.json().catch(() => ({}));
      expect(body.error).not.toBe("write_disabled");
    }
  });
});
describe("edge worker starter", () => {
  it("serves health with a public cache policy", async () => {
    const response = await request("/health");

    expect(response.status).toBe(200);
    expect(await response.json()).toEqual({ status: "ok" });
    expect(response.headers.get("Cache-Control")).toBe("public, max-age=30, s-maxage=60");
  });

  it("allows HEAD on health", async () => {
    const response = await request("/health", "HEAD");

    expect(response.status).toBe(200);
    expect(await response.text()).toBe("");
    expect(response.headers.get("Cache-Control")).toBe("public, max-age=30, s-maxage=60");
  });

  it("does not cache unsupported methods", async () => {
    const response = await request("/health", "POST");

    expect(response.status).toBe(405);
    expect(response.headers.get("Allow")).toBe("GET, HEAD");
    expect(response.headers.get("Cache-Control")).toBe("no-store");
  });

  // `/api/v1/plans` now has a real snapshot route, so the unimplemented-path case uses the chat
  // domain, which the edge deliberately never serves and 0002_public_snapshots.sql rejects in its
  // manifest CHECK. It must stay 501 + no-store: "not implemented" is not a cacheable answer.
  it("explicitly rejects unimplemented API paths without caching", async () => {
    const response = await request("/api/v1/messages");

    expect(response.status).toBe(501);
    expect(await response.json()).toEqual({
      error: "not_implemented",
      message: "This API route is not implemented.",
    });
    expect(response.headers.get("Cache-Control")).toBe("no-store");
  });

  it("serves fixed public metadata without source data", async () => {
    const response = await request("/api/v1/meta");
    const body = await response.json();

    expect(response.status).toBe(200);
    expect(body).toEqual({ service: "unicanta-edge", apiVersion: 1, mode: "metadata" });
    expect(response.headers.get("Cache-Control")).toBe(
      "public, max-age=60, s-maxage=300, stale-while-revalidate=600",
    );
    expect(response.headers.get("ETag")).toBe('"unicanta-edge-meta-v1"');
  });

  it.each([
    ['"unicanta-edge-meta-v1"', "exact validator"],
    ['"other", "unicanta-edge-meta-v1"', "validator list"],
    ["*", "wildcard validator"],
  ])("returns 304 for matching If-None-Match (%s: %s)", async (ifNoneMatch) => {
    const response = await request("/api/v1/meta", "GET", { "If-None-Match": ifNoneMatch });

    expect(response.status).toBe(304);
    expect(await response.text()).toBe("");
    expect(response.headers.get("ETag")).toBe('"unicanta-edge-meta-v1"');
    expect(response.headers.get("Cache-Control")).toContain("public");
  });

  it("returns 200 for a non-matching If-None-Match", async () => {
    const response = await request("/api/v1/meta", "GET", { "If-None-Match": '"different-version"' });

    expect(response.status).toBe(200);
    expect(await response.json()).toEqual({ service: "unicanta-edge", apiVersion: 1, mode: "metadata" });
    expect(response.headers.get("ETag")).toBe('"unicanta-edge-meta-v1"');
  });

  it("keeps metadata body and ETag stable regardless of query string", async () => {
    const baseline = await request("/api/v1/meta");
    const queried = await request("/api/v1/meta?apikey=fixture&x=2&x=1");

    expect(await queried.text()).toBe(await baseline.text());
    expect(queried.headers.get("ETag")).toBe(baseline.headers.get("ETag"));
  });

  it("does not access global fetch or source services", async () => {
    const originalFetch = globalThis.fetch;
    const fetchSpy = vi.fn(() => { throw new Error("unexpected source access"); });
    globalThis.fetch = fetchSpy;

    try {
      const response = await request("/api/v1/meta");
      expect(response.status).toBe(200);
      expect(fetchSpy).not.toHaveBeenCalled();
    } finally {
      globalThis.fetch = originalFetch;
    }
  });

  it("supports HEAD metadata with no body and the same validator", async () => {
    const response = await request("/api/v1/meta", "HEAD");

    expect(response.status).toBe(200);
    expect(await response.text()).toBe("");
    expect(response.headers.get("ETag")).toBe('"unicanta-edge-meta-v1"');
  });

  it("rejects non-GET/HEAD metadata methods without caching", async () => {
    const response = await request("/api/v1/meta", "POST");

    expect(response.status).toBe(405);
    expect(response.headers.get("Allow")).toBe("GET, HEAD");
    expect(response.headers.get("Cache-Control")).toBe("no-store");
  });

  it("ignores sensitive request headers and never echoes them", async () => {
    const response = await request("/api/v1/meta", "GET", {
      Cookie: "session=fixture-secret",
      Authorization: "Bearer fixture-secret",
      apikey: "fixture-secret",
    });

    expect(response.status).toBe(200);
    expect(await response.json()).toEqual({ service: "unicanta-edge", apiVersion: 1, mode: "metadata" });
    expect(response.headers.has("Set-Cookie")).toBe(false);
    expect(response.headers.has("Authorization")).toBe(false);
  });

  it("requires env.SYNC_SECRET before inspecting or applying an event batch", async () => {
    const db = new FakeD1();
    const response = await worker.fetch(internalRequest(batch(VALID_UPSERT), { secret: "wrong-secret" }), { SYNC_SECRET, DB: db });

    expect(response.status).toBe(401);
    expect(await response.json()).toEqual({ error: "unauthorized" });
    expect(db.events.size).toBe(0);
  });

  it("returns retryable failure when a fake D1 batch fails atomically", async () => {
    const db = new FakeD1();
    db.failBatchCalls.add(1);
    const response = await worker.fetch(internalRequest(batch(VALID_UPSERT)), { SYNC_SECRET, DB: db });

    expect(response.status).toBe(503);
    expect(await response.json()).toEqual({ error: "apply_failed" });
    expect(db.events.size).toBe(0);
    expect(db.comments.size).toBe(0);
    expect(response.headers.get("Cache-Control")).toBe("no-store");
  });

  it("replays a partially committed batch idempotently", async () => {
    const db = new FakeD1();
    const env = { SYNC_SECRET, DB: db };
    const second = envelope({ eventId: "evt-second", sourceId: "9007199254740994" });
    const eventBatch = batch(VALID_UPSERT, second);
    db.failBatchCalls.add(2);
    const partial = await worker.fetch(internalRequest(eventBatch), env);
    expect(partial.status).toBe(503);
    expect(db.comments.has("supabase:9007199254740993")).toBe(true);
    expect(db.comments.has("supabase:9007199254740994")).toBe(false);
    const replay = await worker.fetch(internalRequest(eventBatch), env);
    expect(replay.status).toBe(202);
    expect(await replay.json()).toMatchObject({ accepted: 2, applied: 1, duplicates: 1 });
    expect(db.comments.size).toBe(2);
    expect(db.events.get("evt-1").processed_at).toBeTruthy();
    expect(db.events.get("evt-second").processed_at).toBeTruthy();
  });

  it("applies an allowlisted comment.upsert envelope to fake D1 without a read route", async () => {
    const db = new FakeD1();
    const response = await worker.fetch(internalRequest(batch(VALID_UPSERT)), { SYNC_SECRET, DB: db });

    expect(response.status).toBe(202);
    expect(db.comments.get("supabase:9007199254740993")).toMatchObject({
      source_id: "9007199254740993",
      body: "fixture body",
      kind: "plan",
      deleted_at: null,
    });
    expect(db.events.get("evt-1").processed_at).toBeTruthy();
  });

  it("deduplicates eventId+canonical payload and rejects reused eventId with new payload", async () => {
    const db = new FakeD1();
    const env = { SYNC_SECRET, DB: db };
    await worker.fetch(internalRequest(batch(VALID_UPSERT)), env);
    const repeated = await worker.fetch(internalRequest(batch(VALID_UPSERT)), env);
    expect(repeated.status).toBe(202);
    expect(await repeated.json()).toMatchObject({ accepted: 1, applied: 0, duplicates: 1 });
    expect(db.comments.size).toBe(1);
    const changed = envelope({ payload: { ...VALID_UPSERT.payload, body: "different body" } });
    const conflict = await worker.fetch(internalRequest(batch(changed)), env);
    expect(conflict.status).toBe(409);
    expect(db.comments.get("supabase:9007199254740993").body).toBe("fixture body");
  });

  it("applies newer aggregateVersion, ignores stale events, and preserves delete tombstones", async () => {
    const db = new FakeD1();
    const env = { SYNC_SECRET, DB: db };
    const newer = envelope({ eventId: "evt-2", aggregateVersion: "2", payload: { ...VALID_UPSERT.payload, body: "newer" } });
    await worker.fetch(internalRequest(batch(newer)), env);
    const stale = envelope({ eventId: "evt-3", payload: { ...VALID_UPSERT.payload, body: "stale" } });
    await worker.fetch(internalRequest(batch(stale)), env);
    expect(db.comments.get("supabase:9007199254740993").body).toBe("newer");

    const deleted = deleteEnvelope();
    await worker.fetch(internalRequest(batch(deleted)), env);
    expect(db.comments.get("supabase:9007199254740993")).toMatchObject({
      source_version: "3", deleted_at: "2026-12-14T01:00:00.000000Z",
    });
    const staleResurrection = envelope({ eventId: "evt-5", aggregateVersion: "2", payload: { ...VALID_UPSERT.payload, body: "resurrection" } });
    await worker.fetch(internalRequest(batch(staleResurrection)), env);
    expect(db.comments.get("supabase:9007199254740993").source_version).toBe("3");
    expect(db.comments.get("supabase:9007199254740993").deleted_at).toBeTruthy();
  });

  it("accepts credential-like text in free-text fields", async () => {
    const db = new FakeD1();
    const event = envelope({ eventId: "evt-body-words", payload: {
      ...VALID_UPSERT.payload,
      author: "apikey=example",
      deviceModel: "device_key=ordinary-text",
      systemName: "p_token=not-a-credential-here",
      body: "p_token=example and apikey=ordinary-text",
    } });
    const response = await worker.fetch(internalRequest(batch(event)), { SYNC_SECRET, DB: db });
    expect(response.status).toBe(202);
    expect(db.comments.get("supabase:9007199254740993").body).toBe(event.payload.body);
  });

  it("rejects unknown version, type, table, envelope keys, payload keys, and sensitive payload keys", async () => {
    const db = new FakeD1();
    const env = { SYNC_SECRET, DB: db };
    const invalidEvents = [
      { event_id: "legacy-snake-case", type: "comment.upsert", schema_version: 1 },
      envelope({ schemaVersion: 2, eventId: "bad-schema" }),
      envelope({ eventType: "chat.message", eventId: "bad-type" }),
      envelope({ sourceTable: "messages", eventId: "bad-table" }),
      envelope({ unexpected: "field", eventId: "extra-envelope" }),
      envelope({ payload: { ...VALID_UPSERT.payload, unexpected: "field" }, eventId: "extra-payload" }),
      envelope({ payload: { ...VALID_UPSERT.payload, p_token: "fixture-secret-token" }, eventId: "token-key" }),
      envelope({ eventType: "comment.delete", payload: { ...deleteEnvelope().payload, extra: "field" }, eventId: "extra-delete" }),
    ];
    for (const event of invalidEvents) {
      const response = await worker.fetch(internalRequest(batch(event)), env);
      expect(response.status).toBe(400);
    }
    expect(db.events.size).toBe(0);
    expect(db.comments.size).toBe(0);
  });

  it("marks internal responses no-store and keeps internal endpoints private", async () => {
    const db = new FakeD1();
    const applied = await worker.fetch(internalRequest(batch(VALID_UPSERT)), { SYNC_SECRET, DB: db });
    const read = await request("/internal/v1/comment-events", "GET", {}, { SYNC_SECRET, DB: db });
    expect(applied.headers.get("Cache-Control")).toBe("no-store");
    expect(read.status).toBe(405);
    expect(read.headers.get("Cache-Control")).toBe("no-store");
    const privateRead = await request("/api/v1/comments?kind=plan&target=42", "GET", {}, { DB: new FakeReadD1([], readyMetadata()) });
    expect(privateRead.status).toBe(200);
    expect(privateRead.headers.get("Cache-Control")).toBe("private, no-store");
  });

  it("does not expose sync secret or event payload in error response", async () => {
    const secret = "fixture-private-sync-secret-which-is-long-enough";
    const badSecretKey = envelope({ payload: { ...VALID_UPSERT.payload, p_token: "fixture-secret-token" }, eventId: "malformed" });
    const response = await worker.fetch(internalRequest(batch(badSecretKey), { secret }), { SYNC_SECRET: secret, DB: new FakeD1() });
    const text = await response.text();
    expect(response.status).toBe(400);
    expect(text).not.toContain(secret);
    expect(text).not.toContain("fixture-secret-token");
  });

  it("serves D1 comments even when legacy readiness metadata is absent", async () => {
    const db = new FakeReadD1([], null);
    const response = await request("/api/v1/comments?kind=plan&target=42", "GET", {}, { DB: db });
    expect(response.status).toBe(200);
    expect(await response.json()).toEqual({ items: [], nextBefore: null });
    expect(response.headers.get("Cache-Control")).toBe("private, no-store");
    expect(db.calls.some((call) => call.sql.includes("ORDER BY"))).toBe(true);
    expect(db.calls.some((call) => call.sql.includes("comment_readiness_metadata"))).toBe(false);
  });

  it.each([
    ["outbox lag", { ...readyMetadata(), outbox_lag_seconds: 121 }],
    ["unexplained diffs", { ...readyMetadata(), unexplained_diffs: 1 }],
    ["baseline incomplete", { ...readyMetadata(), baseline_complete: 0 }],
    ["outbox not caught up", { ...readyMetadata(), outbox_caught_up: 0 }],
    ["reconciliation stale", { ...readyMetadata(), last_reconciled_at: "2020-01-01T00:00:00.000000Z" }],
  ])("serves D1 comments regardless of legacy readiness metadata (%s)", async (_name, readiness) => {
    const db = new FakeReadD1([], readiness);
    const response = await request("/api/v1/comments?kind=plan&target=42", "GET", {}, { DB: db });
    expect(response.status).toBe(200);
    expect(response.headers.get("Cache-Control")).toBe("private, no-store");
    expect(db.calls.some((call) => call.sql.includes("ORDER BY"))).toBe(true);
  });

  it("validates query allowlist, duplicate keys, kind, target, limit, and cursor", async () => {
    const db = new FakeReadD1([], readyMetadata());
    const env = { DB: db };
    for (const query of [
      "kind=plan&target=42&extra=x",
      "kind=plan&kind=app&target=42",
      "kind=unknown&target=42",
      "kind=plan&target=",
      "kind=plan&target=42&limit=0",
      "kind=plan&target=42&limit=101",
      "kind=plan&target=42&before=broken",
    ]) {
      const response = await request(`/api/v1/comments?${query}`, "GET", {}, env);
      expect(response.status).toBe(400);
      expect(response.headers.get("Cache-Control")).toBe("private, no-store");
    }
    expect(db.calls.some((call) => call.sql.includes("ORDER BY"))).toBe(false);
  });

  it("returns viewer-neutral comment fields only, numeric-id and microsecond keyset order, and hides tombstones", async () => {
    const rows = [
      { source_system: "supabase", source_id: "11", source_id_order: numericOrderKey("11"), parent_source_id: null, kind: "plan", target: "42", author: "A", device_model: "M", system_name: "S", body: "eleven-later-microsecond", created_at: "2026-12-14T12:00:00.000003Z", created_at_order: fixedTimestampOrder("2026-12-14T12:00:00.000003Z"), deleted_at: null },
      { source_system: "supabase", source_id: "10", source_id_order: numericOrderKey("10"), parent_source_id: null, kind: "plan", target: "42", author: "A", device_model: "M", system_name: "S", body: "ten-same-microsecond", created_at: "2026-12-14T12:00:00.000002Z", created_at_order: fixedTimestampOrder("2026-12-14T12:00:00.000002Z"), deleted_at: null },
      { source_system: "supabase", source_id: "9", source_id_order: numericOrderKey("9"), parent_source_id: null, kind: "plan", target: "42", author: "B", device_model: "M", system_name: "S", body: "nine-same-microsecond", created_at: "2026-12-14T12:00:00.000002Z", created_at_order: fixedTimestampOrder("2026-12-14T12:00:00.000002Z"), deleted_at: null },
      { source_system: "supabase", source_id: "8", source_id_order: numericOrderKey("8"), parent_source_id: null, kind: "plan", target: "42", author: "C", device_model: "M", system_name: "S", body: "eight-earlier-microsecond", created_at: "2026-12-14T12:00:00.000001Z", created_at_order: fixedTimestampOrder("2026-12-14T12:00:00.000001Z"), deleted_at: null },
      { source_system: "supabase", source_id: "7", source_id_order: numericOrderKey("7"), parent_source_id: null, kind: "plan", target: "42", author: "D", device_model: "M", system_name: "S", body: "hidden", created_at: "2026-12-14T12:00:00.000000Z", created_at_order: fixedTimestampOrder("2026-12-14T12:00:00.000000Z"), deleted_at: "2026-12-14T12:00:00.000000Z" },
    ];
    const db = new FakeReadD1(rows, readyMetadata());
    const env = { DB: db };
    const first = await request("/api/v1/comments?kind=plan&target=42&limit=1", "GET", {}, env);
    const firstJson = await first.json();
    expect(first.status).toBe(200);
    expect(first.headers.get("Cache-Control")).toBe("private, no-store");
    expect(firstJson.items).toHaveLength(1);
    expect(firstJson.items[0]).toMatchObject({ id: "11", body: "eleven-later-microsecond", target: "42", createdAt: "2026-12-14T12:00:00.000003Z" });
    expect(firstJson.items[0]).toHaveProperty("authorId", "");
    // 匿名读（没带 token）：replies / liked 照常出现在形状里，但都是中性值。
    expect(firstJson.items[0]).toMatchObject({ replies: 0, liked: false });
    expect(firstJson.items[0]).not.toHaveProperty("voter_vote");
    expect(firstJson.nextBefore).toBeTruthy();
    const next = await request(`/api/v1/comments?kind=plan&target=42&limit=1&before=${encodeURIComponent(firstJson.nextBefore)}`, "GET", {}, env);
    const nextJson = await next.json();
    expect(nextJson.items.map((item) => item.id)).toEqual(["10"]);
    expect(nextJson.items[0].createdAt).toBe("2026-12-14T12:00:00.000002Z");
    expect(nextJson.items.some((item) => item.body === "hidden")).toBe(false);
    expect(nextJson.nextBefore).toBeTruthy();
    const third = await request(`/api/v1/comments?kind=plan&target=42&limit=1&before=${encodeURIComponent(nextJson.nextBefore)}`, "GET", {}, env);
    const thirdJson = await third.json();
    expect(thirdJson.items.map((item) => item.id)).toEqual(["9"]);
    expect(thirdJson.items[0].createdAt).toBe("2026-12-14T12:00:00.000002Z");
    expect(thirdJson.nextBefore).toBeTruthy();
    const fourth = await request(`/api/v1/comments?kind=plan&target=42&limit=1&before=${encodeURIComponent(thirdJson.nextBefore)}`, "GET", {}, env);
    expect((await fourth.json()).items.map((item) => item.id)).toEqual(["8"]);
    expect(db.calls.find((call) => call.sql.includes("ORDER BY"))?.sql).toContain("ORDER BY created_at_order DESC, source_id_order DESC");
    expect(db.calls.find((call) => call.sql.includes("created_at_order <"))?.sql).toContain("created_at_order < ? OR (created_at_order = ? AND source_id_order < ?)");
  });

  it("routes private AI deletion-context requests through the dedicated token gate", async () => {
    const body = { requester: "10", sharedOwners: [] };
    const unauthenticated = await worker.fetch(new Request("https://edge.test/internal/v1/ai-deletion-context", {
      method: "POST",
      headers: { "Content-Type": "application/json", "X-AI-Context-Token": AI_CONTEXT_TOKEN },
      body: JSON.stringify(body),
    }), { AI_CONTEXT_TOKEN: "wrong-service-token-but-long-enough-123456" });
    expect(unauthenticated.status).toBe(401);

    const authorized = await worker.fetch(new Request("https://edge.test/internal/v1/ai-deletion-context", {
      method: "POST",
      headers: { "Content-Type": "application/json", "X-AI-Context-Token": AI_CONTEXT_TOKEN },
      body: JSON.stringify(body),
    }), { AI_CONTEXT_TOKEN, DB: { prepare() { return { bind() { return { all: async () => ({ results: [] }) }; } }; } } });
    expect(authorized.status).toBe(200);
    expect(await authorized.json()).toEqual({ records: [] });
  });

  it("does not expose the AI context route without its dedicated secret", async () => {
    const response = await worker.fetch(new Request("https://edge.test/internal/v1/ai-deletion-context", {
      method: "POST",
      headers: { "Content-Type": "application/json", "X-AI-Context-Token": AI_CONTEXT_TOKEN },
      body: JSON.stringify({ requester: "10", sharedOwners: [] }),
    }), { SYNC_SECRET: AI_CONTEXT_TOKEN, DB: new FakeReadD1([]) });
    expect(response.status).toBe(401);
    expect(await response.json()).toEqual({ error: "unauthorized" });
  });

  it("does not treat a prefixed path as the health endpoint", async () => {
    const response = await request("/public/health");

    expect(response.status).toBe(501);
    expect(response.headers.get("Cache-Control")).toBe("no-store");
  });
});
