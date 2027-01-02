// D1 维护控制流：规划、保留内容、评分变更、计数校验与清单提交。

import { afterEach, describe, expect, it, vi } from "vitest";

import { DOMAINS } from "./snapshot-domains.js";
import { refreshSnapshots } from "./snapshot-refresh.js";

// 每个域一条合法行；原有内容先映射为已存在的 D1 行。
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

// package_scores / package_scores_rom 来自 D1 本地聚合，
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
  const reads = [];

  const rowsOf = (table) => {
    if (!tables.has(table)) tables.set(table, []);
    return tables.get(table);
  };

  const handle = (sql, args) => {
    const compact = sql.replace(/\s+/g, " ").trim();
    reads.push(compact);

    // 本地聚合源（package_scores / package_scores_rom）：真实环境是 D1 上的 SQL，
    // 这里按 localSql 认域，直接给出已聚合好的源行。
    const localDomain = LOCAL_DOMAINS.get(compact);
    if (localDomain) {
      if (options.localErrors?.[localDomain]) throw options.localErrors[localDomain];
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
      if (options.failWrites?.has(table)) throw new Error("D1 write rejected");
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
    reads,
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
function seedContent() {
  return Object.fromEntries(
    DOMAINS.filter((domain) => domain.source !== "d1")
      .map((domain) => [domain.domain, [{ ...domain.map(FIXTURES[domain.domain]), snapshot_generation: "historical" }]]),
  );
}

const envWith = (DB) => ({ DB });
const entryOf = (result, name) => result.domains.find((entry) => entry.domain === name);

afterEach(() => {
  vi.restoreAllMocks();
  vi.unstubAllGlobals();
});

describe("D1 snapshot maintenance", () => {
  it("保留 16 个内容域，刷新两个评分域，全部校验后才推进清单", async () => {
    const seed = seedContent();
    const db = fakeD1(seed);
    const result = await refreshSnapshots(envWith(db));

    expect(result.ok, JSON.stringify(result)).toBe(true);
    expect(result.failed).toBe(0);
    expect(result.domains).toHaveLength(18);
    expect(result.generation).toMatch(/^sync-\d{8}T\d{6}Z$/);
    expect(result.loadedAt).toMatch(/^\d{4}-\d{2}-\d{2}T\d{2}:\d{2}:\d{2}\.\d{3}Z$/);
    expect(result.preservedDomains).toHaveLength(16);
    expect(db.manifest.size).toBe(18);
    for (const domain of DOMAINS) {
      const aggregate = domain.source === "d1";
      const entry = entryOf(result, domain.domain);
      expect(entry, domain.domain).toMatchObject({
        ok: true, inserted: aggregate ? 1 : 0, updated: 0, deleted: 0, finalCount: 1,
        preserved: !aggregate, source: aggregate ? "d1-aggregate" : "d1-preserved",
      });
      expect(db.manifest.get(domain.domain)).toMatchObject({
        row_count: 1, loaded_at: result.loadedAt, generation: result.generation,
      });
      expect(db.tables.get(domain.table)[0].source_id_order).toMatch(/^\d{128}$/);
      if (!aggregate) expect(db.tables.get(domain.table)).toEqual(seed[domain.domain]);
    }
    const firstManifest = db.writes.findIndex((write) => write.kind === "manifest");
    expect(db.writes.slice(firstManifest).every((write) => write.kind === "manifest")).toBe(true);
  });

  it("只有 D1 binding 即可运行，完全不发外部网络请求", async () => {
    const network = vi.fn(() => { throw new Error("unexpected network"); });
    vi.stubGlobal("fetch", network);
    const result = await refreshSnapshots({ DB: fakeD1(seedContent()) });

    expect(result.ok, JSON.stringify(result)).toBe(true);
    expect(result.source).toBe("d1");
    expect(network).not.toHaveBeenCalled();
    for (const domain of DOMAINS) expect(domain.sourceSql).toBeUndefined();
  });

  it("内容快照的原始字段、分页键和生成号保持原样", async () => {
    const row = {
      ...domainOf("posts").map(FIXTURES.posts), id: "legacy:3", source_id_order: "8".repeat(128),
      snapshot_generation: "original-generation",
    };
    const db = fakeD1({ posts: [row] });
    const result = await refreshSnapshots(envWith(db));

    expect(result.ok).toBe(true);
    expect(db.tables.get("posts_snapshot")).toEqual([row]);
    expect(db.writes.filter((write) => write.table === "posts_snapshot")).toEqual([]);
    expect(entryOf(result, "posts")).toMatchObject({ unchanged: 1, inserted: 0, updated: 0, deleted: 0 });
  });

  it("评分空源且 D1 有行时整轮失败，内容和清单都不写", async () => {
    const scores = domainOf("package_scores");
    const existing = scores.map(FIXTURES.package_scores);
    const db = fakeD1({ package_scores: [existing] }, { localRows: { package_scores: [] } });
    const result = await refreshSnapshots(envWith(db));

    expect(result.ok).toBe(false);
    expect(entryOf(result, "package_scores").error).toMatch(/源返回 0 行/);
    expect(db.tables.get(scores.table)).toEqual([existing]);
    expect(db.writes).toEqual([]);
    expect(db.manifest.size).toBe(0);
    expect(result.loadedAt).toBeNull();
  });

  it("全部域空时可以正常维护，清单计数为零", async () => {
    const db = fakeD1({}, { localPackageScores: [] });
    const result = await refreshSnapshots(envWith(db));

    expect(result.ok).toBe(true);
    for (const domain of DOMAINS) {
      expect(db.tables.get(domain.table)).toEqual([]);
      expect(db.manifest.get(domain.domain).row_count).toBe(0);
    }
  });

  it("显式白名单允许合法清空评分域", async () => {
    const scores = domainOf("package_scores");
    const db = fakeD1({ package_scores: [scores.map(FIXTURES.package_scores)] }, { localRows: { package_scores: [] } });
    const result = await refreshSnapshots({ ...envWith(db), SNAPSHOT_REFRESH_ALLOW_EMPTY: "package_scores" });

    expect(result.ok, JSON.stringify(result)).toBe(true);
    expect(entryOf(result, "package_scores")).toMatchObject({ sourceCount: 0, deleted: 1, finalCount: 0 });
    expect(db.tables.get(scores.table)).toEqual([]);
    expect(db.manifest.get("package_scores").row_count).toBe(0);
  });

  it("冻结开关跳过所有读取与写入", async () => {
    const db = fakeD1(seedContent());
    const result = await refreshSnapshots({ ...envWith(db), SNAPSHOT_REFRESH_FREEZE: "1" });

    expect(result).toMatchObject({ ok: false, skipped: true, reason: "frozen", loadedAt: null });
    expect(db.reads).toEqual([]);
    expect(db.writes).toEqual([]);
  });

  it("评分正常更新并删除聚合里消失的行，已有分页键不变", async () => {
    const scores = domainOf("package_scores");
    const existing = { ...scores.map(FIXTURES.package_scores), source_id_order: "7".repeat(128) };
    const ghost = { ...existing, pkg: "com.ghost", source_id_order: "9".repeat(128) };
    const db = fakeD1({ package_scores: [existing, ghost] }, {
      localRows: { package_scores: [{ ...FIXTURES.package_scores, uninstalls: 99 }] },
    });
    const result = await refreshSnapshots(envWith(db));

    expect(result.ok, JSON.stringify(result)).toBe(true);
    expect(entryOf(result, "package_scores")).toMatchObject({ inserted: 0, updated: 1, deleted: 1, finalCount: 1 });
    expect(db.tables.get(scores.table)).toMatchObject([{ pkg: existing.pkg, uninstalls: 99, source_id_order: existing.source_id_order }]);
  });

  it("聚合查询失败时继续收集其他域状态，整轮不写", async () => {
    const db = fakeD1(seedContent(), { localErrors: { package_scores: new Error("aggregation unavailable") } });
    const result = await refreshSnapshots(envWith(db));

    expect(result.ok).toBe(false);
    expect(result.failed).toBe(1);
    expect(result.domains.map((entry) => entry.domain)).toEqual(DOMAINS.map((domain) => domain.domain));
    expect(entryOf(result, "package_scores").error).toBe("aggregation unavailable");
    expect(entryOf(result, "package_scores_rom").ok).toBe(true);
    expect(db.writes).toEqual([]);
    expect(result.error).toBeNull();
  });

  it("写入后计数不匹配时不发布清单", async () => {
    const db = fakeD1({}, { dropWrites: new Set(["package_scores_snapshot"]) });
    const result = await refreshSnapshots(envWith(db));

    expect(result.ok).toBe(false);
    expect(entryOf(result, "package_scores").error).toMatch(/不自洽/);
    expect(db.manifest.size).toBe(0);
    expect(result.loadedAt).toBeNull();
  });

  it("D1 写失败时记录域错误并停止发布清单", async () => {
    const db = fakeD1({}, { failWrites: new Set(["package_scores_snapshot"]) });
    const result = await refreshSnapshots(envWith(db));

    expect(result.ok).toBe(false);
    expect(entryOf(result, "package_scores").error).toMatch(/D1 write rejected/);
    expect(db.manifest.size).toBe(0);
    expect(result.loadedAt).toBeNull();
  });

  it("第二轮相同数据全部 unchanged，只写清单", async () => {
    const db = fakeD1(seedContent());
    expect((await refreshSnapshots(envWith(db))).ok).toBe(true);
    const writesBefore = db.writes.length;
    const result = await refreshSnapshots(envWith(db));

    expect(result.ok).toBe(true);
    for (const entry of result.domains) expect(entry).toMatchObject({ inserted: 0, updated: 0, unchanged: 1, deleted: 0 });
    expect(db.writes.slice(writesBefore)).toHaveLength(18);
    expect(db.writes.slice(writesBefore).every((write) => write.kind === "manifest")).toBe(true);
  });

  it("缺少 D1 binding 时报告未配置", async () => {
    const result = await refreshSnapshots({});
    expect(result).toMatchObject({ skipped: true, reason: "not_configured" });
  });

  it("最短间隔守卫可通过 options 配置", async () => {
    const db = fakeD1();
    expect((await refreshSnapshots(envWith(db))).ok).toBe(true);
    const writesBefore = db.writes.length;
    const result = await refreshSnapshots(envWith(db), { minIntervalSeconds: 900 });

    expect(result).toMatchObject({ skipped: true, reason: "interval_guard" });
    expect(db.writes).toHaveLength(writesBefore);
  });

  it("最短间隔守卫可通过环境变量配置", async () => {
    const db = fakeD1();
    expect((await refreshSnapshots(envWith(db))).ok).toBe(true);
    const result = await refreshSnapshots({ ...envWith(db), SNAPSHOT_REFRESH_MIN_INTERVAL_SECONDS: "900" });
    expect(result).toMatchObject({ skipped: true, reason: "interval_guard" });
  });

  it("dry run 给出评分变更但不写内容或清单", async () => {
    const db = fakeD1(seedContent());
    const result = await refreshSnapshots(envWith(db), { dryRun: true });

    expect(result.ok).toBe(true);
    expect(result.dryRun).toBe(true);
    expect(entryOf(result, "package_scores")).toMatchObject({ inserted: 1, finalCount: 1, statements: 0 });
    expect(db.tables.get("package_scores_snapshot")).toEqual([]);
    expect(db.writes).toEqual([]);
    expect(db.manifest.size).toBe(0);
    expect(result.loadedAt).toBeNull();
  });

  it("整轮预算耗尽时不进入写入阶段", async () => {
    vi.spyOn(Date, "now").mockReturnValueOnce(0).mockReturnValue(1000);
    const db = fakeD1();
    const result = await refreshSnapshots(envWith(db), { budgetMs: 1 });

    expect(result.ok).toBe(false);
    expect(result.failed).toBe(18);
    expect(result.domains.every((entry) => entry.error === "budget_exhausted")).toBe(true);
    expect(db.writes).toEqual([]);
  });
});
