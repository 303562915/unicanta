// 个人资料与关注（edge/src/profile-write.js）的套件。
//
// 与其余 edge 测试一样：FakeD1 是「协议 / 状态机替身」，只证明分支、参数绑定与返回形状，
// **不证明真实 SQLite 的语法与约束**。0024 的 DDL、CHECK 与计数口径由
// session-tasks/edge-profile-follow-probe.mjs（node:sqlite，与 D1 同引擎）验证。
import { describe, expect, it } from "vitest";

import { deriveUserId, hmacFingerprint } from "./identity.js";
import { profileWrite } from "./profile-write.js";

const SECRET = "fixture-identity-hmac-secret-with-more-than-32-characters";
const ALICE_TOKEN = "fixture-token-alice-0001";
const BOB_TOKEN = "fixture-token-bob-0002";
const NEW_TOKEN = "fixture-token-brand-new-0003";
const ALICE = "10001";
const BOB = "10002";
const IP = "203.0.113.7";
const SEP = "\u0000";

const ALICE_FP = await hmacFingerprint(SECRET, "token", ALICE_TOKEN);
const BOB_FP = await hmacFingerprint(SECRET, "token", BOB_TOKEN);
const NEW_FP = await hmacFingerprint(SECRET, "token", NEW_TOKEN);

function request(path, { method = "GET", body, token, ip = IP } = {}) {
  const headers = {};
  if (token) headers.Authorization = `Bearer ${token}`;
  if (ip !== null) headers["CF-Connecting-IP"] = ip;
  if (body !== undefined) headers["Content-Type"] = "application/json";
  return new Request(`https://edge.test${path}`, {
    method,
    headers,
    body: body === undefined ? undefined : JSON.stringify(body),
  });
}

class FakeD1 {
  constructor({ banned = [] } = {}) {
    this.fingerprints = new Map(); // fingerprint -> {user_id, kind}
    this.principals = new Map(); // user_id -> {display_name, created_at, last_seen_at}
    this.extras = new Map(); // user_id -> {bio, has_avatar, avatar_at, updated_at}
    this.devices = new Map(); // user_id -> {model, codename}
    this.deviceMeta = new Map(); // user_id -> {rom, rom_version, rom_build, ip_region, market_name}
    this.publicDevice = new Map(); // user_id -> {android_id, device_key_short}
    this.appVersions = new Map(); // user_id -> {app_version, app_channel}
    this.failDeviceMeta = false;
    this.follows = [];
    this.followsSnapshot = [];
    this.hiddenFollows = new Map();
    this.inboxClear = new Map();
    this.throttle = new Map();
    this.bans = new Map(banned.map((id) => [id, { user_id: id }]));
    this.plans = [];
    this.planVotes = [];
    this.snapshotPlans = [];
    this.comments = [];
    this.shadowComments = [];
    this.hiddenShadowComments = new Set();
    this.deletions = new Set();
    this.calls = [];
  }

  addPrincipal(userId, displayName = "") {
    this.principals.set(userId, {
      user_id: userId,
      display_name: displayName,
      created_at: "2026-12-01T00:00:00.000Z",
      last_seen_at: "2026-12-01T00:00:00.000Z",
    });
  }

  /** Same UNION as the `identity_follow_effective` view: local rows override snapshot keys;
   *  a hidden tombstone (at/after the row's created_at) suppresses the snapshot row. */
  effectiveFollows() {
    const key = (row) => `${row.follower}\u0000${row.followee}`;
    const local = new Set(this.follows.map(key));
    const snapshot = this.followsSnapshot.filter((row) => {
      if (local.has(key(row))) return false;
      const hidden = this.hiddenFollows.get(key(row));
      return !(hidden && hidden >= row.created_at);
    });
    const localVisible = this.follows.filter((row) => {
      const hidden = this.hiddenFollows.get(key(row));
      return !(hidden && hidden >= row.created_at);
    });
    return [...snapshot, ...localVisible];
  }

  prepare(sql) {
    const db = this;
    let args = [];
    return {
      _sql: sql,
      _args: () => args,
      bind(...values) {
        args = values;
        return this;
      },
      async first() {
        return db.exec(sql, args).rows[0] ?? null;
      },
      async all() {
        return { results: db.exec(sql, args).rows };
      },
      async run() {
        const result = db.exec(sql, args);
        return { success: true, meta: { changes: result.changes } };
      },
    };
  }

  async batch(statements) {
    return statements.map((statement) => {
      const result = this.exec(statement._sql, statement._args());
      return { success: true, meta: { changes: result.changes }, results: result.rows };
    });
  }

  exec(sql, args) {
    this.calls.push({ sql, args });

    // ---- identity.js RESOLVE_SQL ----
    // 只认 `identity_credential_fingerprint f` 那个 JOIN：关注列表 / 计数里也有 LEFT JOIN principal，
    // 用 "LEFT JOIN identity_principal" 判会把它们一起吃掉（2026-12-16 踩过）。
    if (sql.includes("FROM identity_credential_fingerprint f")) {
      const row = this.fingerprints.get(args[0]);
      if (!row || row.kind !== "token") return { rows: [], changes: 0 };
      const principal = this.principals.get(row.user_id);
      return { rows: [{ user_id: row.user_id, display_name: principal?.display_name ?? "" }], changes: 0 };
    }

    // ---- 封禁 ----
    if (sql.includes("FROM identity_ban")) {
      const row = this.bans.get(args[0]);
      return { rows: row ? [row] : [], changes: 0 };
    }

    // ---- 限速 ----
    if (sql.includes("INSERT INTO write_throttle")) {
      const [bucket, key, windowStart] = args;
      const id = `${bucket}${SEP}${key}`;
      const previous = this.throttle.get(id);
      const count = previous && previous.window_start === Number(windowStart) ? previous.count + 1 : 1;
      this.throttle.set(id, { window_start: Number(windowStart), count });
      return { rows: [{ count }], changes: 1 };
    }

    // ---- 首见建号 ----
    if (sql.includes("identity_principal_alias")) return { rows: [], changes: 0 };
    if (sql.includes("SELECT fingerprint FROM identity_credential_fingerprint")) {
      const row = [...this.fingerprints.values()].find((entry) => entry.user_id === args[0] && entry.kind === "token");
      return { rows: row ? [{ fingerprint: row.fingerprint }] : [], changes: 0 };
    }
    if (sql.includes("SELECT user_id FROM identity_credential_fingerprint")) {
      const row = this.fingerprints.get(args[0]);
      return { rows: row ? [{ user_id: row.user_id }] : [], changes: 0 };
    }
    if (sql.includes("INSERT INTO identity_credential_fingerprint")) {
      const [fingerprint, userId, createdAt, lastSeenAt] = args;
      if (this.fingerprints.has(fingerprint)) return { rows: [], changes: 0 };
      this.fingerprints.set(fingerprint, {
        fingerprint, user_id: userId, kind: "token", created_at: createdAt, last_seen_at: lastSeenAt,
      });
      return { rows: [], changes: 1 };
    }
    if (sql.includes("INSERT INTO identity_principal")) {
      const [userId, displayName, createdAt, lastSeenAt] = args;
      if (this.principals.has(userId)) return { rows: [], changes: 0 };
      this.principals.set(userId, {
        user_id: userId, display_name: displayName, created_at: createdAt, last_seen_at: lastSeenAt,
      });
      return { rows: [], changes: 1 };
    }
    if (sql.includes("UPDATE identity_principal SET last_seen_at")) {
      const [lastSeenAt, userId] = args;
      const row = this.principals.get(userId);
      if (!row) return { rows: [], changes: 0 };
      row.last_seen_at = lastSeenAt;
      return { rows: [], changes: 1 };
    }
    if (sql.includes("SELECT display_name, created_at, last_seen_at FROM identity_principal")) {
      const row = this.principals.get(args[0]);
      return { rows: row ? [row] : [], changes: 0 };
    }
    // ---- 客户端版本 / 通道（0106 / 0120）----
    if (sql.includes("FROM identity_app_version")) {
      const row = this.appVersions.get(args[0]);
      return { rows: row ? [row] : [], changes: 0 };
    }
    // ---- 设备 / 属地元数据（0045）与公开设备（0059）----
    if (sql.includes("FROM identity_public_device")) {
      const row = this.publicDevice.get(args[0]);
      return { rows: row ? [row] : [], changes: 0 };
    }
    if (sql.includes("FROM identity_device_meta")) {
      if (this.failDeviceMeta) throw new Error("no such table: identity_device_meta");
      const row = this.deviceMeta.get(args[0]);
      return { rows: row ? [row] : [], changes: 0 };
    }
    if (sql.includes("FROM identity_profile WHERE user_id")) {
      const row = this.devices.get(args[0]);
      return { rows: row ? [{ model: row.model, codename: row.codename }] : [], changes: 0 };
    }

    // ---- 签名 / 头像 ----
    if (sql.includes("SELECT bio, has_avatar FROM identity_profile_extra")) {
      const row = this.extras.get(args[0]);
      return { rows: row ? [{ bio: row.bio, has_avatar: row.has_avatar }] : [], changes: 0 };
    }
    if (sql.includes("INSERT INTO identity_profile_extra")) {
      const previous = this.extras.get(args[0]) ?? { bio: "", has_avatar: 0, avatar_at: null, updated_at: "" };
      if (sql.includes("has_avatar = 1")) {
        // 头像：绑定顺序 (user_id, avatar_at, updated_at)，bio 不动。
        const [userId, avatarAt, updatedAt] = args;
        this.extras.set(userId, {
          bio: previous.bio, has_avatar: 1, avatar_at: avatarAt, updated_at: updatedAt,
        });
      } else {
        // 签名：绑定顺序 (user_id, bio, updated_at)，has_avatar 不动。
        const [userId, bio, updatedAt] = args;
        this.extras.set(userId, {
          bio, has_avatar: previous.has_avatar, avatar_at: previous.avatar_at, updated_at: updatedAt,
        });
      }
      return { rows: [], changes: 1 };
    }

    // ---- 关注 ----
    if (sql.includes("INSERT INTO identity_follow_hidden")) {
      const [follower, followee, hiddenAt] = args;
      this.hiddenFollows.set(`${follower}\u0000${followee}`, hiddenAt);
      return { rows: [], changes: 1 };
    }
    if (sql.includes("DELETE FROM identity_follow_hidden")) {
      const [follower, followee] = args;
      this.hiddenFollows.delete(`${follower}\u0000${followee}`);
      return { rows: [], changes: 1 };
    }
    if (sql.includes("INSERT INTO identity_follow")) {
      const [follower, followee, createdAt] = args;
      if (follower === followee) throw new Error("CHECK constraint failed: identity_follow");
      if (this.follows.some((row) => row.follower === follower && row.followee === followee)) {
        return { rows: [], changes: 0 };
      }
      this.follows.push({ follower, followee, created_at: createdAt });
      return { rows: [], changes: 1 };
    }
    if (sql.includes("DELETE FROM identity_follow")) {
      const [follower, followee] = args;
      const before = this.follows.length;
      this.follows = this.follows.filter((row) => !(row.follower === follower && row.followee === followee));
      return { rows: [], changes: before - this.follows.length };
    }
    if (sql.includes("SELECT 1 AS hit")) {
      const [follower, followee] = args;
      const hit = this.effectiveFollows().some((row) => row.follower === follower && row.followee === followee);
      return { rows: hit ? [{ hit: 1 }] : [], changes: 0 };
    }
    if (sql.includes("count(*) AS n FROM identity_follow")) {
      const n = this.effectiveFollows().filter((row) => row.followee === args[0]).length;
      return { rows: [{ n }], changes: 0 };
    }
    // 两条关注边（EDGE_SQL）。必须排在两张列表 SQL 之前判：它们也含 `EXISTS (...)`。
    if (sql.includes("AS i_follow") && sql.includes("AS follows_me") && !sql.includes("FROM identity_follow_effective f")) {
      const [viewer, owner, owner2, viewer2] = args;
      const rows = this.effectiveFollows();
      const edge = (a, b) => (rows.some((row) => row.follower === a && row.followee === b) ? 1 : 0);
      return { rows: [{ i_follow: edge(viewer, owner), follows_me: edge(owner2, viewer2) }], changes: 0 };
    }
    if (sql.includes("SELECT cleared_at FROM inbox_clear")) {
      const clearedAt = this.inboxClear.get(String(args[0]));
      return { rows: clearedAt ? [{ cleared_at: clearedAt }] : [], changes: 0 };
    }
    if (sql.includes("FROM identity_follow_effective f") && sql.includes("f.follower AS owner")) {
      const owner = args[0];
      const clearedAt = args[1] ?? null;
      const rows = this.effectiveFollows()
        .filter((row) => row.followee === owner && (!clearedAt || row.created_at > clearedAt))
        .map((row) => ({
          owner: row.follower,
          name: this.principals.get(row.follower)?.display_name ?? "",
          i_follow: this.effectiveFollows().some((b) => b.follower === row.followee && b.followee === row.follower) ? 1 : 0,
          created_at: row.created_at,
        }));
      return { rows, changes: 0 };
    }
    if (sql.includes("FROM identity_follow_effective f") && sql.includes("f.followee AS owner")) {
      const owner = args[0];
      const rows = this.effectiveFollows()
        .filter((row) => row.follower === owner)
        .map((row) => ({
          owner: row.followee,
          name: this.principals.get(row.followee)?.display_name ?? "",
          follows_me: this.effectiveFollows().some((b) => b.follower === row.followee && b.followee === row.follower) ? 1 : 0,
          created_at: row.created_at,
        }));
      return { rows, changes: 0 };
    }

    // ---- 四项计数（`AS votes` 是本模块那条语句的独有标记；title-read 的计数用 `AS sponsor`）----
    if (sql.includes("AS votes")) {
      // 新 SQL 全部走 `plans_visible`：plans / votes 各一个 owner 绑定，后面依次是 comments /
      // followers / following 的作者/owner 绑定。
      const who = args[0];
      const visible = (plan) => !this.deletions.has(`plan:${plan.id}`);
      const localPlans = this.plans.filter((plan) => plan.owner === who && visible(plan));
      const snapshotPlans = this.snapshotPlans.filter((plan) => plan.owner === who && visible(plan));
      const plans = localPlans.length + snapshotPlans.length;
      // 票数口径照 `plans_visible`：快照基线 + 本地增量 − 基线；本机新方案只算 active=1。
      const votes = snapshotPlans.reduce((sum, plan) => sum + Number(plan.votes ?? 0), 0)
        + this.planVotes
          .filter((vote) => snapshotPlans.some((plan) => plan.id === vote.plan_id))
          .reduce((sum, vote) => sum + Number(vote.active ?? 1) - Number(vote.baseline_present ?? 0), 0)
        + this.planVotes
          .filter((vote) => localPlans.some((plan) => plan.id === vote.plan_id) && Number(vote.active ?? 1) === 1)
          .length;
      const comments = this.comments.filter((row) => row.author_id === who && !row.deleted_at).length;
      return {
        rows: [{
          plans,
          votes,
          comments,
          followers: this.effectiveFollows().filter((row) => row.followee === who).length,
          following: this.effectiveFollows().filter((row) => row.follower === who).length,
        }],
        changes: 0,
      };
    }
    // 影子评论（本模块）：只统计未被 overlay 隐藏、且本地没有同 id 的那部分。
    if (sql.includes("AS extra_comments")) {
      return { rows: [{ extra_comments: 0, extra_targets: 0 }], changes: 0 };
    }
    if (sql.includes("community_comments_shadow")) {
      const who = args[0];
      const extra = this.shadowComments
        .filter((row) => row.author_id === who && !row.deleted_at
          && !this.hiddenShadowComments.has(String(row.source_id))
          && !this.comments.some((comment) => String(comment.id) === String(row.source_id)))
        .length;
      return { rows: [{ extra }], changes: 0 };
    }
    // title-read.js 的那几条：计数回空 → NO_COUNTS，授予表回空。
    if (sql.includes("AS sponsor")) return { rows: [], changes: 0 };
    if (sql.includes("FROM title_read_cache")) return { rows: [], changes: 0 };
    if (sql.includes("min(cast(user_id AS INTEGER))")) return { rows: [{ lo: null }], changes: 0 };

    return { rows: [], changes: 0 };
  }
}

async function seeded(overrides = {}) {
  const db = new FakeD1(overrides);
  db.fingerprints.set(ALICE_FP, { fingerprint: ALICE_FP, user_id: ALICE, kind: "token" });
  db.fingerprints.set(BOB_FP, { fingerprint: BOB_FP, user_id: BOB, kind: "token" });
  db.principals.set(ALICE, {
    user_id: ALICE, display_name: "Alice", created_at: "2026-12-01T00:00:00.000Z", last_seen_at: "",
  });
  db.principals.set(BOB, {
    user_id: BOB, display_name: "Bob", created_at: "2026-12-02T00:00:00.000Z", last_seen_at: "",
  });
  db.devices.set(ALICE, { model: "PKX110", codename: "aston" });
  db.devices.set(BOB, { model: "SM-F9710", codename: "q7q" });
  db.deviceMeta.set(ALICE, {
    rom: "hyperos",
    rom_version: 3,
    rom_build: "OS3.0.1.0.WOCCNXM",
    ip_region: "广东",
    market_name: "Xiaomi 17 Pro",
  });
  db.publicDevice.set(ALICE, {
    android_id: "a1b2c3d4e5f60708",
    device_key_short: "0123456789abcdef",
  });
  return db;
}

function envOf(db) {
  return { DB: db, SYNC_SECRET: "fixture-sync-secret", IDENTITY_HMAC_SECRET: SECRET };
}

async function send(db, path, options) {
  const response = await profileWrite(request(path, options), envOf(db));
  if (response === null) return { status: null, body: null, text: "" };
  const text = await response.text();
  let body = null;
  try { body = text.length ? JSON.parse(text) : null; } catch { body = null; }
  return { status: response.status, body, text, headers: response.headers };
}

// ---------------------------------------------------------------------------------------------

describe("profile-write / 路由分发", () => {
  it("未知路径不接管（返回 null），写路由上的 GET 也不接管", async () => {
    const db = await seeded();
    expect(await profileWrite(request("/api/v1/nope"), envOf(db))).toBeNull();
    expect(await profileWrite(request("/api/v1/follow", { method: "GET" }), envOf(db))).toBeNull();
    expect(await profileWrite(request("/api/v1/profile-bio", { method: "GET" }), envOf(db))).toBeNull();
    expect(await profileWrite(request("/api/v1/profile-avatar", { method: "GET" }), envOf(db))).toBeNull();
  });

  it("写路由上的其它 method 回 405", async () => {
    const db = await seeded();
    const result = await send(db, "/api/v1/follow", { method: "PUT", token: ALICE_TOKEN, body: {} });
    expect(result.status).toBe(405);
    expect(result.headers.get("Allow")).toBe("POST");
  });

  it("D1 缺失回 503", async () => {
    const response = await profileWrite(request("/api/v1/profile", { token: ALICE_TOKEN }), { IDENTITY_HMAC_SECRET: SECRET });
    expect(response.status).toBe(503);
  });

  it("HMAC secret 缺失回 503", async () => {
    const db = await seeded();
    const response = await profileWrite(request("/api/v1/profile", { token: ALICE_TOKEN }), { DB: db });
    expect(response.status).toBe(503);
  });
});

describe("profile-write / profile_get", () => {
  it("认得出 token：回 {id, name, has_avatar, bio, avatar_url}，id 是数字", async () => {
    const db = await seeded();
    const result = await send(db, "/api/v1/profile", { token: ALICE_TOKEN });
    expect(result.status).toBe(200);
    expect(result.body.id).toBe(Number(ALICE));
    expect(typeof result.body.id).toBe("number");
    expect(result.body.name).toBe("Alice");
    expect(result.body.has_avatar).toBe(false);
    expect(result.body.bio).toBe("");
    expect(result.body.avatar_url).toBe("https://cloudflare-imgbed-erh.pages.dev/file/unicanta/%E5%A4%B4%E5%83%8F/10001.jpg");
    expect(result.body.codename).toBe("aston");
  });

  it("没有 token → 401；token 太短 → 400", async () => {
    const db = await seeded();
    expect((await send(db, "/api/v1/profile")).status).toBe(401);
    expect((await send(db, "/api/v1/profile", { token: "short" })).status).toBe(400);
  });

  it("封禁 → 403", async () => {
    const db = await seeded({ banned: [ALICE] });
    const result = await send(db, "/api/v1/profile", { token: ALICE_TOKEN });
    expect(result.status).toBe(403);
    expect(result.body.error).toBe("banned");
  });

  it("首见建号：新 token 拿到派生号，第二次拿到同一个号", async () => {
    const db = await seeded();
    const first = await send(db, "/api/v1/profile", { token: NEW_TOKEN });
    expect(first.status).toBe(200);
    const expected = Number(deriveUserId(NEW_FP));
    expect(first.body.id).toBe(expected);
    expect(db.principals.has(String(expected))).toBe(true);
    expect(db.fingerprints.get(NEW_FP)?.user_id).toBe(String(expected));

    const second = await send(db, "/api/v1/profile", { token: NEW_TOKEN });
    expect(second.body.id).toBe(expected);
  });

  it("POST 也认（客户端 rpc 只会 POST）", async () => {
    const db = await seeded();
    const result = await send(db, "/api/v1/profile", { method: "POST", token: ALICE_TOKEN, body: { p_token: "ignored" } });
    expect(result.status).toBe(200);
    expect(result.body.id).toBe(Number(ALICE));
  });
});

describe("profile-write / profile_set_bio", () => {
  it("写入后 profile_get 读得到；空串清除", async () => {
    const db = await seeded();
    const written = await send(db, "/api/v1/profile-bio", { method: "POST", token: ALICE_TOKEN, body: { p_bio: "  换个机再战  " } });
    expect(written.status).toBe(200);
    expect(written.body).toBe(true);

    let profile = await send(db, "/api/v1/profile", { token: ALICE_TOKEN });
    expect(profile.body.bio).toBe("换个机再战");

    await send(db, "/api/v1/profile-bio", { method: "POST", token: ALICE_TOKEN, body: { p_bio: "" } });
    profile = await send(db, "/api/v1/profile", { token: ALICE_TOKEN });
    expect(profile.body.bio).toBe("");
  });

  it("超过 200 字按原文截断（左截断、去空白）", async () => {
    const db = await seeded();
    const long = "a".repeat(2000);
    const result = await send(db, "/api/v1/profile-bio", { method: "POST", token: ALICE_TOKEN, body: { p_bio: long } });
    expect(result.status).toBe(200);
    expect(db.extras.get(ALICE).bio.length).toBe(200);
  });

  it("超长（> 2000）→ 400，不落库", async () => {
    const db = await seeded();
    const result = await send(db, "/api/v1/profile-bio", { method: "POST", token: ALICE_TOKEN, body: { p_bio: "x".repeat(2001) } });
    expect(result.status).toBe(400);
    expect(result.body.field).toBe("p_bio");
    expect(db.extras.has(ALICE)).toBe(false);
  });

  it("含控制字符 → 400", async () => {
    const db = await seeded();
    const result = await send(db, "/api/v1/profile-bio", { method: "POST", token: ALICE_TOKEN, body: { p_bio: "干净\u0000尾巴" } });
    expect(result.status).toBe(400);
    expect(db.extras.has(ALICE)).toBe(false);
  });

  it("类型不对 → 400；非 JSON → 415；坏 JSON → 400", async () => {
    const db = await seeded();
    expect((await send(db, "/api/v1/profile-bio", { method: "POST", token: ALICE_TOKEN, body: { p_bio: 42 } })).status).toBe(400);
    const plain = await profileWrite(
      new Request("https://edge.test/api/v1/profile-bio", { method: "POST", headers: { Authorization: `Bearer ${ALICE_TOKEN}`, "Content-Type": "text/plain" }, body: "x" }),
      envOf(db),
    );
    expect(plain.status).toBe(415);
    const broken = await profileWrite(
      new Request("https://edge.test/api/v1/profile-bio", { method: "POST", headers: { Authorization: `Bearer ${ALICE_TOKEN}`, "Content-Type": "application/json" }, body: "{oops" }),
      envOf(db),
    );
    expect(broken.status).toBe(400);
  });

  it("没有 token → 401；封禁 → 403", async () => {
    const db = await seeded({ banned: [ALICE] });
    expect((await send(db, "/api/v1/profile-bio", { method: "POST", body: { p_bio: "x" } })).status).toBe(401);
    expect((await send(db, "/api/v1/profile-bio", { method: "POST", token: ALICE_TOKEN, body: { p_bio: "x" } })).status).toBe(403);
  });
});

describe("profile-write / profile_mark_avatar", () => {
  it("回裸布尔 true，并且 user-profile 看得到 has_avatar", async () => {
    const db = await seeded();
    const marked = await send(db, "/api/v1/profile-avatar", { method: "POST", token: ALICE_TOKEN, body: {} });
    expect(marked.status).toBe(200);
    expect(marked.text).toBe("true");
    expect(marked.body).toBe(true);

    // 本人自己看：头像标志在。
    const own = await send(db, "/api/v1/profile", { token: ALICE_TOKEN });
    expect(own.body.has_avatar).toBe(true);

    // 别人看：同样看得到 has_avatar（公开信息），但看不到设备细节。
    const viewed = await send(db, `/api/v1/user-profile?owner=${ALICE}`, { token: BOB_TOKEN });
    expect(viewed.status).toBe(200);
    expect(viewed.body.has_avatar).toBe(true);
    expect(viewed.body.avatar_url).toContain(`/${ALICE}.jpg`);
  });

  it("重复标记是 no-op，且不会抹掉签名", async () => {
    const db = await seeded();
    await send(db, "/api/v1/profile-bio", { method: "POST", token: ALICE_TOKEN, body: { p_bio: "签名还在" } });
    await send(db, "/api/v1/profile-avatar", { method: "POST", token: ALICE_TOKEN, body: {} });
    await send(db, "/api/v1/profile-avatar", { method: "POST", token: ALICE_TOKEN, body: {} });
    const profile = await send(db, "/api/v1/profile", { token: ALICE_TOKEN });
    expect(profile.body.bio).toBe("签名还在");
    expect(profile.body.has_avatar).toBe(true);
  });

  it("认不出的 token 回 200 false（原文口径），没有 token 才 401", async () => {
    const db = await seeded();
    const unknown = await send(db, "/api/v1/profile-avatar", { method: "POST", token: "unknown-token-123456", body: {} });
    expect(unknown.status).toBe(200);
    expect(unknown.body).toBe(false);
    expect((await send(db, "/api/v1/profile-avatar", { method: "POST", body: {} })).status).toBe(401);
  });
});

describe("profile-write / user_profile 可见性", () => {
  it("别人看到的比本人少：没有 codename / has_password / token，但保留旧主页公开的 android_id / device_key 前 16 位", async () => {
    const db = await seeded();
    await send(db, "/api/v1/profile-bio", { method: "POST", token: ALICE_TOKEN, body: { p_bio: "公开签名" } });
    await send(db, "/api/v1/profile-avatar", { method: "POST", token: ALICE_TOKEN, body: {} });

    const asOther = await send(db, `/api/v1/user-profile?owner=${ALICE}`, { token: BOB_TOKEN });
    expect(asOther.status).toBe(200);
    expect(asOther.body.self).toBe(false);
    for (const key of ["codename", "has_password", "token"]) {
      expect(asOther.body).not.toHaveProperty(key);
    }
    expect(asOther.body.android_id).toBe("a1b2c3d4e5f60708");
    expect(asOther.body.device_key).toBe("0123456789abcdef");
    // 公开的东西都在：名字、签名、头像、计数、称号。
    expect(asOther.body.name).toBe("Alice");
    expect(asOther.body.bio).toBe("公开签名");
    expect(asOther.body.has_avatar).toBe(true);
    expect(asOther.body.model).toBe("PKX110");
    expect(asOther.body).toHaveProperty("plans");
    expect(asOther.body).toHaveProperty("titles");
    expect(Array.isArray(asOther.body.titles)).toBe(true);

    const asSelf = await send(db, `/api/v1/user-profile?owner=${ALICE}`, { token: ALICE_TOKEN });
    expect(asSelf.body.self).toBe(true);
    expect(asSelf.body.codename).toBe("aston");
  });

  it("设备 / 属地字段公开返回（含 market_name），android_id / device_key 前 16 位对外，token 不在", async () => {
    const db = await seeded();
    const result = await send(db, `/api/v1/user-profile?owner=${ALICE}`, { token: BOB_TOKEN });
    expect(result.status).toBe(200);
    expect(result.body.model).toBe("PKX110");
    expect(result.body.market_name).toBe("Xiaomi 17 Pro");
    expect(result.body.rom).toBe("hyperos");
    expect(result.body.rom_version).toBe(3);
    expect(result.body.rom_build).toBe("OS3.0.1.0.WOCCNXM");
    expect(result.body.ip_region).toBe("广东");
    expect(result.body.android_id).toBe("a1b2c3d4e5f60708");
    expect(result.body.device_key).toBe("0123456789abcdef");
    expect(result.body).not.toHaveProperty("token");
    expect(result.text).not.toContain(ALICE_TOKEN);
  });

  it("返回上次上线时间、客户端版本、通道与开发版构建号", async () => {
    const db = await seeded();
    db.principals.get(ALICE).last_seen_at = "2026-12-27T12:00:00.000Z";
    db.appVersions.set(ALICE, { app_version: "4.3.62", app_channel: "dev", app_build: "2466" });
    const result = await send(db, `/api/v1/user-profile?owner=${ALICE}`, { token: BOB_TOKEN });
    expect(result.status).toBe(200);
    expect(result.body.last_seen_at).toBe("2026-12-27T12:00:00.000Z");
    expect(result.body.app_version).toBe("4.3.62");
    expect(result.body.app_channel).toBe("dev");
    expect(result.body.app_build).toBe("2466");
  });

  it("0045 未应用（表读失败）时主页照常 200，设备 / 属地回空值", async () => {
    const db = await seeded();
    db.failDeviceMeta = true;
    const result = await send(db, `/api/v1/user-profile?owner=${ALICE}`);
    expect(result.status).toBe(200);
    expect(result.body.market_name).toBe("");
    expect(result.body.rom).toBe("");
    expect(result.body.rom_version).toBe(0);
    expect(result.body.rom_build).toBe("");
    expect(result.body.ip_region).toBe("");
  });

  it("匿名也能看（原文授权给 anon），两条边恒 false", async () => {
    const db = await seeded();
    const result = await send(db, `/api/v1/user-profile?owner=${ALICE}`);
    expect(result.status).toBe(200);
    expect(result.body.self).toBe(false);
    expect(result.body.i_follow).toBe(false);
    expect(result.body.follows_me).toBe(false);
  });

  it("没有 owner → {}；不存在的人 → {}；非法 owner → 400", async () => {
    const db = await seeded();
    expect((await send(db, "/api/v1/user-profile")).body).toEqual({});
    expect((await send(db, "/api/v1/user-profile?owner=99999")).body).toEqual({});
    const bad = await send(db, "/api/v1/user-profile?owner=alice");
    expect(bad.status).toBe(400);
    const badViewer = await send(db, `/api/v1/user-profile?owner=${ALICE}&viewer=../x`);
    expect(badViewer.status).toBe(400);
  });

  it("POST + body（客户端 rpc 形状）等价于查询串，且请求头 token 优先于 p_viewer", async () => {
    const db = await seeded();
    const asOther = await send(db, "/api/v1/user-profile", { method: "POST", token: BOB_TOKEN, body: { p_owner: ALICE, p_viewer: ALICE } });
    expect(asOther.status).toBe(200);
    expect(asOther.body.owner).toBe(ALICE);
    // 认得出的 token 说话：body 里的 `p_viewer` 只是认不出身份时的兜底，不能替别人冒充「本人」。
    expect(asOther.body.self).toBe(false);

    const asSelf = await send(db, "/api/v1/user-profile", { method: "POST", token: ALICE_TOKEN, body: { p_owner: ALICE } });
    expect(asSelf.body.self).toBe(true);
    expect(asSelf.body.codename).toBe("aston");
  });
});

describe("profile-write / follow_set", () => {
  it("关注 → 计数 +1；重复关注不翻倍；取关 → 计数归零", async () => {
    const db = await seeded();
    const first = await send(db, "/api/v1/follow", { method: "POST", token: ALICE_TOKEN, body: { p_target: BOB } });
    expect(first.status).toBe(200);
    expect(first.body).toEqual({ following: true, followers: 1 });

    const again = await send(db, "/api/v1/follow", { method: "POST", token: ALICE_TOKEN, body: { p_target: BOB } });
    expect(again.body).toEqual({ following: true, followers: 1 });
    expect(db.follows.length).toBe(1);

    const off = await send(db, "/api/v1/follow", { method: "POST", token: ALICE_TOKEN, body: { p_target: BOB, p_follow: false } });
    expect(off.body).toEqual({ following: false, followers: 0 });
    expect(db.follows.length).toBe(0);
  });

  it("旧端写在 Supabase 的关注从快照进来；CF 取关留墓碑压住快照；再关注恢复", async () => {
    const db = await seeded();
    db.followsSnapshot.push({
      follower: ALICE, followee: BOB, created_at: "2026-12-10T00:00:00.000000Z",
    });

    const before = await send(db, `/api/v1/user-profile?owner=${BOB}`, { token: ALICE_TOKEN });
    expect(before.body.followers).toBe(1);
    expect(before.body.i_follow).toBe(true);

    const off = await send(db, "/api/v1/follow", { method: "POST", token: ALICE_TOKEN, body: { p_target: BOB, p_follow: false } });
    expect(off.body).toEqual({ following: false, followers: 0 });
    expect(db.follows.length).toBe(0);
    const afterOff = await send(db, `/api/v1/user-profile?owner=${BOB}`, { token: ALICE_TOKEN });
    expect(afterOff.body.followers).toBe(0);
    expect(afterOff.body.i_follow).toBe(false);

    const on = await send(db, "/api/v1/follow", { method: "POST", token: ALICE_TOKEN, body: { p_target: BOB } });
    expect(on.body).toEqual({ following: true, followers: 1 });
    const afterOn = await send(db, `/api/v1/user-profile?owner=${BOB}`, { token: ALICE_TOKEN });
    expect(afterOn.body.followers).toBe(1);
    expect(afterOn.body.i_follow).toBe(true);
  });

  it("关注自己：不写行、回 following=false + 现有粉丝数", async () => {
    const db = await seeded();
    await send(db, "/api/v1/follow", { method: "POST", token: BOB_TOKEN, body: { p_target: ALICE } });
    const self = await send(db, "/api/v1/follow", { method: "POST", token: ALICE_TOKEN, body: { p_target: ALICE } });
    expect(self.status).toBe(200);
    expect(self.body).toEqual({ following: false, followers: 1 });
    expect(db.follows.length).toBe(1);
  });

  it("单向：A 关注 B 之后，B 的 following 里没有 A", async () => {
    const db = await seeded();
    await send(db, "/api/v1/follow", { method: "POST", token: ALICE_TOKEN, body: { p_target: BOB } });
    const alice = await send(db, `/api/v1/user-profile?owner=${ALICE}`, { token: ALICE_TOKEN });
    const bob = await send(db, `/api/v1/user-profile?owner=${BOB}`, { token: ALICE_TOKEN });
    expect(alice.body.following).toBe(1);
    expect(alice.body.followers).toBe(0);
    expect(bob.body.followers).toBe(1);
    expect(bob.body.following).toBe(0);
    expect(alice.body.i_follow).toBe(false);
    expect(bob.body.i_follow).toBe(true);
    expect(bob.body.follows_me).toBe(false);
  });

  it("target 非法（非数字 / 超长）→ 400；缺 target → following=false", async () => {
    const db = await seeded();
    expect((await send(db, "/api/v1/follow", { method: "POST", token: ALICE_TOKEN, body: { p_target: "bob" } })).status).toBe(400);
    expect((await send(db, "/api/v1/follow", { method: "POST", token: ALICE_TOKEN, body: { p_target: "1".repeat(21) } })).status).toBe(400);
    const none = await send(db, "/api/v1/follow", { method: "POST", token: ALICE_TOKEN, body: {} });
    expect(none.body).toEqual({ following: false, followers: 0 });
  });

  it("没有 token → 401；封禁 → 403", async () => {
    const db = await seeded({ banned: [ALICE] });
    expect((await send(db, "/api/v1/follow", { method: "POST", body: { p_target: BOB } })).status).toBe(401);
    expect((await send(db, "/api/v1/follow", { method: "POST", token: ALICE_TOKEN, body: { p_target: BOB } })).status).toBe(403);
  });

  it("超过 30/min 回 429", async () => {
    const db = await seeded();
    let last = null;
    for (let index = 0; index < 31; index += 1) {
      last = await send(db, "/api/v1/follow", { method: "POST", token: ALICE_TOKEN, body: { p_target: BOB } });
    }
    expect(last.status).toBe(429);
    expect(last.body.error).toBe("rate_limited");
  });
});

describe("profile-write / followers_of & following_of", () => {
  it("互相关注后两张列表都对，并且带上回关边", async () => {
    const db = await seeded();
    await send(db, "/api/v1/follow", { method: "POST", token: ALICE_TOKEN, body: { p_target: BOB } });
    await send(db, "/api/v1/follow", { method: "POST", token: BOB_TOKEN, body: { p_target: ALICE } });

    const followers = await send(db, `/api/v1/followers?owner=${ALICE}`, { token: ALICE_TOKEN });
    expect(followers.status).toBe(200);
    expect(Array.isArray(followers.body)).toBe(true);
    expect(followers.body).toHaveLength(1);
    expect(followers.body[0].owner).toBe(BOB);
    expect(followers.body[0].name).toBe("Bob");
    expect(followers.body[0].follows_me).toBe(true);
    expect(followers.body[0].i_follow).toBe(true);
    expect(typeof followers.body[0].created_at).toBe("string");

    const following = await send(db, `/api/v1/following?owner=${ALICE}`, { token: ALICE_TOKEN });
    expect(following.body).toHaveLength(1);
    expect(following.body[0].owner).toBe(BOB);
    expect(following.body[0].i_follow).toBe(true);
    expect(following.body[0].follows_me).toBe(true);
  });

  it("缺 owner / 没关注关系 → 空数组；非法 owner → 400", async () => {
    const db = await seeded();
    expect((await send(db, "/api/v1/followers")).body).toEqual([]);
    expect((await send(db, `/api/v1/followers?owner=${BOB}`)).body).toEqual([]);
    expect((await send(db, "/api/v1/following?owner=x1")).status).toBe(400);
  });

  it("POST + body 也认；封禁的本人 → 403", async () => {
    const db = await seeded({ banned: [ALICE] });
    const result = await send(db, "/api/v1/followers", { method: "POST", token: BOB_TOKEN, body: { p_owner: ALICE } });
    expect(result.status).toBe(200);
    expect((await send(db, `/api/v1/followers?owner=${BOB}`, { token: ALICE_TOKEN })).status).toBe(403);
  });

  it("通知视图只隐藏清除前的关注，普通粉丝列表不受影响", async () => {
    const db = await seeded();
    db.principals.set("10003", {
      user_id: "10003", display_name: "Carol", created_at: "2026-12-03T00:00:00.000Z", last_seen_at: "",
    });
    db.follows.push(
      { follower: BOB, followee: ALICE, created_at: "2026-12-10T00:00:00.000000Z" },
      { follower: "10003", followee: ALICE, created_at: "2027-01-01T00:00:00.000000Z" },
    );
    db.inboxClear.set(ALICE, "2026-12-31T00:00:00.000000Z");

    const notifications = await send(db, "/api/v1/followers", {
      method: "POST", token: ALICE_TOKEN, body: { p_owner: ALICE, p_notifications: true },
    });
    expect(notifications.status).toBe(200);
    expect(notifications.body.map((row) => row.owner)).toEqual(["10003"]);

    const all = await send(db, "/api/v1/followers", {
      method: "POST", token: ALICE_TOKEN, body: { p_owner: ALICE },
    });
    expect(all.status).toBe(200);
    expect(all.body.map((row) => row.owner).sort()).toEqual([BOB, "10003"].sort());

    const forbidden = await send(db, "/api/v1/followers", {
      method: "POST", token: BOB_TOKEN, body: { p_owner: ALICE, p_notifications: true },
    });
    expect(forbidden.status).toBe(403);
  });
});

describe("profile-write / 可见性计数（P1-6）", () => {
  it("方案与票数只算 plans_visible，影子评论排除 comment_hidden_overlay", async () => {
    const db = await seeded();
    db.plans.push(
      { id: "55", owner: ALICE, votes: 0 },
      { id: "58", owner: ALICE, votes: 0 },
    );
    db.snapshotPlans.push(
      { id: "56", owner: ALICE, votes: 5 },
      { id: "57", owner: ALICE, votes: 10 },
    );
    db.planVotes.push(
      { plan_id: "55", voter: BOB, active: 1 },
      { plan_id: "55", voter: "10003", active: 0 },
      { plan_id: "58", voter: BOB, active: 1 },
      { plan_id: "56", voter: BOB, active: 1, baseline_present: 1 },
      { plan_id: "56", voter: "10003", active: 1, baseline_present: 0 },
      { plan_id: "57", voter: BOB, active: 1 },
    );
    db.deletions.add("plan:58");
    db.deletions.add("plan:57");
    db.comments.push(
      { id: "9001", author_id: ALICE, deleted_at: null },
      { id: "9002", author_id: ALICE, deleted_at: "2026-12-16T00:00:00.000000Z" },
    );
    db.shadowComments.push(
      { source_id: "9101", author_id: ALICE },
      { source_id: "9102", author_id: ALICE },
      { source_id: "9103", author_id: ALICE, deleted_at: "2026-12-16T00:00:00.000000Z" },
      { source_id: "9104", author_id: "10003" },
    );
    db.hiddenShadowComments.add("9102");

    const result = await send(db, `/api/v1/user-profile?owner=${ALICE}`, { token: ALICE_TOKEN });
    expect(result.status).toBe(200);
    expect(result.body.plans).toBe(2);
    // 55 的本机 active 票 1 + 56 的快照 5 + (基线行 1−1) + (本机新票 1−0) = 7；删除的 57/58 不算。
    expect(result.body.votes).toBe(7);
    // 本地 1 条 + 影子可见 9101；9102 被 overlay 按住、9103 已删、9104 是别人的。
    expect(result.body.comments).toBe(2);

    const statements = db.calls.map((call) => call.sql).join("\n");
    expect(statements).toContain("FROM plans_visible WHERE owner = ?");
    expect(statements).toContain("comment_hidden_overlay");
  });
});

describe("profile-write / 隐私红线", () => {
  it("七条路的回包里都没有 token / 指纹", async () => {
    const db = await seeded();
    await send(db, "/api/v1/profile-bio", { method: "POST", token: ALICE_TOKEN, body: { p_bio: "签名" } });
    await send(db, "/api/v1/profile-avatar", { method: "POST", token: ALICE_TOKEN, body: {} });
    await send(db, "/api/v1/follow", { method: "POST", token: ALICE_TOKEN, body: { p_target: BOB } });

    const texts = (await Promise.all([
      send(db, "/api/v1/profile", { token: ALICE_TOKEN }),
      send(db, `/api/v1/user-profile?owner=${ALICE}`, { token: ALICE_TOKEN }),
      send(db, `/api/v1/user-profile?owner=${ALICE}`),
      send(db, `/api/v1/followers?owner=${BOB}`, { token: ALICE_TOKEN }),
      send(db, `/api/v1/following?owner=${ALICE}`, { token: BOB_TOKEN }),
    ])).map((result) => result.text);

    for (const text of texts) {
      expect(text).not.toContain(ALICE_TOKEN);
      expect(text).not.toContain(BOB_TOKEN);
      expect(text).not.toContain(ALICE_FP);
    }
  });

  it("D1 里也不落明文 token：只写指纹", async () => {
    const db = await seeded();
    await send(db, "/api/v1/profile", { token: NEW_TOKEN });
    const dump = JSON.stringify([...db.fingerprints.entries()], (key, value) => (
      typeof value === "bigint" ? String(value) : value
    ));
    expect(dump).not.toContain(NEW_TOKEN);
    expect(dump).toContain(NEW_FP);
  });
});

// ---------------------------------------------------------------------------------------------
// `has_password`（0026）：原先边缘恒不回这个键（D1 没有恢复码数据面），客户端
// `UserProfileScreen` 那枚「设过密码」标因此永远不亮。0026 之后它就是
// `identity_recovery_code` 里有没有这个人。
// ---------------------------------------------------------------------------------------------

class RecoveryCodeD1 extends FakeD1 {
  /** 设过恢复码的身份号集合；`identity_recovery_code` 里有没有他就看它。 */
  recoveryCodes = new Set();

  exec(sql, args) {
    if (sql.includes("FROM identity_recovery_code")) {
      this.calls.push({ sql, args });
      return { rows: this.recoveryCodes.has(String(args[0])) ? [{ present: 1 }] : [], changes: 0 };
    }
    return super.exec(sql, args);
  }
}

/** 与 `seeded()` 同一套种法，只是换成本类的实例。 */
async function seededWithRecoveryCode() {
  const db = new RecoveryCodeD1();
  db.fingerprints.set(ALICE_FP, { fingerprint: ALICE_FP, user_id: ALICE, kind: "token" });
  db.fingerprints.set(BOB_FP, { fingerprint: BOB_FP, user_id: BOB, kind: "token" });
  db.principals.set(ALICE, {
    user_id: ALICE, display_name: "Alice", created_at: "2026-12-01T00:00:00.000Z", last_seen_at: "",
  });
  db.principals.set(BOB, {
    user_id: BOB, display_name: "Bob", created_at: "2026-12-02T00:00:00.000Z", last_seen_at: "",
  });
  db.devices.set(ALICE, { model: "PKX110", codename: "aston" });
  db.devices.set(BOB, { model: "SM-F9710", codename: "q7q" });
  return db;
}

describe("profile-write / has_password（0026）", () => {
  it("设过恢复码的人：本人与别人都是 true；没设过只有本人带 false", async () => {
    const db = await seededWithRecoveryCode();

    // 还没设：本人 false，别人的档案干脆不带这个键（既有口径：别人的主页少这一项）。
    const mineBefore = await send(db, `/api/v1/user-profile?owner=${ALICE}`, { token: ALICE_TOKEN });
    expect(mineBefore.body.has_password).toBe(false);
    const theirsBefore = await send(db, `/api/v1/user-profile?owner=${ALICE}`, { token: BOB_TOKEN });
    expect(theirsBefore.body).not.toHaveProperty("has_password");

    // 设过之后：说的是真话 —— 本人和别人看到的都是 true。
    db.recoveryCodes.add(ALICE);
    const mine = await send(db, `/api/v1/user-profile?owner=${ALICE}`, { token: ALICE_TOKEN });
    expect(mine.body.has_password).toBe(true);
    const theirs = await send(db, `/api/v1/user-profile?owner=${ALICE}`, { token: BOB_TOKEN });
    expect(theirs.body.has_password).toBe(true);

    // 这一格只是「有没有一行」，指纹与凭据一个都不出现在回包里。
    for (const text of [mine.text, theirs.text]) {
      expect(text).not.toContain(ALICE_TOKEN);
      expect(text).not.toContain("code_fingerprint");
    }
  });

  it("0026 还没应用时退化成「没设过」，不让主页 503", async () => {
    class RecoveryTablePendingD1 extends RecoveryCodeD1 {
      exec(sql, args) {
        if (sql.includes("FROM identity_recovery_code")) {
          throw new Error("no such table: identity_recovery_code");
        }
        return super.exec(sql, args);
      }
    }
    const db = new RecoveryTablePendingD1();
    db.fingerprints.set(ALICE_FP, { fingerprint: ALICE_FP, user_id: ALICE, kind: "token" });
    db.principals.set(ALICE, {
      user_id: ALICE, display_name: "Alice", created_at: "2026-12-01T00:00:00.000Z", last_seen_at: "",
    });

    const mine = await send(db, `/api/v1/user-profile?owner=${ALICE}`, { token: ALICE_TOKEN });
    expect(mine.status).toBe(200);
    expect(mine.body.has_password).toBe(false);
  });
});
