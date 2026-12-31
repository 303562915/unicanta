package io.github.samolego.canta.ui.screen

import io.github.samolego.canta.data.cache.ScreenCache
import io.github.samolego.canta.data.community.SharedPlan
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PageSnapshotTest {
    @Test
    fun freshForOneMinuteOnly() {
        assertFalse(pageSnapshotFresh(0L, 1L))
        assertFalse(pageSnapshotFresh(100L, 99L))
        assertTrue(pageSnapshotFresh(100L, 100L))
        assertTrue(pageSnapshotFresh(100L, 60_099L))
        assertFalse(pageSnapshotFresh(100L, 60_100L))
    }

    @Test
    fun onlyNumericAccountIdsGetPrivateCacheSlots() {
        for (id in listOf("", "0", "-42", "nickname", "unbound-device")) {
            assertNull(sharedPlanListCacheKey(id))
        }
        assertNotEquals(sharedPlanListCacheKey("315"), sharedPlanListCacheKey("316"))
    }

    @Test
    fun encodedSnapshotRestoresPersonalVoteAndEmptyLists() {
        val key = "test:pages:shared-list"
        val slot = ScreenCache.versioned(key)
        try {
            for (rows in listOf(emptyList(), listOf(SharedPlan(id = 9L, mine = true)))) {
                val snapshot = SharedPlanListSnapshot(rows, 10_000L)
                ScreenCache.put(key, snapshot)
                assertNotNull(ScreenCache.texts[slot])
                // Simulate a cold read: only the serialized disk representation remains.
                ScreenCache.entries.remove(slot)
                assertEquals(snapshot, ScreenCache.get<SharedPlanListSnapshot>(key))
                ScreenCache.remove(key)
                assertNull(ScreenCache.get<SharedPlanListSnapshot>(key))
            }
        } finally {
            ScreenCache.remove(key)
        }
    }
}
