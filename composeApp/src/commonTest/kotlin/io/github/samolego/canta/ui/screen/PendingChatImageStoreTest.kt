package io.github.samolego.canta.ui.screen

import io.github.samolego.canta.testing.MemoryStorage
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PendingChatImageStoreTest {
    @Test
    fun explicitKindOverridesStaleRouteInBothDirections() {
        assertFalse(resolvedChatIsGroup(routeHint = true, kind = "dm"))
        assertTrue(resolvedChatIsGroup(routeHint = false, kind = "group"))
        assertTrue(resolvedChatIsGroup(routeHint = true, kind = null))
        assertFalse(resolvedChatIsGroup(routeHint = false, kind = null))
    }

    @Test
    fun restoredPendingImageKeepsItsLocalIdAndBytes() {
        val legacy = """{"entries":[{"conversationId":12,"bytes":"CQgH"}]}"""
        val store = PendingChatImageStore(MemoryStorage(legacy.encodeToByteArray()))
        val bytes = checkNotNull(store.read(12L))
        assertNull(store.read(13L))
        val restored = pendingChatImage(bytes, "digest", 2L, "10001", "Test")
        assertContentEquals(byteArrayOf(9, 8, 7), restored.bytes)
        assertEquals(-2L, restored.message.id)
        assertEquals("image", restored.message.kind)
        assertEquals("pending-image-2", restored.message.body)
    }

    @Test
    fun olderWritesCannotResurrectAnImageAfterDiscard() = runBlocking {
        val storage = MemoryStorage().apply { yieldOnWrite = true }
        val store = PendingChatImageStore(storage)
        store.write(12L, byteArrayOf(1))
        store.write(13L, byteArrayOf(2))
        store.write(12L, null).join()
        val reopened = PendingChatImageStore(storage)
        assertNull(reopened.read(12L))
        assertContentEquals(byteArrayOf(2), reopened.read(13L))
    }
}
