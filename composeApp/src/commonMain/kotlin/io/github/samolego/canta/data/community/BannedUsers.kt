package io.github.samolego.canta.data.community

import io.github.samolego.canta.util.LogUtils
import io.github.samolego.canta.util.currentTimeMillis
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * 社区里**已经被封**的那几个身份号：界面拿它决定头像要不要盖戳、某条评论/某份方案要不要码住。
 *
 * 与 `util/BanRecord.kt` 那份完全是两件事，别混：
 *  * `BanRecord` 是**本机**的封禁档案——命中的是这台机器自己，整页停在 `BannedScreen`，离线生效；
 *  * 这一份是**别人的**封禁名单，只用来"不显示他写的东西"，名单里没有 token / 设备指纹，
 *    只有身份号。后端在 `private.canta_bans` 里记 user_id，`public.banned_identities()` 只把它
 *    的 id 放出来（理由也只在运维面板里用）。
 *
 * 为什么放一个进程级单例：头像、评论、方案卡、主页四个地方都要问"这个人被封了没有"，每个页面各
 * 拉一次名单等于一屏几十个请求。这里拉一次、缓存十分钟，界面订阅 [flow] 就能在名单到货时重绘。
 *
 * 名单为空是**正常状态**（大多数时候没人被封），所以 `isBanned` 对空串一律 false，不会把
 * 没有身份号的老评论误判成封禁。
 */
object BannedUsers {
    private const val TAG = "banned-users"

    /** 名单多久重问一次：封号是低频事件，十分钟足够，页面切来切去不会重复拉。 */
    private const val TTL_MS = 10 * 60 * 1000L

    /** 上一次没问到时，隔一分钟再试——断网期间别每个页面都去撞一次。 */
    private const val RETRY_MS = 60 * 1000L

    private val ids = MutableStateFlow<Set<String>>(emptySet())

    /** 界面订阅这一份：名单变了，头像的戳和评论的码住会跟着重画。 */
    val flow: StateFlow<Set<String>> = ids.asStateFlow()

    private val lock = Mutex()
    private var loadedAt = 0L
    private var attemptedAt = 0L

    /** 不等网络的那一版：组合函数里读它，配合 [flow] 的重组即可。 */
    fun snapshot(): Set<String> = ids.value

    /** [owner] 在不在名单里。空串、非数字串一律 false（不是"还没判断"，是"这个人没有身份号"）。 */
    fun isBanned(owner: String?): Boolean {
        val who = owner?.trim().orEmpty()
        if (who.isEmpty()) return false
        return who in ids.value
    }

    /**
     * 拿一次后端名单。[force] 为 true 时无视缓存。
     *
     * 返回这一趟拿到的名单；null = 没问到（断网、老后端没有这个函数）。**没问到不会把名单清空**：
     * 手上那份继续用，否则每次网络抖一下，满屏的封禁标记就闪一次。
     */
    suspend fun refresh(repository: PlanRepository, force: Boolean = false): Set<String>? = lock.withLock {
        val now = currentTimeMillis()
        if (!force) {
            if (loadedAt > 0 && now - loadedAt < TTL_MS) return ids.value
            if (attemptedAt > 0 && now - attemptedAt < RETRY_MS) return ids.value
        }
        attemptedAt = now
        val fresh = repository.bannedIdentities()
        if (fresh == null) {
            LogUtils.w(TAG, "封禁名单没拿到，继续用手上这一份（${ids.value.size} 个）")
            return null
        }
        if (fresh != ids.value) {
            LogUtils.i(TAG, "封禁名单：${fresh.size} 个身份号")
            ids.value = fresh
        }
        loadedAt = currentTimeMillis()
        fresh
    }

    /** 测试与后台刷新用：直接换掉手上这一份。 */
    fun publish(list: Collection<String>) {
        ids.value = list.map { it.trim() }.filter { it.isNotEmpty() }.toSet()
        loadedAt = currentTimeMillis()
    }
}
