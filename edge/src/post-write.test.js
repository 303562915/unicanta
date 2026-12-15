// 帖子域写侧（edge/src/post-write.js）的套件，与其余 edge 测试一样用 vitest（CI 跑 `npm test`）。
//
// FakeD1 和 comment-write.test.js / vote-write.test.js 里那个同源，是「协议/状态机替身」，不是 SQLite
// 模拟器：它只证明 Worker 的分支与参数绑定，不证明真实 D1 的 SQL 语法、约束、事务或并发。
import { describe, expect, it } from "vitest";

import { hmacFingerprint } from "./identity.js";
import { postWrite } from "./post-write.js";

const SECRET = "fixture-identity-hmac-secret-with-more-than-32-characters";
const TOKEN = "fixture-token-0123456789";
const OTHER_TOKEN = "fixture-token-other-987654321";
const THIRD_TOKEN = "fixture-token-third-55555555";
const USER_ID = "10003";
const OTHER_ID = "10009";
const THIRD_ID = "10011";
const IP = "203.0.113.7";

const FINGERPRINT = await hmacFingerprint(SECRET, "token", TOKEN);
const OTHER_FINGERPRINT = await hmacFingerprint(SECRET, "token", OTHER_TOKEN);
const THIRD_FINGERPRINT = await hmacFingerprint(SECRET, "token", THIRD_TOKEN);

function utcMicros(ms) {
  const iso = new Date(ms).toISOString();
  return `${iso.slice(0, 19)}${iso.slice(19, 23)}000Z`;
}

class FakeD1 {
  constructor({ banned = false } = {}) {
    this.banned = banned;
    this.posts = new Map();
    this.comments = new Map();
    this.boosts = new Map();
    this.sponsors = new Map();
    this.postsSnapshot = new Map();
    this.commentsSnapshot = new Map();
    this.boostsSnapshot = new Set();
    this.sponsorsSnapshot = new Map();
    this.throttle = new Map();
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
        [THIRD_FINGERPRINT, { user_id: THIRD_ID, display_name: "", kind: "token" }],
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
    if (sql.includes("max(created_at) AS last_post")) {
      const authorId = args[0];
      const mine = [...this.posts.values()].filter((row) => row.author_id === authorId);
      const lastPost = mine.map((row) => row.created_at).sort().at(-1) ?? null;
      return { rows: [{ last_post: lastPost }], changes: 0 };
    }
    if (sql.includes("INSERT INTO community_posts")) {
      const [id, title, body, author, authorId, category, tagsJson, createdAt, updatedAt] = args;
      if (this.posts.has(id)) return { rows: [], changes: 0 };
      this.posts.set(id, {
        id, title, body, author, author_id: authorId, category,
        tags_json: tagsJson, pinned: 0, locked: 0, origin: "local",
        created_at: createdAt, updated_at: updatedAt,
      });
      return { rows: [], changes: 1 };
    }
    if (sql.includes("FROM community_posts")) {
      const row = this.posts.get(args[0]);
      return { rows: row ? [{ id: row.id, locked: row.locked }] : [], changes: 0 };
    }
    if (sql.includes("SELECT comments FROM posts_snapshot")) {
      const row = this.postsSnapshot.get(args[0]);
      return { rows: row ? [{ comments: row.comments }] : [], changes: 0 };
    }
    if (sql.includes("FROM posts_snapshot")) {
      const row = this.postsSnapshot.get(args[0]);
      return { rows: row ? [{ id: row.id, locked: row.locked }] : [], changes: 0 };
    }
    if (sql.includes("INSERT INTO post_comments")) {
      const [id, postId, body, author, authorId, replyToId, replyToAuthor, createdAt] = args;
      if (this.comments.has(id)) return { rows: [], changes: 0 };
      this.comments.set(id, {
        id, post_id: postId, body, author, author_id: authorId,
        reply_to_id: replyToId, reply_to_author: replyToAuthor,
        origin: "local", created_at: createdAt,
      });
      return { rows: [], changes: 1 };
    }
    if (sql.includes("count(*) AS total FROM post_comments")) {
      const postId = args[0];
      const total = [...this.comments.values()].filter((row) => row.post_id === postId).length;
      return { rows: [{ total }], changes: 0 };
    }
    if (sql.includes("FROM post_comments_snapshot")) {
      const [id, postId] = args;
      const row = this.commentsSnapshot.get(id);
      if (!row || row.post_id !== postId) return { rows: [], changes: 0 };
      return { rows: [{ id: row.id, author: row.author }], changes: 0 };
    }
    if (sql.includes("FROM post_comments")) {
      const [id, postId] = args;
      const row = this.comments.get(id);
      if (!row || row.post_id !== postId) return { rows: [], changes: 0 };
      return { rows: [{ id: row.id, author: row.author }], changes: 0 };
    }
    if (sql.includes("INSERT INTO post_boosts")) {
      const [id, postId, body, author, authorId, createdAt] = args;
      const key = `${postId}\u0000${authorId}`;
      if (this.boosts.has(key)) return { rows: [], changes: 0 };
      this.boosts.set(key, {
        id, post_id: postId, body, author, author_id: authorId, origin: "local", created_at: createdAt,
      });
      return { rows: [], changes: 1 };
    }
    if (sql.includes("FROM post_boosts_snapshot")) {
      const [postId, authorId] = args;
      return { rows: this.boostsSnapshot.has(`${postId}\u0000${authorId}`) ? [{ one: 1 }] : [], changes: 0 };
    }
    if (sql.includes("INSERT INTO sponsor_entries")) {
      const [id, owner, name, amount, kind, note, anonymous, createdAt] = args;
      if (this.sponsors.has(id)) return { rows: [], changes: 0 };
      this.sponsors.set(id, {
        id, owner, name, amount_yuan: amount, token_count: 0, kind, note,
        anonymous, hidden: 0, source: "edge", created_at: createdAt,
      });
      return { rows: [], changes: 1 };
    }
    if (sql.includes("FROM sponsor_entries_snapshot")) {
      const [owner, kind, amount, since] = args;
      const rows = [...this.sponsorsSnapshot.values()].filter((row) => row.owner === owner
        && row.kind === kind && Number(row.amount_exact) === Number(amount) && row.created_at > since);
      return { rows: rows.length > 0 ? [{ id: rows[0].id }] : [], changes: 0 };
    }
    if (sql.includes("FROM sponsor_entries")) {
      const [owner, kind, amount, since] = args;
      const rows = [...this.sponsors.values()].filter((row) => row.owner === owner
        && row.kind === kind && Number(row.amount_yuan) === Number(amount)
        && row.hidden === 0 && row.created_at > since);
      return { rows: rows.length > 0 ? [{ id: rows[0].id }] : [], changes: 0 };
    }
    return { rows: [], changes: 0 };
  }

  /** 投影里的一条帖子（历史帖子只有这一份）。 */
  seedSnapshotPost(id, { locked = 0, comments = 0 } = {}) {
    this.postsSnapshot.set(id, { id, locked, comments });
    return id;
  }

  /** 投影里的一层楼（用于引用回复）。 */
  seedSnapshotComment(id, { postId = "7", author = "老楼" } = {}) {
    this.commentsSnapshot.set(id, { id, post_id: postId, author });
    return id;
  }

  /** 直接铺一行历史 boost / 赞助（只为测「已存在」「重复」，不经过端点）。 */
  seedBoost(postId, authorId) {
    this.boostsSnapshot.add(`${postId}\u0000${authorId}`);
  }

  seedSnapshotSponsor(id, { owner = USER_ID, kind = "money", amount = 8.8, createdAt = Date.now() } = {}) {
    this.sponsorsSnapshot.set(id, { id, owner, kind, amount_exact: amount, created_at: utcMicros(createdAt) });
  }

  /** 直接铺一行本地赞助（测 24 小时内重复命中本地表那一路）。 */
  seedSponsor({ owner = USER_ID, kind = "money", amount = 8.8, createdAt = Date.now(), hidden = 0 } = {}) {
    const id = "1800000000000009";
    this.sponsors.set(id, {
      id, owner, name: "", amount_yuan: amount, token_count: 0, kind, note: "",
      anonymous: 0, hidden, source: "edge", created_at: utcMicros(createdAt),
    });
    return id;
  }
}

function env(db, overrides = {}) {
  return { DB: db, IDENTITY_HMAC_SECRET: SECRET, ...overrides };
}

function call(db, path, { method = "POST", token = TOKEN, body, ip = IP, opts = {}, contentType = "application/json" } = {}) {
  const headers = {};
  if (contentType !== null) headers["Content-Type"] = contentType;
  if (token !== null) headers.Authorization = `Bearer ${token}`;
  if (ip !== null) headers["CF-Connecting-IP"] = ip;
  const request = new Request(`https://edge.test${path}`, {
    method,
    headers,
    body: body === undefined ? undefined : JSON.stringify(body),
  });
  return postWrite(request, env(db, opts));
}

const POSTS = "/api/v1/posts";
const COMMENTS = "/api/v1/post-comments";
const BOOSTS = "/api/v1/post-boosts";
const SPONSORS = "/api/v1/sponsor-entries";

// 一条刚好超过 100 字符的正文（发帖门槛是「必须大于 100 字符」）。
const LONG_BODY = "字".repeat(101);

describe("post write routes", () => {
  it("answers null for a path it does not serve", async () => {
    const db = new FakeD1();
    for (const path of ["/api/v1/posts/1", "/api/v1/comments", "/api/v1/package-additions"]) {
      expect(await postWrite(new Request(`https://edge.test${path}`, { method: "POST" }), env(db))).toBeNull();
    }
  });

  it("answers null on GET so the snapshot read side keeps serving", async () => {
    const db = new FakeD1();
    for (const path of [POSTS, COMMENTS, BOOSTS, SPONSORS]) {
      expect(await postWrite(new Request(`https://edge.test${path}`, { method: "GET" }), env(db))).toBeNull();
    }
  });

  it("answers 405 on a method it does not serve, without touching D1", async () => {
    const db = new FakeD1();
    const response = await postWrite(new Request(`https://edge.test${POSTS}`, { method: "DELETE" }), env(db));
    expect(response.status).toBe(405);
    expect(response.headers.get("Allow")).toBe("GET, POST");
  });

  it("refuses a body that is not JSON and one that does not parse", async () => {
    const db = new FakeD1();
    const wrongType = await call(db, POSTS, { body: { p_title: "标题" }, contentType: "text/plain" });
    expect(wrongType.status).toBe(415);
    expect(await wrongType.json()).toEqual({ error: "unsupported_media_type" });

    const broken = await postWrite(
      new Request(`https://edge.test${POSTS}`, {
        method: "POST",
        headers: { "Content-Type": "application/json", Authorization: `Bearer ${TOKEN}` },
        body: "{",
      }),
      env(db),
    );
    expect(broken.status).toBe(400);
    expect(await broken.json()).toEqual({ error: "invalid_json" });
  });

  it("fails closed when the identity secret is missing", async () => {
    const db = new FakeD1();
    const response = await call(db, POSTS, { body: { p_title: "标题", p_body: LONG_BODY }, opts: { IDENTITY_HMAC_SECRET: "short" } });
    expect(response.status).toBe(503);
    expect(await response.json()).toEqual({ error: "identity_not_configured" });
    expect(db.posts.size).toBe(0);
  });
});

describe("posting a thread", () => {
  it("refuses an unauthenticated write before touching D1", async () => {
    const db = new FakeD1();
    const response = await call(db, POSTS, { token: null, body: { p_title: "标题", p_body: LONG_BODY } });

    expect(response.status).toBe(401);
    expect(await response.json()).toEqual({ error: "identity_required" });
    expect(db.posts.size).toBe(0);
  });

  it("refuses a banned principal", async () => {
    const db = new FakeD1({ banned: true });
    const response = await call(db, POSTS, { body: { p_title: "标题", p_body: LONG_BODY } });

    expect(response.status).toBe(403);
    expect(await response.json()).toEqual({ error: "banned" });
    expect(db.posts.size).toBe(0);
  });

  it("rejects malformed fields and names the field", async () => {
    const db = new FakeD1();
    for (const [body, field] of [
      [{ p_title: 42, p_body: LONG_BODY }, "title"],
      [{ p_title: "标题", p_body: ["不是字符串"] }, "body"],
      [{ p_title: "标题", p_body: LONG_BODY, p_tags: "不是数组" }, "tags"],
      [{ p_title: "标题", p_body: LONG_BODY, p_tags: ["ok", 7] }, "tags"],
    ]) {
      const response = await call(db, POSTS, { body });
      expect(response.status).toBe(400);
      expect(await response.json()).toEqual({ error: "invalid_body", field });
    }
    expect(db.posts.size).toBe(0);
  });

  it("复刻 100 字符门槛：正文刚好 100 字符被拒，101 字符才收", async () => {
    const db = new FakeD1();
    const tooShort = await call(db, POSTS, { body: { p_title: "标题", p_body: "字".repeat(100) } });

    // 原函数回的是 `{ok:false,error}`，不是 HTTP 错误：客户端只在 2xx 时读正文，做成 4xx 会把
    // 「正文太短」这句话丢掉。所以这里断言 200 + 那句话 + 一行都没写。
    expect(tooShort.status).toBe(200);
    expect(await tooShort.json()).toEqual({ ok: false, error: "正文太短，至少写满 100 字再发" });
    expect(db.posts.size).toBe(0);

    const ok = await call(db, POSTS, { body: { p_title: "标题", p_body: LONG_BODY } });
    expect(ok.status).toBe(200);
    expect(db.posts.size).toBe(1);
  });

  it("counts characters, not UTF-16 units, for the 100-character rule", async () => {
    const db = new FakeD1();
    // 60 个 emoji = 60 个字符（JS 的 .length 会算成 120）：必须被拒。
    const response = await call(db, POSTS, { body: { p_title: "标题", p_body: "🙂".repeat(60) } });

    expect(await response.json()).toEqual({ ok: false, error: "正文太短，至少写满 100 字再发" });
    expect(db.posts.size).toBe(0);
  });

  it("answers JSON null for a blank title, like post_add", async () => {
    const db = new FakeD1();
    const response = await call(db, POSTS, { body: { p_title: "   ", p_body: LONG_BODY } });

    expect(response.status).toBe(200);
    expect(await response.text()).toBe("null");
    expect(db.posts.size).toBe(0);
  });

  it("stores the post and answers {id}, with tags normalized like post_add", async () => {
    const db = new FakeD1();
    const response = await call(db, POSTS, {
      body: {
        p_title: "  标题  ",
        p_body: `  ${LONG_BODY}  `,
        p_author: "Alice",
        p_category: " 闲聊 ",
        p_tags: [" 标签一 ", "标签一", "", "标签二", "标签三", "标签四", "标签五", "标签六"],
      },
    });

    expect(response.status).toBe(200);
    const answer = await response.json();
    expect(answer.id).toBeGreaterThan(0);

    const row = db.posts.get(String(answer.id));
    expect(row).toMatchObject({
      title: "标题",
      author: "Alice",
      author_id: USER_ID,
      category: "闲聊",
      pinned: 0,
      locked: 0,
      origin: "local",
    });
    // 正文不 trim（只有 100 字那道闸 btrim 一次），标签去空去重、每个截 20 字、最多 5 个。
    expect(row.body).toBe(`  ${LONG_BODY}  `);
    expect(JSON.parse(row.tags_json)).toEqual(["标签一", "标签二", "标签三", "标签四", "标签五"]);
  });

  it("refuses a second post from the same identity within the minute", async () => {
    const db = new FakeD1();
    const first = await call(db, POSTS, { body: { p_title: "标题", p_body: LONG_BODY } });
    expect((await first.json()).id).toBeGreaterThan(0);

    const second = await call(db, POSTS, { body: { p_title: "又一个标题", p_body: LONG_BODY } });
    expect(second.status).toBe(200);
    expect(await second.json()).toEqual({ ok: false, error: "刚发过一帖，等一分钟再发" });
    expect(db.posts.size).toBe(1);
  });

  it("rate limits the 4th post in the same minute across identities", async () => {
    const db = new FakeD1();
    // 三个身份轮着发，各自的 principal 计数只有 1，唯一被打满的是同一个 IP（post_add = 3/min）。
    for (const token of [TOKEN, OTHER_TOKEN, THIRD_TOKEN]) {
      const ok = await call(db, POSTS, { token, body: { p_title: "标题", p_body: LONG_BODY } });
      expect(ok.status).toBe(200);
    }
    expect(db.posts.size).toBe(3);

    const limited = await call(db, POSTS, { body: { p_title: "第四篇", p_body: LONG_BODY } });
    expect(limited.status).toBe(429);
    const body = await limited.json();
    expect(body.error).toBe("rate_limited");
    expect(body.retryAfter).toBeGreaterThanOrEqual(1);
    expect(body.retryAfter).toBeLessThanOrEqual(60);
    expect(db.posts.size).toBe(3);
  });
});

describe("replying to a thread", () => {
  it("refuses an unauthenticated reply", async () => {
    const db = new FakeD1();
    db.seedSnapshotPost("7");
    const response = await call(db, COMMENTS, { token: null, body: { p_post_id: 7, p_body: "好的" } });

    expect(response.status).toBe(401);
    expect(db.comments.size).toBe(0);
  });

  it("refuses a banned principal", async () => {
    const db = new FakeD1({ banned: true });
    db.seedSnapshotPost("7");
    const response = await call(db, COMMENTS, { body: { p_post_id: 7, p_body: "好的" } });

    expect(response.status).toBe(403);
    expect(db.comments.size).toBe(0);
  });

  it("rejects a missing or malformed post id", async () => {
    const db = new FakeD1();
    for (const body of [{}, { p_post_id: "0" }, { p_post_id: "abc" }]) {
      const response = await call(db, COMMENTS, { body });
      expect(response.status).toBe(400);
      expect(await response.json()).toEqual({ error: "invalid_body", field: "postId" });
    }
    expect(db.comments.size).toBe(0);
  });

  it("answers 这个帖子不在了 for a post nobody knows", async () => {
    const db = new FakeD1();
    const response = await call(db, COMMENTS, { body: { p_post_id: 999, p_body: "好的" } });

    expect(response.status).toBe(200);
    expect(await response.json()).toEqual({ ok: false, error: "这个帖子不在了" });
    expect(db.comments.size).toBe(0);
  });

  it("refuses a locked post", async () => {
    const db = new FakeD1();
    db.seedSnapshotPost("7", { locked: 1 });
    const response = await call(db, COMMENTS, { body: { p_post_id: 7, p_body: "好的" } });

    expect(await response.json()).toEqual({ ok: false, error: "这个帖子已经锁了，回不了" });
    expect(db.comments.size).toBe(0);
  });

  it("refuses an empty reply", async () => {
    const db = new FakeD1();
    db.seedSnapshotPost("7");
    const response = await call(db, COMMENTS, { body: { p_post_id: 7, p_body: "   " } });

    expect(await response.json()).toEqual({ ok: false, error: "回帖不能是空的" });
    expect(db.comments.size).toBe(0);
  });

  it("接受短回帖：100 字门槛只管发帖", async () => {
    const db = new FakeD1();
    db.seedSnapshotPost("7");
    const response = await call(db, COMMENTS, { body: { p_post_id: 7, p_body: "谢谢" } });

    expect(response.status).toBe(200);
    expect((await response.json()).id).toBeGreaterThan(0);
    expect(db.comments.size).toBe(1);
  });

  it("answers {id, comments, reply_to_id, reply_to_author} with the snapshot count as baseline", async () => {
    const db = new FakeD1();
    db.seedSnapshotPost("7", { comments: 5 });
    const response = await call(db, COMMENTS, { body: { p_post_id: 7, p_body: "一楼", p_author: "Bob" } });

    expect(response.status).toBe(200);
    const answer = await response.json();
    expect(answer.comments).toBe(6);
    expect(answer.reply_to_id).toBeNull();
    expect(answer.reply_to_author).toBe("");
    expect(db.comments.get(String(answer.id))).toMatchObject({
      post_id: "7", body: "一楼", author: "Bob", author_id: USER_ID, origin: "local",
    });
  });

  it("attaches a quote that belongs to the same post and drops one that does not", async () => {
    const db = new FakeD1();
    db.seedSnapshotPost("7");
    // 投影里被引用的那一层楼（历史回帖只有投影这一份）。
    const quoted = db.seedSnapshotComment("31", { postId: "7", author: "老楼" });

    const samePost = await call(db, COMMENTS, { body: { p_post_id: 7, p_body: "回复", p_reply_to_id: quoted } });
    const sameAnswer = await samePost.json();
    expect(sameAnswer.reply_to_id).toBe(31);
    expect(sameAnswer.reply_to_author).toBe("老楼");

    // 换一条帖子：引用对不上（那一楼属于 7），落成「不是回复」，回帖照收。
    db.seedSnapshotPost("8");
    const wrongPost = await call(db, COMMENTS, { body: { p_post_id: 8, p_body: "回复", p_reply_to_id: 31 } });
    const wrongAnswer = await wrongPost.json();
    expect(wrongAnswer.reply_to_id).toBeNull();
    expect(wrongAnswer.reply_to_author).toBe("");
    expect(db.comments.size).toBe(2);
  });

  it("quotes a floor that was written on this edge (local lookup path)", async () => {
    const db = new FakeD1();
    db.seedSnapshotPost("7");
    const floor = await (await call(db, COMMENTS, { body: { p_post_id: 7, p_body: "一楼", p_author: "老楼" } })).json();

    const response = await call(db, COMMENTS, { body: { p_post_id: 7, p_body: "引用一楼", p_reply_to_id: floor.id } });
    const answer = await response.json();
    expect(answer.reply_to_id).toBe(floor.id);
    expect(answer.reply_to_author).toBe("老楼");
  });

  it("counts a reply to a post that only exists locally", async () => {
    const db = new FakeD1();
    const created = await (await call(db, POSTS, { body: { p_title: "标题", p_body: LONG_BODY } })).json();
    const response = await call(db, COMMENTS, { body: { p_post_id: created.id, p_body: "自己回自己" } });

    expect((await response.json()).comments).toBe(1);
  });

  it("rate limits the 21st reply in the same minute", async () => {
    const db = new FakeD1();
    db.seedSnapshotPost("7");
    for (let index = 0; index < 20; index += 1) {
      const ok = await call(db, COMMENTS, { body: { p_post_id: 7, p_body: `第 ${index} 楼` } });
      expect(ok.status).toBe(200);
    }

    const limited = await call(db, COMMENTS, { body: { p_post_id: 7, p_body: "第 21 楼" } });
    expect(limited.status).toBe(429);
    expect((await limited.json()).error).toBe("rate_limited");
    expect(db.comments.size).toBe(20);
  });
});

describe("boosting a thread", () => {
  it("refuses an unauthenticated boost", async () => {
    const db = new FakeD1();
    db.seedSnapshotPost("7");
    const response = await call(db, BOOSTS, { token: null, body: { p_post_id: 7, p_body: "顶" } });

    expect(response.status).toBe(401);
    expect(db.boosts.size).toBe(0);
  });

  it("refuses a banned principal", async () => {
    const db = new FakeD1({ banned: true });
    db.seedSnapshotPost("7");
    const response = await call(db, BOOSTS, { body: { p_post_id: 7, p_body: "顶" } });

    expect(response.status).toBe(403);
    expect(db.boosts.size).toBe(0);
  });

  it("rejects a missing post id", async () => {
    const db = new FakeD1();
    const response = await call(db, BOOSTS, { body: { p_body: "顶" } });

    expect(response.status).toBe(400);
    expect(await response.json()).toEqual({ error: "invalid_body", field: "postId" });
  });

  it("answers no_post / empty / too_long with the reasons the client parses", async () => {
    const db = new FakeD1();
    db.seedSnapshotPost("7");

    const noPost = await call(db, BOOSTS, { body: { p_post_id: 999, p_body: "顶" } });
    expect(await noPost.json()).toEqual({ ok: false, reason: "no_post" });

    const empty = await call(db, BOOSTS, { body: { p_post_id: 7, p_body: "  " } });
    expect(await empty.json()).toEqual({ ok: false, reason: "empty" });

    const tooLong = await call(db, BOOSTS, { body: { p_post_id: 7, p_body: "顶".repeat(41) } });
    expect(await tooLong.json()).toEqual({ ok: false, reason: "too_long" });

    expect(db.boosts.size).toBe(0);
  });

  it("records one boost per (post, identity) and answers already on the second", async () => {
    const db = new FakeD1();
    db.seedSnapshotPost("7");

    const first = await call(db, BOOSTS, { body: { p_post_id: 7, p_body: "顶一下", p_author: "Bob" } });
    expect(first.status).toBe(200);
    expect(await first.json()).toEqual({ ok: true });
    expect(db.boosts.size).toBe(1);

    const again = await call(db, BOOSTS, { body: { p_post_id: 7, p_body: "再顶一次" } });
    expect(again.status).toBe(200);
    expect(await again.json()).toEqual({ ok: false, reason: "already" });
    expect(db.boosts.size).toBe(1);
  });

  it("treats a boost that already exists in the projection as already", async () => {
    const db = new FakeD1();
    db.seedSnapshotPost("7");
    db.seedBoost("7", USER_ID);

    const response = await call(db, BOOSTS, { body: { p_post_id: 7, p_body: "顶" } });
    expect(await response.json()).toEqual({ ok: false, reason: "already" });
    expect(db.boosts.size).toBe(0);
  });

  it("rate limits the 41st boost in the same minute", async () => {
    const db = new FakeD1();
    db.seedSnapshotPost("7");
    for (let index = 0; index < 40; index += 1) {
      const ok = await call(db, BOOSTS, { body: { p_post_id: 7, p_body: "顶" } });
      expect(ok.status).toBe(200);
    }

    const limited = await call(db, BOOSTS, { body: { p_post_id: 7, p_body: "顶" } });
    expect(limited.status).toBe(429);
    expect((await limited.json()).error).toBe("rate_limited");
  });
});

describe("sponsor wall entries", () => {
  it("refuses an unauthenticated entry", async () => {
    const db = new FakeD1();
    const response = await call(db, SPONSORS, {
      token: null,
      body: { p_amount_yuan: 6.66, p_kind: "money", p_name: "某" },
    });

    expect(response.status).toBe(401);
    expect(db.sponsors.size).toBe(0);
  });

  it("refuses a banned principal", async () => {
    const db = new FakeD1({ banned: true });
    const response = await call(db, SPONSORS, { body: { p_amount_yuan: 6.66, p_kind: "money" } });

    expect(response.status).toBe(403);
    expect(db.sponsors.size).toBe(0);
  });

  it("rejects an amount it cannot read", async () => {
    const db = new FakeD1();
    const response = await call(db, SPONSORS, { body: { p_amount_yuan: "不是钱", p_kind: "money" } });

    expect(response.status).toBe(400);
    expect(await response.json()).toEqual({ error: "invalid_body", field: "amount" });
  });

  it("records the entry with today's Supabase parameter names and answers {id, duplicate}", async () => {
    const db = new FakeD1();
    const response = await call(db, SPONSORS, {
      body: {
        p_amount_yuan: 8.8,
        p_kind: "money",
        p_name: "  微信名 ",
        p_note: " 加油 ",
        p_anonymous: false,
        p_owner: "自报的号码",
      },
    });

    expect(response.status).toBe(200);
    const answer = await response.json();
    expect(answer.duplicate).toBe(false);
    expect(answer.id).toBeGreaterThan(0);
    // 自报的 p_owner 一律不认：owner 只取 token 解析出来的 principal。
    expect(db.sponsors.get(String(answer.id))).toMatchObject({
      owner: USER_ID, name: "微信名", note: "加油", kind: "money", anonymous: 0, hidden: 0,
    });
    expect(db.sponsors.get(String(answer.id)).amount_yuan).toBeCloseTo(8.8, 5);
  });

  it("answers null for a money entry whose amount rounds to 0", async () => {
    const db = new FakeD1();
    const response = await call(db, SPONSORS, { body: { p_amount_yuan: 0, p_kind: "money" } });

    expect(response.status).toBe(200);
    expect(await response.text()).toBe("null");
    expect(db.sponsors.size).toBe(0);
  });

  it("records an ai entry with no money attached", async () => {
    const db = new FakeD1();
    const response = await call(db, SPONSORS, { body: { p_amount_yuan: 500, p_kind: "ai", p_name: "x" } });

    const answer = await response.json();
    expect(db.sponsors.get(String(answer.id))).toMatchObject({ kind: "ai", amount_yuan: 0 });
  });

  it("counts the same entry twice inside 24 hours as duplicate", async () => {
    const db = new FakeD1();
    const first = await (await call(db, SPONSORS, { body: { p_amount_yuan: 8.8, p_kind: "money" } })).json();

    const again = await call(db, SPONSORS, { body: { p_amount_yuan: 8.8, p_kind: "money" } });
    expect(await again.json()).toEqual({ id: first.id, duplicate: true });
    expect(db.sponsors.size).toBe(1);
  });

  it("treats a hidden or older-than-24h entry as new", async () => {
    const hidden = new FakeD1();
    hidden.seedSponsor({ amount: 8.8, hidden: 1 });
    const afterHidden = await call(hidden, SPONSORS, { body: { p_amount_yuan: 8.8, p_kind: "money" } });
    expect((await afterHidden.json()).duplicate).toBe(false);
    expect(hidden.sponsors.size).toBe(2);

    const old = new FakeD1();
    old.seedSponsor({ amount: 8.8, createdAt: Date.now() - 25 * 60 * 60 * 1000 });
    const afterOld = await call(old, SPONSORS, { body: { p_amount_yuan: 8.8, p_kind: "money" } });
    expect((await afterOld.json()).duplicate).toBe(false);
  });

  it("rate limits the 7th entry in the same minute", async () => {
    const db = new FakeD1();
    for (let index = 1; index <= 6; index += 1) {
      const ok = await call(db, SPONSORS, { body: { p_amount_yuan: index, p_kind: "money" } });
      expect(ok.status).toBe(200);
    }

    const limited = await call(db, SPONSORS, { body: { p_amount_yuan: 7, p_kind: "money" } });
    expect(limited.status).toBe(429);
    expect((await limited.json()).error).toBe("rate_limited");
    expect(db.sponsors.size).toBe(6);
  });
});
