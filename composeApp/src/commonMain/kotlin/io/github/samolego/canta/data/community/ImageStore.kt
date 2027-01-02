package io.github.samolego.canta.data.community

import io.github.samolego.canta.data.AppBlobStorage
import io.github.samolego.canta.util.ioDispatcher
import io.github.samolego.canta.util.platformSynchronized
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlin.io.encoding.Base64

/**
 * 远程图片落盘的那一份：URL/路径 → 下载或上传回来的原图字节。
 *
 * 头像、聊天图、帖子图各自的内存缓存都是进程内的，App 一被杀就没了——冷启动时又得重新下一遍，
 * 这正是「明明加了缓存为什么还每次加载」的原因。这一层把上次拿到的原图字节写到本地文件，
 * `AppBlobStorage.read()` 是**同步**的，所以冷启动首帧就能把它解出来先画，不用再等网络。
 *
 * 存的是**原图字节**而不是解码后的位图：位图要编码回 PNG 才能落盘，而 commonMain 没有现成的编码器；
 * 原图字节本来就在下载/上传那条路上，存下来冷启动再 `decodeToImageBitmap()` 一次即可，代价只是
 * 多一次解码。
 *
 * 和 [ConversationStore] 同一套形状：一份 `@Serializable` 的 blob、[loaded] 懒解码、写入丢后台。
 * 容量用**字节预算**而不是条数卡：三种图的体积差很多（头像几十 KB、聊天图几百 KB、帖子截图几 MB），
 * 按字节数能存得更均匀，也保证 JSON 文件不会大到拖慢冷启动首帧。
 *
 * 一个实例一类图，各自一个 [AppBlobStorage]（见 [io.github.samolego.canta.core.StoredData]）：
 * 头像 [maxBase64Bytes] 小、聊天图居中、帖子图大但用 [maxEntryBase64Bytes] 把超大单张挡在盘外——
 * 一张十几 MB 的长截图 base64 后塞进同一个 JSON，冷启动读盘会卡，宁可它走网络。
 */
class ImageStore(
    private val storage: AppBlobStorage,
    /** 整份最多占多少字节（按 base64 计）。默认 2MB，够头像这类小图。 */
    private val maxBase64Bytes: Int = DEFAULT_MAX_BASE64_BYTES,
    /** 单条超过多少字节（按 base64 计）就不落盘；默认不限。 */
    private val maxEntryBase64Bytes: Int = Int.MAX_VALUE,
) {

    @Serializable
    private data class Entry(val url: String = "", val data: String = "")

    @Serializable
    private data class Blob(val entries: List<Entry> = emptyList())

    private val json = Json { ignoreUnknownKeys = true }

    /**
     * 盘上那一份，解码一次就留在内存里。`null` 表示还没读过；读完是空 [Blob] 表示盘上没有。
     * 用 `var` 懒读而不是 `by lazy`：读盘失败（文件坏了、权限没了）要能退回空，不把异常抛到界面。
     */
    private var loaded: Blob? = null

    private val scope = CoroutineScope(SupervisorJob() + ioDispatcher)

    /** Pending flush; rapid writes collapse into one write of the latest blob. */
    private var writeJob: Job? = null

    private fun scheduleWrite(blob: Blob) {
        writeJob?.cancel()
        writeJob = scope.launch {
            delay(WRITE_DEBOUNCE_MS)
            runCatching {
                storage.write(json.encodeToString(Blob.serializer(), blob).encodeToByteArray())
            }
        }
    }

    private fun blob(): Blob {
        loaded?.let { return it }
        val decoded = runCatching {
            storage.read()?.decodeToString()?.let { json.decodeFromString(Blob.serializer(), it) }
        }.getOrNull() ?: Blob()
        loaded = decoded
        return decoded
    }

    /** 这个地址上次拿回来的字节；盘上没有（或解不出来）就是 null。 */
    fun read(url: String): ByteArray? = platformSynchronized(this) {
        val key = url.trim()
        if (key.isEmpty()) return@platformSynchronized null
        val data = blob().entries.firstOrNull { it.url == key }?.data ?: return@platformSynchronized null
        runCatching { Base64.decode(data) }.getOrNull()
    }

    /** 移除缓存中的字节；用于释放已经成功发送或主动丢弃的待发送图片。 */
    fun remove(url: String) {
        platformSynchronized(this) {
            val key = url.trim()
            if (key.isEmpty()) return@platformSynchronized
            val next = blob().entries.filterNot { it.url == key }
            if (next.size == blob().entries.size) return@platformSynchronized
            loaded = Blob(next)
            scheduleWrite(loaded!!)
        }
    }

    /** 记下这份字节（后台写盘）。新写的排最前，超预算的从队尾丢：最近看的留下，最旧的先走。 */
    fun write(url: String, bytes: ByteArray) {
        platformSynchronized(this) {
            val key = url.trim()
            if (key.isEmpty() || bytes.isEmpty()) return@platformSynchronized
            val data = Base64.encode(bytes)
            // 单张太大就不落盘：它自己占满整份还会拖慢冷启动读盘，交给网络更划算。
            if (data.length > maxEntryBase64Bytes) return@platformSynchronized
            val kept = mutableListOf(Entry(key, data))
            var total = data.length
            for (entry in blob().entries) {
                if (entry.url == key) continue
                if (total + entry.data.length > maxBase64Bytes) break
                kept += entry
                total += entry.data.length
            }
            loaded = Blob(kept)
            scheduleWrite(loaded!!)
        }
    }
}

/** 默认整份预算：够消息页首屏 + 最近看过的几页，又不拖慢冷启动首帧。 */
private const val DEFAULT_MAX_BASE64_BYTES = 2 * 1024 * 1024

/** 一批图片落盘前等这么久，避免每张图都重写整份 blob。 */
private const val WRITE_DEBOUNCE_MS = 350L
