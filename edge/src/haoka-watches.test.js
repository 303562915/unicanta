import { describe, expect, it, vi } from "vitest";
import { syncHaokaCatalog } from "./haoka-catalog.js";
import { haokaWatches, notifyHaokaWatchers } from "./haoka-watches.js";

const identity = vi.hoisted(() => ({ userId: "10003" }));
vi.mock("./user-email.js", () => ({
  ensureIdentity: async () => ({ userId: identity.userId }),
  emailOf: async (_env, userId) => userId === "10003" ? "owner@example.com" : "",
}));

function fakeDb() {
  const state = {
    meta: null,
    snapshot: null,
    recent: null,
    events: [],
    subs: new Map(),
    watches: new Map(),
    watchedProducts: new Map(),
  };
  const key = (userId, category) => `${userId}:${category}`;
  return {
    state,
    async batch(statements) { for (const statement of statements) await statement.run(); },
    prepare(sql) {
      let args = [];
      const stmt = {
        bind(...values) { args = values; return stmt; },
        async first() {
          if (sql.includes("FROM haoka_catalog_meta")) return state.meta ? { ...state.meta } : null;
          if (sql.includes("FROM haoka_catalog_snapshot")) {
            return state.snapshot && state.snapshot.generation === Number(args[0]) ? { ...state.snapshot } : null;
          }
          if (sql.includes("FROM haoka_private_recent")) {
            return state.recent ? { ...state.recent } : null;
          }
          if (sql.includes("FROM haoka_watch_subscriptions")) {
            const row = state.subs.get(args[0]);
            return row ? { ...row } : null;
          }
          return null;
        },
        async all() {
          if (sql.includes("FROM haoka_catalog_events ev")) {
            const last = Number(args[0] || 0);
            const userId = args[1];
            const rows = state.events.filter((ev) => {
              if (ev.id <= last) return false;
              const categoryWatch = [...state.watches.entries()]
                .filter(([k]) => k.startsWith(`${userId}:`))
                .some(([, watch]) => watch.category === ev.category && ev.generation > watch.baseline_generation);
              const productWatch = state.watchedProducts.get(`${userId}:${ev.product_id}`);
              return categoryWatch || (productWatch && ev.generation > productWatch.baseline_generation);
            }).map((ev) => ({ ...ev, name: ev.name || ev.product_id }));
            return { results: rows };
          }
          if (sql.includes("FROM haoka_watch_categories") && sql.includes("ORDER BY")) {
            return { results: [...state.watches.entries()].filter(([k]) => k.startsWith(`${args[0]}:`))
              .map(([, value]) => ({ ...value })) };
          }
          if (sql.includes("FROM haoka_watch_products") && sql.includes("ORDER BY")) {
            return { results: [...state.watchedProducts.entries()].filter(([k]) => k.startsWith(`${args[0]}:`))
              .map(([, value]) => ({ ...value })) };
          }
          if (sql.includes("FROM haoka_watch_subscriptions s")) {
            return { results: [...state.subs.values()].map((row) => ({ ...row, email: "owner@example.com" })) };
          }
          return { results: [] };
        },
        async run() {
          if (sql.includes("INSERT INTO haoka_catalog_meta") && sql.includes("VALUES (1,0,0")) {
            if (state.meta) {
              state.meta.last_attempt_at = args[0];
              state.meta.last_error = args[1];
            }
            return { success: true };
          }
          if (sql.includes("INSERT INTO haoka_catalog_meta")) {
            state.meta = {
              generation: Number(args[0]),
              complete: 1,
              last_attempt_at: args[1],
              last_success_at: args[2],
              last_error: "",
              product_count: args[3],
            };
            return { success: true };
          }
          if (sql.includes("INSERT INTO haoka_catalog_snapshot")) {
            state.snapshot = {
              generation: Number(args[0]),
              products_json: args[1],
              categories_json: args[2],
              updated_at: args[3],
            };
            return { success: true };
          }
          if (sql.includes("INSERT INTO haoka_private_recent")) {
            state.recent = { new_products_json: args[0], updated_at: args[1] };
            return { success: true };
          }
          if (sql.includes("INSERT INTO haoka_catalog_events")) {
            const rows = JSON.parse(args[3]);
            for (const row of rows) {
              state.events.push({
                ...row,
                id: state.events.length + 1,
                generation: Number(args[0]),
                baseline_generation: Number(args[1]),
                created_at: args[2],
              });
            }
            return { success: true };
          }
          if (sql.includes("INSERT INTO haoka_watch_categories")) {
            const k = key(args[0], args[1]);
            if (!state.watches.has(k)) {
              state.watches.set(k, { category: args[1], baseline_generation: Number(args[2]) });
            }
            return { success: true };
          }
          if (sql.includes("DELETE FROM haoka_watch_categories")) {
            state.watches.delete(key(args[0], args[1]));
            return { success: true };
          }
          if (sql.includes("INSERT INTO haoka_watch_products")) {
            const k = key(args[0], args[1]);
            if (!state.watchedProducts.has(k)) {
              state.watchedProducts.set(k, { product_id: args[1], baseline_generation: Number(args[2]) });
            }
            return { success: true };
          }
          if (sql.includes("DELETE FROM haoka_watch_products")) {
            state.watchedProducts.delete(key(args[0], args[1]));
            return { success: true };
          }
          if (sql.includes("INSERT INTO haoka_watch_subscriptions")) {
            state.subs.set(args[0], { user_id: args[0], email_notify: args[1], last_event_id: args[2] });
            return { success: true };
          }
          if (sql.includes("UPDATE haoka_watch_subscriptions SET last_event_id")) {
            const row = state.subs.get(args[2]);
            if (row) row.last_event_id = args[0];
            return { success: true };
          }
          return { success: true };
        },
      };
      return stmt;
    },
  };
}

const snapshot = (mobile, broadband) => ({
  products: [
    ...mobile.map((id) => ({ id, name: `mobile ${id}`, isp: "移动" })),
    ...broadband.map((id) => ({ id, name: `broadband ${id}`, isp: "电信" })),
  ],
  categories: { mobile, broadband },
});
const env = (db) => ({ DB: db, IDENTITY_HMAC_SECRET: "secret", FOXMAIL_USER: "u", FOXMAIL_AUTH_CODE: "a" });
const req = (method, body) => new Request("https://edge.test/api/v1/haoka-watches", {
  method,
  headers: { "Content-Type": "application/json", Authorization: "Bearer fixture-token-0123456789" },
  body: body ? JSON.stringify(body) : undefined,
});

describe("haoka catalog watchers", () => {
  it("baselines the first snapshot, then emits category changes and mails only new ones", async () => {
    const db = fakeDb();
    const first = await syncHaokaCatalog(env(db), { force: true, snapshot: snapshot(["m1", "m2"], ["b1"]), now: 1 });
    expect(first).toMatchObject({ ok: true, generation: 1, events: 0 });
    await haokaWatches(req("POST", { categories: ["mobile"], emailNotify: true }), env(db));
    const second = await syncHaokaCatalog(env(db), { force: true, snapshot: snapshot(["m1", "m3"], ["b1", "b2"]), now: 2 });
    expect(second.events).toBe(3);
    const mail = [];
    const result = await notifyHaokaWatchers(env(db), { sendMail: async (_e, m) => { mail.push(m); } });
    expect(result.sent).toBe(1);
    expect(mail[0].text).toContain("mobile m3");
    expect(mail[0].text).toContain("mobile m2");
    expect(mail[0].text).not.toContain("broadband b2");
    expect(db.state.subs.get("10003").last_event_id).toBeGreaterThan(0);
  });

  it("emits and mails a NewProduct item once even when the on-sale snapshot is unchanged", async () => {
    const db = fakeDb();
    await syncHaokaCatalog(env(db), { force: true, snapshot: snapshot(["m1"], ["b1"]), now: 1 });
    await haokaWatches(req("POST", { categories: ["mobile"], emailNotify: true }), env(db));
    const next = {
      ...snapshot(["m1"], ["b1"]),
      newProducts: [{ id: "m2", name: "最新新品 m2", category: "mobile", createdAt: "2026-12-30 10:00:00" }],
    };
    const second = await syncHaokaCatalog(env(db), { force: true, snapshot: next, now: 2 });
    expect(second.events).toBe(1);
    const mail = [];
    const result = await notifyHaokaWatchers(env(db), { sendMail: async (_e, m) => { mail.push(m); } });
    expect(result.sent).toBe(1);
    expect(mail[0].text).toContain("最新新品 m2");
    const third = await syncHaokaCatalog(env(db), { force: true, snapshot: next, now: 3 });
    expect(third.events).toBe(0);
  });

  it("keeps the catalog untouched when a scan is incomplete", async () => {
    const db = fakeDb();
    await syncHaokaCatalog(env(db), { force: true, snapshot: snapshot(["m1"], ["b1"]), now: 1 });
    const before = db.state.meta.generation;
    const failed = await syncHaokaCatalog(env(db), { force: true, snapshot: { products: [], categories: { mobile: [], broadband: [] } }, now: 2 });
    expect(failed.ok).toBe(false);
    expect(db.state.meta.generation).toBe(before);
  });

  it("uses the email bound in the profile, not an email in the request", async () => {
    const db = fakeDb();
    const response = await haokaWatches(req("POST", { categories: ["broadband"], emailNotify: true }), env(db));
    const body = await response.json();
    expect(body.subscription.email).toBe("owner@example.com");
    expect(body.subscription.categories).toEqual(["broadband"]);
  });

  it("notifies a followed product without notifying unrelated products", async () => {
    const db = fakeDb();
    await syncHaokaCatalog(env(db), { force: true, snapshot: snapshot(["m1", "m2"], ["b1"]), now: 1 });
    await haokaWatches(req("POST", { categories: [], productIds: ["m2"], emailNotify: true }), env(db));
    await syncHaokaCatalog(env(db), { force: true, snapshot: snapshot(["m1", "m3"], ["b1", "b2"]), now: 2 });
    const mail = [];
    const result = await notifyHaokaWatchers(env(db), { sendMail: async (_e, m) => { mail.push(m); } });
    expect(result.sent).toBe(1);
    expect(mail[0].text).toContain("mobile m2");
    expect(mail[0].text).not.toContain("mobile m3");
  });

  it("does not notify a newly followed category about old events", async () => {
    const db = fakeDb();
    await syncHaokaCatalog(env(db), { force: true, snapshot: snapshot(["m1"], ["b1"]), now: 1 });
    await haokaWatches(req("POST", { categories: ["mobile"], emailNotify: true }), env(db));
    await syncHaokaCatalog(env(db), { force: true, snapshot: snapshot(["m1", "m2"], ["b1", "b2"]), now: 2 });
    await haokaWatches(req("POST", { categories: ["mobile", "broadband"], emailNotify: true }), env(db));
    const mail = [];
    const result = await notifyHaokaWatchers(env(db), { sendMail: async (_e, m) => { mail.push(m); } });
    expect(result.sent).toBe(1);
    expect(mail[0].text).toContain("mobile m2");
    expect(mail[0].text).not.toContain("broadband b2");
  });
});
