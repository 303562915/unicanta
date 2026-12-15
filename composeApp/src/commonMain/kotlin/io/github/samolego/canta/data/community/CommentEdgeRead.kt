package io.github.samolego.canta.data.community

import io.ktor.client.HttpClient
import io.ktor.client.request.get
import io.ktor.client.request.parameter
import io.ktor.client.statement.bodyAsText
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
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

/** Pages endpoint for public snapshot projections. */
const val COMMUNITY_SNAPSHOT_BASE_URL: String = "https://unicanta-edge.pages.dev"

/**
 * 公开方案快照在本机的落盘键（[ScreenCache]）。
 *
 * 键里不带身份：这份数据是匿名的公开投影，谁读都是同一份；带上身份反而会在换号后白丢一次缓存。
 * 开关关着时这个键只会被读，不会写。
 */
const val PLAN_SNAPSHOT_CACHE_KEY: String = "community:snapshot:plans"

/** 机场列表（`airport-entries`）快照的落盘键；键里同样不带身份，规矩与 [PLAN_SNAPSHOT_CACHE_KEY] 一致。 */
const val AIRPORT_SNAPSHOT_CACHE_KEY: String = "community:snapshot:airports"

/** 众筹机场（`crowd-airports`）快照的落盘键；同上。 */
const val CROWD_AIRPORT_SNAPSHOT_CACHE_KEY: String = "community:snapshot:crowd-airports"

/**
 * 推荐条目（`recommendations`）快照的落盘键；同上。
 *
 * 与另外几个键的区别只有一个：这片投影里的票数与 `applied` **随时在变**（别人也在投），
 * 而它又是静态导入的，所以 [PlanRepository.suggestedApps] 不把「有缓存」当「可以不刷」——
 * 见那边 `suggestionSnapshotReadAt` 的 TTL。
 */
const val RECOMMENDATION_SNAPSHOT_CACHE_KEY: String = "community:snapshot:recommendations"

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
 * 比 Supabase 的 30 秒短得多：它是**可选的快源**，等不到就回 Supabase 那趟，用户最多晚一点看到
 * 评论；反过来，边缘卡住 30 秒会让一个本来 1 秒就能出评论的页面白等半分钟。
 */
private const val EDGE_READ_TIMEOUT_MS = 12_000L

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
     * 上一次成功读到的线程，按「kind + target」记一份。
     *
     * 为什么要记：边缘一次请求在 4G 上要 DNS + TLS + 往返，几百毫秒到几秒；同一页反复进出
     * （返回再点回来、配置变化触发重组）没有理由每次都重来。只有**成功**的结果才进这里，
     * 失败一律不记，所以它永远不会把「没拿到」固化成「空」。
     */
    private val cache = HashMap<String, List<PlanComment>>()

    /**
     * 读一种 kind、一个 target 下的评论，最新在前（边缘的排序是 `created_at DESC, id DESC`）。
     *
     * 返回 null 的所有情形见类注释；调用方据此决定「用这份」还是「照旧问 Supabase」。
     */
    suspend fun comments(kind: String, target: String, limit: Int): List<PlanComment>? {
        if (base.isEmpty() || kind.isEmpty() || target.isEmpty()) return null
        // 边缘对 limit 的接受范围是 1..100：越界的请求必然 400，那就干脆不发。
        if (limit < 1 || limit > COMMENT_EDGE_READ_LIMIT) return null
        cache["$kind\u0000$target"]?.let { return it }

        val text = try {
            // 超时（TimeoutCancellationException）由 withTimeoutOrNull 自己收掉，这里拿到 null。
            withTimeoutOrNull(EDGE_READ_TIMEOUT_MS) {
                // 用 `get` + `parameter()` 让 Ktor 自己编码：target 可能是包名、项目地址这种带
                // `:/` 的字符串，手拼查询串必然会被服务端判成 invalid_query。
                val response = client.get("$base/api/v1/comments") {
                    parameter("kind", kind)
                    parameter("target", target)
                    parameter("limit", limit)
                }
                // 只有 200 才是「一份可用的列表」。其余状态码（503 / 400 / 404 / 5xx）一律当作
                // 没拿到：边缘的 503 是「影子表还没准备好」，不是「没有评论」。
                if (response.status.value != 200) null else response.bodyAsText()
            }
        } catch (e: CancellationException) {
            // 调用方被取消（页面关掉、协程被替掉）不是「边缘没答」，得照原样往上传。
            throw e
        } catch (e: Exception) {
            // 连不上、被挡、读响应体出错：一律算「这次没拿到」，让调用方回 Supabase。
            null
        } ?: return null

        val page = parsePage(text) ?: return null
        cache["$kind\u0000$target"] = page
        return page
    }

    /**
     * 把 200 的正文解析成评论列表；形状不对或者只是半页，就答 null。
     *
     * 只读 `items` 里 `comment-read.js` 明确定义的那几个字段。D1 里没有的列
     * （`likes` / `liked` / `replies` / `author_id`，以及后端还没上的 `rating` / `dislikes` /
     * `level` / `author_removed`）按中性默认值留空：页面照常画这一行，只是不显示赞数与作者身份号。
     */
    private fun parsePage(text: String): List<PlanComment>? {
        val root = runCatching { json.parseToJsonElement(text).jsonObject }.getOrNull() ?: return null
        // nextBefore 非空 = 边缘后面还有一页，这一次给的是一段而不是全部。整条线程要一次看全，
        // 半份列表比没有更糟（靠后的评论会凭空消失），所以按「这次没拿到」处理，回 Supabase。
        if (root.text("nextBefore").isNotEmpty()) return null
        val items = runCatching { root["items"]?.jsonArray }.getOrNull() ?: return null

        return items.mapNotNull { element ->
            val o = element as? JsonObject ?: return@mapNotNull null
            PlanComment(
                author = o.text("author"),
                body = o.text("body"),
                createdAt = o.text("createdAt"),
                // 边缘把 Supabase 的 bigint id 当字符串发（`id: String(source_id)`），
                // parentId 是「字符串或 null」，null 就是「这条起头」。
                id = o.number("id"),
                replyTo = o.number("parentId"),
                authorId = "",
                replies = 0,
                likes = 0,
                liked = false,
                deviceModel = o.text("deviceModel"),
                systemName = o.text("systemName"),
                authorRemoved = null,
                rating = 0,
                dislikes = 0,
                disliked = false,
                level = 0,
            )
        }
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

/**
 * 一个 JSON 字段当数字读；缺格、null、不是数字都给 0。
 *
 * 之所以从文本走一遍：边缘的 id 是 JSON 字符串，用 `longOrNull` 也对，但字符串和数字两种形状都
 * 落到同一处 `toLongOrNull` 更不容易看错哪份是哪份。
 */
private fun JsonObject.number(key: String): Long =
    (this[key] as? JsonPrimitive)?.contentOrNull?.trim()?.toLongOrNull() ?: 0L
