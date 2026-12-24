package io.github.samolego.canta.data.community

import io.ktor.client.HttpClient
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.isSuccess
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray

/**
 * 把本机收藏的应用同步到服务端（`/api/v1/favorite-apps`，整份替换）。
 *
 * 服务端靠这份名单在应用有新评论时给绑定邮箱发邮件；本机的红点检测不依赖它。
 * 失败返回 false，静默重试（下次收藏变化或定时刷新时会再同步）。
 */
class FavoriteAppsApi(
    private val client: HttpClient,
    private val baseUrl: String = EDGE_API_BASE_URL,
    private val identityToken: suspend () -> String = { "" },
) {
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
