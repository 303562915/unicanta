import { describe, expect, it } from "vitest";
import { applyCommentEvents } from "./comment-events.js";

// FakeD1：只证明「payload 解析 → 绑定 → 落哪一列」这条链路。
// 真引擎（SQLite）上的列、CHECK、`ON CONFLICT` 与重放由 session-tasks 里的 node:sqlite 探针证明。

const SECRET = "fixture-sync-secret-with-more-than-32-characters";
const SOURCE_ID = "9007199254740993";
const AUTHOR_ID = "1755300000000001";
const CREATED_AT = "2026-12-16T00:00:00.000000Z";

const basePayload = () => ({
  kind: "plan",
  target: "42",
  parentSourceId: null,
  author: "fixture-author",
  deviceModel: "fixture-model",
  systemName: "fixture-system",
  body: "fixture body",
  createdAt: CREATED_AT,
});

const upsert = (payload = {}, overrides = {}) => ({
  eventId: "evt-1",
  eventType: "comment.upsert",
  sourceTable: "community_comments",
  sourceId: SOURCE_ID,
  aggregateVersion: "1",
  schemaVersion: 1,
  payload: { ...basePayload(), ...payload },
  ...overrides,
});

const remove = (payload = {}, overrides = {}) => ({
  eventId: "evt-del",
  eventType: "comment.delete",
  sourceTable: "community_comments",
  sourceId: SOURCE_ID,
  aggregateVersion: "2",
  schemaVersion: 1,
  payload: { deletedAt: "2026-12-16T01:00:00.000000Z", ...payload },
  ...overrides,
});

class FakeEventsD1 {
  constructor() {
    this.events = new Map();
    /** 投影语句（落到 community_comments_shadow 的那条）的 { sql, args }，按发生顺序。 */
    this.projection = [];
  }

  prepare(sql) {
    const db = this;
    let args = [];
    return {
      sql,
      get args() {
        return args;
      },
      bind(...values) {
        args = values;
        return this;
      },
      async first() {
        if (sql.includes("SELECT payload_hash, processed_at")) {
          const row = db.events.get(args[0]);
          return row ? { ...row } : null;
        }
        return null;
      },
      async run() {
        return { success: true, meta: { changes: 1 } };
      },
    };
  }

  async batch(statements) {
    for (const statement of statements) {
      const { sql, args } = statement;
      if (sql.includes("INSERT INTO comment_events_processed")) {
        if (!this.events.has(args[0])) this.events.set(args[0], { payload_hash: args[1], processed_at: null });
      } else if (sql.includes("INSERT INTO community_comments_shadow")) {
        // 与真 SQL 同一道闸：事件已处理过就不再投影。
        const event = this.events.get(args.at(-2));
        if (event && event.processed_at === null && event.payload_hash === args.at(-1)) {
          this.projection.push({ sql, args });
        }
      } else if (sql.includes("UPDATE comment_events_processed")) {
        const [processedAt, eventId, payloadHash] = args;
        const event = this.events.get(eventId);
        if (event?.payload_hash === payloadHash) event.processed_at = processedAt;
      }
    }
    return statements.map(() => ({ success: true }));
  }
}

const request = (body) =>
  new Request("https://edge.test/internal/v1/comment-events", {
    method: "POST",
    headers: { "Content-Type": "application/json", "X-Comment-Sync-Secret": SECRET },
    body: JSON.stringify(body),
  });

async function apply(db, ...events) {
  const response = await applyCommentEvents(request({ schemaVersion: 1, events }), { DB: db, SYNC_SECRET: SECRET });
  return { status: response.status, body: await response.json() };
}

const batchOf = (schemaVersion, events) => ({ schemaVersion, events });

describe("comment event author_id", () => {
  it("stores authorId in the author_id column, without moving the earlier bindings", async () => {
    const db = new FakeEventsD1();
    const { status } = await apply(db, upsert({ authorId: AUTHOR_ID }));
    expect(status).toBe(202);

    expect(db.projection).toHaveLength(1);
    const [{ sql, args }] = db.projection;
    // 列顺序：0001 那 15 个原地不动，author_id 排在 deleted_at 前面、eventId 前面。
    expect(sql).toContain("author_id, deleted_at");
    expect(args.slice(0, 8)).toEqual(["supabase", SOURCE_ID, SOURCE_ID.padStart(128, "0"), "1", "1".padStart(128, "0"), "plan", "42", null]);
    expect(args.slice(8, 14)).toEqual(["fixture-author", "fixture-model", "fixture-system", "fixture body", CREATED_AT, CREATED_AT]);
    expect(args[14]).toBe(AUTHOR_ID);
    // 末两位仍是「事件号 + 指纹」（外面按 `at(-2)` / `at(-1)` 取）。
    expect(args[15]).toBe("evt-1");
    expect(typeof args[16]).toBe("string");
  });

  it("keeps accepting an event without the key and stores an empty author_id", async () => {
    const db = new FakeEventsD1();
    const { status, body } = await apply(db, upsert());
    // 老上游（还没加 authorId）照旧 202：判成 invalid_payload 就等于把整条同步打断。
    expect(status).toBe(202);
    expect(body).toMatchObject({ accepted: 1, applied: 1, duplicates: 0 });
    expect(db.projection[0].args[14]).toBe("");
  });

  it("accepts the snake_case alias author_id", async () => {
    const db = new FakeEventsD1();
    expect((await apply(db, upsert({ author_id: AUTHOR_ID }))).status).toBe(202);
    expect(db.projection[0].args[14]).toBe(AUTHOR_ID);
  });

  it("rejects both aliases at once and a non-string id", async () => {
    const both = new FakeEventsD1();
    expect((await apply(both, upsert({ authorId: AUTHOR_ID, author_id: AUTHOR_ID }))).status).toBe(400);
    expect(both.projection).toHaveLength(0);

    const numeric = new FakeEventsD1();
    // 身份号一律以字符串过线：数字过 JS 会丢精度，也会悄悄改变 SQLite 的列类型。
    expect((await apply(numeric, upsert({ authorId: Number(AUTHOR_ID) }))).status).toBe(400);
    expect(numeric.projection).toHaveLength(0);
  });

  it("clears author_id on comment.delete, like the other descriptive columns", async () => {
    const db = new FakeEventsD1();
    const { status } = await apply(db, remove());
    expect(status).toBe(202);
    expect(db.projection).toHaveLength(1);
    const [{ sql, args }] = db.projection;
    expect(args).toHaveLength(8);
    expect(args[5]).toBe("2026-12-16T01:00:00.000000Z");
    expect(sql).toContain("author_id = ''");
  });

  it("does not let an older-format event blank an author_id already stored", async () => {
    const db = new FakeEventsD1();
    await apply(db, upsert({ authorId: AUTHOR_ID }));
    // upsert 的 DO UPDATE 里那一行 CASE：空串不覆盖已经认出来的身份号。
    expect(db.projection[0].sql).toContain("CASE WHEN excluded.author_id <> ''");
  });

  it("keeps rejecting unknown payload keys next to the new optional one", async () => {
    const db = new FakeEventsD1();
    expect((await apply(db, upsert({ authorId: AUTHOR_ID, unexpected: "x" }))).status).toBe(400);
    expect(db.projection).toHaveLength(0);
  });

  it("still validates the batch envelope before touching the projection", async () => {
    const db = new FakeEventsD1();
    const response = await applyCommentEvents(
      request(batchOf(2, [upsert({ authorId: AUTHOR_ID })])),
      { DB: db, SYNC_SECRET: SECRET },
    );
    expect(response.status).toBe(400);
    expect(db.projection).toHaveLength(0);
  });
});
