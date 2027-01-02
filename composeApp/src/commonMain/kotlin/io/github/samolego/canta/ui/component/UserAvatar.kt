package io.github.samolego.canta.ui.component

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.Dp
import io.github.samolego.canta.data.community.AiSender
import io.github.samolego.canta.data.community.AvatarMissStore
import io.github.samolego.canta.data.community.BannedUsers
import io.github.samolego.canta.data.community.ImageStore
import io.github.samolego.canta.data.imagebed.ImageBed
import io.github.samolego.canta.util.LogUtils
import io.github.samolego.canta.util.ioDispatcher
import io.github.samolego.canta.util.platformSynchronized
import io.github.samolego.canta.util.currentTimeMillis
import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.http.HttpHeaders
import io.ktor.http.isSuccess
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.jetbrains.compose.resources.decodeToImageBitmap
import io.github.samolego.canta.generated.resources.ua_view_avatar
import org.jetbrains.compose.resources.stringResource
import io.github.samolego.canta.generated.resources.Res

/**
 * 这一趟进程里解好的头像，键是图床直链。
 *
 * 为什么要一个进程级的表：同一个人的头像会同时出现在「我的」、个人页、评论列表和聊天气泡里，
 * 同一张图每处各下一次既慢又费流量；而重组（滚动、主题切换）比网络快得多，没有这一层就会反复
 * 下载同一张。
 *
 * **不是 Compose 状态**：它只在 [LaunchedEffect]、[remember] 里被读写，不参与快照，所以放成普通
 * `mutableMapOf` 就够了——把一个 `ImageBitmap` 塞进 `mutableStateOf` 会随每次进页面通知所有读者
 * 重组，而这里要的只是"下次别下载"。
 */
private object AvatarCache {
    val map = mutableMapOf<String, ImageBitmap>()

    /**
     * 失败过的地址 → 失败的时间。
     *
     * 没设过头像的人占多数，而头像地址是可以从身份号**推**出来的（见 [personAvatarUrl]），所以
     * 一屏几十行就是几十个 404。不记这一笔的话，每次重组、每次翻页都会再问一遍图床。
     *
     * 这一笔跟着 [AvatarMissStore] 一起落盘：进程被杀之后再进页面也不用重问。只认
     * [AVATAR_MISS_TTL_MS] 这么久（理由见那个常量），过期就当作没记过。
     */
    val misses = mutableMapOf<String, Long>()

    /**
     * 每个地址被写过几次。
     *
     * 换头像是**覆盖式上传**：直链不变、背后那张图换了。没有它，屏幕上已经画好的 [UserAvatar]
     * （`remember(url)` 拿着的还是旧值）就一直是首字，必须退出页面再进来才换。
     *
     * **按地址记**而不是一个全局计数：全局计数一响，整屏头像的 `LaunchedEffect` 全部重启，正在下的
     * 那些请求互相取消重来，一屏 N 个头像会放大成 N² 次请求。
     */
    private val revisions = mutableMapOf<String, Int>()

    /** 此刻正看着某个地址的那些头像：写缓存时只叫醒它们。 */
    private val watchers = mutableMapOf<String, MutableList<() -> Unit>>()

    fun revisionOf(url: String): Int = revisions[url] ?: 0

    fun watch(url: String, handler: () -> Unit) {
        watchers.getOrPut(url) { mutableListOf() } += handler
    }

    fun unwatch(url: String, handler: () -> Unit) {
        val list = watchers[url] ?: return
        list.remove(handler)
        if (list.isEmpty()) watchers.remove(url)
    }

    /** 这个地址刚被写过：只有看着它的头像重读一次。 */
    fun noteWritten(url: String) {
        revisions[url] = revisionOf(url) + 1
        watchers[url]?.toList()?.forEach { notify -> notify() }
    }

    /** 盘上那一份（见 [ImageStore]）；没接上就是 null，退回纯内存（等同旧行为）。 */
    private var store: ImageStore? = null

    /** 接上磁盘缓存。App 启动时调一次；之后再进来的页面冷启动也能先画照片。 */
    fun bind(store: ImageStore) {
        this.store = store
    }

    /** 负缓存（[misses]）落盘那一份（见 [AvatarMissStore]）；没接上就是 null，退回纯内存（等同旧行为）。 */
    private var missStore: AvatarMissStore? = null

    /** 接上负缓存的磁盘那一份；App 启动时调一次。 */
    fun bindMisses(store: AvatarMissStore) {
        missStore = store
        val now = currentTimeMillis()
        // 一次性合并：盘上那份是上一次冷启动攒的账，过期的不认；同一个 key 两处都有时留时间戳更新的，
        // 免得反把这一次刚记下的失败当成旧的。
        for ((key, at) in store.read()) {
            if (now - at > AVATAR_MISS_TTL_MS) continue
            val held = misses[key]
            if (held != null && held >= at) continue
            misses[key] = at
        }
    }

    /**
     * 把内存这份负缓存整份写回盘，顺手剔掉过期项——不剔的话文件只会越来越长。
     *
     * 写盘的时机只有两处：刚记下一笔 4xx、以及某个地址后来拿到了图（那一笔必须清掉）。
     */
    fun flushMisses() {
        val store = missStore ?: return
        val now = currentTimeMillis()
        val live = misses.filterValues { at -> now - at <= AVATAR_MISS_TTL_MS }
        misses.clear()
        misses.putAll(live)
        store.write(live)
    }

    /** 和头像界面在同一个线程整理 [misses]，磁盘写入由 [AvatarMissStore] 放到后台。 */
    private val flushScope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    /** 排队中的那一次写入；新的失败进来就把旧的取消，只留最后一次。 */
    private var flushJob: Job? = null

    /** 头像缓存落盘串行化：一屏几十张图共用一次写线程，避免多个文件同时写坏。 */
    private val writeLock = Mutex()

    /** 防抖后的 [flushMisses]：连着一屏 404 只落一次盘。 */
    fun scheduleFlush() {
        flushJob?.cancel()
        flushJob = flushScope.launch {
            delay(AVATAR_MISS_FLUSH_DELAY_MS)
            flushMisses()
        }
    }

    /**
     * 内存 → 盘：冷启动时内存是空的，从盘上把上次那份字节读出来解。
     *
     * 盘读是同步的（见 [ImageStore.read]），为的是首帧就能画照片、不闪首字；那一层自己会懒读并
     * 缓存整份 blob，所以这里的开销只在冷启动第一次访问时付一次。
     */
    fun peek(url: String): ImageBitmap? = platformSynchronized(map) { map[url.trim()] }

    /** 只读磁盘字节；磁盘读取由调用方放到后台线程。 */
    fun readBytes(url: String): ByteArray? {
        val key = url.trim()
        if (key.isEmpty()) return null
        return store?.read(key)
    }

    /** 后台解码完成后把位图放回内存，已有值时不覆盖。 */
    fun putIfAbsent(url: String, bitmap: ImageBitmap) {
        val key = url.trim()
        if (key.isEmpty()) return
        platformSynchronized(map) {
            if (map[key] == null) {
                if (map.size >= AVATAR_CACHE_ENTRIES) map.clear()
                map[key] = bitmap
            }
        }
    }

    fun read(url: String): ImageBitmap? {
        val key = url.trim()
        platformSynchronized(map) { map[key] }?.let { return it }
        val bytes = store?.read(key) ?: return null
        val decoded = runCatching { bytes.decodeToImageBitmap() }.getOrNull() ?: return null
        platformSynchronized(map) { if (map[key] == null) map[key] = decoded }
        return decoded
    }

    /** 内存 + 盘：内存那份给同一趟用，盘上那份给下一次冷启动用。 */
    fun write(url: String, bitmap: ImageBitmap, bytes: ByteArray?) {
        val key = url.trim()
        if (key.isEmpty()) return
        // 拿到图说明这个人现在有头像了：盘上那笔负缓存必须一起清掉，否则下次冷启动还会跳过这张。
        // 只有真的记过一笔才回写盘，别让每次下载成功都去重写一遍文件。
        if (misses.remove(key) != null) scheduleFlush()
        platformSynchronized(map) {
            if (map.size >= AVATAR_CACHE_ENTRIES) map.clear()
            map[key] = bitmap
        }
        if (bytes != null) {
            flushScope.launch { writeLock.withLock { runCatching { store?.write(key, bytes) } } }
        }
        noteWritten(key)
    }

    /** 只落盘：下载回来的字节先存下，解码这一步由调用方/下次冷启动各自再做。 */
    fun persist(url: String, bytes: ByteArray) {
        val key = url.trim()
        if (key.isEmpty() || bytes.isEmpty()) return
        store?.write(key, bytes)
    }
}

/**
 * 失败过的地址记多久。
 *
 * 落盘之前这个数是 10 分钟，理由是"人家刚换完头像，这一趟里也该能看见"。可这一笔现在已经写进
 * [AvatarMissStore] 了，10 分钟比两次冷启动之间的间隔还短，盘上那份基本等于白记：刚攒下就过期，
 * 下次进页面照样重问一圈图床。所以放到 1 小时——这是"别人刚设了头像，我最多晚一小时看到"的可接受
 * 上界；换来的是没设头像的人（占多数）每次冷启动那几十个 404 只花一次。
 */
private const val AVATAR_MISS_TTL_MS = 60 * 60 * 1000L

/** 负缓存落盘的防抖时长：一屏 404 连着来，只落一次盘。 */
private const val AVATAR_MISS_FLUSH_DELAY_MS = 1_500L

/**
 * 解码好的头像最多存几张。
 *
 * 256×256 的 ARGB 位图一张约 256KB，200 张就是 50MB——正好是一个还算体面的上限：超了整表丢掉，
 * 最坏是重新下一次。不做 LRU 是有意的：这个表只在滚动和切页时被读，挑选"最久没用的那张"要多维护
 * 一棵链，收益却只是少下几张图。
 */
private const val AVATAR_CACHE_ENTRIES = 200

/** 这个地址是不是刚刚失败过。 */
private fun avatarMissed(url: String): Boolean {
    val at = AvatarCache.misses[url] ?: return false
    if (currentTimeMillis() - at <= AVATAR_MISS_TTL_MS) return true
    AvatarCache.misses.remove(url)
    return false
}

/** 记一笔失败，下一次同一地址先别问了（内存 + 防抖落盘，落盘那份顺手剔掉过期项）。 */
private fun rememberAvatarMiss(url: String) {
    AvatarCache.misses[url] = currentTimeMillis()
    // 一屏几十个 404 会连着走到这里：攒一下再写，别对着同一个文件写几十遍。
    AvatarCache.scheduleFlush()
}

/**
 * 一个人的头像直链。
 *
 * 后端没有"头像"这一列：图床上的对象名是固定的 `unicanta/头像/<owner>.jpg`（覆盖式上传，见
 * [io.github.samolego.canta.data.imagebed.ImageBed.avatarId]），所以**任何一个身份号都能推出自己的
 * 地址**。推出来的地址对没设过头像的人是 404，[UserAvatar] 那边会先画首字、失败记一笔（见
 * [AvatarCache.misses]），不会每次都去问一遍。
 *
 * 空身份、以及那个不是人的 AI 发送者，都回答空串：[UserAvatar] 收到空串连请求都不发，直接画首字。
 */
private val BuiltInAvatarUrls = mapOf(
    "39700" to "https://303562915.github.io/unicanta/avatars/demo-lin.png",
    "39701" to "https://303562915.github.io/unicanta/avatars/demo-wan.png",
    "39702" to "https://303562915.github.io/unicanta/avatars/demo-mori.png",
    "39703" to "https://303562915.github.io/unicanta/avatars/demo-bai.png",
    "39704" to "https://303562915.github.io/unicanta/avatars/demo-yu.png",
    "39705" to "https://303562915.github.io/unicanta/avatars/demo-qi.png",
    "39706" to "https://303562915.github.io/unicanta/avatars/demo-chen.png",
)

fun personAvatarUrl(owner: String): String {
    val who = owner.trim()
    if (who.isEmpty() || who == AiSender) return ""
    // 头像缓存按完整 URL 命中；换图时更新版本号，已下载过的旧头像也会刷新。
    BuiltInAvatarUrls[who]?.let { return "$it?v=2" }
    return ImageBed.fileUrl(ImageBed.avatarId(who))
}

/**
 * [url] 已经下载并解好的那张图，没有就 null。
 *
 * 头像上传是**覆盖式**的（同一个对象名，见 `ImageBed.avatarId`），所以换完头像那条直链不会变；
 * 换头像的页面手里正好有新的字节，解码后用 [cacheAvatar] 直接盖掉这一格，不然会当场把旧头像
 * 当成缓存命中画出来，以为没换成功。
 */
internal fun cachedAvatar(url: String): ImageBitmap? = AvatarCache.read(url)

/** 只查内存，供首帧组合使用，避免同步读盘和解码。 */
internal fun peekCachedAvatar(url: String): ImageBitmap? = AvatarCache.peek(url)

/** 冷启动缓存读取与图片解码移到后台，避免阻塞首屏绘制。 */
private val avatarCacheReadSlots = Semaphore(permits = 6)

internal suspend fun loadCachedAvatar(url: String): ImageBitmap? {
    val key = url.trim()
    if (key.isEmpty()) return null
    peekCachedAvatar(key)?.let { return it }
    return avatarCacheReadSlots.withPermit {
        val bytes = withContext(ioDispatcher) { AvatarCache.readBytes(key) } ?: return@withPermit null
        val decoded = withContext(Dispatchers.Default) {
            runCatching { bytes.decodeToImageBitmap() }.getOrNull()
        } ?: return@withPermit null
        AvatarCache.putIfAbsent(key, decoded)
        peekCachedAvatar(key) ?: decoded
    }
}

/** 把 [bitmap] 记到 [url] 名下；[url] 为空或位图为空时什么也不做。只更新内存，不落盘。 */
internal fun cacheAvatar(url: String, bitmap: ImageBitmap) = AvatarCache.write(url, bitmap, null)

/**
 * 头像字节已经到手（换头像/换群头像那次上传）：内存与盘一起更新。
 *
 * 覆盖式上传时直链不变，光更新内存的话冷启动仍会从盘上读到旧图；带上原图字节一起写，盘上这份
 * 也跟着换掉（见 [ImageStore.write]）。
 */
internal fun cacheAvatarBytes(url: String, bitmap: ImageBitmap, bytes: ByteArray) =
    AvatarCache.write(url, bitmap, bytes)

/** 接上头像的磁盘缓存（见 [ImageStore]）。App 启动时调一次。 */
internal fun bindAvatarStore(store: ImageStore) = AvatarCache.bind(store)

/** 读当前头像已经缓存的原图字节；保存新头像前把它留给本地历史。 */
internal fun avatarStoreRead(key: String): ByteArray? = AvatarCache.readBytes(key.trim())

internal suspend fun fetchAvatarBytes(url: String): ByteArray? = AvatarLoader.loadBytes(url.trim())

/**
 * 接上「这个地址 404 了」那一笔的磁盘那一份（见 [AvatarMissStore]）。
 *
 * 不接也不会坏，只是退回纯内存：进程一被杀，冷启动进评论页/消息页又要为同一屏几十个没头像的人
 * 各问一次图床。App 启动时调一次。
 */
internal fun bindAvatarMissStore(store: AvatarMissStore) = AvatarCache.bindMisses(store)

/**
 * 下载并解码头像的那一半：一个 client、一次 GET、一次 decode。
 *
 * 构造照 `ui/component/DeviceHero.kt`（仓库里读远程图片的现成先例）：同样的 `HttpClient` +
 * `HttpTimeout`、同样走 Ktor 自带的 `body<ByteArray>()`、同样用 compose resources 的
 * `ByteArray.decodeToImageBitmap()`（那一处也没有额外的 OptIn）。
 *
 * 失败一律 null（连不上、4xx、字节不是图）：头像不是页面能不能用的前提，退回首字母圆就好，
 * 没必再往上抛一层异常。
 */
internal object AvatarLoader {

    private val client = HttpClient {
        install(HttpTimeout) { requestTimeoutMillis = 9_000 }
        // **不跟随重定向**。图床被劫持/被墙时回的不是 4xx，而是一条 `302` 指向别的域名（实测
        // 2026-11-26：`Location: https://illegal.mdes.go.th/`）。跟随过去要么连不上、要么拿回一张
        // 不是图的网页，两种情况都落在「解码失败」上——于是谁也说不出这一屏为什么全是首字。
        // 不跟，3xx 就落进下面按状态码分类的那一支，日志里直接写清楚是 302。
        //
        // 开关在这里的写法有讲究：`followRedirects` 是 `HttpClientConfig` 上的属性，**只能在这里配**，
        // 进了请求阶段就没有这个口了（`HttpRequestBuilder` 上没有它，`HttpRequestPipeline` 这个类型
        // 在当前 Ktor 版本里也已经不存在——照旧写法会直接编译不过）。
        followRedirects = false
        expectSuccess = false
    }

    /**
     * 图床根地址。**只认这一个域名的图**：图床被劫持时回的是 `302` 指向别的站点，跟着走就是去下别人的
     * 网页；而且那条跳转本身可能就是钓鱼/广告。头像只从自己那台图床取，别的地址一律当「这次没拿到」。
     *
     * 反过来说，这也就把"劫持"这件事变成一句能查的话：图床域名背后回 200 但字节不是图，日志里是解码失败。
     */
    private const val IMAGE_BED_HOST = "cloudflare-imgbed-erh.pages.dev"

    /** Hub 机型渲染图的源站（`https://api.miuier.com/images/<codename>.png`）。 */
    private const val HUB_IMAGE_HOST = "api.miuier.com"
    private const val STATIC_AVATAR_HOST = "303562915.github.io"
    private const val STATIC_AVATAR_PREFIX = "unicanta/avatars/"

    /** [url] 是不是我们自己那台图床或仓库静态头像上的地址。 */
    private fun isOwnImageBed(url: String): Boolean {
        val rest = url.trim().removePrefix("https://").removePrefix("http://")
        val host = rest.substringBefore('/').substringBefore('?')
        if (host.equals(STATIC_AVATAR_HOST, ignoreCase = true)) {
            return rest.substringAfter('/', "").startsWith(STATIC_AVATAR_PREFIX)
        }
        return host.equals(IMAGE_BED_HOST, ignoreCase = true) ||
            host.equals("www.$IMAGE_BED_HOST", ignoreCase = true) ||
            host.equals(HUB_IMAGE_HOST, ignoreCase = true)
    }

    /** 说清楚是谁在要这张图；图床不挑，但请求里有个像样的 UA 总比拼一个空串好查。 */
    private const val USER_AGENT = "Canta/4.3 (avatar; https://github.com/303562915/unicanta)"

    /** 写日志用的标签：头像取不到时那一行会进「日志」页，从此不用靠问人屏幕上画的是什么。 */
    private const val AVATAR_TAG = "Avatar"

    /**
     * 正在下载的地址 → 那一趟下载。
     *
     * 一屏里同一个人常常出现好几次（会话行、头像排、搜索结果、聊天气泡），每次各发一个 GET 既慢
     * 又费流量；这里让同地址的并发请求共用一趟。**只共享字节、不共享解码**：解码留在调用方的
     * 线程上做（和以前一样），省得把 Skia 的解码器搬来搬去。
     */
    private val inFlight = mutableMapOf<String, Deferred<ByteArray?>>()

    /** 多头像页面（赞助墙、评论列表）同时出现时限制下载并发，避免把网络和解码线程打满。 */
    private val requestSlots = Semaphore(permits = 6)

    /**
     * 服务器明确说「这个地址没有图」的那些地址（404/403/410）。
     *
     * 和 [inFlight] 一样由 [lock] 保护。调用方要分清
     * 「这个人没设过头像」和「这次网络没通」——前者值得记一笔十分钟别再来问，
     * 后者记了就等于一次代理抖动让一整屏头像消失十分钟。
     */
    private val missing = mutableMapOf<String, Boolean>()

    /** 上一次 [load] 的结果是不是「服务器明确说没有这张图」。 */
    suspend fun wasMissing(url: String): Boolean = lock.withLock { missing[url.trim()] == true }

    /** 取原图字节；保存历史头像时可能需要把当前头像连同字节一起留下。 */
    suspend fun loadBytes(url: String): ByteArray? = bytesOf(url.trim())

    /** [inFlight] / [missing] 会在多个下载线程之间读写，统一由这把锁保护。 */
    private val lock = Mutex()

    /** 共享下载用的后台作用域：某个头像滚出屏幕、等待被取消，不该把别人的那一份也掐掉。 */
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    suspend fun load(url: String, persist: (String, ByteArray) -> Unit = AvatarCache::persist): ImageBitmap? {
        val key = url.trim()
        val bytes = bytesOf(key) ?: return null
        return withContext(Dispatchers.Default) {
            val decoded = runCatching { bytes.decodeToImageBitmap() }.getOrNull()
            if (decoded != null) {
                lock.withLock { missing.remove(key) }
                // 解码在后台；落盘再切到 IO，避免大段 Base64 编码和文件写入拖住界面线程。
                withContext(ioDispatcher) { persist(key, bytes) }
            } else {
                LogUtils.w(AVATAR_TAG, "头像不是图（${bytes.size} 字节）：$key")
            }
            decoded
        }
    }

    private suspend fun bytesOf(url: String): ByteArray? {
        val existing = lock.withLock { inFlight[url] }
        if (existing != null) return existing.await()
        val job = scope.async(start = CoroutineStart.LAZY) {
            val result = fetch(url)
            // 失败也清掉：这个地址下次还能再问。以前只清成功的，一个地址在 `inFlight` 里
            // 留着失败的 Deferred 时，后面的 `await()` 会一直拿到那个 null。
            lock.withLock { inFlight.remove(url) }
            result
        }
        val winner = lock.withLock {
            val already = inFlight[url]
            if (already == null) {
                inFlight[url] = job
                job
            } else {
                already
            }
        }
        if (winner !== job) job.cancel()
        return winner.await()
    }

    private suspend fun fetch(url: String): ByteArray? = requestSlots.withPermit {
        withTimeoutOrNull(12_000) {
            // 只从自己那台图床取图：别的地址（被人改成跳转目标的直链、共享进来的外链）不问。
            if (!isOwnImageBed(url)) {
                LogUtils.w(AVATAR_TAG, "头像地址不在自家图床上，跳过：$url")
                return@withTimeoutOrNull null
            }
            runCatching {
                // 跟随重定向在 client 那边已经关掉（见 `DisableRedirects`），所以 3xx 会原样回到这里。
                // `Referer` 见 [ImageBed.REFERER]：现在只带不校验，给图床那边将来按来源挡外链铺路。
                val response = client.get(url) {
                    header(HttpHeaders.UserAgent, USER_AGENT)
                    header("Referer", ImageBed.REFERER)
                }
                if (!response.status.isSuccess()) {
                    // 4xx = 这个地址本来就没有图（没设过头像的占多数），记下来别反复问；
                    // 3xx（关掉了跟随，所以能看见它）= 图床把这张图指到别处去了，**不是**"这人没头像"，
                    // 更不能记那一笔；5xx / 超时 / 断流 = 这一次没成，同样不记。
                    val code = response.status.value
                    if (code in 400..499) lock.withLock { missing[url] = true } else lock.withLock { missing.remove(url) }
                    LogUtils.w(AVATAR_TAG, "头像没取到 $code：$url")
                    null
                } else {
                    val bytes = response.body<ByteArray>().takeIf { it.isNotEmpty() }
                    if (bytes == null) LogUtils.w(AVATAR_TAG, "头像是空响应：$url")
                    bytes
                }
            }.getOrNull()
        }
    }
}

/**
 * 一个人的头像：[url] 有图就是那张圆形裁剪的图，没有（或还在下、下不下来）就是 [LetterAvatar]。
 *
 * 三态和聊天里的图片气泡一样，只是这里的"占位"本身就是有意义的头像：首字母圆一直画着，图到了
 * 再换上去，所以加载过程不会闪一个空洞，失败也不会变成一块灰。
 *
 * [url] 为空是**最常见**的情况（没设过头像的人占多数），那条路上一个网络请求都不发。
 *
 * 参数：
 *  * [name]：首字母圆的来源（[avatarLetter] 取它的第一个字符），也是图的 `contentDescription`；
 *  * [size]：直径；圆用 `clip(CircleShape)` 裁，图按 [ContentScale.Crop] 填满；
 *  * [background]：首字母圆的底色，null 就用 [LetterAvatar] 自己那个（主题主色）——
 *    评论列表按人挑颜色，调用方传，没传就跟着主题走。
 */
@Composable
fun UserAvatar(
    name: String,
    url: String,
    size: Dp,
    modifier: Modifier = Modifier,
    background: Color? = null,
    letterColor: Color = Color.White,
    /** 首字那个字的样式：大圆传大样式，见 [LetterAvatar]。 */
    letterStyle: TextStyle? = null,
    /** 外形：默认圆形；群头像传方形圆角（见 [GroupAvatarView]）。 */
    shape: Shape = CircleShape,
    /**
     * 点这张照片要干什么（一般是打开 [AvatarViewerDialog]）。**只有照片真的画出来了才会响应**：
     * 首字圆、加载中、404 都不触发——那时候屏幕上根本没有"图"可看，点了只会弹一个空框。
     * 默认 null：评论列表、聊天气泡这些地方的头像保持原来的不可点。
     */
    onPhotoClick: ((ImageBitmap) -> Unit)? = null,
    /**
     * 这个人的账号被封了：头像上盖一枚「封」的印戳（见 [BannedStampOverlay]）。
     *
     * 调用方不用自己判——[PersonAvatar] 会去 [io.github.samolego.canta.data.community.BannedUsers]
     * 那份公开名单里查。这里留一个显式开关，是给"名单还没到货、但调用方已经知道"的少数位置用的。
     */
    banned: Boolean = false,
) {
    val key = url.trim()
    // 这个地址被写过几次。有人把新图塞进缓存（换头像）时它 +1，只有**看着同一个地址**的头像会重读
    // 一次——不是全屏重来，否则一屏 N 个头像的请求会互相取消重下。
    var revision by remember(key) { mutableIntStateOf(AvatarCache.revisionOf(key)) }
    DisposableEffect(key) {
        val handler = { revision = AvatarCache.revisionOf(key) }
        AvatarCache.watch(key, handler)
        onDispose { AvatarCache.unwatch(key, handler) }
    }
    // 首帧只查内存；磁盘读取与解码放到后台，避免一屏头像同时卡住 UI。
    var bitmap by remember(key) { mutableStateOf(peekCachedAvatar(key)) }

    LaunchedEffect(key, revision) {
        if (key.isEmpty()) {
            bitmap = null
            return@LaunchedEffect
        }
        val hit = loadCachedAvatar(key)
        if (hit != null) {
            bitmap = hit
            return@LaunchedEffect
        }
        // 同一地址被重写而新图还没到（或缓存被清过）时，先留着手上的那张：退回一个首字再换回来，
        // 才是换头像那一刻最刺眼的闪。换 url 的情况由 `remember(key)` 负责清空。
        if (avatarMissed(key)) return@LaunchedEffect
        val loaded = AvatarLoader.load(key)
        if (loaded != null) {
            cacheAvatar(key, loaded)
            bitmap = loaded
        } else {
            // **网络失败不记成「这个人没头像」**：以前这里无条件记一笔，于是一次代理抖动就等于
            // 这个人十分钟没有头像——而没设过头像的人（404）和没网上的人在该记的账上是两回事。
            // 只有**服务器明确回了 4xx**（这个人确实没有头像/没权限）才记；超时、断流、解码失败
            // 一律当成「这次没取到」，下次进页面/下一屏还会再试。
            if (AvatarLoader.wasMissing(key)) rememberAvatarMiss(key)
        }
    }

    val picture = bitmap
    // 文字头像一直在底下占着位置，照片到了再淡入盖上去。
    //
    // 为什么不是"没图就灰块"：那样没上传过照片的人（大多数）满屏都是灰圆，一个字都读不到；
    // 也做过"先灰块后淡入"，结果一样——用户看到的仍是一屏灰。所以底色那块**永远是名字首字**。
    val pictureAlpha by animateFloatAsState(
        targetValue = if (picture != null) 1f else 0f,
        animationSpec = tween(durationMillis = 220),
        label = "avatar-fade",
    )
    // 点开预览：整个圆都是热区，但**只在有照片时**才可点（理由见参数 [onPhotoClick]）。
    val photoToOpen = picture
    val clickToOpen = onPhotoClick
    val previewModifier = if (photoToOpen != null && clickToOpen != null) {
        Modifier.clickable(
            onClickLabel = stringResource(Res.string.ua_view_avatar),
            onClick = { clickToOpen(photoToOpen) },
        )
    } else {
        Modifier
    }
    Box(
        modifier = modifier
            .size(size)
            .clip(shape)
            .then(previewModifier),
    ) {
        LetterAvatar(
            name = name,
            size = size,
            background = background ?: MaterialTheme.colorScheme.primary,
            letterColor = letterColor,
            letterStyle = letterStyle,
            shape = shape,
        )
        if (picture != null) {
            Image(
                bitmap = picture,
                contentDescription = name,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .size(size)
                    .clip(shape)
                    .alpha(pictureAlpha),
            )
        }
        // 印戳画在最上面，照片在不在都盖得住：封了的人连首字圆也要看得出是被作废的。
        if (banned) BannedStampOverlay(size = size, shape = shape)
    }
}

/**
 * 按**身份号**画一个人的头像。
 *
 * 全 app 的头像都走这里：[personAvatarUrl] 从身份号推出图床地址，设过照片的人显示照片，没设过的
 * 是名字首字（[LetterAvatar]）——两态由 [UserAvatar] 自己决定，调用方只管给"这是谁"。
 *
 * 参数和 [UserAvatar] 一样，只是把 `url` 换成 `owner`：一处地方拼地址，别的页面不必各记一遍
 * 「头像在哪个目录、文件名怎么拼」。
 */
@Composable
fun PersonAvatar(
    name: String,
    owner: String,
    size: Dp,
    modifier: Modifier = Modifier,
    background: Color? = null,
    letterColor: Color = Color.White,
    letterStyle: TextStyle? = null,
    /** 外形：默认圆形；群头像九宫格里传方形。 */
    shape: Shape = CircleShape,
    /** 点照片的出口，见 [UserAvatar.onPhotoClick]；主页那两处传它打开 [AvatarViewerDialog]。 */
    onPhotoClick: ((ImageBitmap) -> Unit)? = null,
    /**
     * 要不要盖封禁印戳：null（默认）= 去公开封禁名单里查这个人；true / false 是调用方自己拍板。
     *
     * 默认自动查，就是为了"全 app 的头像一次改完"——评论区、主页、私聊、成员名单都走这里，
     * 封了一个人之后不必每处各判一遍。
     */
    banned: Boolean? = null,
) {
    val bannedIds by BannedUsers.flow.collectAsState()
    val marked = banned ?: (owner.isNotBlank() && owner.trim() in bannedIds)
    UserAvatar(
        name = name,
        url = personAvatarUrl(owner),
        size = size,
        modifier = modifier,
        background = background,
        letterColor = letterColor,
        letterStyle = letterStyle,
        shape = shape,
        onPhotoClick = onPhotoClick,
        banned = marked,
    )
}
