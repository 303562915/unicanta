package io.github.samolego.canta.data.community

import io.github.samolego.canta.util.ioDispatcher

import io.github.samolego.canta.data.AppBlobStorage
import io.github.samolego.canta.util.currentTimeMillis
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * Local drafts for replies, kept separately for each user, post, and reply target.
 *
 * A target id of `0L` means a reply to the post itself. Positive ids refer to a comment in that post.
 * Draft text never goes to the server unless the user explicitly sends it.
 */
class PostReplyDraftStore(private val storage: AppBlobStorage) {

    @Serializable
    private data class Entry(
        val owner: String = "",
        val postId: Long = 0L,
        val replyToId: Long = 0L,
        val body: String = "",
        val updatedAt: Long = 0L,
    )

    @Serializable
    private data class Blob(val drafts: List<Entry> = emptyList())

    private data class Key(val owner: String, val postId: Long, val replyToId: Long)

    private val json = Json { ignoreUnknownKeys = true }
    private var loaded: Blob? = null
    private var pendingWrite: Job? = null
    private var writeRevision: Long = 0L
    private val writeMutex = Mutex()
    private val scope = CoroutineScope(SupervisorJob() + ioDispatcher)

    private fun blob(): Blob {
        loaded?.let { return it }
        val decoded = runCatching {
            storage.read()?.decodeToString()?.let { json.decodeFromString(Blob.serializer(), it) }
        }.getOrNull() ?: Blob()
        val clean = decoded.drafts
            .filter { it.owner.isNotBlank() && it.postId > 0L && it.replyToId >= 0L && it.body.isNotBlank() }
            .groupBy { Key(it.owner, it.postId, it.replyToId) }
            .values
            .mapNotNull { entries -> entries.maxByOrNull { it.updatedAt } }
            .sortedByDescending { it.updatedAt }
            .take(PostReplyDraftLimit)
        return Blob(clean).also { loaded = it }
    }

    /** Returns the unsent text for this exact user/post/target, or an empty string. */
    fun load(owner: String, postId: Long, replyToId: Long = 0L): String {
        if (!isValid(owner, postId, replyToId)) return ""
        return blob().drafts.firstOrNull {
            it.owner == owner && it.postId == postId && it.replyToId == replyToId
        }?.body.orEmpty()
    }

    /**
     * Saves this target's text without blocking the UI. Blank text removes the draft instead of storing
     * an empty row. Other users, posts, and targets remain untouched.
     */
    fun save(owner: String, postId: Long, replyToId: Long = 0L, body: String) {
        if (!isValid(owner, postId, replyToId)) return
        val current = blob()
        val existing = current.drafts.firstOrNull {
            it.owner == owner && it.postId == postId && it.replyToId == replyToId
        }
        if (body.isBlank()) {
            delete(owner, postId, replyToId)
            return
        }
        if (existing?.body == body) return
        val next = Entry(owner, postId, replyToId, body, currentTimeMillis())
        write(
            listOf(next) + current.drafts.filterNot {
                it.owner == owner && it.postId == postId && it.replyToId == replyToId
            },
        )
    }

    /** Deletes only the draft for this exact user, post, and reply target. */
    fun delete(owner: String, postId: Long, replyToId: Long = 0L) {
        if (!isValid(owner, postId, replyToId)) return
        val current = blob().drafts
        if (current.none {
                it.owner == owner && it.postId == postId && it.replyToId == replyToId
            }
        ) return
        write(current.filterNot {
            it.owner == owner && it.postId == postId && it.replyToId == replyToId
        })
    }

    internal fun clearOnSuccess(owner: String, postId: Long, replyToId: Long): () -> Unit {
        if (!isValid(owner, postId, replyToId)) return {}
        val submitted = blob().drafts.firstOrNull {
            it.owner == owner && it.postId == postId && it.replyToId == replyToId
        } ?: return {}
        return {
            val current = blob().drafts
            if (current.any { it === submitted }) write(current.filterNot { it === submitted })
        }
    }

    private fun isValid(owner: String, postId: Long, replyToId: Long): Boolean =
        owner.isNotBlank() && postId > 0L && replyToId >= 0L

    private fun write(drafts: List<Entry>) {
        val next = Blob(drafts.take(PostReplyDraftLimit))
        loaded = next
        val revision = ++writeRevision
        pendingWrite?.cancel()
        pendingWrite = scope.launch {
            delay(350)
            writeMutex.withLock {
                if (revision != writeRevision) return@withLock
                runCatching {
                    storage.write(json.encodeToString(Blob.serializer(), next).encodeToByteArray())
                }
            }
        }
    }
}

private const val PostReplyDraftLimit = 300
