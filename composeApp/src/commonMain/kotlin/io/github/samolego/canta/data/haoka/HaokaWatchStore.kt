package io.github.samolego.canta.data.haoka

import io.github.samolego.canta.data.AppBlobStorage
import io.github.samolego.canta.data.community.EDGE_API_BASE_URL
import io.github.samolego.canta.util.currentTimeMillis
import io.ktor.client.HttpClient
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.parameter
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.isSuccess
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray

const val HAOKA_WATCH_MOBILE = "mobile"
const val HAOKA_WATCH_BROADBAND = "broadband"
private const val UPDATES_CACHE_FRESH_MS = 10 * 60_000L

@Serializable
data class HaokaWatchSubscription(
    val email: String = "",
    val emailNotify: Boolean = true,
    val categories: List<String> = emptyList(),
    val productIds: List<String> = emptyList(),
)

@Serializable
data class HaokaUpdateEvent(
    val id: Long = 0L,
    val category: String = "",
    val kind: String = "",
    val productId: String = "",
    val name: String = "",
    val createdAt: String = "",
)

@Serializable
data class HaokaRecentProduct(
    val id: String = "",
    val name: String = "",
    val category: String = "",
    val createdAt: String = "",
)

@Serializable
data class HaokaUpdates(
    val events: List<HaokaUpdateEvent> = emptyList(),
    val recentNew: List<HaokaRecentProduct> = emptyList(),
    val recentUpdatedAt: String = "",
    val checkedAt: String = "",
)

@Serializable
private data class HaokaUpdatesCache(
    val savedAt: Long,
    val updates: HaokaUpdates,
)

/** Account-owned category reminders, with the same local fallback pattern as the other favorites. */
class HaokaWatchStore(
    private val client: HttpClient,
    private val storage: AppBlobStorage? = null,
    private val updatesStorage: AppBlobStorage? = null,
    private val baseUrl: String = EDGE_API_BASE_URL,
    private val identityToken: suspend () -> String = { "" },
) {
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    /** 最近一次保存失败的服务端错误码（例如 email_not_bound）；成功或未连上时清空。 */
    var lastError: String? = null
        private set

    fun local(): HaokaWatchSubscription = runCatching {
        storage?.read()?.decodeToString()?.let {
            json.decodeFromString(HaokaWatchSubscription.serializer(), it)
        }
    }.getOrNull() ?: HaokaWatchSubscription()

    private suspend fun saveLocal(value: HaokaWatchSubscription) {
        runCatching {
            storage?.write(json.encodeToString(HaokaWatchSubscription.serializer(), value).encodeToByteArray())
        }
    }

    private suspend fun token(): String = runCatching { identityToken() }.getOrDefault("").trim()

    /** null means offline / not authenticated / endpoint unavailable; local preference remains. */
    suspend fun load(): HaokaWatchSubscription? {
        val proof = token()
        if (proof.isBlank()) return null
        return runCatching {
            withTimeoutOrNull(20_000L) {
                val response = client.get("${baseUrl.trimEnd('/')}/api/v1/haoka-watches") {
                    header(HttpHeaders.Authorization, "Bearer $proof")
                }
                if (!response.status.isSuccess()) return@withTimeoutOrNull null
                val sub = Json.parseToJsonElement(response.bodyAsText()).jsonObject["subscription"]?.jsonObject
                    ?: return@withTimeoutOrNull null
                val categories = sub["categories"]?.jsonArray?.mapNotNull { it.jsonPrimitive.contentOrNull }.orEmpty()
                val productIds = sub["productIds"]?.jsonArray?.mapNotNull { it.jsonPrimitive.contentOrNull }.orEmpty()
                HaokaWatchSubscription(
                    email = sub["email"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                    emailNotify = sub["emailNotify"]?.jsonPrimitive?.booleanOrNull ?: local().emailNotify,
                    categories = categories.filter { it == HAOKA_WATCH_MOBILE || it == HAOKA_WATCH_BROADBAND }.distinct(),
                    productIds = productIds.filter { it.isNotBlank() }.distinct(),
                )
            }
        }.getOrNull()?.let {
            saveLocal(it)
            it
        }
    }

    suspend fun save(value: HaokaWatchSubscription): Boolean {
        lastError = null
        val proof = token()
        if (proof.isBlank()) return false
        val body = buildJsonObject {
            put("emailNotify", value.emailNotify)
            putJsonArray("categories") {
                value.categories.filter { it == HAOKA_WATCH_MOBILE || it == HAOKA_WATCH_BROADBAND }
                    .distinct().forEach { add(JsonPrimitive(it)) }
            }
            putJsonArray("productIds") {
                value.productIds.distinct().forEach { add(JsonPrimitive(it)) }
            }
        }.toString()
        return runCatching {
            withTimeoutOrNull(20_000L) {
                val response = client.post("${baseUrl.trimEnd('/')}/api/v1/haoka-watches") {
                    header(HttpHeaders.Authorization, "Bearer $proof")
                    header(HttpHeaders.ContentType, ContentType.Application.Json.toString())
                    setBody(body)
                }
                if (response.status.isSuccess()) {
                    lastError = null
                    response.bodyAsText().let { raw ->
                        val sub = Json.parseToJsonElement(raw).jsonObject["subscription"]?.jsonObject
                        if (sub != null) {
                            saveLocal(
                                HaokaWatchSubscription(
                                    email = sub["email"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                                    emailNotify = sub["emailNotify"]?.jsonPrimitive?.booleanOrNull ?: value.emailNotify,
                                    categories = sub["categories"]?.jsonArray
                                        ?.mapNotNull { it.jsonPrimitive.contentOrNull }.orEmpty(),
                                    productIds = sub["productIds"]?.jsonArray
                                        ?.mapNotNull { it.jsonPrimitive.contentOrNull }.orEmpty(),
                                ),
                            )
                        }
                    }
                    true
                } else {
                    lastError = runCatching {
                        Json.parseToJsonElement(response.bodyAsText()).jsonObject["error"]
                            ?.jsonPrimitive?.contentOrNull
                    }.getOrNull()
                    null
                }
            }
        }.getOrNull() ?: false
    }

    private fun readUpdatesCache(): HaokaUpdatesCache? = runCatching {
        updatesStorage?.read()?.decodeToString()?.let {
            json.decodeFromString(HaokaUpdatesCache.serializer(), it)
        }
    }.getOrNull()

    private suspend fun saveUpdatesCache(updates: HaokaUpdates) {
        try {
            updatesStorage?.write(
                json.encodeToString(HaokaUpdatesCache.serializer(), HaokaUpdatesCache(currentTimeMillis(), updates))
                    .encodeToByteArray(),
            )
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // Cache is optional; network result still returns normally.
        }
    }

    /** Recent private-catalog shelf changes; null means offline or endpoint unavailable. */
    suspend fun loadUpdates(limit: Int = 100, forceRefresh: Boolean = false): HaokaUpdates? {
        // 主动刷新失败由页面保留内存中的结果；磁盘写入失败时，旧缓存可能比它更早。
        val cached = if (forceRefresh) null else readUpdatesCache()
        if (cached != null && currentTimeMillis() - cached.savedAt in 0..UPDATES_CACHE_FRESH_MS) {
            return cached.updates
        }
        val fresh = runCatching {
            withTimeoutOrNull(20_000L) {
                val response = client.get("${baseUrl.trimEnd('/')}/api/v1/haoka-updates") {
                    parameter("limit", limit.coerceIn(1, 100))
                }
                if (!response.status.isSuccess()) return@withTimeoutOrNull null
                val root = Json.parseToJsonElement(response.bodyAsText()).jsonObject
                val events = root["updates"]?.jsonArray?.mapNotNull { element ->
                    val item = element as? kotlinx.serialization.json.JsonObject ?: return@mapNotNull null
                    HaokaUpdateEvent(
                        id = item["id"]?.jsonPrimitive?.contentOrNull?.toLongOrNull() ?: 0L,
                        category = item["category"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                        kind = item["kind"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                        productId = item["productId"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                        name = item["name"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                        createdAt = item["createdAt"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                    )
                }.orEmpty()
                val recentNew = root["recentNew"]?.jsonArray?.mapNotNull { element ->
                    val item = element as? kotlinx.serialization.json.JsonObject ?: return@mapNotNull null
                    HaokaRecentProduct(
                        id = item["id"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                        name = item["name"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                        category = item["category"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                        createdAt = item["createdAt"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                    )
                }.orEmpty()
                HaokaUpdates(
                    events = events,
                    recentNew = recentNew,
                    recentUpdatedAt = root["recentUpdatedAt"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                    checkedAt = root["checkedAt"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                )
            }
        }.getOrNull()
        if (fresh != null) {
            saveUpdatesCache(fresh)
            return fresh
        }
        return cached?.updates
    }

    suspend fun sendTest(): Boolean {
        lastError = null
        val proof = token()
        if (proof.isBlank()) return false
        return runCatching {
            withTimeoutOrNull(20_000L) {
                val response = client.post("${baseUrl.trimEnd('/')}/api/v1/haoka-watches") {
                    header(HttpHeaders.Authorization, "Bearer $proof")
                    header(HttpHeaders.ContentType, ContentType.Application.Json.toString())
                    setBody("""{"test":true}""")
                }
                if (response.status.isSuccess()) {
                    true
                } else {
                    lastError = runCatching {
                        Json.parseToJsonElement(response.bodyAsText()).jsonObject["error"]
                            ?.jsonPrimitive?.contentOrNull
                    }.getOrNull()
                    null
                }
            }
        }.getOrNull() ?: false
    }
}
