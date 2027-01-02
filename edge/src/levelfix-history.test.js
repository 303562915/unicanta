import { describe, expect, it } from "vitest";
import { readLevelFixHistory } from "./levelfix-history.js";

// 这个替身只证明「分支、参数绑定、返回形状」，不证明 SQL 本身 ——
// `SELECT … FROM level_fix_ballots WHERE pkg = ? ORDER BY updated_at DESC LIMIT ?` 与那张表的
// CHECK 约束由 `edge/scripts/verify-writes-sqlite.mjs` 在真实 SQLite（node:sqlite，与 D1 同引擎）
// 上跑。

const PKG = "com.aistra.hail";
const OTHER = "com.oplus.metis";

/**
 * `level_fix_ballots` 的最小替身。
 *
 * rows：`{ pkg, dimension, choice, voter, voter_name, note, updated_at }`。`voter` 只存在于替身的
 * 数据里 —— 响应里出现它就是泄漏，见最后那条断言。
 */
class FakeHistoryD1 {
  constructor({ rows = [], fail = false } = {}) {
    this.rows = rows;
    this.fail = fail;
    this.calls = [];
  }

  get sql() {
    return this.calls.map((call) => call.sql);
  }

  prepare(sql) {
    const db = this;
    let args = [];
    return {
      bind(...values) {
        args = values;
        return this;
      },
      async first() {
        return db.answer(sql, args, "first");
      },
      async all() {
        return db.answer(sql, args, "all");
      },
      async run() {
        db.calls.push({ sql, args });
        return { success: true, meta: { changes: 0 } };
      },
    };
  }

  async batch() {
    return [];
  }

  answer(sql, args, mode) {
    this.calls.push({ sql, args });
    if (this.fail) throw new Error("no such table: level_fix_ballots");
    const pkg = String(args[0] ?? "");
    const limit = Number(args[args.length - 1] ?? 30);
    const matched = this.rows
      .filter((row) => String(row.pkg) === pkg)
      .sort((left, right) => (left.updated_at < right.updated_at ? 1 : left.updated_at > right.updated_at ? -1 : 0))
      .slice(0, limit);
    return mode === "first" ? (matched[0] ?? null) : { results: matched, success: true };
  }
}

async function get(db, path, { method = "GET", env = {} } = {}) {
  const response = await readLevelFixHistory(new Request(`https://edge.test${path}`, { method }), {
    DB: db,
    ...env,
  });
  if (!response) return { response: null, status: null, body: null, text: null };
  const text = method === "HEAD" ? "" : await response.text();
  return { response, status: response.status, body: text.length ? JSON.parse(text) : null, text };
}

/** 一行明细（0013 的 `level_fix_ballots`）。 */
function ballot(overrides = {}) {
  return {
    pkg: PKG,
    dimension: "level",
    choice: "Unsafe",
    voter: "231638676637434",
    voter_name: "探针用户",
    note: "会把桌面拉崩",
    updated_at: "2026-12-16T05:10:33.620000Z",
    ...overrides,
  };
}

describe("readLevelFixHistory", () => {
  it("有数据：新的在前，键与 RPC 逐字相同（name 取 voter_name、at 取 updated_at）", async () => {
    const db = new FakeHistoryD1({
      rows: [
        ballot({ choice: "Advanced", updated_at: "2026-12-16T01:00:00.000000Z", voter_name: "" }),
        ballot({ updated_at: "2026-12-16T05:10:33.620000Z" }),
        // 另一个包的票：不能混进这一份历史。
        ballot({ pkg: OTHER, updated_at: "2026-12-16T06:00:00.000000Z" }),
      ],
    });
    const { status, body } = await get(db, `/api/v1/level-fix-history?package=${PKG}`);
    expect(status).toBe(200);
    expect(body.items).toEqual([
      { dimension: "level", choice: "Unsafe", name: "探针用户", note: "会把桌面拉崩", at: "2026-12-16T05:10:33.620000Z" },
      { dimension: "level", choice: "Advanced", name: "", note: "会把桌面拉崩", at: "2026-12-16T01:00:00.000000Z" },
    ]);
    // `voter` 不会出现在响应里。
    expect(JSON.stringify(body)).not.toContain("231638676637434");
  });

  it("只查这个包、默认 30 条（绑定 pkg + limit）", async () => {
    const db = new FakeHistoryD1({ rows: [ballot(), ballot({ pkg: OTHER })] });
    const { body } = await get(db, `/api/v1/level-fix-history?package=${PKG}`);
    expect(body.items).toHaveLength(1);
    const call = db.calls.at(-1);
    expect(call.sql).toContain("FROM level_fix_ballots");
    expect(call.sql).toContain("ORDER BY updated_at DESC");
    expect(call.args).toEqual([PKG, 30]);
  });

  it("limit 被采信，且封顶 100", async () => {
    const db = new FakeHistoryD1({ rows: [] });
    await get(db, `/api/v1/level-fix-history?package=${PKG}&limit=5`);
    expect(db.calls.at(-1).args).toEqual([PKG, 5]);
    const tooMany = await get(new FakeHistoryD1({ rows: [] }), `/api/v1/level-fix-history?package=${PKG}&limit=101`);
    expect(tooMany.status).toBe(400);
    expect(tooMany.body.error).toBe("invalid_query");
  });

  it("空表：200 + 空数组（不是 404，也不是 null）", async () => {
    const { status, body } = await get(new FakeHistoryD1({ rows: [] }), `/api/v1/level-fix-history?package=${PKG}`);
    expect(status).toBe(200);
    expect(body).toEqual({ items: [] });
  });

  it("非法 package / 未知参数 / 重复键 → 400", async () => {
    const db = new FakeHistoryD1({ rows: [] });
    for (const path of [
      "/api/v1/level-fix-history",
      "/api/v1/level-fix-history?package=",
      "/api/v1/level-fix-history?package=%20%20",
      `/api/v1/level-fix-history?package=${PKG}%20x`,
      `/api/v1/level-fix-history?package=${PKG}&dimension=level`,
      `/api/v1/level-fix-history?package=${PKG}&package=${OTHER}`,
      `/api/v1/level-fix-history?package=${PKG}&limit=0`,
      `/api/v1/level-fix-history?package=${PKG}&limit=abc`,
      `/api/v1/level-fix-history?package=${"a".repeat(201)}`,
    ]) {
      const { status, body } = await get(db, path);
      expect(status, path).toBe(400);
      expect(body.error, path).toBe("invalid_query");
    }
    // 一条合法请求都不该碰过 D1。
    expect(db.calls).toHaveLength(0);
  });

  it("非 GET / HEAD → 405（带 Allow）", async () => {
    const db = new FakeHistoryD1({ rows: [] });
    for (const method of ["POST", "PUT", "DELETE", "PATCH"]) {
      const { status, response, body } = await get(db, `/api/v1/level-fix-history?package=${PKG}`, { method });
      expect(status, method).toBe(405);
      expect(response.headers.get("Allow")).toBe("GET, HEAD");
      expect(body.error).toBe("method_not_allowed");
    }
    expect(db.calls).toHaveLength(0);
  });

  it("HEAD 答 200 且没有正文", async () => {
    const db = new FakeHistoryD1({ rows: [ballot()] });
    const { status, text } = await get(db, `/api/v1/level-fix-history?package=${PKG}`, { method: "HEAD" });
    expect(status).toBe(200);
    expect(text).toBe("");
  });

  it("没有 D1 → 503", async () => {
    for (const env of [{}, { DB: {} }]) {
      const response = await readLevelFixHistory(
        new Request(`https://edge.test/api/v1/level-fix-history?package=${PKG}`),
        env,
      );
      expect(response.status).toBe(503);
      expect(await response.json()).toEqual({ error: "service_unavailable" });
    }
  });

  it("表不存在（0013 还没应用）→ 503，而不是 500 或空表", async () => {
    const { status, body } = await get(new FakeHistoryD1({ fail: true }), `/api/v1/level-fix-history?package=${PKG}`);
    expect(status).toBe(503);
    expect(body.error).toBe("read_failed");
  });

  it("别的路径不归它（返回 null，交给 index.js 后面的路由）", async () => {
    const response = await readLevelFixHistory(
      new Request("https://edge.test/api/v1/level-fix-ballots?package=com.aistra.hail"),
      { DB: new FakeHistoryD1() },
    );
    expect(response).toBeNull();
  });

  it("不回显任何身份列（响应里只有五个公开键）", async () => {
    const db = new FakeHistoryD1({ rows: [ballot()] });
    const { body } = await get(db, `/api/v1/level-fix-history?package=${PKG}`);
    expect(Object.keys(body.items[0]).sort()).toEqual(["at", "choice", "dimension", "name", "note"]);
  });
});
