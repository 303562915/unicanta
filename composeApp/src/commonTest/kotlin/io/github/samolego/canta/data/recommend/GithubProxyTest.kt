package io.github.samolego.canta.data.recommend

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class GithubProxyTest {
    private val githubUrl = "https://github.com/owner/repo/releases/download/v1/app.apk"
    private val mirrorUrl = "https://mirror.example/app.apk"
    private val orgUrl = "https://gh-proxy.org/$githubUrl"
    private val comUrl = "https://gh-proxy.com/$githubUrl"

    @Test
    fun existingProxyKeepsEverySupportedDomainOnCom() {
        val urls = listOf(
            githubUrl,
            "https://api.github.com/repos/owner/repo/releases/latest",
            "https://raw.githubusercontent.com/owner/repo/main/README.md",
            "https://codeload.github.com/owner/repo/zip/main",
            "https://gist.github.com/owner/id",
            "https://gist.githubusercontent.com/owner/id/raw/file.txt",
        )
        for (url in urls) {
            assertEquals("https://gh-proxy.com/$url", githubProxyUrl("  $url  "))
            assertEquals(
                listOf("https://gh-proxy.org/$url", "https://gh-proxy.com/$url"),
                githubDownloadProxyUrls(url),
            )
        }
    }

    @Test
    fun downloadProxiesUseOrgThenComAndTrimInput() {
        assertEquals(listOf(orgUrl, comUrl), githubDownloadProxyUrls("  $githubUrl  "))
    }

    @Test
    fun proxiesRejectBlankUnsupportedAndLookalikeDomains() {
        val urls = listOf(
            "",
            "  ",
            "http://github.com/owner/repo/app.apk",
            "https://example.com/app.apk",
            "https://github.com.example.com/app.apk",
            "https://github.com@example.com/app.apk",
            "https://gh-proxy.com/$githubUrl",
        )
        for (url in urls) {
            assertNull(githubProxyUrl(url), url)
            assertEquals(emptyList(), githubDownloadProxyUrls(url), url)
        }
    }

    @Test
    fun activeProxyPrioritizesGithubThenMirrorAndAccelerators() {
        assertEquals(
            listOf(githubUrl, mirrorUrl, orgUrl, comUrl),
            githubApkDownloadUrls("  $githubUrl  ", "  $mirrorUrl  ", proxyActive = true),
        )
    }

    @Test
    fun noProxyPrioritizesMirrorThenAcceleratorsAndGithub() {
        assertEquals(
            listOf(mirrorUrl, orgUrl, comUrl, githubUrl),
            githubApkDownloadUrls(githubUrl, mirrorUrl, proxyActive = false),
        )
    }

    @Test
    fun absentMirrorLeavesOnlyAvailableRoutes() {
        assertEquals(
            listOf(githubUrl, orgUrl, comUrl),
            githubApkDownloadUrls(githubUrl, null, proxyActive = true),
        )
        assertEquals(
            listOf(orgUrl, comUrl, githubUrl),
            githubApkDownloadUrls(githubUrl, "  ", proxyActive = false),
        )
        assertEquals(emptyList(), githubApkDownloadUrls("  ", null, proxyActive = false))
        assertEquals(listOf(mirrorUrl), githubApkDownloadUrls("", mirrorUrl, proxyActive = true))
    }

    @Test
    fun duplicateRoutesKeepTheirFirstPosition() {
        assertEquals(
            listOf(githubUrl, orgUrl, comUrl),
            githubApkDownloadUrls(githubUrl, "  $githubUrl  ", proxyActive = true),
        )
        assertEquals(
            listOf(githubUrl, orgUrl, comUrl),
            githubApkDownloadUrls(githubUrl, githubUrl, proxyActive = false),
        )
        assertEquals(
            listOf(orgUrl, comUrl, githubUrl),
            githubApkDownloadUrls(githubUrl, orgUrl, proxyActive = false),
        )
    }

    @Test
    fun unsupportedDirectUrlRemainsAvailableWithoutProxyWrapping() {
        assertEquals(
            listOf(mirrorUrl),
            githubApkDownloadUrls(mirrorUrl, null, proxyActive = false),
        )
    }
}
