import { describe, expect, it } from "vitest";
import { readSponsorOwner } from "./sponsor-read.js";

// 这个替身只证明「分支、参数绑定、返回形状」，不证明 SQL 本身 ——
// 那条 UNION + `NOT EXISTS overlay` 与 `sum(kind='money')` 由
// `edge/scripts/verify-writes-sqlite.mjs` 在真实 SQLite（node:sqlite，与 D1 同引擎）上跑。

const OWNER = "231638676637434";
const OTHER = "10003";
const TOKEN_SHAPED = "0123456789abcdef0123456789abcdef";

class FakeSponsorD1 {
  /**
   * local / snapshot：`{ id, owner, kind, amount_exact, token_count, note, anonymous, hidden, created_at }`
   * overlays：被 `sponsor_hidden_overlay` 按住的投影 id。
   */
  constructor({ local = [], snapshot = [], overlays = [], breakOverlay = false, breakAll = false } = {}) {
    this.local = local;
    this.snapshot = snapshot;
    this.overlays = new Set(overlays.map(String));
    this.breakOverlay = breakOverlay;
    this.breakAll = breakAll;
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

  async batch(statements) {
    return statements.map(() => ({ results: [] }));
  }

  answer(sql, args, mode) {
    this.calls.push({ sql, args });
    if (this.breakAll) throw new Error("fixture: every table is missing");
    // 0031 还没应用：只有 overlay 那一条会炸，其余形状照常答（这是降级要用的那一步）。
    if (this.breakOverlay && sql.includes("FROM sponsor_hidden_overlay")) {
      throw new Error("no such table: sponsor_hidden_overlay");
    }

    const usesLocal = sql.includes("FROM sponsor_entries w");
    const usesSnapshot = sql.includes("FROM sponsor_entries_snapshot s");
    const filtersAnonymous = sql.includes("anonymous = 0");
    const usesOverlay = sql.includes("FROM sponsor_hidden_overlay");
    const owner = String(args[0] ?? "");

    const rows = [];
    if (usesLocal) {
      for (const row of this.local) {
        if (String(row.owner) !== owner) continue;
        if (Number(row.hidden ?? 0) === 1) continue;
        if (filtersAnonymous && Number(row.anonymous ?? 0) === 1) continue;
        rows.push({ ...row, note: row.note ?? "" });
      }
    }
    if (usesSnapshot) {
      for (const row of this.snapshot) {
        if (String(row.owner) !== owner) continue;
        if (filtersAnonymous && Number(row.anonymous ?? 0) === 1) continue;
        if (usesOverlay && this.overlays.has(String(row.id))) continue;
        // 投影没有 note 列：这一支恒为空串。
        rows.push({ ...row, note: "" });
      }
    }

    rows.sort((left, right) => {
      if (left.created_at !== right.created_at) return left.created_at < right.created_at ? 1 : -1;
      return Number(right.id) - Number(left.id);
    });

    if (mode === "first") {
      const money = rows.filter((row) => row.kind === "money");
      const total = money.reduce((sum, row) => sum + Number(row.amount_exact ?? 0), 0);
      return { total_exact: total, count: rows.length };
    }
    const limit = Number(args[args.length - 1] ?? rows.length);
    return { results: rows.slice(0, limit), success: true };
  }
}

async function get(db, path, { method = "GET", env = {} } = {}) {
  const response = await readSponsorOwner(new Request(`https://edge.test${path}`, { method }), {
    DB: db,
    ...env,
  });
  if (!response) return { response: null, status: null, body: null, text: null };
  const text = method === "HEAD" ? "" : await response.text();
  return { response, status: response.status, body: text.length ? JSON.parse(text) : null, text };
}

/** 一笔本机赞助（0011 的 `sponsor_entries`）。 */
function localEntry(overrides = {}) {
  return {
    id: "1700000000000001",
    owner: OWNER,
    kind: "money",
    amount_exact: 8.8,
    token_count: 0,
    note: "谢谢",
    anonymous: 0,
    hidden: 0,
    created_at: "2026-12-16T00:00:00.000000Z",
    ...overrides,
  };
}

/** 一笔投影赞助（0006 的 `sponsor_entries_snapshot`，没有 note 列）。 */
function snapshotEntry(overrides = {}) {
  return {
    id: "4242",
    owner: OWNER,
    kind: "money",
    amount_exact: 6.66,
    token_count: 0,
    anonymous: 0,
    created_at: "2026-12-15T00:00:00.000000Z",
    ...overrides,
  };
}

describe("sponsor-owner routing", () => {
  it("returns null for a path it does not own", async () => {
    const db = new FakeSponsorD1();
    for (const path of ["/api/v1/sponsor-entries", "/api/v1/sponsor-owner/extra", "/api/v1/titles"]) {
      const response = await readSponsorOwner(new Request(`https://edge.test${path}?owner=1`), { DB: db });
      expect(response).toBeNull();
    }
    expect(db.calls).toHaveLength(0);
  });

  it("answers 405 for a write method, 503 without D1, 400 for a bad or missing owner", async () => {
    const db = new FakeSponsorD1();
    expect((await get(db, `/api/v1/sponsor-owner?owner=${OWNER}`, { method: "POST" })).status).toBe(405);
    const noD1 = await readSponsorOwner(new Request(`https://edge.test/api/v1/sponsor-owner?owner=${OWNER}`), {});
    expect(noD1.status).toBe(503);
    // 缺 owner / 空 owner / 重复 / 未知参数 / 形状不对 / 太长：都是这一条查询不成立。
    for (const path of [
      "/api/v1/sponsor-owner",
      "/api/v1/sponsor-owner?owner=",
      `/api/v1/sponsor-owner?owner=${OWNER}&owner=${OTHER}`,
      `/api/v1/sponsor-owner?owner=${OWNER}&limit=5`,
      "/api/v1/sponsor-owner?owner=12%3Cscript%3E",
      `/api/v1/sponsor-owner?owner=${"1".repeat(61)}`,
    ]) {
      const answer = await get(db, path);
      expect(answer.status, path).toBe(400);
      expect(answer.body).toEqual({ error: "invalid_query" });
    }
    // 一条 SQL 都没发：入参不成立时不该碰 D1。
    expect(db.calls).toHaveLength(0);
  });

  it("answers 200 with an empty body for HEAD, and still counts the rows", async () => {
    const db = new FakeSponsorD1({ local: [localEntry()] });
    const answer = await get(db, `/api/v1/sponsor-owner?owner=${OWNER}`, { method: "HEAD" });
    expect(answer.status).toBe(200);
    expect(answer.text).toBe("");
    expect(db.sql.some((sql) => sql.includes("AS total_exact"))).toBe(true);
  });

  it("answers 503 when every shape of the query fails", async () => {
    const db = new FakeSponsorD1({ breakAll: true });
    const answer = await get(db, `/api/v1/sponsor-owner?owner=${OWNER}`);
    expect(answer.status).toBe(503);
    expect(answer.body).toEqual({ error: "read_failed" });
  });
});

describe("sponsor-owner payload", () => {
  it("returns the RPC shape: owner / total_exact / count / entries", async () => {
    const db = new FakeSponsorD1({
      local: [
        localEntry(),
        // token 赞助：`kind = 'ai'`，算笔画数但不进金额合计（原文只 sum(kind='money')）。
        localEntry({
          id: "1700000000000002",
          kind: "ai",
          amount_exact: 0,
          token_count: 300,
          note: "",
          created_at: "2026-12-16T01:00:00.000000Z",
        }),
      ],
      snapshot: [snapshotEntry()],
    });
    const { status, body } = await get(db, `/api/v1/sponsor-owner?owner=${OWNER}`);
    expect(status).toBe(200);
    expect(body.owner).toBe(OWNER);
    // 8.8 + 6.66：两笔 money，本机与投影一起算。
    expect(body.total_exact).toBe(15.46);
    // 三笔都算进笔数（原文 count 也不分 kind）。
    expect(body.count).toBe(3);
    expect(body.entries).toHaveLength(3);
    // 时间倒序：最新那笔 token 赞助在最前。
    expect(body.entries[0].id).toBe("1700000000000002");
    expect(body.entries[0].kind).toBe("ai");
    expect(body.entries[0].token_count).toBe(300);

    const money = body.entries.find((entry) => entry.id === "1700000000000001");
    expect(money).toEqual({
      id: "1700000000000001",
      kind: "money",
      amount_exact: 8.8,
      token_count: 0,
      note: "谢谢",
      anonymous: false,
      created_at: "2026-12-16T00:00:00.000000Z",
    });
    // 形状必须是 JSON 布尔与字符串 id：客户端 `anonymous` 读的是 boolean，"1700000000000001"
    // 超过 2^53，发成数字会被截。
    expect(typeof money.anonymous).toBe("boolean");
    expect(typeof money.id).toBe("string");

    // 投影那一支没有留言列，恒为空串（不是把别人的 note 漏过来）。
    const legacy = body.entries.find((entry) => entry.id === "4242");
    expect(legacy.note).toBe("");
    expect(legacy.amount_exact).toBe(6.66);
  });

  it("binds the requested owner and answers empty for someone without sponsorships", async () => {
    const db = new FakeSponsorD1({ local: [localEntry()], snapshot: [snapshotEntry()] });
    const { status, body } = await get(db, `/api/v1/sponsor-owner?owner=${OTHER}`);
    expect(status).toBe(200);
    expect(body).toEqual({ owner: OTHER, total_exact: 0, count: 0, entries: [] });
    // 两次查询的第一个绑定都是被问的那个人，不是表里的 owner。
    for (const call of db.calls) expect(call.args[0]).toBe(OTHER);
  });

  it("keeps anonymous sponsorships out, and carries no owner or name per entry", async () => {
    const db = new FakeSponsorD1({
      local: [
        localEntry(),
        localEntry({ id: "1700000000000003", anonymous: 1, note: "匿名留言", amount_exact: 99 }),
      ],
      snapshot: [snapshotEntry(), snapshotEntry({ id: "4243", anonymous: 1, amount_exact: 50 })],
    });
    const { body } = await get(db, `/api/v1/sponsor-owner?owner=${OWNER}`);
    // 匿名那两笔既不进逐笔、也不进金额与笔数（与 `title-read.js` 算「赞助者」的口径一致）。
    expect(body.entries.map((entry) => entry.id)).toEqual(["1700000000000001", "4242"]);
    expect(body.total_exact).toBe(15.46);
    expect(body.count).toBe(2);
    for (const entry of body.entries) {
      expect(entry).not.toHaveProperty("owner");
      expect(entry).not.toHaveProperty("name");
      expect(entry.anonymous).toBe(false);
    }
  });

  it("drops the projected rows an owner has hidden through the overlay", async () => {
    const db = new FakeSponsorD1({
      local: [localEntry()],
      snapshot: [snapshotEntry(), snapshotEntry({ id: "4243", amount_exact: 2 })],
      overlays: ["4243"],
    });
    const { body } = await get(db, `/api/v1/sponsor-owner?owner=${OWNER}`);
    expect(body.entries.map((entry) => entry.id).sort()).toEqual(["1700000000000001", "4242"]);
    expect(body.count).toBe(2);
    expect(body.total_exact).toBe(15.46);
    // 真的用上了 overlay 那条谓词，而不是「碰巧没查到」。
    expect(db.sql.some((sql) => sql.includes("FROM sponsor_hidden_overlay"))).toBe(true);
  });

  it("falls back to the overlay-less shape when 0031 is not applied yet", async () => {
    const db = new FakeSponsorD1({ local: [localEntry()], snapshot: [snapshotEntry()], breakOverlay: true });
    const { status, body } = await get(db, `/api/v1/sponsor-owner?owner=${OWNER}`);
    expect(status).toBe(200);
    expect(body.count).toBe(2);
    // 失败的那一次留下 SQL 记录，但它之后成功的那一次不再带 overlay。
    const answered = db.sql.filter((sql) => sql.includes("FROM sponsor_entries"));
    expect(answered.at(-1)).not.toContain("sponsor_hidden_overlay");
  });

  it("accepts a token-shaped owner (old identities whose owner is the token itself)", async () => {
    const db = new FakeSponsorD1({ local: [localEntry({ owner: TOKEN_SHAPED })] });
    const { status, body } = await get(db, `/api/v1/sponsor-owner?owner=${TOKEN_SHAPED}`);
    expect(status).toBe(200);
    expect(body.owner).toBe(TOKEN_SHAPED);
    expect(body.entries).toHaveLength(1);
  });

  it("rounds the money total to two decimals", async () => {
    const db = new FakeSponsorD1({
      local: [localEntry({ amount_exact: 0.1 }), localEntry({ id: "1700000000000004", amount_exact: 0.2 })],
    });
    const { body } = await get(db, `/api/v1/sponsor-owner?owner=${OWNER}`);
    expect(body.total_exact).toBe(0.3);
  });
});
