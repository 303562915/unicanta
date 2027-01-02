package io.github.samolego.canta.data.community

import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.mock.respondError
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * 聊天域与聊天页用到的社交资料只走 Cloudflare 边缘：边缘失败时不再回落 Supabase。
 *
 * 回归背景：Supabase 数据面整体 402，旧回落会把一次边缘失败变成一次 `exceed_egress_quota`，
 * 顺带点亮全局的「本月出口流量已用尽」提示。
 */
class ChatEdgeOnlyTest {

    private val jsonHeaders = headersOf(HttpHeaders.ContentType, "application/json")

    @Test
    fun conversationRefreshDistinguishesOfflineFromAuthoritativeEmpty() = runBlocking {
        val offline = repository(MockEngine { throw IllegalStateException("offline") })
        assertNull(offline.conversationsForOrNull("10001"))
        fun reply(body: String) = repository(MockEngine { respond(body, HttpStatusCode.OK, jsonHeaders) })
        assertNull(reply("{}").conversationsForOrNull("10001"))
        assertNull(reply("not-json").conversationsForOrNull("10001"))
        assertEquals(emptyList<Conversation>(), reply("[]").conversationsForOrNull("10001"))
        assertEquals(12L, reply("""[{"id":12,"kind":"group"}]""").conversationsForOrNull("10001")?.single()?.id)
    }

    private fun repository(engine: MockEngine): SocialRepository =
        SocialRepository(
            client = HttpClient(engine),
            baseUrl = "https://supabase.test/rest/v1/rpc/",
            apiKey = "test-key",
            identityToken = { "token-1234567890" },
        )

    @Test
    fun chatCallDoesNotFallBackToSupabaseWhenEdgeFails() = runBlocking {
        var edgeCalls = 0
        var supabaseCalls = 0
        val engine = MockEngine { request ->
            if (request.url.encodedPath == "/api/v1/chat") {
                edgeCalls++
                respond(
                    """{"error":"service_unavailable","message":"读聊天数据失败，稍后再试"}""",
                    HttpStatusCode.ServiceUnavailable,
                    jsonHeaders,
                )
            } else {
                supabaseCalls++
                respondError(HttpStatusCode.PaymentRequired)
            }
        }
        val repo = repository(engine)

        assertNull(repo.sendMessage("10001", 12L, "hi"))
        assertEquals(1, edgeCalls)
        assertEquals(0, supabaseCalls, "聊天只走边缘，不再回落 Supabase")
        assertEquals("读聊天数据失败，稍后再试", repo.lastError)
        assertFalse(repo.lastFailureWasNetwork)
    }

    @Test
    fun chatCallStillParsesEdgeSuccess() = runBlocking {
        var supabaseCalls = 0
        val engine = MockEngine { request ->
            if (request.url.encodedPath == "/api/v1/chat") {
                respond(
                    """{"id":101,"sender":"10001","body":"hi","created_at":"2026-12-26T00:00:00Z"}""",
                    HttpStatusCode.OK,
                    jsonHeaders,
                )
            } else {
                supabaseCalls++
                respondError(HttpStatusCode.PaymentRequired)
            }
        }
        val repo = repository(engine)

        val message = assertNotNull(repo.sendMessage("10001", 12L, "hi"))
        assertEquals(101L, message.id)
        assertEquals("hi", message.body)
        assertEquals(0, supabaseCalls)
        assertNull(repo.lastError)
    }

    @Test
    fun userProfileDoesNotFallBackToSupabaseWhenEdgeFails() = runBlocking {
        var edgeCalls = 0
        var supabaseCalls = 0
        val engine = MockEngine { request ->
            if (request.url.encodedPath == "/api/v1/user-profile") {
                edgeCalls++
                respond("""{"error":"rate_limited"}""", HttpStatusCode.TooManyRequests, jsonHeaders)
            } else {
                supabaseCalls++
                respondError(HttpStatusCode.PaymentRequired)
            }
        }
        val repo = repository(engine)

        val result = repo.userProfileResult("10002", "10001")
        assertTrue(result is UserProfileResult.Failed)
        assertEquals(1, edgeCalls)
        assertEquals(0, supabaseCalls, "主页资料只走边缘，不再回落 user_profile")
        assertNotNull(repo.lastError)
        assertFalse(repo.lastFailureWasNetwork)
    }

    @Test
    fun failedChatImageUploadNeverRegistersAnUnverifiedImageUrl() = runBlocking {
        val requests = mutableListOf<HttpMethod>()
        val engine = MockEngine { request ->
            requests += request.method
            respondError(HttpStatusCode.NotFound)
        }
        val repo = repository(engine)

        assertNull(
            repo.reuseOrUploadChatImage(
                conversationId = 12L,
                day = "2026-12-31",
                digest = "a".repeat(64),
                bytes = byteArrayOf(1, 2, 3),
                recentImageUrls = emptyList(),
            ),
        )
        assertEquals(listOf(HttpMethod.Head, HttpMethod.Post, HttpMethod.Head), requests)
    }

    @Test
    fun refusalNoLongerRaisesQuotaNotice() {
        BackendHealth.reportUnreachable()
        assertTrue(BackendHealth.suspicion.value)

        BackendHealth.reportRefusal()

        assertFalse(BackendHealth.suspicion.value)
        assertFalse(BackendHealth.networkTrouble.value)
    }
}
