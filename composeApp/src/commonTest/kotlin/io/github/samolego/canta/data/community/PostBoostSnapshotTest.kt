package io.github.samolego.canta.data.community

import io.github.samolego.canta.data.cache.ScreenCache
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.mock.respondError
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.content.TextContent
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PostBoostSnapshotTest {
    private val main = """{"id":"7","post_id":42,"author_id":"9","body":"main"}"""
    private val reply = """{"id":7,"post_id":"42","comment_id":"101","author_id":"9","body":"reply"}"""

    @Test
    fun detailKeepsEachTargetsCompletePagesAndReplacesWithdrawnRows() = runBlocking {
        invalidateSnapshotCache(POST_BOOSTS_SNAPSHOT_CACHE_KEY)
        var page = "full"
        val engine = MockEngine { request ->
            val params = request.url.parameters
            when (request.url.encodedPath) {
                "/api/v1/posts" -> respond("""{"items":[{"id":42,"title":"topic"}]}""")
                "/api/v1/post-comments" -> respond("""{"items":[{"id":101,"post_id":42}]}""")
                "/api/v1/post-boosts" -> {
                    assertEquals("42", params["post"])
                    respond("""{"items":[$main]}""")
                }
                "/api/v1/post-comment-boosts" -> {
                    assertEquals("42", params["post"])
                    assertEquals("100", params["limit"])
                    when {
                        page == "empty" -> respond("""{"items":[]}""")
                        page == "bad" -> respond("""{"items":[$main]}""")
                        params["before"] == null -> respond(
                            """{"items":[{"id":8,"post_id":42,"comment_id":102}],"nextBefore":"cursor-2"}""",
                        )
                        page == "failed" -> respondError(HttpStatusCode.ServiceUnavailable)
                        else -> {
                            assertEquals("cursor-2", params["before"])
                            respond("""{"items":[$reply],"nextBefore":null}""")
                        }
                    }
                }
                else -> error("Unexpected route")
            }
        }
        val store = PostStore(CommunityClient(HttpClient(engine)), viewerKey = { "paging" })
        val first = assertNotNull(store.get(42)).boosts
        assertEquals(listOf(7L, 7L, 8L), first.map { it.id })
        assertEquals(listOf(null, 101L, 102L), first.map { it.commentId })
        page = "failed"
        assertEquals(first, assertNotNull(store.get(42)).boosts)
        page = "bad"
        assertEquals(first, assertNotNull(store.get(42)).boosts)
        page = "empty"
        assertEquals(listOf(first.first()), assertNotNull(store.get(42)).boosts)
        assertEquals(listOf(first.first()), store.cachedBoosts(42))
        invalidateSnapshotCache(POST_BOOSTS_SNAPSHOT_CACHE_KEY)
    }

    @Test
    fun writeAndWithdrawalUseTheRightTableEvenWhenIdsCollide() = runBlocking {
        invalidateSnapshotCache(POST_BOOSTS_SNAPSHOT_CACHE_KEY)
        var viewer = "9"
        var refused = true
        var getCount = 0
        val engine = MockEngine { request ->
            if (request.method == HttpMethod.Get) {
                getCount += 1
                when (request.url.encodedPath) {
                    "/api/v1/posts" -> respond("""{"items":[{"id":42,"title":"topic"}]}""")
                    "/api/v1/post-comments" -> respond("""{"items":[{"id":101,"post_id":42}]}""")
                    "/api/v1/post-boosts",
                    "/api/v1/post-comment-boosts" -> respond("""{"items":[]}""")
                    else -> error("Unexpected GET route")
                }
            } else {
                assertEquals(HttpMethod.Post, request.method)
                assertEquals("Bearer proof", request.headers[HttpHeaders.Authorization])
                val payload = Json.parseToJsonElement((request.body as TextContent).text).jsonObject
                when (request.url.encodedPath) {
                    "/api/v1/post-boosts" -> {
                        assertFalse("p_comment_id" in payload)
                        respond("""{"ok":true,"boost":$main}""")
                    }
                    "/api/v1/post-comment-boosts" -> {
                        assertEquals(42L, payload.snapshotLong("p_post_id"))
                        assertEquals(101L, payload.snapshotLong("p_comment_id"))
                        assertEquals("reply", payload.snapshotText("p_body"))
                        assertTrue(payload.snapshotBool("p_return_boost"))
                        respond("""{"ok":true,"boost":$reply}""")
                    }
                    "/api/v1/post-comment-boost-deletes" -> {
                        assertEquals(7L, payload.snapshotLong("p_boost_id"))
                        if (refused) respond("""{"ok":false,"error":"无权撤回"}""", HttpStatusCode.Forbidden)
                        else respond("""{"ok":true}""")
                    }
                    "/api/v1/post-boost-deletes" -> respond("""{"ok":true}""")
                    else -> error("Unexpected route")
                }
            }
        }
        val rpc = CommunityClient(HttpClient(engine), identityToken = { "proof" })
        val store = PostStore(rpc, viewerKey = { viewer })
        assertNotNull(store.get(42))
        val readsBeforeWrites = getCount
        assertFalse(store.boost(42, "invalid", "name", 0))
        assertTrue(store.boost(42, "main", "name"))
        assertTrue(store.boost(42, " reply ", "name", 101))
        val both = assertNotNull(store.cachedBoosts(42))
        assertEquals(listOf("main", "reply"), both.map { it.body })
        viewer = "10"
        assertNull(store.cachedBoosts(42))
        viewer = "9"
        assertFalse(store.deleteBoost(both.last()))
        assertEquals("无权撤回", store.lastError)
        assertEquals(both, store.cachedBoosts(42))
        refused = false
        assertTrue(store.deleteBoost(both.last()))
        assertEquals(listOf(both.first()), store.cachedBoosts(42))
        assertTrue(MyPostVotes.postBoosted(42, viewer))
        assertTrue(store.deleteBoost(7L))
        assertFalse(MyPostVotes.postBoosted(42, viewer))
        assertEquals(emptyList<PostBoost>(), store.cachedBoosts(42))
        assertEquals(readsBeforeWrites, getCount)
        invalidateSnapshotCache(POST_BOOSTS_SNAPSHOT_CACHE_KEY)
    }

    @Test
    fun legacySuccessRefreshesOnlyTheWrittenPostAndKeepsOtherPostsCached() = runBlocking {
        invalidateSnapshotCache(POST_BOOSTS_SNAPSHOT_CACHE_KEY)
        val engine = MockEngine { request ->
            assertEquals("/api/v1/post-boosts", request.url.encodedPath)
            if (request.method == HttpMethod.Post) {
                respond("""{"ok":true}""")
            } else {
                assertEquals("42", request.url.parameters["post"])
                respond("""{"items":[$main]}""")
            }
        }
        val rpc = CommunityClient(HttpClient(engine))
        val other = PostBoost(id = 3, postId = 22, body = "other")
        val otherReply = PostBoost(id = 4, postId = 22, commentId = 101, body = "reply")
        ScreenCache.put(boostCacheKey("legacy", forComments = false), listOf(other))
        ScreenCache.put(boostCacheKey("legacy", forComments = true), listOf(otherReply))
        val store = PostStore(rpc, viewerKey = { "legacy" })
        assertTrue(store.boost(42, "main", "name"))
        val created = assertNotNull(store.cachedBoosts(42)).single()
        assertEquals(7L, created.id)
        assertNull(created.commentId)
        assertEquals(listOf(other, otherReply), store.cachedBoosts(22))
        invalidateSnapshotCache(POST_BOOSTS_SNAPSHOT_CACHE_KEY)
    }

    @Test
    fun failedQueuedRefreshRetainsTheSuccessfulPageAheadOfIt() = runBlocking {
        invalidateSnapshotCache(POST_BOOSTS_SNAPSHOT_CACHE_KEY)
        val started = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        val engine = MockEngine {
            if (started.complete(Unit)) {
                release.await()
                respond("""{"items":[$reply]}""")
            } else {
                respondError(HttpStatusCode.ServiceUnavailable)
            }
        }
        val snapshot = PostBoostSnapshot(CommunityClient(HttpClient(engine)), forComments = true)
        val first = async { snapshot.read(42, "queued") }
        withTimeout(5_000L) { started.await() }
        val second = async(start = CoroutineStart.UNDISPATCHED) { snapshot.read(42, "queued") }
        release.complete(Unit)
        val successful = first.await()
        assertEquals(101L, successful.single().commentId)
        assertEquals(successful, second.await())
        assertEquals(successful, snapshot.cached(42, "queued"))
        invalidateSnapshotCache(POST_BOOSTS_SNAPSHOT_CACHE_KEY)
    }

    @Test
    fun failedRefreshDoesNotDiscardQueuedSuccessfulRefresh() = runBlocking {
        invalidateSnapshotCache(POST_BOOSTS_SNAPSHOT_CACHE_KEY)
        val started = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        var requests = 0
        val engine = MockEngine {
            requests += 1
            if (requests == 1) {
                started.complete(Unit)
                release.await()
                respondError(HttpStatusCode.ServiceUnavailable)
            } else {
                respond("""{"items":[$reply]}""")
            }
        }
        val snapshot = PostBoostSnapshot(CommunityClient(HttpClient(engine)), forComments = true)
        val first = async { snapshot.read(42, "queued") }
        withTimeout(5_000L) { started.await() }
        val second = async(start = CoroutineStart.UNDISPATCHED) { snapshot.read(42, "queued") }
        release.complete(Unit)
        assertTrue(first.await().isEmpty())
        val successful = second.await()
        assertEquals(101L, successful.single().commentId)
        assertEquals(successful, snapshot.cached(42, "queued"))
        invalidateSnapshotCache(POST_BOOSTS_SNAPSHOT_CACHE_KEY)
    }

    @Test
    fun detailWithADelayedReplyPageCannotResurrectAWithdrawnBoost() = runBlocking {
        invalidateSnapshotCache(POST_BOOSTS_SNAPSHOT_CACHE_KEY)
        val readingBoosts = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        var replyReads = 0
        val engine = MockEngine { request ->
            when (request.url.encodedPath) {
                "/api/v1/posts" -> respond("""{"items":[{"id":42}]}""")
                "/api/v1/post-comments" -> respond("""{"items":[{"id":101,"post_id":42}]}""")
                "/api/v1/post-boosts" -> respond("""{"items":[$main]}""")
                "/api/v1/post-comment-boosts" -> {
                    replyReads += 1
                    if (replyReads > 1) {
                        readingBoosts.complete(Unit)
                        release.await()
                    }
                    respond("""{"items":[$reply]}""")
                }
                "/api/v1/post-comment-boost-deletes" -> respond("""{"ok":true}""")
                else -> error("Unexpected route")
            }
        }
        val store = PostStore(CommunityClient(HttpClient(engine)), viewerKey = { "overlap" })
        assertEquals(listOf(7L, 7L), assertNotNull(store.get(42)).boosts.map { it.id })
        val pending = async { store.get(42) }
        withTimeout(5_000L) { readingBoosts.await() }
        val withdrawn = PostBoost(id = 7, postId = 42, commentId = 101)
        assertTrue(store.deleteBoost(withdrawn))
        release.complete(Unit)
        val detail = assertNotNull(pending.await())
        assertEquals("main", detail.boosts.single().body)
        assertEquals(detail.boosts, store.cachedBoosts(42))
        invalidateSnapshotCache(POST_BOOSTS_SNAPSHOT_CACHE_KEY)
    }

    @Test
    fun delayedRefreshCannotUndoAConfirmedWrite() = runBlocking {
        invalidateSnapshotCache(POST_BOOSTS_SNAPSHOT_CACHE_KEY)
        val started = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        val engine = MockEngine {
            started.complete(Unit)
            release.await()
            respond("""{"items":[]}""")
        }
        val snapshot = PostBoostSnapshot(CommunityClient(HttpClient(engine)), forComments = true)
        ScreenCache.put(boostCacheKey("overlap", forComments = true), emptyList<PostBoost>())
        val pending = async { snapshot.read(42, "overlap") }
        withTimeout(5_000L) { started.await() }
        val added = PostBoost(id = 7, postId = 42, commentId = 101, body = "reply")
        assertTrue(snapshot.added(added, "overlap"))
        release.complete(Unit)
        assertEquals(listOf(added), pending.await())
        assertEquals(listOf(added), snapshot.cached(42, "overlap"))
        invalidateSnapshotCache(POST_BOOSTS_SNAPSHOT_CACHE_KEY)
    }

    @Test
    fun partialCacheIsDiscardedAndRebuiltAfterConfirmedBoost() = runBlocking {
        invalidateSnapshotCache(POST_BOOSTS_SNAPSHOT_CACHE_KEY)
        val viewer = "partial-write"
        var mainReads = 0
        var replyReads = 0
        val engine = MockEngine { request ->
            if (request.method == HttpMethod.Get) {
                when (request.url.encodedPath) {
                    "/api/v1/post-boosts" -> {
                        mainReads += 1
                        respond("""{"items":[$main]}""")
                    }
                    "/api/v1/post-comment-boosts" -> {
                        replyReads += 1
                        respond("""{"items":[$reply]}""")
                    }
                    else -> error("Unexpected GET route")
                }
            } else {
                assertEquals("/api/v1/post-boosts", request.url.encodedPath)
                assertEquals(HttpMethod.Post, request.method)
                respond("""{"ok":true,"boost":$main}""")
            }
        }
        val store = PostStore(CommunityClient(HttpClient(engine)), viewerKey = { viewer })
        ScreenCache.put(
            boostCacheKey(viewer, forComments = false),
            listOf(PostBoost(id = 99, postId = 42, body = "stale")),
        )
        assertNull(store.cachedBoosts(42))

        assertTrue(store.boost(42, "main", "name"))

        assertEquals(1, mainReads)
        assertEquals(1, replyReads)
        assertEquals(listOf(7L, 7L), assertNotNull(store.cachedBoosts(42)).map { it.id })
        assertEquals(listOf(null, 101L), assertNotNull(store.cachedBoosts(42)).map { it.commentId })
        assertTrue(MyPostVotes.postBoosted(42, viewer))
        invalidateSnapshotCache(POST_BOOSTS_SNAPSHOT_CACHE_KEY)
    }

    @Test
    fun partialCacheIsDiscardedAndRebuiltAfterConfirmedWithdrawal() = runBlocking {
        invalidateSnapshotCache(POST_BOOSTS_SNAPSHOT_CACHE_KEY)
        val viewer = "partial-delete"
        var mainReads = 0
        var replyReads = 0
        val engine = MockEngine { request ->
            if (request.method == HttpMethod.Get) {
                when (request.url.encodedPath) {
                    "/api/v1/post-boosts" -> {
                        mainReads += 1
                        respond("""{"items":[]}""")
                    }
                    "/api/v1/post-comment-boosts" -> {
                        replyReads += 1
                        respond("""{"items":[]}""")
                    }
                    else -> error("Unexpected GET route")
                }
            } else {
                assertEquals("/api/v1/post-boost-deletes", request.url.encodedPath)
                assertEquals(HttpMethod.Post, request.method)
                respond("""{"ok":true}""")
            }
        }
        val store = PostStore(CommunityClient(HttpClient(engine)), viewerKey = { viewer })
        ScreenCache.put(
            boostCacheKey(viewer, forComments = false),
            listOf(PostBoost(id = 7, postId = 42, body = "main")),
        )
        MyPostVotes.markPostBoosted(42, true, viewer)
        assertNull(store.cachedBoosts(42))

        assertTrue(store.deleteBoost(7L))

        assertEquals(1, mainReads)
        assertEquals(1, replyReads)
        assertEquals(emptyList(), store.cachedBoosts(42))
        assertFalse(MyPostVotes.postBoosted(42, viewer))
        invalidateSnapshotCache(POST_BOOSTS_SNAPSHOT_CACHE_KEY)
    }

    @Test
    fun failedCacheRefreshDoesNotTurnConfirmedChangesIntoFailures() = runBlocking {
        invalidateSnapshotCache(POST_BOOSTS_SNAPSHOT_CACHE_KEY)
        val viewer = "offline-refresh"
        val engine = MockEngine { request ->
            if (request.method == HttpMethod.Get) {
                respondError(HttpStatusCode.ServiceUnavailable)
            } else {
                when (request.url.encodedPath) {
                    "/api/v1/post-boosts" -> respond("""{"ok":true,"boost":$main}""")
                    "/api/v1/post-boost-deletes" -> respond("""{"ok":true}""")
                    else -> error("Unexpected POST route")
                }
            }
        }
        val store = PostStore(CommunityClient(HttpClient(engine)), viewerKey = { viewer })
        ScreenCache.put(
            boostCacheKey(viewer, forComments = false),
            listOf(PostBoost(id = 99, postId = 42, body = "stale")),
        )

        assertTrue(store.boost(42, "main", "name"))
        assertTrue(MyPostVotes.postBoosted(42, viewer))
        assertNull(store.cachedBoosts(42))

        ScreenCache.put(
            boostCacheKey(viewer, forComments = false),
            listOf(PostBoost(id = 7, postId = 42, body = "main")),
        )
        assertTrue(store.deleteBoost(7L))
        assertFalse(MyPostVotes.postBoosted(42, viewer))
        assertNull(store.cachedBoosts(42))
        invalidateSnapshotCache(POST_BOOSTS_SNAPSHOT_CACHE_KEY)
    }

    @Test
    fun localBoostMutationsDoNotCreateMissingCaches() {
        val snapshot = PostBoostSnapshot(
            CommunityClient(HttpClient(MockEngine { error("Unexpected request") })),
            forComments = true,
        )
        val boost = PostBoost(id = 7, postId = 42, commentId = 101, body = "reply")

        assertFalse(snapshot.added(boost, "missing"))
        assertFalse(snapshot.hasCache("missing"))
        val removal = snapshot.removed(boost.id, boost.postId, "missing")
        assertEquals(42L, removal.postId)
        assertFalse(removal.cacheUpdated)
        assertFalse(snapshot.hasCache("missing"))
        snapshot.discardComment(101, "missing")
        assertFalse(snapshot.hasCache("missing"))
    }

    @Test
    fun deletingPostClearsBoostCachesForEveryViewer() = runBlocking {
        invalidateSnapshotCache(POST_BOOSTS_SNAPSHOT_CACHE_KEY)
        val engine = MockEngine { request ->
            assertEquals("/api/v1/post-deletes", request.url.encodedPath)
            assertEquals(HttpMethod.Post, request.method)
            respond("""{"ok":true}""")
        }
        val store = PostStore(
            CommunityClient(HttpClient(engine)),
            viewerKey = { "delete-a" },
        )
        val mainBoost = PostBoost(id = 7, postId = 42, body = "main")
        val replyBoost = PostBoost(id = 8, postId = 42, commentId = 101, body = "reply")
        for (viewer in listOf("delete-a", "delete-b")) {
            ScreenCache.put(boostCacheKey(viewer, forComments = false), listOf(mainBoost))
            ScreenCache.put(boostCacheKey(viewer, forComments = true), listOf(replyBoost))
        }

        assertTrue(store.delete(42))

        for (viewer in listOf("delete-a", "delete-b")) {
            assertNull(ScreenCache.get<List<PostBoost>>(boostCacheKey(viewer, forComments = false)))
            assertNull(ScreenCache.get<List<PostBoost>>(boostCacheKey(viewer, forComments = true)))
        }
    }

    @Test
    fun deletingReplyRemovesOnlyThatFloorsBoost() = runBlocking {
        invalidateSnapshotCache(POST_BOOSTS_SNAPSHOT_CACHE_KEY)
        val viewer = "delete-floor"
        val engine = MockEngine { request ->
            assertEquals("/api/v1/post-comment-deletes", request.url.encodedPath)
            assertEquals(HttpMethod.Post, request.method)
            respond("""{"ok":true}""")
        }
        val store = PostStore(CommunityClient(HttpClient(engine)), viewerKey = { viewer })
        val mainBoost = PostBoost(id = 6, postId = 42, body = "main")
        val removed = PostBoost(id = 7, postId = 42, commentId = 101, body = "removed")
        val sibling = PostBoost(id = 8, postId = 42, commentId = 102, body = "sibling")
        val otherPost = PostBoost(id = 9, postId = 43, commentId = 103, body = "other")
        val mainKey = boostCacheKey(viewer, forComments = false)
        val replyKey = boostCacheKey(viewer, forComments = true)
        ScreenCache.put(mainKey, listOf(mainBoost))
        ScreenCache.put(replyKey, listOf(removed, sibling, otherPost))

        assertTrue(store.deleteComment(101))

        assertEquals(listOf(mainBoost), ScreenCache.get<List<PostBoost>>(mainKey))
        assertEquals(listOf(sibling, otherPost), ScreenCache.get<List<PostBoost>>(replyKey))
        assertEquals(listOf(mainBoost, sibling), store.cachedBoosts(42))
        assertEquals(listOf(otherPost), store.cachedBoosts(43))
        invalidateSnapshotCache(POST_BOOSTS_SNAPSHOT_CACHE_KEY)
    }

    private fun boostCacheKey(viewer: String, forComments: Boolean): String {
        val base = if (forComments) {
            snapshotCacheKeyForSegment(POST_BOOSTS_SNAPSHOT_CACHE_KEY, "comments")
        } else {
            POST_BOOSTS_SNAPSHOT_CACHE_KEY
        }
        return snapshotCacheKeyForSegment(base, snapshotCacheViewerSegment(viewer))
    }
}
