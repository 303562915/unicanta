import { describe, expect, it, vi } from "vitest";

const mockIdentity = vi.hoisted(() => ({ userId: "10003" }));
vi.mock("./user-email.js", () => ({
  ensureIdentity: async () => ({ userId: mockIdentity.userId, displayName: "" }),
}));

import { favoritesSync } from "./favorites.js";

function fakeDb() {
  const rows = [];
  return {
    rows,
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
          return { results: [] };
        },
        async first() { return null; },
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
