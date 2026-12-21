package io.github.samolego.canta.ui.screen

import io.github.samolego.canta.data.community.HyperOSDevice
import io.github.samolego.canta.data.community.HyperOSRelease
import io.github.samolego.canta.data.community.HyperOSReleaseDevice
import io.github.samolego.canta.data.community.hyperOSReleaseOrder
import kotlinx.datetime.LocalDate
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
    fun redmiKSeriesOrdersNewestGenerationBeforeK70AndKeepsK70VariantsDistinct() {
        val rows = listOf("Redmi K70", "REDMI K90 至尊版", "REDMI K100 Pro", "Redmi K70 至尊版")
            .map(::device)
            .sortedWith(hyperOSDeviceOrder())
            .map { it.deviceName }
        assertEquals(listOf("REDMI K100 Pro", "REDMI K90 至尊版", "Redmi K70", "Redmi K70 至尊版"), rows)
    }

    @Test
    fun englishXiaomiNamesSortWithChineseLaunchOrder() {
        val order = listOf("小米 12", "Xiaomi 17T", "Xiaomi 17T Pro", "小米 18")
            .map(::device)
            .sortedWith(hyperOSDeviceOrder())
            .map { it.deviceName }
        assertEquals(listOf("小米 18", "Xiaomi 17T Pro", "Xiaomi 17T", "小米 12"), order)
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

    @Test
    fun firmwareCategoriesAreExclusiveAndKeepUnknownOrDevInOther() {
        val stable = release("s", "", "中国大陆正式版", "OS4.0.1.0.CNXM")
        val beta = stable.copy(id = "b", releaseType = "beta", branchName = "中国大陆Beta")
        val dev = stable.copy(id = "d", releaseType = "dev", branchName = "中国大陆开发版")
        val unknown = stable.copy(id = "u", releaseType = "other", branchName = "体验版")
        val rows = listOf(stable, beta, dev, unknown)
        assertEquals(listOf("正式版", "Beta", "其他版本", "其他版本"), rows.map(::firmwareCategory))
        assertEquals(4, rows.groupBy(::firmwareCategory).values.sumOf { it.size })
        assertEquals("Beta", releaseStatusLabel(beta.copy(branchName = "")))
        assertEquals("撤包", releaseStatusLabel(stable.copy(releaseType = "withdrawn")))
    }

    @Test
    fun packageAvailabilityUsesEachFirmwareNotDeviceSupportOrChannel() {
        val base = release("pkg", "", "中国大陆正式版", "OS4.0.1.0.CNXM")
        assertEquals(FirmwarePackages(false, false), firmwarePackages(base))
        val recovery = base.copy(devices = listOf(HyperOSReleaseDevice(recovery = "recovery.zip")))
        assertEquals(FirmwarePackages(true, false), firmwarePackages(recovery))
        assertEquals(FirmwarePackages(false, true), firmwarePackages(base.copy(devices = listOf(HyperOSReleaseDevice(fastboot = "https://example.test/a.tgz")))))
        assertEquals("公开", releaseStatusLabel(base)) // Missing packages do not prove withdrawal.
    }

    @Test
    fun launchDateNeverFallsBackToFirmwareDateAndNewHasBoundedAge() {
        assertEquals("未提供", deviceLaunchDate(device("小米 18")))
        assertEquals("2026-09-25", deviceLaunchDate(device("小米 18").copy(launchDate = "2026-09-25")))
        val today = LocalDate.parse("2026-12-20")
        assertEquals(true, isRecentHyperOSRelease(release("recent", "2026-12-17", "", "OS4"), today))
        assertEquals(false, isRecentHyperOSRelease(release("old", "2026-12-01", "", "OS4"), today))
        assertEquals(false, isRecentHyperOSRelease(release("future", "2026-12-21", "", "OS4"), today))
        assertEquals(false, isRecentHyperOSRelease(release("bad", "bad", "", "OS4"), today))
        assertEquals("12-07", firmwareDateLabel("2026-12-07"))
        assertEquals("未知", firmwareDateLabel(""))
    }

    @Test
    fun sameDateVersionComparisonIsNumericNotLexicographic() {
        val versions = listOf("OS4.0.9.0.CNXM", "OS4.0.100.2.CNXM", "OS4.0.100.10.CNXM")
        val rows = versions.reversed().map { release(it, "2026-12-17", "", it) }
        assertEquals(versions, rows.sortedWith(hyperOSReleaseOrder()).map { it.updateVersion })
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
