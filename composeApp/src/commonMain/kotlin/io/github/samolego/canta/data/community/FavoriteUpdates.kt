package io.github.samolego.canta.data.community

import io.github.samolego.canta.data.AppBlobStorage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** 收藏内容的三种形态；落盘用 [key] 而不是枚举序号。 */
enum class FavoriteKind(val key: String) {
    PLAN("plan"),
    POST("post"),
    SHARED_PLAN("sharedPlan"),
}

/**
 * 一条收藏内容「更新」的比较依据。
 *
 * [comments] 是回复/评论数（只认增加）；[updatedAt] 是后端给的改动时间（分享集才有）；
 * [fingerprint] 是正文的指纹——标题、正文、包清单这些**内容**变了才算更新。
 * 票数、推荐数、点赞数不进来：别人投票不是这条收藏的更新，进来只会让红点常亮。
 */
data class FavoriteVersion(
    val comments: Int = 0,
    val updatedAt: String = "",
    val fingerprint: Int = 0,
)

/** 盘上一条：基线 + 是否亮着红点。 */
@Serializable
private data class Entry(
    val kind: String = "",
    val id: Long = 0L,
    val comments: Int = 0,
    val updatedAt: String = "",
    val fingerprint: Int = 0,
    val updated: Boolean = false,
)

@Serializable
private data class Blob(val entries: List<Entry> = emptyList())

/**
 * 「收藏的哪几条有更新、哪几条看过了」——只写本机，和三个收藏 store 一样不进后端。
 *
 * 第一次看到某条收藏只记基线、不亮红点：升级到这个版本时不能让历史收藏全部亮一遍。
 * 之后与基线比较，回复数涨了、内容指纹变了、分享集的 updated_at 变了，就把这一条标成
 * 「有更新」；基线同时推到最新，红点一直留到用户打开那一条（[acknowledge]）。
 */
class FavoriteUpdateStore(private val storage: AppBlobStorage) {

    private val json = Json { ignoreUnknownKeys = true }

    /** 盘上那一份，解码一次就留在内存里；null 表示还没读过。 */
    private var loaded: Blob? = null

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val writes = Channel<ByteArray>(Channel.UNLIMITED)

    private val _revision = MutableStateFlow(0L)

    /** 每次内存里的结论变了就 +1：界面拿它当重组键，不用轮询。 */
    val revision: StateFlow<Long> = _revision.asStateFlow()

    init {
        scope.launch {
            for (content in writes) runCatching { storage.write(content) }
        }
    }

    private fun blob(): Blob {
        loaded?.let { return it }
        val decoded = runCatching {
            storage.read()?.decodeToString()?.let { json.decodeFromString(Blob.serializer(), it) }
        }.getOrNull() ?: Blob()
        return decoded.also { loaded = it }
    }

    private fun read(kind: FavoriteKind): List<Entry> =
        blob().entries.filter { it.kind == kind.key }

    /** 有没有任何一条收藏亮着红点。 */
    fun hasUpdates(): Boolean = blob().entries.any { it.updated }

    fun updateCount(kind: FavoriteKind): Int = read(kind).count { it.updated }

    fun updatedIds(kind: FavoriteKind): Set<Long> =
        read(kind).filter { it.updated }.map { it.id }.toSet()

    fun isUpdated(kind: FavoriteKind, id: Long): Boolean =
        read(kind).any { it.id == id && it.updated }

    /**
     * 记下这次看到的版本，回答「这一条现在有没有更新」。
     *
     * 没有基线：只建基线，不亮红点；已有基线：回复数增加、内容指纹变化、分享集更新时间变化
     * 任一成立就标成有更新。基线一律推进到这次看到的版本，红点由 [acknowledge] 熄灭。
     */
    fun observe(kind: FavoriteKind, id: Long, version: FavoriteVersion): Boolean {
        if (id <= 0L) return false
        val current = blob()
        val index = current.entries.indexOfFirst { it.kind == kind.key && it.id == id }
        if (index < 0) {
            write(
                current.copy(
                    entries = current.entries + Entry(
                        kind = kind.key,
                        id = id,
                        comments = version.comments,
                        updatedAt = version.updatedAt,
                        fingerprint = version.fingerprint,
                    ),
                ),
            )
            return false
        }
        val old = current.entries[index]
        // 快照慢一拍（评论数比已知的少）：整条当陈旧，原样返回，别把基线倒退。
        if (version.comments < old.comments) return old.updated
        val changed = version.comments > old.comments ||
            (old.updatedAt.isNotEmpty() && version.updatedAt.isNotEmpty() && version.updatedAt != old.updatedAt) ||
            version.fingerprint != old.fingerprint
        if (!changed && old.sameAs(version)) return old.updated
        val next = old.copy(
            comments = version.comments,
            updatedAt = version.updatedAt,
            fingerprint = version.fingerprint,
            updated = old.updated || changed,
        )
        if (next == old) return old.updated
        write(current.copy(entries = current.entries.toMutableList().also { it[index] = next }))
        return next.updated
    }

    /**
     * 用户打开过这一条了：红点熄灭。
     *
     * 已经有的基线**不动**：后台检查（或进收藏页那次 observe）早已把它推到最新，
     * 这里若拿列表行里的版本再写一遍，慢一拍的行会把基线拉回旧版本、下一次检查又亮红点。
     * [version] 只在根本没有这一条时用来建基线。
     */
    fun acknowledge(kind: FavoriteKind, id: Long, version: FavoriteVersion? = null) {
        if (id <= 0L) return
        val current = blob()
        val index = current.entries.indexOfFirst { it.kind == kind.key && it.id == id }
        if (index < 0) {
            if (version == null) return
            write(
                current.copy(
                    entries = current.entries + Entry(
                        kind = kind.key,
                        id = id,
                        comments = version.comments,
                        updatedAt = version.updatedAt,
                        fingerprint = version.fingerprint,
                    ),
                ),
            )
            return
        }
        val old = current.entries[index]
        if (!old.updated) return
        write(
            current.copy(
                entries = current.entries.toMutableList().also { it[index] = old.copy(updated = false) },
            ),
        )
    }

    /** 取消收藏：这一条的基线与红点一起丢掉。 */
    fun forget(kind: FavoriteKind, id: Long) {
        val current = blob()
        val kept = current.entries.filterNot { it.kind == kind.key && it.id == id }
        if (kept.size == current.entries.size) return
        write(current.copy(entries = kept))
    }

    /**
     * 只留下 [ids] 里那些条目：取消收藏的、后端已经不存在的，都不该继续挂着红点。
     * 读列表失败时调用方不该调它——那趟是「不知道」，不是「没有了」。
     */
    fun retain(kind: FavoriteKind, ids: Set<Long>) {
        val current = blob()
        val kept = current.entries.filter { it.kind != kind.key || it.id in ids }
        if (kept.size == current.entries.size) return
        write(current.copy(entries = kept))
    }

    private fun write(next: Blob) {
        loaded = next
        writes.trySend(json.encodeToString(Blob.serializer(), next).encodeToByteArray())
        _revision.value = _revision.value + 1
    }
}

private fun Entry.sameAs(version: FavoriteVersion): Boolean =
    comments == version.comments && updatedAt == version.updatedAt && fingerprint == version.fingerprint

/** 方案：评论数 + 标题/备注/要卸的包。票数不算更新。 */
fun CommunityPlan.favoriteVersion(): FavoriteVersion = FavoriteVersion(
    comments = comments,
    fingerprint = favoriteFingerprint(title, note, packages.joinToString("\u0000")),
)

/** 帖子：回复数 + 标题/摘要（正文和摘要同源，标题改了也看得到）。 */
fun CommunityPost.favoriteVersion(): FavoriteVersion = FavoriteVersion(
    comments = comments,
    fingerprint = favoriteFingerprint(title, excerpt),
)

/** 分享集：评论数 + 更新时间 + 标题/摘要/应用清单（包名、名字、版本）。 */
fun SharedPlan.favoriteVersion(): FavoriteVersion = FavoriteVersion(
    comments = comments,
    updatedAt = updatedAt,
    fingerprint = favoriteFingerprint(
        title,
        summary,
        apps.joinToString("\u0000") { "${it.packageName}\u0001${it.name}\u0001${it.version}" },
    ),
)

/** FNV-1a（32 位）：只用来判断「内容变没变」，落盘体积小，不需要抗碰撞的密码学哈希。 */
private fun favoriteFingerprint(vararg parts: String): Int {
    var hash = 0x811c9dc5.toInt()
    for (part in parts) {
        for (ch in part) {
            hash = hash xor ch.code
            hash *= 0x01000193
        }
        // 段与段之间也打散一下，避免 ("ab","c") 与 ("a","bc") 拼成同一串。
        hash = hash xor 0x1f
        hash *= 0x01000193
    }
    return hash
}

/** 收藏更新检查的最小间隔：一次要读方案/帖子整表快照与分享集榜，不宜跟着三分钟一拍就查。 */
internal const val FAVORITE_UPDATE_CHECK_INTERVAL_MS = 10 * 60_000L

/**
 * 拉一次三条收藏的现况，逐条与 [updates] 的基线比对。
 *
 * 走的是现成的公开快照读：方案整表（[PlanRepository.plansAll]）、帖子整表（[PostStore.snapshotByIds]）、
 * 分享集榜（[SharedPlanStore.list]）——不为了每条收藏单独打一次详情。
 * 某一条读失败就跳过它：保留原基线，不误报红点，也不抹掉已经亮着的红点。
 * 返回这一趟有没有至少读到一类，供调用方决定要不要记「刚查过」。
 */
suspend fun refreshFavoriteUpdates(
    savedPlans: PlanSavedStore,
    postReads: PostReadStore,
    savedSharedPlans: SharedPlanSavedStore,
    updates: FavoriteUpdateStore,
    plans: PlanRepository,
    posts: PostStore,
    sharedPlans: SharedPlanStore,
    viewer: String,
): Boolean {
    var reachedAny = false

    val plansReached = refreshFavoriteKind(
        kind = FavoriteKind.PLAN,
        savedIds = { savedPlans.savedIds() },
        fetch = { ids ->
            plans.plansAll()?.let { rows ->
                val byId = rows.associateBy { it.id }
                ids.mapNotNull { id -> byId[id]?.let { id to it.favoriteVersion() } }.toMap()
            }
        },
        // 方案整表投影是完整的（上限 2000 远大于现有量）：快照里找不到的就是已经删了。
        pruneMissing = true,
        updates = updates,
    )
    if (plansReached) reachedAny = true

    val postsReached = refreshFavoriteKind(
        kind = FavoriteKind.POST,
        savedIds = { postReads.savedIds() },
        fetch = { ids ->
            posts.snapshotByIds(ids)?.associate { it.id to it.favoriteVersion() }
        },
        // 帖子快照是整表：找不到的就是已经删了。
        pruneMissing = true,
        updates = updates,
    )
    if (postsReached) reachedAny = true

    val sharedReached = refreshFavoriteKind(
        kind = FavoriteKind.SHARED_PLAN,
        savedIds = { savedSharedPlans.savedIds() },
        fetch = { sharedPlans.list(viewer)?.associate { it.id to it.favoriteVersion() } },
        // 分享集榜只发前 60 条（见 `shared-plan-write.js`）：不在榜里不等于删了，
        // 不能按「这一趟没看到」清掉收藏的基线和红点。
        pruneMissing = false,
        updates = updates,
    )
    if (sharedReached) reachedAny = true

    return reachedAny
}

/**
 * 一类收藏的刷新：先按收藏编号拉现况，再以**请求返回那一刻**的收藏列表为准写基线。
 *
 * 网络期间用户可能刚好取消了某一条：不重新读一遍收藏列表，就会把那条又写回基线里。
 * 拉不到（null）只去掉确实已经取消收藏的，保留其余基线，不误报也不抹掉已有红点。
 * [pruneMissing] 为真时，列表里没出现的收藏按「已删除」处理；只对完整列表成立。
 */
private suspend fun refreshFavoriteKind(
    kind: FavoriteKind,
    savedIds: () -> List<Long>,
    fetch: suspend (List<Long>) -> Map<Long, FavoriteVersion>?,
    pruneMissing: Boolean,
    updates: FavoriteUpdateStore,
): Boolean {
    val ids = savedIds()
    if (ids.isEmpty()) {
        updates.retain(kind, emptySet())
        return false
    }
    val rows = attempt { fetch(ids) }
    if (rows == null) {
        updates.retain(kind, savedIds().toSet())
        return false
    }
    val nowSaved = savedIds().toSet()
    nowSaved.forEach { id -> rows[id]?.let { updates.observe(kind, id, it) } }
    updates.retain(kind, if (pruneMissing) nowSaved.filter { it in rows }.toSet() else nowSaved)
    return true
}

/** 这一次没读到就答 null；协程取消照原样抛出去（不能把取消当网络失败吞掉）。 */
private suspend fun <T : Any> attempt(block: suspend () -> T?): T? = try {
    block()
} catch (e: CancellationException) {
    throw e
} catch (_: Exception) {
    null
}
