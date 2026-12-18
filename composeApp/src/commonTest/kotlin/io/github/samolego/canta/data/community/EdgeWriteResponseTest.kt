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

class EdgeWriteResponseTest {

    @Test
    fun postJsonResponsePreservesHttpStatusAndBody() = runBlocking {
        val body = "{\"error\":\"not_found\"}"
        val client = HttpClient(MockEngine {
            respond(body, HttpStatusCode.NotFound, headersOf(HttpHeaders.ContentType, "application/json"))
        })
        val edge = EdgeWrite(client, "https://edge.test")

        val response = edge.postJsonResponse("/api/v1/shared-plans/comments", "{}")

        assertEquals(404, response?.statusCode)
        assertEquals(body, response?.body)
        client.close()
    }

    @Test
    fun postJsonRetainsExistingNonSuccessAsNullBehavior() = runBlocking {
        val client = HttpClient(MockEngine {
            respond("{\"error\":\"not_found\"}", HttpStatusCode.NotFound)
        })
        val edge = EdgeWrite(client, "https://edge.test")

        assertNull(edge.postJson("/api/v1/shared-plans/comments", "{}"))
        client.close()
    }

    @Test
    fun postJsonResponseReturnsNullWhenTransportFails() = runBlocking {
        val client = HttpClient(MockEngine { error("fixture network failure") })
        val edge = EdgeWrite(client, "https://edge.test")

        assertNull(edge.postJsonResponse("/api/v1/shared-plans/vote", "{}"))
        client.close()
    }

    @Test
    fun postJsonResponseRetainsServerStatusForCallerFallbackDecision() = runBlocking {
        val client = HttpClient(MockEngine {
            respond("{\"error\":\"service_unavailable\"}", HttpStatusCode.ServiceUnavailable)
        })
        val edge = EdgeWrite(client, "https://edge.test")

        assertEquals(503, edge.postJsonResponse("/api/v1/shared-plans/vote", "{}")?.statusCode)
        client.close()
    }
}
