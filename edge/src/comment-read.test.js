import { describe, expect, it } from "vitest";
import { readComments } from "./comment-read.js";

// 视图 `comments_visible`（迁移 0009）把「Supabase 影子」与「CF 直写的 comments」拼成一条时间线。
// 这个 fake 只验证读侧的筛选、游标、行校验与字段形状，不证明视图 SQL 本身 ——
// 视图与真实 SQL 的验证在 session-tasks/verify-comments-visible.mjs（node:sqlite 跑原文 SQL）。
const pad = (id) => String(id).padStart(128, "0");

function row(sourceSystem, id, createdAt, overrides = {}) {
  return {
    source_system: sourceSystem,
    source_id: String(id),
    source_id_order: pad(id),
    parent_source_id: null,
    kind: "plan",
    target: "42",
    author: `${sourceSystem}-author`,
    device_model: "fixture-model",
    system_name: "fixture-system",
    body: `${sourceSystem}-${id}`,
    created_at: createdAt,
    created_at_order: createdAt,
    deleted_at: null,
    ...overrides,
  };
}

const fixedSixDigitUtcNow = () => {
  const iso = new Date().toISOString();
  return `${iso.slice(0, 19)}${iso.slice(19, 23)}000Z`;
};

const readyMetadata = () => ({
  snapshot_generation: "baseline-1",
  baseline_complete: 1,
  outbox_caught_up: 1,
  outbox_lag_seconds: 0,
  last_reconciled_at: fixedSixDigitUtcNow(),
  unexplained_diffs: 0,
});

class FakeViewD1 {
  constructor(rows, readiness = readyMetadata()) {
    this.rows = rows;
    this.readiness = readiness;
    this.calls = [];
  }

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
        const [kind, target] = args;
        // 视图已经滤掉墓碑；这里只做「kind/target + 游标 + 倒序」三段，与真实 SQL 等价。
        const page = db.rows.filter((entry) => entry.kind === kind && entry.target === target && entry.deleted_at === null &&
          (args.length !== 6 || entry.created_at_order < args[2] ||
            (entry.created_at_order === args[3] && entry.source_id_order < args[4])));
        // 定宽数字串与规范 UTC 微秒串的文本序就是时间序，和 SQL 的 ORDER BY 同义。
        page.sort((a, b) => (a.created_at_order < b.created_at_order ? 1 : a.created_at_order > b.created_at_order ? -1 : 0) ||
          (a.source_id_order < b.source_id_order ? 1 : a.source_id_order > b.source_id_order ? -1 : 0));
        return { results: page.slice(0, args.at(-1)) };
      },
    };
  }
}

const COMMENT_PATH = "/api/v1/comments?kind=plan&target=42";

async function read(db, query = "") {
  const response = await readComments(new Request(`https://edge.test${COMMENT_PATH}${query}`), { DB: db });
  return { status: response.status, body: await response.json(), headers: response.headers };
}

// 一笔影子行（Supabase 同步）+ 一笔本地权威行（0007 的 comments → 视图报 'edge'）。
const mixedRows = () => [
  row("supabase", "11", "2026-12-14T12:00:00.000003Z"),
  row("edge", "1755300000000001", "2026-12-14T12:00:00.000004Z"),
  row("supabase", "10", "2026-12-14T12:00:00.000002Z"),
  row("edge", "1755300000000002", "2026-12-14T12:00:00.000002Z"),
  row("supabase", "7", "2026-12-14T12:00:00.000000Z", { deleted_at: "2026-12-14T12:30:00.000000Z" }),
];

describe("comment read over comments_visible", () => {
  it("reads the union view instead of the shadow table alone", async () => {
    const db = new FakeViewD1(mixedRows());
    await read(db);
    const pageSql = db.calls.find((call) => call.sql.includes("ORDER BY"))?.sql;
    expect(pageSql).toContain("FROM comments_visible");
    // 再按来源过滤一次就等于把本地写入又藏起来 —— 那正是要修的 bug。
    expect(pageSql).not.toContain("community_comments_shadow");
    expect(pageSql).not.toContain("source_system = 'supabase'");
  });

  it("returns identical client shapes for supabase and edge rows", async () => {
    const { status, body } = await read(new FakeViewD1([
      row("supabase", "11", "2026-12-14T12:00:00.000003Z"),
      row("edge", "1755300000000001", "2026-12-14T12:00:00.000002Z"),
    ]));

    expect(status).toBe(200);
    expect(body.items.map((item) => item.id)).toEqual(["11", "1755300000000001"]);
    const shapes = new Set(body.items.map((item) => Object.keys(item).sort().join(",")));
    expect(shapes.size).toBe(1);
    expect([...shapes][0]).toBe("author,body,createdAt,deviceModel,id,kind,parentId,systemName,target");
    expect(body.items[1]).toEqual({
      id: "1755300000000001",
      parentId: null,
      kind: "plan",
      target: "42",
      author: "edge-author",
      deviceModel: "fixture-model",
      systemName: "fixture-system",
      body: "edge-1755300000000001",
      createdAt: "2026-12-14T12:00:00.000002Z",
    });
  });

  it("keeps one timeline across sources: microsecond desc, then padded id desc", async () => {
    const db = new FakeViewD1(mixedRows());
    const ids = [];
    let cursor = null;
    for (let page = 0; page < 5; page += 1) {
      const { status, body } = await read(db, `&limit=2${cursor ? `&before=${encodeURIComponent(cursor)}` : ""}`);
      expect(status).toBe(200);
      ids.push(...body.items.map((item) => item.id));
      cursor = body.nextBefore;
      if (!cursor) break;
    }

    // .000004 edge → .000003 supabase → .000002 同微秒按 source_id_order 降序（边缘 id 是 16 位，
    // 补零后远大于 "10"/"9"）→ 最后 .000000 是墓碑，不可见。
    expect(ids).toEqual(["1755300000000001", "11", "1755300000000002", "10"]);
    expect(new Set(ids).size).toBe(ids.length);
  });

  it("does not skip or duplicate rows when a page boundary splits a same-microsecond tie", async () => {
    // 三条同微秒：edge 与两笔 supabase 全落在同一时间键上，limit=2 会把这条并列切开。
    const rows = [
      row("edge", "1755300000000002", "2026-12-14T12:00:00.000002Z"),
      row("supabase", "10", "2026-12-14T12:00:00.000002Z"),
      row("supabase", "9", "2026-12-14T12:00:00.000002Z"),
    ];
    const db = new FakeViewD1(rows);
    const first = await read(db, "&limit=2");
    const second = await read(db, `&limit=2&before=${encodeURIComponent(first.body.nextBefore)}`);

    expect(first.body.items.map((item) => item.id)).toEqual(["1755300000000002", "10"]);
    expect(second.body.items.map((item) => item.id)).toEqual(["9"]);
    expect(second.body.nextBefore).toBeNull();
  });

  it.each([
    ["unknown source", { source_system: "rebuild" }],
    ["unpadded source_id_order", { source_id_order: "1".repeat(128) }],
    ["created_at_order mismatch", { created_at_order: "2026-12-14T12:00:00.000000Z" }],
    ["non-canonical created_at", { created_at: "2026-12-14T12:00:00.000Z", created_at_order: "2026-12-14T12:00:00.000Z" }],
  ])("still fails closed on a bad row (%s)", async (_name, overrides) => {
    const db = new FakeViewD1([row("edge", "1755300000000001", "2026-12-14T12:00:00.000004Z", overrides)]);
    const { status, body, headers } = await read(db);

    expect(status).toBe(503);
    expect(body).toEqual({ error: "read_failed" });
    expect(headers.get("Cache-Control")).toBe("private, no-store");
  });

  it("never surfaces a tombstone or another kind, even across sources", async () => {
    // 墓碑与别的 kind 由视图 / WHERE 过滤掉，不该靠行校验去兜。
    const db = new FakeViewD1([
      row("edge", "1755300000000003", "2026-12-14T12:00:00.000009Z", { deleted_at: "2026-12-14T12:40:00.000000Z" }),
      row("edge", "1755300000000004", "2026-12-14T12:00:00.000008Z", { kind: "app" }),
      row("supabase", "7", "2026-12-14T12:00:00.000000Z", { deleted_at: "2026-12-14T12:30:00.000000Z" }),
      row("supabase", "12", "2026-12-14T12:00:00.000007Z", { kind: "airport" }),
    ]);
    const { status, body } = await read(db);

    expect(status).toBe(200);
    expect(body).toEqual({ items: [], nextBefore: null });
  });

  it("still fails closed with not_ready when readiness metadata is unsafe", async () => {
    for (const readiness of [null, { ...readyMetadata(), outbox_caught_up: 0 }, { ...readyMetadata(), unexplained_diffs: 1 }]) {
      const db = new FakeViewD1(mixedRows(), readiness);
      const { status, body } = await read(db);
      expect(status).toBe(503);
      expect(body).toEqual({ error: "not_ready" });
      expect(db.calls.some((call) => call.sql.includes("ORDER BY"))).toBe(false);
    }
  });
});
