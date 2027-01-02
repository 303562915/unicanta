package io.github.samolego.canta.data.community

import io.github.samolego.canta.data.cache.ScreenCache
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class HyperOSDomesticSelectionTest {

    private val jsonHeaders = headersOf(HttpHeaders.ContentType, "application/json")

    @Test
    fun deviceCatalogKeepsOnlyChinaSupportedHyperOsDevices() = runBlocking {
        ScreenCache.remove("hyperos.devices.v2.cn")
        val client = HttpClient(MockEngine { request ->
            when (request.url.toString()) {
                "https://api.miuier.com/api/v2/devices.json" -> respond(
                    """{"mi":{"brand":"Xiaomi","devices":[
                        {"code":"china-os","name":{"zh":"小米 17"},"series":{"zh":"小米系列"},"supports":["OS4"]},
                        {"code":"china-miui","name":{"zh":"小米 10"},"series":{"zh":"小米系列"},"supports":["V14"]},
                        {"code":"global-os","name":{"zh":"Xiaomi 17 Global"},"series":{"zh":"小米系列"},"supports":["OS4"]}
                    ]},"redmi":{"brand":"Redmi","devices":[]}}""",
                    HttpStatusCode.OK,
                    jsonHeaders,
                )
                "https://api.miuier.com/api/v3/index.json" -> respond(
                    """[
                        {"device":"china-os","name":{"zh":"小米 17"},"brand":["Xiaomi"],"supports":["OS4"],"regions":["global","cn"]},
                        {"device":"china-miui","name":{"zh":"小米 10"},"brand":["Xiaomi"],"supports":["V14"],"regions":["cn"]},
                        {"device":"global-os","name":{"zh":"Xiaomi 17 Global"},"brand":["Xiaomi"],"supports":["OS4"],"regions":["global"]}
                    ]""".trimIndent(),
                    HttpStatusCode.OK,
                    jsonHeaders,
                )
                else -> respond("{}", HttpStatusCode.ServiceUnavailable, jsonHeaders)
            }
        })

        try {
            val devices = HyperOSCatalogStore(client).devices().orEmpty()

            assertEquals(listOf("china-os"), devices.map { it.codename })
        } finally {
            ScreenCache.remove("hyperos.devices.v2.cn")
            client.close()
        }
    }

    @Test
    fun catalogSummariesExcludeLaterInternationalRomsButKeepDomesticCnxmWithoutRegion() = runBlocking {
        ScreenCache.remove("hyperos.catalog.summaries")
        val client = HttpClient(MockEngine { request ->
            when (request.url.toString()) {
                "https://api.miuier.com/api/v3/roms/index.json" -> respond(
                    """[{"os":"OS4"}]""",
                    HttpStatusCode.OK,
                    jsonHeaders,
                )
                "https://api.miuier.com/api/v3/roms/OS4.json" -> respond(
                    """[
                        {"os":"OS4","bigver":"HyperOS 4","device":"umi","name":{"zh":"小米 10"},"version":"OS4.0.1.0.CNXM","android":"17","region":"","branchName":{"zh":"中国大陆正式版"},"release":"2026-12-01","recovery":"cn.zip"},
                        {"os":"OS4","bigver":"HyperOS 4","device":"umi","name":{"zh":"小米 10"},"version":"OS4.0.9.0.MIXM","android":"17","region":"global","branchName":{"zh":"全球正式版"},"release":"2027-01-01","recovery":"global.zip"}
                    ]""".trimIndent(),
                    HttpStatusCode.OK,
                    jsonHeaders,
                )
                else -> respond("[]", HttpStatusCode.ServiceUnavailable, jsonHeaders)
            }
        })

        try {
            val summaries = HyperOSCatalogStore(client).catalogSummaries().orEmpty()

            assertEquals(listOf("OS4.0.1.0.CNXM"), summaries.map { it.updateVersion })
            assertEquals("cn", summaries.single().region)
        } finally {
            ScreenCache.remove("hyperos.catalog.summaries")
            client.close()
        }
    }

    @Test
    fun cnxmWithBlankRegionSortsAheadOfLaterInternationalStableFirmware() = runBlocking {
        ScreenCache.remove("hyperos.firmware.cnxm-sort-fixture")
        val requestedUrls = mutableListOf<String>()
        val client = HttpClient(MockEngine { request ->
            val url = request.url.toString()
            requestedUrls += url
            respond(
                """{"branches":[
                    {"id":"global","name":{"zh":"全球正式版"},"region":"global","tags":{"branch":"GlobalO"},"roms":[{"miui":"OS4.0.9.0.MIXM","os":"OS4","bigver":"HyperOS 4","release":"2027-01-01","recovery":"global.zip"}]},
                    {"id":"china","name":{"zh":"中国大陆正式版"},"region":"","tags":{"branch":"CnOO"},"roms":[{"miui":"OS4.0.1.0.CNXM","os":"OS4","bigver":"HyperOS 4","release":"2026-12-01","recovery":"cn.zip"}]}
                ]}""".trimIndent(),
                HttpStatusCode.OK,
                jsonHeaders,
            )
        })

        try {
            val releases = loadHyperOSFirmware(client, device(codename = "cnxm-sort-fixture")).orEmpty()

            assertEquals("OS4.0.1.0.CNXM", releases.first().updateVersion)
            assertEquals("cn", releases.first().region)
            assertTrue(requestedUrls.single().endsWith("/devices/cnxm-sort-fixture.json"))
        } finally {
            ScreenCache.remove("hyperos.firmware.cnxm-sort-fixture")
            client.close()
        }
    }

    @Test
    fun cachedSummariesDiscardInternationalRows() = runBlocking {
        val domestic = release("cached-cn", "OS4.0.1.0.CNXM", "global")
        val international = release("cached-global", "OS4.0.9.0.MIXM", "global")
        ScreenCache.put("hyperos.catalog.summaries", listOf(domestic, international))
        val client = HttpClient(MockEngine { error("cached summary should avoid network") })

        try {
            val summaries = HyperOSCatalogStore(client).catalogSummaries().orEmpty()

            assertEquals(listOf("cached-cn"), summaries.map { it.id })
        } finally {
            ScreenCache.remove("hyperos.catalog.summaries")
            client.close()
        }
    }

    @Test
    fun edgeSummaryFallbackKeepsCnxmOrCnRegionAndDropsInternationalRows() = runBlocking {
        ScreenCache.remove("hyperos.catalog.summaries")
        ScreenCache.remove("hyperos.releases")
        val client = HttpClient(MockEngine { request ->
            when (request.url.toString()) {
                "https://api.miuier.com/api/v3/roms/index.json" ->
                    respond("{}", HttpStatusCode.ServiceUnavailable, jsonHeaders)
                "https://edge.test/api/v1/hyperos-catalog?type=releases" -> respond(
                    """{"items":[
                        {"id":"cnxm","title":"Domestic CNXM","updateVersion":"OS4.0.1.0.CNXM","region":"global","sourceUrl":"edge","devices":[]},
                        {"id":"cn-region","title":"Domestic region","updateVersion":"OS4.0.2.0.MIXM","region":"cn","sourceUrl":"edge","devices":[]},
                        {"id":"international","title":"International","updateVersion":"OS4.0.9.0.MIXM","region":"global","sourceUrl":"edge","devices":[]}
                    ]}""".trimIndent(),
                    HttpStatusCode.OK,
                    jsonHeaders,
                )
                else -> respond("{}", HttpStatusCode.NotFound, jsonHeaders)
            }
        })

        try {
            val summaries = HyperOSCatalogStore(client, baseUrl = "https://edge.test")
                .catalogSummaries()
                .orEmpty()

            assertEquals(setOf("cnxm", "cn-region"), summaries.map { it.id }.toSet())
        } finally {
            ScreenCache.remove("hyperos.catalog.summaries")
            ScreenCache.remove("hyperos.releases")
            client.close()
        }
    }

    @Test
    fun failedHubFirmwareFetchFallsBackToEdgeCatalogAndMatchesWarsawK100Alias() = runBlocking {
        ScreenCache.remove("hyperos.releases")
        ScreenCache.remove("hyperos.firmware.warsaw_k100")
        val requestedUrls = mutableListOf<String>()
        val client = HttpClient(MockEngine { request ->
            val url = request.url.toString()
            requestedUrls += url
            when {
                url == "https://api.miuier.com/api/v3/devices/warsaw_k100.json" ->
                    respond("{}", HttpStatusCode.ServiceUnavailable, jsonHeaders)
                url == "https://edge.test/api/v1/hyperos-catalog?type=releases" -> respond(
                    """{"items":[
                        {"id":"warsaw-k90-release","title":"REDMI K90 至尊版","updateVersion":"OS4.0.2.0.CNXM","sourceUrl":"edge","devices":[{"codename":"warsaw","deviceName":"REDMI K90 至尊版"}]},
                        {"id":"warsaw-k100-release","title":"REDMI K100","updateVersion":"OS4.0.1.0.CNXM","sourceUrl":"edge","devices":[{"codename":"warsaw","deviceName":"REDMI K100"}]},

                        {"id":"other-release","title":"Other","updateVersion":"OS4.0.2.0.CNXM","sourceUrl":"edge","devices":[{"codename":"other","deviceName":"Other"}]}
                    ]}""".trimIndent(),
                    HttpStatusCode.OK,
                    jsonHeaders,
                )
                else -> respond("{}", HttpStatusCode.NotFound, jsonHeaders)
            }
        })

        try {
            val releases = HyperOSCatalogStore(client, baseUrl = "https://edge.test")
                .firmware(device(codename = "warsaw", name = "REDMI K100"))
                .orEmpty()

            assertEquals(listOf("warsaw-k100-release"), releases.map { it.id })
            assertTrue(requestedUrls.contains("https://api.miuier.com/api/v3/devices/warsaw_k100.json"))
            assertTrue(requestedUrls.contains("https://edge.test/api/v1/hyperos-catalog?type=releases"))
        } finally {
            ScreenCache.remove("hyperos.releases")
            ScreenCache.remove("hyperos.firmware.warsaw_k100")
            client.close()
        }
    }

    @Test
    fun warsawK100RetailAliasUsesItsHubImageSlug() {
        val hubAlias = device(codename = "warsaw", name = "REDMI K100")
            .copy(sourceUrl = "https://api.miuier.com/api/v3/devices/warsaw_k100.json")
        assertEquals("warsaw_k100", hyperOSHubDeviceSlug(hubAlias))
        assertEquals(
            "https://api.miuier.com/images/warsaw_k100.png",
            hyperOSDeviceImageUrl(hubAlias),
        )
        assertEquals(
            "https://api.miuier.com/images/warsaw.png",
            hyperOSDeviceImageUrl(device(codename = "warsaw", name = "REDMI K90 至尊版")),
        )
    }

    private fun release(id: String, version: String, region: String) = HyperOSRelease(
        id = id,
        title = id,
        updateVersion = version,
        region = region,
        sourceUrl = "https://example.test/$id.json",
    )

    private fun device(codename: String, name: String = codename) = HyperOSDevice(
        codename = codename,
        deviceName = name,
        brand = "Xiaomi",
        sourceUrl = "https://api.miuier.com/api/v3/devices/$codename.json",
        supports = listOf("OS4"),
    )
}
