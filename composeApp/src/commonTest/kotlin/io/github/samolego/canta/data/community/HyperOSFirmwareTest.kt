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
import kotlin.test.assertNull

class HyperOSFirmwareTest {

    private val jsonHeaders = headersOf(HttpHeaders.ContentType, "application/json")

    @Test
    fun fetchesSelectedDeviceAndPutsChinaStableFirmwareFirst() = runBlocking {
        val body = """{"branches":[
            {"id":"umi_global","name":{"zh":"全球正式版"},"region":"global","tags":{"branch":"GlobalO","tag":"MIXM"},"roms":[{"miui":"OS1.0.2.0.MIXM","os":"OS1","bigver":"HyperOS 1","android":"13.0","release":"2024-04-01","aspatch":"2024-03-01","recovery":"global.zip","fastboot":"global.tgz"}]},
            {"id":"umi_pre","name":{"zh":"中国大陆开发版"},"region":"cn","tags":{"branch":"Dev"},"roms":[{"miui":"OS1.0.3.DEV","os":"OS1","bigver":"HyperOS 1","android":"13.0","release":"2024-04-03","recovery":"dev.zip"}]},
            {"id":"umi","name":{"zh":"中国大陆正式版"},"region":"cn","tags":{"branch":"CnOO","tag":"CNXM"},"roms":[{"miui":"OS1.0.1.0.TJBCNXM","os":"OS1","bigver":"HyperOS 1","android":"13.0","release":"2024-04-02","aspatch":"2024-03-01","recovery":"cn.zip","fastboot":"cn.tgz"},{"miui":"V14.0.4.0.TJBCNXM","os":"V14","bigver":"MIUI 14","android":"13.0","release":"2023-09-04","recovery":"miui.zip"}]},
            {"id":"hidden","name":{"zh":"隐藏演示版"},"region":"cn","show":"0","tags":{"branch":"CnOD"},"roms":[{"miui":"OS1.0.9.0.CNDM","os":"OS1","bigver":"HyperOS 1","android":"13.0","release":"2024-04-09","recovery":"demo.zip"}]}
        ]}""".trimIndent()
        var requestedUrl = ""
        val client = HttpClient(MockEngine { request ->
            requestedUrl = request.url.toString()
            respond(body, HttpStatusCode.OK, jsonHeaders)
        })
        val device = device(codename = "umi", name = "小米 10")

        val releases = loadHyperOSFirmware(client, device).orEmpty()

        assertEquals("https://api.miuier.com/api/v3/devices/umi.json", requestedUrl)
        assertEquals(
            listOf("OS1.0.1.0.TJBCNXM", "OS1.0.3.DEV"),
            releases.map { it.updateVersion },
        )
        assertEquals(setOf("cn"), releases.map { it.region }.toSet())
        val chinaStable = releases.first()
        assertEquals("stable", chinaStable.releaseType)
        assertEquals("2024-04-02", chinaStable.releaseDate)
        assertEquals("13.0", chinaStable.devices.single().android)
        assertEquals("umi", chinaStable.devices.single().codename)
        assertEquals("cn.zip", chinaStable.devices.single().recovery)
        assertEquals("https://api.miuier.com/api/v3/devices/umi.json", chinaStable.sourceUrl)
        kotlin.test.assertTrue(chinaStable.description.contains("中国大陆正式版"))
        kotlin.test.assertTrue(chinaStable.description.contains("CNXM"))
    }

    @Test
    fun distinguishesWarsawAndWarsawK100HubAliases() = runBlocking {
        ScreenCache.remove("hyperos.firmware.warsaw")
        ScreenCache.remove("hyperos.firmware.warsaw_k100")
        val urls = mutableListOf<String>()
        val client = HttpClient(MockEngine { request ->
            urls += request.url.toString()
            respond("{\"branches\":[]}", HttpStatusCode.OK, jsonHeaders)
        })

        try {
            loadHyperOSFirmware(client, device(codename = "warsaw", name = "REDMI K90 至尊版"))
            loadHyperOSFirmware(client, device(codename = "warsaw", name = "REDMI K100"))
            loadHyperOSFirmware(client, device(codename = "warsaw_k100", name = "REDMI K100"))

            assertEquals(
                listOf(
                    "https://api.miuier.com/api/v3/devices/warsaw.json",
                    "https://api.miuier.com/api/v3/devices/warsaw_k100.json",
                    "https://api.miuier.com/api/v3/devices/warsaw_k100.json",
                ),
                urls,
            )
        } finally {
            ScreenCache.remove("hyperos.firmware.warsaw")
            ScreenCache.remove("hyperos.firmware.warsaw_k100")
            client.close()
        }
    }

    @Test
    fun preHyperOsDevicesStayEmptyWithoutNetworkRequest() = runBlocking {
        var requested = false
        val client = HttpClient(MockEngine {
            requested = true
            error("unsupported devices should not be fetched")
        })

        val releases = loadHyperOSFirmware(client, device(codename = "dipper", name = "小米 8", supports = listOf("V10", "V11", "V12")))

        assertEquals(emptyList(), releases)
        kotlin.test.assertEquals(false, requested)
    }

    @Test
    fun failedRefreshFallsBackToPerDeviceCache() = runBlocking {
        val cacheKey = "hyperos.firmware.test-device"
        val cached = listOf(
            HyperOSRelease(
                id = "cached:OS1",
                title = "cached",
                updateVersion = "OS1.0.1.0.CNXM",
                region = "cn",
                releaseDate = "2024-01-01",
                sourceUrl = "https://api.miuier.com/api/v3/devices/test-device.json",
            ),
            HyperOSRelease(
                id = "cached:global",
                title = "global cached",
                updateVersion = "OS1.0.2.0.MIXM",
                region = "global",
                releaseDate = "2024-01-02",
                sourceUrl = "https://api.miuier.com/api/v3/devices/test-device.json",
            ),
        )
        ScreenCache.put(cacheKey, cached)
        val client = HttpClient(MockEngine { respond("{}", HttpStatusCode.ServiceUnavailable, jsonHeaders) })

        try {
            assertEquals(listOf(cached.first()), loadHyperOSFirmware(client, device(codename = "test-device")))
        } finally {
            ScreenCache.remove(cacheKey)
        }
    }

    @Test
    fun unavailableRefreshWithoutCacheReturnsNull() = runBlocking {
        val client = HttpClient(MockEngine { respond("{}", HttpStatusCode.ServiceUnavailable, jsonHeaders) })
        assertNull(loadHyperOSFirmware(client, device(codename = "uncached-device")))
    }

    private fun device(
        codename: String,
        name: String = codename,
        supports: List<String> = listOf("OS1"),
    ) = HyperOSDevice(
        codename = codename,
        deviceName = name,
        brand = "Xiaomi",
        sourceUrl = "https://api.miuier.com/api/v3/devices/$codename.json",
        supports = supports,
    )
}
