import { readdirSync, readFileSync } from "node:fs";
import { DatabaseSync } from "node:sqlite";
import { describe, expect, it } from "vitest";
import { hmacFingerprint } from "./identity.js";
import { leaderboardBody, readTitles } from "./title-read.js";

// 这个替身只验证「分支、参数绑定、返回形状」，不证明 SQL 本身 ——
// 原函数的判定口径、索引与那条 `min(cast(user_id AS INTEGER)) + 499` 由
// session-tasks/edge-title-read-probe.mjs 用真实 SQLite（node:sqlite）跑原文 SQL 验证。

const HMAC_SECRET = "fixture-identity-hmac-secret-at-least-32-chars";
const TOKEN = "0123456789abcdef0123456789abcdef";
const UNBOUND_TOKEN = "fedcba9876543210fedcba9876543210";
const USER = "1755300000000001";
const OTHER_USER = "10000";
const CEILING = "10499";

const EMPTY = Object.freeze({ sponsor: 0, plans: 0, comments: 0, targets: 0, staff: false });

class FakeTitlesD1 {
  /** activity: owner -> { sponsor, plans, comments, targets, staff, granted } */
  constructor({ activity = new Map(), fingerprints = new Map(), banned = [], ceiling = CEILING, principals = [], failCounts = false } = {}) {
    this.activity = activity;
    this.fingerprints = fingerprints;
    this.banned = new Set(banned);
    this.ceiling = ceiling;
    this.principals = principals;
    this.failCounts = failCounts;
    this.calls = [];
  }

  get sql() {
    return this.calls.map((call) => call.sql);
  }

  prepare(sql) {
    const db = this;
    let args = [];
    return {
      _sql: sql,
      bind(...values) {
        args = values;
        return this;
      },
      async first() {
        db.calls.push({ sql, args });
        if (sql.includes("LEFT JOIN identity_principal")) {
          const row = db.fingerprints.get(args[0]);
          if (!row || row.kind !== "token") return null;
          return { user_id: row.user_id, display_name: "" };
        }
        if (sql.includes("FROM identity_ban")) {
          return db.banned.has(args[0]) ? { user_id: args[0] } : null;
        }
        if (sql.includes("FROM title_read_cache")) {
          return db.ceiling === null ? null : { value: db.ceiling };
        }
        if (sql.includes("min(cast(user_id AS INTEGER))")) {
          const ids = db.principals.map((id) => Number(id));
          return { lo: ids.length > 0 ? Math.min(...ids) : null };
        }
        if (sql.includes("AS sponsor")) {
          if (db.failCounts) throw new Error("fixture counts failure");
          // 绑定顺序照 COUNTS_SQL：5 个 owner 系（sponsor/plans/comments/targets/staff）→ now →
          // founder 的 owner → ceiling。
          const [s1, p1, c1, t1, g1, now, f1, ceiling] = args;
          void c1; void t1;
          const owner = f1;
          const row = db.activity.get(owner) ?? EMPTY;
          return {
            sponsor: row.sponsor ?? 0,
            plans: row.plans ?? 0,
            comments: row.comments ?? 0,
            targets: row.targets ?? 0,
            staff: row.staff ? 1 : 0,
            // 元老：原文 `u.id <= min(v.id) + 499`；边界值来自缓存那一行（null = 没人算）。
            founder: ceiling !== null && Number.isFinite(Number(ceiling)) && Number(owner) <= Number(ceiling) ? 1 : 0,
            _binds: { s1, p1, g1, now, ceiling },
          };
        }
        return null;
      },
      async all() {
        db.calls.push({ sql, args });
        if (sql.includes("ORDER BY granted_at")) {
          const [owner] = args;
          const granted = db.activity.get(owner)?.granted;
          return { results: (granted ?? []).map((title) => ({ title })) };
        }
        return { results: [] };
      },
      async run() {
        db.calls.push({ sql, args });
        return { success: true, meta: { changes: 1 } };
      },
    };
  }

  async batch() {
    return [];
  }
}

const envOf = (db, overrides = {}) => ({ DB: db, IDENTITY_HMAC_SECRET: HMAC_SECRET, ...overrides });

async function fingerprintOf(token) {
  return hmacFingerprint(HMAC_SECRET, "token", token);
}

/** 绑好一个 token -> user 的替身（resolveIdentity 真跑，所以指纹必须是真 HMAC）。 */
async function boundDb(options = {}) {
  const userId = options.userId ?? USER;
  const fingerprints = new Map([[await fingerprintOf(TOKEN), { user_id: userId, kind: "token" }]]);
  return new FakeTitlesD1({ userId, ...options, fingerprints });
}

function activityOf(overrides = {}) {
  return new Map([[overrides.owner ?? USER, { ...EMPTY, ...overrides.entry ?? {} }]]);
}

async function get(db, path, { token, method = "GET", env = {} } = {}) {
  const headers = {};
  if (token) headers.Authorization = `Bearer ${token}`;
  const response = await readTitles(new Request(`https://edge.test${path}`, { method, headers }), envOf(db, env));
  return { response, status: response?.status, body: response && method !== "HEAD" ? await response.json() : null };
}

const itemOf = (body, key) => body.items.find((item) => item.key === key);

describe("title leaderboard", () => {
  it("serves the leaderboard shape even when no contributors are present", async () => {
    const db = new FakeTitlesD1();
    const { status, body } = await get(db, "/api/v1/title-leaderboard");
    expect(status).toBe(200);
    expect(body.items).toEqual([]);
    expect(body.total).toBe(0);
    expect(body.recent_grants).toEqual([]);
  });

  it("ranks real contributors and drops rows without a display name", () => {
    const board = leaderboardBody([
      { owner: "10001", name: "Alice", plans: 2, comments: 5, fixes: 1, posts: 0, sponsors: 1 },
      { owner: "31757", name: "", plans: 99, comments: 0, fixes: 18, posts: 0, sponsors: 0 },
    ], new Map([["10001", [{ key: "author", label: "方案作者", variant: "cyan" }]]]));
    expect(board.items).toHaveLength(1);
    expect(board.items[0]).toMatchObject({ rank: 1, owner: "10001", name: "Alice", demo: false });
    expect(board.items[0].score).toBe(21);
    expect(board.items[0].titles[0]).toMatchObject({ key: "author", label: "方案作者" });
  });

  it("returns both ranking and recent grants under D1 compound SELECT limits", async ({ onTestFinished }) => {
    // node:sqlite 的复合查询上限比 D1 高；在 workerd 中执行真实查询。
    const { Miniflare } = await import("miniflare");
    const mf = new Miniflare({ modules: true, script: "export default {}", d1Databases: ["DB"] });
    onTestFinished(() => mf.dispose());
    const db = await mf.getD1Database("DB");
    const sqlite = new DatabaseSync(":memory:");
    onTestFinished(() => sqlite.close());
    const migrations = new URL("../migrations/", import.meta.url);
    for (const file of readdirSync(migrations).filter((name) => name.endsWith(".sql")).sort()) {
      sqlite.exec(readFileSync(new URL(file, migrations), "utf8"));
    }
    const schema = sqlite.prepare(`SELECT sql FROM sqlite_schema
      WHERE type IN ('table','view','index') AND sql IS NOT NULL AND name NOT LIKE 'sqlite_%' ORDER BY rowid`).all();
    for (let i = 0; i < schema.length; i += 50) {
      await db.batch(schema.slice(i, i + 50).map(({ sql }) => db.prepare(sql)));
    }
    const now = "2026-12-16T00:00:00.000000Z";
    const stamp = "2026-12-16T00:00:00.000Z";
    await db.batch([
      db.prepare("INSERT INTO identity_principal(user_id, display_name, created_at, last_seen_at) VALUES (?, 'Alice', ?, ?)").bind(USER, stamp, stamp),
      db.prepare("INSERT INTO comments(id, author_id, kind, target, body, created_at) VALUES (1, ?, 'app', 'target', 'text', ?)").bind(USER, now),
      db.prepare("INSERT INTO shared_plans(id, title, apps_json, author_id, created_at, updated_at) VALUES ('1', 'list', '[{}]', ?, ?, ?)").bind(USER, now, now),
      db.prepare("INSERT INTO title_grant(owner, title, granted_at) VALUES (?, 'staff', ?)").bind(USER, now),
    ]);
    const { status, body } = await get(db, "/api/v1/title-leaderboard");
    expect(status).toBe(200);
    expect(body.items).toMatchObject([{ owner: USER, rank: 1, score: 5 }]);
    expect(body.recent_grants).toMatchObject([{ owner: USER, title: "staff" }]);
  }, 15000);

  it("scores only visible contributions and ranks feedback-only users with the real SQLite query", async ({ onTestFinished }) => {
    const sqlite = new DatabaseSync(":memory:");
    onTestFinished(() => sqlite.close());
    const migrations = new URL("../migrations/", import.meta.url);
    for (const file of readdirSync(migrations).filter((name) => name.endsWith(".sql")).sort()) {
      sqlite.exec(readFileSync(new URL(file, migrations), "utf8"));
    }
    const now = "2026-12-16T00:00:00.000000Z";
    const stamp = "2026-12-16T00:00:00.000Z";
    sqlite.exec(`
      -- 迁移也带种子数据，只有下面两位测试用户可参与公开排名。
      UPDATE identity_principal SET display_name = '';
      INSERT INTO identity_principal(user_id, display_name, created_at, last_seen_at) VALUES
        ('${USER}', 'Alice', '${stamp}', '${stamp}'), ('${OTHER_USER}', 'Bob', '${stamp}', '${stamp}');
      INSERT INTO identity_credential_fingerprint(fingerprint, user_id, kind, created_at, last_seen_at)
        VALUES ('${await fingerprintOf(TOKEN)}', '${USER}', 'token', '${stamp}', '${stamp}');
      INSERT INTO bug_reports(user_id, request_id, title, body, images, status, created_at, updated_at, deleted_at)
        SELECT '${OTHER_USER}', printf('%036d', key), 'bug', 'details', '[]', value, '${now}', '${now}', NULL
        FROM json_each('["pending","accepted","fixed","rejected","pending","fixed"]');
      INSERT INTO bug_reports(user_id, request_id, title, body, images, created_at, updated_at, deleted_at)
        VALUES ('${USER}', printf('%036d', 5), 'bug', 'details', '[]', '${now}', '${now}', '${now}');
      INSERT INTO bug_report_replies(report_id, author_type, author_id, body, created_at)
        VALUES (1, 'user', '${OTHER_USER}', 'reply', '${now}');
      INSERT INTO comments(id, author_id, kind, target, body, created_at, deleted_at)
        SELECT key + 1, '${USER}', value, 'target', 'text', '${now}', CASE WHEN key = 5 THEN '${now}' END
        FROM json_each('["plan","app","app","recommend","airport","airport"]');
      INSERT INTO description_fixes(id, pkg, body, author_id, created_at, updated_at)
        VALUES ('1', 'a.b', 'text', '${USER}', '${now}', '${now}');
      INSERT INTO level_fixes(id, pkg, removal, author_id, created_at, updated_at)
        VALUES ('1', 'a.b', 'Expert', '${USER}', '${now}', '${now}');
      INSERT INTO package_additions(id, pkg, name, removal, notes, author_id, created_at, updated_at)
        VALUES ('1', 'a.b', 'App', 'Expert', 'text', '${USER}', '${now}', '${now}');
      INSERT INTO shared_plans(id, title, apps_json, author_id, created_at, updated_at)
        SELECT value, 'list', '[{}]', '${USER}', '${now}', '${now}' FROM json_each('[1,2,3,4]');
      INSERT INTO shared_plan_settings(plan_id, visibility) VALUES ('2', 'private'), ('3', 'public');
      INSERT INTO admin_shared_plan_moderation(plan_id, hidden, updated_at) VALUES ('4', 1, '${now}');
      INSERT INTO recommend_suggestions(id, name, url, author_id, applied, created_at, updated_at)
        SELECT key + 1, 'App', 'url' || key, '${USER}', value, '${now}', '${now}' FROM json_each('[0,1]');
      INSERT INTO recommendations_snapshot(id, source_id_order, name, url, category, summary, license,
        author, author_id, icon, applied, created_at, updated_at, agrees, disagrees, snapshot_generation)
        SELECT key + 101, printf('%0128d', key + 101), 'App', 'legacy' || key, '', '', '',
          'Alice', '${USER}', '', value, '${now}', '${now}', key * 10, 0, 'fixture' FROM json_each('[1,0]');
      INSERT INTO plans(id, brand, model, rom, title, packages_json, rebooted_at, owner, created_at, updated_at)
        VALUES ('1', 'brand', 'model', 'rom', 'plan', '[]', '${now}', '${USER}', '${now}', '${now}');
      INSERT INTO content_deletions(kind, id, created_at) VALUES ('plan', '1', '${now}');
      INSERT INTO community_posts(id, title, body, author_id, created_at, updated_at)
        SELECT value, 'post', 'text', CASE WHEN value = 2 THEN '${USER}' ELSE '30000' END, '${now}', '${now}' FROM json_each('[1,2]');
      INSERT INTO post_comments(id, post_id, body, author_id, created_at)
        SELECT key + 1, value, 'reply', '${USER}', '${now}' FROM json_each('[1,1,2,3]');
      INSERT INTO content_deletions(kind, id, created_at) VALUES ('post_comment', '2', '${now}'), ('post', '2', '${now}');
    `);
    const db = {
      batch: (statements) => Promise.all(statements.map((stmt) => stmt.run())),
      prepare(sql) {
        const stmt = sqlite.prepare(sql);
        let args = [];
        return {
          bind(...values) {
            args = sql.includes("?1") ? [Object.fromEntries(values.map((v, i) => [i + 1, v]))] : values;
            return this;
          },
          first: () => stmt.get(...args),
          all: () => ({ results: stmt.all(...args) }),
          run: () => stmt.run(...args),
        };
      },
    };
    const { status, body } = await get(db, "/api/v1/title-leaderboard", { token: TOKEN });
    expect(status).toBe(200);
    expect(body.total).toBe(2);
    expect(body.items[1]).toMatchObject({ owner: OTHER_USER, rank: 2, feedback: 6, score: 30 });
    expect(body.me).toEqual(body.items[0]);
    expect(body.me).toMatchObject({
      owner: USER, rank: 1, score: 32, plans: 0, posts: 0,
      feedback: 0, shared_plans: 2, recommendations: 3, post_replies: 1,
      comments: 5, plan_comments: 1, app_comments: 2, recommend_comments: 1, airport_comments: 1,
      fixes: 3, description_fixes: 1, level_fixes: 1, package_additions: 1,
    });
  });

  it("includes the current user's complete breakdown and true rank outside the public top 20", () => {
    const base = Array.from({ length: 25 }, (_, index) => ({
      owner: String(10000 + index), name: `User ${index}`, rank: index + 1, total: 27,
      plans: 25 - index, comments: 0, fixes: 0, posts: 0, sponsors: 0,
    }));
    Object.assign(base[24], { plans: 0, feedback: 1, comments: 1, app_comments: 1 });
    base.push({ owner: "99999", name: "", rank: 0, total: 27, plans: 500, comments: 0, fixes: 0, posts: 0, sponsors: 0 });
    const board = leaderboardBody(base, new Map(), [], "10024");
    expect(board.total).toBe(27);
    expect(board.items).toHaveLength(20);
    expect(board.items.some((entry) => entry.owner === "10024")).toBe(false);
    expect(board.me).toMatchObject({ owner: "10024", rank: 25, score: 6, plans: 0, comments: 1, app_comments: 1, feedback: 1 });
    expect(board.weights).toEqual({
      plans: 4, comments: 1, fixes: 3, posts: 2, sponsors: 5,
      feedback: 5, shared_plans: 4, recommendations: 3, post_replies: 1,
    });
    expect(leaderboardBody(base, new Map(), [], "").me).toBeNull();
    const empty = leaderboardBody([{ owner: "10001", name: "Alice", rank: 1, total: 1 }], new Map(), [], "10002");
    expect(empty.me).toMatchObject({
      owner: "10002", rank: 0, score: 0, plans: 0, comments: 0, fixes: 0, posts: 0, sponsors: 0,
      feedback: 0, shared_plans: 0, recommendations: 0, post_replies: 0,
      plan_comments: 0, app_comments: 0, recommend_comments: 0, airport_comments: 0,
      description_fixes: 0, level_fixes: 0, package_additions: 0,
    });
  });

  it("reports a failed ranking query instead of returning a zero-score profile", async () => {
    const db = await boundDb();
    const prepare = db.prepare.bind(db);
    db.prepare = (sql) => {
      if (sql.includes("WITH plan_counts")) throw new Error("ranking unavailable");
      return prepare(sql);
    };
    const { status, body } = await get(db, "/api/v1/title-leaderboard", { token: TOKEN });
    expect(status).toBe(503);
    expect(body).toEqual({ error: "read_failed" });
  });

  it("rejects unknown query parameters on the leaderboard", async () => {
    const db = new FakeTitlesD1();
    expect((await get(db, "/api/v1/title-leaderboard?owner=10000")).status).toBe(400);
  });
});

describe("title read routing", () => {
  it("returns null for a path it does not own", async () => {
    const db = new FakeTitlesD1();
    for (const path of ["/api/v1/posts", "/api/v1/titles/extra", "/api/v1/title-progresses"]) {
      const response = await readTitles(new Request(`https://edge.test${path}`), envOf(db));
      expect(response).toBeNull();
    }
    expect(db.calls).toHaveLength(0);
  });

  it("answers 405 for a write method and 400 for a bad or unknown query parameter", async () => {
    const db = await boundDb();
    expect((await get(db, "/api/v1/titles", { method: "POST" })).status).toBe(405);
    expect((await get(db, "/api/v1/titles?shape=everything")).status).toBe(400);
    expect((await get(db, "/api/v1/titles?owner=1&owner=2")).status).toBe(400);
    // title-progress 不认 shape（原文这个函数没有目录形态）。
    expect((await get(db, "/api/v1/title-progress?shape=compact", { token: TOKEN })).status).toBe(400);
  });

  it("answers 503 when D1 is not bound", async () => {
    const response = await readTitles(new Request("https://edge.test/api/v1/titles"), {});
    expect(response.status).toBe(503);
  });
});

describe("title read identity rules", () => {
  it("401s the private progress route without a token or with an unbound one", async () => {
    const db = await boundDb();
    expect((await get(db, "/api/v1/title-progress")).status).toBe(401);
    expect((await get(db, "/api/v1/title-progress", { token: UNBOUND_TOKEN })).status).toBe(401);
    expect((await get(db, "/api/v1/title-progress", { token: TOKEN })).status).toBe(200);
  });

  it("401s the progress route when the Worker has no HMAC secret", async () => {
    const db = await boundDb();
    const response = await readTitles(
      new Request("https://edge.test/api/v1/title-progress", { headers: { Authorization: `Bearer ${TOKEN}` } }),
      { DB: db },
    );
    expect(response.status).toBe(401);
  });

  it("403s a banned identity and a foreign owner on the progress route", async () => {
    const bannedDb = await boundDb({ banned: [USER] });
    expect((await get(bannedDb, "/api/v1/titles", { token: TOKEN })).status).toBe(403);
    expect((await get(bannedDb, "/api/v1/title-progress", { token: TOKEN })).status).toBe(403);

    const db = await boundDb();
    expect((await get(db, `/api/v1/title-progress?owner=${OTHER_USER}`, { token: TOKEN })).status).toBe(403);
    // 自己的 id 是允许的（客户端拿的就是它）。
    expect((await get(db, `/api/v1/title-progress?owner=${USER}`, { token: TOKEN })).status).toBe(200);
  });

  it("keeps the public catalogue open to an unresolved token, like titles_for's anon grant", async () => {
    const db = await boundDb();
    const { status, body } = await get(db, "/api/v1/titles", { token: UNBOUND_TOKEN });
    expect(status).toBe(200);
    // 认不出人 ⇒ 等价于 p_owner 为空：只有目录，一项都没获得。
    expect(body.owner).toBe("");
    expect(body.items.every((item) => item.have === false)).toBe(true);
    // 空 owner 一条计数语句都不发。
    expect(db.sql.some((sql) => sql.includes("AS sponsor"))).toBe(false);
  });

  it("defaults the owner to the token identity when no ?owner is given", async () => {
    const db = await boundDb({ activity: activityOf() });
    const { body } = await get(db, "/api/v1/titles", { token: TOKEN });
    expect(body.owner).toBe(USER);
  });

  it("prefers an explicit ?owner (the profile page asks about other people)", async () => {
    const db = await boundDb();
    const { body } = await get(db, `/api/v1/titles?owner=${OTHER_USER}`, { token: TOKEN });
    expect(body.owner).toBe(OTHER_USER);
  });
});

describe("titles_for shape over /api/v1/titles", () => {
  it("returns the full catalogue with zeros for a brand new identity", async () => {
    const db = await boundDb();
    const { status, body } = await get(db, `/api/v1/titles?owner=${USER}`);
    expect(status).toBe(200);
    expect(Object.keys(body)).toEqual(["owner", "comments", "targets", "items"]);
    expect(body.owner).toBe(USER);
    expect(body.comments).toBe(0);
    expect(body.targets).toBe(0);
    // 自动称号后追加需要审核授予的推广大使三个等级。
    expect(body.items.map((item) => item.key)).toEqual([
      "sponsor", "founder", "author", "reviewer_10", "reviewer_50", "reviewer_200", "staff",
      "promotion_ambassador_l1", "promotion_ambassador_l2", "promotion_ambassador_l3",
    ]);
    for (const item of body.items) {
      expect(item.have).toBe(false);
      expect(item.value).toBe(0);
      expect(Object.keys(item).sort()).toEqual(
        ["desc", "have", "how", "key", "label", "need", "unit", "value", "variant"],
      );
    }
  });

  it("carries the original copy, need and unit for every title", async () => {
    const db = await boundDb();
    const { body } = await get(db, `/api/v1/titles?owner=${USER}`);
    const byKey = Object.fromEntries(body.items.map((item) => [item.key, item]));
    expect([byKey.sponsor.label, byKey.sponsor.variant, byKey.sponsor.need, byKey.sponsor.unit])
      .toEqual(["赞助者", "gold", 1, "笔"]);
    expect([byKey.founder.label, byKey.founder.variant, byKey.founder.need, byKey.founder.unit])
      .toEqual(["元老", "red", 1, ""]);
    expect([byKey.author.label, byKey.author.variant, byKey.author.need, byKey.author.unit])
      .toEqual(["方案作者", "cyan", 1, "个"]);
    expect([byKey.reviewer_10.need, byKey.reviewer_10.unit]).toEqual([10, "条"]);
    expect([byKey.reviewer_50.need, byKey.reviewer_50.unit]).toEqual([50, "条"]);
    expect([byKey.reviewer_200.need, byKey.reviewer_200.unit]).toEqual([200, "条"]);
    expect(byKey.reviewer_50.how).toBe("50 条评价，且分布在至少 15 个不同页面（同一个包下面刷不算）");
    expect([byKey.staff.label, byKey.staff.how]).toEqual(["维护者", "由维护者手工授予"]);
  });
});

describe("per-title boundaries", () => {
  const cases = [
    { key: "sponsor", hit: { sponsor: 1 }, miss: { sponsor: 0 } },
    { key: "author", hit: { plans: 1 }, miss: { plans: 0 } },
    { key: "reviewer_10", hit: { comments: 10, targets: 5 }, missComments: { comments: 9, targets: 5 }, missTargets: { comments: 10, targets: 4 } },
    { key: "reviewer_50", hit: { comments: 50, targets: 15 }, missComments: { comments: 50, targets: 14 } },
    { key: "reviewer_200", hit: { comments: 200, targets: 40 }, missComments: { comments: 200, targets: 39 } },
  ];

  for (const testCase of cases) {
    it(`${testCase.key}: exactly at the threshold is earned, one short is not`, async () => {
      for (const entry of [testCase.hit, testCase.miss, testCase.missComments, testCase.missTargets]) {
        if (!entry) continue;
        const db = await boundDb({ activity: activityOf({ entry }) });
        const { body } = await get(db, `/api/v1/titles?owner=${USER}`);
        const item = itemOf(body, testCase.key);
        const earned = entry === testCase.hit;
        expect({ entry, have: item.have }).toEqual({ entry, have: earned });
      }
    });
  }

  it("founder is earned only inside min(id) + 499", async () => {
    // 边界值来自 title_read_cache 那一行（CEILING = 10499）。
    const inside = "10499";
    const outside = "10500";
    const insideDb = await boundDb({ activity: new Map([[inside, { ...EMPTY }]]) });
    expect(itemOf((await get(insideDb, `/api/v1/titles?owner=${inside}`)).body, "founder").have).toBe(true);

    const outsideDb = await boundDb({ activity: new Map([[outside, { ...EMPTY }]]) });
    expect(itemOf((await get(outsideDb, `/api/v1/titles?owner=${outside}`)).body, "founder").have).toBe(false);
  });

  it("founder stays unearned when the ceiling row is missing and no identity is known", async () => {
    const db = new FakeTitlesD1({ ceiling: null, principals: [] });
    expect(itemOf((await get(db, `/api/v1/titles?owner=${OTHER_USER}`)).body, "founder").have).toBe(false);
  });

  it("computes the ceiling from identity_principal on a cold cache and seeds it once", async () => {
    const db = new FakeTitlesD1({ ceiling: null, principals: ["10000", "10499", "20000"] });
    const { body } = await get(db, "/api/v1/titles?owner=10499");
    // min = 10000，边界 = 10499 —— 刚好达标。
    expect(itemOf(body, "founder").have).toBe(true);
    const seed = db.calls.find((call) => call.sql.includes("INSERT INTO title_read_cache"));
    expect(seed.args[0]).toBe("founder_ceiling");
    expect(seed.args[1]).toBe("10499");
  });

  it("does not let anonymous or hidden sponsors count", async () => {
    // 可见口径由视图保证：本地 hidden / 投影 overlay 都已在 `sponsor_entries_visible` 里滤掉，
    // 这里核对计数确实改走视图而不是直接读 shadow/snapshot 表。
    const db = await boundDb({ activity: activityOf({ entry: { sponsor: 1 } }) });
    await get(db, `/api/v1/titles?owner=${USER}`);
    const countsSql = db.calls.find((call) => call.sql.includes("AS sponsor")).sql;
    expect(countsSql).toContain("sponsor_entries_visible");
    expect(countsSql).toContain("anonymous = 0");
    expect(countsSql).toContain("plans_visible");
    expect(countsSql).not.toContain("sponsor_entries_snapshot");
    expect(countsSql).not.toContain("plans_snapshot");
    expect(countsSql).toContain("deleted_at IS NULL");
    // 每个计数都带等值条件（性能硬要求：这两条路径不许整表扫）。
    expect(countsSql.match(/owner = \?/g)).toHaveLength(3);
    expect(countsSql.match(/author_id = \?/g)).toHaveLength(2);
  });

  it("clamps value at need and keeps the raw counts on the sheet", async () => {
    const db = await boundDb({ activity: activityOf({ entry: { comments: 999, targets: 99, sponsor: 7, plans: 4 } }) });
    const { body } = await get(db, `/api/v1/titles?owner=${USER}`);
    expect(itemOf(body, "reviewer_200").value).toBe(200);
    expect(itemOf(body, "reviewer_10").value).toBe(10);
    expect(itemOf(body, "sponsor").value).toBe(1);
    expect(itemOf(body, "author").value).toBe(1);
    // 原始数照原文放在顶层（页面要写「已覆盖 99/40 个页面」）。
    expect(body.comments).toBe(999);
    expect(body.targets).toBe(99);
  });

  it("awards staff only when the grant row exists", async () => {
    const granted = await boundDb({ activity: activityOf({ entry: { staff: true, granted: ["staff"] } }) });
    expect(itemOf((await get(granted, `/api/v1/titles?owner=${USER}`)).body, "staff").have).toBe(true);

    const plain = await boundDb({ activity: activityOf() });
    expect(itemOf((await get(plain, `/api/v1/titles?owner=${USER}`)).body, "staff").have).toBe(false);
  });

  it("includes multiple manual standard and custom grants in both title shapes", async () => {
    const db = await boundDb({ activity: activityOf({ entry: { granted: ["staff", "founder", "社区之星"] } }) });
    const full = await get(db, `/api/v1/titles?owner=${USER}`);
    expect(itemOf(full.body, "staff")).toMatchObject({ have: true, how: "由管理员手工授予" });
    expect(itemOf(full.body, "founder")).toMatchObject({ have: true, how: "由管理员手工授予" });
    expect(itemOf(full.body, "manual:%E7%A4%BE%E5%8C%BA%E4%B9%8B%E6%98%9F")).toMatchObject({
      label: "社区之星", have: true, variant: "gold",
    });

    const compact = await get(db, `/api/v1/titles?owner=${USER}&shape=compact`);
    expect(compact.body).toEqual([
      { key: "staff", label: "维护者", variant: "gold" },
      { key: "founder", label: "元老", variant: "red" },
      { key: "manual:%E7%A4%BE%E5%8C%BA%E4%B9%8B%E6%98%9F", label: "社区之星", variant: "gold" },
    ]);
  });

  it.each([
    ["promotion_ambassador_l1", "推广大使 L1", "gold"],
    ["promotion_ambassador_l2", "推广大使 L2", "cyan"],
    ["promotion_ambassador_l3", "推广大使 L3", "green"],
  ])("shows approved %s grants in collection and compact badges", async (key, label, variant) => {
    // The review handler writes keys; legacy/manual edits may contain the display label.
    for (const grant of [key, label]) {
      const db = await boundDb({ activity: activityOf({ entry: { granted: [grant] } }) });
      const full = await get(db, `/api/v1/titles?owner=${USER}`);
      expect(itemOf(full.body, key)).toMatchObject({
        label, variant, value: 1, have: true,
        how: key === "promotion_ambassador_l1" ? "成功邀请 5 位用户，或经推广作品审核通过后授予" : "经推广作品审核通过后授予",
        desc: key === "promotion_ambassador_l1" ? "邀请用户或通过推广作品审核" : "推广 UniCanta 并通过作品审核",
      });
      const otherLevels = full.body.items.filter((item) => item.key.startsWith("promotion_ambassador_") && item.key !== key);
      expect(otherLevels.every((item) => !item.have && item.value === 0)).toBe(true);
      const compact = await get(db, `/api/v1/titles?owner=${USER}&shape=compact`);
      expect(compact.body).toEqual([{ key, label, variant }]);
    }
  });
});

describe("titles_of shape over /api/v1/titles?shape=compact", () => {
  it("returns a bare array, like the original private function", async () => {
    const db = await boundDb({ activity: activityOf({ entry: { comments: 12, targets: 6, plans: 2 } }) });
    const { body } = await get(db, `/api/v1/titles?owner=${USER}&shape=compact`);
    expect(Array.isArray(body)).toBe(true);
    expect(body.map((entry) => entry.key)).toEqual(["author", "reviewer_10"]);
    expect(Object.keys(body[0]).sort()).toEqual(["key", "label", "variant"]);
  });

  it("keeps only the highest reviewer tier", async () => {
    const db = await boundDb({ activity: activityOf({ entry: { comments: 200, targets: 40 } }) });
    const { body } = await get(db, `/api/v1/titles?owner=${USER}&shape=compact`);
    expect(body.map((entry) => entry.key)).toEqual(["reviewer_200"]);
  });

  it("is empty for someone with no activity (the original quick early-exit)", async () => {
    const db = await boundDb({ activity: activityOf({ entry: { comments: 9, targets: 9 } }) });
    const { body } = await get(db, `/api/v1/titles?owner=${USER}&shape=compact`);
    expect(body).toEqual([]);
  });

  it("orders sponsor, founder, author, reviewer and staff like the original", async () => {
    const db = await boundDb({
      activity: new Map([[OTHER_USER, { sponsor: 1, plans: 1, comments: 50, targets: 15, staff: true }]]),
    });
    const { body } = await get(db, `/api/v1/titles?owner=${OTHER_USER}&shape=compact`);
    expect(body.map((entry) => entry.key)).toEqual(["sponsor", "founder", "author", "reviewer_50", "staff"]);
  });
});

describe("title progress route", () => {
  it("returns the original title_progress keys", async () => {
    const db = await boundDb({
      activity: activityOf({ entry: { comments: 3, targets: 2, plans: 1, sponsor: 2, staff: true, granted: ["staff"] } }),
    });
    const { status, body } = await get(db, "/api/v1/title-progress", { token: TOKEN });
    expect(status).toBe(200);
    expect(Object.keys(body)).toEqual(["sponsor", "founder", "plans", "comments", "targets", "manual"]);
    expect(body.sponsor).toBe(2);
    expect(body.plans).toBe(1);
    expect(body.comments).toBe(3);
    expect(body.targets).toBe(2);
    expect(body.manual).toEqual(["staff"]);
  });

  it("reports founder as 0/1, not a count", async () => {
    const db = await boundDb({ activity: activityOf({ userId: USER, entry: {} }) });
    const { body } = await get(db, "/api/v1/title-progress", { token: TOKEN });
    expect([0, 1]).toContain(body.founder);
    expect(body.manual).toEqual([]);
  });
});

describe("title read failure modes", () => {
  it("answers 503 read_failed when the counting statement blows up", async () => {
    const db = await boundDb({ activity: activityOf(), failCounts: true });
    expect((await get(db, `/api/v1/titles?owner=${USER}`)).status).toBe(503);
  });

  it("answers HEAD with headers only", async () => {
    const db = await boundDb();
    const response = await readTitles(
      new Request(`https://edge.test/api/v1/titles?owner=${USER}`, { method: "HEAD" }),
      envOf(db),
    );
    expect(response.status).toBe(200);
    expect(response.headers.get("Cache-Control")).toBe("private, no-store");
    expect(await response.text()).toBe("");
  });

  it("binds owner, now and ceiling in the documented order", async () => {
    const db = await boundDb({ activity: activityOf() });
    await get(db, `/api/v1/titles?owner=${USER}`);
    const call = db.calls.find((entry) => entry.sql.includes("AS sponsor"));
    // 8 个参数：owner×5（sponsor/plans/comments/targets/staff）、now、founder 的 owner、ceiling。
    expect(call.args).toHaveLength(8);
    expect(call.args.slice(0, 5).every((value) => value === USER)).toBe(true);
    expect(call.args[5]).toMatch(/^\d{4}-\d{2}-\d{2}T\d{2}:\d{2}:\d{2}\.\d{6}Z$/);
    expect(call.args[6]).toBe(USER);
    expect(call.args[7]).toBe(CEILING);
  });
});

// 0022 之后影子表带 `author_id`：称号里的评论条数/页面数 = 本地行 ∪ 影子行（按 id / 页面去重）。
describe("shadow comments by author_id (0022)", () => {
  class ShadowTitlesD1 extends FakeTitlesD1 {
    constructor(options = {}) {
      super(options);
      this.shadow = options.shadow ?? { comments: 0, targets: 0 };
      this.shadowFailure = options.shadowFailure === true;
      this.shadowBinds = [];
    }

    prepare(sql) {
      if (!sql.includes("AS extra_comments")) return super.prepare(sql);
      const db = this;
      let args = [];
      return {
        bind(...values) { args = values; return this; },
        async first() {
          db.calls.push({ sql, args });
          db.shadowBinds.push(args);
          if (db.shadowFailure) throw new Error("fixture shadow failure");
          return { extra_comments: db.shadow.comments, extra_targets: db.shadow.targets };
        },
        async all() { return { results: [] }; },
        async run() { return { success: true, meta: { changes: 0 } }; },
      };
    }
  }

  async function shadowDb({ entry = {}, shadow = {}, shadowFailure = false } = {}) {
    const fingerprints = new Map([[await fingerprintOf(TOKEN), { user_id: USER, kind: "token" }]]);
    return new ShadowTitlesD1({
      activity: new Map([[USER, { ...EMPTY, ...entry }]]),
      fingerprints,
      shadow,
      shadowFailure,
    });
  }

  it("adds the shadow increment on top of the local subset and crosses the reviewer threshold", async () => {
    const db = await shadowDb({ entry: { comments: 4, targets: 2 }, shadow: { comments: 6, targets: 3 } });
    const { body } = await get(db, `/api/v1/titles?owner=${USER}`);
    expect(body.comments).toBe(10);
    expect(body.targets).toBe(5);
    // 4+6 条、2+3 个页面：刚好到「评价者」。
    expect(itemOf(body, "reviewer_10")).toMatchObject({ have: true, value: 10 });
    expect(db.shadowBinds[0]).toEqual([USER, USER, USER]);
  });

  it("counts a shadow row once, never twice", async () => {
    // 同一个 id 既在本地又在影子：增量那条 SQL 用 NOT EXISTS 按 id 排掉；页面按 kind+target 排掉。
    // 影子行被 `comment_hidden_overlay` 按住的同样不算（两条子查询各一条谓词）。
    const db = await shadowDb({ entry: { comments: 10, targets: 5 }, shadow: {} });
    await get(db, `/api/v1/titles?owner=${USER}`);
    const [, , extraBinds] = db.shadowBinds[0];
    expect(extraBinds).toBe(USER);
    const shadowSql = db.calls.find((call) => call.sql.includes("AS extra_comments")).sql;
    expect(shadowSql.match(/NOT EXISTS/g)).toHaveLength(4);
    expect(shadowSql.match(/author_id = \?/g)).toHaveLength(3);
    expect(shadowSql).toContain("c.id = s.source_id");
    expect(shadowSql).toContain("c.kind = s.kind AND c.target = s.target");
    expect(shadowSql.match(/comment_hidden_overlay/g)).toHaveLength(2);
    expect(shadowSql).toContain("o.source_id = s.source_id");
  });

  it("falls back to the local-only count when the shadow table cannot be read", async () => {
    const db = await shadowDb({ entry: { comments: 9, targets: 5 }, shadowFailure: true });
    const { status, body } = await get(db, `/api/v1/titles?owner=${USER}`);
    // 影子是投影：读不出来只该少算（退回 0022 之前的口径），不该 503。
    expect(status).toBe(200);
    expect(body.comments).toBe(9);
    expect(itemOf(body, "reviewer_10").have).toBe(false);
  });

  it("ignores shadow rows whose author_id is unknown", async () => {
    // 「author_id = ? 」等值本身就排掉了空串行：认不出人的影子行不进任何人的称号。
    const db = await shadowDb({ entry: { comments: 0 }, shadow: { comments: 0, targets: 0 } });
    const { body } = await get(db, `/api/v1/titles?owner=${USER}`);
    expect(body.comments).toBe(0);
    expect(body.items.every((item) => item.have === false)).toBe(true);
  });
});
