package io.github.samolego.canta.data.community

import io.github.samolego.canta.data.AppBlobStorage
import io.github.samolego.canta.testing.MemoryStorage
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlin.test.Test
import kotlin.test.assertEquals

class AvatarMissStoreTest {
    @Test
    fun writesLatestSnapshotAfterAnInProgressWrite() = runBlocking {
        val firstWriteStarted = CompletableDeferred<Unit>()
        val releaseFirstWrite = CompletableDeferred<Unit>()
        val persisted = Channel<ByteArray>(Channel.UNLIMITED)
        val storage = object : AppBlobStorage {
            override fun read(): ByteArray? = null

            override suspend fun write(content: ByteArray) {
                if (firstWriteStarted.complete(Unit)) releaseFirstWrite.await()
                persisted.send(content)
            }
        }
        val store = AvatarMissStore(storage)

        try {
            withTimeout(5_000) {
                store.write(mapOf("old" to 1L))
                firstWriteStarted.await()
                store.write(mapOf("new" to 2L))
                store.write(emptyMap())
                releaseFirstWrite.complete(Unit)

                assertEquals(mapOf("old" to 1L), reload(persisted.receive()))
                assertEquals(emptyMap(), reload(persisted.receive()))
            }
        } finally {
            releaseFirstWrite.complete(Unit)
        }
    }

    private fun reload(content: ByteArray): Map<String, Long> = AvatarMissStore(MemoryStorage(content)).read()
}
