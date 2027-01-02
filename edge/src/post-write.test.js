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
  constructor({ banned = false, emails = {}, sendMail = null } = {}) {
    this.banned = banned;
    this.emails = emails;
    this.sendMail = sendMail;
    this.posts = new Map();
    this.comments = new Map();
    this.boosts = new Map();
    this.commentBoosts = new Map();
    this.sponsors = new Map();
    this.postsSnapshot = new Map();
    this.commentsSnapshot = new Map();
    this.boostsSnapshot = new Set();
    // 撤 boost 要按 id 认主人：投影那一支有一份「id → {post_id, author_id}」的索引（`seedSnapshotBoostRow`）。
    this.boostRowsSnapshot = new Map();
    this.sponsorsSnapshot = new Map();
    // 0031：投影旧账的「按住」记录（source_system + source_id → 一行）。
    this.overlay = new Map();
    // 0034：历史 boost 的「撤掉」记录，与赞助墙那张 overlay 分开存（各自的表）。
    this.boostOverlay = new Map();
    this.throttle = new Map();
    // 0025：点赞行、删除墓碑、投影行的编辑覆盖值。
    this.likes = new Map();
    this.tombstones = new Set();
    this.edits = new Map();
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
    if (sql.includes("SELECT email FROM user_emails")) {
      const email = this.emails[String(args[0])] || "";
      return { rows: email ? [{ email }] : [], changes: 0 };
    }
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
    // ------------------------------------------------ 0025：幻灯片墓碑 / 覆盖 / 点赞
    // 这几支必须排在下面那些表分支**之前**：`FROM post_comments_visible` 也包含 `FROM post_comments`。
    if (sql.includes("FROM content_deletions AS d")) {
      const [kind, id] = args;
      return { rows: this.tombstones.has(`${kind}\u0000${id}`) ? [{ id }] : [], changes: 0 };
    }
    if (sql.includes("SELECT 'post_comment', c.id, '', ? FROM post_comments c")) {
      const [createdAt, postId] = args;
      let changes = 0;
      for (const row of this.comments.values()) {
        if (row.post_id !== postId) continue;
        const key = `post_comment\u0000${row.id}`;
        if (this.tombstones.has(key)) continue;
        this.tombstones.add(key);
        changes += 1;
      }
      void createdAt;
      return { rows: [], changes };
    }
    if (sql.includes("SELECT 'post_comment', c.id, '', ? FROM post_comments_snapshot c")) {
      const [createdAt, postId] = args;
      let changes = 0;
      for (const row of this.commentsSnapshot.values()) {
        if (row.post_id !== postId) continue;
        const key = `post_comment\u0000${row.id}`;
        if (this.tombstones.has(key)) continue;
        this.tombstones.add(key);
        changes += 1;
      }
      void createdAt;
      return { rows: [], changes };
    }
    if (sql.includes("INSERT OR IGNORE INTO content_deletions (kind, id, author_id, created_at) VALUES")) {
      const [kind, id] = args;
      const key = `${kind}\u0000${id}`;
      if (this.tombstones.has(key)) return { rows: [], changes: 0 };
      this.tombstones.add(key);
      return { rows: [], changes: 1 };
    }
    if (sql.includes("FROM posts_visible AS v")) {
      const id = args[0];
      const local = this.posts.get(id);
      const snapshot = this.postsSnapshot.get(id);
      if (this.tombstones.has(`post\u0000${id}`) || (!local && !snapshot)) return { rows: [], changes: 0 };
      const mine = [...this.likes.values()]
        .filter((row) => row.post_id === id)
        .reduce((sum, row) => sum + row.active - row.baseline_present, 0);
      return {
        rows: [{
          author_id: local ? local.author_id : snapshot.author_id,
          locked: local ? local.locked : snapshot.locked,
          likes: Number(snapshot?.likes ?? 0) + mine,
        }],
        changes: 0,
      };
    }
    if (sql.includes("FROM post_comments_visible AS v")) {
      const id = args[0];
      if (this.tombstones.has(`post_comment\u0000${id}`)) return { rows: [], changes: 0 };
      const local = this.comments.get(id);
      if (local) return { rows: [{ author_id: local.author_id, post_id: local.post_id }], changes: 0 };
      const snapshot = this.commentsSnapshot.get(id);
      if (!snapshot) return { rows: [], changes: 0 };
      return {
        rows: [{ author_id: snapshot.author_id ?? USER_ID, post_id: snapshot.post_id }],
        changes: 0,
      };
    }
    if (sql.includes("INSERT INTO post_likes")) {
      const [postId, actor] = args;
      const key = `${postId}\u0000${actor}`;
      const existing = this.likes.get(key);
      this.likes.set(key, {
        post_id: postId, actor, origin: existing?.origin ?? "local",
        baseline_present: existing?.baseline_present ?? 0, active: 1,
      });
      return { rows: [], changes: 1 };
    }
    if (sql.includes("UPDATE post_likes SET active = 0")) {
      const [postId, actor] = args;
      const row = this.likes.get(`${postId}\u0000${actor}`);
      if (!row) return { rows: [], changes: 0 };
      row.active = 0;
      return { rows: [], changes: 1 };
    }
    if (sql.includes("DELETE FROM post_likes")) {
      // 两条形状：带 actor 的取消点赞，和不带 actor 的「删帖时整帖清赞」。
      const [postId, actor] = args;
      if (actor === undefined) {
        let changes = 0;
        for (const key of [...this.likes.keys()]) {
          if (!key.startsWith(`${postId}\u0000`)) continue;
          this.likes.delete(key);
          changes += 1;
        }
        return { rows: [], changes };
      }
      const key = `${postId}\u0000${actor}`;
      if (!this.likes.has(key)) return { rows: [], changes: 0 };
      this.likes.delete(key);
      return { rows: [], changes: 1 };
    }
    // ------------------------------------------------ 撤 boost（post_boost_delete）
    // 认主人（本机优先、其次投影）与按 id 删本机行。三支都必须排在下面那条「按 post_id 整帖清
    // boost」之前：它的 `includes("DELETE FROM post_boosts")` 会把按 id 的那条一起吞掉。
    if (sql.includes("post_id, author_id FROM post_boosts WHERE id")) {
      const row = [...this.boosts.values()].find((boost) => boost.id === args[0]);
      return { rows: row ? [{ post_id: row.post_id, author_id: row.author_id }] : [], changes: 0 };
    }
    if (sql.includes("post_id, author_id FROM post_boosts_snapshot WHERE id")) {
      const row = this.boostRowsSnapshot.get(args[0]);
      // 0034 之后：被 overlay 撤掉的那一条对写侧也当「不在了」—— 与 `post_boosts_visible` 一致，
      // 不然第二次撤同一行会落进「投影行」那一支，又把 overlay 写一遍。
      if (!row || this.boostOverlay.has(`supabase\u0000${row.id}`)) return { rows: [], changes: 0 };
      return { rows: [{ post_id: row.post_id, author_id: row.author_id }], changes: 0 };
    }
    if (sql.includes("INSERT INTO post_boost_hidden_overlay")) {
      const [sourceId, ownerId, createdAt] = args;
      const key = `supabase\u0000${sourceId}`;
      if (this.boostOverlay.has(key)) return { rows: [], changes: 0 };
      this.boostOverlay.set(key, { source_system: "supabase", source_id: sourceId, owner_id: ownerId, created_at: createdAt });
      return { rows: [], changes: 1 };
    }
    if (sql.includes("DELETE FROM post_boosts WHERE id")) {
      const [id, authorId] = args;
      const entry = [...this.boosts.entries()].find(([, row]) => row.id === id && row.author_id === authorId);
      if (!entry) return { rows: [], changes: 0 };
      this.boosts.delete(entry[0]);
      return { rows: [], changes: 1 };
    }
    if (sql.includes("DELETE FROM post_boosts")) {
      let changes = 0;
      for (const [key, row] of [...this.boosts.entries()]) {
        if (row.post_id !== args[0]) continue;
        this.boosts.delete(key);
        changes += 1;
      }
      return { rows: [], changes };
    }
    // ------------------------------------------------ 楼层 boost（post_comment_boosts）
    if (sql.includes("INSERT INTO post_comment_boosts")) {
      const [id, body, author, actorId, createdAt, commentId, postId, commentOwnerId] = args;
      if (
        this.tombstones.has(`post\u0000${String(postId)}`) ||
        this.tombstones.has(`post_comment\u0000${String(commentId)}`)
      ) {
        return { rows: [], changes: 0 };
      }
      const comment = this.comments.get(String(commentId)) ?? this.commentsSnapshot.get(String(commentId));
      const post = this.posts.get(String(postId)) ?? this.postsSnapshot.get(String(postId));
      if (
        !comment ||
        !post ||
        String(comment.post_id ?? "") !== String(postId) ||
        String(comment.author_id ?? "") === String(commentOwnerId) ||
        Number(post.locked ?? 0) !== 0
      ) {
        return { rows: [], changes: 0 };
      }
      const key = `${String(commentId)}\u0000${String(actorId)}`;
      if (this.commentBoosts.has(key)) return { rows: [], changes: 0 };
      this.commentBoosts.set(key, {
        id,
        post_id: String(comment.post_id),
        comment_id: String(comment.id),
        body,
        author,
        author_id: String(actorId),
        created_at: createdAt,
      });
      return { rows: [], changes: 1 };
    }
    if (sql.includes("SELECT author_id FROM post_comment_boosts WHERE id")) {
      const row = [...this.commentBoosts.values()]
        .find((boost) => String(boost.id) === String(args[0]));
      return { rows: row ? [{ author_id: row.author_id }] : [], changes: 0 };
    }
    if (sql.includes("DELETE FROM post_comment_boosts WHERE id")) {
      const [id, authorId] = args;
      let changes = 0;
      for (const [key, row] of [...this.commentBoosts.entries()]) {
        if (String(row.id) !== String(id) || String(row.author_id) !== String(authorId)) continue;
        this.commentBoosts.delete(key);
        changes += 1;
      }
      return { rows: [], changes };
    }
    if (sql.includes("DELETE FROM community_posts")) {
      const [id, authorId] = args;
      const row = this.posts.get(id);
      if (!row || row.author_id !== authorId) return { rows: [], changes: 0 };
      this.posts.delete(id);
      for (const [key, boost] of [...this.commentBoosts.entries()]) {
        if (String(boost.post_id) === String(row.id)) this.commentBoosts.delete(key);
      }
      return { rows: [], changes: 1 };
    }
    if (sql.includes("DELETE FROM post_comments")) {
      const [id, authorId] = args;
      const row = this.comments.get(id);
      if (!row || row.author_id !== authorId) return { rows: [], changes: 0 };
      this.comments.delete(id);
      for (const [key, boost] of [...this.commentBoosts.entries()]) {
        if (
          String(boost.comment_id) === String(row.id) &&
          String(boost.post_id) === String(row.post_id)
        ) {
          this.commentBoosts.delete(key);
        }
      }
      return { rows: [], changes: 1 };
    }
    if (sql.includes("UPDATE community_posts")) {
      const [title, body, author, category, tagsJson, updatedAt, id, authorId] = args;
      const row = this.posts.get(id);
      if (!row || row.author_id !== authorId) return { rows: [], changes: 0 };
      Object.assign(row, { title, body, author, category, tags_json: tagsJson, updated_at: updatedAt });
      return { rows: [], changes: 1 };
    }
    if (sql.includes("INSERT INTO content_edits")) {
      const [id, payloadJson, authorId, updatedAt] = args;
      this.edits.set(`post\u0000${id}`, { payload_json: payloadJson, author_id: authorId, updated_at: updatedAt });
      return { rows: [], changes: 1 };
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
      return { rows: [{ id: row.id, author: row.author, author_id: row.author_id ?? USER_ID, body: row.body }], changes: 0 };
    }
    if (sql.includes("FROM post_comments")) {
      const [id, postId] = args;
      const row = this.comments.get(id);
      if (!row || row.post_id !== postId) return { rows: [], changes: 0 };
      return { rows: [{ id: row.id, author: row.author, author_id: row.author_id, body: row.body }], changes: 0 };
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
      // 0034 之后这句查重叠了 overlay（`NOT EXISTS … post_boost_hidden_overlay`）：被按住的那一条
      // 不算「已经顶过」。所以先按 overlay 把投影里的那几行滤掉，再判有没有。
      const visible = [...this.boostRowsSnapshot.values()].some(
        (row) => row.post_id === postId && row.author_id === authorId &&
          !this.boostOverlay.has(`supabase\u0000${row.id}`),
      );
      const seeded = this.boostsSnapshot.has(`${postId}\u0000${authorId}`);
      return { rows: visible || seeded ? [{ one: 1 }] : [], changes: 0 };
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
    // ------------------------------------------------ 0031：投影旧账的 overlay
    // 排在下面那些表分支之前：`FROM sponsor_entries_snapshot` 也匹配「查主人」那条。
    if (sql.includes("INSERT INTO sponsor_hidden_overlay")) {
      const [sourceId, ownerId, createdAt] = args;
      const key = `supabase\u0000${sourceId}`;
      if (this.overlay.has(key)) return { rows: [], changes: 0 };
      this.overlay.set(key, { source_system: "supabase", source_id: sourceId, owner_id: ownerId, created_at: createdAt });
      return { rows: [], changes: 1 };
    }
    if (sql.includes("FROM sponsor_hidden_overlay")) {
      const [ownerId] = args;
      const rows = [...this.overlay.values()]
        .filter((row) => row.owner_id === ownerId)
        .map((row) => ({ source_id: row.source_id }));
      return { rows, changes: 0 };
    }
    if (sql.includes("SELECT owner FROM sponsor_entries_snapshot")) {
      const [id] = args;
      const row = this.sponsorsSnapshot.get(id);
      return { rows: row ? [{ owner: row.owner }] : [], changes: 0 };
    }
    // ------------------------------------------------ sponsor_mine / sponsor_hide
    // 这几支必须排在下面的通用 `FROM sponsor_entries` 分支**之前**：那几支认的是 24 小时去重那套参数。
    if (sql.includes("UPDATE sponsor_entries SET hidden")) {
      const [id, owner] = args;
      const row = this.sponsors.get(id);
      // SQLite 的 changes() 认「匹配到并写了这一行」，值没变也算：重复摘一次同样是 1。
      if (!row || row.owner !== owner) return { rows: [], changes: 0 };
      row.hidden = 1;
      return { rows: [], changes: 1 };
    }
    if (sql.includes("SELECT hidden FROM sponsor_entries")) {
      const [id, owner] = args;
      const row = this.sponsors.get(id);
      if (!row || row.owner !== owner) return { rows: [], changes: 0 };
      return { rows: [{ hidden: row.hidden }], changes: 0 };
    }
    if (sql.includes("kind, hidden, created_at FROM sponsor_entries")) {
      const [owner, limit] = args;
      const rows = [...this.sponsors.values()]
        .filter((row) => row.owner === owner)
        .sort((a, b) => (a.created_at < b.created_at ? 1 : a.created_at > b.created_at ? -1 : 0))
        .slice(0, Number(limit));
      return { rows, changes: 0 };
    }
    if (sql.includes("amount_exact, kind, created_at FROM sponsor_entries_snapshot")) {
      const [owner, limit] = args;
      const rows = [...this.sponsorsSnapshot.values()]
        .filter((row) => row.owner === owner)
        .sort((a, b) => (a.created_at < b.created_at ? 1 : a.created_at > b.created_at ? -1 : 0))
        .slice(0, Number(limit));
      return { rows, changes: 0 };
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
  seedSnapshotPost(id, { locked = 0, comments = 0, authorId = USER_ID, likes = 0 } = {}) {
    this.postsSnapshot.set(id, { id, locked, comments, author_id: authorId, likes });
    return id;
  }

  /** 投影里的一层楼（用于引用回复）。`authorId` 是删回帖那几条用例的主角。 */
  seedSnapshotComment(id, { postId = "7", author = "老楼", authorId = USER_ID, body = "" } = {}) {
    this.commentsSnapshot.set(id, { id, post_id: postId, author, author_id: authorId, body });
    return id;
  }

  /** 预置一条「已经被删掉」的墓碑（用来验「删掉的帖子不能再点赞/回帖」）。 */
  seedTombstone(kind, id) {
    this.tombstones.add(`${kind}\u0000${id}`);
    return id;
  }

  /** 直接铺一行本地帖子（测改/删别人的帖子，顺带省掉每分钟 3 帖的闸）。 */
  seedLocalPost({ id = "1800000000000042", authorId = USER_ID, title = "老标题", body = "老正文", locked = 0 } = {}) {
    this.posts.set(id, {
      id, title, body, author: "某人", author_id: authorId, category: "", tags_json: "[]",
      pinned: 0, locked, origin: "local",
      created_at: utcMicros(Date.now()), updated_at: utcMicros(Date.now()),
    });
    return id;
  }

  /** 直接铺一行本地楼层（楼层 Boost 的写入和硬删联动用）。 */
  seedLocalComment({ id = "1800000000000061", postId = "7", authorId = OTHER_ID, body = "一楼" } = {}) {
    this.comments.set(id, {
      id, post_id: postId, body, author: "某人", author_id: authorId,
      reply_to_id: null, reply_to_author: "", origin: "local", created_at: utcMicros(Date.now()),
    });
    return id;
  }

  /** 直接铺一行历史 boost / 赞助（只为测「已存在」「重复」，不经过端点）。 */
  seedBoost(postId, authorId) {
    this.boostsSnapshot.add(`${postId}\u0000${authorId}`);
  }

  /** 本机的一条 boost（带 id）：撤 boost 的用例要按 id 认主人、再按 id 删。 */
  seedLocalBoost({ id = "1800000000000201", postId = "7", authorId = USER_ID } = {}) {
    this.boosts.set(`${postId}\u0000${authorId}`, {
      id, post_id: postId, body: "顶", author: "某人", author_id: authorId,
      origin: "local", created_at: utcMicros(Date.now()),
    });
    return id;
  }

  /** 本机的一条楼层 boost：撤 boost 与越权用例按 id 认主人。 */
  seedLocalCommentBoost({
    id = "1800000000000301", postId = "7", commentId = "9", authorId = USER_ID,
  } = {}) {
    this.commentBoosts.set(`${String(commentId)}\u0000${String(authorId)}`, {
      id, post_id: postId, comment_id: commentId, body: "顶", author: "某人", author_id: authorId,
      created_at: utcMicros(Date.now()),
    });
    return id;
  }

  /** 投影里的一条 boost（带 id）：历史 boost 撤不掉那一支用它。 */
  seedSnapshotBoostRow({ id = "51", postId = "7", authorId = USER_ID } = {}) {
    this.boostRowsSnapshot.set(id, { id, post_id: postId, author_id: authorId });
    return id;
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

  /** 指定 id / 主人 / 时间铺一行本机赞助：`sponsor_mine` 与 `sponsor_hide` 的用例用。 */
  seedOwnedSponsor({
    id = "1800000000000101", owner = USER_ID, kind = "money", amount = 8.8, hidden = 0, createdAt = Date.now(),
  } = {}) {
    this.sponsors.set(id, {
      id, owner, name: "", amount_yuan: amount, token_count: 0, kind, note: "",
      anonymous: 0, hidden, source: "edge", created_at: utcMicros(createdAt),
    });
    return id;
  }
}

function env(db, overrides = {}) {
  return { DB: db, IDENTITY_HMAC_SECRET: SECRET, ...(db.sendMail ? { sendMail: db.sendMail } : {}), ...overrides };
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
const BOOST_DELETES = "/api/v1/post-boost-deletes";
const COMMENT_BOOSTS = "/api/v1/post-comment-boosts";
const COMMENT_BOOST_DELETES = "/api/v1/post-comment-boost-deletes";
const SPONSORS = "/api/v1/sponsor-entries";
const SPONSOR_MINES = "/api/v1/sponsor-entries/mine";
const SPONSOR_HIDES = "/api/v1/sponsor-entries/hide";
const LIKES = "/api/v1/post-likes";
const POST_DELETES = "/api/v1/post-deletes";
const COMMENT_DELETES = "/api/v1/post-comment-deletes";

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
    for (const path of [POSTS, COMMENTS, BOOSTS, COMMENT_BOOSTS, COMMENT_BOOST_DELETES, SPONSORS]) {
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

  it("emails the owner of a quoted post comment with both message bodies", async () => {
    const sent = [];
    const db = new FakeD1({
      emails: { [OTHER_ID]: "reply-owner@example.com" },
      sendMail: async (_env, mail) => { sent.push(mail); },
    });
    db.seedSnapshotPost("7");
    const quoted = db.seedSnapshotComment("31", {
      postId: "7", author: "原作者", authorId: OTHER_ID, body: "旧回帖的详细正文",
    });

    const response = await call(db, COMMENTS, {
      body: { p_post_id: 7, p_body: "这是回复给你的内容", p_reply_to_id: quoted },
    });
    expect(response.status).toBe(200);
    expect(sent).toHaveLength(1);
    expect(sent[0].to).toBe("reply-owner@example.com");
    expect(sent[0].text).toContain("旧回帖的详细正文");
    expect(sent[0].text).toContain("这是回复给你的内容");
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
  it("rejects boosts on locked threads and returns the public row only when requested", async () => {
    const db = new FakeD1();
    db.seedSnapshotPost("7", { locked: 1, authorId: OTHER_ID });
    db.seedSnapshotPost("8", { authorId: OTHER_ID });
    const body = { p_post_id: "7", p_body: " 顶 ", p_author: "张三", p_author_id: OTHER_ID, p_return_boost: true };
    const locked = await call(db, BOOSTS, { body });
    expect(await locked.json()).toEqual({ ok: false, reason: "locked" });
    expect(db.boosts.size).toBe(0);
    const created = await call(db, BOOSTS, { body: { ...body, p_post_id: "8" } });
    expect(await created.json()).toEqual({
      ok: true,
      boost: { id: expect.any(String), post_id: "8", body: "顶", author: "张三", author_id: USER_ID, created_at: expect.any(String) },
    });
  });

  it("keeps comment boosts and their authentication separate from the post target", async () => {
    const db = new FakeD1();
    db.seedSnapshotPost("7");
    const body = { p_post_id: "7", p_comment_id: "9", p_body: "顶" };
    for (const path of [COMMENT_BOOSTS, COMMENT_BOOST_DELETES]) {
      expect((await call(db, path, { token: null, body })).status).toBe(401);
      expect((await call(new FakeD1({ banned: true }), path, { body })).status).toBe(403);
    }
    expect((await call(db, BOOSTS, { body })).status).toBe(400);
    for (const p_comment_id of [undefined, null, 0, 1.5, "abc", "0123", "100000000000000000000", 9007199254740992]) {
      const invalid = await call(db, COMMENT_BOOSTS, { body: { ...body, p_comment_id } });
      expect(invalid.status).toBe(400);
      expect(await invalid.json()).toEqual({ error: "invalid_body", field: "commentId" });
    }
    expect(db.commentBoosts.size).toBe(0);
    expect(db.boosts.size).toBe(0);
  });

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

  // 0034 之前这里有个已知 bug：查重只看投影表，不看 `post_boost_hidden_overlay` —— 撤掉一条
  // 历史 boost 之后再顶永远回 `already`。语义照原函数 `post_boost_add`（纯 INSERT，没有「恢复」分支）：
  // 顶回来是**新的一条**本机行（新 id），overlay 那一行继续把投影里那条按住。
  it("让撤掉的历史 boost 能重新顶回来（overlay 按住的那条不算 already）", async () => {
    const db = new FakeD1();
    db.seedSnapshotPost("7");
    const boosted = db.seedSnapshotBoostRow({ id: "51", postId: "7", authorId: USER_ID });

    // 撤掉：投影行删不动 → overlay 记一行（「第二次撤同一行也回 ok」那一组用例盖过这一支）。
    const removed = await call(db, BOOST_DELETES, { body: { p_boost_id: Number(boosted) } });
    expect(await removed.json()).toEqual({ ok: true });
    expect(db.boostOverlay.has(`supabase\u0000${boosted}`)).toBe(true);

    // 再顶：查重叠了 overlay，所以不再是 `already`；落一条新的本机行。
    const again = await call(db, BOOSTS, { body: { p_post_id: 7, p_body: "再顶一次" } });
    expect(again.status).toBe(200);
    expect(await again.json()).toEqual({ ok: true });
    expect(db.boosts.size).toBe(1);
    expect([...db.boosts.values()][0].id).not.toBe(boosted);
    // overlay 那一行留着：它按住的是投影里那条旧的，不该被新行挤掉。
    expect(db.boostOverlay.has(`supabase\u0000${boosted}`)).toBe(true);
  });

  it("没撤过的投影 boost 仍然回 already", async () => {
    const db = new FakeD1();
    db.seedSnapshotPost("7");
    db.seedSnapshotBoostRow({ id: "52", postId: "7", authorId: USER_ID });

    const response = await call(db, BOOSTS, { body: { p_post_id: 7, p_body: "顶" } });
    expect(await response.json()).toEqual({ ok: false, reason: "already" });
    expect(db.boosts.size).toBe(0);
    expect(db.boostOverlay.size).toBe(0);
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

describe("boosting a reply", () => {
  it("records a reply boost and returns the public row when requested", async () => {
    const db = new FakeD1();
    db.seedSnapshotPost("7", { authorId: OTHER_ID });
    db.seedSnapshotComment("9", { postId: "7", author: "老楼", authorId: OTHER_ID });

    const response = await call(db, COMMENT_BOOSTS, {
      body: {
        p_post_id: 7,
        p_comment_id: 9,
        p_body: "  顶一下  ",
        p_author: "  张三  ",
        p_author_id: OTHER_ID,
        p_return_boost: true,
      },
    });

    expect(response.status).toBe(200);
    const answer = await response.json();
    expect(answer).toEqual({
      ok: true,
      boost: {
        id: expect.any(String),
        post_id: "7",
        comment_id: "9",
        body: "顶一下",
        author: "张三",
        author_id: USER_ID,
        created_at: expect.stringMatching(/^\d{4}-\d{2}-\d{2}T\d{2}:\d{2}:\d{2}\.\d{3}000Z$/),
      },
    });
    expect(Number.isSafeInteger(Number(answer.boost.id))).toBe(true);
    expect(db.boosts.size).toBe(0);
    expect(db.commentBoosts.get(`9\u0000${USER_ID}`)).toEqual(answer.boost);
  });

  it("distinguishes duplicate, self, locked, missing and mismatched targets", async () => {
    const db = new FakeD1();
    db.seedSnapshotPost("7", { authorId: OTHER_ID });
    db.seedSnapshotPost("8", { authorId: OTHER_ID });
    db.seedSnapshotPost("9", { authorId: OTHER_ID, locked: 1 });
    db.seedSnapshotComment("21", { postId: "7", authorId: OTHER_ID });
    db.seedSnapshotComment("22", { postId: "7", authorId: USER_ID });
    db.seedSnapshotComment("23", { postId: "8", authorId: OTHER_ID });
    db.seedSnapshotComment("24", { postId: "9", authorId: OTHER_ID });

    const first = await call(db, COMMENT_BOOSTS, {
      body: { p_post_id: 7, p_comment_id: 21, p_body: "顶" },
    });
    expect(await first.json()).toEqual({ ok: true });

    for (const [body, reason] of [
      [{ p_post_id: 7, p_comment_id: 21, p_body: "再顶" }, "already"],
      [{ p_post_id: 7, p_comment_id: 22, p_body: "顶" }, "own_comment"],
      [{ p_post_id: 9, p_comment_id: 24, p_body: "顶" }, "locked"],
      [{ p_post_id: 999, p_comment_id: 21, p_body: "顶" }, "no_post"],
      [{ p_post_id: 7, p_comment_id: 999, p_body: "顶" }, "no_comment"],
      [{ p_post_id: 7, p_comment_id: 23, p_body: "顶" }, "no_comment"],
    ]) {
      const response = await call(db, COMMENT_BOOSTS, { body });
      expect(response.status).toBe(200);
      expect(await response.json()).toEqual({ ok: false, reason });
    }
    expect(db.commentBoosts.size).toBe(1);
  });

  it("treats tombstoned posts and replies as unboostable", async () => {
    const db = new FakeD1();
    db.seedSnapshotPost("7", { authorId: OTHER_ID });
    db.seedSnapshotPost("8", { authorId: OTHER_ID });
    db.seedSnapshotComment("21", { postId: "7", authorId: OTHER_ID });
    db.seedSnapshotComment("22", { postId: "8", authorId: OTHER_ID });
    db.seedTombstone("post", "7");
    db.seedTombstone("post_comment", "22");

    const deletedPost = await call(db, COMMENT_BOOSTS, {
      body: { p_post_id: 7, p_comment_id: 21, p_body: "顶" },
    });
    expect(await deletedPost.json()).toEqual({ ok: false, reason: "no_post" });

    const deletedReply = await call(db, COMMENT_BOOSTS, {
      body: { p_post_id: 8, p_comment_id: 22, p_body: "顶" },
    });
    expect(await deletedReply.json()).toEqual({ ok: false, reason: "no_comment" });
    expect(db.commentBoosts.size).toBe(0);
  });

  it("normalizes numeric D1 ids and owners before checking or returning them", async () => {
    const db = new FakeD1();
    db.postsSnapshot.set("7", {
      id: 7, locked: 0, comments: 0, likes: 0, author_id: Number(OTHER_ID),
    });
    db.commentsSnapshot.set("9", {
      id: 9, post_id: 7, author_id: Number(OTHER_ID), author: "老楼", body: "一楼",
    });

    const created = await call(db, COMMENT_BOOSTS, {
      body: { p_post_id: 7, p_comment_id: 9, p_body: "顶", p_return_boost: true },
    });
    const answer = await created.json();
    expect(answer).toMatchObject({
      ok: true,
      boost: { post_id: "7", comment_id: "9", author_id: USER_ID },
    });
    expect(answer.boost.id).toEqual(expect.any(String));
    expect(db.commentBoosts.get(`9\u0000${USER_ID}`)).toMatchObject({
      post_id: "7",
      comment_id: "9",
      author_id: USER_ID,
    });

    const duplicate = await call(db, COMMENT_BOOSTS, {
      body: { p_post_id: "7", p_comment_id: "9", p_body: "再顶" },
    });
    expect(await duplicate.json()).toEqual({ ok: false, reason: "already" });
  });

  it("keeps 20-digit post and reply ids as decimal strings", async () => {
    const db = new FakeD1();
    const postId = "9007199254740992";
    const commentId = "99999999999999999999";
    db.seedSnapshotPost(postId, { authorId: OTHER_ID });
    db.seedSnapshotComment(commentId, { postId, authorId: OTHER_ID });

    const response = await call(db, COMMENT_BOOSTS, {
      body: { p_post_id: postId, p_comment_id: commentId, p_body: "顶", p_return_boost: true },
    });
    expect(await response.json()).toMatchObject({
      ok: true,
      boost: { post_id: postId, comment_id: commentId },
    });
    expect(db.commentBoosts.has(`${commentId}\u0000${USER_ID}`)).toBe(true);
  });

  it("allows only the token owner to delete a reply boost and stays idempotent", async () => {
    const db = new FakeD1();
    const foreignId = db.seedLocalCommentBoost({
      id: "1800000000000301", postId: "7", commentId: "9", authorId: OTHER_ID,
    });
    const foreign = await call(db, COMMENT_BOOST_DELETES, {
      body: { p_boost_id: Number(foreignId), p_author_id: OTHER_ID },
    });
    expect(foreign.status).toBe(403);
    expect(await foreign.json()).toEqual({ ok: false, error: "只能撤掉自己发的 boost" });
    expect(db.commentBoosts.has(`9\u0000${OTHER_ID}`)).toBe(true);

    const ownId = db.seedLocalCommentBoost({
      id: 301, postId: 7, commentId: 10, authorId: Number(USER_ID),
    });
    const deleted = await call(db, COMMENT_BOOST_DELETES, { body: { p_boost_id: ownId } });
    expect(deleted.status).toBe(200);
    expect(await deleted.json()).toEqual({ ok: true });
    expect(db.commentBoosts.has(`10\u0000${USER_ID}`)).toBe(false);
    expect(db.commentBoosts.size).toBe(1);

    expect(await (await call(db, COMMENT_BOOST_DELETES, { body: { p_boost_id: ownId } })).json())
      .toEqual({ ok: true });
    expect(await (await call(db, COMMENT_BOOST_DELETES, { body: { p_boost_id: 999 } })).json())
      .toEqual({ ok: true });
  });

  it("rejects unsafe reply boost ids while accepting the maximum safe integer", async () => {
    const db = new FakeD1();
    for (const p_boost_id of [undefined, 0, "0", 9007199254740992, "9007199254740992"]) {
      const response = await call(db, COMMENT_BOOST_DELETES, { body: { p_boost_id } });
      expect(response.status).toBe(400);
      expect(await response.json()).toEqual({ error: "invalid_body", field: "boostId" });
    }

    const maxSafe = await call(db, COMMENT_BOOST_DELETES, {
      body: { p_boost_id: "9007199254740991" },
    });
    expect(maxSafe.status).toBe(200);
    expect(await maxSafe.json()).toEqual({ ok: true });
  });

  it("removes reply boosts with local hard-deleted posts and replies", async () => {
    const byPost = new FakeD1();
    const postId = byPost.seedLocalPost({ authorId: USER_ID });
    const postReply = byPost.seedLocalComment({ postId, authorId: OTHER_ID });
    expect(await (await call(byPost, COMMENT_BOOSTS, {
      body: { p_post_id: postId, p_comment_id: postReply, p_body: "顶" },
    })).json()).toEqual({ ok: true });
    expect(byPost.commentBoosts.size).toBe(1);

    const postDeleted = await call(byPost, POST_DELETES, { body: { p_id: Number(postId) } });
    expect(await postDeleted.json()).toEqual({ ok: true });
    expect(byPost.posts.has(postId)).toBe(false);
    expect(byPost.tombstones.has(`post_comment\u0000${postReply}`)).toBe(true);
    expect(byPost.commentBoosts.size).toBe(0);

    const byReply = new FakeD1();
    const localPost = byReply.seedLocalPost({ authorId: USER_ID });
    const replyId = byReply.seedLocalComment({ postId: localPost, authorId: OTHER_ID });
    expect(await (await call(byReply, COMMENT_BOOSTS, {
      body: { p_post_id: localPost, p_comment_id: replyId, p_body: "顶" },
    })).json()).toEqual({ ok: true });

    const denied = await call(byReply, COMMENT_DELETES, { body: { p_id: Number(replyId) } });
    expect(denied.status).toBe(403);
    expect(byReply.commentBoosts.size).toBe(1);

    const replyDeleted = await call(byReply, COMMENT_DELETES, {
      token: OTHER_TOKEN,
      body: { p_id: Number(replyId) },
    });
    expect(await replyDeleted.json()).toEqual({ ok: true });
    expect(byReply.comments.has(replyId)).toBe(false);
    expect(byReply.tombstones.has(`post_comment\u0000${replyId}`)).toBe(true);
    expect(byReply.commentBoosts.size).toBe(0);
  });

  it("preserves an existing boost row when a snapshot reply is tombstoned", async () => {
    const db = new FakeD1();
    db.seedSnapshotPost("7", { authorId: OTHER_ID });
    const replyId = db.seedSnapshotComment("31", { postId: "7", authorId: OTHER_ID });
    expect(await (await call(db, COMMENT_BOOSTS, {
      body: { p_post_id: 7, p_comment_id: Number(replyId), p_body: "顶" },
    })).json()).toEqual({ ok: true });

    const deleted = await call(db, COMMENT_DELETES, {
      token: OTHER_TOKEN,
      body: { p_id: Number(replyId) },
    });
    expect(await deleted.json()).toEqual({ ok: true });
    expect(db.tombstones.has(`post_comment\u0000${replyId}`)).toBe(true);
    expect(db.commentsSnapshot.has(replyId)).toBe(true);
    expect(db.commentBoosts.size).toBe(1);

    const again = await call(db, COMMENT_BOOSTS, {
      body: { p_post_id: 7, p_comment_id: Number(replyId), p_body: "再顶" },
    });
    expect(await again.json()).toEqual({ ok: false, reason: "no_comment" });
    expect(db.commentBoosts.size).toBe(1);
  });

  it("returns 405 with the route's exact Allow header for unsupported methods", async () => {
    const db = new FakeD1();
    for (const [path, allow] of [[COMMENT_BOOSTS, "GET, POST"], [COMMENT_BOOST_DELETES, "POST"]]) {
      const response = await postWrite(
        new Request(`https://edge.test${path}`, { method: "DELETE" }),
        env(db),
      );
      expect(response.status).toBe(405);
      expect(response.headers.get("Allow")).toBe(allow);
    }
  });
});

// ---------------------------------------------------------------- 撤 boost（post_boost_delete）
// 客户端 `PostStore.deleteBoost` 以前只打 Supabase 的 `post_boost_delete`，而数据面整体 402 ——
// 「撤掉自己那条」一直是转圈然后失败。这条路由就是它现在的落点：只认 token 认出来的身份
// （自报的 `p_author_id` 不看），撤不动别人的回 403，重复撤幂等。
// 0034 起**历史投影里的那条也撤得掉**（overlay + 视图重定义），不再回「这条 boost 是历史投影，撤不了」。
describe("撤掉自己发的那条 boost（post_boost_delete）", () => {
  it("refuses an unauthenticated delete before touching D1", async () => {
    const db = new FakeD1();
    const id = db.seedLocalBoost();
    const response = await call(db, BOOST_DELETES, { token: null, body: { p_boost_id: Number(id) } });

    expect(response.status).toBe(401);
    expect(await response.json()).toEqual({ error: "identity_required" });
    expect(db.boosts.size).toBe(1);
  });

  it("refuses a banned principal", async () => {
    const db = new FakeD1({ banned: true });
    const id = db.seedLocalBoost();
    const response = await call(db, BOOST_DELETES, { body: { p_boost_id: Number(id) } });

    expect(response.status).toBe(403);
    expect(await response.json()).toEqual({ error: "banned" });
    expect(db.boosts.size).toBe(1);
  });

  it("rejects a missing or malformed boost id and names the field", async () => {
    const db = new FakeD1();
    for (const body of [{}, { p_boost_id: 0 }, { p_boost_id: "０" }, { p_boost_id: 3.14 }]) {
      const response = await call(db, BOOST_DELETES, { body });
      expect(response.status).toBe(400);
      expect(await response.json()).toEqual({ error: "invalid_body", field: "boostId" });
    }
  });

  it("撤自己那一条：本机行没了，回 {ok:true}", async () => {
    const db = new FakeD1();
    const id = db.seedLocalBoost({ postId: "7", authorId: USER_ID });

    const response = await call(db, BOOST_DELETES, { body: { p_boost_id: Number(id) } });
    expect(response.status).toBe(200);
    expect(await response.json()).toEqual({ ok: true });
    expect(db.boosts.size).toBe(0);
  });

  it("id 用十进制字符串发也一样（客户端两种写法都可能有）", async () => {
    const db = new FakeD1();
    const id = db.seedLocalBoost();

    const response = await call(db, BOOST_DELETES, { body: { p_boost_id: id } });
    expect(await response.json()).toEqual({ ok: true });
    expect(db.boosts.size).toBe(0);
  });

  it("撤别人的那一条：403 + 一句话，行一个字都不动", async () => {
    const db = new FakeD1();
    const id = db.seedLocalBoost({ authorId: OTHER_ID });

    const response = await call(db, BOOST_DELETES, { body: { p_boost_id: Number(id) } });
    expect(response.status).toBe(403);
    expect(await response.json()).toEqual({ ok: false, error: "只能撤掉自己发的 boost" });
    expect(db.boosts.size).toBe(1);
  });

  it("自报的 p_author_id 不算：身份只认请求头里的 token", async () => {
    const db = new FakeD1();
    const id = db.seedLocalBoost({ authorId: OTHER_ID });

    const response = await call(db, BOOST_DELETES, {
      body: { p_boost_id: Number(id), p_author_id: OTHER_ID },
    });
    expect(response.status).toBe(403);
    expect(db.boosts.size).toBe(1);
  });

  it("重复撤同一条是幂等的：第二次仍然回 true", async () => {
    const db = new FakeD1();
    const id = db.seedLocalBoost();

    expect(await (await call(db, BOOST_DELETES, { body: { p_boost_id: Number(id) } })).json()).toEqual({ ok: true });
    expect(await (await call(db, BOOST_DELETES, { body: { p_boost_id: Number(id) } })).json()).toEqual({ ok: true });
    expect(db.boosts.size).toBe(0);
  });

  it("谁都不认识的 id 也回 true（与「刚撤过」是同一种终态，不是失败）", async () => {
    const db = new FakeD1();
    const response = await call(db, BOOST_DELETES, { body: { p_boost_id: 999 } });

    expect(response.status).toBe(200);
    expect(await response.json()).toEqual({ ok: true });
  });

  // 0034：历史投影里的 boost（Supabase 时代顶的那条）也能撤。
  // 投影表整表覆盖、删不动，`content_deletions.kind` 的 CHECK 又没有 post_boost 一档，
  // 所以落点是一张 overlay：写一行「谁撤了哪一条」，`post_boosts_visible` 据此滤掉。
  it("撤自己的历史 boost（投影行）：写 overlay，回 {ok:true}", async () => {
    const db = new FakeD1();
    const id = db.seedSnapshotBoostRow({ authorId: USER_ID });

    const response = await call(db, BOOST_DELETES, { body: { p_boost_id: Number(id) } });
    expect(response.status).toBe(200);
    expect(await response.json()).toEqual({ ok: true });
    // 投影表本身一行不动（它是整表覆盖的）：「撤掉」这件事记在 overlay 里。
    expect(db.boostRowsSnapshot.size).toBe(1);
    const row = db.boostOverlay.get(`supabase\u0000${id}`);
    expect(row).toMatchObject({ source_system: "supabase", source_id: id, owner_id: USER_ID });
    // 时间是定长 UTC（`canonicalUtc`）：overlay 的 CHECK 就是按这个形状写的。
    expect(row.created_at).toMatch(/^\d{4}-\d{2}-\d{2}T\d{2}:\d{2}:\d{2}\.\d{3}000Z$/);
  });

  it("撤别人的历史 boost：403 + 一句话，overlay 一个字都不写", async () => {
    const db = new FakeD1();
    const id = db.seedSnapshotBoostRow({ authorId: OTHER_ID });

    const response = await call(db, BOOST_DELETES, { body: { p_boost_id: Number(id) } });
    expect(response.status).toBe(403);
    expect(await response.json()).toEqual({ ok: false, error: "只能撤掉自己发的 boost" });
    expect(db.boostOverlay.size).toBe(0);
    expect(db.boostRowsSnapshot.size).toBe(1);
  });

  it("重复撤同一条历史 boost 是幂等的：第二次仍回 true，overlay 仍只有一行", async () => {
    const db = new FakeD1();
    const id = db.seedSnapshotBoostRow({ authorId: USER_ID });

    expect(await (await call(db, BOOST_DELETES, { body: { p_boost_id: Number(id) } })).json()).toEqual({ ok: true });
    expect(await (await call(db, BOOST_DELETES, { body: { p_boost_id: Number(id) } })).json()).toEqual({ ok: true });
    expect(db.boostOverlay.size).toBe(1);
    expect(db.boostRowsSnapshot.size).toBe(1);
  });

  it("发一条再撤一条：从端点发出去的那条也能按 id 撤掉", async () => {
    const db = new FakeD1();
    db.seedSnapshotPost("7");
    expect(await (await call(db, BOOSTS, { body: { p_post_id: 7, p_body: "顶" } })).json()).toEqual({ ok: true });

    // boost_add 只回 `{ok:true}`，id 是详情页从投影里读回来的那一格（`GET /api/v1/post-boosts`）。
    const [row] = [...db.boosts.values()];
    const response = await call(db, BOOST_DELETES, { body: { p_boost_id: Number(row.id) } });
    expect(response.status).toBe(200);
    expect(await response.json()).toEqual({ ok: true });
    expect(db.boosts.size).toBe(0);
  });

  it("rate limits the 41st delete in the same minute（与顶一下同一档）", async () => {
    const db = new FakeD1();
    for (let index = 0; index < 40; index += 1) {
      const ok = await call(db, BOOST_DELETES, { body: { p_boost_id: 999 } });
      expect(ok.status).toBe(200);
    }

    const limited = await call(db, BOOST_DELETES, { body: { p_boost_id: 999 } });
    expect(limited.status).toBe(429);
    expect((await limited.json()).error).toBe("rate_limited");
  });

  it("这条新路由也只吃 POST：GET 交回快照读侧，别的动词 405 且 Allow: POST", async () => {
    const db = new FakeD1();
    expect(await postWrite(new Request(`https://edge.test${BOOST_DELETES}`, { method: "GET" }), env(db))).toBeNull();

    const response = await postWrite(new Request(`https://edge.test${BOOST_DELETES}`, { method: "DELETE" }), env(db));
    expect(response.status).toBe(405);
    expect(response.headers.get("Allow")).toBe("POST");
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

// ---------------------------------------------------------------- 0025：点赞（原 `post_like`）
describe("liking a post", () => {
  it("refuses an unauthenticated like before touching D1", async () => {
    const db = new FakeD1();
    db.seedSnapshotPost("7");
    const response = await call(db, LIKES, { token: null, body: { p_post_id: 7 } });

    expect(response.status).toBe(401);
    expect(await response.json()).toEqual({ error: "identity_required" });
    expect(db.likes.size).toBe(0);
  });

  it("refuses a banned principal", async () => {
    const db = new FakeD1({ banned: true });
    db.seedSnapshotPost("7");
    const response = await call(db, LIKES, { body: { p_post_id: 7 } });

    expect(response.status).toBe(403);
    expect(await response.json()).toEqual({ error: "banned" });
    expect(db.likes.size).toBe(0);
  });

  it("rejects a missing post id and an unreadable p_like, naming the field", async () => {
    const db = new FakeD1();
    db.seedSnapshotPost("7");
    for (const [body, field] of [
      [{}, "postId"],
      [{ p_post_id: "0" }, "postId"],
      [{ p_post_id: "abc" }, "postId"],
      [{ p_post_id: 7, p_like: "不是布尔" }, "like"],
    ]) {
      const response = await call(db, LIKES, { body });
      expect(response.status).toBe(400);
      expect(await response.json()).toEqual({ error: "invalid_body", field });
    }
    expect(db.likes.size).toBe(0);
  });

  it("answers 这个帖子不在了 for a post nobody knows and for one already deleted", async () => {
    const db = new FakeD1();
    const unknown = await call(db, LIKES, { body: { p_post_id: 999 } });
    expect(unknown.status).toBe(200);
    expect(await unknown.json()).toEqual({ ok: false, error: "这个帖子不在了" });

    db.seedSnapshotPost("7");
    db.seedTombstone("post", "7");
    const removed = await call(db, LIKES, { body: { p_post_id: 7 } });
    expect(await removed.json()).toEqual({ ok: false, error: "这个帖子不在了" });
    expect(db.likes.size).toBe(0);
  });

  it("记录一人一赞：再点一次还是那一个，回答 {likes, mine_like}", async () => {
    const db = new FakeD1();
    db.seedSnapshotPost("7");

    const first = await call(db, LIKES, { body: { p_post_id: 7 } });
    expect(first.status).toBe(200);
    expect(await first.json()).toEqual({ likes: 1, mine_like: true });
    expect(db.likes.size).toBe(1);

    const again = await call(db, LIKES, { body: { p_post_id: 7, p_like: true } });
    expect(await again.json()).toEqual({ likes: 1, mine_like: true });
    expect(db.likes.size).toBe(1);
  });

  it("p_like=false 取消点赞（可取消，不是一次性）", async () => {
    const db = new FakeD1();
    db.seedSnapshotPost("7");
    await call(db, LIKES, { body: { p_post_id: 7 } });

    const canceled = await call(db, LIKES, { body: { p_post_id: 7, p_like: false } });
    expect(await canceled.json()).toEqual({ likes: 0, mine_like: false });
    // 0050：取消是 active = 0，行保留（基线标记不能丢）。
    expect(db.likes.size).toBe(1);
    expect([...db.likes.values()][0].active).toBe(0);

    // 已经没赞了再取消：不报错，也不动计数。
    const twice = await call(db, LIKES, { body: { p_post_id: 7, p_like: false } });
    expect(await twice.json()).toEqual({ likes: 0, mine_like: false });
  });

  it("导入的旧赞：重复赞不重复计数，取消减 1，重赞回到快照值", async () => {
    const db = new FakeD1();
    db.seedSnapshotPost("7", { likes: 5 });
    db.likes.set(`7\u0000${USER_ID}`, {
      post_id: "7", actor: USER_ID, origin: "supabase", baseline_present: 1, active: 1,
    });

    const again = await call(db, LIKES, { body: { p_post_id: 7 } });
    expect(await again.json()).toEqual({ likes: 5, mine_like: true });

    const off = await call(db, LIKES, { body: { p_post_id: 7, p_like: false } });
    expect(await off.json()).toEqual({ likes: 4, mine_like: false });

    const offAgain = await call(db, LIKES, { body: { p_post_id: 7, p_like: false } });
    expect(await offAgain.json()).toEqual({ likes: 4, mine_like: false });
    expect(db.likes.size).toBe(1);

    const back = await call(db, LIKES, { body: { p_post_id: 7 } });
    expect(await back.json()).toEqual({ likes: 5, mine_like: true });
  });

  it("赞数是投影基线加上本机新行（与视图同一口径）", async () => {
    const db = new FakeD1();
    db.seedSnapshotPost("7", { likes: 5 });

    const liked = await call(db, LIKES, { body: { p_post_id: 7 } });
    expect((await liked.json()).likes).toBe(6);

    // 另一个身份再赞一次：基线 5 + 本机两行。
    const other = await call(db, LIKES, { token: OTHER_TOKEN, body: { p_post_id: 7 } });
    expect((await other.json()).likes).toBe(7);
    expect(db.likes.size).toBe(2);

    const canceled = await call(db, LIKES, { token: OTHER_TOKEN, body: { p_post_id: 7, p_like: false } });
    expect((await canceled.json()).likes).toBe(6);
  });

  it("本机发的帖也能赞（likes 从 0 起算）", async () => {
    const db = new FakeD1();
    const created = await (await call(db, POSTS, { body: { p_title: "标题", p_body: LONG_BODY } })).json();

    const liked = await call(db, LIKES, { body: { p_post_id: created.id } });
    expect(await liked.json()).toEqual({ likes: 1, mine_like: true });
  });

  it("rate limits the 41st like in the same minute", async () => {
    const db = new FakeD1();
    db.seedSnapshotPost("7");
    for (let index = 0; index < 40; index += 1) {
      const ok = await call(db, LIKES, { body: { p_post_id: 7 } });
      expect(ok.status).toBe(200);
    }

    const limited = await call(db, LIKES, { body: { p_post_id: 7 } });
    expect(limited.status).toBe(429);
    expect((await limited.json()).error).toBe("rate_limited");
  });
});

// ---------------------------------------------------------------- 0025：改帖（原 `post_update`）
describe("editing a post", () => {
  it("refuses an unauthenticated edit and a banned principal", async () => {
    const anonymousDb = new FakeD1();
    const id = anonymousDb.seedLocalPost();
    const anonymous = await call(anonymousDb, POSTS, { token: null, body: { p_id: Number(id), p_title: "新标题" } });
    expect(anonymous.status).toBe(401);
    expect(anonymousDb.posts.get(id).title).toBe("老标题");

    const bannedDb = new FakeD1({ banned: true });
    const bannedId = bannedDb.seedLocalPost();
    const banned = await call(bannedDb, POSTS, { body: { p_id: Number(bannedId), p_title: "新标题" } });
    expect(banned.status).toBe(403);
    expect(bannedDb.posts.get(bannedId).title).toBe("老标题");
  });

  it("rejects a malformed id / title / tags and names the field", async () => {
    const db = new FakeD1();
    const id = db.seedLocalPost();
    for (const [body, field] of [
      [{ p_id: "abc", p_title: "新标题" }, "id"],
      [{ p_id: Number(id), p_title: 42 }, "title"],
      [{ p_id: Number(id), p_title: "新标题", p_tags: "不是数组" }, "tags"],
    ]) {
      const response = await call(db, POSTS, { body });
      expect(response.status).toBe(400);
      expect(await response.json()).toEqual({ error: "invalid_body", field });
    }
    expect(db.posts.get(id).title).toBe("老标题");
  });

  it("answers 标题不能空 without touching the row", async () => {
    const db = new FakeD1();
    const id = db.seedLocalPost();
    const response = await call(db, POSTS, { body: { p_id: Number(id), p_title: "   " } });

    expect(response.status).toBe(200);
    expect(await response.json()).toEqual({ ok: false, error: "标题不能空" });
    expect(db.posts.get(id).title).toBe("老标题");
  });

  it("改帖没有 100 字门槛：短正文照样改得进去（那道闸只管发帖）", async () => {
    const db = new FakeD1();
    const id = db.seedLocalPost();
    const response = await call(db, POSTS, {
      body: { p_id: Number(id), p_title: "新标题", p_body: "短", p_author: "某人", p_category: "闲聊", p_tags: [" 标签 ", "标签"] },
    });

    expect(response.status).toBe(200);
    expect(await response.json()).toEqual({ ok: true, id: Number(id) });
    // 改完能读回：标题/正文就地更新，identity 不动，标签按发帖同一套规则归整。
    expect(db.posts.get(id)).toMatchObject({
      title: "新标题", body: "短", author_id: USER_ID, category: "闲聊",
    });
    expect(JSON.parse(db.posts.get(id).tags_json)).toEqual(["标签"]);
  });

  it("越权改别人的帖回 403（不是 404），行一个字都不动", async () => {
    const db = new FakeD1();
    const theirs = db.seedLocalPost({ authorId: OTHER_ID });

    const response = await call(db, POSTS, { body: { p_id: Number(theirs), p_title: "抢改" } });
    expect(response.status).toBe(403);
    expect(await response.json()).toEqual({ ok: false, error: "只有作者本人能改" });
    expect(db.posts.get(theirs).title).toBe("老标题");
  });

  it("answers 这个帖子不在了 for an id nobody knows", async () => {
    const db = new FakeD1();
    const response = await call(db, POSTS, { body: { p_id: 1800000000000099, p_title: "新标题" } });

    expect(response.status).toBe(200);
    expect(await response.json()).toEqual({ ok: false, error: "这个帖子不在了" });
  });

  it("refuses a locked post", async () => {
    const db = new FakeD1();
    const id = db.seedLocalPost({ locked: 1 });
    const response = await call(db, POSTS, { body: { p_id: Number(id), p_title: "新标题" } });

    expect(await response.json()).toEqual({ ok: false, error: "这条帖子已经锁了，改不了" });
    expect(db.posts.get(id).title).toBe("老标题");
  });

  it("改投影里的历史帖：值落覆盖表（视图那边 coalesce 盖回去）", async () => {
    const db = new FakeD1();
    db.seedSnapshotPost("7", { authorId: USER_ID });

    const response = await call(db, POSTS, { body: { p_id: 7, p_title: "改过的标题", p_body: "改过的正文" } });
    expect(response.status).toBe(200);
    expect(await response.json()).toEqual({ ok: true, id: 7 });

    const edit = db.edits.get("post\u00007");
    expect(edit.author_id).toBe(USER_ID);
    expect(JSON.parse(edit.payload_json)).toMatchObject({ title: "改过的标题", body: "改过的正文" });
    // 投影行没被碰（它是整表覆盖的只读投影）。
    expect(db.postsSnapshot.get("7").title).toBeUndefined();
  });

  it("rate limits the 11th edit in the same minute", async () => {
    const db = new FakeD1();
    const id = db.seedLocalPost();
    for (let index = 0; index < 10; index += 1) {
      const ok = await call(db, POSTS, { body: { p_id: Number(id), p_title: `第 ${index} 次` } });
      expect(ok.status).toBe(200);
    }

    const limited = await call(db, POSTS, { body: { p_id: Number(id), p_title: "第 11 次" } });
    expect(limited.status).toBe(429);
  });
});

// ---------------------------------------------------------------- 0025：删帖（原 `post_delete`）
describe("deleting a post", () => {
  it("refuses an unauthenticated delete and a banned principal", async () => {
    const anonymousDb = new FakeD1();
    const id = anonymousDb.seedLocalPost();
    const anonymous = await call(anonymousDb, POST_DELETES, { token: null, body: { p_id: Number(id) } });
    expect(anonymous.status).toBe(401);
    expect(anonymousDb.posts.size).toBe(1);

    const bannedDb = new FakeD1({ banned: true });
    const bannedId = bannedDb.seedLocalPost();
    const banned = await call(bannedDb, POST_DELETES, { body: { p_id: Number(bannedId) } });
    expect(banned.status).toBe(403);
    expect(bannedDb.posts.size).toBe(1);
  });

  it("rejects a missing id", async () => {
    const db = new FakeD1();
    const response = await call(db, POST_DELETES, { body: {} });

    expect(response.status).toBe(400);
    expect(await response.json()).toEqual({ error: "invalid_body", field: "id" });
  });

  it("越权删别人的帖回 403（不是 404），行还在", async () => {
    const db = new FakeD1();
    const theirs = db.seedLocalPost({ authorId: OTHER_ID });

    const response = await call(db, POST_DELETES, { body: { p_id: Number(theirs) } });
    expect(response.status).toBe(403);
    expect(await response.json()).toEqual({ ok: false, error: "只有作者本人能删" });
    expect(db.posts.has(theirs)).toBe(true);
    expect(db.tombstones.size).toBe(0);
  });

  it("删自己的帖：行没了、赞清了、回帖一起进墓碑", async () => {
    const db = new FakeD1();
    const created = await (await call(db, POSTS, { body: { p_title: "标题", p_body: LONG_BODY } })).json();
    const reply = await (await call(db, COMMENTS, { body: { p_post_id: created.id, p_body: "一楼" } })).json();
    await call(db, LIKES, { body: { p_post_id: created.id } });

    const response = await call(db, POST_DELETES, { body: { p_id: created.id } });
    expect(response.status).toBe(200);
    expect(await response.json()).toEqual({ ok: true });

    // 删完读不回：本机行没了，墓碑写下了，点赞与回帖都被带走。
    expect(db.posts.has(String(created.id))).toBe(false);
    expect(db.tombstones.has(`post\u0000${created.id}`)).toBe(true);
    expect(db.likes.size).toBe(0);
    expect(db.tombstones.has(`post_comment\u0000${reply.id}`)).toBe(true);
  });

  it("删投影里的历史帖：只写墓碑（投影那一行删不掉）", async () => {
    const db = new FakeD1();
    db.seedSnapshotPost("7", { authorId: USER_ID });

    const response = await call(db, POST_DELETES, { body: { p_id: 7 } });
    expect(await response.json()).toEqual({ ok: true });
    expect(db.tombstones.has("post\u00007")).toBe(true);
    expect(db.postsSnapshot.has("7")).toBe(true);
  });

  it("answers 这个帖子不在了 for an unknown id", async () => {
    const db = new FakeD1();
    const response = await call(db, POST_DELETES, { body: { p_id: 1800000000000099 } });

    expect(response.status).toBe(200);
    expect(await response.json()).toEqual({ ok: false, error: "这个帖子不在了" });
  });

  it("删完的帖不能再回帖（墓碑对写侧也生效）", async () => {
    const db = new FakeD1();
    db.seedSnapshotPost("7", { authorId: USER_ID });
    await call(db, POST_DELETES, { body: { p_id: 7 } });

    const reply = await call(db, COMMENTS, { body: { p_post_id: 7, p_body: "还能回吗" } });
    expect(await reply.json()).toEqual({ ok: false, error: "这个帖子不在了" });
    expect(db.comments.size).toBe(0);
  });
});

// ---------------------------------------------------------------- 0025：删回帖（原 `post_comment_delete`）
describe("deleting a reply", () => {
  it("refuses an unauthenticated delete and a banned principal", async () => {
    const anonymousDb = new FakeD1();
    const created = await (await call(anonymousDb, POSTS, { body: { p_title: "标题", p_body: LONG_BODY } })).json();
    const reply = await (await call(anonymousDb, COMMENTS, { body: { p_post_id: created.id, p_body: "一楼" } })).json();
    const anonymous = await call(anonymousDb, COMMENT_DELETES, { token: null, body: { p_id: reply.id } });
    expect(anonymous.status).toBe(401);
    expect(anonymousDb.comments.size).toBe(1);

    const bannedDb = new FakeD1({ banned: true });
    const banned = await call(bannedDb, COMMENT_DELETES, { body: { p_id: reply.id } });
    expect(banned.status).toBe(403);
  });

  it("rejects a missing id", async () => {
    const db = new FakeD1();
    const response = await call(db, COMMENT_DELETES, { body: {} });

    expect(response.status).toBe(400);
    expect(await response.json()).toEqual({ error: "invalid_body", field: "id" });
  });

  it("越权删别人的回帖回 403，楼层还在", async () => {
    const db = new FakeD1();
    const post = await (await call(db, POSTS, { body: { p_title: "标题", p_body: LONG_BODY } })).json();
    const theirs = await (await call(db, COMMENTS, { token: OTHER_TOKEN, body: { p_post_id: post.id, p_body: "别人的楼" } })).json();

    const response = await call(db, COMMENT_DELETES, { body: { p_id: theirs.id } });
    expect(response.status).toBe(403);
    expect(await response.json()).toEqual({ ok: false, error: "只有作者本人能删" });
    expect(db.comments.has(String(theirs.id))).toBe(true);
  });

  it("删自己的回帖：行没了、墓碑写下了（删完读不回）", async () => {
    const db = new FakeD1();
    const post = await (await call(db, POSTS, { body: { p_title: "标题", p_body: LONG_BODY } })).json();
    const reply = await (await call(db, COMMENTS, { body: { p_post_id: post.id, p_body: "一楼" } })).json();

    const response = await call(db, COMMENT_DELETES, { body: { p_id: reply.id } });
    expect(await response.json()).toEqual({ ok: true });
    expect(db.comments.has(String(reply.id))).toBe(false);
    expect(db.tombstones.has(`post_comment\u0000${reply.id}`)).toBe(true);
  });

  it("删投影里的历史回帖：只写墓碑", async () => {
    const db = new FakeD1();
    db.seedSnapshotPost("7");
    db.seedSnapshotComment("31", { postId: "7", authorId: USER_ID });

    const response = await call(db, COMMENT_DELETES, { body: { p_id: 31 } });
    expect(await response.json()).toEqual({ ok: true });
    expect(db.tombstones.has("post_comment\u000031")).toBe(true);
    expect(db.commentsSnapshot.has("31")).toBe(true);
  });

  it("answers 这条回帖不在了 for an unknown id", async () => {
    const db = new FakeD1();
    const response = await call(db, COMMENT_DELETES, { body: { p_id: 1800000000000099 } });

    expect(response.status).toBe(200);
    expect(await response.json()).toEqual({ ok: false, error: "这条回帖不在了" });
  });
});

describe("0025 路由边界", () => {
  it("DELETE /api/v1/post-comments 也是删回帖（与评论那条同形）", async () => {
    const db = new FakeD1();
    const post = await (await call(db, POSTS, { body: { p_title: "标题", p_body: LONG_BODY } })).json();
    const reply = await (await call(db, COMMENTS, { body: { p_post_id: post.id, p_body: "一楼" } })).json();

    const response = await call(db, COMMENTS, { method: "DELETE", body: { p_id: reply.id } });
    expect(await response.json()).toEqual({ ok: true });
    expect(db.comments.has(String(reply.id))).toBe(false);
  });

  it("DELETE /api/v1/post-deletes 与 POST 同一条", async () => {
    const db = new FakeD1();
    const id = db.seedLocalPost();

    const response = await call(db, POST_DELETES, { method: "DELETE", body: { p_id: Number(id) } });
    expect(await response.json()).toEqual({ ok: true });
    expect(db.posts.has(id)).toBe(false);
  });

  it("POST /api/v1/posts 不带 p_id 仍然走发帖（这条路径两种动作用同一个路径）", async () => {
    const db = new FakeD1();
    const response = await call(db, POSTS, { body: { p_title: "标题", p_body: LONG_BODY } });

    expect((await response.json()).id).toBeGreaterThan(0);
    expect(db.posts.size).toBe(1);
  });

  it("仍不认识的新路径一律返回 null", async () => {
    const db = new FakeD1();
    for (const path of ["/api/v1/post-likes/1", "/api/v1/post-likes2", "/api/v1/post-delete"]) {
      expect(await postWrite(new Request(`https://edge.test${path}`, { method: "POST" }), env(db))).toBeNull();
    }
  });
});

// ---------------------------------------------------------------- 赞助墙：我的赞助 / 摘掉自己那一笔
// 原文口径：`server/supabase/migrations/20261128100000_sponsor_amount_decimal.sql`（金额改小数那一版），
// 建档原文在 `.github/sql/sponsor_wall.sql`（`sponsor_mine` / `sponsor_hide` 两个函数体都在里面）。
describe("我的赞助（sponsor_mine）", () => {
  it("refuses an unauthenticated read before touching D1", async () => {
    const db = new FakeD1();
    db.seedOwnedSponsor();
    const response = await call(db, SPONSOR_MINES, { token: null, body: {} });

    expect(response.status).toBe(401);
    expect(await response.json()).toEqual({ error: "identity_required" });
  });

  it("refuses a banned principal", async () => {
    const db = new FakeD1({ banned: true });
    const response = await call(db, SPONSOR_MINES, { body: {} });

    expect(response.status).toBe(403);
    expect(await response.json()).toEqual({ error: "banned" });
  });

  it("answers a bare [] for someone who never sponsored anything", async () => {
    const db = new FakeD1();
    const response = await call(db, SPONSOR_MINES, { body: {} });

    expect(response.status).toBe(200);
    // 原文回的是 `'[]'::jsonb`：空数组，不是 `null`，也不是 `{ok:false}`。
    expect(await response.text()).toBe("[]");
  });

  it("只回自己的：自报的 p_owner 不算，别人的行一条都不进来", async () => {
    const db = new FakeD1();
    const mine = db.seedOwnedSponsor({ id: "1800000000000201", amount: 6.66 });
    db.seedOwnedSponsor({ id: "1800000000000202", owner: OTHER_ID, amount: 9.99 });

    const response = await call(db, SPONSOR_MINES, { body: { p_owner: OTHER_ID } });
    const rows = await response.json();

    expect(rows).toHaveLength(1);
    // 五个键、一个不多一个不少（客户端按 `jsonObject` 逐格读）。
    expect(Object.keys(rows[0]).sort()).toEqual(
      ["amount_exact", "amount_yuan", "created_at", "hidden", "id", "kind"],
    );
    expect(rows[0]).toMatchObject({
      id: Number(mine),
      // 原文 `floor(amount_yuan)::bigint` + `amount_exact`：6.66 记成 ¥6 与 6.66 两栏。
      amount_yuan: 6,
      amount_exact: 6.66,
      kind: "money",
      hidden: false,
    });
  });

  it("含已经撤掉的行（hidden = true），本地与投影合起来按时间倒序", async () => {
    const db = new FakeD1();
    const older = Date.now() - 60_000;
    db.seedOwnedSponsor({ id: "1800000000000301", amount: 3, createdAt: older });
    db.seedOwnedSponsor({ id: "1800000000000302", amount: 8.8, hidden: 1 });
    db.seedSnapshotSponsor("77", { owner: USER_ID, amount: 6.66, createdAt: older - 60_000 });

    const rows = await (await call(db, SPONSOR_MINES, { body: {} })).json();
    expect(rows.map((row) => row.id)).toEqual([1800000000000302, 1800000000000301, 77]);
    // 摘掉的那一笔照样在表里，只是带 hidden = true —— 页面据此回答"我到底记上了没有"。
    expect(rows[0].hidden).toBe(true);
    expect(rows[1].hidden).toBe(false);
    // 投影里的 amount_exact 是它自己那一列（Supabase 时代的小数金额）。
    expect(rows[2].amount_exact).toBe(6.66);
  });

  it("同一个 id 两边都有时以本机为准（投影只是它的过去）", async () => {
    const db = new FakeD1();
    const id = "1800000000000401";
    db.seedOwnedSponsor({ id, amount: 1.5, hidden: 1 });
    db.sponsorsSnapshot.set(id, {
      id, owner: USER_ID, kind: "money", amount_yuan: 1, amount_exact: 1.5, created_at: utcMicros(Date.now()),
    });

    const rows = await (await call(db, SPONSOR_MINES, { body: {} })).json();
    expect(rows).toHaveLength(1);
    expect(rows[0]).toMatchObject({ id: Number(id), hidden: true });
  });

  it("rate limits the 21st read in the same minute", async () => {
    const db = new FakeD1();
    for (let index = 0; index < 20; index += 1) {
      const ok = await call(db, SPONSOR_MINES, { body: {} });
      expect(ok.status).toBe(200);
    }

    const limited = await call(db, SPONSOR_MINES, { body: {} });
    expect(limited.status).toBe(429);
    expect((await limited.json()).error).toBe("rate_limited");
  });
});

describe("摘掉自己那一笔（sponsor_hide）", () => {
  it("refuses an unauthenticated hide and a banned principal", async () => {
    const anonymousDb = new FakeD1();
    const id = anonymousDb.seedOwnedSponsor();
    const anonymous = await call(anonymousDb, SPONSOR_HIDES, { token: null, body: { p_id: Number(id) } });
    expect(anonymous.status).toBe(401);
    expect(anonymousDb.sponsors.get(id).hidden).toBe(0);

    const bannedDb = new FakeD1({ banned: true });
    const bannedId = bannedDb.seedOwnedSponsor();
    const banned = await call(bannedDb, SPONSOR_HIDES, { body: { p_id: Number(bannedId) } });
    expect(banned.status).toBe(403);
    expect(bannedDb.sponsors.get(bannedId).hidden).toBe(0);
  });

  it("rejects a missing or malformed p_id and names the field", async () => {
    const db = new FakeD1();
    for (const body of [{}, { p_id: "0" }, { p_id: "abc" }]) {
      const response = await call(db, SPONSOR_HIDES, { body });
      expect(response.status).toBe(400);
      expect(await response.json()).toEqual({ error: "invalid_body", field: "id" });
    }
  });

  it("摘自己的那一笔：只翻 hidden，行还在（账不抹行）", async () => {
    const db = new FakeD1();
    const id = db.seedOwnedSponsor({ id: "1800000000000501", amount: 8.8 });

    const response = await call(db, SPONSOR_HIDES, { body: { p_id: Number(id), p_owner: "" } });
    expect(response.status).toBe(200);
    // 原文回布尔：客户端读的是 `jsonPrimitive.booleanOrNull`。
    expect(await response.text()).toBe("true");
    expect(db.sponsors.get(id).hidden).toBe(1);
    expect(db.sponsors.size).toBe(1);
  });

  it("摘别人的那一笔：回 false，行一个字都不动（原文 found = false，不是 403）", async () => {
    const db = new FakeD1();
    const theirs = db.seedOwnedSponsor({ id: "1800000000000601", owner: OTHER_ID });

    const response = await call(db, SPONSOR_HIDES, { body: { p_id: Number(theirs) } });
    expect(response.status).toBe(200);
    expect(await response.text()).toBe("false");
    expect(db.sponsors.get(theirs).hidden).toBe(0);
  });

  it("重复摘同一笔是幂等的：第二次仍然回 true", async () => {
    const db = new FakeD1();
    const id = db.seedOwnedSponsor();

    expect(await (await call(db, SPONSOR_HIDES, { body: { p_id: Number(id) } })).text()).toBe("true");
    expect(await (await call(db, SPONSOR_HIDES, { body: { p_id: Number(id) } })).text()).toBe("true");
    expect(db.sponsors.get(id).hidden).toBe(1);
  });

  it("摘一个不存在的 id 回 false", async () => {
    const db = new FakeD1();
    const response = await call(db, SPONSOR_HIDES, { body: { p_id: 1800000000000999 } });

    expect(response.status).toBe(200);
    expect(await response.text()).toBe("false");
  });

  it("rate limits the 11th hide in the same minute", async () => {
    const db = new FakeD1();
    const id = db.seedOwnedSponsor();
    for (let index = 0; index < 10; index += 1) {
      const ok = await call(db, SPONSOR_HIDES, { body: { p_id: Number(id) } });
      expect(ok.status).toBe(200);
    }

    const limited = await call(db, SPONSOR_HIDES, { body: { p_id: Number(id) } });
    expect(limited.status).toBe(429);
    expect((await limited.json()).error).toBe("rate_limited");
  });

  it("两条新路由也只吃 POST：GET 交回快照读侧，别的动词 405 且 Allow: POST", async () => {
    const db = new FakeD1();
    for (const path of [SPONSOR_MINES, SPONSOR_HIDES]) {
      expect(await postWrite(new Request(`https://edge.test${path}`, { method: "GET" }), env(db))).toBeNull();

      const response = await postWrite(new Request(`https://edge.test${path}`, { method: "DELETE" }), env(db));
      expect(response.status).toBe(405);
      expect(response.headers.get("Allow")).toBe("POST");
    }
  });
});
// ---------------------------------------------------------------- 0031：投影旧账也能摘掉
// 背景：Supabase 时代的赞助落在 `sponsor_entries_snapshot`（整表覆盖），本机 `UPDATE` 碰不到它。
// 所以 `hidden` 这一列对投影行永远无效，摘一笔得靠 overlay 记一行、视图据此滤掉。
describe("投影旧账也能摘掉（0031 sponsor_hidden_overlay）", () => {
  it("摘投影里自己那一笔：回 true，overlay 记一行，投影表本身一个字不动", async () => {
    const db = new FakeD1();
    db.seedSnapshotSponsor("77", { owner: USER_ID, amount: 6.66 });

    const response = await call(db, SPONSOR_HIDES, { body: { p_id: 77 } });
    expect(response.status).toBe(200);
    expect(await response.text()).toBe("true");
    expect(db.overlay.get("supabase\u000077")).toMatchObject({
      source_system: "supabase", source_id: "77", owner_id: USER_ID,
    });
    // 摘是叠加，不是改写：投影行原样留着（下一轮导入也不该被我们改过）。
    expect(db.sponsorsSnapshot.get("77")).toMatchObject({ owner: USER_ID, amount_exact: 6.66 });
  });

  it("摘投影里别人的那一笔：回 false，overlay 一个字都不写", async () => {
    const db = new FakeD1();
    db.seedSnapshotSponsor("78", { owner: OTHER_ID });

    const response = await call(db, SPONSOR_HIDES, { body: { p_id: 78 } });
    expect(response.status).toBe(200);
    expect(await response.text()).toBe("false");
    expect(db.overlay.size).toBe(0);
  });

  it("重复摘同一笔投影行：幂等，overlay 只有一行", async () => {
    const db = new FakeD1();
    db.seedSnapshotSponsor("79", { owner: USER_ID });

    expect(await (await call(db, SPONSOR_HIDES, { body: { p_id: 79 } })).text()).toBe("true");
    expect(await (await call(db, SPONSOR_HIDES, { body: { p_id: 79 } })).text()).toBe("true");
    expect(db.overlay.size).toBe(1);
  });

  it("我的记录：本机行 + 投影行合起来，同一 id 只留一条（本机优先），被按住的投影行仍看得见", async () => {
    const db = new FakeD1();
    const shared = "1800000000000701";
    db.seedOwnedSponsor({ id: shared, amount: 1.5, hidden: 1 });
    db.sponsorsSnapshot.set(shared, {
      id: shared, owner: USER_ID, kind: "money", amount_exact: 1.5, created_at: utcMicros(Date.now()),
    });
    db.seedSnapshotSponsor("80", { owner: USER_ID, amount: 6.66 });
    db.seedSnapshotSponsor("81", { owner: OTHER_ID, amount: 9.99 });
    // 投影里那一笔先被摘掉：它仍在「我的记录」里，只是 hidden 报 true。
    expect(await (await call(db, SPONSOR_HIDES, { body: { p_id: 80 } })).text()).toBe("true");

    const rows = await (await call(db, SPONSOR_MINES, { body: {} })).json();
    expect(rows.map((row) => row.id).sort((a, b) => a - b)).toEqual([80, Number(shared)]);
    expect(rows.find((row) => row.id === 80)).toMatchObject({ hidden: true, amount_exact: 6.66 });
    expect(rows.find((row) => row.id === Number(shared))).toMatchObject({ hidden: true });
  });
});
