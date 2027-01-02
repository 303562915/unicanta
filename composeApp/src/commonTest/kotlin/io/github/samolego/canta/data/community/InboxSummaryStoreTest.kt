package io.github.samolego.canta.data.community

import io.github.samolego.canta.data.AppBlobStorage
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class InboxSummaryStoreTest {
    @Test
    fun restartRestoresOnlyMatchingAccountAndReadPosition() = runBlocking {
        val disk = object : AppBlobStorage {
            var bytes: ByteArray? = null
            override fun read() = bytes
            override suspend fun write(content: ByteArray) { bytes = content }
        }
        val summary = InboxSummary(replies = 2, planHearts = 3)
        assertNull(InboxSummaryStore(disk).read(1L, ""))
        InboxSummaryStore(disk).save(1L, "", summary)
        val restarted = InboxSummaryStore(disk)
        assertEquals(summary, restarted.read(1L, ""))
        assertNull(restarted.read(2L, ""))
        assertNull(restarted.read(1L, "read-later"))
        restarted.save(1L, "", InboxSummary.EMPTY)
        assertEquals(InboxSummary.EMPTY, InboxSummaryStore(disk).read(1L, ""))
        disk.bytes = "{".encodeToByteArray()
        assertNull(InboxSummaryStore(disk).read(1L, ""))
    }
}
