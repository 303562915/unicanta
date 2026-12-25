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
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

/**
 * 个人资料里绑定的账号邮箱（`/api/v1/profile-email`，按身份 token 归属）。
 *
 * 澎湃更新提醒与收藏应用的新评论提醒共用这一个邮箱；保存后服务端会把旧的澎湃订阅邮箱
 * 一并改过来。失败一律返回 false / null，界面只说「没保存上」，不把未绑定说成已绑定。
 */
class UserEmailStore(
    private val client: HttpClient,
    private val baseUrl: String = EDGE_API_BASE_URL,
    private val identityToken: suspend () -> String = { "" },
) {
    private val json = Json { ignoreUnknownKeys = true }
    /** 本次进程里最后一次成功读到的邮箱：页面重进 / 网络抖一下时别把已绑定显示成未绑定。 */
    private var cachedEmail: String? = null

    private suspend fun token(): String =
        runCatching { identityToken() }.getOrDefault("").trim()

    /** 读当前绑定的邮箱；没绑是空串，读不到（离线 / 未登录且没有缓存）返回 null。 */
    suspend fun email(): String? {
        val proof = token()
        if (proof.isBlank()) return cachedEmail
        val fetched = runCatching {
            withTimeoutOrNull(20_000L) {
                val response = client.get("${baseUrl.trimEnd('/')}/api/v1/profile-email") {
                    header(HttpHeaders.Authorization, "Bearer $proof")
                }
                if (!response.status.isSuccess()) return@withTimeoutOrNull null
                json.parseToJsonElement(response.bodyAsText()).jsonObject["email"]?.jsonPrimitive?.contentOrNull.orEmpty()
            }
        }.getOrNull()
        if (fetched != null) cachedEmail = fetched
        return fetched ?: cachedEmail
    }

    /** 保存账号邮箱；true = 服务端收下了。 */
    suspend fun save(email: String): Boolean = post(email, test = false)

    /** 往这个邮箱发一封测试邮件（不保存）；true = 服务端答成功。 */
    suspend fun sendTest(email: String): Boolean = post(email, test = true)

    private suspend fun post(email: String, test: Boolean): Boolean {
        val proof = token()
        if (proof.isBlank()) return false
        val body = buildJsonObject {
            put("email", email.trim())
            if (test) put("test", true)
        }.toString()
        val ok = runCatching {
            withTimeoutOrNull(20_000L) {
                val response = client.post("${baseUrl.trimEnd('/')}/api/v1/profile-email") {
                    header(HttpHeaders.Authorization, "Bearer $proof")
                    header(HttpHeaders.ContentType, ContentType.Application.Json.toString())
                    setBody(body)
                }
                response.status.isSuccess()
            }
        }.getOrNull() ?: false
        if (ok && !test) cachedEmail = email.trim().lowercase()
        return ok
    }
}
