package io.github.samolego.canta.data.community

import io.github.samolego.canta.data.AppBlobStorage
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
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

                assertEquals(mapOf("old" to 1L), decode(persisted.receive()))
                assertEquals(emptyMap(), decode(persisted.receive()))
            }
        } finally {
            releaseFirstWrite.complete(Unit)
        }
    }

    private fun decode(content: ByteArray): Map<String, Long> =
        Json.parseToJsonElement(content.decodeToString()).jsonObject.getValue("misses").jsonObject
            .mapValues { (_, timestamp) -> timestamp.jsonPrimitive.long }
}
