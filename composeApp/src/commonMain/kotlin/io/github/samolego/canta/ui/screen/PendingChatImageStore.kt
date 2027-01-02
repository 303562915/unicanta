package io.github.samolego.canta.ui.screen

import io.github.samolego.canta.util.ioDispatcher

import io.github.samolego.canta.data.AppBlobStorage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlin.io.encoding.Base64

/** 小容量、本地待发送图片缓存。图片仅在会话消息发送成功或用户丢弃后删除。 */
internal class PendingChatImageStore(private val storage: AppBlobStorage) {
    @Serializable
    private data class Entry(val conversationId: Long, val bytes: String)

    @Serializable
    private data class Blob(val entries: List<Entry> = emptyList())

    private val json = Json { ignoreUnknownKeys = true }
    private val scope = CoroutineScope(SupervisorJob() + ioDispatcher)
    private var loaded: Blob? = null

    fun read(conversationId: Long): ByteArray? {
        val encoded = blob().entries.firstOrNull { it.conversationId == conversationId }?.bytes
            ?: return null
        return runCatching { Base64.decode(encoded) }.getOrNull()
    }

    // 调用方在 UI 线程更新内存快照；挂起写盘也必须按入队顺序完成，避免旧图覆盖清除操作。
    private var lastWrite: kotlinx.coroutines.Job? = null

    fun write(conversationId: Long, bytes: ByteArray?): kotlinx.coroutines.Job {
        val entries = blob().entries.filterNot { it.conversationId == conversationId }.toMutableList()
        if (bytes != null && bytes.isNotEmpty() && bytes.size <= MAX_IMAGE_BYTES) {
            entries.add(0, Entry(conversationId, Base64.encode(bytes)))
        }
        val next = Blob(entries.take(MAX_PENDING_IMAGES))
        loaded = next
        val previous = lastWrite
        return scope.launch {
            previous?.join()
            runCatching { storage.write(json.encodeToString(Blob.serializer(), next).encodeToByteArray()) }
        }.also { lastWrite = it }
    }

    private fun blob(): Blob {
        loaded?.let { return it }
        loaded = runCatching {
            storage.read()?.decodeToString()?.let { json.decodeFromString(Blob.serializer(), it) }
        }.getOrNull() ?: Blob()
        return loaded!!
    }

    private companion object {
        const val MAX_PENDING_IMAGES = 3
        const val MAX_IMAGE_BYTES = 6 * 1024 * 1024
    }
}
