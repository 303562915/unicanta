package io.github.samolego.canta.data.community

import io.github.samolego.canta.data.AppBlobStorage
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** 独立于聊天列表：即使没有会话，也能恢复上一次成功的互动计数。 */
class InboxSummaryStore(private val storage: AppBlobStorage) {
    @Serializable
    private data class Snapshot(val userId: Long, val seenAt: String, val summary: InboxSummary)

    private val json = Json { ignoreUnknownKeys = true }
    private var saved: Snapshot? = null
    private var loaded = false

    fun read(userId: Long, seenAt: String): InboxSummary? {
        if (userId <= 0) return null
        if (!loaded) {
            saved = runCatching {
                storage.read()?.let { json.decodeFromString(Snapshot.serializer(), it.decodeToString()) }
            }.getOrNull()
            loaded = true
        }
        // 游标前进后旧计数已失效，不能把已读消息重新标红。
        return saved?.takeIf { it.userId == userId && it.seenAt == seenAt }?.summary
    }

    suspend fun save(userId: Long, seenAt: String, summary: InboxSummary) {
        if (userId <= 0) return
        val next = Snapshot(userId, seenAt, summary)
        if (saved == next) return
        try {
            storage.write(json.encodeToString(Snapshot.serializer(), next).encodeToByteArray())
            saved = next
            loaded = true
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // 写盘失败不影响本次在线结果，下一次成功刷新再写。
        }
    }
}
