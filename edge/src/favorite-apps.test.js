import { describe, expect, it, vi } from "vitest";

const mockIdentity = vi.hoisted(() => ({ userId: "10003" }));
vi.mock("./user-email.js", () => ({
  ensureIdentity: async () => ({ userId: mockIdentity.userId, displayName: "" }),
}));

import { favoriteApps, notifyFavoriteAppComment, notifyFavoriteAppComments } from "./favorite-apps.js";

function fakeDb({ counts = {}, favorites = [], emails = [], comments = [] } = {}) {
  const state = {
    counts: { ...counts },
    favorites: favorites.map((f) => ({ ...f })),
    emails: emails.map((e) => ({ ...e })),
    comments: comments.map((comment) => ({ ...comment })),
  };
  return {
    state,
    prepare(sql) {
      let args = [];
      const stmt = {
        bind(...values) { args = values; return stmt; },
        async first() {
          if (sql.includes("FROM comments_visible")) {
            return { n: state.counts[args[0]] ?? 0 };
          }
          if (sql.includes("COUNT(*) AS n FROM favorite_apps WHERE package = ?")) {
            return { n: state.favorites.filter((f) => f.package === args[0]).length };
          }
          return null;
        },
        async all() {
          if (sql.includes("FROM comments_visible v") && sql.includes("source_id, v.author")) {
            return {
              results: state.comments
                .filter((comment) => comment.kind === args[0] && comment.target === args[1])
                .sort((a, b) => String(a.created_at).localeCompare(String(b.created_at)))
                .slice(-args[2])
                .map((comment) => ({ ...comment, author_id: comment.author_id ?? "other-user" })),
            };
          }
          if (sql.includes("FROM comments_visible")) {
            const pkgs = args.map(String);
            const rows = pkgs
              .filter((p) => Object.prototype.hasOwnProperty.call(state.counts, p))
              .map((p) => ({ target: p, n: state.counts[p] }));
            return { results: rows };
          }
          if (sql.includes("SELECT package, name FROM favorite_apps WHERE user_id = ?")) {
            return {
              results: state.favorites
                .filter((f) => f.user_id === args[0])
                .map((f) => ({ package: f.package, name: f.name })),
            };
          }
          if (sql.includes("SELECT package FROM favorite_apps WHERE user_id = ?")) {
            return {
              results: state.favorites
                .filter((f) => f.user_id === args[0])
                .map((f) => ({ package: f.package })),
            };
          }
          if (sql.includes("JOIN user_emails e")) {
            const rows = [];
            for (const f of state.favorites) {
              const email = state.emails.find((e) => e.user_id === f.user_id)?.email || "";
              if (!email) continue;
              if (sql.includes("WHERE f.package = ?")) {
                if (f.package !== args[0]) continue;
                if (String(f.user_id) === String(args[1])) continue;
              }
              if (sql.includes("f.email_notify = 1") && Number(f.email_notify ?? 1) !== 1) continue;
              rows.push({ ...f, email });
            }
            return { results: rows };
          }
          return { results: [] };
        },
        async run() {
          if (sql.includes("DELETE FROM favorite_apps")) {
            state.favorites = state.favorites.filter((f) => !(f.user_id === args[0] && f.package === args[1]));
            return { success: true, meta: { changes: 1 } };
          }
          if (sql.includes("INSERT INTO favorite_apps")) {
            const [user_id, pkg, name, email_notify, created_at, updated_at, notified_comments] = args;
            const existing = state.favorites.find((f) => f.user_id === user_id && f.package === pkg);
            if (existing) {
              existing.name = name;
              existing.email_notify = email_notify;
              existing.updated_at = updated_at;
            } else {
              state.favorites.push({ user_id, package: pkg, name, email_notify, created_at, updated_at, notified_comments });
            }
            return { success: true, meta: { changes: 1 } };
          }
          if (sql.includes("UPDATE favorite_apps SET notified_comments")) {
            const [notified, updated_at, user_id, pkg] = args;
            const row = state.favorites.find((f) => f.user_id === user_id && f.package === pkg);
            if (row) {
              row.notified_comments = notified;
              row.updated_at = updated_at;
            }
            return { success: true, meta: { changes: 1 } };
          }
          return { success: true, meta: { changes: 0 } };
        },
      };
      return stmt;
    },
  };
}

const envOf = (db) => ({ DB: db, IDENTITY_HMAC_SECRET: "secret" });

describe("favoriteApps", () => {
  it("new favorites start at the current comment count; existing ones keep their baseline", async () => {
    const db = fakeDb({
      counts: { "com.a": 7, "com.b": 2 },
      favorites: [
        { user_id: "10003", package: "com.b", name: "B", notified_comments: 1, created_at: "", updated_at: "" },
      ],
    });
    const response = await favoriteApps(
      new Request("https://edge.test/api/v1/favorite-apps", {
        method: "POST",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify({ apps: [{ package: "com.a", name: "A" }, { package: "com.b", name: "B" }] }),
      }),
      envOf(db),
    );
    expect(response.status).toBe(200);
    expect(db.state.favorites.find((f) => f.package === "com.a").notified_comments).toBe(7);
    expect(db.state.favorites.find((f) => f.package === "com.b").notified_comments).toBe(1);
  });

  it("removing a favorite deletes its row", async () => {
    const db = fakeDb({
      favorites: [
        { user_id: "10003", package: "com.a", name: "A", notified_comments: 0 },
        { user_id: "10003", package: "com.b", name: "B", notified_comments: 0 },
      ],
    });
    const response = await favoriteApps(
      new Request("https://edge.test/api/v1/favorite-apps", {
        method: "POST",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify({ apps: [{ package: "com.a", name: "A" }] }),
      }),
      envOf(db),
    );
    expect(response.status).toBe(200);
    expect(db.state.favorites.map((f) => f.package)).toEqual(["com.a"]);
  });

  it("rejects requests without an identity", async () => {
    mockIdentity.userId = "";
    try {
      const db = fakeDb();
      const response = await favoriteApps(
        new Request("https://edge.test/api/v1/favorite-apps", { method: "GET" }),
        envOf(db),
      );
      expect(response.status).toBe(401);
    } finally {
      mockIdentity.userId = "10003";
    }
  });

  it("returns a public favorite count without an identity", async () => {
    mockIdentity.userId = "";
    try {
      const db = fakeDb({
        favorites: [
          { user_id: "10003", package: "com.a" },
          { user_id: "10009", package: "com.a" },
          { user_id: "10010", package: "com.b" },
        ],
      });
      const response = await favoriteApps(
        new Request("https://edge.test/api/v1/favorite-apps?count=1&package=com.a", { method: "GET" }),
        envOf(db),
      );
      expect(response.status).toBe(200);
      expect(await response.json()).toEqual({ package: "com.a", count: 2 });
    } finally {
      mockIdentity.userId = "10003";
    }
  });
});

describe("notifyFavoriteAppComment", () => {
  it("emails other followers immediately and advances only their baseline", async () => {
    const db = fakeDb({
      counts: { "com.a": 4 },
      favorites: [
        { user_id: "10003", package: "com.a", name: "App A", notified_comments: 3 },
        { user_id: "10009", package: "com.a", name: "App A", notified_comments: 3 },
      ],
      emails: [
        { user_id: "10003", email: "a@example.com" },
        { user_id: "10009", email: "b@example.com" },
      ],
    });
    const sent = [];
    const result = await notifyFavoriteAppComment(
      envOf(db),
      { packageName: "com.a", author: "Bob", body: "卡开机", excludeUserId: "10009", now: 1700000000000 },
      { sendMail: async (_env, mail) => { sent.push(mail); } },
    );
    expect(result).toMatchObject({ ok: true, checked: 1, sent: 1, failed: 0 });
    expect(sent).toHaveLength(1);
    expect(sent[0].to).toBe("a@example.com");
    expect(sent[0].text).toContain("卡开机");
    expect(db.state.favorites.find((f) => f.user_id === "10003").notified_comments).toBe(4);
    expect(db.state.favorites.find((f) => f.user_id === "10009").notified_comments).toBe(3);
  });

  it("leaves the baseline untouched when sending fails so the cron can retry", async () => {
    const db = fakeDb({
      counts: { "com.a": 4 },
      favorites: [{ user_id: "10003", package: "com.a", name: "App A", notified_comments: 3 }],
      emails: [{ user_id: "10003", email: "a@example.com" }],
    });
    const result = await notifyFavoriteAppComment(
      envOf(db),
      { packageName: "com.a", author: "Bob", body: "卡开机", excludeUserId: "10009" },
      { sendMail: async () => { throw new Error("smtp down"); } },
    );
    expect(result).toMatchObject({ ok: true, checked: 1, sent: 0, failed: 1 });
    expect(db.state.favorites[0].notified_comments).toBe(3);
  });
});

describe("notifyFavoriteAppComments", () => {
  it("emails once when comments grow, then stays quiet", async () => {
    const db = fakeDb({
      counts: { "com.a": 5 },
      favorites: [{ user_id: "10003", package: "com.a", name: "App A", notified_comments: 3 }],
      emails: [{ user_id: "10003", email: "u@example.com" }],
      comments: [
        { kind: "app", target: "com.a", source_id: "11", author_id: "old-user", author: "Alice", body: "具体评论甲", created_at: "2026-12-01T00:00:00Z" },
        { kind: "app", target: "com.a", source_id: "12", author_id: "old-user", author: "Bob", body: "具体评论乙", created_at: "2026-12-02T00:00:00Z" },
        { kind: "app", target: "com.a", source_id: "13", author_id: "old-user", author: "Carol", body: "具体评论丙", created_at: "2026-12-03T00:00:00Z" },
        { kind: "app", target: "com.a", source_id: "14", author_id: "old-user", author: "Dave", body: "具体评论丁", created_at: "2026-12-04T00:00:00Z" },
        { kind: "app", target: "com.a", source_id: "15", author_id: "old-user", author: "Eve", body: "这次新增的具体内容", created_at: "2026-12-05T00:00:00Z" },
        { kind: "app", target: "com.a", source_id: "16", author_id: "old-user", author: "Frank", body: "第二条新增评论", created_at: "2026-12-06T00:00:00Z" },
      ],
    });
    const sent = [];
    const result = await notifyFavoriteAppComments(envOf(db), {
      sendMail: async (_env, mail) => { sent.push(mail); },
    });
    expect(result).toMatchObject({ ok: true, checked: 1, sent: 1, failed: 0 });
    expect(sent).toHaveLength(1);
    expect(sent[0].to).toBe("u@example.com");
    expect(sent[0].text).toContain("com.a");
    expect(sent[0].text).toContain("【App A（com.a）】有新评论：");
    expect(sent[0].text).toContain("Frank");
    expect(sent[0].text).toContain("第二条新增评论");
    expect(sent[0].text).toContain("这次新增的具体内容");
    expect(sent[0].text).not.toContain("评论 5 条（上次 3 条）");
    expect(db.state.favorites[0].notified_comments).toBe(5);

    const again = await notifyFavoriteAppComments(envOf(db), {
      sendMail: async () => { throw new Error("should not send"); },
    });
    expect(again.sent).toBe(0);
    expect(again.failed).toBe(0);
  });

  it("does not email a user for their own new comments and advances only that baseline", async () => {
    const db = fakeDb({
      counts: { "com.a": 5 },
      favorites: [{ user_id: "10003", package: "com.a", name: "App A", notified_comments: 4 }],
      emails: [{ user_id: "10003", email: "u@example.com" }],
      comments: [{
        kind: "app", target: "com.a", source_id: "50", author_id: "10003",
        author: "Me", body: "我自己的评论", created_at: "2026-12-06T00:00:00Z",
      }],
    });
    const result = await notifyFavoriteAppComments(envOf(db), {
      sendMail: async () => { throw new Error("should not send"); },
    });
    expect(result).toMatchObject({ ok: true, sent: 0, failed: 0 });
    expect(db.state.favorites[0].notified_comments).toBe(5);
  });

  it("keeps the baseline when sending fails so the next run retries", async () => {
    const db = fakeDb({
      counts: { "com.a": 9 },
      favorites: [{ user_id: "10003", package: "com.a", name: "App A", notified_comments: 4 }],
      emails: [{ user_id: "10003", email: "u@example.com" }],
    });
    const failed = await notifyFavoriteAppComments(envOf(db), {
      sendMail: async () => { throw new Error("smtp down"); },
    });
    expect(failed).toMatchObject({ ok: true, sent: 0, failed: 1 });
    expect(db.state.favorites[0].notified_comments).toBe(4);
  });
});
