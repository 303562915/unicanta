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
 * Cache-first reader for public CF Pages projection endpoints.
 *
 * Each domain has its own opt-in. [readCache] hands back the last persisted page so a screen can paint
 * immediately; [refresh] walks every cursor page and only then hands the merged list to [writeCache].
 * Any failure returns null, so the caller keeps the snapshot it already had instead of drawing an empty list.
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
) {
    private val json = Json { ignoreUnknownKeys = true }

    fun cached(): List<T>? = readCache()

    suspend fun refresh(limit: Int = 100): List<T>? {
        if (!enabled()) return null
        val base = baseUrl.trim().trimEnd('/')
        if (base.isEmpty() || limit !in 1..100) return null

        return try {
            var before: String? = null
            val collected = mutableListOf<T>()
            var pageCount = 0
            while (true) {
                var ageSeconds: Long? = null
                val text = withTimeoutOrNull(PAGE_TIMEOUT_MS) {
                    val response = client.get("$base$route") {
                        parameter("limit", limit)
                        if (before != null) parameter("before", before)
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

            val full = combine(cached().orEmpty(), collected)
            writeCache(full)
            full
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
    }

    private companion object {
        const val PAGE_TIMEOUT_MS = 12_000L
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
