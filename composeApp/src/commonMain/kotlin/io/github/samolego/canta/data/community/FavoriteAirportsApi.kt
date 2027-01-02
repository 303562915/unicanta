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
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray

/**
 * 本机收藏机场与服务端 `/api/v1/favorite-airports` 互通：整份同步，重装 / 清数据后从
 * 服务端拉回收藏名单。服务端也会用这份名单发新评论 / 新活动邮件。
 */
@Serializable
private data class FavoriteAirportRemote(
    val airportId: String = "",
    val emailNotify: Boolean = true,
)

@Serializable
private data class FavoriteAirportsRemoteResponse(
    val airports: List<FavoriteAirportRemote> = emptyList(),
)

class FavoriteAirportsApi(
    private val client: HttpClient,
    private val baseUrl: String = EDGE_API_BASE_URL,
    private val identityToken: suspend () -> String = { "" },
) {
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    /**
     * 读服务端保存的机场收藏（每项是「机场编号 to 邮件开关」）。
     * 返回 null 代表没登录或这一次没读到；空表代表服务端确实一条都没有。
     */
    suspend fun load(): List<Pair<Long, Boolean>>? {
        val proof = runCatching { identityToken() }.getOrDefault("").trim()
        if (proof.isBlank()) return null
        return runCatching {
            withTimeoutOrNull(20_000L) {
                val response = client.get("${baseUrl.trimEnd('/')}/api/v1/favorite-airports") {
                    header(HttpHeaders.Authorization, "Bearer $proof")
                }
                if (!response.status.isSuccess()) return@withTimeoutOrNull null
                val decoded = json.decodeFromString<FavoriteAirportsRemoteResponse>(response.bodyAsText())
                decoded.airports.mapNotNull { item ->
                    item.airportId.toLongOrNull()?.takeIf { it > 0L }?.let { id -> id to item.emailNotify }
                }
            }
        }.getOrNull()
    }

    suspend fun sync(
        airports: List<Pair<Long, String>>,
        /** 每个机场是否开启邮件通知（收藏页右上角通知设置里改）；默认开。 */
        emailEnabled: (Long) -> Boolean = { true },
    ): Boolean {
        val proof = runCatching { identityToken() }.getOrDefault("").trim()
        if (proof.isBlank()) return false
        val body = buildJsonObject {
            putJsonArray("airports") {
                airports.forEach { (id, name) ->
                    add(buildJsonObject {
                        put("airportId", id.toString())
                        put("name", name)
                        put("emailNotify", emailEnabled(id))
                    })
                }
            }
        }.toString()
        return runCatching {
            withTimeoutOrNull(20_000L) {
                val response = client.post("${baseUrl.trimEnd('/')}/api/v1/favorite-airports") {
                    header(HttpHeaders.Authorization, "Bearer $proof")
                    header(HttpHeaders.ContentType, ContentType.Application.Json.toString())
                    setBody(body)
                }
                response.status.isSuccess()
            }
        }.getOrNull() ?: false
    }
}
