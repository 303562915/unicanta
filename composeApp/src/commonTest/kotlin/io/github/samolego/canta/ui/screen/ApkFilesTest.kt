package io.github.samolego.canta.ui.screen

import kotlin.test.Test
import io.github.samolego.canta.data.recommend.githubApkDownloadUrls
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

class ApkFilesTest {
    @Test fun everyDownloadRouteKeepsItsOwnPartialFile() {
        val url = "https://github.com/owner/repo/releases/download/v1/app.apk"
        val routes = githubApkDownloadUrls(url, "https://mirror.example/app.apk", proxyActive = true)
        val suffixes = routes.map(::apkRoutePartSuffix)
        assertEquals(routes.size, suffixes.toSet().size)
        assertTrue(suffixes.all { Regex("s[0-9a-f]{64}").matches(it) })
        assertEquals(suffixes.reversed(), routes.reversed().map(::apkRoutePartSuffix))
    }

    @Test fun projectsWithTheSameReleaseAndAssetHaveSeparateFiles() {
        val first = apkFileName("v1", "app-release.apk", "https://github.com/first/app/releases/download/v1/app-release.apk")
        val second = apkFileName("v1", "app-release.apk", "https://github.com/second/app/releases/download/v1/app-release.apk")
        assertNotEquals(first, second)
    }

    @Test fun ownerAndRepositoryHaveAnUnambiguousBoundary() {
        val first = apkFileName("v1", "app.apk", "https://github.com/a-b/c/releases/download/v1/app.apk")
        val second = apkFileName("v1", "app.apk", "https://github.com/a/b-c/releases/download/v1/app.apk")
        assertNotEquals(first, second)
    }

    @Test fun projectCaseAndQueryDoNotChangeCacheIdentity() {
        assertEquals(
            apkFileName("v1", "app.apk", "https://github.com/Owner/Repo/releases/download/v1/app.apk?download=1"),
            apkFileName("v1", "app.apk", "https://github.com/owner/repo/releases/download/v1/app.apk"),
        )
    }

    @Test fun tagPathsAndAssetPathsStayInsideTheApkDirectory() {
        val fileName = apkFileName("release/v1", "../app.apk", "https://github.com/owner/repo/releases/download/release/v1/app.apk")
        assertTrue(Regex("recommend-[0-9a-f]{64}\\.apk").matches(fileName))
        assertEquals(
            apkFileName("v1", "app.apk", "https://github.com/owner/repo/releases/download/v1/app.apk"),
            apkFileName("v1", "", "https://github.com/owner/repo/releases/download/v1/app.apk?download=1"),
        )
    }

    @Test fun longInputsKeepAnAsciiFileNameBelowAndroidsByteLimit() {
        val repository = "long-repository-".repeat(20)
        val fileName = apkFileName(
            "版本/release/".repeat(100),
            "应用程序".repeat(100) + ".apk",
            "https://github.com/owner/$repository/releases/download/v1/app.apk",
        )
        assertTrue(Regex("recommend-[0-9a-f]{64}\\.apk").matches(fileName))
        assertEquals(78, fileName.encodeToByteArray().size)
    }

    @Test fun originalTagsRemainDistinctWhenTheirSanitizedFormsMatch() {
        val url = "https://github.com/owner/repo/releases/download/v1/app.apk"
        assertNotEquals(apkFileName("release/v1", "app.apk", url), apkFileName("release_v1", "app.apk", url))
    }

    @Test fun tagAndAssetHaveAnUnambiguousBoundary() {
        val url = "https://github.com/owner/repo/releases/download/v1/app.apk"
        assertNotEquals(apkFileName("v1-app", "release.apk", url), apkFileName("v1", "app-release.apk", url))
    }
}
