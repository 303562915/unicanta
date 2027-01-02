// 帖子域写侧：D1 是权威写入点。
//
// 背景与 comment-write.js / vote-write.js 完全一样：Supabase 数据面整体 402（`exceed_egress_quota`），
// `post_add` / `post_comment_add` / `post_boost_add` / `sponsor_add` 一起写不进去。所以照那两份的骨架
// 来：按 `method + pathname` 分发，身份只认请求头里的 token（`Authorization: Bearer` /
// `X-Canta-Token`），`identity_ban` 命中就 403，限速走 0007 的 `write_throttle`（principal + IP 双 key）。
//
// 路由（GET/HEAD 一律返回 null，好让 index.js 把读请求继续交给快照读侧）：
//   POST   /api/v1/posts                ← `post_add`（不带 id）/ `post_update`（带 `p_id`）
//   POST   /api/v1/post-comments        ← `post_comment_add`
//   DELETE /api/v1/post-comments        ← `post_comment_delete`（与评论那条同形：id 在正文里）
//   POST   /api/v1/post-comment-deletes ← `post_comment_delete`（客户端今天只会 POST，见下）
//   POST   /api/v1/post-boosts          ← `post_boost_add`
//   POST   /api/v1/post-boost-deletes   ← `post_boost_delete`（撤掉自己发的那一条 boost）
//   POST   /api/v1/post-comment-boosts  ← 对某一楼发 Boost，独立路径防止旧服务误写到主帖
//   POST   /api/v1/post-comment-boost-deletes ← 撤掉自己的楼层 Boost
//   POST   /api/v1/post-likes           ← `post_like`（一次性：再点还是那一个赞；`p_like=false` 取消）
//   POST   /api/v1/post-deletes         ← `post_delete`
//   DELETE /api/v1/post-deletes         ← `post_delete`（同一条，动词换一下罢了）
//   POST   /api/v1/sponsor-entries      ← `sponsor_add`
//   POST   /api/v1/sponsor-entries/mine ← `sponsor_mine`
//   POST   /api/v1/sponsor-entries/hide ← `sponsor_hide`
//
// 为什么 `post_delete` 不落在 `DELETE /api/v1/posts`：那条动词在既有套件里被钉成 405
// （`answers 405 on a method it does not serve` 断言 `Allow: GET, POST`），本轮不许改既有断言；
// 而客户端这一侧只有 `CommunityRpc.post` / `EdgeWrite.postJson`，本来也只会 POST。
// 于是删除单独给一条路径（与 `plan-submits` 同一手法），两种动词都收。
//
// 回包照 Supabase 原函数：**业务拒绝不是 HTTP 错误**，是 200 + `{ok:false,error}` / `{ok:false,reason}`
// —— 客户端 `CommunityRpc.post` 只在 2xx 时读正文，把它做成 4xx 会掉进"网络没通"那一支，用户就看不到
// 「正文太短」这种该显示给他的理由。只有请求本身畸形（字段类型不对）才 400。
//
// 票数/条数这类聚合沿用 vote-write 的口径：**快照基线 + 本机新行**。历史行拆不回逐个人，所以
// `posts_snapshot.comments` 是基线，加上本机 `post_comments` 里这条帖子的行数就是回帖总数。

import { identityConfigured, resolveIdentity } from "./identity.js";
import { notifyFavoriteItemComment } from "./favorites.js";
import { notifyCommentReply } from "./comment-email.js";

const POSTS_PATH = "/api/v1/posts";
const POST_COMMENTS_PATH = "/api/v1/post-comments";
const POST_BOOSTS_PATH = "/api/v1/post-boosts";
const POST_COMMENT_BOOSTS_PATH = "/api/v1/post-comment-boosts";
const POST_COMMENT_BOOST_DELETES_PATH = "/api/v1/post-comment-boost-deletes";
const SPONSOR_PATH = "/api/v1/sponsor-entries";
const POST_LIKES_PATH = "/api/v1/post-likes";
const POST_DELETES_PATH = "/api/v1/post-deletes";
const POST_COMMENT_DELETES_PATH = "/api/v1/post-comment-deletes";
// 撤 boost 单独一条路径（`post_delete` 的同一手法）：`/api/v1/post-boosts` 那条 GET 属于快照读侧，
// 不在这条动词上开新动作；客户端也只会 POST。
const POST_BOOST_DELETES_PATH = "/api/v1/post-boost-deletes";

// 路径 → 动词 → 动作 + 限速桶。桶名沿用 Supabase 的 `private.throttle_write('<bucket>', max, 60)`。
// `allow` 是 405 时回的 `Allow` 头：POSTS / POST_COMMENTS 同时是读路径，所以要带上 GET。
const ROUTES = new Map([
  [POSTS_PATH, {
    allow: "GET, POST",
    post: { action: "post", bucket: "post_add" },
  }],
  [POST_COMMENTS_PATH, {
    allow: "GET, POST, DELETE",
    post: { action: "comment", bucket: "post_comment_add" },
    delete: { action: "commentDelete", bucket: "post_comment_delete" },
  }],
  [POST_COMMENT_DELETES_PATH, {
    allow: "POST",
    post: { action: "commentDelete", bucket: "post_comment_delete" },
  }],
  [POST_BOOSTS_PATH, {
    allow: "GET, POST",
    post: { action: "boost", bucket: "post_boost_add" },
  }],
  [POST_COMMENT_BOOSTS_PATH, {
    allow: "GET, POST",
    post: { action: "boost", bucket: "post_boost_add", comment: true },
  }],
  [POST_COMMENT_BOOST_DELETES_PATH, {
    allow: "POST",
    post: { action: "boostDelete", bucket: "post_boost_add", comment: true },
  }],
  // 撤自己的 boost（原文 `post_boost_delete`）：只认请求头里的 token，额度与「顶一下」同一档
  // （40/分钟）—— 发与撤是同一种动作的两个方向，分开算反而给了「撤了再发」翻倍的机会。
  [POST_BOOST_DELETES_PATH, {
    allow: "POST",
    post: { action: "boostDelete", bucket: "post_boost_add" },
  }],
  [POST_LIKES_PATH, {
    allow: "POST",
    post: { action: "like", bucket: "post_like" },
  }],
  [POST_DELETES_PATH, {
    allow: "POST, DELETE",
    post: { action: "postDelete", bucket: "post_delete" },
    delete: { action: "postDelete", bucket: "post_delete" },
  }],
  [SPONSOR_PATH, {
    allow: "GET, POST",
    post: { action: "sponsor", bucket: "sponsor_add" },
  }],
  // 赞助墙的两个用户动作（原文 `sponsor_mine` / `sponsor_hide`）：都是 POST，都只认请求头 token。
  [`${SPONSOR_PATH}/mine`, {
    allow: "POST",
    post: { action: "sponsorMine", bucket: "sponsor_mine" },
  }],
  [`${SPONSOR_PATH}/hide`, {
    allow: "POST",
    post: { action: "sponsorHide", bucket: "sponsor_hide" },
  }],
]);

// 额度照 Supabase 原函数：`post_add` 3、`post_comment_add` 20、`sponsor_add` 6、`post_like` 40、
// `post_update` / `post_delete` 各 10、`post_comment_delete` 20，每分钟；
// 「顶一下」的 `post_boost_add` 原文不在本地，取与 `post_like` 同档的 40。
// `sponsor_mine` 原文是 `stable` 读口、没有闸，这里按任务口径给 20；`sponsor_hide` 原文是 20，
// 本轮按任务口径收到 10（摘一笔比读一次更该防抖，误点两次是幂等的，不吃亏）。
const WINDOW_SECONDS = 60;
const QUOTA = new Map([
  ["post_add", 3],
  ["post_comment_add", 20],
  ["post_boost_add", 40],
  ["sponsor_add", 6],
  ["sponsor_mine", 20],
  ["sponsor_hide", 10],
  ["post_like", 40],
  ["post_update", 10],
  ["post_delete", 10],
  ["post_comment_delete", 20],
]);

// 长度口径逐个对齐 Supabase 的 left()/CHECK：标题 120、正文 8000、署名 60、分类 20、标签 5×20；
// 回帖 4000；「顶一下」40（0006 的 `post_boosts_snapshot.body` 同一口径）；赞助署名 40、附言 200。
const MAX_TITLE_LENGTH = 120;
const MAX_POST_BODY_LENGTH = 8000;
const MAX_AUTHOR_LENGTH = 60;
const MAX_CATEGORY_LENGTH = 20;
const MAX_TAGS = 5;
const MAX_TAG_LENGTH = 20;
const MAX_COMMENT_LENGTH = 4000;
const MAX_BOOST_LENGTH = 40;
const MAX_SPONSOR_NAME_LENGTH = 40;
const MAX_SPONSOR_NOTE_LENGTH = 200;
const MAX_SPONSOR_AMOUNT = 100000;
// `sponsor_mine` 原文的 `limit 50`：页面只要"最近记的几条"，账本身不设上限。
const SPONSOR_MINE_LIMIT = 50;
const MAX_ID_LENGTH = 20;
const MAX_BODY_BYTES = 8 * 1024;
const ID_ATTEMPTS = 3;

// 反水帖：正文（文字部分）必须**大于** 100 字符 —— 用户明确要求过的硬规则，`post_add` 里是
// `char_length(btrim(body_text)) <= 100` 即拒。只挡发帖，不挡回帖。
const POST_BODY_MIN_CHARS = 100;
// 同一身份 60 秒内只收一帖（`post_add` 里那条按身份的闸，按 IP 的限速拦不住换代理连发）。
const POST_COOLDOWN_SECONDS = 60;
// 24 小时内同一笔同额赞助算重复（`sponsor_add` 里的 `created_at > now() - interval '24 hours'`）。
const DUPLICATE_WINDOW_SECONDS = 24 * 60 * 60;

const THROTTLE_SQL = `
  INSERT INTO write_throttle (bucket, key, window_start, count)
  VALUES (?, ?, ?, 1)
  ON CONFLICT(bucket, key) DO UPDATE SET
    count = CASE WHEN write_throttle.window_start = excluded.window_start
                 THEN write_throttle.count + 1 ELSE 1 END,
    window_start = excluded.window_start
  RETURNING count
`;
const BAN_SQL = `SELECT user_id FROM identity_ban WHERE user_id = ?`;

const POST_LAST_SQL = `SELECT max(created_at) AS last_post FROM community_posts WHERE author_id = ?`;
const POST_INSERT_SQL = `
  INSERT INTO community_posts (
    id, title, body, author, author_id, category, tags_json, pinned, locked, origin, created_at, updated_at
  ) VALUES (?, ?, ?, ?, ?, ?, ?, 0, 0, 'local', ?, ?)
`;
const POST_LOCAL_SQL = `SELECT id, locked FROM community_posts WHERE id = ?`;

// 目标帖子可能在两张表里：本机新发的在 `community_posts`，历史帖子只有 0002/0006 的投影。
// 两个都查，否则「回复一条老帖」会被当成「这个帖子不在了」。
const POST_SNAPSHOT_SQL = `SELECT id, locked FROM posts_snapshot WHERE id = ?`;
const POST_SNAPSHOT_COMMENTS_SQL = `SELECT comments FROM posts_snapshot WHERE id = ?`;

const COMMENT_INSERT_SQL = `
  INSERT INTO post_comments (
    id, post_id, body, author, author_id, reply_to_id, reply_to_author, created_at, origin
  ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, 'local')
`;
// 被引用的那一楼同样可能在本地或投影里；两边都按 (id, post_id) 找，找不到就当没带引用。
const COMMENT_REPLY_LOCAL_SQL = `SELECT id, author, author_id, body FROM post_comments WHERE id = ? AND post_id = ?`;
const COMMENT_REPLY_SNAPSHOT_SQL = `SELECT id, author, author_id, body FROM post_comments_snapshot WHERE id = ? AND post_id = ?`;
const COMMENT_COUNT_SQL = `SELECT count(*) AS total FROM post_comments WHERE post_id = ?`;

// 一人一帖只有一条：`post_boosts(post_id, author_id)` 上的唯一索引就是幂等的全部。第二次发
// changes=0，回 `already`（与 Supabase 的唯一索引同一个语义）。
const BOOST_INSERT_SQL = `
  INSERT INTO post_boosts (id, post_id, body, author, author_id, created_at, origin)
  VALUES (?, ?, ?, ?, ?, ?, 'local')
  ON CONFLICT(post_id, author_id) DO NOTHING
`;
// 同一条语句确认帖子和楼层可见、归属正确、允许发送，避免与删楼或锁帖并发时写入孤立气泡。
const COMMENT_BOOST_INSERT_SQL = `
  INSERT INTO post_comment_boosts (id, post_id, comment_id, body, author, author_id, created_at)
  SELECT ?, c.post_id, c.id, ?, ?, ?, ?
    FROM post_comments_visible c
   WHERE c.id = ? AND c.post_id = ? AND c.author_id <> ?
     AND EXISTS (SELECT 1 FROM posts_visible p WHERE p.id = c.post_id AND p.locked = 0)
   LIMIT 1
  ON CONFLICT(comment_id, author_id) DO NOTHING
`;
const COMMENT_BOOST_OWNER_SQL = `SELECT author_id FROM post_comment_boosts WHERE id = ?`;
const COMMENT_BOOST_DELETE_SQL = `DELETE FROM post_comment_boosts WHERE id = ? AND author_id = ?`;
// 「投影里已经顶过」的查重：0034 的 overlay **必须叠上**。
//
// 为什么（已知 bug）：03xx 之前这一句只查 `post_boosts_snapshot`，而撤掉一条历史 boost 走的是
// `post_boost_hidden_overlay`（0034）—— 投影表一个字节不动，只多一行「谁把哪一条按住了」。
// 于是「撤掉 → 再顶」永远回 `already`，界面上就是撤下去又顶不回来。
//
// 语义判断：**顶回来算新的一条，不是恢复原来那条。** 依据是原函数 `post_boost_add` 就是一条纯
// `INSERT`（`post_boosts` 上的 `(post_id, author_id)` 唯一索引是幂等点，没有 "undelete" 分支），
// 所以这里只做最小改动：被 overlay 按住的投影行**不算「已经顶过」**，后面的 INSERT 照原样落一条
// 本机行（新 id）。overlay 那一行留在表里不动（它的作用是把投影里那条继续按住 —— 下一轮投影导回来
// 也不会复活），本机新行 id 与它的 source_id 不同，两边不冲突。
const BOOST_SNAPSHOT_SQL = `
  SELECT 1 AS one FROM post_boosts_snapshot s
   WHERE s.post_id = ? AND s.author_id = ?
     AND NOT EXISTS (
       SELECT 1 FROM post_boost_hidden_overlay o
        WHERE o.source_system = 'supabase' AND o.source_id = s.id
     )
  LIMIT 1
`;

// 撤 boost：先按 id 认这一行归谁（本机权威表优先，其次投影），再撤掉自己那一行。
// 本机行是硬删；投影里的历史 boost 删不掉（`content_deletions.kind` 的 CHECK 只有
// post / post_comment / plan，没有 post_boost 一档，而 SQLite 改不了既有表的 CHECK），
// 所以 0034 给了一张 overlay：只记「谁把哪一条按住了」，`post_boosts_visible` 据此滤掉。
const BOOST_LOCAL_OWNER_SQL = `SELECT post_id, author_id FROM post_boosts WHERE id = ?`;
const BOOST_SNAPSHOT_OWNER_SQL = `SELECT post_id, author_id FROM post_boosts_snapshot WHERE id = ?`;
// `AND author_id = ?` 是第二道闸：认主人那一步已经判过，这里再绑一次，删的只会是自己的行。
const BOOST_LOCAL_DELETE_SQL = `DELETE FROM post_boosts WHERE id = ? AND author_id = ?`;
// 0034 的 overlay（照 0031 的 `SPONSOR_OVERLAY_INSERT_SQL`）：投影行按不住，只能另记一行
// 「这一条被谁撤了」，视图据此滤掉。`DO NOTHING` 就是幂等点：撤两次只留一行，第二次
// changes = 0 也照样回 200 `{ok:true}`。
const BOOST_OVERLAY_INSERT_SQL = `
  INSERT INTO post_boost_hidden_overlay (source_system, source_id, owner_id, created_at)
  VALUES ('supabase', ?, ?, ?)
  ON CONFLICT(source_system, source_id) DO NOTHING
`;

const SPONSOR_DUPLICATE_LOCAL_SQL = `
  SELECT id FROM sponsor_entries
   WHERE owner = ? AND kind = ? AND amount_yuan = ? AND hidden = 0 AND created_at > ?
   ORDER BY created_at DESC LIMIT 1
`;
const SPONSOR_DUPLICATE_SNAPSHOT_SQL = `
  SELECT id FROM sponsor_entries_snapshot
   WHERE owner = ? AND kind = ? AND amount_exact = ? AND created_at > ?
   ORDER BY created_at DESC LIMIT 1
`;
const SPONSOR_INSERT_SQL = `
  INSERT INTO sponsor_entries (id, owner, name, amount_yuan, token_count, kind, note, anonymous, hidden, source, created_at)
  VALUES (?, ?, ?, ?, 0, ?, ?, ?, 0, 'edge', ?)
`;

// `sponsor_mine` 原文：`where e.owner = who order by e.created_at desc limit 50`，**含已撤掉的行**
// （页面要回答"我到底记上了没有"，藏掉的那笔也得在）。所以这里读本机权威表（不过滤 hidden），
// 而不是 0015 那个 `hidden = 0` 的 `sponsor_entries_visible` 视图。
const SPONSOR_MINE_LOCAL_SQL = `
  SELECT id, amount_yuan, kind, hidden, created_at FROM sponsor_entries
   WHERE owner = ? ORDER BY created_at DESC LIMIT ?
`;
// 投影里没有 `hidden` 列（0006 的刷新脚本已把隐藏行滤掉），这一路一律按未隐藏算。
const SPONSOR_MINE_SNAPSHOT_SQL = `
  SELECT id, amount_yuan, amount_exact, kind, created_at FROM sponsor_entries_snapshot
   WHERE owner = ? ORDER BY created_at DESC LIMIT ?
`;
// `sponsor_hide` 原文是 `update … set hidden = true where id = p_id and owner = who`：账只标"不显示"，
// 不抹行。owner 不符时一行都不动 —— 这就是"这一笔不归你摘"。
const SPONSOR_HIDE_SQL = `UPDATE sponsor_entries SET hidden = 1 WHERE id = ? AND owner = ?`;
// 幂等的第二半：行已经在榜外（hidden = 1）时，再摘一次也该回 true，不是失败。
const SPONSOR_OWNED_HIDDEN_SQL = `SELECT hidden FROM sponsor_entries WHERE id = ? AND owner = ?`;
// 投影里那一行归谁：Supabase 时代记的赞助本机 UPDATE 碰不到，摘之前先认主人（不认就不写）。
const SPONSOR_SNAPSHOT_OWNER_SQL = `SELECT owner FROM sponsor_entries_snapshot WHERE id = ?`;
// 0031 的 overlay：投影行按不住（整表覆盖），只能另记一行"这一笔被谁按下了"，视图据此滤掉。
// `DO NOTHING` 就是幂等点：同一笔摘两次只留一行，第二次 changes = 0 也照样回 true。
const SPONSOR_OVERLAY_INSERT_SQL = `
  INSERT INTO sponsor_hidden_overlay (source_system, source_id, owner_id, created_at)
  VALUES ('supabase', ?, ?, ?)
  ON CONFLICT(source_system, source_id) DO NOTHING
`;
// 「我的记录」要看见被按住的投影行（页面要回答"我到底记上了没有"），所以单独取一遍被按住的 id。
const SPONSOR_OVERLAY_OWNER_SQL = `
  SELECT source_id FROM sponsor_hidden_overlay
   WHERE source_system = 'supabase' AND owner_id = ?
`;

// ---------------------------------------------------------------- 0025：自己的内容
// 存在性、作者、锁与赞数一律从并集视图读：那一条 `WHERE NOT EXISTS 墓碑` 就在视图里，
// 用它等于「删掉的帖子对写侧也当不存在」（不然删完还能往里回帖）。
const POST_VIEW_SQL = `SELECT v.author_id AS author_id, v.locked AS locked, v.likes AS likes
  FROM posts_visible AS v WHERE v.id = ?`;
const COMMENT_VIEW_SQL = `SELECT v.author_id AS author_id, v.post_id AS post_id
  FROM post_comments_visible AS v WHERE v.id = ?`;

// 本机行是硬删（与 Supabase 原函数一致）；投影那一支删不掉，靠墓碑在读的时候滤掉。
const POST_LOCAL_DELETE_SQL = `DELETE FROM community_posts WHERE id = ? AND author_id = ?`;
const COMMENT_LOCAL_DELETE_SQL = `DELETE FROM post_comments WHERE id = ? AND author_id = ?`;
const POST_UPDATE_SQL = `
  UPDATE community_posts
     SET title = ?, body = ?, author = ?, category = ?, tags_json = ?, updated_at = ?
   WHERE id = ? AND author_id = ?
`;
// 回帖与顶帖跟着帖子走（原表是 FK cascade）。本机两张表没有外键，这里显式清。
const POST_LIKES_PURGE_SQL = `DELETE FROM post_likes WHERE post_id = ?`;
const POST_BOOSTS_PURGE_SQL = `DELETE FROM post_boosts WHERE post_id = ?`;

// 一人一帖一个赞：主键就是幂等点。0050 起取消不再删行 —— 导入的旧赞带着 baseline_present，
// 删掉会让「快照 − 基线」里的基线一起消失；取消只置 active = 0，重新赞置回 1。
// 计数 = 快照 + sum(active − baseline_present)，重复点赞不会翻倍。
const LIKE_INSERT_SQL = `
  INSERT INTO post_likes (post_id, actor, origin, created_at) VALUES (?, ?, 'local', ?)
  ON CONFLICT(post_id, actor) DO UPDATE SET active = 1, created_at = excluded.created_at
`;
const LIKE_DELETE_SQL = `UPDATE post_likes SET active = 0 WHERE post_id = ? AND actor = ?`;

const TOMBSTONE_SQL = `
  INSERT OR IGNORE INTO content_deletions (kind, id, author_id, created_at) VALUES (?, ?, ?, ?)
`;
const TOMBSTONE_LOOKUP_SQL = `SELECT d.id AS id FROM content_deletions AS d WHERE d.kind = ? AND d.id = ?`;
// 删帖连它的回帖一起墓碑（本地与投影两支各一句）：删完那条帖子进不去，里面的楼层也不该再被列出来。
const TOMBSTONE_LOCAL_COMMENTS_SQL = `
  INSERT OR IGNORE INTO content_deletions (kind, id, author_id, created_at)
  SELECT 'post_comment', c.id, '', ? FROM post_comments c WHERE c.post_id = ?
`;
const TOMBSTONE_SNAPSHOT_COMMENTS_SQL = `
  INSERT OR IGNORE INTO content_deletions (kind, id, author_id, created_at)
  SELECT 'post_comment', c.id, '', ? FROM post_comments_snapshot c WHERE c.post_id = ?
`;
// 投影里那一行改不了（整表覆盖），把新值放覆盖表，视图 json_extract 盖上去。
const EDIT_UPSERT_SQL = `
  INSERT INTO content_edits (kind, id, payload_json, author_id, updated_at) VALUES ('post', ?, ?, ?, ?)
  ON CONFLICT(kind, id) DO UPDATE SET
    payload_json = excluded.payload_json,
    author_id = excluded.author_id,
    updated_at = excluded.updated_at
`;

function reply(value, status, headers = {}) {
  return new Response(value === null ? null : JSON.stringify(value), {
    status,
    headers: {
      "Cache-Control": "private, no-store",
      "Content-Type": "application/json; charset=utf-8",
      "X-Content-Type-Options": "nosniff",
      ...headers,
    },
  });
}

/**
 * 成功的字面量回包：`post_add` 认不出身份/标题空时回 JSON `null`，这里也一样。
 * 客户端读的是 `json.parseToJsonElement(text)`，所以包的形状必须逐字对准。
 */
function literalReply(literal, status = 200) {
  return new Response(literal, {
    status,
    headers: {
      "Cache-Control": "private, no-store",
      "Content-Type": "application/json; charset=utf-8",
      "X-Content-Type-Options": "nosniff",
    },
  });
}

/** 业务拒绝：200 + `{ok:false,...}`，与原函数一样（客户端只在 2xx 时读正文）。 */
function refusal(body) {
  return reply({ ok: false, ...body }, 200);
}

/**
 * 越权：403，不是 404（藏不藏都藏不住 —— 帖子自己在列表里，作者是谁一眼就看到）。
 * 身上也带上 `{ok:false,error}`：客户端这一轮只会把非 2xx 当「边缘没答」回落 Supabase，
 * 但日志与将来直接读正文的调用方还能看到那句话。
 */
function forbidden(message) {
  return reply({ ok: false, error: message }, 403);
}

function hasD1(env) {
  return Boolean(env) && typeof env.DB?.prepare === "function" && typeof env.DB?.batch === "function";
}

/** 与 comment-write.js / vote-write.js 同一个格式：UTC 六位微秒定长。 */
function canonicalUtc(now = Date.now()) {
  const iso = new Date(now).toISOString();
  return `${iso.slice(0, 19)}${iso.slice(19, 23)}000Z`;
}

async function readJson(request) {
  const bytes = new Uint8Array(await request.arrayBuffer());
  if (bytes.byteLength > MAX_BODY_BYTES) return { tooLarge: true };
  try {
    return { value: JSON.parse(new TextDecoder().decode(bytes)) };
  } catch {
    return { invalid: true };
  }
}

/** 数字 id 同时接受 JSON 数字与十进制字符串；不合法返回 null。 */
function parseId(value) {
  if (typeof value === "number" && Number.isSafeInteger(value) && value > 0) return String(value);
  if (typeof value === "string" && /^[1-9][0-9]{0,19}$/.test(value) && value.length <= MAX_ID_LENGTH) return value;
  return null;
}

/**
 * 本地 id 与 comment-write.js 同一个做法：「毫秒 ×1000 + 三位随机数」。16 位十进制，客户端当 long
 * 读得动，又远高于 Supabase bigserial 的当前量级，将来回灌不会撞号。
 */
function newLocalId(now = Date.now()) {
  const random = crypto.getRandomValues(new Uint32Array(1))[0] % 1000;
  return String(now * 1000 + random);
}

/** 按**字符**截断（与 PostgreSQL 的 left() 一致）：`slice` 会把代理对劈开，D1 的 length() 又不数代理对。 */
function leftChars(value, max) {
  const chars = Array.from(String(value ?? ""));
  return chars.length <= max ? chars.join("") : chars.slice(0, max).join("");
}

function charCount(value) {
  return Array.from(String(value ?? "")).length;
}

function clientIp(request) {
  const direct = request.headers.get("CF-Connecting-IP");
  if (typeof direct === "string" && direct.trim().length > 0) return direct.trim();
  const forwarded = (request.headers.get("x-forwarded-for") ?? "").split(",")[0].trim();
  return forwarded.length > 0 ? forwarded : "unknown";
}

async function isBanned(env, userId) {
  const row = await env.DB.prepare(BAN_SQL).bind(userId).first();
  return Boolean(row);
}

/**
 * 两条 key 各记一份：principal 与来源 IP。任一超限即拒，返回 retryAfter 秒数；未超限返回 0。
 * 两条都记（而不是超了就提前返回），否则换身份继续刷时 IP 计数永远不会累加。
 */
async function throttle(env, bucket, keys, now) {
  const max = QUOTA.get(bucket) ?? 0;
  const windowStart = Math.floor(now / 1000 / WINDOW_SECONDS) * WINDOW_SECONDS;
  let retryAfter = 0;
  for (const key of keys) {
    const row = await env.DB.prepare(THROTTLE_SQL).bind(bucket, key, windowStart).first();
    if (Number(row?.count ?? 0) > max && retryAfter === 0) {
      retryAfter = Math.max(1, windowStart + WINDOW_SECONDS - Math.floor(now / 1000));
    }
  }
  return retryAfter;
}

function invalid(field) {
  return reply({ error: "invalid_body", field }, 400);
}

/** 基线读失败当空：投影缺一行不该让这次写 503。 */
async function baselineFirst(env, sql, params) {
  try {
    return await env.DB.prepare(sql).bind(...params).first();
  } catch {
    return null;
  }
}

/** 一次读多行，失败同样当空表（投影表可能还没建）。 */
async function baselineAll(env, sql, params) {
  try {
    const result = await env.DB.prepare(sql).bind(...params).all();
    return Array.isArray(result?.results) ? result.results : [];
  } catch {
    return [];
  }
}

/**
 * 客户端现在发的是 Supabase 的函数式参数名（`p_title` / `p_body` / `p_post_id` / `p_amount_yuan` …），
 * 而这条端点自己用短名。做一层别名映射，端点就能直接顶替那四个 RPC：客户端只改 URL，body 一个字不用动。
 *
 * 只在短名缺席时才看长名，所以两种写法混发也不会打架。`p_owner` / `p_voter` / `p_author_id` 这类
 * 自报身份字段**不映射**：身份只认 token。
 */
const PARAM_ALIASES = {
  title: ["p_title"],
  body: ["p_body"],
  author: ["p_author"],
  category: ["p_category"],
  tags: ["p_tags"],
  postId: ["p_post_id"],
  commentId: ["p_comment_id"],
  returnBoost: ["p_return_boost"],
  replyToId: ["p_reply_to_id"],
  // 0025：改帖 / 删帖 / 删回帖都按 `p_id` 认目标；`p_like` 只有点赞那条用。
  id: ["p_id"],
  // 撤 boost 认的是 boost 自己的 id（原文签名 `(p_boost_id, p_token)`），不是帖子 id。
  boostId: ["p_boost_id"],
  like: ["p_like"],
  amount: ["p_amount_yuan", "p_amount"],
  kind: ["p_kind"],
  name: ["p_name"],
  note: ["p_note"],
  anonymous: ["p_anonymous"],
};

function normalizePayload(payload) {
  if (payload === null || typeof payload !== "object" || Array.isArray(payload)) return payload;
  const normalized = { ...payload };
  for (const [canonical, aliases] of Object.entries(PARAM_ALIASES)) {
    if (normalized[canonical] !== undefined && normalized[canonical] !== null) continue;
    const alias = aliases.find((name) => normalized[name] !== undefined && normalized[name] !== null);
    if (alias !== undefined) normalized[canonical] = normalized[alias];
  }
  if (normalized.replyToId === 0 || normalized.replyToId === "0") normalized.replyToId = null;
  return normalized;
}

/** 三态布尔：`true` / `false` 之外还认 1 / 0 与 "true"/"false"。读不懂返回 null。 */
function parseBool(value) {
  if (value === undefined || value === null) return undefined;
  if (typeof value === "boolean") return value;
  if (value === 1 || value === 0) return value === 1;
  if (typeof value === "string") {
    const text = value.trim().toLowerCase();
    if (text === "true" || text === "1" || text === "yes") return true;
    if (text === "false" || text === "0" || text === "no") return false;
  }
  return null;
}

/** 金额：接受 JSON 数字与数字字符串；读不懂返回 null（调用方转 400）。 */
function parseAmount(value) {
  if (value === undefined || value === null) return 0;
  if (typeof value === "number" && Number.isFinite(value)) return value;
  if (typeof value === "string" && value.trim() !== "") {
    const parsed = Number(value);
    return Number.isFinite(parsed) ? parsed : null;
  }
  return null;
}

/** 标签：去空、去重、每个截 20 字、最多 5 个 —— 与 `post_add` 里那段 array(...) 一致，多的直接丢。 */
function normalizeTags(tags) {
  const seen = new Set();
  const result = [];
  for (const tag of tags) {
    const text = leftChars(String(tag).trim(), MAX_TAG_LENGTH);
    if (text === "" || seen.has(text)) continue;
    seen.add(text);
    result.push(text);
    if (result.length >= MAX_TAGS) break;
  }
  return result;
}

function parsePostPayload(payload) {
  for (const field of ["title", "body", "author", "category"]) {
    if (payload[field] !== undefined && payload[field] !== null && typeof payload[field] !== "string") {
      return { field };
    }
  }
  let tags = [];
  if (payload.tags !== undefined && payload.tags !== null) {
    if (!Array.isArray(payload.tags) || payload.tags.some((tag) => typeof tag !== "string")) {
      return { field: "tags" };
    }
    tags = normalizeTags(payload.tags);
  }
  // `p_id` 有值 = 改自己已有的一条（`post_update`），没有 = 新发（`post_add`）。两条路字段同形，
  // 只有「标题不能空」的时机不同，所以在入口处按这一个键分流。
  let id = null;
  if (payload.id !== undefined && payload.id !== null) {
    id = parseId(payload.id);
    if (!id) return { field: "id" };
  }
  return {
    value: {
      id,
      title: leftChars((payload.title ?? "").trim(), MAX_TITLE_LENGTH),
      // 正文只截不 trim：btrim 只用在 100 字门槛那一次判断上，存下去的是原文（与原函数一致）。
      body: leftChars(payload.body ?? "", MAX_POST_BODY_LENGTH),
      author: leftChars((payload.author ?? "").trim(), MAX_AUTHOR_LENGTH),
      category: leftChars((payload.category ?? "").trim(), MAX_CATEGORY_LENGTH),
      tags,
    },
  };
}

/** 点赞：`p_post_id` + `p_like`（缺省就是 `true`，原函数的默认值）。 */
function parseLikePayload(payload) {
  const postId = parseId(payload.postId);
  if (!postId) return { field: "postId" };
  const like = parseBool(payload.like);
  if (like === null) return { field: "like" };
  return { value: { postId, like: like !== false } };
}

/** 删帖 / 删回帖：只认目标 id（原函数签名就是 `(p_id, p_token)`）。 */
function parseDeletePayload(payload) {
  const id = parseId(payload.id);
  if (!id) return { field: "id" };
  return { value: { id } };
}

function parseCommentPayload(payload) {
  const postId = parseId(payload.postId);
  if (!postId) return { field: "postId" };
  if (payload.body !== undefined && payload.body !== null && typeof payload.body !== "string") {
    return { field: "body" };
  }
  if (payload.author !== undefined && payload.author !== null && typeof payload.author !== "string") {
    return { field: "author" };
  }
  let replyToId = null;
  if (payload.replyToId !== undefined && payload.replyToId !== null) {
    replyToId = parseId(payload.replyToId);
    if (!replyToId) return { field: "replyToId" };
  }
  return {
    value: {
      postId,
      body: leftChars((payload.body ?? "").trim(), MAX_COMMENT_LENGTH),
      author: leftChars((payload.author ?? "").trim(), MAX_AUTHOR_LENGTH),
      replyToId,
    },
  };
}

function parseBoostPayload(payload, forComment) {
  const postId = parseId(payload.postId);
  if (!postId) return { field: "postId" };
  const commentId = forComment ? parseId(payload.commentId) : null;
  if (forComment ? !commentId : payload.commentId != null) return { field: "commentId" };
  if (payload.body !== undefined && payload.body !== null && typeof payload.body !== "string") {
    return { field: "body" };
  }
  if (payload.author !== undefined && payload.author !== null && typeof payload.author !== "string") {
    return { field: "author" };
  }
  return {
    value: {
      postId,
      commentId,
      returnBoost: payload.returnBoost === true,
      body: (payload.body ?? "").trim(),
      author: leftChars((payload.author ?? "").trim(), MAX_AUTHOR_LENGTH),
    },
  };
}

/** 撤 boost：只认目标 boost 的 id（原文签名就是 `(p_boost_id, p_token)`）。 */
function parseBoostDeletePayload(payload, forComment = false) {
  const boostId = parseId(payload.boostId);
  if (!boostId || (forComment && !Number.isSafeInteger(Number(boostId)))) {
    return { field: "boostId" };
  }
  return { value: { boostId } };
}

function parseSponsorPayload(payload) {
  const amount = parseAmount(payload.amount);
  if (amount === null) return { field: "amount" };
  if (payload.kind !== undefined && payload.kind !== null && typeof payload.kind !== "string") {
    return { field: "kind" };
  }
  if (payload.name !== undefined && payload.name !== null && typeof payload.name !== "string") {
    return { field: "name" };
  }
  if (payload.note !== undefined && payload.note !== null && typeof payload.note !== "string") {
    return { field: "note" };
  }
  const anonymous = parseBool(payload.anonymous);
  if (anonymous === null) return { field: "anonymous" };

  let kind = String(payload.kind ?? "money").trim().toLowerCase();
  if (kind !== "money" && kind !== "ai" && kind !== "other") kind = "money";

  return {
    value: {
      amount,
      kind,
      name: leftChars((payload.name ?? "").trim(), MAX_SPONSOR_NAME_LENGTH),
      note: leftChars((payload.note ?? "").trim(), MAX_SPONSOR_NOTE_LENGTH),
      anonymous: anonymous === true,
    },
  };
}

/**
 * 目标帖子：本机权威表优先，其次投影。投影表可能还没建（0011 只建本机那张），读失败当没有。
 * 墓碑先查：删掉的帖子对本机行是硬删，对投影那一行只是一行墓碑，必须在这里当成不存在。
 * 返回 `{id, locked}` 或 null。
 */
async function findPost(env, postId) {
  const deleted = await baselineFirst(env, TOMBSTONE_LOOKUP_SQL, ["post", postId]);
  if (deleted) return null;
  const local = await baselineFirst(env, POST_LOCAL_SQL, [postId]);
  if (local) return local;
  return baselineFirst(env, POST_SNAPSHOT_SQL, [postId]);
}

/** 发一帖：`{id}` / `null`（标题空）/ `{ok:false,error}`（水帖、一分钟一帖）。 */
async function addPost(env, identity, parsed, now) {
  if (parsed.title === "") return literalReply("null");

  // 顺序照原函数：先 100 字闸，再按身份的 60 秒闸。
  if (charCount(parsed.body.trim()) <= POST_BODY_MIN_CHARS) {
    return refusal({ error: "正文太短，至少写满 100 字再发" });
  }

  const last = await baselineFirst(env, POST_LAST_SQL, [identity.userId]);
  const lastPost = last?.last_post === undefined || last?.last_post === null ? "" : String(last.last_post);
  if (lastPost !== "" && lastPost > canonicalUtc(now - POST_COOLDOWN_SECONDS * 1000)) {
    return refusal({ error: "刚发过一帖，等一分钟再发" });
  }

  const createdAt = canonicalUtc(now);
  const tags = JSON.stringify(parsed.tags);
  for (let attempt = 0; attempt < ID_ATTEMPTS; attempt += 1) {
    const id = newLocalId(now);
    try {
      const result = await env.DB.prepare(POST_INSERT_SQL)
        .bind(id, parsed.title, parsed.body, parsed.author, identity.userId, parsed.category, tags, createdAt, createdAt)
        .run();
      if (Number(result?.meta?.changes ?? 0) === 1) return reply({ id: Number(id) }, 200);
    } catch {
      // id 撞了或约束拒绝：换个随机尾巴重试，超次数就报失败（不吞成 200）。
    }
  }
  return reply({ error: "write_failed" }, 503);
}

/** 回一帖：`{id, comments, reply_to_id, reply_to_author}`，`comments` 是回完之后的回帖总数。 */
async function addPostComment(env, identity, parsed, now, ctx = null) {
  const target = await findPost(env, parsed.postId);
  if (!target) return refusal({ error: "这个帖子不在了" });
  if (Number(target.locked ?? 0) === 1) return refusal({ error: "这个帖子已经锁了，回不了" });
  if (parsed.body === "") return refusal({ error: "回帖不能是空的" });

  // 引用目标必须属于同一条帖子；对不上就当没带（引用是附加信息，不值得为它扔掉整条回帖）。
  let replyToId = null;
  let replyToAuthor = "";
  let replyTarget = null;
  if (parsed.replyToId) {
    const quoted = (await baselineFirst(env, COMMENT_REPLY_LOCAL_SQL, [parsed.replyToId, parsed.postId]))
      ?? (await baselineFirst(env, COMMENT_REPLY_SNAPSHOT_SQL, [parsed.replyToId, parsed.postId]));
    if (quoted) {
      replyToId = String(quoted.id);
      replyToAuthor = leftChars(quoted.author ?? "", MAX_AUTHOR_LENGTH);
      replyTarget = quoted;
    }
  }

  const createdAt = canonicalUtc(now);
  for (let attempt = 0; attempt < ID_ATTEMPTS; attempt += 1) {
    const id = newLocalId(now);
    try {
      const result = await env.DB.prepare(COMMENT_INSERT_SQL)
        .bind(id, parsed.postId, parsed.body, parsed.author, identity.userId, replyToId, replyToAuthor, createdAt)
        .run();
      if (Number(result?.meta?.changes ?? 0) !== 1) continue;
      // 收藏通知只处理顶层回帖；直接回复邮件发给被回复楼层的作者，失败不影响回帖本身。
      const jobs = [];
      if (!replyTarget) {
        jobs.push(notifyFavoriteItemComment(env, {
          kind: "post",
          itemId: parsed.postId,
          author: parsed.author || identity.displayName || `#${identity.userId}`,
          body: parsed.body,
          excludeUserId: identity.userId,
          now,
        }));
      } else {
        jobs.push(notifyCommentReply(env, {
          kind: "post",
          target: parsed.postId,
          parentAuthorId: replyTarget.author_id,
          parentAuthor: replyTarget.author,
          parentBody: replyTarget.body,
          replyAuthorId: identity.userId,
          replyAuthor: parsed.author || identity.displayName || `#${identity.userId}`,
          replyBody: parsed.body,
        }, typeof env.sendMail === "function" ? { sendMail: env.sendMail } : {}));
      }
      const job = Promise.all(jobs.map((task) => task.catch(() => ({ ok: false }))));
      if (ctx && typeof ctx.waitUntil === "function") ctx.waitUntil(job);
      else await job;
      const local = await baselineFirst(env, COMMENT_COUNT_SQL, [parsed.postId]);
      const base = await baselineFirst(env, POST_SNAPSHOT_COMMENTS_SQL, [parsed.postId]);
      const comments = Number(base?.comments ?? 0) + Number(local?.total ?? 0);
      return reply({
        id: Number(id),
        comments,
        reply_to_id: replyToId === null ? null : Number(replyToId),
        reply_to_author: replyToAuthor,
      }, 200);
    } catch {
      // 同上：撞 id 就重试，写不进去就报失败。
    }
  }
  return reply({ error: "write_failed" }, 503);
}

/** 旧端只收成功标志。新端可直接合并这条公开记录，不必等下一次网络回读。 */
function boostCreated(parsed, id, authorId, createdAt) {
  if (!parsed.returnBoost) return reply({ ok: true }, 200);
  return reply({
    ok: true,
    boost: {
      id,
      post_id: parsed.postId,
      ...(parsed.commentId ? { comment_id: parsed.commentId } : {}),
      body: parsed.body,
      author: parsed.author,
      author_id: authorId,
      created_at: createdAt,
    },
  }, 200);
}

/** 仅在条件插入没有落行时，区分目标不可用与本人重复操作。 */
async function commentBoostRefusal(env, identity, parsed) {
  const post = await env.DB.prepare(POST_VIEW_SQL).bind(parsed.postId).first();
  if (!post) return refusal({ reason: "no_post" });
  if (Number(post.locked) === 1) return refusal({ reason: "locked" });
  const comment = await env.DB.prepare(COMMENT_VIEW_SQL).bind(parsed.commentId).first();
  if (!comment || String(comment.post_id ?? "") !== String(parsed.postId)) {
    return refusal({ reason: "no_comment" });
  }
  if (String(comment.author_id ?? "") === String(identity.userId)) {
    return refusal({ reason: "own_comment" });
  }
  return refusal({ reason: "already" });
}

async function addPostBoost(env, identity, parsed, now) {
  if (!parsed.commentId) {
    const target = await findPost(env, parsed.postId);
    if (!target) return refusal({ reason: "no_post" });
    if (Number(target.locked) === 1) return refusal({ reason: "locked" });
  }
  if (parsed.body === "") return refusal({ reason: "empty" });
  if (charCount(parsed.body) > MAX_BOOST_LENGTH) return refusal({ reason: "too_long" });

  // 投影里已经有这一条 = 他在 Supabase 时代顶过：唯一索引的语义要跨两边一起成立。
  if (!parsed.commentId) {
    const seen = await baselineFirst(env, BOOST_SNAPSHOT_SQL, [parsed.postId, identity.userId]);
    if (seen) return refusal({ reason: "already" });
  }

  const createdAt = canonicalUtc(now);
  for (let attempt = 0; attempt < ID_ATTEMPTS; attempt += 1) {
    const id = newLocalId(now);
    try {
      const statement = parsed.commentId
        ? env.DB.prepare(COMMENT_BOOST_INSERT_SQL).bind(
            id, parsed.body, parsed.author, identity.userId, createdAt, parsed.commentId, parsed.postId, identity.userId,
          )
        : env.DB.prepare(BOOST_INSERT_SQL).bind(id, parsed.postId, parsed.body, parsed.author, identity.userId, createdAt);
      const result = await statement.run();
      if (Number(result?.meta?.changes) === 1) return boostCreated(parsed, id, identity.userId, createdAt);
      if (parsed.commentId) return commentBoostRefusal(env, identity, parsed);
      return refusal({ reason: "already" });
    } catch {
      // 撞 id 就重试。
    }
  }
  return reply({ error: "write_failed" }, 503);
}

async function deleteCommentBoost(env, identity, parsed) {
  const target = await env.DB.prepare(COMMENT_BOOST_OWNER_SQL).bind(parsed.boostId).first();
  if (target && String(target.author_id ?? "") !== String(identity.userId)) {
    return forbidden("只能撤掉自己发的 boost");
  }
  if (target) await env.DB.prepare(COMMENT_BOOST_DELETE_SQL).bind(parsed.boostId, identity.userId).run();
  return reply({ ok: true }, 200);
}

/**
 * 撤掉自己发的那条 boost（`post_boost_delete`）：`{ok:true}` / 越权 403 / `{ok:false,reason:'not_found'}`。
 *
 * 与「改帖 / 删帖」同一套鉴权口径：**只认 token 解析出来的身份**（客户端自报的 `p_author_id` 一概不看），
 * 行不归我就 403 + 一句话（客户端那一支靠 `edgeWroteOwnContent` 把这句话显示出来）。
 *
 * 幂等：「这条 boost 已经不在了」与「本来就是我的、刚撤过」在这一次删除之后长得一模一样，所以
 * 两边都查不到就回 `ok: true` —— 重复点两下不该给用户看一个失败。
 *
 * 投影（`post_boosts_snapshot`）里的历史 boost（0034 起）：投影表是整表覆盖的，删不动，所以
 * 按主人的身份在 `post_boost_hidden_overlay` 里按一行，`post_boosts_visible` 据此滤掉它 ——
 * 与本机行一样立刻从详情里消失，下一轮投影导回来也不会复活。归属校验照旧：投影行的
 * `author_id` 必须就是当前身份，否则 403（那一步在写 overlay 之前，越权的一行都不会落下）。
 */
async function deletePostBoost(env, identity, parsed, now) {
  const local = await baselineFirst(env, BOOST_LOCAL_OWNER_SQL, [parsed.boostId]);
  const target = local ?? (await baselineFirst(env, BOOST_SNAPSHOT_OWNER_SQL, [parsed.boostId]));
  if (target && String(target.author_id ?? "") !== String(identity.userId)) {
    return forbidden("只能撤掉自己发的 boost");
  }
  if (local) {
    await env.DB.prepare(BOOST_LOCAL_DELETE_SQL).bind(parsed.boostId, identity.userId).run();
    return reply({ ok: true }, 200);
  }
  if (target) {
    // 投影里的历史 boost：写一行 overlay，视图那边就不再有它了。
    await env.DB.prepare(BOOST_OVERLAY_INSERT_SQL)
      .bind(parsed.boostId, identity.userId, canonicalUtc(now))
      .run();
    return reply({ ok: true }, 200);
  }
  // 两边都没有：刚撤过、或者本来就不在 —— 同一种终态，回 ok。
  return reply({ ok: true }, 200);
}

/** 记一笔赞助：`{id, duplicate}` / `null`（金额记成 0 的 money 那一笔）。 */
async function addSponsorEntry(env, identity, parsed, now) {
  // `ai` / `other` 不带钱，金额一律按 0；`money` 夹在 0..上限，并保留两位（8.8 记成 8.8，别让浮点尾巴进榜）。
  const amount = parsed.kind === "money"
    ? Math.round(Math.min(Math.max(parsed.amount, 0), MAX_SPONSOR_AMOUNT) * 100) / 100
    : 0;
  if (parsed.kind === "money" && amount === 0) return literalReply("null");

  const since = canonicalUtc(now - DUPLICATE_WINDOW_SECONDS * 1000);
  const duplicate = (await baselineFirst(env, SPONSOR_DUPLICATE_LOCAL_SQL, [identity.userId, parsed.kind, amount, since]))
    ?? (await baselineFirst(env, SPONSOR_DUPLICATE_SNAPSHOT_SQL, [identity.userId, parsed.kind, amount, since]));
  if (duplicate) return reply({ id: Number(duplicate.id), duplicate: true }, 200);

  const createdAt = canonicalUtc(now);
  for (let attempt = 0; attempt < ID_ATTEMPTS; attempt += 1) {
    const id = newLocalId(now);
    try {
      const result = await env.DB.prepare(SPONSOR_INSERT_SQL)
        .bind(id, identity.userId, parsed.name, amount, parsed.kind, parsed.note, parsed.anonymous ? 1 : 0, createdAt)
        .run();
      if (Number(result?.meta?.changes ?? 0) === 1) return reply({ id: Number(id), duplicate: false }, 200);
    } catch {
      // 撞 id 就重试。
    }
  }
  return reply({ error: "write_failed" }, 503);
}

/**
 * 我提交过的赞助：数组，每项 `{id, amount_yuan, amount_exact, kind, hidden, created_at}`，最近的在前。
 *
 * 逐条照 `sponsor_mine`（20261128100000 那一版）：只认 token 解析出来的身份（客户端自报的 `p_owner`
 * 一律不看），`amount_yuan` 是向下取整的整数给旧客户端，`amount_exact` 才是带小数的那一份。
 * 两支合起来才是原文那一张表：本机权威表（含已撤掉的）+ 投影（Supabase 时代记的，刷新时已滤掉隐藏行）。
 */
async function listMySponsorEntries(env, identity) {
  const local = await baselineAll(env, SPONSOR_MINE_LOCAL_SQL, [identity.userId, SPONSOR_MINE_LIMIT]);
  const snapshot = local.length >= SPONSOR_MINE_LIMIT
    ? []
    : await baselineAll(env, SPONSOR_MINE_SNAPSHOT_SQL, [identity.userId, SPONSOR_MINE_LIMIT]);
  // 投影里被 overlay 按住的那些：0031 之后 hide 能真的生效，但它们仍属于我，要带着 hidden = true 出现。
  const suppressed = new Set(snapshot.length === 0
    ? []
    : (await baselineAll(env, SPONSOR_OVERLAY_OWNER_SQL, [identity.userId])).map((row) => String(row.source_id)));

  // 同一个 id 两边都在时以本机为准（本机是权威写入点，投影只是它的过去）。
  const byId = new Map();
  for (const row of local) {
    byId.set(String(row.id), mineRow(row, Number(row.hidden ?? 0) === 1));
  }
  for (const row of snapshot) {
    const id = String(row.id);
    if (byId.has(id)) continue;
    byId.set(id, mineRow(row, suppressed.has(id)));
  }

  const rows = [...byId.values()]
    // 原文 `order by t.created_at desc`：created_at 是定长 UTC，字符串比较就是时间比较。
    .sort((a, b) => (a.created_at === b.created_at ? 0 : a.created_at < b.created_at ? 1 : -1))
    .slice(0, SPONSOR_MINE_LIMIT);
  return reply(rows, 200);
}

/** 一行 `mine` 的回包形状（原文 `jsonb_build_object` 的五个键，一个不多一个不少）。 */
function mineRow(row, hidden) {
  const amount = Number(row.amount_yuan ?? 0);
  return {
    id: Number(row.id),
    // 原文 `floor(amount_yuan)::bigint`：旧客户端把这一格读成 Int。
    amount_yuan: Math.floor(amount),
    // 投影表的 amount_exact 单独存了小数；本机表的 amount_yuan 本身就是两位小数。
    amount_exact: Number(row.amount_exact ?? amount),
    kind: String(row.kind ?? "money"),
    hidden,
    created_at: String(row.created_at ?? ""),
  };
}

/**
 * 摘掉我自己的那一笔：回 JSON 布尔，`true` = 这一笔现在不显示了。
 *
 * 只翻 `hidden`（账只标"不显示"，不抹行），owner 不符就一行都不动、回 `false` —— 照原文
 * `update … where id = p_id and owner = who; return found;`。这里**不是** 403：与「改别人的帖子」
 * 不同，摘一笔的答案本来就是一个布尔，客户端读的也是 `jsonPrimitive.booleanOrNull`。
 * 已经在榜外（hidden = 1）的行再摘一次回 `true`：重复点击不该变成失败。
 *
 * 三段（0031）：本机 UPDATE 命中 → true；否则查投影里这一笔归谁，归我就在 overlay 里按一行 → true；
 * 都不是（别人的账 / 根本没有这一笔）→ false。投影那一半必须走 overlay：投影表是整表覆盖，
 * 本机 UPDATE 一行都碰不到，视图也不会自己知道"这一笔被谁摘了"。
 */
async function hideSponsorEntry(env, identity, parsed, now) {
  const result = await env.DB.prepare(SPONSOR_HIDE_SQL).bind(parsed.id, identity.userId).run();
  if (Number(result?.meta?.changes ?? 0) > 0) return literalReply("true");

  // 投影里那一笔：认主人，认领才写 overlay。不是我的账就照原文回 false（原函数 found = false）。
  const legacy = await baselineFirst(env, SPONSOR_SNAPSHOT_OWNER_SQL, [parsed.id]);
  if (legacy) {
    if (String(legacy.owner ?? "") !== String(identity.userId)) return literalReply("false");
    await env.DB.prepare(SPONSOR_OVERLAY_INSERT_SQL)
      .bind(parsed.id, identity.userId, canonicalUtc(now))
      .run();
    return literalReply("true");
  }

  const owned = await baselineFirst(env, SPONSOR_OWNED_HIDDEN_SQL, [parsed.id, identity.userId]);
  return literalReply(owned && Number(owned.hidden ?? 0) === 1 ? "true" : "false");
}

/**
 * 点赞 / 取消点赞：`{likes, mine_like}`；认不出身份、帖子不在了都是 `{ok:false,error}`。
 *
 * 0050 起取消是 `active = 0`（保留旧赞的基线标记），重复点赞是 `active = 1` 幂等 UPSERT。
 * 赞数直接回读 `posts_visible`（它的口径是「快照 + sum(active − baseline_present)」），
 * 不再按 changes 做加减 —— 置 0 的行重放取消时 changes 仍是 1，靠它算会多减一次。
 */
async function likePost(env, identity, parsed, now) {
  const target = await baselineFirst(env, POST_VIEW_SQL, [parsed.postId]);
  if (!target) return refusal({ error: "这个帖子不在了" });

  if (parsed.like) {
    await env.DB.prepare(LIKE_INSERT_SQL)
      .bind(parsed.postId, identity.userId, canonicalUtc(now))
      .run();
  } else {
    await env.DB.prepare(LIKE_DELETE_SQL).bind(parsed.postId, identity.userId).run();
  }

  // 写后回读视图，按同一个口径回答（重复取消 / 重复点赞都不会让计数漂移）。
  const after = await baselineFirst(env, POST_VIEW_SQL, [parsed.postId]);
  // `mine_like` 就是这次请求之后的状态：赞成功（或本来就赞过）是 true，取消是 false。
  return reply({
    likes: Math.max(0, Number(after?.likes ?? target.likes ?? 0)),
    mine_like: parsed.like,
  }, 200);
}

/**
 * 改帖：只有作者本人能改，锁住的不给改（`post_update` 的两条闸）。
 *
 * 与发帖的差别（逐条照原文）：**没有 100 字门槛**（正文只 `left(…, 8000)`）、没有 60 秒一帖的闸
 * （改成 10 次/分钟）、不动 `author_id`、保留 `created_at`、刷 `updated_at`。
 *
 * 本机行直接改；投影里的历史帖改不动（整表覆盖），新值放进 `content_edits`，由 0025 的视图盖上去。
 */
async function updatePost(env, identity, parsed, now) {
  // 原函数顺序：先标题空，再看帖子在不在，然后作者、锁。
  if (parsed.title === "") return refusal({ error: "标题不能空" });

  const target = await baselineFirst(env, POST_VIEW_SQL, [parsed.id]);
  if (!target) return refusal({ error: "这个帖子不在了" });
  if (String(target.author_id ?? "") !== String(identity.userId)) {
    return forbidden("只有作者本人能改");
  }
  if (Number(target.locked ?? 0) === 1) return refusal({ error: "这条帖子已经锁了，改不了" });

  const updatedAt = canonicalUtc(now);
  const tagsJson = JSON.stringify(parsed.tags);
  const local = await env.DB.prepare(POST_UPDATE_SQL).bind(
    parsed.title, parsed.body, parsed.author, parsed.category, tagsJson, updatedAt,
    parsed.id, identity.userId,
  ).run();

  if (Number(local?.meta?.changes ?? 0) === 0) {
    // 本机没有这一行 = 投影里的历史帖：值放覆盖表（缺一格就不覆盖，视图用 coalesce）。
    const payload = JSON.stringify({
      title: parsed.title,
      body: parsed.body,
      author: parsed.author,
      category: parsed.category,
      tags_json: tagsJson,
      updated_at: updatedAt,
    });
    await env.DB.prepare(EDIT_UPSERT_SQL).bind(parsed.id, payload, identity.userId, updatedAt).run();
  }

  return reply({ ok: true, id: Number(parsed.id) }, 200);
}

/**
 * 删一帖：只有作者本人能删，回帖与赞跟着走（原表是 FK cascade）。
 *
 * 本机行硬删（与原函数一致）；再写一行墓碑挡投影那一支 —— `posts_snapshot` 下一轮导入还会把它
 * 带回来，不挡就是「删完还在列表里」。
 */
async function deletePost(env, identity, parsed, now) {
  const target = await baselineFirst(env, POST_VIEW_SQL, [parsed.id]);
  if (!target) return refusal({ error: "这个帖子不在了" });
  if (String(target.author_id ?? "") !== String(identity.userId)) {
    return forbidden("只有作者本人能删");
  }

  const createdAt = canonicalUtc(now);
  await env.DB.prepare(POST_LOCAL_DELETE_SQL).bind(parsed.id, identity.userId).run();
  await env.DB.prepare(POST_LIKES_PURGE_SQL).bind(parsed.id).run();
  await env.DB.prepare(POST_BOOSTS_PURGE_SQL).bind(parsed.id).run();
  // 楼层一起带走：帖子进不去了，那些回复不该再出现在 `/api/v1/post-comments` 的任何一页里。
  await env.DB.prepare(TOMBSTONE_LOCAL_COMMENTS_SQL).bind(createdAt, parsed.id).run();
  await env.DB.prepare(TOMBSTONE_SNAPSHOT_COMMENTS_SQL).bind(createdAt, parsed.id).run();
  await env.DB.prepare(TOMBSTONE_SQL).bind("post", parsed.id, identity.userId, createdAt).run();

  return reply({ ok: true }, 200);
}

/** 删一条回帖：只有作者本人能删；本机行硬删 + 墓碑（挡投影那一支）。 */
async function deletePostComment(env, identity, parsed, now) {
  const target = await baselineFirst(env, COMMENT_VIEW_SQL, [parsed.id]);
  if (!target) return refusal({ error: "这条回帖不在了" });
  if (String(target.author_id ?? "") !== String(identity.userId)) {
    return forbidden("只有作者本人能删");
  }

  const createdAt = canonicalUtc(now);
  await env.DB.prepare(COMMENT_LOCAL_DELETE_SQL).bind(parsed.id, identity.userId).run();
  await env.DB.prepare(TOMBSTONE_SQL).bind("post_comment", parsed.id, identity.userId, createdAt).run();

  return reply({ ok: true }, 200);
}

/**
 * 帖子域写路由的入口。
 *
 * 返回 null 表示「这条请求不归我」：GET/HEAD、以及不认识的路径。GET/HEAD 一律交出去，
 * 好让 index.js 把读请求（快照读侧）照旧接走。
 */
export async function postWrite(request, env, ctx = null) {
  const { pathname } = new URL(request.url);
  const entry = ROUTES.get(pathname);
  if (!entry) return null;
  if (request.method === "GET" || request.method === "HEAD") return null;
  const route = entry[request.method.toLowerCase()];
  if (!route) return reply({ error: "method_not_allowed" }, 405, { Allow: entry.allow });

  if (!hasD1(env)) return reply({ error: "service_unavailable" }, 503);
  if (!identityConfigured(env)) return reply({ error: "identity_not_configured" }, 503);

  if (!request.headers.get("Content-Type")?.toLowerCase().startsWith("application/json")) {
    return reply({ error: "unsupported_media_type" }, 415);
  }

  const parsedBody = await readJson(request);
  if (parsedBody.tooLarge) return reply({ error: "payload_too_large" }, 413);
  if (parsedBody.invalid) return reply({ error: "invalid_json" }, 400);
  const payload = normalizePayload(parsedBody.value);
  if (payload === null || typeof payload !== "object" || Array.isArray(payload)) {
    return reply({ error: "invalid_body", field: "body" }, 400);
  }

  let identity;
  try {
    identity = await resolveIdentity(request, env);
  } catch {
    return reply({ error: "identity_not_configured" }, 503);
  }
  if (!identity) return reply({ error: "identity_required" }, 401);

  try {
    if (await isBanned(env, identity.userId)) return reply({ error: "banned" }, 403);
  } catch {
    // 封禁表读不出来就当没封：写侧不该因为一张附表挂掉而整片写不进去。
  }

  const validated = route.action === "post"
    ? parsePostPayload(payload)
    : route.action === "comment"
      ? parseCommentPayload(payload)
      : route.action === "boost"
        ? parseBoostPayload(payload, route.comment)
        : route.action === "like"
          ? parseLikePayload(payload)
          : route.action === "sponsor"
            ? parseSponsorPayload(payload)
            : route.action === "sponsorMine"
              // `sponsor_mine` 没有入参：原文只有 `p_token`，而身份只认请求头，正文可以整个是 `{}`。
              ? { value: {} }
              // 撤 boost 认的是 boost 自己的 id（`p_boost_id`），不是帖子 id。
              : route.action === "boostDelete"
                ? parseBoostDeletePayload(payload, route.comment)
                : parseDeletePayload(payload);
  if (validated.field) return invalid(validated.field);

  const now = Date.now();
  // 改帖与发帖同一个路径，但额度是两条：原文 `post_add` 3/min（防刷屏）、`post_update` 10/min
  // （改字不是刷屏，但也不能不设防 —— 一个人能把同一帖反复改来触发别人的刷新）。
  const bucket = route.action === "post" && validated.value.id ? "post_update" : route.bucket;
  try {
    const retryAfter = await throttle(env, bucket, [
      `principal:${identity.userId}`,
      `ip:${clientIp(request)}`,
    ], now);
    if (retryAfter > 0) return reply({ error: "rate_limited", retryAfter }, 429);
  } catch {
    return reply({ error: "service_unavailable" }, 503);
  }

  try {
    // `p_id` 有值 = 改帖，没有 = 新发（同一个路径、同一组字段，这是客户端现在唯一的形状）。
    if (route.action === "post") {
      return validated.value.id
        ? await updatePost(env, identity, validated.value, now)
        : await addPost(env, identity, validated.value, now);
    }
    if (route.action === "comment") return await addPostComment(env, identity, validated.value, now, ctx);
    if (route.action === "boost") return await addPostBoost(env, identity, validated.value, now);
    if (route.action === "boostDelete" && route.comment) return await deleteCommentBoost(env, identity, validated.value);
    if (route.action === "boostDelete") return await deletePostBoost(env, identity, validated.value, now);
    if (route.action === "like") return await likePost(env, identity, validated.value, now);
    if (route.action === "postDelete") return await deletePost(env, identity, validated.value, now);
    if (route.action === "commentDelete") return await deletePostComment(env, identity, validated.value, now);
    // 赞助墙的两个用户动作：`mine` 只读、`hide` 只翻 `hidden` 那一列（都不碰别人的行）。
    if (route.action === "sponsorMine") return await listMySponsorEntries(env, identity);
    if (route.action === "sponsorHide") return await hideSponsorEntry(env, identity, validated.value, now);
    return await addSponsorEntry(env, identity, validated.value, now);
  } catch {
    return reply({ error: "write_failed" }, 503);
  }
}
