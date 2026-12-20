package io.github.samolego.canta.data.community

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
    fun devicesPreferHubIndexAndKeepWarsawAliases() = runBlocking {
        val urls = mutableListOf<String>()
        val client = HttpClient(MockEngine { request ->
            val url = request.url.toString()
            urls += url
            when {
                url == "https://api.miuier.com/api/v3/index.json" -> respond(
                    """[
                        {"device":"warsaw","codename":"warsaw","name":{"zh":"REDMI K90 至尊版"},"brand":["REDMI"],"supports":["OS4"],"android":["17.0"],"regions":["cn"]},
                        {"device":"warsaw_k100","codename":"warsaw","name":{"zh":"REDMI K100"},"brand":["REDMI"],"supports":["OS4"],"android":["17.0"],"regions":["cn"]}
                    ]""".trimIndent(),
                    HttpStatusCode.OK,
                    jsonHeaders,
                )
                else -> respond("{\"items\":[]}", HttpStatusCode.ServiceUnavailable, jsonHeaders)
            }
        })
        val store = HyperOSCatalogStore(client, baseUrl = "https://edge.test")

        val devices = store.devices().orEmpty()

        assertEquals(listOf("warsaw", "warsaw_k100"), devices.map { it.codename })
        assertEquals("https://api.miuier.com/api/v3/devices/warsaw_k100.json", devices[1].sourceUrl)
        assertEquals(listOf("https://api.miuier.com/api/v3/index.json"), urls)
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
    fun devicesFallBackToEdgeWhenHubIndexFails() = runBlocking {
        val client = HttpClient(MockEngine { request ->
            if (request.url.toString() == "https://api.miuier.com/api/v3/index.json") {
                respond("{}", HttpStatusCode.ServiceUnavailable, jsonHeaders)
            } else {
                respond(
                    """{"items":[{"codename":"umi","deviceName":"小米 10","brand":"Xiaomi","sourceUrl":"edge","regions":["cn"],"supports":["OS"]}]}""",
                    HttpStatusCode.OK,
                    jsonHeaders,
                )
            }
        })
        val store = HyperOSCatalogStore(client, baseUrl = "https://edge.test")

        val devices = store.devices().orEmpty()

        assertEquals(listOf("umi"), devices.map { it.codename })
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
