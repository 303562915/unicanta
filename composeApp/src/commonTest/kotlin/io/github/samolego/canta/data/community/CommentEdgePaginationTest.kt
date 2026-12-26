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
import kotlin.test.assertNotNull

class CommentEdgePaginationTest {

    @Test
    fun readsEveryEdgeCursorPageWithoutSupabaseFallback() = runBlocking {
        val requests = mutableListOf<Pair<String, String?>>()
        val engine = MockEngine { request ->
            val before = request.url.parameters["before"]
            requests += request.url.encodedPath to before
            val body = if (before == null) {
                """{"items":[{"id":"2","body":"new","createdAt":"2026-12-26T00:00:02Z"}],"nextBefore":"cursor-1"}"""
            } else {
                """{"items":[{"id":"1","body":"old","createdAt":"2026-12-26T00:00:01Z"}],"nextBefore":null}"""
            }
            respond(body, HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json"))
        }
        val reader = CommentEdgeRead(HttpClient(engine), "https://edge.test")

        val comments = assertNotNull(reader.comments("plan", "42", limit = 1))

        assertEquals(listOf(2L, 1L), comments.map { it.id })
        assertEquals(listOf("new", "old"), comments.map { it.body })
        assertEquals(2, requests.size)
        assertEquals("/api/v1/comments" to null, requests[0])
        assertEquals("/api/v1/comments" to "cursor-1", requests[1])
    }
}
