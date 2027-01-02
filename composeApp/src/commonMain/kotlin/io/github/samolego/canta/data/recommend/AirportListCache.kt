package io.github.samolego.canta.data.recommend

import io.github.samolego.canta.util.ioDispatcher

import io.github.samolego.canta.data.AppBlobStorage
import io.github.samolego.canta.util.LogUtils
import io.github.samolego.canta.util.currentTimeMillis
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * 机场页两格（排行 / 众筹）上一次拉到的整份列表，落在本机文件里。
 *
 * 为什么需要：这些列表以前只有进程内那一份（`AirportTabState`、或页面自己的 `remember`），
 * 活不过进程回收，切 tab 也会重建。冷启动 / 被系统杀过之后进机场页，内存是空的，只能等
 * `airport_entries` / `crowd_airports` 那趟网络——国内线路慢的时候就是一屏空白加转圈，
 * 用户得自己下拉刷新第二次才看得见。写盘之后，进来先用上次那份画，网络回来再换。
 *
 * 身份（`who`）一起存：`agrees` / `mine` / `pledged` 里含着"我投了什么、认了多少"，换身份还画
 * 上一份会变成错的信息。键对不上就当没缓存，退回一次正常加载。
 *
 * 与 [AirportCatalog] 的分工：价目目录（多少钱多少流量）是公开静态文件，单独一份磁盘缓存；
 * 这里存的是社区条目（票数、评价、众筹进度）。两者在榜单里按名字合并。
 */
@Serializable
private data class AirportListBlob(
    /** 写这份缓存时的身份；空串表示"不知道是谁"（还没设过身份）。 */
    val who: String = "",
    /** 写盘时间，排障用；不参与判断新鲜度——机场票数变化慢，旧一份照样能画。 */
    val savedAt: Long = 0L,
    val entries: List<CommunityAirport> = emptyList(),
)

/** 众筹那一格；形状与 [AirportListBlob] 一致，只是条目类型不同。 */
@Serializable
private data class CrowdListBlob(
    val who: String = "",
    val savedAt: Long = 0L,
    val entries: List<CrowdAirport> = emptyList(),
    // 旧缓存含个人认筹态，只有新写入的完整 D1 投影可以跨身份复用。
    val publicProjection: Boolean = false,
)

object AirportListCache {

    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    private val scope = CoroutineScope(SupervisorJob() + ioDispatcher)

    private var airportStorage: AppBlobStorage? = null

    private var crowdStorage: AppBlobStorage? = null

    private var airports: AirportListBlob? = null

    private var crowds: CrowdListBlob? = null
    private val crowdWriteLock = Mutex()

    private var airportsLoaded = false

    private var crowdsLoaded = false

    /**
     * 接上落盘。App 启动时调一次（见 `cantaAppDependencies`）；没接上时这一层就是空的。
     *
     * 启动这一下同步读，和别的初始化重叠，别留到第一屏的 `read` 里卡首帧。
     */
    fun bind(storage: AppBlobStorage, crowdStorage: AppBlobStorage = storage) {
        this.airportStorage = storage
        this.crowdStorage = crowdStorage
        ensureAirports()
        ensureCrowds()
    }

    /**
     * 排行那一格上一次那份列表（同步读，首帧可用）。没有缓存、或者缓存是另一个身份的，返回空表。
     *
     * 空表不是错误：调用方照旧走一趟网络，只是屏幕上是转圈而不是旧数据。
     */
    fun read(who: String): List<CommunityAirport> {
        val blob = ensureAirports() ?: return emptyList()
        if (blob.entries.isEmpty()) return emptyList()
        if (!sameOwner(blob.who, who)) return emptyList()
        LogUtils.i(LogUtils.ROUTE_TAG, "机场榜单 · 盘上那份（${blob.entries.size} 家）先画")
        return blob.entries
    }

    /** null 为没有这份缓存；空列表则是一次成功的全量刷新。 */
    internal fun crowdProjection(): List<CrowdAirport>? =
        ensureCrowds()?.takeIf { it.publicProjection }?.entries

    internal fun cachedCrowd(who: String): List<CrowdAirport>? =
        ensureCrowds()?.takeIf { it.publicProjection || it.who == who }?.entries

    fun readCrowd(who: String): List<CrowdAirport> = cachedCrowd(who).orEmpty()

    /**
     * 把刚拉到的排行列表写下来（内存立刻生效，文件写后台）。
     *
     * 空表不写：那多半是"这一趟没拉到"或后端刚上线还没有条目，写下去会把上一份好数据抹掉，
     * 下次冷启动就又是空白。
     */
    fun write(who: String, entries: List<CommunityAirport>) {
        if (entries.isEmpty()) return
        val blob = AirportListBlob(who = who, savedAt = currentTimeMillis(), entries = entries)
        airports = blob
        airportsLoaded = true
        val sink = airportStorage ?: return
        val text = runCatching {
            json.encodeToString(AirportListBlob.serializer(), blob)
        }.getOrNull()
        if (text == null) {
            LogUtils.w(LogUtils.ROUTE_TAG, "机场榜单 · 落盘失败（序列化不出去）")
            return
        }
        scope.launch {
            // 写不进去不该影响这一次显示：下次进来再写；日志里留一笔，排障时有据可查。
            runCatching { sink.write(text.encodeToByteArray()) }
                .onSuccess { LogUtils.i(LogUtils.ROUTE_TAG, "机场榜单 · 已落盘（${blob.entries.size} 家）") }
                .onFailure { LogUtils.w(LogUtils.ROUTE_TAG, "机场榜单 · 落盘失败：${it.message}") }
        }
    }

    /** 完整 D1 投影包含零条的情形。个人认筹态在读取时按当前身份叠加。 */
    internal fun writeCrowdProjection(entries: List<CrowdAirport>) {
        saveCrowd(CrowdListBlob(savedAt = currentTimeMillis(), entries = entries, publicProjection = true))
    }

    fun writeCrowd(who: String, entries: List<CrowdAirport>) {
        saveCrowd(CrowdListBlob(who = who, savedAt = currentTimeMillis(), entries = entries))
    }

    /** 写操作成功后，旧人数和条目集合不能再阻止读取较新的远端快照。 */
    internal fun clearCrowd() {
        saveCrowd(null)
    }

    private fun saveCrowd(blob: CrowdListBlob?) {
        crowds = blob
        crowdsLoaded = true
        val sink = crowdStorage ?: return
        scope.launch {
            crowdWriteLock.withLock {
                // 后台任务可能乱序启动，旧列表不能在归档或清空后写回。
                if (crowds !== blob) return@withLock
                runCatching {
                    val text = blob?.let { json.encodeToString(CrowdListBlob.serializer(), it) }.orEmpty()
                    sink.write(text.encodeToByteArray())
                }.onFailure { LogUtils.w(LogUtils.ROUTE_TAG, "机场众筹 · 落盘失败：${it.message}") }
            }
        }
    }

    /** 丢掉两份缓存（退出身份这类场景用）；下一次 `read` 就是空表。 */
    fun clear() {
        airports = AirportListBlob()
        clearCrowd()
        airportsLoaded = true
        val sink = airportStorage
        if (sink != null) scope.launch { runCatching { sink.write(ByteArray(0)) } }
    }

    /**
     * 盘上那份排行列表，只读一次。
     *
     * 读不出来（第一次运行 / 文件被清 / 旧格式）就当没有——这一层是加速，不是来源，
     * 不允许它把页面搞崩。
     */
    private fun ensureAirports(): AirportListBlob? {
        airports?.let { return it }
        if (airportsLoaded) return null
        // 还没接上落盘（测试、或启动那一行还没跑到）时不算"已经读过一次"：接上之后还要能读。
        val sink = airportStorage ?: return null
        // 读盘本身抛错（权限、瞬时 IO）不算"读过了"：这一次返回空，下一次进来还能再试。
        // 以前是先置标记再读，一次异常就把这层缓存永久关掉，看起来就像"根本没做磁盘缓存"。
        val raw = runCatching { sink.read() }.getOrNull() ?: return null
        airportsLoaded = true
        val blob = decode(raw, AirportListBlob.serializer()) ?: return null
        airports = blob
        return blob
    }

    private fun ensureCrowds(): CrowdListBlob? {
        crowds?.let { return it }
        if (crowdsLoaded) return null
        val sink = crowdStorage ?: return null
        val raw = runCatching { sink.read() }.getOrNull() ?: return null
        crowdsLoaded = true
        val blob = decode(raw, CrowdListBlob.serializer()) ?: return null
        crowds = blob
        return blob
    }

    private fun <T> decode(raw: ByteArray, serializer: KSerializer<T>): T? = runCatching {
        raw.decodeToString().takeIf { it.isNotBlank() }
            ?.let { json.decodeFromString(serializer, it) }
    }.getOrNull()

    /** 两边都认得出身份且不一致 → 不是这个人的列表，不用。 */
    private fun sameOwner(stored: String, query: String): Boolean =
        stored.isEmpty() || query.isEmpty() || stored == query
}
