// 机场域写侧（edge/src/airport-write.js）的套件，与其余 edge 测试一样用 vitest（CI 跑 `npm test`）。
//
// FakeD1 和 post-write.test.js / vote-write.test.js 里那个同源，是「协议/状态机替身」，不是 SQLite
// 模拟器：它只证明 Worker 的分支与参数绑定，不证明真实 D1 的 SQL 语法、约束、视图或并发
// （那部分由 `node scripts/verify-writes-sqlite.mjs` 用真引擎跑）。
import { describe, expect, it } from "vitest";

import { airportWrite } from "./airport-write.js";
import { hmacFingerprint } from "./identity.js";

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
    this.favorites = [];
    this.counts = {};
    this.entries = new Map();
    this.entriesSnapshot = new Map();
    this.votes = new Map();
    this.ratings = new Map();
    this.crowds = new Map();
    this.crowdsSnapshot = new Map();
    this.archivedCrowds = new Set();
    this.crowdOverrides = new Map();
    this.pledges = new Map();
    this.conversations = new Map();
    this.conversationMembers = new Map();
    this.chatSeq = { next_conversation: 1 };
    this.principals = new Map();
    this.comments = new Map();
    this.audits = new Map();
    this.shadows = new Map();
    this.hiddenShadows = new Set();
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

  effectiveCrowd(id, { includeArchived = false } = {}) {
    id = String(id);
    const local = this.crowds.get(id);
    const snapshot = this.crowdsSnapshot.get(id);
    const base = local ?? snapshot;
    const archived = this.archivedCrowds.has(id) ? 1 : 0;
    if (!base || (archived && !includeArchived)) return null;
    const override = this.crowdOverrides.get(id);
    const pledges = [...this.pledges.values()].filter((row) => String(row.crowd_id) === id);
    const joined = Number(snapshot?.joined ?? snapshot?.joined_count ?? 0)
      + pledges.length - pledges.filter((row) => Number(row.baseline_present ?? 0) === 1).length;
    const target = Number(override?.target ?? base.target);
    const baseStatus = local && String(local.status) !== "open"
      ? String(local.status) : String(snapshot?.status ?? "open");
    const status = String(override?.status ?? baseStatus);
    return {
      ...base, ...override, id, target, joined, archived, managed: override ? 1 : 0,
      status: status === "open" && joined >= target ? "funded" : status,
      group_id: local?.group_id ?? snapshot?.group_id ?? null,
      period: override?.period ?? (local?.period || snapshot?.period || ""),
      total_price: override && Object.hasOwn(override, "total_price")
        ? override.total_price : local?.total_price ?? snapshot?.total_price ?? null,
      details: override?.details ?? (local?.details || snapshot?.details || ""),
    };
  }

  exec(sql, args) {
    if (sql.includes("SELECT email FROM user_emails")) {
      const email = this.emails[String(args[0])] || "";
      return { rows: email ? [{ email }] : [], changes: 0 };
    }
    if (sql.includes("JOIN user_emails e")) {
      const rows = this.favorites
        .filter((f) => String(f.user_id) !== String(args[1]))
        .map((f) => ({ ...f, email: this.emails[String(f.user_id)] || "" }))
        .filter((f) => f.email && f.airport_id === String(args[0]) && Number(f.email_notify ?? 1) === 1);
      return { rows, changes: 0 };
    }
    if (sql.includes("COUNT(*) AS n FROM comments_visible")) {
      return { rows: [{ n: this.counts[String(args[0])] ?? 0 }], changes: 0 };
    }
    if (sql.includes("UPDATE favorite_airports SET notified_comments")) {
      const [notified, updatedAt, userId, airportId] = args;
      const favorite = this.favorites.find((f) => f.user_id === userId && f.airport_id === String(airportId));
      if (favorite) Object.assign(favorite, { notified_comments: notified, updated_at: updatedAt });
      return { rows: [], changes: favorite ? 1 : 0 };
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
    // ---- 聊天：众筹合买群（conversations / conversation_members / chat_id_seq）----
    if (sql.includes("UPDATE chat_id_seq")) {
      const id = this.chatSeq.next_conversation;
      this.chatSeq.next_conversation += 1;
      return { rows: [{ id }], changes: 1 };
    }
    if (sql.includes("SELECT c.id FROM conversations c JOIN conversation_members")) {
      const [id, author, member] = args;
      const group = this.conversations.get(String(id));
      const ok = group?.kind === 'group' && group.created_by === author && this.conversationMembers.has(`${id}\u0000${member}`);
      return { rows: ok ? [{ id }] : [], changes: 0 };
    }
    if (sql.includes('SELECT 1 AS ok FROM crowd_airport_pledges')) {
      const ok = this.pledges.has(`${args[0]}\u0000${args[1]}`);
      return { rows: ok ? [{ ok: 1 }] : [], changes: 0 };
    }
    if (sql.includes("INSERT INTO conversations")) {
      const [id, title, createdBy, at] = args;
      const crowdId = args[sql.includes("id = ?6") ? 5 : 4];
      if (sql.includes("FROM crowd_airports_visible") && !this.effectiveCrowd(crowdId)) {
        return { rows: [], changes: 0 };
      }
      if (this.conversations.has(String(id))) return { rows: [], changes: 0 };
      this.conversations.set(String(id), {
        id: String(id), kind: "group", title, created_by: createdBy, created_at: at, last_message_at: at,
      });
      return { rows: [], changes: 1 };
    }
    if (sql.includes("INSERT INTO conversation_members")) {
      const [conversationId, member, memberName, at] = args;
      const crowdId = args[sql.includes("id = ?6") ? 5 : 4];
      if (sql.includes("FROM crowd_airports_visible") && !this.effectiveCrowd(crowdId)) {
        return { rows: [], changes: 0 };
      }
      const conversation = this.conversations.get(String(conversationId));
      if (!conversation || (sql.includes("created_by = ?5")
        && (conversation.kind !== "group" || conversation.created_by !== args[4]))) {
        return { rows: [], changes: 0 };
      }
      const key = `${conversationId}\u0000${member}`;
      const existing = this.conversationMembers.has(key);
      if (!existing) {
        this.conversationMembers.set(key, {
          conversation_id: String(conversationId), member, member_name: memberName, joined_at: at,
        });
      }
      return { rows: [], changes: existing ? 0 : 1 };
    }
    if (sql.includes("SELECT display_name FROM identity_principal")) {
      const name = this.principals.get(String(args[0])) ?? "";
      return { rows: name ? [{ display_name: name }] : [], changes: 0 };
    }
    if (sql.includes("INSERT OR IGNORE INTO crowd_airports")) {
      const [, id] = args;
      const snapshot = this.crowdsSnapshot.get(String(id));
      if (snapshot && !this.crowds.has(String(id))) {
        this.crowds.set(String(id), {
          id: String(id), name: snapshot.name, url: snapshot.url ?? "", share: snapshot.share ?? "",
          summary: snapshot.summary ?? "", author: snapshot.author ?? "", author_id: snapshot.author_id,
          target: Number(snapshot.target), status: snapshot.status, period: snapshot.period ?? "",
          total_price: snapshot.total_price ?? null, details: snapshot.details ?? "",
          group_id: null, created_at: snapshot.created_at, updated_at: snapshot.updated_at ?? snapshot.created_at,
        });
        return { rows: [], changes: 1 };
      }
      return { rows: [], changes: 0 };
    }

    // ---- 众筹后台视图：按编辑后的名称查重 / 查询最终认筹状态 ----
    if (sql.includes("FROM crowd_airports_admin_visible") && sql.includes("lower(c.name) = lower(?)")) {
      const [authorId, name] = args;
      const ids = new Set([...this.crowdsSnapshot.keys(), ...this.crowds.keys()]);
      const rows = [...ids].map((id) => this.effectiveCrowd(id, { includeArchived: true }))
        .filter((row) => row.author_id === authorId && [
          row.name, this.crowds.get(row.id)?.name, this.crowdsSnapshot.get(row.id)?.name,
        ].some((candidate) => String(candidate ?? "").toLowerCase() === String(name).toLowerCase()))
        .sort((left, right) => String(right.created_at).localeCompare(String(left.created_at)));
      const result = rows.find((row) => sql.includes("NOT EXISTS (SELECT 1 FROM crowd_airports local")
        ? !this.crowds.has(String(row.id)) : this.crowds.has(String(row.id)));
      return { rows: result ? [result] : [], changes: 0 };
    }

    // ---- 机场条目：投影（历史）----
    if (sql.includes("FROM crowd_airports_snapshot")) {
      const [authorId, name] = args;
      if (sql.includes("author_id = ?")) {
        const rows = [...this.crowdsSnapshot.values()]
          .filter((row) => row.author_id === authorId && String(row.name).toLowerCase() === String(name).toLowerCase())
          .sort((left, right) => String(right.created_at).localeCompare(String(left.created_at)));
        return { rows: rows.slice(0, 1), changes: 0 };
      }
      const row = this.crowdsSnapshot.get(String(args[0]));
      return { rows: row ? [row] : [], changes: 0 };
    }
    if (sql.includes("FROM airport_entries_snapshot")) {
      const [authorId, name] = args;
      if (sql.includes("author_id = ?")) {
        const rows = [...this.entriesSnapshot.values()]
          .filter((row) => row.author_id === authorId && String(row.name).toLowerCase() === String(name).toLowerCase())
          .sort((left, right) => String(right.created_at).localeCompare(String(left.created_at)));
        return { rows: rows.slice(0, 1), changes: 0 };
      }
      const row = this.entriesSnapshot.get(String(args[0]));
      return { rows: row ? [row] : [], changes: 0 };
    }

    // ---- 机场条目：本机 ----
    if (sql.includes("INSERT INTO airport_entries")) {
      const [id, name, kind, url, subscribeUrl, summary, author, authorId, createdAt, updatedAt] = args;
      if (this.entries.has(String(id))) return { rows: [], changes: 0 };
      this.entries.set(String(id), {
        id: String(id), name, kind, url, subscribe_url: subscribeUrl, summary, author,
        author_id: authorId, approved: 0, detail_json: "{}", created_at: createdAt, updated_at: updatedAt,
      });
      return { rows: [], changes: 1 };
    }
    if (sql.includes("UPDATE airport_entries") && sql.includes("approved = 1")) {
      const [, id] = args;
      const row = this.entries.get(String(id));
      if (!row || Number(row.approved) === 1) return { rows: [], changes: 0 };
      row.approved = 1;
      return { rows: [], changes: 1 };
    }
    if (sql.includes("UPDATE airport_entries")) {
      const [url, urlAgain, subscribeUrl, subscribeAgain, kind, summary, author, updatedAt, id] = args;
      const row = this.entries.get(String(id));
      if (!row) return { rows: [], changes: 0 };
      row.url = url === "" ? row.url : urlAgain;
      row.subscribe_url = subscribeUrl === "" ? row.subscribe_url : subscribeAgain;
      row.kind = kind;
      row.summary = summary;
      row.author = author;
      row.updated_at = updatedAt;
      return { rows: [], changes: 1 };
    }
    if (sql.includes("FROM airport_entries")) {
      if (sql.includes("author_id = ?")) {
        const [authorId, name] = args;
        const rows = [...this.entries.values()]
          .filter((row) => row.author_id === authorId && String(row.name).toLowerCase() === String(name).toLowerCase())
          .sort((left, right) => String(right.created_at).localeCompare(String(left.created_at)));
        return { rows: rows.slice(0, 1).map((row) => ({ id: row.id })), changes: 0 };
      }
      const row = this.entries.get(String(args[0]));
      return { rows: row ? [row] : [], changes: 0 };
    }

    // ---- 票 ----
    if (sql.includes("INSERT INTO airport_votes")) {
      const [entryId, voter, agree, createdAt] = args;
      const key = `${entryId}\u0000${voter}`;
      const previous = this.votes.get(key);
      // ON CONFLICT 只更新 agree / created_at；0044 的基线标记不能被新写入抹掉。
      this.votes.set(key, {
        entry_id: entryId, voter, agree: Number(agree), created_at: createdAt,
        baseline_agree: previous ? previous.baseline_agree ?? null : null,
      });
      return { rows: [], changes: 1 };
    }
    if (sql.includes("AS voted")) {
      const [entryId, voter, entryIdAgain, voterAgain] = args;
      const voted = this.votes.has(`${entryId}\u0000${voter}`) ? 1 : 0;
      const rated = this.ratings.has(`${entryIdAgain}\u0000${voterAgain}`) ? 1 : 0;
      return { rows: [{ voted, rated }], changes: 0 };
    }
    if (sql.includes("FROM airport_votes")) {
      const rows = [...this.votes.values()].filter((row) => row.entry_id === String(args[0]));
      return {
        rows: [{
          agrees: rows.filter((row) => row.agree === 1).length
            - rows.filter((row) => row.baseline_agree === 1).length,
          disagrees: rows.filter((row) => row.agree === 0).length
            - rows.filter((row) => row.baseline_agree === 0).length,
        }],
        changes: 0,
      };
    }

    // ---- 星 ----
    if (sql.includes("INSERT INTO airport_ratings")) {
      const [entryId, voter, stars, createdAt] = args;
      const key = `${entryId}\u0000${voter}`;
      const previous = this.ratings.get(key);
      this.ratings.set(key, {
        entry_id: entryId, voter, stars: Number(stars), created_at: createdAt,
        baseline_stars: previous ? previous.baseline_stars ?? null : null,
      });
      return { rows: [], changes: 1 };
    }
    if (sql.includes("FROM airport_ratings")) {
      const rows = [...this.ratings.values()].filter((row) => row.entry_id === String(args[0]));
      const baseline = rows.filter((row) => row.baseline_stars !== null && row.baseline_stars !== undefined);
      return {
        rows: [{
          stars_sum: rows.reduce((total, row) => total + Number(row.stars), 0)
            - baseline.reduce((total, row) => total + Number(row.baseline_stars), 0),
          rating_count: rows.length - baseline.length,
        }],
        changes: 0,
      };
    }

    // ---- 众筹 ----
    if (sql.includes("FROM crowd_airports_admin_visible") && sql.includes("WHERE id = ?") && !sql.includes("INSERT INTO crowd_airport_pledges")) {
      const row = this.effectiveCrowd(args[0], { includeArchived: !sql.includes("archived = 0") });
      return { rows: row ? [row] : [], changes: 0 };
    }
    if (sql.includes("INSERT INTO crowd_airport_admin_overrides")) {
      const [id, name, url, share, summary, target, status, period, totalPrice, details, updatedAt] = args;
      this.crowdOverrides.set(String(id), { id: String(id), name, url, share, summary, target: Number(target), status, period, total_price: totalPrice, details, updated_at: updatedAt });
      return { rows: [], changes: 1 };
    }
    if (sql.includes("INSERT INTO crowd_airports")) {
      const [id, name, url, share, summary, author, authorId, target, period, totalPrice, details,
        groupId, createdAt, updatedAt] = args;
      if (this.crowds.has(String(id))) return { rows: [], changes: 0 };
      if ((sql.includes("crowd_airport_admin_overrides") && this.crowdOverrides.has(String(id)))
        || (sql.includes("crowd_airport_admin_archive") && this.archivedCrowds.has(String(id)))) {
        return { rows: [], changes: 0 };
      }
      this.crowds.set(String(id), {
        id: String(id), name, url, share, summary, author, author_id: authorId,
        target: Number(target), status: "open", period, total_price: totalPrice, details,
        group_id: groupId === null || groupId === undefined ? null : String(groupId),
        created_at: createdAt, updated_at: updatedAt,
      });
      return { rows: [], changes: 1 };
    }
    if (sql.includes("UPDATE crowd_airports") && sql.includes("SET group_id")) {
      const [groupId, id] = args;
      const row = this.crowds.get(String(id));
      if (!row) return { rows: [], changes: 0 };
      row.group_id = groupId === null || groupId === undefined ? null : String(groupId);
      return { rows: [], changes: 1 };
    }
    if (sql.includes("UPDATE crowd_airports") && sql.includes("status = 'funded'")) {
      const [updatedAt, id] = args;
      const row = this.crowds.get(String(id));
      if (!row || row.status !== "open") return { rows: [], changes: 0 };
      if (sql.includes("crowd_airport_admin_overrides") && this.crowdOverrides.has(String(id))) return { rows: [], changes: 0 };
      if (sql.includes("crowd_airports_visible") && this.effectiveCrowd(id)?.status !== "funded") return { rows: [], changes: 0 };
      row.status = "funded";
      row.updated_at = updatedAt;
      return { rows: [], changes: 1 };
    }
    if (sql.includes("UPDATE crowd_airports")) {
      const [url, share, summary, author, target, period, total, details, updatedAt, id] = args;
      const row = this.crowds.get(String(id));
      if (!row || (sql.includes("crowd_airport_admin_overrides") && this.crowdOverrides.has(String(id)))
        || (sql.includes("crowd_airport_admin_archive") && this.archivedCrowds.has(String(id)))) {
        return { rows: [], changes: 0 };
      }
      row.url = url; row.share = share; row.summary = summary; row.author = author;
      row.target = Number(target); row.period = period;
      row.total_price = total === null ? row.total_price : total;
      row.details = details; row.updated_at = updatedAt;
      return { rows: [], changes: 1 };
    }
    if (sql.includes("FROM crowd_airports_visible WHERE id = ?")) {
      const row = this.effectiveCrowd(args[0]);
      return { rows: row ? [row] : [], changes: 0 };
    }
    if (sql.includes("FROM crowd_airports") && !sql.includes("INSERT INTO crowd_airport_pledges")) {
      if (sql.includes("author_id = ?")) {
        const [authorId, name] = args;
        const rows = [...this.crowds.values()]
          .filter((row) => row.author_id === authorId && String(row.name).toLowerCase() === String(name).toLowerCase());
        return { rows: rows.slice(0, 1).map((row) => ({ id: row.id, group_id: row.group_id })), changes: 0 };
      }
      const row = this.crowds.get(String(args[0]));
      return {
        rows: row
          ? [{
            id: row.id, name: row.name, author_id: row.author_id, status: row.status,
            target: row.target, group_id: row.group_id,
          }]
          : [],
        changes: 0,
      };
    }
    if (sql.includes("INSERT INTO crowd_airport_pledges")) {
      const [crowdId, owner, createdAt, visibleId] = args;
      if (sql.includes("FROM crowd_airports_visible")) {
        const row = this.effectiveCrowd(visibleId);
        if (!row || row.status === "closed") return { rows: [], changes: 0 };
      }
      const key = `${crowdId}\u0000${owner}`;
      const existing = this.pledges.has(key);
      // ON CONFLICT DO NOTHING：已有行（可能是导入的基线行）原样保留。
      if (!existing) {
        this.pledges.set(key, {
          crowd_id: crowdId, owner, created_at: createdAt, baseline_present: 0,
        });
      }
      return { rows: [], changes: existing ? 0 : 1 };
    }
    if (sql.includes("DELETE FROM crowd_airport_pledges")) {
      const key = `${args[0]}\u0000${args[1]}`;
      const existing = this.pledges.get(key);
      const removed = existing && Number(existing.baseline_present ?? 0) === 0 && this.pledges.delete(key);
      return { rows: [], changes: removed ? 1 : 0 };
    }
    if (sql.includes("FROM crowd_airport_pledges")) {
      const rows = [...this.pledges.values()].filter((row) => row.crowd_id === String(args[0]));
      return {
        rows: [{
          joined: rows.length
            - rows.filter((row) => Number(row.baseline_present ?? 0) === 1).length,
        }],
        changes: 0,
      };
    }

    // ---- 机场评论（与评论域共用 comments 表）----
    if (sql.includes("INSERT INTO comment_local_writes")) {
      const [id, app, principal, at] = args;
      this.audits.set(String(id), { id: String(id), app, op: "insert", principal, at });
      return { rows: [], changes: 1 };
    }
    if (sql.includes("INSERT INTO comments (")) {
      const [id, target, parentId, author, authorId, deviceModel, systemName, body, createdAt] = args;
      if (this.comments.has(String(id))) return { rows: [], changes: 0 };
      this.comments.set(String(id), {
        id: String(id), kind: "airport", target, parent_id: parentId, author, author_id: authorId,
        device_model: deviceModel, system_name: systemName, body, created_at: createdAt, origin: "local",
      });
      return { rows: [], changes: 1 };
    }
    if (sql.includes("FROM comments")) {
      const [id, target] = args;
      const row = this.comments.get(String(id));
      if (!row || row.target !== String(target) || row.kind !== "airport") return { rows: [], changes: 0 };
      return {
        rows: [{
          id: row.id, thread_root: row.parent_id ?? row.id,
          author_id: row.author_id, author: row.author, body: row.body,
        }],
        changes: 0,
      };
    }
    if (sql.includes("FROM community_comments_shadow")) {
      const [id, target] = args;
      const row = this.shadows.get(String(id));
      if (!row || row.target !== String(target)) return { rows: [], changes: 0 };
      if (sql.includes("comment_hidden_overlay") && this.hiddenShadows.has(String(id))) {
        return { rows: [], changes: 0 };
      }
      return {
        rows: [{
          id: row.id, thread_root: row.parent_id ?? row.id,
          author_id: row.author_id, author: row.author, body: row.body,
        }],
        changes: 0,
      };
    }

    return { rows: [], changes: 0 };
  }

  /** 投影里的一条历史机场（72 条目录之一）。 */
  seedSnapshotEntry(id, { name = "老机场", authorId = USER_ID, approved = 0, agrees = 0, disagrees = 0,
    stars = 0, ratingCount = 0, createdAt = Date.now() } = {}) {
    this.entriesSnapshot.set(String(id), {
      id: String(id), name, author_id: authorId, approved,
      created_at: utcMicros(createdAt), agrees, disagrees, stars, rating_count: ratingCount,
    });
    return String(id);
  }

  /** 投影里的一团众筹。 */
  seedSnapshotCrowd(id, { name = "老团", authorId = USER_ID, status = "open", target = 10, joined = 0, group_id = null,
    createdAt = Date.now() } = {}) {
    this.crowdsSnapshot.set(String(id), {
      id: String(id), name, author_id: authorId, status, target,
      joined_count: joined, group_id, created_at: utcMicros(createdAt),
    });
    return String(id);
  }

  /** 上游历史评论（机场评论的影子副本）。 */
  seedShadowComment(id, { target = "5", parentId = null, author = "老楼", authorId = OTHER_ID, body = "" } = {}) {
    this.shadows.set(String(id), {
      id: String(id), target: String(target), parent_id: parentId,
      author, author_id: authorId, body,
    });
    return String(id);
  }
}

function env(db, overrides = {}) {
  return {
    DB: db, IDENTITY_HMAC_SECRET: SECRET,
    ...(db.sendMail ? { sendMail: db.sendMail, FOXMAIL_USER: "test@example.com", FOXMAIL_AUTH_CODE: "test" } : {}),
    ...overrides,
  };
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
  return airportWrite(request, env(db, opts));
}

const ENTRIES = "/api/v1/airport-entries";
const VOTES = "/api/v1/airport-votes";
const RATINGS = "/api/v1/airport-ratings";
const SUBSCRIPTIONS = "/api/v1/airport-subscriptions";
const CROWDS = "/api/v1/crowd-airports";
const PLEDGES = "/api/v1/crowd-airport-pledges";
const COMMENTS = "/api/v1/airport-comments";

const ALL = [ENTRIES, VOTES, RATINGS, SUBSCRIPTIONS, CROWDS, PLEDGES, COMMENTS];

describe("airport write routing", () => {
  it("answers null for a path it does not serve", async () => {
    const db = new FakeD1();
    for (const path of ["/api/v1/airport-entries/1", "/api/v1/airports", "/api/v1/plan-votes"]) {
      expect(await airportWrite(new Request(`https://edge.test${path}`, { method: "POST" }), env(db))).toBeNull();
    }
  });

  it("answers null on GET/HEAD so the snapshot read side keeps serving both shared paths", async () => {
    const db = new FakeD1();
    for (const path of ALL) {
      expect(await airportWrite(new Request(`https://edge.test${path}`, { method: "GET" }), env(db))).toBeNull();
      expect(await airportWrite(new Request(`https://edge.test${path}`, { method: "HEAD" }), env(db))).toBeNull();
    }
  });

  it("answers 405 on a method it does not serve, without touching D1", async () => {
    const db = new FakeD1();
    const response = await airportWrite(new Request(`https://edge.test${VOTES}`, { method: "DELETE" }), env(db));
    expect(response.status).toBe(405);
    expect(response.headers.get("Allow")).toBe("GET, POST");
  });

  it("refuses a body that is not JSON and one that does not parse", async () => {
    const db = new FakeD1();
    const wrongType = await call(db, ENTRIES, { body: { p_name: "机场" }, contentType: "text/plain" });
    expect(wrongType.status).toBe(415);

    const broken = await airportWrite(
      new Request(`https://edge.test${ENTRIES}`, {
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
    const response = await call(db, ENTRIES, { body: { p_name: "机场" }, opts: { IDENTITY_HMAC_SECRET: "short" } });
    expect(response.status).toBe(503);
    expect(await response.json()).toEqual({ error: "identity_not_configured" });
    expect(db.entries.size).toBe(0);
  });
});

describe("sharing an airport", () => {
  it("refuses an unauthenticated write before touching D1", async () => {
    const db = new FakeD1();
    const response = await call(db, ENTRIES, { token: null, body: { p_name: "机场" } });
    expect(response.status).toBe(401);
    expect(await response.json()).toEqual({ error: "identity_required" });
    expect(db.entries.size).toBe(0);
  });

  it("refuses a banned principal", async () => {
    const db = new FakeD1({ banned: true });
    const response = await call(db, ENTRIES, { body: { p_name: "机场" } });
    expect(response.status).toBe(403);
    expect(await response.json()).toEqual({ error: "banned" });
    expect(db.entries.size).toBe(0);
  });

  it("rejects a malformed field and names it", async () => {
    const db = new FakeD1();
    const response = await call(db, ENTRIES, { body: { p_name: 42 } });
    expect(response.status).toBe(400);
    expect(await response.json()).toEqual({ error: "invalid_body", field: "name" });
  });

  it("answers JSON null for a blank name, like airport_add", async () => {
    const db = new FakeD1();
    const response = await call(db, ENTRIES, { body: { p_name: "   " } });
    expect(response.status).toBe(200);
    expect(await response.text()).toBe("null");
    expect(db.entries.size).toBe(0);
  });

  it("rejects a bad official url and a bad subscribe link with the原函数 messages", async () => {
    const db = new FakeD1();
    const badUrl = await call(db, ENTRIES, { body: { p_name: "机场", p_url: "ftp://x" } });
    expect(badUrl.status).toBe(400);
    expect(await badUrl.json()).toEqual({
      error: "invalid_body", field: "url", message: "官网地址要以 http:// 或 https:// 开头",
    });

    const badSubscribe = await call(db, ENTRIES, { body: { p_name: "机场", p_subscribe_url: "随便写的" } });
    expect(badSubscribe.status).toBe(400);
    expect(await badSubscribe.json()).toEqual({
      error: "invalid_body", field: "subscribeUrl", message: "订阅链接要以 http(s) 或节点协议开头",
    });
    expect(db.entries.size).toBe(0);
  });

  it("accepts a node link as a subscription and stores the entry with the client's parameter names", async () => {
    const db = new FakeD1();
    const response = await call(db, ENTRIES, {
      body: {
        p_name: " 我的机场 ",
        p_url: "https://example.com",
        p_subscribe_url: "ss://abc@host:443#name",
        p_kind: "residential",
        p_summary: " 线路还行 ",
        p_author: "Alice",
        p_author_id: "自报的号码",
      },
    });

    expect(response.status).toBe(200);
    const answer = await response.json();
    expect(answer.id).toBeGreaterThan(0);
    expect(db.entries.get(String(answer.id))).toMatchObject({
      name: "我的机场",
      kind: "residential",
      url: "https://example.com",
      subscribe_url: "ss://abc@host:443#name",
      summary: "线路还行",
      author: "Alice",
      // 自报的 p_author_id 一律不认：作者只取 token 解析出来的 principal。
      author_id: USER_ID,
      approved: 0,
    });
  });

  it("falls back to kind=airport for the retired vpn kind and for unknown values", async () => {
    const db = new FakeD1();
    const vpn = await (await call(db, ENTRIES, { body: { p_name: "旧客户端", p_kind: "vpn" } })).json();
    expect(db.entries.get(String(vpn.id)).kind).toBe("airport");

    const other = await (await call(db, ENTRIES, { body: { p_name: "别写", p_kind: "什么鬼" } })).json();
    expect(db.entries.get(String(other.id)).kind).toBe("airport");
  });

  it("treats a second submission with the same name as an edit, keeping blank fields", async () => {
    const db = new FakeD1();
    const first = await (await call(db, ENTRIES, {
      body: { p_name: "同名", p_url: "https://a.example", p_subscribe_url: "https://a.example/sub" },
    })).json();

    const second = await call(db, ENTRIES, { body: { p_name: "同名", p_summary: "只改一句介绍" } });
    const answer = await second.json();
    expect(answer.id).toBe(first.id);
    expect(db.entries.size).toBe(1);
    expect(db.entries.get(String(first.id))).toMatchObject({
      summary: "只改一句介绍",
      // 留空 = 这次不动它，不是清空它。
      url: "https://a.example",
      subscribe_url: "https://a.example/sub",
    });
  });

  it("claims the projection row's id when editing an airport shared during the Supabase era", async () => {
    const db = new FakeD1();
    db.seedSnapshotEntry("5", { name: "老机场", agrees: 3, stars: 4, ratingCount: 2 });

    const response = await call(db, ENTRIES, { body: { p_name: "老机场", p_summary: "改了介绍" } });
    expect(await response.json()).toEqual({ id: 5 });
    expect(db.entries.get("5")).toMatchObject({ name: "老机场", summary: "改了介绍", author_id: USER_ID });
    expect(db.entries.size).toBe(1);
  });

  it("rate limits the 7th share in the same minute", async () => {
    const db = new FakeD1();
    for (let index = 1; index <= 6; index += 1) {
      const ok = await call(db, ENTRIES, { body: { p_name: `机场 ${index}` } });
      expect(ok.status).toBe(200);
    }
    const limited = await call(db, ENTRIES, { body: { p_name: "第七个" } });
    expect(limited.status).toBe(429);
    const body = await limited.json();
    expect(body.error).toBe("rate_limited");
    expect(body.retryAfter).toBeGreaterThanOrEqual(1);
    expect(db.entries.size).toBe(6);
  });
});

describe("voting on an airport", () => {
  it("refuses an unauthenticated vote and a banned one", async () => {
    const db = new FakeD1();
    db.seedSnapshotEntry("5");
    expect((await call(db, VOTES, { token: null, body: { p_id: 5, p_agree: true } })).status).toBe(401);
    expect((await call(new FakeD1({ banned: true }), VOTES, { body: { p_id: 5, p_agree: true } })).status)
      .toBe(403);
    expect(db.votes.size).toBe(0);
  });

  it("rejects a missing or malformed id", async () => {
    const db = new FakeD1();
    for (const body of [{}, { p_id: "0" }, { p_id: "abc" }]) {
      const response = await call(db, VOTES, { body });
      expect(response.status).toBe(400);
      expect(await response.json()).toEqual({ error: "invalid_body", field: "id" });
    }
  });

  it("answers JSON null for an airport nobody knows", async () => {
    const db = new FakeD1();
    const response = await call(db, VOTES, { body: { p_id: 999, p_agree: true } });
    expect(response.status).toBe(200);
    expect(await response.text()).toBe("null");
    expect(db.votes.size).toBe(0);
  });

  it("counts the projection baseline plus the local votes", async () => {
    const db = new FakeD1();
    db.seedSnapshotEntry("5", { agrees: 3, disagrees: 1, approved: 1 });

    const answer = await (await call(db, VOTES, { body: { p_id: 5, p_voter: "自报", p_agree: true } })).json();
    expect(answer).toEqual({ agrees: 4, disagrees: 1, mine: true, approved: true });
    // 投票人只认 token 解析出来的 principal。
    expect(db.votes.get(`5\u0000${USER_ID}`)).toMatchObject({ entry_id: "5", agree: 1 });
  });

  it("does not double count the same side and switches in place on the other side", async () => {
    const db = new FakeD1();
    const id = (await (await call(db, ENTRIES, { body: { p_name: "自己发的" } })).json()).id;

    const first = await (await call(db, VOTES, { body: { p_id: id, p_agree: true } })).json();
    expect(first).toMatchObject({ agrees: 1, disagrees: 0, mine: true });

    const again = await (await call(db, VOTES, { body: { p_id: id, p_agree: true } })).json();
    expect(again).toMatchObject({ agrees: 1, disagrees: 0 });
    expect(db.votes.size).toBe(1);

    const flipped = await (await call(db, VOTES, { body: { p_id: id, p_agree: false } })).json();
    expect(flipped).toMatchObject({ agrees: 0, disagrees: 1, mine: false });
    expect(db.votes.size).toBe(1);
  });

  it("deducts imported baseline votes so a legacy row is not counted twice (0044)", async () => {
    const db = new FakeD1();
    // 快照基线已经包含这个老用户的 1 票；导入 local 后只打 baseline_agree 标记。
    db.seedSnapshotEntry("5", { agrees: 3, disagrees: 1, approved: 1 });
    db.votes.set(`5\u0000${USER_ID}`, {
      entry_id: "5", voter: USER_ID, agree: 1, created_at: utcMicros(Date.now()), baseline_agree: 1,
    });

    // 同一方向再投：local 当前值 = baseline 旧值，净增量 0，票数保持 3 / 1。
    const same = await (await call(db, VOTES, { body: { p_id: 5, p_agree: true } })).json();
    expect(same).toEqual({ agrees: 3, disagrees: 1, mine: true, approved: true });
    expect(db.votes.get(`5\u0000${USER_ID}`).baseline_agree).toBe(1);

    // 反向改票：快照里那一票搬到对面 → 3-1=2 认同、1+1=2 不认同。
    const flipped = await (await call(db, VOTES, { body: { p_id: 5, p_agree: false } })).json();
    expect(flipped).toMatchObject({ agrees: 2, disagrees: 2, mine: false });
    expect(db.votes.get(`5\u0000${USER_ID}`)).toMatchObject({ agree: 0, baseline_agree: 1 });

    // 另一个身份的新票是纯增量。
    const fresh = await (await call(db, VOTES, { token: OTHER_TOKEN, body: { p_id: 5, p_agree: true } })).json();
    expect(fresh).toMatchObject({ agrees: 3, disagrees: 2, mine: true });
  });

  it("settles at 45 votes and 80% agreement, like private.airport_settle", async () => {
    // 基线 44 认同 / 11 不认同（55 票、80%），这一票把它推过线。
    const passing = new FakeD1();
    passing.seedSnapshotEntry("5", { agrees: 44, disagrees: 11, approved: 0 });
    const approved = await (await call(passing, VOTES, { body: { p_id: 5, p_agree: true } })).json();
    expect(approved).toMatchObject({ agrees: 45, disagrees: 11, approved: true });

    // 票数够但认同率不够：1 认同 / 40 不认同 → 不当场结算。
    const failing = new FakeD1();
    failing.seedSnapshotEntry("6", { agrees: 1, disagrees: 40, approved: 0 });
    const stillWaiting = await (await call(failing, VOTES, { body: { p_id: 6, p_agree: true } })).json();
    expect(stillWaiting.approved).toBe(false);
    expect(stillWaiting.agrees).toBe(2);
  });

  it("rate limits the 41st vote in the same minute", async () => {
    const db = new FakeD1();
    const id = (await (await call(db, ENTRIES, { body: { p_name: "刷票对象" } })).json()).id;
    for (let index = 0; index < 40; index += 1) {
      expect((await call(db, VOTES, { body: { p_id: id, p_agree: index % 2 === 0 } })).status).toBe(200);
    }
    const limited = await call(db, VOTES, { body: { p_id: id, p_agree: true } });
    expect(limited.status).toBe(429);
    expect((await limited.json()).error).toBe("rate_limited");
  });
});

describe("rating an airport", () => {
  it("refuses an unauthenticated rate", async () => {
    const db = new FakeD1();
    const id = (await (await call(db, ENTRIES, { body: { p_name: "要打星的" } })).json()).id;
    const response = await call(db, RATINGS, { token: null, body: { p_id: id, p_stars: 4 } });
    expect(response.status).toBe(401);
    expect(db.ratings.size).toBe(0);
  });

  it("rejects a star value it cannot read", async () => {
    const db = new FakeD1();
    const id = (await (await call(db, ENTRIES, { body: { p_name: "要打星的" } })).json()).id;
    const response = await call(db, RATINGS, { body: { p_id: id, p_stars: "abc" } });
    expect(response.status).toBe(400);
    expect(await response.json()).toEqual({ error: "invalid_body", field: "stars" });
  });

  it("answers JSON null for an airport nobody knows", async () => {
    const db = new FakeD1();
    expect(await (await call(db, RATINGS, { body: { p_id: 999, p_stars: 3 } })).text()).toBe("null");
  });

  it("clamps stars into 1..5 instead of refusing", async () => {
    const db = new FakeD1();
    const id = (await (await call(db, ENTRIES, { body: { p_name: "夹一下" } })).json()).id;

    const high = await (await call(db, RATINGS, { body: { p_id: id, p_stars: 9 } })).json();
    expect(high.my_stars).toBe(5);
    expect(db.ratings.get(`${id}\u0000${USER_ID}`).stars).toBe(5);

    const low = await (await call(db, RATINGS, { body: { p_id: id, p_stars: 0 } })).json();
    expect(low.my_stars).toBe(1);
  });

  it("merges the projection average with the local stars by weight, not by adding", async () => {
    const db = new FakeD1();
    db.seedSnapshotEntry("5", { stars: 4, ratingCount: 2 });

    // (4.0 × 2 + 5) / 3 = 4.33
    const answer = await (await call(db, RATINGS, { body: { p_id: 5, p_stars: 5 } })).json();
    expect(answer).toEqual({ stars: 4.33, rating_count: 3, my_stars: 5 });
  });

  it("deducts imported baseline stars from both count and sum (0044)", async () => {
    const db = new FakeD1();
    // 快照基线：2 人平均 4 星（含这个老用户的 4 星旧评分）。
    db.seedSnapshotEntry("5", { stars: 4, ratingCount: 2 });
    db.ratings.set(`5\u0000${USER_ID}`, {
      entry_id: "5", voter: USER_ID, stars: 4, created_at: utcMicros(Date.now()), baseline_stars: 4,
    });

    // 老用户改评 5 星：人数仍是 2，(4×2 + 5 − 4) / 2 = 4.5。
    const changed = await (await call(db, RATINGS, { body: { p_id: 5, p_stars: 5 } })).json();
    expect(changed).toEqual({ stars: 4.5, rating_count: 2, my_stars: 5 });
    expect(db.ratings.get(`5\u0000${USER_ID}`)).toMatchObject({ stars: 5, baseline_stars: 4 });

    // 新用户打 1 星：人数 3，(9 + 1) / 3 = 3.33（local 净增量 = 5-4 + 1 = 2）。
    const fresh = await (await call(db, RATINGS, { token: OTHER_TOKEN, body: { p_id: 5, p_stars: 1 } })).json();
    expect(fresh).toEqual({ stars: 3.33, rating_count: 3, my_stars: 1 });
  });

  it("treats a second rating from the same identity as a change", async () => {
    const db = new FakeD1();
    const id = (await (await call(db, ENTRIES, { body: { p_name: "改分" } })).json()).id;
    await (await call(db, RATINGS, { body: { p_id: id, p_stars: 2 } })).json();
    const changed = await (await call(db, RATINGS, { body: { p_id: id, p_stars: 4 } })).json();
    expect(changed).toMatchObject({ stars: 4, rating_count: 1, my_stars: 4 });
    expect(db.ratings.size).toBe(1);
  });
});

describe("the subscription link", () => {
  it("refuses an unauthenticated ask", async () => {
    const db = new FakeD1();
    expect((await call(db, SUBSCRIPTIONS, { token: null, body: { p_id: 1 } })).status).toBe(401);
  });

  it("rejects a missing id", async () => {
    const db = new FakeD1();
    const response = await call(db, SUBSCRIPTIONS, { body: {} });
    expect(response.status).toBe(400);
    expect(await response.json()).toEqual({ error: "invalid_body", field: "id" });
  });

  it("answers locked/empty for an airport nobody knows and for a voter who has not voted", async () => {
    const db = new FakeD1();
    expect(await (await call(db, SUBSCRIPTIONS, { body: { p_id: 999 } })).json())
      .toEqual({ unlocked: false, subscribe_url: "" });

    const id = (await (await call(db, ENTRIES, {
      body: { p_name: "有订阅的", p_subscribe_url: "https://example.com/sub" },
    })).json()).id;
    expect(await (await call(db, SUBSCRIPTIONS, { body: { p_id: id } })).json())
      .toEqual({ unlocked: false, subscribe_url: "" });
  });

  it("unlocks after a vote or a rating, and only then returns the link", async () => {
    const db = new FakeD1();
    const id = (await (await call(db, ENTRIES, {
      body: { p_name: "有订阅的", p_subscribe_url: "https://example.com/sub" },
    })).json()).id;

    await call(db, VOTES, { body: { p_id: id, p_agree: true } });
    expect(await (await call(db, SUBSCRIPTIONS, { body: { p_id: id } })).json())
      .toEqual({ unlocked: true, subscribe_url: "https://example.com/sub" });

    const other = await call(db, SUBSCRIPTIONS, { token: OTHER_TOKEN, body: { p_id: id } });
    expect(await other.json()).toEqual({ unlocked: false, subscribe_url: "" });

    await call(db, RATINGS, { token: OTHER_TOKEN, body: { p_id: id, p_stars: 5 } });
    expect(await (await call(db, SUBSCRIPTIONS, { token: OTHER_TOKEN, body: { p_id: id } })).json())
      .toEqual({ unlocked: true, subscribe_url: "https://example.com/sub" });
  });

  it("unlocks on an imported baseline vote or rating, which is a local row (0044)", async () => {
    const db = new FakeD1();
    const id = (await (await call(db, ENTRIES, {
      body: { p_name: "有订阅的", p_subscribe_url: "https://example.com/sub" },
    })).json()).id;
    // 导入自 Supabase 的旧票：没有走过本机写入，但 local 表里有这一行。
    db.votes.set(`${id}\u0000${OTHER_ID}`, {
      entry_id: String(id), voter: OTHER_ID, agree: 1, created_at: utcMicros(Date.now()), baseline_agree: 1,
    });
    expect(await (await call(db, SUBSCRIPTIONS, { token: OTHER_TOKEN, body: { p_id: id } })).json())
      .toEqual({ unlocked: true, subscribe_url: "https://example.com/sub" });
  });

  it("rate limits the 21st ask in the same minute", async () => {
    const db = new FakeD1();
    const id = (await (await call(db, ENTRIES, { body: { p_name: "防抓取" } })).json()).id;
    for (let index = 0; index < 20; index += 1) {
      expect((await call(db, SUBSCRIPTIONS, { body: { p_id: id } })).status).toBe(200);
    }
    expect((await call(db, SUBSCRIPTIONS, { body: { p_id: id } })).status).toBe(429);
  });
});

describe("starting a crowd buy", () => {
  it("refuses an unauthenticated or banned start", async () => {
    const db = new FakeD1();
    expect((await call(db, CROWDS, { token: null, body: { p_name: "团" } })).status).toBe(401);
    expect((await call(new FakeD1({ banned: true }), CROWDS, { body: { p_name: "团" } })).status).toBe(403);
    expect(db.crowds.size).toBe(0);
  });

  it("rejects a target it cannot read and a total it cannot read", async () => {
    const db = new FakeD1();
    const badTarget = await call(db, CROWDS, { body: { p_name: "团", p_target: "abc" } });
    expect(await badTarget.json()).toEqual({ error: "invalid_body", field: "target" });
    const badTotal = await call(db, CROWDS, { body: { p_name: "团", p_total: "abc" } });
    expect(await badTotal.json()).toEqual({ error: "invalid_body", field: "total" });
    expect(db.crowds.size).toBe(0);
  });

  it("answers JSON null for a blank name", async () => {
    const db = new FakeD1();
    expect(await (await call(db, CROWDS, { body: { p_name: "  " } })).text()).toBe("null");
  });

  it("stores the crowd with the client's fields and answers {id, group_id}", async () => {
    const db = new FakeD1();
    const response = await call(db, CROWDS, {
      body: {
        p_name: " 合买团 ", p_url: "https://example.com", p_share: "18 元 / 人 / 季",
        p_summary: "四人起", p_target: 4, p_author: "Bob", p_period: "quarter",
        p_total: 72.5, p_details: "15 号开团", p_make_group: true,
      },
    });

    expect(response.status).toBe(200);
    const answer = await response.json();
    expect(answer.id).toBeGreaterThan(0);
    // 发起时就建好合买群（D1 conversations），发起人先在里面。
    expect(answer.group_id).toBe(1);
    expect(db.crowds.get(String(answer.id))).toMatchObject({
      name: "合买团", share: "18 元 / 人 / 季", target: 4, period: "quarter",
      total_price: 72.5, details: "15 号开团", status: "open", author_id: USER_ID, group_id: "1",
    });
    expect(db.conversations.get("1")).toMatchObject({ kind: "group", created_by: USER_ID });
    expect(db.conversations.get("1").title).toMatch(/^合买团 \d{4}-\d{2}-\d{2}$/);
    expect(db.conversationMembers.has(`1\u0000${USER_ID}`)).toBe(true);
  });

  it("clamps the target into 1..999 and drops an unknown period", async () => {
    const db = new FakeD1();
    const low = await (await call(db, CROWDS, { body: { p_name: "一人的团", p_target: 0 } })).json();
    expect(db.crowds.get(String(low.id)).target).toBe(1);

    const high = await (await call(db, CROWDS, { body: { p_name: "人太多", p_target: 5000 } })).json();
    expect(db.crowds.get(String(high.id)).target).toBe(999);

    const odd = await (await call(db, CROWDS, { body: { p_name: "周期写错", p_period: "weekly" } })).json();
    expect(db.crowds.get(String(odd.id)).period).toBe("");
  });

  it("treats a second submission with the same name as an edit and restores the initiator to the group", async () => {
    const db = new FakeD1();
    const first = await (await call(db, CROWDS, { body: { p_name: "同名团", p_share: "20/人", p_total: 40 } })).json();
    // 模拟发起人主动退群，再次编辑同一团时应重新加入原群。
    db.conversationMembers.delete(`${first.group_id}\u0000${USER_ID}`);
    const second = await call(db, CROWDS, { body: { p_name: "同名团", p_details: "改细节" } });
    const answer = await second.json();

    expect(answer.id).toBe(first.id);
    expect(answer.group_id).toBe(first.group_id);
    expect(db.conversationMembers.has(`${first.group_id}\u0000${USER_ID}`)).toBe(true);
    expect(db.crowds.size).toBe(1);
    expect(db.crowds.get(String(first.id))).toMatchObject({
      details: "改细节",
      // total 留空 = 这次不动它。
      total_price: 40,
    });
  });

  it("repairs a missing conversation on reentry without editing the crowd or pledging", async () => {
    const db = new FakeD1();
    const first = await (await call(db, CROWDS, { body: { p_name: "原团", p_target: 1 } })).json();
    const body = { action: "enter", p_id: first.id };
    db.conversationMembers.clear();
    db.conversations.clear();
    expect((await call(db, CROWDS, { token: OTHER_TOKEN, body })).status).toBe(403);
    expect(db.conversations.size).toBe(0);
    for (let i = 0; i < 2; i++) {
      expect(await (await call(db, CROWDS, { body })).json()).toEqual({ group_id: first.group_id });
    }
    expect(db.conversations.get("1")).toMatchObject({ kind: "group", created_by: USER_ID });
    expect(db.conversationMembers.size).toBe(1);
    expect(db.pledges.size).toBe(0);
    await call(db, PLEDGES, { token: OTHER_TOKEN, body: { p_id: first.id } });
    db.conversationMembers.delete(`1\u0000${OTHER_ID}`);
    expect(await (await call(db, CROWDS, { token: OTHER_TOKEN, body })).json()).toEqual({ group_id: 1 });
    expect(db.conversationMembers.size).toBe(2);
    expect(db.pledges.size).toBe(1);
    db.conversations.get("1").kind = "dm";
    expect((await call(db, CROWDS, { body })).status).not.toBe(200);
  });

  it("rejects both original and administrator-renamed submissions for a managed project", async () => {
    const db = new FakeD1();
    const created = await (await call(db, CROWDS, { body: { p_name: "旧项目名" } })).json();
    db.crowdOverrides.set(String(created.id), { name: "后台新名称" });
    for (const name of ["旧项目名", "后台新名称"]) {
      const response = await call(db, CROWDS, { body: { p_name: name, p_target: 8 } });
      expect(response.status).toBe(409);
      expect(await response.json()).toMatchObject({ error: "crowd_managed" });
    }
    expect(db.crowds.size).toBe(1);
    expect(db.crowds.get(String(created.id))).toMatchObject({ name: "旧项目名", target: 10 });
  });

  it("prevents the starter recreating an archived renamed snapshot crowd under either name", async () => {
    const db = new FakeD1();
    db.seedSnapshotCrowd("7", { name: "历史原名" });
    db.crowdOverrides.set("7", { name: "管理端名称" });
    db.archivedCrowds.add("7");
    for (const name of ["历史原名", "管理端名称"]) {
      const response = await call(db, CROWDS, { body: { p_name: name } });
      expect(response.status).toBe(409);
      expect(await response.json()).toMatchObject({ error: "crowd_archived" });
    }
    expect(db.crowds.size).toBe(0);
    expect(db.conversations.size).toBe(0);
  });

  it("rate limits the 6th start in the same minute", async () => {
    const db = new FakeD1();
    for (let index = 1; index <= 5; index += 1) {
      expect((await call(db, CROWDS, { body: { p_name: `团 ${index}` } })).status).toBe(200);
    }
    expect((await call(db, CROWDS, { body: { p_name: "第六团" } })).status).toBe(429);
  });
});

describe("pledging to a crowd buy", () => {
  it("refuses an unauthenticated or banned pledge", async () => {
    const db = new FakeD1();
    const id = (await (await call(db, CROWDS, { body: { p_name: "团" } })).json()).id;
    expect((await call(db, PLEDGES, { token: null, body: { p_id: id } })).status).toBe(401);
    expect((await call(new FakeD1({ banned: true }), PLEDGES, { body: { p_id: id } })).status).toBe(403);
    expect(db.pledges.size).toBe(0);
  });

  it("rejects a missing id", async () => {
    const db = new FakeD1();
    expect(await (await call(db, PLEDGES, { body: {} })).json()).toEqual({ error: "invalid_body", field: "id" });
  });

  it("answers JSON null and writes no pledge for an archived crowd", async () => {
    const db = new FakeD1();
    db.seedSnapshotCrowd("7", { target: 5, joined: 2, group_id: "138" });
    db.archivedCrowds.add("7");
    expect(await (await call(db, PLEDGES, { body: { p_id: 7 } })).text()).toBe("null");
    expect(db.pledges.size).toBe(0);
  });

  it("answers JSON null for an unknown or closed crowd", async () => {
    const db = new FakeD1();
    expect(await (await call(db, PLEDGES, { body: { p_id: 999 } })).text()).toBe("null");

    db.seedSnapshotCrowd("7", { status: "closed" });
    expect(await (await call(db, PLEDGES, { body: { p_id: 7 } })).text()).toBe("null");
    expect(db.pledges.size).toBe(0);
  });

  it("uses the administrator target and status when a closed historical crowd reopens", async () => {
    const db = new FakeD1();
    db.seedSnapshotCrowd("7", { status: "closed", target: 3, joined: 2 });
    db.crowdOverrides.set("7", { name: "管理端已重开", status: "open", target: 4 });

    expect(await (await call(db, PLEDGES, { body: { p_id: 7 } })).json())
      .toEqual({ joined: 3, target: 4, status: "open", pledged: true, group_id: 1 });
    expect(await (await call(db, PLEDGES, { token: OTHER_TOKEN, body: { p_id: 7 } })).json())
      .toEqual({ joined: 4, target: 4, status: "funded", pledged: true, group_id: 1 });
    db.crowdOverrides.set("7", { name: "管理端已关闭", status: "closed", target: 4 });
    expect(await (await call(db, PLEDGES, { token: THIRD_TOKEN, body: { p_id: 7 } })).text()).toBe("null");
    expect(db.pledges.size).toBe(2);
  });

  it("counts one pledge per identity and flips the crowd to funded when it reaches the target", async () => {
    const db = new FakeD1();
    const id = (await (await call(db, CROWDS, { body: { p_name: "两人成团", p_target: 2 } })).json()).id;

    const first = await (await call(db, PLEDGES, { body: { p_id: id } })).json();
    expect(first).toEqual({ joined: 1, target: 2, status: "open", pledged: true, group_id: 1 });

    // 同一个人再点一次：还是一票。
    const again = await (await call(db, PLEDGES, { body: { p_id: id } })).json();
    expect(again.joined).toBe(1);
    expect(db.crowds.get(String(id)).status).toBe("open");
    db.crowds.get(String(id)).updated_at = utcMicros(0);

    const second = await (await call(db, PLEDGES, { token: OTHER_TOKEN, body: { p_id: id } })).json();
    expect(second).toEqual({ joined: 2, target: 2, status: "funded", pledged: true, group_id: 1 });
    expect(db.crowds.get(String(id)).status).toBe("funded");
    expect(db.crowds.get(String(id)).updated_at).toBe(db.pledges.get(`${id}\u0000${OTHER_ID}`).created_at);
    expect(db.conversationMembers.has(`1\u0000${OTHER_ID}`)).toBe(true);
  });

  it("keeps the local row intact when an administrator's target is met", async () => {
    const db = new FakeD1();
    const id = (await (await call(db, CROWDS, { body: { p_name: "调整目标", p_target: 1 } })).json()).id;
    const original = { ...db.crowds.get(String(id)) };
    db.crowdOverrides.set(String(id), { status: "open", target: 2 });

    expect(await (await call(db, PLEDGES, { body: { p_id: id } })).json())
      .toMatchObject({ joined: 1, target: 2, status: "open" });
    expect(await (await call(db, PLEDGES, { token: OTHER_TOKEN, body: { p_id: id } })).json())
      .toMatchObject({ joined: 2, target: 2, status: "funded" });
    expect(db.crowds.get(String(id))).toEqual(original);
  });

  it("deducts imported baseline pledges so legacy pledges are not counted twice (0044)", async () => {
    const db = new FakeD1();
    db.seedSnapshotCrowd("7", { target: 9, joined: 8 });
    db.pledges.set(`7\u0000${USER_ID}`, {
      crowd_id: "7", owner: USER_ID, created_at: utcMicros(Date.now()), baseline_present: 1,
    });

    // 老用户旧认筹已在快照 joined=8 里：重复点不新增、也不能把它推成 funded。
    const again = await (await call(db, PLEDGES, { body: { p_id: 7 } })).json();
    expect(again).toEqual({ joined: 8, target: 9, status: "open", pledged: true, group_id: 1 });
    expect(db.pledges.get(`7\u0000${USER_ID}`).baseline_present).toBe(1);

    // 新身份认筹才是真正的第 9 人。
    const fresh = await (await call(db, PLEDGES, { token: OTHER_TOKEN, body: { p_id: 7 } })).json();
    expect(fresh).toEqual({ joined: 9, target: 9, status: "funded", pledged: true, group_id: 1 });
  });

  it("adds the projection baseline for a crowd that came from Supabase", async () => {
    const db = new FakeD1();
    db.seedSnapshotCrowd("7", { target: 10, joined: 8 });

    const answer = await (await call(db, PLEDGES, { body: { p_id: 7 } })).json();
    expect(answer).toMatchObject({ joined: 9, target: 10, status: "open", pledged: true });
    expect(db.pledges.size).toBe(1);
  });
});

describe("commenting on an airport", () => {
  it("refuses an unauthenticated or banned comment", async () => {
    const db = new FakeD1();
    const id = (await (await call(db, ENTRIES, { body: { p_name: "要评论的" } })).json()).id;
    expect((await call(db, COMMENTS, { token: null, body: { p_target: String(id), p_body: "好" } })).status).toBe(401);
    expect((await call(new FakeD1({ banned: true }), COMMENTS, {
      body: { p_target: String(id), p_body: "好" },
    })).status).toBe(403);
    expect(db.comments.size).toBe(0);
  });

  it("rejects a target it cannot read", async () => {
    const db = new FakeD1();
    const response = await call(db, COMMENTS, { body: { p_target: "abc", p_body: "好" } });
    expect(await response.json()).toEqual({ error: "invalid_body", field: "target" });
  });

  it("answers JSON null for a blank body, a missing target and an unknown airport", async () => {
    const db = new FakeD1();
    const id = (await (await call(db, ENTRIES, { body: { p_name: "要评论的" } })).json()).id;
    expect(await (await call(db, COMMENTS, { body: { p_target: String(id), p_body: "  " } })).text()).toBe("null");
    expect(await (await call(db, COMMENTS, { body: { p_body: "没有目标" } })).text()).toBe("null");
    expect(await (await call(db, COMMENTS, { body: { p_target: "999", p_body: "好" } })).text()).toBe("null");
    expect(db.comments.size).toBe(0);
  });

  it("writes the comment into the shared comments table with an audit row", async () => {
    const db = new FakeD1();
    const id = (await (await call(db, ENTRIES, { body: { p_name: "要评论的" } })).json()).id;

    const response = await call(db, COMMENTS, {
      body: { p_target: String(id), p_body: " 线路还行 ", p_author: "Alice", p_model: "Pixel", p_system: "Android 15" },
    });

    expect(response.status).toBe(200);
    const commentId = await response.json();
    expect(commentId).toBeGreaterThan(0);
    expect(db.comments.get(String(commentId))).toMatchObject({
      kind: "airport", target: String(id), parent_id: null, author: "Alice",
      author_id: USER_ID, device_model: "Pixel", system_name: "Android 15", body: "线路还行", origin: "local",
    });
    expect(db.audits.get(String(commentId))).toMatchObject({
      app: `airport:${id}`, op: "insert", principal: USER_ID,
    });
  });

  it("falls back to #id as the author name, like airport_comment_add", async () => {
    const db = new FakeD1();
    const id = (await (await call(db, ENTRIES, { body: { p_name: "要评论的" } })).json()).id;
    const commentId = await (await call(db, COMMENTS, { body: { p_target: String(id), p_body: "匿名" } })).json();
    expect(db.comments.get(String(commentId)).author).toBe(`#${USER_ID}`);
  });

  it("flattens a reply-to-a-reply onto the thread root", async () => {
    const db = new FakeD1();
    const id = (await (await call(db, ENTRIES, { body: { p_name: "要评论的" } })).json()).id;
    const root = await (await call(db, COMMENTS, { body: { p_target: String(id), p_body: "顶楼" } })).json();
    const reply = await (await call(db, COMMENTS, {
      body: { p_target: String(id), p_body: "一楼", p_parent: root },
    })).json();
    const nested = await (await call(db, COMMENTS, {
      body: { p_target: String(id), p_body: "楼中楼", p_parent: reply },
    })).json();

    expect(db.comments.get(String(reply)).parent_id).toBe(String(root));
    expect(db.comments.get(String(nested)).parent_id).toBe(String(root));
  });

  it("attaches a parent that only exists in the upstream shadow copy", async () => {
    const db = new FakeD1();
    db.seedSnapshotEntry("5", { name: "老机场" });
    const shadow = db.seedShadowComment("31", { target: "5" });

    const commentId = await (await call(db, COMMENTS, {
      body: { p_target: "5", p_body: "回老楼", p_parent: 31 },
    })).json();
    expect(db.comments.get(String(commentId)).parent_id).toBe(shadow);
  });

  it("emails followers for a top-level airport comment and the parent author for a reply", async () => {
    const sent = [];
    const db = new FakeD1({
      emails: { [USER_ID]: "follower@example.com", [OTHER_ID]: "parent@example.com" },
      sendMail: async (_env, mail) => { sent.push(mail); },
    });
    db.favorites.push({
      user_id: USER_ID, airport_id: "5", name: "赔钱机场", email_notify: 1, notified_comments: 0,
    });
    db.counts["5"] = 1;
    db.seedSnapshotEntry("5", { name: "赔钱机场" });
    const root = await (await call(db, COMMENTS, {
      token: OTHER_TOKEN,
      body: { p_target: "5", p_body: "顶楼详细评价", p_author: "楼主人" },
    })).json();
    expect(sent).toHaveLength(1);
    expect(sent[0].to).toBe("follower@example.com");
    expect(sent[0].text).toContain("顶楼详细评价");

    db.comments.get(String(root)).author_id = OTHER_ID;
    db.counts["5"] = 2;
    const reply = await (await call(db, COMMENTS, {
      body: { p_target: "5", p_body: "回复你的详细内容", p_parent: root },
    })).json();
    expect(db.comments.get(String(reply)).parent_id).toBe(String(root));
    expect(sent).toHaveLength(2);
    expect(sent[1].to).toBe("parent@example.com");
    expect(sent[1].text).toContain("顶楼详细评价");
    expect(sent[1].text).toContain("回复你的详细内容");
  });

  it("emails the author when replying to a legacy airport comment", async () => {
    const sent = [];
    const db = new FakeD1({
      emails: { [OTHER_ID]: "legacy@example.com" },
      sendMail: async (_env, mail) => { sent.push(mail); },
    });
    db.seedSnapshotEntry("5", { name: "赔钱机场" });
    db.seedShadowComment("31", { target: "5", author: "老用户", authorId: OTHER_ID, body: "旧评论原文" });
    const response = await call(db, COMMENTS, {
      body: { p_target: "5", p_body: "新回复原文", p_parent: 31 },
    });
    expect(response.status).toBe(200);
    expect(sent).toHaveLength(1);
    expect(sent[0].to).toBe("legacy@example.com");
    expect(sent[0].text).toContain("旧评论原文");
    expect(sent[0].text).toContain("新回复原文");
  });

  it("rejects a shadow parent that is hidden by comment_hidden_overlay", async () => {
    const db = new FakeD1();
    db.seedSnapshotEntry("5", { name: "老机场" });
    db.seedShadowComment("32", { target: "5" });
    db.hiddenShadows.add("32");

    const response = await call(db, COMMENTS, {
      body: { p_target: "5", p_body: "回已隐藏的老楼", p_parent: 32 },
    });
    expect(response.status).toBe(400);
    expect(await response.json()).toEqual({
      error: "invalid_body", field: "parent", message: "parent comment not found",
    });
    expect(db.comments.size).toBe(0);
  });

  it("rejects a parent that belongs to nobody, with the原函数 sentence", async () => {
    const db = new FakeD1();
    const id = (await (await call(db, ENTRIES, { body: { p_name: "要评论的" } })).json()).id;
    const response = await call(db, COMMENTS, { body: { p_target: String(id), p_body: "回谁", p_parent: 999 } });
    expect(response.status).toBe(400);
    expect(await response.json()).toEqual({
      error: "invalid_body", field: "parent", message: "parent comment not found",
    });
    expect(db.comments.size).toBe(0);
  });

  it("ignores p_parent = 0, which the client sends for a top-level comment", async () => {
    const db = new FakeD1();
    const id = (await (await call(db, ENTRIES, { body: { p_name: "要评论的" } })).json()).id;
    const commentId = await (await call(db, COMMENTS, { body: { p_target: String(id), p_body: "顶楼", p_parent: 0 } }))
      .json();
    expect(db.comments.get(String(commentId)).parent_id).toBeNull();
  });

  it("rate limits the 21st comment in the same minute", async () => {
    const db = new FakeD1();
    const id = (await (await call(db, ENTRIES, { body: { p_name: "要评论的" } })).json()).id;
    for (let index = 0; index < 20; index += 1) {
      expect((await call(db, COMMENTS, { body: { p_target: String(id), p_body: `第 ${index} 条` } })).status)
        .toBe(200);
    }
    expect((await call(db, COMMENTS, { body: { p_target: String(id), p_body: "第 21 条" } })).status).toBe(429);
    expect(db.comments.size).toBe(20);
  });
});

