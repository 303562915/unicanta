package io.github.samolego.canta.data.community

import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockEngineConfig
import io.ktor.client.engine.mock.MockRequestHandler
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class PublicSnapshotAdapterConcurrencyTest {
    private val jsonHeaders = headersOf(HttpHeaders.ContentType, "application/json")

    private fun mockClient(dispatcher: CoroutineDispatcher, handler: MockRequestHandler): HttpClient =
        HttpClient(MockEngine(MockEngineConfig().apply {
            this.dispatcher = dispatcher
            addHandler(handler)
        }))

    private fun adapter(
        client: HttpClient,
        totalBudgetMs: Long = 500L,
        token: suspend () -> String = { "" },
        viewer: () -> String = { "" },
        readCache: (String) -> List<Long>? = { null },
        writeCache: (String, List<Long>) -> Unit = { _, _ -> },
    ): PublicSnapshotAdapter<Long> = PublicSnapshotAdapter(
        client = client,
        baseUrl = "https://edge.test",
        route = "/api/v1/plans",
        enabled = { true },
        readCache = readCache,
        writeCache = writeCache,
        decodePage = { text -> snapshotItems(text)?.map { row -> row.snapshotLong("id") } },
        combine = { older, newer -> older + newer },
        token = token,
        viewer = viewer,
        totalBudgetMs = totalBudgetMs,
    )

    private fun page(id: Long): String = """{"items":[{"id":$id}],"nextBefore":null}"""

    @Test
    fun ordinaryRefreshStillReportsBusyWithoutQueueing() = runTest {
        val started = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        var requestCount = 0
        val client = mockClient(StandardTestDispatcher(testScheduler)) {
            requestCount += 1
            started.complete(Unit)
            release.await()
            respond(page(1L), HttpStatusCode.OK, jsonHeaders)
        }
        val adapter = adapter(client)
        try {
            val first = async { adapter.refreshDetailed() }
            started.await()

            assertEquals(SnapshotRefreshDetailed.Busy, adapter.refreshDetailed())
            assertEquals(1, requestCount)

            release.complete(Unit)
            assertEquals(SnapshotRefreshDetailed.Success(listOf(1L)), first.await())
        } finally {
            client.close()
        }
    }

    @Test
    fun selectedOwnersWaitForTheirOwnRowsWithoutTouchingViewerCaches() = runTest {
        val started = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        val requestedOwners = mutableListOf<String>()
        val client = mockClient(StandardTestDispatcher(testScheduler)) { request ->
            val owner = request.url.parameters["owner"].orEmpty()
            requestedOwners += owner
            if (owner == "10001") {
                started.complete(Unit)
                release.await()
            }
            respond(page(owner.toLong()), HttpStatusCode.OK, jsonHeaders)
        }
        val adapter = adapter(
            client = client,
            viewer = { error("selected reads must not resolve viewer caches") },
            readCache = { error("selected reads must not read caches") },
            writeCache = { _, _ -> error("selected reads must not write caches") },
        )
        try {
            val first = async { adapter.refreshSelected(extraParams = mapOf("owner" to "10001")) }
            started.await()
            val second = async { adapter.refreshSelected(extraParams = mapOf("owner" to "10002")) }
            runCurrent()

            assertFalse(second.isCompleted)
            assertEquals(listOf("10001"), requestedOwners)

            release.complete(Unit)
            assertEquals(listOf(10001L), first.await())
            assertEquals(listOf(10002L), second.await())
            assertEquals(listOf("10001", "10002"), requestedOwners)
        } finally {
            client.close()
        }
    }

    @Test
    fun selectedLockWaitAndFetchShareOneTotalBudget() = runTest {
        val requestedOwners = mutableListOf<String>()
        val client = mockClient(StandardTestDispatcher(testScheduler)) { request ->
            val owner = request.url.parameters["owner"].orEmpty()
            requestedOwners += owner
            delay(if (owner == "10001") 400L else 200L)
            respond(page(owner.toLong()), HttpStatusCode.OK, jsonHeaders)
        }
        val adapter = adapter(client)
        try {
            val first = async { adapter.refreshSelected(extraParams = mapOf("owner" to "10001")) }
            runCurrent()
            val second = async { adapter.refreshSelected(extraParams = mapOf("owner" to "10002")) }
            runCurrent()

            advanceTimeBy(400L)
            runCurrent()
            assertEquals(listOf(10001L), first.await())
            assertFalse(second.isCompleted)

            advanceTimeBy(100L)
            runCurrent()
            assertNull(second.await())
            assertEquals(500L, testScheduler.currentTime)
            assertEquals(listOf("10001", "10002"), requestedOwners)
        } finally {
            client.close()
        }
    }

    @Test
    fun selectedCredentialLookupConsumesTheSameBudget() = runTest {
        var slowToken = true
        var requestCount = 0
        val client = mockClient(StandardTestDispatcher(testScheduler)) { request ->
            requestCount += 1
            assertEquals("Bearer owner-proof", request.headers[HttpHeaders.Authorization])
            respond(page(10003L), HttpStatusCode.OK, jsonHeaders)
        }
        val adapter = adapter(client, token = {
            if (slowToken) delay(600L)
            "owner-proof"
        })
        try {
            assertNull(adapter.refreshSelected(extraParams = mapOf("owner" to "10003")))
            assertEquals(500L, testScheduler.currentTime)
            assertEquals(0, requestCount)

            slowToken = false
            assertEquals(listOf(10003L), adapter.refreshSelected(extraParams = mapOf("owner" to "10003")))
            assertEquals(1, requestCount)
        } finally {
            client.close()
        }
    }

    @Test
    fun cancellingASelectedWaiterDoesNotUnlockTheActiveRequest() = runTest {
        val started = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        val requestedOwners = mutableListOf<String>()
        val client = mockClient(StandardTestDispatcher(testScheduler)) { request ->
            val owner = request.url.parameters["owner"].orEmpty()
            requestedOwners += owner
            if (owner == "10001") {
                started.complete(Unit)
                release.await()
            }
            respond(page(owner.toLong()), HttpStatusCode.OK, jsonHeaders)
        }
        val adapter = adapter(client)
        try {
            val active = async { adapter.refreshSelected(extraParams = mapOf("owner" to "10001")) }
            started.await()
            val waiter = async { adapter.refreshSelected(extraParams = mapOf("owner" to "10002")) }
            runCurrent()
            assertFalse(waiter.isCompleted)

            waiter.cancelAndJoin()
            assertTrue(waiter.isCancelled)
            assertEquals(SnapshotRefreshDetailed.Busy, adapter.refreshDetailed())

            release.complete(Unit)
            assertEquals(listOf(10001L), active.await())
            assertEquals(listOf(10003L), adapter.refreshSelected(extraParams = mapOf("owner" to "10003")))
            assertEquals(listOf("10001", "10003"), requestedOwners)
        } finally {
            client.close()
        }
    }

    @Test
    fun cancellingAnActiveSelectedRequestReleasesItsLock() = runTest {
        val started = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        val client = mockClient(StandardTestDispatcher(testScheduler)) { request ->
            val owner = request.url.parameters["owner"].orEmpty()
            if (owner == "10001") {
                started.complete(Unit)
                release.await()
            }
            respond(page(owner.toLong()), HttpStatusCode.OK, jsonHeaders)
        }
        val adapter = adapter(client)
        try {
            val active = async { adapter.refreshSelected(extraParams = mapOf("owner" to "10001")) }
            started.await()

            active.cancelAndJoin()
            assertTrue(active.isCancelled)
            assertEquals(listOf(10002L), adapter.refreshSelected(extraParams = mapOf("owner" to "10002")))
        } finally {
            client.close()
        }
    }
}
