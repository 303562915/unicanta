import { describe, expect, it } from "vitest";
import { haokaWeb, haokaWebWatch, notifyHaokaWebWatchers } from "./haoka-web.js";

function fakeDb() {
  const state = {
    meta: { generation: 1, complete: 1, last_success_at: "2026-12-30T00:00:00.000Z" },
    snapshot: {
      products_json: JSON.stringify([{
        id: "m1",
        name: "测试号卡",
        isp: "联通",
        image: "https://example.test/m1.jpg",
        commissionAmount: 5,
        commissionText: "¥5.00(次月返)",
        commissionType: "次月返",
        maxMoney: 0,
        tags: "低月租,可选号",
        age1: 18,
        age2: 30,
        area: "全国",
        disableArea: "新疆",
        category: "mobile",
      }, {
        id: "m2",
        name: "高佣号卡",
        isp: "移动",
        commissionAmount: 100,
        commissionText: "¥100.00(次月返)",
        commissionType: "次月返",
        maxMoney: 200,
        category: "mobile",
      }]),
      categories_json: JSON.stringify({ mobile: ["m1", "m2"], broadband: [] }),
      updated_at: "2026-12-30T00:00:00.000Z",
    },
    recent: {
      new_products_json: JSON.stringify([{ id: "m1", name: "测试号卡", category: "mobile", createdAt: "2026-12-30 00:00:00" }]),
      updated_at: "2026-12-30T00:00:00.000Z",
    },
    events: [],
    subs: new Map(),
    cats: new Map(),
  };
  const key = (email, category) => `${email}:${category}`;
  return {
    state,
    async batch(statements) { for (const statement of statements) await statement.run(); },
    prepare(sql) {
      let args = [];
      const stmt = {
        bind(...values) { args = values; return stmt; },
        async first() {
          if (sql.includes("FROM haoka_catalog_snapshot")) return state.snapshot ? { ...state.snapshot } : null;
          if (sql.includes("FROM haoka_private_recent")) return state.recent ? { ...state.recent } : null;
          if (sql.includes("FROM haoka_catalog_meta") && sql.includes("last_success_at")) return { ...state.meta };
          if (sql.includes("FROM haoka_catalog_meta")) return { generation: state.meta.generation, complete: state.meta.complete };
          if (sql.includes("SELECT last_event_id FROM haoka_web_watch_subscriptions")) {
            const row = state.subs.get(args[0]);
            return row ? { ...row } : null;
          }
          return null;
        },
        async all() {
          if (sql.includes("FROM haoka_catalog_events ev")) {
            const last = Number(args[0] || 0);
            const email = args[1];
            const rows = state.events.filter((event) => {
              if (event.id <= last) return false;
              const watch = state.cats.get(key(email, event.category))
                || state.cats.get(key(email, `${event.category}_${event.kind}`));
              return watch && event.generation > watch.baseline_generation;
            });
            return { results: rows.map((event) => ({ ...event })) };
          }
          if (sql.includes("FROM haoka_catalog_events")) {
            return { results: [...state.events].sort((a, b) => b.id - a.id).slice(0, Number(args[0] || 100)).map((event) => ({ ...event })) };
          }
          if (sql.includes("SELECT category FROM haoka_web_watch_categories")) {
            return {
              results: [...state.cats.entries()]
                .filter(([k]) => k.startsWith(`${args[0]}:`))
                .map(([, value]) => ({ category: value.category })),
            };
          }
          if (sql.includes("FROM haoka_web_watch_subscriptions WHERE email_notify = 1")) {
            return { results: [...state.subs.entries()].map(([email, row]) => ({ email, ...row })) };
          }
          return { results: [] };
        },
        async run() {
          if (sql.includes("INSERT INTO haoka_web_watch_categories")) {
            const k = key(args[0], args[1]);
            if (!state.cats.has(k)) state.cats.set(k, { category: args[1], baseline_generation: Number(args[2]) });
            return { success: true };
          }
          if (sql.includes("DELETE FROM haoka_web_watch_categories")) {
            if (args.length === 1) {
              for (const k of [...state.cats.keys()]) if (k.startsWith(`${args[0]}:`)) state.cats.delete(k);
            } else {
              state.cats.delete(key(args[0], args[1]));
            }
            return { success: true };
          }
          if (sql.includes("UPDATE haoka_web_watch_subscriptions SET email_notify")) {
            const row = state.subs.get(args[1]);
            if (row) row.email_notify = 1;
            return { success: true };
          }
          if (sql.includes("INSERT INTO haoka_web_watch_subscriptions")) {
            state.subs.set(args[0], { email_notify: 1, last_event_id: 0, created_at: args[1], updated_at: args[2] });
            return { success: true };
          }
          if (sql.includes("DELETE FROM haoka_web_watch_subscriptions")) {
            state.subs.delete(args[0]);
            return { success: true };
          }
          if (sql.includes("UPDATE haoka_web_watch_subscriptions SET last_event_id")) {
            const row = state.subs.get(args[2]);
            if (row && Number(row.last_event_id) === Number(args[3])) row.last_event_id = Number(args[0]);
            return { success: true };
          }
          return { success: true };
        },
      };
      return stmt;
    },
  };
}

const env = (db) => ({ DB: db, IDENTITY_HMAC_SECRET: "test-secret", FOXMAIL_USER: "u", FOXMAIL_AUTH_CODE: "a" });
const req = (url, method = "GET", body) => new Request(`https://edge.test${url}`, {
  method,
  headers: { "Content-Type": "application/json" },
  body: body ? JSON.stringify(body) : undefined,
});

describe("haoka standalone web", () => {
  it("hides commission for visitors and returns agent commission for the agent email", async () => {
    const db = fakeDb();
    const visitorResponse = await haokaWeb(req("/api/v1/haoka-web"), env(db));
    const visitor = await visitorResponse.json();
    expect(visitorResponse.status).toBe(200);
    expect(visitor.products[0]).toMatchObject({ id: "m1", commissionAmount: 0, commissionText: "", commissionType: "" });
    expect(visitor.products[1]).toMatchObject({ id: "m2", commissionAmount: 0, commissionText: "", maxMoney: 0 });
    expect(visitor.recentNew[0]).toMatchObject({ id: "m1", commissionAmount: 0, commissionText: "" });

    const agentResponse = await haokaWeb(req("/api/v1/haoka-web?email=123456%40qq.com"), env(db));
    const agent = await agentResponse.json();
    expect(agentResponse.status).toBe(200);
    expect(agent.products[0]).toMatchObject({
      id: "m1",
      commissionAmount: 5,
      commissionText: "¥5.00(次月返)",
      commissionType: "次月返",
    });
    expect(agent.products[1]).toMatchObject({
      id: "m2",
      commissionAmount: 65,
      commissionText: "¥65.00(次月返)",
      maxMoney: 130,
    });
    expect(agent.recentNew[0]).toMatchObject({ id: "m1", commissionAmount: 5 });
  });

  it("subscribes with only an email and unsubscribes with the signed link", async () => {
    const db = fakeDb();
    const response = await haokaWebWatch(req("/api/v1/haoka-web-watch", "POST", {
      email: "User@Example.com",
      categories: ["mobile_added"],
    }), env(db));
    const body = await response.json();
    expect(response.status).toBe(200);
    expect(body.subscription.email).toBe("user@example.com");
    expect(db.state.subs.has("user@example.com")).toBe(true);
    expect(db.state.cats.has("user@example.com:mobile_added")).toBe(true);
    const token = body.subscription.unsubscribeToken;
    const unsubscribed = await haokaWebWatch(
      req(`/api/v1/haoka-web-watch?email=user%40example.com&token=${encodeURIComponent(token)}`),
      env(db),
    );
    expect(unsubscribed.status).toBe(200);
    expect(db.state.subs.has("user@example.com")).toBe(false);
    expect(db.state.cats.size).toBe(0);
  });

  it("emails a web subscriber once for a matching category event", async () => {
    const db = fakeDb();
    await haokaWebWatch(req("/api/v1/haoka-web-watch", "POST", {
      email: "user@example.com",
      categories: ["mobile_added"],
    }), env(db));
    db.state.events.push({
      id: 1,
      category: "mobile",
      kind: "added",
      product_id: "m1",
      name: "测试号卡",
      generation: 2,
      baseline_generation: 1,
      created_at: "2026-12-30T01:00:00.000Z",
    });
    const mail = [];
    const sent = await notifyHaokaWebWatchers(env(db), { sendMail: async (_env, message) => { mail.push(message); } });
    expect(sent.sent).toBe(1);
    expect(mail[0].text).toContain("测试号卡");
    expect(mail[0].text).toContain("unsubscribe=1");
    const again = await notifyHaokaWebWatchers(env(db), { sendMail: async () => {} });
    expect(again.sent).toBe(0);
  });
});
