package io.github.samolego.canta.ui.screen

import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ApkProbeTest {
    private val url = "https://example.com/app.apk"

    private suspend fun probe(engine: MockEngine): Boolean {
        val client = HttpClient(engine)
        return try {
            probeApk(url, client)
        } finally {
            client.close()
        }
    }

    private fun apkPrefix(size: Int): ByteArray = ByteArray(size).also { bytes ->
        bytes[0] = 0x50
        bytes[1] = 0x4b
        bytes[2] = 0x03
        bytes[3] = 0x04
    }

    @Test fun fullResponseCanWinEvenWhenTheServerIgnoresRange() = runTest {
        val result = probe(MockEngine { request ->
            assertEquals("bytes=0-65535", request.headers[HttpHeaders.Range])
            assertEquals("identity", request.headers[HttpHeaders.AcceptEncoding])
            // Only the requested prefix is available. Reading the whole announced body would fail.
            respond(
                apkPrefix(65536),
                HttpStatusCode.OK,
                headersOf(HttpHeaders.ContentLength, "10000000"),
            )
        })
        assertTrue(result)
    }

    @Test fun partialResponseRequiresAnExactPrefixAndWholeFileSize() = runTest {
        val result = probe(MockEngine {
            respond(
                apkPrefix(65536),
                HttpStatusCode.PartialContent,
                headersOf(
                    HttpHeaders.ContentLength to listOf("65536"),
                    HttpHeaders.ContentRange to listOf("bytes 0-65535/10000000"),
                ),
            )
        })
        assertTrue(result)
    }

    @Test fun smallApkCanReturnItsEntireRange() = runTest {
        val result = probe(MockEngine {
            respond(
                apkPrefix(1024),
                HttpStatusCode.PartialContent,
                headersOf(
                    HttpHeaders.ContentLength to listOf("1024"),
                    HttpHeaders.ContentRange to listOf("bytes 0-1023/1024"),
                ),
            )
        })
        assertTrue(result)
    }

    @Test fun malformedOrMismatchedRangesDoNotWin() = runTest {
        val ranges = listOf(
            "",
            "bytes 1-65536/10000000",
            "bytes 0-65534/10000000",
            "bytes 0-65535/65535",
            "bytes 0-65535/*",
        )
        for (range in ranges) {
            val result = probe(MockEngine {
                respond(
                    apkPrefix(65536),
                    HttpStatusCode.PartialContent,
                    headersOf(
                        HttpHeaders.ContentLength to listOf("65536"),
                        HttpHeaders.ContentRange to listOf(range),
                    ),
                )
            })
            assertFalse(result, range)
        }
    }

    @Test fun truncatedAndNonZipBodiesDoNotWin() = runTest {
        for (body in listOf(apkPrefix(1024), ByteArray(65536) { 0x50 })) {
            val result = probe(MockEngine {
                respond(body, HttpStatusCode.OK, headersOf(HttpHeaders.ContentLength, "65536"))
            })
            assertFalse(result)
        }
    }
}
