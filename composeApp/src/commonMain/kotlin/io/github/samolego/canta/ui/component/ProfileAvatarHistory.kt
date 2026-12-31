package io.github.samolego.canta.ui.component

import androidx.compose.ui.graphics.ImageBitmap
import io.github.samolego.canta.data.community.ImageStore
import io.github.samolego.canta.util.currentTimeMillis
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json
import org.jetbrains.compose.resources.decodeToImageBitmap

private const val MAX_AVATAR_HISTORY_ENTRIES = 6
private const val MAX_AVATAR_HISTORY_BYTES = 1_200_000
private val avatarHistoryJson = Json { ignoreUnknownKeys = true }
private var historyStore: ImageStore? = null

internal fun bindAvatarHistoryStore(store: ImageStore) {
    historyStore = store
}

private fun historyRead(key: String): ByteArray? = historyStore?.read(key.trim())

private fun historyWrite(key: String, bytes: ByteArray) {
    historyStore?.write(key.trim(), bytes)
}

private fun historyRemove(key: String) {
    historyStore?.remove(key.trim())
}

internal data class AvatarHistoryItem(
    val key: String,
    val bytes: ByteArray,
    val preview: ImageBitmap,
)

private fun historyIndexKey(owner: String): String = "profile-avatar-history:index:$owner"

private fun historyEntryKey(owner: String, stamp: Long): String = "profile-avatar-history:$owner:$stamp"

private fun readHistoryKeys(owner: String): List<String> {
    val raw = historyRead(historyIndexKey(owner)) ?: return emptyList()
    return runCatching {
        avatarHistoryJson.decodeFromString(ListSerializer(String.serializer()), raw.decodeToString())
    }.getOrDefault(emptyList())
}

private fun writeHistoryKeys(owner: String, keys: List<String>) {
    val raw = avatarHistoryJson.encodeToString(ListSerializer(String.serializer()), keys).encodeToByteArray()
    historyWrite(historyIndexKey(owner), raw)
}

internal suspend fun loadAvatarHistory(owner: String): List<AvatarHistoryItem> {
    if (owner.isBlank()) return emptyList()
    return withContext(Dispatchers.Default) {
        readHistoryKeys(owner).mapNotNull { key ->
            val bytes = historyRead(key) ?: return@mapNotNull null
            val preview = runCatching { bytes.decodeToImageBitmap() }.getOrNull() ?: return@mapNotNull null
            AvatarHistoryItem(key = key, bytes = bytes, preview = preview)
        }
    }
}

/**
 * 保存新头像前把旧头像归档到本机。历史按字节去重，最多保留 6 张；
 * 选中的历史项会从旧列表里移除，避免当前头像再出现在历史里。
 */
internal fun rememberAvatarHistory(
    owner: String,
    previous: ByteArray?,
    next: ByteArray,
    removeKey: String?,
) {
    if (owner.isBlank()) return
    val oldKeys = readHistoryKeys(owner)
    val oldEntries = oldKeys.mapNotNull { key ->
        historyRead(key)?.let { key to it }
    }
    val kept = oldEntries.filterNot { (key, bytes) ->
        key == removeKey || bytes.contentEquals(next) ||
            (previous != null && previous.isNotEmpty() && bytes.contentEquals(previous))
    }
    val result = mutableListOf<String>()
    var total = 0
    if (previous != null && previous.isNotEmpty() && !previous.contentEquals(next)) {
        var stamp = currentTimeMillis()
        var key = historyEntryKey(owner, stamp)
        while (key in oldKeys) {
            stamp += 1
            key = historyEntryKey(owner, stamp)
        }
        historyWrite(key, previous)
        result += key
        total += previous.size
    }
    for ((key, bytes) in kept) {
        if (result.size >= MAX_AVATAR_HISTORY_ENTRIES) break
        if (total + bytes.size > MAX_AVATAR_HISTORY_BYTES) continue
        result += key
        total += bytes.size
    }
    val keep = result.toSet()
    for (key in oldKeys) {
        if (key !in keep) historyRemove(key)
    }
    writeHistoryKeys(owner, result)
}
