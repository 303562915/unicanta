package io.github.samolego.canta.data.community

import io.github.samolego.canta.data.cache.ScreenCache
import io.github.samolego.canta.util.DeviceIdentity
import io.ktor.client.HttpClient
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.parameter
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpHeaders
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject

/** 当前进程记住的查看者键：有身份号用号，否则退回本机 token；还没读到身份时为 null。 */
internal fun rememberedViewerKey(): String =
    DeviceIdentity.remembered()?.let { identity -> identity.owner.ifEmpty { identity.token }.trim() }.orEmpty()

/** 快照落盘键的查看者段：匿名（空串）单独一格，其余带 `v:` 前缀，避免与 anon 撞键。 */
internal fun snapshotCacheViewerSegment(viewer: String): String {
    val trimmed = viewer.trim()
    return if (trimmed.isEmpty()) "anon" else "v:$trimmed"
}

/** 带 token 却不知道 viewer 时不缓存：响应可能已按该 token 算好了个人票态。 */
internal fun snapshotCacheAllowed(viewer: String, token: String): Boolean =
    !(viewer.isBlank() && token.isNotBlank())

/** 在快照落盘基础键后追加查看者段；用 NUL 分隔，任何 target / 身份字符都不会撞出前缀。 */
internal fun snapshotCacheKeyForSegment(base: String, segment: String): String = "$base\u0000$segment"

/** 某份按 viewer 分格的快照的基础键前缀，用于写成功后一次清掉所有查看者变体。 */
internal fun snapshotCachePrefix(base: String): String = "$base\u0000"

/** 写成功后作废一份快照：旧的无查看者基础键与所有 viewer/anon 变体一起清掉。 */
internal fun invalidateSnapshotCache(base: String) {
    ScreenCache.remove(base)
    ScreenCache.removeWithPrefix(snapshotCachePrefix(base))
}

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
 * 和 [SnapshotRefreshResult] 一样，但把「另一个刷新正在进行、这次没抢到锁」单独记为 [Busy]，
 * 让调用方只对真正的读失败做退避，避免把并发刷新误判成 CF 故障。
 */
sealed interface SnapshotRefreshDetailed<out T> {
    data class Success<T>(val rows: List<T>) : SnapshotRefreshDetailed<T>
    data object Busy : SnapshotRefreshDetailed<Nothing>
    data object Unavailable : SnapshotRefreshDetailed<Nothing>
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
    /** 传入本次的查看者段（`anon` / `v:<id>`）；调用方据此拼 viewer 隔离的 ScreenCache 键。 */
    private val readCache: (String) -> List<T>?,
    private val writeCache: (String, List<T>) -> Unit,
    private val decodePage: (String) -> List<T>?,
    private val combine: (List<T>, List<T>) -> List<T>,
    /** 本次边缘读的凭据；默认空 = 匿名读，不改变旧路由的行为。 */
    private val token: suspend () -> String = { "" },
    /** 当前查看者（身份号或本机 token）；token 非空而查看者为空时不读写任何落盘缓存。 */
    private val viewer: () -> String = { "" },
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

    /**
     * 读当前查看者的那份缓存；带 token 却认不出查看者时不读（返回 null），
     * 不把另一份可能按别人算出来的 `my_vote` / `mine` 当成自己的。
     */
    suspend fun cached(viewerOverride: String? = null): List<T>? {
        val proof = tokenOrEmpty()
        val segment = segmentFor(viewerOverride, proof) ?: return null
        return readCache(segment)
    }

    /** 取凭据并吞掉普通失败；取消仍向上传播，避免过期页面的请求回写状态。 */
    private suspend fun tokenOrEmpty(): String = try {
        token().trim()
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        ""
    }

    /** 本次缓存的查看者段；null = 有 token 但查看者未知，响应可用但不读不写缓存。 */
    private fun segmentFor(viewerOverride: String?, proof: String): String? {
        val who = (viewerOverride ?: viewer()).trim()
        if (!snapshotCacheAllowed(who, proof)) return null
        return snapshotCacheViewerSegment(who)
    }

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
    suspend fun refresh(
        limit: Int = 100,
        extraParams: Map<String, String> = emptyMap(),
        viewerOverride: String? = null,
    ): List<T>? =
        when (val result = refreshResult(limit, extraParams, viewerOverride)) {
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
        viewerOverride: String? = null,
    ): SnapshotRefreshResult<T> =
        when (val result = refreshDetailed(limit, extraParams, viewerOverride)) {
            is SnapshotRefreshDetailed.Success -> SnapshotRefreshResult.Success(result.rows)
            SnapshotRefreshDetailed.Busy, SnapshotRefreshDetailed.Unavailable ->
                SnapshotRefreshResult.Unavailable
        }

    /**
     * 只返回这次请求的数据，不读取、合并或写入落盘缓存，适用于按 ID 或 owner 定向查询。
     *
     * 取凭据、等锁与所有分页共享 [totalBudgetMs]；普通 [refreshDetailed] 的 Busy 语义不变。
     * [viewerOverride] 仅为兼容现有调用保留，定向读取不依赖查看者缓存。
     */
    suspend fun refreshSelected(
        limit: Int = 100,
        extraParams: Map<String, String> = emptyMap(),
        viewerOverride: String? = null,
    ): List<T>? {
        if (!enabled()) return null
        val base = baseUrl.trim().trimEnd('/')
        if (base.isEmpty() || limit !in 1..100) return null

        return try {
            withTimeoutOrNull(totalBudgetMs) {
                val proof = tokenOrEmpty()
                refreshLock.lock()
                try {
                    fetchAll(
                        base = base,
                        limit = limit,
                        extraParams = extraParams,
                        proof = proof,
                        segment = null,
                        mergeWithCache = false,
                    )
                } finally {
                    refreshLock.unlock()
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
    }

    /** 与 [refreshResult] 同一条读取流程，但保留「并发占用」与「真实失败」的差别。 */
    suspend fun refreshDetailed(
        limit: Int = 100,
        extraParams: Map<String, String> = emptyMap(),
        viewerOverride: String? = null,
        mergeWithCache: Boolean = true,
    ): SnapshotRefreshDetailed<T> {
        if (!enabled()) return SnapshotRefreshDetailed.Unavailable
        val base = baseUrl.trim().trimEnd('/')
        if (base.isEmpty() || limit !in 1..100) return SnapshotRefreshDetailed.Unavailable

        // 凭据与查看者每轮取一次：同一个 refresh 的所有分页都按同一个身份读、写同一格缓存。
        val proof = tokenOrEmpty()
        val segment = segmentFor(viewerOverride, proof)

        // 抢不到就是「这一轮已经有别人在读了」：单独报 Busy，不当成网络失败。
        if (!refreshLock.tryLock()) return SnapshotRefreshDetailed.Busy
        // `try` 整体要当返回值：块体函数的末尾没有别的 return，写成 `try { return … }` 会被判
        // 「Missing return statement」（2026-12-15 上过 master 一次）。
        return try {
            val rows = withTimeoutOrNull(totalBudgetMs) {
                fetchAll(base, limit, extraParams, proof, segment, mergeWithCache)
            }
            if (rows == null) SnapshotRefreshDetailed.Unavailable else SnapshotRefreshDetailed.Success(rows)
        } catch (e: CancellationException) {
            // 调用方取消（离开屏幕 / 换机型）必须照原样抛出去，不能当成「读失败」。
            throw e
        } catch (_: Exception) {
            SnapshotRefreshDetailed.Unavailable
        } finally {
            refreshLock.unlock()
        }
    }

    /** 走完所有游标页并落缓存；null 表示这一轮什么都没读到，调用方保留手上那份。非 null 可以是空列表。 */
    private suspend fun fetchAll(
        base: String,
        limit: Int,
        extraParams: Map<String, String> = emptyMap(),
        proof: String = "",
        segment: String? = null,
        mergeWithCache: Boolean = true,
    ): List<T>? {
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
                    // token 为空就不带，匿名读保持旧形状；边缘只有认出 token 才会回个人票态。
                    if (proof.isNotEmpty()) {
                        header(HttpHeaders.Authorization, "Bearer $proof")
                        header("X-Canta-Token", proof)
                    }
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
        // 没有可用的查看者格（带 token 但 viewer 未知）时既不读旧缓存也不写缓存，
        // 响应仍照常交回调用方，只是不留下可能被下一个号读到的个性化数据。
        if (!mergeWithCache) return collected
        val existing = if (segment != null) readCache(segment).orEmpty() else emptyList()
        val full = combine(existing, collected)
        if (segment != null) writeCache(segment, full)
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
