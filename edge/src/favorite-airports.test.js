import { describe, expect, it, vi } from "vitest";

const mockIdentity = vi.hoisted(() => ({ userId: "10003" }));
vi.mock("./user-email.js", () => ({
  ensureIdentity: async () => ({ userId: mockIdentity.userId, displayName: "" }),
}));

import {
  favoriteAirports,
  notifyFavoriteAirportComment,
  notifyFavoriteAirportComments,
  notifyFavoriteAirportPromos,
} from "./favorite-airports.js";

function fakeDb({ counts = {}, favorites = [], emails = [], comments = [] } = {}) {
  const state = {
    counts: { ...counts },
    favorites: favorites.map((f) => ({ email_notify: 1, ...f })),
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
          if (sql.includes("FROM comments_visible")) return { n: state.counts[args[0]] ?? 0 };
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
            return {
              results: args.map(String)
                .filter((id) => Object.prototype.hasOwnProperty.call(state.counts, id))
                .map((id) => ({ target: id, n: state.counts[id] })),
            };
          }
          if (sql.includes("SELECT airport_id FROM favorite_airports WHERE user_id = ?")) {
            return {
              results: state.favorites
                .filter((f) => f.user_id === args[0])
                .map((f) => ({ airport_id: f.airport_id })),
            };
          }
          if (sql.includes("JOIN user_emails e")) {
            const rows = [];
            for (const f of state.favorites) {
              const email = state.emails.find((e) => e.user_id === f.user_id)?.email || "";
              if (!email) continue;
              if (sql.includes("WHERE f.airport_id = ?")) {
                if (f.airport_id !== args[0]) continue;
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
          if (sql.includes("DELETE FROM favorite_airports")) {
            state.favorites = state.favorites.filter((f) => !(f.user_id === args[0] && f.airport_id === args[1]));
            return { success: true, meta: { changes: 1 } };
          }
          if (sql.includes("INSERT INTO favorite_airports")) {
            const [user_id, airport_id, name, email_notify, created_at, updated_at, notified_comments] = args;
            const existing = state.favorites.find((f) => f.user_id === user_id && f.airport_id === airport_id);
            if (existing) {
              existing.name = name;
              existing.email_notify = email_notify;
              existing.updated_at = updated_at;
            } else {
              state.favorites.push({ user_id, airport_id, name, email_notify, created_at, updated_at, notified_comments });
            }
            return { success: true, meta: { changes: 1 } };
          }
          if (sql.includes("UPDATE favorite_airports SET notified_comments")) {
            const [notified, updated_at, user_id, airport_id] = args;
            const row = state.favorites.find((f) => f.user_id === user_id && f.airport_id === airport_id);
            if (row) {
              row.notified_comments = notified;
              row.updated_at = updated_at;
            }
            return { success: true, meta: { changes: 1 } };
          }
          if (sql.includes("UPDATE favorite_airports SET notified_promo")) {
            const [notified, updated_at, user_id, airport_id] = args;
            const row = state.favorites.find((f) => f.user_id === user_id && f.airport_id === airport_id);
            if (row) {
              row.notified_promo = notified;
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

describe("favoriteAirports", () => {
  it("new favorites start at the current comment count; existing keep their baseline", async () => {
    const db = fakeDb({
      counts: { "7": 5, "9": 2 },
      favorites: [{ user_id: "10003", airport_id: "9", name: "Old", notified_comments: 1 }],
    });
    const response = await favoriteAirports(
      new Request("https://edge.test/api/v1/favorite-airports", {
        method: "POST",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify({
          airports: [
            { airportId: "7", name: "New", emailNotify: true },
            { airportId: "9", name: "Old", emailNotify: false },
          ],
        }),
      }),
      envOf(db),
    );
    expect(response.status).toBe(200);
    expect(db.state.favorites.find((f) => f.airport_id === "7").notified_comments).toBe(5);
    expect(db.state.favorites.find((f) => f.airport_id === "9").notified_comments).toBe(1);
    expect(db.state.favorites.find((f) => f.airport_id === "9").email_notify).toBe(0);
  });
});

describe("notifyFavoriteAirportComment", () => {
  it("emails other followers immediately, skips the author and muted rows, and advances baselines", async () => {
    const db = fakeDb({
      counts: { "7": 4 },
      favorites: [
        { user_id: "10003", airport_id: "7", name: "Line A", notified_comments: 3 },
        { user_id: "10009", airport_id: "7", name: "Line A", notified_comments: 3 },
        { user_id: "10011", airport_id: "7", name: "Line A", notified_comments: 3, email_notify: 0 },
      ],
      emails: [
        { user_id: "10003", email: "a@example.com" },
        { user_id: "10009", email: "b@example.com" },
        { user_id: "10011", email: "c@example.com" },
      ],
    });
    const sent = [];
    const result = await notifyFavoriteAirportComment(
      envOf(db),
      { airportId: "7", author: "Bob", body: "新节点很快", excludeUserId: "10009" },
      { sendMail: async (_env, mail) => { sent.push(mail); } },
    );
    expect(result).toMatchObject({ ok: true, checked: 1, sent: 1, failed: 0 });
    expect(sent).toHaveLength(1);
    expect(sent[0].to).toBe("a@example.com");
    expect(sent[0].text).toContain("新节点很快");
    expect(db.state.favorites.find((f) => f.user_id === "10003").notified_comments).toBe(4);
    expect(db.state.favorites.find((f) => f.user_id === "10009").notified_comments).toBe(3);
    expect(db.state.favorites.find((f) => f.user_id === "10011").notified_comments).toBe(3);
  });
});

describe("notifyFavoriteAirportComments", () => {
  it("emails once when comments grow and stays quiet afterwards", async () => {
    const db = fakeDb({
      counts: { "7": 5 },
      favorites: [{ user_id: "10003", airport_id: "7", name: "Line A", notified_comments: 3 }],
      emails: [{ user_id: "10003", email: "a@example.com" }],
      comments: [
        { kind: "airport", target: "7", source_id: "21", author_id: "old-user", author: "Alice", body: "机场评论甲", created_at: "2026-12-01T00:00:00Z" },
        { kind: "airport", target: "7", source_id: "22", author_id: "old-user", author: "Bob", body: "机场评论乙", created_at: "2026-12-02T00:00:00Z" },
        { kind: "airport", target: "7", source_id: "23", author_id: "old-user", author: "Carol", body: "机场评论丙", created_at: "2026-12-03T00:00:00Z" },
        { kind: "airport", target: "7", source_id: "24", author_id: "old-user", author: "Dave", body: "机场评论丁", created_at: "2026-12-04T00:00:00Z" },
        { kind: "airport", target: "7", source_id: "25", author_id: "old-user", author: "Eve", body: "本次新增机场评论", created_at: "2026-12-05T00:00:00Z" },
        { kind: "airport", target: "7", source_id: "26", author_id: "old-user", author: "Frank", body: "第二条新增机场评论", created_at: "2026-12-06T00:00:00Z" },
      ],
    });
    const sent = [];
    const first = await notifyFavoriteAirportComments(envOf(db), {
      sendMail: async (_env, mail) => { sent.push(mail); },
    });
    expect(first).toMatchObject({ ok: true, checked: 1, sent: 1, failed: 0 });
    expect(sent[0].to).toBe("a@example.com");
    expect(sent[0].text).toContain("【Line A】有新评论：");
    expect(sent[0].text).toContain("Frank");
    expect(sent[0].text).toContain("第二条新增机场评论");
    expect(sent[0].text).toContain("本次新增机场评论");
    expect(db.state.favorites[0].notified_comments).toBe(5);

    const second = await notifyFavoriteAirportComments(envOf(db), {
      sendMail: async () => { throw new Error("should not send"); },
    });
    expect(second.sent).toBe(0);
    expect(second.failed).toBe(0);
  });
});

describe("notifyFavoriteAirportPromos", () => {
  const catalogOf = (promo) => ({
    ok: true,
    json: async () => ({ entries: [{ name: "Line A", slug: "line-a", promo }] }),
  });

  it("baselines existing favorites, then emails once when the activity changes", async () => {
    const db = fakeDb({
      favorites: [{ user_id: "10003", airport_id: "7", name: "Line A 机场", notified_comments: 0 }],
      emails: [{ user_id: "10003", email: "a@example.com" }],
    });
    const sent = [];
    const first = await notifyFavoriteAirportPromos(envOf(db), {
      fetchCatalog: async () => catalogOf({ discount: 8, until: "2027年1月1日", note: "八折" }),
      sendMail: async (_env, mail) => { sent.push(mail); },
    });
    expect(first).toMatchObject({ ok: true, checked: 1, sent: 0, failed: 0 });
    expect(sent).toHaveLength(0);
    expect(db.state.favorites[0].notified_promo).toContain("8");

    const second = await notifyFavoriteAirportPromos(envOf(db), {
      fetchCatalog: async () => catalogOf({ discount: 6, until: "2027年1月3日", note: "六折" }),
      sendMail: async (_env, mail) => { sent.push(mail); },
    });
    expect(second).toMatchObject({ ok: true, checked: 1, sent: 1, failed: 0 });
    expect(sent).toHaveLength(1);
    expect(sent[0].subject).toContain("Line A");
    expect(sent[0].text).toContain("6 折");
    expect(sent[0].text).toContain("截止 2027年1月3日");
    expect(sent[0].text).toContain("六折");

    const third = await notifyFavoriteAirportPromos(envOf(db), {
      fetchCatalog: async () => catalogOf({ discount: 6, until: "2027年1月3日", note: "六折" }),
      sendMail: async () => { throw new Error("should not send"); },
    });
    expect(third).toMatchObject({ ok: true, checked: 1, sent: 0, failed: 0 });
  });
});
