package io.github.samolego.canta.data.community

import io.github.samolego.canta.testing.MemoryStorage
import kotlin.test.Test
import kotlin.test.assertEquals

/** 重装 / 清数据后从服务端恢复：各收藏 store 的 replaceSaved 去重、保序、滤非法值。 */
class FavoriteRestoreStoresTest {

    @Test
    fun planStoreRestoresCleanIdsInOrder() {
        val store = PlanSavedStore(MemoryStorage())
        store.replaceSaved(listOf(9L, 7L, 9L, 0L, -1L))
        assertEquals(listOf(9L, 7L), store.savedIds())
    }

    @Test
    fun sharedPlanStoreRestoresCleanIdsInOrder() {
        val store = SharedPlanSavedStore(MemoryStorage())
        store.replaceSaved(listOf(3L, 1L, 3L, 0L))
        assertEquals(listOf(3L, 1L), store.savedIds())
    }

    @Test
    fun postStoreRestoresSavedListWithoutTouchingReads() {
        val store = PostReadStore(MemoryStorage())
        store.markRead(42L, 5)
        store.replaceSaved(listOf(7L, 5L, 7L, 0L))
        assertEquals(listOf(7L, 5L), store.savedIds())
        assertEquals(5, store.readMark(42L))
    }

    @Test
    fun appStoreRestoresCleanPackagesInOrder() {
        val store = AppSavedStore(MemoryStorage())
        store.replaceSaved(listOf("com.b", "com.a", "com.b", " ", "com.c"))
        assertEquals(listOf("com.b", "com.a", "com.c"), store.savedPackages())
    }
}
