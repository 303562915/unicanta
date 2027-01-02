package io.github.samolego.canta.data.community

import io.github.samolego.canta.data.cache.ScreenCache
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class HyperOSCatalogTest {

    private val jsonHeaders = headersOf(HttpHeaders.ContentType, "application/json")

    @Test
    fun devicesUseHyperOsFansRetailNamesAndOnlyChinaCodenames() = runBlocking {
        val urls = mutableListOf<String>()
        val client = HttpClient(MockEngine { request ->
            val url = request.url.toString()
            urls += url
            when (url) {
                "https://api.miuier.com/api/v2/devices.json" -> respond(
                    """{"mi":{"brand":"Xiaomi","devices":[
                        {"code":"rothko","name":{"zh":"小米 14T Pro"},"series":{"zh":"小米系列"},"supports":["OS4"]},
                        {"code":"degas","name":{"zh":"小米 14T"},"series":{"zh":"小米系列"},"supports":["OS4"]},
                        {"code":"venice","name":{"zh":"小米 18"},"series":{"zh":"小米系列"},"supports":["OS4"]}
                    ]},"redmi":{"brand":"Redmi","devices":[
                        {"code":"rothko","name":{"zh":"Redmi K70 至尊版"},"series":{"zh":"Redmi K系列"},"supports":["OS4"]},
                        {"code":"vermeer","name":{"zh":"Redmi K70"},"series":{"zh":"Redmi K系列"},"supports":["OS4"]},
                        {"code":"warsaw","name":{"zh":"Redmi K90 至尊版"},"series":{"zh":"Redmi K系列"},"supports":["OS4"]},
                        {"code":"warsaw_k100","name":{"zh":"REDMI K100"},"series":{"zh":"Redmi K系列"},"supports":["OS4"]}
                    ]}}""",
                    HttpStatusCode.OK, jsonHeaders,
                )
                "https://api.miuier.com/api/v3/index.json" -> respond(
                    """[
                        {"device":"rothko","name":{"zh":"小米14T Pro/Redmi K70 Ultra"},"brand":["Xiaomi","Redmi"],"supports":["OS4"],"regions":["cn","global"]},
                        {"device":"vermeer","name":{"zh":"Redmi K70/POCO F6 Pro"},"brand":["Redmi"],"supports":["OS4"],"regions":["cn","global"]},
                        {"device":"warsaw","name":{"zh":"Redmi K90 至尊版"},"brand":["Redmi"],"supports":["OS4"],"regions":["cn"]},
                        {"device":"warsaw_k100","name":{"zh":"REDMI K100"},"brand":["Redmi"],"supports":["OS4"],"regions":["cn"]}
                    ]""",
                    HttpStatusCode.OK, jsonHeaders,
                )
                else -> respond("{}", HttpStatusCode.ServiceUnavailable, jsonHeaders)
            }
        })
        try {
            val devices = HyperOSCatalogStore(client, baseUrl = "https://edge.test").devices().orEmpty()
            assertEquals(setOf("Redmi K70 至尊版", "Redmi K70", "REDMI K90 至尊版", "REDMI K100"), devices.map { it.deviceName }.toSet())
            assertEquals(listOf("Redmi", "Redmi", "Redmi", "Redmi"), devices.map { it.brand })
            assertTrue(devices.none { it.deviceName.contains("14T") || it.deviceName.contains("Ultra") })
            assertTrue(devices.all { isHyperOSMainlandDevice(it) })
            assertEquals(setOf("https://api.miuier.com/api/v2/devices.json", "https://api.miuier.com/api/v3/index.json"), urls.toSet())
        } finally {
            client.close()
        }
    }

    @Test
    fun catalogSummariesReadFirstFourOsFilesAndKeepLatestPerChannel() = runBlocking {
        val active = intArrayOf(0)
        val maxActive = intArrayOf(0)
        val client = HttpClient(MockEngine { request ->
            val url = request.url.toString()
            when {
                url == "https://api.miuier.com/api/v3/roms/index.json" -> respond(
                    """[{"os":"OS4"},{"os":"OS3"},{"os":"OS2"},{"os":"OS1"},{"os":"V14"}]""",
                    HttpStatusCode.OK,
                    jsonHeaders,
                )
                url.endsWith("/roms/OS4.json") -> respond(
                    trackedBody(active, maxActive, """
                    [
                      {"os":"OS4","bigver":"HyperOS 4","device":"warsaw_k100","name":{"zh":"REDMI K100"},"version":"OS4.0.100.1.XHPCNXM","android":"17.0","region":"cn","branchName":{"zh":"中国大陆Beta"},"release":"2026-12-17","aspatch":"2026-12-01","recovery":"k100-beta.zip"},
                      {"os":"OS4","bigver":"HyperOS 4","device":"warsaw_k100","name":{"zh":"REDMI K100"},"version":"OS4.0.11.0.XHPCNXM","android":"17.0","region":"cn","branchName":{"zh":"中国大陆正式版"},"release":"2026-11-30","recovery":"k100-stable.zip"},
                      {"os":"OS4","bigver":"HyperOS 4","device":"warsaw_k100","name":{"zh":"REDMI K100"},"version":"OS4.0.8.0.XHPCNXM","android":"17.0","region":"cn","branchName":{"zh":"中国大陆正式版"},"release":"2026-11-03","recovery":"old.zip"}
                    ]""".trimIndent()),
                    HttpStatusCode.OK,
                    jsonHeaders,
                )
                url.endsWith("/roms/OS3.json") -> respond(
                    trackedBody(active, maxActive, """
                    [{"os":"OS3","bigver":"HyperOS 3","device":"umi","name":{"zh":"小米 10"},"version":"OS3.0.1.0.WJBCNXM","android":"16.0","region":"cn","branchName":{"zh":"中国大陆正式版"},"release":"2026-09-01","recovery":"umi.zip"}]""".trimIndent()),
                    HttpStatusCode.OK,
                    jsonHeaders,
                )
                url.endsWith("/roms/OS2.json") || url.endsWith("/roms/OS1.json") -> respond(trackedBody(active, maxActive, "[]"), HttpStatusCode.OK, jsonHeaders)
                else -> respond("{\"items\":[]}", HttpStatusCode.ServiceUnavailable, jsonHeaders)
            }
        })
        val store = HyperOSCatalogStore(client, baseUrl = "https://edge.test")

        val summaries = store.catalogSummaries().orEmpty()

        assertTrue(maxActive[0] <= 3)
        assertEquals(3, summaries.size)
        assertEquals(setOf("中国大陆Beta", "中国大陆正式版"), summaries.filter { it.devices.single().codename == "warsaw_k100" }.map { it.branchName }.toSet())
        assertEquals("OS4.0.100.1.XHPCNXM", summaries.first { it.branchName == "中国大陆Beta" }.updateVersion)
        assertEquals("2026-12-17", summaries.first { it.branchName == "中国大陆Beta" }.releaseDate)
        assertEquals("cn", summaries.first { it.branchName == "中国大陆Beta" }.region)
        assertEquals("https://api.miuier.com/api/v3/roms/OS4.json", summaries.first().sourceUrl)
    }

    @Test
    fun deviceSourceFailureUsesDomesticVersionedCacheAndNeverLegacyGlobalRows() = runBlocking {
        val cacheKey = "hyperos.devices.v2.cn"
        val staleLegacyKey = "hyperos.devices"
        val cached = HyperOSDevice("warsaw", "REDMI K90 至尊版", "Redmi", "fans", supports = listOf("OS4"), regions = listOf("cn"))
        ScreenCache.put(cacheKey, listOf(cached))
        ScreenCache.put(staleLegacyKey, listOf(
            HyperOSDevice("degas", "小米 14T", "Xiaomi", "old-hub", supports = listOf("OS4"), regions = listOf("global")),
        ))
        val client = HttpClient(MockEngine { respond("{}", HttpStatusCode.ServiceUnavailable, jsonHeaders) })
        try {
            val rows = HyperOSCatalogStore(client, baseUrl = "https://edge.test").devices().orEmpty()
            assertEquals(listOf("warsaw"), rows.map { it.codename })
            assertEquals("fans", rows.single().sourceUrl)
        } finally {
            ScreenCache.remove(cacheKey)
            ScreenCache.remove(staleLegacyKey)
            client.close()
        }
    }

    @Test
    fun repeatedFirmwareOpenReusesFreshSnapshotWithoutRefetch() = runBlocking {
        val key = "hyperos.firmware.ttl-device"
        ScreenCache.remove(key)
        var requests = 0
        val client = HttpClient(MockEngine {
            requests += 1
            respond("""{"branches":[]}""", HttpStatusCode.OK, jsonHeaders)
        })
        try {
            val store = HyperOSCatalogStore(client, baseUrl = "https://edge.test")
            val device = HyperOSDevice(
                codename = "ttl-device",
                deviceName = "TTL",
                brand = "Xiaomi",
                sourceUrl = "https://api.miuier.com/api/v3/devices/ttl-device.json",
                supports = listOf("OS4"),
            )
            store.firmware(device)
            store.firmware(device)
            assertEquals(1, requests)
        } finally {
            ScreenCache.remove(key)
            client.close()
        }
    }

    @Test
    fun subscriptionLoadsSavedEmailAndFollowedDevices() = runBlocking {
        var seenAuth = ""
        val client = HttpClient(MockEngine { request ->
            seenAuth = request.headers[HttpHeaders.Authorization].orEmpty()
            respond(
                """{"subscription":{"email":"canta@example.com","codenames":["houji","aurora"],"enabled":true}}""",
                HttpStatusCode.OK,
                jsonHeaders,
            )
        })
        val store = HyperOSCatalogStore(client, baseUrl = "https://edge.test", identityToken = { "fixture-token-123" })

        val subscription = store.subscription()

        assertEquals("canta@example.com", subscription?.email)
        assertEquals(setOf("houji", "aurora"), subscription?.deviceCodenames)
        assertEquals(true, subscription?.enabled)
        assertEquals("Bearer fixture-token-123", seenAuth)
    }

    private suspend fun trackedBody(active: IntArray, maxActive: IntArray, body: String): String {
        active[0]++
        maxActive[0] = maxOf(maxActive[0], active[0])
        delay(10)
        active[0]--
        return body
    }
}
