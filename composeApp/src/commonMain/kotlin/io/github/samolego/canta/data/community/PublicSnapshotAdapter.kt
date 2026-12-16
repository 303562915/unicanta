package io.github.samolego.canta.data.community

import io.ktor.client.HttpClient
import io.ktor.client.request.get
import io.ktor.client.request.parameter
import io.ktor.client.statement.bodyAsText
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject

/**
 * [PublicSnapshotAdapter.refreshResult] 的结果。
 *
 * [Success] 是整轮读取成功，[Success.rows] 允许为空列表（服务端 200 + 合法空页 = 真的没有数据）；
 * [Unavailable] 才是这一轮没答上来（开关关着 / 非 200 / 超时 / 太旧 / 解析失败 / 并发刷新没抢到锁），
 * 调用方只有在这种情况下才该继续走后面的回落路径。
 */
sealed interface SnapshotRefreshResult<out T> {
    data class Success<T>(val rows: List<T>) : SnapshotRefreshResult<T>
    data object Unavailable : SnapshotRefreshResult<Nothing>
}

/**
 * Cache-first reader for public CF Pages projection endpoints.
 *
 * Each domain has its own opt-in. [readCache] hands back the last persisted page so a screen can paint
 * immediately; [refresh] walks every cursor page and only then hands the merged list to [writeCache].
 * Any failure returns null, so the caller keeps the snapshot it already had instead of drawing an empty list.
 * 需要区分「成功空列表」与「读取失败」时用 [refreshResult]。
 *
 * Cache access is injected rather than reached through a reified helper: this class is generic, and
 * `ScreenCache.get`/`put` are reified, so only the concrete call site can bind them.
 */
class PublicSnapshotAdapter<T>(
    private val client: HttpClient,
    private val baseUrl: String,
    private val route: String,
    private val enabled: () -> Boolean,
    private val readCache: () -> List<T>?,
    private val writeCache: (List<T>) -> Unit,
    private val decodePage: (String) -> List<T>?,
    private val combine: (List<T>, List<T>) -> List<T>,
    /**
     * Refuse a projection older than this. 服务端把「这份快照有多旧」放在 `X-Snapshot-Age-Seconds`
     * 里，用它的时钟算，客户端不解析时间戳。
     *
     * 为什么需要：D1 里那份是从管理 SQL 导进去的静态快照，还没有增量同步。别人刚提交的方案
     * 只有等下一次导入才出现，所以「多久没更新」必须能被读到——超过这个预算就当这次没读到，
     * 让调用方退回真正的数据源，而不是一直喂一份越来越旧的列表。
     */
    private val maxAgeSeconds: Long = DEFAULT_MAX_AGE_SECONDS,
    /**
     * 整次 [refresh] 的总时间预算，**包含**所有分页与最后的 [writeCache]。
     *
     * 为什么需要：`refresh()` 是串行分页，方案 450 行 / limit 100 = 5 页，每页各有一次单页超时。
     * 网络差的时候 5 × 单页超时才是真实最坏耗时（旧值 12 s × 5 = 60 s），而方案首屏是**同步等**
     * 这次刷新的——一个人等 60 秒等于这次刷新把首屏拖垮。所以除了单页超时，还要有一道总闸：
     * 超预算就当这次没读到（返回 null），调用方保留本机旧快照，继续走它后面的真源。
     */
    private val totalBudgetMs: Long = DEFAULT_TOTAL_BUDGET_MS,
) {
    private val json = Json { ignoreUnknownKeys = true }

    /**
     * 同一个实例同时只允许一次 [refresh] 在跑。
     *
     * 为什么需要：一屏上好几个 `LaunchedEffect` 会同时触发刷新，它们会各自走完 5 页、再分别
     * `writeCache`，后写的覆盖先写的（同一份 `ScreenCache`）。这里用 `tryLock` 而不是 `withLock`：
     * **后到的调用直接放弃，不排队**——它要的答案正在被前一个调用拿，让它再等一轮总预算毫无意义，
     * 它自己往下走（GitHub 快照 → `plans_for`）反而更快。非阻塞锁，不占线程。
     */
    private val refreshLock = Mutex()

    fun cached(): List<T>? = readCache()

    /**
     * 把这份投影的每一页读回来，合并进 [writeCache]。
     *
     * [extraParams] 是**这一次刷新**额外要带的查询参数（例：方案域的 `owner=10003`，见
     * `PlanRepository.plansByOwner`）。之所以是参数而不是构造参数：同一份投影既有人读全量、也有人读
     * 一条过滤过的，实例还是那一个（锁、缓存、超时都不必各来一份）。服务端对每一条路由有各自的参数
     * 白名单，认不出来的键会答 `400`，这里就照「这次没读到」处理。
     *
     * 兼容旧调用方：成功返回列表（可能为空），失败返回 null；
     * 需要把「成功空列表」与「失败」分开时用 [refreshResult]。
     */
    suspend fun refresh(limit: Int = 100, extraParams: Map<String, String> = emptyMap()): List<T>? =
        when (val result = refreshResult(limit, extraParams)) {
            is SnapshotRefreshResult.Success -> result.rows
            SnapshotRefreshResult.Unavailable -> null
        }

    /**
     * 与 [refresh] 走同一条读取/翻页/落缓存逻辑，只是把结果显式分成
     * [SnapshotRefreshResult.Success]（整轮成功，行数可能为 0）与 [SnapshotRefreshResult.Unavailable]。
     */
    suspend fun refreshResult(
        limit: Int = 100,
        extraParams: Map<String, String> = emptyMap(),
    ): SnapshotRefreshResult<T> {
        if (!enabled()) return SnapshotRefreshResult.Unavailable
        val base = baseUrl.trim().trimEnd('/')
        if (base.isEmpty() || limit !in 1..100) return SnapshotRefreshResult.Unavailable

        // 抢不到就是「这一轮已经有别人在读了」：当成没读到，不排队、不覆盖缓存。
        if (!refreshLock.tryLock()) return SnapshotRefreshResult.Unavailable
        // `try` 整体要当返回值：块体函数的末尾没有别的 return，写成 `try { return … }` 会被判
        // 「Missing return statement」（2026-12-15 上过 master 一次）。
        return try {
            val rows = withTimeoutOrNull(totalBudgetMs) { fetchAll(base, limit, extraParams) }
            if (rows == null) SnapshotRefreshResult.Unavailable else SnapshotRefreshResult.Success(rows)
        } catch (e: CancellationException) {
            // 调用方取消（离开屏幕 / 换机型）必须照原样抛出去，不能当成「读失败」。
            throw e
        } catch (_: Exception) {
            SnapshotRefreshResult.Unavailable
        } finally {
            refreshLock.unlock()
        }
    }

    /** 走完所有游标页并落缓存；null 表示这一轮什么都没读到，调用方保留手上那份。非 null 可以是空列表。 */
    private suspend fun fetchAll(base: String, limit: Int, extraParams: Map<String, String> = emptyMap()): List<T>? {
        var before: String? = null
        val collected = mutableListOf<T>()
        var pageCount = 0
        while (true) {
            var ageSeconds: Long? = null
            val text = withTimeoutOrNull(PAGE_TIMEOUT_MS) {
                val response = client.get("$base$route") {
                    parameter("limit", limit)
                    if (before != null) parameter("before", before)
                    // 每一页都带：翻页只挪 `before`，过滤条件不能丢，否则第二页会把整表都倒出来。
                    extraParams.forEach { (name, value) -> parameter(name, value) }
                }
                if (response.status.value != 200) {
                    null
                } else {
                    ageSeconds = response.headers[AGE_HEADER]?.toLongOrNull()
                    response.bodyAsText()
                }
            } ?: return null

            // 太旧 = 这次不算读到：既不用它，也不覆盖本机那份（本机那份可能同样是旧的，
            // 但覆盖只会让它更旧，没有任何好处）。
            val age = ageSeconds
            if (age != null && age > maxAgeSeconds) return null

            val root = json.parseToJsonElement(text).jsonObject
            val page = decodePage(text) ?: return null
            collected += page
            val cursor = root["nextBefore"]?.let { (it as? JsonPrimitive)?.contentOrNull }
            if (cursor.isNullOrEmpty()) break
            // A repeating cursor means the server is not advancing: keep the last known-good snapshot.
            if (cursor == before) return null
            before = cursor
            pageCount += 1
            if (pageCount > MAX_PAGES) return null
        }

        // 只有整轮都读到了才落缓存：让半份列表盖掉本机那份，比留着旧的更糟。
        val full = combine(cached().orEmpty(), collected)
        writeCache(full)
        return full
    }

    private companion object {
        /**
         * 单页超时。旧值 12 s 是「一次刷新最坏 5 页 × 12 s = 60 s」的来源，而首屏是同步等它的。
         * 6 s 对一次 D1 查询 + 一页 JSON 已经宽松；真正慢到 6 s 还没回声的，多等那 6 s 也拿不到。
         * 总闸由 [totalBudgetMs] 兜着，单页超时只是让「某一页卡死」不至于把总预算一次吃光。
         */
        const val PAGE_TIMEOUT_MS = 6_000L

        /** 默认总预算 20 s：够走完 5 页正常分页，又不到「首屏被拖住」的程度。 */
        const val DEFAULT_TOTAL_BUDGET_MS = 20_000L

        const val MAX_PAGES = 1000

        /** 服务端算好的「这份快照多旧」，单位秒。 */
        const val AGE_HEADER = "X-Snapshot-Age-Seconds"

        /** 12 小时：比一次正常导入的间隔宽松，又不至于把一份过夜未更新的列表当成现况。 */
        const val DEFAULT_MAX_AGE_SECONDS = 12L * 60L * 60L
    }
}

internal fun snapshotItems(text: String): List<JsonObject>? = runCatching {
    Json.parseToJsonElement(text).jsonObject["items"]?.jsonArray?.map { it.jsonObject }
}.getOrNull()

internal fun JsonObject.snapshotText(key: String): String =
    (this[key] as? JsonPrimitive)?.contentOrNull.orEmpty()

internal fun JsonObject.snapshotLong(key: String): Long =
    (this[key] as? JsonPrimitive)?.contentOrNull?.toLongOrNull() ?: 0L

internal fun JsonObject.snapshotInt(key: String): Int = snapshotLong(key).toInt()

internal fun JsonObject.snapshotDouble(key: String): Double =
    (this[key] as? JsonPrimitive)?.contentOrNull?.toDoubleOrNull() ?: 0.0

internal fun JsonObject.snapshotBool(key: String): Boolean =
    (this[key] as? JsonPrimitive)?.contentOrNull?.toBooleanStrictOrNull() ?: false

/** Id-keyed merge keeps stable UI objects while accepting newer versions of the same row. */
internal fun <T> mergeById(existing: List<T>, incoming: List<T>, idOf: (T) -> String): List<T> {
    val byId = LinkedHashMap<String, T>()
    existing.forEach { byId[idOf(it)] = it }
    incoming.forEach { byId[idOf(it)] = it }
    return byId.values.toList()
}
