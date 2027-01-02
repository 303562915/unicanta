package io.github.samolego.canta.data.community

import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.content.TextContent
import io.ktor.http.headersOf
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class RecommendAppMetadataTest {

    private val jsonHeaders = headersOf(HttpHeaders.ContentType, "application/json")

    @Test
    fun metadataBatchesAnonymousGetParsesAndCachesCanonicalKeys() = runBlocking {
        val requests = mutableListOf<List<String>>()
        val engine = MockEngine { request ->
            assertEquals("/api/v1/recommend-app-meta", request.url.encodedPath)
            assertEquals(HttpMethod.Get, request.method)
            assertNull(request.headers[HttpHeaders.Authorization])
            assertNull(request.headers["X-Canta-Token"])
            val projects = request.url.parameters["projects"].orEmpty()
                .split(",")
                .filter { it.isNotBlank() }
            requests += projects
            assertTrue(projects.size in 1..30)
            val body = projects.joinToString(",", prefix = "{\"projects\":{", postfix = "}}") { url ->
                val escaped = url.replace("\\", "\\\\").replace("\"", "\\\"")
                "\"$escaped\":{\"project\":\"$escaped\",\"latest_version\":\"v1.2.3\"," +
                    "\"prerelease\":false,\"download_count\":7}"
            }
            respond(body, HttpStatusCode.OK, jsonHeaders)
        }
        val repo = PlanRepository(
            client = HttpClient(engine),
            identityToken = { "must-not-be-sent" },
        )
        val inputs = mutableListOf(
            "https://github.com/Acme/Tool/",
            "https://github.com/acme/tool",
        )
        for (i in 1..30) inputs += "https://github.com/example/app-$i"

        val result = assertNotNull(repo.recommendAppMetadata(inputs))
        assertEquals(31, result.size)
        assertEquals(2, requests.size)
        assertEquals(30, requests[0].size)
        assertEquals(1, requests[1].size)
        assertEquals("https://github.com/acme/tool", requests[0].first())
        val tool = assertNotNull(result["https://github.com/acme/tool"])
        assertEquals("https://github.com/acme/tool", tool.project)
        assertEquals("v1.2.3", tool.latestVersion)
        assertFalse(tool.prerelease)
        assertEquals(7L, tool.downloadCount)

        val again = assertNotNull(repo.recommendAppMetadata(listOf("https://github.com/Acme/Tool/")))
        assertEquals(1, again.size)
        assertEquals(7L, assertNotNull(again["https://github.com/acme/tool"]).downloadCount)
        assertEquals(2, requests.size)
    }

    @Test
    fun recordDownloadPostsAuthenticatedEventAndUpdatesCachedCount() = runBlocking {
        var getCalls = 0
        var postCalls = 0
        var postedBody = ""
        val engine = MockEngine { request ->
            when (request.method) {
                HttpMethod.Get -> {
                    getCalls++
                    assertEquals("/api/v1/recommend-app-meta", request.url.encodedPath)
                    assertNull(request.headers[HttpHeaders.Authorization])
                    respond(
                        """{"projects":{"https://github.com/acme/tool":{"project":"https://github.com/acme/tool","latest_version":"v2.0","prerelease":false,"download_count":5}}}""",
                        HttpStatusCode.OK,
                        jsonHeaders,
                    )
                }

                HttpMethod.Post -> {
                    postCalls++
                    assertEquals("/api/v1/recommend-app-meta", request.url.encodedPath)
                    assertEquals("Bearer secret-token", request.headers[HttpHeaders.Authorization])
                    assertEquals("secret-token", request.headers["X-Canta-Token"])
                    postedBody = (request.body as? TextContent)?.text.orEmpty()
                    respond("""{"download_count":6}""", HttpStatusCode.OK, jsonHeaders)
                }

                else -> error("unexpected method ${request.method}")
            }
        }
        val repo = PlanRepository(
            client = HttpClient(engine),
            identityToken = { "secret-token" },
        )
        val initial = assertNotNull(repo.recommendAppMetadata(listOf("https://github.com/Acme/Tool/")))
        assertEquals(5L, assertNotNull(initial["https://github.com/acme/tool"]).downloadCount)

        assertEquals(6L, repo.recordRecommendAppDownload("https://github.com/Acme/Tool/", "event-1"))
        assertEquals(1, postCalls)
        assertEquals(
            """{"project":"https://github.com/acme/tool","event_id":"event-1"}""",
            postedBody,
        )

        val refreshed = assertNotNull(repo.recommendAppMetadata(listOf("https://github.com/acme/tool")))
        assertEquals(6L, assertNotNull(refreshed["https://github.com/acme/tool"]).downloadCount)
        assertEquals(1, getCalls)
    }

    @Test
    fun metadataFailureKeepsOldValuesAndInitialFailureReturnsNull() = runBlocking {
        var fail = false
        val engine = MockEngine {
            if (fail) {
                respond("{\"error\":\"down\"}", HttpStatusCode.ServiceUnavailable, jsonHeaders)
            } else {
                respond(
                    """{"projects":{"https://github.com/acme/tool":{"project":"https://github.com/acme/tool","latest_version":"v3","prerelease":true,"download_count":9}}}""",
                    HttpStatusCode.OK,
                    jsonHeaders,
                )
            }
        }
        val repo = PlanRepository(client = HttpClient(engine))
        val first = assertNotNull(repo.recommendAppMetadata(listOf("https://github.com/acme/tool")))
        assertEquals(9L, assertNotNull(first["https://github.com/acme/tool"]).downloadCount)

        fail = true
        val second = assertNotNull(
            repo.recommendAppMetadata(
                listOf("https://github.com/acme/tool", "https://github.com/acme/other"),
            ),
        )
        assertEquals(9L, assertNotNull(second["https://github.com/acme/tool"]).downloadCount)
        assertNull(second["https://github.com/acme/other"])

        val failingRepo = PlanRepository(
            client = HttpClient(MockEngine { respond("boom", HttpStatusCode.InternalServerError) }),
        )
        assertNull(failingRepo.recommendAppMetadata(listOf("https://github.com/acme/fail")))
    }
}
