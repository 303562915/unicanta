package io.github.samolego.canta.data.community

import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.content.TextContent
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class ResearchAccessTest {
    private val apps = listOf(ResearchApp("com.example.reader", "阅读器"))

    @Test
    fun statusCheckUsesOnlyIdentityAndRecognizesEachServerState() = runBlocking {
        var status = ""
        val client = HttpClient(MockEngine { request ->
            assertEquals(HttpMethod.Post, request.method)
            assertEquals("/api/v1/research-access", request.url.encodedPath)
            assertEquals("Bearer account", request.headers[HttpHeaders.Authorization])
            assertEquals("{}", (request.body as TextContent).text)
            respond("""{"status":"$status"}""")
        })
        val access = ResearchAccess(client)
        for (expected in ResearchStatus.entries) {
            status = expected.name.lowercase()
            assertEquals(expected, access.fetchResearchStatus("account"))
        }
        client.close()
    }

    @Test
    fun applicationSendsOnlyConsentAndThePreviewedFields() = runBlocking {
        var requests = 0
        val client = HttpClient(MockEngine { request ->
            requests++
            assertEquals(HttpMethod.Post, request.method)
            assertEquals("/api/v1/research-access/apply", request.url.encodedPath)
            assertEquals("Bearer account", request.headers[HttpHeaders.Authorization])
            val payload = (request.body as TextContent).text
            assertEquals(
                Json.parseToJsonElement("""{"consent":true,"apps":[{"packageName":"com.example.reader","name":"阅读器"}]}"""),
                Json.parseToJsonElement(payload),
            )
            respond("""{"status":"pending"}""")
        })
        val access = ResearchAccess(client)
        assertNull(access.fetchResearchStatus(""))
        assertNull(access.submitResearchApplication(" ", apps))
        assertNull(access.submitResearchApplication("account", emptyList()))
        assertEquals(ResearchStatus.PENDING, access.submitResearchApplication("account", apps))
        assertEquals(1, requests)
        client.close()
    }

    @Test
    fun unknownMalformedAndFailedResponsesGrantNoAccess() = runBlocking {
        val client = HttpClient(MockEngine { request ->
            when (request.headers[HttpHeaders.Authorization]) {
                "Bearer unknown" -> respond("""{"status":"unknown"}""")
                "Bearer malformed" -> respond("not JSON")
                else -> respond("""{"status":"approved"}""", HttpStatusCode.Forbidden)
            }
        })
        val access = ResearchAccess(client)
        assertNull(access.fetchResearchStatus("unknown"))
        assertNull(access.fetchResearchStatus("malformed"))
        assertNull(access.submitResearchApplication("blocked", apps))
        client.close()
    }
}
