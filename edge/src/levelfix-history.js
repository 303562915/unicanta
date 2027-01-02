// 修正历史读口：`level_fix_ballot_history(p_pkg, p_limit)` 的 D1 版。
//
//   GET /api/v1/level-fix-history?package=<pkg>[&limit=N]
//
// 为什么要有：客户端「级别修正」页里那块「修正历史」（`LevelFixRepository.history()`）只调
// `rpc("level_fix_ballot_history")`，Supabase 数据面整体 402 之后它永远是空的 —— 页面上那块
// 什么都不画。同页其余几块（fixes / ballots / stamps）都已经先走边缘，只差这一条。
//
// **数据源只有 `level_fix_ballots`（0013 的三维选票明细表）**：只有它记着逐人的 `voter_name` /
// `note` / `updated_at`。投影侧答不出来，而且不是「暂时答不出来」：
//   * `level_fix_ballots_snapshot`（0003）与 0033 的 `level_fix_ballots_visible` 都是
//     「(包, 维度, 选项) → `votes`」的聚合，**没有任何逐人记录**（0003 有意不收 voter）；
//   * 上游 Supabase 时代投的票从没存过「谁、什么时候、投了什么」，那部分只能看合计。
// 所以这条读口只能看到 **CF 时代之后**（0013 上线、票真的写进 D1 之后）的记录，也不会去并投影
// —— 拿聚合视图硬拼逐人历史就是编造。客户端那块在本轮之前**本来就是空的**（RPC 402），
// 这条读口只多不少。
//
// 口径照原函数 `public.level_fix_ballot_history(p_pkg text, p_limit int default 30)`：
//   * 只按 `pkg` 收窄，**没有维度参数**（原函数也没有：那个函数签名只有 `p_pkg` / `p_limit`）；
//   * `ORDER BY updated_at DESC`（改票会把它顶到最前面，原函数同样按 `updated_at` 排）；
//   * 形状逐键相同：`dimension / choice / name / note / at`——`name` 是 `voter_name`（旧 APK 不带
//     名字 → 空串 → 页面画「匿名」），`at` 是 `updated_at`；
//   * 上限：原函数对 `p_limit` 不封顶，这里收在 100（与 `snapshot-read.js` 读侧同一个上限）。
//
// 回包封在 `{items: […]}` 里：这是本层读口的统一信封，客户端 `snapshotItems` 认这个键，数组里
// 每个对象的键与 RPC 逐字相同 —— 于是「RPC 裸数组」与「边缘信封」两种形状在客户端同一处解析
// （见 `LevelFixRepository.historyFromEdge`）。

const HISTORY_PATH = "/api/v1/level-fix-history";

// 与原函数 `p_limit default 30` 对齐；客户端 `history()` 不传 limit 时也是 30。
const DEFAULT_LIMIT = 30;
// 读侧统一上限（`snapshot-read.js` 的 `MAX_LIMIT` 也是 100）。
const MAX_LIMIT = 100;

// 包名长度照 `level_fix_ballots.pkg` 的 CHECK（1..200）。空白与控制字符一律 400：那种值不可能
// 命中任何一行，静默答空表会让调用方把「写错了」读成「这个包还没人投过」。
const PKG_PATTERN = /^[^\s\u0000-\u001f\u007f]{1,200}$/;

// 明细表直查。`voter` 只用来定位行，**不进 SELECT、不进响应**：历史里给的是显示名（原本就是
// 公开字段，原函数的 `voter_name` 同样是公开答的），不是身份号。
const HISTORY_SQL = `
  SELECT dimension, choice, voter_name, note, updated_at
    FROM level_fix_ballots
   WHERE pkg = ?
   ORDER BY updated_at DESC
   LIMIT ?
`;

function json(value, status = 200, headers = {}) {
  return new Response(value === null ? null : JSON.stringify(value), {
    status,
    headers: {
      // 同一 URL 对不同调用者是同一个答案，里面没有凭据、也不看请求头，所以可以走短命的公共缓存
      // （这一层是 D1 行数预算的刹车，与 `sponsor-read.js` 同一个数）。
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

/**
 * 查询串：只认 `package`（必填）与 `limit`（选填，1..100），重复键 / 未知键 / 不成立的取值都是 400
 * （与 `sponsor-read.js` / `comment-read.js` / `title-read.js` 同一套规矩）。
 */
function parseQuery(url) {
  let pkg = null;
  let limit = DEFAULT_LIMIT;
  let sawLimit = false;
  for (const [key, value] of url.searchParams) {
    if (key === "package") {
      if (pkg !== null) return null;
      pkg = value;
      continue;
    }
    if (key === "limit") {
      if (sawLimit) return null;
      sawLimit = true;
      if (!/^[1-9][0-9]{0,2}$/.test(value)) return null;
      const parsed = Number(value);
      if (parsed > MAX_LIMIT) return null;
      limit = parsed;
      continue;
    }
    return null;
  }
  if (pkg === null) return null;
  const trimmed = pkg.trim();
  if (!PKG_PATTERN.test(trimmed)) return null;
  return { pkg: trimmed, limit };
}

/**
 * `GET /api/v1/level-fix-history?package=<pkg>`：这个包最近投了什么（新的在前，上限 100）。
 *
 * 返回 null 表示「这条路径不归我」（`index.js` 用 null 表示不接管，与写侧模块同一套约定）。
 * 不认身份、不认 token：原函数也是 `grant execute … to anon`，这一块本来就是公开的。
 */
export async function readLevelFixHistory(request, env) {
  const url = new URL(request.url);
  if (url.pathname !== HISTORY_PATH) return null;

  if (request.method !== "GET" && request.method !== "HEAD") {
    return json({ error: "method_not_allowed" }, 405, { Allow: "GET, HEAD" });
  }
  if (!hasD1(env)) return json({ error: "service_unavailable" }, 503);

  const query = parseQuery(url);
  if (query === null) return json({ error: "invalid_query" }, 400);

  // 0013 还没应用时表不存在：这一句会抛，回 503（客户端据此回落 RPC）。
  let rows;
  try {
    const result = await env.DB.prepare(HISTORY_SQL).bind(query.pkg, query.limit).all();
    if (!result || !Array.isArray(result.results)) return json({ error: "read_failed" }, 503);
    rows = result.results;
  } catch {
    return json({ error: "read_failed" }, 503);
  }

  const items = rows.map((row) => ({
    dimension: String(row?.dimension ?? ""),
    choice: String(row?.choice ?? ""),
    name: String(row?.voter_name ?? ""),
    note: String(row?.note ?? ""),
    at: String(row?.updated_at ?? ""),
  }));

  return json(request.method === "HEAD" ? null : { items }, 200);
}
