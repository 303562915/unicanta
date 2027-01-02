package io.github.samolego.canta.core

internal data class HttpContentRange private constructor(
    val start: Long,
    val endInclusive: Long,
    val total: Long,
) {
    val length: Long get() = endInclusive - start + 1

    fun matchesRequest(
        requestedStart: Long,
        contentLength: Long?,
        expectedEndInclusive: Long? = null,
        expectedTotal: Long? = null,
    ): Boolean = start == requestedStart &&
        (contentLength == null || contentLength == length) &&
        (expectedEndInclusive == null || endInclusive == expectedEndInclusive) &&
        (expectedTotal == null || total == expectedTotal)

    companion object {
        private val pattern = Regex(
            "bytes ([0-9]+)-([0-9]+)/([0-9]+)",
            RegexOption.IGNORE_CASE,
        )

        fun parse(value: String?): HttpContentRange? {
            val match = pattern.matchEntire(value?.trim() ?: return null) ?: return null
            val start = match.groupValues[1].toLongOrNull() ?: return null
            val endInclusive = match.groupValues[2].toLongOrNull() ?: return null
            val total = match.groupValues[3].toLongOrNull() ?: return null
            if (start > endInclusive || endInclusive >= total) return null
            return HttpContentRange(start, endInclusive, total)
        }
    }
}
