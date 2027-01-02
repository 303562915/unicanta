// 用户产内容三条写侧（edge/src/content-write.js）的套件，与其余 edge 测试一样用 vitest。
//
// FakeD1 和 comment-write.test.js 里那个一样，是「协议/状态机替身」，不是 SQLite 模拟器：它只证明
// Worker 的分支与参数绑定、以及几张表的读写语义（upsert / 覆盖 / 结算），不证明真实 D1 的 SQL 语法、
// 约束、事务或并发。
import { describe, expect, it, vi } from "vitest";

import { hmacFingerprint } from "./identity.js";
import { contentWrite, readStamps } from "./content-write.js";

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
    // 0025：投影里的方案、删除墓碑、说明覆盖值、方案票与方案评论。
    this.plansSnapshot = new Map();
    this.tombstones = new Set();
    this.edits = new Map();
    this.planVotes = new Map();
    this.planComments = new Map();
    this.deviceNames = new Map(); // 0076：小写 model -> 营销名
    this.planSeq = null; // 0077：非 null 时模拟 plan_id_seq 的下一个可分配短号
    this.planInsertChanges = 1; // 模拟 plans_order_keys 等 AFTER INSERT 触发器带来的 changes 计数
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

    // ------------------------------------------------ 0025：自己方案的改 / 删
    // 更新投影老方案前读 `plans_visible` 整行（0075）。
    if (sql.includes("FROM plans_visible WHERE id = ?")) {
      const id = args[0];
      if (this.tombstones.has(`plan\u0000${id}`)) return { rows: [], changes: 0 };
      const local = this.plans.get(id);
      const snapshot = this.plansSnapshot.get(id);
      const row = local ?? snapshot;
      if (!row) return { rows: [], changes: 0 };
      const override = this.edits.get(`plan\u0000${id}`);
      const patch = override ? JSON.parse(override.payload_json) : {};
      const pick = (key, fallback) => (patch[key] === undefined || patch[key] === null ? fallback : patch[key]);
      return {
        rows: [{
          owner: row.owner,
          title: pick("title", row.title),
          note: pick("note", row.note),
          brand: pick("brand", row.brand ?? ""),
          model: pick("model", row.model ?? ""),
          market_name: pick("market_name", row.market_name ?? ""),
          codename: pick("codename", row.codename ?? ""),
          rom: pick("rom", row.rom ?? ""),
          rom_version: pick("rom_version", row.rom_version ?? 0),
          rom_build: pick("rom_build", row.rom_build ?? ""),
          sdk: pick("sdk", row.sdk ?? 0),
          packages_json: pick("packages_json", row.packages_json ?? "[]"),
          rebooted_at: pick("rebooted_at", row.rebooted_at ?? ""),
          is_test: pick("is_test", row.is_test ?? 0),
        }],
        changes: 0,
      };
    }
    // 必须排在下面「UPDATE plans SET」那一支之前：`plan_set_note` 改的也是 plans.note。
    if (sql.includes("FROM plans_visible AS v")) {
      const id = args[0];
      if (this.tombstones.has(`plan\u0000${id}`)) return { rows: [], changes: 0 };
      const local = this.plans.get(id);
      const snapshot = this.plansSnapshot.get(id);
      const row = local ?? snapshot;
      if (!row) return { rows: [], changes: 0 };
      const override = this.edits.get(`plan\u0000${id}`);
      const note = override ? JSON.parse(override.payload_json).note : row.note;
      return { rows: [{ owner: row.owner, note }], changes: 0 };
    }
    if (sql.includes("UPDATE plans SET note = ?")) {
      const [note, id, owner] = args;
      const row = this.plans.get(id);
      if (!row || row.owner !== owner) return { rows: [], changes: 0 };
      row.note = note;
      return { rows: [], changes: 1 };
    }
    if (sql.includes("DELETE FROM plans WHERE id = ?")) {
      const [id, owner] = args;
      const row = this.plans.get(id);
      if (!row || row.owner !== owner) return { rows: [], changes: 0 };
      this.plans.delete(id);
      return { rows: [], changes: 1 };
    }
    if (sql.includes("DELETE FROM plan_votes")) {
      let changes = 0;
      for (const key of [...this.planVotes.keys()]) {
        if (!key.startsWith(`${args[0]}\u0000`)) continue;
        this.planVotes.delete(key);
        changes += 1;
      }
      return { rows: [], changes };
    }
    if (sql.includes("UPDATE comments SET deleted_at")) {
      const [deletedAt, target] = args;
      let changes = 0;
      for (const [key, row] of this.planComments.entries()) {
        if (row.target !== target || row.deleted_at) continue;
        row.deleted_at = deletedAt;
        void key;
        changes += 1;
      }
      return { rows: [], changes };
    }
    if (sql.includes("INSERT OR IGNORE INTO content_deletions")) {
      // 这一支只会写 kind = 'plan'（SQL 里是字面量），参数是 (id, author_id, created_at)。
      const [id] = args;
      const key = `plan\u0000${id}`;
      if (this.tombstones.has(key)) return { rows: [], changes: 0 };
      this.tombstones.add(key);
      return { rows: [], changes: 1 };
    }
    if (sql.includes("INSERT INTO content_edits")) {
      const [id, payloadJson, authorId, updatedAt] = args;
      this.edits.set(`plan\u0000${id}`, { payload_json: payloadJson, author_id: authorId, updated_at: updatedAt });
      return { rows: [], changes: 1 };
    }

    // ------------------------------------------------ 包新增
    if (sql.includes("FROM package_additions_snapshot")) {
      const row = this.additionSnapshot.get(args[0]);
      return { rows: row ? [{ ...row }] : [], changes: 0 };
    }
    if (sql.includes("INSERT INTO package_additions (")) {
      const [id, pkg, name, removal, notes, device, author, authorId, createdAt, updatedAt] = args;
      if (this.additions.has(pkg)) {
        throw new Error("D1_ERROR: UNIQUE constraint failed: package_additions.pkg: SQLITE_CONSTRAINT");
      }
      if ([...this.additions.values()].some((row) => row.id === id)) {
        throw new Error("D1_ERROR: UNIQUE constraint failed: package_additions.id: SQLITE_CONSTRAINT");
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
      const [pkg, title, votes, appliedAt, manual = 0] = args;
      const existing = this.stamps.get(pkg);
      if (existing?.manual === 1) return { rows: [], changes: 0 };
      this.stamps.set(pkg, { title, votes, applied_at: appliedAt, manual });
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
    if (sql.includes("UPDATE plan_id_seq")) {
      if (this.planSeq === null) return { rows: [], changes: 0 };
      const id = this.planSeq;
      this.planSeq += 1;
      return { rows: [{ id }], changes: 1 };
    }
    if (sql.includes("FROM device_names")) {
      const name = this.deviceNames.get(String(args[0] ?? "").trim().toLowerCase());
      return { rows: name ? [{ market_name: name }] : [], changes: 0 };
    }
    // 「同一台机器的同一个系统版本」已经传过的那一条（不带 `p_id` 时的替换支）。
    if (sql.includes("SELECT id FROM plans")) {
      const [owner, model, rom, romVersion, romBuild] = args;
      const same = (left, right) => String(left ?? "").toLowerCase() === String(right ?? "").toLowerCase();
      const rows = [...this.plans.values()]
        .filter((row) => row.owner === owner
          && same(row.model, model)
          && same(row.rom, rom)
          && Number(row.rom_version) === Number(romVersion)
          && same(row.rom_build, romBuild))
        .sort((a, b) => (b.id.length - a.id.length) || (a.id < b.id ? 1 : -1));
      return { rows: rows.slice(0, 1).map((row) => ({ id: row.id })), changes: 0 };
    }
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
      return { rows: [], changes: this.planInsertChanges };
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

  /** 预置一条本地方案行（测更新 / 越权 / 改说明 / 删方案）。 */
  seedPlan({ id = "1800000000000001", owner = USER_ID, title = "老标题", note = "" } = {}) {
    this.plans.set(id, {
      id, brand: "samsung", model: "SM-F9710", market_name: "", codename: "f97", rom: "oneui",
      rom_version: 16, rom_build: "16.0.3", sdk: 36, title, note, packages_json: "[]",
      reboot_verified: 1, rebooted_at: utcMicros(Date.now()), reporter: owner, owner, is_test: 0,
      proof_level: "self-reported", submit_ip: IP, created_at: utcMicros(Date.now()), updated_at: utcMicros(Date.now()),
    });
    return id;
  }

  /** 预置一条投影里的老方案（0025 的「改/删投影那一支」用例）。 */
  seedPlanSnapshot({ id = "42", owner = USER_ID, note = "老说明" } = {}) {
    this.plansSnapshot.set(id, { id, owner, note, title: "投影里的方案" });
    return id;
  }

  /** 预置方案票与方案评论（测删方案的级联）。 */
  seedPlanSideRows(planId, { votes = 3, comments = 2 } = {}) {
    for (let index = 0; index < votes; index += 1) {
      this.planVotes.set(`${planId}\u0000voter-${index}`, { plan_id: planId });
    }
    for (let index = 0; index < comments; index += 1) {
      const id = `18000000000010${index}${index}`;
      this.planComments.set(id, { id, kind: "plan", target: planId, deleted_at: null });
    }
    return this;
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
const PLAN_NOTE = "/api/v1/plan-note";
const PLANS_PATH = "/api/v1/plans";
const PLAN_DELETES = "/api/v1/plan-deletes";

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
    title: "三星手机日常使用精简方案",
    note: "这是一份超过二十个字的测试方案说明，用来验证上传校验。",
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

  it("retries a colliding local id without changing the existing report", async () => {
    const db = new FakeD1();
    const now = Date.parse("2027-01-02T12:00:00.000Z");
    const existing = {
      id: String(now * 1000 + 123), pkg: "com.example.existing", name: "原有应用",
      removal: "Advanced", notes: "这条原有记录必须保留", device: "", author: "", author_id: OTHER_ID,
      applied: 0, published: 0, created_at: utcMicros(now), updated_at: utcMicros(now),
    };
    db.additions.set(existing.pkg, { ...existing });
    const clock = vi.spyOn(Date, "now").mockReturnValue(now);
    const random = vi.spyOn(crypto, "getRandomValues")
      .mockImplementationOnce((array) => { array[0] = 123; return array; })
      .mockImplementationOnce((array) => { array[0] = 124; return array; });

    try {
      const response = await call(db, ADDITIONS, { body: addition() });

      expect(response.status).toBe(200);
      expect(await response.json()).toMatchObject({
        id: String(now * 1000 + 124), pkg: "com.example.bloat", agrees: 1, mine: true,
      });
      expect(random).toHaveBeenCalledTimes(2);
      expect(db.additions.size).toBe(2);
      expect(db.additions.get(existing.pkg)).toEqual(existing);
      expect(db.additions.get("com.example.bloat").id).toBe(String(now * 1000 + 124));
    } finally {
      random.mockRestore();
      clock.mockRestore();
    }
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
    expect(body.counts.map((row) => row.title)).toEqual(["毒瘤", "病毒", "远控", "遥测", "广告", "弹窗"]);
    expect(body.counts.find((row) => row.title === "广告")).toEqual({ title: "广告", votes: 1, share: 1, mine: true });
    expect(body.counts.find((row) => row.title === "病毒")).toEqual({ title: "病毒", votes: 0, share: 0, mine: false });
    expect(body).toMatchObject({ applied: "", applied_votes: 0, needed: 10, share: 0.55, share_needed: 0.55, total: 1 });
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

  it("applies the stamp once it holds 10 votes and 55% of all stamp votes", async () => {
    const db = new FakeD1();
    // 别人已经投了 9 枚「毒瘤」；本机这一枚把票数顶到 10、比例 100%。
    db.seedStampVotes("com.example.bloat", "毒瘤", 9);

    const body = await (await call(db, STAMPS, { body: stamp({ p_title: "毒瘤" }) })).json();

    expect(body.total).toBe(10);
    expect(body.applied).toBe("毒瘤");
    expect(body.applied_votes).toBe(10);
    expect(db.stamps.get("com.example.bloat").title).toBe("毒瘤");
  });

  it("keeps the stamp off when the share is under 55%", async () => {
    const db = new FakeD1();
    // 10 枚「广告」对 9 枚「毒瘤」：52.6%，不够。
    db.seedStampVotes("com.example.bloat", "毒瘤", 9);
    db.seedStampVotes("com.example.bloat", "广告", 9, "other-ad");

    const body = await (await call(db, STAMPS, { body: stamp({ p_title: "广告" }) })).json();

    expect(body.total).toBe(19);
    expect(body.applied).toBe("");
    expect(db.stamps.size).toBe(0);
  });

  it("keeps a manually applied stamp even when another title reaches the threshold", async () => {
    const db = new FakeD1();
    db.stamps.set("com.example.bloat", {
      title: "遥测",
      votes: 10,
      applied_at: utcMicros(Date.now()),
      manual: 1,
    });
    db.seedStampVotes("com.example.bloat", "毒瘤", 10);

    const body = await (await call(db, STAMPS, { body: stamp({ p_title: "毒瘤" }) })).json();

    expect(body.applied).toBe("遥测");
    expect(db.stamps.get("com.example.bloat").title).toBe("遥测");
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
      title: "三星手机日常使用精简方案",
      owner: USER_ID,
      reporter: "示例用户",
      // 没带挑战 = 老的「自报」路径，照收但留痕。
      proof_level: "self-reported",
      submit_ip: IP,
      reboot_verified: 1,
    });
    expect(JSON.parse(db.plans.get(id).packages_json)).toHaveLength(2);
  });

  it("inserts a plan once even when AFTER INSERT triggers change the reported change count", async () => {
    const db = new FakeD1();
    db.planInsertChanges = 2; // plans_order_keys_local_ins 触发器的计数效应
    const response = await call(db, PLANS, { body: planBody() });

    expect(response.status).toBe(200);
    expect(await response.text()).toMatch(/^[0-9]{16}$/);
    expect(db.plans.size).toBe(1);
  });

  it.each([[12, 22], [13, 201], [30, 2001]])("stores all %i title and %i note characters", async (nameSize, noteSize) => {
    const db = new FakeD1();
    const title = "名".repeat(nameSize);
    const note = "说".repeat(noteSize);
    const response = await call(db, PLANS, {
      body: planBody({ plan: { title: ` ${title} `, note: ` ${note} ` } }),
    });
    expect(response.status).toBe(200);
    expect(db.plans.get(await response.text())).toMatchObject({ title, note });
  });

  it("rejects a plan title shorter than 12 characters after trimming", async () => {
    const db = new FakeD1();
    const response = await call(db, PLANS, {
      body: planBody({ plan: { title: " 12345678901 " } }),
    });

    expect(response.status).toBe(400);
    expect(await response.json()).toEqual({ error: "invalid_body", field: "title" });
    expect(db.plans.size).toBe(0);
  });

  it("requires more than 21 characters of notes after trimming", async () => {
    const db = new FakeD1();
    const response = await call(db, PLANS, {
      body: planBody({ plan: { note: ` ${"字".repeat(21)} ` } }),
    });

    expect(response.status).toBe(400);
    expect(await response.json()).toEqual({ error: "invalid_body", field: "note" });
    expect(db.plans.size).toBe(0);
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

    const response = await call(db, PLANS, { body: planBody({ top: { p_id: Number(id) }, plan: { title: "三星手机日常使用精简方案新版" } }) });

    expect(response.status).toBe(200);
    expect(await response.text()).toBe(id);
    expect(db.plans.size).toBe(1);
    expect(db.plans.get(id)).toMatchObject({ title: "三星手机日常使用精简方案新版", owner: USER_ID });
  });

  it("creates a second plan for the same build when no id is given", async () => {
    const db = new FakeD1();
    const first = await call(db, PLANS, { body: planBody() });
    const firstId = await first.text();

    const again = await call(db, PLANS, {
      body: planBody({ plan: { title: "三星手机日常使用第二次精简", packages: ["com.samsung.android.app.spage"] } }),
    });

    expect(again.status).toBe(200);
    // 不带 `p_id` = 新建：同一台机器同一版本可以有多套方案，不再吞进旧行。
    const secondId = await again.text();
    expect(secondId).not.toBe(firstId);
    expect(db.plans.size).toBe(2);
    expect(db.plans.get(secondId)).toMatchObject({ title: "三星手机日常使用第二次精简", owner: USER_ID });
    expect(JSON.parse(db.plans.get(secondId).packages_json)).toHaveLength(1);
    expect(db.plans.get(firstId).title).toBe("三星手机日常使用精简方案");
  });

  it("keeps a different build as its own plan too", async () => {
    const db = new FakeD1();
    const first = await call(db, PLANS, { body: planBody() });
    const firstId = await first.text();

    const other = await call(db, PLANS, { body: planBody({ plan: { rom_build: "16.0.9" } }) });
    expect(other.status).toBe(200);
    expect(await other.text()).not.toBe(firstId);
    expect(db.plans.size).toBe(2);
  });

  it("updates a snapshot-only plan through content_edits without losing its identity", async () => {
    const db = new FakeD1();
    const id = "42";
    db.plansSnapshot.set(id, {
      id, owner: USER_ID, title: "投影里的老方案", note: "老说明", packages_json: "[\"a\"]",
      brand: "samsung", model: "SM-F9710", market_name: "", codename: "f97",
      rom: "oneui", rom_version: 16, rom_build: "16.0.3", sdk: 36, rebooted_at: utcMicros(Date.now()), is_test: 0,
    });

    const response = await call(db, PLANS, {
      body: planBody({ top: { p_id: Number(id) }, plan: { title: "更新后的三星手机精简方案", packages: ["com.new.pkg"] } }),
    });

    expect(response.status).toBe(200);
    expect(await response.text()).toBe(id);
    expect(db.plans.size).toBe(0); // 投影里的行不搬进本机表，票数基线不受影响
    const override = db.edits.get(`plan\u0000${id}`);
    expect(override).toBeTruthy();
    const payload = JSON.parse(override.payload_json);
    expect(payload.title).toBe("更新后的三星手机精简方案");
    expect(payload.packages_json).toBe(JSON.stringify(["com.new.pkg"]));
    expect(payload.owner).toBeUndefined();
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
      // 每次换一个 build：同一个系统版本的重复提交会原地更新（见上一条用例），
      // 这一条要的是 5 次**真正的写入**，都用同一个 build 只会把它们合并成一条。
      const ok = await call(db, PLANS, {
        body: planBody({ plan: { title: `三星手机日常使用精简方案 ${index}`, rom_build: `16.0.${index}` } }),
      });
      expect(ok.status).toBe(200);
    }

    const limited = await call(db, PLANS, { body: planBody({ plan: { title: "三星手机日常使用精简方案第 6 份", rom_build: "16.1.0" } }) });
    expect(limited.status).toBe(429);
    expect((await limited.json()).error).toBe("rate_limited");
    expect(db.plans.size).toBe(5);
  });

  it("fills market_name from device_names when the upload carries none (0076)", async () => {
    const db = new FakeD1();
    db.deviceNames.set("sm-f7660", "Galaxy Z Flip7");

    const response = await call(db, PLANS, {
      body: planBody({ plan: { model: "SM-F7660", market_name: undefined, codename: "b7s" } }),
    });

    expect(response.status).toBe(200);
    const id = await response.text();
    expect(db.plans.get(id).market_name).toBe("Galaxy Z Flip7");
  });

  it("prefers the market name the uploader sent over the mapping table", async () => {
    const db = new FakeD1();
    db.deviceNames.set("sm-f7660", "Galaxy Z Flip7");

    const response = await call(db, PLANS, {
      body: planBody({ plan: { model: "SM-F7660", market_name: "上传者自己写的名字", codename: "b7s" } }),
    });

    const id = await response.text();
    expect(db.plans.get(id).market_name).toBe("上传者自己写的名字");
  });

  it("fills a missing market_name when updating an existing local plan", async () => {
    const db = new FakeD1();
    db.deviceNames.set("sm-f9710", "Galaxy Z Fold8");
    const id = db.seedPlan({ owner: USER_ID });

    const response = await call(db, PLANS, {
      body: planBody({ top: { p_id: Number(id) }, plan: { market_name: "", title: "三星手机日常使用精简方案新版" } }),
    });

    expect(await response.text()).toBe(id);
    expect(db.plans.get(id).market_name).toBe("Galaxy Z Fold8");
  });

  it("fills market_name through content_edits when updating a snapshot-only plan", async () => {
    const db = new FakeD1();
    db.deviceNames.set("sm-f9710", "Galaxy Z Fold8");
    const id = "42";
    db.plansSnapshot.set(id, {
      id, owner: USER_ID, title: "投影里的老方案", note: "老说明", packages_json: "[\"a\"]",
      brand: "samsung", model: "SM-F9710", market_name: "", codename: "f97",
      rom: "oneui", rom_version: 16, rom_build: "16.0.3", sdk: 36, rebooted_at: utcMicros(Date.now()), is_test: 0,
    });

    const response = await call(db, PLANS, {
      body: planBody({ top: { p_id: Number(id) }, plan: { market_name: undefined, title: "更新后的三星手机精简方案" } }),
    });

    expect(await response.text()).toBe(id);
    const payload = JSON.parse(db.edits.get(`plan\u0000${id}`).payload_json);
    expect(payload.market_name).toBe("Galaxy Z Fold8");
  });

  it("leaves market_name empty when neither the upload nor device_names has a name", async () => {
    const db = new FakeD1();

    const response = await call(db, PLANS, {
      body: planBody({ plan: { model: "NO-SUCH-MODEL", market_name: undefined } }),
    });

    const id = await response.text();
    expect(db.plans.get(id).market_name).toBe("");
  });

  it("allocates short plan ids from plan_id_seq when the sequence exists (0077)", async () => {
    const db = new FakeD1();
    db.planSeq = 1301;

    const first = await call(db, PLANS, { body: planBody({ plan: { title: "三星手机日常使用精简方案短号一", rom_build: "16.0.1" } }) });
    const firstId = await first.text();
    const second = await call(db, PLANS, { body: planBody({ plan: { title: "三星手机日常使用精简方案短号二", rom_build: "16.0.2" } }) });
    const secondId = await second.text();

    expect(first.status).toBe(200);
    expect(second.status).toBe(200);
    expect(firstId).toBe("1301");
    expect(secondId).toBe("1302");
    expect(db.plans.has("1301")).toBe(true);
    expect(db.plans.has("1302")).toBe(true);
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
    // `/api/v1/stamps` 上 GET/HEAD 归 `readStamps`（`stamp_votes_for` 的 D1 版），所以 Allow 三个动词全写。
    expect(response.headers.get("Allow")).toBe("GET, HEAD, POST");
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

// ---------------------------------------------------------------- 0025：改自己方案的说明（原 `plan_set_note`）
describe("content write — 改方案的说明", () => {
  it("refuses an unauthenticated write before touching D1", async () => {
    const db = new FakeD1();
    const id = db.seedPlan();
    const response = await call(db, PLAN_NOTE, { token: null, body: { p_id: Number(id), p_note: "新说明" } });

    expect(response.status).toBe(401);
    expect(await response.json()).toEqual({ error: "identity_required" });
    expect(db.plans.get(id).note).toBe("");
  });

  it("refuses a banned principal", async () => {
    const db = new FakeD1({ banned: true });
    const id = db.seedPlan();
    const response = await call(db, PLAN_NOTE, { body: { p_id: Number(id), p_note: "新说明" } });

    expect(response.status).toBe(403);
    expect(await response.json()).toEqual({ error: "banned" });
    expect(db.plans.get(id).note).toBe("");
  });

  it("rejects a missing plan id and names the field", async () => {
    const db = new FakeD1();
    for (const body of [{}, { p_id: "0" }, { p_id: "abc" }]) {
      const response = await call(db, PLAN_NOTE, { body });
      expect(response.status).toBe(400);
      expect(await response.json()).toEqual({ error: "invalid_body", field: "planId" });
    }
  });

  it("改自己本机提交的方案：回裸布尔 true，说明就地更新", async () => {
    const db = new FakeD1();
    const id = db.seedPlan({ owner: USER_ID });

    const response = await call(db, PLAN_NOTE, {
      body: { p_id: Number(id), p_owner: USER_ID, p_token: TOKEN, p_note: " 重启后等两分钟 " },
    });

    expect(response.status).toBe(200);
    expect(await response.text()).toBe("true");
    // 说明保留原文，不做长度截断。
    expect(db.plans.get(id).note).toBe(" 重启后等两分钟 ");
    // 凭据一个字节都不落库。
    expect(JSON.stringify(db.plans.get(id))).not.toContain(TOKEN);
  });

  it("改投影里的老方案：值落覆盖表（视图 coalesce 盖回去）", async () => {
    const db = new FakeD1();
    const id = db.seedPlanSnapshot({ owner: USER_ID });

    const response = await call(db, PLAN_NOTE, { body: { p_id: Number(id), p_owner: USER_ID, p_note: "投影方案的新说明" } });
    expect(response.status).toBe(200);
    expect(await response.text()).toBe("true");
    expect(JSON.parse(db.edits.get(`plan\u0000${id}`).payload_json)).toEqual({ note: "投影方案的新说明" });
    // 投影行本身没被碰（它是整表覆盖的只读投影）。
    expect(db.plansSnapshot.get(id).note).toBe("老说明");
  });

  it("越权改别人的方案回 403，说明不动", async () => {
    const db = new FakeD1();
    const theirs = db.seedPlan({ id: "1800000000000077", owner: OTHER_ID });

    const response = await call(db, PLAN_NOTE, { body: { p_id: Number(theirs), p_note: "抢改" } });
    expect(response.status).toBe(403);
    expect(await response.json()).toEqual({ ok: false, error: "只有作者本人能改" });
    expect(db.plans.get(theirs).note).toBe("");
  });

  it("自报号码不是本人：403（原文回 false，这里按越权语义收紧），说明不动", async () => {
    const db = new FakeD1();
    const id = db.seedPlan({ owner: USER_ID });

    const response = await call(db, PLAN_NOTE, { body: { p_id: Number(id), p_owner: OTHER_ID, p_note: "借号改" } });
    expect(response.status).toBe(403);
    expect(await response.json()).toEqual({ ok: false, error: "只有作者本人能改" });
    expect(db.plans.get(id).note).toBe("");
  });

  it("方案不存在：照原文回 false（不是 404）", async () => {
    const db = new FakeD1();
    const response = await call(db, PLAN_NOTE, { body: { p_id: 43, p_owner: USER_ID, p_note: "给谁写的" } });

    expect(response.status).toBe(200);
    expect(await response.text()).toBe("false");
  });

  it("rate limits the 21st note write in the same minute", async () => {
    const clock = vi.spyOn(Date, "now").mockReturnValue(Date.parse("2027-01-02T10:00:30.000Z"));
    try {
      const db = new FakeD1();
      const id = db.seedPlan();
      for (let index = 0; index < 20; index += 1) {
        const ok = await call(db, PLAN_NOTE, { body: { p_id: Number(id), p_note: `第 ${index} 版` } });
        expect(ok.status).toBe(200);
      }

      const limited = await call(db, PLAN_NOTE, { body: { p_id: Number(id), p_note: "第 21 版" } });
      expect(limited.status).toBe(429);
      expect((await limited.json()).error).toBe("rate_limited");
    } finally {
      clock.mockRestore();
    }
  });
});

// ---------------------------------------------------------------- 0025：删自己方案（原 `plan_delete`）
describe("content write — 删自己的方案", () => {
  it("refuses an unauthenticated delete", async () => {
    const db = new FakeD1();
    const id = db.seedPlan();
    const response = await call(db, PLANS_PATH, { method: "DELETE", token: null, body: { p_id: Number(id) } });

    expect(response.status).toBe(401);
    expect(db.plans.size).toBe(1);
  });

  it("refuses a banned principal", async () => {
    const db = new FakeD1({ banned: true });
    const id = db.seedPlan();
    const response = await call(db, PLANS_PATH, { method: "DELETE", body: { p_id: Number(id) } });

    expect(response.status).toBe(403);
    expect(db.plans.size).toBe(1);
  });

  it("rejects a missing plan id", async () => {
    const db = new FakeD1();
    const response = await call(db, PLANS_PATH, { method: "DELETE", body: {} });

    expect(response.status).toBe(400);
    expect(await response.json()).toEqual({ error: "invalid_body", field: "planId" });
  });

  it("删自己本机提交的方案：回裸布尔 true，行没了，票与评论跟着走，墓碑写下了", async () => {
    const db = new FakeD1();
    const id = db.seedPlan({ owner: USER_ID });
    db.seedPlanSideRows(id);

    const response = await call(db, PLANS_PATH, { method: "DELETE", body: { p_id: Number(id), p_owner: USER_ID } });

    expect(response.status).toBe(200);
    expect(await response.text()).toBe("true");
    expect(db.plans.has(id)).toBe(false);
    expect(db.planVotes.size).toBe(0);
    expect([...db.planComments.values()].every((row) => row.deleted_at !== null)).toBe(true);
    expect(db.tombstones.has(`plan\u0000${id}`)).toBe(true);
  });

  it("删投影里的老方案：只写墓碑（投影那一行删不掉）", async () => {
    const db = new FakeD1();
    const id = db.seedPlanSnapshot({ owner: USER_ID });

    const response = await call(db, PLANS_PATH, { method: "DELETE", body: { p_id: Number(id), p_owner: USER_ID } });

    expect(await response.text()).toBe("true");
    expect(db.tombstones.has(`plan\u0000${id}`)).toBe(true);
    expect(db.plansSnapshot.has(id)).toBe(true);
  });

  it("越权删别人的方案回 403（不是 404），行还在", async () => {
    const db = new FakeD1();
    const theirs = db.seedPlan({ id: "1800000000000077", owner: OTHER_ID });

    const response = await call(db, PLANS_PATH, { method: "DELETE", body: { p_id: Number(theirs) } });
    expect(response.status).toBe(403);
    expect(await response.json()).toEqual({ ok: false, error: "只有作者本人能删" });
    expect(db.plans.has(theirs)).toBe(true);
    expect(db.tombstones.size).toBe(0);
  });

  it("方案不存在：照原文回 false（不是 404）", async () => {
    const db = new FakeD1();
    const response = await call(db, PLANS_PATH, { method: "DELETE", body: { p_id: 43 } });

    expect(response.status).toBe(200);
    expect(await response.text()).toBe("false");
  });

  it("POST /api/v1/plan-deletes 与 DELETE 同一条（客户端只有 postJson 也能调）", async () => {
    const db = new FakeD1();
    const id = db.seedPlan();

    const response = await call(db, PLAN_DELETES, { body: { p_id: Number(id) } });
    expect(await response.text()).toBe("true");
    expect(db.plans.has(id)).toBe(false);
  });
});

describe("0025 路由边界（方案侧）", () => {
  it("GET /api/v1/plans 交回读侧（返回 null），PUT 回 405 且 Allow 是 GET, DELETE", async () => {
    const db = new FakeD1();
    const read = await contentWrite(new Request(`https://edge.test${PLANS_PATH}`, { method: "GET" }), env(db));
    expect(read).toBeNull();

    const response = await contentWrite(new Request(`https://edge.test${PLANS_PATH}`, { method: "PUT" }), env(db));
    expect(response.status).toBe(405);
    expect(response.headers.get("Allow")).toBe("GET, DELETE");
  });

  it("既有的 POST 路径上不认识 PUT 还是回 405 且 Allow 是 POST", async () => {
    const db = new FakeD1();
    const response = await contentWrite(new Request(`https://edge.test${PLAN_NOTE}`, { method: "PUT" }), env(db));
    expect(response.status).toBe(405);
    expect(response.headers.get("Allow")).toBe("POST");
  });
});

// ---------------------------------------------------------------- 印章读数（`stamp_votes_for` 的 D1 版）
describe("content write — 印章读（GET /api/v1/stamps）", () => {
  /** 一次读：`path` 后面的查询串由调用方拼，`token = null` 表示匿名。 */
  function read(db, { query = "?package=com.example.bloat", method = "GET", token = null, opts = {} } = {}) {
    const headers = {};
    if (token !== null) headers.Authorization = `Bearer ${token}`;
    return readStamps(new Request(`https://edge.test${STAMPS}${query}`, { method, headers }), env(db, opts));
  }

  it("answers every word in fixed order with the votes others cast", async () => {
    const db = new FakeD1();
    db.seedStampVotes("com.example.bloat", "毒瘤", 3);

    const body = await (await read(db)).json();

    expect(body.counts.map((row) => row.title)).toEqual(["毒瘤", "病毒", "远控", "遥测", "广告", "弹窗"]);
    expect(body.counts.find((row) => row.title === "毒瘤")).toEqual({ title: "毒瘤", votes: 3, share: 1, mine: false });
    expect(body.counts.find((row) => row.title === "广告")).toEqual({ title: "广告", votes: 0, share: 0, mine: false });
    expect(body).toMatchObject({ applied: "", applied_votes: 0, needed: 10, share: 0.55, share_needed: 0.55, total: 3 });
  });

  it("computes `mine` from the token", async () => {
    const db = new FakeD1();
    db.seedStampVotes("com.example.bloat", "毒瘤", 2);
    db.stampVotes.set(`com.example.bloat\u0000${USER_ID}`, { title: "病毒", voter_name: "" });

    const body = await (await read(db, { token: TOKEN })).json();

    // 三个票里「病毒」是本机投的，另外两枚「毒瘤」不是。
    expect(body.total).toBe(3);
    expect(body.counts.filter((row) => row.mine).map((row) => row.title)).toEqual(["病毒"]);
    expect(body.counts.find((row) => row.title === "病毒")).toMatchObject({ votes: 1, mine: true });
  });

  it("keeps `mine` false on an anonymous read instead of answering 401", async () => {
    const db = new FakeD1();
    db.seedStampVotes("com.example.bloat", "广告", 1);

    const response = await read(db);

    expect(response.status).toBe(200);
    const body = await response.json();
    expect(body.counts.every((row) => row.mine === false)).toBe(true);
    expect(body.total).toBe(1);
  });

  it("treats a token it cannot resolve as anonymous, not as an error", async () => {
    const db = new FakeD1();
    db.seedStampVotes("com.example.bloat", "遥测", 2);

    const response = await read(db, { token: "unknown-token-0123456789" });

    expect(response.status).toBe(200);
    expect((await response.json()).counts.every((row) => row.mine === false)).toBe(true);
  });

  it("answers an empty summary when nobody voted", async () => {
    const db = new FakeD1();

    const body = await (await read(db)).json();

    expect(body.total).toBe(0);
    expect(body.counts).toHaveLength(6);
    expect(body.counts.every((row) => row.votes === 0 && row.share === 0 && row.mine === false)).toBe(true);
    expect(body.applied).toBe("");
  });

  it("carries the applied stamp with its vote count", async () => {
    const db = new FakeD1();
    db.seedStampVotes("com.example.bloat", "毒瘤", 12);
    db.stamps.set("com.example.bloat", { title: "毒瘤", votes: 12, applied_at: utcMicros(Date.now()) });

    const body = await (await read(db)).json();

    expect(body.applied).toBe("毒瘤");
    expect(body.applied_votes).toBe(12);
    expect(body.total).toBe(12);
  });

  it("rejects a missing or malformed package instead of reading the whole table", async () => {
    const db = new FakeD1();

    const missing = await read(db, { query: "" });
    expect(missing.status).toBe(400);
    expect(await missing.json()).toEqual({ error: "invalid_query", field: "package" });

    for (const bad of ["?package=", "?package=bloat", "?package=com.example. bloat", `?package=${"a".repeat(220)}`]) {
      const response = await read(db, { query: bad });
      expect(response.status).toBe(400);
    }
  });

  it("leaves POST to the write side and answers HEAD without a body", async () => {
    const db = new FakeD1();

    expect(await read(db, { method: "POST" })).toBeNull();
    expect(await read(db, { method: "PUT" })).toBeNull();

    const head = await read(db, { method: "HEAD" });
    expect(head.status).toBe(200);
    expect(await head.text()).toBe("");
  });

  it("answers 503 when there is no D1 to read", async () => {
    const response = await readStamps(
      new Request(`https://edge.test${STAMPS}?package=com.example.bloat`, { method: "GET" }),
      {},
    );

    expect(response.status).toBe(503);
    expect(await response.json()).toEqual({ error: "service_unavailable" });
  });

  it("is not served on another path", async () => {
    const db = new FakeD1();
    const response = await readStamps(
      new Request("https://edge.test/api/v1/package-additions?package=com.example.bloat", { method: "GET" }),
      env(db),
    );
    expect(response).toBeNull();
  });
});
