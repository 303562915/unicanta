package io.github.samolego.canta.data.community

import io.github.samolego.canta.data.cache.ScreenCache
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

/**
 * 评论磁盘缓存（ScreenCache）必须按查看者隔离：
 * 匿名单独一格，不同身份/不同 target/不同 kind 互不串，invalidate 清掉该评论的所有查看者变体。
 */
class CommentEdgeCacheKeyTest {

    private fun comment(liked: Boolean, authorId: String = "") = PlanComment(
        author = "tester",
        body = "body",
        createdAt = "2026-12-17T00:00:00.000000Z",
        id = 1L,
        authorId = authorId,
        liked = liked,
    )

    @Test
    fun diskKeysSeparateViewersAnonymousAndTargets() {
        val kind = COMMENT_KIND_PLAN
        val target = "42"
        val alice = commentDiskCacheKey(kind, target, "10001")
        val bob = commentDiskCacheKey(kind, target, "10002")
        val anonymous = commentDiskCacheKey(kind, target, "")
        val blankViewer = commentDiskCacheKey(kind, target, "   ")

        assertNotEquals(alice, bob)
        assertNotEquals(alice, anonymous)
        assertNotEquals(bob, anonymous)
        assertEquals(anonymous, blankViewer)
        assertNotEquals(commentDiskCacheKey(kind, "43", "10001"), alice)
        assertNotEquals(commentDiskCacheKey(COMMENT_KIND_APP, target, "10001"), alice)
        // 同一对象的列表缓存与 CommentThread 线程快照缓存必须各占一格，类型不同不能互相覆盖。
        assertNotEquals(commentThreadsDiskCacheKey(kind, target, "10001"), alice)
        assertNotEquals(commentThreadsDiskCacheKey(kind, target, "10001"), commentThreadsDiskCacheKey(kind, target, "10002"))
        assertNotEquals(commentThreadsDiskCacheKey(kind, target, "10001"), commentThreadsDiskCacheKey(kind, target, ""))
    }

    @Test
    fun unknownViewerWithATokenIsNotPersisted() {
        val kind = COMMENT_KIND_APP
        val target = "com.example.app"
        assertNull(commentDiskCacheKeyFor(kind, target, "", "token"))
        assertNull(commentThreadsDiskCacheKeyFor(kind, target, "", "token"))
        assertEquals(commentDiskCacheKey(kind, target, ""), commentDiskCacheKeyFor(kind, target, "", ""))
        assertEquals(
            commentDiskCacheKey(kind, target, "10001"),
            commentDiskCacheKeyFor(kind, target, "10001", "token"),
        )
        assertEquals(
            commentThreadsDiskCacheKey(kind, target, "10001"),
            commentThreadsDiskCacheKeyFor(kind, target, "10001", "token"),
        )
    }

    @Test
    fun persistedCommentsOfOneViewerNeverReadAsAnother() {
        val kind = COMMENT_KIND_APP
        val target = "com.example.cache-isolation"
        val aliceKey = commentDiskCacheKey(kind, target, "10001")
        val bobKey = commentDiskCacheKey(kind, target, "10002")
        val anonKey = commentDiskCacheKey(kind, target, "")
        ScreenCache.put(aliceKey, listOf(comment(liked = true, authorId = "10001")))
        ScreenCache.put(bobKey, listOf(comment(liked = false, authorId = "10002")))
        ScreenCache.put(anonKey, listOf(comment(liked = false)))

        assertEquals(true, ScreenCache.get<List<PlanComment>>(aliceKey)?.single()?.liked)
        assertEquals("10001", ScreenCache.get<List<PlanComment>>(aliceKey)?.single()?.authorId)
        assertEquals(false, ScreenCache.get<List<PlanComment>>(bobKey)?.single()?.liked)
        assertEquals("10002", ScreenCache.get<List<PlanComment>>(bobKey)?.single()?.authorId)
        assertEquals(false, ScreenCache.get<List<PlanComment>>(anonKey)?.single()?.liked)
        assertEquals("", ScreenCache.get<List<PlanComment>>(anonKey)?.single()?.authorId)

        ScreenCache.remove(aliceKey)
        ScreenCache.remove(bobKey)
        ScreenCache.remove(anonKey)
    }

    @Test
    fun commentListAndThreadSnapshotKeysDoNotOverwriteEachOther() {
        val kind = COMMENT_KIND_PLAN
        val target = "cache-variant-42"
        val listKey = commentDiskCacheKey(kind, target, "10001")
        val snapshotKey = commentThreadsDiskCacheKey(kind, target, "10001")
        assertNotEquals(listKey, snapshotKey)
        ScreenCache.put(listKey, listOf(comment(liked = true, authorId = "10001")))
        ScreenCache.put(snapshotKey, listOf(comment(liked = false)))

        assertEquals(true, ScreenCache.get<List<PlanComment>>(listKey)?.single()?.liked)
        assertEquals(false, ScreenCache.get<List<PlanComment>>(snapshotKey)?.single()?.liked)

        ScreenCache.remove(listKey)
        ScreenCache.remove(snapshotKey)
    }

    @Test
    fun invalidateRemovesEveryViewerVariantOnDiskButKeepsOtherTargets() {
        val kind = COMMENT_KIND_PLAN
        val target = "cache-invalidate-42"
        val viewerKeys = listOf("10001", "10002", "").map { commentDiskCacheKey(kind, target, it) }
        val snapshotKeys = listOf("10001", "10002", "").map { commentThreadsDiskCacheKey(kind, target, it) }
        viewerKeys.forEach { key -> ScreenCache.put(key, listOf(comment(liked = true, authorId = "10001"))) }
        snapshotKeys.forEach { key -> ScreenCache.put(key, listOf(comment(liked = true, authorId = "10001"))) }
        val otherKey = commentDiskCacheKey(kind, "cache-invalidate-43", "10001")
        ScreenCache.put(otherKey, listOf(comment(liked = false)))

        val reader = CommentEdgeRead(
            HttpClient(MockEngine { error("tests must not use the network") }),
            "https://example.invalid",
        )
        reader.invalidate(kind, target)

        viewerKeys.forEach { key -> assertNull(ScreenCache.get<List<PlanComment>>(key)) }
        snapshotKeys.forEach { key -> assertNull(ScreenCache.get<List<PlanComment>>(key)) }
        assertNotNull(ScreenCache.get<List<PlanComment>>(otherKey))
        ScreenCache.remove(otherKey)
    }
}
