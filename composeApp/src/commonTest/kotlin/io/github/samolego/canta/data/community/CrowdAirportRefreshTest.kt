package io.github.samolego.canta.data.community

import io.github.samolego.canta.data.recommend.AirportListCache
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.mock.respondError
import io.ktor.http.HttpStatusCode
import kotlinx.coroutines.runBlocking
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class CrowdAirportRefreshTest {
    private val viewer = "crowd-refresh-viewer"

    @AfterTest
    fun clearCaches() {
        invalidateSnapshotCache(CROWD_AIRPORT_SNAPSHOT_CACHE_KEY)
        AirportListCache.clear()
    }

    @Test
    fun completeRefreshDropsArchivedRowsAndReflectsEditsAndRestores() = runBlocking {
        var page = """{"items":[{"id":3},{"id":2},{"id":1}]}"""
        val client = HttpClient(MockEngine { respond(page) })
        try {
            val repo = PlanRepository(client)
            assertEquals(3, assertNotNull(repo.crowdAirports(viewer)).size)

            page = """{"items":[{"id":2,"name":"Edited","status":"closed"}]}"""
            val visible = assertNotNull(repo.crowdAirports(viewer))
            assertEquals(2L, visible.single().id)
            assertEquals("Edited", visible.single().name)
            assertEquals("closed", visible.single().status)
            assertEquals(visible, AirportListCache.readCrowd(viewer))

            page = """{"items":[{"id":3},{"id":2}]}"""
            assertEquals(listOf(3L, 2L), assertNotNull(repo.crowdAirports(viewer)).map { it.id })
        } finally {
            client.close()
        }
    }

    @Test
    fun firstFrameRecomputesOwnershipFromPublicRowsAfterViewerChanges() = runBlocking {
        val client = HttpClient(MockEngine {
            respond("""{"items":[{"id":7,"author_id":"$viewer"}]}""")
        })
        try {
            val repo = PlanRepository(client)
            assertTrue(assertNotNull(repo.crowdAirports(viewer)).single().mine)
            assertTrue(repo.cachedCrowdAirports(viewer).single().mine)
            assertFalse(repo.cachedCrowdAirports("another-viewer").single().mine)
        } finally {
            client.close()
        }
    }

    @Test
    fun confirmedEmptyListSurvivesEdgeFailureAndLossOfScreenCache() = runBlocking {
        var page: String? = """{"items":[{"id":7}]}"""
        var mirrorReads = 0
        val client = HttpClient(MockEngine { request ->
            val response = page
            when {
                request.url.encodedPath != "/api/v1/crowd-airports" -> {
                    mirrorReads++
                    respond("""[{"id":7}]""")
                }
                response == null -> respondError(HttpStatusCode.ServiceUnavailable)
                else -> respond(response)
            }
        })
        try {
            val repo = PlanRepository(client)
            assertEquals(7L, assertNotNull(repo.crowdAirports(viewer)).single().id)
            assertEquals(7L, AirportListCache.readCrowd(viewer).single().id)
            page = """{"items":[]}"""
            assertTrue(assertNotNull(repo.crowdAirports(viewer)).isEmpty())
            assertTrue(AirportListCache.readCrowd(viewer).isEmpty())

            page = null
            assertTrue(assertNotNull(repo.crowdAirports(viewer)).isEmpty())
            invalidateSnapshotCache(CROWD_AIRPORT_SNAPSHOT_CACHE_KEY)
            assertTrue(assertNotNull(PlanRepository(client).crowdAirports(viewer)).isEmpty())
            assertEquals(0, mirrorReads)
        } finally {
            client.close()
        }
    }

    @Test
    fun emptyMirrorStopsFallbackToOlderSnapshots() = runBlocking {
        clearCaches()
        var mirrorReads = 0
        val client = HttpClient(MockEngine { request ->
            if (request.url.encodedPath == "/api/v1/crowd-airports") {
                respondError(HttpStatusCode.ServiceUnavailable)
            } else {
                mirrorReads++
                respond(if (mirrorReads == 1) "[]" else """[{"id":7}]""")
            }
        })
        try {
            assertTrue(assertNotNull(PlanRepository(client).crowdAirports(viewer)).isEmpty())
            assertEquals(1, mirrorReads)
        } finally {
            client.close()
        }
    }

    @Test
    fun failedSecondPageKeepsLastCompleteList() = runBlocking {
        var refreshing = false
        var secondPageRequested = false
        val client = HttpClient(MockEngine { request ->
            when {
                !refreshing -> respond("""{"items":[{"id":2},{"id":1}]}""")
                request.url.parameters["before"] == "4" -> {
                    secondPageRequested = true
                    respondError(HttpStatusCode.ServiceUnavailable)
                }
                else -> respond("""{"items":[{"id":4}],"nextBefore":"4"}""")
            }
        })
        try {
            val repo = PlanRepository(client)
            val previous = assertNotNull(repo.crowdAirports(viewer))
            assertEquals(listOf(2L, 1L), previous.map { it.id })
            refreshing = true
            assertEquals(previous, repo.crowdAirports(viewer))
            assertTrue(secondPageRequested)
            assertEquals(previous, AirportListCache.readCrowd(viewer))
        } finally {
            client.close()
        }
    }
}
