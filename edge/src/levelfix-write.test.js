// 级别修正 + 包新增写侧（edge/src/levelfix-write.js）的套件，与其余 edge 测试一样用 vitest（CI 跑 `npm test`）。
//
// FakeD1 和 comment-write.test.js / vote-write.test.js 里那个同源，是「协议/状态机替身」，不是 SQLite
// 模拟器：它只证明 Worker 的分支与参数绑定，不证明真实 D1 的 SQL 语法、约束、事务或并发。
import { describe, expect, it } from "vitest";

import { hmacFingerprint } from "./identity.js";
import { levelfixWrite } from "./levelfix-write.js";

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

const SEP = "\u0000";

class FakeD1 {
  constructor({ banned = false } = {}) {
    this.banned = banned;
    this.throttle = new Map();
    this.fixVotes = new Map();
    this.ballots = new Map();
    this.localFixes = new Map();
    this.additionVotes = new Map();
    this.snapshotFixes = new Map();
    this.snapshotBallots = new Map();
    this.additions = new Map();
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
    return statements.map((statement) => {
      const result = this.exec(statement._sql, statement._args());
      return { success: true, meta: { changes: result.changes }, results: result.rows };
    });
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
      const id = `${bucket}${SEP}${key}`;
      const previous = this.throttle.get(id);
      const count = previous && Number(previous.window_start) === Number(windowStart) ? previous.count + 1 : 1;
      this.throttle.set(id, { window_start: Number(windowStart), count });
      return { rows: [{ count }], changes: 1 };
    }

    if (sql.includes("INSERT INTO level_fix_votes")) {
      const [fixId, voter, agree, createdAt] = args;
      this.fixVotes.set(`${fixId}${SEP}${voter}`, { fix_id: fixId, voter, agree, created_at: createdAt });
      return { rows: [], changes: 1 };
    }
    if (sql.includes("FROM level_fix_votes")) {
      const rows = [...this.fixVotes.values()].filter((row) => row.fix_id === args[0]);
      // SQLite 的 `sum()` 在空集上是 NULL，不是 0：调用方的 `?? 0` 就是为这个写的。
      if (rows.length === 0) return { rows: [{ agrees: null, disagrees: null }], changes: 0 };
      return {
        rows: [{
          agrees: rows.filter((row) => row.agree === 1).length,
          disagrees: rows.filter((row) => row.agree === 0).length,
        }],
        changes: 0,
      };
    }

    if (sql.includes("INSERT INTO level_fix_ballots")) {
      const [pkg, dimension, choice, voter, voterName, note, createdAt, updatedAt] = args;
      const key = `${pkg}${SEP}${dimension}${SEP}${voter}`;
      const existing = this.ballots.get(key);
      const keptName = voterName !== "" ? voterName : (existing?.voter_name ?? "");
      let keptNote = existing?.note ?? "";
      if (choice === "unknown") keptNote = "";
      else if (dimension === "level" && note !== "") keptNote = note;
      this.ballots.set(key, {
        pkg,
        dimension,
        choice,
        voter,
        voter_name: keptName,
        note: keptNote,
        created_at: existing?.created_at ?? createdAt,
        updated_at: updatedAt,
      });
      return { rows: [], changes: 1 };
    }
    if (sql.includes("FROM level_fix_ballots_snapshot")) {
      const rows = [...this.snapshotBallots.values()].filter((row) => row.pkg === args[0])
        .map(({ dimension, choice, votes }) => ({ dimension, choice, votes }));
      return { rows, changes: 0 };
    }
    if (sql.includes("FROM level_fix_ballots")) {
      const pkg = args[0];
      const scoped = [...this.ballots.values()].filter((row) => row.pkg === pkg);
      if (sql.includes("GROUP BY dimension, choice")) {
        const groups = new Map();
        for (const row of scoped) {
          const key = `${row.dimension}${SEP}${row.choice}`;
          groups.set(key, (groups.get(key) ?? 0) + 1);
        }
        return {
          rows: [...groups.entries()].map(([key, votes]) => {
            const [dimension, choice] = key.split(SEP);
            return { dimension, choice, votes };
          }),
          changes: 0,
        };
      }
      if (sql.includes("voter = ?")) {
        const rows = scoped.filter((row) => row.voter === args[1])
          .map(({ dimension, choice }) => ({ dimension, choice }));
        return { rows, changes: 0 };
      }
      const note = scoped
        .filter((row) => row.dimension === "level" && row.choice !== "unknown" && row.note !== "")
        .sort((left, right) => (left.updated_at < right.updated_at ? 1 : -1))[0];
      return { rows: note ? [{ note: note.note }] : [], changes: 0 };
    }

    if (sql.includes("INSERT INTO level_fixes")) {
      // 两条插入语句共用这个前缀，靠绑定个数分开：结算那条 9 个（含 impact / applied_at），
      // 0033 的提案那条 8 个（`LOCAL_FIX_PROPOSAL_INSERT_SQL`，applied 恒 0）。
      if (args.length === 8) {
        const [id, pkg, removal, note, author, authorId, createdAt, updatedAt] = args;
        this.localFixes.set(id, {
          id, pkg, removal, impact: null, system_app: null, note, author, author_id: authorId,
          applied: 0, applied_at: null, superseded_at: null, created_at: createdAt, updated_at: updatedAt,
        });
        return { rows: [], changes: 1 };
      }
      const [id, pkg, removal, impact, systemApp, note, appliedAt, createdAt, updatedAt] = args;
      this.localFixes.set(id, {
        id, pkg, removal, impact, system_app: systemApp, note, applied: 1,
        applied_at: appliedAt, superseded_at: null, created_at: createdAt, updated_at: updatedAt,
      });
      return { rows: [], changes: 1 };
    }
    if (sql.includes("UPDATE level_fixes SET removal")) {
      const [removal, note, updatedAt, id] = args;
      const row = this.localFixes.get(id);
      if (!row) return { rows: [], changes: 0 };
      row.removal = removal;
      row.note = note;
      row.updated_at = updatedAt;
      return { rows: [], changes: 1 };
    }
    if (sql.includes("SET impact = coalesce")) {
      const hasRemoval = sql.includes("removal = ?");
      const [impact, systemApp, updatedAt, pkg, removal] = args;
      let changes = 0;
      for (const row of this.localFixes.values()) {
        if (row.pkg !== pkg || row.applied !== 1 || row.superseded_at !== null) continue;
        if (hasRemoval && row.removal !== removal) continue;
        if (impact !== null) row.impact = impact;
        if (systemApp !== null) row.system_app = systemApp;
        row.updated_at = updatedAt;
        changes += 1;
      }
      return { rows: [], changes };
    }
    if (sql.includes("UPDATE level_fixes SET superseded_at")) {
      const [stamp, updatedAt, pkg, rowId] = args;
      let changes = 0;
      for (const row of this.localFixes.values()) {
        if (row.pkg === pkg && row.id !== rowId && row.superseded_at === null) {
          row.superseded_at = stamp;
          row.updated_at = updatedAt;
          changes += 1;
        }
      }
      return { rows: [], changes };
    }
    if (sql.includes("FROM level_fixes_snapshot")) {
      if (sql.includes("count(*) AS applied")) {
        const applied = [...this.snapshotFixes.values()].filter((row) => row.pkg === args[0] && row.applied === 1).length;
        return { rows: [{ applied }], changes: 0 };
      }
      if (sql.includes("WHERE id = ?")) {
        const row = this.snapshotFixes.get(args[0]);
        return { rows: row ? [row] : [], changes: 0 };
      }
      const row = [...this.snapshotFixes.values()].find((entry) => entry.pkg === args[0] && entry.applied === 1);
      return { rows: row ? [{ applied: 1 }] : [], changes: 0 };
    }
    if (sql.includes("FROM level_fixes")) {
      if (sql.includes("count(*) AS applied")) {
        const applied = [...this.localFixes.values()].filter((row) => row.pkg === args[0] && row.applied === 1).length;
        return { rows: [{ applied }], changes: 0 };
      }
      // 0033：`level_fix_add` 的「同一 (包, 身份) 已有悬空提案」查询。
      if (sql.includes("author_id = ?")) {
        const [pkg, authorId] = args;
        const row = [...this.localFixes.values()]
          .filter((entry) => entry.pkg === pkg && entry.author_id === authorId
            && entry.applied === 0 && entry.superseded_at === null)
          .sort((left, right) => (left.created_at < right.created_at ? 1 : -1))[0];
        return { rows: row ? [{ id: row.id }] : [], changes: 0 };
      }
      if (sql.includes("WHERE id = ?")) {
        const row = this.localFixes.get(args[0]);
        return { rows: row ? [row] : [], changes: 0 };
      }
      const row = [...this.localFixes.values()].find((entry) => entry.pkg === args[0] && entry.applied === 1);
      return { rows: row ? [{ applied: 1 }] : [], changes: 0 };
    }

    if (sql.includes("FROM package_additions_snapshot")) {
      const row = this.additions.get(args[0]);
      return { rows: row ? [row] : [], changes: 0 };
    }
    if (sql.includes("INSERT INTO package_addition_votes")) {
      const [additionId, voter, agree, createdAt] = args;
      this.additionVotes.set(`${additionId}${SEP}${voter}`, {
        addition_id: additionId, voter, agree, created_at: createdAt,
      });
      return { rows: [], changes: 1 };
    }
    if (sql.includes("FROM package_addition_votes")) {
      if (sql.includes("sum(CASE")) {
        const rows = [...this.additionVotes.values()].filter((row) => row.addition_id === args[0]);
        if (rows.length === 0) return { rows: [{ agrees: null, disagrees: null }], changes: 0 };
        return {
          rows: [{
            agrees: rows.filter((row) => row.agree === 1).length,
            disagrees: rows.filter((row) => row.agree === 0).length,
          }],
          changes: 0,
        };
      }
      const row = [...this.additionVotes.values()]
        .find((entry) => entry.addition_id === args[0] && entry.voter === args[1]);
      return { rows: row ? [{ agree: row.agree }] : [], changes: 0 };
    }

    return { rows: [], changes: 0 };
  }

  /** 投影基线：`level_fixes_snapshot` 的一条提案（上游历史）。 */
  seedSnapshotFix(id, { pkg = "com.example.app", removal = "Expert", applied = 0, agrees = 0, disagrees = 0 } = {}) {
    this.snapshotFixes.set(id, { id, pkg, removal, applied, agrees, disagrees });
  }

  /** 投影基线：`level_fix_ballots_snapshot` 的合计（`{level: {Expert: 29}, impact: {...}}`）。 */
  seedSnapshotBallots(pkg, byDimension) {
    for (const [dimension, choices] of Object.entries(byDimension)) {
      for (const [choice, votes] of Object.entries(choices)) {
        this.snapshotBallots.set(`${pkg}${SEP}${dimension}${SEP}${choice}`, { pkg, dimension, choice, votes });
      }
    }
  }

  /** 投影：`package_additions_snapshot` 的一条上报。 */
  seedAddition(id, overrides = {}) {
    this.additions.set(id, {
      id,
      pkg: "com.example.missing",
      name: "Missing App",
      removal: "Recommended",
      notes: "名单里没有这个包",
      author: "tester",
      applied: 0,
      published: 0,
      agrees: 1,
      disagrees: 0,
      ...overrides,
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
  return levelfixWrite(request, env(db, opts));
}

const ADD = "/api/v1/level-fixes";
const FIX_VOTE = "/api/v1/level-fixes/vote";
const BALLOT = "/api/v1/level-fix-ballots";
const ADDITION_VOTE = "/api/v1/package-addition-votes";

describe("level fix votes", () => {
  it("refuses an unauthenticated vote before touching D1", async () => {
    const db = new FakeD1();
    db.seedSnapshotFix("7", { pkg: "com.example.app" });
    const response = await call(db, FIX_VOTE, { token: null, body: { p_id: 7, p_voter: USER_ID } });

    expect(response.status).toBe(401);
    expect(await response.json()).toEqual({ error: "identity_required" });
    expect(db.fixVotes.size).toBe(0);
  });

  it("refuses a banned principal", async () => {
    const db = new FakeD1({ banned: true });
    db.seedSnapshotFix("7");
    const response = await call(db, FIX_VOTE, { body: { p_id: 7 } });

    expect(response.status).toBe(403);
    expect(await response.json()).toEqual({ error: "banned" });
    expect(db.fixVotes.size).toBe(0);
  });

  it("rejects a missing or malformed id and names the field", async () => {
    const db = new FakeD1();
    for (const body of [{}, { p_id: "0" }, { p_id: "abc" }, { p_id: -3 }]) {
      const response = await call(db, FIX_VOTE, { body });
      expect(response.status).toBe(400);
      expect(await response.json()).toEqual({ error: "invalid_body", field: "id" });
    }
    expect(db.fixVotes.size).toBe(0);
  });

  it("rejects an unreadable p_agree", async () => {
    const db = new FakeD1();
    const response = await call(db, FIX_VOTE, { body: { p_id: 7, p_agree: "maybe" } });

    expect(response.status).toBe(400);
    expect(await response.json()).toEqual({ error: "invalid_body", field: "agree" });
  });

  it("answers the projected baseline plus the local vote with today's parameter names", async () => {
    const db = new FakeD1();
    db.seedSnapshotFix("7", { pkg: "com.example.app", agrees: 3, disagrees: 1 });

    const response = await call(db, FIX_VOTE, { body: { p_id: 7, p_voter: OTHER_ID, p_agree: true } });

    expect(response.status).toBe(200);
    expect(await response.json()).toEqual({ agrees: 4, disagrees: 1, applied: false, needed: 10 });
    // 身份只认请求头：body 里的 p_voter 不进票。
    expect([...db.fixVotes.values()][0]).toMatchObject({ fix_id: "7", voter: USER_ID, agree: 1 });
  });

  it("accepts the short parameter names too", async () => {
    const db = new FakeD1();
    db.seedSnapshotFix("7", { agrees: 3 });

    const response = await call(db, FIX_VOTE, { body: { id: 7, agree: false } });

    expect(await response.json()).toEqual({ agrees: 3, disagrees: 1, applied: false, needed: 10 });
  });

  it("counts the same side twice as one vote", async () => {
    const db = new FakeD1();
    db.seedSnapshotFix("7", { agrees: 3 });
    await call(db, FIX_VOTE, { body: { p_id: 7, p_agree: true } });
    const again = await call(db, FIX_VOTE, { body: { p_id: 7, p_agree: true } });

    expect(await again.json()).toEqual({ agrees: 4, disagrees: 0, applied: false, needed: 10 });
    expect(db.fixVotes.size).toBe(1);
  });

  it("switches sides in place instead of adding a second vote", async () => {
    const db = new FakeD1();
    db.seedSnapshotFix("7", { agrees: 3, disagrees: 1 });
    await call(db, FIX_VOTE, { body: { p_id: 7, p_agree: true } });
    const flipped = await call(db, FIX_VOTE, { body: { p_id: 7, p_agree: false } });

    expect(await flipped.json()).toEqual({ agrees: 3, disagrees: 2, applied: false, needed: 10 });
    expect(db.fixVotes.size).toBe(1);
    expect([...db.fixVotes.values()][0].agree).toBe(0);
  });

  it("answers JSON null when the proposal is not in the projection", async () => {
    const db = new FakeD1();
    const response = await call(db, FIX_VOTE, { body: { p_id: 424242 } });

    expect(response.status).toBe(200);
    expect(await response.text()).toBe("null");
    expect(db.fixVotes.size).toBe(0);
  });

  it("reports applied from the projection and keeps the flat 10-vote threshold", async () => {
    const db = new FakeD1();
    db.seedSnapshotFix("7", { pkg: "com.example.app", applied: 1, agrees: 30 });

    const response = await call(db, FIX_VOTE, { body: { p_id: 7, p_agree: true } });

    expect(await response.json()).toEqual({ agrees: 31, disagrees: 0, applied: true, needed: 10 });
  });

  it("rate limits the 21st vote in the same minute", async () => {
    const db = new FakeD1();
    db.seedSnapshotFix("7");
    for (let index = 0; index < 20; index += 1) {
      const ok = await call(db, FIX_VOTE, { body: { p_id: 7 } });
      expect(ok.status).toBe(200);
    }

    const limited = await call(db, FIX_VOTE, { body: { p_id: 7 } });
    expect(limited.status).toBe(429);
    const body = await limited.json();
    expect(body.error).toBe("rate_limited");
    expect(body.retryAfter).toBeGreaterThanOrEqual(1);
    expect(body.retryAfter).toBeLessThanOrEqual(60);
  });

  it("rate limits on the IP key even when the principal keeps changing", async () => {
    const db = new FakeD1();
    db.seedSnapshotFix("7");
    for (let index = 0; index < 20; index += 1) {
      const token = index % 2 === 0 ? TOKEN : OTHER_TOKEN;
      const ok = await call(db, FIX_VOTE, { body: { p_id: 7 }, token });
      expect(ok.status).toBe(200);
    }

    const limited = await call(db, FIX_VOTE, { body: { p_id: 7 } });
    expect(limited.status).toBe(429);
  });
});

describe("level fix ballots", () => {
  const PKG = "com.example.app";

  it("refuses an unauthenticated ballot", async () => {
    const db = new FakeD1();
    const response = await call(db, BALLOT, {
      token: null,
      body: { p_pkg: PKG, p_dimension: "level", p_choice: "Expert" },
    });

    expect(response.status).toBe(401);
    expect(db.ballots.size).toBe(0);
  });

  it("refuses a banned principal", async () => {
    const db = new FakeD1({ banned: true });
    const response = await call(db, BALLOT, {
      body: { p_pkg: PKG, p_dimension: "level", p_choice: "Expert" },
    });

    expect(response.status).toBe(403);
    expect(await response.json()).toEqual({ error: "banned" });
    expect(db.ballots.size).toBe(0);
  });

  it("rejects a bad package, dimension or dimension/choice pair", async () => {
    const db = new FakeD1();
    const cases = [
      [{ p_dimension: "level", p_choice: "Expert" }, "pkg"],
      [{ p_pkg: "  ", p_dimension: "level", p_choice: "Expert" }, "pkg"],
      [{ p_pkg: "a".repeat(201), p_dimension: "level", p_choice: "Expert" }, "pkg"],
      [{ p_pkg: PKG, p_dimension: "mood", p_choice: "Expert" }, "dimension"],
      [{ p_pkg: PKG, p_dimension: "level" }, "choice"],
      // `breaks` 是 impact 的选项，不是 level 的。
      [{ p_pkg: PKG, p_dimension: "level", p_choice: "breaks" }, "choice"],
      [{ p_pkg: PKG, p_dimension: "system", p_choice: "Recommended" }, "choice"],
      [{ p_pkg: PKG, p_dimension: "impact", p_choice: 1 }, "choice"],
    ];
    for (const [body, field] of cases) {
      const response = await call(db, BALLOT, { body });
      expect(response.status).toBe(400);
      expect(await response.json()).toEqual({ error: "invalid_body", field });
    }
    expect(db.ballots.size).toBe(0);
  });

  it("answers the three-dimension state after the first ballot", async () => {
    const db = new FakeD1();
    const response = await call(db, BALLOT, {
      body: {
        p_pkg: PKG,
        p_dimension: "level",
        p_choice: "Expert",
        p_note: "删了会丢相机算法",
        p_voter: OTHER_ID,
        p_name: "阿蒙",
      },
    });

    expect(response.status).toBe(200);
    expect(await response.json()).toEqual({
      pkg: PKG,
      needed: 10,
      share: 0.8,
      applied: false,
      votes: { level: { Expert: 1 }, impact: {}, system: {} },
      mine: { level: "Expert" },
    });
    expect([...db.ballots.values()][0]).toMatchObject({
      pkg: PKG, dimension: "level", choice: "Expert", voter: USER_ID, voter_name: "阿蒙",
      note: "删了会丢相机算法",
    });
  });

  it("keeps one vote per dimension and switches it in place", async () => {
    const db = new FakeD1();
    await call(db, BALLOT, { body: { pkg: PKG, dimension: "level", choice: "Advanced" } });
    const flipped = await call(db, BALLOT, { body: { p_pkg: PKG, p_dimension: "level", p_choice: "Expert" } });

    expect((await flipped.json()).votes).toEqual({ level: { Expert: 1 }, impact: {}, system: {} });
    expect(db.ballots.size).toBe(1);
    expect([...db.ballots.values()][0].choice).toBe("Expert");
  });

  it("counts the same choice twice as one vote", async () => {
    const db = new FakeD1();
    await call(db, BALLOT, { body: { p_pkg: PKG, p_dimension: "impact", p_choice: "bootloop" } });
    const again = await call(db, BALLOT, { body: { p_pkg: PKG, p_dimension: "impact", p_choice: "bootloop" } });

    expect((await again.json()).votes.impact).toEqual({ bootloop: 1 });
    expect(db.ballots.size).toBe(1);
  });

  it("accepts unknown in every dimension and drops the note attached to it", async () => {
    const db = new FakeD1();
    for (const dimension of ["level", "impact", "system"]) {
      const response = await call(db, BALLOT, {
        body: { p_pkg: PKG, p_dimension: dimension, p_choice: "unknown", p_note: "不敢断定" },
      });
      expect(response.status).toBe(200);
      expect((await response.json()).votes[dimension]).toEqual({ unknown: 1 });
    }
    for (const row of db.ballots.values()) expect(row.note).toBe("");
  });

  it("adds the projected tally so a ballot does not restart the count at 1", async () => {
    const db = new FakeD1();
    db.seedSnapshotBallots(PKG, { level: { Expert: 4 }, impact: { breaks: 2 }, system: { yes: 3 } });

    const response = await call(db, BALLOT, { body: { p_pkg: PKG, p_dimension: "level", p_choice: "Expert" } });

    const body = await response.json();
    expect(body.votes).toEqual({ level: { Expert: 5 }, impact: { breaks: 2 }, system: { yes: 3 } });
    expect(body.mine).toEqual({ level: "Expert" });
  });

  it("settles level at exactly 80% and leaves impact/system untouched below their own bar", async () => {
    const db = new FakeD1();
    db.seedSnapshotBallots(PKG, { level: { Expert: 7, Advanced: 2 }, impact: { breaks: 5 }, system: { yes: 4 } });

    const response = await call(db, BALLOT, {
      body: { p_pkg: PKG, p_dimension: "level", p_choice: "Expert", p_note: "会掉相机" },
    });

    const body = await response.json();
    expect(body.votes.level).toEqual({ Expert: 8, Advanced: 2 });
    expect(body.applied).toBe(true);
    expect(body.needed).toBe(10);
    const settled = [...db.localFixes.values()];
    expect(settled).toHaveLength(1);
    expect(settled[0]).toMatchObject({
      pkg: PKG, removal: "Expert", impact: null, system_app: null, note: "会掉相机", applied: 1,
    });
  });

  it("carries impact and system along only when they pass their own bars", async () => {
    const db = new FakeD1();
    db.seedSnapshotBallots(PKG, {
      level: { Expert: 9 },
      impact: { breaks: 10 },
      system: { yes: 8, no: 2 },
    });

    const body = await (await call(db, BALLOT, {
      body: { p_pkg: PKG, p_dimension: "level", p_choice: "Expert", p_note: "会掉相机" },
    })).json();

    expect(body.applied).toBe(true);
    expect(db.localFixes.values().next().value).toMatchObject({
      pkg: PKG, removal: "Expert", impact: "breaks", system_app: 1, applied: 1,
    });
  });

  it("settles level at 16 of 20 (80%)", async () => {
    const db = new FakeD1();
    db.seedSnapshotBallots(PKG, { level: { Expert: 15, Advanced: 4 } });

    const body = await (await call(db, BALLOT, {
      body: { p_pkg: PKG, p_dimension: "level", p_choice: "Expert" },
    })).json();

    expect(body.applied).toBe(true);
    expect(body.votes.level).toEqual({ Expert: 16, Advanced: 4 });
  });

  it("does not settle level below 10 decided votes even when unanimous", async () => {
    const db = new FakeD1();
    db.seedSnapshotBallots(PKG, { level: { Expert: 8 } });

    const body = await (await call(db, BALLOT, {
      body: { p_pkg: PKG, p_dimension: "level", p_choice: "Expert" },
    })).json();

    expect(body.votes.level).toEqual({ Expert: 9 });
    expect(body.applied).toBe(false);
    expect(db.localFixes.size).toBe(0);
  });

  it("does not settle level at 7 of 10 when the top share misses 80%", async () => {
    const db = new FakeD1();
    db.seedSnapshotBallots(PKG, { level: { Expert: 6, Advanced: 3 } });

    const body = await (await call(db, BALLOT, {
      body: { p_pkg: PKG, p_dimension: "level", p_choice: "Expert" },
    })).json();

    expect(body.votes.level).toEqual({ Expert: 7, Advanced: 3 });
    expect(body.applied).toBe(false);
    expect(db.localFixes.size).toBe(0);
  });

  it("excludes unknown ballots from the 10-vote quorum", async () => {
    const db = new FakeD1();
    db.seedSnapshotBallots(PKG, { level: { Expert: 9, unknown: 5 } });

    const body = await (await call(db, BALLOT, {
      body: { p_pkg: PKG, p_dimension: "level", p_choice: "Expert" },
    })).json();

    expect(body.votes.level).toEqual({ Expert: 10, unknown: 5 });
    expect(body.applied).toBe(true);
  });

  it("settles impact independently at 10 votes without needing level to pass", async () => {
    const db = new FakeD1();
    // 本机已挂了一条 applied 行，另有旧的 level 票。
    db.localFixes.set("100", {
      id: "100", pkg: PKG, removal: "Expert", impact: null, system_app: null,
      note: "", author: "", author_id: USER_ID, applied: 1,
      applied_at: utcMicros(Date.now()), superseded_at: null,
      created_at: utcMicros(Date.now()), updated_at: utcMicros(Date.now()),
    });
    db.seedSnapshotBallots(PKG, { level: { Expert: 4, Advanced: 4 }, impact: { breaks: 9 } });

    const body = await (await call(db, BALLOT, {
      body: { p_pkg: PKG, p_dimension: "impact", p_choice: "breaks" },
    })).json();

    expect(body.votes.impact).toEqual({ breaks: 10 });
    expect(db.localFixes.get("100")).toMatchObject({ impact: "breaks", system_app: null });
    // impact 过线没有把未过线的级别写进去；applied 仍来自已有的级别行。
    expect(db.localFixes.size).toBe(1);
  });

  it("does not create an applied fix when only impact passes", async () => {
    const db = new FakeD1();
    db.seedSnapshotBallots(PKG, { level: { Expert: 4, Advanced: 4 }, impact: { breaks: 9 } });

    await call(db, BALLOT, {
      body: { p_pkg: PKG, p_dimension: "impact", p_choice: "breaks" },
    });

    expect(db.localFixes.size).toBe(0);
  });

  it("rate limits the 31st ballot in the same minute", async () => {
    const db = new FakeD1();
    for (let index = 0; index < 30; index += 1) {
      const ok = await call(db, BALLOT, { body: { p_pkg: PKG, p_dimension: "system", p_choice: "yes" } });
      expect(ok.status).toBe(200);
    }

    const limited = await call(db, BALLOT, { body: { p_pkg: PKG, p_dimension: "system", p_choice: "no" } });
    expect(limited.status).toBe(429);
    expect((await limited.json()).error).toBe("rate_limited");
  });
});

describe("package addition votes", () => {
  it("refuses an unauthenticated vote", async () => {
    const db = new FakeD1();
    db.seedAddition("11");
    const response = await call(db, ADDITION_VOTE, { token: null, body: { p_id: 11, p_agree: true } });

    expect(response.status).toBe(401);
    expect(db.additionVotes.size).toBe(0);
  });

  it("refuses a banned principal", async () => {
    const db = new FakeD1({ banned: true });
    db.seedAddition("11");
    const response = await call(db, ADDITION_VOTE, { body: { p_id: 11 } });

    expect(response.status).toBe(403);
    expect(db.additionVotes.size).toBe(0);
  });

  it("rejects a missing id", async () => {
    const db = new FakeD1();
    const response = await call(db, ADDITION_VOTE, { body: { p_agree: true } });

    expect(response.status).toBe(400);
    expect(await response.json()).toEqual({ error: "invalid_body", field: "id" });
  });

  it("answers the whole upstream row shape after the vote", async () => {
    const db = new FakeD1();
    db.seedAddition("11", { applied: 1, agrees: 1, disagrees: 0, published: 0 });

    const response = await call(db, ADDITION_VOTE, { body: { p_id: 11, p_voter: OTHER_ID, p_agree: true } });

    expect(response.status).toBe(200);
    expect(await response.json()).toEqual({
      id: "11",
      pkg: "com.example.missing",
      name: "Missing App",
      removal: "Recommended",
      notes: "名单里没有这个包",
      author: "tester",
      device: "",
      applied: true,
      published: false,
      agrees: 2,
      disagrees: 0,
      mine: true,
      needed: 1,
      share: 0.6,
    });
    expect([...db.additionVotes.values()][0]).toMatchObject({ addition_id: "11", voter: USER_ID, agree: 1 });
  });

  it("counts the same side twice as one vote", async () => {
    const db = new FakeD1();
    db.seedAddition("11", { agrees: 1 });
    await call(db, ADDITION_VOTE, { body: { p_id: 11, p_agree: true } });
    const again = await call(db, ADDITION_VOTE, { body: { id: 11, agree: true } });

    const body = await again.json();
    expect(body.agrees).toBe(2);
    expect(db.additionVotes.size).toBe(1);
  });

  it("switches to a no vote in place", async () => {
    const db = new FakeD1();
    // 上报时提交人自投一票、门槛是 1，所以上游那条本来就是 applied；反对票不该把它撤回。
    db.seedAddition("11", { agrees: 1, applied: 1 });
    await call(db, ADDITION_VOTE, { body: { p_id: 11, p_agree: true } });
    const flipped = await call(db, ADDITION_VOTE, { body: { p_id: 11, p_agree: false } });

    const body = await flipped.json();
    expect(body.agrees).toBe(1);
    expect(body.disagrees).toBe(1);
    expect(body.mine).toBe(false);
    expect(body.applied).toBe(true);
    expect(db.additionVotes.size).toBe(1);
  });

  it("settles a pending addition once the votes cross the bar", async () => {
    const db = new FakeD1();
    db.seedAddition("11", { agrees: 0, applied: 0 });

    const body = await (await call(db, ADDITION_VOTE, { body: { p_id: 11, p_agree: true } })).json();

    expect(body.agrees).toBe(1);
    expect(body.applied).toBe(true);
  });

  it("answers JSON null when the addition is not in the projection", async () => {
    const db = new FakeD1();
    const response = await call(db, ADDITION_VOTE, { body: { p_id: 999 } });

    expect(response.status).toBe(200);
    expect(await response.text()).toBe("null");
    expect(db.additionVotes.size).toBe(0);
  });

  it("rate limits the 21st vote in the same minute", async () => {
    const db = new FakeD1();
    db.seedAddition("11");
    for (let index = 0; index < 20; index += 1) {
      const ok = await call(db, ADDITION_VOTE, { body: { p_id: 11, p_agree: index % 2 === 0 } });
      expect(ok.status).toBe(200);
    }

    const limited = await call(db, ADDITION_VOTE, { body: { p_id: 11, p_agree: true } });
    expect(limited.status).toBe(429);
  });
});

describe("level fix proposals (0033)", () => {
  it("refuses an unauthenticated submission before touching D1", async () => {
    const db = new FakeD1();
    const response = await call(db, ADD, { token: null, body: { p_pkg: "com.example.app", p_removal: "Expert" } });

    expect(response.status).toBe(401);
    expect(await response.json()).toEqual({ error: "identity_required" });
    expect(db.localFixes.size).toBe(0);
  });

  it("stores a pending proposal and answers {id}", async () => {
    const db = new FakeD1();
    const response = await call(db, ADD, {
      body: { p_pkg: "com.example.app", p_removal: "Expert", p_note: "这里其实可以删", p_author: "tester" },
    });

    expect(response.status).toBe(200);
    const answered = await response.json();
    // 16 位十进制：客户端当 long 读得动，又远高于上游 bigserial 的量级。
    expect(typeof answered.id).toBe("string");
    expect(answered.id).toMatch(/^[1-9][0-9]{15}$/);
    const stored = db.localFixes.get(answered.id);
    expect(stored).toMatchObject({
      pkg: "com.example.app",
      removal: "Expert",
      note: "这里其实可以删",
      author: "tester",
      // 身份只认请求头：`p_author_id` 不参与认人。
      author_id: USER_ID,
      // 提案还没通过：能不能通过由三维度选票结算说了算。
      applied: 0,
      impact: null,
      system_app: null,
    });
  });

  it("rewrites the pending proposal of the same package and identity instead of adding a second one", async () => {
    const db = new FakeD1();
    const first = await (await call(db, ADD, { body: { p_pkg: "com.example.app", p_removal: "Expert" } })).json();
    const second = await (await call(db, ADD, {
      body: { p_pkg: "com.example.app", p_removal: "Unsafe", p_note: "会 bootloop" },
    })).json();

    expect(second.id).toBe(first.id);
    expect(db.localFixes.size).toBe(1);
    expect(db.localFixes.get(first.id)).toMatchObject({ removal: "Unsafe", note: "会 bootloop" });
  });

  it("lets another identity file its own proposal for the same package", async () => {
    const db = new FakeD1();
    const mine = await (await call(db, ADD, { body: { p_pkg: "com.example.app", p_removal: "Expert" } })).json();
    const theirs = await (await call(db, ADD, {
      token: OTHER_TOKEN,
      body: { p_pkg: "com.example.app", p_removal: "Unsafe" },
    })).json();

    expect(theirs.id).not.toBe(mine.id);
    expect(db.localFixes.size).toBe(2);
  });

  it("answers a literal null for an unusable package or level, writing nothing", async () => {
    const db = new FakeD1();
    // 照原函数：`level_fix_add` 对这两种入参回 JSON `null`，不是 400 ——
    // 客户端对 null 有一句专门的文案（「档位不合法或被限速」）。
    const bodies = [
      { p_pkg: "", p_removal: "Expert" },
      { p_pkg: "com.example.app", p_removal: "" },
      { p_pkg: "com.example.app", p_removal: "unknown" },
      { p_pkg: "com.example.app", p_removal: "Nope" },
      { p_pkg: "a".repeat(201), p_removal: "Expert" },
    ];
    for (const body of bodies) {
      const response = await call(db, ADD, { body });
      expect(response.status).toBe(200);
      expect(await response.json()).toBeNull();
    }
    expect(db.localFixes.size).toBe(0);
  });

  it("rejects a non-string note or author with the field name", async () => {
    const db = new FakeD1();
    const badNote = await call(db, ADD, { body: { p_pkg: "com.example.app", p_removal: "Expert", p_note: 5 } });
    expect(badNote.status).toBe(400);
    expect(await badNote.json()).toEqual({ error: "invalid_body", field: "note" });

    const badAuthor = await call(db, ADD, { body: { p_pkg: "com.example.app", p_removal: "Expert", p_author: [] } });
    expect(badAuthor.status).toBe(400);
    expect(await badAuthor.json()).toEqual({ error: "invalid_body", field: "author" });
    expect(db.localFixes.size).toBe(0);
  });

  it("accepts the short parameter names too", async () => {
    const db = new FakeD1();
    const response = await call(db, ADD, { body: { pkg: "pkg.short", removal: "Advanced" } });

    expect(response.status).toBe(200);
    const answered = await response.json();
    expect(db.localFixes.get(answered.id)).toMatchObject({ pkg: "pkg.short", removal: "Advanced" });
  });

  it("throttles at the original 5 per minute", async () => {
    const db = new FakeD1();
    for (let i = 0; i < 5; i += 1) {
      const ok = await call(db, ADD, { body: { p_pkg: `pkg.throttle.${i}`, p_removal: "Expert" } });
      expect(ok.status).toBe(200);
    }
    const limited = await call(db, ADD, { body: { p_pkg: "pkg.throttle.5", p_removal: "Expert" } });

    expect(limited.status).toBe(429);
    const body = await limited.json();
    expect(body.error).toBe("rate_limited");
    expect(body.retryAfter).toBeGreaterThan(0);
    expect(db.localFixes.size).toBe(5);
  });
});

describe("dispatch", () => {
  it("does not claim a path it does not serve", async () => {
    const db = new FakeD1();
    // 0023 的推荐 / 描述修正提交口与评论口都不归这里。
    expect(await call(db, "/api/v1/comments", { body: {} })).toBeNull();
    expect(await call(db, "/api/v1/level-fix-ballots/extra", { body: {} })).toBeNull();
  });

  it("leaves GET and HEAD to the snapshot reader", async () => {
    const db = new FakeD1();
    // `level-fixes` 现在是读写同路（POST 提交提案、GET 读 0033 的并集视图），两条都要让出去。
    for (const path of [ADD, FIX_VOTE, BALLOT, ADDITION_VOTE]) {
      expect(await call(db, path, { method: "GET", body: undefined })).toBeNull();
      expect(await call(db, path, { method: "HEAD", body: undefined })).toBeNull();
    }
    expect(db.ballots.size).toBe(0);
    expect(db.fixVotes.size).toBe(0);
    expect(db.additionVotes.size).toBe(0);
    expect(db.localFixes.size).toBe(0);
  });

  it("rejects other methods with 405 and an Allow header", async () => {
    const db = new FakeD1();
    for (const path of [ADD, FIX_VOTE, BALLOT, ADDITION_VOTE]) {
      const response = await call(db, path, { method: "PUT", body: {} });
      expect(response.status).toBe(405);
      expect(response.headers.get("Allow")).toBe("POST");
    }
  });

  it("refuses a non-JSON content type", async () => {
    const db = new FakeD1();
    const response = await call(db, BALLOT, {
      contentType: "text/plain",
      body: { p_pkg: "com.example.app", p_dimension: "level", p_choice: "Expert" },
    });

    expect(response.status).toBe(415);
    expect(await response.json()).toEqual({ error: "unsupported_media_type" });
  });

  it("rejects oversized and malformed bodies", async () => {
    const db = new FakeD1();
    const big = await call(db, BALLOT, { body: { p_pkg: "a".repeat(9 * 1024) } });
    expect(big.status).toBe(413);
    expect(await big.json()).toEqual({ error: "payload_too_large" });

    const request = new Request(`https://edge.test${BALLOT}`, {
      method: "POST",
      headers: { "Content-Type": "application/json", Authorization: `Bearer ${TOKEN}`, "CF-Connecting-IP": IP },
      body: "{not json",
    });
    const malformed = await levelfixWrite(request, env(db));
    expect(malformed.status).toBe(400);
    expect(await malformed.json()).toEqual({ error: "invalid_json" });
  });

  it("answers 503 when the identity secret is missing", async () => {
    const db = new FakeD1();
    const response = await call(db, BALLOT, {
      opts: { IDENTITY_HMAC_SECRET: "" },
      body: { p_pkg: "com.example.app", p_dimension: "level", p_choice: "Expert" },
    });

    expect(response.status).toBe(503);
    expect(await response.json()).toEqual({ error: "identity_not_configured" });
    expect(db.ballots.size).toBe(0);
  });
});
