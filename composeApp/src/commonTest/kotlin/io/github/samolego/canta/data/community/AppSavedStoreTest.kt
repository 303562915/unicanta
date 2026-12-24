package io.github.samolego.canta.data.community

import io.github.samolego.canta.testing.MemoryStorage
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** 收藏应用：最近收藏的在前、重复收藏不占两行、取消后移除、空白包名不收。 */
class AppSavedStoreTest {

    @Test
    fun newestFirstAndTogglingRemovesOrAdds() {
        val store = AppSavedStore(MemoryStorage())
        assertTrue(store.toggleSaved("com.b"))
        assertTrue(store.toggleSaved("com.a"))
        assertEquals(listOf("com.a", "com.b"), store.savedPackages())

        assertFalse(store.toggleSaved("com.b"))
        assertEquals(listOf("com.a"), store.savedPackages())

        assertTrue(store.toggleSaved("com.b"))
        assertEquals(listOf("com.b", "com.a"), store.savedPackages())
        assertEquals(2, store.savedCount())
    }

    @Test
    fun blankPackageIsRejected() {
        val store = AppSavedStore(MemoryStorage())
        assertFalse(store.toggleSaved(" "))
        assertTrue(store.savedPackages().isEmpty())
        assertFalse(store.isSaved(" "))
    }
}
