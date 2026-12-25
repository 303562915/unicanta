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

@Serializable
private data class FavoriteAppRemote(
    val `package`: String = "",
    val emailNotify: Boolean = true,
)

@Serializable
private data class FavoriteAppsRemoteResponse(
    val apps: List<FavoriteAppRemote> = emptyList(),
)

/**
 * 本机收藏应用与服务端 `/api/v1/favorite-apps` 互通：整份同步，重装 / 清数据后从服务端拉回名单。
 * 服务端也会用这份名单在应用有新评论时给绑定邮箱发邮件。
 */
class FavoriteAppsApi(
    private val client: HttpClient,
    private val baseUrl: String = EDGE_API_BASE_URL,
    private val identityToken: suspend () -> String = { "" },
) {
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    /**
     * 读服务端保存的应用收藏（每项是「包名 to 邮件开关」）。
     * 返回 null 代表没登录或这一次没读到；空表代表服务端确实一条都没有。
     */
    suspend fun load(): List<Pair<String, Boolean>>? {
        val proof = runCatching { identityToken() }.getOrDefault("").trim()
        if (proof.isBlank()) return null
        return runCatching {
            withTimeoutOrNull(20_000L) {
                val response = client.get("${baseUrl.trimEnd('/')}/api/v1/favorite-apps") {
                    header(HttpHeaders.Authorization, "Bearer $proof")
                }
                if (!response.status.isSuccess()) return@withTimeoutOrNull null
                val decoded = json.decodeFromString<FavoriteAppsRemoteResponse>(response.bodyAsText())
                decoded.apps.mapNotNull { item ->
                    val pkg = item.`package`.trim()
                    if (pkg.isEmpty()) null else pkg to item.emailNotify
                }
            }
        }.getOrNull()
    }
    suspend fun sync(
        apps: List<Pair<String, String>>,
        /** 每个包是否开启邮件通知（收藏页右上角通知设置里改）；默认开。 */
        emailEnabled: (String) -> Boolean = { true },
    ): Boolean {
        val proof = runCatching { identityToken() }.getOrDefault("").trim()
        if (proof.isBlank()) return false
        val body = buildJsonObject {
            putJsonArray("apps") {
                apps.forEach { (pkg, name) ->
                    add(buildJsonObject {
                        put("package", pkg)
                        put("name", name)
                        put("emailNotify", emailEnabled(pkg))
                    })
                }
            }
        }.toString()
        return runCatching {
            withTimeoutOrNull(20_000L) {
                val response = client.post("${baseUrl.trimEnd('/')}/api/v1/favorite-apps") {
                    header(HttpHeaders.Authorization, "Bearer $proof")
                    header(HttpHeaders.ContentType, ContentType.Application.Json.toString())
                    setBody(body)
                }
                response.status.isSuccess()
            }
        }.getOrNull() ?: false
    }
}
