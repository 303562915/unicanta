package io.github.samolego.canta.data.community

import io.github.samolego.canta.data.cache.ScreenCache
import kotlinx.serialization.Serializable

/**
 * 「我自己投过什么」的**本机**记忆：机场的认同 / 反对与星、众筹的认筹与发起、推荐条目的票。
 *
 * ## 为什么需要它
 *
 * 机场 / 众筹 / 推荐三片公开投影（Pages 上的 D1 快照，`GET /api/v1/airport-entries`、
 * `/api/v1/crowd-airports`、`/api/v1/recommendations`）是**匿名公开**的：同一份数据谁读都一样，
 * 里面没有 `mine` / `myStars` / `pledged` 这几格。它们本来就只有后端按 token 现算得出来。
 * 于是只要列表改走快照，投票按钮就一律不亮、推荐红点里「关我事」那条也失效——开关一直关着
 * 就是为了这个（见 [CommentEdgeRead] 顶上那几个 `..._SNAPSHOT_READ_ENABLED`）。
 *
 * 这个对象补的就是那一层：**写操作成功之后**在本机记一笔（[PlanRepository.voteAirport] /
 * `rateAirport` / `pledgeCrowdAirport` / `voteSuggestedApp` / `addCrowdAirport`），
 * 快照读回来之后由 [PlanRepository] 把这几笔叠到每一行上。
 *
 * ## 它**不是**服务端真值，也不假装是
 *
 * - 只活在这台设备的这一份 `ScreenCache` 文件里。换设备、清数据、重装，记录就没了。
 * - 没了之后按钮显示的是**「还没投过」**（`mine` = null / `myStars` = 0 / `pledged` = false），
 *   不是「投了反对」：`false` 只在真的投过反对、并且那一票当场写成功时才出现。两者在界面上是
 *   两件事——按钮不亮 vs 另一边亮着——所以这里不拿「没有记录」去冒充任何一边。
 * - 快照本身不因为这份记忆改变：票数、星、认筹人数仍然只有服务端算得出来，这里一个字都不改。
 * - 也不参与任何上报：不上传、不进统计、不给别人看。
 *
 * ## 落盘与线程
 *
 * 落盘直接用现成的 [ScreenCache]（它就是 [io.github.samolego.canta.data.AppBlobStorage] 那一层，
 * 见 `CantaAppDependencies` 里唯一的一次 `ScreenCache.bind`），规矩与别的页面快照一样：
 * 内存里一份、800 ms 合并写一次文件、解不开就当没有。这里不另造存储层。
 *
 * 读写与 [ScreenCache] 同一前提：都在 Compose 主线程派出去的协程里发生（投票来自按钮、
 * 叠加来自那些列表的加载），所以内存这份不加锁——与 `ScreenCache` 自己的注释同一口径。
 */
object MySnapshotVotes {

    /**
     * 盘上槽位。键里不带身份：这一份文件装的是**所有身份各自的那几笔**，每条记录的键里已经带了
     * 身份（见 [key]），再拆成很多份文件只是多几个要维护的文件名。
     *
     * 与别的快照同一规矩：[ScreenCache] 的 `SCHEMA_VERSION` 一升，这份记录跟着作废（那是「格式变了，
     * 旧数据不可信」的时刻，重新投一次就是）。用户不必为此清数据。
     */
    private const val CACHE_KEY: String = "community:my-votes"

    /** 盘上那一份：带身份的键 → 值的字符串写法。 */
    @Serializable
    private data class Blob(val entries: Map<String, String> = emptyMap())

    /** 三种记录的各自身份（键的第一段）。 */
    private const val KIND_AIRPORT_VOTE = "airportVote"
    private const val KIND_AIRPORT_STARS = "airportStars"
    private const val KIND_CROWD_PLEDGED = "crowdPledged"
    private const val KIND_CROWD_CREATED = "crowdCreated"
    private const val KIND_RECOMMEND_VOTE = "recommendVote"

    /** 布尔值的两种写法；星数直接写数字。 */
    private const val YES = "1"
    private const val NO = "0"

    /**
     * 进程内那份。`null` = 还没从盘上读过。
     *
     * 不每次读写都问 [ScreenCache]：叠加是「对每一行问一次」，一个 50 条的列表就是 100 次读；
     * 读内存这一份的开销与读一个 map 一样。
     */
    private var table: MutableMap<String, String>? = null

    /** 这一份表的现役实例；第一次用到时才从盘上解出来。 */
    private fun rows(): MutableMap<String, String> {
        table?.let { return it }
        val fromDisk = ScreenCache.get<Blob>(CACHE_KEY)?.entries.orEmpty()
        val fresh = fromDisk.toMutableMap()
        table = fresh
        return fresh
    }

    /**
     * 一条记录的键：身份 + 类别 + 目标 id。
     *
     * 用 `\u0000` 分隔而不是 `:`：身份是客户端自报的字符串（号码或名字），里面出现什么字符都不奇怪，
     * 分隔符要是能和内容撞上，两条记录就会互相盖掉。
     */
    private fun key(kind: String, viewer: String, id: Long): String =
        "$kind\u0000$viewer\u0000$id"

    /**
     * 记一笔并落盘；值没变就什么都不做（叠加与重复点击都会走到这里，没必要反复写文件）。
     *
     * 没有身份（[viewer] 空）时**不记**：那时没有「我」，记在一把共享钥匙上，换号之后就会把
     * 上一个人的票读到新号头上——那比「按钮不亮」错得多。
     */
    private fun write(kind: String, viewer: String, id: Long, value: String) {
        val who = viewer.trim()
        if (who.isEmpty() || id <= 0L) return
        val current = rows()
        val slot = key(kind, who, id)
        if (current[slot] == value) return
        current[slot] = value
        // 整份写回：这一份表很小（只有本人点过的那些），换来的是一次序列化就得一份完整状态。
        ScreenCache.put(CACHE_KEY, Blob(current.toMap()))
    }

    /** 读一条；没有这一格就是 `null`（= 「不知道」，调用方据此保留快照上的原值）。 */
    private fun read(kind: String, viewer: String, id: Long): String? {
        val who = viewer.trim()
        if (who.isEmpty() || id <= 0L) return null
        return rows()[key(kind, who, id)]
    }

    // ---------------------------------------------------------------- 写：只在服务端答成功之后

    /** 认同（`up = true`）或不认同（`false`）了一条机场。重复投是改，后写的覆盖先写的。 */
    fun markAirportVote(viewer: String, airportId: Long, up: Boolean) {
        write(KIND_AIRPORT_VOTE, viewer, airportId, if (up) YES else NO)
    }

    /** 给一条机场打了 [stars] 星（1–5，越界的不记：那不是后端可能给出的答案）。 */
    fun markAirportStars(viewer: String, airportId: Long, stars: Int) {
        if (stars !in 1..5) return
        write(KIND_AIRPORT_STARS, viewer, airportId, stars.toString())
    }

    /** 认筹了一团众筹。后端没有「撤销认筹」，所以这里只有「认过」一种值。 */
    fun markCrowdPledge(viewer: String, crowdId: Long) {
        write(KIND_CROWD_PLEDGED, viewer, crowdId, YES)
    }

    /**
     * 发起了一团众筹。
     *
     * 比任务清单多出来的这一笔：众筹投影里的 `mine` 是「这团我发起的」，它决定界面上还给不给
     * 认筹按钮（`CrowdAirport.joinable` = 还没关、没凑够、**也不是我发起的**）。少了这一笔，
     * 自己发的团在快照路径上会显示成可以认筹，点了后端必然拒——那是画错，不是少一格。
     */
    fun markCrowdCreated(viewer: String, crowdId: Long) {
        write(KIND_CROWD_CREATED, viewer, crowdId, YES)
    }

    /** 给一条推荐条目投了认同 / 不认同。 */
    fun markRecommendVote(viewer: String, appId: Long, agree: Boolean) {
        write(KIND_RECOMMEND_VOTE, viewer, appId, if (agree) YES else NO)
    }

    // ---------------------------------------------------------------- 读：叠加快照之前

    /** 我在这条机场上投了什么：`true` 认同、`false` 不认同、`null` 本机没有记录。 */
    fun airportMine(viewer: String, airportId: Long): Boolean? =
        when (read(KIND_AIRPORT_VOTE, viewer, airportId)) {
            YES -> true
            NO -> false
            else -> null
        }

    /** 我在这条机场上打了几星；`0` = 本机没有记录（与模型里「没打过 = 0」同一含义）。 */
    fun airportMyStars(viewer: String, airportId: Long): Int =
        read(KIND_AIRPORT_STARS, viewer, airportId)?.toIntOrNull() ?: 0

    /** 我认筹过这一团没有：`true` 认过，`null` 本机没有记录。 */
    fun crowdPledged(viewer: String, crowdId: Long): Boolean? =
        if (read(KIND_CROWD_PLEDGED, viewer, crowdId) == YES) true else null

    /** 这一团是不是我发起的：`true` 是，`null` 本机没有记录。 */
    fun crowdMine(viewer: String, crowdId: Long): Boolean? =
        if (read(KIND_CROWD_CREATED, viewer, crowdId) == YES) true else null

    /** 我在这条推荐条目上投了什么：`true` 认同、`false` 不认同、`null` 本机没有记录。 */
    fun recommendMine(viewer: String, appId: Long): Boolean? =
        when (read(KIND_RECOMMEND_VOTE, viewer, appId)) {
            YES -> true
            NO -> false
            else -> null
        }
}
