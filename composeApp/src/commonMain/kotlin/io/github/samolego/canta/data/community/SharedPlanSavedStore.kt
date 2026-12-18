package io.github.samolego.canta.data.community

import io.github.samolego.canta.data.AppBlobStorage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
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
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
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
