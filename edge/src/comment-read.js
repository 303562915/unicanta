import { resolveIdentity } from "./identity.js";

// 一条评论读有三**种模式**，同一个路由、同一道 readiness 闸门，靠查询参数区分：
//   * 线程读（`kind` + `target`）—— 「这一条方案 / 应用 / 机场 / 推荐下的评论」，正文是驼峰形状；
//   * 「我的评论」（`author=<十进制 id>`）—— 顶替 Supabase 的 `comments_by_author`；
//   * 「回复我的」（`repliesTo=<十进制 id>`）—— 顶替 Supabase 的 `comments_replies_to`。
//
// 后两种模式的正文与那两个原函数**逐列同名**（snake_case：`id, kind, target, title, body,
// created_at, replies, likes, ref` / `+ parent_id, author, parent_body`），因为客户端将来照搬原函数
// 的解析就能用；线程读那一支一个字节没动。两种模式与原函数一样**只认身份**，不接受 `kind`/`target`
// （原函数没有这两格参数，叠上来是自创语义），所以三者互斥，叠着发答 400。
const ALLOWED_KINDS = new Set(["plan", "app", "recommend", "airport"]);
// 两种写入权威：'supabase' 是同步来的影子行，'edge' 是 CF 直写进 `comments` 的行。
// 视图只产出这两个值，别的一律当坏行（下面仍然抛 invalid_shadow_row）。
const ALLOWED_SOURCE_SYSTEMS = new Set(["supabase", "edge"]);
const MAX_TARGET_LENGTH = 200;
const DEFAULT_LIMIT = 30;
const MAX_LIMIT = 100;
const MAX_CURSOR_LENGTH = 512;
const MAX_OUTBOX_LAG_SECONDS = 120;
const MAX_RECONCILE_AGE_MS = 15 * 60 * 1000;
// 身份号：与 `plans?owner=` / `posts?author=` 同一条尺子（十进制、首字符不为 0、最多 20 位）。
const IDENTITY_ID_PATTERN = /^[1-9][0-9]{0,19}$/;

function jsonResponse(value, status, headers = {}) {
  return new Response(JSON.stringify(value), {
    status,
    headers: {
      "Cache-Control": "private, no-store",
      "Content-Type": "application/json; charset=utf-8",
      "X-Content-Type-Options": "nosniff",
      ...headers,
    },
  });
}

function validTimestamp(value) {
  return typeof value === "string" && isCanonicalTimestamp(value);
}

function isCanonicalTimestamp(value) {
  if (typeof value !== "string" || !/^\d{4}-\d{2}-\d{2}T\d{2}:\d{2}:\d{2}\.\d{6}Z$/.test(value)) return false;
  const milliseconds = Date.parse(value);
  if (Number.isNaN(milliseconds)) return false;
  const prefix = new Date(milliseconds).toISOString().slice(0, 19);
  // Validate calendar/clock fields with Date, but preserve and accept all six
  // fractional digits instead of letting Date truncate the final three.
  return prefix === value.slice(0, 19);
}


function encodeCursor(createdAtOrder, sourceIdOrder) {
  return `${createdAtOrder}~${sourceIdOrder}`;
}

function decodeCursor(value) {
  if (typeof value !== "string" || value.length === 0 || value.length > MAX_CURSOR_LENGTH) return null;
  const separator = value.indexOf("~");
  if (separator <= 0 || separator !== value.lastIndexOf("~")) return null;
  const createdAtOrder = value.slice(0, separator);
  const sourceIdOrder = value.slice(separator + 1);
  if (!isCanonicalTimestamp(createdAtOrder) || !/^\d{128}$/.test(sourceIdOrder)) return null;
  return { createdAtOrder, sourceIdOrder };
}

function parseQuery(url) {
  const allowed = new Set(["kind", "target", "limit", "before", "author", "repliesTo"]);
  const values = new Map();
  for (const [key, value] of url.searchParams) {
    if (!allowed.has(key) || values.has(key)) return null;
    values.set(key, value);
  }

  const rawLimit = values.get("limit");
  let limit = DEFAULT_LIMIT;
  if (rawLimit !== undefined) {
    if (!/^[1-9][0-9]{0,2}$/.test(rawLimit)) return null;
    limit = Number(rawLimit);
    if (limit > MAX_LIMIT) return null;
  }

  let before = null;
  if (values.has("before")) {
    before = decodeCursor(values.get("before"));
    if (!before) return null;
  }

  // 身份模式的两种写法只能出现一个：一条请求要么问「我写的」，要么问「回我的」，没有第三种。
  const identityModes = ["author", "repliesTo"].filter((key) => values.has(key));
  if (identityModes.length > 1) return null;

  if (identityModes.length === 1) {
    // 与 `kind`/`target` **互斥**，理由见文件头：原函数 `comments_by_author(p_owner, p_token, p_limit,
    // p_offset)` / `comments_replies_to(...)` 只有身份参数，没有 kind/target。允许叠加就必须自创
    // 「我写的、并且落在这条方案下」这种客户端从没问过的语义，而且会让 400 的边界更难讲清。
    if (values.has("kind") || values.has("target")) return null;
    const who = values.get(identityModes[0]);
    if (!IDENTITY_ID_PATTERN.test(who)) return null;
    return { mode: identityModes[0], who, limit, before };
  }

  const kind = values.get("kind");
  const target = values.get("target");
  if (!ALLOWED_KINDS.has(kind) || typeof target !== "string" || target.length === 0 || target.length > MAX_TARGET_LENGTH) {
    return null;
  }

  return { mode: "thread", kind, target, limit, before };
}

// 查的是视图 `comments_visible`（迁移 0009），不是单张表：视图已经把「Supabase 影子」与
// 「CF 直写（0007 的 comments）」union 到同一组列、滤掉墓碑、并把 source_system 归一成
// 'supabase' / 'edge'。这里不再按 source_system 过滤 —— 再过滤就等于把本地写入又藏起来，
// 那正是这次要修的 bug。列的清单与顺序必须与视图逐字一致。
//
// `replies` 与客户端 [CommunityComments.threads] 的展示口径一致：客户端按「同一条线程（kind +
// target）+ `parent_id == 父 id`」分组，不看来源。D1 里两套来源各有自己的 id 空间（主键分别是
// `comments.id` 与 `community_comments_shadow.(source_system, source_id)`），但 `parent_id` 只有
// 裸 id、不带来源标记，新回复（edge）可以挂在旧评论（shadow）父级下；只按同源子查询就会把这类
// 跨源回复漏掉。这里直接查视图（视图已滤掉墓碑、overlay 隐藏行与非规范时间），按父 id 文本相等
// 计数，与客户端看到的那一页同口径；墓碑条件仍显式写出，免得以后视图口径变了悄悄多算。
// `liked` 只问当前查看者在 `comment_likes` 里有没有这一行；匿名（viewer 为 NULL）时
// `l.voter = NULL` 永不为真 → false。`liked` 不是 author_id，不会带出任何作者身份。
const THREAD_BASE_COLUMNS = `
  source_system, source_id, source_id_order, parent_source_id, kind, target, author, device_model, system_name, body, created_at, created_at_order, deleted_at,
         (SELECT count(*) FROM comment_likes l WHERE l.comment_id = comments_visible.source_id) AS likes`;
const THREAD_EXTRA_COLUMNS = `
         (SELECT count(*) FROM comments_visible r
           WHERE r.kind = comments_visible.kind
             AND r.target = comments_visible.target
             AND r.parent_source_id = comments_visible.source_id
             AND r.deleted_at IS NULL
             AND NOT EXISTS (
               SELECT 1 FROM airport_comment_hidden_overlay ah
                WHERE r.kind = 'airport'
                  AND ah.source_system = r.source_system
                  AND ah.source_id = r.source_id
                  AND ah.owner_id IS NOT ?
             )) AS replies,
         (SELECT count(*) FROM comment_likes l
           WHERE l.comment_id = comments_visible.source_id AND l.voter = ?) AS liked`;
const AIRPORT_VISIBILITY = `
  AND NOT EXISTS (
    SELECT 1 FROM airport_comment_hidden_overlay ah
     WHERE comments_visible.kind = 'airport'
       AND ah.source_system = comments_visible.source_system
       AND ah.source_id = comments_visible.source_id
       AND ah.owner_id IS NOT ?
  )`;
const FIRST_PAGE_SQL = `
  SELECT ${THREAD_BASE_COLUMNS},
         ${THREAD_EXTRA_COLUMNS}
  FROM comments_visible
  WHERE kind = ? AND target = ? AND deleted_at IS NULL
  ${AIRPORT_VISIBILITY}
  ORDER BY created_at_order DESC, source_id_order DESC
  LIMIT ?
`;
const NEXT_PAGE_SQL = `
  SELECT ${THREAD_BASE_COLUMNS},
         ${THREAD_EXTRA_COLUMNS}
  FROM comments_visible
  WHERE kind = ? AND target = ? AND deleted_at IS NULL
    AND (created_at_order < ? OR (created_at_order = ? AND source_id_order < ?))
  ${AIRPORT_VISIBILITY}
  ORDER BY created_at_order DESC, source_id_order DESC
  LIMIT ?
`;
// 附件列（replies / liked）读不出来时的退路：仍然是同一页评论，只是这两格退回中性值，
// 不让整条线程跟着 503（与 loadAuthorIds / loadRemovalState 的失败口径一致）。
const FIRST_PAGE_NEUTRAL_SQL = `
  SELECT ${THREAD_BASE_COLUMNS}
  FROM comments_visible
  WHERE kind = ? AND target = ? AND deleted_at IS NULL
  ${AIRPORT_VISIBILITY}
  ORDER BY created_at_order DESC, source_id_order DESC
  LIMIT ?
`;
const NEXT_PAGE_NEUTRAL_SQL = `
  SELECT ${THREAD_BASE_COLUMNS}
  FROM comments_visible
  WHERE kind = ? AND target = ? AND deleted_at IS NULL
    AND (created_at_order < ? OR (created_at_order = ? AND source_id_order < ?))
  ${AIRPORT_VISIBILITY}
  ORDER BY created_at_order DESC, source_id_order DESC
  LIMIT ?
`;

// ---------------------------------------------------------------- 身份读（「我的评论」/「回复我的」）
//
// 这两条读顶替 Supabase 的两个只读原函数，语义逐条照抄，不自己发明：
//
//   `comments_by_author(p_owner, p_token, p_limit, p_offset)` →
//     `id, kind, target, title, body, created_at, replies, likes, ref`
//     出处 `server/supabase/migrations/20261203040000_comments_by_author_ref.sql`（初版 20261120140000，
//     20261203010000 公开化）。所有**我写的**评论，起头的与回别人的都在里面（它不筛 `parent_id`）。
//
//   `comments_replies_to(p_owner, p_token, p_limit, p_offset)` →
//     `id, parent_id, kind, target, title, author, body, created_at, parent_body, ref`
//     出处 `server/supabase/migrations/20261203050000_inbox_ref.sql`（初版 20261120140000）。
//     **别人**回在我写过的评论底下的那些：`join community_comments c on c.id = r.parent_id` 之后
//     要求父评论是我的（`c.author_id` 认得出是我），并且 `r.author_id <> c.author_id`
//     （我自己回自己的不算「回复我的」）。
//
// 两个原函数都**只认身份**（`p_owner` 与 `p_token`），没有 kind/target 参数，所以这两个模式与
// `kind`+`target` 的线程读互斥（见 `parseQuery`）。
//
// 为什么不再走 `comments_visible` 视图：那个视图（0009 → 0022 → 0032）**没有 `author_id`** 这一列，
// 而这两条读全靠它收窄。0022 给影子表补上了这列，但视图的列名与列序是线程读的隐式契约（0032 的注释
// 写死了），往里加列是另一件事。所以这里照 `inbox-read.js` 的 `mine` CTE 那套写法，**直接从两张底表
// 拼**（影子 `community_comments_shadow` + 本机 `comments`），墓碑与 0032 的 overlay 谓词逐字照抄 ——
// 少抄 overlay 就会让「自己删掉的历史评论」在我的列表里复活。
//
// 身份怎么认：`author_id` 等值（`?author=` / `?repliesTo=` 给的十进制 id）；**另外**当请求头里带了
// 认得出来的 token、且它的 userId 就是那个 id 时，再按原函数的名字兜底认一遍
// （`author_id = '' AND author = <我的显示名>`）—— 线上 `community_comments_shadow` 的 1082 行
// `author_id` **全是空串**（2026-12-16 只读核对），只认 id 的话历史评论一条都读不到。没有 token、
// token 认不出、或 userId 与参数不符时 `nm` 是空串，名字兜底整条不生效（等于只认 id）。

/** `me(who, nm)`：一次绑定，后面各处 `(SELECT … FROM me)` 引用 —— 与 `inbox-read.js` 的 ctx 同一手法。 */
const MINE_CTX = "me(who, nm) AS (VALUES (?, ?))";

/** 影子里「看得见」的那一支：墓碑 + 0032 的 overlay（被按住的历史评论不在任何列表里）。 */
const SHADOW_VISIBLE_PREDICATE = `
      s.source_system = 'supabase' AND s.deleted_at IS NULL
      AND s.kind IN ('plan', 'app', 'recommend', 'airport') AND s.target IS NOT NULL
      AND NOT EXISTS (
        SELECT 1 FROM comment_hidden_overlay o
         WHERE o.source_system = 'supabase' AND o.source_id = s.source_id
      )`;

/**
 * 影子里「我写的」那几行，**拆成两支**而不是一句 `author_id = ? OR author = ?`。
 *
 * 为什么要拆（2026-12-16 线上 D1 实测）：`OR` 会让 `comment_shadow_author_id_idx` 与
 * `comment_shadow_author_idx` 同时失效，一次读从 0 行 / 185 行变成 1085 行整表扫 —— 那就是
 * 2026-12-15 把当日读额度烧穿的形状。拆开之后 id 那一支走 author_id 索引，名字那一支走 author 索引。
 *
 * 名字那一支**只在拿到显示名时才拼**（`named`）：没带 token、token 认不出、或 userId 与 `?author=`
 * 不符时它整段不出现，读一次的代价就只剩一条索引。它是原函数的行为（`author_id = '' AND author =
 * p_owner`）—— 线上 1082 行影子的 `author_id` 全是空串，只认 id 的话历史评论一条也读不到。
 */
function shadowMineRows(named) {
  const columns = `s.source_id_order AS source_id_order,
           coalesce(s.created_at_order, s.created_at) AS created_at_order,
           s.source_id AS source_id, s.parent_source_id AS parent_source_id,
           s.kind AS kind, s.target AS target, s.author AS author, s.body AS body,
           s.created_at AS created_at`;
  const branches = [`SELECT ${columns}
      FROM community_comments_shadow s
     WHERE ${SHADOW_VISIBLE_PREDICATE} AND s.author_id = (SELECT who FROM me)`];
  if (named) {
    branches.push(`SELECT ${columns}
      FROM community_comments_shadow s
     WHERE ${SHADOW_VISIBLE_PREDICATE} AND s.author_id = '' AND s.author = (SELECT nm FROM me)`);
  }
  return branches.join("\n    UNION ALL\n    ");
}

/** 本机 `comments` 里我写的那几行（本机行一定有 `author_id`，没有名字兜底这一说）。 */
const LOCAL_MINE_ROWS = `SELECT substr(hex(zeroblob(64)), 1, 128 - length(c.id)) || c.id AS source_id_order,
           c.created_at AS created_at_order,
           c.id AS source_id, c.parent_id AS parent_source_id,
           c.kind AS kind, c.target AS target, c.author AS author, c.body AS body,
           c.created_at AS created_at
      FROM comments c
     WHERE c.deleted_at IS NULL AND c.author_id = (SELECT who FROM me)`;

/** 「我的评论」的行源：影子（可能两支）+ 本机一支。列与 `comments_visible` 的两支同名。 */
function mineRows(named) {
  return `(
    ${shadowMineRows(named)}
    UNION ALL
    ${LOCAL_MINE_ROWS}
  )`;
}

/** 我写过的那些评论的 id（「回复我的」按父评论收窄）；拆法与 `shadowMineRows` 同一个理由。 */
function mineIdsCTE(named) {
  const branches = [`SELECT s.source_id AS id
      FROM community_comments_shadow s
     WHERE ${SHADOW_VISIBLE_PREDICATE} AND s.author_id = (SELECT who FROM me)`];
  if (named) {
    branches.push(`SELECT s.source_id AS id
      FROM community_comments_shadow s
     WHERE ${SHADOW_VISIBLE_PREDICATE} AND s.author_id = '' AND s.author = (SELECT nm FROM me)`);
  }
  return `mine(id) AS (
    ${branches.join("\n    UNION ALL\n    ")}
    UNION ALL
    SELECT c.id AS id FROM comments c
     WHERE c.deleted_at IS NULL AND c.author_id = (SELECT who FROM me)
  )`;
}

/**
 * 「回复我的」要排除**我自己回自己**的那几条（原函数 `r.author_id <> c.author_id`）。
 *
 * 影子老行的 `author_id` 是空串（线上 1082 行全是），只比 id 的话「我自己的回复」会出现在
 * 「回复我的」里；所以与认人那一支同样处理：拿到显示名时也按名字把这类行排除掉。没拿到显示名
 * 时退化成只比 id —— 与 Supabase 那边的口径一致（那边 `author_id` 永远是填好的）。
 */
const SHADOW_NOT_MINE_PREDICATE = `NOT (
        coalesce(s.author_id, '') = (SELECT who FROM me)
        OR ((SELECT nm FROM me) <> '' AND coalesce(s.author_id, '') = '' AND s.author = (SELECT nm FROM me))
      )`;

/** 别人回在我评论底下的那些：父评论在我的集合里，作者不是我（原函数 `r.author_id <> c.author_id`）。 */
const REPLY_ROWS = `(
    SELECT 'supabase' AS source_system, s.source_id AS source_id,
           s.source_id_order AS source_id_order,
           coalesce(s.created_at_order, s.created_at) AS created_at_order,
           s.parent_source_id AS parent_source_id, s.kind AS kind, s.target AS target,
           s.author AS author, s.body AS body, s.created_at AS created_at
      FROM community_comments_shadow s
     WHERE ${SHADOW_VISIBLE_PREDICATE}
       AND s.parent_source_id IN (SELECT id FROM mine)
       AND ${SHADOW_NOT_MINE_PREDICATE}
    UNION ALL
    SELECT 'edge' AS source_system, c.id AS source_id,
           substr(hex(zeroblob(64)), 1, 128 - length(c.id)) || c.id AS source_id_order,
           c.created_at AS created_at_order,
           c.parent_id AS parent_source_id, c.kind AS kind, c.target AS target,
           c.author AS author, c.body AS body, c.created_at AS created_at
      FROM comments c
     WHERE c.deleted_at IS NULL
       AND c.parent_id IN (SELECT id FROM mine)
       AND coalesce(c.author_id, '') <> (SELECT who FROM me)
  )`;

/** 父评论的正文（「回我的」那一行要能显示它在回哪一句）；两支的 id 与上面同一套。 */
const PARENT_ROWS = `parents(id, body) AS (
    SELECT source_id, body FROM community_comments_shadow
     WHERE source_system = 'supabase' AND deleted_at IS NULL
    UNION ALL
    SELECT id, body FROM comments WHERE deleted_at IS NULL
  )`;

/**
 * `title` 与 `ref` 与原函数同义：前者是这一条落在哪一行数据（方案标题 / 机场名 / 推荐条目名），
 * 后者是那行的 id（方案 id / 机场 id / 推荐条目 id；应用页与认不出的 kind 给 0）。
 *
 * 投影里三张并集视图（0015 / 0016 / 0023）已经各有一支「本机刚写的」，所以 `plans_visible` 这类
 * 查得到刚提交的那一条，与线程读看到的行是同一套。
 */
const TITLE_COLUMN = `coalesce(CASE v.kind
      WHEN 'plan' THEN (SELECT substr(p.title, 1, 120) FROM plans_visible p WHERE p.id = v.target)
      WHEN 'airport' THEN (SELECT substr(a.name, 1, 120) FROM airport_entries_visible a WHERE a.id = v.target)
      WHEN 'recommend' THEN (SELECT substr(r.name, 1, 120) FROM recommendations_visible r
                              WHERE r.url = v.target ORDER BY r.id DESC LIMIT 1)
      ELSE ''
    END, '')`;

const REF_COLUMN = `coalesce(CASE v.kind
      WHEN 'plan' THEN cast(nullif(v.target, '') AS INTEGER)
      WHEN 'airport' THEN cast(nullif(v.target, '') AS INTEGER)
      WHEN 'recommend' THEN (SELECT cast(r.id AS INTEGER) FROM recommendations_visible r
                              WHERE r.url = v.target ORDER BY r.id DESC LIMIT 1)
      ELSE 0
    END, 0)`;

/** 某一条评论底下有几条回复：两支各数一次（各自有索引，别走视图整表扫）。 */
const REPLY_COUNT = `(
      (SELECT count(*) FROM comments c2 WHERE c2.parent_id = v.source_id AND c2.deleted_at IS NULL)
    + (SELECT count(*) FROM community_comments_shadow s2
        WHERE s2.source_system = 'supabase' AND s2.parent_source_id = v.source_id AND s2.deleted_at IS NULL)
    )`;

const LIKE_COUNT = `(SELECT count(*) FROM comment_likes l WHERE l.comment_id = v.source_id)`;

// 游标谓词与线程读同一套（微秒序 + 补零 id 序），所以 `nextBefore` 的语义不用另讲。
const IDENTITY_CURSOR = "(created_at_order < ? OR (created_at_order = ? AND source_id_order < ?))";

/** 「我的评论」那一页：`author` 模式，列序照 `comments_by_author`。 */
function authorPageSQL(named, cursor) {
  return `
  WITH ${MINE_CTX}
  SELECT v.source_id AS id, v.kind AS kind, v.target AS target, ${TITLE_COLUMN} AS title,
         v.body AS body, v.created_at AS created_at,
         ${REPLY_COUNT} AS replies, ${LIKE_COUNT} AS likes, ${REF_COLUMN} AS ref,
         v.created_at_order AS created_at_order, v.source_id_order AS source_id_order
    FROM ${mineRows(named)} AS v
   ${cursor ? `WHERE ${IDENTITY_CURSOR}` : ""}
   ORDER BY v.created_at_order DESC, v.source_id_order DESC
   LIMIT ?
`;
}

/** 「回复我的」那一页：`repliesTo` 模式，列序照 `comments_replies_to`（多了 `author` / `parent_body`）。 */
function repliesPageSQL(named, cursor) {
  return `
  WITH ${MINE_CTX}, ${mineIdsCTE(named)}, ${PARENT_ROWS}
  SELECT v.source_id AS id, v.parent_source_id AS parent_id,
         v.kind AS kind, v.target AS target, ${TITLE_COLUMN} AS title,
         coalesce(v.author, '') AS author, v.body AS body, v.created_at AS created_at,
         coalesce((SELECT p.body FROM parents p WHERE p.id = v.parent_source_id), '') AS parent_body,
         ${REF_COLUMN} AS ref,
         v.created_at_order AS created_at_order, v.source_id_order AS source_id_order
    FROM ${REPLY_ROWS} AS v
   ${cursor ? `WHERE ${IDENTITY_CURSOR}` : ""}
   ORDER BY v.created_at_order DESC, v.source_id_order DESC
   LIMIT ?
`;
}

/**
 * 两条身份读的 SQL，导出是为了让真引擎探针跑**原文**（与 `inbox-read.js` 的 `INBOX_SQL` 同一个理由）：
 * 抄一份去探，验的就是抄的那份。导出的这两组是 `named` 变体（最全的那一条：id + 名字兜底 + 游标）。
 */
export const COMMENT_IDENTITY_SQL = Object.freeze({
  author: Object.freeze({ first: authorPageSQL(true, false), next: authorPageSQL(true, true) }),
  repliesTo: Object.freeze({ first: repliesPageSQL(true, false), next: repliesPageSQL(true, true) }),
  /** 生成器本体：探针要跑「没带 token」那一支（`named = false`，少一段 UNION）时用它。 */
  build: Object.freeze({ author: authorPageSQL, repliesTo: repliesPageSQL }),
});

/**
 * 身份读的行校验：形状不对就整页失败，绝不静默跳过一行（与线程读同一条规矩）。
 *
 * 与线程读那一段的差别只有两点：`source_system` 不再进结果（这一段是拼好的两支，只用来排序），
 * 以及 `created_at_order` 允许是 `created_at` 的兜底值 —— 所以这里不强制两者逐字相等，但都必须是
 * 规范微秒串。`deleted_at` 不可能非空：两支的谓词里已经滤掉了。
 */
function assertIdentityRow(row) {
  if (typeof row.id !== "string" || !/^[1-9][0-9]*$/.test(row.id) || row.id.length > 128 ||
      !ALLOWED_KINDS.has(row.kind) || typeof row.target !== "string" || row.target.length === 0 ||
      typeof row.body !== "string" || !isCanonicalTimestamp(row.created_at) ||
      !isCanonicalTimestamp(row.created_at_order) ||
      typeof row.source_id_order !== "string" || row.source_id_order !== row.id.padStart(128, "0")) {
    throw new Error("invalid_shadow_row");
  }
}

/**
 * 请求头里的 token 认出来的显示名；**只在它的 userId 就是查询串里那个人**时才用。
 *
 * 空串 = 这一趟不用名字兜底（没带 token / token 认不出 / userId 与参数不符 / Worker 没配身份密钥）。
 * 不抛错：读口是公开的，一条只影响「要不要顺带按名字认老行」的分支不该把整页读成 503。
 */
async function displayNameOf(request, env, who) {
  try {
    const credential = (request.headers.get("Authorization") ?? "").trim() ||
      (request.headers.get("X-Canta-Token") ?? "").trim();
    if (credential.length === 0) return "";
    const identity = await resolveIdentity(request, env);
    if (!identity || String(identity.userId ?? "") !== String(who)) return "";
    return typeof identity.displayName === "string" ? identity.displayName : "";
  } catch {
    return "";
  }
}


const READINESS_SQL = `
  SELECT snapshot_generation, baseline_complete, outbox_caught_up, outbox_lag_seconds,
         last_reconciled_at, unexplained_diffs
  FROM comment_readiness_metadata WHERE singleton_id = 1
`;

export function validReadiness(metadata, now = Date.now()) {
  if (!metadata || typeof metadata.snapshot_generation !== "string" || metadata.snapshot_generation.length === 0) return false;
  if (Number(metadata.baseline_complete) !== 1 || Number(metadata.outbox_caught_up) !== 1) return false;
  if (!Number.isInteger(metadata.outbox_lag_seconds) || metadata.outbox_lag_seconds < 0 || metadata.outbox_lag_seconds > MAX_OUTBOX_LAG_SECONDS) return false;
  if (!Number.isInteger(metadata.unexplained_diffs) || metadata.unexplained_diffs !== 0) return false;
  if (!isCanonicalTimestamp(metadata.last_reconciled_at)) return false;
  const reconciledAt = Date.parse(metadata.last_reconciled_at);
  return reconciledAt <= now && now - reconciledAt <= MAX_RECONCILE_AGE_MS;
}

function inClause(count) {
  return Array.from({ length: count }, () => "?").join(", ");
}

function chunksOf(items, size) {
  const out = [];
  for (let i = 0; i < items.length; i += size) out.push(items.slice(i, i + size));
  return out;
}

/**
 * 这一页评论的 `author_id`。`comments_visible` 的列序是读侧的隐式契约（0009/0022/0032 注释），
 * 不往视图里加列，改按来源回底表取：影子表在 0022 有 author_id，本机 comments 表本来就有。
 * 取不到/表坏了就答空串（作者认不出 → author_removed 只能是 null，不影响评论本身）。
 */
async function loadAuthorIds(env, rows) {
  const ids = new Map();
  const shadow = [...new Set(rows.filter((r) => r.source_system === "supabase").map((r) => String(r.source_id)))];
  const local = [...new Set(rows.filter((r) => r.source_system === "edge").map((r) => String(r.source_id)))];
  for (const chunk of chunksOf(shadow, 80)) {
    const result = await env.DB.prepare(
      `SELECT source_id, author_id FROM community_comments_shadow WHERE source_system = 'supabase' AND source_id IN (${inClause(chunk.length)})`,
    ).bind(...chunk).all();
    for (const row of result?.results ?? []) ids.set(`supabase:${String(row.source_id)}`, String(row.author_id ?? ""));
  }
  for (const chunk of chunksOf(local, 80)) {
    const result = await env.DB.prepare(
      `SELECT id, author_id FROM comments WHERE id IN (${inClause(chunk.length)})`,
    ).bind(...chunk).all();
    for (const row of result?.results ?? []) ids.set(`edge:${String(row.id)}`, String(row.author_id ?? ""));
  }
  return ids;
}

function addPackages(map, owner, text) {
  let set = map.get(owner);
  let parsed;
  try { parsed = JSON.parse(text ?? "[]"); } catch { return; }
  if (!Array.isArray(parsed)) return;
  if (!set) { set = new Set(); map.set(owner, set); }
  for (const value of parsed) if (typeof value === "string") set.add(value);
}

/**
 * 「写这条 app 评论的人到底卸没卸这个包」需要的两份清单（原 `comments_for` 的 author_removed 口径）：
 *  * 他任一非测试方案（plans_visible：Supabase 投影 + CF 新写，去掉删除/应用说明覆盖）
 *  * 他的卸载记录（deletion_records：含未公开记录，只拿来判「这一个包在不在清单里」，不回传清单）
 * 命中 → true；留过任一清单但没命中 → false；什么清单都没有/认不出人 → null。
 */
async function loadRemovalState(env, owners) {
  const plans = new Map();
  const deletions = new Map();
  const hasPlan = new Set();
  const hasDeletion = new Set();
  for (const chunk of chunksOf(owners, 80)) {
    const rows = await env.DB.prepare(
      `SELECT owner, packages_json FROM plans_visible WHERE COALESCE(is_test, 0) = 0 AND owner IN (${inClause(chunk.length)})`,
    ).bind(...chunk).all();
    for (const row of rows?.results ?? []) {
      const owner = String(row.owner ?? "");
      if (owner === "") continue;
      hasPlan.add(owner);
      addPackages(plans, owner, row.packages_json);
    }
    const records = await env.DB.prepare(
      `SELECT owner, uninstall_json FROM deletion_records WHERE owner IN (${inClause(chunk.length)})`,
    ).bind(...chunk).all();
    for (const row of records?.results ?? []) {
      const owner = String(row.owner ?? "");
      if (owner === "") continue;
      hasDeletion.add(owner);
      addPackages(deletions, owner, row.uninstall_json);
    }
  }
  return { plans, deletions, hasPlan, hasDeletion };
}

async function loadReportStates(env, rows) {
  const states = new Map();
  const ids = [...new Set(rows.map((row) => String(row.source_id)))];
  for (const chunk of chunksOf(ids, 80)) {
    try {
      const result = await env.DB.prepare(
        `SELECT comment_source, comment_id, id, status, agree_count, disagree_count
           FROM comment_reports
          WHERE comment_id IN (${inClause(chunk.length)})`,
      ).bind(...chunk).all();
      for (const row of result?.results ?? []) {
        states.set(`${String(row.comment_source)}:${String(row.comment_id)}`, row);
      }
    } catch {
      // 举报表还没建 / 读失败：评论本身照常返回，只是不带举报状态。
    }
  }
  return states;
}

export async function readComments(request, env) {
  if (request.method !== "GET") {
    return jsonResponse({ error: "method_not_allowed" }, 405, { Allow: "GET" });
  }

  if (!env.DB || typeof env.DB.prepare !== "function") {
    return jsonResponse({ error: "service_unavailable" }, 503);
  }

  // 评论的写入权威已经在 D1：`comments`（CF 直写）与导入的影子经 `comments_visible` 并成一条
  // 时间线。旧的 `comment_readiness_metadata` 闸门量的是「Supabase 影子追上没有」；Supabase 数据面
  // 402 之后它永远对不上账，读口只能恒 503，客户端被迫回退同样不通的 Supabase（详情页加载被拖慢
  // 几秒到几十秒）。现在直接读 D1，就绪元数据只留给老对账链路自己用。
  const query = parseQuery(new URL(request.url));
  if (!query) return jsonResponse({ error: "invalid_query" }, 400);

  if (query.mode !== "thread") return await readIdentityComments(request, env, query);

  try {
    // 查看者只从请求头的凭据认（`resolveIdentity`：Authorization Bearer → X-Canta-Token）。
    // 没带 / 认不出 / Worker 没配身份密钥都算匿名：liked 给 false，评论本身照常读。
    let viewer = "";
    try {
      const identity = await resolveIdentity(request, env);
      if (identity && identity.userId !== null && identity.userId !== undefined) viewer = String(identity.userId);
    } catch {
      viewer = "";
    }
    const fetchLimit = query.limit + 1;
    const cursorBinds = query.before
      ? [query.before.createdAtOrder, query.before.createdAtOrder, query.before.sourceIdOrder]
      : [];
    // 匿名绑 NULL：`ah.owner_id IS NOT NULL` 命中隐藏覆盖，隐藏评论不会漏给匿名；
    // 已登录查看者只保留本人作者 id 的那一条「仅作者可见」评论。
    const voterBind = viewer === "" ? null : viewer;
    let result = null;
    try {
      // 占位符顺序：replies 子查询 → liked → kind/target →（游标）→ airport 可见性 → LIMIT。
      const statement = query.before
        ? env.DB.prepare(NEXT_PAGE_SQL).bind(voterBind, voterBind, query.kind, query.target, ...cursorBinds, voterBind, fetchLimit)
        : env.DB.prepare(FIRST_PAGE_SQL).bind(voterBind, voterBind, query.kind, query.target, voterBind, fetchLimit);
      result = await statement.all();
    } catch {
      result = null;
    }
    if (!result || !Array.isArray(result.results)) {
      // replies / liked 查询失败（迁移没跟上等）→ 退回只带 likes 的老查询，两格给中性值。
      try {
        const statement = query.before
          ? env.DB.prepare(NEXT_PAGE_NEUTRAL_SQL).bind(query.kind, query.target, ...cursorBinds, voterBind, fetchLimit)
          : env.DB.prepare(FIRST_PAGE_NEUTRAL_SQL).bind(query.kind, query.target, voterBind, fetchLimit);
        result = await statement.all();
      } catch {
        result = null;
      }
    }
    if (!result || !Array.isArray(result.results)) return jsonResponse({ error: "read_failed" }, 503);

    const hasMore = result.results.length > query.limit;
    const pageRows = result.results.slice(0, query.limit);
    for (const row of pageRows) {
      if (!ALLOWED_SOURCE_SYSTEMS.has(row.source_system) ||
          typeof row.source_id !== "string" || !/^[1-9][0-9]*$/.test(row.source_id) || row.source_id.length > 128 ||
          !/^\d{128}$/.test(row.source_id_order) || row.source_id_order !== row.source_id.padStart(128, "0") ||
          !ALLOWED_KINDS.has(row.kind) || typeof row.target !== "string" || row.target.length === 0 ||
          (row.parent_source_id !== null && (typeof row.parent_source_id !== "string" || row.parent_source_id.length === 0)) ||
          typeof row.author !== "string" || typeof row.device_model !== "string" || typeof row.system_name !== "string" ||
          typeof row.body !== "string" || !isCanonicalTimestamp(row.created_at) ||
          !isCanonicalTimestamp(row.created_at_order) || row.created_at_order !== row.created_at || row.deleted_at !== null) {
        throw new Error("invalid_shadow_row");
      }
    }
    // 作者 id 与「删/未删」只是附加信息：附加查询失败时退回空串/null，不让整条线程 503。
    let authorIds = new Map();
    try { authorIds = await loadAuthorIds(env, pageRows); } catch { authorIds = new Map(); }
    const appAuthors = new Set();
    for (const row of pageRows) {
      if (row.kind !== "app") continue;
      const id = authorIds.get(`${row.source_system}:${String(row.source_id)}`);
      if (id) appAuthors.add(id);
    }
    let removal = { plans: new Map(), deletions: new Map(), hasPlan: new Set(), hasDeletion: new Set() };
    if (appAuthors.size > 0) {
      try { removal = await loadRemovalState(env, [...appAuthors]); } catch {
        removal = { plans: new Map(), deletions: new Map(), hasPlan: new Set(), hasDeletion: new Set() };
      }
    }
    let reports = new Map();
    try { reports = await loadReportStates(env, pageRows); } catch { reports = new Map(); }
    const visible = pageRows.map((row) => {
      const authorId = authorIds.get(`${row.source_system}:${String(row.source_id)}`) ?? "";
      const report = reports.get(`${row.source_system}:${String(row.source_id)}`);
      let authorRemoved = null;
      if (row.kind === "app" && authorId !== "") {
        const inPlan = removal.plans.get(authorId)?.has(row.target) ?? false;
        const inDeletion = removal.deletions.get(authorId)?.has(row.target) ?? false;
        if (inPlan || inDeletion) authorRemoved = true;
        else if (removal.hasPlan.has(authorId) || removal.hasDeletion.has(authorId)) authorRemoved = false;
      }
      const repliesValue = Number(row.replies ?? 0);
      const replies = Number.isFinite(repliesValue) && repliesValue > 0 ? Math.trunc(repliesValue) : 0;
      return {
        id: String(row.source_id),
        parentId: row.parent_source_id === null ? null : String(row.parent_source_id),
        kind: row.kind,
        target: row.target,
        author: row.author,
        authorId,
        deviceModel: row.device_model,
        systemName: row.system_name,
        body: row.body,
        createdAt: row.created_at,
        likes: Number(row.likes ?? 0),
        replies,
        liked: row.liked === 1 || row.liked === true,
        authorRemoved,
        ...(report ? {
          reportId: Number(report.id ?? 0),
          reportStatus: String(report.status ?? ""),
          reportAgree: Number(report.agree_count ?? 0),
          reportDisagree: Number(report.disagree_count ?? 0),
        } : {}),
        createdAtOrder: row.created_at_order,
        sourceIdOrder: row.source_id_order,
      };
    });
    const last = visible.at(-1);
    return jsonResponse({
      items: visible.map(({ createdAtOrder, sourceIdOrder, ...item }) => item),
      nextBefore: hasMore && last ? encodeCursor(last.createdAtOrder, last.sourceIdOrder) : null,
    }, 200);
  } catch {
    // Keep incomplete/unavailable data distinct from a legitimate empty result.
    return jsonResponse({ error: "read_failed" }, 503);
  }
}

/**
 * 「我的评论」（`?author=`）与「回复我的」（`?repliesTo=`）：同一道 readiness 闸门之后才进来
 * （`readComments` 里那一关对三个模式一视同仁，**不绕**），返回形状与 Supabase 那两个原函数逐列同名。
 *
 * `id` / `parent_id` 发**字符串**：本机写入的 id 是 16 位十进制，超过 2^53 之后 JSON 数字会丢精度
 * （线程读也是这么发的）。客户端的 `longOrNull`（`content.toLongOrNull()`）两种写法都吃。
 */
async function readIdentityComments(request, env, query) {
  const name = await displayNameOf(request, env, query.who);
  const fetchLimit = query.limit + 1;
  const cursor = query.before;
  // `name` 为空 = 这一趟不拼名字兜底那一支（少一条索引的代价）。
  const sql = query.mode === "author"
    ? authorPageSQL(name !== "", Boolean(cursor))
    : repliesPageSQL(name !== "", Boolean(cursor));
  const binds = [query.who, name];
  if (cursor) binds.push(cursor.createdAtOrder, cursor.createdAtOrder, cursor.sourceIdOrder);
  binds.push(fetchLimit);

  let rows;
  try {
    const result = await env.DB.prepare(sql).bind(...binds).all();
    if (!result || !Array.isArray(result.results)) return jsonResponse({ error: "read_failed" }, 503);
    rows = result.results;
  } catch {
    // 视图 / 底表缺列（迁移没跟上）也是这一类：答「这次没读到」，绝不答一份空列表。
    return jsonResponse({ error: "read_failed" }, 503);
  }

  try {
    const hasMore = rows.length > query.limit;
    const visible = rows.slice(0, query.limit);
    visible.forEach(assertIdentityRow);
    const last = visible.at(-1);
    const items = visible.map((row) => {
      const base = {
        id: String(row.id),
        kind: row.kind,
        target: row.target,
        title: typeof row.title === "string" ? row.title : "",
        body: row.body,
        created_at: row.created_at,
      };
      if (query.mode === "author") {
        return {
          ...base,
          replies: Number(row.replies ?? 0),
          likes: Number(row.likes ?? 0),
          ref: Number(row.ref ?? 0),
        };
      }
      return {
        id: String(row.id),
        parent_id: row.parent_id === null || row.parent_id === undefined ? null : String(row.parent_id),
        kind: row.kind,
        target: row.target,
        title: typeof row.title === "string" ? row.title : "",
        author: typeof row.author === "string" ? row.author : "",
        body: row.body,
        created_at: row.created_at,
        parent_body: typeof row.parent_body === "string" ? row.parent_body : "",
        ref: Number(row.ref ?? 0),
      };
    });
    return jsonResponse({
      items,
      nextBefore: hasMore && last ? encodeCursor(last.created_at_order, last.source_id_order) : null,
    }, 200);
  } catch {
    return jsonResponse({ error: "read_failed" }, 503);
  }
}
