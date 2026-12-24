package io.github.samolego.canta.data.community

import io.github.samolego.canta.testing.MemoryStorage
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * 收藏更新的判定：第一次只建基线不亮红点；之后新回复 / 新改动才亮；
 * 用户点开那一条才熄灭；慢一步的快照不能把基线倒回去、也不能误报。
 */
class FavoriteUpdateStoreTest {

    private fun version(comments: Int = 0, updatedAt: String = "", fingerprint: Int = 1) =
        FavoriteVersion(comments = comments, updatedAt = updatedAt, fingerprint = fingerprint)

    @Test
    fun firstSightOnlyRecordsBaseline() {
        val store = FavoriteUpdateStore(MemoryStorage())
        assertFalse(store.observe(FavoriteKind.PLAN, 1L, version(comments = 2)))
        assertFalse(store.hasUpdates())
        assertEquals(0, store.updateCount(FavoriteKind.PLAN))
    }

    @Test
    fun aNewReplyMarksOnlyThatEntry() {
        val store = FavoriteUpdateStore(MemoryStorage())
        store.observe(FavoriteKind.PLAN, 1L, version(comments = 2))
        store.observe(FavoriteKind.POST, 7L, version(comments = 0))
        assertTrue(store.observe(FavoriteKind.PLAN, 1L, version(comments = 3)))
        assertTrue(store.isUpdated(FavoriteKind.PLAN, 1L))
        assertFalse(store.isUpdated(FavoriteKind.POST, 7L))
        assertEquals(setOf(1L), store.updatedIds(FavoriteKind.PLAN))
        assertEquals(1, store.updateCount(FavoriteKind.PLAN))
        assertTrue(store.hasUpdates())
    }

    @Test
    fun contentChangeIsAnUpdateWithoutNewReplies() {
        val store = FavoriteUpdateStore(MemoryStorage())
        store.observe(
            FavoriteKind.SHARED_PLAN,
            5L,
            version(comments = 1, updatedAt = "t1", fingerprint = 10),
        )
        assertTrue(
            store.observe(
                FavoriteKind.SHARED_PLAN,
                5L,
                version(comments = 1, updatedAt = "t2", fingerprint = 11),
            ),
        )
        assertTrue(store.isUpdated(FavoriteKind.SHARED_PLAN, 5L))
    }

    @Test
    fun ackClearsTheDotAndSameVersionStaysQuiet() {
        val store = FavoriteUpdateStore(MemoryStorage())
        store.observe(FavoriteKind.PLAN, 1L, version(comments = 2))
        store.observe(FavoriteKind.PLAN, 1L, version(comments = 3))
        store.acknowledge(FavoriteKind.PLAN, 1L, version(comments = 3))
        assertFalse(store.hasUpdates())
        assertFalse(store.observe(FavoriteKind.PLAN, 1L, version(comments = 3)))
        assertTrue(store.observe(FavoriteKind.PLAN, 1L, version(comments = 4)))
    }

    @Test
    fun ackWithAnOlderRowVersionDoesNotReopenTheDot() {
        val store = FavoriteUpdateStore(MemoryStorage())
        store.observe(FavoriteKind.PLAN, 1L, version(comments = 2, fingerprint = 1))
        store.observe(FavoriteKind.PLAN, 1L, version(comments = 3, fingerprint = 2))
        // 收藏页那一行可能是慢一拍的数据：ack 只灭红点，不能把基线拉回旧版本。
        store.acknowledge(FavoriteKind.PLAN, 1L, version(comments = 2, fingerprint = 1))
        assertFalse(store.hasUpdates())
        assertFalse(store.observe(FavoriteKind.PLAN, 1L, version(comments = 3, fingerprint = 2)))
    }

    @Test
    fun aSlowerSnapshotDoesNotLowerTheBaselineOrFakeAnUpdate() {
        val store = FavoriteUpdateStore(MemoryStorage())
        store.observe(FavoriteKind.POST, 9L, version(comments = 5))
        assertFalse(store.observe(FavoriteKind.POST, 9L, version(comments = 3)))
        assertFalse(store.observe(FavoriteKind.POST, 9L, version(comments = 5)))
        assertFalse(store.hasUpdates())
    }

    @Test
    fun appPackageNamesUseStringKeysNotNumericIds() {
        val store = FavoriteUpdateStore(MemoryStorage())
        store.observe(FavoriteKind.APP, "com.example.app", appFavoriteVersion(2))
        assertFalse(store.hasUpdates())
        assertTrue(store.observe(FavoriteKind.APP, "com.example.app", appFavoriteVersion(3)))
        assertEquals(setOf("com.example.app"), store.updatedKeys(FavoriteKind.APP))
        assertTrue(store.updatedIds(FavoriteKind.APP).isEmpty())
        store.acknowledge(FavoriteKind.APP, "com.example.app", appFavoriteVersion(3))
        assertFalse(store.hasUpdates())
    }

    @Test
    fun seeAdvancesTheBaselineAndClearsTheDotInOneStep() {
        val store = FavoriteUpdateStore(MemoryStorage())
        store.observe(FavoriteKind.APP, "com.example.app", appFavoriteVersion(2))
        assertTrue(store.observe(FavoriteKind.APP, "com.example.app", appFavoriteVersion(5)))
        assertTrue(store.hasUpdates())

        store.see(FavoriteKind.APP, "com.example.app", appFavoriteVersion(5))
        assertFalse(store.hasUpdates())
        // 打开页面时已经看到 5 条：下一次检查同样的 5 条不能再亮；涨到 6 条才亮。
        assertFalse(store.observe(FavoriteKind.APP, "com.example.app", appFavoriteVersion(5)))
        assertTrue(store.observe(FavoriteKind.APP, "com.example.app", appFavoriteVersion(6)))
    }

    @Test
    fun forgetAndRetainDropOnlyUnwantedEntries() {
        val store = FavoriteUpdateStore(MemoryStorage())
        store.observe(FavoriteKind.PLAN, 1L, version(comments = 1))
        store.observe(FavoriteKind.PLAN, 2L, version(comments = 1))
        store.observe(FavoriteKind.POST, 1L, version(comments = 1))
        store.observe(FavoriteKind.PLAN, 1L, version(comments = 2))

        store.forget(FavoriteKind.PLAN, 1L)
        assertFalse(store.isUpdated(FavoriteKind.PLAN, 1L))

        store.observe(FavoriteKind.PLAN, 2L, version(comments = 2))
        store.retain(FavoriteKind.PLAN, setOf(2L))
        assertEquals(setOf(2L), store.updatedIds(FavoriteKind.PLAN))

        store.retain(FavoriteKind.PLAN, emptySet())
        assertTrue(store.updatedIds(FavoriteKind.PLAN).isEmpty())
        // 别的形态不受影响（POST 1 那条只建过基线，没亮红点）。
        assertFalse(store.isUpdated(FavoriteKind.POST, 1L))
    }
}
