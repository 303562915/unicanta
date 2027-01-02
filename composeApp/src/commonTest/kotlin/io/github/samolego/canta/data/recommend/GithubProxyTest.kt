package io.github.samolego.canta.data.recommend

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class GithubProxyTest {
    private val githubUrl = "https://github.com/owner/repo/releases/download/v1/app.apk"
    private val mirrorUrl = "https://mirror.example/app.apk"
    private val orgUrl = "https://gh-proxy.org/$githubUrl"
    private val comUrl = "https://gh-proxy.com/$githubUrl"
    private val v4Url = "https://v4.gh-proxy.org/$githubUrl"
    private val v6Url = "https://v6.gh-proxy.org/$githubUrl"
    private val cdnUrl = "https://cdn.gh-proxy.org/$githubUrl"
    private val proxyUrls = listOf(v4Url, orgUrl, v6Url, cdnUrl, comUrl)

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
                listOf(
                    "https://v4.gh-proxy.org/$url",
                    "https://gh-proxy.org/$url",
                    "https://v6.gh-proxy.org/$url",
                    "https://cdn.gh-proxy.org/$url",
                    "https://gh-proxy.com/$url",
                ),
                githubDownloadProxyUrls(url),
            )
        }
    }

    @Test
    fun downloadProxiesUseOfficialRecommendedRouteFirstAndTrimInput() {
        assertEquals(proxyUrls, githubDownloadProxyUrls("  $githubUrl  "))
    }

    @Test
    fun browserAcceleratorPreservesTheOriginalProjectAndReleaseUrls() {
        val project = "https://github.com/owner/repo"
        val releases = "$project/releases?expanded=true#latest"
        assertEquals("https://gh-proxy.com/$project", githubProxyUrl(project))
        assertEquals("https://gh-proxy.com/$releases", githubProxyUrl(releases))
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
            listOf(githubUrl, mirrorUrl) + proxyUrls,
            githubApkDownloadUrls("  $githubUrl  ", "  $mirrorUrl  ", proxyActive = true),
        )
    }

    @Test
    fun noProxyPrioritizesMirrorThenAcceleratorsAndGithub() {
        assertEquals(
            listOf(mirrorUrl) + proxyUrls + githubUrl,
            githubApkDownloadUrls(githubUrl, mirrorUrl, proxyActive = false),
        )
    }

    @Test
    fun absentMirrorLeavesOnlyAvailableRoutes() {
        assertEquals(
            listOf(githubUrl) + proxyUrls,
            githubApkDownloadUrls(githubUrl, null, proxyActive = true),
        )
        assertEquals(
            proxyUrls + githubUrl,
            githubApkDownloadUrls(githubUrl, "  ", proxyActive = false),
        )
        assertEquals(emptyList(), githubApkDownloadUrls("  ", null, proxyActive = false))
        assertEquals(listOf(mirrorUrl), githubApkDownloadUrls("", mirrorUrl, proxyActive = true))
    }

    @Test
    fun duplicateRoutesKeepTheirFirstPosition() {
        assertEquals(
            listOf(githubUrl) + proxyUrls,
            githubApkDownloadUrls(githubUrl, "  $githubUrl  ", proxyActive = true),
        )
        assertEquals(
            listOf(githubUrl) + proxyUrls,
            githubApkDownloadUrls(githubUrl, githubUrl, proxyActive = false),
        )
        assertEquals(
            listOf(orgUrl, v4Url, v6Url, cdnUrl, comUrl, githubUrl),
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
