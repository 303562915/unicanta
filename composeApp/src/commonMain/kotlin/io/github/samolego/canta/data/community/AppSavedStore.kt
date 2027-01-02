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
 * 「哪些应用我收藏（关注）了」——只写本机，不进后端。
 *
 * 与 [PlanSavedStore] 同一个思路：收藏是这台手机上的这个人的选择，落 [AppBlobStorage]，
 * 内存里立即可见、盘上的写丢后台。只存包名，名称与图标在收藏页用本机应用列表兜底。
 * 上限 [SavedAppLimit] 条，最近收藏的在前。
 */
class AppSavedStore(private val storage: AppBlobStorage) {

    /** 盘上的形状：包名列表，最近的在前。 */
    @Serializable
    private data class Blob(val saved: List<String> = emptyList())

    private val json = Json { ignoreUnknownKeys = true }

    /** 盘上那一份，解码一次就留在内存里；null 表示还没读过。 */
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

    fun isSaved(packageName: String): Boolean = blob().saved.contains(packageName)

    /** 收藏的应用包名，最近的在前。 */
    fun savedPackages(): List<String> = blob().saved

    fun savedCount(): Int = blob().saved.size

    /** 重装 / 清数据后，用服务端的应用收藏名单恢复本机这一份（去重、保序）。 */
    fun replaceSaved(packages: List<String>) {
        val clean = packages.map { it.trim() }.filter { it.isNotEmpty() }.distinct().take(SavedAppLimit)
        val current = blob()
        if (clean != current.saved) write(current.copy(saved = clean))
    }

    /**
     * 收藏 / 取消收藏，回答改完之后「现在收藏着没有」。
     * 重复收藏同一个包不会在列表里占两行（先剔掉旧的再插到最前）。
     */
    fun toggleSaved(packageName: String): Boolean {
        if (packageName.isBlank()) return false
        val current = blob()
        val nowSaved = if (current.saved.contains(packageName)) {
            current.saved.filterNot { it == packageName }
        } else {
            (listOf(packageName) + current.saved).take(SavedAppLimit)
        }
        write(current.copy(saved = nowSaved))
        return nowSaved.contains(packageName)
    }

    private fun write(next: Blob) {
        loaded = next
        writes.trySend(json.encodeToString(Blob.serializer(), next).encodeToByteArray())
    }
}

/** 收藏留多少条应用：够日常用，又不至于变成第二个书签管理器。 */
private const val SavedAppLimit = 200
