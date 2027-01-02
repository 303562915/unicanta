package io.github.samolego.canta.data.community

import io.github.samolego.canta.data.cache.ScreenCache
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject

/** 主帖沿用旧缓存键。楼层独立一份，两个表的 id 即使相同也不会相互覆盖。 */
internal class PostBoostSnapshot(private val rpc: CommunityClient, private val forComments: Boolean) {
    val route = if (forComments) "/api/v1/post-comment-boosts" else "/api/v1/post-boosts"
    val deleteRoute = if (forComments) "/api/v1/post-comment-boost-deletes" else "/api/v1/post-boost-deletes"
    private val baseKey = if (forComments) {
        snapshotCacheKeyForSegment(POST_BOOSTS_SNAPSHOT_CACHE_KEY, "comments")
    } else {
        POST_BOOSTS_SNAPSHOT_CACHE_KEY
    }

    private fun key(viewer: String) = snapshotCacheKeyForSegment(baseKey, snapshotCacheViewerSegment(viewer))

    private fun rows(viewer: String): List<PostBoost>? = ScreenCache.get(key(viewer))

    fun hasCache(viewer: String): Boolean = rows(viewer) != null

    fun cached(postId: Long, viewer: String): List<PostBoost>? = rows(viewer)?.filter { it.postId == postId }

    private val order = compareBy<PostBoost>({ it.createdAt }, { it.id })

    // refreshSelected 串行翻页。保持引用相等，每个调用就是一个独立 token；排队的刷新
    // 不能被前一个请求的正常结束或失败连带作废。只有已确认的写入才主动使同帖在途
    // GET 失效。
    private class Refresh(val viewer: String, val postId: Long)
    private val refreshing = mutableSetOf<Refresh>()

    private fun invalidateReads(viewer: String, postId: Long?) {
        refreshing.removeAll { it.viewer == viewer && (postId == null || it.postId == postId) }
    }

    /** 让这个查看者已经落盘和正在路上的 Boost 一起失效。 */
    fun discard(viewer: String) {
        invalidateReads(viewer, null)
        ScreenCache.remove(key(viewer))
    }

    /** 整帖删除时清掉所有查看者的这一份 Boost 缓存。 */
    fun discardAll() {
        refreshing.clear()
        invalidateSnapshotCache(baseKey)
    }

    /**
     * 删除某一楼时只摘掉它自己的 Boost，保留主帖缓存与其他楼层。
     *
     * 在途刷新不知道这栋楼刚被删，必须全部作废，否则迟到的旧页会把它重新写回来。
     */
    fun discardComment(commentId: Long, viewer: String) {
        if (commentId <= 0L) return
        invalidateReads(viewer, null)
        val all = rows(viewer) ?: return
        ScreenCache.put(key(viewer), all.filterNot { it.commentId == commentId })
    }

    private val edge = PublicSnapshotAdapter<PostBoost>(
        client = rpc.httpClient,
        baseUrl = COMMUNITY_SNAPSHOT_BASE_URL,
        route = route,
        enabled = { POST_BOOSTS_SNAPSHOT_READ_ENABLED },
        token = { rpc.token() },
        maxAgeSeconds = Long.MAX_VALUE,
        // refreshSelected 只管翻页，不把单帖结果当成整表写回。
        readCache = { null },
        writeCache = { _, _ -> },
        combine = { _, fresh -> fresh },
        decodePage = ::decodePage,
    )

    suspend fun read(postId: Long, viewer: String): List<PostBoost> {
        if (!POST_BOOSTS_SNAPSHOT_READ_ENABLED) return emptyList()
        val request = Refresh(viewer, postId)
        refreshing += request
        try {
            val cacheable = viewer.isNotBlank() || rpc.token().isEmpty()
            val fresh = edge.refreshSelected(
                limit = SNAPSHOT_ROWS_PER_PAGE,
                extraParams = mapOf("post" to postId.toString()),
            )
            if (request !in refreshing || fresh == null || fresh.any { it.postId != postId }) {
                return if (cacheable) cached(postId, viewer).orEmpty() else emptyList()
            }
            val sorted = fresh.distinctBy { it.id }.sortedWith(order)
            if (cacheable) {
                val otherPosts = rows(viewer).orEmpty().filterNot { it.postId == postId }
                ScreenCache.put(key(viewer), otherPosts + sorted)
            }
            return sorted
        } finally {
            refreshing.remove(request)
        }
    }

    fun added(boost: PostBoost, viewer: String): Boolean {
        invalidateReads(viewer, boost.postId)
        val all = rows(viewer) ?: return false
        val others = all.filterNot {
            it.id == boost.id || (it.postId == boost.postId && it.commentId == boost.commentId &&
                boost.authorId.isNotBlank() && it.authorId == boost.authorId)
        }
        ScreenCache.put(key(viewer), (others + boost).sortedWith(order))
        return true
    }

    internal data class Removal(val postId: Long?, val cacheUpdated: Boolean)

    fun findPostId(boostId: Long, postId: Long?, viewer: String): Long? =
        postId?.takeIf { it > 0L } ?: rows(viewer)?.firstOrNull { it.id == boostId }?.postId

    fun removed(boostId: Long, postId: Long?, viewer: String): Removal {
        val all = rows(viewer)
        val target = postId?.takeIf { it > 0L } ?: all?.firstOrNull { it.id == boostId }?.postId
        invalidateReads(viewer, target)
        if (all == null) return Removal(target, cacheUpdated = false)
        ScreenCache.put(key(viewer), all.filterNot { it.id == boostId })
        return Removal(target, cacheUpdated = true)
    }

    private fun decodePage(text: String): List<PostBoost>? {
        val items = snapshotItems(text) ?: return null
        return items.map { decode(it) ?: return null }
    }

    fun decode(row: JsonObject): PostBoost? {
        val id = row.snapshotLong("id")
        val postId = row.snapshotLong("post_id")
        if (id <= 0L || postId <= 0L) return null
        val commentId = when (row["comment_id"]) {
            null, JsonNull -> null
            else -> row.snapshotLong("comment_id").takeIf { it > 0L } ?: return null
        }
        if (forComments != (commentId != null)) return null
        return PostBoost(
            id = id,
            postId = postId,
            commentId = commentId,
            author = row.snapshotText("author"),
            authorId = row.snapshotText("author_id"),
            body = row.snapshotText("body"),
            createdAt = row.snapshotText("created_at"),
        )
    }
}
