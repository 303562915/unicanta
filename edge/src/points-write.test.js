import { readFileSync } from "node:fs";
// 兑换中心写侧（edge/src/points-write.js）的套件，与其余 edge 测试一样用 vitest（CI 跑 `npm test`）。
//
// FakeD1 和 comment-write.test.js / post-write.test.js 里那个同源，是「协议/状态机替身」，不是 SQLite
// 模拟器：它只证明 Worker 的分支、参数绑定与语句顺序，不证明真实 D1 的 SQL 语法、约束或并发。
// 后两件事由 `node:sqlite` 的一次性探针负责（见 session-tasks/edge-points-write.md）。
//
// 这个替身比同门前几个多做了两件事，因为兑换的语义就在这两处：
//   * 余额由账本求和现算（`points_ledger` 是唯一真相，没有余额列）；
//   * 领码是「挑一个 claimed_by 为空的行并写上名字」，第二次领自然换下一个 ——
//     断言「同一个码不会被第二个人拿到」靠的就是这一条。
import { describe, expect, it } from "vitest";

import { hmacFingerprint } from "./identity.js";
import { pointsWrite } from "./points-write.js";

const SECRET = "fixture-identity-hmac-secret-with-more-than-32-characters";
const TOKEN = "fixture-token-0123456789";
const OTHER_TOKEN = "fixture-token-other-987654321";
const SELLER_TOKEN = "fixture-token-seller-4444444";
const USER_ID = "10003";
const OTHER_ID = "10009";
const SELLER_ID = "10021";
const IP = "203.0.113.7";

const FINGERPRINT = await hmacFingerprint(SECRET, "token", TOKEN);
const OTHER_FINGERPRINT = await hmacFingerprint(SECRET, "token", OTHER_TOKEN);
const SELLER_FINGERPRINT = await hmacFingerprint(SECRET, "token", SELLER_TOKEN);

function utcMicros(ms) {
  const iso = new Date(ms).toISOString();
  return `${iso.slice(0, 19)}${iso.slice(19, 23)}000Z`;
}

class FakeD1 {
  constructor({ banned = false } = {}) {
    this.banned = banned;
    this.ledger = [];
    this.offers = new Map();
    this.codes = new Map();
    this.checkins = [];
    this.throttle = new Map();
    this.nextOfferId = 1;
    this.nextCodeId = 1;
  }

  /** 测试夹具：直接记一笔分，模拟签到 / 卖出 / 管理员发放。 */
  grant(userId, delta) {
    this.ledger.push({ user_id: userId, delta, reason: "fixture", ref: "", created_at: utcMicros(Date.now()) });
  }

  /** 测试夹具：挂一件商品并塞码。 */
  seedOffer({ title = "机场一个月", price = 100, codes = [], sellerId = SELLER_ID, seller = "卖家", active = 1 } = {}) {
    const id = this.nextOfferId++;
    this.offers.set(id, {
      id, title, detail: "", price, stock: codes.length, kind: "airport",
      deliverable: "", seller, seller_id: sellerId, active, sold: 0,
      created_at: utcMicros(Date.now()), updated_at: utcMicros(Date.now()),
    });
    for (const code of codes) {
      const codeId = this.nextCodeId++;
      this.codes.set(codeId, { id: codeId, offer_id: id, code, claimed_by: null, claimed_at: null });
    }
    return id;
  }

  balanceOf(userId) {
    return this.ledger.filter((row) => row.user_id === userId).reduce((sum, row) => sum + Number(row.delta), 0);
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
      const known = new Map([
        [FINGERPRINT, { user_id: USER_ID, display_name: "", kind: "token" }],
        [OTHER_FINGERPRINT, { user_id: OTHER_ID, display_name: "", kind: "token" }],
        [SELLER_FINGERPRINT, { user_id: SELLER_ID, display_name: "", kind: "token" }],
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
    // 钱包：余额 / 收支 / 单看余额
    if (sql.includes("AS earned") || sql.includes("AS spent")) {
      const userId = args[0];
      const rows = this.ledger.filter((row) => row.user_id === userId);
      return {
        rows: [{
          balance: rows.reduce((sum, row) => sum + Number(row.delta), 0),
          earned: rows.filter((row) => row.delta > 0).reduce((sum, row) => sum + row.delta, 0),
          spent: rows.filter((row) => row.delta < 0).reduce((sum, row) => sum - row.delta, 0),
        }],
        changes: 0,
      };
    }
    if (sql.includes("AS balance FROM points_ledger")) {
      return { rows: [{ balance: this.balanceOf(args[0]) }], changes: 0 };
    }
    if (sql.includes("INSERT INTO points_checkins")) {
      const [userId, day, points, createdAt] = args;
      const exists = this.checkins.some((entry) => entry.user_id === userId && entry.day === day);
      if (exists) return { rows: [], changes: 0 };
      this.checkins.push({ user_id: userId, day, points, created_at: createdAt });
      return { rows: [], changes: 1 };
    }
    if (sql.includes("FROM points_checkins WHERE user_id = ? AND day = ?")) {
      const [userId, day] = args;
      const row = this.checkins.find((entry) => entry.user_id === userId && entry.day === day);
      return { rows: row ? [{ points: row.points }] : [], changes: 0 };
    }
    if (sql.includes("SELECT day FROM points_checkins")) {
      const [userId, day] = args;
      const rows = this.checkins
        .filter((entry) => entry.user_id === userId && entry.day <= day)
        .map((entry) => ({ day: entry.day }))
        .sort((a, b) => (a.day < b.day ? 1 : -1));
      return { rows, changes: 0 };
    }
    if (sql.includes("INSERT INTO point_offers")) {
      const [title, detail, price, stock, kind, deliverable, seller, sellerId, createdAt, updatedAt] = args;
      const id = this.nextOfferId++;
      this.offers.set(id, {
        id, title, detail, price, stock, kind, deliverable, seller, seller_id: sellerId,
        active: 1, sold: 0, created_at: createdAt, updated_at: updatedAt,
      });
      return { rows: [{ id }], changes: 1 };
    }
    if (sql.includes("INSERT INTO point_offer_codes")) {
      const [offerId, json] = args;
      let changes = 0;
      for (const code of JSON.parse(json)) {
        const duplicate = [...this.codes.values()].some((row) => row.offer_id === Number(offerId) && row.code === code);
        if (duplicate) continue;
        const id = this.nextCodeId++;
        this.codes.set(id, { id, offer_id: Number(offerId), code, claimed_by: null, claimed_at: null });
        changes += 1;
      }
      return { rows: [], changes };
    }
    if (sql.includes("SET stock = (SELECT count(*)")) {
      const [offerId, updatedAt, id] = args;
      const offer = this.offers.get(Number(id));
      if (!offer) return { rows: [], changes: 0 };
      offer.stock = [...this.codes.values()].filter((row) => row.offer_id === Number(offerId)).length;
      offer.updated_at = updatedAt;
      return { rows: [], changes: 1 };
    }
    // 一件商品 + 「有没有码池」（`OFFER_ROW_SQL`）：`has_pool` 就是原函数那个 `select exists(...)`，
    // 有池取码、没池交 `deliverable`。
    if (sql.includes("FROM point_offers o") && sql.includes("WHERE o.id = ?")) {
      const offer = this.offers.get(Number(args[0]));
      if (!offer) return { rows: [], changes: 0 };
      const hasPool = [...this.codes.values()].some((row) => row.offer_id === offer.id) ? 1 : 0;
      return { rows: [{ ...offer, has_pool: hasPool }], changes: 0 };
    }
    if (sql.includes("FROM point_offers") && sql.includes("WHERE active = 1")) {
      const rows = [...this.offers.values()]
        .filter((offer) => offer.active === 1)
        .sort((left, right) => (left.price - right.price)
          || (left.created_at < right.created_at ? 1 : left.created_at > right.created_at ? -1 : 0)
          || (right.id - left.id))
        .map((offer) => ({ ...offer }));
      return { rows, changes: 0 };
    }
    if (sql.includes("UPDATE point_offer_codes") && sql.includes("SET claimed_by = ?")) {
      const [buyer, claimedAt, offerId] = args;
      const free = [...this.codes.values()]
        .filter((row) => row.offer_id === Number(offerId) && row.claimed_by === null)
        .sort((left, right) => left.id - right.id)[0];
      if (!free) return { rows: [], changes: 0 };
      free.claimed_by = buyer;
      free.claimed_at = claimedAt;
      return { rows: [{ id: free.id, code: free.code }], changes: 1 };
    }
    if (sql.includes("UPDATE point_offer_codes SET claimed_by = NULL")) {
      const [codeId, buyer] = args;
      const row = this.codes.get(Number(codeId));
      if (!row || row.claimed_by !== buyer) return { rows: [], changes: 0 };
      row.claimed_by = null;
      row.claimed_at = null;
      return { rows: [], changes: 1 };
    }
    // 签到那一笔：靠 ref 的唯一性（0020 的 `points_ledger_checkin_ref_idx`）挡住第二次
    if (sql.includes("INSERT INTO points_ledger") && sql.includes("ON CONFLICT DO NOTHING")) {
      const [userId, delta, ref, createdAt] = args;
      const duplicate = this.ledger.some((row) => row.reason === "check_in" && row.ref === ref);
      if (duplicate) return { rows: [], changes: 0 };
      this.ledger.push({ user_id: userId, delta: Number(delta), reason: "check_in", ref, created_at: createdAt });
      return { rows: [], changes: 1 };
    }
    if (sql.includes("INSERT INTO points_ledger") && sql.includes("FROM (SELECT 1 AS one)")) {
      const [userId, delta, ref, createdAt, guardUser, required] = args;
      if (this.balanceOf(guardUser) < Number(required)) return { rows: [], changes: 0 };
      this.ledger.push({ user_id: userId, delta: Number(delta), reason: "redeem", ref, created_at: createdAt });
      return { rows: [], changes: 1 };
    }
    if (sql.includes("INSERT INTO points_ledger")) {
      const [userId, delta, reason, ref, createdAt] = args;
      this.ledger.push({ user_id: userId, delta: Number(delta), reason, ref, created_at: createdAt });
      return { rows: [], changes: 1 };
    }
    if (sql.includes("SET stock = stock - 1")) {
      const [updatedAt, offerId] = args;
      const offer = this.offers.get(Number(offerId));
      if (!offer || offer.stock <= 0) return { rows: [], changes: 0 };
      offer.stock -= 1;
      offer.sold += 1;
      offer.updated_at = updatedAt;
      return { rows: [], changes: 1 };
    }
    // 交付式商品兑换半途失败时的补偿（`OFFER_STOCK_RESTORE_SQL`）。
    if (sql.includes("SET stock = stock + 1")) {
      const [updatedAt, offerId] = args;
      const offer = this.offers.get(Number(offerId));
      if (!offer) return { rows: [], changes: 0 };
      offer.stock += 1;
      offer.sold = Math.max(0, offer.sold - 1);
      offer.updated_at = updatedAt;
      return { rows: [], changes: 1 };
    }
    // 「我兑换过的」（`MY_ORDERS_SQL`）：码池行 + 商品标题/价格，与 `MY_CODES_SQL` 只差 `price`。
    if (sql.includes("FROM point_offer_codes c") && sql.includes("coalesce(o.price, 0) AS price")) {
      const buyer = args[0];
      const rows = [...this.codes.values()]
        .filter((row) => row.claimed_by === buyer)
        .sort((left, right) => (left.claimed_at < right.claimed_at ? 1 : -1) || (right.id - left.id))
        .map((row) => ({
          id: row.id,
          offer_id: row.offer_id,
          title: this.offers.get(row.offer_id)?.title ?? "",
          price: this.offers.get(row.offer_id)?.price ?? 0,
          code: row.code,
          taken_at: row.claimed_at ?? "",
        }));
      return { rows, changes: 0 };
    }
    if (sql.includes("FROM point_offer_codes c")) {
      const buyer = args[0];
      const rows = [...this.codes.values()]
        .filter((row) => row.claimed_by === buyer)
        .sort((left, right) => (left.claimed_at < right.claimed_at ? 1 : -1) || (right.id - left.id))
        .map((row) => ({
          id: row.id,
          offer_id: row.offer_id,
          title: this.offers.get(row.offer_id)?.title ?? "",
          code: row.code,
          claimed_at: row.claimed_at ?? "",
        }));
      return { rows, changes: 0 };
    }
    throw new Error(`FakeD1 没实现这条语句：${sql.replace(/\s+/g, " ").slice(0, 120)}`);
  }
}

function request(path, { body, token, ip = IP, contentType = "application/json", method = "POST" } = {}) {
  const headers = { "CF-Connecting-IP": ip };
  if (contentType) headers["Content-Type"] = contentType;
  if (token) headers.Authorization = `Bearer ${token}`;
  return new Request(`https://edge.test${path}`, {
    method,
    headers,
    body: method === "GET" || body === undefined ? undefined : JSON.stringify(body),
  });
}

async function send(db, path, options) {
  const response = await pointsWrite(request(path, options), { DB: db, IDENTITY_HMAC_SECRET: SECRET });
  const text = await response.text();
  let json = null;
  try { json = text.length ? JSON.parse(text) : null; } catch { /* 非 JSON */ }
  return { status: response.status, json, text };
}

const env = (db) => ({ DB: db, IDENTITY_HMAC_SECRET: SECRET });

describe("pointsWrite 分发", () => {
  it("未知路径与非 POST 都不接管", async () => {
    const db = new FakeD1();
    expect(await pointsWrite(request("/api/v1/not-a-route", { body: {} }), env(db))).toBeNull();
    expect(await pointsWrite(request("/api/v1/points-account", { method: "GET" }), env(db))).toBeNull();
    expect(await pointsWrite(request("/api/v1/point-offers", { method: "HEAD" }), env(db))).toBeNull();
  });

  it("PUT 回 405 并带 Allow", async () => {
    const db = new FakeD1();
    const response = await pointsWrite(request("/api/v1/point-offers", { method: "PUT", body: {} }), env(db));
    expect(response.status).toBe(405);
    expect(response.headers.get("Allow")).toBe("GET, POST");
  });

  it("缺 D1 / 缺身份密钥回 503", async () => {
    const db = new FakeD1();
    const noDb = await send(undefined, "/api/v1/point-offers", { body: {} });
    expect(noDb.status).toBe(503);
    const response = await pointsWrite(request("/api/v1/point-offers", { body: {} }), { DB: db });
    expect(response.status).toBe(503);
  });

  it("非 JSON 的 Content-Type 回 415，坏 JSON 回 400", async () => {
    const db = new FakeD1();
    const wrongType = await send(db, "/api/v1/point-offers", { body: {}, contentType: "text/plain" });
    expect(wrongType.status).toBe(415);
    const response = await pointsWrite(
      new Request("https://edge.test/api/v1/point-offers", {
        method: "POST",
        headers: { "Content-Type": "application/json" },
        body: "{not json",
      }),
      env(db),
    );
    expect(response.status).toBe(400);
    expect((await response.json()).error).toBe("invalid_json");
  });
});

describe("points-account", () => {
  it("认不出身份时答 200 + 全零（不是 401）", async () => {
    const db = new FakeD1();
    const result = await send(db, "/api/v1/points-account", { body: { p_owner: "" } });
    expect(result.status).toBe(200);
    expect(result.json.balance).toBe(0);
    expect(result.json.owner).toBe("");
    expect(result.json.checked_in_today).toBe(false);
    expect(result.json.reward).toBe(10);
  });

  it("余额来自账本求和，earned/spent 按正负分开算", async () => {
    const db = new FakeD1();
    db.grant(USER_ID, 300);
    db.grant(USER_ID, -120);
    const result = await send(db, "/api/v1/points-account", { body: { p_owner: "", p_token: TOKEN } });
    expect(result.status).toBe(200);
    expect(result.json.owner).toBe(USER_ID);
    expect(result.json.balance).toBe(180);
    expect(result.json.earned).toBe(300);
    expect(result.json.spent).toBe(120);
  });

  it("连签从今天往回数，断一天就停", async () => {
    const db = new FakeD1();
    const today = new Date(Date.now() + 8 * 60 * 60 * 1000).toISOString().slice(0, 10);
    const yesterday = new Date(Date.parse(`${today}T00:00:00Z`) - 86400000).toISOString().slice(0, 10);
    const longAgo = new Date(Date.parse(`${today}T00:00:00Z`) - 3 * 86400000).toISOString().slice(0, 10);
    db.checkins.push({ user_id: USER_ID, day: today, points: 10 });
    db.checkins.push({ user_id: USER_ID, day: yesterday, points: 10 });
    db.checkins.push({ user_id: USER_ID, day: longAgo, points: 10 });
    const result = await send(db, "/api/v1/points-account", { body: { p_token: TOKEN } });
    expect(result.json.checked_in_today).toBe(true);
    expect(result.json.streak).toBe(2);
    expect(result.json.today_points).toBe(10);
    expect(result.json.day).toBe(today);
  });
});

describe("point-offers 货架", () => {
  it("按价格升序、只出在架的，布尔是 JSON 布尔", async () => {
    const db = new FakeD1();
    db.seedOffer({ title: "贵的", price: 900, codes: ["c1"] });
    db.seedOffer({ title: "便宜的", price: 50, codes: ["c2", "c3"] });
    db.seedOffer({ title: "下架的", price: 10, codes: ["c4"], active: 0 });
    const result = await send(db, "/api/v1/point-offers", { body: { p_owner: "" } });
    expect(result.status).toBe(200);
    expect(result.json.balance).toBe(0);
    expect(result.json.offers.map((offer) => offer.title)).toEqual(["便宜的", "贵的"]);
    expect(result.json.offers[0].active).toBe(true);
    expect(result.json.offers[0].sold_out).toBe(false);
    expect(result.json.offers[0].mine).toBe(false);
  });

  it("库存 0 的仍在架上但 sold_out=true；自己的挂件 mine=true", async () => {
    const db = new FakeD1();
    db.seedOffer({ title: "卖完的", price: 100, codes: [] });
    db.seedOffer({ title: "我挂的", price: 200, codes: ["x"], sellerId: USER_ID });
    const result = await send(db, "/api/v1/point-offers", { body: { p_token: TOKEN } });
    const soldOut = result.json.offers.find((offer) => offer.title === "卖完的");
    const mine = result.json.offers.find((offer) => offer.title === "我挂的");
    expect(soldOut.sold_out).toBe(true);
    expect(soldOut.active).toBe(true);
    expect(mine.mine).toBe(true);
    // 交付内容永远不出现在列表里
    expect(JSON.stringify(result.json)).not.toContain("\"code\"");
  });
});

describe("point-offers/publish", () => {
  const body = (overrides = {}) => ({
    p_title: "机场一个月",
    p_detail: "白嫖别来",
    p_price: 120,
    p_codes: "AAA\nBBB\nAAA\nCCC",
    p_kind: "airport",
    p_owner: "卖家署名",
    ...overrides,
  });

  it("正常上架：去重后的条数就是库存", async () => {
    const db = new FakeD1();
    const result = await send(db, "/api/v1/point-offers/publish", { body: body(), token: TOKEN });
    expect(result.status).toBe(200);
    expect(result.json.codes).toBe(3);
    const offer = db.offers.get(result.json.id);
    expect(offer.stock).toBe(3);
    expect(offer.seller).toBe("卖家署名");
    expect(offer.seller_id).toBe(USER_ID);
    expect([...db.codes.values()].filter((row) => row.offer_id === result.json.id).map((row) => row.code))
      .toEqual(["AAA", "BBB", "CCC"]);
  });

  it("逗号与空白都当分隔符，价格夹在 1–5000", async () => {
    const db = new FakeD1();
    const cheap = await send(db, "/api/v1/point-offers/publish", {
      body: body({ p_codes: "a,b , c", p_price: 0 }), token: TOKEN,
    });
    expect(db.offers.get(cheap.json.id).price).toBe(1);
    const costly = await send(db, "/api/v1/point-offers/publish", {
      body: body({ p_codes: "d", p_price: 999999 }), token: TOKEN,
    });
    expect(db.offers.get(costly.json.id).price).toBe(5000);
  });

  it("认不出身份回 401（带 message）", async () => {
    const db = new FakeD1();
    const result = await send(db, "/api/v1/point-offers/publish", { body: body() });
    expect(result.status).toBe(401);
    expect(result.json.error).toBe("identity_required");
    expect(result.json.message).toBe("没认出身份，登录一下再来");
  });

  it("身份也可以放在 body 的 p_token 里（客户端现在就是这么发的）", async () => {
    const db = new FakeD1();
    const result = await send(db, "/api/v1/point-offers/publish", { body: body({ p_token: TOKEN }) });
    expect(result.status).toBe(200);
    expect(db.offers.get(result.json.id).seller_id).toBe(USER_ID);
  });

  it("一条码都没有 → 400 + 人话（照原函数的 raise）", async () => {
    const db = new FakeD1();
    const result = await send(db, "/api/v1/point-offers/publish", {
      body: body({ p_codes: " , ,\n\t " }), token: TOKEN,
    });
    expect(result.status).toBe(400);
    expect(result.json.error).toBe("no_codes");
    expect(result.json.message).toContain("没解析出可兑换的码");
    expect(db.offers.size).toBe(0);
  });

  it("标题空回 JSON null（照原函数）", async () => {
    const db = new FakeD1();
    const result = await send(db, "/api/v1/point-offers/publish", { body: body({ p_title: "  " }), token: TOKEN });
    expect(result.status).toBe(200);
    expect(result.text).toBe("null");
  });

  it("字段类型不对 → 400 invalid_body + field", async () => {
    const db = new FakeD1();
    const result = await send(db, "/api/v1/point-offers/publish", {
      body: body({ p_price: "abc" }), token: TOKEN,
    });
    expect(result.status).toBe(400);
    expect(result.json.error).toBe("invalid_body");
    expect(result.json.field).toBe("price");
  });

  it("超过 6 次 / 分钟 → 429", async () => {
    const db = new FakeD1();
    for (let index = 0; index < 6; index += 1) {
      const ok = await send(db, "/api/v1/point-offers/publish", { body: body({ p_codes: `c${index}` }), token: TOKEN });
      expect(ok.status).toBe(200);
    }
    const limited = await send(db, "/api/v1/point-offers/publish", { body: body({ p_codes: "zz" }), token: TOKEN });
    expect(limited.status).toBe(429);
    expect(limited.json.error).toBe("rate_limited");
    expect(limited.json.retryAfter).toBeGreaterThan(0);
  });

  it("被封的身份回 403", async () => {
    const db = new FakeD1({ banned: true });
    const result = await send(db, "/api/v1/point-offers/publish", { body: body(), token: TOKEN });
    expect(result.status).toBe(403);
    expect(result.json.error).toBe("banned");
  });
});

describe("兑换的记账顺序（不能凭空造分）", () => {
  // 这里**故意读源码**而不是跑并发：要复现的场景是「卖家已 +price，随后扣库存失败」，
  // 而失败路径只退买家、没人收卖家那笔 → 账本平白多出 price 分。构造这个竞态需要让
  // `UPDATE point_offers SET stock = stock - 1` 在卖家记账之后返回 changes=0，
  // 替身上没有这个钩子，造出来的绿也是假的。所以改为把**顺序**本身钉住。
  it("先扣库存、再给卖家记账", async () => {
    const source = readFileSync(new URL("./points-write.js", import.meta.url), "utf8");
    const stockAt = source.indexOf("OFFER_STOCK_SQL).bind(claimedAt");
    const creditAt = source.indexOf("LEDGER_CREDIT_SQL)\n        .bind(sellerId");
    expect(stockAt).toBeGreaterThan(-1);
    expect(creditAt).toBeGreaterThan(-1);
    expect(stockAt).toBeLessThan(creditAt);
  });
});
describe("point-offers/redeem", () => {
  it("认不出身份回 401（照骨架，不是 200）", async () => {
    const db = new FakeD1();
    const id = db.seedOffer({ codes: ["A"] });
    const result = await send(db, "/api/v1/point-offers/redeem", { body: { p_offer_id: id } });
    expect(result.status).toBe(401);
  });

  it("缺 p_offer_id / 类型不对 → 400", async () => {
    const db = new FakeD1();
    const missing = await send(db, "/api/v1/point-offers/redeem", { body: { p_owner: "" }, token: TOKEN });
    expect(missing.status).toBe(400);
    expect(missing.json.field).toBe("offerId");
  });

  it("余额为 0 → 200 {ok:false} 且码没被取走", async () => {
    const db = new FakeD1();
    const id = db.seedOffer({ codes: ["A", "B"] });
    const result = await send(db, "/api/v1/point-offers/redeem", { body: { p_offer_id: id }, token: TOKEN });
    expect(result.status).toBe(200);
    expect(result.json.ok).toBe(false);
    expect(result.json.error).toContain("积分不够");
    expect([...db.codes.values()].every((row) => row.claimed_by === null)).toBe(true);
    expect(db.balanceOf(USER_ID)).toBe(0);
  });

  it("库存 0 → 卖完了", async () => {
    const db = new FakeD1();
    const id = db.seedOffer({ codes: [] });
    db.grant(USER_ID, 500);
    const result = await send(db, "/api/v1/point-offers/redeem", { body: { p_offer_id: id }, token: TOKEN });
    expect(result.json.ok).toBe(false);
    expect(result.json.error).toBe("卖完了");
  });

  it("有库存但码池空 → 码已经发完了，分不动", async () => {
    const db = new FakeD1();
    const id = db.seedOffer({ codes: [] });
    db.offers.get(id).stock = 3;
    db.grant(USER_ID, 500);
    const result = await send(db, "/api/v1/point-offers/redeem", { body: { p_offer_id: id }, token: TOKEN });
    expect(result.json.ok).toBe(false);
    expect(result.json.error).toBe("码已经发完了");
    expect(db.balanceOf(USER_ID)).toBe(500);
  });

  it("自己挂的不能兑；下架的不在；不存在的也拒", async () => {
    const db = new FakeD1();
    const mine = db.seedOffer({ codes: ["A"], sellerId: USER_ID });
    db.grant(USER_ID, 500);
    expect((await send(db, "/api/v1/point-offers/redeem", { body: { p_offer_id: mine }, token: TOKEN })).json.error)
      .toBe("自己挂的东西不用兑");
    const off = db.seedOffer({ codes: ["B"], active: 0 });
    expect((await send(db, "/api/v1/point-offers/redeem", { body: { p_offer_id: off }, token: TOKEN })).json.error)
      .toBe("这件商品已经下架");
    expect((await send(db, "/api/v1/point-offers/redeem", { body: { p_offer_id: 9999 }, token: TOKEN })).json.error)
      .toBe("这件商品不在了");
  });

  it("兑换成功：拿到码、扣分、卖家全额到账、库存减一、我的码里有它", async () => {
    const db = new FakeD1();
    const id = db.seedOffer({ title: "机场一个月", price: 100, codes: ["AAA", "BBB"] });
    db.grant(USER_ID, 250);
    const result = await send(db, "/api/v1/point-offers/redeem", { body: { p_offer_id: id }, token: TOKEN });
    expect(result.status).toBe(200);
    expect(result.json.ok).toBe(true);
    expect(result.json.code).toBe("AAA");
    expect(result.json.deliverable).toBe("AAA");
    expect(result.json.title).toBe("机场一个月");
    expect(result.json.price).toBe(100);
    expect(result.json.balance).toBe(150);
    expect(db.balanceOf(SELLER_ID)).toBe(100);
    expect(db.offers.get(id).stock).toBe(1);
    expect(db.offers.get(id).sold).toBe(1);

    const mine = await send(db, "/api/v1/point-my-codes", { body: { p_token: TOKEN } });
    expect(Array.isArray(mine.json)).toBe(true);
    expect(mine.json).toHaveLength(1);
    expect(mine.json[0].code).toBe("AAA");
    expect(mine.json[0].title).toBe("机场一个月");
    expect(mine.json[0].taken_at).toMatch(/^\d{4}-\d{2}-\d{2}T/);
  });

  it("同一个人可以再兑一次（原函数没有每人限领），拿到的不是同一个码", async () => {
    const db = new FakeD1();
    const id = db.seedOffer({ price: 100, codes: ["AAA", "BBB"] });
    db.grant(USER_ID, 500);
    const first = await send(db, "/api/v1/point-offers/redeem", { body: { p_offer_id: id }, token: TOKEN });
    const second = await send(db, "/api/v1/point-offers/redeem", { body: { p_offer_id: id }, token: TOKEN });
    expect(first.json.ok).toBe(true);
    expect(second.json.ok).toBe(true);
    expect(second.json.code).not.toBe(first.json.code);
    expect(db.balanceOf(USER_ID)).toBe(300);
    const third = await send(db, "/api/v1/point-offers/redeem", { body: { p_offer_id: id }, token: TOKEN });
    expect(third.json.error).toBe("卖完了");
  });

  it("兑换成功后码不再被第二个人拿到", async () => {
    const db = new FakeD1();
    const id = db.seedOffer({ price: 100, codes: ["ONLY"] });
    db.grant(USER_ID, 100);
    db.grant(OTHER_ID, 100);
    const first = await send(db, "/api/v1/point-offers/redeem", { body: { p_offer_id: id }, token: TOKEN });
    expect(first.json.code).toBe("ONLY");
    const second = await send(db, "/api/v1/point-offers/redeem", { body: { p_offer_id: id }, token: OTHER_TOKEN });
    expect(second.json.ok).toBe(false);
    expect(second.json.error).toBe("卖完了");
    // 第二个人的分一分没动
    expect(db.balanceOf(OTHER_ID)).toBe(100);
  });

  it("超过 30 次 / 分钟 → 429", async () => {
    const db = new FakeD1();
    const id = db.seedOffer({ price: 1, codes: [] });
    let limited = null;
    for (let index = 0; index < 31; index += 1) {
      const result = await send(db, "/api/v1/point-offers/redeem", { body: { p_offer_id: id }, token: TOKEN });
      if (result.status === 429) { limited = result; break; }
    }
    expect(limited?.json.error).toBe("rate_limited");
  });
});

describe("points-check-in", () => {
  const dayOf = (ms) => new Date(ms + 8 * 60 * 60 * 1000).toISOString().slice(0, 10);

  it("正常签到 +10，回包说清「今天签过了」", async () => {
    const db = new FakeD1();
    const result = await send(db, "/api/v1/points-check-in", { body: { p_token: TOKEN } });
    expect(result.status).toBe(200);
    expect(result.json.awarded).toBe(10);
    expect(result.json.balance).toBe(10);
    expect(result.json.already).toBe(false);
    expect(result.json.checked_in_today).toBe(true);
    expect(result.json.reward).toBe(10);
    expect(result.json.day).toBe(dayOf(Date.now()));
    expect(result.json.streak).toBe(1);
    expect(result.json.today_points).toBe(10);
    expect(db.balanceOf(USER_ID)).toBe(10);
    expect(db.ledger.filter((row) => row.reason === "check_in")).toHaveLength(1);
    expect(db.checkins).toHaveLength(1);
  });

  it("同一天再签不加分，但回包仍说清状态（already=true / awarded=0）", async () => {
    const db = new FakeD1();
    await send(db, "/api/v1/points-check-in", { body: { p_token: TOKEN } });
    const again = await send(db, "/api/v1/points-check-in", { body: { p_token: TOKEN } });
    expect(again.status).toBe(200);
    expect(again.json.awarded).toBe(0);
    expect(again.json.already).toBe(true);
    expect(again.json.checked_in_today).toBe(true);
    expect(again.json.balance).toBe(10);
    expect(again.json.today_points).toBe(10);
    expect(db.balanceOf(USER_ID)).toBe(10);
    expect(db.ledger.filter((row) => row.reason === "check_in")).toHaveLength(1);
  });

  it("换日之后能再签一次，连签变成 2", async () => {
    const db = new FakeD1();
    const today = dayOf(Date.now());
    const yesterday = new Date(Date.parse(`${today}T00:00:00Z`) - 86400000).toISOString().slice(0, 10);
    // 昨天的记录：签到表一行 + 账本一行（ref 里带日期，所以今天这个键是新的）
    db.checkins.push({ user_id: USER_ID, day: yesterday, points: 10, created_at: utcMicros(Date.now() - 86400000) });
    db.ledger.push({
      user_id: USER_ID, delta: 10, reason: "check_in",
      ref: `checkin:${USER_ID}:${yesterday}`, created_at: utcMicros(Date.now() - 86400000),
    });

    const result = await send(db, "/api/v1/points-check-in", { body: { p_token: TOKEN } });
    expect(result.json.awarded).toBe(10);
    expect(result.json.balance).toBe(20);
    expect(result.json.streak).toBe(2);
    expect(db.ledger.filter((row) => row.reason === "check_in")).toHaveLength(2);
  });

  it("签到表有行、账本没有（崩在两条之间）：下一次调用自己补发且只补一次", async () => {
    const db = new FakeD1();
    const today = dayOf(Date.now());
    db.checkins.push({ user_id: USER_ID, day: today, points: 10, created_at: utcMicros(Date.now()) });

    const first = await send(db, "/api/v1/points-check-in", { body: { p_token: TOKEN } });
    // 账本是真相：那一行不在，就说明这 10 分没发出去，于是补发
    expect(first.json.awarded).toBe(10);
    expect(db.balanceOf(USER_ID)).toBe(10);

    const second = await send(db, "/api/v1/points-check-in", { body: { p_token: TOKEN } });
    expect(second.json.awarded).toBe(0);
    expect(db.balanceOf(USER_ID)).toBe(10);
    expect(db.ledger.filter((row) => row.reason === "check_in")).toHaveLength(1);
  });

  it("认不出身份 → 401", async () => {
    const db = new FakeD1();
    const result = await send(db, "/api/v1/points-check-in", { body: {} });
    expect(result.status).toBe(401);
    expect(result.json.error).toBe("identity_required");
    expect(db.ledger).toHaveLength(0);
  });

  it("超过 6 次 / 分钟 → 429", async () => {
    const db = new FakeD1();
    for (let index = 0; index < 6; index += 1) {
      const ok = await send(db, "/api/v1/points-check-in", { body: { p_token: TOKEN } });
      expect(ok.status).toBe(200);
    }
    const limited = await send(db, "/api/v1/points-check-in", { body: { p_token: TOKEN } });
    expect(limited.status).toBe(429);
    expect(limited.json.retryAfter).toBeGreaterThan(0);
    // 被限速的这几发一分都没加
    expect(db.balanceOf(USER_ID)).toBe(10);
  });
});

describe("point-my-codes", () => {
  it("认不出身份回空数组（顶层是数组，不是对象）", async () => {
    const db = new FakeD1();
    const result = await send(db, "/api/v1/point-my-codes", { body: {} });
    expect(result.status).toBe(200);
    expect(result.text).toBe("[]");
  });

  it("只出自己取走的码，最近的在前", async () => {
    const db = new FakeD1();
    const id = db.seedOffer({ price: 10, codes: ["A1", "A2"] });
    db.grant(USER_ID, 20);
    await send(db, "/api/v1/point-offers/redeem", { body: { p_offer_id: id }, token: TOKEN });
    await send(db, "/api/v1/point-offers/redeem", { body: { p_offer_id: id }, token: TOKEN });
    const mine = await send(db, "/api/v1/point-my-codes", { body: { p_token: TOKEN } });
    expect(mine.json.map((row) => row.code).sort()).toEqual(["A1", "A2"]);
    const others = await send(db, "/api/v1/point-my-codes", { body: { p_token: OTHER_TOKEN } });
    expect(others.json).toEqual([]);
  });
});

// 「我的订单」是这一轮新长的：D1 没有 `point_orders` 表，它从码池那一侧投影出来
// （`claimed_by = 我` 联 `point_offers` 取标题与价格）。客户端「我的兑换」那一栏读的就是它。
describe("point-my-orders", () => {
  it("认不出身份回空数组（顶层是数组，不是对象）", async () => {
    const db = new FakeD1();
    const result = await send(db, "/api/v1/point-my-orders", { body: {} });
    expect(result.status).toBe(200);
    expect(result.text).toBe("[]");
  });

  it("只出自己换到的：id / offer_id / title / code / taken_at / price，最近的在前", async () => {
    const db = new FakeD1();
    const first = db.seedOffer({ title: "机场一个月", price: 100, codes: ["AAA"] });
    const second = db.seedOffer({ title: "邀请码", price: 30, codes: ["BBB"] });
    db.grant(USER_ID, 200);
    await send(db, "/api/v1/point-offers/redeem", { body: { p_offer_id: first }, token: TOKEN });
    await send(db, "/api/v1/point-offers/redeem", { body: { p_offer_id: second }, token: TOKEN });

    const mine = await send(db, "/api/v1/point-my-orders", { body: { p_token: TOKEN } });
    expect(mine.status).toBe(200);
    // 同一毫秒成交时按码行 id 倒序 → 后换的那件在前
    expect(mine.json.map((row) => row.title)).toEqual(["邀请码", "机场一个月"]);
    expect(mine.json[0]).toMatchObject({ offer_id: second, title: "邀请码", code: "BBB", price: 30 });
    expect(mine.json[0].id).toBeGreaterThan(0);
    expect(mine.json[0].taken_at).toMatch(/^\d{4}-\d{2}-\d{2}T/);

    // 别人的订单不在里面
    const others = await send(db, "/api/v1/point-my-orders", { body: { p_token: OTHER_TOKEN } });
    expect(others.json).toEqual([]);
  });

  it("兑换失败（分不够）不产生订单行", async () => {
    const db = new FakeD1();
    const id = db.seedOffer({ price: 100, codes: ["AAA"] });
    const denied = await send(db, "/api/v1/point-offers/redeem", { body: { p_offer_id: id }, token: TOKEN });
    expect(denied.json.ok).toBe(false);
    const mine = await send(db, "/api/v1/point-my-orders", { body: { p_token: TOKEN } });
    expect(mine.json).toEqual([]);
  });
});

// 没有码池的商品（原函数 `point_offer_publish` / `redeem` 的 `has_pool = false` 那一支）：
// 客户端 `OfferComposerDialog` 走的就是这一支（一段交付内容 + 有几份）。本轮之前这里只顶得了
// `point_offer_publish_codes`，非码池商品只能落回 402 的那条 RPC。
describe("没有码池的商品（交付内容 + 库存）", () => {
  const body = (overrides = {}) => ({
    p_title: "一段订阅链接",
    p_detail: "",
    p_price: 60,
    p_stock: 2,
    p_kind: "airport",
    p_deliverable: "vless://fixture",
    p_owner: "署名",
    ...overrides,
  });

  it("上架：p_stock / p_deliverable 都吃，库存就是 p_stock，不往码池写东西", async () => {
    const db = new FakeD1();
    const result = await send(db, "/api/v1/point-offers/publish", { body: body(), token: TOKEN });
    expect(result.status).toBe(200);
    expect(result.json.stock).toBe(2);
    expect(result.json.codes).toBe(0);
    const offer = db.offers.get(result.json.id);
    expect(offer.stock).toBe(2);
    expect(offer.deliverable).toBe("vless://fixture");
    expect(offer.seller).toBe("署名");
    expect(offer.seller_id).toBe(USER_ID);
    expect([...db.codes.values()].filter((row) => row.offer_id === result.json.id)).toHaveLength(0);
  });

  it("库存夹在 0–999（照 private.point_stock_max）", async () => {
    const db = new FakeD1();
    const zero = await send(db, "/api/v1/point-offers/publish", { body: body({ p_stock: -5 }), token: TOKEN });
    expect(db.offers.get(zero.json.id).stock).toBe(0);
    const huge = await send(db, "/api/v1/point-offers/publish", { body: body({ p_stock: 100000 }), token: TOKEN });
    expect(db.offers.get(huge.json.id).stock).toBe(999);
  });

  it("既没码也没交付内容 → 400 no_codes，不留空架位", async () => {
    const db = new FakeD1();
    const result = await send(db, "/api/v1/point-offers/publish", {
      body: body({ p_deliverable: "   " }), token: TOKEN,
    });
    expect(result.status).toBe(400);
    expect(result.json.error).toBe("no_codes");
    expect(db.offers.size).toBe(0);
  });

  it("兑换：交出 deliverable、扣分、卖家全额到账、库存减一", async () => {
    const db = new FakeD1();
    const id = db.seedOffer({ title: "一段订阅", price: 60, codes: [] });
    db.offers.get(id).deliverable = "vless://fixture";
    db.offers.get(id).stock = 2;
    db.grant(USER_ID, 100);

    const result = await send(db, "/api/v1/point-offers/redeem", { body: { p_offer_id: id }, token: TOKEN });
    expect(result.status).toBe(200);
    expect(result.json.ok).toBe(true);
    expect(result.json.code).toBe("vless://fixture");
    expect(result.json.deliverable).toBe("vless://fixture");
    expect(result.json.title).toBe("一段订阅");
    expect(result.json.balance).toBe(40);
    expect(db.balanceOf(SELLER_ID)).toBe(60);
    expect(db.offers.get(id).stock).toBe(1);
    expect(db.offers.get(id).sold).toBe(1);
    // 没有码行可记：这一支的成交只在账本里（ref 按 offer 走）
    expect([...db.codes.values()].filter((row) => row.offer_id === id)).toHaveLength(0);
    const debit = db.ledger.find((row) => row.reason === "redeem" && row.user_id === USER_ID);
    expect(debit.ref.startsWith(`offer:${id}:`)).toBe(true);
  });

  it("一份库存换一份交付内容：卖完之后「卖完了」，第二个人的分不动", async () => {
    const db = new FakeD1();
    const id = db.seedOffer({ price: 60, codes: [] });
    db.offers.get(id).deliverable = "vless://fixture";
    db.offers.get(id).stock = 1;
    db.grant(USER_ID, 100);
    db.grant(OTHER_ID, 100);

    const first = await send(db, "/api/v1/point-offers/redeem", { body: { p_offer_id: id }, token: TOKEN });
    expect(first.json.ok).toBe(true);
    const second = await send(db, "/api/v1/point-offers/redeem", { body: { p_offer_id: id }, token: OTHER_TOKEN });
    expect(second.json.ok).toBe(false);
    expect(second.json.error).toBe("卖完了");
    // 第二个人的分一分没动，库存也没被扣成 -1
    expect(db.balanceOf(OTHER_ID)).toBe(100);
    expect(db.offers.get(id).stock).toBe(0);
  });

  it("分不够时库存不动（先算余额再占库存）", async () => {
    const db = new FakeD1();
    const id = db.seedOffer({ price: 60, codes: [] });
    db.offers.get(id).deliverable = "vless://fixture";
    db.offers.get(id).stock = 2;
    db.grant(USER_ID, 10);

    const poor = await send(db, "/api/v1/point-offers/redeem", { body: { p_offer_id: id }, token: TOKEN });
    expect(poor.json.ok).toBe(false);
    expect(poor.json.error).toContain("积分不够");
    expect(db.offers.get(id).stock).toBe(2);
    expect(db.balanceOf(USER_ID)).toBe(10);
  });

  it("有码池的商品仍走码池（deliverable 是空的，交付的是码）", async () => {
    const db = new FakeD1();
    const id = db.seedOffer({ price: 10, codes: ["POOL-1"] });
    db.grant(USER_ID, 10);
    const result = await send(db, "/api/v1/point-offers/redeem", { body: { p_offer_id: id }, token: TOKEN });
    expect(result.json.ok).toBe(true);
    expect(result.json.code).toBe("POOL-1");
  });
});
