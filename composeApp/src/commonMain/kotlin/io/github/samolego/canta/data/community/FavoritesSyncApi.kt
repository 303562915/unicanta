package io.github.samolego.canta.data.community

import io.ktor.client.HttpClient
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.isSuccess
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.putJsonArray

/** 服务端保存的方案 / 帖子 / 分享集收藏编号（字符串形式，按收藏顺序）。 */
@Serializable
data class FavoriteItemsRemote(
    val plans: List<String> = emptyList(),
    val posts: List<String> = emptyList(),
    val sharedPlans: List<String> = emptyList(),
)

/**
 * 方案 / 帖子 / 分享集的收藏与服务端 `/api/v1/favorites` 互通：整份同步，
 * 重装 / 清数据后按同一身份从服务端拉回。应用与机场走各自带邮件开关的接口。
 */
class FavoritesSyncApi(
    private val client: HttpClient,
    private val baseUrl: String = EDGE_API_BASE_URL,
    private val identityToken: suspend () -> String = { "" },
) {
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    /** 读服务端收藏；null = 没登录或这一次没读到，空对象 = 服务端确实一条都没有。 */
    suspend fun load(): FavoriteItemsRemote? {
        val proof = runCatching { identityToken() }.getOrDefault("").trim()
        if (proof.isBlank()) return null
        return runCatching {
            withTimeoutOrNull(20_000L) {
                val response = client.get("${baseUrl.trimEnd('/')}/api/v1/favorites") {
                    header(HttpHeaders.Authorization, "Bearer $proof")
                }
                if (!response.status.isSuccess()) return@withTimeoutOrNull null
                json.decodeFromString<FavoriteItemsRemote>(response.bodyAsText())
            }
        }.getOrNull()
    }

    /** 整份替换服务端的收藏列表；true = 服务端收下了。 */
    suspend fun sync(planIds: List<Long>, postIds: List<Long>, sharedPlanIds: List<Long>): Boolean {
        val proof = runCatching { identityToken() }.getOrDefault("").trim()
        if (proof.isBlank()) return false
        val body = buildJsonObject {
            putJsonArray("plans") { planIds.forEach { add(JsonPrimitive(it.toString())) } }
            putJsonArray("posts") { postIds.forEach { add(JsonPrimitive(it.toString())) } }
            putJsonArray("sharedPlans") { sharedPlanIds.forEach { add(JsonPrimitive(it.toString())) } }
        }.toString()
        return runCatching {
            withTimeoutOrNull(20_000L) {
                val response = client.post("${baseUrl.trimEnd('/')}/api/v1/favorites") {
                    header(HttpHeaders.Authorization, "Bearer $proof")
                    header(HttpHeaders.ContentType, ContentType.Application.Json.toString())
                    setBody(body)
                }
                response.status.isSuccess()
            }
        }.getOrNull() ?: false
    }
}
