package io.github.samolego.canta.data.community

import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * 分享方案只走 Cloudflare 边缘：边缘失败时不再回落 Supabase。
 *
 * Supabase 数据面整体 402，旧回落只会多等一趟然后失败；边缘没答就是这一趟没拿到。
 */
class SharedPlanFallbackTest {

    private data class Fixture(
        val store: SharedPlanStore,
        val client: HttpClient,
        val rpcCalls: MutableList<String>,
    )

    private fun fixture(edgeStatus: HttpStatusCode, edgeBody: String): Fixture {
        val rpcCalls = mutableListOf<String>()
        val client = HttpClient(MockEngine { request ->
            if (request.url.host == "unicanta-edge.pages.dev") {
                respond(edgeBody, edgeStatus, headersOf(HttpHeaders.ContentType, "application/json"))
            } else {
                val path = request.url.encodedPath
                rpcCalls += path
                respond("null", HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json"))
            }
        })
        val rpc = CommunityClient(client, identityToken = { "fixture-token" })
        return Fixture(SharedPlanStore(rpc), client, rpcCalls)
    }

    @Test
    fun serviceFailureNeverFallsBackToSupabase() = runBlocking {
        val fixture = fixture(HttpStatusCode.ServiceUnavailable, "{\"error\":\"service_unavailable\"}")
        try {
            assertNull(fixture.store.comments(10))
            assertNull(fixture.store.vote(10, "10001"))
            assertNull(fixture.store.addComment(10, "body"))
            assertTrue(fixture.rpcCalls.isEmpty())
        } finally {
            fixture.client.close()
        }
    }

    @Test
    fun notFoundNeverFallsBackToSupabase() = runBlocking {
        val fixture = fixture(HttpStatusCode.NotFound, "{\"error\":\"not_found\"}")
        try {
            assertNull(fixture.store.comments(10))
            assertNull(fixture.store.vote(10, "10001"))
            assertNull(fixture.store.addComment(10, "body"))
            assertTrue(fixture.rpcCalls.isEmpty())
        } finally {
            fixture.client.close()
        }
    }

    @Test
    fun edgeRefusalIsReportedAndClearedBySuccessfulRequest() = runBlocking {
        var refused = true
        var calls = 0
        val client = HttpClient(MockEngine { request ->
            assertEquals("unicanta-edge.pages.dev", request.url.host)
            calls++
            if (refused) {
                respond(
                    """{"error":"forbidden","message":"只有作者本人能改"}""",
                    HttpStatusCode.Forbidden,
                    headersOf(HttpHeaders.ContentType, "application/json"),
                )
            } else {
                respond("[]", HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json"))
            }
        })
        val store = SharedPlanStore(CommunityClient(client))
        try {
            assertNull(store.comments(10))
            assertEquals("只有作者本人能改", store.lastError)
            refused = false
            assertEquals(emptyList(), store.comments(10))
            assertNull(store.lastError)
            assertEquals(2, calls)
        } finally {
            client.close()
        }
    }

    @Test
    fun edgeSuccessStillParses() = runBlocking {
        val rpcCalls = mutableListOf<String>()
        val client = HttpClient(MockEngine { request ->
            val path = request.url.encodedPath
            val body = when (path) {
                "/api/v1/shared-plans/comments" -> "[]"
                "/api/v1/shared-plans/vote" -> "{\"recommends\":2}"
                "/api/v1/shared-plans/comment" -> "{\"id\":1,\"comments\":2}"
                else -> "null"
            }
            if (request.url.host != "unicanta-edge.pages.dev") rpcCalls += path
            respond(body, HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json"))
        })
        val store = SharedPlanStore(
            CommunityClient(client, identityToken = { "fixture-token" }),
        )
        try {
            assertEquals(emptyList(), store.comments(10))
            assertEquals(2, store.vote(10, "10001"))
            assertEquals(2, store.addComment(10, "body"))
            assertTrue(rpcCalls.isEmpty())
        } finally {
            client.close()
        }
    }
}
