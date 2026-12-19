package io.github.samolego.canta.ui.screen

import io.github.samolego.canta.data.community.HyperOSDevice
import kotlin.test.Test
import kotlin.test.assertEquals

class HyperOSCatalogUiLogicTest {
    @Test
    fun sampleRedmiVariantsAreRecognizedAsRedmiSeries() {
        assertEquals("K系列", deviceSeries(device("REDMI K100 Pro Max"), "红米"))
        assertEquals("K系列", deviceSeries(device("REDMI K90 至尊版"), "红米"))
        assertEquals("POCO", deviceSeries(device("REDMI 15 / POCO C95 Pro"), "红米"))
    }

    @Test
    fun xiaomi12VariantsRemainInNumericFamily() {
        assertEquals("数字", deviceSeries(device("小米 12 Pro"), "小米"))
        assertEquals("数字", deviceSeries(device("小米 12 Lite"), "小米"))
        assertEquals("数字", deviceSeries(device("小米 12 Pro 天玑版"), "小米"))
    }

    @Test
    fun sampleScreenshotOrderIsLatestGenerationFirstAndKeepsProMaxBeforePro() {
        val order = listOf("小米 17T Pro", "小米 18 Fold", "小米 18 Pro", "小米 18 Pro Max", "小米 18")
            .map(::device)
            .sortedWith(hyperOSDeviceOrder())
            .map { it.deviceName }
        assertEquals(listOf("小米 18", "小米 18 Pro Max", "小米 18 Pro", "小米 18 Fold", "小米 17T Pro"), order)
    }

    @Test
    fun firmwareFileNamesBecomeOfficialDownloadLinks() {
        assertEquals(
            "https://cdnorg.d.miui.com/OS4.0.5.0.XOZCNXM/uke-ota_full-OS4.0.5.0.XOZCNXM-user-17.0-47f71185a5.zip",
            hyperOSDownloadUrl("OS4.0.5.0.XOZCNXM", "uke-ota_full-OS4.0.5.0.XOZCNXM-user-17.0-47f71185a5.zip"),
        )
        assertEquals("https://example.test/fastboot.tgz", hyperOSDownloadUrl("OS4", "https://example.test/fastboot.tgz"))
        assertEquals(null, hyperOSDownloadUrl("OS4", "  "))
        assertEquals(null, hyperOSDownloadUrl("", "a.zip"))
    }

    private fun device(name: String) = HyperOSDevice(
        codename = name.lowercase().replace(" ", "_"),
        deviceName = name,
        brand = "REDMI",
        sourceUrl = "https://example.test/device.json",
    )
}
