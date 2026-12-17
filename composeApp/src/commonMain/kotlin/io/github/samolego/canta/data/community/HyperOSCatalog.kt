package io.github.samolego.canta.data.community

import io.github.samolego.canta.data.cache.ScreenCache
import io.ktor.client.HttpClient
import io.ktor.client.request.get
import io.ktor.client.statement.bodyAsText
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json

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
)

@Serializable
data class HyperOSCatalogResponse<T>(val loadedAt: String, val items: List<T>)

/** Read-only projection of the Hub dataset synced to the Cloudflare D1 binding. */
class HyperOSCatalogStore(
    private val client: HttpClient,
    private val baseUrl: String = EDGE_API_BASE_URL,
) {
    suspend fun releases(): List<HyperOSRelease>? = read("type=releases", "hyperos.releases", HyperOSRelease.serializer())
    suspend fun devices(): List<HyperOSDevice>? = read("type=devices", "hyperos.devices", HyperOSDevice.serializer())

    private suspend fun <T> read(query: String, cacheKey: String, itemSerializer: KSerializer<T>): List<T>? {
        val cached: List<T>? = ScreenCache.get<List<T>>(cacheKey)
        val answer: List<T>? = runCatching {
            withTimeoutOrNull(12_000L) {
                val response = client.get("${baseUrl.trimEnd('/')}/api/v1/hyperos-catalog?$query")
                if (response.status.value !in 200..299) return@withTimeoutOrNull null
                val decoded: HyperOSCatalogResponse<List<T>> = Json { ignoreUnknownKeys = true }.decodeFromString(
                    HyperOSCatalogResponse.serializer(ListSerializer(itemSerializer)),
                    response.bodyAsText(),
                )
                decoded.items
            }
        }.getOrNull()
        if (answer != null) ScreenCache.put(cacheKey, answer)
        return if (answer != null) answer else cached
    }
}
