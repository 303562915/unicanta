package io.github.samolego.canta.data.community

import io.github.samolego.canta.testing.MemoryStorage
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** 收藏机场：最近收藏的在前、取消后移除、非法编号不收。 */
class AirportSavedStoreTest {

    @Test
    fun newestFirstAndTogglingRemoves() {
        val store = AirportSavedStore(MemoryStorage())
        assertTrue(store.toggleSaved(7L))
        assertTrue(store.toggleSaved(9L))
        assertEquals(listOf(9L, 7L), store.savedIds())
        assertFalse(store.toggleSaved(7L))
        assertEquals(listOf(9L), store.savedIds())
        assertFalse(store.toggleSaved(0L))
    }

    @Test
    fun replaceSavedRestoresCleanIdsInOrder() {
        val store = AirportSavedStore(MemoryStorage())
        store.replaceSaved(listOf(9L, 7L, 9L, 0L, -3L))
        assertEquals(listOf(9L, 7L), store.savedIds())
        assertEquals(2, store.savedCount())
        assertTrue(store.isSaved(7L))
    }

    @Test
    fun mailPrefsDefaultOnAndCanBeMuted() {
        val prefs = FavoriteMailPrefs(MemoryStorage())
        val key = "${MAIL_PREF_APP_PREFIX}com.example.app"
        assertTrue(prefs.isEnabled(key))
        assertTrue(prefs.setEnabled(key, false))
        assertFalse(prefs.isEnabled(key))
        // 别的收藏不受影响。
        assertTrue(prefs.isEnabled("${MAIL_PREF_AIRPORT_PREFIX}7"))
        assertTrue(prefs.setEnabled(key, true))
        assertTrue(prefs.isEnabled(key))
    }
}
