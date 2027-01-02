import { describe, expect, it } from "vitest";
import { readInbox } from "./inbox-read.js";
import { hmacFingerprint } from "./identity.js";

// FakeD1：只证明「分支、参数绑定、行形状、合并与游标语义」。
// SQL 的语法/约束/索引路径由真引擎证明 —— `session-tasks/inbox-read-probe.mjs` 用 `node:sqlite`
// （与 D1 同引擎）跑 `INBOX_SQL` / `SUMMARY_SQL` 的**原文**。这里是它的 JS 镜像，镜像与原文如果
// 分道扬镳，探针会先炸（它跑原文）。
const SECRET = "fixture-inbox-identity-hmac-secret-at-least-32";
const TOKEN = "inbox-fixture-token-value";
const UNKNOWN_TOKEN = "inbox-fixture-token-nobody";
const ME = "10001";
const MY_NAME = "小明";
const OTHER = "10002";
const OTHER2 = "10003";

const stamp = (second) => `2026-12-16T00:00:${String(second).padStart(2, "0")}.000000Z`;

// 夹具：本地写（author_id 是身份号）与上游投影（影子评论只有 author 名字）各一份。
function tables() {
  return {
    // kind/target/parent/author/authorId/body/createdAt
    comments: [
      { id: "9001", kind: "plan", target: "56", parent: null, author: MY_NAME, authorId: ME, body: "我写的评论", createdAt: stamp(3) },
      { id: "9003", kind: "plan", target: "56", parent: "9101", author: "小红", authorId: OTHER, body: "回我的影子评论", createdAt: stamp(11) },
      { id: "9004", kind: "plan", target: "55", parent: null, author: "小红", authorId: OTHER, body: "评论我的本地方案", createdAt: stamp(12) },
      { id: "9005", kind: "plan", target: "57", parent: null, author: MY_NAME, authorId: ME, body: "我评论别人的方案", createdAt: stamp(14) },
      { id: "9006", kind: "plan", target: "56", parent: "9004", author: "小刚", authorId: OTHER2, body: "别人回别人", createdAt: stamp(15) },
    ],
    shadow: [
      { id: "9101", kind: "plan", target: "56", parent: null, author: MY_NAME, body: "我在上游写的评论", createdAt: stamp(4) },
      { id: "9100", kind: "plan", target: "56", parent: "9001", author: "小红", body: "影子回复我的本地评论", createdAt: stamp(10) },
      { id: "9102", kind: "plan", target: "56", parent: null, author: "小红", body: "评论我的上游方案", createdAt: stamp(13) },
    ],
    likesSnapshot: [
      { commentId: "9001", voter: OTHER, createdAt: stamp(19) },
    ],
    hiddenLikes: new Set(),
    likes: [
      { commentId: "9001", voter: OTHER, createdAt: stamp(20) },
      { commentId: "9001", voter: OTHER2, createdAt: stamp(21) },
      { commentId: "9001", voter: ME, createdAt: stamp(22) },
      { commentId: "9101", voter: OTHER, createdAt: stamp(23) },
    ],
    plans: [
      { id: "55", owner: ME, title: "本地方案", note: "本地方案的说明" },
      { id: "57", owner: OTHER, title: "别人的方案", note: "" },
    ],
    plansSnapshot: [{ id: "56", owner: ME, title: "上游方案", note: "上游方案的说明" }],
    votes: [
      { planId: "55", voter: OTHER, createdAt: stamp(30) },
      { planId: "55", voter: OTHER2, createdAt: stamp(31) },
      { planId: "55", voter: ME, createdAt: stamp(32) },
      { planId: "56", voter: OTHER, createdAt: stamp(33) },
      { planId: "57", voter: OTHER, createdAt: stamp(34) },
    ],
    votesSnapshot: [],
    posts: [{ id: "66", authorId: ME, title: "我的本地帖" }],
    postsSnapshot: [{ id: "67", authorId: ME, title: "我的上游帖" }],
    postComments: [
      { id: "7001", postId: "66", author: "小红", authorId: OTHER, body: "回我的本地帖", createdAt: stamp(40) },
      { id: "7002", postId: "66", author: MY_NAME, authorId: ME, body: "我自己回自己", createdAt: stamp(41) },
    ],
    postCommentsSnapshot: [
      { id: "7100", postId: "67", author: "小红", authorId: OTHER, body: "回我的上游帖", createdAt: stamp(42) },
    ],
    boosts: [{ id: "8001", postId: "66", author: "小红", authorId: OTHER, body: "顶本地帖", createdAt: stamp(50) }],
    boostsSnapshot: [{ id: "8100", postId: "67", author: "小红", authorId: OTHER, body: "顶上游帖", createdAt: stamp(51) }],
    principals: { [ME]: MY_NAME, [OTHER]: "小红", [OTHER2]: "小刚" },
    airports: [],
    airportsSnapshot: [],
    recommendations: [],
    recommendationsSnapshot: [],
    tombstones: [],
    hiddenComments: [],
    hiddenBoosts: [],
    tokens: {},
    inboxSeen: new Map(),
    inboxSeenKinds: new Map(),
    inboxClear: new Map(),
  };
}

const byId = (rows) => new Map(rows.map((row) => [row.id, row]));

/** 所有评论（本地 + 影子），附带 `source` 与「是不是我写的」。 */
function allComments(t) {
  const visible = (row) => !row.deletedAt && !row.deleted_at && !t.hiddenComments.includes(row.id);
  return [
    ...t.comments.filter(visible).map((row) => ({ ...row, source: "local" })),
    ...t.shadow.filter(visible).map((row) => ({ ...row, source: "shadow" })),
  ];
}

function mineComments(t) {
  return allComments(t).filter((row) => {
    if (row.source === "local") return row.authorId === ME;
    // 影子行优先按 author_id 认，只有认不出（空串）的历史行才退回显示名。
    return row.authorId ? row.authorId === ME : row.author === MY_NAME;
  });
}

function mineIds(t) {
  return new Set(mineComments(t).map((row) => row.id));
}

function minePlans(t) {
  const merged = new Map();
  const visible = (plan) => plan.owner === ME && !t.tombstones.includes(`plan:${plan.id}`);
  for (const row of [...t.plans, ...t.plansSnapshot].filter(visible)) merged.set(row.id, row);
  return merged;
}

function minePosts(t) {
  const merged = new Map();
  const visible = (post) => post.authorId === ME && !t.tombstones.includes(`post:${post.id}`);
  for (const row of [...t.posts, ...t.postsSnapshot].filter(visible)) merged.set(row.id, row);
  return merged;
}

const actorOf = (row) => (row.source === "shadow" ? "" : row.authorId ?? "");

function replyRows(t) {
  const parents = byId(allComments(t));
  const keep = mineIds(t);
  return allComments(t)
    .filter((row) => row.parent && keep.has(row.parent))
    .filter((row) => !mineComments(t).some((mine) => mine.id === row.id))
    .map((row) => ({
      src_id: row.id,
      kind: row.kind ?? "plan",
      target: row.target ?? "",
      body: row.body,
      parent_body: parents.get(row.parent)?.body ?? "",
      created_at: row.createdAt,
      actor: actorOf(row),
      author_name: row.author ?? "",
      title: "",
    }));
}

function planCommentRows(t) {
  const plans = minePlans(t);
  const keep = mineIds(t);
  return allComments(t)
    .filter((row) => row.kind === "plan" && plans.has(row.target))
    // 回我的那一层算 reply，不算 plan_comment（否则同一条会进两栏、未读数各加一）。
    .filter((row) => !(row.parent && keep.has(row.parent)))
    .filter((row) => !mineComments(t).some((mine) => mine.id === row.id))
    .map((row) => ({
      src_id: row.id,
      kind: "plan",
      target: row.target,
      body: row.body,
      parent_body: "",
      created_at: row.createdAt,
      actor: actorOf(row),
      author_name: row.author ?? "",
      title: plans.get(row.target)?.title ?? "",
    }));
}

function commentHeartRows(t) {
  const mine = byId(mineComments(t));
  const effective = new Map();
  for (const like of t.likesSnapshot ?? []) {
    if (!t.hiddenLikes?.has(`${like.commentId}\u0000${like.voter}`)) {
      effective.set(`${like.commentId}\u0000${like.voter}`, like);
    }
  }
  for (const like of t.likes) effective.set(`${like.commentId}\u0000${like.voter}`, like);
  const folded = new Map();
  for (const like of effective.values()) {
    if (!mine.has(like.commentId) || like.voter === ME) continue;
    const entry = folded.get(like.commentId) ?? { likes: 0, lastAt: "", actor: "" };
    entry.likes += 1;
    if (like.createdAt >= entry.lastAt) {
      entry.lastAt = like.createdAt;
      entry.actor = like.voter;
    }
    folded.set(like.commentId, entry);
  }
  return [...folded].map(([id, entry]) => {
    const comment = mine.get(id);
    return {
      src_id: id,
      kind: comment?.kind ?? "plan",
      target: comment?.target ?? "",
      body: comment?.body ?? "",
      parent_body: "",
      created_at: entry.lastAt,
      actor: entry.actor,
      author_name: "",
      title: "",
      likes: entry.likes,
    };
  });
}

function planHeartRows(t) {
  const plans = minePlans(t);
  const effective = new Map();
  for (const vote of t.votesSnapshot ?? []) {
    effective.set(`${vote.planId}\u0000${vote.voter}`, vote);
  }
  // Local rows override the snapshot for the same voter key (including an inactive row).
  for (const vote of t.votes) effective.set(`${vote.planId}\u0000${vote.voter}`, vote);
  const folded = new Map();
  for (const vote of effective.values()) {
    if (!plans.has(vote.planId) || vote.voter === ME) continue;
    if (vote.active === 0 || vote.active === false) continue;
    const entry = folded.get(vote.planId) ?? { likes: 0, lastAt: "", actor: "" };
    entry.likes += 1;
    if (vote.createdAt >= entry.lastAt) {
      entry.lastAt = vote.createdAt;
      entry.actor = vote.voter;
    }
    folded.set(vote.planId, entry);
  }
  return [...folded].map(([id, entry]) => ({
    src_id: id,
    kind: "plan",
    target: id,
    body: plans.get(id)?.note ?? "",
    parent_body: "",
    created_at: entry.lastAt,
    actor: entry.actor,
    author_name: "",
    title: plans.get(id)?.title ?? "",
    likes: entry.likes,
  }));
}

function postKids(t, source) {
  const posts = minePosts(t);
  const visible = (row) => source === "reply"
    ? !t.tombstones.includes(`post_comment:${row.id}`)
    : !t.hiddenBoosts.includes(row.id);
  const rows = source === "reply" ? [...t.postComments, ...t.postCommentsSnapshot] : [...t.boosts, ...t.boostsSnapshot];
  return rows
    .filter(visible)
    .filter((row) => posts.has(row.postId) && row.authorId !== ME)
    .map((row) => ({
      src_id: row.id,
      kind: "post",
      target: row.postId,
      body: row.body,
      parent_body: "",
      created_at: row.createdAt,
      actor: row.authorId,
      author_name: row.author,
      title: posts.get(row.postId)?.title ?? "",
    }));
}

const KIND_ROWS = {
  reply: replyRows,
  plan_comment: planCommentRows,
  comment_heart: commentHeartRows,
  plan_heart: planHeartRows,
  post_reply: (t) => postKids(t, "reply"),
  post_boost: (t) => postKids(t, "boost"),
};

function windowRows(rows, cursor, cleared, limit, offset) {
  return rows
    .filter((row) => (!cursor || row.created_at < cursor) && (!cleared || row.created_at > cleared))
    .sort((left, right) => (left.created_at < right.created_at ? 1 : left.created_at > right.created_at ? -1 : 0)
      || (left.src_id < right.src_id ? 1 : left.src_id > right.src_id ? -1 : 0))
    .slice(offset, offset + limit);
}

class FakeInboxD1 {
  constructor(fixture = tables()) {
    this.t = fixture;
    this.calls = [];
  }

  prepare(sql) {
    const db = this;
    let args = [];
    const respond = () => {
      db.calls.push({ sql, args });
      if (sql.includes("DELETE FROM inbox_summary_cache")) {
        return { results: [], success: true, meta: { changes: 1 } };
      }
      if (sql.includes("FROM inbox_summary_cache")) return null;
      if (sql.includes("INSERT INTO inbox_summary_cache")) {
        return { results: [], success: true, meta: { changes: 1 } };
      }
      if (sql.includes("INSERT INTO inbox_clear")) {
        const [userId, clearedAt] = args;
        const previous = db.t.inboxClear.get(String(userId));
        if (!previous || clearedAt > previous) db.t.inboxClear.set(String(userId), clearedAt);
        return { results: [], success: true, meta: { changes: 1 } };
      }
      if (sql.includes("FROM inbox_clear")) {
        const clearedAt = db.t.inboxClear.get(String(args[0]));
        return clearedAt ? { cleared_at: clearedAt } : null;
      }
      if (sql.includes("identity_credential_fingerprint")) {
        const token = db.t.tokens[args[0]];
        return token ? { user_id: token.userId, display_name: token.displayName } : null;
      }
      if (sql.includes("FROM inbox_seen_kinds WHERE user_id")) {
        const userId = String(args[0]);
        const rows = [];
        for (const [key, seenAt] of db.t.inboxSeenKinds) {
          const [owner, kind] = key.split("\u0000");
          if (owner === userId) rows.push({ kind, seen_at: seenAt });
        }
        return { results: rows };
      }
      if (sql.includes("SELECT seen_at FROM inbox_seen WHERE user_id")) {
        const seenAt = db.t.inboxSeen.get(String(args[0]));
        return seenAt === undefined ? null : { seen_at: seenAt };
      }
      if (sql.includes("INSERT INTO inbox_seen_kinds")) {
        const [userId, kind, seenAt] = args;
        const key = `${userId}\u0000${kind}`;
        const old = db.t.inboxSeenKinds.get(key) ?? "";
        if (seenAt > old) db.t.inboxSeenKinds.set(key, seenAt);
        return { results: [], success: true, meta: { changes: 1 } };
      }
      if (sql.includes("INSERT INTO inbox_seen (")) {
        const [userId, seenAt] = args;
        const old = db.t.inboxSeen.get(userId) ?? "";
        if (seenAt > old) db.t.inboxSeen.set(userId, seenAt);
        return { results: [], success: true, meta: { changes: 1 } };
      }
      const kind = /\/\* inbox-kind:(\w+) \*\//.exec(sql)?.[1];
      if (kind) {
        return { results: windowRows(KIND_ROWS[kind](db.t), args[2], args[3], args[4], args[5]) };
      }
      if (sql.includes("INSERT INTO comment_likes_hidden")) {
        const [commentId, voter, hiddenAt] = args;
        db.t.hiddenLikes.add(`${commentId}\u0000${voter}`);
        return { results: [], success: true, meta: { changes: 1 } };
      }
      if (sql.includes("DELETE FROM comment_likes_hidden")) {
        const [commentId, voter] = args;
        db.t.hiddenLikes.delete(`${commentId}\u0000${voter}`);
        return { results: [], success: true, meta: { changes: 1 } };
      }
      if (sql.includes("AS reply_unread")) return db.summary(args);
      if (sql.includes("FROM identity_principal WHERE user_id IN")) {
        return { results: args.map((id) => ({ k: id, name: db.t.principals[id] ?? "" })) };
      }
      if (sql.includes("FROM airport_entries_snapshot WHERE id IN") || sql.includes("FROM airport_entries WHERE id IN")) {
        const rows = new Map();
        for (const row of [...db.t.airportsSnapshot, ...db.t.airports]) {
          if (args.map(String).includes(String(row.id))) rows.set(String(row.id), row);
        }
        return { results: [...rows.values()].map((row) => ({ k: String(row.id), title: row.name, note: "" })) };
      }
      if (sql.includes("FROM recommendations_snapshot WHERE url IN") || sql.includes("FROM recommend_suggestions WHERE url IN")) {
        const rows = new Map();
        for (const row of [...db.t.recommendationsSnapshot, ...db.t.recommendations]) {
          if (args.map(String).includes(String(row.url))) rows.set(String(row.url), row);
        }
        return { results: [...rows.values()].map((row) => ({ k: String(row.url), title: row.name, ref: row.id })) };
      }
      if (sql.includes("FROM plans_visible WHERE id IN")) {
        const plans = new Map([...db.t.plans, ...db.t.plansSnapshot]
          .filter((plan) => !db.t.tombstones.includes(`plan:${plan.id}`))
          .map((plan) => [String(plan.id), plan]));
        const rows = [...new Set(args.map(String))].filter((id) => plans.has(id))
          .map((id) => ({ k: id, title: plans.get(id).title, note: plans.get(id).note ?? "" }));
        return { results: rows };
      }
      if (sql.includes("FROM posts_visible WHERE id IN")) {
        const posts = new Map([...db.t.posts, ...db.t.postsSnapshot]
          .filter((post) => !db.t.tombstones.includes(`post:${post.id}`))
          .map((post) => [String(post.id), post]));
        const rows = [...new Set(args.map(String))].filter((id) => posts.has(id))
          .map((id) => ({ k: id, title: posts.get(id).title, note: "" }));
        return { results: rows };
      }
      throw new Error(`unexpected sql: ${sql.slice(0, 120)}`);
    };
    return {
      sql,
      bind(...values) { args = values; return this; },
      async first() { const value = respond(); return Array.isArray(value) ? value[0] ?? null : value; },
      async all() { const value = respond(); return Array.isArray(value) ? { results: value } : value; },
      async run() { const value = respond(); return Array.isArray(value) ? { results: value, meta: { changes: 0 } } : value; },
    };
  }

  async batch(statements) {
    const out = [];
    for (const statement of statements) out.push(await statement.run());
    return out;
  }

  /** 摘要：与 `SUMMARY_SQL` 同一套口径（每类未读 / 总数 / 最新 id）。 */
  summary(args) {
    const [, , curReply, curPlanComment, curHeart, curPlanHeart, curPostReply, curPostBoost, cleared] = args;
    const cursors = {
      reply: curReply, plan_comment: curPlanComment,
      comment_heart: curHeart, plan_heart: curPlanHeart, post_reply: curPostReply, post_boost: curPostBoost,
    };
    const row = {};
    for (const kind of ["reply", "plan_comment", "comment_heart", "plan_heart", "post_reply", "post_boost"]) {
      const rows = KIND_ROWS[kind](this.t).filter((entry) => !cleared || entry.created_at > cleared);
      const cursor = cursors[kind] ?? "";
      row[`${kind}_unread`] = rows.filter((entry) => !cursor || entry.created_at > cursor).length;
      row[`${kind}_total`] = rows.length;
      row[`${kind}_newest`] = rows
        .filter((entry) => !cursor || entry.created_at > cursor)
        .reduce((max, entry) => (Number(entry.src_id) > max ? Number(entry.src_id) : max), 0) || null;
    }
    row.reply_newest = KIND_ROWS.reply(this.t)
      .filter((entry) => !cleared || entry.created_at > cleared)
      .reduce((max, entry) => Math.max(max, Number(entry.src_id)), 0) || null;
    row.plan_comment_newest = KIND_ROWS.plan_comment(this.t)
      .filter((entry) => !cleared || entry.created_at > cleared)
      .reduce((max, entry) => Math.max(max, Number(entry.src_id)), 0) || null;
    return row;
  }
}

const env = (db) => ({ DB: db, IDENTITY_HMAC_SECRET: SECRET });

async function setup() {
  const db = new FakeInboxD1();
  db.t.tokens[await hmacFingerprint(SECRET, "token", TOKEN)] = { userId: ME, displayName: MY_NAME };
  return db;
}

async function call(db, path, { method = "GET", token = TOKEN, body } = {}) {
  const headers = {};
  if (token) headers.Authorization = `Bearer ${token}`;
  if (body !== undefined) headers["Content-Type"] = "application/json";
  const response = await readInbox(
    new Request(`https://edge.test${path}`, { method, headers, body: body === undefined ? undefined : JSON.stringify(body) }),
    env(db),
  );
  return response ? { status: response.status, body: await response.json(), headers: response.headers } : null;
}

describe("inbox read over D1 tables", () => {
  it("answers 401 without a credential, and refuses unknown tokens", async () => {
    const db = await setup();
    const anonymous = await call(db, "/api/v1/inbox", { token: null });
    expect(anonymous.status).toBe(401);
    expect(anonymous.body).toEqual({ error: "unauthorized" });

    const unknown = await call(db, "/api/v1/inbox", { token: UNKNOWN_TOKEN });
    expect(unknown.status).toBe(401);

    const summary = await call(db, "/api/v1/inbox-summary", { token: null });
    expect(summary.status).toBe(401);

    const seen = await call(db, "/api/v1/inbox-seen", { method: "POST", token: null, body: { seenAt: stamp(1) } });
    expect(seen.status).toBe(401);
    // 没有凭据时一行都没查：401 是身份判定，不是数据问题。
    expect(db.calls.some((entry) => entry.sql.includes("/* inbox-kind:"))).toBe(false);
  });

  it("answers 503 when the identity secret is missing", async () => {
    const db = await setup();
    const response = await readInbox(new Request("https://edge.test/api/v1/inbox"), { DB: db, IDENTITY_HMAC_SECRET: "short" });
    expect(response.status).toBe(503);
    expect(await response.json()).toEqual({ error: "identity_not_configured" });
  });

  it("derives a reply from both the local table and the upstream shadow table", async () => {
    const db = await setup();
    const { status, body } = await call(db, "/api/v1/inbox?kind=reply");
    expect(status).toBe(200);
    // 9003 回我的影子评论（本地表）、9100 回我的本地评论（影子表）；9006 是别人回别人。
    expect(body.map((row) => row.src_id)).toEqual([9003, 9100]);
    expect(body[0]).toEqual({
      src: "reply",
      src_id: 9003,
      kind: "plan",
      target: "56",
      title: "上游方案",
      body: "回我的影子评论",
      parent_body: "我在上游写的评论",
      actor: OTHER,
      actor_name: "小红",
      likes: 0,
      created_at: stamp(11),
      ref: 56,
    });
  });

  it("derives plan comments only under my plans, and keeps them out of the reply column", async () => {
    const db = await setup();
    const { body } = await call(db, "/api/v1/inbox?kind=plan_comment");
    expect(body.map((row) => [row.src_id, row.target, row.title])).toEqual([
      // 9006 回的是别人的评论（那条评论在我的方案下）→ 只有这一栏看得到它。
      [9006, "56", "上游方案"],
      [9102, "56", "上游方案"],
      [9004, "55", "本地方案"],
    ]);
    // 9003/9100 回的是我的评论 → 只算 reply；9006 回的是别人的评论 → 算方案评论。
    expect(body.some((row) => [9003, 9100].includes(row.src_id))).toBe(false);
    const withThirdParty = await call(db, "/api/v1/inbox?kind=reply,plan_comment");
    const ids = withThirdParty.body.map((row) => row.src_id);
    expect(new Set(ids).size).toBe(ids.length);
  });

  it("derives comment hearts per comment, ignoring my own likes", async () => {
    const db = await setup();
    const { body } = await call(db, "/api/v1/inbox?kind=comment_heart");
    expect(body.map((row) => [row.src_id, row.likes, row.actor])).toEqual([[9101, 1, OTHER], [9001, 2, OTHER2]]);
    // The snapshot copy of OTHER and local CF copy of OTHER dedupe by (comment_id, voter).
    // 「小张 等 3 人」这句话用的是最新那个人今天用的名字。
    expect(body[1].actor_name).toBe("小刚");
  });

  it("derives plan votes on my plans, from the local plan and the upstream projection", async () => {
    const db = await setup();
    const { body } = await call(db, "/api/v1/inbox?kind=plan_heart");
    expect(body.map((row) => [row.src_id, row.likes])).toEqual([[56, 1], [55, 2]]);
    expect(body[1]).toMatchObject({ kind: "plan", target: "55", ref: 55, body: "本地方案的说明", title: "本地方案" });
  });

  it("shows Supabase-era plan votes from the snapshot and lets local rows override them", async () => {
    const db = await setup();
    db.t.votesSnapshot = [
      { planId: "55", voter: "10004", createdAt: stamp(70) },
      { planId: "56", voter: OTHER, createdAt: stamp(71) },
    ];
    const { body } = await call(db, "/api/v1/inbox?kind=plan_heart");
    // 55: two local voters + one snapshot-only voter; 56: the local active row keeps its own time.
    expect(body.map((row) => [row.src_id, row.likes, row.created_at, row.actor])).toEqual([
      [55, 3, stamp(70), "10004"],
      [56, 1, stamp(33), OTHER],
    ]);
    const summary = await call(db, "/api/v1/inbox-summary");
    expect(summary.body.plan_hearts).toBe(2);

    // A local unvote (active=0) suppresses the snapshot vote for the same key.
    db.t.votes = db.t.votes.map((vote) =>
      vote.planId === "56" && vote.voter === OTHER ? { ...vote, active: 0 } : vote);
    const afterUnlike = await call(db, "/api/v1/inbox?kind=plan_heart");
    expect(afterUnlike.body.map((row) => row.src_id)).toEqual([55]);
  });

  it("puts the post sources behind an explicit kind", async () => {
    const db = await setup();
    const byDefault = await call(db, "/api/v1/inbox");
    expect(byDefault.body.every((row) => ["reply", "plan_comment", "comment_heart", "plan_heart"].includes(row.src))).toBe(true);

    const posts = await call(db, "/api/v1/inbox?kind=post_reply,post_boost");
    expect(posts.body.map((row) => [row.src, row.src_id, row.kind])).toEqual([
      ["post_boost", 8100, "post"],
      ["post_boost", 8001, "post"],
      ["post_reply", 7100, "post"],
      ["post_reply", 7001, "post"],
    ]);
  });

  it("counts unread per kind from request cursors", async () => {
    const db = await setup();
    const before = await call(db, "/api/v1/inbox-summary");
    expect(before.status).toBe(200);
    expect(before.body).toMatchObject({ replies: 2, plan_comments: 3, comment_hearts: 2, plan_hearts: 2, total: 9 });
    const after = await call(db, `/api/v1/inbox-summary?seen_reply=${encodeURIComponent(stamp(59))}&seen_plan_comment=${encodeURIComponent(stamp(59))}&seen_comment_heart=${encodeURIComponent(stamp(59))}&seen_plan_heart=${encodeURIComponent(stamp(59))}`);
    expect(after.body.total).toBe(0);
    expect(after.body.counts.reply).toBe(2);
  });

  it("honours per-kind cursors without shared watermark", async () => {
    const db = await setup();
    const partial = await call(db, `/api/v1/inbox-summary?seen_comment_heart=${encodeURIComponent(stamp(22))}`);
    expect(partial.body.comment_hearts).toBe(1);
    expect(partial.body.replies).toBe(2);
    const invalid = await call(db, "/api/v1/inbox-summary?seen=garbage");
    expect(invalid.status).toBe(400);
  });

  it("keeps per-kind read cursors per identity and restores them for a fresh install", async () => {
    const db = await setup();
    // 新装（本机没游标）时，服务端存着的四栏位置直接参与计数。
    await call(db, "/api/v1/inbox-seen", { method: "POST", body: { seen: { comment_heart: stamp(22) } } });

    const restored = await call(db, "/api/v1/inbox-seen");
    expect(restored.status).toBe(200);
    expect(restored.body.seen).toEqual({ comment_heart: stamp(22) });

    const summary = await call(db, "/api/v1/inbox-summary");
    expect(summary.status).toBe(200);
    expect(summary.body.comment_hearts).toBe(1);
    expect(summary.body.replies).toBe(2);
    expect(summary.body.seen).toEqual({ comment_heart: stamp(22) });
    // 请求带本机更新的游标时取更晚的那个；旧游标不会把已读位置拉回去。
    const later = await call(db, `/api/v1/inbox-summary?seen_reply=${encodeURIComponent(stamp(59))}`);
    expect(later.body.replies).toBe(0);
    const earlier = await call(db, `/api/v1/inbox-summary?seen_comment_heart=${encodeURIComponent(stamp(10))}`);
    expect(earlier.body.comment_hearts).toBe(1);
  });

  it("moves each kind forward only and keeps the legacy whole-inbox cursor working", async () => {
    const db = await setup();
    await call(db, "/api/v1/inbox-seen", { method: "POST", body: { seen: { reply: stamp(59) } } });
    // 晚到的旧时刻改不动已读位置
    const stale = await call(db, "/api/v1/inbox-seen", { method: "POST", body: { seen: { reply: stamp(10) } } });
    expect(stale.body.seen.reply).toBe(stamp(59));
    expect((await call(db, "/api/v1/inbox-summary")).body.replies).toBe(0);

    // 老形状 { seenAt } 等价于四栏都在那个瞬间读过
    await call(db, "/api/v1/inbox-seen", { method: "POST", body: { seenAt: stamp(59) } });
    const all = await call(db, "/api/v1/inbox-summary");
    expect(all.body.total).toBe(0);
    expect(all.body.seen).toEqual({
      reply: stamp(59),
      plan_comment: stamp(59),
      comment_heart: stamp(59),
      plan_heart: stamp(59),
    });
  });

  it("falls back to the legacy single watermark and survives the kinds table being absent", async () => {
    const db = await setup();
    db.t.inboxSeen.set(ME, stamp(59));
    const legacyOnly = await call(db, "/api/v1/inbox-summary");
    expect(legacyOnly.status).toBe(200);
    expect(legacyOnly.body.total).toBe(0);
    expect(legacyOnly.body.seen).toEqual({
      reply: stamp(59),
      plan_comment: stamp(59),
      comment_heart: stamp(59),
      plan_heart: stamp(59),
    });

    // 0099 还没打上来（部署先于迁移）：摘要仍然 200，用请求游标计数。
    const missing = new FakeInboxD1();
    missing.t.tokens = db.t.tokens;
    const originalPrepare = missing.prepare.bind(missing);
    missing.prepare = (sql) => {
      if (sql.includes("inbox_seen_kinds")) throw new Error("no such table: inbox_seen_kinds");
      return originalPrepare(sql);
    };
    const tolerated = await call(missing, "/api/v1/inbox-summary");
    expect(tolerated.status).toBe(200);
    expect(tolerated.body.total).toBe(9);
  });

  it("rejects unknown kinds and non-canonical stamps", async () => {
    const db = await setup();
    expect((await call(db, "/api/v1/inbox-seen", { method: "POST", body: { seen: { followers: stamp(1) } } })).status).toBe(400);
    expect((await call(db, "/api/v1/inbox-seen", { method: "POST", body: { seen: { reply: "garbage" } } })).status).toBe(400);
    expect((await call(db, "/api/v1/inbox-seen", { method: "POST", body: { seen: {} } })).status).toBe(400);
  });

  it("walks the whole feed by cursor without skipping or repeating a row", async () => {
    const db = await setup();
    const first = await call(db, "/api/v1/inbox?limit=3");
    expect(first.status).toBe(200);
    expect(first.body).toHaveLength(3);
    const seen = [...first.body];

    let cursor = first.body.at(-1).created_at;
    for (let page = 0; page < 10; page += 1) {
      const next = await call(db, `/api/v1/inbox?limit=3&before=${encodeURIComponent(cursor)}`);
      if (next.body.length === 0) break;
      seen.push(...next.body);
      cursor = next.body.at(-1).created_at;
    }

    const ids = seen.map((row) => `${row.src}:${row.src_id}`);
    expect(new Set(ids).size).toBe(ids.length);
    // 默认四类一共 2 + 3 + 2 + 2 = 9 行，翻完要不重不漏。
    expect(ids).toHaveLength(9);
    expect(seen.map((row) => row.created_at)).toEqual([...seen.map((row) => row.created_at)].sort().reverse());
  });

  it("answers the meta=1 envelope the latest client sends", async () => {
    const db = await setup();
    const page = await call(db, "/api/v1/inbox?kind=reply,plan_comment,comment_heart,plan_heart&per_source=8&offset=0&meta=1");
    expect(page.status).toBe(200);
    expect(Array.isArray(page.body.items)).toBe(true);
    expect(page.body.items.length).toBeGreaterThan(0);
    expect(Object.keys(page.body.source_counts).sort()).toEqual(
      ["comment_heart", "plan_comment", "plan_heart", "reply"],
    );
    expect(typeof page.body.has_more).toBe("boolean");
    expect((await call(db, "/api/v1/inbox?meta=yes")).status).toBe(400);
  });

  it("pages per source like inbox_page(p_per_source, p_offset)", async () => {
    const db = await setup();
    const window = await call(db, "/api/v1/inbox?kind=reply&per_source=1&offset=1");
    expect(window.body.map((row) => row.src_id)).toEqual([9100]);
  });

  it("answers the empty page shape when there is nothing to report", async () => {
    const empty = await setup();
    empty.t.comments = [];
    empty.t.shadow = [];
    empty.t.likes = [];
    empty.t.votes = [];
    empty.t.postComments = [];
    empty.t.postCommentsSnapshot = [];
    empty.t.boosts = [];
    empty.t.boostsSnapshot = [];
    const { status, body } = await call(empty, "/api/v1/inbox");
    // 客户端 `Page.EMPTY` 就是「空数组 + 没有更多」：这里给 `[]`，客户端得到 `Page()`。
    expect(status).toBe(200);
    expect(body).toEqual([]);

    const summary = await call(empty, "/api/v1/inbox-summary");
    expect(summary.body.total).toBe(0);
    expect(summary.body.replies).toBe(0);
  });

  it("returns null for a path it does not own", async () => {
    const db = await setup();
    expect(await call(db, "/api/v1/comments?kind=plan&target=42")).toBeNull();
    expect(await call(db, "/api/v1/health")).toBeNull();
  });

  it("rejects bad queries instead of guessing", async () => {
    const db = await setup();
    for (const path of [
      "/api/v1/inbox?kind=unknown",
      "/api/v1/inbox?limit=0",
      "/api/v1/inbox?limit=101",
      "/api/v1/inbox?per_source=51",
      "/api/v1/inbox?offset=1001",
      "/api/v1/inbox?before=not-a-stamp",
      "/api/v1/inbox?surprise=1",
      "/api/v1/inbox-summary?seen=garbage",
    ]) {
      expect((await call(db, path)).status).toBe(400);
    }
  });

  it("keeps an equality predicate on every derived query (no table sweep)", async () => {
    const db = await setup();
    await call(db, "/api/v1/inbox?kind=all");
    const statements = db.calls.map((entry) => entry.sql).join("\n");
    expect(statements).toContain("WHERE author_id = (SELECT who FROM ctx)");
    expect(statements).toContain("WHERE owner = (SELECT who FROM ctx)");
    expect(statements).toContain("c.author_id <> (SELECT who FROM ctx)");
    expect(statements).toContain("l.voter <> (SELECT who FROM ctx)");
    // 每类都在自己的时间键上倒序、带 LIMIT/OFFSET：没有一条是「整表读出来再筛」。
    const pageStatements = db.calls.filter((entry) => entry.sql.includes("/* inbox-kind:"));
    expect(pageStatements).toHaveLength(6);
    for (const statement of pageStatements) {
      expect(statement.sql).toContain("ORDER BY");
      expect(statement.sql).toContain("LIMIT ? OFFSET ?");
      expect(statement.args).toHaveLength(6);
      expect(statement.args[0]).toBe(ME);
    }
  });

  it("sets no-store on every answer, including the empty one", async () => {
    const db = await setup();
    const page = await call(db, "/api/v1/inbox");
    expect(page.headers.get("Cache-Control")).toBe("private, no-store");
    const summary = await call(db, "/api/v1/inbox-summary");
    expect(summary.headers.get("Cache-Control")).toBe("private, no-store");
  });
});

// 0022 之后影子行带 `author_id`：认「我的评论」优先按 id，显示名只兜底认不出 id 的历史行。
describe("my comments resolve by identity first", () => {
  it("still finds a shadow comment written before I changed my display name", async () => {
    const db = await setup();
    // 改名之前在上游写的：名字是旧的，身份号还是我。
    db.t.shadow.push({ id: "9301", kind: "plan", target: "56", parent: null, author: "旧名字", authorId: ME, body: "改名前写的", createdAt: stamp(55) });
    db.t.shadow.push({ id: "9302", kind: "plan", target: "56", parent: "9301", author: "小红", body: "回我改名前的评论", createdAt: stamp(56) });
    const { body } = await call(db, "/api/v1/inbox?kind=reply");
    expect(body.map((row) => row.src_id)).toContain(9302);
  });

  it("does not claim a same-name shadow row that carries someone else's author_id", async () => {
    const db = await setup();
    // 同名不同人：名字一样、身份号不是我的 → 不许认成我的（只按名字判定就会串号）。
    db.t.shadow.push({ id: "9401", kind: "plan", target: "56", parent: null, author: MY_NAME, authorId: OTHER2, body: "别人的评论", createdAt: stamp(57) });
    db.t.shadow.push({ id: "9402", kind: "plan", target: "56", parent: "9401", author: "小红", body: "回别人的评论", createdAt: stamp(58) });
    const { body } = await call(db, "/api/v1/inbox?kind=reply");
    expect(body.map((row) => row.src_id)).not.toContain(9402);
    // 它在方案评论那一栏里（回的是别人的评论，不是回我的）。
    const planComments = await call(db, "/api/v1/inbox?kind=plan_comment");
    expect(planComments.body.map((row) => row.src_id)).toContain(9402);
  });

  it("guards the display-name fallback behind an empty author_id", async () => {
    const db = await setup();
    await call(db, "/api/v1/inbox?kind=all");
    const statements = db.calls.map((entry) => entry.sql).join("\n");
    expect(statements).toContain("s.author_id = (SELECT who FROM ctx)");
    expect(statements).toContain("s.author_id = '' AND s.author = (SELECT nm FROM ctx)");
  });
});

describe("inbox read / 可见性过滤（P1-5/P1-6）", () => {
  it("drops a shadow reply hidden by comment_hidden_overlay from page and summary", async () => {
    const db = await setup();
    db.t.hiddenComments.push("9100");
    const page = await call(db, "/api/v1/inbox?kind=reply");
    expect(page.body.map((row) => row.src_id)).toEqual([9003]);
    const summary = await call(db, "/api/v1/inbox-summary");
    expect(summary.body.counts.reply).toBe(1);
    expect(summary.body.replies).toBe(1);
  });

  it("stops counting hearts on a hidden shadow comment that was mine", async () => {
    const db = await setup();
    db.t.hiddenComments.push("9101");
    const hearts = await call(db, "/api/v1/inbox?kind=comment_heart");
    expect(hearts.body.map((row) => row.src_id)).toEqual([9001]);
    const summary = await call(db, "/api/v1/inbox-summary");
    expect(summary.body.counts.comment_heart).toBe(1);
  });

  it("does not derive plan_comment or plan_heart from a tombstoned plan", async () => {
    const db = await setup();
    db.t.tombstones.push("plan:56");
    const comments = await call(db, "/api/v1/inbox?kind=plan_comment");
    expect(comments.body.map((row) => row.src_id)).toEqual([9004]);
    const hearts = await call(db, "/api/v1/inbox?kind=plan_heart");
    expect(hearts.body.map((row) => [row.src_id, row.likes])).toEqual([[55, 2]]);
    const summary = await call(db, "/api/v1/inbox-summary");
    expect(summary.body.counts.plan_comment).toBe(1);
    expect(summary.body.counts.plan_heart).toBe(1);
  });

  it("does not derive post_reply/post_boost from tombstoned posts or comments", async () => {
    const db = await setup();
    db.t.tombstones.push("post:66");
    const replies = await call(db, "/api/v1/inbox?kind=post_reply");
    expect(replies.body.map((row) => row.src_id)).toEqual([7100]);
    const boosts = await call(db, "/api/v1/inbox?kind=post_boost");
    expect(boosts.body.map((row) => row.src_id)).toEqual([8100]);
    db.t.tombstones.push("post_comment:7100");
    const after = await call(db, "/api/v1/inbox?kind=post_reply");
    expect(after.body).toEqual([]);
  });

  it("drops a post boost hidden by post_boost_hidden_overlay", async () => {
    const db = await setup();
    db.t.hiddenBoosts.push("8100");
    const boosts = await call(db, "/api/v1/inbox?kind=post_boost");
    expect(boosts.body.map((row) => row.src_id)).toEqual([8001]);
    const summary = await call(db, "/api/v1/inbox-summary");
    expect(summary.body.total).toBe(9);
  });

  it("fills airport and recommendation titles from both local tables and snapshots", async () => {
    const db = await setup();
    db.t.airports.push({ id: "5", name: "本机机场" });
    db.t.airportsSnapshot.push({ id: "4", name: "投影机场" });
    db.t.recommendations.push({ id: "70", url: "https://local.example", name: "本机推荐" });
    db.t.recommendationsSnapshot.push({ id: "71", url: "https://snap.example", name: "投影推荐" });
    db.t.comments.push(
      { id: "9501", kind: "airport", target: "4", parent: "9001", author: "小红", authorId: OTHER, body: "投影机场回复", createdAt: stamp(56) },
      { id: "9502", kind: "airport", target: "5", parent: "9001", author: "小红", authorId: OTHER, body: "本机机场回复", createdAt: stamp(57) },
      { id: "9503", kind: "recommend", target: "https://snap.example", parent: "9001", author: "小红", authorId: OTHER, body: "投影推荐回复", createdAt: stamp(58) },
      { id: "9504", kind: "recommend", target: "https://local.example", parent: "9001", author: "小红", authorId: OTHER, body: "本机推荐回复", createdAt: stamp(59) },
    );

    const { body } = await call(db, "/api/v1/inbox?kind=reply");
    const byId = new Map(body.map((row) => [row.src_id, row]));
    expect(byId.get(9501).title).toBe("投影机场");
    expect(byId.get(9502).title).toBe("本机机场");
    expect(byId.get(9503)).toMatchObject({ title: "投影推荐", ref: 71 });
    expect(byId.get(9504)).toMatchObject({ title: "本机推荐", ref: 70 });
  });

  it("clears only this user's notification view and keeps source rows", async () => {
    const db = await setup();
    const sourceCount = db.t.comments.length;
    expect((await call(db, "/api/v1/inbox-clear")).status).toBe(405);

    const cleared = await call(db, "/api/v1/inbox-clear", { method: "POST", body: {} });
    expect(cleared.status).toBe(200);
    expect(cleared.body.ok).toBe(true);
    expect(db.t.inboxClear.get(ME)).toBe(cleared.body.cleared_at);
    expect(db.t.comments.length).toBe(sourceCount);

    expect((await call(db, "/api/v1/inbox")).body).toEqual([]);
    expect((await call(db, "/api/v1/inbox-summary")).body.total).toBe(0);

    const later = new Date(Date.parse(cleared.body.cleared_at) + 1000)
      .toISOString()
      .replace(/\.(\d{3})Z$/, ".$1000Z");
    db.t.comments.push({
      id: "9901", kind: "plan", target: "56", parent: "9001",
      author: "小红", authorId: OTHER, body: "清除后的新回复", createdAt: later,
    });
    const fresh = await call(db, "/api/v1/inbox?kind=reply");
    expect(fresh.body.map((row) => row.src_id)).toEqual([9901]);
  });

  it("never moves the stored clear watermark backwards", async () => {
    const db = await setup();
    const future = "2099-01-01T00:00:00.000000Z";
    db.t.inboxClear.set(ME, future);
    const cleared = await call(db, "/api/v1/inbox-clear", { method: "POST", body: {} });
    expect(cleared.status).toBe(200);
    expect(cleared.body.cleared_at).toBe(future);
    expect(db.t.inboxClear.get(ME)).toBe(future);
  });

  it("reads the visibility-aware SQL sources", async () => {
    const db = await setup();
    await call(db, "/api/v1/inbox?kind=all");
    const statements = db.calls.map((entry) => entry.sql).join("\n");
    expect(statements).toContain("FROM plans_visible");
    expect(statements).toContain("FROM posts_visible");
    expect(statements).toContain("post_comments_visible");
    expect(statements).toContain("post_boosts_visible");
    expect(statements.match(/comment_hidden_overlay/g)?.length).toBeGreaterThanOrEqual(4);
  });
});
