import { describe, expect, it, vi } from "vitest";

const mockIdentity = vi.hoisted(() => ({ userId: "10003" }));
vi.mock("./user-email.js", () => ({
  ensureIdentity: async () => ({ userId: mockIdentity.userId, displayName: "" }),
}));

import { favoritesSync, notifyFavoriteItemComment } from "./favorites.js";

function fakeDb({ items = [], emails = [], titles = {} } = {}) {
  const rows = [];
  const state = { items: items.map((i) => ({ ...i })), emails: emails.map((e) => ({ ...e })), titles: { ...titles } };
  return {
    rows,
    state,
    prepare(sql) {
      let args = [];
      const stmt = {
        sql,
        get args() { return args; },
        bind(...values) { args = values; return stmt; },
        async all() {
          if (sql.includes("SELECT kind, item_id FROM favorite_items")) {
            return {
              results: rows
                .filter((r) => r.user_id === args[0])
                .sort((a, b) => (a.kind < b.kind ? -1 : a.kind > b.kind ? 1 : a.position - b.position))
                .map((r) => ({ kind: r.kind, item_id: r.item_id })),
            };
          }
          if (sql.includes("JOIN user_emails e")) {
            const [kind, itemId, exclude] = args;
            const results = [];
            for (const item of state.items) {
              if (item.kind !== kind || item.item_id !== itemId) continue;
              if (String(item.user_id) === String(exclude)) continue;
              const email = state.emails.find((e) => e.user_id === item.user_id)?.email || "";
              if (!email) continue;
              results.push({ user_id: item.user_id, email });
            }
            return { results };
          }
          return { results: [] };
        },
        async first() {
          if (sql.includes("SELECT title FROM")) {
            const title = state.titles[args[0]];
            return title ? { title } : null;
          }
          return null;
        },
        async run() { return { success: true }; },
      };
      return stmt;
    },
    async batch(statements) {
      for (const stmt of statements) {
        const { sql, args } = stmt;
        if (sql.includes("DELETE FROM favorite_items")) {
          for (let i = rows.length - 1; i >= 0; i--) {
            if (rows[i].user_id === args[0] && rows[i].kind === args[1]) rows.splice(i, 1);
          }
        } else if (sql.includes("INSERT INTO favorite_items")) {
          rows.push({
            user_id: args[0], kind: args[1], item_id: args[2], position: args[3],
          });
        }
      }
      return statements.map(() => ({ success: true }));
    },
  };
}

const envOf = (db) => ({ DB: db, IDENTITY_HMAC_SECRET: "secret" });

function request(method, body) {
  return new Request("https://edge.test/api/v1/favorites", {
    method,
    headers: {
      "Content-Type": "application/json",
      Authorization: "Bearer fixture-token-0123456789",
    },
    body: body ? JSON.stringify(body) : undefined,
  });
}

describe("favoritesSync", () => {
  it("replaces the list, keeps order, drops invalid ids and reads back", async () => {
    const db = fakeDb();
    const saved = await favoritesSync(
      request("POST", {
        plans: ["12", "9", "12", "abc", "0"],
        posts: ["5"],
        sharedPlans: ["3", "1"],
      }),
      envOf(db),
    );
    expect(saved.status).toBe(200);
    expect((await saved.json()).counts).toEqual({ plans: 2, posts: 1, sharedPlans: 2 });

    const read = await favoritesSync(request("GET"), envOf(db));
    const body = await read.json();
    expect(body.plans).toEqual(["12", "9"]);
    expect(body.posts).toEqual(["5"]);
    expect(body.sharedPlans).toEqual(["3", "1"]);
  });

  it("replacing with an empty list clears that kind only", async () => {
    const db = fakeDb();
    await favoritesSync(request("POST", { plans: ["12"], posts: ["5"], sharedPlans: ["3"] }), envOf(db));
    await favoritesSync(request("POST", { plans: [], posts: ["5"], sharedPlans: ["3"] }), envOf(db));
    const body = await (await favoritesSync(request("GET"), envOf(db))).json();
    expect(body.plans).toEqual([]);
    expect(body.posts).toEqual(["5"]);
    expect(body.sharedPlans).toEqual(["3"]);
  });
});

describe("notifyFavoriteItemComment", () => {
  it("emails followers of the favorited item immediately and skips the author", async () => {
    const db = fakeDb({
      items: [
        { user_id: "10003", kind: "plan", item_id: "42" },
        { user_id: "10009", kind: "plan", item_id: "42" },
      ],
      emails: [
        { user_id: "10003", email: "a@example.com" },
        { user_id: "10009", email: "b@example.com" },
      ],
      titles: { 42: "精简方案" },
    });
    const sent = [];
    const result = await notifyFavoriteItemComment(
      envOf(db),
      { kind: "plan", itemId: "42", author: "Bob", body: "这个包不能删", excludeUserId: "10009" },
      { sendMail: async (_env, mail) => { sent.push(mail); } },
    );
    expect(result).toMatchObject({ ok: true, checked: 1, sent: 1, failed: 0 });
    expect(sent).toHaveLength(1);
    expect(sent[0].to).toBe("a@example.com");
    expect(sent[0].subject).toContain("精简方案");
    expect(sent[0].text).toContain("这个包不能删");
  });

  it("skips invalid targets", async () => {
    const db = fakeDb();
    const result = await notifyFavoriteItemComment(
      envOf(db),
      { kind: "nope", itemId: "1" },
      { sendMail: async () => {} },
    );
    expect(result.skipped).toBe(true);
  });
});
