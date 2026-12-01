package io.github.samolego.canta.data.community

import io.github.samolego.canta.data.AppBlobStorage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlin.io.encoding.Base64

/**
 * 头像落盘的那一份：URL → 下载/上传回来的原图字节。
 *
 * [io.github.samolego.canta.ui.component.AvatarCache] 是进程内的，App 一被杀就没了——冷启动时
 * 满屏头像又得重新下一次，这正是「明明加了缓存为什么还每次加载」的原因。这一层把上次拿到的原图
 * 字节写到本地文件，`AppBlobStorage.read()` 是**同步**的，所以冷启动首帧就能把它解出来先画照片，
 * 不用再闪一下名字首字再等网络。
 *
 * 存的是**原图字节**而不是解码后的位图：位图要编码回 PNG 才能落盘，而 commonMain 没有现成的编码器；
 * 原图字节本来就在下载/上传那条路上，存下来冷启动再 `decodeToImageBitmap()` 一次即可，代价只是
 * 多一次解码（一张 256×256 的图，几毫秒）。
 *
 * 和 [ConversationStore] 同一套形状：一份 `@Serializable` 的 blob、[loaded] 懒解码、写入丢后台。
 * 容量用字节预算而不是条数卡：头像压到 200KB 以内是上限，但大多数只有十几到几十 KB，按字节数
 * 能存得更均匀，也保证 JSON 文件不会大到拖慢冷启动首帧。
 */
class AvatarStore(private val storage: AppBlobStorage) {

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

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private fun blob(): Blob {
        loaded?.let { return it }
        val decoded = runCatching {
            storage.read()?.decodeToString()?.let { json.decodeFromString(Blob.serializer(), it) }
        }.getOrNull() ?: Blob()
        loaded = decoded
        return decoded
    }

    /** 这个地址上次拿回来的字节；盘上没有（或解不出来）就是 null。 */
    fun read(url: String): ByteArray? {
        val key = url.trim()
        if (key.isEmpty()) return null
        val data = blob().entries.firstOrNull { it.url == key }?.data ?: return null
        return runCatching { Base64.decode(data) }.getOrNull()
    }

    /** 记下这份字节（后台写盘）。新写的排最前，超预算的从队尾丢：最近看的留下，最旧的先走。 */
    fun write(url: String, bytes: ByteArray) {
        val key = url.trim()
        if (key.isEmpty() || bytes.isEmpty()) return
        val data = Base64.encode(bytes)
        val kept = mutableListOf(Entry(key, data))
        var total = data.length
        for (entry in blob().entries) {
            if (entry.url == key) continue
            if (total + entry.data.length > AvatarStoreByteBudget) break
            kept += entry
            total += entry.data.length
        }
        loaded = Blob(kept)
        val snapshot = loaded!!
        scope.launch {
            runCatching {
                storage.write(json.encodeToString(Blob.serializer(), snapshot).encodeToByteArray())
            }
        }
    }
}

/** 盘上这份最多占多少字节（按 base64 计）：够消息页首屏 + 最近看过的几页，又不拖慢首帧。 */
private const val AvatarStoreByteBudget = 2 * 1024 * 1024
