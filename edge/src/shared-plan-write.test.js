// 分享方案（edge/src/shared-plan-write.js）的套件，与其余 edge 测试一样用 vitest（CI 跑 `npm test`）。
//
// FakeD1 和 post-write.test.js / submit-write.test.js 里那个同源，是「协议/状态机替身」，不是 SQLite
// 模拟器：它只证明 Worker 的分支与参数绑定，不证明真实 D1 的 SQL 语法与约束。真引擎那一半见
// `edge/scripts/verify-writes-sqlite.mjs`（0001…0029 全量应用）与 `session-tasks/` 里的一次性探针。
import { describe, expect, it } from "vitest";

import { hmacFingerprint } from "./identity.js";
import { sharedPlanWrite } from "./shared-plan-write.js";

const SECRET = "fixture-identity-hmac-secret-with-more-than-32-characters";
const TOKEN = "fixture-shared-plan-token-0001";
const OTHER_TOKEN = "fixture-shared-plan-token-0002";
const USER_ID = "10003";
const OTHER_ID = "10009";
const IP = "203.0.113.7";

const FINGERPRINT = await hmacFingerprint(SECRET, "token", TOKEN);
const OTHER_FINGERPRINT = await hmacFingerprint(SECRET, "token", OTHER_TOKEN);

const LIST_PATH = "/api/v1/shared-plans";
const ADD_PATH = "/api/v1/shared-plans/add";
const VOTE_PATH = "/api/v1/shared-plans/vote";
const VOTERS_PATH = "/api/v1/shared-plans/voters";
// 复数读、单数写，两个不同路径。
const COMMENTS_PATH = "/api/v1/shared-plans/comments";
const COMMENT_PATH = "/api/v1/shared-plans/comment";
const UPDATE_PATH = "/api/v1/shared-plans/update";
const DELETE_PATH = "/api/v1/shared-plans/delete";

function utcMicros(ms) {
  const iso = new Date(ms).toISOString();
  return `${iso.slice(0, 19)}${iso.slice(19, 23)}000Z`;
}

/** 客户端真正发的图标：`icon565:48:<base64>`（48×48 RGB565 大端），base64 6144 字符，整串 6155。 */
function iconPayload() {
  return `icon565:48:${"A".repeat(6144)}`;
}

/** 预算用例用：整串正好 6144 字符（11 字符前缀 + 6133 字符 base64），80000 / 6144 ≈ 13 个。 */
function budgetIcon(padding = 0) {
  return `icon565:48:${"B".repeat(6144 - 11 + padding)}`;
}

/**
 * 限速窗口是「对齐到整分钟的 60 秒」，所以 21 次连发如果正好跨过分钟边界，计数会被清零、永远打不满。
 * 只剩不到半秒就等到下一分钟再开始 —— 21 次调用只要几十毫秒，这样就不会偶发红。
 */
async function waitForFreshWindow() {
  const remaining = 60_000 - (Date.now() % 60_000);
  if (remaining < 500) await new Promise((resolve) => setTimeout(resolve, remaining + 20));
}

class FakeD1 {
  constructor({ banned = false } = {}) {
    this.banned = banned;
    this.plans = new Map();
    this.votes = new Map();
    this.comments = new Map();
    this.settings = new Map();
    this.principals = new Map([
      [USER_ID, { display_name: "当前用户" }],
      [OTHER_ID, { display_name: "另一位用户" }],
    ]);
    this.throttle = new Map();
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
        return db.exec(sql, args).rows[0] ?? null;
      },
      async run() {
        const result = db.exec(sql, args);
        return { success: true, meta: { changes: result.changes } };
      },
      async all() {
        return { results: db.exec(sql, args).rows };
      },
      _sql: sql,
      _args: () => args,
    };
  }

  async batch(statements) {
    const results = [];
    for (const statement of statements) {
      const result = this.exec(statement._sql, statement._args());
      if (statement._sql.includes("INSERT INTO shared_plans")) {
        const [id, title, summary, appsJson, author, authorId, model, rom, createdAt, updatedAt] = statement._args();
        if (result.changes === 1) {
          this.plans.set(String(id), { id: String(id), title, summary, apps_json: appsJson, author, author_id: authorId, model, rom, created_at: createdAt, updated_at: updatedAt, origin: "local" });
          this.settings.set(String(id), { visibility: "public", cover_image: "" });
        }
      }
      results.push({ success: true, meta: { changes: result.changes } });
    }
    return results;
  }

  /** 直接种一行（排序 / 票数这类断言要能控制时间与票，不必绕着端点走）。 */
  seed({ id, title = "t", createdAt, updatedAt, recommends = 0, authorId = USER_ID }) {
    const stamp = createdAt ?? utcMicros(Date.now());
    this.plans.set(String(id), {
      id: String(id),
      title,
      summary: "",
      apps_json: JSON.stringify([{ package: "com.x", name: "X", icon: "" }]),
      author: "某甲",
      author_id: authorId,
      model: "",
      rom: "",
      created_at: stamp,
      updated_at: updatedAt ?? stamp,
      origin: "local",
    });
    for (let index = 0; index < recommends; index += 1) {
      this.votes.set(`${id}\u0000seed-${index}`, { plan_id: String(id), voter: `seed-${index}` });
    }
  }

  /** 直接种一条评论（hidden / 时间这类断言要能控制，不必绕着端点走）。 */
  seedComment({ id, planId, body = "某条评论", hidden = 0, createdAt, authorId = OTHER_ID }) {
    this.comments.set(String(id), {
      id: String(id),
      plan_id: String(planId),
      author: "",
      author_id: authorId,
      body,
      model: "",
      created_at: createdAt ?? utcMicros(Date.now()),
      hidden,
    });
  }

  exec(sql, args) {
    if (sql.includes("FROM identity_ban")) {
      return { rows: this.banned ? [{ user_id: USER_ID }] : [], changes: 0 };
    }
    if (sql.includes("identity_credential_fingerprint")) {
      const known = new Map([
        [FINGERPRINT, { user_id: USER_ID, display_name: "", kind: "token" }],
        [OTHER_FINGERPRINT, { user_id: OTHER_ID, display_name: "", kind: "token" }],
      ]);
      const row = known.get(args[0]);
      return { rows: row ? [row] : [], changes: 0 };
    }
    if (sql.includes("INSERT INTO write_throttle")) {
      const [bucket, key, windowStart] = args;
      const id = `${bucket}\u0000${key}`;
      const previous = this.throttle.get(id);
      const count = previous && Number(previous.window_start) === Number(windowStart) ? previous.count + 1 : 1;
      this.throttle.set(id, { window_start: Number(windowStart), count });
      return { rows: [{ count }], changes: 1 };
    }
    // 列表那一条必须排在下面「按 id 查存在」之前：它也含 `FROM shared_plans`。
    if (sql.includes("FROM shared_plans s")) {
      const voter = String(args[0] ?? "");
      const rows = [...this.plans.values()].map((row) => {
        const recommends = [...this.votes.values()].filter((vote) => vote.plan_id === row.id).length;
        const comments = [...this.comments.values()]
          .filter((comment) => comment.plan_id === row.id && Number(comment.hidden) === 0).length;
        const mine = voter !== "" && this.votes.has(`${row.id}\u0000${voter}`) ? 1 : 0;
        const settings = this.settings.get(row.id) ?? { visibility: "public", cover_image: "" };
        const ownerForBadge = String(args[2] ?? "");
        const ownerFilter = String(args[4] ?? "");
        const viewerOwner = String(args[5] ?? "");
        const canSee = settings.visibility === "public" || (ownerFilter !== "" && row.author_id === viewerOwner);
        return canSee ? {
          ...row,
          ...settings,
          recommends,
          comments,
          mine,
          is_owner: ownerForBadge !== "" && row.author_id === ownerForBadge ? 1 : 0,
        } : null;
      });
      const visibleRows = rows.filter(Boolean);
      visibleRows.sort((left, right) => {
        if (right.recommends !== left.recommends) return right.recommends - left.recommends;
        return String(left.created_at) < String(right.created_at) ? 1 : -1;
      });
      return { rows: visibleRows.slice(0, 60), changes: 0 };
    }
    if (sql.includes("FROM shared_plans AS s")) {
      const row = this.plans.get(String(args[0]));
      if (!row) return { rows: [], changes: 0 };
      const settings = this.settings.get(row.id) ?? { visibility: "public" };
      return { rows: [{ author_id: row.author_id, visibility: settings.visibility }], changes: 0 };
    }
    if (sql.includes("FROM shared_plan_votes v")) {
      const rows = [...this.votes.values()]
        .filter((vote) => vote.plan_id === String(args[0]))
        .map((vote) => ({
          user_id: vote.voter,
          display_name: this.principals.get(vote.voter)?.display_name ?? "",
          created_at: vote.created_at ?? "",
        }));
      rows.sort((left, right) => {
        if (left.created_at !== right.created_at) return left.created_at.localeCompare(right.created_at);
        return left.user_id.localeCompare(right.user_id);
      });
      return { rows, changes: 0 };
    }
    if (sql.includes("SELECT author_id FROM shared_plans WHERE id = ?")) {
      const row = this.plans.get(String(args[0])) ?? (this.lastInsertedId === String(args[0]) ? { author_id: USER_ID } : null);
      if (row) this.ownerLookup = { ...row };
      return { rows: row ? [{ author_id: row.author_id }] : [], changes: 0 };
    }
    if (sql.includes("SELECT 1 AS one FROM shared_plans WHERE id = ?")) {
      return { rows: this.plans.has(String(args[0])) ? [{ one: 1 }] : [], changes: 0 };
    }
    if (sql.includes("UPDATE shared_plans")) {
      const [title, summary, appsJson, updatedAt, id, authorId] = args;
      const row = this.plans.get(String(id)) ?? this.ownerLookup;
      if (!row || row.author_id !== authorId) return { rows: [], changes: 0 };
      this.plans.set(String(id), { ...row, title, summary, apps_json: appsJson, updated_at: updatedAt });
      this.lastUpdate = { id: String(id), authorId };
      return { rows: [{ id: String(id), author_id: authorId, changes: 1 }], changes: 1 };
    }
    if (sql.includes("INSERT INTO shared_plan_settings")) {
      const [id, visibility, coverImage] = args;
      if (!this.plans.has(String(id)) && this.lastUpdate?.id !== String(id)) return { rows: [], changes: 0 };
      this.settings.set(String(id), { visibility, cover_image: coverImage });
      return { rows: [], changes: 1 };
    }
    if (sql.includes("DELETE FROM shared_plan_settings")) {
      this.settings.delete(String(args[0]));
      return { rows: [], changes: 1 };
    }
    if (sql.includes("DELETE FROM shared_plan_comments")) {
      const planId = String(args[0]);
      for (const [id, comment] of this.comments) if (comment.plan_id === planId) this.comments.delete(id);
      return { rows: [], changes: 1 };
    }
    if (sql.includes("DELETE FROM shared_plan_votes")) {
      const planId = String(args[0]);
      for (const [key, vote] of this.votes) if (vote.plan_id === planId) this.votes.delete(key);
      return { rows: [], changes: 1 };
    }
    if (sql.includes("DELETE FROM shared_plans")) {
      const [id, owner] = args;
      const row = this.plans.get(String(id));
      if (!row || row.author_id !== owner) return { rows: [], changes: 0 };
      this.plans.delete(String(id));
      return { rows: [{ changes: 1 }], changes: 1 };
    }
    if (sql.includes("INSERT INTO shared_plans")) {
      const [id, title, summary, appsJson, author, authorId, model, rom, createdAt, updatedAt] = args;
      this.lastInsertedId = String(id);
      this.plans.set(String(id), {
        id: String(id), title, summary, apps_json: appsJson, author, author_id: authorId,
        model, rom, created_at: createdAt, updated_at: updatedAt, origin: "local",
      });
      this.settings.set(String(id), { visibility: "public", cover_image: "" });
      return { rows: [{ changes: 1 }], changes: 1 };
    }
    if (sql.includes("INSERT INTO shared_plan_votes")) {
      const [planId, voter, createdAt] = args;
      const key = `${planId}\u0000${voter}`;
      if (this.votes.has(key)) return { rows: [], changes: 0 };
      this.votes.set(key, { plan_id: String(planId), voter, created_at: createdAt });
      return { rows: [], changes: 1 };
    }
    if (sql.includes("SELECT count(*) AS recommends FROM shared_plan_votes")) {
      const total = [...this.votes.values()].filter((vote) => vote.plan_id === String(args[0])).length;
      return { rows: [{ recommends: total }], changes: 0 };
    }
    // 评论（0035）。计数的分支必须排在读之前：两条都含 `FROM shared_plan_comments`。
    if (sql.includes("SELECT count(*) AS comments FROM shared_plan_comments")) {
      const total = [...this.comments.values()]
        .filter((comment) => comment.plan_id === String(args[0]) && Number(comment.hidden) === 0).length;
      return { rows: [{ comments: total }], changes: 0 };
    }
    if (sql.includes("FROM shared_plan_comments")) {
      const rows = [...this.comments.values()]
        .filter((comment) => comment.plan_id === String(args[0]) && Number(comment.hidden) === 0)
        .map(({ hidden, ...rest }) => rest);
      rows.sort((left, right) => {
        if (left.created_at !== right.created_at) return String(left.created_at) < String(right.created_at) ? -1 : 1;
        return Number(left.id) - Number(right.id);
      });
      return { rows, changes: 0 };
    }
    if (sql.includes("INSERT INTO shared_plan_comments")) {
      const [id, planId, authorId, body, model, createdAt] = args;
      if (this.comments.has(String(id))) return { rows: [], changes: 0 };
      this.comments.set(String(id), {
        id: String(id), plan_id: String(planId), author: "", author_id: authorId,
        body, model, created_at: createdAt, hidden: 0,
      });
      return { rows: [], changes: 1 };
    }
    throw new Error(`unexpected SQL: ${sql.replace(/\s+/g, " ").slice(0, 120)}`);
  }
}

function makeEnv(db, extra = {}) {
  return { DB: db, IDENTITY_HMAC_SECRET: SECRET, ...extra };
}

function makeRequest(path, { method = "POST", body, token, contentType = "application/json", ip = IP } = {}) {
  const headers = { "CF-Connecting-IP": ip };
  if (contentType !== null) headers["Content-Type"] = contentType;
  if (token) headers.Authorization = `Bearer ${token}`;
  return new Request(`https://edge.test${path}`, {
    method,
    headers,
    body: body === undefined ? undefined : (typeof body === "string" ? body : JSON.stringify(body)),
  });
}

async function call(env, path, options) {
  const response = await sharedPlanWrite(makeRequest(path, options), env);
  if (response === null) return { status: 0, json: null, text: null };
  const text = await response.text();
  let json = null;
  try {
    json = text.length ? JSON.parse(text) : null;
  } catch {
    json = null;
  }
  return { status: response.status, json, text };
}

/** 客户端 `SharedPlanStore.add` 真正发的那一段（见 `SharedPlans.kt`），参数名一字不改。 */
function addBody(overrides = {}) {
  return {
    p_title: "AOSP 极简党",
    p_summary: "只留必要的那几样",
    p_apps: [
      { package: "com.aistra.hail", name: "Hail", icon: "" },
      { package: "com.termux", name: "Termux", icon: "" },
    ],
    p_author: "某甲",
    p_author_id: USER_ID,
    p_model: "Galaxy Z Fold8",
    p_rom: "One UI",
    p_visibility: "public",
    p_cover_image: "",
    p_token: TOKEN,
    ...overrides,
  };
}

describe("shared-plan-write dispatcher", () => {
  it("returns null for a path it does not serve", async () => {
    const env = makeEnv(new FakeD1());
    const answered = await sharedPlanWrite(makeRequest("/api/v1/nothing-here", { body: {} }), env);
    expect(answered).toBeNull();
  });

  it("returns null for GET / HEAD so the read side keeps the route", async () => {
    const env = makeEnv(new FakeD1());
    for (const method of ["GET", "HEAD"]) {
      const answered = await sharedPlanWrite(makeRequest(LIST_PATH, { method }), env);
      expect(answered).toBeNull();
    }
  });

  it("answers 405 on a method it does not serve", async () => {
    const env = makeEnv(new FakeD1());
    const answered = await sharedPlanWrite(makeRequest(LIST_PATH, { method: "DELETE", body: {} }), env);
    expect(answered.status).toBe(405);
    expect(answered.headers.get("Allow")).toBe("POST");
  });

  it("answers 503 without D1 and without the identity secret", async () => {
    const noDb = await call({ IDENTITY_HMAC_SECRET: SECRET }, LIST_PATH, { body: {} });
    expect(noDb.status).toBe(503);
    const noSecret = await call({ DB: new FakeD1() }, LIST_PATH, { body: {} });
    expect(noSecret.status).toBe(503);
  });
});

describe("shared-plan-write add (shared_plan_add)", () => {
  it("answers 401 without a header token", async () => {
    const env = makeEnv(new FakeD1());
    const result = await call(env, ADD_PATH, { body: addBody() });
    expect(result.status).toBe(401);
    expect(result.json.error).toBe("identity_required");
    expect(env.DB.plans.size).toBe(0);
  });

  it("answers 403 when the identity is banned", async () => {
    const env = makeEnv(new FakeD1({ banned: true }));
    const result = await call(env, ADD_PATH, { token: TOKEN, body: addBody() });
    expect(result.status).toBe(403);
    expect(env.DB.plans.size).toBe(0);
  });

  it("answers 415 when the content type is not JSON", async () => {
    const env = makeEnv(new FakeD1());
    const result = await call(env, ADD_PATH, { token: TOKEN, body: addBody(), contentType: "text/plain" });
    expect(result.status).toBe(415);
  });

  it("answers 400 when the list is not an array", async () => {
    const env = makeEnv(new FakeD1());
    const result = await call(env, ADD_PATH, { token: TOKEN, body: addBody({ p_apps: { package: "com.x" } }) });
    expect(result.status).toBe(400);
    expect(result.json).toMatchObject({ error: "invalid_body", field: "apps" });
  });

  it("answers 400 when a text field is absurdly long instead of silently truncating", async () => {
    const env = makeEnv(new FakeD1());
    const result = await call(env, ADD_PATH, { token: TOKEN, body: addBody({ p_title: "长".repeat(601) }) });
    expect(result.status).toBe(400);
    expect(result.json.field).toBe("title");
  });

  it("truncates a merely long title to 60 characters, like the original left()", async () => {
    const env = makeEnv(new FakeD1());
    const result = await call(env, ADD_PATH, { token: TOKEN, body: addBody({ p_title: "标".repeat(200) }) });
    expect(result.status).toBe(200);
    const stored = [...env.DB.plans.values()][0];
    expect(Array.from(stored.title)).toHaveLength(60);
  });

  it("answers JSON null for a blank title, like the original returns null", async () => {
    const env = makeEnv(new FakeD1());
    const result = await call(env, ADD_PATH, { token: TOKEN, body: addBody({ p_title: "   " }) });
    expect(result.status).toBe(200);
    expect(result.text).toBe("null");
    expect(env.DB.plans.size).toBe(0);
  });

  it("answers JSON null when every entry was dropped for having no package", async () => {
    const env = makeEnv(new FakeD1());
    const result = await call(env, ADD_PATH, {
      token: TOKEN,
      body: addBody({ p_apps: [{ package: "", name: "空包名" }, { name: "连包名字段都没有" }] }),
    });
    expect(result.text).toBe("null");
    expect(env.DB.plans.size).toBe(0);
  });

  it("drops the entries without a package but keeps the rest in order", async () => {
    const env = makeEnv(new FakeD1());
    const result = await call(env, ADD_PATH, {
      token: TOKEN,
      body: addBody({
        p_apps: [
          { package: "com.one", name: "One" },
          { package: "  ", name: "空" },
          { package: "com.two", name: "Two" },
        ],
      }),
    });
    expect(result.status).toBe(200);
    const stored = [...env.DB.plans.values()][0];
    expect(JSON.parse(stored.apps_json).map((app) => app.package)).toEqual(["com.one", "com.two"]);
  });

  it("keeps the icon565 icon in the format the client actually sends", async () => {
    const env = makeEnv(new FakeD1());
    const icon = iconPayload();
    await call(env, ADD_PATH, {
      token: TOKEN,
      body: addBody({ p_apps: [{ package: "com.aistra.hail", name: "Hail", icon }] }),
    });
    const stored = [...env.DB.plans.values()][0];
    expect(JSON.parse(stored.apps_json)[0].icon).toBe(icon);
  });

  it("still accepts the older icon64 icon, so an old client does not lose every icon", async () => {
    const env = makeEnv(new FakeD1());
    const icon = `icon64:64:${"A".repeat(6144)}`;
    await call(env, ADD_PATH, {
      token: TOKEN,
      body: addBody({ p_apps: [{ package: "com.old", name: "Old", icon }] }),
    });
    const stored = [...env.DB.plans.values()][0];
    expect(JSON.parse(stored.apps_json)[0].icon).toBe(icon);
  });

  it("stores a clear https icon URL and pending review status without touching the legacy icon budget", async () => {
    const env = makeEnv(new FakeD1());
    const icon = "https://303562915.github.io/unicanta/icons/hail.png";
    await call(env, ADD_PATH, {
      token: TOKEN,
      body: addBody({ p_apps: [{
        package: "com.aistra.hail", name: "Hail", icon,
        url: "https://github.com/aistra0528/Hail", status: "pending",
      }] }),
    });
    const stored = JSON.parse([...env.DB.plans.values()][0].apps_json)[0];
    expect(stored.icon).toBe(icon);
    expect(stored.url).toBe("https://github.com/aistra0528/Hail");
    expect(stored.status).toBe("pending");
  });

  it("drops an unknown data: prefix and an oversize icon, like the original case", async () => {
    const env = makeEnv(new FakeD1());
    await call(env, ADD_PATH, {
      token: TOKEN,
      body: addBody({
        p_apps: [
          { package: "com.a", name: "A", icon: "png:AAAA" },
          { package: "com.b", name: "B", icon: "data:image/png;base64,AAAA" },
          { package: "com.c", name: "C", icon: `icon64:64:${"A".repeat(24001)}` },
          { package: "com.d", name: "D", icon: `icon565:48:${"A".repeat(7000)}` },
        ],
      }),
    });
    const stored = [...env.DB.plans.values()][0];
    expect(JSON.parse(stored.apps_json).map((app) => app.icon)).toEqual(["", "", "", ""]);
  });

  it("keeps version per app and truncates it at 40 characters", async () => {
    const env = makeEnv(new FakeD1());
    await call(env, ADD_PATH, {
      token: TOKEN,
      body: addBody({
        p_apps: [
          { package: "com.aistra.hail", name: "Hail", version: "2.4.0 (261126)" },
          { package: "com.termux", name: "Termux", version: "0".repeat(80) },
          { package: "com.none", name: "None" },
        ],
      }),
    });
    const stored = JSON.parse([...env.DB.plans.values()][0].apps_json);
    expect(stored[0].version).toBe("2.4.0 (261126)");
    expect(Array.from(stored[1].version)).toHaveLength(40);
    // 没带版本号的就是空串，客户端那一格回落成「未知」。
    expect(stored[2].version).toBe("");
  });

  it("preserves an optional per-app note and caps it at 500 characters", async () => {
    const env = makeEnv(new FakeD1());
    await call(env, ADD_PATH, {
      token: TOKEN,
      body: addBody({ p_apps: [
        { package: "com.note", name: "Note", note: "  sample note  " },
        { package: "com.long-note", name: "Long", note: "x".repeat(700) },
      ] }),
    });
    const stored = JSON.parse([...env.DB.plans.values()][0].apps_json);
    expect(stored[0].note).toBe("sample note");
    expect(Array.from(stored[1].note)).toHaveLength(500);
  });

  it("keeps the installer source per app as the raw package name, and empties it when absent", async () => {
    const env = makeEnv(new FakeD1());
    await call(env, ADD_PATH, {
      token: TOKEN,
      body: addBody({
        p_apps: [
          { package: "com.aistra.hail", name: "Hail", source: "com.android.vending" },
          { package: "com.termux", name: "Termux", source: "com.coolapk.market" },
          { package: "com.none", name: "None" },
        ],
      }),
    });
    const stored = JSON.parse([...env.DB.plans.values()][0].apps_json);
    // 按包名原样存：不翻译成「Google Play」，翻译是客户端的事。
    expect(stored[0].source).toBe("com.android.vending");
    expect(stored[1].source).toBe("com.coolapk.market");
    expect(stored[2].source).toBe("");
  });

  it("truncates source at 60 characters, like the other text fields", async () => {
    const env = makeEnv(new FakeD1());
    await call(env, ADD_PATH, {
      token: TOKEN,
      body: addBody({
        p_apps: [
          { package: "com.long", name: "Long", source: "x".repeat(200) },
          { package: "com.pad", name: "Pad", source: `  ${"y".repeat(60)}  ` },
        ],
      }),
    });
    const stored = JSON.parse([...env.DB.plans.values()][0].apps_json);
    expect(Array.from(stored[0].source)).toHaveLength(60);
    // 两头空白先去掉再截断（与 `left(btrim(…), n)` 同口径，正好 60 字符不被切）。
    expect(stored[1].source).toBe("y".repeat(60));
  });

  it("stops carrying icons past the total budget so one INSERT stays inside D1's statement limit", async () => {
    const env = makeEnv(new FakeD1());
    const icon = budgetIcon();
    expect(icon).toHaveLength(6144);
    const apps = Array.from({ length: 14 }, (_, index) => ({
      package: `com.p${index}`, name: `P${index}`, icon,
    }));
    await call(env, ADD_PATH, { token: TOKEN, body: addBody({ p_apps: apps }) });
    const stored = [...env.DB.plans.values()][0];
    const icons = JSON.parse(stored.apps_json).map((app) => app.icon);
    // 80000 / 6144 = 13.02：前 13 个进得去，第 14 个留给空串（清单本身照常入库）。
    expect(icons.slice(0, 13)).toEqual(Array.from({ length: 13 }, () => icon));
    expect(icons[13]).toBe("");
    // 单条语句的正文（含绑定参数）稳定落在 100 KB 以下。
    expect(stored.apps_json.length).toBeLessThan(90_000);
  });

  it("keeps all four icons of a four-app list filled, which is what the 2x2 collage needs", async () => {
    const env = makeEnv(new FakeD1());
    const icon = iconPayload();
    await call(env, ADD_PATH, {
      token: TOKEN,
      body: addBody({
        p_apps: Array.from({ length: 4 }, (_, index) => ({
          package: `com.q${index}`, name: `Q${index}`, icon,
        })),
      }),
    });
    const stored = [...env.DB.plans.values()][0];
    expect(JSON.parse(stored.apps_json).map((app) => app.icon)).toEqual([icon, icon, icon, icon]);
  });

  it("keeps at most 300 entries, like the original limit 300", async () => {
    const env = makeEnv(new FakeD1());
    const apps = Array.from({ length: 305 }, (_, index) => ({ package: `com.p${index}`, name: `P${index}` }));
    const result = await call(env, ADD_PATH, { token: TOKEN, body: addBody({ p_apps: apps }) });
    expect(result.status).toBe(200);
    const stored = [...env.DB.plans.values()][0];
    expect(JSON.parse(stored.apps_json)).toHaveLength(300);
  });

  it("records the identity from the header, never the self-reported p_author_id", async () => {
    const env = makeEnv(new FakeD1());
    await call(env, ADD_PATH, { token: TOKEN, body: addBody({ p_author_id: "999999", p_token: OTHER_TOKEN }) });
    const stored = [...env.DB.plans.values()][0];
    expect(stored.author_id).toBe(USER_ID);
    expect(JSON.stringify(stored)).not.toContain(TOKEN);
  });

  it("creates a second row for a repeated publish, like the original (no dedupe)", async () => {
    const env = makeEnv(new FakeD1());
    const first = await call(env, ADD_PATH, { token: TOKEN, body: addBody() });
    const second = await call(env, ADD_PATH, { token: TOKEN, body: addBody() });
    expect(first.json.id).not.toBe(second.json.id);
    expect(env.DB.plans.size).toBe(2);
  });

  it("answers 429 on the sixth publish inside one minute", async () => {
    const env = makeEnv(new FakeD1());
    for (let index = 0; index < 5; index += 1) {
      const ok = await call(env, ADD_PATH, { token: TOKEN, body: addBody() });
      expect(ok.status).toBe(200);
    }
    const limited = await call(env, ADD_PATH, { token: TOKEN, body: addBody() });
    expect(limited.status).toBe(429);
    expect(limited.json.retryAfter).toBeGreaterThan(0);
  });
});

describe("shared-plan-write vote (shared_plan_vote)", () => {
  it("answers 401 without a header token", async () => {
    const env = makeEnv(new FakeD1());
    env.DB.seed({ id: "1" });
    const result = await call(env, VOTE_PATH, { body: { p_id: 1, p_voter: USER_ID } });
    expect(result.status).toBe(401);
    expect(env.DB.votes.size).toBe(0);
  });

  it("answers 400 when the target id is not an id", async () => {
    const env = makeEnv(new FakeD1());
    const result = await call(env, VOTE_PATH, { token: TOKEN, body: { p_id: "1 OR 1=1" } });
    expect(result.status).toBe(400);
    expect(result.json.field).toBe("id");
  });

  it("answers JSON null when the plan does not exist, like the original", async () => {
    const env = makeEnv(new FakeD1());
    const result = await call(env, VOTE_PATH, { token: TOKEN, body: { p_id: 42 } });
    expect(result.status).toBe(200);
    expect(result.text).toBe("null");
  });

  it("counts one vote per machine and stays idempotent on repeat", async () => {
    const env = makeEnv(new FakeD1());
    env.DB.seed({ id: "7" });
    const first = await call(env, VOTE_PATH, { token: TOKEN, body: { p_id: 7, p_voter: OTHER_ID } });
    expect(first.json).toEqual({ recommends: 1 });
    const again = await call(env, VOTE_PATH, { token: TOKEN, body: { p_id: 7, p_voter: OTHER_ID } });
    expect(again.json).toEqual({ recommends: 1 });
    expect(env.DB.votes.size).toBe(1);
    // 自报的 p_voter 不改身份：那两票都是 USER_ID 投的。
    expect([...env.DB.votes.values()][0].voter).toBe(USER_ID);
  });

  it("lets the author vote for their own list, like the original (no such gate)", async () => {
    const env = makeEnv(new FakeD1());
    env.DB.seed({ id: "8", authorId: USER_ID });
    const result = await call(env, VOTE_PATH, { token: TOKEN, body: { p_id: 8 } });
    expect(result.json).toEqual({ recommends: 1 });
  });

  it("allows the private-list owner to vote but rejects anonymous and other identities", async () => {
    const env = makeEnv(new FakeD1());
    env.DB.seed({ id: "17", authorId: USER_ID });
    env.DB.settings.set("17", { visibility: "private", cover_image: "" });
    const anonymous = await call(env, VOTE_PATH, { body: { p_id: 17 } });
    expect(anonymous.status).toBe(404);
    expect(anonymous.json).toEqual({ error: "not_found" });
    const other = await call(env, VOTE_PATH, { token: OTHER_TOKEN, body: { p_id: 17 } });
    expect(other.status).toBe(404);
    expect(other.json).toEqual({ error: "not_found" });
    const owner = await call(env, VOTE_PATH, { token: TOKEN, body: { p_id: 17 } });
    expect(owner.status).toBe(200);
    expect(owner.json).toEqual({ recommends: 1 });
  });

  it("adds a second machine's vote", async () => {
    const env = makeEnv(new FakeD1());
    env.DB.seed({ id: "9" });
    await call(env, VOTE_PATH, { token: TOKEN, body: { p_id: 9 } });
    const second = await call(env, VOTE_PATH, { token: OTHER_TOKEN, body: { p_id: 9 } });
    expect(second.json).toEqual({ recommends: 2 });
  });

  it("answers 403 when the voter is banned", async () => {
    const env = makeEnv(new FakeD1({ banned: true }));
    env.DB.seed({ id: "10" });
    const result = await call(env, VOTE_PATH, { token: TOKEN, body: { p_id: 10 } });
    expect(result.status).toBe(403);
  });

  it("answers 429 past 30 votes in a minute", async () => {
    const env = makeEnv(new FakeD1());
    env.DB.seed({ id: "11" });
    for (let index = 0; index < 30; index += 1) {
      const ok = await call(env, VOTE_PATH, { token: TOKEN, body: { p_id: 11 } });
      expect(ok.status).toBe(200);
    }
    const limited = await call(env, VOTE_PATH, { token: TOKEN, body: { p_id: 11 } });
    expect(limited.status).toBe(429);
  });
});

describe("shared-plan-write voters (shared-plans/voters)", () => {
  it("returns only user IDs and D1 display names for a public plan without a token", async () => {
    const env = makeEnv(new FakeD1());
    env.DB.seed({ id: "15" });
    env.DB.votes.set("vote-1", { plan_id: "15", voter: USER_ID, created_at: utcMicros(1) });
    env.DB.votes.set("vote-2", { plan_id: "15", voter: OTHER_ID, created_at: utcMicros(2) });
    env.DB.principals.set("10010", { display_name: "", token: TOKEN, fingerprint: FINGERPRINT });
    env.DB.votes.set("vote-3", { plan_id: "15", voter: "10010", created_at: utcMicros(3) });

    const result = await call(env, VOTERS_PATH, { body: { p_id: 15, p_token: TOKEN } });
    expect(result.status).toBe(200);
    expect(result.json).toEqual([
      { user_id: USER_ID, display_name: "当前用户" },
      { user_id: OTHER_ID, display_name: "另一位用户" },
      { user_id: "10010", display_name: "" },
    ]);
    expect(result.json.every((row) => Object.keys(row).sort().join(",") === "display_name,user_id")).toBe(true);
    expect(result.text).not.toContain(TOKEN);
    expect(result.text).not.toContain(FINGERPRINT);
  });

  it("allows anonymous reads of public plans and hides private rosters from non-owners", async () => {
    const env = makeEnv(new FakeD1());
    env.DB.seed({ id: "16", authorId: USER_ID });
    env.DB.settings.set("16", { visibility: "private", cover_image: "" });
    env.DB.votes.set(`16\\u0000${OTHER_ID}`, { plan_id: "16", voter: OTHER_ID });

    const anonymous = await call(env, VOTERS_PATH, { body: { p_id: 16 } });
    expect(anonymous.status).toBe(404);
    const other = await call(env, VOTERS_PATH, { token: OTHER_TOKEN, body: { p_id: 16 } });
    expect(other.status).toBe(404);
    const owner = await call(env, VOTERS_PATH, { token: TOKEN, body: { p_id: 16 } });
    expect(owner.status).toBe(200);
    expect(owner.json).toEqual([{ user_id: OTHER_ID, display_name: "另一位用户" }]);
  });

  it("returns null for a missing plan and validates its id", async () => {
    const env = makeEnv(new FakeD1());
    const missing = await call(env, VOTERS_PATH, { body: { p_id: 404 } });
    expect(missing.status).toBe(200);
    expect(missing.text).toBe("null");
    const invalid = await call(env, VOTERS_PATH, { body: { p_id: "1 OR 1=1" } });
    expect(invalid.status).toBe(400);
    expect(invalid.json).toMatchObject({ error: "invalid_body", field: "id" });
  });
});

describe("shared-plan-write list (shared_plans)", () => {
  it("answers an empty array when nothing was shared yet", async () => {
    const env = makeEnv(new FakeD1());
    const result = await call(env, LIST_PATH, { token: TOKEN, body: { p_voter: "" } });
    expect(result.status).toBe(200);
    expect(result.json).toEqual([]);
  });

  it("shows a just-published plan immediately, with the keys the client parses", async () => {
    const env = makeEnv(new FakeD1());
    const added = await call(env, ADD_PATH, { token: TOKEN, body: addBody() });
    const listed = await call(env, LIST_PATH, { token: TOKEN, body: { p_voter: USER_ID } });
    expect(listed.status).toBe(200);
    expect(listed.json).toHaveLength(1);
    expect(listed.json[0]).toMatchObject({
      id: added.json.id,
      title: "AOSP 极简党",
      summary: "只留必要的那几样",
      author: "某甲",
      author_id: USER_ID,
      model: "Galaxy Z Fold8",
      rom: "One UI",
      recommends: 0,
      // 评论数（0035）：没人评论时是数字 0，不是 null（客户端那一格是 Kotlin Int）。
      comments: 0,
      mine: false,
      visibility: "public",
      cover_image: "",
      is_owner: true,
    });
    expect(listed.json[0].apps.map((app) => app.package)).toEqual(["com.aistra.hail", "com.termux"]);
    expect(typeof listed.json[0].created_at).toBe("string");
    expect(listed.json[0].created_at).toHaveLength(27);
    // `updated_at` 与 `created_at` 同形：发布那一刻两格写的是同一枚时间戳。
    expect(typeof listed.json[0].updated_at).toBe("string");
    expect(listed.json[0].updated_at).toHaveLength(27);
    expect(listed.json[0].updated_at).toBe(listed.json[0].created_at);
    // 客户端那一格是 Kotlin Boolean：0/1 不行，必须是 JSON 布尔。
    expect(typeof listed.json[0].mine).toBe("boolean");
  });

  it("carries updated_at on every list row, seeded or just published", async () => {
    const env = makeEnv(new FakeD1());
    env.DB.seed({
      id: "1",
      title: "更新过的",
      createdAt: utcMicros(Date.UTC(2026, 0, 1)),
      updatedAt: utcMicros(Date.UTC(2026, 2, 3)),
    });
    env.DB.seed({ id: "2", title: "刚发布" });
    await call(env, ADD_PATH, { token: TOKEN, body: addBody() });
    const listed = await call(env, LIST_PATH, { token: TOKEN, body: {} });
    expect(listed.json).toHaveLength(3);
    for (const plan of listed.json) {
      expect(typeof plan.updated_at).toBe("string");
      expect(plan.updated_at).toHaveLength(27);
    }
    const seeded = listed.json.find((plan) => plan.title === "更新过的");
    // 种进去的那一格就是读出来那一格，不会被 created_at 顶替。
    expect(seeded.updated_at).toBe(utcMicros(Date.UTC(2026, 2, 3)));
    expect(seeded.created_at).toBe(utcMicros(Date.UTC(2026, 0, 1)));
  });

  it("returns the installer source of each app through the list too", async () => {
    const env = makeEnv(new FakeD1());
    await call(env, ADD_PATH, { token: TOKEN, body: addBody({
      p_apps: [{ package: "com.aistra.hail", name: "Hail", source: "com.android.vending" }],
    }) });
    const listed = await call(env, LIST_PATH, { token: TOKEN, body: {} });
    expect(listed.json[0].apps[0].source).toBe("com.android.vending");
  });

  it("answers without a token too, and then mine is false", async () => {
    const env = makeEnv(new FakeD1());
    env.DB.seed({ id: "12", recommends: 1 });
    env.DB.votes.set(`12\u0000${USER_ID}`, { plan_id: "12", voter: USER_ID });
    const anonymous = await call(env, LIST_PATH, { body: {} });
    expect(anonymous.status).toBe(200);
    expect(anonymous.json[0].mine).toBe(false);
    expect(anonymous.json[0].recommends).toBe(2);
  });

  it("marks mine for the machine that voted", async () => {
    const env = makeEnv(new FakeD1());
    env.DB.seed({ id: "13" });
    await call(env, VOTE_PATH, { token: TOKEN, body: { p_id: 13 } });
    const mine = await call(env, LIST_PATH, { token: TOKEN, body: {} });
    expect(mine.json[0]).toMatchObject({ recommends: 1, mine: true });
    env.DB.seed({ id: "14", authorId: OTHER_ID });
    await call(env, VOTE_PATH, { token: TOKEN, body: { p_id: 14 } });
    const other = await call(env, LIST_PATH, { token: OTHER_TOKEN, body: {} });
    expect(other.json).toHaveLength(2);
    expect(other.json.find((plan) => plan.id === 13)).toMatchObject({ recommends: 1, mine: false, is_owner: false });
    expect(other.json.find((plan) => plan.id === 14)).toMatchObject({ recommends: 1, mine: false, is_owner: true });
  });

  it("orders by recommends then newest, like the original", async () => {
    const env = makeEnv(new FakeD1());
    env.DB.seed({ id: "1", title: "old few", createdAt: utcMicros(Date.UTC(2026, 0, 1)) });
    env.DB.seed({ id: "2", title: "new few", createdAt: utcMicros(Date.UTC(2026, 5, 1)) });
    env.DB.seed({ id: "3", title: "many", createdAt: utcMicros(Date.UTC(2026, 0, 2)), recommends: 3 });
    const listed = await call(env, LIST_PATH, { token: TOKEN, body: {} });
    expect(listed.json.map((plan) => plan.title)).toEqual(["many", "new few", "old few"]);
  });

  it("answers 403 for a banned viewer who did send a token", async () => {
    const env = makeEnv(new FakeD1({ banned: true }));
    const result = await call(env, LIST_PATH, { token: TOKEN, body: {} });
    expect(result.status).toBe(403);
  });

  it("answers 429 past 20 reads in a minute", async () => {
    const env = makeEnv(new FakeD1());
    for (let index = 0; index < 20; index += 1) {
      const ok = await call(env, LIST_PATH, { token: TOKEN, body: {} });
      expect(ok.status).toBe(200);
    }
    const limited = await call(env, LIST_PATH, { token: TOKEN, body: {} });
    expect(limited.status).toBe(429);
  });

  it("counts the comments of each plan in the list", async () => {
    const env = makeEnv(new FakeD1());
    env.DB.seed({ id: "20" });
    env.DB.seed({ id: "21" });
    env.DB.seedComment({ id: "c1", planId: "20" });
    env.DB.seedComment({ id: "c2", planId: "20" });
    env.DB.seedComment({ id: "c3", planId: "20", hidden: 1 });
    const listed = await call(env, LIST_PATH, { token: TOKEN, body: {} });
    const byId = new Map(listed.json.map((plan) => [plan.id, plan.comments]));
    // 按住的那条不计数。
    expect(byId.get(20)).toBe(2);
    expect(byId.get(21)).toBe(0);
  });
});

describe("shared-plan-write management (/shared-plans/update, /delete)", () => {
  it("updates only the owner's list, including visibility and cover", async () => {
    const env = makeEnv(new FakeD1());
    env.DB.seed({ id: "71", title: "old", authorId: USER_ID });
    const result = await call(env, UPDATE_PATH, {
      token: TOKEN,
      body: {
        p_id: 71,
        p_title: "new title",
        p_summary: "updated",
        p_visibility: "private",
        p_cover_image: "https://img.example/cover.jpg",
        p_apps: [{ package: "com.example.app", name: "Example", url: "https://example.test" }],
      },
    });
    expect(result.status).toBe(200);
    expect(result.json).toMatchObject({ id: 71 });
    const ownerList = await call(env, LIST_PATH, { token: TOKEN, body: {} });
    expect(ownerList.json[0]).toMatchObject({
      title: "new title",
      summary: "updated",
      visibility: "private",
      cover_image: "https://img.example/cover.jpg",
      apps: [{ package: "com.example.app", url: "https://example.test" }],
    });
    const otherList = await call(env, LIST_PATH, { token: OTHER_TOKEN, body: {} });
    expect(otherList.json).toEqual([]);
    const anonymousList = await call(env, LIST_PATH, { body: {} });
    expect(anonymousList.json).toEqual([]);
  });

  it("rejects edits from a different identity and deletes only the owner list", async () => {
    const env = makeEnv(new FakeD1());
    env.DB.seed({ id: "72", title: "keep", authorId: USER_ID });
    const edit = await call(env, UPDATE_PATH, {
      token: OTHER_TOKEN,
      body: { p_id: 72, p_title: "hijack", p_summary: "", p_apps: [{ package: "com.x", name: "x" }] },
    });
    expect(edit.text).toBe("null");
    expect(env.DB.plans.get("72").title).toBe("keep");
    const removeOther = await call(env, DELETE_PATH, { token: OTHER_TOKEN, body: { p_id: 72 } });
    expect(removeOther.text).toBe("null");
    expect(env.DB.plans.has("72")).toBe(true);
    const removed = await call(env, DELETE_PATH, { token: TOKEN, body: { p_id: 72 } });
    expect(removed.json).toMatchObject({ id: 72, deleted: true });
    expect(env.DB.plans.has("72")).toBe(false);
  });
});

describe("shared-plan-write comments read (/shared-plans/comments)", () => {
  it("answers an empty array for a plan nobody commented on yet", async () => {
    const env = makeEnv(new FakeD1());
    env.DB.seed({ id: "30" });
    const result = await call(env, COMMENTS_PATH, { token: TOKEN, body: { p_id: 30 } });
    expect(result.status).toBe(200);
    expect(result.json).toEqual([]);
  });

  it("reads without a token too, the plan detail page is public", async () => {
    const env = makeEnv(new FakeD1());
    env.DB.seed({ id: "31" });
    env.DB.seedComment({ id: "71", planId: "31", body: "匿名也看得到" });
    const result = await call(env, COMMENTS_PATH, { body: { p_id: 31 } });
    expect(result.status).toBe(200);
    expect(result.json).toHaveLength(1);
    expect(result.json[0].body).toBe("匿名也看得到");
    // 客户端按这几个键反序列化，一个都不能少。
    expect(Object.keys(result.json[0]).sort()).toEqual(
      ["author", "author_id", "body", "created_at", "id", "model"],
    );
  });

  it("allows only the owner token to read comments on a private plan", async () => {
    const env = makeEnv(new FakeD1());
    env.DB.seed({ id: "33", authorId: USER_ID });
    env.DB.settings.set("33", { visibility: "private", cover_image: "" });
    env.DB.seedComment({ id: "72", planId: "33", body: "私有评论" });

    const anonymous = await call(env, COMMENTS_PATH, { body: { p_id: 33 } });
    expect(anonymous.status).toBe(404);
    expect(anonymous.json).toEqual({ error: "not_found" });
    const other = await call(env, COMMENTS_PATH, { token: OTHER_TOKEN, body: { p_id: 33 } });
    expect(other.status).toBe(404);
    expect(other.json).toEqual({ error: "not_found" });
    const owner = await call(env, COMMENTS_PATH, { token: TOKEN, body: { p_id: 33 } });
    expect(owner.status).toBe(200);
    expect(owner.json.map((comment) => comment.body)).toEqual(["私有评论"]);
  });

  it("answers JSON null when the plan does not exist, like the original", async () => {
    const env = makeEnv(new FakeD1());
    const result = await call(env, COMMENTS_PATH, { token: TOKEN, body: { p_id: 404 } });
    expect(result.status).toBe(200);
    expect(result.text).toBe("null");
  });

  it("answers 400 when the plan id is not an id", async () => {
    const env = makeEnv(new FakeD1());
    const result = await call(env, COMMENTS_PATH, { token: TOKEN, body: { p_id: "1 OR 1=1" } });
    expect(result.status).toBe(400);
    expect(result.json).toMatchObject({ error: "invalid_body", field: "id" });
  });

  it("returns two written comments oldest first", async () => {
    const env = makeEnv(new FakeD1());
    env.DB.seed({ id: "32" });
    const first = await call(env, COMMENT_PATH, { token: TOKEN, body: { p_id: 32, p_body: "第一条" } });
    // 时间戳只到毫秒：两次写落在同一毫秒时次序无意义，隔开几毫秒才是在验「升序」而不是运气。
    await new Promise((resolve) => setTimeout(resolve, 5));
    const second = await call(env, COMMENT_PATH, { token: OTHER_TOKEN, body: { p_id: 32, p_body: "第二条" } });
    expect(first.status).toBe(200);
    expect(second.status).toBe(200);
    const read = await call(env, COMMENTS_PATH, { token: TOKEN, body: { p_id: 32 } });
    expect(read.json).toHaveLength(2);
    expect(read.json.map((comment) => comment.body)).toEqual(["第一条", "第二条"]);
    expect(read.json.map((comment) => comment.id)).toEqual([first.json.id, second.json.id]);
    expect(read.json[0].created_at).toHaveLength(27);
    expect(read.json[0].author).toBe("");
    expect(read.json[0].author_id).toBe(USER_ID);
  });
});

describe("shared-plan-write comment (/shared-plans/comment)", () => {
  it("answers 401 without a header token", async () => {
    const env = makeEnv(new FakeD1());
    env.DB.seed({ id: "40" });
    const result = await call(env, COMMENT_PATH, { body: { p_id: 40, p_body: "没身份" } });
    expect(result.status).toBe(401);
    expect(result.json.error).toBe("identity_required");
    expect(env.DB.comments.size).toBe(0);
  });

  it("answers 403 when the identity is banned", async () => {
    const env = makeEnv(new FakeD1({ banned: true }));
    env.DB.seed({ id: "41" });
    const result = await call(env, COMMENT_PATH, { token: TOKEN, body: { p_id: 41, p_body: "被封了" } });
    expect(result.status).toBe(403);
    expect(env.DB.comments.size).toBe(0);
  });

  it("answers JSON null for a blank body and for a missing plan", async () => {
    const env = makeEnv(new FakeD1());
    env.DB.seed({ id: "42" });
    const blank = await call(env, COMMENT_PATH, { token: TOKEN, body: { p_id: 42, p_body: "   " } });
    expect(blank.status).toBe(200);
    expect(blank.text).toBe("null");
    const missing = await call(env, COMMENT_PATH, { token: TOKEN, body: { p_id: 43, p_body: "有正文" } });
    expect(missing.status).toBe(200);
    expect(missing.text).toBe("null");
    expect(env.DB.comments.size).toBe(0);
  });

  it("allows only the private-list owner to write a comment", async () => {
    const env = makeEnv(new FakeD1());
    env.DB.seed({ id: "49", authorId: USER_ID });
    env.DB.settings.set("49", { visibility: "private", cover_image: "" });
    const anonymous = await call(env, COMMENT_PATH, { body: { p_id: 49, p_body: "匿名" } });
    expect(anonymous.status).toBe(404);
    expect(anonymous.json).toEqual({ error: "not_found" });
    const other = await call(env, COMMENT_PATH, { token: OTHER_TOKEN, body: { p_id: 49, p_body: "他人" } });
    expect(other.status).toBe(404);
    expect(other.json).toEqual({ error: "not_found" });
    const owner = await call(env, COMMENT_PATH, { token: TOKEN, body: { p_id: 49, p_body: "作者" } });
    expect(owner.status).toBe(200);
    expect(owner.json.comments).toBe(1);
    expect(env.DB.comments.size).toBe(1);
  });

  it("answers 400 when the body is absurdly long instead of silently truncating", async () => {
    const env = makeEnv(new FakeD1());
    env.DB.seed({ id: "44" });
    const result = await call(env, COMMENT_PATH, {
      token: TOKEN,
      body: { p_id: 44, p_body: "长".repeat(2001) },
    });
    expect(result.status).toBe(400);
    expect(result.json).toMatchObject({ error: "invalid_body", field: "body" });
    expect(env.DB.comments.size).toBe(0);
  });

  it("truncates a merely long body to 200 characters, like left(btrim(…), 200)", async () => {
    const env = makeEnv(new FakeD1());
    env.DB.seed({ id: "45" });
    const result = await call(env, COMMENT_PATH, {
      token: TOKEN,
      body: { p_id: 45, p_body: `  ${"字".repeat(300)}  ` },
    });
    expect(result.status).toBe(200);
    expect(Array.from([...env.DB.comments.values()][0].body)).toHaveLength(200);
  });

  it("answers {id, comments} and counts up on every write", async () => {
    const env = makeEnv(new FakeD1());
    env.DB.seed({ id: "46" });
    const first = await call(env, COMMENT_PATH, {
      token: TOKEN, body: { p_id: 46, p_body: "第一条", p_model: "Galaxy Z Fold8" },
    });
    expect(first.status).toBe(200);
    expect(first.json).toEqual({ id: expect.any(Number), comments: 1 });
    const second = await call(env, COMMENT_PATH, { token: OTHER_TOKEN, body: { p_id: 46, p_body: "第二条" } });
    expect(second.json.comments).toBe(2);
    expect(second.json.id).not.toBe(first.json.id);
    // 机型照客户端自报的 p_model 存；作者只认 token，没有显示名就留空串。
    const stored = [...env.DB.comments.values()][0];
    expect(stored.model).toBe("Galaxy Z Fold8");
    expect(stored.author).toBe("");
    expect(stored.author_id).toBe(USER_ID);
  });

  it("leaves hidden rows out of both the read and the count", async () => {
    const env = makeEnv(new FakeD1());
    env.DB.seed({ id: "47" });
    env.DB.seedComment({ id: "80", planId: "47", body: "看得见" });
    env.DB.seedComment({ id: "81", planId: "47", body: "按住了", hidden: 1 });
    const read = await call(env, COMMENTS_PATH, { token: TOKEN, body: { p_id: 47 } });
    expect(read.json.map((comment) => comment.body)).toEqual(["看得见"]);
    const written = await call(env, COMMENT_PATH, { token: TOKEN, body: { p_id: 47, p_body: "新的" } });
    expect(written.json.comments).toBe(2);
    const listed = await call(env, LIST_PATH, { token: TOKEN, body: {} });
    expect(listed.json[0].comments).toBe(2);
  });

  it("answers 429 on the 21st comment inside one minute", async () => {
    const env = makeEnv(new FakeD1());
    env.DB.seed({ id: "48" });
    await waitForFreshWindow();
    for (let index = 0; index < 20; index += 1) {
      const ok = await call(env, COMMENT_PATH, { token: TOKEN, body: { p_id: 48, p_body: `第 ${index} 条` } });
      expect(ok.status).toBe(200);
    }
    const limited = await call(env, COMMENT_PATH, { token: TOKEN, body: { p_id: 48, p_body: "第 21 条" } });
    expect(limited.status).toBe(429);
    expect(limited.json.retryAfter).toBeGreaterThan(0);
    expect(env.DB.comments.size).toBe(20);
  });
});
