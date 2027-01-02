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
 * 本机保存的分享集收藏编号。只记录 ID 与收藏顺序，不复制分享集正文，避免收藏数据与后端内容脱节。
 * 最近收藏的排在前面，落盘方式与 [PlanSavedStore] 一致。
 */
class SharedPlanSavedStore(private val storage: AppBlobStorage) {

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

    fun isSaved(sharedPlanId: Long): Boolean = blob().saved.contains(sharedPlanId)

    /** 收藏的分享集编号，最近收藏的在前。 */
    fun savedIds(): List<Long> = blob().saved

    fun savedCount(): Int = blob().saved.size

    /** 重装 / 清数据后，用服务端的分享集收藏名单恢复本机这一份（正整数、去重、保序）。 */
    fun replaceSaved(ids: List<Long>) {
        val clean = ids.filter { it > 0L }.distinct().take(SavedSharedPlanLimit)
        val current = blob()
        if (clean != current.saved) write(current.copy(saved = clean))
    }

    /** 收藏或取消收藏，并返回操作后的收藏状态。 */
    fun toggleSaved(sharedPlanId: Long): Boolean {
        if (sharedPlanId <= 0L) return false
        val current = blob()
        val nextSaved = if (current.saved.contains(sharedPlanId)) {
            current.saved.filterNot { it == sharedPlanId }
        } else {
            (listOf(sharedPlanId) + current.saved).take(SavedSharedPlanLimit)
        }
        write(current.copy(saved = nextSaved))
        return nextSaved.contains(sharedPlanId)
    }

    private fun write(next: Blob) {
        loaded = next
        writes.trySend(json.encodeToString(Blob.serializer(), next).encodeToByteArray())
    }
}

/** 最近收藏的分享集最多保留 200 份。 */
private const val SavedSharedPlanLimit = 200
