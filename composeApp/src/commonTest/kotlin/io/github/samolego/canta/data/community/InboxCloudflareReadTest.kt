package io.github.samolego.canta.data.community

import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.mock.respondError
import io.ktor.client.request.HttpRequestData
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

/** CF-only regressions for the inbox page and its four independent unread cursors. */
class InboxCloudflareReadTest {

    private val jsonHeaders = headersOf(HttpHeaders.ContentType, "application/json")
    private val edgeHost = "unicanta-edge.pages.dev"
    private val fixtureToken = "fixture-token-not-a-secret"
    private val t1 = "2026-12-18T08:00:00.000001Z"
    private val t2 = "2026-12-18T08:00:01.000002Z"
    private val t3 = "2026-12-18T08:00:02.000003Z"
    private val t4 = "2026-12-18T08:00:03.000004Z"

    @Test
    fun inboxPageGetsCloudflareArrayWithAllKindsAuthAndNewestFirstOrder() = runBlocking {
        val pageQueries = mutableListOf<Map<String, String>>()
        val authHeaders = mutableListOf<Pair<String?, String?>>()
        val requests = mutableListOf<String>()
        val engine = MockEngine { request ->
            requests += "${request.method.value}://${request.url.host}${request.url.encodedPath}"
            pageQueries += inboxPageParameters(request)
            authHeaders += request.headers[HttpHeaders.Authorization] to request.headers["X-Canta-Token"]
            val items = "${inboxItem("plan_heart", 4, t4)},${inboxItem("comment_heart", 3, t3)}," +
                "${inboxItem("plan_comment", 2, t2)},${inboxItem("reply", 1, t1)}"
            respond(
                inboxPageJson(items, replyCount = 1, planCommentCount = 1, commentHeartCount = 1, planHeartCount = 1, hasMore = false),
                HttpStatusCode.OK,
                jsonHeaders,
            )
        }
        var identityCalls = 0
        val repository = PlanRepository(
            client = HttpClient(engine),
            identityToken = {
                identityCalls++
                fixtureToken
            },
        )

        val page = assertNotNull(repository.inboxPage("owner", offset = 7, perSource = 1))
        assertEquals(listOf(4L, 3L, 2L, 1L), page.items.map { it.id })
        assertEquals(
            listOf(InboxKind.PLAN_HEART, InboxKind.COMMENT_HEART, InboxKind.PLAN_COMMENT, InboxKind.REPLY),
            page.items.map { it.kind },
        )
        assertTrue(page.hasMore, "hasMore is derived from source_counts >= perSource, not the envelope has_more field")
        assertEquals(1, identityCalls)
        assertEquals(
            mapOf("kind" to "reply,plan_comment,comment_heart,plan_heart", "per_source" to "1", "offset" to "7"),
            pageQueries.single(),
        )
        assertEquals(listOf("GET://$edgeHost/api/v1/inbox"), requests)
        assertEquals(listOf<Pair<String?, String?>>("Bearer $fixtureToken" to fixtureToken), authHeaders)
    }

    @Test
    fun inboxPageWithAnExplicitTokenUsesItInsteadOfIdentityFallback() = runBlocking {
        var identityCalls = 0
        val authHeaders = mutableListOf<Pair<String?, String?>>()
        val engine = MockEngine { request ->
            authHeaders += request.headers[HttpHeaders.Authorization] to request.headers["X-Canta-Token"]
            respond(inboxPageJson("", hasMore = false), HttpStatusCode.OK, jsonHeaders)
        }
        val repository = PlanRepository(
            client = HttpClient(engine),
            identityToken = {
                identityCalls++
                "identity-token"
            },
        )

        assertTrue(assertNotNull(repository.inboxPage("owner", fixtureToken)).items.isEmpty())
        assertEquals(0, identityCalls)
        assertEquals(listOf<Pair<String?, String?>>("Bearer $fixtureToken" to fixtureToken), authHeaders)
    }

    @Test
    fun successfulEmptyCloudflarePageIsAnEmptyPageNotNull() = runBlocking {
        val paths = mutableListOf<String>()
        val unexpectedRequests = mutableListOf<String>()
        val engine = MockEngine { request ->
            if (request.url.host != edgeHost || request.method != HttpMethod.Get ||
                request.url.encodedPath != "/api/v1/inbox"
            ) {
                unexpectedRequests += "${request.method.value}://${request.url.host}${request.url.encodedPath}"
                respondError(HttpStatusCode.BadRequest)
            } else {
                paths += request.url.encodedPath
                respond(inboxPageJson("", hasMore = false), HttpStatusCode.OK, jsonHeaders)
            }
        }

        val page = PlanRepository(HttpClient(engine)).inboxPage("owner", fixtureToken)

        assertNotNull(page)
        assertTrue(page.items.isEmpty())
        assertFalse(page.hasMore)
        assertEquals(listOf("/api/v1/inbox"), paths)
        assertTrue(unexpectedRequests.isEmpty())
    }

    @Test
    fun summarySendsTheFourCanonicalSeenParametersAndUsesIdentityTokenWhenBlank() = runBlocking {
        val capturedQueries = mutableListOf<Map<String, String>>()
        val capturedQueryNames = mutableListOf<Set<String>>()
        val authHeaders = mutableListOf<Pair<String?, String?>>()
        val unexpectedRequests = mutableListOf<String>()
        val engine = MockEngine { request ->
            if (request.url.host != edgeHost || request.method != HttpMethod.Get ||
                request.url.encodedPath != "/api/v1/inbox-summary"
            ) {
                unexpectedRequests += "${request.method.value}://${request.url.host}${request.url.encodedPath}"
                respondError(HttpStatusCode.BadRequest)
            } else {
                capturedQueries += seenParameters(request)
                capturedQueryNames += request.url.parameters.names()
                authHeaders += request.headers[HttpHeaders.Authorization] to request.headers["X-Canta-Token"]
                respond(summaryJson(replies = 1, planComments = 2, commentHearts = 2, planHearts = 2), HttpStatusCode.OK, jsonHeaders)
            }
        }
        var identityCalls = 0
        val repository = PlanRepository(
            client = HttpClient(engine),
            identityToken = {
                identityCalls++
                fixtureToken
            },
        )
        val allCursors = InboxCursors.EMPTY
            .put(InboxKind.REPLY, t1)
            .put(InboxKind.PLAN_COMMENT, t2)
            .put(InboxKind.COMMENT_HEART, t3)
            .put(InboxKind.PLAN_HEART, t4)
        val partialCursors = InboxCursors.EMPTY
            .put(InboxKind.REPLY, t4)
            .put(InboxKind.COMMENT_HEART, t2)

        val summary = assertNotNull(repository.inboxSummary("owner", seenAt = allCursors.encode()))
        assertEquals(1, summary.replies)
        assertEquals(2, summary.planComments)
        assertEquals(2, summary.commentHearts)
        assertEquals(2, summary.planHearts)
        assertNotNull(repository.inboxSummary("owner", seenAt = partialCursors.encode()))

        assertEquals(
            mapOf(
                "seen_reply" to t1,
                "seen_plan_comment" to t2,
                "seen_comment_heart" to t3,
                "seen_plan_heart" to t4,
            ),
            capturedQueries[0],
        )
        assertEquals(
            mapOf("seen_reply" to t4, "seen_comment_heart" to t2),
            capturedQueries[1],
            "empty cursor kinds are omitted from the query",
        )
        assertEquals(
            listOf(
                setOf("seen_reply", "seen_plan_comment", "seen_comment_heart", "seen_plan_heart"),
                setOf("seen_reply", "seen_comment_heart"),
            ),
            capturedQueryNames,
            "summary requests contain only the canonical seen_* cursor keys",
        )
        assertEquals(2, identityCalls)
        assertEquals(
            listOf<Pair<String?, String?>>("Bearer $fixtureToken" to fixtureToken, "Bearer $fixtureToken" to fixtureToken),
            authHeaders,
        )
        assertTrue(unexpectedRequests.isEmpty(), "summary reads should only call the Cloudflare endpoint")
    }

    @Test
    fun heartUnreadCountGoesFromTwoToZeroThenOneForALaterLike() = runBlocking {
        var laterLikeArrived = false
        val summaryQueries = mutableListOf<Map<String, String>>()
        var pageGets = 0
        val unexpectedRequests = mutableListOf<String>()
        val engine = MockEngine { request ->
            if (request.url.host != edgeHost || request.method != HttpMethod.Get) {
                unexpectedRequests += "${request.method.value}://${request.url.host}${request.url.encodedPath}"
                respondError(HttpStatusCode.BadRequest)
            } else when (request.url.encodedPath) {
                "/api/v1/inbox-summary" -> {
                    val query = seenParameters(request)
                    summaryQueries += query
                    val heartCursor = query["seen_comment_heart"].orEmpty()
                    val unread = when {
                        heartCursor == t2 && laterLikeArrived -> 1
                        heartCursor == t2 -> 0
                        else -> 2
                    }
                    respond(summaryJson(commentHearts = unread), HttpStatusCode.OK, jsonHeaders)
                }

                "/api/v1/inbox" -> {
                    pageGets++
                    val rows = if (laterLikeArrived) {
                        "${inboxItem("comment_heart", 1, t1)},${inboxItem("comment_heart", 2, t2)}," +
                            inboxItem("comment_heart", 3, t3)
                    } else {
                        "${inboxItem("comment_heart", 1, t1)},${inboxItem("comment_heart", 2, t2)}"
                    }
                    respond(
                        inboxPageJson(
                            rows,
                            commentHeartCount = if (laterLikeArrived) 3 else 2,
                            hasMore = false,
                        ),
                        HttpStatusCode.OK,
                        jsonHeaders,
                    )
                }

                else -> {
                    unexpectedRequests += "${request.method.value}://${request.url.host}${request.url.encodedPath}"
                    respondError(HttpStatusCode.NotFound)
                }
            }
        }
        val repository = PlanRepository(HttpClient(engine))

        assertEquals(2, assertNotNull(repository.inboxSummary("owner", fixtureToken)).commentHearts)
        val firstPage = assertNotNull(repository.inboxPage("owner", fixtureToken))
        assertEquals(listOf(2L, 1L), firstPage.items.map { it.id })
        assertEquals(1, pageGets)

        // The delivered page advances the heart cursor; the summary returns that cursor for persistence.
        val afterRead = assertNotNull(repository.inboxSummary("owner", fixtureToken))
        val readCursor = afterRead.checkedAt
        assertEquals(t2, InboxCursors.decode(readCursor).commentHeart)
        assertEquals(
            0,
            assertNotNull(repository.inboxSummary("owner", fixtureToken, readCursor)).commentHearts,
        )
        assertEquals(
            mapOf("seen_reply" to t4, "seen_plan_comment" to t4, "seen_comment_heart" to t2, "seen_plan_heart" to t4),
            summaryQueries[2],
        )

        laterLikeArrived = true
        val nextPage = assertNotNull(repository.inboxPage("owner", fixtureToken))
        assertEquals(listOf(3L, 2L, 1L), nextPage.items.map { it.id })
        assertEquals(2, pageGets)
        val nextSummary = assertNotNull(repository.inboxSummary("owner", fixtureToken, readCursor))
        assertEquals(1, nextSummary.commentHearts)
        assertEquals(t2, summaryQueries[3]["seen_comment_heart"])
        assertEquals(t3, InboxCursors.decode(nextSummary.checkedAt).commentHeart)
        assertTrue(unexpectedRequests.isEmpty(), "inbox reads must not fall back to RPC or another host")
    }

    @Test
    fun failedStatusAndMalformedCloudflareResponsesReturnNullWithoutRpcFallback() = runBlocking {
        for (failure in listOf(Failure.SERVICE_UNAVAILABLE, Failure.MALFORMED_JSON)) {
            val calls = mutableListOf<String>()
            val unexpectedRequests = mutableListOf<String>()
            val engine = MockEngine { request ->
                val path = request.url.encodedPath
                if (request.url.host != edgeHost || request.method != HttpMethod.Get ||
                    path !in setOf("/api/v1/inbox", "/api/v1/inbox-summary")
                ) {
                    unexpectedRequests += "${request.method.value}://${request.url.host}$path"
                    respondError(HttpStatusCode.BadRequest)
                } else {
                    calls += path
                    if (failure == Failure.SERVICE_UNAVAILABLE) {
                        respondError(HttpStatusCode.ServiceUnavailable)
                    } else {
                        respond("{bad json", HttpStatusCode.OK, jsonHeaders)
                    }
                }
            }
            val repository = PlanRepository(HttpClient(engine))

            assertNull(repository.inboxPage("owner", fixtureToken))
            assertNull(repository.inboxSummary("owner", fixtureToken))
            assertEquals(listOf("/api/v1/inbox", "/api/v1/inbox-summary"), calls)
            assertTrue(unexpectedRequests.isEmpty(), "CF failures must not trigger RPC or another host")
        }
    }

    @Test
    fun inboxSeenRestoresServerCursorsAndMarkSendsOnlyCanonicalKinds() = runBlocking {
        val requests = mutableListOf<String>()
        val posted = mutableListOf<String>()
        val authHeaders = mutableListOf<String>()
        val engine = MockEngine { request ->
            requests += "${request.method.value} ${request.url.encodedPath}"
            authHeaders += request.headers[HttpHeaders.Authorization].orEmpty()
            if (request.url.host != edgeHost || request.url.encodedPath != "/api/v1/inbox-seen") {
                respondError(HttpStatusCode.BadRequest)
            } else if (request.method == HttpMethod.Get) {
                respond(
                    """{"ok":true,"seen":{"reply":"$t1","comment_heart":"$t3"},"seen_at":"$t3"}""",
                    HttpStatusCode.OK,
                    jsonHeaders,
                )
            } else {
                posted += (request.body as? TextContent)?.text.orEmpty()
                respond("""{"ok":true}""", HttpStatusCode.OK, jsonHeaders)
            }
        }
        val repository = PlanRepository(
            client = HttpClient(engine),
            identityToken = { fixtureToken },
        )

        val restored = InboxCursors.decode(assertNotNull(repository.inboxSeen(fixtureToken)))
        assertEquals(t1, restored.reply)
        assertEquals(t3, restored.commentHeart)
        assertEquals("", restored.planComment)

        val cursor = InboxCursors.EMPTY.put(InboxKind.REPLY, t4).put(InboxKind.PLAN_COMMENT, t2)
        assertTrue(repository.inboxSeenMark(fixtureToken, cursor.encode()))
        assertEquals(listOf("GET /api/v1/inbox-seen", "POST /api/v1/inbox-seen"), requests)
        assertEquals(listOf("Bearer $fixtureToken", "Bearer $fixtureToken"), authHeaders)
        assertEquals("""{"seen":{"reply":"$t4","plan_comment":"$t2"}}""", posted.single())
    }

    @Test
    fun inboxSeenMarkNormalizesLegacyStampsBeforePosting() = runBlocking {
        var posted = ""
        val engine = MockEngine { request ->
            posted = (request.body as? TextContent)?.text.orEmpty()
            respond("""{"ok":true}""", HttpStatusCode.OK, jsonHeaders)
        }
        val repository = PlanRepository(
            client = HttpClient(engine),
            identityToken = { fixtureToken },
        )
        val legacy = InboxCursors.EMPTY
            .put(InboxKind.REPLY, "2026-12-18T08:00:01.000Z")
            .encode()

        assertTrue(repository.inboxSeenMark(fixtureToken, legacy))
        assertEquals("""{"seen":{"reply":"2026-12-18T08:00:01.000000Z"}}""", posted)
    }

    private fun inboxPageParameters(request: HttpRequestData): Map<String, String> =
        listOf("kind", "per_source", "offset")
            .mapNotNull { name -> request.url.parameters[name]?.let { name to it } }
            .toMap()

    private fun seenParameters(request: HttpRequestData): Map<String, String> =
        listOf("seen_reply", "seen_plan_comment", "seen_comment_heart", "seen_plan_heart")
            .mapNotNull { name -> request.url.parameters[name]?.let { name to it } }
            .toMap()

    private fun inboxPageJson(
        items: String,
        replyCount: Int = 0,
        planCommentCount: Int = 0,
        commentHeartCount: Int = 0,
        planHeartCount: Int = 0,
        hasMore: Boolean,
    ): String =
        """{"items":[$items],"source_counts":{"reply":$replyCount,"plan_comment":$planCommentCount,"comment_heart":$commentHeartCount,"plan_heart":$planHeartCount},"has_more":$hasMore}"""

    private fun inboxItem(src: String, id: Long, createdAt: String): String =
        """{"src":"$src","src_id":$id,"kind":"plan","target":"42","title":"plan","body":"inbox item","created_at":"$createdAt"}"""

    private fun summaryJson(
        replies: Int = 0,
        planComments: Int = 0,
        commentHearts: Int = 0,
        planHearts: Int = 0,
    ): String =
        """{"replies":$replies,"plan_comments":$planComments,"comment_hearts":$commentHearts,"plan_hearts":$planHearts,"newest_comment_id":0,"checked_at":"$t4"}"""

    private enum class Failure { SERVICE_UNAVAILABLE, MALFORMED_JSON }
}
