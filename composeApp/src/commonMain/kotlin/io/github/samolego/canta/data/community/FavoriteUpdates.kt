package io.github.samolego.canta.data.community

import io.github.samolego.canta.util.ioDispatcher

import io.github.samolego.canta.data.AppBlobStorage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** 收藏内容的四种形态；落盘用 [key] 而不是枚举序号。 */
enum class FavoriteKind(val key: String) {
    PLAN("plan"),
    POST("post"),
    SHARED_PLAN("sharedPlan"),
    APP("app"),
    AIRPORT("airport"),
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
    /** 这一条的标识：方案/帖子/分享集是编号的十进制，应用是包名。 */
    val key: String = "",
    /** 旧版本只存了数字编号（key 为空）：读到它时用它补出 key，写回时两者都保留。 */
    val id: Long = 0L,
    val comments: Int = 0,
    val updatedAt: String = "",
    val fingerprint: Int = 0,
    val updated: Boolean = false,
)

@Serializable
private data class Blob(val entries: List<Entry> = emptyList())

private fun Entry.sameAs(version: FavoriteVersion): Boolean =
    comments == version.comments && updatedAt == version.updatedAt && fingerprint == version.fingerprint

/**
 * 「收藏的哪几条有更新、哪几条看过了」——只写本机，和几个收藏 store 一样不进后端。
 *
 * 第一次看到某条收藏只记基线、不亮红点：升级到这个版本时不能让历史收藏全部亮一遍。
 * 之后与基线比较，回复数涨了、内容指纹变了、分享集的 updated_at 变了，就把这一条标成
 * 「有更新」；基线同时推到最新，红点一直留到用户打开那一条（[acknowledge]）。
 */
class FavoriteUpdateStore(private val storage: AppBlobStorage) {

    private val json = Json { ignoreUnknownKeys = true }

    /** 盘上那一份，解码一次就留在内存里；null 表示还没读过。 */
    private var loaded: Blob? = null

    private val scope = CoroutineScope(SupervisorJob() + ioDispatcher)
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
        // 旧版本只写了 id：补出 key，别让升级后的哪些收藏对不上基线。
        val migrated = if (decoded.entries.any { it.key.isEmpty() && it.id > 0L }) {
            decoded.copy(
                entries = decoded.entries.map { entry ->
                    if (entry.key.isEmpty() && entry.id > 0L) entry.copy(key = entry.id.toString()) else entry
                },
            )
        } else {
            decoded
        }
        return migrated.also { loaded = it }
    }

    private fun read(kind: FavoriteKind): List<Entry> =
        blob().entries.filter { it.kind == kind.key }

    private fun newEntry(kind: FavoriteKind, key: String, version: FavoriteVersion): Entry = Entry(
        kind = kind.key,
        key = key,
        id = key.toLongOrNull() ?: 0L,
        comments = version.comments,
        updatedAt = version.updatedAt,
        fingerprint = version.fingerprint,
    )

    /** 有没有任何一条收藏亮着红点。 */
    fun hasUpdates(): Boolean = blob().entries.any { it.updated }

    fun updateCount(kind: FavoriteKind): Int = read(kind).count { it.updated }

    /** 有更新的条目标识（数字编号是十进制字符串，应用是包名）。 */
    fun updatedKeys(kind: FavoriteKind): Set<String> =
        read(kind).filter { it.updated }.map { it.key }.toSet()

    fun updatedIds(kind: FavoriteKind): Set<Long> =
        updatedKeys(kind).mapNotNull { it.toLongOrNull() }.toSet()

    fun isUpdated(kind: FavoriteKind, key: String): Boolean =
        read(kind).any { it.key == key && it.updated }

    fun isUpdated(kind: FavoriteKind, id: Long): Boolean = isUpdated(kind, id.toString())

    /**
     * 记下这次看到的版本，回答「这一条现在有没有更新」。
     *
     * 没有基线：只建基线，不亮红点；已有基线：回复数增加、内容指纹变化、分享集更新时间变化
     * 任一成立就标成有更新。基线一律推进到这次看到的版本，红点由 [acknowledge] 熄灭。
     */
    fun observe(kind: FavoriteKind, key: String, version: FavoriteVersion): Boolean {
        if (key.isBlank()) return false
        val current = blob()
        val index = current.entries.indexOfFirst { it.kind == kind.key && it.key == key }
        if (index < 0) {
            write(current.copy(entries = current.entries + newEntry(kind, key, version)))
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

    fun observe(kind: FavoriteKind, id: Long, version: FavoriteVersion): Boolean =
        observe(kind, id.toString(), version)

    /**
     * 用户打开过这一条了：红点熄灭。
     *
     * 已经有的基线**不动**：后台检查（或进收藏页那次 observe）早已把它推到最新，
     * 这里若拿列表行里的版本再写一遍，慢一拍的行会把基线拉回旧版本、下一次检查又亮红点。
     * [version] 只在根本没有这一条时用来建基线。
     */
    fun acknowledge(kind: FavoriteKind, key: String, version: FavoriteVersion? = null) {
        if (key.isBlank()) return
        val current = blob()
        val index = current.entries.indexOfFirst { it.kind == kind.key && it.key == key }
        if (index < 0) {
            if (version == null) return
            write(current.copy(entries = current.entries + newEntry(kind, key, version)))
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

    fun acknowledge(kind: FavoriteKind, id: Long, version: FavoriteVersion? = null) =
        acknowledge(kind, id.toString(), version)

    /**
     * 「读到并看过」这一条：基线推进到 [version]，红点直接熄灭。
     *
     * 页面正开着时用这个（一次写完），不要拆成 observe 再 acknowledge——那样会先写一个
     * 「有更新」再写「已看」，后台这时撞上来就会看到中间态。计数比基线少时当陈旧，只熄红点、不动基线。
     */
    fun see(kind: FavoriteKind, key: String, version: FavoriteVersion) {
        if (key.isBlank()) return
        val current = blob()
        val index = current.entries.indexOfFirst { it.kind == kind.key && it.key == key }
        if (index < 0) {
            write(current.copy(entries = current.entries + newEntry(kind, key, version)))
            return
        }
        val old = current.entries[index]
        val next = if (version.comments < old.comments) {
            old.copy(updated = false)
        } else {
            old.copy(
                comments = version.comments,
                updatedAt = version.updatedAt,
                fingerprint = version.fingerprint,
                updated = false,
            )
        }
        if (next == old) return
        write(current.copy(entries = current.entries.toMutableList().also { it[index] = next }))
    }

    fun see(kind: FavoriteKind, id: Long, version: FavoriteVersion) = see(kind, id.toString(), version)

    /** 取消收藏：这一条的基线与红点一起丢掉。 */
    fun forget(kind: FavoriteKind, key: String) {
        val current = blob()
        val kept = current.entries.filterNot { it.kind == kind.key && it.key == key }
        if (kept.size == current.entries.size) return
        write(current.copy(entries = kept))
    }

    fun forget(kind: FavoriteKind, id: Long) = forget(kind, id.toString())

    /**
     * 只留下 [keys] 里那些条目：取消收藏的、后端已经不存在的，都不该继续挂着红点。
     * 读列表失败时调用方不该调它——那趟是「不知道」，不是「没有了」。
     */
    fun retainKeys(kind: FavoriteKind, keys: Set<String>) {
        val current = blob()
        val kept = current.entries.filter { it.kind != kind.key || it.key in keys }
        if (kept.size == current.entries.size) return
        write(current.copy(entries = kept))
    }

    /** 数字编号那一版（方案 / 帖子 / 分享集）；应用用包名调 [retainKeys]。 */
    fun retain(kind: FavoriteKind, ids: Set<Long>) =
        retainKeys(kind, ids.map { it.toString() }.toSet())

    private fun write(next: Blob) {
        loaded = next
        writes.trySend(json.encodeToString(Blob.serializer(), next).encodeToByteArray())
        _revision.value = _revision.value + 1
    }
}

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

/** 应用：评论数。正文没有可比较的版本，只认「评论变多了」。 */
fun appFavoriteVersion(comments: Int): FavoriteVersion = FavoriteVersion(comments = comments)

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

/** “我的”页入口的应用评论检查节流；进收藏详情返回后无需等满十分钟才亮红点。 */
internal const val FAVORITE_APP_MINE_CHECK_INTERVAL_MS = 30_000L

/** 一趟后台检查最多查几个收藏应用的评论数：每个应用一条请求，不为了红点把几十条全打一遍。 */
private const val APP_UPDATE_CHECK_LIMIT = 20

/**
 * 拉一次收藏的现况，逐条与 [updates] 的基线比对。
 *
 * 走的是现成的公开快照读：方案整表（[PlanRepository.plansAll]）、帖子整表（[PostStore.snapshotByIds]）、
 * 分享集榜（[SharedPlanStore.list]）——不为了每条收藏单独打一次详情；应用没有整表评论数，
 * 最近 [APP_UPDATE_CHECK_LIMIT] 个收藏应用各读一次评论线程。
 * 某一条读失败就跳过它：保留原基线，不误报红点，也不抹掉已经亮着的红点。
 * 返回这一趟有没有至少读到一类，供调用方决定要不要记「刚查过」。
 */
suspend fun refreshFavoriteUpdates(
    savedPlans: PlanSavedStore,
    postReads: PostReadStore,
    savedSharedPlans: SharedPlanSavedStore,
    savedApps: AppSavedStore,
    savedAirports: AirportSavedStore,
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

    if (refreshFavoriteAppUpdates(savedApps, updates, plans, viewer)) reachedAny = true

    if (refreshFavoriteAirportUpdates(savedAirports, updates, plans, viewer)) reachedAny = true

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
        updates.retainKeys(kind, emptySet())
        return false
    }
    val rows = attempt { fetch(ids) }
    if (rows == null) {
        updates.retainKeys(kind, savedIds().map { it.toString() }.toSet())
        return false
    }
    val nowSaved = savedIds()
    nowSaved.forEach { id -> rows[id]?.let { updates.observe(kind, id, it) } }
    val keep = if (pruneMissing) nowSaved.filter { it in rows } else nowSaved
    updates.retainKeys(kind, keep.map { it.toString() }.toSet())
    return true
}

/**
 * 收藏应用的刷新：逐个读评论数，读到的才写基线（读不到说明这趟没拿到，不能当成 0 条）。
 * 只查最近 [APP_UPDATE_CHECK_LIMIT] 个；不在这一批里的保留原基线，不按删除处理。
 */
suspend fun refreshFavoriteAppUpdates(
    savedApps: AppSavedStore,
    updates: FavoriteUpdateStore,
    plans: PlanRepository,
    viewer: String,
): Boolean {
    val ids = savedApps.savedPackages()
    if (ids.isEmpty()) {
        updates.retainKeys(FavoriteKind.APP, emptySet())
        return false
    }
    val counts = mutableMapOf<String, Int>()
    for (pkg in ids.take(APP_UPDATE_CHECK_LIMIT)) {
        // 不用 CommentEdgeRead 的进程缓存：别人新增的评论不会主动失效本机缓存。
        val count = attempt { plans.appCommentCount(pkg, viewer, fresh = true) } ?: continue
        counts[pkg] = count
    }
    val nowSaved = savedApps.savedPackages()
    if (counts.isEmpty()) {
        // 这一趟一条都没读到：只去掉确实取消收藏的，保留其余基线与红点。
        updates.retainKeys(FavoriteKind.APP, nowSaved.toSet())
        return false
    }
    counts.forEach { (pkg, count) ->
        if (pkg in nowSaved) updates.observe(FavoriteKind.APP, pkg, appFavoriteVersion(count))
    }
    updates.retainKeys(FavoriteKind.APP, nowSaved.toSet())
    return true
}

/**
 * 收藏机场的刷新：逐个读评论数，读到的才写基线（读不到不写，不当成 0 条）。
 * 只查最近 [APP_UPDATE_CHECK_LIMIT] 个；不在这一批里的保留原基线，不按删除处理。
 */
suspend fun refreshFavoriteAirportUpdates(
    savedAirports: AirportSavedStore,
    updates: FavoriteUpdateStore,
    plans: PlanRepository,
    viewer: String,
): Boolean {
    val ids = savedAirports.savedIds()
    if (ids.isEmpty()) {
        updates.retainKeys(FavoriteKind.AIRPORT, emptySet())
        return false
    }
    val counts = mutableMapOf<Long, Int>()
    for (id in ids.take(APP_UPDATE_CHECK_LIMIT)) {
        // 不用 CommentEdgeRead 的进程缓存：别人新增的评论不会主动失效本机缓存。
        val count = attempt { plans.airportCommentCount(id, viewer, fresh = true) } ?: continue
        counts[id] = count
    }
    val nowSaved = savedAirports.savedIds()
    if (counts.isEmpty()) {
        updates.retainKeys(FavoriteKind.AIRPORT, nowSaved.map { it.toString() }.toSet())
        return false
    }
    counts.forEach { (id, count) ->
        if (id in nowSaved) updates.observe(FavoriteKind.AIRPORT, id, appFavoriteVersion(count))
    }
    updates.retainKeys(FavoriteKind.AIRPORT, nowSaved.map { it.toString() }.toSet())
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
