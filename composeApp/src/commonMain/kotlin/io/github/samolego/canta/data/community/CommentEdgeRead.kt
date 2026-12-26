package io.github.samolego.canta.data.community

import io.github.samolego.canta.data.cache.ScreenCache
import io.github.samolego.canta.util.LogUtils
import io.github.samolego.canta.util.currentTimeMillis
import io.ktor.client.HttpClient
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.parameter
import io.ktor.client.statement.bodyAsText
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject

/**
 * 评论**读**能不能走 Cloudflare（边缘 `GET /api/v1/comments`）：**默认关闭**。
 *
 * 打开前必须先确认 D1 readiness。边缘那条路由（`edge/src/comment-read.js`）只在
 * `comment_readiness_metadata` 一行同时满足「baseline 完整 + outbox 已追平 + lag ≤ 120 秒 +
 * unexplained_diffs = 0 + 15 分钟内对过账」时才答 200，否则答 `503 not_ready`。这说明 D1 里的
 * 那张影子表**随时可能落后 Supabase**——落后时它给的是一份旧列表，不是一份空列表，而且现在还
 * 没有 reconciler 持续刷新那一行（edge/README.md：手写一行只够开 15 分钟）。所以开关先关着。
 *
 * 关闭时 [PlanRepository.commentsFor] 里那一条分支一行都不执行，读评论与写评论的行为、解析、
 * 回退顺序、缓存键都与没有这套文件时完全一致。
 */
const val COMMENT_EDGE_READ_ENABLED: Boolean = true

/**
 * 公开快照 API 每域独立启用。
 *
 * 方案（plans）先开：D1 里已经有 450 行、`snapshot_metadata` 的 row_count 与实表相等，Pages 上
 * `GET /api/v1/plans` 实测 200，且 [PlanRepository.plansFor] 只在这份快照**筛得到本机方案**时才用，
 * 筛不出来照旧走 GitHub 快照与 `plans_for`，所以失败不会把页面变成空的。
 *
 * 机场 / 众筹 / 推荐三域现在也开着：这三片投影里**没有 viewer 状态**（`mine` / `myStars` /
 * `pledged` 这些格子本来就只有后端按 token 现算得出来，匿名公开投影不该有、也不可能有）。
 * 那几格由 [MySnapshotVotes]（这台设备的**本机**记录）在快照返回之前叠上去：
 *
 *  - 写操作（投票 / 打分 / 认筹 / 发起众筹 / 推荐投票）**成功返回之后**才记一笔，失败不记；
 *  - 没记录的行**保持投影原样**——机场 / 推荐的 `mine` 是 `null`、众筹的 `pledged` / `mine` 是
 *    `false`，界面上就是「还没投 / 还没认过」，**不是**「投了反对」；
 *  - 换设备、清数据、重装之后记录就没了，那时按钮显示为「没投过」而不是「投了反对」。
 *
 * 所以这是「本机记忆」而不是服务端真值：票数、星的平均分、认筹人数一个都不由它决定。
 */
const val PLAN_SNAPSHOT_READ_ENABLED: Boolean = true
const val RECOMMENDATION_SNAPSHOT_READ_ENABLED: Boolean = true
const val AIRPORT_SNAPSHOT_READ_ENABLED: Boolean = true
const val CROWD_AIRPORT_SNAPSHOT_READ_ENABLED: Boolean = true

/**
 * 社区帖子 / 回帖 / 顶一下 / 赞助墙 / 包新增上报这五片投影的读开关，现在**都开着**。
 *
 * 这三条以前是把它们按在 false 上的理由，打开时逐条都对过：
 *
 *  1. **写路径还在 Supabase。** 发帖、回帖、boost、点赞、赞助、提交包新增走的都是 RPC
 *     （`post_add` / `post_comment_add` / `post_boost_add` / `post_like` / `sponsor_add` /
 *     `package_addition_add` …），写完那一刻数据只在 Supabase 里。投影是**另一份拷贝**，
 *     要等下一轮导入才看得见。
 *  2. **投影每 30 分钟才刷一次。** `edge/scripts/refresh-snapshots.mjs` 由外部 cron 打，
 *     D1 里那份 `snapshot_metadata.generation` 换一轮，读到的才是新的。中间这半小时里，
 *     投影给的是一份**不含刚写那一条**的列表——用户刚发完帖子回列表，找不到自己的帖子，
 *     表现得就像「发帖失败了」。
 *  3. **投影里没有观察者状态。** `mine_like` / `mine` 这些格子本来只有后端按 token 现算得出来，
 *     匿名公开投影不该有、也不可能有。
 *
 * 第 1、2 条由 **D1 并集视图**解决：`*_visible` 视图把本机写入即时并进投影，写成功后该域的读
 * **始终优先走边缘快照**，不再靠「写后 N 秒绕开投影」——那个窗口会让刚写的内容读不到，还会把读
 * 推到已经 402 的 Supabase RPC。只有边缘确定不可用（返回 Unavailable / null / 失败）时才保留
 * 既有的 Supabase / 静态回退。本机写入由并集视图即时可见；别人刚做的事仍要等下一轮投影同步。
 *
 * **帖子 / 回帖 / boost 三个域**（2026-12-16 起）：`posts_visible` / `post_comments_visible` /
 * `post_boosts_visible` 都是「投影 ∪ 本机写行」的并集视图，刚写的行立刻读得到，读路径统一不看写窗口。
 * `post_boost_hidden_overlay`（0034）同理：撤掉的历史 boost 由视图滤掉，不必再靠窗口躲开投影。
 *
 * 第 3 条靠 [MyPostVotes]（这台设备的**本机**记录）解决：[PostStore] / `PackageAdditionsRepository`
 * 在写操作成功之后记一笔，快照读回来时叠到每一行上，没记录的行保持投影原样。两条规矩：
 *
 *  - 只有真的写成功才记，失败不记；
 *  - 换设备、清数据、重装之后记录就没了，那时按钮显示为「没投过」而不是「投了反对」。
 *
 * 五个域里**赞助墙**其实没有观察者状态（`SponsorEntry` 只有榜上的公开字段，「我赞助过哪几笔」
 * 走的是另一个 RPC `sponsor_mine`，从来不读投影），所以它只是打开了这一层读快照，不用本机记忆。
 */
const val POSTS_SNAPSHOT_READ_ENABLED: Boolean = true
const val POST_COMMENTS_SNAPSHOT_READ_ENABLED: Boolean = true
const val POST_BOOSTS_SNAPSHOT_READ_ENABLED: Boolean = true
const val SPONSOR_SNAPSHOT_READ_ENABLED: Boolean = true
const val PACKAGE_ADDITIONS_SNAPSHOT_READ_ENABLED: Boolean = true

/**
 * 投票域那三条「读也要走边缘」的开关：包投票计数（`GET /api/v1/package-votes`）、
 * 级别修正列表与三维票（`GET /api/v1/level-fixes` / `GET /api/v1/level-fix-ballots`）、
 * 描述修正列表（`GET /api/v1/description-fixes`）。默认全开。
 *
 * 为什么现在开：这几条读以前只有 Supabase 一条路（`package_vote_counts` /
 * `level_fixes_for` / `level_fix_ballots_for` / `description_fixes_for`），那五个 RPC 在 402 之后
 * 一条都答不上来 —— 页面加载就是失败或空。写侧 0010 / 0013 / 0023 早就搬到 D1 了，
 * 边缘那份投影（0033 起带并集视图）本来就有同样这几个数。
 *
 * **口径差异**（读这一层写在各自的调用点上，这里只提醒一次）：这几条投影都是**匿名公开视图**，
 * 只有全机型合计，没有「我这台机器」与「我投过哪一档」——
 *   * 设备作用域：`package_vote_counts` 的 `yes`/`no` 是「本机型 + 本 ROM 版本」的票，
 *     投影里没有设备列（0003 有意不收），所以走边缘时那一格只能用全机型合计填；
 *   * `mine` / `my_stars` 这类「我」的格子：包投票那一格由 `my_choice`（带 token 的那条读）补，
 *     其余几格保持中性值（不点亮），空白不等于「投了反对」。
 */
const val PACKAGE_VOTES_SNAPSHOT_READ_ENABLED: Boolean = true
const val LEVEL_FIX_SNAPSHOT_READ_ENABLED: Boolean = true
const val DESCRIPTION_FIX_SNAPSHOT_READ_ENABLED: Boolean = true

/** Pages endpoint for public snapshot projections. */
const val COMMUNITY_SNAPSHOT_BASE_URL: String = "https://unicanta-edge.pages.dev"

/**
 * 公开方案快照在本机的落盘键（[ScreenCache]）。
 *
 * 键里不带身份：这份数据是匿名的公开投影，谁读都是同一份；带上身份反而会在换号后白丢一次缓存。
 * 开关关着时这个键只会被读，不会写。
 */
const val PLAN_SNAPSHOT_CACHE_KEY: String = "community:snapshot:plans"

/**
 * 「我的方案」直读（`GET /api/v1/plans?owner=<id>`）的落盘键。
 *
 * 与 [PLAN_SNAPSHOT_CACHE_KEY] 分开：那个键装的是**整表投影**（`plansFor` / `plansAll` 拿它筛
 * 「这台机器的方案」），这个键装的是**按 owner 取回来的那几行**。合成一个键会让两边互相截断。
 *
 * 键里同样不带身份：`plans_visible.owner` 本来就是公开列，这份数据也是匿名公开投影；读出来的行在
 * `plansByOwner` 里还会按 `owner` 再筛一次，所以同一个键里躺着几个人的行也不会串。
 */
const val PLANS_BY_OWNER_SNAPSHOT_CACHE_KEY: String = "community:snapshot:plans-by-owner"

/**
 * 「某台机型的方案」直读（`GET /api/v1/plans?brand=&model=&rom=&romVersion=`）的落盘键。
 *
 * 与 [PLAN_SNAPSHOT_CACHE_KEY] 分开：那个键装的是**整表投影**（[PlanRepository.plansAll] 拿它当
 * 「全部机型的完整数据集」用），而这一条是按机型 / ROM 版本筛过的**一小片**。写进同一个键，下一次
 * `plansAll` 就会把这份「只有这个机型」的列表当成整表交出去 —— 那正是「换了机型范围，方案就少了一半」
 * 这类 bug 的形状。与 [PLANS_BY_OWNER_SNAPSHOT_CACHE_KEY] 同一个理由。
 *
 * 键里不带机型：`PlanRepository.plansForModel` 每次刷新都整份替换（[PublicSnapshotAdapter.combine] 用
 * `newer`），而且只认这一次 `refresh` 的返回、不回读 `cached()`，所以同一个键被几个机型轮流写也不会串。
 */
const val PLANS_FOR_MODEL_SNAPSHOT_CACHE_KEY: String = "community:snapshot:plans-for-model"

/** 机场列表（`airport-entries`）快照的落盘键；键里同样不带身份，规矩与 [PLAN_SNAPSHOT_CACHE_KEY] 一致。 */
const val AIRPORT_SNAPSHOT_CACHE_KEY: String = "community:snapshot:airports"

/** 众筹机场（`crowd-airports`）快照的落盘键；同上。 */
const val CROWD_AIRPORT_SNAPSHOT_CACHE_KEY: String = "community:snapshot:crowd-airports"

/**
 * 推荐条目（`recommendations`）快照的落盘键；同上。
 *
 * 与另外几个键的区别只有一个：这片投影里的票数与 `applied` **随时在变**（别人也在投），
 * 而它又是静态导入的，所以 [PlanRepository.suggestedApps] 不把「有缓存」当「可以不刷」——
 * 每次调用都从边缘刷新一次（见那边 `suggestedApps`）。
 */
const val RECOMMENDATION_SNAPSHOT_CACHE_KEY: String = "community:snapshot:recommendations"

/** 社区帖子的落盘键（`posts`）；键里同样不带身份，规矩与 [PLAN_SNAPSHOT_CACHE_KEY] 一致。 */
const val POSTS_SNAPSHOT_CACHE_KEY: String = "community:snapshot:posts"

/**
 * 回帖（`post_comments`）的落盘键。
 *
 * 一整张 `post_comments` 落在**一个**键下，按 `post_id` 在本机筛：`?post=` 那条过滤能让一次只
 * 拉一个帖子，但那样就得给每个帖子分一个键，进出越多帖子盘上越长（`ScreenCache` 没有淘汰）。
 * 社区现在的回帖量是几十页 JSON 的量级，一份全量换来「一个键、一份缓存、不用淘汰」，划算。
 */
const val POST_COMMENTS_SNAPSHOT_CACHE_KEY: String = "community:snapshot:post-comments"

/** 顶一下（`post_boosts`）的落盘键；分片策略与 [POST_COMMENTS_SNAPSHOT_CACHE_KEY] 相同。 */
const val POST_BOOSTS_SNAPSHOT_CACHE_KEY: String = "community:snapshot:post-boosts"

/**
 * 赞助墙（`sponsor_entries`）的落盘键。
 *
 * 这片投影的名字**已经是榜上那个样子**（匿名的人到客户端就是空串、没署名的回退到显示名再回退
 * `#<owner>`，见 `edge/scripts/refresh-snapshots.mjs` 的那段 SQL），所以它跟
 * `sponsor_wall()` 的行逐格对得上，不需要客户端再判一次匿名。
 */
const val SPONSOR_SNAPSHOT_CACHE_KEY: String = "community:snapshot:sponsor-entries"

/** 包新增上报（`package_additions`）的落盘键；按 `pkg` 在本机筛，理由同上。 */
const val PACKAGE_ADDITIONS_SNAPSHOT_CACHE_KEY: String = "community:snapshot:package-additions"

/**
 * 一次 `refresh` 走多少行一页：边缘的上限就是 100（`snapshot-read.js` 的 `MAX_LIMIT`），
 * 要多了直接 400。
 *
 * 与 `PlanRepository` 里的 `SNAPSHOT_PAGE_LIMIT` 同值、同义，但**另立一份**：那个是文件私有常量，
 * 两个域哪天要各走各的页大小，不必为了一个数字去改另一个文件。
 */
internal const val SNAPSHOT_ROWS_PER_PAGE: Int = 100

/**
 * 本机那份快照算「刚读过」多久。与 `PlanRepository.SNAPSHOT_CACHE_TTL_MS` 同值（5 分钟）。
 *
 * 过了这个窗口就重新走一次 CF：投影是静态导入的，票数、条数、applied 都会变；「有缓存就一直用」
 * 会让这一页永远停在第一次读到的那份上。
 */
internal const val SNAPSHOT_READ_FRESH_MS: Long = 300_000L

/**
 * 这份快照是不是「这次运行里刚读到过」（[SNAPSHOT_READ_FRESH_MS] 之内）。
 *
 * [readAt] 由调用方记（每域一个 `var`），0 表示还没读到过 —— 那时**不算**刚读过，要真去刷一次。
 */
internal fun snapshotReadIsFresh(readAt: Long): Boolean =
    readAt != 0L && currentTimeMillis() - readAt < SNAPSHOT_READ_FRESH_MS

/**
 * 走边缘时要多少条：边缘的上限就是 100（`comment-read.js` 的 `MAX_LIMIT`），要多了直接 400。
 *
 * 评论线程现在是一次读全量（页面不做分页），所以取上限：常见的线程一页就够，超过 100 条的
 * 由 [CommentEdgeRead] 判成「给的不是全部」并退回 Supabase。
 */
const val COMMENT_EDGE_READ_LIMIT: Int = 100

/**
 * 边缘的公开入口，形如 `https://COMMENT_EDGE_HOST`；**留空 = 没接**。
 *
 * 现在留空的理由是 Worker 没有公开路由（`workers_dev = false`，只能 `wrangler deploy` 后绑
 * 自定义域名，见 edge/README.md）。空串时 [CommentEdgeRead] 一次请求都不发、直接答 null，
 * 于是即使误把 [COMMENT_EDGE_READ_ENABLED] 打开，评论也照旧走 Supabase——不会因为「开关开了
 * 但地址没配」而读到一份空线程。
 */
const val COMMENT_EDGE_BASE_URL: String = "https://unicanta-edge.pages.dev"

/**
 * 一次边缘读最多等这么久。
 *
 * 7 秒没答就快速回退到 Supabase，避免边缘线路不通时评论区长时间挂着加载状态。
 */
private const val EDGE_READ_TIMEOUT_MS = 4_000L

/**
 * 评论磁盘缓存（[ScreenCache]）的键按「kind + target + 变体 + 查看者」分格。
 *
 * 边缘返回的 `liked` 是当前查看者的答案，`authorId` / `authorRemoved` 也只在有身份时有意义；
 * 只按 `kind + target` 落盘会让换号后的第一帧先画出上一个人的红心或作者态。查看者段与匿名段
 * 用 `v:<id>` / `anon` 区分，中间用 NUL 分隔，避免 target 里的 `:`（推荐条目是 URL）造成前缀串号。
 * 列表（`List<PlanComment>`）与线程快照（`CommentThreadsSnapshot`）类型不同，再各占一个变体段，
 * 防止互相覆盖或读回类型不匹配。
 * 前缀固定以 NUL 结尾，[CommentEdgeRead.invalidate] 据此一次清掉该评论下所有查看者、所有变体。
 */
internal const val COMMENT_DISK_CACHE_ROOT: String = "screen:comments\u0000"
internal const val COMMENT_CACHE_ANON: String = "anon"
internal const val COMMENT_DISK_CACHE_LIST: String = "list"
internal const val COMMENT_DISK_CACHE_THREADS: String = "threads"

/** 查看者段：空白一律归到匿名格，其余带 `v:` 前缀，保证 `anon` 不会与某个真实身份号撞键。 */
internal fun commentCacheViewerSegment(viewer: String): String {
    val trimmed = viewer.trim()
    return if (trimmed.isEmpty()) COMMENT_CACHE_ANON else "v:$trimmed"
}

/** 带着 token 却不知道 viewer 时不允许落盘：响应可能已按该 token 算好了个性化的 `liked`。 */
internal fun commentCacheAllowed(viewer: String, token: String): Boolean =
    !(viewer.isBlank() && token.isNotBlank())

internal fun commentDiskCacheKeyPrefix(kind: String, target: String): String =
    "$COMMENT_DISK_CACHE_ROOT$kind\u0000$target\u0000"

internal fun commentDiskCacheKey(
    kind: String,
    target: String,
    viewer: String,
    variant: String = COMMENT_DISK_CACHE_LIST,
): String = commentDiskCacheKeyPrefix(kind, target) + variant + "\u0000" + commentCacheViewerSegment(viewer)

/** `CommentThread` 的线程快照与评论列表类型不同，使用独立变体键。 */
internal fun commentThreadsDiskCacheKey(kind: String, target: String, viewer: String): String =
    commentDiskCacheKey(kind, target, viewer, COMMENT_DISK_CACHE_THREADS)

/**
 * 落盘前的键：带着 token 却不知道 viewer 时返回 null，不把可能按别人算出来的 `liked` 写进
 * 匿名格（与内存缓存的「只带 token 却认不出 viewer 时不缓存」同一口径）。
 */
internal fun commentDiskCacheKeyFor(
    kind: String,
    target: String,
    viewer: String,
    token: String,
    variant: String = COMMENT_DISK_CACHE_LIST,
): String? = if (commentCacheAllowed(viewer, token)) commentDiskCacheKey(kind, target, viewer, variant) else null

internal fun commentThreadsDiskCacheKeyFor(kind: String, target: String, viewer: String, token: String): String? =
    commentDiskCacheKeyFor(kind, target, viewer, token, COMMENT_DISK_CACHE_THREADS)

/**
 * 评论的**只读**替代源：Cloudflare 边缘那份 D1 影子表（`GET /api/v1/comments`）。
 *
 * 这个类只做一件事——把一次边缘读翻译成 `List<PlanComment>?`，其中 **null 一律表示「这次没拿到，
 * 请走原来的路」**，绝不返回空列表：`503 not_ready`（影子表没准备好）、`400`（参数不合规）、
 * 超时、网络错误、返回体解析不动，在界面上都不是「这里没有评论」。把没拿到说成没有评论，是这个
 * 功能唯一会真正伤到用户的地方。
 *
 * 写路径（`comment_add` / `comment_delete` / `comment_like`）完全不经过这里：边缘只有读。
 */
class CommentEdgeRead(
    private val client: HttpClient,
    baseUrl: String,
) {
    private val json = Json { ignoreUnknownKeys = true }

    /** 去掉首尾空白与末尾斜杠，免得拼出 `//api/v1/comments`；空串表示没配地址。 */
    private val base: String = baseUrl.trim().trimEnd('/')

    /**
     * 上一次成功读到的线程，按「kind + target + 查看者」记一份。
     *
     * 为什么按查看者分开：边缘现在按请求头里 token 认出的 viewer 算 `liked`，同一条线程
     * 对不同账号的列表只有 `liked` 不同。只用 `kind + target` 当键会把一个人的点赞状态
     * 缓存给另一个人（同一进程里切换身份 / 换号后重进页面就会看到别人的红心）。
     *
     * 键的第三段是 `viewer`（调用方传进来的身份号；匿名是 `anon`）；只有「带 token 但
     * 没有 viewer 号」那种认不出查看者的情况不进缓存，免得把 viewer-specific 的列表
     * 当成匿名列表复用。
     *
     * 为什么要记：边缘一次请求在 4G 上要 DNS + TLS + 往返，几百毫秒到几秒；同一页反复进出
     * （返回再点回来、配置变化触发重组）没有理由每次都重来。只有**成功**的结果才进这里，
     * 失败一律不记，所以它永远不会把「没拿到」固化成「空」。
     */
    private val cache = HashMap<String, List<PlanComment>>()

    /**
     * 丢掉一种 kind + 一个 target 下的**所有查看者**缓存（内存那份 + 磁盘上 [ScreenCache] 的
     * 所有 viewer/anon 变体）。
     *
     * **写完、删完、点赞完评论必须调**。这份缓存装的是「上一次读到的列表」，它不会因为别处写了
     * 一行就自己变新；不清的后果正是**自己刚发的评论不出现**——页面写完重新读，命中的还是写之前
     * 那份，界面上看起来就是发送失败，其实只是拿到了一份旧的。点赞同理会把旧 `liked` 留住。
     * 进程重启才会好，所以这种问题特别像「过一会儿就好了」。
     *
     * 磁盘那一份按 viewer 分格放，这里用键前缀把该评论的所有查看者（含匿名格）一起清掉，
     * 不能只清当前查看者那一格，否则换号后首帧还会读到旧红心。
     */
    fun invalidate(kind: String, target: String) {
        val prefix = "$kind\u0000$target\u0000"
        cache.keys.filter { it.startsWith(prefix) }.forEach { cache.remove(it) }
        ScreenCache.removeWithPrefix(commentDiskCacheKeyPrefix(kind, target))
    }

    /**
     * 全丢。删评论那条路只有 id、没有 kind/target，没法精确失效；评论总量也就几十条一份，
     * 全丢的代价只是下一次读多问一趟。磁盘上所有评论的 viewer 变体一并清掉。
     */
    fun invalidateAll() {
        cache.clear()
        ScreenCache.removeWithPrefix(COMMENT_DISK_CACHE_ROOT)
    }

    /**
     * 读一种 kind、一个 target 下的评论，最新在前（边缘的排序是 `created_at DESC, id DESC`）。
     *
     * [viewer]：当前查看者的身份号，用来把 `liked` 的缓存按人分开；[token]：请求头里的凭据
     * （`Authorization: Bearer` + `X-Canta-Token` 两个都发，与 `PlanRepository.edgeGet` 同一套），
     * 边缘用它认出查看者，算出来的 `liked` 才是这个人的。
     *
     * 返回 null 的所有情形见类注释；调用方据此决定「用这份」还是「照旧问 Supabase」。
     */
    suspend fun comments(
        kind: String,
        target: String,
        limit: Int,
        viewer: String = "",
        token: String = "",
        /** Skip the process cache for update checks; successful fresh reads still replace it. */
        fresh: Boolean = false,
    ): List<PlanComment>? {
        if (base.isEmpty() || kind.isEmpty() || target.isEmpty()) return null
        // 边缘对 limit 的接受范围是 1..100：越界的请求必然 400，那就干脆不发。
        if (limit < 1 || limit > COMMENT_EDGE_READ_LIMIT) return null
        val proof = token.trim()
        // 键的第三段：有 viewer 号用它；两边都空 = 匿名；只带 token 却认不出 viewer 时不缓存。
        val cacheKey = when {
            viewer.isNotBlank() -> "$kind\u0000$target\u0000${commentCacheViewerSegment(viewer)}"
            proof.isEmpty() -> "$kind\u0000$target\u0000$COMMENT_CACHE_ANON"
            else -> null
        }
        if (!fresh && cacheKey != null) {
            cache[cacheKey]?.let { hit ->
                LogUtils.i(LogUtils.ROUTE_TAG, "评论边缘 · $kind/$target 内存缓存 ${hit.size} 条")
                return hit
            }
        }

        val startedAt = currentTimeMillis()
        val all = mutableListOf<PlanComment>()
        var before: String? = null
        var pages = 0
        while (true) {
            var failure = ""
            val text = try {
                // 超时（TimeoutCancellationException）由 withTimeoutOrNull 自己收掉，这里拿到 null。
                withTimeoutOrNull(EDGE_READ_TIMEOUT_MS) {
                    // 用 `get` + `parameter()` 让 Ktor 自己编码：target 可能是包名、项目地址这种带
                    // `:/` 的字符串，手拼查询串必然会被服务端判成 invalid_query。
                    val response = client.get("$base/api/v1/comments") {
                        parameter("kind", kind)
                        parameter("target", target)
                        parameter("limit", limit)
                        if (!before.isNullOrBlank()) parameter("before", before)
                        // token 为空就不带：匿名读边缘给所有 liked=false，正是未登录页面该显示的。
                        if (proof.isNotEmpty()) {
                            header("Authorization", "Bearer $proof")
                            header("X-Canta-Token", proof)
                        }
                    }
                    // 只有 200 才是「一份可用的列表」。其余状态码（503 / 400 / 404 / 5xx）一律当作
                    // 没拿到：边缘的 503 是「影子表还没准备好」，不是「没有评论」。
                    if (response.status.value != 200) {
                        failure = "HTTP ${response.status.value}"
                        null
                    } else {
                        response.bodyAsText()
                    }
                }
            } catch (e: CancellationException) {
                // 调用方被取消（页面关掉、协程被替掉）不是「边缘没答」，得照原样往上传。
                throw e
            } catch (e: Exception) {
                // 连不上、被挡、读响应体出错：一律算「这次没拿到」。
                failure = e.toString().take(160)
                null
            }
            val cost = currentTimeMillis() - startedAt
            if (text == null) {
                // 这一行是「用户说评论没了」时唯一能自证的证据：是超时、是 4xx/5xx、还是连接被挡。
                LogUtils.w(
                    LogUtils.ROUTE_TAG,
                    "评论边缘 · $kind/$target 没拿到（${failure.ifEmpty { "超时 ${EDGE_READ_TIMEOUT_MS}ms" }}，${cost}ms）",
                )
                return null
            }

            val page = parsePage(text)
            if (page == null) {
                LogUtils.w(LogUtils.ROUTE_TAG, "评论边缘 · $kind/$target 正文解析不动（${cost}ms）")
                return null
            }
            all += page.items
            val next = page.nextBefore
            if (next.isNullOrBlank() || next == before || pages >= MaxCommentPages) break
            before = next
            pages++
        }
        // 空列表**不进缓存**：一次空的 200 可能是「这屏确实还没有评论」，也可能是恰好撞上一段中间
        // 状态。把它当成成功结果记住，用户就会长时间停在「没有评论」上。
        if (cacheKey != null && all.isNotEmpty()) cache[cacheKey] = all
        // 边缘答了话 = 这台手机到社区服务是通的。
        BackendHealth.reportReachable()
        LogUtils.i(LogUtils.ROUTE_TAG, "评论边缘 · $kind/$target ${all.size} 条（${currentTimeMillis() - startedAt}ms）")
        return all
    }

    private class CommentPage(val items: List<PlanComment>, val nextBefore: String?)

    /**
     * 把 200 的正文解析成评论列表；形状不对答 null。
     *
     * 只读 `items` 里 `comment-read.js` 明确定义的那几个字段。`replies` 与 `liked` 边缘按
     * `comments_visible` 子评论数 / 请求头 token 认出的 viewer 现算带回来；缺格（老 Worker
     * 或附加列读失败的中性回退）时 `replies = 0`、`liked = false`。D1 里没有的列
     * （`author_id`，以及后端还没上的 `rating` / `dislikes` / `level` /
     * `author_removed`）按中性默认值留空；`likes` 由边缘按 `comment_likes` 现算带回来。
     */
    private fun parsePage(text: String): CommentPage? {
        val root = runCatching { json.parseToJsonElement(text).jsonObject }.getOrNull() ?: return null
        val items = runCatching { root["items"]?.jsonArray }.getOrNull() ?: return null
        val nextBefore = root.text("nextBefore").takeIf { it.isNotBlank() }

        val rows = items.mapNotNull { element ->
            val o = element as? JsonObject ?: return@mapNotNull null
            PlanComment(
                author = o.text("author"),
                body = o.text("body"),
                createdAt = o.text("createdAt"),
                // 边缘把 Supabase 的 bigint id 当字符串发（`id: String(source_id)`），
                // parentId 是「字符串或 null」，null 就是「这条起头」。
                id = o.number("id"),
                replyTo = o.number("parentId"),
                authorId = o.text("authorId"),
                replies = o.number("replies").toInt(),
                likes = o.number("likes").toInt(),
                liked = o.booleanOrNull("liked") == true,
                deviceModel = o.text("deviceModel"),
                systemName = o.text("systemName"),
                authorRemoved = o.booleanOrNull("authorRemoved"),
                rating = 0,
                dislikes = 0,
                disliked = false,
                level = 0,
            )
        }
        return CommentPage(rows, nextBefore)
    }

    private companion object {
        /** 最多翻这么多页（100 条/页），防止服务端游标异常时死循环。 */
        const val MaxCommentPages = 50
    }
}

/**
 * 一个 JSON 字段当文本读：没有这一格、是 null、或者根本不是标量，都给空串。
 *
 * 用 `as?` 而不是 `jsonPrimitive`：后者对 object/array 直接抛异常，那样一份形状不对的响应就会
 * 从解析里炸出来，而不是老老实实让调用方回 Supabase。
 */
private fun JsonObject.text(key: String): String =
    (this[key] as? JsonPrimitive)?.contentOrNull.orEmpty()

/** 一个 JSON 字段当可空布尔读：缺格、null、不是布尔都给 null（app 评论的「删/未删」三态）。 */
private fun JsonObject.booleanOrNull(key: String): Boolean? =
    (this[key] as? JsonPrimitive)?.booleanOrNull

/**
 * 一个 JSON 字段当数字读；缺格、null、不是数字都给 0。
 *
 * 之所以从文本走一遍：边缘的 id 是 JSON 字符串，用 `longOrNull` 也对，但字符串和数字两种形状都
 * 落到同一处 `toLongOrNull` 更不容易看错哪份是哪份。
 */
private fun JsonObject.number(key: String): Long =
    (this[key] as? JsonPrimitive)?.contentOrNull?.trim()?.toLongOrNull() ?: 0L
