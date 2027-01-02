package io.github.samolego.canta.ui.screen

import io.github.samolego.canta.data.community.HyperOSRelease
import io.github.samolego.canta.data.community.HyperOSReviewStore
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.content.TextContent
import io.ktor.http.headersOf
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.test.assertFalse

class HyperOSVersionReviewTest {
    @Test
    fun validatesFullVisibleDraftBeforeSubmittingWithoutSilentlyTruncating() {
        assertEquals(null, hyperOSReviewInputError(5, "字".repeat(500)))
        assertEquals("评价最多500字符，请缩短后再发布", hyperOSReviewInputError(5, "字".repeat(501)))
        assertEquals("请先选择星级", hyperOSReviewInputError(0, "实际体验"))
        assertEquals("请填写实际体验", hyperOSReviewInputError(5, "  "))
    }

    @Test
    fun summaryAndFirmwareIdsShareVersionTargetButDifferentBuildsDoNot() {
        val release = HyperOSRelease(
            id = "summary:venice:stable", title = "小米 18", sourceUrl = "",
            updateVersion = "OS4.0.6.0.XEQCNXM",
        )
        assertEquals(hyperOSVersionReviewTarget(release), hyperOSVersionReviewTarget(release.copy(id = "venice:stable:OS4")))
        assertEquals("OS4.0.6.0.XEQCNXM", hyperOSVersionReviewTarget(release))
        assertFalse(hyperOSVersionReviewTarget(release) == hyperOSVersionReviewTarget(release.copy(updateVersion = "OS4.0.5.0.XEQCNXM")))
    }

    @Test
    fun submitsVersionReviewToExistingSystemEndpointAndReadsItBack() = runBlocking {
        val version = "OS4.0.6.0.XEQCNXM"
        var writes = 0
        val client = HttpClient(MockEngine { request ->
            if (request.method == HttpMethod.Post) {
                writes++
                assertEquals("Bearer test-token", request.headers[HttpHeaders.Authorization])
                val payload = Json.parseToJsonElement((request.body as TextContent).text).jsonObject
                assertEquals("system", payload["targetType"]?.jsonPrimitive?.content)
                assertEquals(version, payload["targetKey"]?.jsonPrimitive?.content)
                assertEquals("实际体验", payload["body"]?.jsonPrimitive?.content)
                assertEquals("5", payload["rating"]?.jsonPrimitive?.content)
                respond("""{"ok":true}""", HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json"))
            } else {
                assertEquals("system", request.url.parameters["type"])
                respond("""{"items":[{"targetType":"system","targetKey":"$version","targetName":"$version","count":1,"rating":5.0,"reviews":[{"id":1,"rating":5,"body":"实际体验"}]}]}""", HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json"))
            }
        })
        try {
            val store = HyperOSReviewStore(client, "https://example.test") { "test-token" }
            assertTrue(store.submit("system", version, version, 5, "实际体验"))
            val summary = store.list("system").orEmpty().single()
            assertEquals(version, summary.targetKey)
            assertEquals("实际体验", summary.reviews.single().body)
            assertEquals(1, writes)
        } finally {
            client.close()
        }
    }
}
