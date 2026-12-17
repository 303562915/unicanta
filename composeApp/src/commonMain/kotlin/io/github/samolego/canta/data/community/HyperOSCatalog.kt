package io.github.samolego.canta.data.community

import io.github.samolego.canta.data.cache.ScreenCache
import io.ktor.client.HttpClient
import io.ktor.client.request.get
import io.ktor.client.statement.bodyAsText
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject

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
) {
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
