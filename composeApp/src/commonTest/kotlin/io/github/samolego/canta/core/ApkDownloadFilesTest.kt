package io.github.samolego.canta.core

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ApkDownloadFilesTest {
    private val fileName = "recommend-app.apk"
    private val sourceHash = "0123456789abcdef".repeat(4)

    @Test fun cleanupRecognizesDirectLegacyAndHashedSourcePartials() {
        val suffixes = listOf(
            ".part", ".seg0", ".seg3",
            ".s10.part", ".s13.seg2",
            ".s$sourceHash.part", ".s$sourceHash.seg0", ".s$sourceHash.seg3",
        )
        for (suffix in suffixes) {
            assertTrue(isApkDownloadPartialFile(fileName, fileName + suffix), suffix)
        }
    }

    @Test fun cleanupPreservesCompletedFilesOtherAppsAndMalformedSuffixes() {
        val candidates = listOf(
            fileName,
            "$fileName.sha256",
            "$fileName.url",
            "other-$fileName.s$sourceHash.part",
            "$fileName.other.part",
            "$fileName.s.part",
            "$fileName.sabc.part",
            "$fileName.s$sourceHash.backup.part",
            "$fileName.s$sourceHash.seg",
            "$fileName.s$sourceHash.seg-1",
            "$fileName.s$sourceHash.seg0.backup",
            "$fileName.s${sourceHash.uppercase()}.part",
        )
        for (candidate in candidates) {
            assertFalse(isApkDownloadPartialFile(fileName, candidate), candidate)
        }
    }
}
