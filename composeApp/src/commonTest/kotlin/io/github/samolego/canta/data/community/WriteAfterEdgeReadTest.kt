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
import kotlin.test.assertNotNull
import kotlin.test.assertNull

/**
 * 写窗口移除 + 写后缓存失效的回归：
 *  - 本机刚写完，读路径仍先走边缘快照（D1 的 `*_visible` 视图已把本机写入即时并集进来），
 *    而不是绕开投影去问已经 402 的 Supabase RPC；
 *  - 写前已经预热过的「刚读过」缓存（5 分钟 TTL + ScreenCache）必须在写成功后作废，
 *    下一次读真的重新请求 D1，不能继续返回写前的旧列表。
 */
class WriteAfterEdgeReadTest {

    private val jsonHeaders = headersOf(HttpHeaders.ContentType, "application/json")

    // ---------------------------------------------------------------- 赞助墙

    @Test
    fun sponsorWallRefreshesFromEdgeAfterWriteEvenWithWarmCache() = runBlocking {
        invalidateSnapshotCache(SPONSOR_SNAPSHOT_CACHE_KEY)
        var written = false
        var getCalls = 0
        var rpcCalls = 0
        val engine = MockEngine { request ->
            val path = request.url.encodedPath
            when {
                path == "/api/v1/sponsor-entries" && request.method == HttpMethod.Post -> {
                    written = true
                    respond("""{"id":8,"duplicate":false}""", HttpStatusCode.OK, jsonHeaders)
                }

                path == "/api/v1/sponsor-entries" -> {
                    getCalls++
                    val rows = if (written) {
                        """{"id":7,"owner":"1","name":"tester","amount_yuan":5,"amount_exact":5.0,""" +
                            """"token_count":1,"kind":"money","anonymous":0,"created_at":"2026-12-17T00:00:00Z"},""" +
                            """{"id":8,"owner":"1","name":"tester","amount_yuan":10,"amount_exact":10.0,""" +
                            """"token_count":1,"kind":"money","anonymous":0,"created_at":"2026-12-17T00:00:01Z"}"""
                    } else {
                        """{"id":7,"owner":"1","name":"tester","amount_yuan":5,"amount_exact":5.0,""" +
                            """"token_count":1,"kind":"money","anonymous":0,"created_at":"2026-12-17T00:00:00Z"}"""
                    }
                    respond("""{"items":[$rows]}""", HttpStatusCode.OK, jsonHeaders)
                }

                else -> {
                    rpcCalls++
                    respondError(HttpStatusCode.PaymentRequired)
                }
            }
        }
        val store = SponsorStore(CommunityRpc(HttpClient(engine), baseUrl = "https://rpc.test/"))

        // 先读一次把「刚读过」与 ScreenCache 都预热。
        assertEquals(1, assertNotNull(store.wall()).count)
        assertEquals(1, getCalls)

        assertNotNull(store.add(10.0, "money", "tester"))
        val wall = assertNotNull(store.wall())
        assertEquals(2, wall.count, "写后应看到新赞助，而不是写前的缓存榜")
        assertEquals(2, getCalls, "写成功后必须重新请求 D1，而不是命中 5 分钟缓存")
        assertEquals(0, rpcCalls, "写后读榜不应绕开边缘快照去问 Supabase")
        invalidateSnapshotCache(SPONSOR_SNAPSHOT_CACHE_KEY)
    }

    @Test
    fun sponsorWallRefreshesOnEveryReadWithoutLocalWrite() = runBlocking {
        invalidateSnapshotCache(SPONSOR_SNAPSHOT_CACHE_KEY)
        var getCalls = 0
        val engine = MockEngine { request ->
            val path = request.url.encodedPath
            if (path == "/api/v1/sponsor-entries") {
                getCalls++
                val first = """{"id":7,"owner":"1","name":"tester","amount_yuan":5,"amount_exact":5.0,""" +
                    """"token_count":1,"kind":"money","anonymous":0,"created_at":"2026-12-17T00:00:00Z"}"""
                val added = """{"id":8,"owner":"28311","name":"蔡徐坤打野","amount_yuan":10,"amount_exact":10.0,""" +
                    """"token_count":0,"kind":"money","anonymous":0,"created_at":"2026-12-19T12:51:39.142Z"}"""
                val rows = if (getCalls >= 2) "$first,$added" else first
                respond("""{"items":[$rows]}""", HttpStatusCode.OK, jsonHeaders)
            } else {
                respondError(HttpStatusCode.PaymentRequired)
            }
        }
        val store = SponsorStore(CommunityRpc(HttpClient(engine), baseUrl = "https://rpc.test/"))

        assertEquals(listOf("tester"), assertNotNull(store.wall()).entries.map { it.name })
        assertEquals(1, getCalls)

        // 没有任何本机写入：后台审核通过的新条目，下一次读榜也必须立刻看到。
        val refreshed = assertNotNull(store.wall())
        assertEquals(listOf("蔡徐坤打野", "tester"), refreshed.entries.map { it.name })
        assertEquals(2, getCalls, "赞助榜不应命中 5 分钟进程内缓存")
        invalidateSnapshotCache(SPONSOR_SNAPSHOT_CACHE_KEY)
    }

    // ---------------------------------------------------------------- 帖子列表

    @Test
    fun postListRefreshesFromEdgeAfterAddEvenWithWarmCache() = runBlocking {
        invalidateSnapshotCache(POSTS_SNAPSHOT_CACHE_KEY)
        var added = false
        var getCalls = 0
        val engine = MockEngine { request ->
            val path = request.url.encodedPath
            when {
                path == "/api/v1/posts" && request.method == HttpMethod.Post -> {
                    added = true
                    respond("""{"id":101}""", HttpStatusCode.OK, jsonHeaders)
                }

                path == "/api/v1/posts" -> {
                    getCalls++
                    val rows = if (added) {
                        """{"id":101,"title":"new","body":"b","author":"tester","author_id":"1",""" +
                            """"created_at":"2026-12-17T00:00:01Z","comments":0,"likes":0},""" +
                            """{"id":42,"title":"old","body":"b","author":"tester","author_id":"1",""" +
                            """"created_at":"2026-12-17T00:00:00Z","comments":0,"likes":0}"""
                    } else {
                        """{"id":42,"title":"old","body":"b","author":"tester","author_id":"1",""" +
                            """"created_at":"2026-12-17T00:00:00Z","comments":0,"likes":0}"""
                    }
                    respond("""{"items":[$rows]}""", HttpStatusCode.OK, jsonHeaders)
                }

                else -> respondError(HttpStatusCode.PaymentRequired)
            }
        }
        val store = PostStore(CommunityRpc(HttpClient(engine), baseUrl = "https://rpc.test/"))

        // 先读一次把帖子快照缓存与「刚读过」预热。
        assertEquals(listOf(42L), assertNotNull(store.list()).map { it.id })
        assertEquals(1, getCalls)

        assertEquals(101L, store.add(title = "new", body = "b", author = "tester"))
        val page = assertNotNull(store.list())
        assertEquals(listOf(101L, 42L), page.map { it.id }, "写后列表应包含新帖，而不是写前缓存")
        assertEquals(2, getCalls, "发帖成功后必须重新请求 D1，而不是命中 5 分钟缓存")
        invalidateSnapshotCache(POSTS_SNAPSHOT_CACHE_KEY)
    }

    // ---------------------------------------------------------------- 回帖详情回落

    @Test
    fun postDetailRefreshesCommentsFromEdgeAfterWriteWithWarmCache() = runBlocking {
        invalidateSnapshotCache(POSTS_SNAPSHOT_CACHE_KEY)
        invalidateSnapshotCache(POST_COMMENTS_SNAPSHOT_CACHE_KEY)
        invalidateSnapshotCache(POST_BOOSTS_SNAPSHOT_CACHE_KEY)
        var commentWritten = false
        var commentGetCalls = 0
        var rpcCalls = 0
        val engine = MockEngine { request ->
            val path = request.url.encodedPath
            when {
                path == "/api/v1/post-comments" && request.method == HttpMethod.Post -> {
                    commentWritten = true
                    respond("""{"id":900,"comments":1}""", HttpStatusCode.OK, jsonHeaders)
                }

                path == "/api/v1/posts" ->
                    respond(
                        """{"items":[{"id":"42","title":"t","body":"b","excerpt":"b","author":"tester",""" +
                            """"author_id":"1","created_at":"2026-12-17T00:00:00Z","comments":0,"likes":0}],""" +
                            """"nextBefore":null}""",
                        HttpStatusCode.OK,
                        jsonHeaders,
                    )

                path == "/api/v1/post-comments" -> {
                    commentGetCalls++
                    val items = if (commentWritten) {
                        """{"id":900,"post_id":42,"body":"hi","author":"tester","author_id":"1",""" +
                            """"reply_to_id":null,"reply_to_author":"","created_at":"2026-12-17T00:00:02Z"}"""
                    } else {
                        ""
                    }
                    respond("""{"items":[$items]}""", HttpStatusCode.OK, jsonHeaders)
                }

                path == "/api/v1/post-boosts" || path == "/api/v1/post-comment-boosts" ->
                    respond("""{"items":[]}""", HttpStatusCode.OK, jsonHeaders)

                else -> {
                    rpcCalls++
                    respondError(HttpStatusCode.PaymentRequired)
                }
            }
        }
        val store = PostStore(CommunityRpc(HttpClient(engine), baseUrl = "https://rpc.test/"))

        // 先打开一次详情：回帖快照为空但成功，把「刚读过」与 ScreenCache（空表）预热。
        assertEquals(emptyList<PostComment>(), assertNotNull(store.get(42)).comments)
        assertEquals(1, commentGetCalls)

        assertEquals(1, store.comment(42, "hi", "tester"))
        val thread = assertNotNull(store.get(42))
        assertEquals(listOf(900L), thread.comments.map { it.id }, "回帖写后应看到本机新行")
        assertEquals(2, commentGetCalls, "回帖成功后必须重新请求 D1，而不是命中写前缓存")
        assertEquals(0, rpcCalls, "帖子域只走 CF 边缘，不回落到 Supabase")
        invalidateSnapshotCache(POSTS_SNAPSHOT_CACHE_KEY)
        invalidateSnapshotCache(POST_COMMENTS_SNAPSHOT_CACHE_KEY)
        invalidateSnapshotCache(POST_BOOSTS_SNAPSHOT_CACHE_KEY)
    }

    @Test
    fun postDetailDoesNotFallBackToSupabaseWhenEdgeUnavailable() = runBlocking {
        invalidateSnapshotCache(POSTS_SNAPSHOT_CACHE_KEY)
        invalidateSnapshotCache(POST_COMMENTS_SNAPSHOT_CACHE_KEY)
        invalidateSnapshotCache(POST_BOOSTS_SNAPSHOT_CACHE_KEY)
        var rpcCalls = 0
        val engine = MockEngine { request ->
            val path = request.url.encodedPath
            if (path == "/api/v1/posts" || path == "/api/v1/post-comments" || path == "/api/v1/post-boosts") {
                respondError(HttpStatusCode.ServiceUnavailable)
            } else {
                rpcCalls++
                respondError(HttpStatusCode.PaymentRequired)
            }
        }
        val store = PostStore(CommunityRpc(HttpClient(engine), baseUrl = "https://rpc.test/"))

        assertNull(store.get(42), "边缘没答就是没拿到，不再回落 post_get")
        assertNull(store.list(), "边缘没答就是没拿到，不再回落 posts_list")
        assertEquals(0, rpcCalls, "帖子域不应调用任何 Supabase RPC")
        invalidateSnapshotCache(POSTS_SNAPSHOT_CACHE_KEY)
        invalidateSnapshotCache(POST_COMMENTS_SNAPSHOT_CACHE_KEY)
        invalidateSnapshotCache(POST_BOOSTS_SNAPSHOT_CACHE_KEY)
    }

    // ---------------------------------------------------------------- 推荐条目

    @Test
    fun suggestedAppsRefreshesFromEdgeAfterVoteEvenWithWarmCache() = runBlocking {
        invalidateSnapshotCache(RECOMMENDATION_SNAPSHOT_CACHE_KEY)
        var voted = false
        var getCalls = 0
        val engine = MockEngine { request ->
            val path = request.url.encodedPath
            when {
                path == "/api/v1/recommendations/vote" -> {
                    voted = true
                    respond("""{"agrees":1,"disagrees":0,"applied":false}""", HttpStatusCode.OK, jsonHeaders)
                }

                path == "/api/v1/recommendations" -> {
                    getCalls++
                    val agrees = if (voted) 1 else 0
                    respond(
                        """{"items":[{"id":1,"name":"app","url":"https://github.com/a/b",""" +
                            """"category":"tools","summary":"s","license":"MIT","author":"tester",""" +
                            """"author_id":"1","icon":"","applied":0,"created_at":"2026-12-17T00:00:00Z",""" +
                            """"agrees":$agrees,"disagrees":0}]}""",
                        HttpStatusCode.OK,
                        jsonHeaders,
                    )
                }

                else -> respondError(HttpStatusCode.PaymentRequired)
            }
        }
        val repo = PlanRepository(HttpClient(engine))

        val first = assertNotNull(repo.suggestedApps("cache-test-viewer"))
        assertEquals(0, first.single().agrees)
        assertEquals(1, getCalls)

        assertNotNull(repo.voteSuggestedApp(1L, "cache-test-viewer", true))
        val second = assertNotNull(repo.suggestedApps("cache-test-viewer"))
        assertEquals(1, second.single().agrees, "推荐写后应看到新票数，而不是写前缓存")
        assertEquals(2, getCalls, "推荐投票成功后必须重新请求 D1，而不是命中 5 分钟缓存")
        invalidateSnapshotCache(RECOMMENDATION_SNAPSHOT_CACHE_KEY)
    }
}
