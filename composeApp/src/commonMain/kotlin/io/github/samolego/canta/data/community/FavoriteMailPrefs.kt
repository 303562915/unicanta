package io.github.samolego.canta.data.community

import io.github.samolego.canta.util.ioDispatcher

import io.github.samolego.canta.data.AppBlobStorage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * 收藏项（应用 / 机场）的邮件通知开关：默认全开，只记「关掉的」。
 *
 * 键形如 `app:<包名>` / `airport:<编号>`；改开关后由上层把整份收藏列表重新同步到服务端，
 * 服务端按 `email_notify` 过滤收件人。只写本机。
 */
class FavoriteMailPrefs(private val storage: AppBlobStorage) {

    @Serializable
    private data class Blob(val muted: List<String> = emptyList())

    private val json = Json { ignoreUnknownKeys = true }
    private var loaded: Blob? = null

    private val scope = CoroutineScope(SupervisorJob() + ioDispatcher)
    private val writes = Channel<ByteArray>(Channel.UNLIMITED)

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

    /** 默认开着：没被关掉的键都算开启。 */
    fun isEnabled(key: String): Boolean = !blob().muted.contains(key)

    /** 设置开关；返回是否有变化。 */
    fun setEnabled(key: String, enabled: Boolean): Boolean {
        if (key.isBlank()) return false
        val current = blob()
        val muted = if (enabled) current.muted.filterNot { it == key } else (current.muted + key).distinct()
        if (muted == current.muted) return false
        write(current.copy(muted = muted))
        return true
    }

    private fun write(next: Blob) {
        loaded = next
        writes.trySend(json.encodeToString(Blob.serializer(), next).encodeToByteArray())
    }
}

const val MAIL_PREF_APP_PREFIX = "app:"
const val MAIL_PREF_AIRPORT_PREFIX = "airport:"
