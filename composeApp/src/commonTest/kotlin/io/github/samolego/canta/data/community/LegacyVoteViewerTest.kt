package io.github.samolego.canta.data.community

import io.github.samolego.canta.data.cache.ScreenCache
import io.github.samolego.canta.testing.MemoryStorage
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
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
 * legacy-votes-baseline 剩余风险 1：旧逐人票由边缘带 token 算出的个人票态
 * （plans `my_vote`、recommendations `mine`、posts `mine_like`、packageAdditions `mine`）
 * 要能解析、点亮，并且快照缓存按 viewer 隔离，写后整前缀失效。
 */
class LegacyVoteViewerTest {

    private val jsonHeaders = headersOf(HttpHeaders.ContentType, "application/json")

    private fun plansJson(myVote: Boolean? = null, includeField: Boolean = true): String {
        val extra = if (includeField) ",\"my_vote\":" + (myVote?.toString() ?: "null") else ""
        return """{"items":[{"id":"1","title":"t","note":"n","packages":[],"votes":1,"comments":0,""" +
            """"created_at":"2026-12-17T00:00:00Z","rebooted_at":"","owner":"1","isTest":false$extra}],""" +
            """"nextBefore":null}"""
    }

    @Test
    fun cacheKeysSeparateViewersAnonymousAndUnknownTokenAndInvalidateAllVariants() {
        val base = PLAN_SNAPSHOT_CACHE_KEY
        val alice = snapshotCacheKeyForSegment(base, snapshotCacheViewerSegment("10001"))
        val bob = snapshotCacheKeyForSegment(base, snapshotCacheViewerSegment("10002"))
        val anon = snapshotCacheKeyForSegment(base, snapshotCacheViewerSegment(""))
        assertEquals(snapshotCacheKeyForSegment(base, snapshotCacheViewerSegment("   ")), anon)
        assertTrue(alice != bob && alice != anon && bob != anon)
        assertTrue(snapshotCacheAllowed("", ""))
        assertFalse(snapshotCacheAllowed("", "token"))
        assertTrue(snapshotCacheAllowed("10001", "token"))

        ScreenCache.put(alice, listOf("alice"))
        ScreenCache.put(bob, listOf("bob"))
        ScreenCache.put(anon, listOf("anon"))
        ScreenCache.put(base, listOf("legacy"))
        val other = PLAN_SNAPSHOT_CACHE_KEY + "-other"
        ScreenCache.put(other, listOf("other"))

        invalidateSnapshotCache(base)
        assertNull(ScreenCache.get<List<String>>(alice))
        assertNull(ScreenCache.get<List<String>>(bob))
        assertNull(ScreenCache.get<List<String>>(anon))
        assertNull(ScreenCache.get<List<String>>(base))
        assertEquals(listOf("other"), ScreenCache.get<List<String>>(other))
        ScreenCache.remove(other)
    }

    @Test
    fun plansSnapshotSendsTokenParsesMyVoteAndIsolatesViewerCache() = runBlocking {
        invalidateSnapshotCache(PLAN_SNAPSHOT_CACHE_KEY)
        var viewer = "10001"
        var token = "token-a"
        var calls = 0
        val engine = MockEngine { request ->
            calls++
            assertEquals("Bearer $token", request.headers[HttpHeaders.Authorization])
            assertEquals(token, request.headers["X-Canta-Token"])
            respond(plansJson(myVote = token == "token-a"), HttpStatusCode.OK, jsonHeaders)
        }
        val repo = PlanRepository(
            client = HttpClient(engine),
            identityToken = { token },
            viewerKey = { viewer },
        )

        val a = assertNotNull(repo.plansAll(limit = 10))
        assertEquals(true, a.single().myVote)
        assertEquals(1, calls)

        // 换号后不能读到上一个人的缓存，必须重新请求并拿到自己的 false。
        viewer = "10002"
        token = "token-b"
        val b = assertNotNull(repo.plansAll(limit = 10))
        assertEquals(false, b.single().myVote)
        assertEquals(2, calls)

        // 换回第一个号：命中自己的 viewer 缓存，不再发请求。
        viewer = "10001"
        token = "token-a"
        val again = assertNotNull(repo.plansAll(limit = 10))
        assertEquals(true, again.single().myVote)
        assertEquals(2, calls)

        // 带 token 却认不出 viewer：响应照常可用，但不写缓存，下一次仍要请求。
        invalidateSnapshotCache(PLAN_SNAPSHOT_CACHE_KEY)
        viewer = ""
        calls = 0
        assertNotNull(repo.plansAll(limit = 10))
        assertNotNull(repo.plansAll(limit = 10))
        assertEquals(2, calls)

        // 匿名单独一格，旧字段缺席时 myVote 保持 null。
        viewer = ""
        token = ""
        calls = 0
        val engine2 = MockEngine { request ->
            calls++
            assertNull(request.headers[HttpHeaders.Authorization])
            respond(plansJson(includeField = false), HttpStatusCode.OK, jsonHeaders)
        }
        val anonRepo = PlanRepository(
            client = HttpClient(engine2),
            identityToken = { "" },
            viewerKey = { "" },
        )
        val anon = assertNotNull(anonRepo.plansAll(limit = 10))
        assertNull(anon.single().myVote)
        assertNotNull(anonRepo.plansAll(limit = 10))
        assertEquals(1, calls)
        invalidateSnapshotCache(PLAN_SNAPSHOT_CACHE_KEY)
    }

    @Test
    fun recommendationSnapshotParsesMineAndKeepsLocalOverlayOnlyWhenFieldAbsent() = runBlocking {
        invalidateSnapshotCache(RECOMMENDATION_SNAPSHOT_CACHE_KEY)
        val viewer = "rec-viewer-legacy"
        MySnapshotVotes.markRecommendVote(viewer, 910002L, false)
        MySnapshotVotes.markRecommendVote(viewer, 910003L, true)
        val engine = MockEngine { request ->
            assertEquals("Bearer rec-token", request.headers[HttpHeaders.Authorization])
            respond(
                """{"items":[""" +
                    """{"id":"910001","name":"a","url":"https://github.com/a/a","agrees":1,"disagrees":0,"mine":true},""" +
                    """{"id":"910002","name":"b","url":"https://github.com/b/b","agrees":0,"disagrees":1,"mine":null},""" +
                    """{"id":"910003","name":"c","url":"https://github.com/c/c","agrees":5,"disagrees":0}""" +
                    """],"nextBefore":null}""",
                HttpStatusCode.OK,
                jsonHeaders,
            )
        }
        val repo = PlanRepository(
            client = HttpClient(engine),
            identityToken = { "rec-token" },
            viewerKey = { viewer },
        )
        val rows = assertNotNull(repo.suggestedApps(viewer)).associateBy { it.id }
        assertEquals(true, rows.getValue(910001L).mine)
        // 服务端明确给了 null（= 没投）时不用本机旧记录覆盖。
        assertNull(rows.getValue(910002L).mine)
        assertTrue(rows.getValue(910002L).mineKnown)
        // 旧边缘缺这一格时保留原本机叠加行为。
        assertEquals(true, rows.getValue(910003L).mine)
        assertFalse(rows.getValue(910003L).mineKnown)
        invalidateSnapshotCache(RECOMMENDATION_SNAPSHOT_CACHE_KEY)
    }

    @Test
    fun postSnapshotSendsTokenParsesMineLikeAndIsolatesViewerCache() = runBlocking {
        invalidateSnapshotCache(POSTS_SNAPSHOT_CACHE_KEY)
        var viewer = "post-viewer-a"
        var token = "post-token-a"
        var calls = 0
        val engine = MockEngine { request ->
            calls++
            assertEquals("Bearer $token", request.headers[HttpHeaders.Authorization])
            assertEquals(token, request.headers["X-Canta-Token"])
            val liked = token == "post-token-a"
            respond(
                """{"items":[{"id":"42","title":"t","body":"b","excerpt":"b","author":"a","author_id":"1",""" +
                    """"created_at":"2026-12-17T00:00:00Z","comments":0,"likes":1,"mine_like":$liked}],""" +
                    """"nextBefore":null}""",
                HttpStatusCode.OK,
                jsonHeaders,
            )
        }
        val store = PostStore(
            rpc = CommunityRpc(HttpClient(engine), baseUrl = "https://rpc.test/", identityToken = { token }),
            viewerKey = { viewer },
        )

        val a = assertNotNull(store.list())
        assertEquals(true, a.single().mineLike)
        assertTrue(a.single().mineLikeKnown)
        assertEquals(1, calls)

        viewer = "post-viewer-b"
        token = "post-token-b"
        val b = assertNotNull(store.list())
        assertEquals(false, b.single().mineLike)
        assertTrue(b.single().mineLikeKnown)
        assertEquals(2, calls)

        viewer = "post-viewer-a"
        token = "post-token-a"
        val again = assertNotNull(store.list())
        assertEquals(true, again.single().mineLike)
        assertEquals(2, calls)

        // 旧边缘缺 mine_like：保持 false，known=false，仍可回落到本机记忆。
        val oldEngine = MockEngine { request ->
            respond(
                """{"items":[{"id":"43","title":"t","body":"b","excerpt":"b","author":"a","author_id":"1",""" +
                    """"created_at":"2026-12-17T00:00:00Z","comments":0,"likes":0}],"nextBefore":null}""",
                HttpStatusCode.OK,
                jsonHeaders,
            )
        }
        val oldStore = PostStore(
            rpc = CommunityRpc(HttpClient(oldEngine), baseUrl = "https://rpc.test/"),
            viewerKey = { "post-viewer-old" },
        )
        val old = assertNotNull(oldStore.list())
        assertEquals(false, old.single().mineLike)
        assertFalse(old.single().mineLikeKnown)
        invalidateSnapshotCache(POSTS_SNAPSHOT_CACHE_KEY)
    }

    @Test
    fun packageAdditionSnapshotParsesMineAndSendsToken() = runBlocking {
        invalidateSnapshotCache(PACKAGE_ADDITIONS_SNAPSHOT_CACHE_KEY)
        val engine = MockEngine { request ->
            assertEquals("Bearer pkg-token", request.headers[HttpHeaders.Authorization])
            respond(
                """{"items":[""" +
                    """{"id":"1","pkg":"com.example.one","name":"one","removal":"Recommended","notes":"n",""" +
                    """"author":"a","agrees":1,"disagrees":0,"applied":true,"published":false,"mine":true},""" +
                    """{"id":"2","pkg":"com.example.two","name":"two","removal":"Recommended","notes":"n",""" +
                    """"author":"a","agrees":0,"disagrees":0,"applied":false,"published":false,"mine":null},""" +
                    """{"id":"3","pkg":"com.example.three","name":"three","removal":"Recommended","notes":"n",""" +
                    """"author":"a","agrees":0,"disagrees":0,"applied":false,"published":false}""" +
                    """],"nextBefore":null}""",
                HttpStatusCode.OK,
                jsonHeaders,
            )
        }
        val repo = PlanRepository(
            client = HttpClient(engine),
            identityToken = { "pkg-token" },
            viewerKey = { "pkg-viewer" },
        )
        val additions = PackageAdditionsRepository(repo)
        val one = assertNotNull(additions.state("com.example.one", "pkg-viewer"))
        assertEquals(true, one.mine)
        assertTrue(one.mineKnown)
        val two = assertNotNull(additions.state("com.example.two", "pkg-viewer"))
        assertNull(two.mine)
        assertTrue(two.mineKnown)
        val three = assertNotNull(additions.state("com.example.three", "pkg-viewer"))
        assertNull(three.mine)
        assertFalse(three.mineKnown)
        invalidateSnapshotCache(PACKAGE_ADDITIONS_SNAPSHOT_CACHE_KEY)
    }

    @Test
    fun planDiskCacheStripsViewerVoteState() = runBlocking {
        val cache = PlanCache(MemoryStorage())
        val plan = CommunityPlan(
            id = 1L,
            title = "t",
            note = "",
            packages = emptyList(),
            votes = 0,
            comments = 0,
            createdAt = "",
            rebootedAt = "",
            myVote = true,
        )
        cache.writeAll(listOf(plan))
        assertNull(cache.readAll().single().myVote)
    }

    @Test
    fun planVoteEdgeSuccessInvalidatesEveryViewerVariant() = runBlocking {
        val engine = MockEngine { request ->
            if (request.method.value == "POST") {
                respond("5", HttpStatusCode.OK, jsonHeaders)
            } else {
                respond(plansJson(myVote = true), HttpStatusCode.OK, jsonHeaders)
            }
        }
        val repo = PlanRepository(
            client = HttpClient(engine),
            identityToken = { "vote-token" },
            viewerKey = { "vote-viewer" },
        )
        val base = PLAN_SNAPSHOT_CACHE_KEY
        val alice = snapshotCacheKeyForSegment(base, snapshotCacheViewerSegment("10001"))
        val anon = snapshotCacheKeyForSegment(base, snapshotCacheViewerSegment(""))
        ScreenCache.put(alice, listOf("alice"))
        ScreenCache.put(anon, listOf("anon"))
        assertEquals(5, repo.vote(1L, "10001"))
        assertNull(ScreenCache.get<List<String>>(alice))
        assertNull(ScreenCache.get<List<String>>(anon))
    }
}
