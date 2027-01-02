// 称号「赞助者」的明细读口：`sponsor_by_owner(p_owner)` 的 D1 版。
//
//   GET /api/v1/sponsor-owner?owner=<id>
//
// 为什么要有：客户端 `UserTitles.sponsorByOwner()` 只 `rpc.post("sponsor_by_owner")`，而 Supabase
// 数据面整体 402 —— 点开「赞助者」那枚称号永远是空的。赞助墙本身的读写已经在边缘（读是
// `snapshot-read.js` 的 `sponsorEntries`，写是 `post-write.js` 的 `sponsor_add` / `sponsor_mine` /
// `sponsor_hide`），缺的只是「某个人的逐笔」这一面。
//
// 数据源与归属判断，与赞助墙同源、与称号计数同口径：
//   * 本机权威表 `sponsor_entries`（0011）：`owner = ? AND hidden = 0 AND anonymous = 0`；
//   * 投影 `sponsor_entries_snapshot`（0006）：`owner = ? AND anonymous = 0`，再 `NOT EXISTS`
//     去掉 `sponsor_hidden_overlay`（0031）盖住的那些 —— 投影是整表覆盖，自己摘掉的那笔只能靠
//     overlay 记，读的时候用它滤（与 `sponsor_entries_visible` 视图同一条谓词）；
//   * 两张表都查而不是只用视图：视图不带 `note`（0015 / 0031 的列序里就没有它），而明细要留言。
//
// `anonymous = 0` 这一条是**照现有代码的口径**，不是新造的隐私规则：`title-read.js` 的
// `COUNTS_SQL` 算「赞助者」这枚称号时就是 `hidden = 0 AND anonymous = 0` / `anonymous = 0`。
// 也就是说匿名赞助本来就不产生这枚称号，明细里也不列它 —— 于是「匿名赞助带出主人」这件事在这里
// 根本无从发生（响应里逐笔也没有任何 owner / name 字段，只有 id / 金额 / 笔数 / 时间）。
//
// 与原文的差异只有两处，都是这一层的成本约束：
//   1. 原文每次 `throttle_write('sponsor_by_owner', 60, 60)` 限速。这是**读**口、匿名可调，
//      边缘的读侧一律不限速（`title-read.js` / `snapshot-read.js` 同一条规矩），省掉那一张表；
//   2. 原文 `jsonb_agg` 没有上限。这里 `LIMIT 200`：逐笔明细是给人看的列表，不是导出接口。
//
// 返回形状与原文**逐键相同**（客户端 `SponsorOwnerDetail` 就按这套键解析，多一个 `pkg` 那种都算
// 形状漂移）：`{ owner, total_exact, count, entries[{id, kind, amount_exact, token_count, note,
// anonymous, created_at}] }`。`id` 发**字符串**：本机 id 是 16 位十进制，超过 2^53，JSON 数字
// 会被截；客户端按 `contentOrNull.toLongOrNull` 读，两种情况都吃。

const SPONSOR_OWNER_PATH = "/api/v1/sponsor-owner";

// 逐笔明细的上限。原文没有这个数；一页翻不完的明细本来也没人看，而每一次读都算 D1 的行数。
const MAX_ENTRIES = 200;

// owner 的形状：十进制身份号（`sponsor_entries.owner` 与 `identity_principal.user_id` 都是这套），
// 或者客户端自报的 token 形状（老身份没换到 owner 号时 `Identity.owner` 就是 token 本身）。
// 长度照 `sponsor_entries.owner` 的 CHECK（1..60）。别的写法一律 400：静默忽略不成立的 owner
// 会把整张表的某一段读成「他的赞助」。
const OWNER_PATTERN = /^[A-Za-z0-9_-]{1,60}$/;

const OWNED_LOCAL_SQL = `
  SELECT w.id AS id, w.kind AS kind, w.amount_yuan AS amount_exact,
         w.token_count AS token_count, w.note AS note,
         w.anonymous AS anonymous, w.created_at AS created_at
    FROM sponsor_entries w
   WHERE w.owner = ? AND w.hidden = 0 AND w.anonymous = 0
`;

// 投影里没有 `note` 列（0006 的列清单里就没有它），所以这一支的留言恒为空串 ——
// 与「匿名的留言不露」是两个不同的理由，别混。
function ownedSnapshotSql(overlay) {
  return `
  SELECT s.id AS id, s.kind AS kind, s.amount_exact AS amount_exact,
         s.token_count AS token_count, '' AS note,
         s.anonymous AS anonymous, s.created_at AS created_at
    FROM sponsor_entries_snapshot s
   WHERE s.owner = ? AND s.anonymous = 0${
    overlay
      ? `
     AND NOT EXISTS (
       SELECT 1 FROM sponsor_hidden_overlay o
        WHERE o.source_system = 'supabase' AND o.source_id = s.id
     )`
      : ""
  }
`;
}

function ownedUnion({ overlay, local = true, snapshot = true }) {
  const parts = [];
  if (local) parts.push(OWNED_LOCAL_SQL);
  if (snapshot) parts.push(ownedSnapshotSql(overlay));
  return { sql: parts.join(" UNION ALL "), parts: parts.length };
}

// 从「最完整」往「最少依赖」降级。每一条都在真引擎上跑得通：
//   1. 两张表 + overlay：正常形态；
//   2. 去掉 overlay：0031 还没应用时 `sponsor_hidden_overlay` 不存在，别把那笔读成 503；
//   3. 只剩本机表：0006 的投影不存在（或读坏了）；
//   4. 只剩投影：0011 的本机表不存在。
// 四步都失败才算这次读不到 —— 与 `snapshot-read.js` 对视图缺失的降级同一条思路。
const ATTEMPTS = [
  { overlay: true, local: true, snapshot: true },
  { overlay: false, local: true, snapshot: true },
  { overlay: false, local: true, snapshot: false },
  { overlay: false, local: false, snapshot: true },
];

function json(value, status = 200, headers = {}) {
  return new Response(value === null ? null : JSON.stringify(value), {
    status,
    headers: {
      // 同一个 URL 对不同 owner 是不同的答案，但答案里没有任何凭据、也不看请求头：
      // 按 URL 缓存是安全的，所以走短命的公共缓存（这一层是 D1 行数预算的刹车）。
      "Cache-Control": "public, max-age=30, s-maxage=60",
      "Content-Type": "application/json; charset=utf-8",
      "X-Content-Type-Options": "nosniff",
      ...headers,
    },
  });
}

function hasD1(env) {
  return Boolean(env) && typeof env.DB?.prepare === "function";
}

/** 两位小数：金额是 `numeric(10,2)`，把浮点尾巴（8.799999…）抹平再发出去。 */
function round2(value) {
  const number = Number(value);
  if (!Number.isFinite(number)) return 0;
  return Math.round(number * 100) / 100;
}

/**
 * 查询串：只认一个 `owner`，重复 / 未知参数都是 400（与 `comment-read.js` / `title-read.js`
 * 同一套规矩）。返回 null 表示这条查询不成立。
 */
function parseQuery(url) {
  let owner = null;
  for (const [key, value] of url.searchParams) {
    if (key !== "owner" || owner !== null) return null;
    owner = value;
  }
  if (owner === null) return null;
  const trimmed = owner.trim();
  if (!OWNER_PATTERN.test(trimmed)) return null;
  return trimmed;
}

/** 一次尝试：合计 + 逐笔。两条语句各带 `parts` 个 owner 绑定，多一个参数都不行。 */
async function loadAttempt(db, attempt, owner) {
  const { sql, parts } = ownedUnion(attempt);
  const binds = new Array(parts).fill(owner);
  const totals = await db
    .prepare(
      `SELECT coalesce(sum(CASE WHEN kind = 'money' THEN amount_exact ELSE 0 END), 0) AS total_exact,
              count(*) AS count
         FROM (${sql})`,
    )
    .bind(...binds)
    .first();
  const rows = await db
    .prepare(
      `SELECT id, kind, amount_exact, token_count, note, anonymous, created_at
         FROM (${sql})
        ORDER BY created_at DESC, id DESC
        LIMIT ?`,
    )
    .bind(...binds, MAX_ENTRIES)
    .all();
  if (!rows || !Array.isArray(rows.results)) throw new Error("no results");
  return { totals, rows: rows.results };
}

async function load(env, owner) {
  for (const attempt of ATTEMPTS) {
    try {
      return await loadAttempt(env.DB, attempt, owner);
    } catch {
      // 这一步的表 / 视图不存在（迁移还没应用）：换下一种形状。
    }
  }
  throw new Error("read_failed");
}

/**
 * `GET /api/v1/sponsor-owner?owner=<id>`：某人的赞助明细（总额 / 笔数 / 逐笔）。
 *
 * 返回 null 表示「这条路径不归我」（`index.js` 用 null 表示不接管，与写侧模块同一套约定）。
 * 不认身份、不认 token：原文 `sponsor_by_owner` 也是 `grant execute … to anon`，谁都能看谁的。
 */
export async function readSponsorOwner(request, env) {
  const url = new URL(request.url);
  if (url.pathname !== SPONSOR_OWNER_PATH) return null;

  if (request.method !== "GET" && request.method !== "HEAD") {
    return json({ error: "method_not_allowed" }, 405, { Allow: "GET, HEAD" });
  }
  if (!hasD1(env)) return json({ error: "service_unavailable" }, 503);

  const owner = parseQuery(url);
  if (owner === null) return json({ error: "invalid_query" }, 400);

  let loaded;
  try {
    loaded = await load(env, owner);
  } catch {
    return json({ error: "read_failed" }, 503);
  }

  const entries = (loaded.rows ?? []).map((row) => ({
    id: String(row.id ?? ""),
    kind: String(row.kind ?? "money"),
    amount_exact: round2(row.amount_exact),
    token_count: Math.max(0, Number(row.token_count ?? 0) || 0),
    note: String(row.note ?? ""),
    anonymous: Number(row.anonymous ?? 0) === 1,
    created_at: String(row.created_at ?? ""),
  }));

  const body = {
    owner,
    total_exact: round2(loaded.totals?.total_exact),
    count: Math.max(0, Number(loaded.totals?.count ?? entries.length) || 0),
    entries,
  };
  return json(request.method === "HEAD" ? null : body, 200);
}
