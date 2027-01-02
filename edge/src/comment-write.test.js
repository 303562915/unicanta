// 评论写侧（edge/src/comment-write.js）的套件，与其余 edge 测试一样用 vitest（CI 跑 `npm test`）。
//
// FakeD1 和 index.test.js 里那个一样，是「协议/状态机替身」，不是 SQLite 模拟器：它只证明
// Worker 的分支与参数绑定，不证明真实 D1 的 SQL 语法、约束、事务或并发。
import { describe, expect, it } from "vitest";

import { hmacFingerprint } from "./identity.js";
import { commentWrite } from "./comment-write.js";

const SECRET = "fixture-identity-hmac-secret-with-more-than-32-characters";
const TOKEN = "fixture-token-0123456789";
const OTHER_TOKEN = "fixture-token-other-987654321";
const USER_ID = "10003";
const OTHER_ID = "10009";
const IP = "203.0.113.7";

// token 由 secret 决定，所以指纹必须真算一次，替身才能对得上。
const FINGERPRINT = await hmacFingerprint(SECRET, "token", TOKEN);
const OTHER_FINGERPRINT = await hmacFingerprint(SECRET, "token", OTHER_TOKEN);

function utcMicros(ms) {
  const iso = new Date(ms).toISOString();
  return `${iso.slice(0, 19)}${iso.slice(19, 23)}000Z`;
}

class FakeD1 {
  constructor({ displayName = "", banned = false, emails = {}, sendMail = null } = {}) {
    this.displayName = displayName;
    this.banned = banned;
    this.emails = emails;
    this.sentMail = [];
    this.sendMail = sendMail;
    this.comments = new Map();
    this.likes = new Map();
    this.audits = [];
    this.throttle = new Map();
    this.batchCalls = 0;
    // 0032：影子评论（Supabase 时代同步来的）与按住它们的覆盖表。
    this.shadow = new Map();
    this.overlay = new Map();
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
    this.batchCalls += 1;
    return statements.map((statement) => ({
      success: true,
      meta: { changes: this.exec(statement._sql, statement._args()).changes },
    }));
  }

  exec(sql, args) {
    if (sql.includes("SELECT email FROM user_emails")) {
      const email = this.emails[String(args[0])] || "";
      return { rows: email ? [{ email }] : [], changes: 0 };
    }
    if (sql.includes("FROM identity_ban")) {
      return { rows: this.banned ? [{ user_id: USER_ID }] : [], changes: 0 };
    }
    if (sql.includes("identity_credential_fingerprint")) {
      const fingerprint = args[0];
      if (fingerprint === FINGERPRINT) {
        return { rows: [{ user_id: USER_ID, display_name: this.displayName, kind: "token" }], changes: 0 };
      }
      if (fingerprint === OTHER_FINGERPRINT) {
        return { rows: [{ user_id: OTHER_ID, display_name: "", kind: "token" }], changes: 0 };
      }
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
    if (sql.includes("INSERT INTO comment_local_writes")) {
      // 主键是 id：一个评论只留一行，删除时覆盖 op。
      const [id, app, op, principal, at] = args;
      const existing = this.audits.find((row) => row.id === id);
      if (existing) {
        Object.assign(existing, { app, op, principal, at });
        return { rows: [], changes: 1 };
      }
      this.audits.push({ id, app, op, principal, at });
      return { rows: [], changes: 1 };
    }
    if (sql.includes("INSERT INTO comments")) {
      const [id, kind, target, parentId, author, authorId, deviceModel, systemName, body, createdAt] = args;
      if (this.comments.has(id)) return { rows: [], changes: 0 };
      this.comments.set(id, {
        id, kind, target, parent_id: parentId, author, author_id: authorId,
        device_model: deviceModel, system_name: systemName, body,
        created_at: createdAt, deleted_at: null, origin: "local",
      });
      return { rows: [], changes: 1 };
    }
    if (sql.includes("UPDATE comments SET deleted_at")) {
      const [deletedAt, id, authorId] = args;
      const row = this.comments.get(id);
      if (!row || row.author_id !== authorId || row.deleted_at) return { rows: [], changes: 0 };
      row.deleted_at = deletedAt;
      return { rows: [], changes: 1 };
    }
    if (sql.includes("FROM community_comments_shadow") && !sql.includes("thread_root")) {
      const row = this.shadow.get(args[0]);
      if (!row) return { rows: [], changes: 0 };
      return {
        rows: [{ kind: row.kind, target: row.target, author_id: row.author_id, deleted_at: row.deleted_at ?? null }],
        changes: 0,
      };
    }
    if (sql.includes("INSERT INTO comment_hidden_overlay")) {
      const [sourceSystem, sourceId, ownerId] = args;
      const key = `${sourceSystem}\u0000${sourceId}`;
      if (this.overlay.has(key)) return { rows: [], changes: 0 };
      this.overlay.set(key, { source_system: sourceSystem, source_id: sourceId, owner_id: ownerId });
      return { rows: [], changes: 1 };
    }
    if (sql.includes("FROM comments")) {
      if (sql.includes("thread_root")) {
        const [id, kind, target, shadowId] = args;
        const row = this.comments.get(id);
        if (row && row.kind === kind && row.target === target && !row.deleted_at) {
          return { rows: [{ id: row.id, thread_root: row.parent_id ?? row.id, author_id: row.author_id, author: row.author, body: row.body }], changes: 0 };
        }
        const shadow = this.shadow.get(shadowId);
        if (shadow && shadow.kind === kind && shadow.target === target && !shadow.deleted_at) {
          return { rows: [{ id: shadowId, thread_root: shadow.parent_source_id ?? shadowId, author_id: shadow.author_id, author: shadow.author, body: shadow.body }], changes: 0 };
        }
        return { rows: [], changes: 0 };
      }
      const row = this.comments.get(args[0]);
      if (!row) return { rows: [], changes: 0 };
      return {
        rows: [{ id: row.id, kind: row.kind, target: row.target, author_id: row.author_id, deleted_at: row.deleted_at }],
        changes: 0,
      };
    }
    if (sql.includes("INSERT INTO comment_likes_hidden")) {
      const [commentId, voter] = args;
      return { rows: [], changes: 1 };
    }
    if (sql.includes("DELETE FROM comment_likes_hidden")) {
      return { rows: [], changes: 1 };
    }
    if (sql.includes("INSERT INTO comment_likes")) {
      const [commentId, voter] = args;
      const key = `${commentId}\u0000${voter}`;
      this.likes.set(key, { comment_id: commentId, voter });
      return { rows: [], changes: 1 };
    }
    if (sql.includes("DELETE FROM comment_likes WHERE")) {
      const [commentId, voter] = args;
      return { rows: [], changes: this.likes.delete(`${commentId}\u0000${voter}`) ? 1 : 0 };
    }
    if (sql.includes("count(*) AS likes")) {
      const commentId = args[0];
      const likes = [...this.likes.values()].filter((row) => row.comment_id === commentId).length;
      return { rows: [{ likes }], changes: 0 };
    }
    if (sql.includes("SELECT 1 AS one")) {
      const [commentId, voter] = args;
      return { rows: this.likes.has(`${commentId}\u0000${voter}`) ? [{ one: 1 }] : [], changes: 0 };
    }
    if (sql.includes("INSERT INTO comment_likes_hidden")) {
      const [commentId, voter] = args;
      return { rows: [], changes: 1 };
    }
    return { rows: [], changes: 0 };
  }

  /** 预置一条评论，用来测越权删除 / 父评论。 */
  seed({ id = "1800000000000001", kind = "plan", target = "42", authorId = OTHER_ID, body = "old", parentId = null } = {}) {
    this.comments.set(id, {
      id, kind, target, parent_id: parentId, author: "#10009", author_id: authorId,
      device_model: "", system_name: "", body, created_at: utcMicros(Date.now()), deleted_at: null, origin: "local",
    });
    return id;
  }
}

function env(db, overrides = {}) {
  return { DB: db, IDENTITY_HMAC_SECRET: SECRET, ...(db.sendMail ? { sendMail: db.sendMail } : {}), ...overrides };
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
  return commentWrite(request, env(db, opts));
}

const comment = (overrides = {}) => ({ app: "42", body: "一条评论", ...overrides });

describe("comment write", () => {
  it("refuses an unauthenticated write before touching D1", async () => {
    const db = new FakeD1();
    const response = await call(db, "/api/v1/comments", { token: null, body: comment() });

    expect(response.status).toBe(401);
    expect(await response.json()).toEqual({ error: "identity_required" });
    expect(db.comments.size).toBe(0);
  });

  it("refuses a token that was never bound", async () => {
    const db = new FakeD1();
    const response = await call(db, "/api/v1/comments", { token: "unknown-token-abcdef", body: comment() });

    expect(response.status).toBe(401);
    expect(db.comments.size).toBe(0);
  });

  it("refuses a banned principal", async () => {
    const db = new FakeD1({ banned: true });
    const response = await call(db, "/api/v1/comments", { body: comment() });

    expect(response.status).toBe(403);
    expect(await response.json()).toEqual({ error: "banned" });
    expect(db.comments.size).toBe(0);
  });

  it("rejects an empty body and names the field", async () => {
    const db = new FakeD1();
    const response = await call(db, "/api/v1/comments", { body: comment({ body: "   " }) });

    expect(response.status).toBe(400);
    expect(await response.json()).toEqual({ error: "invalid_body", field: "body" });
    expect(db.comments.size).toBe(0);
  });

  it("rejects a body over the length the comments table allows", async () => {
    const db = new FakeD1();
    const response = await call(db, "/api/v1/comments", { body: comment({ body: "x".repeat(4001) }) });

    expect(response.status).toBe(400);
    expect(await response.json()).toEqual({ error: "invalid_body", field: "body" });
    expect(db.comments.size).toBe(0);
  });

  it("rejects a missing app (the page the comment belongs to)", async () => {
    const db = new FakeD1();
    const response = await call(db, "/api/v1/comments", { body: { body: "一条评论" } });

    expect(response.status).toBe(400);
    expect(await response.json()).toEqual({ error: "invalid_body", field: "app" });
  });

  it("rejects a reply whose parent is on another page", async () => {
    const db = new FakeD1();
    const parent = db.seed({ target: "other-plan" });
    const response = await call(db, "/api/v1/comments", { body: comment({ parentId: parent }) });

    expect(response.status).toBe(400);
    expect(await response.json()).toEqual({ error: "invalid_body", field: "parentId" });
    expect(db.comments.size).toBe(1);
  });

  it("inserts the comment and records the local-authority audit row", async () => {
    const db = new FakeD1({ displayName: "Alice" });
    const response = await call(db, "/api/v1/comments", { body: comment({ deviceModel: "Pixel 8" }) });

    expect(response.status).toBe(200);
    // `comment_add` 回的是 bigint 字面量，所以这里也是裸数字，不是对象。
    const id = await response.text();
    expect(id).toMatch(/^[0-9]{16}$/);
    expect(db.comments.size).toBe(1);

    expect(db.comments.get(id)).toMatchObject({
      kind: "plan",
      target: "42",
      author: "Alice",
      body: "一条评论",
      author_id: USER_ID,
      device_model: "Pixel 8",
      origin: "local",
      deleted_at: null,
    });
    expect(db.audits).toHaveLength(1);
    expect(db.audits[0]).toMatchObject({ id, app: "plan:42", op: "insert", principal: USER_ID });
    // 命令里只要 token 的指纹，永远不该出现 token 本身。
    expect(id).not.toContain(TOKEN);
  });

  it("flattens a reply onto the thread root and emails the replied-to author", async () => {
    const sent = [];
    const db = new FakeD1({
      emails: { [OTHER_ID]: "reply@example.com" },
      sendMail: async (_env, mail) => { sent.push(mail); },
    });
    const root = db.seed({ body: "原始问题正文" });
    const child = db.seed({ id: "1800000000000002", parentId: root });

    const response = await call(db, "/api/v1/comments", { body: comment({ parentId: child, body: "我来回复你" }) });

    expect(response.status).toBe(200);
    expect(db.comments.get(await response.text()).parent_id).toBe(root);
    expect(sent).toHaveLength(1);
    expect(sent[0].to).toBe("reply@example.com");
    expect(sent[0].subject).toContain("有人回复了你");
    expect(sent[0].text).toContain("old");
    expect(sent[0].text).toContain("我来回复你");
  });

  it("does not email when replying to your own comment", async () => {
    const sent = [];
    const db = new FakeD1({
      emails: { [USER_ID]: "self@example.com" },
      sendMail: async (_env, mail) => { sent.push(mail); },
    });
    const root = db.seed({ authorId: USER_ID, body: "自己的原评论" });
    const response = await call(db, "/api/v1/comments", { body: comment({ parentId: root }) });
    expect(response.status).toBe(200);
    expect(sent).toHaveLength(0);
  });

  it("rate limits the 21st write in the same minute", async () => {
    const db = new FakeD1();
    for (let index = 0; index < 20; index += 1) {
      const ok = await call(db, "/api/v1/comments", { body: comment({ body: `评论 ${index}` }) });
      expect(ok.status).toBe(200);
    }

    const limited = await call(db, "/api/v1/comments", { body: comment({ body: "第 21 条" }) });
    expect(limited.status).toBe(429);
    const body = await limited.json();
    expect(body.error).toBe("rate_limited");
    expect(Number.isInteger(body.retryAfter)).toBe(true);
    expect(body.retryAfter).toBeGreaterThanOrEqual(1);
    expect(body.retryAfter).toBeLessThanOrEqual(60);
    expect(db.comments.size).toBe(20);
  });

  it("rate limits on the IP key even when the principal keeps changing", async () => {
    const db = new FakeD1();
    // 两个身份轮着用，各自的 principal 计数都只有 10，唯一被打满的是同一个 IP。
    for (let index = 0; index < 20; index += 1) {
      const token = index % 2 === 0 ? TOKEN : OTHER_TOKEN;
      const ok = await call(db, "/api/v1/comments", { body: comment({ body: `评论 ${index}` }), token });
      expect(ok.status).toBe(200);
    }

    const limited = await call(db, "/api/v1/comments", { body: comment({ body: "第 21 条" }) });
    expect(limited.status).toBe(429);
    expect((await limited.json()).error).toBe("rate_limited");
  });

  it("deletes only your own comment", async () => {
    const db = new FakeD1();
    const theirs = db.seed();
    const denied = await call(db, "/api/v1/comments", { method: "DELETE", body: { id: theirs } });

    expect(denied.status).toBe(403);
    expect(await denied.json()).toEqual({ error: "forbidden" });
    expect(db.comments.get(theirs).deleted_at).toBeNull();
    expect(db.audits).toHaveLength(0);
  });

  it("tombstones your own comment and audits the delete", async () => {
    const db = new FakeD1();
    const mine = db.seed({ authorId: USER_ID });
    const response = await call(db, "/api/v1/comments", { method: "DELETE", body: { id: mine, app: "42" } });

    expect(response.status).toBe(200);
    // `comment_delete` 回 boolean，这里也一样。
    expect(await response.text()).toBe("true");
    expect(db.comments.get(mine).deleted_at).not.toBeNull();
    expect(db.audits).toHaveLength(1);
    expect(db.audits[0]).toMatchObject({ id: mine, op: "delete", principal: USER_ID });

    // 重放同一次删除：200 true，不再写第二行审计。
    const again = await call(db, "/api/v1/comments", { method: "DELETE", body: { id: mine, app: "42" } });
    expect(again.status).toBe(200);
    expect(await again.text()).toBe("true");
    expect(db.audits).toHaveLength(1);
  });

  it("keeps one audit row per comment id when the author deletes what they just wrote", async () => {
    const db = new FakeD1();
    const id = await (await call(db, "/api/v1/comments", { body: comment() })).text();
    const response = await call(db, "/api/v1/comments", { method: "DELETE", body: { id } });

    expect(response.status).toBe(200);
    expect(db.audits).toHaveLength(1);
    expect(db.audits[0]).toMatchObject({ id, op: "delete" });
    expect(db.comments.get(id).deleted_at).not.toBeNull();
  });

  // 0032：影子评论（Supabase 时代同步来的老评论）不在 `comments` 里。以前这里直接 404，
  // 客户端只能回退 Supabase，而那边整体 402 —— 表现就是「自己几天前发的评论永远删不掉」。
  it("presses down a shadow comment you wrote, instead of answering 404", async () => {
    const db = new FakeD1();
    db.shadow.set("1781", { kind: "app", target: "com.example", author_id: USER_ID, deleted_at: null });

    const response = await call(db, "/api/v1/comments", { method: "DELETE", body: { id: "1781", app: "com.example" } });

    expect(response.status).toBe(200);
    expect(await response.text()).toBe("true");
    expect(db.overlay.get("supabase\u00001781")).toMatchObject({ owner_id: USER_ID });
    // 影子表本身一个字节都不动：每轮刷新是整表覆盖，写进去也会被抹平。
    expect(db.shadow.get("1781").deleted_at).toBeNull();
    expect(db.audits[0]).toMatchObject({ id: "1781", op: "delete", principal: USER_ID });
  });

  it("refuses to press down someone else's shadow comment", async () => {
    const db = new FakeD1();
    db.shadow.set("1782", { kind: "app", target: "com.example", author_id: OTHER_ID, deleted_at: null });

    const response = await call(db, "/api/v1/comments", { method: "DELETE", body: { id: "1782" } });

    expect(response.status).toBe(403);
    expect(db.overlay.size).toBe(0);
  });

  it("answers not_found when neither table has the id", async () => {
    const db = new FakeD1();
    const response = await call(db, "/api/v1/comments", { method: "DELETE", body: { id: "999999" } });

    expect(response.status).toBe(404);
    expect(db.overlay.size).toBe(0);
  });

  it("refuses to delete through the wrong app", async () => {
    const db = new FakeD1();
    const mine = db.seed({ authorId: USER_ID, target: "42" });
    const response = await call(db, "/api/v1/comments", { method: "DELETE", body: { id: mine, app: "99" } });

    expect(response.status).toBe(403);
    expect(db.comments.get(mine).deleted_at).toBeNull();
  });

  it("counts a like once no matter how many times it is tapped", async () => {
    const db = new FakeD1();
    const mine = db.seed({ authorId: USER_ID });

    const first = await call(db, "/api/v1/comments/like", { body: { id: mine, liked: true } });
    expect(first.status).toBe(200);
    expect(await first.json()).toEqual({ likes: 1, liked: true });

    const second = await call(db, "/api/v1/comments/like", { body: { id: mine, liked: true } });
    expect(second.status).toBe(200);
    expect(await second.json()).toEqual({ likes: 1, liked: true });

    const off = await call(db, "/api/v1/comments/like", { body: { id: mine, liked: false } });
    expect(await off.json()).toEqual({ likes: 0, liked: false });
  });

  it("refuses to like a comment that is gone", async () => {
    const db = new FakeD1();
    const response = await call(db, "/api/v1/comments/like", { body: { id: "1800000000000099", liked: true } });

    expect(response.status).toBe(404);
    expect(await response.json()).toEqual({ error: "not_found" });
  });

  it("does not take over the read route", async () => {
    const db = new FakeD1();
    const response = await commentWrite(
      new Request("https://edge.test/api/v1/comments?kind=plan&target=42", { method: "GET" }),
      env(db),
    );
    expect(response).toBeNull();
  });

  it("answers 405 on a method it does not serve, without touching D1", async () => {
    const db = new FakeD1();
    const response = await commentWrite(
      new Request("https://edge.test/api/v1/comments/like", { method: "DELETE" }),
      env(db),
    );
    expect(response.status).toBe(405);
    expect(response.headers.get("Allow")).toBe("POST");
  });

  it("fails closed when the identity secret is missing", async () => {
    const db = new FakeD1();
    const response = await commentWrite(
      new Request("https://edge.test/api/v1/comments", {
        method: "POST",
        headers: { "Content-Type": "application/json", Authorization: `Bearer ${TOKEN}` },
        body: JSON.stringify(comment()),
      }),
      { DB: db, IDENTITY_HMAC_SECRET: "short" },
    );
    expect(response.status).toBe(503);
    expect(await response.json()).toEqual({ error: "identity_not_configured" });
    expect(db.comments.size).toBe(0);
  });
});
