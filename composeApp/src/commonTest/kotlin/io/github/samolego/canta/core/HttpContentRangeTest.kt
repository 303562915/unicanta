package io.github.samolego.canta.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class HttpContentRangeTest {
    @Test
    fun fullResponseMatchesTheRequestedStartAndLength() {
        val range = assertNotNull(HttpContentRange.parse("bytes 0-999/1000"))

        assertEquals(1000L, range.length)
        assertTrue(range.matchesRequest(requestedStart = 0L, contentLength = 1000L))
    }

    @Test
    fun resumedResponseKeepsTheWholeObjectTotal() {
        val range = assertNotNull(HttpContentRange.parse("bytes 400-999/1000"))

        assertEquals(400L, range.start)
        assertEquals(999L, range.endInclusive)
        assertEquals(600L, range.length)
        assertEquals(1000L, range.total)
        assertTrue(range.matchesRequest(requestedStart = 400L, contentLength = 600L))
        assertFalse(range.matchesRequest(requestedStart = 0L, contentLength = 600L))
        assertFalse(range.matchesRequest(requestedStart = 400L, contentLength = 1000L))
    }

    @Test
    fun validShortResponsesCanFormACompleteSequence() {
        val first = assertNotNull(HttpContentRange.parse("bytes 0-399/1000"))
        val second = assertNotNull(HttpContentRange.parse("bytes 400-799/1000"))
        val last = assertNotNull(HttpContentRange.parse("bytes 800-999/1000"))

        assertTrue(first.matchesRequest(requestedStart = 0L, contentLength = 400L))
        assertTrue(second.matchesRequest(requestedStart = first.length, contentLength = 400L))
        assertTrue(last.matchesRequest(requestedStart = first.length + second.length, contentLength = 200L))
        assertTrue(first.endInclusive < first.total - 1L)
        assertEquals(first.total, first.length + second.length + last.length)
    }

    @Test
    fun segmentValidationRequiresItsExactBoundsAndTheProbedTotal() {
        val ranges = listOf(
            HttpContentRange.parse("bytes 0-2/10"),
            HttpContentRange.parse("bytes 3-5/10"),
            HttpContentRange.parse("bytes 6-8/10"),
            HttpContentRange.parse("bytes 9-9/10"),
        )

        ranges.forEachIndexed { index, value ->
            val range = assertNotNull(value)
            val start = index * 3L
            val end = minOf(start + 2L, 9L)
            assertTrue(range.matchesRequest(start, end - start + 1L, end, 10L))
            assertFalse(range.matchesRequest(start, range.length, end + 1L, 10L))
            assertFalse(range.matchesRequest(start, range.length, end, 11L))
        }
    }

    @Test
    fun unknownContentLengthStillRequiresAValidRange() {
        val range = assertNotNull(HttpContentRange.parse("  BYTES 0-0/1  "))

        assertTrue(range.matchesRequest(requestedStart = 0L, contentLength = null))
        assertFalse(range.matchesRequest(requestedStart = 0L, contentLength = 0L))
        assertFalse(range.matchesRequest(requestedStart = 0L, contentLength = -1L))
        assertFalse(range.matchesRequest(requestedStart = 0L, contentLength = 2L))
    }

    @Test
    fun malformedOrUnsatisfiedRangesAreRejected() {
        val invalid = listOf(
            null,
            "",
            "0-1/2",
            "items 0-1/2",
            "bytes */2",
            "bytes 0-1/*",
            "bytes 1-0/2",
            "bytes 0-2/2",
            "bytes 0-0/0",
            "bytes -1-1/2",
            "bytes +0-1/2",
            "bytes 0-1/2, bytes 2-3/4",
            "bytes 0-1/2 trailing",
            "bytes 9223372036854775808-9223372036854775808/9223372036854775809",
            "bytes 0-1/9223372036854775808",
        )

        invalid.forEach { assertNull(HttpContentRange.parse(it), it) }
    }

    @Test
    fun lengthsRemainValidAtTheLongBoundary() {
        val full = assertNotNull(HttpContentRange.parse("bytes 0-9223372036854775806/9223372036854775807"))
        val last = assertNotNull(HttpContentRange.parse("bytes 9223372036854775806-9223372036854775806/9223372036854775807"))

        assertEquals(Long.MAX_VALUE, full.length)
        assertEquals(1L, last.length)
        assertTrue(full.matchesRequest(0L, Long.MAX_VALUE))
        assertTrue(last.matchesRequest(Long.MAX_VALUE - 1L, 1L))
    }
}
