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

function utcMicros(ms) {
  const iso = new Date(ms).toISOString();
  return `${iso.slice(0, 19)}${iso.slice(19, 23)}000Z`;
}

/** 客户端真正发的图标：`icon64:64:<base64>`，64×64 ARGB 后约 21.8 KB。 */
function iconPayload(padding = 0) {
  return `icon64:64:${"A".repeat(21800 + padding)}`;
}

class FakeD1 {
  constructor({ banned = false } = {}) {
    this.banned = banned;
    this.plans = new Map();
    this.votes = new Map();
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
    return statements.map((statement) => ({
      success: true,
      meta: { changes: this.exec(statement._sql, statement._args()).changes },
    }));
  }

  /** 直接种一行（排序 / 票数这类断言要能控制时间与票，不必绕着端点走）。 */
  seed({ id, title = "t", createdAt, recommends = 0, authorId = USER_ID }) {
    this.plans.set(String(id), {
      id: String(id),
      title,
      summary: "",
      apps_json: JSON.stringify([{ package: "com.x", name: "X", icon: "" }]),
      author: "某甲",
      author_id: authorId,
      model: "",
      rom: "",
      created_at: createdAt ?? utcMicros(Date.now()),
      updated_at: createdAt ?? utcMicros(Date.now()),
      origin: "local",
    });
    for (let index = 0; index < recommends; index += 1) {
      this.votes.set(`${id}\u0000seed-${index}`, { plan_id: String(id), voter: `seed-${index}` });
    }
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
        const mine = voter !== "" && this.votes.has(`${row.id}\u0000${voter}`) ? 1 : 0;
        return { ...row, recommends, mine };
      });
      rows.sort((left, right) => {
        if (right.recommends !== left.recommends) return right.recommends - left.recommends;
        return String(left.created_at) < String(right.created_at) ? 1 : -1;
      });
      return { rows: rows.slice(0, 60), changes: 0 };
    }
    if (sql.includes("SELECT 1 AS one FROM shared_plans WHERE id = ?")) {
      return { rows: this.plans.has(String(args[0])) ? [{ one: 1 }] : [], changes: 0 };
    }
    if (sql.includes("INSERT INTO shared_plans")) {
      const [id, title, summary, appsJson, author, authorId, model, rom, createdAt, updatedAt] = args;
      this.plans.set(String(id), {
        id: String(id), title, summary, apps_json: appsJson, author, author_id: authorId,
        model, rom, created_at: createdAt, updated_at: updatedAt, origin: "local",
      });
      return { rows: [], changes: 1 };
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

  it("keeps the icon in the format the client actually sends", async () => {
    const env = makeEnv(new FakeD1());
    const icon = iconPayload();
    await call(env, ADD_PATH, {
      token: TOKEN,
      body: addBody({ p_apps: [{ package: "com.aistra.hail", name: "Hail", icon }] }),
    });
    const stored = [...env.DB.plans.values()][0];
    expect(JSON.parse(stored.apps_json)[0].icon).toBe(icon);
  });

  it("drops an icon with an unknown prefix or of an oversize length, like the original case", async () => {
    const env = makeEnv(new FakeD1());
    await call(env, ADD_PATH, {
      token: TOKEN,
      body: addBody({
        p_apps: [
          { package: "com.a", name: "A", icon: "png:AAAA" },
          { package: "com.b", name: "B", icon: `icon64:64:${"A".repeat(24001)}` },
        ],
      }),
    });
    const stored = [...env.DB.plans.values()][0];
    expect(JSON.parse(stored.apps_json).map((app) => app.icon)).toEqual(["", ""]);
  });

  it("stops carrying icons past the total budget so one INSERT stays inside D1's statement limit", async () => {
    const env = makeEnv(new FakeD1());
    const icon = iconPayload();
    await call(env, ADD_PATH, {
      token: TOKEN,
      body: addBody({
        p_apps: [
          { package: "com.one", name: "One", icon },
          { package: "com.two", name: "Two", icon },
          { package: "com.three", name: "Three", icon },
        ],
      }),
    });
    const stored = [...env.DB.plans.values()][0];
    const icons = JSON.parse(stored.apps_json).map((app) => app.icon);
    expect(icons[0]).toBe(icon);
    expect(icons[1]).toBe(icon);
    expect(icons[2]).toBe("");
    // 单条语句的正文（含绑定参数）稳定落在 100 KB 以下。
    expect(stored.apps_json.length).toBeLessThan(90_000);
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
      mine: false,
    });
    expect(listed.json[0].apps.map((app) => app.package)).toEqual(["com.aistra.hail", "com.termux"]);
    expect(typeof listed.json[0].created_at).toBe("string");
    expect(listed.json[0].created_at).toHaveLength(27);
    // 客户端那一格是 Kotlin Boolean：0/1 不行，必须是 JSON 布尔。
    expect(typeof listed.json[0].mine).toBe("boolean");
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
    const other = await call(env, LIST_PATH, { token: OTHER_TOKEN, body: {} });
    expect(other.json[0]).toMatchObject({ recommends: 1, mine: false });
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
});
