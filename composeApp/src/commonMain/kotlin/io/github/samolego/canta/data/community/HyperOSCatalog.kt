package io.github.samolego.canta.data.community

import io.github.samolego.canta.data.cache.ScreenCache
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
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject

/** Hub 的机型渲染图：按 codename 直接拼 `https://api.miuier.com/images/<codename>.png`。 */
const val HYPEROS_HUB_IMAGE_BASE_URL = "https://api.miuier.com/images"

fun hyperOSDeviceImageUrl(codename: String): String =
    "$HYPEROS_HUB_IMAGE_BASE_URL/${codename.trim()}.png"

@Serializable
data class HyperOSReleaseDevice(
    val codename: String = "",
    val deviceName: String = "",
    val android: String = "",
    val recovery: String = "",
    val fastboot: String = "",
)

@Serializable
data class HyperOSRelease(
    val id: String,
    val week: String = "",
    val title: String,
    val updateVersion: String,
    val releaseType: String = "stable",
    val releaseDate: String = "",
    val description: String = "",
    val sourceUrl: String,
    val devices: List<HyperOSReleaseDevice> = emptyList(),
)

@Serializable
data class HyperOSDevice(
    val codename: String,
    val deviceName: String,
    val brand: String,
    val sourceUrl: String,
    val series: List<String> = emptyList(),
    val supports: List<String> = emptyList(),
    val android: List<String> = emptyList(),
    val regions: List<String> = emptyList(),
)

/** Read-only projection of the Hub dataset synced to the Cloudflare D1 binding. */
class HyperOSCatalogStore(
    private val client: HttpClient,
    private val baseUrl: String = EDGE_API_BASE_URL,
    private val identityToken: suspend () -> String = { "" },
) {
    private val json = Json { ignoreUnknownKeys = true }

    /**
     * 保存「邮箱 + 关注机型」到边缘 Worker（`/api/v1/hyperos-subscription`，按身份 token 归属）。
     * 失败返回 false，页面只提示保存失败，不影响本机偏好。
     */
    suspend fun saveSubscription(email: String, codenames: List<String>, enabled: Boolean = true): Boolean {
        val token = runCatching { identityToken() }.getOrDefault("").trim()
        if (token.isBlank()) return false
        val body = json.encodeToString(
            HyperOSSubscriptionRequest(email = email.trim(), codenames = codenames, enabled = enabled),
        )
        return postSubscription(token, body)
    }

    /** 让 Worker 立刻给这个邮箱发一封测试邮件。 */
    suspend fun sendTestEmail(email: String): Boolean {
        val token = runCatching { identityToken() }.getOrDefault("").trim()
        if (token.isBlank()) return false
        val body = json.encodeToString(
            HyperOSSubscriptionRequest(email = email.trim(), codenames = emptyList(), enabled = false, test = true),
        )
        return postSubscription(token, body)
    }

    private suspend fun postSubscription(token: String, body: String): Boolean {
        return runCatching {
            withTimeoutOrNull(20_000L) {
                val response = client.post("${baseUrl.trimEnd('/')}/api/v1/hyperos-subscription") {
                    header(HttpHeaders.Authorization, "Bearer $token")
                    header(HttpHeaders.ContentType, ContentType.Application.Json.toString())
                    setBody(body)
                }
                if (response.status.isSuccess()) {
                    true
                } else {
                    null
                }
            }
        }.getOrNull() ?: false
    }

    suspend fun releases(): List<HyperOSRelease>? {
        val cached = ScreenCache.get<List<HyperOSRelease>>("hyperos.releases")
        val fetched: List<HyperOSRelease>? = runCatching {
            withTimeoutOrNull(12_000L) {
                val response = client.get("${baseUrl.trimEnd('/')}/api/v1/hyperos-catalog?type=releases")
                if (response.status.value !in 200..299) return@withTimeoutOrNull null
                val items = Json.parseToJsonElement(extractItems(response.bodyAsText()))
                Json { ignoreUnknownKeys = true }.decodeFromJsonElement(
                    kotlinx.serialization.builtins.ListSerializer(HyperOSRelease.serializer()),
                    items,
                ).let { it as? List<HyperOSRelease> }
            }
        }.getOrNull()
        if (fetched != null) ScreenCache.put("hyperos.releases", fetched)
        return fetched ?: cached
    }

    suspend fun devices(): List<HyperOSDevice>? {
        val cached = ScreenCache.get<List<HyperOSDevice>>("hyperos.devices")
        val fetched: List<HyperOSDevice>? = runCatching {
            withTimeoutOrNull(12_000L) {
                val response = client.get("${baseUrl.trimEnd('/')}/api/v1/hyperos-catalog?type=devices")
                if (response.status.value !in 200..299) return@withTimeoutOrNull null
                val items = Json.parseToJsonElement(extractItems(response.bodyAsText()))
                Json { ignoreUnknownKeys = true }.decodeFromJsonElement(
                    kotlinx.serialization.builtins.ListSerializer(HyperOSDevice.serializer()),
                    items,
                ).let { it as? List<HyperOSDevice> }
            }
        }.getOrNull()
        if (fetched != null) ScreenCache.put("hyperos.devices", fetched)
        return fetched ?: cached
    }

    private fun extractItems(body: String): String {
        val root = Json.parseToJsonElement(body).jsonObject
        return root["items"]?.jsonArray?.toString() ?: "[]"
    }
}

@Serializable
internal data class HyperOSSubscriptionRequest(
    val email: String,
    val codenames: List<String>,
    val enabled: Boolean = true,
    val test: Boolean = false,
)
