package io.github.samolego.canta.data.community

import io.github.samolego.canta.data.imagebed.ImageBed
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.content.TextContent
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PromotionAmbassadorStoreTest {
    private val image = byteArrayOf(0x89.toByte(), 0x50, 0x4e, 0x47)
    private val postUrl = "https://example.com/post/42"
    private val evidenceUrl = "https://example.com/evidence.png"

    private fun store(client: HttpClient) =
        PromotionAmbassadorStore(CommunityRpc(client, identityToken = { "proof" }))

    @Test
    fun inputValidationRejectsOverflowCredentialsAndNonHttpLinks() {
        assertEquals(0, ambassadorCount(""))
        assertEquals(2_000_000_000, ambassadorCount("2000000000"))
        listOf("2000000001", "9999999999999999999", "-1", "1.5", "+1", "１２").forEach {
            assertNull(ambassadorCount(it), it)
        }
        listOf(
            " $postUrl ", "http://example.com/post", "HTTPS://example.com/post?q=one#part",
            "https://example.com/post%20title", "https://example.com:8443/post", "http://127.0.0.1/post",
        ).forEach { assertTrue(validAmbassadorPostUrl(it), it) }
        listOf(
            "example.com/post", "javascript:alert(1)", "https://user:secret@example.com/post", "https://user@example.com/post",
            "https://example.com/line\nbreak", "https://example.com/has space", "https://", "http://",
            "https://?query", "https://#fragment", "http://?query", "http://#fragment", "https:///post", "http:///post",
            "https://example.com/" + "x".repeat(500),
        ).forEach { assertFalse(validAmbassadorPostUrl(it), it) }
    }

    @Test
    fun overviewUsesAuthenticatedRouteWithoutOwnerQueryAndKeepsReviewResults() = runBlocking {
        val client = HttpClient(MockEngine { request ->
            assertEquals(HttpMethod.Get, request.method)
            assertEquals("/api/v1/promotion-ambassadors", request.url.encodedPath)
            assertTrue(request.url.parameters.isEmpty())
            assertEquals("Bearer proof", request.headers[HttpHeaders.Authorization])
            respond("""{"items":[{"id":"42","status":"approved","reviewed_level":2,"review_note":"checked"}],"leaderboard":[{"rank":1,"owner":"7","level":2}],"me":{"rank":1,"owner":"7","level":2},"recent_grants":[{"claim_id":"42","owner":"7","level":2}],"rules":{"other":[{"level":1,"views":10000,"favorites":30,"likes":30}]}}""")
        })
        val overview = assertNotNull(store(client).overview())
        assertEquals(2, overview.items.single().reviewed_level)
        assertEquals("checked", overview.items.single().review_note)
        assertEquals("42", overview.recent_grants.single().claim_id)
        assertEquals(2, overview.me?.level)
        assertEquals(10000, overview.rules["other"]?.single()?.views)
        client.close()
    }

    @Test
    fun malformedSuccessfulOverviewIsNotAnEmptyBoard() = runBlocking {
        val client = HttpClient(MockEngine { respond("{}") })
        val rpc = CommunityRpc(client)
        val store = PromotionAmbassadorStore(rpc)
        assertNull(store.overview())
        assertEquals("invalid_response", store.lastError)
        assertFalse(rpc.lastFailureWasNetwork)
        client.close()
    }

    @Test
    fun invalidSubmissionIsRejectedBeforeUploadingEvidence() = runBlocking {
        var calls = 0
        val client = HttpClient(MockEngine { calls += 1; error("Unexpected upload") })
        val store = store(client)
        assertFalse(store.submit("other", postUrl, image, 2_000_000_001, 0, 0, ""))
        assertEquals("invalid_counts", store.lastError)
        assertFalse(store.submit("other", "file:///post", image, 10001, 0, 0, ""))
        assertEquals("invalid_material", store.lastError)
        assertFalse(store.submit("other", postUrl, byteArrayOf(1), 10001, 0, 0, ""))
        assertEquals("invalid_evidence", store.lastError)
        assertFalse(store.submit("other", postUrl, image, 10001, 0, 0, "x".repeat(501)))
        assertEquals("invalid_note", store.lastError)
        val anonymous = PromotionAmbassadorStore(CommunityRpc(client))
        assertFalse(anonymous.submit("other", postUrl, image, 10001, 0, 0, ""))
        assertEquals("identity_required", anonymous.lastError)
        assertEquals(0, calls)
        client.close()
    }

    @Test
    fun submissionUsesVerifiedEvidenceAndNumericCountsWithoutSelfReportedOwner() = runBlocking {
        var uploads = 0
        var claims = 0
        val client = HttpClient(MockEngine { request ->
            if (request.url.toString() == ImageBed.UPLOAD_URL) {
                uploads += 1
                assertNull(request.headers[HttpHeaders.Authorization])
                respond("""{"code":0,"url":"$evidenceUrl"}""")
            } else {
                claims += 1
                assertEquals(HttpMethod.Post, request.method)
                assertEquals("Bearer proof", request.headers[HttpHeaders.Authorization])
                val payload = Json.parseToJsonElement((request.body as TextContent).text).jsonObject
                assertEquals("other", payload["platform"]?.jsonPrimitive?.content)
                assertEquals(postUrl, payload["post_url"]?.jsonPrimitive?.content)
                assertEquals(evidenceUrl, payload["evidence_url"]?.jsonPrimitive?.content)
                assertEquals(31, payload["likes"]?.jsonPrimitive?.intOrNull)
                assertFalse(payload["likes"]!!.jsonPrimitive.isString)
                assertEquals("details", payload["note"]?.jsonPrimitive?.content)
                assertFalse("owner" in payload)
                respond("""{"ok":true}""", HttpStatusCode.Created)
            }
        })
        assertTrue(store(client).submit("other", " $postUrl ", image, 0, 0, 31, " details "))
        assertEquals(1, uploads)
        assertEquals(1, claims)
        client.close()
    }

    @Test
    fun uploadApplicationFailureDoesNotInventAnEvidenceUrlOrSubmitAClaim() = runBlocking {
        var calls = 0
        val client = HttpClient(MockEngine { request ->
            calls += 1
            assertEquals(ImageBed.UPLOAD_URL, request.url.toString())
            respond("""{"code":1,"msg":"upload refused"}""")
        })
        val store = store(client)
        assertFalse(store.submit("other", postUrl, image, 10001, 0, 0, ""))
        assertEquals("evidence_upload_failed", store.lastError)
        assertEquals(1, calls)
        client.close()
    }

    @Test
    fun duplicateRefusalPreservesTheServerReason() = runBlocking {
        val client = HttpClient(MockEngine { request ->
            if (request.url.toString() == ImageBed.UPLOAD_URL) respond("""{"code":0,"url":"$evidenceUrl"}""")
            else respond("""{"error":"already_pending"}""", HttpStatusCode.Conflict)
        })
        val rpc = CommunityRpc(client, identityToken = { "proof" })
        val store = PromotionAmbassadorStore(rpc)
        assertFalse(store.submit("other", postUrl, image, 10001, 0, 0, ""))
        assertEquals("already_pending", store.lastError)
        assertFalse(rpc.lastFailureWasNetwork)
        client.close()
    }

    @Test
    fun missingRouteAndTransportFailureRemainDistinct() = runBlocking {
        var missing = true
        val client = HttpClient(MockEngine {
            if (missing) respond("not found", HttpStatusCode.NotFound) else error("offline")
        })
        val rpc = CommunityRpc(client)
        val store = PromotionAmbassadorStore(rpc)
        assertNull(store.overview())
        assertTrue(store.functionMissing)
        assertFalse(rpc.lastFailureWasNetwork)
        missing = false
        assertNull(store.overview())
        assertFalse(store.functionMissing)
        assertEquals("network_error", store.lastError)
        assertTrue(rpc.lastFailureWasNetwork)
        client.close()
    }

    @Test
    fun cancellationIsNotTurnedIntoANetworkFailure() = runBlocking {
        val client = HttpClient(MockEngine { throw CancellationException("cancelled") })
        val rpc = CommunityRpc(client)
        var cancelled = false
        try {
            PromotionAmbassadorStore(rpc).overview()
        } catch (_: CancellationException) {
            cancelled = true
        }
        assertTrue(cancelled)
        assertFalse(rpc.lastFailureWasNetwork)
        client.close()
    }

    @Test
    fun cancelledIdentityLookupStopsBeforeEvidenceUpload() = runBlocking {
        var calls = 0
        val client = HttpClient(MockEngine { calls += 1; error("Unexpected upload") })
        val store = PromotionAmbassadorStore(CommunityRpc(client, identityToken = { throw CancellationException("cancelled") }))
        var cancelled = false
        try {
            store.submit("other", postUrl, image, 10001, 0, 0, "")
        } catch (_: CancellationException) {
            cancelled = true
        }
        assertTrue(cancelled)
        assertEquals(0, calls)
        client.close()
    }
}
