// `snapshot-refresh.js` 的调度级测试。
//
// 覆盖的是控制流与失败语义：规划 → 应用 → 回读 → 发清单；源空、源 5xx、行数不自洽各自怎么收场。
// 它不执行真实 D1 SQL、不连 Supabase、不跑 Cron：D1 用协议级 FakeD1，源用按 `sourceSql` 精确
// 认域的 fake fetch。

import { describe, expect, it } from "vitest";

import { DOMAINS } from "./snapshot-domains.js";
import { refreshSnapshots } from "./snapshot-refresh.js";

const TOKEN = "fixture-management-pat-with-more-than-32-characters";

// 每个域一条合法的源行。字段名就是各自 sourceSql 里的别名。
const FIXTURES = {
  plans: { id: 35, title: "再一次精简", note: "", brand: "Xiaomi", model: "23013RK75C", codename: "marble", rom: "HyperOS", rom_version: 1, rom_build: "1.0.2", sdk: 34, market_name: "Redmi Note 12 Turbo", packages: ["com.a", "com.b"], owner: "10003", owner_name: "开发者", created_at: "2026-12-15T00:00:00.000000Z", rebooted_at: "", is_test: 0, votes: 3, comments: 1 },
  recommendations: { id: 53, name: "v3ray", url: "https://github.com/303562915/v3ray", category: "vpn", summary: "s", license: "MIT", author: "a", author_id: "1", icon: "https://x/y.png", applied: true, created_at: "2026-12-01T00:00:00.000000Z", updated_at: "2026-12-02T00:00:00.000001Z", agrees: 2, disagrees: 0 },
  airport_entries: { id: 7, name: "机场", url: "https://x", summary: "s", kind: "dedicated", author: "a", author_id: "2", created_at: "2026-11-11T00:00:00.000000Z", approved: true, agrees: 5, disagrees: 1, stars: 4.25, rating_count: 4, detail_json: "{\"price\":1}", has_subscription: 1 },
  crowd_airports: { id: 1, name: "众筹", url: "https://x", summary: "s", share: "1/2", author: "a", author_id: "3", target: 100, status: "open", created_at: "2026-10-01T00:00:00.000000Z", updated_at: "2026-10-02T00:00:00.000000Z", period: "2026-12", total_price: 12.5, details: "d", group_id: null, joined: 2 },
  package_votes: { pkg: "com.example.应用", yes_votes: 3, no_votes: 1, unknown_votes: 0, total_votes: 4 },
  description_fixes: { id: 9, pkg: "com.a", body: "b", note: "n", author: "a", author_id: "4", applied: false, agrees: 1, disagrees: 2, created_at: "2026-09-01T00:00:00.000000Z", updated_at: "2026-09-02T00:00:00.000000Z" },
  level_fixes: { id: 11, pkg: "com.b", removal: "replaceable", impact: "", system_app: null, notes_json: "[]", author: "a", author_id: "5", applied: true, applied_at: null, superseded_at: "2026-08-01T00:00:00.000000Z", created_at: "2026-07-01T00:00:00.000000Z", updated_at: "2026-07-02T00:00:00.000000Z", agrees: 0, disagrees: 0 },
  level_fix_ballots: { pkg: "com.c", dimension: "removal", choice: "unknown", votes: 9 },
  posts: { id: 3, title: "t", body: "b", author: "a", author_id: "6", pinned: true, locked: false, category: "chat", tags_json: "[\"x\"]", created_at: "2026-06-01T00:00:00.000000Z", updated_at: "2026-06-02T00:00:00.000000Z", comments: 1, likes: 2 },
  post_comments: { id: 4, post_id: 3, body: "c", author: "a", author_id: "7", reply_to_id: null, reply_to_author: "", created_at: "2026-05-01T00:00:00.000000Z" },
  post_boosts: { id: 5, post_id: 3, body: "顶", author: "a", author_id: "8", created_at: "2026-05-02T00:00:00.000000Z" },
  comment_likes: { comment_id: "9001", voter: "10002", created_at: "2026-12-10T00:00:00.000000Z" },
  plan_votes: { plan_id: "56", voter: "10002", created_at: "2026-12-10T00:00:00.000000Z" },
  follows: { follower: "10003", followee: "10002", created_at: "2026-12-10T00:00:00.000000Z" },
  sponsor_entries: { id: 6, owner: "10003", name: "", amount_yuan: 10, amount_exact: 10.5, token_count: 2, kind: "money", anonymous: true, created_at: "2026-04-01T00:00:00.000000Z" },
  package_additions: { id: 12, pkg: "com.d", name: "n", removal: "r", notes: "", author: "a", author_id: "9", applied: false, published: true, applied_at: null, published_at: "2026-03-01T00:00:00.000000Z", agrees: 1, disagrees: 1, created_at: "2026-03-01T00:00:00.000000Z", updated_at: "2026-03-02T00:00:00.000000Z" },
  package_scores: { pkg: "com.example.应用", uninstalls: 40, small_batch: true, verdict: "safe", updated_at: "2026-03-02T00:00:00.000000Z", main_rom: "coloros" },
  package_scores_rom: { rom: "coloros", rom_version: 17, pkg: "com.example.应用", uninstalls: 40, small_batch: true, verdict: "safe", updated_at: "2026-03-02T00:00:00.000000Z" },
};

const domainOf = (name) => {
  const found = DOMAINS.find((candidate) => candidate.domain === name);
  if (!found) throw new Error(`no such domain: ${name}`);
  return found;
};

// package_scores / package_scores_rom 的源是 D1 本地聚合（不再是 Supabase `sourceSql`），
// FakeD1 按这条 SQL 精确认域。
const LOCAL_DOMAINS = new Map(
  DOMAINS.filter((domain) => domain.source === "d1").map((domain) => [
    domain.localSql.replace(/\s+/g, " ").trim(),
    domain.domain,
  ]),
);

// ---------------------------------------------------------------------------------------------
// FakeD1：协议级替身。认得出本模块会发的四类语句：整表 select、count(*)、upsert、delete、
// 以及清单 upsert。行存在内存里，所以 count(*) 读的是"写完之后"的真实条数。
// ---------------------------------------------------------------------------------------------

const SELECT_ALL = /^SELECT (.+) FROM (\w+)$/;
const COUNT_ALL = /^SELECT count\(\*\) AS n FROM (\w+)$/;
const MAX_LOADED = /^SELECT max\(loaded_at\) AS at FROM snapshot_metadata$/;
const MANIFEST_WRITE = /^INSERT INTO snapshot_metadata/;
const TABLE_WRITE = /^INSERT INTO (\w+) \(/;
const TABLE_DELETE = /^DELETE FROM (\w+) WHERE/;

function fakeD1(seed = {}, options = {}) {
  const tables = new Map(DOMAINS.map((domain) => [domain.table, (seed[domain.domain] ?? []).map((row) => ({ ...row }))]));
  const manifest = new Map();
  const writes = [];

  const rowsOf = (table) => {
    if (!tables.has(table)) tables.set(table, []);
    return tables.get(table);
  };

  const handle = (sql, args) => {
    const compact = sql.replace(/\s+/g, " ").trim();

    // 本地聚合源（package_scores / package_scores_rom）：真实环境是 D1 上的 SQL，
    // 这里按 localSql 认域，直接给出已聚合好的源行。
    const localDomain = LOCAL_DOMAINS.get(compact);
    if (localDomain) {
      if (options.localRows?.[localDomain]) return options.localRows[localDomain].map((row) => ({ ...row }));
      if (options.localPackageScores !== undefined) {
        return options.localPackageScores.map((row) => ({ ...row }));
      }
      return [{ ...FIXTURES[localDomain] }];
    }

    const counted = compact.match(COUNT_ALL);
    if (counted) return [{ n: rowsOf(counted[1]).length + (options.countOffset?.[counted[1]] ?? 0) }];

    if (MAX_LOADED.test(compact)) {
      const stamps = [...manifest.values()].map((row) => row.loaded_at).sort();
      return [{ at: stamps.length > 0 ? stamps.at(-1) : null }];
    }

    const selected = compact.match(SELECT_ALL);
    if (selected) return rowsOf(selected[2]).map((row) => ({ ...row }));

    if (MANIFEST_WRITE.test(compact)) {
      const [domain, generation, rowCount, sourceUpdatedAt, loadedAt] = args;
      manifest.set(domain, { domain, generation, row_count: rowCount, source_updated_at: sourceUpdatedAt, loaded_at: loadedAt });
      writes.push({ kind: "manifest", domain, rows: [args] });
      return [];
    }

    const inserted = compact.match(TABLE_WRITE);
    if (inserted) {
      const table = inserted[1];
      const domain = DOMAINS.find((candidate) => candidate.table === table);
      const columns = compact.slice(compact.indexOf("(") + 1, compact.indexOf(")")).split(",").map((name) => name.trim());
      const records = [];
      for (let i = 0; i < args.length; i += columns.length) {
        records.push(Object.fromEntries(columns.map((column, index) => [column, args[i + index]])));
      }
      const live = rowsOf(table);
      for (const record of records) {
        if (options.dropWrites?.has(table)) continue;
        const key = domain.key.map((column) => String(record[column])).join("\u0000");
        const index = live.findIndex((row) => domain.key.map((column) => String(row[column])).join("\u0000") === key);
        if (index >= 0) live[index] = record;
        else live.push(record);
      }
      writes.push({ kind: "upsert", table, rows: records });
      return [];
    }

    const deleted = compact.match(TABLE_DELETE);
    if (deleted) {
      const table = deleted[1];
      const domain = DOMAINS.find((candidate) => candidate.table === table);
      const keyLength = domain.key.length;
      const keys = new Set();
      for (let i = 0; i < args.length; i += keyLength) {
        keys.add(args.slice(i, i + keyLength).map(String).join("\u0000"));
      }
      tables.set(table, rowsOf(table).filter((row) => !keys.has(domain.key.map((column) => String(row[column])).join("\u0000"))));
      writes.push({ kind: "delete", table, rows: args });
      return [];
    }

    throw new Error(`fakeD1: unrecognised statement: ${compact.slice(0, 120)}`);
  };

  return {
    tables,
    manifest,
    writes,
    prepare(sql) {
      const statement = {
        sql,
        args: [],
        bind(...args) {
          statement.args = args;
          return statement;
        },
        async all() {
          return { results: handle(sql, statement.args) };
        },
        async run() {
          return { results: handle(sql, statement.args), success: true };
        },
        async first() {
          return handle(sql, statement.args)[0] ?? null;
        },
      };
      return statement;
    },
  };
}

// ---------------------------------------------------------------------------------------------
// FakeSupabase：按 sourceSql 精确认域（不认错域，也不靠关键字猜）。
// ---------------------------------------------------------------------------------------------

function fakeSupabase(overrides = {}) {
  const calls = [];
  const bySql = new Map(DOMAINS.filter((domain) => domain.sourceSql).map((domain) => [domain.sourceSql, domain.domain]));
  const impl = async (url, init) => {
    const { query } = JSON.parse(init.body);
    const domain = bySql.get(query);
    if (!domain) throw new Error("fakeSupabase: unexpected query");
    calls.push({ url: String(url), domain, authorization: init.headers.Authorization });
    const override = overrides[domain];
    if (override?.error) throw override.error;
    if (override?.status) return new Response(JSON.stringify({ message: "upstream failed" }), { status: override.status });
    return new Response(JSON.stringify(override?.rows ?? [FIXTURES[domain]]), { status: 200 });
  };
  return { impl, calls };
}

function envWith(db) {
  return { SUPABASE_ACCESS_TOKEN: TOKEN, DB: db };
}

// ---------------------------------------------------------------------------------------------

describe("snapshot refresh in the Worker", () => {
  it("正常一轮：18 个域都写进去，然后才推进 loaded_at", async () => {
    const db = fakeD1();
    const source = fakeSupabase();
    const result = await refreshSnapshots(envWith(db), { fetchImpl: source.impl });

    expect(result.ok, JSON.stringify(result)).toBe(true);
    expect(result.failed).toBe(0);
    expect(result.domains).toHaveLength(18);
    expect(result.generation).toMatch(/^sync-\d{8}T\d{6}Z$/);
    expect(result.loadedAt).toMatch(/^\d{4}-\d{2}-\d{2}T\d{2}:\d{2}:\d{2}\.\d{3}Z$/);

    for (const entry of result.domains) {
      expect(entry.ok, `${entry.domain}: ${entry.error}`).toBe(true);
      expect(entry.inserted, `${entry.domain} inserted`).toBe(1);
      expect(entry.updated, `${entry.domain} updated`).toBe(0);
      expect(entry.deleted, `${entry.domain} deleted`).toBe(0);
      expect(entry.finalCount, `${entry.domain} finalCount`).toBe(1);
      expect(entry.durationMs).toBeGreaterThanOrEqual(0);
    }

    // 清单：17 行，且只有这一处写入 loaded_at
    expect(db.manifest.size).toBe(18);
    for (const domain of DOMAINS) {
      const meta = db.manifest.get(domain.domain);
      expect(meta, `${domain.domain} 缺清单行`).toBeTruthy();
      expect(meta.loaded_at).toBe(result.loadedAt);
      expect(meta.row_count).toBe(1);
      expect(meta.generation).toBe(result.generation);
      expect(db.tables.get(domain.table)).toHaveLength(1);
      // 分页键必须是 128 位数字串，消费端按它做 keyset 分页
      expect(db.tables.get(domain.table)[0].source_id_order).toMatch(/^\d{128}$/);
    }

    // token 只在请求头里，绝不能出现在摘要里
    expect(source.calls.every((call) => call.authorization === `Bearer ${TOKEN}`)).toBe(true);
    expect(JSON.stringify(result)).not.toContain(TOKEN);
  });

  it("源某域 0 行而 D1 有行：该域失败、不删投影、整轮不写、loaded_at 不动", async () => {
    const posts = domainOf("posts");
    const existing = posts.map(FIXTURES.posts);
    const db = fakeD1({ posts: [existing] });
    const source = fakeSupabase({ posts: { rows: [] } });

    const result = await refreshSnapshots(envWith(db), { fetchImpl: source.impl });

    expect(result.ok).toBe(false);
    const entry = result.domains.find((candidate) => candidate.domain === "posts");
    expect(entry, "posts 应该有记录").toBeTruthy();
    expect(entry.ok).toBe(false);
    expect(entry.error).toMatch(/源返回 0 行/);
    expect(entry.fallback).toBe(false);
    // 其它域都不许写：规划阶段就整轮作废
    expect(db.manifest.size).toBe(0);
    expect(db.writes).toEqual([]);
    expect(db.tables.get(posts.table)).toHaveLength(1);
    expect(result.loadedAt).toBeNull();
  });

  it("源全空且 D1 也空：正常跑完，各域 0 行、清单 row_count=0", async () => {
    const overrides = Object.fromEntries(
      DOMAINS.filter((domain) => domain.source !== "d1").map((domain) => [domain.domain, { rows: [] }]),
    );
    const db = fakeD1({}, { localPackageScores: [] });
    const source = fakeSupabase(overrides);

    const result = await refreshSnapshots(envWith(db), { fetchImpl: source.impl });

    expect(result.ok, JSON.stringify(result)).toBe(true);
    expect(result.failed).toBe(0);
    for (const domain of DOMAINS) {
      expect(db.tables.get(domain.table), domain.domain).toHaveLength(0);
      expect(db.manifest.get(domain.domain).row_count, domain.domain).toBe(0);
    }
    expect(result.loadedAt).toMatch(/^\d{4}-\d{2}-\d{2}T/);
  });

  it("显式白名单允许该域空源清空", async () => {
    const posts = domainOf("posts");
    const existing = posts.map(FIXTURES.posts);
    const db = fakeD1({ posts: [existing] });
    const source = fakeSupabase({ posts: { rows: [] } });

    const result = await refreshSnapshots(
      { ...envWith(db), SNAPSHOT_REFRESH_ALLOW_EMPTY: "posts" },
      { fetchImpl: source.impl },
    );

    expect(result.ok, JSON.stringify(result)).toBe(true);
    const entry = result.domains.find((candidate) => candidate.domain === "posts");
    expect(entry).toMatchObject({ ok: true, sourceCount: 0, deleted: 1, finalCount: 0 });
    expect(db.tables.get(posts.table)).toHaveLength(0);
    expect(db.manifest.get("posts").row_count).toBe(0);
  });

  it("冻结开关：整轮跳过，不读源、不写 D1、清单不动", async () => {
    const existing = domainOf("posts").map(FIXTURES.posts);
    const db = fakeD1({ posts: [existing] });
    const source = fakeSupabase();

    const result = await refreshSnapshots(
      { ...envWith(db), SNAPSHOT_REFRESH_FREEZE: "1" },
      { fetchImpl: source.impl },
    );

    expect(result.skipped).toBe(true);
    expect(result.reason).toBe("frozen");
    expect(result.ok).toBe(false);
    expect(source.calls).toEqual([]);
    expect(db.writes).toEqual([]);
    expect(db.manifest.size).toBe(0);
    expect(db.tables.get("posts_snapshot")).toHaveLength(1);
  });

  it("正常更新与幽灵行删除：已有行被更新，源里消失的行被删掉", async () => {
    const posts = domainOf("posts");
    const existing = posts.map(FIXTURES.posts);
    const ghost = { ...existing, id: 999, source_id_order: "9".padStart(128, "0"), title: "ghost" };
    const db = fakeD1({ posts: [existing, ghost] });
    const source = fakeSupabase({ posts: { rows: [{ ...FIXTURES.posts, title: "新标题" }] } });

    const result = await refreshSnapshots(envWith(db), { fetchImpl: source.impl });

    expect(result.ok, JSON.stringify(result)).toBe(true);
    const entry = result.domains.find((candidate) => candidate.domain === "posts");
    expect(entry).toMatchObject({ ok: true, sourceCount: 1, inserted: 0, updated: 1, deleted: 1, finalCount: 1 });
    const rows = db.tables.get(posts.table);
    expect(rows).toHaveLength(1);
    expect(rows[0].title).toBe("新标题");
    expect(db.manifest.get("posts").row_count).toBe(1);
  });

  it("显式关闭 fallback（SNAPSHOT_REFRESH_STALE_FALLBACK=0）：源 500 整轮失败，一个字节都不写", async () => {
    const db = fakeD1();
    const source = fakeSupabase({ plans: { status: 500 } });

    const result = await refreshSnapshots(
      { ...envWith(db), SNAPSHOT_REFRESH_STALE_FALLBACK: "0" },
      { fetchImpl: source.impl },
    );

    expect(result.ok).toBe(false);
    expect(result.failed).toBe(1);
    const entry = result.domains.find((candidate) => candidate.domain === "plans");
    expect(entry.ok).toBe(false);
    expect(entry.error).toMatch(/HTTP 500/);
    expect(entry.fallback).toBe(false);
    expect(db.manifest.size).toBe(0);
    expect(db.writes).toEqual([]);
    expect(result.loadedAt).toBeNull();
    // 域级失败走 domains，不是兜底异常
    expect(result.error).toBeNull();
  });

  it("18 个域都被尝试，顺序与 DOMAINS 一致", async () => {
    const db = fakeD1();
    const source = fakeSupabase();
    const result = await refreshSnapshots(envWith(db), { fetchImpl: source.impl });
    const remoteDomains = DOMAINS.filter((domain) => domain.source !== "d1");

    expect(source.calls).toHaveLength(16);
    expect(source.calls.map((call) => call.domain)).toEqual(remoteDomains.map((domain) => domain.domain));
    expect(source.calls.some((call) => call.domain === "package_scores")).toBe(false);
    expect(source.calls.some((call) => call.domain === "package_scores_rom")).toBe(false);
    expect(result.domains.map((entry) => entry.domain)).toEqual(DOMAINS.map((domain) => domain.domain));
  });

  it("package_scores / package_scores_rom 只从 D1 本地源读取，不请求 Supabase", async () => {
    const db = fakeD1();
    const source = fakeSupabase();
    const result = await refreshSnapshots(envWith(db), { fetchImpl: source.impl });

    expect(result.ok, JSON.stringify(result)).toBe(true);
    const entry = result.domains.find((candidate) => candidate.domain === "package_scores");
    expect(entry).toMatchObject({ ok: true, sourceCount: 1, inserted: 1 });
    const romEntry = result.domains.find((candidate) => candidate.domain === "package_scores_rom");
    expect(romEntry).toMatchObject({ ok: true, sourceCount: 1, inserted: 1 });
    expect(source.calls.map((call) => call.domain)).not.toContain("package_scores");
    expect(source.calls.map((call) => call.domain)).not.toContain("package_scores_rom");
    expect(domainOf("package_scores").source).toBe("d1");
    expect(domainOf("package_scores").sourceSql).toBeUndefined();
    expect(domainOf("package_scores").localSql).toContain("telemetry_events");
    expect(domainOf("package_scores_rom").source).toBe("d1");
    expect(domainOf("package_scores_rom").sourceSql).toBeUndefined();
    expect(domainOf("package_scores_rom").localSql).toContain("telemetry_events");
  });

  it("D1 行数与源对不上：失败且不发清单", async () => {
    const db = fakeD1({}, { dropWrites: new Set(["posts_snapshot"]) });
    const source = fakeSupabase();

    const result = await refreshSnapshots(envWith(db), { fetchImpl: source.impl });

    expect(result.ok).toBe(false);
    const entry = result.domains.find((candidate) => candidate.domain === "posts");
    expect(entry.ok).toBe(false);
    expect(entry.error).toMatch(/不自洽/);
    expect(db.manifest.size).toBe(0);
    expect(result.loadedAt).toBeNull();
  });

  it("第二轮同样的源：全部 unchanged，清单时间前移", async () => {
    const db = fakeD1();
    const first = await refreshSnapshots(envWith(db), { fetchImpl: fakeSupabase().impl });
    expect(first.ok).toBe(true);

    const second = await refreshSnapshots(envWith(db), { fetchImpl: fakeSupabase().impl });
    expect(second.ok).toBe(true);
    for (const entry of second.domains) {
      expect(entry.inserted, `${entry.domain} 不该再插`).toBe(0);
      expect(entry.updated, `${entry.domain} 不该判成变更（生成号不参与比较）`).toBe(0);
      expect(entry.unchanged, `${entry.domain} 应记 unchanged`).toBe(1);
    }
    expect(db.manifest.get("plans").loaded_at).toBe(second.loadedAt);
  });

  it("没配 token / 没 D1 就直接说没配，不打网络", async () => {
    const source = fakeSupabase();
    const result = await refreshSnapshots({ DB: fakeD1() }, { fetchImpl: source.impl });

    expect(result.skipped).toBe(true);
    expect(result.reason).toBe("not_configured");
    expect(source.calls).toEqual([]);
  });

  it("最短间隔未到就整轮跳过", async () => {
    const db = fakeD1();
    const done = await refreshSnapshots(envWith(db), { fetchImpl: fakeSupabase().impl });
    expect(done.ok).toBe(true);

    const source = fakeSupabase();
    const again = await refreshSnapshots(envWith(db), { fetchImpl: source.impl, minIntervalSeconds: 900 });
    expect(again.skipped).toBe(true);
    expect(again.reason).toBe("interval_guard");
    expect(source.calls).toEqual([]);
  });

  it("最短间隔也可以只配 var，不传 options", async () => {
    const db = fakeD1();
    const done = await refreshSnapshots(envWith(db), { fetchImpl: fakeSupabase().impl });
    expect(done.ok).toBe(true);

    const source = fakeSupabase();
    const again = await refreshSnapshots(
      { ...envWith(db), SNAPSHOT_REFRESH_MIN_INTERVAL_SECONDS: "900" },
      { fetchImpl: source.impl },
    );
    expect(again.skipped).toBe(true);
    expect(again.reason).toBe("interval_guard");
    expect(source.calls).toEqual([]);
  });

  it("默认失败降级：单域源失败时保留该域 D1 行、推进 manifest，其他域正常更新", async () => {
    const posts = domainOf("posts");
    const existing = posts.map(FIXTURES.posts);
    const db = fakeD1({ posts: [existing] });
    const source = fakeSupabase({ posts: { status: 503 } });

    const result = await refreshSnapshots(envWith(db), { fetchImpl: source.impl });

    expect(result.ok, JSON.stringify(result)).toBe(true);
    expect(result.failed).toBe(0);
    expect(result.staleFallback).toBe("on-failure");
    const entry = result.domains.find((candidate) => candidate.domain === "posts");
    expect(entry).toMatchObject({
      ok: true,
      fallback: true,
      source: "d1-frozen",
      sourceCount: 1,
      inserted: 0,
      updated: 0,
      deleted: 0,
      unchanged: 1,
      finalCount: 1,
    });
    expect(entry.error).toBeNull();
    expect(entry.fallbackReason).toMatch(/HTTP 503/);
    expect(result.fallbackDomains).toEqual([
      { domain: "posts", reason: expect.stringMatching(/HTTP 503/) },
    ]);

    // 该域的 D1 行原样保留：没有 upsert / delete，也没有重写生成号。
    expect(db.tables.get(posts.table)).toEqual([existing]);
    expect(db.writes.filter((write) => write.table === posts.table)).toEqual([]);

    // 清单仍推进，该域 row_count 与 D1 一致。
    expect(db.manifest.size).toBe(18);
    expect(db.manifest.get("posts")).toMatchObject({
      row_count: 1,
      loaded_at: result.loadedAt,
      generation: result.generation,
    });

    // 其他域照常从源更新。
    const plansEntry = result.domains.find((candidate) => candidate.domain === "plans");
    expect(plansEntry).toMatchObject({ ok: true, fallback: false, source: "supabase", sourceCount: 1, inserted: 1 });
    expect(db.manifest.get("plans").row_count).toBe(1);
  });

  it("网络错误同样触发单域失败降级", async () => {
    const recommendations = domainOf("recommendations");
    const existing = recommendations.map(FIXTURES.recommendations);
    const db = fakeD1({ recommendations: [existing] });
    const source = fakeSupabase({ recommendations: { error: new TypeError("network down") } });

    const result = await refreshSnapshots(envWith(db), { fetchImpl: source.impl });

    expect(result.ok, JSON.stringify(result)).toBe(true);
    const entry = result.domains.find((candidate) => candidate.domain === "recommendations");
    expect(entry).toMatchObject({ ok: true, fallback: true, sourceCount: 1, unchanged: 1, finalCount: 1 });
    expect(entry.fallbackReason).toMatch(/network down/);
    expect(db.tables.get(recommendations.table)).toEqual([existing]);
    expect(db.manifest.get("recommendations").row_count).toBe(1);
  });

  it("源恢复后继续正常更新（降级不是粘性状态）", async () => {
    const posts = domainOf("posts");
    const existing = posts.map(FIXTURES.posts);
    const db = fakeD1({ posts: [existing] });

    const first = await refreshSnapshots(envWith(db), {
      fetchImpl: fakeSupabase({ posts: { status: 500 } }).impl,
    });
    expect(first.ok, JSON.stringify(first)).toBe(true);
    expect(first.domains.find((candidate) => candidate.domain === "posts").fallback).toBe(true);

    const second = await refreshSnapshots(envWith(db), {
      fetchImpl: fakeSupabase({ posts: { rows: [{ ...FIXTURES.posts, title: "恢复后的标题" }] } }).impl,
    });
    expect(second.ok, JSON.stringify(second)).toBe(true);
    const entry = second.domains.find((candidate) => candidate.domain === "posts");
    expect(entry).toMatchObject({
      ok: true,
      fallback: false,
      source: "supabase",
      sourceCount: 1,
      inserted: 0,
      updated: 1,
      finalCount: 1,
    });
    expect(entry.fallbackReason).toBeNull();
    expect(db.tables.get(posts.table)[0].title).toBe("恢复后的标题");
    expect(db.manifest.get("posts").row_count).toBe(1);
    expect(db.manifest.get("posts").generation).toBe(second.generation);
    expect(db.manifest.get("posts").loaded_at).toBe(second.loadedAt);
    expect(second.fallbackDomains).toEqual([]);
  });

  it("local 模式：不请求 Supabase（无 token 也可），保留全部 D1 行并推进 manifest", async () => {
    const db = fakeD1();
    const seed = await refreshSnapshots(envWith(db), { fetchImpl: fakeSupabase().impl });
    expect(seed.ok).toBe(true);
    const before = new Map(DOMAINS.map((domain) => [domain.table, JSON.stringify(db.tables.get(domain.table))]));
    const writesBefore = db.writes.length;

    const source = fakeSupabase();
    const result = await refreshSnapshots(
      { DB: db, SNAPSHOT_SOURCE_MODE: "local" },
      { fetchImpl: source.impl },
    );

    expect(result.ok, JSON.stringify(result)).toBe(true);
    expect(result.sourceMode).toBe("local");
    expect(source.calls).toEqual([]);
    for (const domain of DOMAINS) {
      const entry = result.domains.find((candidate) => candidate.domain === domain.domain);
      if (domain.source === "d1") {
        // package_scores / package_scores_rom 的本地聚合源逻辑保持不变。
        expect(entry.fallback, domain.domain).toBe(false);
        expect(entry.source, domain.domain).toBe("d1");
      } else {
        expect(entry, domain.domain).toMatchObject({
          ok: true,
          fallback: true,
          source: "d1-frozen",
          inserted: 0,
          updated: 0,
          deleted: 0,
          unchanged: 1,
        });
        expect(entry.fallbackReason, domain.domain).toMatch(/source_mode=local/);
      }
      expect(JSON.stringify(db.tables.get(domain.table)), domain.domain).toBe(before.get(domain.table));
      expect(db.manifest.get(domain.domain).loaded_at, domain.domain).toBe(result.loadedAt);
      expect(db.manifest.get(domain.domain).generation, domain.domain).toBe(result.generation);
    }
    const localWrites = db.writes.slice(writesBefore);
    expect(localWrites.filter((write) => write.kind === "manifest")).toHaveLength(18);
    expect(localWrites.filter((write) => write.kind !== "manifest")).toEqual([]);
  });

  it("SNAPSHOT_REFRESH_STALE_FALLBACK=1：强制本地冻结，同样不请求 Supabase", async () => {
    const db = fakeD1();
    const seed = await refreshSnapshots(envWith(db), { fetchImpl: fakeSupabase().impl });
    expect(seed.ok).toBe(true);

    const source = fakeSupabase();
    const result = await refreshSnapshots(
      { ...envWith(db), SNAPSHOT_REFRESH_STALE_FALLBACK: "1" },
      { fetchImpl: source.impl },
    );

    expect(result.ok, JSON.stringify(result)).toBe(true);
    expect(result.sourceMode).toBe("local");
    expect(result.staleFallback).toBe("force");
    expect(source.calls).toEqual([]);
    const entry = result.domains.find((candidate) => candidate.domain === "posts");
    expect(entry).toMatchObject({ ok: true, fallback: true, inserted: 0, updated: 0, deleted: 0 });
    expect(entry.fallbackReason).toMatch(/stale_fallback=force/);
    expect(result.fallbackDomains).toHaveLength(16);
  });
});

