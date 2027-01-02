// Private, bounded read APIs for the public community snapshots in D1.
//
// These snapshots are read projections only. There is no write method here; the source of truth
// remains Supabase. The data contains no identities or vote-owner lists, only public aggregates.
//
// 唯一的例外是 `packageVotes` 那个**可选**的 `my_choice` 分支（见 `viewerOf` / `MY_CHOICE_SQL`）：
// 它只回答「发起这个请求的身份投了哪一档」，且只在请求头里带了 token 时才出现，也不进任何缓存。

import { resolveIdentity } from "./identity.js";

const MAX_LIMIT = 100;
const DEFAULT_LIMIT = 30;
// 清单缓存键的版本：改了清单语义或手工推进了 loaded_at 时递增，避开 colo 里
// 上一版 30 分钟 TTL 的旧清单（否则 D1 已是新时间，接口还会继续发旧 age）。
const MANIFEST_CACHE_KEY_VERSION = "v2";
const SNAPSHOT_SQL = `
  SELECT generation, row_count, loaded_at FROM snapshot_metadata WHERE domain = ?
`;

// Public, identity-free projections: safe for a shared cache, and cheap to revalidate.
const SNAPSHOT_HEADERS = {
  "Cache-Control": "public, max-age=60, s-maxage=300, stale-while-revalidate=600",
  "Content-Type": "application/json; charset=utf-8",
  "X-Content-Type-Options": "nosniff",
};

// 带身份的那一份**绝不能**走公共缓存：`caches.default` 是按 URL 存的，同一个 URL 下别人的票
// 会被当成他的票发回去。所以这一支同时换头（no-store）并跳过 `cacheGet` / `cachePut` / `rememberStale`。
const PRIVATE_HEADERS = { "Cache-Control": "private, no-store" };

// 赞助墙这类「后台审核完就要立刻看到」的实时数据：不吃 colo 的 5 分钟缓存，
// 响应标成 no-store，让 CDN / 客户端也直接向源站要最新一份。
const NO_STORE_HEADERS = {
  "Cache-Control": "no-store",
  "Content-Type": "application/json; charset=utf-8",
  "X-Content-Type-Options": "nosniff",
};

function json(value, status = 200) {
  return new Response(JSON.stringify(value), { status, headers: SNAPSHOT_HEADERS });
}

/**
 * How old this copy is, carried in headers rather than in the body.
 *
 * The client refuses a snapshot older than its own freshness budget and falls back to the source, so
 * an un-refreshed projection degrades into "read the real thing" instead of "read stale content
 * forever". The age in seconds is computed here, against the edge's own clock, so the client never has
 * to parse a timestamp. Keeping both out of the JSON body also keeps body-shape assertions honest.
 */
function generatedHeaders(manifest) {
  const at = typeof manifest.loaded_at === "string" ? manifest.loaded_at : "";
  if (!at) return {};
  const loadedAt = Date.parse(at);
  const ageSeconds = Number.isFinite(loadedAt) ? Math.max(0, Math.floor((Date.now() - loadedAt) / 1000)) : null;
  const headers = { "X-Snapshot-Generated-At": at };
  if (ageSeconds !== null) headers["X-Snapshot-Age-Seconds"] = String(ageSeconds);
  return headers;
}

function missing() {
  return json({ error: "not_ready" }, 503);
}

/**
 * 「这次读不出来」时先试着退回上一次读到的那份。
 *
 * 为什么需要这层：2026-12-15 把 D1 免费额度的「每日读取行数」烧穿之后，14 个端点在几十分钟里全部
 * 503 —— 客户端于是回落 Supabase（那边 402），社区从「内容有点旧」直接变成「什么都没有」。
 * 而边缘缓存里明明还躺着几分钟前那份完整响应，没有任何理由不用。
 *
 * 只做降级，不做加速：命中就带上 `X-Snapshot-Stale: 1` 与原来那份的年龄头，客户端的 12 小时预算
 * 照旧生效（太旧它自己会拒绝）；没有命中才回到 503。缓存读写全程吞异常 —— 缓存是加分项，
 * 它自己坏了不能把读路径一起拖下去。
 */
const STALE_TTL_SECONDS = 6 * 60 * 60;

// `count(*)` 是整表扫描。原来每个请求都扫一遍 —— 2026-12-15 那 8.3M 行读里就有它一份。
//
// 60 秒 → 30 分钟的理由：这些 `*_snapshot` 投影表**只在刷新任务跑的时候才变**，而刷新是两小时一轮
// （`edge-snapshot-refresh.yml`）。也就是说这 30 分钟里 `count(*)` 的答案根本不会变，重扫纯属烧额度。
// 代价是：万一某次刷新写到一半断掉（表里多几行、清单没更新），最长 30 分钟内仍会按「上次那个结论」放行。
// 这个窗口比客户端 12 小时的新鲜度预算小得多，而受益是每个 colo 的扫描次数降到 1/30。
const MANIFEST_TTL_MS = 30 * 60 * 1000;
const MANIFEST_CACHE_TTL_SECONDS = 30 * 60;
// 按 D1 绑定分桶：同一个 isolate 里 `env.DB` 是稳定的，测试里每个 FakeD1 各算一份，
// 不会把上一份的结论串过来。
const manifestMemo = new WeakMap();
// 正常响应的边缘缓存：Workers 的响应不会被 CDN 自动缓存，得自己 put。
const RESPONSE_TTL_SECONDS = 300;

/** 命中就直接返回（`caches.default` 的 TTL 由写进去那份的 Cache-Control 决定）。 */
async function cacheGet(request) {
  if (!cacheAvailable()) return null;
  try {
    return (await caches.default.match(cacheKey(request))) ?? null;
  } catch {
    return null; // 缓存是加分项，它自己坏了不能把读路径拖下去
  }
}

async function cachePut(request, response) {
  if (!cacheAvailable()) return;
  try {
    const body = await response.clone().text();
    await caches.default.put(
      cacheKey(request),
      new Response(body, {
        status: 200,
        headers: {
          ...SNAPSHOT_HEADERS,
          "Cache-Control": `public, max-age=0, s-maxage=${RESPONSE_TTL_SECONDS}`,
          ...(response.headers.get("X-Snapshot-Generated-At")
            ? { "X-Snapshot-Generated-At": response.headers.get("X-Snapshot-Generated-At") }
            : {}),
        },
      }),
    );
  } catch {
    // 同上：写不进去不影响这次响应。
  }
}

function cacheKey(request) {
  // 只缓存 GET；同一 URL 就是同一份数据，查询串里的过滤条件本来就该分开命中。
  return new Request(request.url, { method: "GET" });
}

function staleKey(request) {
  const url = new URL(request.url);
  url.searchParams.set("__stale", "1");
  return new Request(url.toString(), { method: "GET" });
}

function cacheAvailable() {
  return typeof caches !== "undefined" && Boolean(caches?.default);
}


async function rememberStale(request, response) {
  if (!cacheAvailable()) return;
  try {
    const body = await response.clone().text();
    const loadedAt = response.headers.get("X-Snapshot-Generated-At") ?? "";
    await caches.default.put(
      staleKey(request),
      new Response(body, {
        status: 200,
        headers: {
          ...SNAPSHOT_HEADERS,
          // 这份是给「下次读不出来」用的，所以要活得比正常边缘缓存久得多。
          "Cache-Control": `public, max-age=0, s-maxage=${STALE_TTL_SECONDS}`,
          // 只留**绝对**的生成时间，不留算好的年龄：年龄必须等到用的时候现算，
          // 否则一份 5 分钟前存的响应会在 3 小时后还宣称自己 5 分钟新。
          ...(loadedAt ? { "X-Snapshot-Generated-At": loadedAt } : {}),
        },
      }),
    );
  } catch {
    // 缓存写不进去不影响这次响应。
  }
}

async function unavailable(request, { allowStale = true } = {}) {
  // 带凭据的读连降级副本也不用：staleKey 存的是匿名时代那份公共快照，可能早于刚上传/改完的
  // 方案；而且它的响应头是 public，绝不能把这份旧公共副本回给带身份的请求。
  const credentialed = Boolean(request) && credentialOf(request).length > 0;
  if (allowStale && request && !credentialed && cacheAvailable()) {
    try {
      const hit = await caches.default.match(staleKey(request));
      if (hit) {
        const body = await hit.text();
        const loadedAt = hit.headers.get("X-Snapshot-Generated-At") ?? "";
        return new Response(request.method === "HEAD" ? null : body, {
          status: 200,
          headers: {
            ...SNAPSHOT_HEADERS,
            // 年龄按「存下来的绝对时间」现算，客户端的 12 小时预算照旧生效：
            // 太旧它自己会拒绝，而不是被一份老数据骗成「还是新的」。
            ...generatedHeaders({ loaded_at: loadedAt }),
            "X-Snapshot-Stale": "1",
          },
        });
      }
    } catch {
      // 读缓存失败就当没有。
    }
  }
  if (credentialed) {
    return new Response(JSON.stringify({ error: "not_ready" }), {
      status: 503,
      headers: {
        ...PRIVATE_HEADERS,
        "Content-Type": "application/json; charset=utf-8",
        "X-Content-Type-Options": "nosniff",
      },
    });
  }
  if (!allowStale) {
    return new Response(JSON.stringify({ error: "not_ready" }), {
      status: 503,
      headers: NO_STORE_HEADERS,
    });
  }
  return missing();
}

function validateCursor(raw) {
  if (raw === null) return null;
  if (!/^[1-9][0-9]{0,37}$/.test(raw)) return false;
  return raw;
}

function parseLimit(url) {
  const raw = url.searchParams.get("limit");
  if (raw === null) return DEFAULT_LIMIT;
  if (!/^[1-9][0-9]{0,2}$/.test(raw)) return null;
  const n = Number(raw);
  return n <= MAX_LIMIT ? n : null;
}

// Query parameters a route may read. Each route lists its own set instead of sharing one global
// allow-list: a page that only understands `package` must not silently accept `?brand=` and answer
// unfiltered rows. The first four are the 0002 shapes and keep the exact set they shipped with.
const SNAPSHOT_PARAMS = ["limit", "before", "category", "brand", "model", "rom", "romVersion", "package"];
// 方案列表也答「某个 owner 上传了哪些」（`?owner=<十进制 id>`），给「我的方案」一条不经过 Supabase 的读：
// Supabase 402 的时候 `plans_by_owner` 整条不通，而这份投影里 `owner` 一直是公开列（页面本来就在显示它）。
//
// 再加上 `?id=<十进制 id>`：单条方案读（Supabase 的 `plan_get`）。从评论 / 通知点进方案详情时，那条方案
// 可能不在本机这份列表里（别的机型、列表没带、ROM 版本变了），以前只能靠 12 小时前那份离线快照，
// 快照没有就是「找不到这个方案」。`plans_visible.id` 就是 `plan_get(p_id)` 的那个 id，同一行同一份行形状。
//
// 为什么不并进 `SNAPSHOT_PARAMS`：那个数组是四条 0002 路由共用的，加进去等于让推荐 / 机场 / 众筹
// 也「接受」`?owner=` / `?id=` —— 接受却忽略正是这里最不该有的行为（调用方会把「没过滤」读成「没有行」）。
const PLAN_PARAMS = [...SNAPSHOT_PARAMS, "owner", "id"];
const AIRPORT_PARAMS = ["limit", "before", "ids"];
const PACKAGE_PARAMS = ["limit", "before", "package"];
// 0006 shapes. Each one lists only the filters its table can actually answer: a post list understands
// `category`, a reply list understands `post`, the sponsor wall understands neither, and the package
// addition list understands `package`. An unknown key is a 400 rather than a silently ignored filter.
//
// `author` 只挂在帖子列表上（`?author=<十进制 id>` = 「这个人发过哪些帖」）。理由与方案域的
// `?owner=` 一样：「我的发布」原来是把列表第一页拿回来在本机按 `post.authorId` 筛（客户端
// `PostStore` / `PostsSection`），帖子一多，自己的帖子滑出第一页就永远在界面上消失了。
// 投影里 `posts_visible.author_id` 一直是公开列（页面本来就在显示署名背后的身份），所以这一条
// 不需要新表、也不需要新路径。**只有 posts 这一条放宽**：其余路由的参数白名单一个字不动 ——
// 「接受却忽略」会让调用方把一张没过滤的表读成过滤过的结果。
const POSTS_PARAMS = ["limit", "before", "category", "author"];
const REPLY_PARAMS = ["limit", "before", "post"];
const BOOST_PARAMS = ["limit", "before", "post"];
const SPONSOR_PARAMS = ["limit", "before"];
const ADDITION_PARAMS = ["limit", "before", "package"];

// Every row is projected from explicit columns, never `SELECT *`: the source tables carry voter and
// device columns, and those names must not be able to reach a response just because a schema grew.
//
// `table` 是投影表：清单校验（`readyManifest` 的 `count(*)`）只认它。`view` 是 0015 建的并集视图
// （投影 ∪ D1 直写），数据查询走它。两者不能合并成一个字段：本地写入会让视图比投影多出若干行，
// 拿视图去核 `row_count` 会让整个域 fail-closed —— 那正是这层要修的 bug 的一种。
const ROUTES = {
  plans: {
    domain: "plans",
    table: "plans_snapshot",
    view: "plans_visible",
    select: `id,title,note,brand,model,codename,rom,rom_version,rom_build,sdk,market_name,packages_json,owner,owner_name,created_at,rebooted_at,is_test,votes,comments`,
    orderBy: "source_id_order DESC",
    // 带 token 时每行多一个 `my_vote`（true = 还在生效的我的票，含导入的历史票；false = 没有）。
    mine: { table: "plan_votes", idColumn: "plan_id", whoColumn: "voter", field: "my_vote", mode: "active" },
    // 多一个 `owner`：只在这一条路由上（见 `PLAN_PARAMS`）。
    params: PLAN_PARAMS,
  },
  recommendations: {
    domain: "recommendations",
    table: "recommendations_snapshot",
    // 0023 之后推荐条目也能**提交**（`submit-write.js`），所以数据查询走并集视图；
    // 清单校验仍然只核投影表（`row_count` 是「这一代从 Supabase 灌进来多少行」）。
    view: "recommendations_visible",
    select: `id,name,url,category,summary,license,author,author_id,icon,applied,created_at,updated_at,agrees,disagrees`,
    orderBy: "source_id_order DESC",
    params: SNAPSHOT_PARAMS,
    mine: { table: "recommend_votes", idColumn: "suggestion_id", whoColumn: "voter", field: "mine", mode: "agree" },
    // 推荐条目随时会有新提交 / 新票：不吃 colo 的 5 分钟缓存，响应也标 no-store。
    cache: false,
  },
  airportEntries: {
    domain: "airport_entries",
    table: "airport_entries_snapshot",
    // 0016 之后机场也能**写**（加条目 / 投票 / 评分 / 订阅），所以数据查询走并集视图；
    // 清单校验仍然只核投影表（`row_count` 是「这一代从 Supabase 灌进来多少行」）。
    view: "airport_entries_visible",
    select: `id,name,url,summary,kind,author,author_id,created_at,approved,has_subscription,agrees,disagrees,stars,rating_count,detail_json`,
    // 后台机场管理可以手动调整顺序；没有排过的行沿用原来的 id 倒序排在后面。
    orderBy: "coalesce((SELECT o.position FROM airport_entry_order o WHERE o.entry_id = id), 999999) ASC, source_id_order DESC",
    params: AIRPORT_PARAMS,
    // 带 token 时每行多一个 `mine`（true 认同 / false 不认同 / null 没投过或没问到），
    // 机场页据此点亮「我点过 / 我赞过」的按钮，不再只靠手机本地记忆。
    mine: { table: "airport_votes", idColumn: "entry_id", whoColumn: "voter", field: "mine", mode: "agree" },
    // 机场邀请链接/价格调整要立刻生效：不吃 colo 的 5 分钟快照缓存，响应也标 no-store。
    cache: false,
  },
  crowdAirports: {
    domain: "crowd_airports",
    table: "crowd_airports_snapshot",
    view: "crowd_airports_visible",
    cache: false,
    select: `id,name,url,summary,share,author,author_id,target,status,created_at,updated_at,period,total_price,details,group_id,joined`,
    orderBy: "source_id_order DESC",
    params: SNAPSHOT_PARAMS,
    failClosedOnViewError: true,
  },
  // "Can this package be removed?" — three counts per package, no voter and no device column.
  packageVotes: {
    domain: "package_votes",
    table: "package_votes_snapshot",
    // 0010 起这个包级投票也能**写**（`vote-write.js` 写 `package_votes`），0033 补了并集视图：
    // 不换视图，本机刚投的那一票在计数里就永远看不见（投影是上游快照，整表覆盖）。
    // 视图里仍然是「一个包一行」（基线 + 本机票），所以这段 `SELECT` 与 `?package=` 一字不用改。
    view: "package_votes_visible",
    select: `pkg,yes_votes,no_votes,unknown_votes,total_votes`,
    orderBy: "source_id_order DESC",
    params: PACKAGE_PARAMS,
    packageColumn: "pkg",
    // 聚合行没有 id：两段式回表的主键是 pkg（一个包一行）。
    keyColumn: "pkg",
    // 带 token 时每行多一个 `my_choice`（yes / no / unknown / null）。只有这一条路由有这个分支：
    // 它是客户端唯一需要「我投过哪一档」的聚合读，见 `readSnapshot` 里那段。
    mineColumn: "pkg",
  },
  // Community rewrites of an app description, with the accept/reject tally folded in.
  descriptionFixes: {
    domain: "description_fixes",
    table: "description_fixes_snapshot",
    // 与 `recommendations` 同理：0023 起描述修正也能提交，本地新写的行由并集视图带回来。
    view: "description_fixes_visible",
    select: `id,pkg,body,note,author,author_id,applied,agrees,disagrees,created_at,updated_at`,
    orderBy: "source_id_order DESC",
    params: PACKAGE_PARAMS,
    packageColumn: "pkg",
    mine: { table: "description_fix_votes", idColumn: "fix_id", whoColumn: "voter", field: "mine", mode: "agree" },
  },
  // Level-fix proposals (level / impact / system-app judgement) with their vote tally.
  levelFixes: {
    domain: "level_fixes",
    table: "level_fixes_snapshot",
    // 0013 起三维度结算会在 D1 里写一条 applied 行（`level_fixes`），0033 的并集视图把它带回来，
    // 同时把本机投在**历史提案**上的票（`level_fix_votes`）加进 `agrees` / `disagrees`。
    view: "level_fixes_visible",
    select: `id,pkg,removal,impact,system_app,notes_json,author,author_id,applied,applied_at,superseded_at,created_at,updated_at,agrees,disagrees`,
    orderBy: "source_id_order DESC",
    params: PACKAGE_PARAMS,
    packageColumn: "pkg",
    mine: { table: "level_fix_votes", idColumn: "fix_id", whoColumn: "voter", field: "mine", mode: "agree" },
  },
  // The ballot side: how many people picked each choice per package and dimension. Counts only —
  // the source keeps who voted and under which display name, and none of that is projected here.
  levelFixBallots: {
    domain: "level_fix_ballots",
    table: "level_fix_ballots_snapshot",
    // 0013 的三维选票写在 `level_fix_ballots`（主键 pkg + dimension + voter），投影里没有；
    // 0033 的视图按 (pkg, dimension, choice) 把基线与本机票合成一行，一个选项仍然只出一行。
    view: "level_fix_ballots_visible",
    select: `pkg,dimension,choice,votes`,
    orderBy: "source_id_order DESC",
    params: PACKAGE_PARAMS,
    packageColumn: "pkg",
    // 三维选票的唯一键是 (pkg, dimension, choice)，单列回表会拿错行：这条路由不走两段式。
    keyColumn: null,
    mine: { table: "level_fix_ballots", idColumn: "pkg", whoColumn: "voter", field: "mine", mode: "ballot", key: "pkg" },
  },
  // Community posts. `excerpt` is derived here (the first 200 characters, exactly like `posts_list`)
  // because the list screen draws that and the detail screen draws `body`; publishing both means the
  // client never has to decide how many characters a card is allowed to show.
  posts: {
    domain: "posts",
    table: "posts_snapshot",
    view: "posts_visible",
    select: `id,title,body,substr(body,1,200) AS excerpt,author,author_id,pinned,locked,category,tags_json,created_at,updated_at,comments,likes`,
    orderBy: "source_id_order DESC",
    params: POSTS_PARAMS,
    // `author` → `author_id`：「我的发布」直读（`?author=<我的 id>`）。视图两支都带这一列
    // （`posts_snapshot.author_id` 与本地写表 `community_posts.author_id`），所以这一句
    // `WHERE author_id = ?` 对投影行和本机刚写的行一起生效。
    filters: { category: "category", author: "author_id" },
    mine: { table: "post_likes", idColumn: "post_id", whoColumn: "actor", field: "mine_like", mode: "active" },
  },
  // Replies to a post. `reply_to_id` is null for a top-level reply and is published as null, never 0.
  postComments: {
    domain: "post_comments",
    table: "post_comments_snapshot",
    view: "post_comments_visible",
    select: `id,post_id,body,author,author_id,reply_to_id,reply_to_author,created_at`,
    orderBy: "source_id_order DESC",
    params: REPLY_PARAMS,
    filters: { post: "post_id" },
  },
  // 「顶一下」lines attached to a post. Public on the source (`post_boosts_for`), one row per
  // (post, identity), and only the public author name / public author id are projected.
  postBoosts: {
    domain: "post_boosts",
    table: "post_boosts_snapshot",
    view: "post_boosts_visible",
    select: `id,post_id,body,author,author_id,created_at`,
    orderBy: "source_id_order DESC",
    params: BOOST_PARAMS,
    filters: { post: "post_id" },
  },
  // The sponsor wall: amounts and token counts are public on the source RPC, names arrive already
  // shaped (an anonymous entry's name is an empty string). No note, no hidden row, no owner token.
  sponsorEntries: {
    domain: "sponsor_entries",
    table: "sponsor_entries_snapshot",
    view: "sponsor_entries_visible",
    select: `id,owner,name,amount_yuan,amount_exact,token_count,kind,anonymous,created_at`,
    orderBy: "source_id_order DESC",
    params: SPONSOR_PARAMS,
    // 审核通过后要立刻看到：不读也不写 colo 缓存，响应 no-store。
    cache: false,
  },
  // Packages people reported as missing from the catalogue, with the agree/disagree tally folded in.
  packageAdditions: {
    domain: "package_additions",
    table: "package_additions_snapshot",
    view: "package_additions_visible",
    select: `id,pkg,name,removal,notes,author,author_id,applied,published,applied_at,published_at,agrees,disagrees,created_at,updated_at`,
    orderBy: "source_id_order DESC",
    params: ADDITION_PARAMS,
    filters: { package: "pkg" },
    mine: { table: "package_addition_votes", idColumn: "addition_id", whoColumn: "voter", field: "mine", mode: "agree" },
  },
};

/**
 * 全局包分数（`package_scores()`）：返回扁平行数组，形状与 Supabase RPC 逐列一致。
 *
 * 与 `readSnapshot` 不同，这条一次返回整张表（~1500 行、几百 KB），客户端 `Telemetry` 的
 * `cachedOverallScores()` 直接按 JSON 数组解析；分页反而会让「读到了没有」变得模糊。
 * 仍然走同一套 manifest 校验 / 边缘缓存 / stale 兜底，失败一律 503 让客户端回落 Supabase。
 */
export async function readPackageScores(request, env) {
  if (request.method !== "GET" && request.method !== "HEAD") {
    return json({ error: "method_not_allowed" }, 405);
  }
  if (!env.DB?.prepare) return unavailable(request);
  try {
    if (request.method === "GET") {
      const hit = await cacheGet(request);
      if (hit) return hit;
    }
    const manifest = await readyManifest(env.DB, "package_scores", "package_scores_snapshot");
    if (!manifest) return unavailable(request);
    if (request.method === "HEAD") {
      return new Response(null, { status: 200, headers: { ...SNAPSHOT_HEADERS, ...generatedHeaders(manifest) } });
    }
    const result = await env.DB.prepare(
      `SELECT pkg, uninstalls, small_batch, verdict, updated_at, main_rom
         FROM package_scores_snapshot ORDER BY pkg`,
    ).all();
    if (!result || !Array.isArray(result.results)) return unavailable(request);
    // SQLite 把布尔存成 0/1；RPC 返回的是 JSON boolean，这里还原成客户端 parseScoreRow 认的形状。
    const items = result.results.map((row) => ({
      ...row,
      small_batch: Boolean(row.small_batch),
      main_rom: row.main_rom ?? null,
    }));
    const response = new Response(JSON.stringify(items), {
      status: 200,
      headers: { ...SNAPSHOT_HEADERS, ...generatedHeaders(manifest) },
    });
    await rememberStale(request, response);
    await cachePut(request, response);
    return response;
  } catch {
    return unavailable(request);
  }
}

/**
 * The page cursor for a row, derived from the same column the `before` filter compares against.
 *
 * This used to read `row.id`, which only works while the entity id *is* the sort key (0002's
 * snapshots). Aggregates have no such id, so the cursor is taken from `source_id_order` and its
 * zero-padding stripped: the client gets an opaque number, and the next page is guaranteed to
 * continue exactly where this one stopped.
 */
function cursorOf(row) {
  const raw = typeof row?.source_id_order === "string" ? row.source_id_order : "";
  const trimmed = raw.replace(/^0+(?=\d)/, "");
  return trimmed || "0";
}

/**
 * Check that the snapshot was fully loaded and its live row count still matches the manifest.
 *
 * Returns the manifest when the projection is trustworthy, or null when it is not. The manifest is
 * handed back (not just a boolean) so the caller can publish how old this copy is.
 */
function manifestCacheKey(domain, table) {
  return new Request(
    `https://unicanta-edge.internal/snapshot-manifest/${MANIFEST_CACHE_KEY_VERSION}/${encodeURIComponent(domain)}/${encodeURIComponent(table)}`,
    { method: "GET" },
  );
}

async function cachedManifest(domain, table) {
  if (!cacheAvailable()) return null;
  try {
    const hit = await caches.default.match(manifestCacheKey(domain, table));
    if (!hit) return null;
    const value = await hit.json();
    if (value && typeof value.generation === "string" && Number.isInteger(value.row_count)) return value;
  } catch {
    // Cache API is an optimization; fall back to D1 when it is unavailable or corrupt.
  }
  return null;
}

async function rememberManifest(domain, table, manifest) {
  if (!cacheAvailable()) return;
  try {
    await caches.default.put(
      manifestCacheKey(domain, table),
      new Response(JSON.stringify(manifest), {
        headers: {
          "Cache-Control": `public, max-age=${MANIFEST_CACHE_TTL_SECONDS}`,
          "Content-Type": "application/json; charset=utf-8",
        },
      }),
    );
  } catch {
    // Cache API is an optimization; a write failure must not affect the read.
  }
}

async function readyManifest(db, domain, table) {
  const now = Date.now();
  let perDb = manifestMemo.get(db);
  if (!perDb) {
    perDb = new Map();
    manifestMemo.set(db, perDb);
  }
  const memo = perDb.get(table);
  if (memo && memo.expires > now) return memo.manifest;

  const shared = await cachedManifest(domain, table);
  if (shared) {
    perDb.set(table, { manifest: shared, expires: now + MANIFEST_TTL_MS });
    return shared;
  }

  const manifest = await db.prepare(SNAPSHOT_SQL).bind(domain).first();
  let verified = null;
  if (manifest && typeof manifest.generation === "string" && Number.isInteger(manifest.row_count)) {
    const count = await db.prepare(`SELECT count(*) AS n FROM ${table}`).first();
    if (Number(count?.n) === manifest.row_count) verified = manifest;
  }
  // 一次 count(*) 是整表扫描。原来每个请求都扫一遍：2026-12-15 那 8.3M 行读就是这么来的。
  // 每个 colo 的 isolate 各自记 60 秒：最多一分钟扫一次，请求再多也不放大。
  // 不成立的结果不记：库真出问题时下一请求要能重新判断，而不是被这 60 秒按在 503 上。
  if (verified) {
    perDb.set(table, { manifest: verified, expires: now + MANIFEST_TTL_MS });
    await rememberManifest(domain, table, verified);
  } else perDb.delete(table);
  return verified;
}

// ---------------------------------------------------------------- 「我投过哪一档」
//
// 聚合投影里没有投票人（0003 有意不收 voter / 设备列），所以「这个身份投过什么」只能从写侧表
// （0010 的 `package_votes.voter`）现查。这是整个读侧**唯一**一处身份参与的地方，规矩四条：
//   * 只认请求头 token（`Authorization: Bearer` / `X-Canta-Token`），不认查询串里的自报 id；
//   * 认出来的身份只用来回填 `my_choice` 一格，响应里不回显 token / userId / voter；
//   * 这一份不进公共缓存（见 `PRIVATE_HEADERS`），否则别人的票会被同一个 URL 发回去；
//   * 查不到（表还没建 / 读失败）时**这一格整格缺席**，客户端仍会退回原来那条 RPC ——
//     不能把「没查到」写成 `null`，那在界面上是「你还没投」，是一句会骗人的结论。
const MY_CHOICE_SQL = `SELECT can_remove FROM package_votes WHERE pkg = ? AND voter = ?`;

/** 请求头里的凭据：`Authorization: Bearer <token>` 优先，退回 `X-Canta-Token`。空串 = 没带。 */
function credentialOf(request) {
  const auth = (request.headers.get("Authorization") ?? "").trim();
  const bearer = auth.toLowerCase().startsWith("bearer ") ? auth.slice(7).trim() : "";
  return bearer || (request.headers.get("X-Canta-Token") ?? "").trim();
}

/**
 * 这个请求代表哪个身份；null = 没带 token、token 不认识、或者这个 Worker 没配身份密钥。
 *
 * 不抛错：读口是公开的，一个没配好的 Worker 不该因为一条只影响「我投过没」的分支把整页读成 503。
 */
async function viewerOf(request, env) {
  if (!credentialOf(request)) return null;
  try {
    const identity = await resolveIdentity(request, env);
    return identity?.userId ?? null;
  } catch {
    return null;
  }
}

/** `can_remove` 的三种值 → 客户端 `PackageVerdict.wire` 那一套字符串。 */
function verdictWire(canRemove) {
  if (canRemove === null || canRemove === undefined) return "unknown";
  return Number(canRemove) === 1 ? "yes" : "no";
}

/**
 * 一批包 → 这个身份在**本机**票表里的选择。
 *
 * 只查本机表：Supabase 时代投的票没有存过逐人记录（投影里连 voter 都没有），所以历史票答不出来。
 * 这也是诚实的答案——那种票在边缘既读不到、也改不了，`null` 与「没投过」在界面上本来就是同一个
 * 待办（「去投一票」）。
 */
/**
 * 一批目标 → 这个身份在本机票表里的当前选择（0050 回灌后的历史票也能答出来）。
 *
 * mode：
 *   * active：一行是否仍然有效（`active = 1`）→ 布尔；方案票 / 帖子赞用
 *   * agree：当前方向（agree 1 → true，0 → false）；没有行 → null
 *   * ballot：三维选票 → `{dimension: choice}`；没有行 → {}
 * 表名 / 列名只来自 ROUTES 里的固定配置，绝不拼查询串。
 */
async function myMarksOf(env, spec, ids, viewer) {
  const out = new Map();
  if (ids.length === 0) return out;

  // 旧 Supabase 票的 voter 可能存的是当时客户端自报的 token（不一定是现在的 userId）。
  // 调用方会同时传 userId 与请求头里的 token，这里按任一命中；新票仍是 userId。
  const viewers = (Array.isArray(viewer) ? viewer : [viewer])
    .map((value) => (value === null || value === undefined ? "" : String(value)))
    .filter((value) => value.length > 0);
  const whoPlaceholders = viewers.map(() => "?").join(",");
  const placeholders = ids.map(() => "?").join(",");
  const active = spec.mode === "active";

  // active / agree 都是「每行只看自己的一票」：一次 IN 查询取整页，
  // 不要按每条机场循环查一次 D1（80 行就是 80 个串行查询，首次进机场页会明显变慢）。
  if (spec.mode === "active" || spec.mode === "agree") {
    for (const id of ids) out.set(id, active ? false : null);
    if (viewers.length === 0) return out;
    const sql = active
      ? `SELECT ${spec.idColumn} AS id FROM ${spec.table} WHERE ${spec.idColumn} IN (${placeholders}) AND ${spec.whoColumn} IN (${whoPlaceholders}) AND active = 1`
      : `SELECT ${spec.idColumn} AS id, agree FROM ${spec.table} WHERE ${spec.idColumn} IN (${placeholders}) AND ${spec.whoColumn} IN (${whoPlaceholders})`;
    const result = await env.DB.prepare(sql).bind(...ids, ...viewers).all();
    for (const row of result?.results ?? []) {
      const id = String(row.id);
      out.set(id, active ? true : Number(row.agree) === 1);
    }
    return out;
  }

  for (const id of ids) {
    if (spec.mode === "ballot") {
      const result = await env.DB.prepare(
        `SELECT dimension, choice FROM ${spec.table} WHERE ${spec.idColumn} = ? AND ${spec.whoColumn} IN (${whoPlaceholders})`,
      ).bind(id, ...viewers).all();
      const marks = {};
      for (const row of result?.results ?? []) marks[String(row.dimension)] = String(row.choice);
      out.set(id, marks);
    }
  }
  return out;
}

async function myChoicesOf(env, pkgs, viewer) {
  const choices = new Map();
  for (const pkg of pkgs) {
    const row = await env.DB.prepare(MY_CHOICE_SQL).bind(pkg, viewer).first();
    choices.set(pkg, row ? verdictWire(row.can_remove) : null);
  }
  return choices;
}

/**
 * 方案列表「只翻页」的排序键快路径：plans_visible 的两个分支逐行做墓碑/去重反连接，
 * 仅取 id + source_id_order 也要扫 ~2,000 行。无筛选时直接读触发器维护的 plans_order_keys。
 */
async function fetchPlanOrderKeys(env, where, binds, limit) {
  const extra = where ? ` ${where}` : "";
  const result = await env.DB.prepare(
    `SELECT id, source_id_order FROM plans_order_keys${extra} ORDER BY source_id_order DESC LIMIT ?`,
  ).bind(...binds, limit + 1).all();
  if (result?.success === false || !Array.isArray(result?.results)) throw new Error("invalid_plan_order_keys");
  return result.results;
}

/**
 * 列表读：先取「主键 + 排序键」拿到这一页的主键，再按主键回表取这一页的完整行。
 *
 * 为什么两段：`SELECT <全部列> FROM 并集视图 ORDER BY … LIMIT 20` 会让 SQLite 对视图里
 * **每一行**都算一遍展示用的相关子查询（方案票数、评论数、机型名、身份名…），再排序取前 20 行。
 * 2026-12-27 的 D1 insights 里，方案列表平均每次读 1.4 万行、推荐列表 8 千行，就是这么来的。
 * 第一段只 SELECT 主键与排序键时，执行计划会把未被引用的相关子查询裁掉（只剩墓碑/去重判断）；
 * 第二段只对当页 ≤100 个主键回表，展示子查询只算当页行。
 *
 * `keySource` 可选：无筛选的方案列表传 `plans_order_keys`，主键与排序键由触发器维护，
 * 不再逐行过视图的反连接。
 *
 * `keyColumn` 为 null 的路由（如三维选票的 (pkg, dimension, choice) 不是单列唯一键）保持原样。
 */
async function fetchListRows(env, source, route, where, binds, limit, orderBy, keySource = null) {
  const keyColumn = route.keyColumn === undefined ? "id" : route.keyColumn;
  if (!keyColumn) {
    const raw = await env.DB.prepare(
      `SELECT ${route.select}, source_id_order FROM ${source} ${where} ORDER BY ${orderBy} LIMIT ?`,
    ).bind(...binds, limit + 1).all();
    if (raw?.success === false || !Array.isArray(raw?.results)) throw new Error("invalid_list_rows");
    const rows = raw.results;
    return { results: rows.slice(0, limit), hasMore: rows.length > limit };
  }
  const keysResult = keySource
    ? null
    : await env.DB.prepare(
        `SELECT ${keyColumn}, source_id_order FROM ${source} ${where} ORDER BY ${orderBy} LIMIT ?`,
      ).bind(...binds, limit + 1).all();
  if (!keySource && (keysResult?.success === false || !Array.isArray(keysResult?.results))) {
    throw new Error("invalid_list_keys");
  }
  const keyRows = keySource
    ? await fetchPlanOrderKeys(env, where, binds, limit)
    : keysResult.results;
  const hasMore = keyRows.length > limit;
  const pageKeys = keyRows.slice(0, limit).map((row) => row[keyColumn]);
  if (pageKeys.length === 0) return { results: [], hasMore: false };
  // 调用方传进来的 where 是完整子句（含前导 WHERE），这里已经写过 WHERE，拼 AND 时要去掉它。
  const extra = where ? ` AND ${where.replace(/^\s*WHERE\s+/i, "")}` : "";
  // D1 每条语句最多 100 个绑定参数：limit=100 再带 before/过滤就会超（101 个），
  // 实测会抛错并落到下面的投影表兜底甚至 503。按剩余预算把主键分块查。
  const chunkBudget = Math.max(1, 100 - binds.length);
  const byKey = new Map();
  for (let offset = 0; offset < pageKeys.length; offset += chunkBudget) {
    const chunk = pageKeys.slice(offset, offset + chunkBudget);
    const marks = chunk.map(() => "?").join(",");
    const full = await env.DB.prepare(
      `SELECT ${route.select}, source_id_order FROM ${source} WHERE ${keyColumn} IN (${marks})${extra}`,
    ).bind(...chunk, ...binds).all();
    if (full?.success === false || !Array.isArray(full?.results)) throw new Error("invalid_list_rows");
    for (const row of full.results) {
      const key = row[keyColumn];
      if (!byKey.has(key)) byKey.set(key, row);
    }
  }
  const ordered = pageKeys.map((key) => byKey.get(key)).filter(Boolean);
  return { results: ordered, hasMore };
}

function noStoreJson(value, status = 200) {
  return new Response(JSON.stringify(value), { status, headers: NO_STORE_HEADERS });
}

// 楼层 Boost 只有 D1 权威表，按帖查一次覆盖所有楼层。主帖和回帖的可见性分别受墓碑控制。
// 直接用 (post_id, id DESC) 翻页，不借用主帖 Boost 的投影清单或公共缓存。
async function readPostCommentBoosts(request, env) {
  const url = new URL(request.url);
  const post = url.searchParams.get("post");
  const limit = parseLimit(url);
  const before = validateCursor(url.searchParams.get("before"));
  if (!/^[1-9][0-9]{0,19}$/.test(post ?? "") || limit === null || before === false ||
      (before !== null && !Number.isSafeInteger(Number(before)))) {
    return noStoreJson({ error: "invalid_query" }, 400);
  }
  for (const key of url.searchParams.keys()) {
    if (!BOOST_PARAMS.includes(key) || url.searchParams.getAll(key).length !== 1) {
      return noStoreJson({ error: "invalid_query" }, 400);
    }
  }
  const maxId = before === null ? Number.MAX_SAFE_INTEGER : Number(before) - 1;
  const head = request.method === "HEAD";
  try {
    const { results } = await env.DB.prepare(
      `SELECT CAST(b.id AS TEXT) AS id, b.post_id, b.comment_id, b.body, b.author, b.author_id, b.created_at
         FROM post_comment_boosts b
        WHERE b.post_id = ? AND b.id <= ?
          AND EXISTS (SELECT 1 FROM posts_visible p WHERE p.id = ?)
          AND EXISTS (SELECT 1 FROM post_comments_visible c WHERE c.id = b.comment_id AND c.post_id = b.post_id)
        ORDER BY b.id DESC LIMIT ?`,
    ).bind(post, maxId, post, head ? 0 : limit + 1).all();
    if (!Array.isArray(results)) return unavailable(request, { allowStale: false });
    if (head) return new Response(null, { headers: NO_STORE_HEADERS });
    const items = results.slice(0, limit);
    const nextBefore = results.length > limit ? items.at(-1).id : null;
    return new Response(JSON.stringify({ items, nextBefore }), { headers: NO_STORE_HEADERS });
  } catch {
    return unavailable(request, { allowStale: false });
  }
}

export async function readSnapshot(request, env, kind) {
  if (request.method !== "GET" && request.method !== "HEAD") {
    return json({ error: "method_not_allowed" }, 405);
  }
  if (kind === "postCommentBoosts") return readPostCommentBoosts(request, env);
  const route = ROUTES[kind];
  if (!route) return unavailable(request);
  const url = new URL(request.url);
  const owner = kind === "plans" ? url.searchParams.get("owner") : null;
  if (owner !== null && !/^[1-9][0-9]{0,19}$/.test(owner)) return json({ error: "invalid_query" }, 400);
  const ownerRead = kind === "plans" && owner !== null;
  const cacheable = route.cache !== false && !ownerRead;
  const responseHeaders = cacheable ? SNAPSHOT_HEADERS : NO_STORE_HEADERS;

  if (!env.DB?.prepare) return unavailable(request, { allowStale: cacheable });
  let limit = parseLimit(url);
  if (limit === null) return json({ error: "invalid_query" }, 400);

  const allowed = new Set(route.params);
  for (const [key] of url.searchParams) if (!allowed.has(key)) return json({ error: "invalid_query" }, 400);
  const before = validateCursor(url.searchParams.get("before"));
  if (before === false) return json({ error: "invalid_query" }, 400);
  // Reject malformed post filters before cache lookup or snapshot metadata reads.
  const post = url.searchParams.get("post");
  if (route.filters?.post && post && !/^[1-9][0-9]{0,19}$/.test(post)) {
    return json({ error: "invalid_query" }, 400);
  }
  let airportIds = null;
  if (kind === "airportEntries") {
    const rawIds = url.searchParams.get("ids");
    if (rawIds !== null) {
      airportIds = rawIds.split(",");
      if (airportIds.length === 0 || airportIds.length > 40 || new Set(airportIds).size !== airportIds.length ||
          airportIds.some((id) => !/^[1-9][0-9]{0,19}$/.test(id))) {
        return json({ error: "invalid_query" }, 400);
      }
      // First-stage query binds IDs + optional cursor + (limit + 1). Cap its page size to D1's 100-bind budget.
      const maxPage = 100 - airportIds.length - (before === null ? 0 : 1) - 1;
      if (maxPage < 1) return json({ error: "invalid_query" }, 400);
      limit = Math.min(limit, maxPage);
    }
  }

  // 只有声明了 `mineColumn` / `mine` 的路由才认身份；别的路由连请求头都不看，行为与以前逐字相同。
  const viewer = (route.mineColumn || route.mine) ? await viewerOf(request, env) : null;
  // 带了凭据的请求一律不走公共缓存：哪怕 token 此刻没认出来，也不能把别人（或几分钟前）的
  // 公共快照回给它。刚上传 / 刚改完的方案，上传者下一次读必须看到新内容，而不是 300 秒的旧缓存。
  const credentialed = credentialOf(request).length > 0;

  try {
    // 先看这个 colo 有没有几分钟前那份：命中就完全不碰 D1（`count(*)` 与翻页都不跑）。
    // 带身份的那一份不读也不写这份缓存（见 `PRIVATE_HEADERS`）：同一 URL 下别人的答案会被当成他的。
    if (request.method === "GET" && viewer === null && !credentialed && cacheable) {
      const hit = await cacheGet(request);
      if (hit) return hit;
    }

    // 清单只核投影表：`row_count` 是「这一代灌进来多少行」，本地写入不进那个数。
    const manifest = await readyManifest(env.DB, route.domain, route.table);
    if (!manifest) {
      return unavailable(request, { allowStale: cacheable });
    }
    // HEAD answers the same readiness question with no body; it never scans the snapshot itself.
    // no-store 路由（推荐投票、机场、赞助）已经从只读投影升级成 D1 实时并集，不能再用
    // 旧投影清单的 loaded_at 冒充数据年龄：清单没刷新时会超过客户端 12 小时上限，
    // 客户端整轮拒收，页面就变成空的。只有仍吃缓存的静态投影才带年龄头。
    let ageHeaders = cacheable ? generatedHeaders(manifest) : {};
    if (request.method === "HEAD") {
      return new Response(null, { status: 200, headers: { ...responseHeaders, ...ageHeaders } });
    }
    const filters = [];
    const binds = [];
    if (kind === "airportEntries") {
      if (airportIds !== null) {
        filters.push(`id IN (${airportIds.map(() => "?").join(",")})`);
        binds.push(...airportIds);
      }
    } else if (kind === "recommendations") {
      const category = url.searchParams.get("category");
      if (category) { filters.push("category = ?"); binds.push(category); }
    } else if (kind === "plans") {
      for (const field of ["brand", "model", "rom"]) {
        const value = url.searchParams.get(field);
        if (value) { filters.push(`${field} = ?`); binds.push(value); }
      }
      const version = url.searchParams.get("romVersion");
      if (version !== null) {
        if (!/^\d{1,3}$/.test(version)) return json({ error: "invalid_query" }, 400);
        filters.push("rom_version = ?");
        binds.push(Number(version));
      }
      const pkg = url.searchParams.get("package");
      if (pkg) { filters.push("instr(packages_json, ?) > 0"); binds.push(pkg); }
      // `?owner=` 是「这个人上传的方案」，给「我的方案」用的直读：Supabase 402 时
      // `plans_by_owner` 整条不通，而这里 `owner` 一直是公开列。
      //
      // 只认十进制 id（与 `plans_by_owner(p_owner text)`、客户端自报的 owner 同一个形状）。
      // 别的写法一律 400 而不是「照原样不过滤」：不过滤会让调用方把整张表读成「他的方案」。
      //
      // `owner` 走 `plans_visible` 这一列 —— 视图两支已经统一过（`plans_snapshot.owner` 与本地写表
      // `plans.owner` 同为文本 id），所以这一句 `WHERE owner = ?` 对投影行和本机刚写的行一起生效。
      if (owner !== null) {
        filters.push("owner = ?");
        binds.push(owner);
      }
      // `?id=` 是单条读（`plan_get` 的替代）：`plans_visible.id` 与本机写表 `plans.id` 都是十进制文本 id，
      // 所以投影行和刚提交的那一行都能按它取到。形状校验与 `owner` 同一条尺子；`?id=` 与 `?owner=` 可以
      // 叠加（同一条 AND），只是没有调用方会这么问。
      const planId = url.searchParams.get("id");
      if (planId !== null) {
        if (!/^[1-9][0-9]{0,19}$/.test(planId)) return json({ error: "invalid_query" }, 400);
        filters.push("id = ?");
        binds.push(planId);
      }
    } else if (route.packageColumn) {
      // Aggregates and per-package rows: an exact `pkg =` match, and only the configured column, so
      // no caller-supplied column name ever reaches the SQL text.
      const pkg = url.searchParams.get("package");
      if (pkg) { filters.push(`${route.packageColumn} = ?`); binds.push(pkg); }
    } else if (route.filters) {
      // 0006 shapes: `param → column` is fixed in the route config, so the SQL identifier always comes
      // from this file and never from the query string. Values are bound as parameters.
      for (const [param, column] of Object.entries(route.filters)) {
        const value = url.searchParams.get(param);
        // `author` 是个「按身份筛」的过滤：只认十进制 id（与 `plans?owner=` 同一条尺子）。
        // 空串也**不能**当「没过滤」放过去 —— 那会让调用方把整张列表读成「他的帖子」，
        // 而这正是这一条要避免的误读。没带这个键（`null`）才跳过。
        if (param === "author") {
          if (value === null) continue;
          if (!/^[1-9][0-9]{0,19}$/.test(value)) return json({ error: "invalid_query" }, 400);
          filters.push(`${column} = ?`);
          binds.push(value);
          continue;
        }
        if (!value) continue;
        filters.push(`${column} = ?`);
        binds.push(value);
      }
    }
    if (before !== null) {
      filters.push("source_id_order < ?");
      binds.push(before.padStart(128, "0"));
    }
    const where = filters.length ? `WHERE ${filters.join(" AND ")}` : "";
    // 数据查询走并集视图（0015）：投影行 + 本机刚写进来的行，同一组列、同一个 `source_id_order` 键。
    // 视图的列名/顺序与投影表逐字相同，所以下面这些 `WHERE` / `ORDER BY` 一个字都不用改。
    const source = route.view ?? route.table;
    // 方案列表无筛选（首页 / 纯 before 翻页）时只走排序键快表；带 brand/model/rom/package/owner/id
    // 任一筛选仍走视图。游标 `source_id_order < ?` 属于快表字段本身，不阻止快路径。
    const onlyCursor = filters.every((filter) => filter === "source_id_order < ?");
    const planKeySource = kind === "plans" && onlyCursor && route.orderBy === "source_id_order DESC"
      ? "plans_order_keys"
      : null;
    let result;
    try {
      result = await fetchListRows(env, source, route, where, binds, limit, route.orderBy, planKeySource);
    } catch (error) {
      // 机场归档依赖合并视图过滤，退回原始投影会重新公开已归档项。
      if (route.failClosedOnViewError) return unavailable(request, { allowStale: false });
      // 0015 还没应用时视图不存在。对没有额外管理过滤的旧域，可以暂时退回投影表。
      if (!route.view) throw error;
      // 0101 之前没有 airport_entry_order 表时退回旧排序，避免机场列表整页 503。
      const fallbackOrderBy = kind === "airportEntries" ? "source_id_order DESC" : route.orderBy;
      result = await fetchListRows(env, route.table, route, where, binds, limit, fallbackOrderBy);
      ageHeaders = generatedHeaders(manifest);
    }
    if (!result || !Array.isArray(result.results)) {
      return unavailable(request, { allowStale: cacheable });
    }

    const hasMore = result.hasMore;
    const visibleRows = result.results;
    const items = visibleRows.map((row) => {
      const { source_id_order, ...publicRow } = row;
      if (kind === "plans") {
        const { packages_json, is_test, ...rest } = publicRow;
        return { ...rest, packages: JSON.parse(packages_json), isTest: Boolean(is_test) };
      }
      if (kind === "airportEntries") {
        const { detail_json, approved, has_subscription, ...rest } = publicRow;
        // `has_subscription` is stored as 0/1 (SQLite has no boolean) and is published as
        // `hasSubscription`, the same way `approved` is: the client decodes a JSON boolean, and the
        // snake_case projection column never reaches a response.
        return {
          ...rest,
          detail: JSON.parse(detail_json),
          approved: Boolean(approved),
          hasSubscription: Boolean(has_subscription),
        };
      }
      if (kind === "recommendations") return { ...publicRow, applied: Boolean(publicRow.applied) };
      if (kind === "descriptionFixes") return { ...publicRow, applied: Boolean(publicRow.applied) };
      if (kind === "posts") {
        const { tags_json, pinned, locked, ...rest } = publicRow;
        return { ...rest, tags: JSON.parse(tags_json), pinned: Boolean(pinned), locked: Boolean(locked) };
      }
      if (kind === "sponsorEntries") return { ...publicRow, anonymous: Boolean(publicRow.anonymous) };
      if (kind === "packageAdditions") {
        return { ...publicRow, applied: Boolean(publicRow.applied), published: Boolean(publicRow.published) };
      }
      if (kind === "levelFixes") {
        const { notes_json, applied, system_app, ...rest } = publicRow;
        // `system_app` stays tri-state: null means nobody judged it yet, which is not the same as
        // "judged as not a system app", so it must not collapse into `false`.
        return {
          ...rest,
          notes: JSON.parse(notes_json),
          applied: Boolean(applied),
          system_app: system_app === null || system_app === undefined ? null : Boolean(system_app),
        };
      }
      return publicRow;
    });
    // `my_choice`：带 token（且路由声明了 `mineColumn`）时给每一行补一格「我投过哪一档」。
    // 不加进 `items` 的行里就整格缺席 —— 客户端据此仍走原来那条 RPC，而不是把「没问到」读成「没投」。
    if (viewer !== null && route.mineColumn) {
      try {
        const pkgs = [...new Set(
          items
            .map((item) => item[route.mineColumn])
            .filter((pkg) => typeof pkg === "string" && pkg.length > 0),
        )];
        const mine = await myChoicesOf(env, pkgs, viewer);
        for (const item of items) {
          const pkg = item[route.mineColumn];
          if (mine.has(pkg)) item.my_choice = mine.get(pkg);
        }
      } catch {
        // 票表读不出来（0010 还没应用）：这一格不加，这一趟读本身照常答 200。
      }
    }
    // 其余投票域的「我的票」：同样只在请求头带 token 且认得出身份时出现，读不出来就整格缺席。
    if (viewer !== null && route.mine) {
      try {
        const spec = route.mine;
        const keyField = spec.key ?? "id";
        const ids = [...new Set(
          items
            .map((item) => item[keyField])
            .filter((id) => typeof id === "string" && id.length > 0),
        )];
        // 同时带上 userId 与请求里的 token：旧 Supabase 逐人票的 voter 可能是 token 形态。
        const viewerAliases = [
          ...new Set(
            [String(viewer), credentialOf(request) ?? ""].filter((value) => value.length > 0),
          ),
        ];
        const mine = await myMarksOf(env, spec, ids, viewerAliases);
        for (const item of items) {
          const key = item[keyField];
          if (key !== undefined && mine.has(key)) item[spec.field] = mine.get(key);
        }
      } catch {
        // 表还没迁移 / 读失败：这一格整格缺席，不把「没问到」写成「没投过」。
      }
    }
    const response = new Response(
      JSON.stringify({ items, nextBefore: hasMore ? cursorOf(visibleRows.at(-1)) : null }),
      {
        status: 200,
        headers: {
          ...responseHeaders,
          ...ageHeaders,
          ...(viewer !== null || credentialed ? PRIVATE_HEADERS : {}),
        },
      },
    );
    // 带身份的那一份不落任何缓存：留底那份是给「下次读不出来」用的**公共**副本。
    if (cacheable && viewer === null && !credentialed) {
      // 留一份长命的给「下一次读不出来」用（见 `unavailable`）。HEAD 不占这份缓存。
      await rememberStale(request, response);
      // 再留一份短的给正常的重复请求：这一份才是把 D1 读量压下去的那层。
      if (request.method === "GET") await cachePut(request, response);
    }
    return response;
  } catch {
    // 非缓存路由不能退回可能过期的留底副本：读不到就诚实地报 503。
    return unavailable(request, { allowStale: cacheable });
  }
}

