// 投票写侧（edge/src/vote-write.js）的套件，与其余 edge 测试一样用 vitest（CI 跑 `npm test`）。
//
// FakeD1 和 comment-write.test.js 里那个同源，是「协议/状态机替身」，不是 SQLite 模拟器：它只证明
// Worker 的分支与参数绑定，不证明真实 D1 的 SQL 语法、约束、事务或并发。
import { describe, expect, it } from "vitest";

import { hmacFingerprint } from "./identity.js";
import { voteWrite } from "./vote-write.js";

const SECRET = "fixture-identity-hmac-secret-with-more-than-32-characters";
const TOKEN = "fixture-token-0123456789";
const OTHER_TOKEN = "fixture-token-other-987654321";
const USER_ID = "10003";
const OTHER_ID = "10009";
const IP = "203.0.113.7";

const FINGERPRINT = await hmacFingerprint(SECRET, "token", TOKEN);
const OTHER_FINGERPRINT = await hmacFingerprint(SECRET, "token", OTHER_TOKEN);

function utcMicros(ms) {
  const iso = new Date(ms).toISOString();
  return `${iso.slice(0, 19)}${iso.slice(19, 23)}000Z`;
}

class FakeD1 {
  constructor({ banned = false } = {}) {
    this.banned = banned;
    this.planVotes = new Map();
    this.packageVotes = new Map();
    this.fixVotes = new Map();
    this.recommendVotes = new Map();
    this.throttle = new Map();
    this.plans = new Map();
    this.packageBaseline = new Map();
    this.fixes = new Map();
    this.recommendations = new Map();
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

  static summarize(rows) {
    return {
      total: rows.length,
      yes_votes: rows.filter((row) => row.can_remove === 1).length,
      no_votes: rows.filter((row) => row.can_remove === 0).length,
      unknown_votes: rows.filter((row) => row.can_remove === null).length,
    };
  }

  exec(sql, args) {
    if (sql.includes("FROM identity_ban")) {
      return { rows: this.banned ? [{ user_id: USER_ID }] : [], changes: 0 };
    }
    if (sql.includes("identity_credential_fingerprint")) {
      if (args[0] === FINGERPRINT) return { rows: [{ user_id: USER_ID, display_name: "", kind: "token" }], changes: 0 };
      if (args[0] === OTHER_FINGERPRINT) return { rows: [{ user_id: OTHER_ID, display_name: "", kind: "token" }], changes: 0 };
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
    if (sql.includes("INSERT INTO plan_votes")) {
      const [planId, voter, createdAt] = args;
      const key = `${planId}\u0000${voter}`;
      const existing = this.planVotes.get(key);
      // 0050：重复投 / 重新投只把 active 置回 1，baseline_present 保持不动。
      this.planVotes.set(key, {
        plan_id: planId, voter, created_at: createdAt,
        baseline_present: existing?.baseline_present ?? 0, active: 1,
      });
      return { rows: [], changes: 1 };
    }
    if (sql.includes("SET active = 0 WHERE plan_id")) {
      const [planId, voter] = args;
      const row = this.planVotes.get(`${planId}\u0000${voter}`);
      if (!row) return { rows: [], changes: 0 };
      row.active = 0;
      return { rows: [], changes: 1 };
    }
    if (sql.includes("FROM plan_votes")) {
      const planId = args[0];
      const votes = [...this.planVotes.values()]
        .filter((row) => row.plan_id === planId)
        .reduce((sum, row) => sum + row.active - row.baseline_present, 0);
      return { rows: [{ votes }], changes: 0 };
    }
    if (sql.includes("FROM plans_snapshot")) {
      const row = this.plans.get(args[0]);
      return { rows: row ? [row] : [], changes: 0 };
    }
    if (sql.includes("FROM package_votes_snapshot")) {
      const row = this.packageBaseline.get(args[0]);
      return { rows: row ? [row] : [], changes: 0 };
    }
    if (sql.includes("INSERT INTO package_votes")) {
      const [pkg, voter, canRemove, brand, model, codename, rom, romVersion, sdk, createdAt, updatedAt] = args;
      const key = `${pkg}\u0000${voter}`;
      const existing = this.packageVotes.get(key);
      const row = {
        pkg, voter, can_remove: canRemove, brand, model, codename, rom, rom_version: romVersion, sdk,
        created_at: existing?.created_at ?? createdAt, updated_at: updatedAt,
        baseline_present: existing?.baseline_present ?? 0,
        baseline_can_remove: existing?.baseline_can_remove ?? null,
      };
      this.packageVotes.set(key, row);
      return { rows: [], changes: 1 };
    }
    if (sql.includes("FROM package_votes")) {
      const rows = [...this.packageVotes.values()];
      // 三条计数语句只差 WHERE，靠 SQL 里的特征分辨：分组 → 按版本明细，带 rom_version 绑定 → 本机，
      // 只剩 pkg → 全机型合计。
      if (sql.includes("GROUP BY rom, rom_version")) {
        const [pkg, model, , codename] = args;
        const scoped = rows.filter((row) => row.pkg === pkg
          && (model === "" || row.model.toLowerCase() === String(model).toLowerCase())
          && (codename === "" || row.codename.toLowerCase() === String(codename).toLowerCase()));
        const groups = new Map();
        for (const row of scoped) {
          const key = `${row.rom}\u0000${row.rom_version}`;
          groups.set(key, [...(groups.get(key) ?? []), row]);
        }
        return {
          rows: [...groups.values()].map((group) => ({
            rom: group[0].rom,
            rom_version: group[0].rom_version,
            ...FakeD1.summarize(group),
          })),
          changes: 0,
        };
      }
      if (sql.includes("rom_version = ?")) {
        const [pkg, model, , rom, romVersion] = args;
        const scoped = rows.filter((row) => row.pkg === pkg
          && (model === "" || (row.model.toLowerCase() === String(model).toLowerCase()
            && row.rom === rom && Number(row.rom_version) === Number(romVersion))));
        return { rows: [FakeD1.summarize(scoped)], changes: 0 };
      }
      const pkg = args[0];
      const rowsForPkg = rows.filter((row) => row.pkg === pkg);
      if (sql.includes("baseline_can_remove")) {
        // 0050 的全机型合计：快照 + 当前票 − 基线票（按方向），返回净增量。
        const delta = (pick, basePick) => rowsForPkg.filter(pick).length
          - rowsForPkg.filter((row) => row.baseline_present === 1 && basePick(row.baseline_can_remove)).length;
        return {
          rows: [{
            yes_votes: delta((row) => row.can_remove === 1, (v) => v === 1),
            no_votes: delta((row) => row.can_remove === 0, (v) => v === 0),
            unknown_votes: delta((row) => row.can_remove === null, (v) => v === null),
          }],
          changes: 0,
        };
      }
      return { rows: [FakeD1.summarize(rowsForPkg)], changes: 0 };
    }
    if (sql.includes("INSERT INTO description_fix_votes")) {
      const [fixId, voter, agree, createdAt] = args;
      this.fixVotes.set(`${fixId}\u0000${voter}`, { fix_id: fixId, voter, agree, created_at: createdAt });
      return { rows: [], changes: 1 };
    }
    if (sql.includes("FROM description_fix_votes")) {
      const fixId = args[0];
      const rows = [...this.fixVotes.values()].filter((row) => row.fix_id === fixId);
      return {
        rows: [{
          agrees: rows.filter((row) => row.agree === 1).length - rows.filter((row) => row.baseline_agree === 1).length,
          disagrees: rows.filter((row) => row.agree === 0).length - rows.filter((row) => row.baseline_agree === 0).length,
        }],
        changes: 0,
      };
    }
    if (sql.includes("FROM description_fixes_snapshot")) {
      const row = this.fixes.get(args[0]);
      return { rows: row ? [row] : [], changes: 0 };
    }
    if (sql.includes("INSERT INTO recommend_votes")) {
      const [suggestionId, voter, agree, createdAt] = args;
      this.recommendVotes.set(`${suggestionId}\u0000${voter}`, {
        suggestion_id: suggestionId, voter, agree, created_at: createdAt,
      });
      return { rows: [], changes: 1 };
    }
    if (sql.includes("FROM recommend_votes")) {
      const suggestionId = args[0];
      const rows = [...this.recommendVotes.values()].filter((row) => row.suggestion_id === suggestionId);
      return {
        rows: [{
          agrees: rows.filter((row) => row.agree === 1).length - rows.filter((row) => row.baseline_agree === 1).length,
          disagrees: rows.filter((row) => row.agree === 0).length - rows.filter((row) => row.baseline_agree === 0).length,
        }],
        changes: 0,
      };
    }
    if (sql.includes("FROM recommendations_snapshot")) {
      const row = this.recommendations.get(args[0]);
      return { rows: row ? [row] : [], changes: 0 };
    }
    return { rows: [], changes: 0 };
  }

  /** 投影基线：`plans_snapshot.votes`。 */
  seedPlan(id, votes) {
    this.plans.set(id, { votes });
  }

  /** 投影基线：`package_votes_snapshot` 的三格合计。 */
  seedPackageBaseline(pkg, { yes = 0, no = 0, unknown = 0 } = {}) {
    this.packageBaseline.set(pkg, { yes_votes: yes, no_votes: no, unknown_votes: unknown });
  }

  seedFix(id, { agrees = 0, disagrees = 0 } = {}) {
    this.fixes.set(id, { agrees, disagrees });
  }

  seedRecommendation(id, { agrees = 0, disagrees = 0 } = {}) {
    this.recommendations.set(id, { agrees, disagrees });
  }

  /** 直接铺一行历史票（只为把计数推到门槛附近，不经过端点）。 */
  seedFixVote(fixId, voter, agree) {
    this.fixVotes.set(`${fixId}\u0000${voter}`, { fix_id: fixId, voter, agree, created_at: utcMicros(Date.now()) });
  }

  seedRecommendVote(suggestionId, voter, agree) {
    this.recommendVotes.set(`${suggestionId}\u0000${voter}`, {
      suggestion_id: suggestionId, voter, agree, created_at: utcMicros(Date.now()),
    });
  }
}

function env(db, overrides = {}) {
  return { DB: db, IDENTITY_HMAC_SECRET: SECRET, ...overrides };
}

function call(db, path, { method = "POST", token = TOKEN, body, ip = IP, opts = {}, contentType = "application/json" } = {}) {
  const headers = {};
  if (contentType !== null) headers["Content-Type"] = contentType;
  if (token !== null) headers.Authorization = `Bearer ${token}`;
  if (ip !== null) headers["CF-Connecting-IP"] = ip;
  const request = new Request(`https://edge.test${path}`, {
    method,
    headers,
    body: body === undefined ? undefined : JSON.stringify(body),
  });
  return voteWrite(request, env(db, opts));
}

const PLAN = "/api/v1/plan-votes";
const PACKAGE = "/api/v1/package-votes";
const FIX = "/api/v1/description-fixes/vote";
const RECOMMEND = "/api/v1/recommendations/vote";

describe("plan votes", () => {
  it("refuses an unauthenticated vote before touching D1", async () => {
    const db = new FakeD1();
    const response = await call(db, PLAN, { token: null, body: { p_id: 42, p_voter: USER_ID } });

    expect(response.status).toBe(401);
    expect(await response.json()).toEqual({ error: "identity_required" });
    expect(db.planVotes.size).toBe(0);
  });

  it("refuses a banned principal", async () => {
    const db = new FakeD1({ banned: true });
    const response = await call(db, PLAN, { body: { p_id: 42 } });

    expect(response.status).toBe(403);
    expect(await response.json()).toEqual({ error: "banned" });
    expect(db.planVotes.size).toBe(0);
  });

  it("rejects a missing or malformed plan id and names the field", async () => {
    const db = new FakeD1();
    for (const body of [{}, { p_id: "0" }, { p_id: "abc" }, { p_plan_id: -3 }]) {
      const response = await call(db, PLAN, { body });
      expect(response.status).toBe(400);
      expect(await response.json()).toEqual({ error: "invalid_body", field: "id" });
    }
    expect(db.planVotes.size).toBe(0);
  });

  it("records the vote with today's Supabase parameter names and answers the count", async () => {
    const db = new FakeD1();
    const response = await call(db, PLAN, { body: { p_id: 42, p_voter: USER_ID } });

    expect(response.status).toBe(200);
    // `plan_vote` 回的是 bigint 字面量，所以这里是裸数字，不是对象。
    expect(await response.text()).toBe("1");
    expect([...db.planVotes.values()][0]).toMatchObject({ plan_id: "42", voter: USER_ID });
  });

  it("counts the same side twice as one vote", async () => {
    const db = new FakeD1();
    await call(db, PLAN, { body: { id: 42 } });
    const again = await call(db, PLAN, { body: { id: 42 } });

    expect(await again.text()).toBe("1");
    expect(db.planVotes.size).toBe(1);
  });

  it("adds the projected baseline to the local count", async () => {
    const db = new FakeD1();
    db.seedPlan("42", 41);

    const response = await call(db, PLAN, { body: { id: 42 } });

    expect(await response.text()).toBe("42");
  });

  it("takes the vote back off on p_unvote", async () => {
    const db = new FakeD1();
    db.seedPlan("42", 41);
    await call(db, PLAN, { body: { id: 42 } });
    const off = await call(db, PLAN, { body: { id: 42, p_unvote: true } });

    expect(off.status).toBe(200);
    expect(await off.text()).toBe("41");
    // 0050：取消是置 active = 0，行保留（基线标记不能丢）。
    expect(db.planVotes.size).toBe(1);
    expect([...db.planVotes.values()][0].active).toBe(0);
  });

  it("取消导入的旧票减 1；重复投 / 重新投不重复计数", async () => {
    const db = new FakeD1();
    db.seedPlan("42", 41);
    db.planVotes.set("42\u0000" + USER_ID, {
      plan_id: "42", voter: USER_ID, created_at: utcMicros(Date.now()), baseline_present: 1, active: 1,
    });

    // 重复投同一票：基线 41 保持，不能变成 42。
    const again = await call(db, PLAN, { body: { id: 42 } });
    expect(await again.text()).toBe("41");

    // 取消旧票：快照 41 − 1 = 40。
    const off = await call(db, PLAN, { body: { id: 42, p_unvote: true } });
    expect(await off.text()).toBe("40");

    // 再投回来：回到快照值 41。
    const back = await call(db, PLAN, { body: { id: 42 } });
    expect(await back.text()).toBe("41");
    expect(db.planVotes.size).toBe(1);
  });

  it("rate limits the 31st vote in the same minute", async () => {
    const db = new FakeD1();
    for (let index = 0; index < 30; index += 1) {
      const ok = await call(db, PLAN, { body: { id: 42 + index } });
      expect(ok.status).toBe(200);
    }

    const limited = await call(db, PLAN, { body: { id: 99 } });
    expect(limited.status).toBe(429);
    const body = await limited.json();
    expect(body.error).toBe("rate_limited");
    expect(body.retryAfter).toBeGreaterThanOrEqual(1);
    expect(body.retryAfter).toBeLessThanOrEqual(60);
    expect(db.planVotes.size).toBe(30);
  });

  it("rate limits on the IP key even when the principal keeps changing", async () => {
    const db = new FakeD1();
    for (let index = 0; index < 30; index += 1) {
      const token = index % 2 === 0 ? TOKEN : OTHER_TOKEN;
      const ok = await call(db, PLAN, { body: { id: 42 + index }, token });
      expect(ok.status).toBe(200);
    }

    const limited = await call(db, PLAN, { body: { id: 99 } });
    expect(limited.status).toBe(429);
    expect((await limited.json()).error).toBe("rate_limited");
  });
});

describe("package votes", () => {
  it("refuses an unauthenticated vote", async () => {
    const db = new FakeD1();
    const response = await call(db, PACKAGE, { token: null, body: { p_pkg: "com.example", p_choice: "yes" } });

    expect(response.status).toBe(401);
    expect(db.packageVotes.size).toBe(0);
  });

  it("refuses a banned principal", async () => {
    const db = new FakeD1({ banned: true });
    const response = await call(db, PACKAGE, { body: { p_pkg: "com.example", p_choice: "yes" } });

    expect(response.status).toBe(403);
    expect(db.packageVotes.size).toBe(0);
  });

  it("rejects a missing package", async () => {
    const db = new FakeD1();
    const response = await call(db, PACKAGE, { body: { p_choice: "yes" } });

    expect(response.status).toBe(400);
    expect(await response.json()).toEqual({ error: "invalid_body", field: "pkg" });
  });

  it("rejects a choice it does not understand", async () => {
    const db = new FakeD1();
    for (const body of [{ p_pkg: "com.example" }, { p_pkg: "com.example", p_choice: "maybe" }]) {
      const response = await call(db, PACKAGE, { body });
      expect(response.status).toBe(400);
      expect(await response.json()).toEqual({ error: "invalid_body", field: "choice" });
    }
    expect(db.packageVotes.size).toBe(0);
  });

  it("records 可以删 and answers the counts the client parses", async () => {
    const db = new FakeD1();
    const response = await call(db, PACKAGE, {
      body: { p_pkg: "com.example", p_voter: USER_ID, p_choice: "yes", p_rom: "miui", p_rom_version: 14 },
    });

    expect(response.status).toBe(200);
    expect(await response.json()).toEqual({
      yes: 1, no: 0, all_yes: 1, all_no: 0, unknown: 0, all_unknown: 0,
      systems: { "MIUI 14": { yes: 1, no: 0, unknown: 0 } },
    });
    expect([...db.packageVotes.values()][0]).toMatchObject({ pkg: "com.example", can_remove: 1, rom: "miui" });
  });

  it("counts a repeated tap on the same side once", async () => {
    const db = new FakeD1();
    await call(db, PACKAGE, { body: { pkg: "com.example", choice: "yes" } });
    const again = await call(db, PACKAGE, { body: { pkg: "com.example", choice: "yes" } });

    expect((await again.json()).all_yes).toBe(1);
    expect(db.packageVotes.size).toBe(1);
  });

  it("switches the vote when the other side is tapped", async () => {
    const db = new FakeD1();
    await call(db, PACKAGE, { body: { pkg: "com.example", choice: "yes" } });
    const switched = await call(db, PACKAGE, { body: { pkg: "com.example", choice: "no" } });

    expect(await switched.json()).toEqual({
      yes: 0, no: 1, all_yes: 0, all_no: 1, unknown: 0, all_unknown: 0,
      // rom 为空的票在 `package_vote_counts` 里也落在 "Android" 这一格。
      systems: { Android: { yes: 0, no: 1, unknown: 0 } },
    });
    expect(db.packageVotes.size).toBe(1);
  });

  it("stores 不知道 as a null verdict that enters no ratio", async () => {
    const db = new FakeD1();
    const response = await call(db, PACKAGE, { body: { pkg: "com.example", choice: "unknown" } });

    expect(await response.json()).toEqual({
      yes: 0, no: 0, all_yes: 0, all_no: 0, unknown: 1, all_unknown: 1,
      systems: { Android: { yes: 0, no: 0, unknown: 1 } },
    });
  });

  it("adds the projected totals to the local votes", async () => {
    const db = new FakeD1();
    db.seedPackageBaseline("com.example", { yes: 3, no: 1, unknown: 2 });

    const response = await call(db, PACKAGE, { body: { pkg: "com.example", choice: "yes" } });

    expect(await response.json()).toMatchObject({ yes: 4, no: 1, all_yes: 4, all_no: 1, unknown: 2, all_unknown: 2 });
  });

  it("rate limits the 31st vote in the same minute", async () => {
    const db = new FakeD1();
    for (let index = 0; index < 30; index += 1) {
      const ok = await call(db, PACKAGE, { body: { pkg: `com.example.${index}`, choice: "yes" } });
      expect(ok.status).toBe(200);
    }

    const limited = await call(db, PACKAGE, { body: { pkg: "com.example.last", choice: "yes" } });
    expect(limited.status).toBe(429);
    expect((await limited.json()).error).toBe("rate_limited");
  });

  it("does not take over the snapshot read route", async () => {
    const db = new FakeD1();
    const response = await voteWrite(new Request(`https://edge.test${PACKAGE}`, { method: "GET" }), env(db));
    expect(response).toBeNull();
  });
});

describe("description fix votes", () => {
  it("refuses an unauthenticated vote", async () => {
    const db = new FakeD1();
    db.seedFix("7");
    const response = await call(db, FIX, { token: null, body: { p_id: 7, p_agree: true } });

    expect(response.status).toBe(401);
    expect(db.fixVotes.size).toBe(0);
  });

  it("refuses a banned principal", async () => {
    const db = new FakeD1({ banned: true });
    db.seedFix("7");
    const response = await call(db, FIX, { body: { p_id: 7, p_agree: true } });

    expect(response.status).toBe(403);
    expect(db.fixVotes.size).toBe(0);
  });

  it("rejects a missing fix id", async () => {
    const db = new FakeD1();
    const response = await call(db, FIX, { body: { p_agree: true } });

    expect(response.status).toBe(400);
    expect(await response.json()).toEqual({ error: "invalid_body", field: "id" });
  });

  it("rejects an agree flag it cannot read", async () => {
    const db = new FakeD1();
    db.seedFix("7");
    const response = await call(db, FIX, { body: { p_id: 7, p_agree: "maybe" } });

    expect(response.status).toBe(400);
    expect(await response.json()).toEqual({ error: "invalid_body", field: "agree" });
    expect(db.fixVotes.size).toBe(0);
  });

  it("answers null for a fix the projection does not know", async () => {
    const db = new FakeD1();
    const response = await call(db, FIX, { body: { p_id: 999, p_agree: true } });

    expect(response.status).toBe(200);
    expect(await response.text()).toBe("null");
    expect(db.fixVotes.size).toBe(0);
  });

  it("records 认同 and answers agrees/disagrees/applied", async () => {
    const db = new FakeD1();
    db.seedFix("7");
    const response = await call(db, FIX, { body: { p_id: 7, p_voter: USER_ID, p_agree: true } });

    expect(response.status).toBe(200);
    expect(await response.json()).toEqual({ agrees: 1, disagrees: 0, applied: false });
    expect([...db.fixVotes.values()][0]).toMatchObject({ fix_id: "7", agree: 1, voter: USER_ID });
  });

  it("counts a repeated 认同 once", async () => {
    const db = new FakeD1();
    db.seedFix("7");
    await call(db, FIX, { body: { id: 7, agree: true } });
    const again = await call(db, FIX, { body: { id: 7, agree: true } });

    expect((await again.json()).agrees).toBe(1);
    expect(db.fixVotes.size).toBe(1);
  });

  it("switches to 不认同 on the other side", async () => {
    const db = new FakeD1();
    db.seedFix("7");
    await call(db, FIX, { body: { id: 7, agree: true } });
    const switched = await call(db, FIX, { body: { id: 7, agree: false } });

    expect(await switched.json()).toEqual({ agrees: 0, disagrees: 1, applied: false });
    expect(db.fixVotes.size).toBe(1);
  });

  it("applies at 8 of 10 total votes and 80% agreement", async () => {
    const db = new FakeD1();
    db.seedFix("7", { agrees: 7, disagrees: 2 });
    const response = await call(db, FIX, { body: { id: 7, agree: true } });

    expect(await response.json()).toEqual({ agrees: 8, disagrees: 2, applied: true });
  });

  it("uses total votes: 7 of 10 fails, while 16 of 20 passes", async () => {
    const tooFewAgrees = new FakeD1();
    tooFewAgrees.seedFix("7", { agrees: 6, disagrees: 3 });
    const short = await call(tooFewAgrees, FIX, { body: { id: 7, agree: true } });
    expect(await short.json()).toEqual({ agrees: 7, disagrees: 3, applied: false });

    const exactShare = new FakeD1();
    exactShare.seedFix("8", { agrees: 15, disagrees: 4 });
    const pass = await call(exactShare, FIX, { body: { id: 8, agree: true } });
    expect(await pass.json()).toEqual({ agrees: 16, disagrees: 4, applied: true });
  });

  it("does not pass before 10 total votes even with 100% agreement", async () => {
    const db = new FakeD1();
    db.seedFix("7", { agrees: 8, disagrees: 0 });
    const response = await call(db, FIX, { body: { id: 7, agree: true } });

    expect(await response.json()).toEqual({ agrees: 9, disagrees: 0, applied: false });
  });

  it("rate limits the 21st vote in the same minute", async () => {
    const db = new FakeD1();
    for (let index = 0; index < 20; index += 1) {
      db.seedFix(`9${index}`);
      const ok = await call(db, FIX, { body: { id: `9${index}`, agree: true } });
      expect(ok.status).toBe(200);
    }

    db.seedFix("999");
    const limited = await call(db, FIX, { body: { id: 999, agree: true } });
    expect(limited.status).toBe(429);
    expect((await limited.json()).error).toBe("rate_limited");
  });
});

describe("recommendation votes", () => {
  it("refuses an unauthenticated vote", async () => {
    const db = new FakeD1();
    db.seedRecommendation("53");
    const response = await call(db, RECOMMEND, { token: null, body: { p_id: 53, p_agree: true } });

    expect(response.status).toBe(401);
    expect(db.recommendVotes.size).toBe(0);
  });

  it("refuses a banned principal", async () => {
    const db = new FakeD1({ banned: true });
    db.seedRecommendation("53");
    const response = await call(db, RECOMMEND, { body: { p_id: 53, p_agree: true } });

    expect(response.status).toBe(403);
    expect(db.recommendVotes.size).toBe(0);
  });

  it("rejects a missing entry id", async () => {
    const db = new FakeD1();
    const response = await call(db, RECOMMEND, { body: { p_agree: true } });

    expect(response.status).toBe(400);
    expect(await response.json()).toEqual({ error: "invalid_body", field: "id" });
  });

  it("answers null for an entry the projection does not know", async () => {
    const db = new FakeD1();
    const response = await call(db, RECOMMEND, { body: { p_id: 999, p_agree: true } });

    expect(response.status).toBe(200);
    expect(await response.text()).toBe("null");
    expect(db.recommendVotes.size).toBe(0);
  });

  it("records 认同 without an explicit p_agree, like coalesce(p_agree, true)", async () => {
    const db = new FakeD1();
    db.seedRecommendation("53");
    const response = await call(db, RECOMMEND, { body: { p_id: 53 } });

    expect(response.status).toBe(200);
    expect(await response.json()).toEqual({ agrees: 1, disagrees: 0, applied: false });
  });

  it("counts a repeated 认同 once and switches on the other side", async () => {
    const db = new FakeD1();
    db.seedRecommendation("53");
    await call(db, RECOMMEND, { body: { id: 53, agree: true } });
    const again = await call(db, RECOMMEND, { body: { id: 53, agree: true } });
    expect((await again.json()).agrees).toBe(1);
    expect(db.recommendVotes.size).toBe(1);

    const switched = await call(db, RECOMMEND, { body: { id: 53, agree: false } });
    expect(await switched.json()).toEqual({ agrees: 0, disagrees: 1, applied: false });
    expect(db.recommendVotes.size).toBe(1);
  });

  it("marks the entry applied at 10 agreeing votes and 80% approval", async () => {
    const db = new FakeD1();
    db.seedRecommendation("53", { agrees: 9, disagrees: 2 });
    const response = await call(db, RECOMMEND, { body: { id: 53, agree: true } });

    expect(await response.json()).toEqual({ agrees: 10, disagrees: 2, applied: true });
  });

  it("keeps the entry pending below 10 agreeing votes or below 80%", async () => {
    const tooFew = new FakeD1();
    tooFew.seedRecommendation("54", { agrees: 8, disagrees: 0 });
    const short = await call(tooFew, RECOMMEND, { body: { id: 54, agree: true } });
    expect(await short.json()).toEqual({ agrees: 9, disagrees: 0, applied: false });

    const tooManyDisagrees = new FakeD1();
    tooManyDisagrees.seedRecommendation("55", { agrees: 9, disagrees: 3 });
    const rejected = await call(tooManyDisagrees, RECOMMEND, { body: { id: 55, agree: true } });
    expect(await rejected.json()).toEqual({ agrees: 10, disagrees: 3, applied: false });
  });

  it("rate limits the 21st vote in the same minute", async () => {
    const db = new FakeD1();
    for (let index = 0; index < 20; index += 1) {
      db.seedRecommendation(`7${index}`);
      const ok = await call(db, RECOMMEND, { body: { id: `7${index}`, agree: true } });
      expect(ok.status).toBe(200);
    }

    db.seedRecommendation("799");
    const limited = await call(db, RECOMMEND, { body: { id: 799, agree: true } });
    expect(limited.status).toBe(429);
    expect((await limited.json()).error).toBe("rate_limited");
  });
});

describe("the vote write module itself", () => {
  it("does not take over a path it does not serve", async () => {
    const db = new FakeD1();
    for (const path of ["/api/v1/votes", "/api/v1/plans", "/api/v1/description-fixes"]) {
      expect(await voteWrite(new Request(`https://edge.test${path}`, { method: "POST" }), env(db))).toBeNull();
    }
  });

  it("answers 405 on a method it does not serve", async () => {
    const db = new FakeD1();
    const response = await voteWrite(new Request(`https://edge.test${PLAN}`, { method: "DELETE" }), env(db));

    expect(response.status).toBe(405);
    expect(response.headers.get("Allow")).toBe("POST");
  });

  it("refuses a body that is not JSON", async () => {
    const db = new FakeD1();
    const response = await call(db, PLAN, { body: { id: 42 }, contentType: "text/plain" });

    expect(response.status).toBe(415);
    expect(await response.json()).toEqual({ error: "unsupported_media_type" });
  });

  it("refuses a body that does not parse", async () => {
    const db = new FakeD1();
    const request = new Request(`https://edge.test${PLAN}`, {
      method: "POST",
      headers: { "Content-Type": "application/json", Authorization: `Bearer ${TOKEN}` },
      body: "{",
    });
    const response = await voteWrite(request, env(db));

    expect(response.status).toBe(400);
    expect(await response.json()).toEqual({ error: "invalid_json" });
  });

  it("fails closed when the identity secret is missing", async () => {
    const db = new FakeD1();
    const response = await voteWrite(
      new Request(`https://edge.test${PLAN}`, {
        method: "POST",
        headers: { "Content-Type": "application/json", Authorization: `Bearer ${TOKEN}` },
        body: JSON.stringify({ id: 42 }),
      }),
      { DB: db, IDENTITY_HMAC_SECRET: "short" },
    );

    expect(response.status).toBe(503);
    expect(await response.json()).toEqual({ error: "identity_not_configured" });
    expect(db.planVotes.size).toBe(0);
  });
});
