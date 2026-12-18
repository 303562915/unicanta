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
                val body = when (path) {
                    "/shared_plan_comments" -> "[]"
                    "/shared_plan_vote" -> "{\"recommends\":2}"
                    "/shared_plan_comment" -> "{\"id\":1,\"comments\":2}"
                    else -> "null"
                }
                respond(body, HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json"))
            }
        })
        val rpc = CommunityRpc(client, baseUrl = "https://rpc.test/", identityToken = { "fixture-token" })
        return Fixture(SharedPlanStore(rpc), client, rpcCalls)
    }

    @Test
    fun privateCommentsDoNotFallbackOnServiceFailure() = runBlocking {
        val fixture = fixture(HttpStatusCode.ServiceUnavailable, "{\"error\":\"service_unavailable\"}")
        try {
            assertNull(fixture.store.comments(10))
            assertTrue(fixture.rpcCalls.isEmpty())
        } finally {
            fixture.client.close()
        }
    }

    @Test
    fun explicitlyPublicCommentsMayFallbackOnServiceFailure() = runBlocking {
        val fixture = fixture(HttpStatusCode.ServiceUnavailable, "{\"error\":\"service_unavailable\"}")
        try {
            assertEquals(emptyList(), fixture.store.comments(10, allowRpcFallback = true))
            assertEquals(listOf("/shared_plan_comments"), fixture.rpcCalls)
        } finally {
            fixture.client.close()
        }
    }

    @Test
    fun privateNotFoundNeverFallsBackEvenWhenCallerAllowsPublicFallback() = runBlocking {
        val fixture = fixture(HttpStatusCode.NotFound, "{\"error\":\"not_found\"}")
        try {
            assertNull(fixture.store.comments(10, allowRpcFallback = true))
            assertTrue(fixture.rpcCalls.isEmpty())
        } finally {
            fixture.client.close()
        }
    }

    @Test
    fun votesAndCommentWritesFailClosedUnlessCallerAllowsPublicFallback() = runBlocking {
        val fixture = fixture(HttpStatusCode.ServiceUnavailable, "{\"error\":\"service_unavailable\"}")
        try {
            assertNull(fixture.store.vote(10, "10001"))
            assertNull(fixture.store.addComment(10, "body"))
            assertTrue(fixture.rpcCalls.isEmpty())

            assertEquals(2, fixture.store.vote(10, "10001", allowRpcFallback = true))
            assertEquals(2, fixture.store.addComment(10, "body", allowRpcFallback = true))
            assertEquals(listOf("/shared_plan_vote", "/shared_plan_comment"), fixture.rpcCalls)
        } finally {
            fixture.client.close()
        }
    }
}
