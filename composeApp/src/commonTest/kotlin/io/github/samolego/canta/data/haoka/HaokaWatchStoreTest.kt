package io.github.samolego.canta.data.haoka

import io.github.samolego.canta.data.AppBlobStorage
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpStatusCode
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class HaokaWatchStoreTest {
    @Test
    fun failedRefreshDoesNotReplaceNewerResultsWithStaleDiskData() = runBlocking {
        val disk = object : AppBlobStorage {
            override fun read() = """{"savedAt":0,"updates":{"events":[{"productId":"old"}]}}""".encodeToByteArray()
            override suspend fun write(content: ByteArray) { error("disk full") }
        }
        var online = true
        val client = HttpClient(MockEngine {
            if (online) respond("""{"updates":[{"productId":"new"}],"recentNew":[]}""", HttpStatusCode.OK)
            else respond("", HttpStatusCode.ServiceUnavailable)
        })
        try {
            val store = HaokaWatchStore(client, updatesStorage = disk)
            assertEquals("new", store.loadUpdates()?.events?.single()?.productId)
            online = false
            assertNull(store.loadUpdates(forceRefresh = true))
            val reopened = HaokaWatchStore(client, updatesStorage = disk)
            assertEquals("old", reopened.loadUpdates()?.events?.single()?.productId)
        } finally {
            client.close()
        }
    }
}
