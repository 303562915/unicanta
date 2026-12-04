package io.github.samolego.canta.data.community

import io.github.samolego.canta.data.AppBlobStorage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * 头像负缓存的磁盘那一份：图床直链 → 上次确认「这里没有图」的时间戳。
 *
 * 头像地址是从身份号**推**出来的（见 [io.github.samolego.canta.ui.component.personAvatarUrl]），
 * 没设过头像的人（占多数）推出来的就是 404。这一笔原来是纯内存的，进程一被杀就没了——冷启动进评论页
 * 或消息页，一屏几十个没头像的人又要各问一次图床，而图床是 Cloudflare Pages 免费额度，
 * 这些 404 是纯白花。所以把它照 [ImageStore] 的形状落一份盘。
 *
 * 和 [ImageStore] 的区别只有一个：盘上存的不是图片字节，而是一张「什么地址、什么时候失败过」的表。
 * 过不过期由调用方（[io.github.samolego.canta.ui.component.AvatarCache]）按 TTL 判断，这里只负责搬运。
 */
class AvatarMissStore(private val storage: AppBlobStorage) {

    @Serializable
    private data class Blob(val misses: Map<String, Long> = emptyMap())

    private val json = Json { ignoreUnknownKeys = true }

    /**
     * 盘上那一份，解码一次就留在内存里。`null` 表示还没读过；读完是空 [Blob] 表示盘上没有。
     * 用 `var` 懒读而不是 `by lazy`：文件坏了、权限没了都要能退回空表，不把异常抛到界面。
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

    /** 盘上那笔负缓存；读不到就是空表。 */
    fun read(): Map<String, Long> = blob().misses

    /** 整份覆盖写（后台线程，失败吞掉）。空表不写：没什么可记的时候不该有盘操作。 */
    fun write(misses: Map<String, Long>) {
        if (misses.isEmpty()) return
        val snapshot = Blob(misses.toMap())
        loaded = snapshot
        scope.launch {
            runCatching {
                storage.write(json.encodeToString(Blob.serializer(), snapshot).encodeToByteArray())
            }
        }
    }
}
