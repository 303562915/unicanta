package io.github.samolego.canta.ui.screen

import io.github.samolego.canta.data.community.HyperOSDevice
import io.github.samolego.canta.data.community.HyperOSRelease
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
    fun mainlandDeviceFilterKeepsCnRowsEvenWhenADeviceAlsoHasOverseasVariants() {
        val mainland = device("小米 18", regions = listOf("cn"))
        val globalOnly = device("Xiaomi 18", regions = listOf("global", "eea"))
        val shared = device("REDMI K80", regions = listOf("cn", "global"))
        assertEquals(true, io.github.samolego.canta.data.community.isHyperOSMainlandDevice(mainland))
        assertEquals(false, io.github.samolego.canta.data.community.isHyperOSMainlandDevice(globalOnly))
        assertEquals(true, io.github.samolego.canta.data.community.isHyperOSMainlandDevice(shared))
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
    fun releaseStatusUsesOriginalChannelLabels() {
        assertEquals("公开", releaseStatusForTest(release("stable", "2026-12-18", "中国大陆正式版", "OS4")))
        assertEquals("Beta", releaseStatusForTest(release("beta", "2026-12-18", "中国大陆Beta", "OS4")))
        assertEquals("内测", releaseStatusForTest(release("dev", "2026-12-18", "中国大陆开发版", "OS4DEV")))
    }

    @Test
    fun releaseStatusLabelsMatchOriginalFourLineCards() {
        assertEquals("公开", releaseStatusLabel(release("stable", "2026-12-18", "中国大陆正式版", "OS4")))
        assertEquals("Beta", releaseStatusLabel(release("beta", "2026-12-18", "中国大陆Beta", "OS4")))
        assertEquals("内测", releaseStatusLabel(release("dev", "2026-12-18", "中国大陆开发版", "OS4DEV")))
    }

    @Test
    fun releasesGroupBySourceDateAndKeepStableBeforeBeta() {
        val stable = release("stable", "2026-12-18", "中国大陆正式版", "OS4.0.1.0.XMCCNXM")
        val beta = release("beta", "2026-12-18", "中国大陆Beta", "OS4.0.100.1.XBMCNXM")
        val otherDay = release("other", "2026-12-17", "中国大陆正式版", "OS3.0.311.0.WOVCNXM")
        val groups = groupHyperOSReleasesByDate(listOf(otherDay, beta, stable))
        assertEquals(listOf("2026-12-18", "2026-12-17"), groups.map { it.key })
        assertEquals(listOf("stable", "beta"), groups.first().releases.map { it.id })
    }

    @Test
    fun invalidReleaseDateGoesToUnknownGroup() {
        val groups = groupHyperOSReleasesByDate(listOf(release("bad", "", "", "OS4")))
        assertEquals(listOf(""), groups.map { it.key })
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

    private fun releaseStatusForTest(release: HyperOSRelease): String = when {
        release.branchName.contains("正式版") -> "公开"
        release.branchName.contains("Beta", ignoreCase = true) || release.branchName.contains("测试") -> "Beta"
        release.branchName.contains("开发") || release.branchName.contains("Dev", ignoreCase = true) || release.updateVersion.endsWith("DEV", true) -> "内测"
        else -> "版本"
    }

    private fun release(id: String, date: String, branch: String, version: String) = HyperOSRelease(
        id = id,
        title = id,
        updateVersion = version,
        releaseDate = date,
        branchName = branch,
        sourceUrl = "https://example.test/releases.json",
    )

    private fun device(name: String, regions: List<String> = listOf("cn")) = HyperOSDevice(
        codename = name.lowercase().replace(" ", "_"),
        deviceName = name,
        brand = "REDMI",
        sourceUrl = "https://example.test/device.json",
        regions = regions,
        supports = listOf("OS4"),
    )
}
