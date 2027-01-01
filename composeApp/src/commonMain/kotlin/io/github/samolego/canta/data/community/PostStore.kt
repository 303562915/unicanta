package io.github.samolego.canta.data.community

import io.github.samolego.canta.data.cache.ScreenCache
import io.github.samolego.canta.util.currentTimeMillis
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.parameter
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpHeaders
import io.ktor.http.isSuccess
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray

/**
 * 一条帖子。列表回答里 [body] 是空的（列表只发 [excerpt]），[mine] 也只有详情回答才有。
 *
 * 字段缺了就退回默认值（与 `PlanRepository.parseAirport` 同一个约定）：后端是老部署、或者某个
 * 字段这次没发，页面照样画得出一条，而不是整块变成空白。
 */
@Serializable
data class CommunityPost(
    val id: Long = 0L,
    val title: String = "",
    /** 正文前 200 字符，列表用。 */
    val excerpt: String = "",
    /** 正文全文，只有 [PostStore.get] 那个回答里才有。 */
    val body: String = "",
    val author: String = "",
    /** 署名背后的身份码：删帖认它，不认署名。 */
    val authorId: String = "",
    val createdAt: String = "",
    val pinned: Boolean = false,
    val locked: Boolean = false,
    val comments: Int = 0,
    val likes: Int = 0,
    val mineLike: Boolean = false,
    /** 这条是不是我发的；只有详情回答里才为 true。 */
    val mine: Boolean = false,
    /**
     * 分类：页面上五个候选之一（闲聊/求助/分享/资源/其它），空串表示发帖时没选。
     *
     * 后端只当一段字符串存，不校验候选集：`CommunityPost.category` 是原样回来的，所以页面
     * 画 chip 时对不上候选的照样能画出来（画原文）。
     */
    val category: String = "",
    /**
     * 分类色：`#RRGGBB`，由后端随帖子一起下发（Discourse 的分类都有自己的一格颜色）。
     *
     * 空串表示这一行没带色——老部署的 `posts_list` 不返回它，或者这个分类本来就没配色。
     * 页面这时退回按分类名哈希取兜底色（见 `categoryTint`），所以空的也能画。
     */
    val categoryColor: String = "",
    /** 标签，最多 5 个、每个最多 20 字（后端归整过）。老回答没有这一项时是空表。 */
    val tags: List<String> = emptyList(),
    /**
     * `mineLike` 是否由服务端（带 token 的边缘读）明确给出；false = 旧数据缺这一格，
     * 读口继续按 [MyPostVotes] 本机记忆叠加。
     */
    val mineLikeKnown: Boolean = false,
)

/**
 * 一条回帖。
 *
 * [replyToId] / [replyToAuthor] 是「这一楼在回哪一楼」：0L 表示不是回复某一楼。
 *
 * 为什么两个都有：id 用来在 `comments` 里找到被引用的那一层（画 fluxdo 那条「回复 #N · 名字」
 * 指示条、以及点它滚过去）；名字是发帖那一刻由后端抄下来的冗余值 —— 被引用的楼层后来可能被
 * 删掉，届时按 id 找不到，名字仍然在，指示条照样有字可写。
 *
 * 缺省退默认值：老后端（没有这两列）的回答里根本没有这两个键，解析回来就是 0L / ""，
 * 页面按"不是回复"画，不会因为一个字段缺失整条帖子画不出来。
 */
@Serializable
data class PostComment(
    val id: Long = 0L,
    /**
     * 这条回帖挂在哪条帖子下。
     *
     * `post_get` 的回答里**没有**这个键（那一段的上下文就是这条帖子），所以从后端那条路回来时
     * 它是 0L；公开投影（`post_comments`）是按整张表发的，每行都带 `post_id`，靠它在本机筛出
     * 属于某条帖子的那几行。加这一格而不是另造一个「回帖 + 帖子号」的包装类型，是为了让缓存里
     * 存的就是 [PostComment] 本身，[ScreenCache] 不必多认一种形状。
     */
    val postId: Long = 0L,
    val body: String = "",
    val author: String = "",
    val authorId: String = "",
    val createdAt: String = "",
    /** 引用的那一楼（同一帖子内）的 id；0 表示没有引用。 */
    val replyToId: Long = 0L,
    /** 被引用那一楼发帖时的署名；空串表示没有引用（或老后端没发这个字段）。 */
    val replyToAuthor: String = "",
)

/**
 * 一条 Boost：挂在主帖或某条回帖下面的一句话（微反应气泡）。
 *
 * 字段缺了退回默认值，理由与 [CommunityPost] 一样：老后端没有这张表、或者这次没发，
 * 画面上只是没有气泡，不该整条帖子画不出来。
 */
@Serializable
data class PostBoost(
    val id: Long = 0L,
    val postId: Long = 0L,
    val author: String = "",
    val authorId: String = "",
    val body: String = "",
    val createdAt: String = "",
    /** null 表示主帖，旧缓存没有这个字段。回帖用服务端 id，不用显示楼层号。 */
    val commentId: Long? = null,
)

/** 一条帖子的详情：正文全文、回帖（后端按时间正序，最多 200 条）和汇总数。 */
data class PostThread(
    val post: CommunityPost,
    val comments: List<PostComment> = emptyList(),
    /** 该帖全部 Boost，按 [PostBoost.commentId] 分给主帖与各楼层。 */
    val boosts: List<PostBoost> = emptyList(),
)

/**
 * 「社区帖子」的数据层：六个 RPC（`posts_list` / `post_get` / `post_add` / `post_comment_add` /
 * `post_like` / `post_delete`）各一个方法。
 *
 * 为什么单独成文件、不复用 `PlanRepository`：那个类已经一千八百多行，帖子这一块与方案/评论没有
 * 共享状态，挤进去只会让两个功能同时改同一个文件。网络那一层也不重复实现：[CommunityRpc] 已经
 * 处理好了 apikey、超时、`PGRST202`（老后端还没有这个函数）与失败原因。
 *
 * 身份：所有写方法都不发"我是谁"的号码，只带 [CommunityRpc.token]；认不出来时后端拒绝，
 * [lastError] 里就是后端那句话。这与 `PlanRepository` 里 `p_token` 的做法一致。
 *
 * 解析风格照 `PlanRepository.parseAirport`：`json.parseToJsonElement(text)` + `jsonObject` /
 * `jsonArray`，字段缺了退回默认值，`runCatching` 兜住形状不对的回答（返回 null 而不是抛）。
 */
class PostStore(
    private val rpc: CommunityRpc,
    /** 当前查看者的快照缓存键；默认取进程记住的身份（有号用号，否则 token）。 */
    private val viewerKey: () -> String = { rememberedViewerKey() },
) {
    private val json = Json { ignoreUnknownKeys = true }

    /**
     * 上一次调用被后端明确拒绝的理由（`{ok:false,error:"…"}`），或者 null。
     *
     * 与 [CommunityRpc.lastError] 分开：那个是"这一趟 HTTP 就失败了"，这个是"HTTP 通了但后端说不行"
     * ——比如"刚发过一帖，等一分钟再发"、"只有作者本人能删"。网络没通时用 [reason] 统一取一句。
     */
    var lastError: String? = null
        private set

    /** 上一次失败的说明，页面直接显示：后端的一句话优先，没有就用传输层的。 */
    val reason: String?
        get() = lastError ?: rpc.lastError

    // -------------------------------------------------- 写路径走 Cloudflare 边缘

    /**
     * 写路径的边缘通道（见 [EdgeWrite] / [EDGE_WRITE_ENABLED]）。
     *
     * 复用 [CommunityRpc.httpClient]：帖子域这四条（赞 / 改 / 删 / 删回帖）以前全走 Supabase，
     * 而那边整体 402。`lazy` 是为了让只读列表的页面不构造它。
     */
    private val edgeWrite: EdgeWrite by lazy {
        EdgeWrite(rpc.httpClient, EDGE_API_BASE_URL)
    }

    /**
     * 一条「自己的帖子内容」在边缘上写一次，回答要不要当成已经写完了；`null` = 这一趟没轮到边缘。
     *
     * 与 [edgeWrite] 那条 `postJson` 的差别只有一条：**403 也算答案**。「只有作者本人能改 / 删」
     * 就是 403 + `{ok:false,error:"…"}`（见 `edge/src/post-write.js` 的 `forbidden`）。把它当网络
     * 失败退回 Supabase（那边 402）只会把那句话吞掉，所以这里当场把 `error` 写进 [lastError] 并
     * 落定成 `false`。2xx 里的 `{ok:false,error}`（「这个帖子不在了」这类业务拒绝）同样只报不退回。
     */
    private suspend fun edgeWroteOwnContent(path: String, payload: String, proof: String): Boolean? =
        when (val edge = rpc.httpClient.edgePostChecked(path, payload, proof)) {
            is EdgePostResult.Ok -> {
                val answer = runCatching { json.parseToJsonElement(edge.text).jsonObject }.getOrNull()
                if (answer == null) {
                    null
                } else {
                    answer["error"]?.jsonPrimitive?.contentOrNull
                        ?.takeIf { it.isNotBlank() }
                        ?.let { lastError = it }
                    answer["ok"]?.jsonPrimitive?.booleanOrNull == true
                }
            }
            is EdgePostResult.Refused -> {
                lastError = edge.error
                false
            }
            EdgePostResult.Miss -> null
        }

    // -------------------------------------------------- 公开快照（读）

    /**
     * 帖子和回帖的整表读取时间。Boost 按帖刷新，逐次替换该帖的完整结果。
     */
    private var postSnapshotReadAt: Long = 0L
    private var commentSnapshotReadAt: Long = 0L

    /** 帖子域写成功后作废本机有效标记与落盘快照缓存，下一次读必须重新问 D1。 */
    private fun invalidatePostSnapshot() {
        postSnapshotReadAt = 0L
        invalidateSnapshotCache(POSTS_SNAPSHOT_CACHE_KEY)
    }

    /** 回帖域写成功后作废本机有效标记与落盘快照缓存。 */
    private fun invalidateCommentSnapshot() {
        commentSnapshotReadAt = 0L
        invalidateSnapshotCache(POST_COMMENTS_SNAPSHOT_CACHE_KEY)
    }

    /**
     * 帖子列表的公开快照快源：Pages 上的 D1 投影（`GET /api/v1/posts`）。
     *
     * 惰性构造、复用 [CommunityRpc.httpClient]，开关 [POSTS_SNAPSHOT_READ_ENABLED] 关着时一次请求
     * 都不发，[list] 的行为与没有这段代码完全一致。
     */
    private val edgePostSnapshot: PublicSnapshotAdapter<CommunityPost> by lazy {
        PublicSnapshotAdapter(
            client = rpc.httpClient,
            baseUrl = COMMUNITY_SNAPSHOT_BASE_URL,
            route = "/api/v1/posts",
            enabled = { POSTS_SNAPSHOT_READ_ENABLED },
            readCache = { seg -> ScreenCache.get(snapshotCacheKeyForSegment(POSTS_SNAPSHOT_CACHE_KEY, seg)) },
            writeCache = { seg, rows -> ScreenCache.put(snapshotCacheKeyForSegment(POSTS_SNAPSHOT_CACHE_KEY, seg), rows) },
            decodePage = ::decodePostSnapshotPage,
            combine = { older, newer -> mergeById(older, newer) { it.id.toString() } },
            token = { rpc.token() },
            viewer = { viewerKey() },
            // 帖子域只读 CF 边缘的并集视图（投影 ∪ 本机写行），不回落 Supabase：
            // 快照的 12 小时新鲜度门槛会把刚写进 D1 的帖子挡掉，这里直接取边缘当前那份。
            maxAgeSeconds = Long.MAX_VALUE,
        )
    }

    /** 回帖的公开快照快源（`GET /api/v1/post-comments`）；规矩与 [edgePostSnapshot] 一致。 */
    private val edgePostCommentSnapshot: PublicSnapshotAdapter<PostComment> by lazy {
        PublicSnapshotAdapter(
            client = rpc.httpClient,
            baseUrl = COMMUNITY_SNAPSHOT_BASE_URL,
            route = "/api/v1/post-comments",
            enabled = { POST_COMMENTS_SNAPSHOT_READ_ENABLED },
            readCache = { seg -> ScreenCache.get(snapshotCacheKeyForSegment(POST_COMMENTS_SNAPSHOT_CACHE_KEY, seg)) },
            writeCache = { seg, rows -> ScreenCache.put(snapshotCacheKeyForSegment(POST_COMMENTS_SNAPSHOT_CACHE_KEY, seg), rows) },
            decodePage = ::decodePostCommentSnapshotPage,
            combine = { older, newer -> mergeById(older, newer) { it.id.toString() } },
            token = { rpc.token() },
            viewer = { viewerKey() },
            // 帖子域只读 CF 边缘的并集视图（投影 ∪ 本机写行），不回落 Supabase：
            // 快照的 12 小时新鲜度门槛会把刚写进 D1 的帖子挡掉，这里直接取边缘当前那份。
            maxAgeSeconds = Long.MAX_VALUE,
        )
    }

    private val postBoosts by lazy { PostBoostSnapshot(rpc, forComments = false) }
    private val commentBoosts by lazy { PostBoostSnapshot(rpc, forComments = true) }

    /**
     * 列表的排序：照 `posts_list` 的 `order by pinned desc, created_at desc`（投影只按 id 倒序发，
     * 置顶帖不会自己浮上来）。`created_at` 在投影里是定宽 UTC（`...Z`），字典序即时间序。
     *
     * 第一页与翻页共用这一份：两处各写一遍迟早会有一个不一样，那时翻页会让置顶帖换位置。
     */
    private val postPageOrder: Comparator<CommunityPost> =
        compareByDescending<CommunityPost> { it.pinned }
            .thenByDescending { it.createdAt }
            .thenByDescending { it.id }

    /**
     * 帖子列表这一步的快照：本机那份（刚读过才直接用）→ CF 刷新 → 刷新失败才退回本机那份（非空）。
     *
     * null 只表示「这一层没给东西，往上走原来的路」。边缘整轮成功（包括 200 空列表）会返回
     * 对应列表（可能为空），不再被当成 miss；只有刷新失败且没有可用的非空本机缓存时才答 null。
     */
    private suspend fun postSnapshotRows(): List<CommunityPost>? {
        if (snapshotReadIsFresh(postSnapshotReadAt)) {
            edgePostSnapshot.cached()?.let { return it }
        }
        when (val edge = edgePostSnapshot.refreshResult(limit = SNAPSHOT_ROWS_PER_PAGE)) {
            is SnapshotRefreshResult.Success -> {
                postSnapshotReadAt = currentTimeMillis()
                return edge.rows
            }
            SnapshotRefreshResult.Unavailable -> Unit
        }
        // 刷新失败（这条路不报错，只答 Unavailable）仍然退回本机那份：它不是空的，比让这一趟白跑好。
        return edgePostSnapshot.cached()?.takeIf { it.isNotEmpty() }
    }

    /** 回帖快照的整表读；规矩与 [postSnapshotRows] 相同，只是多记一个自己的 `readAt`。 */
    private suspend fun commentSnapshotRows(): List<PostComment>? {
        if (snapshotReadIsFresh(commentSnapshotReadAt)) {
            edgePostCommentSnapshot.cached()?.let { return it }
        }
        when (val edge = edgePostCommentSnapshot.refreshResult(limit = SNAPSHOT_ROWS_PER_PAGE)) {
            is SnapshotRefreshResult.Success -> {
                commentSnapshotReadAt = currentTimeMillis()
                return edge.rows
            }
            SnapshotRefreshResult.Unavailable -> Unit
        }
        return edgePostCommentSnapshot.cached()?.takeIf { it.isNotEmpty() }
    }

    /** 最近公开回帖：一次快照请求后在本地按时间倒序取前 [limit] 条，避免逐帖详情请求。 */
    suspend fun recentComments(limit: Int = 50): List<PostComment>? {
        if (!POST_COMMENTS_SNAPSHOT_READ_ENABLED) return null
        val rows = commentSnapshotRows() ?: return null
        return rows.sortedWith(
            compareByDescending<PostComment> { it.createdAt }.thenByDescending { it.id },
        ).take(limit.coerceIn(1, SNAPSHOT_ROWS_PER_PAGE))
    }

    /**
     * 一条帖子的回帖，从快照里筛；没开开关 / 没拿到 → null，拿到但这条帖子一行都没有 → 空列表。
     *
     * 排序与条数照 `post_get` 的 SQL：`order by created_at asc, id asc limit 200` —— 快照按 id 倒序
     * 发（`source_id_order DESC`），不重排的话楼层会整个倒过来。
     *
     * 写后也优先走这里：`post_comments_visible` 立刻含本机新行，详情页与列表口径一致，
     * 不再用写窗口绕开投影去问 402 的 `post_get`。
     */
    private suspend fun commentsFromSnapshot(postId: Long): List<PostComment>? {
        if (!POST_COMMENTS_SNAPSHOT_READ_ENABLED) return null
        val rows = commentSnapshotRows() ?: return null
        return rows.filter { it.postId == postId }
            .sortedWith(compareBy<PostComment>({ it.createdAt }, { it.id }))
            .take(POST_COMMENT_PAGE_LIMIT)
    }

    /** 写入已确认时先刷新当前界面的气泡，下一轮详情再按帖校准。 */
    fun cachedBoosts(postId: Long): List<PostBoost>? = cachedBoosts(postId, viewerKey())

    private fun cachedBoosts(postId: Long, viewer: String): List<PostBoost>? {
        if (!POST_BOOSTS_SNAPSHOT_READ_ENABLED) return null
        val main = postBoosts.cached(postId, viewer) ?: return null
        val replies = commentBoosts.cached(postId, viewer) ?: return null
        return main + replies
    }

    private fun hasCompleteBoostCache(viewer: String): Boolean =
        postBoosts.hasCache(viewer) && commentBoosts.hasCache(viewer)

    private fun discardBoostCaches(viewer: String) {
        postBoosts.discard(viewer)
        commentBoosts.discard(viewer)
    }

    /**
     * 两份缓存不齐时按当前帖完整重读。写入已经确认，读失败不能让调用方误以为写入失败；
     * 只留半份缓存会让界面长期缺一类气泡，所以刷新不完整时两份都保持作废。
     */
    private suspend fun refreshBoostCaches(postId: Long, viewer: String) {
        try {
            coroutineScope {
                val main = async { postBoosts.read(postId, viewer) }
                val replies = async { commentBoosts.read(postId, viewer) }
                main.await()
                replies.await()
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // 服务端写入已成功；缓存留给下一次详情读取重建。
        } finally {
            if (!hasCompleteBoostCache(viewer)) discardBoostCaches(viewer)
        }
    }

    /**
     * 一条帖子从投影里读（详情页那条路的先手）。
     *
     * 两步取数，都不新写解析：
     *  1. 精确一条：`limit=1&before=id+1` —— 投影按 `source_id_order` 倒序（帖子就是 id），
     *     紧挨着 `id+1` 的前一行就是这一条；线上实测 `?limit=2&before=14` 回 200。
     *  2. 拿不到再退 [postSnapshotRows]（本机那份 → CF 一页 → 本机那份，与 [list] 同一套），
     *     在这一页里按 id 找。
     *
     * 两条都没给就答 null，调用方照旧走 `post_get`。
     *
     * 命中时叠 [withMyVotes]：投影里没有 `mine` / `mine_like`，不叠的话作者点进自己的帖看不到
     * 删除入口（本机写过的由 [MyPostVotes] 记着）。**不看写窗口**，理由见 [commentsFromSnapshot]。
     */
    private suspend fun postFromSnapshot(id: Long): CommunityPost? {
        if (!POSTS_SNAPSHOT_READ_ENABLED) return null
        // id + 1 可能越过 Long 上限（本机 id 是「毫秒 ×1000 + 随机」），越界就当这条路没给。
        if (id < Long.MAX_VALUE) {
            postSnapshotPage(limit = 1, before = id + 1)
                ?.firstOrNull { it.id == id }
                ?.let { return withMyVotes(it) }
        }
        return postSnapshotRows()?.firstOrNull { it.id == id }?.let(::withMyVotes)
    }

    /**
     * 边缘帖子投影的一页（`GET /api/v1/posts`）：[before] 是游标（投影的 `source_id_order`，
     * 帖子这一个域就是 id 的十进制写法），**不传就是最新那一页**。
     *
     * [author] 是「只要这个人发的」（`?author=<十进制 id>`，0034）：边缘按 `posts_visible.author_id`
     * 在 SQL 里筛，本机刚写的那条也在并集视图里，所以同一趟就把它带回来了。不传就是整表一页 ——
     * 与没有这个参数时逐字相同。
     *
     * 与 [edgePostSnapshot] 的分工：那个是「整份读 + 落盘」，走的是 [PublicSnapshotAdapter]；
     * 这里只借它同一个端点、同一个 [decodePostSnapshotPage]，多的能力只有一条——按游标取一页。
     * 2xx 之外的任何答复（400 / 503 / 超时 / 连不上 / 解析不动）一律答 null：调用方据此回落到
     * `posts_list` / `post_get`，不会把「没拿到」当成「这里没有帖子」。
     */
    /** 边缘帖子接口的一页（带游标）：[before] 是上一页回答里的 `nextBefore`，为空就是最新那一页。 */
    private data class PostSnapshotEdgePage(val rows: List<CommunityPost>, val nextBefore: String?)

    /**
     * 边缘帖子接口的一页：非 2xx / 超时 / 解析不动一律 null —— 调用方据此知道「这一趟没拿到」。
     * 不回落 Supabase（那边数据面 402），边缘拿不到就是这一趟没拿到。
     */
    private suspend fun postSnapshotEdgePage(limit: Int, before: String? = null, author: String? = null): PostSnapshotEdgePage? {
        if (!POSTS_SNAPSHOT_READ_ENABLED) return null
        val base = COMMUNITY_SNAPSHOT_BASE_URL.trim().trimEnd('/')
        if (base.isEmpty()) return null
        val proof = rpc.token()
        val text: String? = try {
            withTimeoutOrNull(POST_SNAPSHOT_PAGE_TIMEOUT_MS) {
                val response = rpc.httpClient.get("$base/api/v1/posts") {
                    // 用 `parameter()` 让 Ktor 自己编码；边缘对不认识的参数回 400。
                    parameter("limit", limit.coerceIn(1, SNAPSHOT_ROWS_PER_PAGE))
                    if (!before.isNullOrBlank()) parameter("before", before)
                    if (!author.isNullOrBlank()) parameter("author", author)
                    // 带 token 时边缘才按查看者补 `mine_like`（含导入的旧赞）。
                    if (proof.isNotEmpty()) {
                        header(HttpHeaders.Authorization, "Bearer $proof")
                        header("X-Canta-Token", proof)
                    }
                }
                if (response.status.isSuccess()) response.bodyAsText() else null
            }
        } catch (cancelled: CancellationException) {
            // 调用方取消（页面关掉、协程被替掉）不是「边缘没答」，得照原样往上传。
            throw cancelled
        } catch (_: Exception) {
            // 连不上、被挡、读正文出错：都算「这次没拿到」。
            null
        }
        if (text == null) return null
        val rows = decodePostSnapshotPage(text) ?: return null
        val next = runCatching {
            json.parseToJsonElement(text).jsonObject["nextBefore"]?.jsonPrimitive?.contentOrNull
        }.getOrNull()
        return PostSnapshotEdgePage(rows, next)
    }

    private suspend fun postSnapshotPage(limit: Int, before: Long? = null, author: String? = null): List<CommunityPost>? =
        postSnapshotEdgePage(limit, before?.toString(), author)?.rows

    /**
     * 按游标往前翻，凑齐前 [total] 行（边缘每页最多 [SNAPSHOT_ROWS_PER_PAGE] 行）。
     * 任何一页没拿到就整体答 null，不拿半截列表冒充完整页。
     */
    private suspend fun postSnapshotRowsUpTo(total: Int, author: String? = null): List<CommunityPost>? {
        if (total <= 0) return emptyList()
        val collected = mutableListOf<CommunityPost>()
        var before: String? = null
        while (collected.size < total) {
            val page = postSnapshotEdgePage(limit = SNAPSHOT_ROWS_PER_PAGE, before = before, author = author) ?: return null
            collected += page.rows
            val next = page.nextBefore
            if (next.isNullOrBlank() || next == before) break
            before = next
        }
        return collected.take(total)
    }

    /**
     * 「我的发布」：边缘按 `author` 服务端筛一页回来（`GET /api/v1/posts?author=<我的 id>`）。
     *
     * 为什么要有它：这一板以前是把列表第一页（20 条）拿回来在本机按 `post.authorId == 我` 筛，
     * 投影里又没有「这条是不是我发的」这一列 —— 帖子一多，自己的帖子滑出第一页就在界面上永远
     * 消失了（不是没写进去，是根本没读到）。0034 给 `GET /api/v1/posts` 加了 `author`，这一条
     * 就是它的读法：**筛在 SQL 里**，翻多少页都只回自己的。
     *
     * null = 这一层没答上来（开关关着 / 边缘 4xx、5xx / 超时 / 连不上 / 这一页解析不动）。
     * 边缘 200 + 空页是成功答案：返回空列表，不再回落本机过滤 / Supabase。
     *
     * [offset] 与 [list] 同一个口径：页号而不是游标，所以一次要 `offset + limit` 行再切掉前面那些；
     * 超过边缘单页 100 行时按 `nextBefore` 游标接着翻（[postSnapshotRowsUpTo]）。
     */
    suspend fun mine(author: String, offset: Int = 0, limit: Int = 20): List<CommunityPost>? {
        if (author.isBlank()) return null
        // 边缘只认十进制 id（不认就 400 `invalid_query`）。这边先照同一条尺子挡一下：认不出的形状
        // 直接答 null，让调用方退回本机过滤，而不是打一趟注定 400 的请求。
        if (!DECIMAL_ID.matches(author)) return null
        val size = limit.coerceIn(1, 50)
        if (offset < 0) return null
        val rows = postSnapshotRowsUpTo(offset + size, author = author) ?: return null
        return rows.map(::withMyVotes).sortedWith(postPageOrder).drop(offset).take(size)
    }

    /**
     * 把本机记忆里的那两格叠到投影的一行上（[CommunityPost.mineLike] / [CommunityPost.mine]）。
     *
     * 边缘带 token 时 `mine_like` 已经是当前查看者的真值（含导入的旧赞），解码把 `mineLikeKnown`
     * 一起带出来；这里只对缺这一格的旧数据叠加 [MyPostVotes]，明确的 false 不会被本机旧记忆覆盖。
     * `mine`（是不是我发的）边缘帖子路由不提供，照旧由本机记忆补。
     *
     * 缓存按查看者分格落盘；叠了多少完全看当下这一份记忆，避免换号串票。
     */
    private fun withMyVotes(row: CommunityPost): CommunityPost {
        // 服务端带 token 明确给了 `mine_like` 就以它为准（包括 false = 没赞 / 已取消）；
        // 旧边缘缺这一格时才退回本机记忆。`mine`（是不是我发的）边缘帖子路由不提供，照旧本机叠加。
        val liked = if (row.mineLikeKnown) row.mineLike else MyPostVotes.postLiked(row.id, viewerKey())
        val mine = row.mine || MyPostVotes.postMine(row.id, viewerKey())
        if ((!liked || row.mineLike) && (!mine || row.mine)) return row
        return row.copy(mineLike = row.mineLike || liked, mine = row.mine || mine)
    }

    // ---------------------------------------------------------------- 读

    /**
     * 帖子列表：置顶在前、其余按时间倒序。[offset] 翻页，[limit] 最多 50。
     *
     * 只读 CF 边缘的并集视图（投影 ∪ 本机写行）：不再回落 Supabase 的 `posts_list`
     * （那边数据面 402，且没有本机刚写进 D1 的行）。
     *
     * null 表示这一次边缘没拿到：页面据此说"还没拉到"，而不是"一条都没有"——空的数组才是
     * "一条都没有"。
     */
    suspend fun list(offset: Int = 0, limit: Int = 20): List<CommunityPost>? {
        lastError = null
        if (offset < 0) return null
        val size = limit.coerceIn(1, 50)
        // 第一页走整份读（本机 ScreenCache → CF 刷新）；翻页按游标往前凑够 offset + size 行。
        // `posts_visible` 是投影 ∪ 本机写行的并集视图，刚发的那条立刻就在里面，不看写窗口。
        // 排序照 `posts_list` 的 `order by pinned desc, created_at desc`：置顶在前，其余按时间倒序。
        val rows = if (offset == 0) {
            postSnapshotRows()
        } else {
            postSnapshotRowsUpTo(offset + size)
        } ?: return null
        val page = rows.map(::withMyVotes).sortedWith(postPageOrder).drop(offset).take(size)
        // 快照路径不发 rpc：不主动清掉上一次的失败痕迹，页面会拿旧理由把这份列表判成
        // 「没读到」（与 `PlanRepository.markAnswered()` 同一个理由）。
        rpc.clearFailure()
        lastError = null
        return page
    }

    /**
     * 快照里按 id 取一批帖子（收藏更新检测用）：一次整表读后按 id 筛，不为每条收藏单独打详情。
     * null 表示这一趟快照没拿到；空列表是「拿到了，但这一批一条都不在」。
     */
    suspend fun snapshotByIds(ids: Collection<Long>): List<CommunityPost>? {
        if (ids.isEmpty()) return emptyList()
        val wanted = ids.toSet()
        return postSnapshotRows()?.filter { it.id in wanted }?.map(::withMyVotes)
    }

    /**
     * 一条帖子的详情：[PostThread.post] 带正文全文，[PostThread.comments] 是回帖。
     * 帖子不在了 / 边缘没拿到返回 null。
     *
     * 只走 CF 边缘。主帖与楼层的 Boost 分开分页，任一路不可用时只回退对应种类的缓存。
     */
    suspend fun get(id: Long): PostThread? {
        if (id <= 0L) return null
        lastError = null
        val post = postFromSnapshot(id) ?: return null
        val viewer = viewerKey()
        return coroutineScope {
            val main = async { postBoosts.read(id, viewer) }
            val replies = async { commentBoosts.read(id, viewer) }
            val comments = commentsFromSnapshot(id).orEmpty()
            val fetched = main.await() + replies.await()
            // 较快的一路完成后，等待另一请求期间可能已经发出或撤回了气泡。
            val latest = if (viewer.isNotBlank()) cachedBoosts(id, viewer) else null
            PostThread(post = post, comments = comments, boosts = latest ?: fetched)
        }
    }

    // ---------------------------------------------------------------- 写

    /**
     * 发一帖，回答新帖的 id。标题空（或后端拒绝）返回 null，[lastError] 里是理由。
     *
     * [category] 与 [tags] 原样发上去，归整（trim、截 20 字、去重、最多 5 个）由 `post_add` 做：
     * 界面只管收集，长度规则只有一处实现，不会两边算得不一样。`p_tags` 发的是 JSON 字符串数组，
     * PostgREST 把它映射到 `text[]` 参数上。
     *
     * 后端对同一身份有 60 秒一帖的闸：撞上它时 [lastError] 是"刚发过一帖，等一分钟再发"。
     */
    suspend fun add(
        title: String,
        body: String,
        author: String,
        category: String = "",
        tags: List<String> = emptyList(),
    ): Long? {
        lastError = null
        if (title.isBlank()) return null
        val proof = rpc.token()
        val payload = buildJsonObject {
            put("p_title", title.trim())
            put("p_body", body)
            put("p_author", author)
            put("p_category", category.trim())
            putJsonArray("p_tags") { tags.forEach { tag -> add(JsonPrimitive(tag)) } }
            if (proof.isNotEmpty()) put("p_token", proof)
        }.toString()
        // 只走 CF 边缘（`POST /api/v1/posts` **不带 `p_id`** 就是发帖，回 `{id}`）：
        // 不再回落 Supabase 的 `post_add`（数据面 402）。拿不到边缘就这一趟失败。
        val text = edgeWrite.postJson("/api/v1/posts", payload, proof) ?: run {
            lastError = EDGE_UNAVAILABLE_MESSAGE
            return null
        }
        val answer = runCatching { json.parseToJsonElement(text).jsonObject }.getOrNull() ?: return null
        answer["error"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }?.let { lastError = it }
        val newId = answer["id"]?.jsonPrimitive?.longOrNull ?: return null
        // 不再记写窗口：`posts_visible` 是「投影 ∪ 本机写行」的并集视图，这一条立刻就在里面，
        // 列表读它就能看到（见 [list] 的注释；以前那 90 秒空窗就是绕开投影换来的）。
        // 投影里没有 `mine`：这一笔记在本机，快照读回来时由 [withMyVotes] 贴回去。
        MyPostVotes.markPostMine(newId)
        invalidatePostSnapshot()
        return newId
    }

    /**
     * 回一帖，回答回完之后那条帖子的**回帖总数**（列表上的数字不必再问一次）。
     * 帖子被锁、不在了、回帖是空的、认不出身份 —— 都是 null，理由在 [lastError]。
     *
     * [replyToId] 大于 0 表示这一楼在回同一帖子里的第 [replyToId] 楼（引用回复）。后端会校验它
     * 确实属于这条帖子，对不上就当没带、照常收下 —— 引用是附加信息，不值得为它整条回帖失败。
     *
     * **只在 > 0 时才往 payload 里放这个键**（不是放一个 0 或 null）：老后端（没有
     * `p_reply_to_id`）遇到不认识的参数名会报 404 / PGRST202，那时候连普通回帖都发不出去。
     * 不放键等于"没有这个能力的老后端上，这个参数从来不存在"。
     *
     * 名字不在这里发：`reply_to_author` 由后端从被引用的那一楼读出来抄一份，客户端不参与
     * ——署名是别人的，让发帖人自报等于谁都能把别人的名字挂上去。
     */
    suspend fun comment(
        postId: Long,
        body: String,
        author: String,
        replyToId: Long = 0L,
    ): Int? {
        lastError = null
        if (postId <= 0L || body.isBlank()) return null
        val proof = rpc.token()
        val payload = buildJsonObject {
            put("p_post_id", postId)
            put("p_body", body.trim())
            put("p_author", author)
            if (proof.isNotEmpty()) put("p_token", proof)
            // 见上面注释：只在真有引用时发这个键，老后端才不会被一个陌生参数绊倒。
            if (replyToId > 0L) put("p_reply_to_id", replyToId)
        }.toString()
        // 只走 CF 边缘（`POST /api/v1/post-comments`，回 `{id, comments, reply_to_id, reply_to_author}`）：
        // 不再回落 Supabase 的 `post_comment_add`（数据面 402）。业务拒绝（帖子不在了 / 锁了 / 空回帖）
        // 是 200 + `{ok:false,error}`，下面那段解析同一条都认。
        val text = edgeWrite.postJson("/api/v1/post-comments", payload, proof) ?: run {
            lastError = EDGE_UNAVAILABLE_MESSAGE
            return null
        }
        val answer = runCatching { json.parseToJsonElement(text).jsonObject }.getOrNull() ?: return null
        answer["error"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }?.let { lastError = it }
        if (answer["ok"]?.jsonPrimitive?.booleanOrNull == false) return null
        // 回帖成功：本机新行立刻在 `post_comments_visible` 里，读路径仍优先走边缘投影；
        // 作废旧缓存，下一次读真正去 D1。帖子列表的 `comments` 数也一起旧掉。
        invalidateCommentSnapshot()
        invalidatePostSnapshot()
        return answer["comments"]?.jsonPrimitive?.longOrNull?.toInt() ?: 0
    }

    /**
     * 点赞 / 取消点赞，回答 `(赞数, 我现在赞了没有)`。[like] 是 false 就是取消。
     * 认不出身份、帖子不在了返回 null。
     */
    suspend fun like(postId: Long, like: Boolean): Pair<Int, Boolean>? {
        lastError = null
        if (postId <= 0L) return null
        val proof = rpc.token()
        val payload = buildJsonObject {
            put("p_post_id", postId)
            put("p_like", like)
            if (proof.isNotEmpty()) put("p_token", proof)
        }.toString()
        // 只走 CF 边缘（`POST /api/v1/post-likes`，回 `{likes, mine_like}`）：不再回落 Supabase 的
        // `post_like`（数据面 402）。业务拒绝（帖子不在了）是 200 + `{ok:false,error}`，下面那段解析同一条都认。
        val text = edgeWrite.postJson("/api/v1/post-likes", payload, proof) ?: run {
            lastError = EDGE_UNAVAILABLE_MESSAGE
            return null
        }
        val answer = runCatching { json.parseToJsonElement(text).jsonObject }.getOrNull() ?: return null
        answer["error"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }?.let { lastError = it }
        if (answer["ok"]?.jsonPrimitive?.booleanOrNull == false) return null
        val likes = answer["likes"]?.jsonPrimitive?.longOrNull?.toInt() ?: return null
        val mineLike = answer["mine_like"]?.jsonPrimitive?.booleanOrNull == true
        // 赞数变了也不再记写窗口：`posts_visible` 的 `likes` 是「投影基线 + 本机 `post_likes` 行数」，
        // 刚点的这一票下一读就在里面（见 [list] 的注释）。
        // 后端刚给出的 `mine_like` 就是这台手机的答案：记一笔，投影那一路（没有这一格）靠它。
        MyPostVotes.markPostLiked(postId, mineLike)
        invalidatePostSnapshot()
        return likes to mineLike
    }

    /** 一个身份在主帖和每条回帖下各可留一句。楼层由服务端 id 定位。 */
    suspend fun boost(postId: Long, body: String, author: String, commentId: Long? = null): Boolean {
        lastError = null
        if (postId <= 0L || body.isBlank() || (commentId != null && commentId <= 0L)) return false
        val target = if (commentId == null) postBoosts else commentBoosts
        val viewer = viewerKey()
        val proof = rpc.token()
        val payload = buildJsonObject {
            put("p_post_id", postId.toString())
            if (commentId != null) put("p_comment_id", commentId.toString())
            put("p_body", body.trim())
            put("p_author", author)
            put("p_return_boost", true)
        }.toString()
        val text = when (val response = rpc.httpClient.edgePostChecked(target.route, payload, proof)) {
            is EdgePostResult.Ok -> response.text
            is EdgePostResult.Refused -> {
                lastError = response.error
                return false
            }
            EdgePostResult.Miss -> {
                lastError = EDGE_UNAVAILABLE_MESSAGE
                return false
            }
        }
        val answer = runCatching { json.parseToJsonElement(text).jsonObject }.getOrNull() ?: return false
        if (!answer.snapshotBool("ok")) {
            lastError = when (answer.snapshotText("reason")) {
                "already" -> if (commentId == null) "这条帖子你已经 boost 过了" else "这条回帖你已经 boost 过了"
                "too_long" -> "内容太长，请转为回复"
                "empty" -> "写一句再发"
                "no_identity" -> "认不出身份，boost 记不上"
                "no_post" -> "这条帖子不在了"
                "no_comment" -> "这条回帖不在了"
                "own_post" -> "不能给自己的帖子发 boost"
                "own_comment" -> "不能给自己的回帖发 boost"
                "locked" -> "这个帖子已锁定"
                else -> answer.snapshotText("error").ifBlank { EDGE_UNAVAILABLE_MESSAGE }
            }
            return false
        }
        if (commentId == null) MyPostVotes.markPostBoosted(postId, true, viewer)
        val created = (answer["boost"] as? JsonObject)?.let(target::decode)
        if (snapshotCacheAllowed(viewer, proof)) {
            if (created != null && created.postId == postId && created.commentId == commentId) {
                val updatedLocally = hasCompleteBoostCache(viewer) && target.added(created, viewer)
                if (!updatedLocally) {
                    discardBoostCaches(viewer)
                    refreshBoostCaches(postId, viewer)
                }
            } else if (hasCompleteBoostCache(viewer)) {
                // 旧服务端仅回 ok，按帖补读，不能自行生成可用于撤回的 id。
                target.read(postId, viewer)
            } else {
                discardBoostCaches(viewer)
                refreshBoostCaches(postId, viewer)
            }
        }
        return true
    }

    /**
     * 撤掉自己发的那条 boost（[boost] 的逆操作）。只有发的人本人能撤 —— 后端按身份码判断，
     * 认不出来就拒绝，不看署名。
     *
     * **历史（Supabase 时代）的那条也撤得掉**（0034）：投影表删不了，边缘就按主人的身份在一张
     * overlay 里记一行，`post_boosts_visible` 据此滤掉它 —— 与本机行一样立刻从详情里消失。
     * 所以再没有「历史投影，撤不了」这一支；只有后端还是老版本时才会落到 `not_found`。
     *
     * 重试撤回已不存在的气泡也算成功。不是自己发的、认不出身份则返回 false，理由写进 [lastError]。
     * 与 [boost] 同一套口径：只带 [CommunityRpc.token]，不发"我是谁"。
     */
    suspend fun deleteBoost(boost: PostBoost): Boolean = deleteBoost(boost.id, boost.postId, boost.commentId)

    /** 旧调用只持有主帖气泡 id。 */
    suspend fun deleteBoost(boostId: Long): Boolean = deleteBoost(boostId, null, null)

    private suspend fun deleteBoost(boostId: Long, postId: Long?, commentId: Long?): Boolean {
        lastError = null
        if (boostId <= 0L || (commentId != null && commentId <= 0L)) return false
        val target = if (commentId == null) postBoosts else commentBoosts
        val viewer = viewerKey()
        val proof = rpc.token()
        val payload = buildJsonObject {
            put("p_boost_id", boostId.toString())
        }.toString()
        val edgeOk = edgeWroteOwnContent(target.deleteRoute, payload, proof)
        if (edgeOk == null) {
            lastError = EDGE_UNAVAILABLE_MESSAGE
            return false
        }
        if (edgeOk && snapshotCacheAllowed(viewer, proof)) {
            val parentId = target.findPostId(boostId, postId, viewer)
            if (commentId == null && parentId != null) MyPostVotes.markPostBoosted(parentId, false, viewer)
            if (hasCompleteBoostCache(viewer)) {
                val removal = target.removed(boostId, parentId, viewer)
                if (!removal.cacheUpdated) {
                    discardBoostCaches(viewer)
                    removal.postId?.let { refreshBoostCaches(it, viewer) }
                }
            } else {
                discardBoostCaches(viewer)
                parentId?.let { refreshBoostCaches(it, viewer) }
            }
        }
        return edgeOk
    }

    /**
     * 删一帖：只有作者本人能删（后端按身份码判断，认不出来就拒绝）。成功 true，其余 false，
     * 理由在 [lastError]。
     */
    suspend fun delete(id: Long): Boolean {
        lastError = null
        if (id <= 0L) return false
        val proof = rpc.token()
        val payload = buildJsonObject {
            put("p_id", id)
            if (proof.isNotEmpty()) put("p_token", proof)
        }.toString()
        // 只走 CF 边缘（`POST /api/v1/post-deletes`，回 `{ok:true}`）。越权是 403 + 一句话：
        // [edgeWroteOwnContent] 已经把那句写进 [lastError] 并落定。不再回落 Supabase 的 `post_delete`。
        val edgeOk = edgeWroteOwnContent("/api/v1/post-deletes", payload, proof)
        if (edgeOk == null) {
            lastError = EDGE_UNAVAILABLE_MESSAGE
            return false
        }
        // 删掉的那条立刻从 `posts_visible` 消失（本机行硬删 + 投影行有墓碑），写后作废旧缓存。
        if (edgeOk) {
            invalidatePostSnapshot()
            postBoosts.discardAll()
            commentBoosts.discardAll()
        }
        return edgeOk
    }

    /**
     * 删一条回帖：只有作者本人能删（后端按身份码判断）。成功 true，其余 false，理由在 [lastError]。
     */
    suspend fun deleteComment(id: Long): Boolean {
        lastError = null
        if (id <= 0L) return false
        val proof = rpc.token()
        val payload = buildJsonObject {
            put("p_id", id)
            if (proof.isNotEmpty()) put("p_token", proof)
        }.toString()
        // 只走 CF 边缘（`POST /api/v1/post-comment-deletes`），与 [delete] 同一套：403 只报、不回落 Supabase。
        val edgeOk = edgeWroteOwnContent("/api/v1/post-comment-deletes", payload, proof)
        if (edgeOk == null) {
            lastError = EDGE_UNAVAILABLE_MESSAGE
            return false
        }
        // 删掉的这一楼立刻从 `post_comments_visible` 消失；作废回帖与帖子计数缓存。
        if (edgeOk) {
            invalidateCommentSnapshot()
            invalidatePostSnapshot()
            commentBoosts.discardComment(id, viewerKey())
        }
        return edgeOk
    }

    /**
     * 改一帖：只有作者本人能改，成功 true，其余 false，理由在 [lastError]。
     *
     * 与 [add] 的差别：署名可以改（[author] 会写回 `author` 列），但**身份码不动** ——
     * 帖子还是那个人写的。分类与标签同样原样发上去，归整由 `post_update` 做，规则和
     * `post_add` 一致（trim、每个 20 字、去重、最多 5 个）。
     *
     * 锁住的帖子后端会拒绝（`locked`），理由会回到 [lastError]，页面照实显示。
     */
    suspend fun update(
        id: Long,
        title: String,
        body: String,
        author: String,
        category: String = "",
        tags: List<String> = emptyList(),
    ): Boolean {
        lastError = null
        if (id <= 0L) return false
        // 标题空就在这里说清，别让它退到调用方的"检查一下网络"——那是另一件事。
        if (title.isBlank()) {
            lastError = "标题不能空"
            return false
        }
        val proof = rpc.token()
        val payload = buildJsonObject {
            put("p_id", id)
            put("p_title", title.trim())
            put("p_body", body)
            put("p_author", author)
            put("p_category", category.trim())
            putJsonArray("p_tags") { tags.forEach { tag -> add(JsonPrimitive(tag)) } }
            if (proof.isNotEmpty()) put("p_token", proof)
        }.toString()
        // 只走 CF 边缘（`POST /api/v1/posts` **带 `p_id`** 就是改帖，回 `{ok:true,id}`）：同一个路径、
        // 同一组字段。越权 403 = `只有作者本人能改`，只报、不回落 Supabase 的 `post_update`（见
        // [edgeWroteOwnContent]）；锁住的帖是 200 + `{ok:false,error:"这条帖子已经锁了，改不了"}`。
        val edgeOk = edgeWroteOwnContent("/api/v1/posts", payload, proof)
        if (edgeOk == null) {
            lastError = EDGE_UNAVAILABLE_MESSAGE
            return false
        }
        // 改过的标题/正文立刻反映在 `posts_visible` 里（本机行 UPDATE / 投影行走覆盖表）。
        if (edgeOk) invalidatePostSnapshot()
        return edgeOk
    }

    // ---------------------------------------------------------------- 快照解析

    /**
     * 一行 `posts` 投影 → [CommunityPost]。
     *
     * 投影（`edge/src/snapshot-read.js` 的 `ROUTES.posts`）带的是
     * `id,title,body,excerpt,author,author_id,pinned,locked,category,tags,created_at,updated_at,
     * comments,likes`，逐格核对过。落不进模型的三格**不编造**：
     *
     *  - `mine_like` / `mine`：投影里没有，也推不出来 —— 它答的是「这台手机赞过什么 / 这条是不是
     *    我发的」，只有后端按 token 才算。这里留 `false`（= 投影本来的样子）；「我赞过没」由
     *    [MyPostVotes] 记着，[withMyVotes] 在读出去那一层叠上去。**不在这里叠**：解码结果整份落进
     *    [ScreenCache]，把观察者状态写进缓存，换号之后就会读成上一个人的。
     *  - `category_color`：投影里没有，`posts_list` 也不发；空串 → 页面按分类名哈希取兜底色。
     *
     * `tags` 边缘已经 `JSON.parse(tags_json)` 成真数组；形状不对就退回空表。
     * 没有 id 的行既不能按 id 合并也不能翻页，直接跳过；`items: []` 是合法的空页，返回空列表
     * （200 成功空结果，区别于解析失败）。
     */
    private fun decodePostSnapshotPage(text: String): List<CommunityPost>? = runCatching {
        val items = snapshotItems(text) ?: return@runCatching null
        val rows = items.mapNotNull { row ->
            val id = row.snapshotLong("id")
            if (id <= 0L) return@mapNotNull null
            val mineLikeElement = row["mine_like"]
            val serverMineLike = (mineLikeElement as? JsonPrimitive)?.booleanOrNull
            CommunityPost(
                id = id,
                title = row.snapshotText("title"),
                excerpt = row.snapshotText("excerpt"),
                body = row.snapshotText("body"),
                author = row.snapshotText("author"),
                authorId = row.snapshotText("author_id"),
                createdAt = row.snapshotText("created_at"),
                pinned = row.snapshotBool("pinned"),
                locked = row.snapshotBool("locked"),
                comments = row.snapshotInt("comments"),
                likes = row.snapshotInt("likes"),
                mineLike = serverMineLike == true,
                mineLikeKnown = serverMineLike != null,
                mine = false,
                category = row.snapshotText("category"),
                categoryColor = "",
                tags = (row["tags"] as? JsonArray)
                    ?.mapNotNull { element -> (element as? JsonPrimitive)?.contentOrNull }
                    ?.filter { it.isNotBlank() }
                    .orEmpty(),
            )
        }
        if (items.isEmpty()) emptyList() else rows.ifEmpty { null }
    }.getOrNull()

    /**
     * 一行 `post_comments` 投影 → [PostComment]。
     *
     * 投影带 `id,post_id,body,author,author_id,reply_to_id,reply_to_author,created_at`，与 `post_get`
     * 回答里的那几格一一对得上（多一格 `post_id`，见 [PostComment.postId]）；`reply_to_id` 是
     * 「字符串或 null」，`snapshotLong` 把 null 落成 0L，与后端那条路的 `longOrNull` 一致。
     */
    private fun decodePostCommentSnapshotPage(text: String): List<PostComment>? = runCatching {
        val items = snapshotItems(text) ?: return@runCatching null
        val rows = items.mapNotNull { row ->
            val id = row.snapshotLong("id")
            if (id <= 0L) return@mapNotNull null
            PostComment(
                id = id,
                postId = row.snapshotLong("post_id"),
                body = row.snapshotText("body"),
                author = row.snapshotText("author"),
                authorId = row.snapshotText("author_id"),
                createdAt = row.snapshotText("created_at"),
                replyToId = row.snapshotLong("reply_to_id"),
                replyToAuthor = row.snapshotText("reply_to_author"),
            )
        }
        if (items.isEmpty()) emptyList() else rows.ifEmpty { null }
    }.getOrNull()
}

/**
 * 一条帖子的回帖最多画几条：与 `post_get` 的 SQL 里那句 `limit 200` 是同一个数。
 *
 * 快照是整表发的，不自己截就会把后端特意收住的 200 条上限绕过——线程长到几千楼时，详情页会一次
 * 画几千行，而那 200 条是后端定下的口径。
 */
private const val POST_COMMENT_PAGE_LIMIT = 200

/**
 * 身份 id 的形状：十进制、首字符不为 0、最多 20 位。
 *
 * 与边缘的 `?author=` / `?owner=` 校验逐字同形（`snapshot-read.js` 里那条 `^[1-9][0-9]{0,19}$`）：
 * 客户端先按同一条尺子挡一下，认不出的形状就不发那一趟注定 400 的请求。
 */
private val DECIMAL_ID = Regex("^[1-9][0-9]{0,19}$")

/**
 * 一次「按游标取一页帖子投影」最多等这么久（`GET /api/v1/posts`）。
 *
 * 与 `PublicSnapshotAdapter` 里的单页超时同值（6 秒），但**另立一份**：那个是文件私有常量，而这一条
 * 只在详情页与翻页时各打一次请求。帖子域不再回落 Supabase：等不到/非 2xx 就当这一趟没拿到。
 */
private const val POST_SNAPSHOT_PAGE_TIMEOUT_MS = 6_000L

/** 边缘写请求没拿到 2xx 时给用户的理由（帖子域不再回落 Supabase）。 */
private const val EDGE_UNAVAILABLE_MESSAGE = "社区服务暂时没响应，稍后再试"
