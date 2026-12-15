// 用户产内容三条写侧（edge/src/content-write.js）的套件，与其余 edge 测试一样用 vitest。
//
// FakeD1 和 comment-write.test.js 里那个一样，是「协议/状态机替身」，不是 SQLite 模拟器：它只证明
// Worker 的分支与参数绑定、以及几张表的读写语义（upsert / 覆盖 / 结算），不证明真实 D1 的 SQL 语法、
// 约束、事务或并发。
import { describe, expect, it } from "vitest";

import { hmacFingerprint } from "./identity.js";
import { contentWrite } from "./content-write.js";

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
    this.additions = new Map(); // pkg -> 本地档案行
    this.additionSnapshot = new Map(); // pkg -> 上游投影行
    this.additionVotes = new Map(); // `${additionId}\0${voter}` -> agree
    this.stampVotes = new Map(); // `${pkg}\0${voter}` -> { title, voter_name }
    this.stamps = new Map(); // pkg -> { title, votes, applied_at }
    this.nonces = new Map(); // nonce -> { ip, issued_at, used_at }
    this.plans = new Map(); // id -> 行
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

  exec(sql, args) {
    if (sql.includes("FROM identity_ban")) {
      return { rows: this.banned ? [{ user_id: USER_ID }] : [], changes: 0 };
    }
    if (sql.includes("identity_credential_fingerprint")) {
      const fingerprint = args[0];
      if (fingerprint === FINGERPRINT) return { rows: [{ user_id: USER_ID, display_name: "", kind: "token" }], changes: 0 };
      if (fingerprint === OTHER_FINGERPRINT) return { rows: [{ user_id: OTHER_ID, display_name: "", kind: "token" }], changes: 0 };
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

    // ------------------------------------------------ 包新增
    if (sql.includes("FROM package_additions_snapshot")) {
      const row = this.additionSnapshot.get(args[0]);
      return { rows: row ? [{ ...row }] : [], changes: 0 };
    }
    if (sql.includes("INSERT INTO package_additions (")) {
      const [id, pkg, name, removal, notes, device, author, authorId, createdAt, updatedAt] = args;
      if (this.additions.has(pkg) || [...this.additions.values()].some((row) => row.id === id)) {
        return { rows: [], changes: 0 };
      }
      this.additions.set(pkg, {
        id, pkg, name, removal, notes, device, author, author_id: authorId,
        applied: 0, published: 0, created_at: createdAt, updated_at: updatedAt,
      });
      return { rows: [], changes: 1 };
    }
    if (sql.includes("SET applied = 1")) {
      const [appliedAt, updatedAt, pkg] = args;
      const row = this.additions.get(pkg);
      if (!row || row.applied === 1) return { rows: [], changes: 0 };
      row.applied = 1;
      row.applied_at = appliedAt;
      row.updated_at = updatedAt;
      return { rows: [], changes: 1 };
    }
    if (sql.includes("UPDATE package_additions SET")) {
      const [name, removal, notes, device, authorNew, author, authorIdNew, authorId, updatedAt, id] = args;
      const row = [...this.additions.values()].find((entry) => entry.id === id);
      if (!row) return { rows: [], changes: 0 };
      Object.assign(row, {
        name, removal, notes, device,
        author: authorNew !== "" ? authorNew : author,
        author_id: authorIdNew !== "" ? authorIdNew : authorId,
        updated_at: updatedAt,
      });
      return { rows: [], changes: 1 };
    }
    if (sql.includes("FROM package_additions WHERE pkg")) {
      const row = this.additions.get(args[0]);
      return { rows: row ? [{ ...row }] : [], changes: 0 };
    }
    if (sql.includes("FROM package_additions WHERE id")) {
      const row = [...this.additions.values()].find((entry) => entry.id === args[0]);
      return { rows: row ? [{ ...row }] : [], changes: 0 };
    }
    if (sql.includes("INSERT INTO package_addition_votes")) {
      const [additionId, voter, createdAt] = args;
      this.additionVotes.set(`${additionId}\u0000${voter}`, { agree: 1, createdAt });
      return { rows: [], changes: 1 };
    }
    if (sql.includes("FROM package_addition_votes")) {
      if (sql.includes("SELECT agree")) {
        const [additionId, voter] = args;
        const row = this.additionVotes.get(`${additionId}\u0000${voter}`);
        return { rows: row ? [{ agree: row.agree }] : [], changes: 0 };
      }
      const additionId = args[0];
      let agrees = 0;
      let disagrees = 0;
      for (const [key, value] of this.additionVotes) {
        if (!key.startsWith(`${additionId}\u0000`)) continue;
        if (value.agree === 1) agrees += 1;
        else disagrees += 1;
      }
      return { rows: [{ agrees, disagrees }], changes: 0 };
    }

    // ------------------------------------------------ 印章
    if (sql.includes("INSERT INTO package_stamp_votes")) {
      const [pkg, title, voter, voterName] = args;
      this.stampVotes.set(`${pkg}\u0000${voter}`, { title, voter_name: voterName });
      return { rows: [], changes: 1 };
    }
    if (sql.includes("FROM package_stamp_votes") && sql.includes("GROUP BY title")) {
      const pkg = args[0];
      const byTitle = new Map();
      for (const [key, value] of this.stampVotes) {
        if (!key.startsWith(`${pkg}\u0000`)) continue;
        byTitle.set(value.title, (byTitle.get(value.title) ?? 0) + 1);
      }
      return { rows: [...byTitle].map(([title, votes]) => ({ title, votes })), changes: 0 };
    }
    if (sql.includes("SELECT title FROM package_stamp_votes")) {
      const [pkg, voter] = args;
      const row = this.stampVotes.get(`${pkg}\u0000${voter}`);
      return { rows: row ? [{ title: row.title }] : [], changes: 0 };
    }
    if (sql.includes("INSERT INTO package_stamps")) {
      const [pkg, title, votes, appliedAt] = args;
      this.stamps.set(pkg, { title, votes, applied_at: appliedAt });
      return { rows: [], changes: 1 };
    }
    if (sql.includes("FROM package_stamps")) {
      const row = this.stamps.get(args[0]);
      return { rows: row ? [{ title: row.title, votes: row.votes }] : [], changes: 0 };
    }

    // ------------------------------------------------ 上传挑战
    if (sql.includes("DELETE FROM upload_nonce")) {
      let changes = 0;
      for (const [nonce, row] of [...this.nonces]) {
        if (row.issued_at < args[0]) {
          this.nonces.delete(nonce);
          changes += 1;
        }
      }
      return { rows: [], changes };
    }
    if (sql.includes("INSERT INTO upload_nonce")) {
      const [nonce, ip, issuedAt] = args;
      this.nonces.set(nonce, { ip, issued_at: issuedAt, used_at: null });
      return { rows: [], changes: 1 };
    }
    if (sql.includes("UPDATE upload_nonce")) {
      const [usedAt, nonce, notBefore, ip] = args;
      const row = this.nonces.get(nonce);
      if (!row || row.used_at !== null || row.issued_at <= notBefore || row.ip !== ip) {
        return { rows: [], changes: 0 };
      }
      row.used_at = usedAt;
      return { rows: [], changes: 1 };
    }

    // ------------------------------------------------ 方案
    if (sql.includes("SELECT owner FROM plans")) {
      const row = this.plans.get(args[0]);
      return { rows: row ? [{ owner: row.owner }] : [], changes: 0 };
    }
    if (sql.includes("INSERT INTO plans (")) {
      const [id, brand, model, marketName, codename, rom, romVersion, romBuild, sdk, title, note,
        packagesJson, bootAt, reporter, owner, isTest, proofLevel, ip, createdAt, updatedAt] = args;
      if (this.plans.has(id)) return { rows: [], changes: 0 };
      this.plans.set(id, {
        id, brand, model, market_name: marketName, codename, rom, rom_version: romVersion,
        rom_build: romBuild, sdk, title, note, packages_json: packagesJson,
        reboot_verified: 1, rebooted_at: bootAt, reporter, owner, is_test: isTest,
        proof_level: proofLevel, submit_ip: ip, created_at: createdAt, updated_at: updatedAt,
      });
      return { rows: [], changes: 1 };
    }
    if (sql.includes("UPDATE plans SET")) {
      const [brand, model, marketName, codename, rom, romVersion, romBuild, sdk, title, note,
        packagesJson, bootAt, reporter, isTest, proofLevel, ip, updatedAt, id, owner] = args;
      const row = this.plans.get(id);
      if (!row || row.owner !== owner) return { rows: [], changes: 0 };
      const pick = (value, fallback) => (value === null || value === undefined ? fallback : value);
      Object.assign(row, {
        brand: pick(brand, row.brand),
        model: pick(model, row.model),
        market_name: pick(marketName, row.market_name),
        codename: pick(codename, row.codename),
        rom: pick(rom, row.rom),
        rom_version: pick(romVersion, row.rom_version),
        rom_build: pick(romBuild, row.rom_build),
        sdk: pick(sdk, row.sdk),
        title: pick(title, row.title),
        note: pick(note, row.note),
        packages_json: packagesJson,
        rebooted_at: bootAt,
        reporter: pick(reporter, row.reporter),
        is_test: pick(isTest, row.is_test),
        proof_level: proofLevel,
        submit_ip: ip,
        updated_at: updatedAt,
      });
      return { rows: [], changes: 1 };
    }

    return { rows: [], changes: 0 };
  }

  /** 预置一条上游包新增档案（0006 的投影）。 */
  seedAdditionSnapshot({ id = "57", pkg, name = "名字", removal = "Advanced", notes = "说明文字", published = 1, agrees = 4, disagrees = 1 } = {}) {
    this.additionSnapshot.set(pkg, {
      id, pkg, name, removal, notes, author: "别人", applied: 1, published, agrees, disagrees,
    });
    return id;
  }

  /** 预置 n 条别人投的章（用来把某枚章顶到门槛）。 */
  seedStampVotes(pkg, title, count, prefix = "other") {
    for (let index = 0; index < count; index += 1) {
      this.stampVotes.set(`${pkg}\u0000${prefix}-${index}`, { title, voter_name: "" });
    }
  }

  /** 预置一条本地方案行（测更新 / 越权）。 */
  seedPlan({ id = "1800000000000001", owner = USER_ID, title = "老标题" } = {}) {
    this.plans.set(id, {
      id, brand: "samsung", model: "SM-F9710", market_name: "", codename: "f97", rom: "oneui",
      rom_version: 16, rom_build: "16.0.3", sdk: 36, title, note: "", packages_json: "[]",
      reboot_verified: 1, rebooted_at: utcMicros(Date.now()), reporter: owner, owner, is_test: 0,
      proof_level: "self-reported", submit_ip: IP, created_at: utcMicros(Date.now()), updated_at: utcMicros(Date.now()),
    });
    return id;
  }
}

function env(db, overrides = {}) {
  return { DB: db, IDENTITY_HMAC_SECRET: SECRET, ...overrides };
}

function call(db, path, { method = "POST", token = TOKEN, body, ip = IP, opts = {} } = {}) {
  const headers = { "Content-Type": "application/json" };
  if (token !== null) headers.Authorization = `Bearer ${token}`;
  if (ip !== null) headers["CF-Connecting-IP"] = ip;
  const request = new Request(`https://edge.test${path}`, {
    method,
    headers,
    body: body === undefined ? undefined : JSON.stringify(body),
  });
  return contentWrite(request, env(db, opts));
}

const ADDITIONS = "/api/v1/package-additions";
const STAMPS = "/api/v1/stamps";
const PLANS = "/api/v1/plan-submits";
const CHALLENGE = "/api/v1/upload-challenge";

const addition = (overrides = {}) => ({
  p_pkg: "com.example.bloat",
  p_name: "示例应用",
  p_removal: "Advanced",
  p_notes: "手机上确实有这个包，总库里搜不到",
  p_device: "Pixel 8 / Android 16",
  p_author: "示例用户",
  p_author_id: "自报的身份",
  ...overrides,
});

const stamp = (overrides = {}) => ({ p_pkg: "com.example.bloat", p_title: "广告", ...overrides });

const planBody = (overrides = {}) => {
  const plan = {
    brand: "samsung",
    model: "SM-F9710",
    market_name: "Galaxy Z Fold8",
    codename: "f97",
    rom: "oneui",
    rom_version: 16,
    rom_build: "16.0.3",
    sdk: 36,
    title: "精简后的方案",
    note: "只保留必要应用",
    packages: ["com.samsung.android.app.spage", "com.samsung.android.bixby.agent"],
    reboot_verified: true,
    rebooted_at: new Date().toISOString(),
    reporter: "示例用户",
    owner: "自报的身份",
    test: false,
    ...overrides.plan,
  };
  return { p_plan: plan, ...overrides.top };
};

describe("content write — 包新增上报", () => {
  it("refuses an unauthenticated report before touching D1", async () => {
    const db = new FakeD1();
    const response = await call(db, ADDITIONS, { token: null, body: addition() });

    expect(response.status).toBe(401);
    expect(await response.json()).toEqual({ error: "identity_required" });
    expect(db.additions.size).toBe(0);
  });

  it("refuses a banned principal", async () => {
    const db = new FakeD1({ banned: true });
    const response = await call(db, ADDITIONS, { body: addition() });

    expect(response.status).toBe(403);
    expect(await response.json()).toEqual({ error: "banned" });
    expect(db.additions.size).toBe(0);
  });

  it("rejects a missing package name and names the field", async () => {
    const db = new FakeD1();
    const response = await call(db, ADDITIONS, { body: addition({ p_pkg: undefined }) });

    expect(response.status).toBe(400);
    expect(await response.json()).toEqual({ error: "invalid_body", field: "pkg" });
    expect(db.additions.size).toBe(0);
  });

  it("answers null (not 4xx) when the package name does not look like one", async () => {
    const db = new FakeD1();
    const response = await call(db, ADDITIONS, { body: addition({ p_pkg: "not a package" }) });

    expect(response.status).toBe(200);
    expect(await response.text()).toBe("null");
    expect(db.additions.size).toBe(0);
  });

  it("answers null when the notes are too short", async () => {
    const db = new FakeD1();
    const response = await call(db, ADDITIONS, { body: addition({ p_notes: "垃圾" }) });

    expect(await response.text()).toBe("null");
    expect(db.additions.size).toBe(0);
  });

  it("answers null when the level is not one of the five", async () => {
    const db = new FakeD1();
    const response = await call(db, ADDITIONS, { body: addition({ p_removal: "Maybe" }) });

    expect(await response.text()).toBe("null");
    expect(db.additions.size).toBe(0);
  });

  it("stores the report, self-votes, applies it and answers the get shape", async () => {
    const db = new FakeD1();
    const response = await call(db, ADDITIONS, { body: addition() });

    expect(response.status).toBe(200);
    const body = await response.json();
    expect(body).toMatchObject({
      pkg: "com.example.bloat",
      name: "示例应用",
      removal: "Advanced",
      notes: "手机上确实有这个包，总库里搜不到",
      device: "Pixel 8 / Android 16",
      author: "示例用户",
      // needed = 1：提交即通过（20261129235500 起的门槛）。
      agrees: 1,
      disagrees: 0,
      mine: true,
      needed: 1,
      share: 0.6,
      applied: true,
      published: false,
    });
    // 投影里不投 device，本地行才有；id 是 16 位十进制（客户端当 long 读）。
    expect(body.id).toMatch(/^[0-9]{16}$/);
    expect(db.additions.size).toBe(1);
    // 身份只认请求头 token：自报的 p_author_id 不会成为 author_id。
    expect(db.additions.get("com.example.bloat").author_id).toBe(USER_ID);
    expect(db.additionVotes.get(`${body.id}\u0000${USER_ID}`).agree).toBe(1);
  });

  it("rewrites the same package instead of opening a second row", async () => {
    const db = new FakeD1();
    const first = await (await call(db, ADDITIONS, { body: addition() })).json();
    const second = await (await call(db, ADDITIONS, { body: addition({ p_name: "改了名字" }) })).json();

    expect(second.id).toBe(first.id);
    expect(second.name).toBe("改了名字");
    expect(db.additions.size).toBe(1);
    // 自投一票不会因为重报变成两票（主键就是幂等点）。
    expect(second.agrees).toBe(1);
  });

  it("never rewrites an upstream record that is already in the projection", async () => {
    const db = new FakeD1();
    db.seedAdditionSnapshot({ pkg: "com.example.bloat" });

    const response = await call(db, ADDITIONS, { body: addition() });

    expect(response.status).toBe(200);
    const body = await response.json();
    expect(body.id).toBe("57");
    expect(body.published).toBe(true);
    expect(body.author).toBe("别人");
    expect(db.additions.size).toBe(0);
  });

  it("rate limits the 6th report in the same minute", async () => {
    const db = new FakeD1();
    for (let index = 0; index < 5; index += 1) {
      const ok = await call(db, ADDITIONS, { body: addition({ p_pkg: `com.example.p${index}` }) });
      expect(ok.status).toBe(200);
    }

    const limited = await call(db, ADDITIONS, { body: addition({ p_pkg: "com.example.p9" }) });
    expect(limited.status).toBe(429);
    const body = await limited.json();
    expect(body.error).toBe("rate_limited");
    expect(body.retryAfter).toBeGreaterThanOrEqual(1);
  });

  it("does not take over the read route on GET", async () => {
    const db = new FakeD1();
    const response = await contentWrite(new Request(`https://edge.test${ADDITIONS}?page=1`, { method: "GET" }), env(db));
    expect(response).toBeNull();
  });
});

describe("content write — 印章", () => {
  it("refuses an unauthenticated stamp", async () => {
    const db = new FakeD1();
    const response = await call(db, STAMPS, { token: null, body: stamp() });

    expect(response.status).toBe(401);
    expect(db.stampVotes.size).toBe(0);
  });

  it("refuses a banned principal", async () => {
    const db = new FakeD1({ banned: true });
    const response = await call(db, STAMPS, { body: stamp() });

    expect(response.status).toBe(403);
    expect(db.stampVotes.size).toBe(0);
  });

  it("rejects a missing title and names the field", async () => {
    const db = new FakeD1();
    const response = await call(db, STAMPS, { body: { p_pkg: "com.example.bloat" } });

    expect(response.status).toBe(400);
    expect(await response.json()).toEqual({ error: "invalid_body", field: "title" });
  });

  it("answers null for a word that is not on the list", async () => {
    const db = new FakeD1();
    const response = await call(db, STAMPS, { body: stamp({ p_title: "流氓" }) });

    expect(response.status).toBe(200);
    expect(await response.text()).toBe("null");
    expect(db.stampVotes.size).toBe(0);
  });

  it("records the stamp and answers all six words in fixed order", async () => {
    const db = new FakeD1();
    const response = await call(db, STAMPS, { body: stamp({ p_name: "示例用户" }) });

    expect(response.status).toBe(200);
    const body = await response.json();
    expect(body.counts.map((row) => row.title)).toEqual(["毒瘤", "病毒", "远控", "木马", "广告", "弹窗"]);
    expect(body.counts.find((row) => row.title === "广告")).toEqual({ title: "广告", votes: 1, share: 1, mine: true });
    expect(body.counts.find((row) => row.title === "病毒")).toEqual({ title: "病毒", votes: 0, share: 0, mine: false });
    expect(body).toMatchObject({ applied: "", applied_votes: 0, needed: 12, share: 0.55, share_needed: 0.55, total: 1 });
    // 一人一包一枚章：换一枚是改票，不会两枚同时挂着。
    expect(db.stampVotes.get("com.example.bloat\u0000" + USER_ID)).toEqual({ title: "广告", voter_name: "示例用户" });
  });

  it("switches the stamp instead of adding a second one", async () => {
    const db = new FakeD1();
    await call(db, STAMPS, { body: stamp() });
    const switched = await (await call(db, STAMPS, { body: stamp({ p_title: "病毒" }) })).json();

    expect(db.stampVotes.size).toBe(1);
    expect(switched.total).toBe(1);
    expect(switched.counts.find((row) => row.mine).title).toBe("病毒");
  });

  it("applies the stamp once it holds 12 votes and 55% of all stamp votes", async () => {
    const db = new FakeD1();
    // 别人已经投了 11 枚「毒瘤」；本机这一枚把票数顶到 12、比例 100%。
    db.seedStampVotes("com.example.bloat", "毒瘤", 11);

    const body = await (await call(db, STAMPS, { body: stamp({ p_title: "毒瘤" }) })).json();

    expect(body.total).toBe(12);
    expect(body.applied).toBe("毒瘤");
    expect(body.applied_votes).toBe(12);
    expect(db.stamps.get("com.example.bloat").title).toBe("毒瘤");
  });

  it("keeps the stamp off when the share is under 55%", async () => {
    const db = new FakeD1();
    // 12 枚「毒瘤」对 11 枚「广告」：52.2%，不够。
    db.seedStampVotes("com.example.bloat", "毒瘤", 11);
    db.seedStampVotes("com.example.bloat", "广告", 11, "other-ad");

    const body = await (await call(db, STAMPS, { body: stamp({ p_title: "广告" }) })).json();

    expect(body.total).toBe(23);
    expect(body.applied).toBe("");
    expect(db.stamps.size).toBe(0);
  });

  it("rate limits the 21st stamp in the same minute", async () => {
    const db = new FakeD1();
    for (let index = 0; index < 20; index += 1) {
      const ok = await call(db, STAMPS, { body: stamp({ p_pkg: `com.example.s${index}` }) });
      expect(ok.status).toBe(200);
    }

    const limited = await call(db, STAMPS, { body: stamp({ p_pkg: "com.example.s99" }) });
    expect(limited.status).toBe(429);
    expect((await limited.json()).error).toBe("rate_limited");
  });
});

describe("content write — 上传方案", () => {
  it("refuses an unauthenticated submit", async () => {
    const db = new FakeD1();
    const response = await call(db, PLANS, { token: null, body: planBody() });

    expect(response.status).toBe(401);
    expect(db.plans.size).toBe(0);
  });

  it("refuses a banned principal", async () => {
    const db = new FakeD1({ banned: true });
    const response = await call(db, PLANS, { body: planBody() });

    expect(response.status).toBe(403);
    expect(db.plans.size).toBe(0);
  });

  it("rejects a submit without a plan object", async () => {
    const db = new FakeD1();
    const response = await call(db, PLANS, { body: { p_token: TOKEN } });

    expect(response.status).toBe(400);
    expect(await response.json()).toEqual({ error: "invalid_body", field: "plan" });
  });

  it("rejects an upload that was not reboot-verified", async () => {
    const db = new FakeD1();
    const response = await call(db, PLANS, { body: planBody({ plan: { reboot_verified: false } }) });

    expect(response.status).toBe(400);
    expect(await response.json()).toEqual({ error: "invalid_body", field: "reboot_verified" });
  });

  it("rejects a reboot time in the future and one that is too old", async () => {
    const db = new FakeD1();
    const future = await call(db, PLANS, {
      body: planBody({ plan: { rebooted_at: new Date(Date.now() + 10 * 60 * 1000).toISOString() } }),
    });
    expect(future.status).toBe(400);
    expect(await future.json()).toEqual({ error: "invalid_body", field: "rebooted_at" });

    const old = await call(db, PLANS, {
      body: planBody({ plan: { rebooted_at: new Date(Date.now() - 40 * 24 * 60 * 60 * 1000).toISOString() } }),
    });
    expect(old.status).toBe(400);
    expect(await old.json()).toEqual({ error: "invalid_body", field: "rebooted_at" });
  });

  it("rejects an empty or oversized package list", async () => {
    const db = new FakeD1();
    const empty = await call(db, PLANS, { body: planBody({ plan: { packages: [] } }) });
    expect(empty.status).toBe(400);
    expect(await empty.json()).toEqual({ error: "invalid_body", field: "packages" });

    const many = Array.from({ length: 201 }, (_unused, index) => `com.example.p${index}`);
    const oversized = await call(db, PLANS, { body: planBody({ plan: { packages: many } }) });
    expect(oversized.status).toBe(400);
    expect(db.plans.size).toBe(0);
  });

  it("stores the plan and answers the new id as a bare number", async () => {
    const db = new FakeD1();
    const response = await call(db, PLANS, { body: planBody() });

    expect(response.status).toBe(200);
    const id = await response.text();
    expect(id).toMatch(/^[0-9]{16}$/);
    expect(db.plans.size).toBe(1);
    expect(db.plans.get(id)).toMatchObject({
      brand: "samsung",
      model: "SM-F9710",
      title: "精简后的方案",
      owner: USER_ID,
      reporter: "示例用户",
      // 没带挑战 = 老的「自报」路径，照收但留痕。
      proof_level: "self-reported",
      submit_ip: IP,
      reboot_verified: 1,
    });
    expect(JSON.parse(db.plans.get(id).packages_json)).toHaveLength(2);
  });

  it("burns the challenge it was given and refuses a replay", async () => {
    const db = new FakeD1();
    const challenge = await (await call(db, CHALLENGE, { body: { p_kind: "plan_submit" } })).json();
    expect(challenge.ttl).toBe(300);
    expect(challenge.nonce).toMatch(/^[0-9a-f]{64}$/);

    const first = await call(db, PLANS, { body: planBody({ top: { p_nonce: challenge.nonce } }) });
    expect(first.status).toBe(200);
    const id = await first.text();
    expect(db.plans.get(id).proof_level).toBe("challenge");

    const replay = await call(db, PLANS, { body: planBody({ top: { p_nonce: challenge.nonce } }) });
    expect(replay.status).toBe(400);
    expect(await replay.json()).toEqual({ error: "invalid_body", field: "nonce" });
    expect(db.plans.size).toBe(1);
  });

  it("refuses a challenge issued to another IP", async () => {
    const db = new FakeD1();
    const challenge = await (await call(db, CHALLENGE, { body: { p_kind: "plan_submit" } })).json();

    const response = await call(db, PLANS, {
      body: planBody({ top: { p_nonce: challenge.nonce } }),
      ip: "198.51.100.9",
    });

    expect(response.status).toBe(400);
    expect(await response.json()).toEqual({ error: "invalid_body", field: "nonce" });
    expect(db.plans.size).toBe(0);
  });

  it("updates your own plan in place, keeping the id and the owner", async () => {
    const db = new FakeD1();
    const id = db.seedPlan({ owner: USER_ID });

    const response = await call(db, PLANS, { body: planBody({ top: { p_id: Number(id) }, plan: { title: "新标题" } }) });

    expect(response.status).toBe(200);
    expect(await response.text()).toBe(id);
    expect(db.plans.size).toBe(1);
    expect(db.plans.get(id)).toMatchObject({ title: "新标题", owner: USER_ID });
  });

  it("refuses to update somebody else's plan, and says so when it is gone", async () => {
    const db = new FakeD1();
    const theirs = db.seedPlan({ id: "1800000000000077", owner: OTHER_ID });

    const denied = await call(db, PLANS, { body: planBody({ top: { p_id: Number(theirs) } }) });
    expect(denied.status).toBe(403);
    expect(await denied.json()).toEqual({ error: "forbidden" });
    expect(db.plans.get(theirs).title).toBe("老标题");

    const missing = await call(db, PLANS, { body: planBody({ top: { p_id: 1800000000000099 } }) });
    expect(missing.status).toBe(404);
    expect(await missing.json()).toEqual({ error: "not_found" });
  });

  it("rate limits the 6th submit in the same minute", async () => {
    const db = new FakeD1();
    for (let index = 0; index < 5; index += 1) {
      const ok = await call(db, PLANS, { body: planBody({ plan: { title: `方案 ${index}` } }) });
      expect(ok.status).toBe(200);
    }

    const limited = await call(db, PLANS, { body: planBody({ plan: { title: "第 6 份" } }) });
    expect(limited.status).toBe(429);
    expect((await limited.json()).error).toBe("rate_limited");
    expect(db.plans.size).toBe(5);
  });
});

describe("content write — 上传挑战", () => {
  it("refuses an unauthenticated challenge", async () => {
    const db = new FakeD1();
    const response = await call(db, CHALLENGE, { token: null, body: { p_kind: "plan_submit" } });

    expect(response.status).toBe(401);
    expect(db.nonces.size).toBe(0);
  });

  it("refuses a kind it does not sign", async () => {
    const db = new FakeD1();
    const response = await call(db, CHALLENGE, { body: { p_kind: "comment_add" } });

    expect(response.status).toBe(400);
    expect(await response.json()).toEqual({ error: "invalid_body", field: "kind" });
    expect(db.nonces.size).toBe(0);
  });

  it("signs a 64-digit nonce bound to the caller IP", async () => {
    const db = new FakeD1();
    const response = await call(db, CHALLENGE, { body: { p_kind: "plan_submit" }, ip: "203.0.113.11" });

    expect(response.status).toBe(200);
    const body = await response.json();
    expect(body.nonce).toMatch(/^[0-9a-f]{64}$/);
    expect(body.ttl).toBe(300);
    expect(db.nonces.get(body.nonce).ip).toBe("203.0.113.11");
    expect(db.nonces.get(body.nonce).used_at).toBeNull();
  });

  it("rate limits the 31st challenge in the same minute", async () => {
    const db = new FakeD1();
    for (let index = 0; index < 30; index += 1) {
      const ok = await call(db, CHALLENGE, { body: {} });
      expect(ok.status).toBe(200);
    }

    const limited = await call(db, CHALLENGE, { body: {} });
    expect(limited.status).toBe(429);
  });
});

describe("content write — 路由边界", () => {
  it("returns null for an unknown path", async () => {
    const db = new FakeD1();
    const response = await contentWrite(new Request("https://edge.test/api/v1/unknown", { method: "POST" }), env(db));
    expect(response).toBeNull();
  });

  it("answers 405 on a method it does not serve", async () => {
    const db = new FakeD1();
    const response = await contentWrite(new Request(`https://edge.test${STAMPS}`, { method: "PUT" }), env(db));

    expect(response.status).toBe(405);
    expect(response.headers.get("Allow")).toBe("POST");
  });

  it("fails closed when the identity secret is missing", async () => {
    const db = new FakeD1();
    const response = await contentWrite(
      new Request(`https://edge.test${STAMPS}`, {
        method: "POST",
        headers: { "Content-Type": "application/json", Authorization: `Bearer ${TOKEN}` },
        body: JSON.stringify(stamp()),
      }),
      { DB: db, IDENTITY_HMAC_SECRET: "short" },
    );

    expect(response.status).toBe(503);
    expect(await response.json()).toEqual({ error: "identity_not_configured" });
    expect(db.stampVotes.size).toBe(0);
  });
});
