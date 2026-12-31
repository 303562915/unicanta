/**
 * 消息中心（通知）读侧：**不落通知明细表**，全部在查询时用 D1 里已有的权威表现算。
 *
 * 为什么现算而不是写钩子：历史上一张表被多个会话同时改，写坏过；而且「发通知」的钩子要插进
 * 评论 / 点赞 / 投票 / 回帖 / 顶帖五个写模块里，任何一个漏掉就少一类通知，而且旧数据没有通知行。
 * 现算的代价是读侧多几条有界查询，收益是**永远不会少、也不会多**——通知就是内容本身。
 *
 * 五类来源（每类都在 `created_at` 倒序上分页，且都带等值条件，不整表扫）：
 *   reply          有人回了我写的评论（本地 `comments` 与上游影子 `community_comments_shadow` 同线程）
 *   plan_comment   有人在我传的方案下评论（`plans` ∪ `plans_snapshot` 按 owner 收窄）
 *   comment_heart  有人赞了我写的评论（`comment_likes` × 我的评论，按评论聚合）
 *   plan_heart     有人认同了我传的方案（`plan_votes` × 我的方案，按方案聚合）
 *   post_reply     有人回了我写的帖（`post_comments` ∪ `post_comments_snapshot`）
 *   post_boost     有人顶了我写的帖（`post_boosts` ∪ `post_boosts_snapshot`）
 *
 * 形状照 Supabase 的 `public.inbox_page` / `inbox_summary_kinds`（原文：
 * `server/supabase/migrations/20261203050000_inbox_ref.sql` 与
 * `20261121140000_inbox_seen_by_kind.sql`），键名一字不改，因为客户端已经有解析器
 * （`PlanRepository.inboxPage` / `inboxSummary`）：`src, src_id, kind, target, title, body,
 * parent_body, actor, actor_name, likes, created_at, ref`。空结果就是 `[]`，也就是客户端
 * `Page.EMPTY` 的形状。
 *
 * 分页两种都支持，因为两种都有人用：
 *   * `offset` + `per_source`：与 `inbox_page(p_per_source, p_offset)` 逐字对应，每类各取一窗；
 *   * `before`：跨类合并后的游标（`created_at < before`），给「往下翻一屏」用。
 *
 * D1 里没有 `canta_users`，所以「我」只有两件事可认：`identity_principal.user_id`（数字身份号，
 * 本地写入的行都按它存 author_id/voter/owner）与 `identity_principal.display_name`（0022 之前同步进来的
 * 影子评论只有名字，没有 id）。影子行现在优先按 `author_id` 认，显示名只兜底认不出 id 的那批老行。
 */
import { identityConfigured, resolveIdentity, IdentityNotConfiguredError } from "./identity.js";

/** 六类来源的线上名字。前四个是客户端的 `InboxKind` / `inbox_page.src`，后两个是本轮新增。 */
export const INBOX_KINDS = Object.freeze([
  "reply",
  "plan_comment",
  "comment_heart",
  "plan_heart",
  "post_reply",
  "post_boost",
]);

/**
 * 默认返回哪几类：只有客户端认识的四个。
 *
 * 帖子域那两类（`post_reply` / `post_boost`）**必须显式指定**才会出现：客户端的
 * `InboxKind.of(src)` 把认不出来的 src 当 `REPLY` 读，行里 `kind` 又是 `post`，
 * 客户端拿到会画成一条打不开的「回复」。摘要里它们各占一个键，等客户端认识这两个名字再接。
 */
export const CLIENT_KINDS = Object.freeze(["reply", "plan_comment", "comment_heart", "plan_heart"]);

const PAGE_KEYS = new Set(["kind", "before", "limit", "offset", "per_source", "meta"]);
const SUMMARY_KEYS = new Set([
  "seen_reply",
  "seen_plan_comment",
  "seen_comment_heart",
  "seen_plan_heart",
]);

const DEFAULT_LIMIT = 30;
const MAX_LIMIT = 100;
const DEFAULT_PER_SOURCE = 10;
const MAX_PER_SOURCE = 50;
const MAX_OFFSET = 1000;
const MAX_BODY_LENGTH = 4000;
const MAX_BODY_FIELD = 2000;
const MAX_SEEN_BODY_BYTES = 4096;
/** 收件箱摘要缓存有效期：同一用户同一组游标在此时间内复用上次结果。 */
const SUMMARY_CACHE_TTL_MS = 20_000;

/** 摘要里每类对应的键：客户端读前四个，多出来的键它不管（`parseKindSummary` 只挑认识的）。 */
const InboxKindKeys = Object.freeze(CLIENT_KINDS.slice(0, 4));

const SUMMARY_KEY = Object.freeze({
  reply: "replies",
  plan_comment: "plan_comments",
  comment_heart: "comment_hearts",
  plan_heart: "plan_hearts",
  post_reply: "post_replies",
  post_boost: "post_boosts",
});

// ---------------------------------------------------------------- 小工具

function jsonResponse(value, status, headers = {}) {
  return new Response(JSON.stringify(value), {
    status,
    headers: {
      // 每一条都是「这个人现在看到什么」，任何共享缓存都会串号。
      "Cache-Control": "private, no-store",
      "Content-Type": "application/json; charset=utf-8",
      "X-Content-Type-Options": "nosniff",
      ...headers,
    },
  });
}

/**
 * 与 0007/0018 的 CHECK 同一个口径：UTC 六位微秒定长串。
 *
 * 定长且只有数字与分隔符，所以文本比较就是时间比较 —— 下面所有 `created_at > cursor` 都靠这条。
 */
function isCanonicalStamp(value) {
  if (typeof value !== "string" || !/^\d{4}-\d{2}-\d{2}T\d{2}:\d{2}:\d{2}\.\d{6}Z$/.test(value)) return false;
  const milliseconds = Date.parse(value);
  if (Number.isNaN(milliseconds)) return false;
  return new Date(milliseconds).toISOString().slice(0, 19) === value.slice(0, 19);
}

/** 后端自己盖的戳（摘要里的 `checked_at`）：客户端拿字符串比较，所以必须六位微秒。 */
function canonicalUtcNow() {
  const iso = new Date().toISOString();
  return `${iso.slice(0, 19)}${iso.slice(19, 23)}000Z`;
}

/** 两个定长戳取晚的那个；空串 / null 当「没有」。 */
function laterStamp(left, right) {
  const a = isCanonicalStamp(left) ? left : "";
  const b = isCanonicalStamp(right) ? right : "";
  if (!a) return b || null;
  if (!b) return a;
  return a >= b ? a : b;
}

/**
 * 数字 id 的定宽排序键：左补零到 20 位。
 *
 * `src_id` 是 TEXT（bigint 过 JS 会丢精度），直接 `ORDER BY src_id` 会得到 `"9" > "10"` 的字典序。
 * 补零后文本序 = 数值序，且不像 `CAST(... AS INTEGER)` 那样在 20 位 id 上溢出。
 */
function numericKey(expression) {
  return `substr('00000000000000000000', 1, 20 - length(${expression})) || ${expression}`;
}

const NEWEST_KEY = (alias) => `max(${numericKey(`${alias}.src_id`)})`;

/** 补零键还原成十进制串；没行就是空串。数字原样接受（`max()` 为空时 D1 回 null）。 */
function unpadKey(value) {
  if (typeof value === "number" && Number.isSafeInteger(value)) return String(value);
  if (typeof value !== "string" || value.length === 0) return "";
  return value.replace(/^0+(?=\d)/, "");
}

function smallInt(value) {
  const number = Number(value);
  return Number.isFinite(number) && number >= 0 ? Math.trunc(number) : 0;
}

/** 客户端解析的是 JSON number；超出安全整数就退回字符串（宁可 id 丢，也不静默改数）。 */
function wireId(value) {
  const text = typeof value === "number" ? String(Math.trunc(value)) : String(value ?? "");
  if (!/^\d{1,20}$/.test(text)) return 0;
  const number = Number(text);
  return Number.isSafeInteger(number) ? number : text;
}

function text(value, maximum) {
  if (typeof value !== "string") return "";
  return value.length > maximum ? value.slice(0, maximum) : value;
}

// ---------------------------------------------------------------- 共享 CTE
// 每条查询都以同一个 ctx 开头：参数只绑一次，其余 CTE 用 `(SELECT … FROM ctx)` 引用。
// 为什么这么写：`?` 是位置参数，同一个值要在 SQL 里出现四五次时，重复绑定是错位的主要来源。

const CTX_PAGE = "ctx(who, nm, cur, cleared) AS (VALUES (?, ?, ?, ?))";

const CTX_SUMMARY =
  "ctx(who, nm, cur_reply, cur_plan_comment, cur_comment_heart, cur_plan_heart, cur_post_reply, cur_post_boost, cleared) AS (VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?))";

/**
 * 我写的评论：本地权威行按 `author_id`；上游影子行**优先也按 `author_id`**（0022 才补上这一列），
 * 认不出身份号的老影子行（`author_id = ''`）才退回按显示名等值 —— 改名认不出、同名串号的毛病
 * 只落在没有 id 的那批历史行上，新同步进来的行按 id 认。
 */
const MINE = `mine(id, kind, target, body) AS (
    SELECT id, kind, target, body FROM comments
     WHERE author_id = (SELECT who FROM ctx) AND deleted_at IS NULL
    UNION ALL
    SELECT s.source_id, s.kind, s.target, s.body FROM community_comments_shadow s
     WHERE s.source_system = 'supabase' AND s.deleted_at IS NULL
       AND s.author_id = (SELECT who FROM ctx)
       AND NOT EXISTS (
         SELECT 1 FROM comment_hidden_overlay o
          WHERE o.source_system = 'supabase' AND o.source_id = s.source_id
       )
    UNION ALL
    SELECT s.source_id, s.kind, s.target, s.body FROM community_comments_shadow s
     WHERE s.source_system = 'supabase' AND s.deleted_at IS NULL
       AND (SELECT nm FROM ctx) <> ''
       AND s.author_id = '' AND s.author = (SELECT nm FROM ctx)
       AND NOT EXISTS (
         SELECT 1 FROM comment_hidden_overlay o
          WHERE o.source_system = 'supabase' AND o.source_id = s.source_id
       )
  )`;

// Supabase-era hearts are refreshed into comment_likes_snapshot; current CF writes stay in
// comment_likes. Local rows override the same voter key, and an inactive local tombstone suppresses
// the snapshot row after an unlike.
const EFFECTIVE_COMMENT_LIKES = `effective_comment_likes(comment_id, voter, created_at) AS (
    SELECT s.comment_id, s.voter, s.created_at
      FROM comment_likes_snapshot s
     WHERE NOT EXISTS (
       SELECT 1 FROM comment_likes l
        WHERE l.comment_id = s.comment_id AND l.voter = s.voter
     )
       AND NOT EXISTS (
       SELECT 1 FROM comment_likes_hidden h
        WHERE h.comment_id = s.comment_id AND h.voter = s.voter AND h.hidden_at >= s.created_at
     )
    UNION ALL
    SELECT l.comment_id, l.voter, l.created_at
      FROM comment_likes l
     WHERE NOT EXISTS (
       SELECT 1 FROM comment_likes_hidden h
        WHERE h.comment_id = l.comment_id AND h.voter = l.voter AND h.hidden_at >= l.created_at
     )
  )`;

/** 方案认同的「有效票」：本地 plan_votes 覆盖快照同键（本地取消 active=0 也压住快照），
 *  其余来自 Supabase 的快照行让旧客户端写的票也能进 inbox。 */
const EFFECTIVE_PLAN_VOTES = `effective_plan_votes(plan_id, voter, created_at) AS (
    SELECT s.plan_id, s.voter, s.created_at
      FROM plan_votes_snapshot s
     WHERE NOT EXISTS (
       SELECT 1 FROM plan_votes v
        WHERE v.plan_id = s.plan_id AND v.voter = s.voter
     )
    UNION ALL
    SELECT v.plan_id, v.voter, v.created_at
      FROM plan_votes v
     WHERE v.active = 1
  )`;

/** 我传的方案：本地提交在 `plans`，上游投影在 `plans_snapshot`，统一走 `plans_visible`（滤墓碑）。 */
const MYPLAN = `myplan(id, title, note) AS (
    SELECT id, max(title) AS title, max(note) AS note
      FROM plans_visible
     WHERE owner = (SELECT who FROM ctx)
     GROUP BY id
  )`;

/** 我发的帖：本地写在 `community_posts`，上游投影在 `posts_snapshot`，统一走 `posts_visible`（滤墓碑）。 */
const MYPOST = `mypost(id, title) AS (
    SELECT id, max(title) AS title
      FROM posts_visible
     WHERE author_id = (SELECT who FROM ctx)
     GROUP BY id
  )`;

const BEFORE_FILTER = "(SELECT cur FROM ctx) IS NULL OR k.created_at < (SELECT cur FROM ctx)";
const AFTER_CLEAR = (alias, column = "created_at") =>
  `((SELECT cleared FROM ctx) IS NULL OR ${alias}.${column} > (SELECT cleared FROM ctx))`;

/** 「有人回了我」的两种落点：本地评论表与上游影子表，同一条线程同一套 kind/target。 */
const REPLY_KIDS = `(
    SELECT r.id AS src_id, r.kind AS kind, r.target AS target, r.body AS body,
           m.body AS parent_body, r.created_at AS created_at,
           r.author_id AS actor, r.author AS author_name
      FROM comments r JOIN mine m ON m.id = r.parent_id
     WHERE r.deleted_at IS NULL AND r.author_id <> (SELECT who FROM ctx)
    UNION ALL
    SELECT s.source_id, s.kind, s.target, s.body, m.body, s.created_at,
           '', coalesce(s.author, '')
      FROM mine m CROSS JOIN community_comments_shadow s
     WHERE s.parent_source_id = m.id AND s.source_system = 'supabase'
       AND s.deleted_at IS NULL
       AND NOT EXISTS (
         SELECT 1 FROM comment_hidden_overlay o
          WHERE o.source_system = 'supabase' AND o.source_id = s.source_id
       )
       AND s.kind IS NOT NULL AND s.target IS NOT NULL
       AND coalesce(s.author, '') <> (SELECT nm FROM ctx)
  )`;

/**
 * 我方案下的评论。
 *
 * 刻意排除「回我的那一层」：那一层已经算在 `reply` 里了，两边都算会让同一条评论在「回复」和
 * 「方案评论」两栏各出现一次、两栏的未读数也各加一。剩下的（别人回别人、顶楼）只有这里能看到。
 */
const PLAN_KIDS = `(
    SELECT c.id AS src_id, c.target AS target, c.body AS body, c.created_at AS created_at,
           c.author_id AS actor, c.author AS author_name
      FROM myplan p CROSS JOIN comments c
     WHERE c.kind = 'plan' AND c.target = p.id AND c.deleted_at IS NULL
       AND c.author_id <> (SELECT who FROM ctx)
       AND NOT EXISTS (SELECT 1 FROM mine m WHERE m.id = c.parent_id)
    UNION ALL
    SELECT s.source_id, s.target, s.body, s.created_at, '', coalesce(s.author, '')
      FROM myplan p CROSS JOIN community_comments_shadow s
     WHERE s.kind = 'plan' AND s.target = p.id AND s.source_system = 'supabase' AND s.deleted_at IS NULL
       AND NOT EXISTS (
         SELECT 1 FROM comment_hidden_overlay o
          WHERE o.source_system = 'supabase' AND o.source_id = s.source_id
       )
       AND coalesce(s.author, '') <> (SELECT nm FROM ctx)
       AND NOT EXISTS (SELECT 1 FROM mine m WHERE m.id = s.parent_source_id)
  )`;

const POST_KIDS = `(
    SELECT c.id AS src_id, c.post_id AS target, c.body AS body, c.created_at AS created_at,
           c.author_id AS actor, c.author AS author_name
      FROM mypost p CROSS JOIN post_comments_visible c
     WHERE c.post_id = p.id AND c.author_id <> (SELECT who FROM ctx)
  )`;

const POST_BOOSTS = `(
    SELECT b.id AS src_id, b.post_id AS target, b.body AS body, b.created_at AS created_at,
           b.author_id AS actor, b.author AS author_name
      FROM mypost p CROSS JOIN post_boosts_visible b
     WHERE b.post_id = p.id AND b.author_id <> (SELECT who FROM ctx)
  )`;

// ---------------------------------------------------------------- 分页查询（每类一条）

/**
 * 六条按类的分页 SQL。导出是为了让真引擎探针（`session-tasks/inbox-read-probe.mjs`）跑**原文**，
 * 而不是抄一份 —— 抄一份就会和这里悄悄分道扬镳。
 */
export const INBOX_SQL = Object.freeze({
  reply: `WITH ${CTX_PAGE}, ${MINE}
    /* inbox-kind:reply */
    SELECT k.src_id AS src_id, k.kind AS kind, k.target AS target, k.body AS body,
           k.parent_body AS parent_body, k.created_at AS created_at,
           k.actor AS actor, k.author_name AS author_name, '' AS title
      FROM ${REPLY_KIDS} AS k
     WHERE ${BEFORE_FILTER} AND ${AFTER_CLEAR("k")}
     ORDER BY k.created_at DESC, ${numericKey("k.src_id")} DESC
     LIMIT ? OFFSET ?`,

  plan_comment: `WITH ${CTX_PAGE}, ${MINE}, ${MYPLAN}
    /* inbox-kind:plan_comment */
    SELECT k.src_id AS src_id, 'plan' AS kind, k.target AS target, k.body AS body,
           '' AS parent_body, k.created_at AS created_at,
           k.actor AS actor, k.author_name AS author_name,
           coalesce(p.title, '') AS title
      FROM ${PLAN_KIDS} AS k
      LEFT JOIN myplan p ON p.id = k.target
     WHERE ${BEFORE_FILTER} AND ${AFTER_CLEAR("k")}
     ORDER BY k.created_at DESC, ${numericKey("k.src_id")} DESC
     LIMIT ? OFFSET ?`,

  comment_heart: `WITH ${CTX_PAGE}, ${MINE}, ${EFFECTIVE_COMMENT_LIKES},
    folded AS (
      SELECT l.comment_id AS src_id, count(*) AS likes, max(l.created_at) AS last_at
        FROM effective_comment_likes l JOIN mine m ON m.id = l.comment_id
       WHERE l.voter <> (SELECT who FROM ctx)
       GROUP BY l.comment_id
    )
    /* inbox-kind:comment_heart */
    SELECT f.src_id AS src_id, coalesce(m.kind, 'plan') AS kind, coalesce(m.target, '') AS target,
           coalesce(m.body, '') AS body, '' AS parent_body, f.last_at AS created_at,
           (SELECT l2.voter FROM effective_comment_likes l2
             WHERE l2.comment_id = f.src_id AND l2.voter <> (SELECT who FROM ctx)
             ORDER BY l2.created_at DESC LIMIT 1) AS actor,
           '' AS author_name, '' AS title,
           f.likes AS likes
      FROM folded f JOIN mine m ON m.id = f.src_id
     WHERE ((SELECT cur FROM ctx) IS NULL OR f.last_at < (SELECT cur FROM ctx))
       AND ${AFTER_CLEAR("f", "last_at")}
     ORDER BY f.last_at DESC, ${numericKey("f.src_id")} DESC
     LIMIT ? OFFSET ?`,

  plan_heart: `WITH ${CTX_PAGE}, ${MYPLAN}, ${EFFECTIVE_PLAN_VOTES},
    folded AS (
      SELECT v.plan_id AS src_id, count(*) AS likes, max(v.created_at) AS last_at
        FROM myplan p CROSS JOIN effective_plan_votes v
       WHERE v.plan_id = p.id AND v.voter <> (SELECT who FROM ctx)
       GROUP BY v.plan_id
    )
    /* inbox-kind:plan_heart */
    SELECT f.src_id AS src_id, 'plan' AS kind, f.src_id AS target,
           substr(coalesce(p.note, ''), 1, 200) AS body, '' AS parent_body,
           f.last_at AS created_at,
           (SELECT v2.voter FROM effective_plan_votes v2
             WHERE v2.plan_id = f.src_id AND v2.voter <> (SELECT who FROM ctx)
             ORDER BY v2.created_at DESC LIMIT 1) AS actor,
           '' AS author_name, coalesce(p.title, '') AS title,
           f.likes AS likes
      FROM folded f LEFT JOIN myplan p ON p.id = f.src_id
     WHERE ((SELECT cur FROM ctx) IS NULL OR f.last_at < (SELECT cur FROM ctx))
       AND ${AFTER_CLEAR("f", "last_at")}
     ORDER BY f.last_at DESC, ${numericKey("f.src_id")} DESC
     LIMIT ? OFFSET ?`,

  post_reply: `WITH ${CTX_PAGE}, ${MYPOST}
    /* inbox-kind:post_reply */
    SELECT k.src_id AS src_id, 'post' AS kind, k.target AS target, k.body AS body,
           '' AS parent_body, k.created_at AS created_at,
           k.actor AS actor, k.author_name AS author_name,
           coalesce(p.title, '') AS title
      FROM ${POST_KIDS} AS k
      LEFT JOIN mypost p ON p.id = k.target
     WHERE ${BEFORE_FILTER} AND ${AFTER_CLEAR("k")}
     ORDER BY k.created_at DESC, ${numericKey("k.src_id")} DESC
     LIMIT ? OFFSET ?`,

  post_boost: `WITH ${CTX_PAGE}, ${MYPOST}
    /* inbox-kind:post_boost */
    SELECT k.src_id AS src_id, 'post' AS kind, k.target AS target, k.body AS body,
           '' AS parent_body, k.created_at AS created_at,
           k.actor AS actor, k.author_name AS author_name,
           coalesce(p.title, '') AS title
      FROM ${POST_BOOSTS} AS k
      LEFT JOIN mypost p ON p.id = k.target
     WHERE ${BEFORE_FILTER} AND ${AFTER_CLEAR("k")}
     ORDER BY k.created_at DESC, ${numericKey("k.src_id")} DESC
     LIMIT ? OFFSET ?`,
});

/** 分页查询的绑定顺序：ctx(who, nm, cur) → LIMIT → OFFSET。导出给探针用，顺序只此一份。 */
export function pageParams({ who, name = "", cursor = null, cleared = null, limit = DEFAULT_LIMIT, offset = 0 }) {
  return [String(who), String(name ?? ""), cursor, cleared, limit, offset];
}

// ---------------------------------------------------------------- 摘要查询（一条）

/**
 * 六类的「未读数 / 总数 / 最新一条」一条语句答完。
 *
 * 为什么一条：六类共用 `mine` / `myplan` / `mypost` 三个 CTE，拆成六次就要把这三份 WHERE
 * 各跑一遍；红点是每次进消息中心都要算的东西，不该是六趟。
 */
export const SUMMARY_SQL = `WITH ${CTX_SUMMARY}, ${MINE}, ${MYPLAN}, ${MYPOST},
  c_reply AS (
    SELECT coalesce(sum(CASE WHEN k.created_at > coalesce((SELECT cur_reply FROM ctx), '') THEN 1 ELSE 0 END), 0) AS unread,
           count(*) AS total, ${NEWEST_KEY("k")} AS newest
      FROM ${REPLY_KIDS} AS k
     WHERE ${AFTER_CLEAR("k")}
  ),
  c_plan_comment AS (
    SELECT coalesce(sum(CASE WHEN k.created_at > coalesce((SELECT cur_plan_comment FROM ctx), '') THEN 1 ELSE 0 END), 0) AS unread,
           count(*) AS total, ${NEWEST_KEY("k")} AS newest
      FROM ${PLAN_KIDS} AS k
     WHERE ${AFTER_CLEAR("k")}
  ),
  c_comment_heart AS (
    SELECT coalesce(sum(CASE WHEN g.last_at > coalesce((SELECT cur_comment_heart FROM ctx), '') THEN 1 ELSE 0 END), 0) AS unread,
           count(*) AS total
      FROM (
        SELECT x.src_id, max(x.created_at) AS last_at
          FROM (
            -- 从 mine（我的评论，量很小）出发，按 comment_id 索引点查快照票；
            -- 不再先把 effective_comment_likes 整表物化再 JOIN mine（那会扫完整个快照表）。
            SELECT m.id AS src_id, s.created_at AS created_at
              FROM mine m
              JOIN comment_likes_snapshot s ON s.comment_id = m.id
             WHERE s.voter <> (SELECT who FROM ctx)
               AND NOT EXISTS (SELECT 1 FROM comment_likes l
                                WHERE l.comment_id = s.comment_id AND l.voter = s.voter)
               AND NOT EXISTS (SELECT 1 FROM comment_likes_hidden h
                                WHERE h.comment_id = s.comment_id AND h.voter = s.voter
                                  AND h.hidden_at >= s.created_at)
            UNION ALL
            SELECT m.id AS src_id, l.created_at AS created_at
              FROM mine m
              JOIN comment_likes l ON l.comment_id = m.id
             WHERE l.voter <> (SELECT who FROM ctx)
               AND NOT EXISTS (SELECT 1 FROM comment_likes_hidden h
                                WHERE h.comment_id = l.comment_id AND h.voter = l.voter
                                  AND h.hidden_at >= l.created_at)
          ) AS x
         GROUP BY x.src_id
      ) AS g
      WHERE ${AFTER_CLEAR("g", "last_at")}
  ),
  c_plan_heart AS (
    SELECT coalesce(sum(CASE WHEN g.last_at > coalesce((SELECT cur_plan_heart FROM ctx), '') THEN 1 ELSE 0 END), 0) AS unread,
           count(*) AS total
      FROM (
        SELECT x.src_id, max(x.created_at) AS last_at
          FROM (
            -- 同上：从 myplan（我发的方案）出发，按 plan_id 索引点查两张票表。
            SELECT p.id AS src_id, s.created_at AS created_at
              FROM myplan p
              JOIN plan_votes_snapshot s ON s.plan_id = p.id
             WHERE s.voter <> (SELECT who FROM ctx)
               AND NOT EXISTS (SELECT 1 FROM plan_votes v
                                WHERE v.plan_id = s.plan_id AND v.voter = s.voter)
            UNION ALL
            SELECT p.id AS src_id, v.created_at AS created_at
              FROM myplan p CROSS JOIN plan_votes v
             WHERE v.plan_id = p.id
               AND v.voter <> (SELECT who FROM ctx) AND v.active = 1
          ) AS x
         GROUP BY x.src_id
      ) AS g
      WHERE ${AFTER_CLEAR("g", "last_at")}
  ),
  c_post_reply AS (
    SELECT 0 AS unread, count(*) AS total, NULL AS newest FROM ${POST_KIDS} AS k
     WHERE ${AFTER_CLEAR("k")}
  ),
  c_post_boost AS (
    SELECT 0 AS unread, count(*) AS total FROM ${POST_BOOSTS} AS k
     WHERE ${AFTER_CLEAR("k")}
  )
  SELECT
    (SELECT unread FROM c_reply)       AS reply_unread,
    (SELECT total  FROM c_reply)       AS reply_total,
    (SELECT newest FROM c_reply)       AS reply_newest,
    (SELECT unread FROM c_plan_comment)      AS plan_comment_unread,
    (SELECT total  FROM c_plan_comment)      AS plan_comment_total,
    (SELECT newest FROM c_plan_comment)      AS plan_comment_newest,
    (SELECT unread FROM c_comment_heart)        AS comment_heart_unread,
    (SELECT total  FROM c_comment_heart)        AS comment_heart_total,
    (SELECT unread FROM c_plan_heart)   AS plan_heart_unread,
    (SELECT total  FROM c_plan_heart)   AS plan_heart_total,
    (SELECT unread FROM c_post_reply) AS post_reply_unread,
    (SELECT total FROM c_post_reply) AS post_reply_total,
    (SELECT unread FROM c_post_boost) AS post_boost_unread,
    (SELECT total FROM c_post_boost) AS post_boost_total`;


/** 摘要的绑定顺序：ctx(who, nm, 六个游标)。游标传 null = 从头算。 */
export function summaryParams({ who, name = "", cursors = {}, cleared = null }) {
  return [
    String(who),
    String(name ?? ""),
    cursors.reply ?? null,
    cursors.plan_comment ?? null,
    cursors.comment_heart ?? null,
    cursors.plan_heart ?? null,
    cursors.post_reply ?? null,
    cursors.post_boost ?? null,
    cleared,
  ];
}

// ---------------------------------------------------------------- 标题 / 昵称补齐

const TITLE_SQL = Object.freeze({
  plan: `SELECT id AS k, title AS title, substr(coalesce(note, ''), 1, 200) AS note
           FROM plans_visible WHERE id IN (%s)`,
  airport: `SELECT id AS k, name AS title, '' AS note FROM airport_entries_snapshot WHERE id IN (%s)
            UNION ALL
            SELECT id AS k, name AS title, '' AS note FROM airport_entries WHERE id IN (%s)`,
  recommend: `SELECT url AS k, name AS title, id AS ref FROM recommendations_snapshot WHERE url IN (%s)
              UNION ALL
              SELECT url AS k, name AS title, id AS ref FROM recommend_suggestions WHERE url IN (%s)`,
  post: `SELECT id AS k, title AS title, '' AS note
           FROM posts_visible WHERE id IN (%s)`,
});

const ACTOR_SQL = `SELECT user_id AS k, display_name AS name FROM identity_principal WHERE user_id IN (%s)`;

const SEEN_SQL = "SELECT seen_at FROM inbox_seen WHERE user_id = ?";

const SEEN_UPSERT_SQL = `INSERT INTO inbox_seen (user_id, seen_at, updated_at) VALUES (?, ?, ?)
  ON CONFLICT(user_id) DO UPDATE SET
    seen_at = CASE WHEN excluded.seen_at > inbox_seen.seen_at THEN excluded.seen_at ELSE inbox_seen.seen_at END,
    updated_at = excluded.updated_at`;

const SEEN_KINDS_SQL = "SELECT kind, seen_at FROM inbox_seen_kinds WHERE user_id = ?";

const SEEN_KIND_UPSERT_SQL = `INSERT INTO inbox_seen_kinds (user_id, kind, seen_at, updated_at) VALUES (?, ?, ?, ?)
  ON CONFLICT(user_id, kind) DO UPDATE SET
    seen_at = CASE WHEN excluded.seen_at > inbox_seen_kinds.seen_at THEN excluded.seen_at ELSE inbox_seen_kinds.seen_at END,
    updated_at = excluded.updated_at`;

/** 四栏名字，与客户端 `InboxKind` 的 `wire` 一致；多出来的栏没有位置可存。 */
const SEEN_KINDS = Object.freeze(CLIENT_KINDS.slice(0, 4));

/** 账号名下真的存着的四栏游标；没有行 / 坏值都当「这一栏没读过」。 */
async function storedKindSeen(env, userId) {
  const seen = {};
  try {
    const result = await env.DB.prepare(SEEN_KINDS_SQL).bind(userId).all();
    for (const row of Array.isArray(result?.results) ? result.results : []) {
      const kind = typeof row?.kind === "string" ? row.kind : "";
      const stamp = row?.seen_at;
      if (SEEN_KINDS.includes(kind) && isCanonicalStamp(stamp)) seen[kind] = stamp;
    }
  } catch {
    // 0099 这张表还没打上来（部署先于迁移）时退化成只有请求游标，别让整个摘要 503。
  }
  // 0018 的整箱水位：只有某一栏还没有自己的行时才拿它兜底，老版本读过的不再重新算未读。
  if (SEEN_KINDS.some((kind) => !seen[kind])) {
    try {
      const legacy = await env.DB.prepare(SEEN_SQL).bind(userId).first();
      if (isCanonicalStamp(legacy?.seen_at)) {
        for (const kind of SEEN_KINDS) {
          if (!seen[kind]) seen[kind] = legacy.seen_at;
        }
      }
    } catch {
      // 读不到旧水位就当没有；已读位置退一步由本机游标决定。
    }
  }
  return seen;
}

/** 把四栏里给出的游标逐栏往前推；一条 batch 做完，只写比库里晚的（SQL 里 `CASE` 兜底）。 */
async function writeKindSeen(env, userId, cursors, now) {
  const statements = SEEN_KINDS
    .filter((kind) => isCanonicalStamp(cursors[kind]))
    .map((kind) => env.DB.prepare(SEEN_KIND_UPSERT_SQL).bind(userId, kind, cursors[kind], now));
  if (statements.length > 0) await env.DB.batch(statements);
}

/** 四栏游标里最晚的那个瞬间；一栏都没有就是空串。 */
function latestSeen(stored) {
  let latest = "";
  for (const kind of SEEN_KINDS) {
    const stamp = stored[kind];
    if (isCanonicalStamp(stamp) && stamp > latest) latest = stamp;
  }
  return latest;
}

function placeholders(count) {
  return new Array(count).fill("?").join(", ");
}

/** 一条 IN 查询：key 列等值收窄，值不超过本次页的行数。 */
async function lookup(env, sql, keys) {
  const unique = [...new Set(keys.filter((key) => typeof key === "string" && key.length > 0))];
  if (unique.length === 0) return [];
  const marks = placeholders(unique.length);
  const parts = sql.split("%s");
  // 一条查询里可能有多处 `%s`（例如机场标题 = 投影 ∪ 本地）：每处各绑一份同样的 key 列表。
  const handle = parts.join(marks);
  const params = parts.slice(1).flatMap(() => unique);
  const statement = env.DB.prepare(handle).bind(...params);
  const result = await statement.all();
  return Array.isArray(result?.results) ? result.results : [];
}

/**
 * 给这一页补 `title` / `actor_name`。
 *
 * 一次页查询最多量三条（方案、机场/推荐、昵称），不是一行一条：行数上限 100，逐行查会把
 * 一次翻页变成 100 次往返。
 */
async function enrich(env, rows) {
  const planIds = [];
  const airportIds = [];
  const recommendUrls = [];
  const postIds = [];
  const actorIds = [];

  for (const row of rows) {
    if (row.actor) actorIds.push(String(row.actor));
    if (row.title) continue;
    const target = typeof row.target === "string" ? row.target : "";
    if (!target) continue;
    if (row.kind === "plan" && /^\d{1,20}$/.test(target)) planIds.push(target);
    else if (row.kind === "airport" && /^\d{1,20}$/.test(target)) airportIds.push(target);
    else if (row.kind === "recommend") recommendUrls.push(target);
    else if (row.kind === "post" && /^\d{1,20}$/.test(target)) postIds.push(target);
  }

  const [plans, airports, recommendations, posts, actors] = await Promise.all([
    lookup(env, TITLE_SQL.plan, planIds),
    lookup(env, TITLE_SQL.airport, airportIds),
    lookup(env, TITLE_SQL.recommend, recommendUrls),
    lookup(env, TITLE_SQL.post, postIds),
    lookup(env, ACTOR_SQL, actorIds),
  ]);

  const planBy = new Map(plans.map((row) => [String(row.k), row]));
  const airportBy = new Map(airports.map((row) => [String(row.k), row]));
  const recommendBy = new Map(recommendations.map((row) => [String(row.k), row]));
  const postBy = new Map(posts.map((row) => [String(row.k), row]));
  const actorBy = new Map(actors.map((row) => [String(row.k), text(row.name, 64)]));

  for (const row of rows) {
    const target = typeof row.target === "string" ? row.target : "";
    const plan = planBy.get(target);
    const airport = airportBy.get(target);
    const recommendation = recommendBy.get(target);
    const post = postBy.get(target);
    if (!row.title) {
      if (row.kind === "plan" && plan) row.title = text(plan.title, 120);
      else if (row.kind === "airport" && airport) row.title = text(airport.title, 120);
      else if (row.kind === "recommend" && recommendation) row.title = text(recommendation.title, 120);
      else if (row.kind === "post" && post) row.title = text(post.title, 120);
    }
    // 方案票那条的正文是方案备注（与 `inbox_page` 的 `body` 一致）。
    if (row.kind === "plan" && !row.body && plan) row.body = text(plan.note, MAX_BODY_FIELD);
    const name = actorBy.get(String(row.actor ?? ""));
    if (name) row.actor_name = name;
    row.actor_name = text(row.actor_name, 64);
    if (row.ref === 0 && row.kind === "recommend" && recommendation) {
      row.ref = wireId(recommendation.ref);
    }
  }
  return rows;
}

// ---------------------------------------------------------------- 行 → 线上形状

const KIND_OF_SRC = Object.freeze({
  reply: "reply",
  plan_comment: "plan_comment",
  comment_heart: "comment_heart",
  plan_heart: "plan_heart",
  post_reply: "post_reply",
  post_boost: "post_boost",
});

const THREAD_KINDS = new Set(["plan", "app", "recommend", "airport", "post"]);

function shapeRow(src, row) {
  const kind = THREAD_KINDS.has(row.kind) ? row.kind : "plan";
  const target = text(row.target, 200);
  const numeric = /^\d{1,20}$/.test(target) ? wireId(target) : 0;
  return {
    src: KIND_OF_SRC[src],
    src_id: wireId(row.src_id),
    kind,
    target,
    title: text(row.title, 120),
    body: text(row.body, MAX_BODY_LENGTH),
    parent_body: text(row.parent_body, MAX_BODY_LENGTH),
    actor: text(row.actor, 60),
    actor_name: text(row.actor_name, 64),
    likes: smallInt(row.likes),
    created_at: text(row.created_at, 32),
    // 落点：方案 / 机场 / 帖子就是 target 那个 id；推荐条目拿不到 id 时客户端自己拼不出来。
    ref: kind === "app" ? 0 : numeric,
  };
}

/** 合并后的总序：时间倒序，同刻按来源名倒序、再按 id 数值倒序（与 `inbox_page` 一致）。 */
function compareRows(left, right) {
  if (left.created_at !== right.created_at) return left.created_at < right.created_at ? 1 : -1;
  if (left.src !== right.src) return left.src < right.src ? 1 : -1;
  const a = String(left.src_id);
  const b = String(right.src_id);
  if (a.length !== b.length) return b.length - a.length;
  return a < b ? 1 : a > b ? -1 : 0;
}

// ---------------------------------------------------------------- 参数解析

function parseKinds(raw) {
  if (raw === undefined) return [...CLIENT_KINDS];
  if (typeof raw !== "string" || raw.length === 0) return null;
  const wanted = [];
  for (const piece of raw.split(",")) {
    const name = piece.trim();
    if (name === "all") return [...INBOX_KINDS];
    if (!INBOX_KINDS.includes(name)) return null;
    if (!wanted.includes(name)) wanted.push(name);
  }
  return wanted.length ? wanted : null;
}

function parsePageQuery(url) {
  const values = new Map();
  for (const [key, value] of url.searchParams) {
    if (!PAGE_KEYS.has(key) || values.has(key)) return null;
    values.set(key, value);
  }

  const kinds = parseKinds(values.get("kind"));
  if (!kinds) return null;

  let limit = null;
  if (values.has("limit")) {
    const raw = values.get("limit");
    if (!/^[1-9][0-9]{0,2}$/.test(raw)) return null;
    limit = Number(raw);
    if (limit > MAX_LIMIT) return null;
  }

  let perSource = DEFAULT_PER_SOURCE;
  if (values.has("per_source")) {
    const raw = values.get("per_source");
    if (!/^[1-9][0-9]{0,2}$/.test(raw)) return null;
    perSource = Number(raw);
    if (perSource > MAX_PER_SOURCE) return null;
  }

  let offset = 0;
  if (values.has("offset")) {
    const raw = values.get("offset");
    if (!/^(0|[1-9][0-9]{0,3})$/.test(raw)) return null;
    offset = Number(raw);
    if (offset > MAX_OFFSET) return null;
  }

  // 单列游标（`created_at < before`）刻意不带 id：客户端真正的翻页是 `per_source + offset`，
  // 那是原文 `inbox_page(p_per_source, p_offset)` 的语义，天然不重不漏。这个游标只给「合并流往下
  // 翻一屏」用，代价是同一微秒上的并列行会被跳过 —— 要收紧就升级成 `戳~src~src_id`（`comment-read.js`
  // 的 `createdAtOrder~sourceIdOrder` 是同一件事的先例）。
  let cursor = null;
  if (values.has("before")) {
    const raw = values.get("before");
    if (!isCanonicalStamp(raw)) return null;
    cursor = raw;
  }
  // 按类取窗时上限跟着每类窗口走，否则 4×10 行的页会被 30 行的默认闸削掉一截，
  // 而客户端的 `hasMore` 是「某一类填满了它的窗口」—— 截断会让它以为到底了。
  const effectiveLimit = limit ?? (values.has("per_source") ? perSource * kinds.length : DEFAULT_LIMIT);
  const meta = values.get("meta") === "1";
  if (values.has("meta") && !meta) return null;
  return { kinds, limit: Math.min(effectiveLimit, MAX_LIMIT), perSource, offset, cursor, meta };
}

function parseSummaryQuery(url) {
  const values = new Map();
  for (const [key, value] of url.searchParams) {
    if (!SUMMARY_KEYS.has(key) || values.has(key)) return null;
    if (!isCanonicalStamp(value)) return null;
    values.set(key.slice("seen_".length), value);
  }
  return { cursors: Object.fromEntries(values) };
}

// ---------------------------------------------------------------- 身份

/**
 * 只认请求头里的 token：`resolveIdentity` 拿它算 HMAC 指纹，再落到 `identity_principal`。
 *
 * 三条结果：`{ you }` / `{ status, error }`。认不出来就 401 —— 没有「匿名看通知」这回事，
 * 通知的定义就是「发生在我写的东西上」。
 */
async function inboxClearAt(env, userId) {
  const row = await env.DB.prepare(
    "SELECT cleared_at FROM inbox_clear WHERE user_id = ?1 LIMIT 1",
  ).bind(userId).first();
  return isCanonicalStamp(row?.cleared_at) ? row.cleared_at : null;
}

async function whoAmI(request, env) {
  if (!env.DB || typeof env.DB.prepare !== "function") {
    return { status: 503, error: "service_unavailable" };
  }
  if (!identityConfigured(env)) {
    return { status: 503, error: "identity_not_configured" };
  }
  let identity = null;
  try {
    identity = await resolveIdentity(request, env);
  } catch (error) {
    if (error instanceof IdentityNotConfiguredError) {
      return { status: 503, error: "identity_not_configured" };
    }
    throw error;
  }
  if (!identity || !/^\d{1,20}$/.test(String(identity.userId ?? ""))) {
    return { status: 401, error: "unauthorized" };
  }
  return { you: { userId: String(identity.userId), displayName: text(identity.displayName, 64) } };
}

// ---------------------------------------------------------------- 路由

async function readPage(request, env) {
  if (request.method !== "GET") return jsonResponse({ error: "method_not_allowed" }, 405, { Allow: "GET" });
  const auth = await whoAmI(request, env);
  if (!auth.you) return jsonResponse({ error: auth.error }, auth.status);

  const query = parsePageQuery(new URL(request.url));
  if (!query) return jsonResponse({ error: "invalid_query" }, 400);

  const { userId, displayName } = auth.you;
  const cleared = await inboxClearAt(env, userId);
  // 每类各取一窗，再在内存里合并成一条时间线：四类分别是四张表，SQL 层合并只会写出一条
  // 没人敢改的巨语句；窗口都是「按某人的 author_id/owner 等值 + 时间倒序 + LIMIT」。
  const windows = await Promise.all(query.kinds.map(async (src) => {
    const statement = env.DB.prepare(INBOX_SQL[src]).bind(...pageParams({
      who: userId,
      name: displayName,
      cursor: query.cursor,
      cleared,
      limit: query.perSource,
      offset: query.offset,
    }));
    const result = await statement.all();
    if (!result || !Array.isArray(result.results)) throw new Error("inbox_read_failed");
    return result.results.map((row) => shapeRow(src, row));
  }));

  const sourceCounts = Object.fromEntries(windows.map((rows, index) => [query.kinds[index], rows.length]));
  const items = windows.flat().sort(compareRows).slice(0, query.limit);
  await enrich(env, items);
  if (!query.meta) return jsonResponse(items, 200);
  return jsonResponse({
    items,
    source_counts: sourceCounts,
    has_more: query.kinds.some((kind) => sourceCounts[kind] >= query.perSource),
  }, 200);
}

async function readSummary(request, env) {
  if (request.method !== "GET") return jsonResponse({ error: "method_not_allowed" }, 405, { Allow: "GET" });
  const auth = await whoAmI(request, env);
  if (!auth.you) return jsonResponse({ error: auth.error }, auth.status);

  const parsedUrl = new URL(request.url);
  const query = parseSummaryQuery(parsedUrl);
  if (!query) return jsonResponse({ error: "invalid_query" }, 400);

  const { userId, displayName } = auth.you;
  // 请求带来的游标（客户端本机的）与账号名下存着的游标（重装 / 换设备也还在）取每栏更晚的那个：
  // 本机领先说明是升级前没同步过的旧本地记录，服务端领先说明这次是重装后从服务端恢复。
  const stored = await storedKindSeen(env, userId);
  const cleared = await inboxClearAt(env, userId);
  const effective = {};
  for (const kind of InboxKindKeys) {
    effective[kind] = laterStamp(query.cursors[kind] ?? null, stored[kind] ?? null);
  }
  const cursors = Object.fromEntries(InboxKindKeys.map((kind) => [kind, effective[kind] ?? null]));
  // 摘要缓存：同一用户、同一组游标 20 秒内直接复用上次结果，不再重跑整条 SUMMARY_SQL。
  // 游标（已读位置）一变 key 就不匹配；20 秒内新到的消息最多晚 20 秒体现在红点上。
  const cursorsKey = InboxKindKeys.map((kind) => cursors[kind] ?? "").join("|") + `|clear:${cleared ?? ""}`;
  const cacheNow = Date.now();
  try {
    const cached = await env.DB.prepare(
      "SELECT cursors_key, body_json, computed_at FROM inbox_summary_cache WHERE user_id = ?1 LIMIT 1",
    ).bind(userId).first();
    if (cached && cached.cursors_key === cursorsKey
        && cacheNow - Number(cached.computed_at) < SUMMARY_CACHE_TTL_MS) {
      const body = JSON.parse(cached.body_json);
      body.checked_at = canonicalUtcNow();
      return jsonResponse(body, 200);
    }
  } catch {
    // 缓存表还没迁移 / 读失败：照常现算，不影响摘要本身。
  }
  const row = await env.DB.prepare(SUMMARY_SQL).bind(...summaryParams({
    who: userId,
    name: displayName,
    cursors,
    cleared,
  })).first();

  const counts = {};
  const unread = {};
  for (const kind of INBOX_KINDS) {
    counts[kind] = smallInt(row?.[`${kind}_total`]);
    unread[kind] = smallInt(row?.[`${kind}_unread`]);
  }
  const total = InboxKindKeys.reduce((sum, kind) => sum + unread[kind], 0);
  const newest = [unpadKey(row?.reply_newest), unpadKey(row?.plan_comment_newest)]
    .filter((value) => value !== "")
    .map(Number)
    .filter((value) => Number.isFinite(value));
  const body = {
    total,
    replies: unread.reply,
    plan_comments: unread.plan_comment,
    comment_hearts: unread.comment_heart,
    plan_hearts: unread.plan_heart,
    counts,
    unread,
    newest_comment_id: newest.length ? Math.max(...newest) : 0,
    checked_at: canonicalUtcNow(),
    // 每栏「这次实际是按哪个位置算的」：客户端把 server 这四栏并回本机（只前进）。
    seen: Object.fromEntries(Object.entries(effective).filter(([, stamp]) => Boolean(stamp))),
    seen_at: latestSeen(effective),
  };
  try {
    await env.DB.prepare(
      `INSERT INTO inbox_summary_cache (user_id, cursors_key, body_json, computed_at)
       VALUES (?1, ?2, ?3, ?4)
       ON CONFLICT(user_id) DO UPDATE SET
         cursors_key = excluded.cursors_key,
         body_json = excluded.body_json,
         computed_at = excluded.computed_at`,
    ).bind(userId, cursorsKey, JSON.stringify(body), cacheNow).run();
  } catch {
    // 写缓存失败不影响这次返回。
  }
  return jsonResponse(body, 200);
}

async function markSeen(request, env) {
  if (request.method !== "POST" && request.method !== "GET") {
    return jsonResponse({ error: "method_not_allowed" }, 405, { Allow: "GET, POST" });
  }
  const auth = await whoAmI(request, env);
  if (!auth.you) return jsonResponse({ error: auth.error }, auth.status);
  const { userId } = auth.you;

  // GET：只读账号名下存着的四栏游标。重装 / 换设备后用它把已读位置接回来。
  if (request.method === "GET") {
    const stored = await storedKindSeen(env, userId);
    return jsonResponse({ ok: true, seen: stored, seen_at: latestSeen(stored) }, 200);
  }

  const raw = await request.text();
  if (raw.length > MAX_SEEN_BODY_BYTES) return jsonResponse({ error: "invalid_body" }, 400);
  let parsed;
  try {
    parsed = raw.length ? JSON.parse(raw) : {};
  } catch {
    return jsonResponse({ error: "invalid_body" }, 400);
  }
  if (parsed === null || typeof parsed !== "object" || Array.isArray(parsed)) {
    return jsonResponse({ error: "invalid_body" }, 400);
  }

  const now = canonicalUtcNow();
  const cursors = {};
  if (parsed.seen !== undefined) {
    // 新形状：`{ seen: { reply, plan_comment, comment_heart, plan_heart } }`，每栏各自推进。
    if (parsed.seen === null || typeof parsed.seen !== "object" || Array.isArray(parsed.seen)) {
      return jsonResponse({ error: "invalid_body" }, 400);
    }
    for (const [kind, stamp] of Object.entries(parsed.seen)) {
      if (!SEEN_KINDS.includes(kind) || !isCanonicalStamp(stamp)) {
        return jsonResponse({ error: "invalid_query" }, 400);
      }
      cursors[kind] = stamp;
    }
    if (Object.keys(cursors).length === 0) return jsonResponse({ error: "invalid_query" }, 400);
  } else {
    // 老形状：`{ seenAt }` 一个整箱水位，等价于四栏都读到那个瞬间（与旧客户端兼容）。
    const supplied = parsed.seenAt ?? parsed.seen_at ?? parsed.before ?? parsed.p_seen_at;
    if (!isCanonicalStamp(supplied)) return jsonResponse({ error: "invalid_query" }, 400);
    for (const kind of SEEN_KINDS) cursors[kind] = supplied;
    // 0018 那张单值表也照旧写一份：老客户端读它。
    await env.DB.prepare(SEEN_UPSERT_SQL).bind(userId, supplied, now).run();
  }

  // 只往前推：一个晚到的旧时刻改不动已经读过的位置（SQL 里 `CASE` 取较大的那个）。
  await writeKindSeen(env, userId, cursors, now);
  const stored = await storedKindSeen(env, userId);
  return jsonResponse({ ok: true, seen: stored, seen_at: latestSeen(stored) }, 200);
}

/**
 * 清空本人看得到的互动通知：只记录一个清除水位，原评论、赞、票一律不动。
 */
async function clearInbox(request, env) {
  if (request.method !== "POST") {
    return jsonResponse({ error: "method_not_allowed" }, 405, { Allow: "POST" });
  }
  const auth = await whoAmI(request, env);
  if (!auth.you) return jsonResponse({ error: auth.error }, auth.status);
  const { userId } = auth.you;
  const clearedAt = canonicalUtcNow();
  await env.DB.batch([
    env.DB.prepare(
      `INSERT INTO inbox_clear (user_id, cleared_at) VALUES (?1, ?2)
       ON CONFLICT(user_id) DO UPDATE SET cleared_at = CASE
         WHEN excluded.cleared_at > inbox_clear.cleared_at THEN excluded.cleared_at
         ELSE inbox_clear.cleared_at END`,
    ).bind(userId, clearedAt),
    env.DB.prepare("DELETE FROM inbox_summary_cache WHERE user_id = ?1").bind(userId),
  ]);
  const stored = await env.DB.prepare(
    "SELECT cleared_at FROM inbox_clear WHERE user_id = ?1 LIMIT 1",
  ).bind(userId).first();
  const actual = isCanonicalStamp(stored?.cleared_at) ? stored.cleared_at : clearedAt;
  return jsonResponse({ ok: true, cleared_at: actual }, 200);
}

/**
 * `GET /api/v1/inbox`、`GET /api/v1/inbox-summary`、`GET|POST /api/v1/inbox-seen`。
 * `POST /api/v1/inbox-clear` 只清本人通知，不改来源内容。
 *
 * 不认识的路径返回 `null`（与 `commentWrite` / `voteWrite` 同一约定：读侧模块只接管自己那段，
 * 前面的路由继续往下走）。
 */
export async function readInbox(request, env) {
  const url = new URL(request.url);
  if (url.pathname === "/api/v1/inbox") {
    try {
      return await readPage(request, env);
    } catch {
      return jsonResponse({ error: "read_failed" }, 503);
    }
  }
  if (url.pathname === "/api/v1/inbox-summary") {
    try {
      return await readSummary(request, env);
    } catch {
      return jsonResponse({ error: "read_failed" }, 503);
    }
  }
  if (url.pathname === "/api/v1/inbox-seen") {
    try {
      return await markSeen(request, env);
    } catch {
      return jsonResponse({ error: "write_failed" }, 503);
    }
  }
  if (url.pathname === "/api/v1/inbox-clear") {
    try {
      return await clearInbox(request, env);
    } catch {
      return jsonResponse({ error: "write_failed" }, 503);
    }
  }
  return null;
}
