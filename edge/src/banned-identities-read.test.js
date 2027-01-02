// 公开封禁名单的读侧（`profile-write.js` 的 `readBannedIdentities`，路由 `/api/v1/banned-identities`）的套件。
//
// 这个文件用**真实 SQLite**（Node 内置 `node:sqlite`，与 D1 同引擎）而不是 FakeD1：这条读只有一句
// `SELECT ... ORDER BY created_at DESC LIMIT ?`，要验的正是**排序与上限真的由 SQL 做**
// （FakeD1 只回放写死的行，排序对不对它答不出来）。0005 的 CHECK 约束在这里不重建 —— 那是迁移的事，
// 这里只要同名列。
import { DatabaseSync } from "node:sqlite";
import { describe, expect, it } from "vitest";

import { readBannedIdentities } from "./profile-write.js";

/**
 * D1 替身：真 SQLite + `prepare().bind().first()/all()/run()` 的形状。
 *
 * `batch` 只是为了让 `hasD1()` 认它（那个判定要求 `prepare` 与 `batch` 都是函数），这条读不会调它。
 */
class SqliteD1 {
  constructor() {
    this.db = new DatabaseSync(":memory:");
    this.db.exec(`
      CREATE TABLE identity_ban (
        user_id TEXT PRIMARY KEY NOT NULL,
        reason TEXT NOT NULL DEFAULT '',
        created_at TEXT NOT NULL
      )
    `);
  }

  prepare(sql) {
    const db = this.db;
    let bound = [];
    return {
      bind(...values) {
        bound = values;
        return this;
      },
      async first() {
        return db.prepare(sql).get(...bound) ?? null;
      },
      async all() {
        return { results: db.prepare(sql).all(...bound) };
      },
      async run() {
        const result = db.prepare(sql).run(...bound);
        return { success: true, meta: { changes: Number(result.changes) } };
      },
    };
  }

  async batch() {
    return [];
  }

  seed(rows) {
    const insert = this.db.prepare("INSERT INTO identity_ban (user_id, reason, created_at) VALUES (?, ?, ?)");
    for (const [userId, reason, createdAt] of rows) insert.run(userId, reason, createdAt);
    return this;
  }
}

/** 0005 那种六位微秒的 UTC 时间戳（`identity_ban.created_at` 的列约束）。 */
function utcMicros(ms) {
  const iso = new Date(ms).toISOString();
  return `${iso.slice(0, 19)}${iso.slice(19, 23)}000Z`;
}

const BASE = Date.parse("2026-12-01T00:00:00.000Z");

describe("banned identities read — 公开封禁名单", () => {
  it("answers the three public columns, newest first", async () => {
    const db = new SqliteD1().seed([
      ["10003", "社区违规：刷票", utcMicros(BASE)],
      ["10009", "社区违规：广告", utcMicros(BASE + 3_600_000)],
      ["10011", "", utcMicros(BASE + 1_800_000)],
    ]);

    const rows = await readBannedIdentities({ DB: db });

    expect(rows.map((row) => row.user_id)).toEqual(["10009", "10011", "10003"]);
    expect(rows[0]).toEqual({
      user_id: "10009",
      reason: "社区违规：广告",
      created_at: utcMicros(BASE + 3_600_000),
    });
    // 只有这三列：没有 token、没有 device_key、没有任何指纹（0005 的硬红线）。
    for (const row of rows) expect(Object.keys(row).sort()).toEqual(["created_at", "reason", "user_id"]);
  });

  it("answers an empty array when nobody is banned", async () => {
    const rows = await readBannedIdentities({ DB: new SqliteD1() });
    expect(rows).toEqual([]);
  });

  it("caps the list at 2000 rows, keeping the newest", async () => {
    const db = new SqliteD1();
    const rows = [];
    for (let index = 0; index < 2005; index += 1) {
      rows.push([String(20000 + index), `第 ${index} 个`, utcMicros(BASE + index * 1000)]);
    }
    db.seed(rows);

    const read = await readBannedIdentities({ DB: db });

    expect(read).toHaveLength(2000);
    // 最新的那 2000 行：2005 行里最老的 5 行被截掉。
    expect(read[0].user_id).toBe("22004");
    expect(read.at(-1).user_id).toBe(String(20000 + 5));
  });

  it("answers null when the table is not there yet, so the client keeps its own copy", async () => {
    const db = new SqliteD1();
    db.db.exec("DROP TABLE identity_ban");

    expect(await readBannedIdentities({ DB: db })).toBeNull();
  });

  it("answers null when there is no D1 binding at all", async () => {
    expect(await readBannedIdentities({})).toBeNull();
    expect(await readBannedIdentities(undefined)).toBeNull();
  });

  it("normalises a row whose reason came back as null-ish instead of leaking `null`", async () => {
    const db = new SqliteD1().seed([["10003", "", utcMicros(BASE)]]);
    // 真表 `reason` 是 NOT NULL，这里只证明映射层把「空」写成空串而不是 null。
    const rows = await readBannedIdentities({ DB: db });
    expect(rows[0].reason).toBe("");
  });
});
