#!/usr/bin/env node
// 用**真实 SQLite**（Node 内置 `node:sqlite`，与 D1 同引擎）把整套写侧 + 读回跑一遍。
//
// 为什么需要它：`edge/src/*.test.js` 用的是 FakeD1 替身 —— 它只证明「分支与参数绑定对不对」，
// **不证明 SQL 语法、约束、类型、视图能不能查**。而线上 D1 是人工逐条打 API、没有事务，
// 这类错误在 CI 里是绿、上线才炸。这个脚本把 FakeD1 换成真引擎，一次跑完全链路：
//
//   迁移全量 → 身份 bind/resolve → 评论增删赞 → 四类投票 → 帖子域 → 遥测
//   → 级别修正 → 缺包/印章/方案提交 → 读回去（`0015` 的并集视图）
//
// 用法：node edge/scripts/verify-writes-sqlite.mjs
// 依赖：只依赖 Node 内置模块，不需要 node_modules、不需要网络、不碰线上 D1。

import { DatabaseSync } from "node:sqlite";
import { readdirSync, readFileSync } from "node:fs";
import { fileURLToPath } from "node:url";
import { dirname, resolve } from "node:path";

import worker from "../src/index.js";
import { hmacFingerprint } from "../src/identity.js";
import { splitStatements } from "./sql-statements.mjs";

const SYNC_SECRET = "fixture-sync-secret-with-more-than-32-characters";
const HMAC_SECRET = "fixture-identity-hmac-secret-at-least-32-chars";
const TOKEN = "probe0123456789abcdef0123456789abcdef";
const DEVICE = "probe-device-key-value";

// 按**脚本自身位置**锚定迁移目录，而不是 cwd：本地从仓库根跑（`node edge/scripts/...`）与 CI 里从
// `edge/` 跑（`working-directory: edge`）都必须找到同一份目录。写成 `resolve("edge/migrations")`
// 在 CI 里会变成 `edge/edge/migrations` —— 2026-12-16 这个 job 第一次跑就是这么红的。
const MIGRATIONS_DIR = resolve(dirname(fileURLToPath(import.meta.url)), "..", "migrations");

let failures = 0;
let checks = 0;
function check(name, ok, detail = "") {
  checks += 1;
  if (!ok) failures += 1;
  console.log(`${ok ? "PASS" : "FAIL"}  ${name}${detail ? ` — ${detail}` : ""}`);
}

/**
 * D1 的最小替身：SQLite 真引擎 + D1 的 `prepare().bind().first()/all()/run()` 形状。
 *
 * 两个刻意的差异要在注释里写清，免得以后有人拿它当 Oracle：
 *   * 没有多语句 / 没有事务控制（线上也一样，D1 的 HTTP 接口一条语句一次请求）；
 *   * `RETURNING` 之类的高级用法照 SQLite 原生行为走，不模拟 D1 的参数上限。
 */
class SqliteD1 {
  constructor() {
    this.db = new DatabaseSync(":memory:");
    this.db.exec("PRAGMA foreign_keys = ON");
  }

  prepare(sql) {
    const db = this.db;
    let bound = [];
    const run = (mode) => {
      // 失败时把语句打出来：这些模块自己会把 D1 异常吞成 503，不打日志就只能看到「service_unavailable」。
      try {
      const statement = db.prepare(sql);
      if (mode === "all" || mode === "first") {
        const rows = statement.all(...bound);
        return mode === "first" ? (rows[0] ?? null) : { results: rows, success: true };
      }
      // D1 的 `run()` 对 `RETURNING` 是**会回结果行**的，而 node:sqlite 的 `run()` 只回 changes。
      // 线上 `write_throttle` 就是 `INSERT … ON CONFLICT … RETURNING count`，所以这里必须对齐，
      // 否则替身会把「限速计数」读成空、把正常请求判成 503。
      if (/\breturning\b/i.test(sql)) {
        const rows = statement.all(...bound);
        return { results: rows, success: true, meta: { changes: rows.length } };
      }
      const info = statement.run(...bound);
      return { results: [], success: true, meta: { changes: Number(info.changes), last_row_id: Number(info.lastInsertRowid) } };
      } catch (error) {
        console.error(`SQL FAILED (${mode}): ${error.message}\n  → ${sql.replace(/\s+/g, " ").slice(0, 200)}`);
        throw error;
      }
    };
    return {
      // 让 batch 能判断该走 all() 还是 run()（D1 的批处理里混着 SELECT 与 INSERT）。
      sql,
      bind(...values) {
        // SQLite 不认 undefined；D1 也不认。参数里出现 undefined 是调用方的 bug，直接炸出来。
        bound = values.map((value) => {
          if (value === undefined) throw new Error(`undefined binding in: ${sql}`);
          if (typeof value === "boolean") return value ? 1 : 0;
          return value;
        });
        return this;
      },
      async first() { return run("first"); },
      async all() { return run("all"); },
      async run() { return run("run"); },
    };
  }

  exec(sql) { this.db.exec(sql); }

  /**
   * `env.DB.batch()` 在 D1 上是**数据库对象**上的方法（不是 prepared statement 上的），
   * 而且它是一个隐式事务。这里的模块只用到「几条语句一起跑」，所以按顺序 await 即可 ——
   * 这只是替身，不模拟 D1 的事务语义。
   */
  async batch(statements) {
    const results = [];
    for (const statement of statements) {
      // 读写分开处理：对 INSERT 调 `all()` 在 node:sqlite 上拿不到 `meta.changes`，
      // 而 `comment-write.js` 正是靠 `results[0].meta.changes === 1` 判「写进去了」——
      // 不分开就会误判成失败、换 id 重试三次，最后 503。
      const sql = String(statement?.sql ?? "");
      // WITH 也可能引出写语句（例如卖家追加码池），此时同样需要 meta.changes。
      const isRead = /^\s*(select|with)\b/i.test(sql) && !/\b(returning|insert|update|delete|replace\s+into)\b/i.test(sql);
      results.push(isRead ? await statement.all() : await statement.run());
    }
    return results;
  }
  /** 直连真相库：验收断言要数组，而不是 D1 的 `{results}` 形状。 */
  rawAll(sql, ...params) { return this.db.prepare(sql).all(...params); }
  rawOne(sql, ...params) { return this.db.prepare(sql).get(...params) ?? null; }
}

function applyMigrations(db) {
  const dir = MIGRATIONS_DIR;
  const files = readdirSync(dir).filter((name) => name.endsWith(".sql")).sort();
  for (const name of files) {
    const statements = splitStatements(readFileSync(resolve(dir, name), "utf8"));
    for (const statement of statements) {
      try {
        db.exec(statement);
      } catch (error) {
        throw new Error(`${name}: ${error.message}\n  → ${statement.slice(0, 160)}`);
      }
    }
  }
  return files.length;
}

function jsonRequest(path, { method = "GET", body, token } = {}) {
  const headers = {};
  if (body !== undefined) headers["Content-Type"] = "application/json";
  if (token) {
    headers.Authorization = `Bearer ${token}`;
    headers["X-Comment-Sync-Secret"] = SYNC_SECRET;
  }
  return new Request(`https://edge.test${path}`, {
    method,
    headers,
    body: body === undefined ? undefined : JSON.stringify(body),
  });
}

async function send(env, path, options) {
  const response = await worker.fetch(jsonRequest(path, options), env);
  const text = await response.text();
  let json = null;
  try { json = text.length ? JSON.parse(text) : null; } catch { /* 非 JSON */ }
  return { status: response.status, json, text, headers: response.headers };
}

// 实际走 Worker 和 SQLite，验证楼层归属、单条撤回和游标。同一帖子混合本地与快照楼层。
async function verifyCommentBoosts(env, postId, userId, peerToken, peerId) {
  const db = env.DB;
  const local = db.rawOne("SELECT id FROM post_comments WHERE post_id = ? AND author_id = ?", postId, userId);
  if (!local) {
    check("楼层 Boost 探针找到本地楼层", false, `post_id=${postId} author_id=${userId}`);
    return;
  }
  const localId = String(local.id);
  const legacyId = "270127011";
  const route = "/api/v1/post-comment-boosts";
  const page = route + "?post=" + postId;
  const add = (commentId, token = peerToken) => send(env, route, {
    method: "POST", token,
    body: { p_post_id: postId, p_comment_id: commentId, p_body: " 赞同 ", p_author_id: userId, p_return_boost: true },
  });
  db.db.prepare(
    `INSERT INTO post_comments_snapshot
       (id, source_id_order, post_id, body, author, author_id, reply_to_author, created_at, snapshot_generation)
     VALUES (?, ?, ?, '回帖', '作者', ?, '', '2026-12-16T00:00:00.000000Z', 'probe')`,
  ).run(legacyId, legacyId.padStart(128, "0"), postId, userId);
  check("本人不能顶自己的楼层", (await add(localId, TOKEN)).json?.reason === "own_comment");
  db.db.prepare("UPDATE community_posts SET locked = 1 WHERE id = ?").run(postId);
  check("锁帖时不能顶楼层", (await add(legacyId)).json?.reason === "locked");
  db.db.prepare("UPDATE community_posts SET locked = 0 WHERE id = ?").run(postId);
  db.db.prepare("UPDATE post_comments_snapshot SET post_id = '123' WHERE id = ?").run(legacyId);
  check("跨帖楼层不可写", (await add(legacyId)).json?.reason === "no_comment");
  db.db.prepare("UPDATE post_comments_snapshot SET post_id = ? WHERE id = ?").run(postId, legacyId);
  const createResponse = await add(localId);
  const created = createResponse.json?.boost;
  check("楼层 Boost 创建成功", createResponse.status === 200 && createResponse.json?.ok === true);
  check("楼层 Boost 回传身份与已裁剪正文", created?.author_id === peerId && created?.body === "赞同");
  check("楼层 Boost 回传目标与字符串 ID",
    created?.post_id === postId && created?.comment_id === localId && typeof created?.id === "string");
  check("同一人同一楼层不能重复顶", (await add(localId)).json?.reason === "already");
  check("同一人还能顶另一历史楼层", (await add(legacyId)).json?.ok === true);
  check("楼层气泡不进入旧主帖列表", db.rawOne("SELECT count(*) AS n FROM post_boosts_visible WHERE post_id = ?", postId).n === 1);
  const firstResponse = await send(env, page + "&limit=1");
  const first = firstResponse.json;
  const secondResponse = await send(env, page + "&limit=1&before=" + first?.nextBefore);
  const second = secondResponse.json;
  const pages = [...(first?.items ?? []), ...(second?.items ?? [])];
  check("楼层 Boost 有效 GET 返回 200 且 no-store",
    firstResponse.status === 200 && secondResponse.status === 200 &&
      firstResponse.headers.get("Cache-Control") === "no-store" &&
      secondResponse.headers.get("Cache-Control") === "no-store");
  check("按帖翻页无重复、无遗漏", first?.nextBefore === first?.items?.[0]?.id && second?.nextBefore === null &&
    pages.length === 2 && pages.some((row) => row.comment_id === legacyId) && pages.some((row) => row.id === created?.id));
  check("楼层 Boost GET 的数字 ID 都是字符串",
    pages.length === 2 && pages.every((row) =>
      ["id", "post_id", "comment_id", "author_id"].every((field) => typeof row?.[field] === "string")));
  check("其他帖子读不到这些气泡", (await send(env, route + "?post=123")).json?.items?.length === 0);
  for (const suffix of ["", "?post=0", "?post=1&before=0", "?post=1&limit=101", "?post=1&post=2", "?post=1&author=2"]) {
    const invalid = await send(env, route + suffix);
    check("楼层 Boost 拒绝无效查询 " + suffix,
      invalid.status === 400 && invalid.headers.get("Cache-Control") === "no-store");
  }
  const remove = (token) => send(env, "/api/v1/post-comment-boost-deletes", {
    method: "POST", token, body: { p_boost_id: created?.id, p_author_id: peerId },
  });
  check("不能撤别人的楼层气泡", (await remove(TOKEN)).status === 403);
  check("越权撤回不会改动气泡", (await send(env, page)).json?.items?.length === 2);
  check("第一次撤自己的楼层气泡成功", (await remove(peerToken)).json?.ok === true);
  check("重复撤自己的楼层气泡仍幂等", (await remove(peerToken)).json?.ok === true);
  check("撤回后 GET 不再包含该气泡", (await send(env, page)).json?.items?.length === 1);
  const maxSafeDelete = await send(env, "/api/v1/post-comment-boost-deletes", {
    method: "POST", token: peerToken, body: { p_boost_id: "9007199254740991", p_author_id: peerId },
  });
  check("楼层 Boost 删除接受 MAX_SAFE_INTEGER 并保持幂等",
    maxSafeDelete.status === 200 && maxSafeDelete.json?.ok === true);
  const unsafeDelete = await send(env, "/api/v1/post-comment-boost-deletes", {
    method: "POST", token: peerToken, body: { p_boost_id: "9007199254740992", p_author_id: peerId },
  });
  check("楼层 Boost 删除拒绝超出安全整数范围的 ID",
    unsafeDelete.status === 400 && unsafeDelete.json?.error === "invalid_body" &&
      unsafeDelete.json?.field === "boostId");
  check("撤回后可重顶", (await add(localId)).json?.ok === true);
  const deleted = await send(env, "/api/v1/post-comment-deletes", { method: "POST", token: TOKEN, body: { p_id: localId } });
  check("删本地楼层成功", deleted.json?.ok === true);
  check("删本地楼层清理对应气泡",
    !db.rawOne("SELECT id FROM post_comment_boosts WHERE comment_id = ?", localId));
  const hidden = await send(env, "/api/v1/post-comment-deletes", { method: "POST", token: TOKEN, body: { p_id: legacyId } });
  check("历史楼层删除成功", hidden.json?.ok === true);
  check("历史楼层投影原始行仍保留",
    Number(db.rawOne("SELECT count(*) AS n FROM post_comments_snapshot WHERE id = ?", legacyId)?.n) === 1);
  check("历史楼层墓碑后可见视图为 0",
    Number(db.rawOne("SELECT count(*) AS n FROM post_comments_visible WHERE id = ?", legacyId)?.n) === 0);
  check("历史楼层墓碑后 GET 读不到", (await send(env, page)).json?.items?.length === 0);
  check("历史楼层墓碑后写侧返回 no_comment", (await add(legacyId)).json?.reason === "no_comment");
}

async function main() {
  const db = new SqliteD1();
  const count = applyMigrations(db);
  check(`迁移可全量应用（${count} 份）`, true);
  const catalogObjects = db.rawAll("SELECT name FROM sqlite_schema WHERE name IN ('hyperos_releases','hyperos_release_devices','hyperos_devices','hyperos_catalog_metadata')").map((row) => row.name).sort();
  check("HyperOS D1 migration creates all catalog tables", catalogObjects.join(",") === "hyperos_catalog_metadata,hyperos_devices,hyperos_release_devices,hyperos_releases", catalogObjects.join(","));
  // 再放一遍：除了 0004 之外都必须幂等。
  let replayOk = 0;
  let replayed = 0;
  const dir = MIGRATIONS_DIR;
  for (const name of readdirSync(dir).filter((n) => n.endsWith(".sql")).sort()) {
    if ([
      "0004_airport_subscription.sql",
      "0074_hyperos_device_details.sql",
      "0103_favorite_airports_promo.sql",
      "0119_bug_report_soft_delete.sql",
      "0120_identity_app_channel.sql",
      "0121_identity_app_build.sql",
    ].includes(name)) continue;
    replayed += 1;
    try {
      for (const s of splitStatements(readFileSync(resolve(dir, name), "utf8"))) db.exec(s);
      replayOk += 1;
    } catch (error) {
      check(`迁移幂等 ${name}`, false, error.message);
    }
  }
  check(`迁移幂等（重放 ${replayed} 份）`, replayOk === replayed, `${replayOk}/${replayed}`);

  const env = { DB: db, SYNC_SECRET, IDENTITY_HMAC_SECRET: HMAC_SECRET, READINESS_RENEW_WHEN_SOURCE_DOWN: "true" };
  check("D1 替身具备 prepare/batch", typeof db.prepare === "function" && typeof db.batch === "function", `${typeof db.prepare}/${typeof db.batch}`);

  // ---------- 身份 ----------
  const tokenFp = await hmacFingerprint(HMAC_SECRET, "token", TOKEN);
  const bind = await send(env, "/api/v1/identity-bind", { method: "POST", body: { token: TOKEN, deviceKey: DEVICE } });
  const userId = bind.json?.userId ?? null;
  check("identity-bind 建号", bind.status === 200 && Boolean(userId), `userId=${userId}`);

  const resolved = await send(env, "/api/v1/identity-resolve", { token: TOKEN });
  check("identity-resolve 认得同一个号", resolved.json?.userId === userId);

  // 换新 token、同一 deviceKey：要回到同一个号，并把新 token 收养进来。
  const token2 = `${TOKEN}9`;
  const bind2 = await send(env, "/api/v1/identity-bind", { method: "POST", body: { token: token2, deviceKey: DEVICE } });
  check("同一 device 换新 token → 同一个号", bind2.json?.userId === userId, `tokenAdopted=${bind2.json?.tokenAdopted}`);
  const resolve2 = await send(env, "/api/v1/identity-resolve", { token: token2 });
  check("收养后的 token 能解析出同一个号", resolve2.json?.userId === userId);

  const principal = db.rawOne("select user_id, display_name from identity_principal where user_id = ?", userId);
  check("principal 落库", principal?.user_id === userId);
  const fps = db.rawOne("select count(*) as n from identity_credential_fingerprint where user_id = ?", userId);
  check("指纹落库（token + token2 + device）", Number(fps?.n) === 3, `n=${fps?.n}`);
  const plaintext = db.rawOne("select count(*) as n from identity_credential_fingerprint where fingerprint like 'probe%'");
  check("D1 里没有明文凭据", Number(plaintext?.n) === 0);

  // ---------- 评论：增 → 读回 → 赞 → 删 ----------
  const added = await send(env, "/api/v1/comments", {
    method: "POST",
    token: TOKEN,
    body: { p_kind: "plan", p_target: "35", p_body: "真实 SQLite 探针评论", p_model: "ProbePhone", p_system: "ProbeOS" },
  });
  const commentId = typeof added.json === "number" ? String(added.json) : null;
  check("comments.add 落库", added.status === 200 && Boolean(commentId), `id=${commentId}`);

  const readBack = db.rawAll(
    "select source_system, source_id, source_id_order, body from comments_visible where kind = 'plan' and target = '35' order by source_id_order desc limit 5",
  );
  const visible = readBack.find((row) => row.source_id === commentId);
  check("comments_visible 能查到刚写的那行", Boolean(visible), `rows=${readBack.length}`);
  check("source_id_order 是 128 位补零", visible?.source_id_order === commentId.padStart(128, "0"));

  const like = await send(env, "/api/v1/comments/like", { method: "POST", token: TOKEN, body: { p_id: commentId, p_liked: true } });
  check("comments.like 返回 {likes,liked}", like.json?.liked === true && Number(like.json?.likes) === 1, `likes=${like.json?.likes}`);
  const likeAgain = await send(env, "/api/v1/comments/like", { method: "POST", token: TOKEN, body: { p_id: commentId, p_liked: true } });
  check("重复点赞幂等", Number(likeAgain.json?.likes) === 1, `likes=${likeAgain.json?.likes}`);

  const del = await send(env, "/api/v1/comments", { method: "DELETE", token: TOKEN, body: { p_id: commentId } });
  check("comments.delete 返回 true", del.json === true);
  const gone = db.rawAll("select source_id from comments_visible where source_id = ?", commentId);
  check("墓碑后视图不再返回", gone.length === 0);
  const audit = db.rawOne("select op from comment_local_writes where id = ?", commentId);
  check("本地权威审计记为 delete", audit?.op === "delete");

  // ---------- 四类投票 ----------
  const planVote = await send(env, "/api/v1/plan-votes", { method: "POST", token: TOKEN, body: { p_id: "35" } });
  check("plan-votes 返回票数", planVote.status === 200 && typeof planVote.json === "number", `votes=${planVote.json}`);
  const planVoteAgain = await send(env, "/api/v1/plan-votes", { method: "POST", token: TOKEN, body: { p_id: "35" } });
  check("同边再投不重复计票", planVoteAgain.json === planVote.json, `${planVoteAgain.json}`);
  const planUnvote = await send(env, "/api/v1/plan-votes", { method: "POST", token: TOKEN, body: { p_id: "35", p_unvote: true } });
  check("撤票后减一", Number(planUnvote.json) === Number(planVote.json) - 1, `votes=${planUnvote.json}`);

  const pkgVote = await send(env, "/api/v1/package-votes", { method: "POST", token: TOKEN, body: { p_pkg: "com.aistra.hail", p_choice: "unknown" } });
  check("package-votes 三态", pkgVote.status === 200 && pkgVote.json?.unknown === 1 && pkgVote.json?.yes === 0, JSON.stringify(pkgVote.json?.systems ?? null));

  const fixVote = await send(env, "/api/v1/description-fixes/vote", { method: "POST", token: TOKEN, body: { p_id: "1", p_agree: true } });
  check("description-fixes.vote 目标不存在时答 null", fixVote.status === 200 && fixVote.json === null);
  const recVote = await send(env, "/api/v1/recommendations/vote", { method: "POST", token: TOKEN, body: { p_id: "1", p_agree: true } });
  check("recommendations.vote 目标不存在时答 null", recVote.status === 200 && recVote.json === null);

  // ---------- 帖子域 ----------
  const longBody = "真实 SQLite 探针帖，确认发帖端点能落库，并且正文门槛按字符数而不是字节数计算。".repeat(3);
  const post = await send(env, "/api/v1/posts", { method: "POST", token: TOKEN, body: { p_title: "probe title", p_body: longBody, p_category: "闲聊" } });
  const postId = post.json?.id ?? null;
  check("posts.add 落库", post.status === 200 && postId !== null, `id=${postId}`);
  const shortPost = await send(env, "/api/v1/posts", { method: "POST", token: TOKEN, body: { p_title: "probe", p_body: "太短" } });
  check("正文 ≤100 字符被拒", shortPost.json?.ok === false, shortPost.json?.error ?? "");

  if (postId !== null) {
    const reply = await send(env, "/api/v1/post-comments", { method: "POST", token: TOKEN, body: { p_post_id: postId, p_body: "探针回帖" } });
    check("post-comments 落库", reply.status === 200 && reply.json?.id != null, `id=${reply.json?.id}`);
    const boost = await send(env, "/api/v1/post-boosts", { method: "POST", token: TOKEN, body: { p_post_id: postId, p_body: "顶" } });
    check("post-boosts 落库", boost.json?.ok === true);
    const boostAgain = await send(env, "/api/v1/post-boosts", { method: "POST", token: TOKEN, body: { p_post_id: postId, p_body: "顶" } });
    check("顶帖幂等（一人一帖一条）", boostAgain.json?.reason === "already" || boostAgain.json?.ok === true, `reason=${boostAgain.json?.reason}`);
    const postVisible = db.rawAll("select id from posts_visible where id = ?", String(postId));
    check("posts_visible 能查到本机写的帖", postVisible.length === 1);
  }

  const sponsor = await send(env, "/api/v1/sponsor-entries", { method: "POST", token: TOKEN, body: { p_amount_yuan: 1, p_kind: "money", p_name: "probe", p_note: "probe" } });
  check("sponsor-entries 落库", sponsor.status === 200 && sponsor.json?.id != null, `id=${sponsor.json?.id}`);

  // ---------- 遥测 ----------
  const telemetry = await send(env, "/api/v1/update-reports", {
    method: "POST",
    body: { payload: JSON.stringify({ v: 1, stage: "install", outcome: "failed", code: "REFUSED_ALL_ROUTES", channel: "dev", version: "4.3.48", device: { model: "Probe", platform: "android" } }) },
  });
  check("update-reports 落库", telemetry.json?.ok === true);
  const failureRow = db.rawOne("select reports from update_failure_summary limit 1");
  check("update_failure_summary 视图可查", Number(failureRow?.reports) >= 1, `reports=${failureRow?.reports}`);

  // ---------- 级别修正 / 缺包 / 印章 / 方案提交 ----------
  const ballot = await send(env, "/api/v1/level-fix-ballots", { method: "POST", token: TOKEN, body: { p_pkg: "com.aistra.hail", p_dimension: "level", p_choice: "unknown" } });
  check("level-fix-ballots 落库", ballot.status === 200 && ballot.json?.mine?.level === "unknown", `needed=${ballot.json?.needed}`);

  const addition = await send(env, "/api/v1/package-additions", { method: "POST", token: TOKEN, body: { p_pkg: "probe.missing.pkg", p_name: "Probe", p_removal: "Unsafe", p_notes: "探针说明文字" } });
  const additionId = addition.json?.id ?? null;
  check("package-additions.add 落库", addition.status === 200 && additionId !== null, `id=${additionId}`);
  if (additionId !== null) {
    const additionVote = await send(env, "/api/v1/package-addition-votes", { method: "POST", token: TOKEN, body: { p_id: additionId, p_agree: true } });
    check("package-addition-votes 落库", additionVote.status === 200 && additionVote.json?.agrees >= 1, `agrees=${additionVote.json?.agrees}`);
    const additionVisible = db.rawAll("select id from package_additions_visible where pkg = 'probe.missing.pkg'");
    check("package_additions_visible 能查到本机写的那条", additionVisible.length === 1);
  }

  const stamp = await send(env, "/api/v1/stamps", { method: "POST", token: TOKEN, body: { p_pkg: "com.aistra.hail", p_title: "广告" } });
  check("stamps 落库", stamp.status === 200 && Array.isArray(stamp.json?.counts), `total=${stamp.json?.total}`);

  // ---------- 0033：投票域的三个并集视图（写在本机、读也必须看得见） ----------
  // 这一段钉的是**视图本身**在真引擎上的行为：列序、基线相加、「本机刚写的那一行真的在里面」。
  // FakeD1 那套只证明分支，视图存在不存在、SQL 跑不跑得动，只有这里能证明。
  //
  // 先验三维选票（上面刚投了 level=unknown）：`unknown` 只可能来自本机 —— 上游从不收它。
  const ballotVisible = db.rawOne(
    "select votes, source_id_order from level_fix_ballots_visible where pkg = 'com.aistra.hail' and dimension = 'level' and choice = 'unknown'",
  );
  check("level_fix_ballots_visible 含本机那一票", Number(ballotVisible?.votes) === 1, JSON.stringify(ballotVisible ?? null));
  check("本机选票行的分页键是 128 位补零数字", /^0{100,}[0-9]{1,28}$/.test(String(ballotVisible?.source_id_order ?? "")),
    String(ballotVisible?.source_id_order ?? "").slice(0, 24) + "…");

  // 包投票（上面投了 unknown）：合计就是本机那一票。
  const packageVisible = db.rawOne(
    "select yes_votes, no_votes, unknown_votes, total_votes from package_votes_visible where pkg = 'com.aistra.hail'",
  );
  check("package_votes_visible 含本机那一票（unknown 1 / total 1）",
    Number(packageVisible?.unknown_votes) === 1 && Number(packageVisible?.total_votes) === 1,
    JSON.stringify(packageVisible ?? null));
  // 基线 + 本机：先插一行投影（上游历史 5 票），再投一票，视图必须给出 6 ——
  // 这不是「多出一行同一个包」，而是同一个包一行的相加（两行就说明并集口径写错了）。
  db.rawAll(
    `INSERT INTO package_votes_snapshot (pkg, source_id_order, yes_votes, no_votes, unknown_votes, total_votes, snapshot_generation)
     VALUES ('probe.baseline.pkg', ?, 5, 0, 0, 5, 'probe')`,
    "9".repeat(128),
  );
  await send(env, "/api/v1/package-votes", { method: "POST", token: TOKEN, body: { p_pkg: "probe.baseline.pkg", p_choice: "yes" } });
  const summedVotes = db.rawAll("select yes_votes, total_votes from package_votes_visible where pkg = 'probe.baseline.pkg'");
  check("投影行与本机票合成一行（5 + 1 = 6），没有出两行",
    summedVotes.length === 1 && Number(summedVotes[0]?.yes_votes) === 6 && Number(summedVotes[0]?.total_votes) === 6,
    JSON.stringify(summedVotes));

  // 级别修正：提交（0033 新接的 `POST /api/v1/level-fixes`）→ 读回 → 投票 → 票数动。
  const proposal = await send(env, "/api/v1/level-fixes", {
    method: "POST", token: TOKEN,
    body: { p_pkg: "probe.view.pkg", p_removal: "Expert", p_note: "探针提案" },
  });
  const proposalId = proposal.json?.id ?? null;
  check("level-fixes.add 落库并回 {id}", proposal.status === 200 && proposalId !== null, `id=${proposalId}`);
  if (proposalId !== null) {
    const visibleFix = db.rawOne(
      "select id, pkg, removal, notes_json, applied, impact, superseded_at from level_fixes_visible where id = ?",
      String(proposalId),
    );
    check("level_fixes_visible 能查到刚提的提案", visibleFix?.id === String(proposalId), JSON.stringify(visibleFix ?? null).slice(0, 90));
    // notes_json 与 Supabase 的 `jsonb_build_object('zh', note, 'en', note)` 逐字同形：
    // 客户端 `LevelFix.note(language)` 按界面语言取，两种语言都得有。
    check("notes_json 是 {zh, en}（上游同形）", visibleFix?.notes_json === '{"zh":"探针提案","en":"探针提案"}', String(visibleFix?.notes_json));
    check("提案未通过、impact 未判", Number(visibleFix?.applied) === 0 && visibleFix?.impact === null, JSON.stringify(visibleFix ?? null).slice(0, 60));

    const proposalVote = await send(env, "/api/v1/level-fixes/vote", { method: "POST", token: TOKEN, body: { p_id: proposalId, p_agree: true } });
    check("给本机提案投票", proposalVote.json?.agrees === 1, JSON.stringify(proposalVote.json ?? null).slice(0, 60));
    const voted = db.rawOne("select agrees, disagrees from level_fixes_visible where id = ?", String(proposalId));
    check("level_fixes_visible 的票数含本机那一票",
      Number(voted?.agrees) === 1 && Number(voted?.disagrees) === 0, JSON.stringify(voted ?? null));

    // 同一 (包, 身份) 再提一次：改写那一条，不新增（原函数口径）。
    const again = await send(env, "/api/v1/level-fixes", {
      method: "POST", token: TOKEN,
      body: { p_pkg: "probe.view.pkg", p_removal: "Unsafe" },
    });
    check("重复提交改写同一条（同 id）", String(again.json?.id) === String(proposalId), `id=${again.json?.id}`);
    const proposalRows = db.rawAll("select id, removal from level_fixes where pkg = 'probe.view.pkg'");
    check("改写没有多出一行", proposalRows.length === 1 && proposalRows[0]?.removal === "Unsafe", JSON.stringify(proposalRows));
  }
  // 入参不成立照原函数回字面量 null（不是 400）：客户端靠这一点显示「档位不合法」那句。
  const badProposal = await send(env, "/api/v1/level-fixes", {
    method: "POST", token: TOKEN, body: { p_pkg: "probe.view.pkg", p_removal: "Nope" },
  });
  check("档位不合法回字面量 null", badProposal.status === 200 && badProposal.json === null, `status=${badProposal.status}`);

  // 上面那些断言都是直接查视图；这一段走**完整 HTTP 读**再验一次「路由真的指向视图」——
  // `ROUTES[…].view` 少写一个字段、或者 `readyManifest` 拿视图去核 row_count，都会在这里红。
  // 清单只种这四个域（别的域保持没有清单行，它们的读照旧 503，不影响这一段）。
  const seedManifest = (domain, table) => {
    const live = db.rawOne(`select count(*) as n from ${table}`);
    db.rawAll(
      `INSERT INTO snapshot_metadata (domain, generation, row_count, source_updated_at, loaded_at)
       VALUES (?, 'probe', ?, '2026-12-16T00:00:00.000000Z', '2026-12-16T00:00:00.000000Z')`,
      domain, Number(live?.n ?? 0),
    );
  };
  seedManifest("package_votes", "package_votes_snapshot");
  seedManifest("level_fixes", "level_fixes_snapshot");
  seedManifest("level_fix_ballots", "level_fix_ballots_snapshot");
  // 0034：`?author=`（「我的发布」从客户端本机筛改成服务端 `WHERE author_id = ?`）。
  // 这一条要有 `posts` 的清单行才读得动 —— 种的是 `posts_snapshot` 的**投影**行数（本机写的帖不算，
  // 与 `readyManifest` 的口径一致），所以本机那条帖仍然只从并集视图里来。
  seedManifest("posts", "posts_snapshot");

  const mineHttp = await send(env, `/api/v1/posts?author=${encodeURIComponent(userId)}&limit=100`);
  const mineItems = Array.isArray(mineHttp.json?.items) ? mineHttp.json.items : [];
  check("posts?author= 只回这个人的帖，且含本机刚写的那条",
    mineHttp.status === 200 && postId !== null
      && mineItems.some((row) => String(row.id) === String(postId))
      && mineItems.every((row) => String(row.author_id) === String(userId)),
    `status=${mineHttp.status} n=${mineItems.length}`);
  // 「这个人还没发过帖」≠「读不到」：空表 + `nextBefore: null`，客户端据此才敢说「你还没发过」。
  const nobodyHttp = await send(env, "/api/v1/posts?author=999999");
  check("posts?author= 没有行时回空表（不是 4xx/5xx）",
    nobodyHttp.status === 200 && Array.isArray(nobodyHttp.json?.items) && nobodyHttp.json.items.length === 0
      && nobodyHttp.json?.nextBefore === null, `${nobodyHttp.status}`);
  // 非法 id 一律 400：认不出的形状不能当「没过滤」放过去，否则整张表会被读成「他的帖子」。
  const badAuthorHttp = await send(env, "/api/v1/posts?author=abc");
  check("posts?author= 非法参数 400 invalid_query（空串同样 400）",
    badAuthorHttp.status === 400 && badAuthorHttp.json?.error === "invalid_query"
      && (await send(env, "/api/v1/posts?author=")).status === 400, `${badAuthorHttp.status}`);
  // 只有帖子列表放宽了这一条：其余 0006 路由的白名单一个字不动。
  check("别的路由不接受 ?author=（400）",
    (await send(env, "/api/v1/post-comments?author=1")).status === 400
      && (await send(env, "/api/v1/post-boosts?author=1")).status === 400
      && (await send(env, "/api/v1/sponsor-entries?author=1")).status === 400);

  const httpVotes = await send(env, "/api/v1/package-votes?package=com.aistra.hail");
  check("HTTP 读 package-votes 走并集视图（看得见本机那一票）",
    httpVotes.status === 200 && httpVotes.json?.items?.[0]?.unknown_votes === 1,
    JSON.stringify(httpVotes.json ?? null).slice(0, 90));
  check("匿名读没有 my_choice（形状与以前逐字相同）",
    httpVotes.json?.items?.[0] !== undefined && !Object.hasOwn(httpVotes.json.items[0], "my_choice"));
  // 带 token 的那一趟：「我投过哪一档」多一格，且这一份不进公共缓存。
  const httpMine = await send(env, "/api/v1/package-votes?package=com.aistra.hail", { token: TOKEN });
  check("带 token 读 package-votes 附 my_choice",
    httpMine.status === 200 && httpMine.json?.items?.[0]?.my_choice === "unknown",
    JSON.stringify(httpMine.json?.items?.[0] ?? null).slice(0, 90));

  const httpFixes = await send(env, "/api/v1/level-fixes?package=probe.view.pkg");
  const httpFixRow = (httpFixes.json?.items ?? [])[0] ?? null;
  check("HTTP 读 level-fixes 走并集视图（看得见本机刚提的提案）",
    httpFixes.status === 200 && String(httpFixRow?.id) === String(proposalId),
    JSON.stringify(httpFixRow ?? null).slice(0, 90));
  check("level-fixes 读回 notes 是对象、superseded_at 是空",
    httpFixRow?.notes !== null && typeof httpFixRow?.notes === "object" && httpFixRow?.superseded_at === null,
    JSON.stringify(httpFixRow?.notes ?? null).slice(0, 60));

  const httpBallots = await send(env, "/api/v1/level-fix-ballots?package=com.aistra.hail");
  const httpUnknown = (httpBallots.json?.items ?? [])
    .find((row) => row.dimension === "level" && row.choice === "unknown") ?? null;
  check("HTTP 读 level-fix-ballots 走并集视图（看得见本机那一票）",
    httpBallots.status === 200 && Number(httpUnknown?.votes) === 1,
    JSON.stringify(httpBallots.json?.items ?? []).slice(0, 90));

  // ---------- 修正历史（`level_fix_ballot_history` 的 D1 版） ----------
  // 只认本机明细表 `level_fix_ballots`：投影侧（0003 的 `level_fix_ballots_snapshot` 与 0033 的
  // `level_fix_ballots_visible`）都只有聚合票数、没有逐人记录 —— 这一条读口是真的查明细表，
  // 所以「刚投的那一票能不能在历史里看见、`voter` 会不会漏出去」只有这里能证明。
  const httpHistory = await send(env, "/api/v1/level-fix-history?package=com.aistra.hail");
  const historyRow = (httpHistory.json?.items ?? [])
    .find((row) => row.dimension === "level" && row.choice === "unknown") ?? null;
  check("HTTP 读 level-fix-history 看得见本机刚投的那一票",
    httpHistory.status === 200 && historyRow !== null,
    JSON.stringify(httpHistory.json?.items ?? []).slice(0, 90));
  check("历史行的键与 RPC 逐字相同（dimension/choice/name/note/at）",
    historyRow !== null && Object.keys(historyRow).sort().join(",") === "at,choice,dimension,name,note",
    JSON.stringify(historyRow ?? null).slice(0, 90));
  check("历史里没有身份号（voter 不外露）", !httpHistory.text.includes(String(userId)));
  const httpHistoryOther = await send(env, "/api/v1/level-fix-history?package=com.probe.nothere");
  check("别的包没有历史时答空表（不是 4xx）",
    httpHistoryOther.status === 200 && Array.isArray(httpHistoryOther.json?.items)
      && httpHistoryOther.json.items.length === 0,
    JSON.stringify(httpHistoryOther.json ?? null).slice(0, 60));
  const historyBadQuery = await send(env, "/api/v1/level-fix-history?package=");
  check("level-fix-history 缺 / 空 package → 400 invalid_query", historyBadQuery.status === 400, `${historyBadQuery.status}`);
  const historyTooMany = await send(env, "/api/v1/level-fix-history?package=com.aistra.hail&limit=101");
  check("level-fix-history 的 limit 封顶 100（101 → 400）", historyTooMany.status === 400, `${historyTooMany.status}`);
  const historyMethod = await send(env, "/api/v1/level-fix-history?package=com.aistra.hail", { method: "POST", token: TOKEN });
  check("level-fix-history 非 GET 回 405（Pages 那边也是这条）", historyMethod.status === 405, `${historyMethod.status}`);

  const challenge = await send(env, "/api/v1/upload-challenge", { method: "POST", token: TOKEN, body: { p_kind: "plan_submit" } });
  const nonce = challenge.json?.nonce ?? null;
  check("upload-challenge 发 nonce", typeof nonce === "string" && nonce.length === 64);
  if (nonce) {
    const planBody = {
      brand: "Probe", model: "Probe", market_name: "Probe", codename: "probe", rom: "probe",
      rom_version: 1, rom_build: "probe", sdk: 34, title: "probe plan 1",
      note: "这是一份用于验证方案上传冷却和说明长度校验的探针说明。",
      packages: ["com.aistra.hail"], reboot_verified: true, rebooted_at: new Date().toISOString(),
      reporter: "probe", owner: userId, test: false,
    };
    const submit = await send(env, "/api/v1/plan-submits", { method: "POST", token: TOKEN, body: { p_plan: planBody, p_nonce: nonce } });
    const planId = typeof submit.json === "number" ? String(submit.json) : null;
    check("plan-submits 落库", submit.status === 200 && planId !== null, `id=${planId}`);
    const planVisible = planId ? db.rawAll("select id from plans_visible where id = ?", planId) : [];
    check("plans_visible 能查到本机提交的方案", planVisible.length === 1);
    const seqAfter = db.rawOne("select next_value from plan_id_seq where singleton = 1");
    check("新方案取短号并推进 plan_id_seq（0077）",
      planId !== null && planId.length <= 8 && Number(seqAfter?.next_value) === Number(planId) + 1,
      `id=${planId} next=${seqAfter?.next_value}`);
    const replay = await send(env, "/api/v1/plan-submits", { method: "POST", token: TOKEN, body: { p_plan: planBody, p_nonce: nonce } });
    check("重放 nonce 被拒", replay.status >= 400 || replay.json === null, `status=${replay.status}`);

    // 0075：迁移前留在 plans_snapshot 里的老方案也能带 p_id 更新 —— 写 content_edits 覆盖，
    // 不搬进本机 plans，票数与评论保留。
    const legacyId = "880001";
    db.exec(`INSERT INTO plans_snapshot
        (id, source_id_order, title, note, brand, model, codename, rom, rom_version, rom_build,
         sdk, market_name, packages_json, owner, owner_name, created_at, rebooted_at, is_test,
         votes, comments, snapshot_generation)
        VALUES ('${legacyId}', '${"8".repeat(122)}${legacyId}', 'snapshot old title', 'old note',
         'Probe', 'Probe', 'probe', 'probe', 1, 'probe', 34, 'Probe', '["com.old.pkg"]',
         '${userId}', '', '2026-12-16T00:00:00.000000Z', '2026-12-16T00:00:00.000000Z', 0,
         7, 3, 'fixture')`);
    const legacyUpdate = await send(env, "/api/v1/plan-submits", {
      method: "POST",
      token: TOKEN,
      body: { p_plan: { ...planBody, title: "snapshot upd", packages: ["com.new.pkg"] }, p_id: Number(legacyId) },
    });
    check("更新 plans_snapshot 里的老方案回同一个 id",
      legacyUpdate.status === 200 && String(legacyUpdate.json) === legacyId,
      `status=${legacyUpdate.status} body=${JSON.stringify(legacyUpdate.json)}`);
    const legacyVisible = db.rawOne(
      "select title, packages_json, votes, comments, owner from plans_visible where id = ?", legacyId);
    check("plans_visible 投影分支读到 content_edits 覆盖后的标题与包列表",
      legacyVisible?.title === "snapshot upd"
        && legacyVisible?.packages_json === '["com.new.pkg"]',
      JSON.stringify(legacyVisible));
    check("更新投影老方案不丢票数 / 评论 / 归属",
      Number(legacyVisible?.votes) === 7 && Number(legacyVisible?.comments) === 3
        && String(legacyVisible?.owner) === String(userId),
      JSON.stringify(legacyVisible));
    const legacyLocal = db.rawOne("select id from plans where id = ?", legacyId);
    check("更新投影老方案不把它搬进本机 plans 表", legacyLocal === null || legacyLocal === undefined,
      JSON.stringify(legacyLocal));

    // 0076：market_name 为空时按 model 回退 device_names（本机分支 + 投影分支都验）。
    db.exec(`INSERT INTO plans
        (id, brand, model, market_name, codename, rom, rom_version, rom_build, sdk, title, note,
         packages_json, reboot_verified, rebooted_at, reporter, owner, is_test, proof_level,
         submit_ip, created_at, updated_at)
        VALUES ('880002', 'samsung', 'SM-F7660', '', 'b7s', 'oneui', 16, '', 36, 'flip7', '',
         '[]', 1, '2026-12-16T00:00:00.000000Z', '${userId}', '${userId}', 0, 'self-reported', '',
         '2026-12-16T00:00:00.000000Z', '2026-12-16T00:00:00.000000Z')`);
    const namedLocal = db.rawOne("SELECT market_name FROM plans_visible WHERE id = '880002'");
    check("plans_visible 本机分支空 market_name 回退 device_names", namedLocal?.market_name === "Galaxy Z Flip7",
      JSON.stringify(namedLocal));
    db.exec(`INSERT INTO plans_snapshot
        (id, source_id_order, title, note, brand, model, codename, rom, rom_version, rom_build,
         sdk, market_name, packages_json, owner, owner_name, created_at, rebooted_at, is_test,
         votes, comments, snapshot_generation)
        VALUES ('880003', '${"8".repeat(122)}880003', 'snapshot motorola', '', 'Motorola', 'XT2241-1',
         'eqs', 'stock', 15, '', 35, '', '[]', '${userId}', '', '2026-12-16T00:00:00.000000Z',
         '2026-12-16T00:00:00.000000Z', 0, 0, 0, 'fixture')`);
    const namedSnapshot = db.rawOne("SELECT market_name FROM plans_visible WHERE id = '880003'");
    check("plans_visible 投影分支空 market_name 回退 device_names", namedSnapshot?.market_name === "moto X30 Pro",
      JSON.stringify(namedSnapshot));
  }

  // ---------- 账号资料（0017） ----------
  const login = await send(env, "/api/v1/user-login", { method: "POST", token: TOKEN, body: { p_model: "ProbePhone", p_codename: "probe" } });
  check("user-login 回裸身份号", login.status === 200 && typeof login.json === "number", `id=${login.json}`);
  const profileRow = db.rawOne("select model, codename from identity_profile where user_id = ?", userId);
  check("user-login 把机型写进 identity_profile", profileRow?.model === "ProbePhone", JSON.stringify(profileRow));

  const rename = await send(env, "/api/v1/profile-name", { method: "POST", token: TOKEN, body: { p_name: "探针名字" } });
  check("profile-name 回 {id,name}", rename.status === 200 && rename.json?.name === "探针名字", JSON.stringify(rename.json));
  const renamed = db.rawOne("select display_name from identity_principal where user_id = ?", userId);
  check("改名落到 identity_principal.display_name", renamed?.display_name === "探针名字");

  const banGet = await send(env, "/api/v1/ban-status", { token: TOKEN });
  check("ban-status（GET+头）答 banned:false", banGet.status === 200 && banGet.json?.banned === false);
  const banPost = await send(env, "/api/v1/ban-status", { method: "POST", body: { p_token: TOKEN } });
  check("ban-status（POST+body，客户端现有形状）也答 200", banPost.status === 200 && banPost.json?.banned === false, `status=${banPost.status}`);
  check("ban-status 不回显凭据", !JSON.stringify(banPost.json ?? {}).includes(TOKEN));

  // ---------- 机场域（0016） ----------
  const entry = await send(env, "/api/v1/airport-entries", { method: "POST", token: TOKEN, body: { p_name: "probe airport", p_url: "https://probe.example", p_kind: "vpn", p_summary: "探针机场" } });
  const entryId = entry.json?.id ?? null;
  check("airport-entries.add 落库", entry.status === 200 && entryId !== null, `id=${entryId}`);
  if (entryId !== null) {
    const entryVisible = db.rawAll("select id from airport_entries_visible where id = ?", String(entryId));
    check("airport_entries_visible 能查到刚加的机场", entryVisible.length === 1);
    const vote = await send(env, "/api/v1/airport-votes", { method: "POST", token: TOKEN, body: { p_id: entryId, p_agree: true } });
    check("airport-votes 落库", vote.status === 200 && Number(vote.json?.agrees) >= 1, JSON.stringify(vote.json));
    const rate = await send(env, "/api/v1/airport-ratings", { method: "POST", token: TOKEN, body: { p_id: entryId, p_stars: 4 } });
    check("airport-ratings 落库", rate.status === 200 && Number(rate.json?.stars) > 0, JSON.stringify(rate.json));
    const sub = await send(env, "/api/v1/airport-subscriptions", { method: "POST", token: TOKEN, body: { p_id: entryId } });
    check("airport-subscriptions 答 unlocked 字段", sub.status === 200 && typeof sub.json?.unlocked === "boolean", JSON.stringify(sub.json));
    const comment = await send(env, "/api/v1/airport-comments", { method: "POST", token: TOKEN, body: { p_target: String(entryId), p_body: "探针机场评论", p_model: "ProbePhone", p_system: "ProbeOS" } });
    check("airport-comments 落库（复用 comments 表）", comment.status === 200 && typeof comment.json === "number", `id=${comment.json}`);
  }
  const crowd = await send(env, "/api/v1/crowd-airports", { method: "POST", token: TOKEN, body: { p_name: "probe crowd", p_target: 5, p_period: "month", p_total: 30 } });
  const crowdId = crowd.json?.id ?? null;
  check("crowd-airports.add 落库", crowd.status === 200 && crowdId !== null, `id=${crowdId}`);
  if (crowdId !== null) {
    const crowdVisible = db.rawAll("select id from crowd_airports_visible where id = ?", String(crowdId));
    check("crowd_airports_visible 能查到刚发的众筹", crowdVisible.length === 1);
    const pledge = await send(env, "/api/v1/crowd-airport-pledges", { method: "POST", token: TOKEN, body: { p_id: crowdId } });
    check("crowd-airport-pledges 落库", pledge.status === 200 && pledge.json?.pledged === true, JSON.stringify(pledge.json));
  }
  // ---------- 0044：机场旧逐人行的基线抵扣（真 SQLite 视图） ----------
  {
    const stamp = "2026-12-16T00:00:00.000000Z";
    const order = "9".repeat(128);
    db.rawAll(
      `INSERT INTO airport_entries_snapshot
         (id, source_id_order, name, url, summary, kind, author, author_id, created_at, approved,
          agrees, disagrees, stars, rating_count, detail_json, snapshot_generation)
       VALUES ('99001', ?, 'probe baseline airport', '', '', 'airport', 'probe', '70001', ?, 0,
               2, 1, 4, 2, '{}', 'probe')`, order, stamp,
    );
    db.rawAll(
      `INSERT INTO airport_votes (entry_id, voter, agree, created_at, baseline_agree)
       VALUES ('99001', '70001', 1, ?, 1)`, stamp,
    );
    db.rawAll(
      `INSERT INTO airport_ratings (entry_id, voter, stars, created_at, baseline_stars)
       VALUES ('99001', '70001', 4, ?, 4)`, stamp,
    );
    const same = db.rawOne("select agrees, disagrees, rating_count, stars from airport_entries_visible where id = '99001'");
    check("0044：导入基线行不改视图票数 / 星数（不重复计）",
      Number(same?.agrees) === 2 && Number(same?.disagrees) === 1
        && Number(same?.rating_count) === 2 && Number(same?.stars) === 4,
      JSON.stringify(same));

    db.rawAll("update airport_votes set agree = 0 where entry_id = '99001' and voter = '70001'");
    db.rawAll("update airport_ratings set stars = 5 where entry_id = '99001' and voter = '70001'");
    const changed = db.rawOne("select agrees, disagrees, rating_count, stars from airport_entries_visible where id = '99001'");
    check("0044：基线用户改票 / 改分只产生差值（1v1 → 2v2，4 星均分 → 4.5）",
      Number(changed?.agrees) === 1 && Number(changed?.disagrees) === 2
        && Number(changed?.rating_count) === 2 && Number(changed?.stars) === 4.5,
      JSON.stringify(changed));

    db.rawAll(
      `INSERT INTO airport_votes (entry_id, voter, agree, created_at, baseline_agree)
       VALUES ('99001', '70002', 1, ?, NULL)`, stamp,
    );
    db.rawAll(
      `INSERT INTO airport_ratings (entry_id, voter, stars, created_at, baseline_stars)
       VALUES ('99001', '70002', 1, ?, NULL)`, stamp,
    );
    const fresh = db.rawOne("select agrees, disagrees, rating_count, stars from airport_entries_visible where id = '99001'");
    check("0044：非基线新行照常计入（3 人 3.33 星）",
      Number(fresh?.agrees) === 2 && Number(fresh?.disagrees) === 2
        && Number(fresh?.rating_count) === 3 && Number(fresh?.stars) === 3.33,
      JSON.stringify(fresh));

    const seenOld = db.rawOne(
      `select (select count(*) from airport_votes where entry_id = '99001' and voter = '70001') as voted,
              (select count(*) from airport_ratings where entry_id = '99001' and voter = '70001') as rated`,
    );
    check("0044：SUBSCRIPTION_SEEN_SQL 只看 local 表，导入后的老用户能命中",
      Number(seenOld?.voted) === 1 && Number(seenOld?.rated) === 1, JSON.stringify(seenOld));

    db.rawAll(
      `INSERT INTO crowd_airports_snapshot
         (id, source_id_order, name, url, summary, share, author, author_id, target, status,
          created_at, updated_at, period, total_price, details, group_id, joined, snapshot_generation)
       VALUES ('99002', ?, 'probe baseline crowd', '', '', '', 'probe', '70001', 9, 'open',
               ?, ?, '', NULL, '', NULL, 8, 'probe')`, order, stamp, stamp,
    );
    db.rawAll(
      "INSERT INTO crowd_airport_pledges (crowd_id, owner, created_at, baseline_present) VALUES ('99002', '70001', ?, 1)",
      stamp,
    );
    const pledgeSame = db.rawOne("select joined, status from crowd_airports_visible where id = '99002'");
    check("0044：认筹基线行不重复计（joined 8 / open）",
      Number(pledgeSame?.joined) === 8 && pledgeSame?.status === "open", JSON.stringify(pledgeSame));
    db.rawAll(
      "INSERT INTO crowd_airport_pledges (crowd_id, owner, created_at, baseline_present) VALUES ('99002', '70002', ?, 0)",
      stamp,
    );
    const pledgeFresh = db.rawOne("select joined, status from crowd_airports_visible where id = '99002'");
    check("0044：新认筹是第 9 人并推成 funded（9 / funded）",
      Number(pledgeFresh?.joined) === 9 && pledgeFresh?.status === "funded", JSON.stringify(pledgeFresh));
  }
  // ---------- 称号（0019）与通知（0018） ----------
  const titles = await send(env, `/api/v1/titles?owner=${encodeURIComponent(userId)}`, { token: TOKEN });
  const expectedTitleKeys = [
    "sponsor", "founder", "author", "reviewer_10", "reviewer_50", "reviewer_200", "staff",
    "promotion_ambassador_l1", "promotion_ambassador_l2", "promotion_ambassador_l3",
  ];
  const titleKeys = Array.isArray(titles.json?.items) ? titles.json.items.map((item) => item.key) : [];
  check("titles 返回完整的 10 项称号目录", titles.status === 200
    && titleKeys.length === expectedTitleKeys.length
    && new Set(titleKeys).size === expectedTitleKeys.length
    && expectedTitleKeys.every((key) => titleKeys.includes(key)),
    `owner=${titles.json?.owner} keys=${JSON.stringify(titleKeys)}`);
  const compact = await send(env, `/api/v1/titles?owner=${encodeURIComponent(userId)}&shape=compact`, { token: TOKEN });
  check("titles?shape=compact 返回裸数组", compact.status === 200 && Array.isArray(compact.json), `len=${Array.isArray(compact.json) ? compact.json.length : "-"}`);
  const progress = await send(env, "/api/v1/title-progress", { token: TOKEN });
  check("title-progress 返回进度对象", progress.status === 200 && typeof progress.json === "object" && progress.json !== null && "comments" in progress.json,
    JSON.stringify(progress.json ?? {}).slice(0, 80));

  const inbox = await send(env, "/api/v1/inbox", { token: TOKEN });
  check("inbox 返回裸数组", inbox.status === 200 && Array.isArray(inbox.json), `len=${Array.isArray(inbox.json) ? inbox.json.length : "-"}`);
  const inboxAnon = await send(env, "/api/v1/inbox");
  check("inbox 无 token → 401", inboxAnon.status === 401, `status=${inboxAnon.status}`);
  const summary = await send(env, "/api/v1/inbox-summary", { token: TOKEN });
  check("inbox-summary 返回含 total 的对象", summary.status === 200 && summary.json !== null && "total" in summary.json);
  // 水位必须是 27 位规范串（六位小数 + Z），与 0007 那套时间列同一口径 ——
  // 传 `new Date().toISOString()`（24 位）会被正确拒成 400，别把校验当成 bug。
  const iso = new Date().toISOString();
  const seenStamp = `${iso.slice(0, 19)}${iso.slice(19, 23)}000Z`;
  const seen = await send(env, "/api/v1/inbox-seen", { method: "POST", token: TOKEN, body: { seenAt: seenStamp } });
  check("inbox-seen 写水位", seen.status === 200 && seen.json?.ok === true, JSON.stringify(seen.json ?? {}).slice(0, 60));
  const seenRow = db.rawOne("select seen_at from inbox_seen where user_id = ?", userId);
  check("inbox_seen 落库", typeof seenRow?.seen_at === "string" && seenRow.seen_at.length === 27);
  // ---------- 兑换中心（0020） ----------
  const account0 = await send(env, "/api/v1/points-account", { method: "POST", token: TOKEN, body: {} });
  check("points-account 初始余额 0", account0.status === 200 && Number(account0.json?.balance) === 0, `balance=${account0.json?.balance}`);

  const checkIn = await send(env, "/api/v1/points-check-in", { method: "POST", token: TOKEN, body: {} });
  check("签到 +10", checkIn.status === 200 && Number(checkIn.json?.balance) === 10 && checkIn.json?.checked_in_today === true,
    `balance=${checkIn.json?.balance} awarded=${checkIn.json?.awarded}`);
  const checkInAgain = await send(env, "/api/v1/points-check-in", { method: "POST", token: TOKEN, body: {} });
  check("同一天再签不重复加分", Number(checkInAgain.json?.balance) === 10, `balance=${checkInAgain.json?.balance} already=${checkInAgain.json?.already}`);

  const publish = await send(env, "/api/v1/point-offers/publish", {
    method: "POST", token: TOKEN,
    body: { p_title: "probe offer", p_detail: "探针商品", p_price: 5, p_codes: "PROBE-CODE-1", p_kind: "other" },
  });
  const offerId = publish.json?.id ?? null;
  check("发布兑换码", publish.status === 200 && offerId !== null, `id=${offerId} codes=${publish.json?.codes}`);

  const shelf = await send(env, "/api/v1/point-offers", { method: "POST", token: TOKEN, body: {} });
  check("货架能查到刚上架的", Array.isArray(shelf.json?.offers) && shelf.json.offers.some((o) => String(o.id) === String(offerId)),
    `offers=${shelf.json?.offers?.length}`);

  if (offerId !== null) {
    // 买家必须是**另一个人**：原文第三条拒绝理由就是「自己挂的」，同一个人既发布又兑换是设计上的拒绝，
    // 不是 bug（第一版探针就栽在这，看到 ok:false 先怀疑代码，其实规则是对的）。
    const buyerToken = `${TOKEN}-buyer`;
    const buyerBind = await send(env, "/api/v1/identity-bind", { method: "POST", body: { token: buyerToken, deviceKey: `${DEVICE}-buyer` } });
    const buyerId = buyerBind.json?.userId ?? null;
    check("买家建号成功（另一个人）", Boolean(buyerId) && buyerId !== userId, `buyer=${buyerId}`);
    // 买家先签到拿 10 分，才有钱兑换 5 分的商品。
    const buyerCheckIn = await send(env, "/api/v1/points-check-in", { method: "POST", token: buyerToken, body: {} });
    check("买家签到拿到 10 分", Number(buyerCheckIn.json?.balance) === 10, `balance=${buyerCheckIn.json?.balance}`);
    const redeem = await send(env, "/api/v1/point-offers/redeem", { method: "POST", token: buyerToken, body: { p_offer_id: offerId } });
    check("兑换成功并拿到码", redeem.status === 200 && redeem.json?.ok === true && redeem.json?.code === "PROBE-CODE-1",
      `ok=${redeem.json?.ok} code=${redeem.json?.code}`);
    check("兑换后余额扣到 5", Number(redeem.json?.balance) === 5, `balance=${redeem.json?.balance}`);
    const again = await send(env, "/api/v1/point-offers/redeem", { method: "POST", token: buyerToken, body: { p_offer_id: offerId } });
    check("码发完后不能再兑（余额不会变负）", again.json?.ok === false, `error=${again.json?.error}`);
    const mine = await send(env, "/api/v1/point-my-codes", { method: "POST", token: buyerToken, body: {} });
    check("我的码里有一条", Array.isArray(mine.json) && mine.json.length === 1, `len=${Array.isArray(mine.json) ? mine.json.length : "-"}`);
    const ledger = db.rawOne("select sum(delta) as total, count(*) as rows from points_ledger where user_id = ?", buyerId);
    check("买家账本自洽（10 签到 - 5 兑换 = 5）", Number(ledger?.total) === 5, `total=${ledger?.total} rows=${ledger?.rows}`);

    // 没有码池的商品（原函数 `point_offer_publish` / `has_pool = false` 那一支）：交付的是
    // `deliverable` 那一段话，一份库存换一份。真 SQLite 这一趟要证明三件事：`stock` / `deliverable`
    // 两列写得进去、兑换交出来的不是码、`OFFER_STOCK_RESTORE_SQL` 那类补偿语句语法是通的。
    const deliverPublish = await send(env, "/api/v1/point-offers/publish", {
      method: "POST", token: TOKEN,
      body: { p_title: "probe deliverable", p_detail: "", p_price: 5, p_stock: 2, p_kind: "other", p_deliverable: "PROBE-DELIVERABLE" },
    });
    const deliverId = deliverPublish.json?.id ?? null;
    check("上架交付式商品（p_stock / p_deliverable）",
      deliverPublish.status === 200 && Number(deliverPublish.json?.stock) === 2, `stock=${deliverPublish.json?.stock}`);
    const deliverRow = deliverId === null ? null : db.rawOne("select stock, deliverable from point_offers where id = ?", deliverId);
    check("交付内容与库存真的落库", deliverRow?.deliverable === "PROBE-DELIVERABLE" && Number(deliverRow?.stock) === 2,
      `deliverable=${deliverRow?.deliverable} stock=${deliverRow?.stock}`);
    if (deliverId !== null) {
      const deliverRedeem = await send(env, "/api/v1/point-offers/redeem", { method: "POST", token: buyerToken, body: { p_offer_id: deliverId } });
      check("兑换交付式商品：交出 deliverable（不是码）",
        deliverRedeem.status === 200 && deliverRedeem.json?.ok === true && deliverRedeem.json?.deliverable === "PROBE-DELIVERABLE",
        `ok=${deliverRedeem.json?.ok} deliverable=${deliverRedeem.json?.deliverable}`);
      const deliverAfter = db.rawOne("select stock, sold from point_offers where id = ?", deliverId);
      check("交付式商品兑换后库存减一", Number(deliverAfter?.stock) === 1 && Number(deliverAfter?.sold) === 1,
        `stock=${deliverAfter?.stock} sold=${deliverAfter?.sold}`);
      // 0055：`point-my-orders` 直接读 point_orders 订单快照表（不再从码池 / 账本投影）。
      // 真 SQLite 这一趟要证明：兑换确实写入订单行、旧键（code / taken_at）仍齐全、
      // 卖家事后改标题 / 价格 / 交付内容不会改掉历史订单。
      const buyerOrdersRaw = db.rawAll(
        "select * from point_orders where buyer = ? order by id", buyerId,
      );
      check("兑换写入 point_orders：两笔 completed 订单，快照字段齐全",
        buyerOrdersRaw.length === 2
          && buyerOrdersRaw.every((row) => row.status === "completed" && row.source === "edge"
            && row.buyer === buyerId && row.seller_id === userId
            && row.title.length > 0 && Number(row.price) === 5
            && typeof row.source_key === "string" && row.source_key.length > 0
            && typeof row.created_at === "string" && row.created_at.length === 27),
        `rows=${buyerOrdersRaw.length}`);

      const orders = await send(env, "/api/v1/point-my-orders", { method: "POST", token: buyerToken, body: {} });
      check("我的订单：订单表两笔都在，旧键 code/taken_at 与新增 deliverable/created_at 同值",
        Array.isArray(orders.json) && orders.json.length === 2
          && orders.json.some((row) => row.code === "PROBE-CODE-1" && row.deliverable === "PROBE-CODE-1"
            && Number(row.price) === 5 && Number(row.id) > 0)
          && orders.json.some((row) => row.code === "PROBE-DELIVERABLE" && row.deliverable === "PROBE-DELIVERABLE"
            && Number(row.price) === 5 && Number(row.id) > 0)
          && orders.json.every((row) => row.taken_at === row.created_at
            && typeof row.taken_at === "string" && row.taken_at.length === 27
            && row.status === "completed" && row.seller_id === userId),
        `len=${Array.isArray(orders.json) ? orders.json.length : "-"} rows=${JSON.stringify(orders.json ?? []).slice(0, 200)}`);

      const manage = (id, action, fields = {}, token = TOKEN) => send(env, "/api/v1/point-offers/manage", {
        method: "POST", token, body: { p_offer_id: id, p_action: action, ...fields },
      });
      const edit = { p_title: "更新标题", p_detail: "更新说明", p_price: 12 };
      const stock = { p_stock: 3, p_expected_stock: 1 };
      const codes = { p_codes: ["PROBE-CODE-1", "PROBE-CODE-2", "PROBE-CODE-2"] };
      for (const [id, action, fields] of [
        [offerId, "edit", edit], [deliverId, "stock", stock], [offerId, "codes", codes],
        [offerId, "sales", {}], [offerId, "delete", {}],
      ]) {
        const denied = await manage(id, action, fields, buyerToken);
        check(`非发布者无权管理 ${action}`, denied.status === 404, `status=${denied.status}`);
      }
      const toggle = (active) => send(env, "/api/v1/point-offers/status", {
        method: "POST", token: TOKEN, body: { p_offer_id: offerId, p_active: active },
      });
      await toggle(false);
      const edited = await manage(offerId, "edit", edit);
      const appended = await manage(offerId, "codes", codes);
      const repeated = await manage(offerId, "codes", codes);
      check("追加兑换码略过已售、批内重复和重复请求", appended.json?.added === 1 && repeated.status === 409,
        `added=${appended.json?.added} retry=${repeated.status}`);
      const replenished = await manage(deliverId, "stock", stock);
      const stale = await manage(deliverId, "stock", stock);
      check("普通商品补库存，旧库存请求不得重复增加", replenished.json?.ok && stale.status === 409 &&
        db.rawOne("select stock from point_offers where id = ?", deliverId).stock === 4, `status=${stale.status}`);
      const sellerShelf = await send(env, "/api/v1/point-offers", { method: "POST", token: TOKEN, body: {} });
      const managed = sellerShelf.json?.my_offers?.find(o => o.id === offerId);
      check("下架仍可编辑补码，不自动上架且收益按成交价", edited.json?.ok && managed?.title === edit.p_title &&
        managed.detail === edit.p_detail && managed.price === 12 && managed.has_pool === true && managed.stock === 1 &&
        managed.earned === 5 && managed.active === false && !sellerShelf.json.offers.some(o => o.id === offerId),
        `edit=${edited.status} stock=${managed?.stock} earned=${managed?.earned}`);
      const sales = (await manage(offerId, "sales")).json;
      check("只返回该商品成交快照，不泄露买家和交付内容", sales?.ok && sales.id === offerId && sales.count === 1 &&
        sales.earned === 5 && sales.more === false && sales.sales.length === 1 && sales.sales[0].price === 5 &&
        Object.keys(sales.sales[0]).sort().join() === "created_at,id,price", `count=${sales?.count}`);
      await toggle(true);
      const legacyBuyer = await send(env, "/api/v1/point-offers/redeem", {
        method: "POST", token: buyerToken, body: { p_offer_id: offerId },
      });
      check("改价后旧客户端需升级确认价格", legacyBuyer.json?.ok === false && legacyBuyer.json.error.includes("升级"),
        `error=${legacyBuyer.json?.error}`);
      const deleted = await manage(offerId, "delete");
      const relist = await toggle(true);
      const afterDelete = await send(env, "/api/v1/point-offers", { method: "POST", token: TOKEN, body: {} });
      check("删除后不能重新上架，公共和卖家列表都移除", deleted.json?.ok && relist.status === 404 &&
        ![...afterDelete.json.offers, ...afterDelete.json.my_offers].some(o => o.id === offerId), `status=${deleted.status}`);

      // 卖家改标题 / 价格 / 交付内容 / 署名后，历史订单展示必须保持成交那一刻的快照。
      db.rawAll("update point_offers set title = ?, price = ?, deliverable = ?, seller = ?, detail = ?, kind = ? where id = ?",
        "改名后", 999, "改过的交付", "新署名", "改过的说明", "invite", offerId);
      db.rawAll("update point_offers set title = ?, price = ?, deliverable = ?, seller = ?, detail = ?, kind = ? where id = ?",
        "改名后2", 888, "改过的交付2", "新署名2", "改过的说明2", "invite", deliverId);
      const ordersAfterEdit = await send(env, "/api/v1/point-my-orders", { method: "POST", token: buyerToken, body: {} });
      check("卖家改价改名后历史订单仍是成交快照",
        Array.isArray(ordersAfterEdit.json) && ordersAfterEdit.json.length === 2
          && ordersAfterEdit.json.some((row) => row.code === "PROBE-CODE-1" && row.title === "probe offer"
            && Number(row.price) === 5 && row.detail === "探针商品" && row.kind === "other")
          && ordersAfterEdit.json.some((row) => row.code === "PROBE-DELIVERABLE" && row.title === "probe deliverable"
            && Number(row.price) === 5 && row.kind === "other"),
        JSON.stringify((ordersAfterEdit.json ?? []).map((row) => [row.title, row.price, row.kind])));

      // 导入幂等闸：同一 source + source_key 第二次 INSERT ... ON CONFLICT DO NOTHING 不多写行。
      const legacyInsertSql = `INSERT INTO point_orders (
          offer_id, title, detail, price, kind, seller, seller_id, buyer, deliverable,
          status, created_at, source, source_key, code_id, ledger_id
        ) VALUES (?, ?, '', ?, 'other', '', ?, ?, ?, 'completed', ?, 'legacy_supabase', ?, 0, 0)
        ON CONFLICT(source, source_key) DO NOTHING`;
      const firstLegacyInsert = db.db.prepare(legacyInsertSql).run(
        offerId, "旧订单快照", 5, userId, "777001", "旧交付", "2026-11-30T08:39:55.277452Z", "supabase:probe-1",
      );
      const secondLegacyInsert = db.db.prepare(legacyInsertSql).run(
        offerId, "旧订单快照", 5, userId, "777001", "旧交付", "2026-11-30T08:39:55.277452Z", "supabase:probe-1",
      );
      const legacyCount = db.rawOne("select count(*) as n from point_orders where source = 'legacy_supabase' and source_key = 'supabase:probe-1'");
      check("订单导入幂等：重复 source_key 只落一行",
        Number(firstLegacyInsert.changes) === 1 && Number(secondLegacyInsert.changes) === 0
          && Number(legacyCount?.n) === 1,
        `changes=${Number(firstLegacyInsert.changes)}/${Number(secondLegacyInsert.changes)} rows=${Number(legacyCount?.n)}`);

      // 销售明细：独立商品，连同模拟订单和请求限速计数一起回滚，避免影响后续兑换探针。
      db.exec("SAVEPOINT seller_sales");
      try {
        const fresh = await send(env, "/api/v1/point-offers/publish", {
          method: "POST", token: TOKEN,
          body: { p_title: "probe sales", p_price: 99, p_stock: 1, p_kind: "other", p_deliverable: "probe" },
        });
        const id = fresh.json?.id;
        check("销售明细：上架独立商品", fresh.status === 200 && id != null, `status=${fresh.status}`);
        if (id != null) {
          // 走客户端实际使用的 Pages 文件入口，不能只覆盖 Worker 的前缀分发。
          const { onRequest } = await import("../../edge-pages/functions/api/v1/point-offers/manage.js");
          const readSales = async (before) => {
            const request = jsonRequest("/api/v1/point-offers/manage", {
              method: "POST", token: TOKEN, body: { p_offer_id: id, p_action: "sales", p_before: before },
            });
            const response = await onRequest({ request, env });
            return { status: response.status, json: await response.json() };
          };
          const empty = await readSales();
          check("销售明细：首次无订单返回空列表和零总计", empty.status === 200 && empty.json?.ok &&
            empty.json.id === id && Array.isArray(empty.json.sales) && empty.json.sales.length === 0 &&
            empty.json.count === 0 && empty.json.earned === 0 && empty.json.more === false,
            `status=${empty.status} count=${empty.json?.count} earned=${empty.json?.earned}`);

          const insert = db.db.prepare(legacyInsertSql);
          const expected = [];
          const stamp = "2026-11-30T08:39:55.277452Z";
          for (let i = 0; i < 51; i++) {
            const price = i % 2 === 0 ? 5 : 12;
            const row = insert.run(id, "旧售价", price, userId, buyerId, "旧交付", stamp, `probe:sales:${i}`);
            expected.unshift({ id: Number(row.lastInsertRowid), price });
          }
          const first = await readSales();
          const cursor = first.json?.sales?.at(-1)?.id;
          const matches = ({ status, json }, rows, more) => status === 200 && json?.ok && json.id === id &&
            json.count === 51 && json.earned === 26 * 5 + 25 * 12 && json.more === more && Array.isArray(json.sales) &&
            json.sales.length === rows.length && json.sales.every((sale, i) =>
              sale.id === rows[i].id && sale.price === rows[i].price && sale.created_at === stamp);
          const summary = ({ status, json }) =>
            `status=${status} rows=${json?.sales?.length} count=${json?.count} earned=${json?.earned} more=${json?.more}`;
          check("销售明细：按 ID 倒序取最新 50 笔，成交价总计含下一页", matches(first, expected.slice(0, 50), true), summary(first));
          const next = await readSales(cursor);
          check("销售明细：以末笔 ID 翻页无重漏，历史价格与总计不变", matches(next, expected.slice(50), false), summary(next));
        }
      } finally {
        db.exec("ROLLBACK TO seller_sales; RELEASE seller_sales");
      }

      // 积分明细（`/api/v1/point-ledger`）：买家一共三笔 —— 签到 +10、兑换码 -5、兑换交付内容 -5。
      const ledger = await send(env, "/api/v1/point-ledger", { method: "POST", token: buyerToken, body: {} });
      check("积分明细：只出买家的流水，最近的在前（三笔）",
        Array.isArray(ledger.json) && ledger.json.length === 3
          && Number(ledger.json[0].delta) === -5 && Number(ledger.json[2].delta) === 10,
        `len=${Array.isArray(ledger.json) ? ledger.json.length : "-"} deltas=${JSON.stringify((ledger.json ?? []).map((row) => row.delta))}`);
      check("积分明细：五栏齐全、不带 user_id",
        Array.isArray(ledger.json) && ledger.json.every((row) => "id" in row && "delta" in row && "reason" in row
          && "ref" in row && "created_at" in row && !("user_id" in row))
          && Array.isArray(ledger.json) && /^\d{4}-\d{2}-\d{2}T/.test(String(ledger.json[0]?.created_at ?? "")),
        JSON.stringify(ledger.json?.[0] ?? null).slice(0, 120));
      const ledgerAnon = await send(env, "/api/v1/point-ledger", { method: "POST", body: {} });
      check("积分明细：无 token → 401（账本行不去猜）", ledgerAnon.status === 401, `status=${ledgerAnon.status}`);

      // 兑换失败补偿（真 SQLite）：卖家入账被拒 → 退款 + 订单标 refunded + 码放回 + 库存 / sold 复原。
      // 用临时 TRIGGER 让 `sold` 流水写不进去，验证带 NOT EXISTS 闸的退款语句与补偿顺序在真引擎上成立。
      const failOffer = await send(env, "/api/v1/point-offers/publish", {
        method: "POST", token: TOKEN,
        body: { p_title: "probe fail offer", p_detail: "", p_price: 5, p_codes: "FAIL-CODE-1", p_kind: "other" },
      });
      const failOfferId = failOffer.json?.id ?? null;
      if (failOfferId !== null) {
        db.rawAll(
          "INSERT INTO points_ledger (user_id, delta, reason, ref, created_at) VALUES (?, 20, 'grant', 'probe:fail-buyer', ?)",
          buyerId, "2026-12-16T00:00:00.000000Z",
        );
        db.exec("CREATE TRIGGER probe_reject_sold BEFORE INSERT ON points_ledger WHEN NEW.reason = 'sold' BEGIN SELECT RAISE(ABORT, 'probe sold failure'); END");
        const beforeFailBalance = db.rawOne("select coalesce(sum(delta), 0) as balance from points_ledger where user_id = ?", buyerId);
        const failedRedeem = await send(env, "/api/v1/point-offers/redeem", { method: "POST", token: buyerToken, body: { p_offer_id: failOfferId } });
        db.exec("DROP TRIGGER probe_reject_sold");
        const afterFailBalance = db.rawOne("select coalesce(sum(delta), 0) as balance from points_ledger where user_id = ?", buyerId);
        const failedOrder = db.rawOne("select status, source_key from point_orders where offer_id = ?", failOfferId);
        const failedOfferRow = db.rawOne("select stock, sold from point_offers where id = ?", failOfferId);
        const failedCodeRow = db.rawOne("select claimed_by, claimed_at from point_offer_codes where offer_id = ?", failOfferId);
        const failedRefunds = db.rawOne(
          "select count(*) as n from points_ledger where reason = 'refund' and ref = ?",
          failedOrder?.source_key ?? "",
        );
        check("兑换失败补偿：卖家入账被拒 → 503 且买家余额复原",
          failedRedeem.status === 503 && Number(beforeFailBalance?.balance) === Number(afterFailBalance?.balance),
          `status=${failedRedeem.status} before=${beforeFailBalance?.balance} after=${afterFailBalance?.balance}`);
        check("兑换失败补偿：订单标 refunded、退款流水一行、码放回、库存与 sold 复原",
          failedOrder?.status === "refunded" && Number(failedRefunds?.n) === 1
            && failedCodeRow?.claimed_by === null && failedCodeRow?.claimed_at === null
            && Number(failedOfferRow?.stock) === 1 && Number(failedOfferRow?.sold) === 0,
          JSON.stringify({
            order: failedOrder ?? null, refunds: failedRefunds?.n,
            code: failedCodeRow ?? null, offer: failedOfferRow ?? null,
          }));
      }
    }
  }
  // ---------- 提交口（0023）：提交 → 读回 → 投票 ----------
  const recAdd = await send(env, "/api/v1/recommendations", {
    method: "POST", token: TOKEN,
    body: { p_name: "probe app", p_url: "https://github.com/probe/probe", p_summary: "探针推荐", p_category: "tools" },
  });
  const recId = recAdd.json?.id ?? null;
  check("recommendations.add 落库", recAdd.status === 200 && recId !== null, `id=${recId}`);
  if (recId !== null) {
    // 直接查并集视图，而不是走 HTTP 读：HTTP 读要先过 `snapshot_metadata` 的 ready 校验，
    // 而这个脚本不种投影数据（种了反而掩盖"视图本身对不对"这件事）。
    const recVisible = db.rawAll("select id from recommendations_visible where id = ?", String(recId));
    check("刚提交的推荐条目立刻出现在并集视图里", recVisible.length === 1, `rows=${recVisible.length}`);

    // 这一条盯的是一个真洞：`writeRecommendVote` 原来只查投影，本机刚提交的条目投不了票。
    const recVote = await send(env, "/api/v1/recommendations/vote", { method: "POST", token: TOKEN, body: { p_id: recId, p_agree: true } });
    check("给刚提交的条目投票（原先回 null）", recVote.status === 200 && recVote.json !== null && Number(recVote.json?.agrees) >= 1,
      JSON.stringify(recVote.json ?? null).slice(0, 60));
  }

  const fixAdd = await send(env, "/api/v1/description-fixes", {
    method: "POST", token: TOKEN,
    body: { p_pkg: "probe.pkg", p_body: "探针描述修正正文", p_note: "探针备注" },
  });
  const fixId = fixAdd.json?.id ?? null;
  check("description-fixes.add 落库", fixAdd.status === 200 && fixId !== null, `id=${fixId}`);
  if (fixId !== null) {
    const fixVote = await send(env, "/api/v1/description-fixes/vote", { method: "POST", token: TOKEN, body: { p_id: fixId, p_agree: true } });
    check("给刚提交的修正投票（原先回 null）", fixVote.status === 200 && fixVote.json !== null && Number(fixVote.json?.agrees) >= 1,
      JSON.stringify(fixVote.json ?? null).slice(0, 60));

    const fixWithdraw = await send(env, "/api/v1/description-fix-deletes", {
      method: "POST", token: TOKEN, body: { p_id: fixId },
    });
    check("description-fix-deletes 撤回自己的修正",
      fixWithdraw.status === 200 && fixWithdraw.json?.ok === true,
      JSON.stringify(fixWithdraw.json ?? null).slice(0, 80));
    const fixGone = db.rawAll("select id from description_fixes_visible where id = ?", String(fixId));
    const fixVotesLeft = db.rawOne("select count(*) as n from description_fix_votes where fix_id = ?", String(fixId));
    check("撤回后修正与票都读不回",
      fixGone.length === 0 && Number(fixVotesLeft?.n) === 0,
      `rows=${fixGone.length} votes=${fixVotesLeft?.n}`);
  }

  // ---------- 资料与关注（0024） ----------
  const profile = await send(env, "/api/v1/profile", { token: TOKEN });
  check("profile 返回本人资料", profile.status === 200 && String(profile.json?.id) === String(userId), `name=${profile.json?.name}`);
  check("profile 不泄露凭据", !JSON.stringify(profile.json ?? {}).includes(TOKEN));
  const avatar = await send(env, "/api/v1/profile-avatar", { method: "POST", token: TOKEN, body: {} });
  check("profile-avatar 回裸布尔", avatar.status === 200 && avatar.json === true, `body=${JSON.stringify(avatar.json)}`);
  const bio = await send(env, "/api/v1/profile-bio", { method: "POST", token: TOKEN, body: { p_bio: "探针签名" } });
  check("profile-bio 回裸布尔", bio.status === 200 && bio.json === true, `body=${JSON.stringify(bio.json)}`);
  const other = await send(env, `/api/v1/user-profile?owner=${encodeURIComponent(userId)}`, { token: TOKEN });
  check("user-profile 带签名与头像标志", other.status === 200 && other.json?.bio === "探针签名" && other.json?.has_avatar === true,
    `bio=${other.json?.bio} avatar=${other.json?.has_avatar}`);

  // 关注需要第二个身份（关注自己会被拒，照原文）。
  const peerToken = `${TOKEN}-peer`;
  const peerBind = await send(env, "/api/v1/identity-bind", { method: "POST", body: { token: peerToken, deviceKey: `${DEVICE}-peer` } });
  const peerId = peerBind.json?.userId ?? null;
  check("关注对象建号成功", Boolean(peerId) && peerId !== userId, `peer=${peerId}`);
  const follow = await send(env, "/api/v1/follow", { method: "POST", token: TOKEN, body: { p_target: peerId, p_follow: true } });
  check("follow 落库并回计数", follow.status === 200 && follow.json?.following === true, JSON.stringify(follow.json ?? null).slice(0, 60));
  const followers = await send(env, `/api/v1/followers?owner=${encodeURIComponent(peerId)}`, { token: TOKEN });
  check("followers 能查到刚关注的人", Array.isArray(followers.json) && followers.json.some((row) => String(row.owner) === String(userId)),
    `len=${Array.isArray(followers.json) ? followers.json.length : "-"}`);
  // ---------- 自己的内容（0025）：点赞 / 改 / 删 ----------
  if (postId !== null) {
    await verifyCommentBoosts(env, String(postId), String(userId), peerToken, String(peerId));
    const like = await send(env, "/api/v1/post-likes", { method: "POST", token: TOKEN, body: { p_post_id: postId, p_like: true } });
    check("post-likes 点赞落库", like.status === 200 && like.json?.mine_like === true, JSON.stringify(like.json ?? null).slice(0, 60));
    const likeAgain = await send(env, "/api/v1/post-likes", { method: "POST", token: TOKEN, body: { p_post_id: postId, p_like: true } });
    check("重复点赞幂等（票数不翻倍）", Number(likeAgain.json?.likes) === Number(like.json?.likes), `likes=${likeAgain.json?.likes}`);
    const unlike = await send(env, "/api/v1/post-likes", { method: "POST", token: TOKEN, body: { p_post_id: postId, p_like: false } });
    check("取消点赞", unlike.json?.mine_like === false, `likes=${unlike.json?.likes}`);

    const edited = await send(env, "/api/v1/posts", {
      method: "POST", token: TOKEN,
      body: { p_id: postId, p_title: "probe title v2", p_body: "改过的正文".repeat(20), p_category: "闲聊" },
    });
    check("改自己的帖", edited.status === 200 && edited.json?.ok === true, JSON.stringify(edited.json ?? null).slice(0, 60));
    const editedRow = db.rawOne("select title from posts_visible where id = ?", String(postId));
    check("改完能读回新标题", editedRow?.title === "probe title v2", `title=${editedRow?.title}`);

    const deleted = await send(env, "/api/v1/post-deletes", { method: "POST", token: TOKEN, body: { p_id: postId } });
    check("删自己的帖", deleted.status === 200 && deleted.json?.ok === true, JSON.stringify(deleted.json ?? null).slice(0, 60));
    const afterDelete = db.rawAll("select id from posts_visible where id = ?", String(postId));
    check("删完读不回（视图里消失）", afterDelete.length === 0, `rows=${afterDelete.length}`);
    check("删帖清理历史楼层气泡", !db.rawOne("SELECT id FROM post_comment_boosts WHERE post_id = ?", String(postId)));
  }

  // 方案备注与删除：找一条我自己名下的方案（方案改/删都只认 owner）。
  const myPlan = db.rawOne("select id from plans_visible where owner = ? limit 1", userId);
  if (myPlan?.id) {
    const note = await send(env, "/api/v1/plan-note", { method: "POST", token: TOKEN, body: { p_id: myPlan.id, p_note: "探针备注" } });
    check("plan-note 回裸布尔", note.status === 200 && note.json === true, `body=${JSON.stringify(note.json)}`);
    const planDel = await send(env, "/api/v1/plan-deletes", { method: "POST", token: TOKEN, body: { p_id: myPlan.id } });
    check("删自己的方案", planDel.status === 200 && planDel.json === true, `body=${JSON.stringify(planDel.json)}`);
    const planGone = db.rawAll("select id from plans_visible where id = ?", String(myPlan.id));
    check("删完方案读不回", planGone.length === 0, `rows=${planGone.length}`);
  }

  // ---------- 恢复码（0026）：只存指纹 ----------
  const CODE = "probe-recovery-code-123456";
  const codeSet = await send(env, "/api/v1/identity-code", { method: "POST", token: TOKEN, body: { p_code: CODE, p_device_key: DEVICE } });
  check("设恢复码回身份号", codeSet.status === 200 && String(codeSet.json?.id) === String(userId), `id=${codeSet.json?.id}`);
  check("设码后 has_password 变真", codeSet.json?.has_password === true);
  check("设码的响应不回显恢复码", !codeSet.text.includes(CODE));
  const stored = db.rawOne("select code_fingerprint from identity_recovery_code where user_id = ?", userId);
  check("库里存的是 64 位指纹", typeof stored?.code_fingerprint === "string" && /^[0-9a-f]{64}$/.test(stored.code_fingerprint));
  const anyPlain = db.rawAll("select code_fingerprint from identity_recovery_code where code_fingerprint like ?", `%${CODE}%`);
  check("库里查不到明文恢复码", anyPlain.length === 0);

  // 换一台设备用码找回：必须回到同一个号。
  const recovered = await send(env, "/api/v1/identity-code/recover", { method: "POST", body: { p_code: CODE, p_device_key: `${DEVICE}-new` } });
  check("用恢复码找回同一个号", recovered.status === 200 && String(recovered.json?.id) === String(userId), `id=${recovered.json?.id}`);
  const wrong = await send(env, "/api/v1/identity-code/recover", { method: "POST", body: { p_code: "definitely-wrong-code" } });
  check("错误恢复码被拒", wrong.status === 404 || wrong.status === 429, `status=${wrong.status}`);
  // ---------- 诊断遥测（0027）：全部匿名 ----------
  const crash = await send(env, "/api/v1/crash-reports", {
    method: "POST",
    body: { payload: JSON.stringify({ v: 1, signature: "probe-sig-" + "x".repeat(40), stack: "at probe", os: "android", model: "Probe", codename: "probe", cantaVersion: "0.0.0", crashedAt: "2026-12-16T00:00:00Z" }) },
  });
  check("crash-reports 落库", crash.status === 200 && crash.json?.ok === true, JSON.stringify(crash.json ?? null).slice(0, 60));
  const tweak = await send(env, "/api/v1/tweak-reports", {
    method: "POST",
    body: { payload: JSON.stringify({ v: 1, stage: "run", outcome: "failed", code: "PROBE", tweak: "probe", level: "root", diagnostics: "probe", output: "probe", cantaVersion: "0.0.0", model: "Probe", codename: "probe" }) },
  });
  check("tweak-reports 落库", tweak.status === 200 && tweak.json?.ok === true, JSON.stringify(tweak.json ?? null).slice(0, 60));
  const opFail = await send(env, "/api/v1/operation-failures", {
    method: "POST",
    body: { payload: JSON.stringify({ v: 1, kind: "uninstall", pkg: "probe.pkg", message: "探针失败", reason: "probe", advice: "probe", appVersion: "0.0.0", cantaVersion: "0.0.0", model: "Probe", codename: "probe", privilege: "shizuku" }) },
  });
  check("operation-failures 落库", opFail.status === 200 && opFail.json?.ok === true, JSON.stringify(opFail.json ?? null).slice(0, 60));

  // 挑战 + 事件：两步必须成对。PoW 由客户端算，这里故意不算，只为验证「挑战用一次就废」。
  const telemetryChallenge = await send(env, "/api/v1/telemetry-challenges", { method: "POST", body: {} });
  check("telemetry-challenges 发挑战", telemetryChallenge.status === 200 && typeof telemetryChallenge.json?.challenge === "string" && telemetryChallenge.json.challenge.length === 64,
    `challenge=${String(telemetryChallenge.json?.challenge ?? "").slice(0, 8)}…`);
  if (typeof telemetryChallenge.json?.challenge === "string") {
    const reused = await send(env, "/api/v1/telemetry-events", {
      method: "POST",
      body: { payload: JSON.stringify({ v: 1, events: [] }), challenge: telemetryChallenge.json.challenge, sig: telemetryChallenge.json.sig, x: 0 },
    });
    check("事件批次被拒时也不烧挑战（空 events）", reused.json?.ok === false, `reason=${reused.json?.reason}`);
  }
  check("遥测表里没有任何凭据列", db.rawAll("select name from pragma_table_info('crash_reports') where name in ('token','device_key','fingerprint','ip')").length === 0);
  // ---------- 卸载/冻结清单同步（0028） ----------
  const sync = await send(env, "/api/v1/deletion-sync", {
    method: "POST", token: TOKEN,
    body: { p_uninstall: ["probe.one", "probe.two", "probe.one"], p_frozen: ["probe.three"], p_is_public: true, p_model: "Probe", p_rom: "HyperOS" },
  });
  check("deletion-sync 回裸 true", sync.status === 200 && sync.json === true, `body=${JSON.stringify(sync.json)}`);
  const storedDeletion = db.rawOne("select uninstall_json, frozen_json, is_public from deletion_records where owner = ?", userId);
  check("名单去重后落库", storedDeletion?.uninstall_json === '["probe.one","probe.two"]', String(storedDeletion?.uninstall_json));
  const ownerMismatch = await send(env, "/api/v1/deletion-sync", { method: "POST", token: TOKEN, body: { p_owner: "999", p_uninstall: ["x"] } });
  check("owner 与身份不一致时回 false（不写别人的行）", ownerMismatch.json === false, `body=${JSON.stringify(ownerMismatch.json)}`);
  const got = await send(env, `/api/v1/deletion-get?owner=${encodeURIComponent(userId)}`);
  check("deletion-get 匿名能读公开的那份", Array.isArray(got.json) && got.json.length === 1 && got.json[0]?.is_public === true,
    `len=${Array.isArray(got.json) ? got.json.length : "-"}`);

  // 私密那份：匿名读不到，本人（带 token）读得到。这条是隐私口径的核心，必须钉在真引擎上。
  const privateSync = await send(env, "/api/v1/deletion-sync", {
    method: "POST", token: TOKEN,
    body: { p_uninstall: ["probe.private"], p_is_public: false },
  });
  check("私密名单也写进去了", privateSync.json === true);
  const anonymousRead = await send(env, `/api/v1/deletion-get?owner=${encodeURIComponent(userId)}`);
  check("匿名读私密名单 → 空数组（不是 500、也不是泄漏）",
    Array.isArray(anonymousRead.json) && anonymousRead.json.length === 0,
    `len=${Array.isArray(anonymousRead.json) ? anonymousRead.json.length : "-"}`);
  const ownerRead = await send(env, `/api/v1/deletion-get?owner=${encodeURIComponent(userId)}`, { token: TOKEN });
  check("本人带 token 读得到自己那份私密名单",
    Array.isArray(ownerRead.json) && ownerRead.json.length === 1 && ownerRead.json[0]?.is_public === false,
    `len=${Array.isArray(ownerRead.json) ? ownerRead.json.length : "-"}`);
  // ---------- 分享方案（0029） ----------
  const sharedAdd = await send(env, "/api/v1/shared-plans/add", {
    method: "POST", token: TOKEN,
    body: { p_title: "probe share", p_summary: "探针清单", p_apps: [{ package: "probe.one", name: "Probe One", icon: "" }, { package: "probe.two", name: "Probe Two", icon: "" }] },
  });
  const sharedId = sharedAdd.json?.id ?? null;
  check("shared-plans/add 落库", sharedAdd.status === 200 && sharedId !== null, `id=${sharedId}`);
  if (sharedId !== null) {
    const list = await send(env, "/api/v1/shared-plans", { method: "POST", token: TOKEN, body: {} });
    const mine = Array.isArray(list.json) ? list.json.find((row) => String(row.id) === String(sharedId)) : null;
    check("分享方案列表能查到刚发布的", Boolean(mine), `len=${Array.isArray(list.json) ? list.json.length : "-"}`);
    check("清单读取 apps 是数组且 mine 是布尔", Array.isArray(mine?.apps) && typeof mine?.mine === "boolean",
      `apps=${mine?.apps?.length} mine=${typeof mine?.mine}`);
    const vote = await send(env, "/api/v1/shared-plans/vote", { method: "POST", token: TOKEN, body: { p_id: sharedId } });
    check("分享方案投票", vote.status === 200 && Number(vote.json?.recommends) >= 1, `recommends=${vote.json?.recommends}`);
    const voteAgain = await send(env, "/api/v1/shared-plans/vote", { method: "POST", token: TOKEN, body: { p_id: sharedId } });
    check("重复投票不翻倍", Number(voteAgain.json?.recommends) === Number(vote.json?.recommends), `recommends=${voteAgain.json?.recommends}`);
  }
  // ---------- 0030 的边界：名单上限必须在**真引擎**上也咬住 ----------
  // 只在 FakeD1 层钉边界是不够的：那条 `json_array_length(...) <= 2000` 是 SQL CHECK，
  // 替身不跑 SQL 就永远不会证明它存在。
  const bigList = Array.from({ length: 2000 }, (_, i) => `probe.big.${i}`);
  const bigSync = await send(env, "/api/v1/deletion-sync", { method: "POST", token: TOKEN, body: { p_uninstall: bigList } });
  check("名单 2000 条能过（旧上限 200 之上）", bigSync.status === 200 && bigSync.json === true, `status=${bigSync.status}`);
  const bigStored = db.rawOne("select json_array_length(uninstall_json) as n from deletion_records where owner = ?", userId);
  check("2000 条真的整份落库", Number(bigStored?.n) === 2000, `n=${bigStored?.n}`);
  const tooBig = await send(env, "/api/v1/deletion-sync", { method: "POST", token: TOKEN, body: { p_uninstall: [...bigList, "probe.one.more"] } });
  check("2001 条被拒且 body 带 max", tooBig.status === 400 && tooBig.json?.max === 2000, `${tooBig.status} ${JSON.stringify(tooBig.json ?? null).slice(0, 60)}`);
  const bigLeft = db.rawOne("select json_array_length(uninstall_json) as n from deletion_records where owner = ?", userId);
  check("被拒那次没有覆盖已存的 2000 条", Number(bigLeft?.n) === 2000, `n=${bigLeft?.n}`);
  // ---------- 赞助墙：自己的记录 / 隐藏（0029 之后补的两条边缘落点） ----------
  const sponsorAdd = await send(env, "/api/v1/sponsor-entries", {
    method: "POST", token: TOKEN,
    body: { p_amount_yuan: 8.8, p_kind: "money", p_name: "探针", p_note: "探针备注", p_anonymous: false },
  });
  const sponsorId = sponsorAdd.json?.id ?? null;
  check("sponsor_add 落库（回 {id,duplicate}）", sponsorAdd.status === 200 && sponsorId !== null && sponsorAdd.json?.duplicate === false,
    `id=${sponsorId}`);
  if (sponsorId !== null) {
    const sponsorMine = await send(env, "/api/v1/sponsor-entries/mine", { method: "POST", token: TOKEN, body: {} });
    check("sponsor_mine 回数组且含刚记的那笔",
      Array.isArray(sponsorMine.json) && sponsorMine.json.some((row) => String(row.id) === String(sponsorId)),
      `len=${Array.isArray(sponsorMine.json) ? sponsorMine.json.length : "-"}`);
    const hideMine = await send(env, "/api/v1/sponsor-entries/hide", { method: "POST", token: TOKEN, body: { p_id: sponsorId } });
    check("sponsor_hide 自己的那笔回 true", hideMine.json === true, `body=${JSON.stringify(hideMine.json)}`);
    const hideAgain = await send(env, "/api/v1/sponsor-entries/hide", { method: "POST", token: TOKEN, body: { p_id: sponsorId } });
    check("重复 hide 幂等（仍是 true）", hideAgain.json === true, `body=${JSON.stringify(hideAgain.json)}`);
    const wallAfter = await send(env, "/api/v1/sponsor-entries");
    check("隐藏后墙上不再出现那笔",
      !(wallAfter.json?.items ?? []).some((row) => String(row.id) === String(sponsorId)),
      `items=${wallAfter.json?.items?.length ?? "-"}`);
  }
  const hideForeign = await send(env, "/api/v1/sponsor-entries/hide", { method: "POST", token: TOKEN, body: { p_id: "1" } });
  check("hide 别人的/不存在的 → false（不是 403）", hideForeign.status === 200 && hideForeign.json === false,
    `${hideForeign.status} ${JSON.stringify(hideForeign.json)}`);

  // ---------- 0031：投影旧账的 hide（overlay 才是它的落点） ----------
  // 投影行不在本机表里，`UPDATE sponsor_entries … SET hidden = 1` 一行都碰不到它；0031 之前这里摘不掉
  // （回 false、墙上照旧显示）。这一段的四步就是那条旧账的完整闭环：
  // 插一行投影 → hide 回 true → `sponsor_entries_visible` 里没了 → `sponsor_mine` 仍看得到（hidden = true）。
  const legacyId = "4242";
  db.rawAll(
    `INSERT INTO sponsor_entries_snapshot (
       id, source_id_order, owner, name, amount_yuan, amount_exact, token_count, kind, anonymous,
       created_at, snapshot_generation
     ) VALUES (?, substr(hex(zeroblob(64)), 1, 128 - length(?)) || ?, ?, '投影旧账', 6, 6.66, 0, 'money', 0,
       '2026-12-16T00:00:00.000000Z', 'probe')`,
    legacyId, legacyId, legacyId, userId,
  );
  const legacyOnWall = db.rawOne("select count(*) as n from sponsor_entries_visible where id = ?", legacyId);
  check("投影旧账先真的在墙上", Number(legacyOnWall?.n) === 1, `n=${legacyOnWall?.n}`);
  const legacyMineBefore = await send(env, "/api/v1/sponsor-entries/mine", { method: "POST", token: TOKEN, body: {} });
  const legacyBeforeRow = Array.isArray(legacyMineBefore.json)
    ? legacyMineBefore.json.find((row) => String(row.id) === legacyId) : null;
  check("mine 先看得到那一笔（hidden = false）", legacyBeforeRow?.hidden === false, JSON.stringify(legacyBeforeRow ?? null));
  const hideLegacy = await send(env, "/api/v1/sponsor-entries/hide", { method: "POST", token: TOKEN, body: { p_id: legacyId } });
  check("投影旧账 hide 回 true（视图不再无条件放行）", hideLegacy.status === 200 && hideLegacy.json === true,
    `${hideLegacy.status} ${JSON.stringify(hideLegacy.json)}`);
  const legacyGone = db.rawOne("select count(*) as n from sponsor_entries_visible where id = ?", legacyId);
  check("hide 之后 sponsor_entries_visible 里真的没了", Number(legacyGone?.n) === 0, `n=${legacyGone?.n}`);
  const legacyMineAfter = await send(env, "/api/v1/sponsor-entries/mine", { method: "POST", token: TOKEN, body: {} });
  const legacyAfterRow = Array.isArray(legacyMineAfter.json)
    ? legacyMineAfter.json.find((row) => String(row.id) === legacyId) : null;
  check("mine 仍看得到那一笔，只是 hidden = true",
    legacyAfterRow !== null && legacyAfterRow !== undefined && legacyAfterRow.hidden === true,
    JSON.stringify(legacyAfterRow ?? null));
  const legacyRow = db.rawOne(
    "select source_system, source_id, owner_id from sponsor_hidden_overlay where source_system = 'supabase' and source_id = ?",
    legacyId,
  );
  check("overlay 落了一行（source_system = supabase，owner = 我）",
    legacyRow?.source_system === "supabase" && String(legacyRow?.owner_id) === String(userId), JSON.stringify(legacyRow ?? null));
  const hideLegacyAgain = await send(env, "/api/v1/sponsor-entries/hide", { method: "POST", token: TOKEN, body: { p_id: legacyId } });
  const overlayRows = db.rawOne("select count(*) as n from sponsor_hidden_overlay where source_id = ?", legacyId);
  check("重复 hide 幂等（仍 true，overlay 仍只有一行）",
    hideLegacyAgain.json === true && Number(overlayRows?.n) === 1, `json=${JSON.stringify(hideLegacyAgain.json)} n=${overlayRows?.n}`);
  // 别人的投影旧账：认不出主人就照原文回 false，overlay 不写、墙上照旧在。
  const foreignLegacyId = "4343";
  db.rawAll(
    `INSERT INTO sponsor_entries_snapshot (
       id, source_id_order, owner, name, amount_yuan, amount_exact, token_count, kind, anonymous,
       created_at, snapshot_generation
     ) VALUES (?, substr(hex(zeroblob(64)), 1, 128 - length(?)) || ?, '999999', '别人的旧账', 3, 3, 0, 'money', 0,
       '2026-12-16T00:00:01.000000Z', 'probe')`,
    foreignLegacyId, foreignLegacyId, foreignLegacyId,
  );
  const hideForeignLegacy = await send(env, "/api/v1/sponsor-entries/hide", { method: "POST", token: TOKEN, body: { p_id: foreignLegacyId } });
  const foreignOverlay = db.rawOne("select count(*) as n from sponsor_hidden_overlay where source_id = ?", foreignLegacyId);
  const foreignOnWall = db.rawOne("select count(*) as n from sponsor_entries_visible where id = ?", foreignLegacyId);
  check("别人的投影旧账 hide 回 false 且不写 overlay、墙上还在",
    hideForeignLegacy.json === false && Number(foreignOverlay?.n) === 0 && Number(foreignOnWall?.n) === 1,
    `json=${JSON.stringify(hideForeignLegacy.json)} overlay=${foreignOverlay?.n} wall=${foreignOnWall?.n}`);
  // ---------- 0034：历史的 boost 也能撤（overlay + 视图重定义） ----------
  // `post_boosts_snapshot` 是整表覆盖的，删不掉；`content_deletions.kind` 的 CHECK 没有 post_boost
  // 一档，SQLite 又改不了既有表的 CHECK。所以落点是一张 overlay，`post_boosts_visible` 加一条
  // `NOT EXISTS` 把它滤掉。这一段同时钉住**视图的列名列序**（改列序不报错，只会让字段错位）。
  if (postId !== null) {
    const legacyBoostId = "5353";
    db.rawAll(
      `INSERT INTO post_boosts_snapshot (
         id, source_id_order, post_id, body, author, author_id, created_at, snapshot_generation
       ) VALUES (?, substr(hex(zeroblob(64)), 1, 128 - length(?)) || ?, ?, '历史顶一下', '投影旧人', ?,
         '2026-12-16T02:00:00.000000Z', 'probe')`,
      legacyBoostId, legacyBoostId, legacyBoostId, String(postId), userId,
    );
    const legacyBoostCols = Object.keys(db.rawOne("select * from post_boosts_visible limit 1") ?? {});
    check("post_boosts_visible 的列名列序照 0015（逐字）",
      JSON.stringify(legacyBoostCols) === JSON.stringify([
        "id", "source_id_order", "post_id", "body", "author", "author_id", "created_at", "snapshot_generation",
      ]), legacyBoostCols.join(","));
    const legacyBefore = db.rawOne("select count(*) as n from post_boosts_visible where id = ?", legacyBoostId);
    check("历史 boost 先在视图里", Number(legacyBefore?.n) === 1, `n=${legacyBefore?.n}`);

    const boostDelete = await send(env, "/api/v1/post-boost-deletes", {
      method: "POST", token: TOKEN, body: { p_boost_id: legacyBoostId },
    });
    check("撤自己的历史 boost 回 {ok:true}", boostDelete.status === 200 && boostDelete.json?.ok === true,
      `${boostDelete.status} ${JSON.stringify(boostDelete.json)}`);
    const legacyAfter = db.rawOne("select count(*) as n from post_boosts_visible where id = ?", legacyBoostId);
    check("撤掉之后 post_boosts_visible 里真的没了（投影表本身不动）",
      Number(legacyAfter?.n) === 0
        && Number(db.rawOne("select count(*) as n from post_boosts_snapshot where id = ?", legacyBoostId)?.n) === 1,
      `view=${legacyAfter?.n}`);
    const legacyOverlay = db.rawOne(
      "select source_system, source_id, owner_id from post_boost_hidden_overlay where source_system = 'supabase' and source_id = ?",
      legacyBoostId,
    );
    check("overlay 落了一行（supabase + 那一条 + 我的 id）",
      legacyOverlay?.source_system === "supabase" && String(legacyOverlay?.owner_id) === String(userId),
      JSON.stringify(legacyOverlay ?? null));
    const boostDeleteAgain = await send(env, "/api/v1/post-boost-deletes", {
      method: "POST", token: TOKEN, body: { p_boost_id: legacyBoostId },
    });
    const overlayRows = db.rawOne("select count(*) as n from post_boost_hidden_overlay where source_id = ?", legacyBoostId);
    check("重复撤幂等（仍 {ok:true}，overlay 仍只有一行）",
      boostDeleteAgain.json?.ok === true && Number(overlayRows?.n) === 1,
      `json=${JSON.stringify(boostDeleteAgain.json)} n=${overlayRows?.n}`);

    // 别人的历史 boost：归属校验照旧在写 overlay 之前，403 且一行都不落。
    const foreignBoostId = "5454";
    db.rawAll(
      `INSERT INTO post_boosts_snapshot (
         id, source_id_order, post_id, body, author, author_id, created_at, snapshot_generation
       ) VALUES (?, substr(hex(zeroblob(64)), 1, 128 - length(?)) || ?, ?, '别人的历史顶一下', '别人', '999999',
         '2026-12-16T02:00:01.000000Z', 'probe')`,
      foreignBoostId, foreignBoostId, foreignBoostId, String(postId),
    );
    const foreignDelete = await send(env, "/api/v1/post-boost-deletes", {
      method: "POST", token: TOKEN, body: { p_boost_id: foreignBoostId },
    });
    check("撤别人的历史 boost 回 403，overlay 不写、视图里还在",
      foreignDelete.status === 403
        && Number(db.rawOne("select count(*) as n from post_boost_hidden_overlay where source_id = ?", foreignBoostId)?.n) === 0
        && Number(db.rawOne("select count(*) as n from post_boosts_visible where id = ?", foreignBoostId)?.n) === 1,
      `${foreignDelete.status}`);
  }

  // ---------- 称号「赞助者」的逐笔明细（`GET /api/v1/sponsor-owner`） ----------
  // 这一段要证明的是**那条 UNION 真的能在引擎上跑**：`sponsor_entries_snapshot` 没有 `note` 列，
  // `sponsor_hidden_overlay` 只作用于投影那一支，`anonymous = 0` 同时出现在两支里，而合计是
  // `sum(CASE WHEN kind = 'money' …)`。FakeD1 一条都证明不了。
  //
  // 用一个**专用 owner**（不是 TOKEN 那个 userId）：上面几条赞助路径已经在 userId 名下留下
  // 几笔（含已隐藏的），混在一起会让断言变成在赌执行顺序。
  const ownerProbe = "770077";
  const insertLocalSponsor = (id, amount, anonymous, hidden, kind = "money", tokenCount = 0, note = "") =>
    db.rawAll(
      `INSERT INTO sponsor_entries (id, owner, name, amount_yuan, token_count, kind, note, anonymous, hidden, source, created_at)
       VALUES (?, ?, '明细探针', ?, ?, ?, ?, ?, ?, 'probe', ?)`,
      id, ownerProbe, amount, tokenCount, kind, note, anonymous, hidden, "2026-12-16T03:00:00.000000Z",
    );
  const insertSnapshotSponsor = (id, amount, anonymous, createdAt) =>
    db.rawAll(
      `INSERT INTO sponsor_entries_snapshot (
         id, source_id_order, owner, name, amount_yuan, amount_exact, token_count, kind, anonymous,
         created_at, snapshot_generation
       ) VALUES (?, substr(hex(zeroblob(64)), 1, 128 - length(?)) || ?, ?, '投影明细', cast(? as integer), ?, 0, 'money', ?,
         ?, 'probe')`,
      id, id, id, ownerProbe, amount, amount, anonymous, createdAt,
    );
  insertLocalSponsor("9001", 8.8, 0, 0, "money", 0, "明细留言");
  insertLocalSponsor("9002", 5, 1, 0); // 匿名：不算
  insertLocalSponsor("9005", 3, 0, 1); // 自己撤掉：不算
  insertLocalSponsor("9007", 0, 0, 0, "ai", 300); // token 赞助：进笔数、不进金额
  insertSnapshotSponsor("9003", 6.66, 0, "2026-12-16T02:00:00.000000Z");
  insertSnapshotSponsor("9004", 2, 0, "2026-12-16T02:00:01.000000Z"); // 下面用 overlay 按住
  insertSnapshotSponsor("9006", 1, 1, "2026-12-16T02:00:02.000000Z"); // 匿名：不算
  db.rawAll(
    `INSERT INTO sponsor_hidden_overlay (source_system, source_id, owner_id, created_at)
     VALUES ('supabase', '9004', ?, '2026-12-16T03:00:00.000000Z')`,
    ownerProbe,
  );

  const ownerDetail = await send(env, `/api/v1/sponsor-owner?owner=${ownerProbe}`);
  const detailIds = Array.isArray(ownerDetail.json?.entries)
    ? ownerDetail.json.entries.map((row) => String(row.id)).sort() : [];
  check("sponsor-owner 200 且只回本机 + 投影里「未隐藏未匿名」的那几笔",
    ownerDetail.status === 200 && JSON.stringify(detailIds) === JSON.stringify(["9001", "9003", "9007"]),
    `${ownerDetail.status} ids=${JSON.stringify(detailIds)}`);
  check("sponsor-owner 的合计只加 kind = 'money'，笔数算全部",
    ownerDetail.json?.total_exact === 15.46 && ownerDetail.json?.count === 3,
    `total=${ownerDetail.json?.total_exact} count=${ownerDetail.json?.count}`);
  const detailLocalRow = (ownerDetail.json?.entries ?? []).find((row) => String(row.id) === "9001");
  const detailSnapshotRow = (ownerDetail.json?.entries ?? []).find((row) => String(row.id) === "9003");
  check("sponsor-owner 逐笔形状：字符串 id / 布尔 anonymous / 本机带留言",
    typeof detailLocalRow?.id === "string" && typeof detailLocalRow?.anonymous === "boolean"
      && detailLocalRow?.note === "明细留言" && detailLocalRow?.amount_exact === 8.8,
    JSON.stringify(detailLocalRow ?? null));
  check("投影那一笔的留言是空串（0006 没有 note 列），且不带 owner / name",
    detailSnapshotRow?.note === "" && detailSnapshotRow?.amount_exact === 6.66
      && !("owner" in (detailSnapshotRow ?? {})) && !("name" in (detailSnapshotRow ?? {})),
    JSON.stringify(detailSnapshotRow ?? null));
  const ownerDetailForeign = await send(env, "/api/v1/sponsor-owner?owner=880088");
  check("sponsor-owner 别人的（没有任何赞助）回空表，不是 404/500",
    ownerDetailForeign.status === 200 && ownerDetailForeign.json?.count === 0
      && Array.isArray(ownerDetailForeign.json?.entries) && ownerDetailForeign.json.entries.length === 0,
    `${ownerDetailForeign.status} ${JSON.stringify(ownerDetailForeign.json ?? null)}`);
  const ownerDetailBad = await send(env, "/api/v1/sponsor-owner?owner=1%20or%201=1");
  const ownerDetailMissing = await send(env, "/api/v1/sponsor-owner");
  check("sponsor-owner 非法/缺 owner → 400 invalid_query",
    ownerDetailBad.status === 400 && ownerDetailBad.json?.error === "invalid_query"
      && ownerDetailMissing.status === 400 && ownerDetailMissing.json?.error === "invalid_query",
    `${ownerDetailBad.status}/${ownerDetailMissing.status}`);
  const ownerDetailMethod = await send(env, `/api/v1/sponsor-owner?owner=${ownerProbe}`, { method: "POST", body: {} });
  check("sponsor-owner 非 GET 回 405（Pages 那边也是这条）", ownerDetailMethod.status === 405, `${ownerDetailMethod.status}`);

  // ---------- 读侧：视图与清单自洽 ----------
  for (const kind of ["plans", "posts", "postComments", "sponsorEntries", "packageAdditions"]) {
    const route = kind;
    void route;
  }
  // 只断言「视图查得动」：具体某一行能不能读回，上面的每条写路径都各自断言过了。
  // （早先这里要求 ≥1 行，但本脚本末尾会把探针帖与探针方案删掉，那个条件等于在赌执行顺序。）
  const viewCount = db.rawOne("select (select count(*) from plans_visible) as plans, (select count(*) from posts_visible) as posts");
  check("并集视图可查（plans/posts）", viewCount !== null && Number.isFinite(Number(viewCount?.plans)) && Number.isFinite(Number(viewCount?.posts)),
    JSON.stringify(viewCount));

  // ---------- 隐私：**整库**扫一遍，不许有任何一列存着明文凭据 ----------
  // 这一条以前只在一批一次性探针里做过，现在钉进 CI：拿真实 SQLite 的 `sqlite_master` 逐表 `select *`，
  // 把每一格字符串化后找明文 token / deviceKey / 恢复码。任何人加了一张「顺手存一下凭据」的表都会在这里红。
  const tableNames = db.rawAll("select name from sqlite_master where type = 'table' and name not like 'sqlite_%'").map((row) => row.name);
  const needles = [TOKEN, DEVICE, CODE, `${TOKEN}-buyer`, `${TOKEN}-peer`];
  let scannedTables = 0;
  let scannedCells = 0;
  const leaks = [];
  for (const table of tableNames) {
    scannedTables += 1;
    for (const row of db.rawAll(`select * from "${table}"`)) {
      for (const [column, value] of Object.entries(row)) {
        if (typeof value !== "string" || value.length === 0) continue;
        scannedCells += 1;
        for (const needle of needles) {
          if (value.includes(needle)) leaks.push(`${table}.${column}`);
        }
      }
    }
  }
  check(`整库扫不到明文凭据（${scannedTables} 张表 / ${scannedCells} 格）`, leaks.length === 0,
    leaks.length === 0 ? "hits=0" : `泄漏在 ${[...new Set(leaks)].join(", ")}`);
  // ---------- 隐私：响应里不许出现凭据 ----------
  for (const [label, payload] of [["bind", bind], ["resolve", resolved], ["bind2", bind2]]) {
    const text = JSON.stringify(payload.json ?? {});
    check(`隐私 ${label} 不回显凭据`, !text.includes(TOKEN) && !text.includes(token2) && !text.includes(DEVICE));
  }
  void tokenFp;

  // ---------- 0050：旧逐人票回灌后的基线代数（快照 + 本地增量 − 基线） ----------
  // 真引擎上把「导入的旧票」铺进去，再走写端点：重复投不重复计数、取消旧票减 1、改票不丢旧方向。
  {
    const who = String(bind.json?.userId ?? "");
    const stamp = "2026-12-01T00:00:00.000000Z";
    const order128 = (id) => `${"0".repeat(128 - id.length)}${id}`;
    const userId = who;
    // 方案票：快照 votes=5，导入一行基线（该身份）；重复投保持 5，取消变 4，投回 5。
    db.exec(`INSERT INTO plans_snapshot (id, source_id_order, title, note, brand, model, codename, rom, rom_version, rom_build, sdk, market_name, packages_json, owner, owner_name, created_at, rebooted_at, is_test, votes, comments, snapshot_generation) VALUES ('900001', '${order128("900001")}', 'legacy plan', '', '', '', '', '', 0, '', 0, '', '[]', '${userId}', '', '${stamp}', '', 0, 5, 0, 'legacy-fixture')`);
    db.rawAll(`INSERT INTO plan_votes (plan_id, voter, created_at, baseline_present, active) VALUES ('900001', ?, ?, 1, 1)`, userId, stamp);
    const again = await send(env, "/api/v1/plan-votes", { method: "POST", token: TOKEN, body: { p_id: "900001" } });
    check("基线票重复投不重复计数", again.status === 200 && again.json === 5, `votes=${again.text}`);
    const cancelOld = await send(env, "/api/v1/plan-votes", { method: "POST", token: TOKEN, body: { p_id: "900001", p_unvote: true } });
    check("取消导入的旧票减 1", cancelOld.status === 200 && cancelOld.json === 4, `votes=${cancelOld.text}`);
    const cancelAgain = await send(env, "/api/v1/plan-votes", { method: "POST", token: TOKEN, body: { p_id: "900001", p_unvote: true } });
    check("重复取消旧票不继续减", cancelAgain.status === 200 && cancelAgain.json === 4, `votes=${cancelAgain.text}`);
    const back = await send(env, "/api/v1/plan-votes", { method: "POST", token: TOKEN, body: { p_id: "900001" } });
    check("重新投回旧票回到快照值", back.status === 200 && back.json === 5, `votes=${back.text}`);
    const viewPlan = db.rawOne("SELECT votes FROM plans_visible WHERE id = '900001'");
    check("plans_visible 计数与写回包一致", Number(viewPlan?.votes) === 5, `view=${viewPlan?.votes}`);
    check("取消旧票后行仍在（基线标记不丢）", Number(db.rawOne("SELECT count(*) AS n FROM plan_votes WHERE plan_id = '900001'")?.n) === 1);

    // 帖子赞：快照 likes=2 + 基线赞；重复赞 2，取消 1，再取消 1，重赞 2。
    db.exec(`INSERT INTO posts_snapshot (id, source_id_order, title, body, author, author_id, pinned, locked, category, tags_json, created_at, updated_at, comments, likes, snapshot_generation) VALUES ('900002', '${order128("900002")}', 'legacy post', 'body', 'a', '1', 0, 0, 'c', '[]', '${stamp}', '${stamp}', 0, 2, 'legacy-fixture')`);
    db.rawAll(`INSERT INTO post_likes (post_id, actor, origin, created_at, baseline_present, active) VALUES ('900002', ?, 'supabase', ?, 1, 1)`, userId, stamp);
    const likeAgain = await send(env, "/api/v1/post-likes", { method: "POST", token: TOKEN, body: { p_post_id: "900002", p_like: true } });
    check("基线赞重复点赞不重复计数", likeAgain.status === 200 && likeAgain.json?.likes === 2, JSON.stringify(likeAgain.json));
    const unlikeOld = await send(env, "/api/v1/post-likes", { method: "POST", token: TOKEN, body: { p_post_id: "900002", p_like: false } });
    check("取消导入的旧赞减 1", unlikeOld.status === 200 && unlikeOld.json?.likes === 1, JSON.stringify(unlikeOld.json));
    const unlikeAgain = await send(env, "/api/v1/post-likes", { method: "POST", token: TOKEN, body: { p_post_id: "900002", p_like: false } });
    check("重复取消旧赞不继续减", unlikeAgain.status === 200 && unlikeAgain.json?.likes === 1, JSON.stringify(unlikeAgain.json));
    const relike = await send(env, "/api/v1/post-likes", { method: "POST", token: TOKEN, body: { p_post_id: "900002", p_like: true } });
    check("重新赞回旧赞回到快照值", relike.status === 200 && relike.json?.likes === 2, JSON.stringify(relike.json));
    check("posts_visible 赞数与写回包一致", Number(db.rawOne("SELECT likes FROM posts_visible WHERE id = '900002'")?.likes) === 2);

    // 包投票：快照 yes=2/no=1/unknown=1；基线行 yes，本机改成 no：yes 1 / no 2 / unknown 1。
    db.exec(`INSERT INTO package_votes_snapshot (pkg, source_id_order, yes_votes, no_votes, unknown_votes, total_votes, snapshot_generation) VALUES ('probe.legacy.pkg', '${order128("900003")}', 2, 1, 1, 4, 'legacy-fixture')`);
    db.rawAll(`INSERT INTO package_votes (pkg, voter, can_remove, created_at, updated_at, baseline_present, baseline_can_remove) VALUES ('probe.legacy.pkg', ?, 1, ?, ?, 1, 1)`, userId, stamp, stamp);
    const pkgChange = await send(env, "/api/v1/package-votes", { method: "POST", token: TOKEN, body: { p_pkg: "probe.legacy.pkg", p_choice: "no" } });
    check("包投票改旧票方向：快照 + 当前 − 基线", pkgChange.status === 200 && pkgChange.json?.all_yes === 1 && pkgChange.json?.all_no === 2 && pkgChange.json?.all_unknown === 1, JSON.stringify(pkgChange.json));
    const pkgView = db.rawOne("SELECT yes_votes, no_votes, unknown_votes, total_votes FROM package_votes_visible WHERE pkg = 'probe.legacy.pkg'");
    check("package_votes_visible 与写回包同口径", Number(pkgView?.yes_votes) === 1 && Number(pkgView?.no_votes) === 2 && Number(pkgView?.total_votes) === 4, JSON.stringify(pkgView));

    // 描述修正票：快照 agrees=10/disagrees=5；基线 agree=1，本机改 false：9 / 6。
    db.exec(`INSERT INTO description_fixes_snapshot (id, source_id_order, pkg, body, note, author, author_id, applied, agrees, disagrees, created_at, updated_at, snapshot_generation) VALUES ('900004', '${order128("900004")}', 'probe.legacy.pkg', 'b', '', 'a', '1', 0, 10, 5, '${stamp}', '${stamp}', 'legacy-fixture')`);
    db.rawAll(`INSERT INTO description_fix_votes (fix_id, voter, agree, created_at, baseline_agree) VALUES ('900004', ?, 1, ?, 1)`, userId, stamp);
    const fixChange = await send(env, "/api/v1/description-fixes/vote", { method: "POST", token: TOKEN, body: { p_id: "900004", p_agree: false } });
    check("描述修正改票：快照 + 当前 − 基线", fixChange.status === 200 && fixChange.json?.agrees === 9 && fixChange.json?.disagrees === 6, JSON.stringify(fixChange.json));
    const fixView = db.rawOne("SELECT agrees, disagrees FROM description_fixes_visible WHERE id = '900004'");
    check("description_fixes_visible 与写回包同口径", Number(fixView?.agrees) === 9 && Number(fixView?.disagrees) === 6, JSON.stringify(fixView));

    // 三维选票：快照 level Expert=2；基线行 Expert，本机改 Advanced：Expert 1 / Advanced 1。
    db.exec(`INSERT INTO level_fix_ballots_snapshot (pkg, dimension, choice, votes, source_id_order, snapshot_generation) VALUES ('probe.legacy.pkg', 'level', 'Expert', 2, '${order128("900005")}', 'legacy-fixture')`);
    db.rawAll(`INSERT INTO level_fix_ballots (pkg, dimension, choice, voter, voter_name, note, created_at, updated_at, baseline_choice) VALUES ('probe.legacy.pkg', 'level', 'Expert', ?, '', '', ?, ?, 'Expert')`, userId, stamp, stamp);
    const ballotChange = await send(env, "/api/v1/level-fix-ballots", { method: "POST", token: TOKEN, body: { p_pkg: "probe.legacy.pkg", p_dimension: "level", p_choice: "Advanced" } });
    check("三维选票改票：旧档 −1、新档 +1", ballotChange.status === 200 && ballotChange.json?.votes?.level?.Expert === 1 && ballotChange.json?.votes?.level?.Advanced === 1, JSON.stringify(ballotChange.json?.votes?.level));
    const ballotView = db.rawAll("SELECT choice, votes FROM level_fix_ballots_visible WHERE pkg = 'probe.legacy.pkg' AND dimension = 'level' ORDER BY choice");
    check("level_fix_ballots_visible 与写回包同口径", ballotView.length === 2 && Number(ballotView.find((r) => r.choice === "Expert")?.votes) === 1 && Number(ballotView.find((r) => r.choice === "Advanced")?.votes) === 1, JSON.stringify(ballotView));
  }

  console.log(`\n# 结果：${checks - failures}/${checks} 通过，${failures} 失败`);
  process.exitCode = failures > 0 ? 1 : 0;
}

main().catch((error) => {
  console.error(`\nFAILED: ${error?.message ?? error}`);
  process.exitCode = 1;
});
