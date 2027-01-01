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
 * 「哪些机场我收藏（关注）了」——只写本机，和 [AppSavedStore] 同一个思路。
 *
 * 只存机场编号（最近收藏的在前）；名称由收藏页用机场列表兜底，服务端同步时也会带上名字。
 * 上限 [SavedAirportLimit] 条。
 */
class AirportSavedStore(private val storage: AppBlobStorage) {

    @Serializable
    private data class Blob(val saved: List<Long> = emptyList())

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

    fun isSaved(airportId: Long): Boolean = blob().saved.contains(airportId)

    /** 收藏的机场编号，最近的在前。 */
    fun savedIds(): List<Long> = blob().saved

    fun savedCount(): Int = blob().saved.size

    /**
     * 重装 / 清数据后，用服务端的机场收藏名单恢复本机这一份。
     * 只接受正整数、去重并保留最近收藏在前（顺序以服务端返回为准），限长同上。
     */
    fun replaceSaved(ids: List<Long>) {
        val clean = ids.filter { it > 0L }.distinct().take(SavedAirportLimit)
        val current = blob()
        if (clean != current.saved) write(current.copy(saved = clean))
    }

    /** 收藏 / 取消收藏，回答改完之后「现在收藏着没有」。 */
    fun toggleSaved(airportId: Long): Boolean {
        if (airportId <= 0L) return false
        val current = blob()
        val nowSaved = if (current.saved.contains(airportId)) {
            current.saved.filterNot { it == airportId }
        } else {
            (listOf(airportId) + current.saved).take(SavedAirportLimit)
        }
        write(current.copy(saved = nowSaved))
        return nowSaved.contains(airportId)
    }

    private fun write(next: Blob) {
        loaded = next
        writes.trySend(json.encodeToString(Blob.serializer(), next).encodeToByteArray())
    }
}

private const val SavedAirportLimit = 200
