// 提交写侧（edge/src/submit-write.js）的套件，与其余 edge 测试一样用 vitest（CI 跑 `npm test`）。
//
// FakeD1 与 vote-write.test.js / snapshot-read.test.js 同源，是「协议/状态机替身」：只证明分支、
// 参数绑定与视图选择，不证明真实 D1 的 SQL 语法、约束或视图能不能查 —— 那部分由
// `edge/scripts/verify-writes-sqlite.mjs`（真 SQLite）与迁移 0023 负责。
import { describe, expect, it } from "vitest";

import { hmacFingerprint } from "./identity.js";
import { readSnapshot } from "./snapshot-read.js";
import { settleDescriptionFixes, settleRecommendations, submitWrite } from "./submit-write.js";

const SECRET = "fixture-identity-hmac-secret-with-more-than-32-characters";
const TOKEN = "fixture-token-0123456789";
const OTHER_TOKEN = "fixture-token-other-987654321";
const USER_ID = "10003";
const OTHER_ID = "10009";
const IP = "203.0.113.7";

const FINGERPRINT = await hmacFingerprint(SECRET, "token", TOKEN);
const OTHER_FINGERPRINT = await hmacFingerprint(SECRET, "token", OTHER_TOKEN);

const RECOMMEND = "/api/v1/recommendations";
const DESCRIPTION = "/api/v1/description-fixes";
const DESCRIPTION_DELETE = "/api/v1/description-fix-deletes";

const GITHUB_URL = "https://github.com/303562915/v3ray";

function order(id) {
  return String(id).padStart(128, "0");
}

class FakeD1 {
  constructor({ banned = false, snapshot = {} } = {}) {
    this.banned = banned;
    this.throttle = new Map();
    this.recommendations = new Map();
    this.iconOverlays = new Map();
    this.descriptions = new Map();
    this.fixDeletions = new Map();
    this.recommendVotes = new Map();
    this.fixVotes = new Map();
    // 投影表：`recommendations_snapshot` / `description_fixes_snapshot` 的 seed 行。
    this.snapshot = {
      recommendations_snapshot: snapshot.recommendations_snapshot ?? [],
      description_fixes_snapshot: snapshot.description_fixes_snapshot ?? [],
    };
  }

  prepare(sql) {
    const db = this;
    let args = [];
    return {
      bind(...values) { args = values; return this; },
      async first() { return db.exec(sql, args).rows[0] ?? null; },
      async all() { return { results: db.exec(sql, args).rows }; },
      async run() {
        const result = db.exec(sql, args);
        return { success: true, meta: { changes: result.changes } };
      },
    };
  }

  async batch(statements) {
    return statements.map((statement) => ({ success: true, meta: { changes: 0 } }));
  }

  /** 票数：`agree = 1` 的条数 / `agree = 0` 的条数。 */
  static tally(votes, key, id) {
    const scoped = [...votes.values()].filter((vote) => vote[key] === String(id));
    return {
      agrees: scoped.filter((vote) => vote.agree === 1).length,
      disagrees: scoped.filter((vote) => vote.agree === 0).length,
    };
  }

  /** 0023 的两张视图：投影行（被本地同项目行遮掉的除外）+ 本地行；票数 = 基线 + 本机票。 */
  viewRows(name) {
    if (name === "recommendations_visible") {
      const local = [...this.recommendations.values()].map((row) => ({
        id: row.id, source_id_order: order(row.id), name: row.name, url: row.url,
        category: row.category, summary: row.summary, license: row.license, author: row.author,
        author_id: row.author_id, icon: "", applied: row.applied, created_at: row.created_at,
        updated_at: row.updated_at,
        ...FakeD1.tally(this.recommendVotes, "suggestion_id", row.id),
        snapshot_generation: "local",
      }));
      const projected = this.snapshot.recommendations_snapshot
        .filter((row) => !local.some((mine) => mine.url.toLowerCase() === row.url.toLowerCase()))
        .map((row) => {
          const tally = FakeD1.tally(this.recommendVotes, "suggestion_id", row.id);
          return {
            ...row,
            agrees: Number(row.agrees ?? 0) + tally.agrees,
            disagrees: Number(row.disagrees ?? 0) + tally.disagrees,
          };
        });
      return [...projected, ...local];
    }
    if (name === "description_fixes_visible") {
      const local = [...this.descriptions.values()]
        .filter((row) => !this.fixDeletions.has(String(row.id)))
        .map((row) => ({
          id: row.id, source_id_order: order(row.id), pkg: row.pkg, body: row.body, note: row.note,
          author: row.author, author_id: row.author_id, applied: row.applied,
          ...FakeD1.tally(this.fixVotes, "fix_id", row.id),
          created_at: row.created_at, updated_at: row.updated_at, snapshot_generation: "local",
        }));
      const projected = this.snapshot.description_fixes_snapshot
        .filter((row) => !this.descriptions.has(String(row.id))
          && !this.fixDeletions.has(String(row.id)))
        .map((row) => {
          const tally = FakeD1.tally(this.fixVotes, "fix_id", row.id);
          return {
            ...row,
            agrees: Number(row.agrees ?? 0) + tally.agrees,
            disagrees: Number(row.disagrees ?? 0) + tally.disagrees,
          };
        });
      return [...projected, ...local];
    }
    return [];
  }

  exec(sql, args) {
    if (sql.includes("FROM identity_ban")) {
      return { rows: this.banned ? [{ user_id: USER_ID }] : [], changes: 0 };
    }
    if (sql.includes("identity_credential_fingerprint")) {
      if (args[0] === FINGERPRINT) return { rows: [{ user_id: USER_ID, display_name: "" }], changes: 0 };
      if (args[0] === OTHER_FINGERPRINT) return { rows: [{ user_id: OTHER_ID, display_name: "" }], changes: 0 };
      return { rows: [], changes: 0 };
    }
    if (sql.includes("INSERT INTO write_throttle")) {
      const [bucket, key, windowStart] = args;
      const id = `${bucket}\u0000${key}`;
      const previous = this.throttle.get(id);
      const count = previous && Number(previous.window_start) === Number(windowStart) ? previous.count + 1 : 1;
      this.throttle.set(id, { window_start: Number(windowStart), count });
      return { rows: [{ count }], changes: 1 };
    }

    // ------------------------------------------------ 推荐条目
    if (sql.includes("SELECT id FROM recommend_suggestions")) {
      // 「我自己还没上榜的那一条」：绑 (lower(url), author_id)。
      const [project, authorId] = args;
      const row = [...this.recommendations.values()].find((entry) => entry.url.toLowerCase() === project
        && entry.author_id === authorId && entry.applied === 0);
      return { rows: row ? [{ id: row.id }] : [], changes: 0 };
    }
    if (sql.includes("SELECT id FROM recommendations_visible")) {
      const project = String(args[0]);
      const row = this.viewRows("recommendations_visible")
        .find((entry) => entry.url.toLowerCase() === project);
      return { rows: row ? [{ id: row.id }] : [], changes: 0 };
    }
    if (sql.includes("INSERT INTO recommend_suggestions")) {
      const [id, name, url, category, summary, license, author, author_id, createdAt, updatedAt] = args;
      if ([...this.recommendations.values()].some((row) => row.url.toLowerCase() === String(url).toLowerCase())) {
        throw new Error("UNIQUE constraint failed: recommend_suggestions.url");
      }
      this.recommendations.set(id, {
        id, name, url, category, summary, license, author, author_id, applied: 0,
        created_at: createdAt, updated_at: updatedAt,
      });
      return { rows: [], changes: 1 };
    }
    if (sql.includes("SELECT 1 AS present FROM recommendation_icon_overlay")) {
      const id = String(args[0]);
      return { rows: this.iconOverlays.has(id) ? [{ present: 1 }] : [], changes: 0 };
    }
    if (sql.includes("INSERT INTO recommendation_icon_overlay")) {
      const [id, icon, updatedAt] = args;
      if (!this.iconOverlays.has(String(id))) {
        this.iconOverlays.set(String(id), { icon, updated_at: updatedAt });
      }
      return { rows: [], changes: 1 };
    }
    if (sql.includes("UPDATE recommend_suggestions") && sql.includes("SET name = ?")) {
      const [name, summary, category, license, author, updatedAt, id] = args;
      const row = this.recommendations.get(id);
      if (!row) return { rows: [], changes: 0 };
      Object.assign(row, { name, summary, category, license, author, updated_at: updatedAt });
      return { rows: [], changes: 1 };
    }
    if (sql.includes("AS agrees") && sql.includes("FROM recommend_suggestions")) {
      const project = String(args[0]);
      const rows = [...this.recommendations.values()]
        .filter((row) => row.url.toLowerCase() === project)
        .map((row) => ({
          id: row.id,
          created_at: row.created_at,
          ...FakeD1.tally(this.recommendVotes, "suggestion_id", row.id),
        }));
      return { rows, changes: 0 };
    }
    if (sql.includes("UPDATE recommend_suggestions SET applied")) {
      const [winner, project] = args;
      let changes = 0;
      for (const row of this.recommendations.values()) {
        if (row.url.toLowerCase() !== String(project)) continue;
        const applied = row.id === String(winner) ? 1 : 0;
        if (row.applied !== applied) changes += 1;
        row.applied = applied;
      }
      return { rows: [], changes };
    }

    // ------------------------------------------------ 描述修正
    if (sql.includes("SELECT id FROM description_fixes")) {
      const [pkg, authorId] = args;
      const row = [...this.descriptions.values()].find((entry) => entry.pkg === pkg
        && entry.author_id === authorId && entry.applied === 0);
      return { rows: row ? [{ id: row.id }] : [], changes: 0 };
    }
    if (sql.includes("SELECT v.id AS id, v.pkg AS pkg, v.author_id AS author_id")) {
      const id = String(args[0]);
      const row = this.viewRows("description_fixes_visible").find((entry) => String(entry.id) === id);
      return {
        rows: row ? [{ id: row.id, pkg: row.pkg, author_id: row.author_id }] : [],
        changes: 0,
      };
    }
    if (sql.includes("SELECT author_id FROM description_fix_deletions")) {
      const row = this.fixDeletions.get(String(args[0]));
      return { rows: row ? [{ author_id: row.author_id }] : [], changes: 0 };
    }
    if (sql.includes("DELETE FROM description_fixes WHERE id = ? AND author_id = ?")) {
      const [id, authorId] = args;
      const row = this.descriptions.get(String(id));
      if (!row || row.author_id !== String(authorId)) return { rows: [], changes: 0 };
      this.descriptions.delete(String(id));
      return { rows: [], changes: 1 };
    }
    if (sql.includes("DELETE FROM description_fix_votes WHERE fix_id = ?")) {
      const id = String(args[0]);
      let changes = 0;
      for (const [key, vote] of this.fixVotes) {
        if (String(vote.fix_id) === id) {
          this.fixVotes.delete(key);
          changes += 1;
        }
      }
      return { rows: [], changes };
    }
    if (sql.includes("INSERT OR IGNORE INTO description_fix_deletions")) {
      const [id, authorId, createdAt] = args;
      if (!this.fixDeletions.has(String(id))) {
        this.fixDeletions.set(String(id), { fix_id: String(id), author_id: authorId, created_at: createdAt });
      }
      return { rows: [], changes: 1 };
    }
    if (sql.includes("INSERT INTO description_fixes")) {
      const [id, pkg, body, note, author, author_id, createdAt, updatedAt] = args;
      if (this.descriptions.has(String(id))) {
        throw new Error("UNIQUE constraint failed: description_fixes.id");
      }
      this.descriptions.set(String(id), {
        id, pkg, body, note, author, author_id, applied: 0, created_at: createdAt, updated_at: updatedAt,
      });
      return { rows: [], changes: 1 };
    }
    if (sql.includes("UPDATE description_fixes") && sql.includes("SET body = ?")) {
      const [body, note, author, updatedAt, id] = args;
      const row = this.descriptions.get(id);
      if (!row) return { rows: [], changes: 0 };
      Object.assign(row, { body, note, author, updated_at: updatedAt });
      return { rows: [], changes: 1 };
    }
    if (sql.includes("AS agrees") && sql.includes("FROM description_fixes f")) {
      const pkg = String(args[0]);
      const rows = [...this.descriptions.values()]
        .filter((row) => row.pkg === pkg)
        .map((row) => ({
          id: row.id,
          created_at: row.created_at,
          ...FakeD1.tally(this.fixVotes, "fix_id", row.id),
        }));
      return { rows, changes: 0 };
    }
    if (sql.includes("UPDATE description_fixes SET applied")) {
      const [winner, pkg] = args;
      let changes = 0;
      for (const row of this.descriptions.values()) {
        if (row.pkg !== String(pkg)) continue;
        const applied = row.id === String(winner) ? 1 : 0;
        if (row.applied !== applied) changes += 1;
        row.applied = applied;
      }
      return { rows: [], changes };
    }

    // ------------------------------------------------ 读路由（snapshot-read.js）
    if (sql.includes("snapshot_metadata")) {
      const table = String(args[0]).startsWith("recommendations")
        ? "recommendations_snapshot"
        : "description_fixes_snapshot";
      return {
        rows: [{
          generation: "g1",
          row_count: this.snapshot[table].length,
          loaded_at: "2026-12-15T08:00:00.000000Z",
        }],
        changes: 0,
      };
    }
    if (sql.includes("count(*) AS n")) {
      const table = sql.includes("recommendations_snapshot")
        ? "recommendations_snapshot"
        : "description_fixes_snapshot";
      return { rows: [{ n: this.snapshot[table].length }], changes: 0 };
    }
    if (sql.includes("FROM recommendations_visible") || sql.includes("FROM description_fixes_visible")) {
      const name = sql.includes("FROM recommendations_visible")
        ? "recommendations_visible"
        : "description_fixes_visible";
      let rows = this.viewRows(name);
      let index = 0;
      // 两段式列表读的第二段：`WHERE <主键> IN (?,?,…)`，先吃掉主键绑定，再按原顺序吃过滤条件。
      const inMatch = sql.match(/WHERE (\w+) IN \(([?, ]+)\)/);
      if (inMatch) {
        const field = inMatch[1];
        const n = (inMatch[2].match(/\?/g) ?? []).length;
        const wanted = args.slice(index, index + n);
        index += n;
        rows = rows.filter((row) => wanted.includes(row[field]));
      }
      if (sql.includes("category = ?")) {
        const wanted = args[index++];
        rows = rows.filter((row) => row.category === wanted);
      }
      if (sql.includes("pkg = ?")) {
        const wanted = args[index++];
        rows = rows.filter((row) => row.pkg === wanted);
      }
      if (sql.includes("source_id_order < ?")) {
        const before = args[index++];
        rows = rows.filter((row) => row.source_id_order < before);
      }
      const limit = args[index];
      rows.sort((a, b) => b.source_id_order.localeCompare(a.source_id_order));
      return { rows: rows.slice(0, limit), changes: 0 };
    }
    return { rows: [], changes: 0 };
  }

  /** 投影种子：一条已上榜的推荐条目。 */
  seedRecommendation({ id = "58", name = "rec58", url = "https://github.com/someone/other", category = "tools", agrees = 1, disagrees = 0 } = {}) {
    this.snapshot.recommendations_snapshot.push({
      id, source_id_order: order(id), name, url, category, summary: "s", license: "MIT",
      author: "A", author_id: "10001", icon: "", applied: 1,
      created_at: "2026-12-14T00:00:00.000000Z", updated_at: "2026-12-14T00:00:00.000000Z",
      agrees, disagrees, snapshot_generation: "g1",
    });
  }

  /** 投影种子：一条描述修正。 */
  seedDescriptionFix({
    id = "30", pkg = "pkg.a", body = "published fix", agrees = 4, disagrees = 0, authorId = "10001",
  } = {}) {
    this.snapshot.description_fixes_snapshot.push({
      id, source_id_order: order(id), pkg, body, note: "", author: "A", author_id: authorId,
      applied: 1, agrees, disagrees,
      created_at: "2026-12-13T00:00:00.000000Z", updated_at: "2026-12-13T00:00:00.000000Z",
      snapshot_generation: "g1",
    });
  }
}

function env(db, overrides = {}) {
  return { DB: db, IDENTITY_HMAC_SECRET: SECRET, ...overrides };
}

function call(db, path, {
  method = "POST", token = TOKEN, body, ip = IP, contentType = "application/json", opts = {},
  resolveIcon, uploadIcon,
} = {}) {
  const headers = {};
  if (contentType !== null) headers["Content-Type"] = contentType;
  if (token !== null) headers.Authorization = `Bearer ${token}`;
  if (ip !== null) headers["CF-Connecting-IP"] = ip;
  const request = new Request(`https://edge.test${path}`, {
    method,
    headers,
    body: body === undefined ? undefined : (typeof body === "string" ? body : JSON.stringify(body)),
  });
  const options = {};
  if (resolveIcon) options.resolveIcon = resolveIcon;
  if (uploadIcon) options.uploadIcon = uploadIcon;
  return submitWrite(request, env(db, opts), options);
}

/** 读侧的请求形状与 `index.test.js` / `snapshot-read.test.js` 一致：只给 DB。 */
function read(db, path) {
  const kind = path.startsWith(RECOMMEND) ? "recommendations" : "descriptionFixes";
  return readSnapshot(new Request(`https://edge.test${path}`, { method: "GET" }), { DB: db }, kind);
}

const recommendation = {
  p_name: "V3",
  p_url: GITHUB_URL,
  p_summary: "一个应用",
  p_category: "system",
  p_license: "MIT",
  p_author: "提交人",
  p_author_id: "99999",
  p_token: TOKEN,
};

const descriptionFix = {
  p_pkg: "com.aistra.hail",
  p_body: "冻结工具，界面简单",
  p_note: "老描述还在讲 2023 年的版本",
  p_author: "提交人",
  p_author_id: "99999",
  p_token: TOKEN,
};

describe("routing", () => {
  it("leaves an unknown path, and every GET/HEAD on its own paths, to the caller", async () => {
    const db = new FakeD1();
    expect(await call(db, "/api/v1/plans")).toBeNull();
    expect(await call(db, RECOMMEND, { method: "GET" })).toBeNull();
    expect(await call(db, RECOMMEND, { method: "HEAD" })).toBeNull();
    expect(await call(db, DESCRIPTION, { method: "GET" })).toBeNull();
    expect(await call(db, DESCRIPTION, { method: "HEAD" })).toBeNull();
    // 读请求不该写任何东西。
    expect(db.recommendations.size).toBe(0);
    expect(db.throttle.size).toBe(0);
  });

  it("rejects other methods with 405 and an Allow header", async () => {
    const response = await call(new FakeD1(), RECOMMEND, { method: "PUT", body: recommendation });
    expect(response.status).toBe(405);
    expect(response.headers.get("Allow")).toBe("POST");
    expect(await response.json()).toEqual({ error: "method_not_allowed" });
  });
});

describe("identity", () => {
  it.each([RECOMMEND, DESCRIPTION])("refuses an unauthenticated submission on %s", async (path) => {
    const db = new FakeD1();
    const response = await call(db, path, {
      token: null, body: path === RECOMMEND ? recommendation : descriptionFix,
    });

    expect(response.status).toBe(401);
    expect(await response.json()).toEqual({ error: "identity_required" });
    expect(db.recommendations.size).toBe(0);
    expect(db.descriptions.size).toBe(0);
  });

  it("refuses a banned principal", async () => {
    const db = new FakeD1({ banned: true });
    const response = await call(db, RECOMMEND, { body: recommendation });

    expect(response.status).toBe(403);
    expect(await response.json()).toEqual({ error: "banned" });
    expect(db.recommendations.size).toBe(0);
  });

  it("takes the author from the token, never from the body", async () => {
    const db = new FakeD1();
    const response = await call(db, RECOMMEND, { body: recommendation });

    expect(response.status).toBe(200);
    const stored = [...db.recommendations.values()][0];
    // `p_author_id` 是自报的 99999，落库的是解析出来的 principal。
    expect(stored.author_id).toBe(USER_ID);
    // 显示名是署名，不是身份，照原文原样落库。
    expect(stored.author).toBe("提交人");
  });
});

describe("request shape", () => {
  it.each([RECOMMEND, DESCRIPTION])("refuses a non-JSON content type and broken JSON on %s", async (path) => {
    const db = new FakeD1();
    const body = path === RECOMMEND ? recommendation : descriptionFix;

    expect((await call(db, path, { body, contentType: "text/plain" })).status).toBe(415);
    const broken = await call(db, path, { body: "{" });
    expect(broken.status).toBe(400);
    expect(await broken.json()).toEqual({ error: "invalid_json" });
    const huge = await call(db, path, { body: { ...body, p_body: "x".repeat(64 * 1024) } });
    expect(huge.status).toBe(413);
  });
});

describe("recommendation submissions", () => {
  it("names the field when the name or the link is missing", async () => {
    const db = new FakeD1();
    for (const [body, field] of [
      [{ ...recommendation, p_name: "" }, "name"],
      [{ ...recommendation, p_name: 42 }, "name"],
      [{ ...recommendation, p_url: "   " }, "url"],
      [{ ...recommendation, p_url: undefined }, "url"],
    ]) {
      const response = await call(db, RECOMMEND, { body });
      expect(response.status).toBe(400);
      expect(await response.json()).toEqual({ error: "invalid_body", field });
    }
    expect(db.recommendations.size).toBe(0);
  });

  it("refuses anything that is not a GitHub project root", async () => {
    const db = new FakeD1();
    const refused = [
      "http://github.com/owner/repo",
      "https://github.com/owner",
      "https://github.com/owner/repo/tree/main",
      "https://github.com/owner/repo/",
      "https://github.com/-owner/repo",
      "https://github.com/owner/repo.git.git",
      "https://github.com/owner/..",
      "https://github.com/owner/.",
      // 超长链接：原文先 `left(…, 300)` 再校验，所以截断之后多出来的那一段路径就是拦下它的地方。
      `${GITHUB_URL}/tree/main/${"x".repeat(300)}`,
    ];
    for (const url of refused) {
      const response = await call(db, RECOMMEND, { body: { ...recommendation, p_url: url } });
      expect(response.status).toBe(400);
      expect(await response.json()).toEqual({
        error: "invalid_url", message: "recommendation must link a GitHub project or https website",
      });
    }
    expect(db.recommendations.size).toBe(0);
  });

  it("accepts an https website as a recommendation so closed-source apps can enter the same vote queue", async () => {
    const db = new FakeD1();
    const response = await call(db, RECOMMEND, {
      body: { ...recommendation, p_name: "官网应用", p_url: "https://example.com/app" },
    });
    expect(response.status).toBe(200);
    expect([...db.recommendations.values()][0]).toMatchObject({
      name: "官网应用", url: "https://example.com/app",
    });
  });

  it("stores the submission with the client's own parameter names and answers its id", async () => {
    const db = new FakeD1();
    const response = await call(db, RECOMMEND, { body: recommendation });

    expect(response.status).toBe(200);
    const answered = await response.json();
    // 客户端按 `jsonObject["id"].jsonPrimitive.longOrNull` 读，所以 id 必须是能当 long 读的数字。
    expect(Number.isSafeInteger(answered.id)).toBe(true);
    const stored = [...db.recommendations.values()][0];
    expect(stored).toMatchObject({
      id: String(answered.id),
      name: "V3",
      url: GITHUB_URL,
      category: "system",
      summary: "一个应用",
      license: "MIT",
      author_id: USER_ID,
      applied: 0,
    });
    // 落库的时间是 0007/0010 那个 27 位定长形状。
    expect(stored.created_at).toMatch(/^\d{4}-\d{2}-\d{2}T\d{2}:\d{2}:\d{2}\.\d{6}Z$/);
  });

  it("falls back to tools for a category outside the six, and truncates like left()", async () => {
    const db = new FakeD1();
    await call(db, RECOMMEND, {
      body: {
        ...recommendation,
        p_category: "MUSIC",
        p_name: "N".repeat(80),
        p_summary: "S".repeat(400),
        p_license: "L".repeat(60),
        p_author: "A".repeat(80),
      },
    });

    const stored = [...db.recommendations.values()][0];
    expect(stored.category).toBe("tools");
    expect(stored.name).toHaveLength(60);
    expect(stored.summary).toHaveLength(300);
    expect(stored.license).toHaveLength(40);
    expect(stored.author).toHaveLength(60);
  });

  it("keeps the privilege category for community submissions", async () => {
    const db = new FakeD1();
    const response = await call(db, RECOMMEND, {
      body: { ...recommendation, p_category: "privilege" },
    });

    expect(response.status).toBe(200);
    expect([...db.recommendations.values()][0].category).toBe("privilege");
  });

  it("accepts the short parameter names too", async () => {
    const db = new FakeD1();
    const response = await call(db, RECOMMEND, {
      body: { name: "V3", url: GITHUB_URL, category: "system" },
    });
    expect(response.status).toBe(200);
    expect([...db.recommendations.values()][0]).toMatchObject({ name: "V3", category: "system" });
  });

  it("edits the pending entry the same identity already filed for that project", async () => {
    const db = new FakeD1();
    const first = await (await call(db, RECOMMEND, { body: recommendation })).json();
    const second = await call(db, RECOMMEND, {
      body: { ...recommendation, p_name: "V3 改名", p_summary: "新的介绍" },
    });

    expect(second.status).toBe(200);
    // 不是新增一行，而是改写原来那条：id 相同、行数还是 1。
    expect((await second.json()).id).toBe(first.id);
    expect(db.recommendations.size).toBe(1);
    expect(db.recommendations.get(String(first.id))).toMatchObject({
      name: "V3 改名", summary: "新的介绍",
    });
  });

  it("refuses a second project row with 409 when somebody already filed it", async () => {
    const db = new FakeD1();
    db.seedRecommendation({ url: GITHUB_URL });
    const response = await call(db, RECOMMEND, { body: recommendation });

    expect(response.status).toBe(409);
    expect(await response.json()).toEqual({
      error: "duplicate", message: "这个软件已经在推荐列表里了，不用重复提交",
    });
    expect(db.recommendations.size).toBe(0);
  });

  it("still edits my own pending entry when the project is already listed by me", async () => {
    const db = new FakeD1();
    const first = await (await call(db, RECOMMEND, { body: recommendation })).json();
    // 别人对同一个项目再提：拒绝；我自己再提：改我那一条（原文先找「自己那条」再判占用）。
    const other = await call(db, RECOMMEND, { body: recommendation, token: OTHER_TOKEN });
    expect(other.status).toBe(409);

    const mine = await call(db, RECOMMEND, { body: { ...recommendation, p_name: "V3 v2" } });
    expect(mine.status).toBe(200);
    expect((await mine.json()).id).toBe(first.id);
  });

  it("stores the resolved icon overlay before answering and never blocks upload when resolution fails", async () => {
    const db = new FakeD1();
    const icon = "https://raw.githubusercontent.com/owner/repo/abc/app/src/main/res/mipmap-xxxhdpi/ic_launcher.png";
    const seen = [];
    const response = await call(db, RECOMMEND, {
      body: recommendation,
      resolveIcon: async (url) => { seen.push(url); return icon; },
    });
    expect(response.status).toBe(200);
    const id = String((await response.json()).id);
    expect(seen).toEqual([GITHUB_URL]);
    expect(db.iconOverlays.get(id)).toMatchObject({ icon });

    const failed = await call(new FakeD1(), RECOMMEND, {
      body: recommendation,
      resolveIcon: async () => { throw new Error("network down"); },
    });
    expect(failed.status).toBe(200);
  });

  it("hosts the resolved icon on the image bed and falls back to the raw URL", async () => {
    const db = new FakeD1();
    const raw = "https://raw.githubusercontent.com/owner/repo/abc/ic_launcher.png";
    const hosted = "https://cloudflare-imgbed-erh.pages.dev/file/unicanta/推荐图标/owner-repo.png";
    const uploaded = [];
    const response = await call(db, RECOMMEND, {
      body: recommendation,
      resolveIcon: async () => raw,
      uploadIcon: async (icon, url, id) => { uploaded.push({ icon, url, id }); return hosted; },
    });
    expect(response.status).toBe(200);
    const id = String((await response.json()).id);
    expect(uploaded).toEqual([{ icon: raw, url: GITHUB_URL, id }]);
    expect(db.iconOverlays.get(id)).toMatchObject({ icon: hosted });

    const fallbackDb = new FakeD1();
    const fallback = await call(fallbackDb, RECOMMEND, {
      body: recommendation,
      resolveIcon: async () => raw,
      uploadIcon: async () => null,
    });
    expect(fallback.status).toBe(200);
    const fallbackId = String((await fallback.json()).id);
    expect(fallbackDb.iconOverlays.get(fallbackId)).toMatchObject({ icon: raw });
  });
});

describe("recommendation settlement", () => {
  it("settles a pending entry whose github url has uppercase letters", async () => {
    const db = new FakeD1();
    const id = "1797487515405212";
    const url = "https://github.com/henry-97/MineApp";
    db.recommendations.set(id, {
      id, name: "MineAPP", url, category: "tools", summary: "s", license: "MIT",
      author: "A", author_id: USER_ID, applied: 0,
      created_at: "2026-12-17T06:05:15.405000Z", updated_at: "2026-12-17T06:05:15.405000Z",
    });
    for (let index = 0; index < 10; index += 1) {
      db.recommendVotes.set(`voter-${index}`, {
        suggestion_id: id, voter: `voter-${index}`, agree: 1, created_at: "2026-12-28T00:00:00.000000Z",
      });
    }

    await settleRecommendations(env(db), url);

    expect(db.recommendations.get(id).applied).toBe(1);
  });
});

describe("description fix submissions", () => {
  it("names the field when the package or the body is missing", async () => {
    const db = new FakeD1();
    for (const [body, field] of [
      [{ ...descriptionFix, p_pkg: "" }, "pkg"],
      [{ ...descriptionFix, p_body: "  " }, "body"],
      [{ ...descriptionFix, p_body: 7 }, "body"],
      [{ ...descriptionFix, p_pkg: undefined }, "pkg"],
    ]) {
      const response = await call(db, DESCRIPTION, { body });
      expect(response.status).toBe(400);
      expect(await response.json()).toEqual({ error: "invalid_body", field });
    }
    expect(db.descriptions.size).toBe(0);
  });

  it("stores the rewrite and keeps the 27-character timestamp shape", async () => {
    const db = new FakeD1();
    const response = await call(db, DESCRIPTION, { body: descriptionFix });

    expect(response.status).toBe(200);
    const answered = await response.json();
    const stored = [...db.descriptions.values()][0];
    expect(stored).toMatchObject({
      id: String(answered.id),
      pkg: "com.aistra.hail",
      body: "冻结工具，界面简单",
      note: "老描述还在讲 2023 年的版本",
      author_id: USER_ID,
      applied: 0,
    });
    expect(stored.updated_at).toMatch(/^\d{4}-\d{2}-\d{2}T\d{2}:\d{2}:\d{2}\.\d{6}Z$/);
  });

  it("replaces my own pending rewrite instead of stacking a second one", async () => {
    const db = new FakeD1();
    const first = await (await call(db, DESCRIPTION, { body: descriptionFix })).json();
    const second = await call(db, DESCRIPTION, {
      body: { ...descriptionFix, p_body: "第二版描述", p_note: "" },
    });

    expect(second.status).toBe(200);
    expect((await second.json()).id).toBe(first.id);
    expect(db.descriptions.size).toBe(1);
    expect(db.descriptions.get(String(first.id))).toMatchObject({
      body: "第二版描述", note: "",
    });
  });

  it("lets a second identity file its own rewrite of the same package", async () => {
    const db = new FakeD1();
    const mine = await (await call(db, DESCRIPTION, { body: descriptionFix })).json();
    const theirs = await call(db, DESCRIPTION, {
      body: descriptionFix, token: OTHER_TOKEN,
    });

    expect(theirs.status).toBe(200);
    expect((await theirs.json()).id).not.toBe(mine.id);
    expect(db.descriptions.size).toBe(2);
  });

  it("truncates an over-long body to 4000 characters like left() instead of refusing it", async () => {
    const db = new FakeD1();
    const response = await call(db, DESCRIPTION, { body: { ...descriptionFix, p_body: "修".repeat(5000) } });

    expect(response.status).toBe(200);
    expect([...db.descriptions.values()][0].body).toHaveLength(4000);
  });
});

describe("description fix settlement", () => {
  it("needs 10 total votes and 80% agreement, so 8/10 passes while 7/10 fails", async () => {
    const db = new FakeD1();
    const written = await (await call(db, DESCRIPTION, { body: descriptionFix })).json();
    const id = String(written.id);
    const setVotes = (agrees, disagrees) => {
      db.fixVotes.clear();
      for (let index = 0; index < agrees; index += 1) {
        db.fixVotes.set(`${id}\u0000a${index}`, { fix_id: id, voter: `a${index}`, agree: 1 });
      }
      for (let index = 0; index < disagrees; index += 1) {
        db.fixVotes.set(`${id}\u0000d${index}`, { fix_id: id, voter: `d${index}`, agree: 0 });
      }
    };

    setVotes(7, 3);
    await settleDescriptionFixes(env(db), "com.aistra.hail");
    expect(db.descriptions.get(id).applied).toBe(0);

    setVotes(8, 2);
    await settleDescriptionFixes(env(db), "com.aistra.hail");
    expect(db.descriptions.get(id).applied).toBe(1);
  });
});

describe("description fix withdrawals", () => {
  it("lets the author remove their own pending fix and its votes", async () => {
    const db = new FakeD1();
    const written = await (await call(db, DESCRIPTION, { body: descriptionFix })).json();
    db.fixVotes.set(`${written.id}\u000010009`, {
      fix_id: String(written.id), voter: OTHER_ID, agree: 1,
    });

    const response = await call(db, DESCRIPTION_DELETE, { body: { p_id: written.id } });

    expect(response.status).toBe(200);
    expect(await response.json()).toEqual({ ok: true });
    expect(db.descriptions.size).toBe(0);
    expect(db.fixVotes.size).toBe(0);
    expect(db.fixDeletions.has(String(written.id))).toBe(true);
    const readBack = await (await read(db, `${DESCRIPTION}?package=com.aistra.hail`)).json();
    expect(readBack.items).toEqual([]);
  });

  it("hides a projected fix behind a tombstone without touching the snapshot", async () => {
    const db = new FakeD1();
    db.seedDescriptionFix({ id: "31", pkg: "pkg.a", authorId: USER_ID });

    const response = await call(db, DESCRIPTION_DELETE, { body: { p_id: "31" } });

    expect(response.status).toBe(200);
    expect(await response.json()).toEqual({ ok: true });
    expect(db.snapshot.description_fixes_snapshot).toHaveLength(1);
    expect(db.fixDeletions.has("31")).toBe(true);
    const readBack = await (await read(db, `${DESCRIPTION}?package=pkg.a`)).json();
    expect(readBack.items).toEqual([]);
  });

  it("refuses to remove somebody else's fix", async () => {
    const db = new FakeD1();
    const written = await (await call(db, DESCRIPTION, { body: descriptionFix })).json();

    const response = await call(db, DESCRIPTION_DELETE, {
      body: { p_id: written.id }, token: OTHER_TOKEN,
    });

    expect(response.status).toBe(403);
    expect(await response.json()).toMatchObject({ ok: false });
    expect(db.descriptions.has(String(written.id))).toBe(true);
    expect(db.fixDeletions.size).toBe(0);
  });

  it("answers success again when the same fix is withdrawn twice", async () => {
    const db = new FakeD1();
    const written = await (await call(db, DESCRIPTION, { body: descriptionFix })).json();
    await call(db, DESCRIPTION_DELETE, { body: { p_id: written.id } });

    const again = await call(db, DESCRIPTION_DELETE, { body: { p_id: written.id } });

    expect(again.status).toBe(200);
    expect(await again.json()).toEqual({ ok: true });
  });
});

describe("rate limit", () => {
  it("refuses the 6th submission in the same minute", async () => {
    const db = new FakeD1();
    for (let index = 0; index < 5; index += 1) {
      const ok = await call(db, DESCRIPTION, { body: { ...descriptionFix, p_pkg: `pkg.${index}` } });
      expect(ok.status).toBe(200);
    }
    const limited = await call(db, DESCRIPTION, { body: { ...descriptionFix, p_pkg: "pkg.over" } });

    expect(limited.status).toBe(429);
    const body = await limited.json();
    expect(body.error).toBe("rate_limited");
    expect(body.retryAfter).toBeGreaterThanOrEqual(1);
    expect(body.retryAfter).toBeLessThanOrEqual(60);
    expect(db.descriptions.size).toBe(5);
  });

  it("counts the IP as well, so switching identities does not reset it", async () => {
    const db = new FakeD1();
    for (let index = 0; index < 5; index += 1) {
      const token = index % 2 === 0 ? TOKEN : OTHER_TOKEN;
      const ok = await call(db, DESCRIPTION, { body: { ...descriptionFix, p_pkg: `pkg.${index}` }, token });
      expect(ok.status).toBe(200);
    }
    const limited = await call(db, DESCRIPTION, { body: { ...descriptionFix, p_pkg: "pkg.over" } });
    expect(limited.status).toBe(429);
  });

  it("keeps the two buckets apart", async () => {
    const db = new FakeD1();
    for (let index = 0; index < 5; index += 1) {
      await call(db, DESCRIPTION, { body: { ...descriptionFix, p_pkg: `pkg.${index}` } });
    }
    expect((await call(db, DESCRIPTION, { body: descriptionFix })).status).toBe(429);
    // 另一个桶还是满额度。
    expect((await call(db, RECOMMEND, { body: recommendation })).status).toBe(200);
  });
});

describe("read back through the real read route", () => {
  it("publishes a submitted recommendation next to the projection", async () => {
    const db = new FakeD1();
    db.seedRecommendation();
    const written = await (await call(db, RECOMMEND, { body: recommendation })).json();

    const response = await read(db, `${RECOMMEND}?limit=10`);
    expect(response.status).toBe(200);
    const body = await response.json();
    // 本地 id 是 16 位，补零后的 source_id_order 比上游 id 大，所以排在最前（最新）。
    expect(body.items.map((row) => row.id)).toEqual([String(written.id), "58"]);
    expect(body.items[0]).toMatchObject({
      name: "V3", url: GITHUB_URL, category: "system", author_id: USER_ID,
      applied: false, agrees: 0, disagrees: 0, icon: "",
    });
    // 投影那一条原样还在。
    expect(body.items[1]).toMatchObject({ id: "58", name: "rec58", applied: true });
  });

  it("publishes a submitted description fix and keeps the package filter working", async () => {
    const db = new FakeD1();
    db.seedDescriptionFix();
    const written = await (await call(db, DESCRIPTION, { body: descriptionFix })).json();

    const response = await read(db, `${DESCRIPTION}?package=com.aistra.hail`);
    expect(response.status).toBe(200);
    const body = await response.json();
    expect(body.items.map((row) => row.id)).toEqual([String(written.id)]);
    expect(body.items[0]).toMatchObject({
      pkg: "com.aistra.hail", body: "冻结工具，界面简单", applied: false, agrees: 0, disagrees: 0,
    });

    // 换一个包：投影那条还在，本地这条不属于它。
    const other = await (await read(db, `${DESCRIPTION}?package=pkg.a`)).json();
    expect(other.items.map((row) => row.id)).toEqual(["30"]);
  });

  it("counts a local vote on a projected row on top of the projected baseline", async () => {
    const db = new FakeD1();
    db.seedRecommendation({ id: "58", agrees: 1, disagrees: 0 });
    db.recommendVotes.set("58\u000010003", { suggestion_id: "58", voter: "10003", agree: 1 });

    const body = await (await read(db, `${RECOMMEND}?limit=10`)).json();
    // 与 `vote-write.js` 回给客户端的是同一个式子：基线 + 本机行数。
    expect(body.items[0]).toMatchObject({ id: "58", agrees: 2, disagrees: 0 });
  });
});
