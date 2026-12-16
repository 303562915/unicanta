package io.github.samolego.canta.data.community

import io.github.samolego.canta.data.cache.ScreenCache
import kotlinx.serialization.Serializable

/**
 * 「这条帖子我赞过没有 / 这条是不是我发的 / 我 boost 过没有 / 这一票是不是我投的」的**本机**记忆。
 *
 * ## 为什么需要它
 *
 * 帖子 / 回帖 / boost / 包新增上报这几片公开投影（Pages 上的 D1 快照，`GET /api/v1/posts`、
 * `/api/v1/post-comments`、`/api/v1/post-boosts`、`/api/v1/package-additions`）是**匿名公开**的：
 * 同一份数据谁读都一样，里面没有 `mine_like` / `mine` 这几格。它们本来就只有后端按 token 现算得出来。
 * 于是只要列表改走快照，自己赞过的那颗心就不亮、自己那条帖子也没有「我的」标记——五个读开关一直
 * 按在 false 上就是为了这个（见 [CommentEdgeRead] 里那组 `..._SNAPSHOT_READ_ENABLED`）。
 *
 * 这个对象补的就是那一层：**写操作成功之后**在本机记一笔（[PostStore.like] / [PostStore.add] /
 * [PostStore.boost]，以及 `PackageAdditionsRepository.vote` / `report`），快照读的那一层再由
 * [PostStore] 与 `PackageAdditionsRepository` 把这几笔叠到每一行上。
 *
 * ## 它**不是**服务端真值，也不假装是
 *
 * - 只活在这台设备的这一份 `ScreenCache` 文件里。换设备、清数据、重装，记录就没了。
 * - 没了之后按钮显示的是**「还没赞过」**（`false` / `null`），不是「赞过又取消了」：`false` 只在
 *   真的取消、并且那一次当场写成功时才出现。两者在界面上是两件事——心不亮 vs 心亮着——所以这里
 *   不拿「没有记录」去冒充任何一边。
 * - 赞数与 boost 内容仍然只有服务端算得出来，这里一个字都不改。
 * - 也不参与任何上报：不上传、不进统计、不给别人看。
 *
 * ## 身份从哪来
 *
 * 与 [MySnapshotVotes] 同一套口径：键里带身份，没有身份就不记（记在一把共享钥匙上，换号之后会把
 * 上一个人的赞读到新号头上，那比「心不亮」错得多）。
 *
 * 区别只在**身份怎么拿**：[MySnapshotVotes] 的调用点（`PlanRepository` 的投票方法）手上一直有
 * `viewer`，所以它是参数；这个对象的调用点（[PostStore.like] 这类）签名里**没有**身份，只有
 * `rpc.token()`。于是这里沿用界面喂给 `PlanRepository` 的同一个身份
 * （`identity.owner.ifEmpty { identity.token }`，见 `CantaApp`）——同一台设备、同一份设置，
 * 两处算出来是同一个字符串。进程里还没读到身份（[DeviceIdentity.remembered] 为 null）时
 * 一律不记、一律答「没有记录」，不退回拿 token 之外的任何东西去猜。
 *
 * ## 落盘与线程
 *
 * 落盘直接用现成的 [ScreenCache]（与 [MySnapshotVotes] 同一条路：内存一份、800 ms 合并写一次文件、
 * 解不开就当没有），不另造存储层。读写与 [ScreenCache] 同一前提：都在主线程派出去的协程里发生，
 * 所以内存这一份不加锁。
 */
object MyPostVotes {

    /**
     * 盘上槽位。键里不带身份：这一份文件装的是**所有身份各自的那几笔**，每条记录的键里已经带了
     * 身份（见 [key]）。
     *
     * 与别的快照同一规矩：[ScreenCache] 的 `SCHEMA_VERSION` 一升，这份记录跟着作废（那是「格式变了，
     * 旧数据不可信」的时刻，重新点一次赞就是）。用户不必为此清数据。
     */
    private const val CACHE_KEY: String = "community:my-post-votes"

    /** 盘上那一份：带身份的键 → 值的字符串写法。 */
    @Serializable
    private data class Blob(val entries: Map<String, String> = emptyMap())

    /** 五种记录（键的第一段）。 */
    private const val KIND_POST_LIKE = "postLike"
    private const val KIND_POST_MINE = "postMine"
    private const val KIND_POST_BOOST = "postBoost"
    private const val KIND_POST_COMMENT_LIKE = "postCommentLike"
    private const val KIND_PACKAGE_ADDITION_VOTE = "packageAdditionVote"

    /** 布尔值的两种写法。 */
    private const val YES = "1"
    private const val NO = "0"

    /**
     * 进程内那份。`null` = 还没从盘上读过。
     *
     * 不每次读写都问 [ScreenCache]：叠加是「对每一行问两次」，一页 50 条就是 100 次读；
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
     * 用 `\u0000` 分隔而不是 `:`：身份是客户端自报的字符串（号码或 token），里面出现什么字符都不奇怪，
     * 分隔符要是能和内容撞上，两条记录就会互相盖掉。与 [MySnapshotVotes] 同一个写法。
     */
    private fun key(kind: String, viewer: String, id: Long): String =
        "$kind\u0000$viewer\u0000$id"

    /**
     * 这一份记忆算在谁头上；没有身份时是空串（[write] / [read] 会当「不记 / 不知道」处理）。
     *
     * 取法与界面喂给 `PlanRepository` 的 `viewer` / `voter` 完全一致：
     * `identity.owner.ifEmpty { identity.token }`。见这个对象顶上「身份从哪来」那段。
     */
    private fun viewer(): String = rememberedViewerKey()

    /** 读口可显式给查看者（仓储已知道当前 viewer 时）；空串沿用进程记住的那份。 */
    private fun viewerOr(input: String): String = input.trim().ifEmpty { viewer() }

    /**
     * 记一笔并落盘；值没变就什么都不做（叠加与重复点击都会走到这里，没必要反复写文件）。
     *
     * 没有身份（[viewer] 空）时**不记**，理由见这个对象顶上那段。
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

    /** 读一条；没有这一格就是 `null`（= 「不知道」，调用方据此保留投影上的原值）。 */
    private fun read(kind: String, viewer: String, id: Long): String? {
        val who = viewer.trim()
        if (who.isEmpty() || id <= 0L) return null
        return rows()[key(kind, who, id)]
    }

    // ---------------------------------------------------------------- 写：只在服务端答成功之后

    /** 赞（`liked = true`）或取消赞（`false`）了一条帖子。重复点是改，后写的覆盖先写的。 */
    fun markPostLiked(id: Long, liked: Boolean) {
        write(KIND_POST_LIKE, viewer(), id, if (liked) YES else NO)
    }

    /**
     * 这条帖子是我发的。
     *
     * 只有一种值：帖子发出去之后不会变回「不是我发的」。删掉了这一笔也不清（那条帖子本来就不在
     * 投影里了；清它需要一次「按 id 扫全表」的写，不值得）。
     */
    fun markPostMine(id: Long) {
        write(KIND_POST_MINE, viewer(), id, YES)
    }

    /**
     * 我给这条帖子发过 boost。
     *
     * 后端对「同一个人 + 同一条帖子」只留一条，重复发答 `already`；所以这一格只回答「还能不能再发」。
     * 撤销（[PostStore.deleteBoost]）拿的是 boost 自己的 id、手上没有帖子 id，这里**不反写**：
     * 撤销之后本机仍记着「发过」，界面上最多是把「＋ boost」按钮当作已经发过——而气泡本身来自投影里
     * 那份 boost 列表（那是真值），看得到、撤得掉，不会因此画错。
     */
    fun markPostBoosted(id: Long) {
        write(KIND_POST_BOOST, viewer(), id, YES)
    }

    /**
     * 赞（`liked = true`）或取消赞（`false`）了一条回帖。
     *
     * 现在没有调用点：**后端与投影都没有「回帖点赞」这一路**（`PostComment` 模型里也没有 `liked`
     * 这一格，只有方案评论 `PlanComment` 有）。这一对方法与另外四对同一套写法、同一个槽位，等
     * 那一路上线时直接接上就行；在那之前它一个字节都不读也不写。
     */
    fun markPostCommentLiked(id: Long, liked: Boolean) {
        write(KIND_POST_COMMENT_LIKE, viewer(), id, if (liked) YES else NO)
    }

    /**
     * 给一条包新增上报投了票：`agree = true` 认同（该收进库），`false` 不认同。
     *
     * 这一片投影里同样没有 `mine`（见 `PackageAdditions` 里的 `decodePackageAdditionSnapshotPage`），
     * 而它就摆在那一屏的「还差几票」旁边，不补就会把「我投过了」画成「还没投」。
     */
    fun markPackageAdditionVote(id: Long, agree: Boolean) {
        write(KIND_PACKAGE_ADDITION_VOTE, viewer(), id, if (agree) YES else NO)
    }

    // ---------------------------------------------------------------- 读：叠加快照之前

    /** 我赞过这条帖子没有；本机没有记录 = `false`（= 还没赞过，不是「赞过又取消」）。 */
    fun postLiked(id: Long, forViewer: String = ""): Boolean =
        read(KIND_POST_LIKE, viewerOr(forViewer), id) == YES

    /** 这条帖子是不是我发的；本机没有记录 = `false`。 */
    fun postMine(id: Long, forViewer: String = ""): Boolean =
        read(KIND_POST_MINE, viewerOr(forViewer), id) == YES

    /** 我 boost 过这条帖子没有；本机没有记录 = `false`。 */
    fun postBoosted(id: Long, forViewer: String = ""): Boolean =
        read(KIND_POST_BOOST, viewerOr(forViewer), id) == YES

    /** 我赞过这条回帖没有；本机没有记录 = `false`（目前没有调用点，见 [markPostCommentLiked]）。 */
    fun postCommentLiked(id: Long, forViewer: String = ""): Boolean =
        read(KIND_POST_COMMENT_LIKE, viewerOr(forViewer), id) == YES

    /**
     * 我在一条包新增上报上投了什么：`true` 认同、`false` 不认同、`null` 本机没有记录。
     *
     * 与 [postLiked] 那几对不同：`PackageAddition.mine` 本来就是 `Boolean?`，`null` 是「不知道」，
     * 所以这里也把三者分开——没记录时保持投影原样（按钮不点亮），而不是画成投了反对。
     */
    fun packageAdditionMine(id: Long, forViewer: String = ""): Boolean? =
        when (read(KIND_PACKAGE_ADDITION_VOTE, viewerOr(forViewer), id)) {
            YES -> true
            NO -> false
            else -> null
        }
}
