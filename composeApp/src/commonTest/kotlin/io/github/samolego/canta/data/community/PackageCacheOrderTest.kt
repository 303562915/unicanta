package io.github.samolego.canta.data.community

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PackageCacheOrderTest {
    @Test
    fun readsAndReplacementsKeepEntriesRecent() {
        fun put(i: Int, value: Int = i) {
            LevelFixCache.put("order.$i", listOf(LevelFix(agrees = value)))
            StampCache.put("order.$i", StampSummary(appliedVotes = value))
        }
        fun checkValue(i: Int, value: Int) {
            assertEquals(value, LevelFixCache.get("order.$i").single().agrees)
            assertEquals(value, StampCache.get("order.$i")?.appliedVotes)
        }
        repeat(64) { put(it) }
        checkValue(0, 0)
        put(1, 100)
        put(64)
        assertTrue(LevelFixCache.get("order.2").isEmpty())
        assertNull(StampCache.get("order.2"))
        checkValue(0, 0)
        checkValue(1, 100)
        checkValue(64, 64)
    }
}
