package io.github.samolego.canta.ui.component

import io.github.samolego.canta.util.ioDispatcher

import androidx.compose.ui.graphics.ImageBitmap
import io.github.samolego.canta.data.AppBlobStorage
import io.github.samolego.canta.data.community.ImageStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.jetbrains.compose.resources.decodeToImageBitmap

/**
 * Cache for HyperOS device renders.
 *
 * The old layout kept every render in one base64 JSON blob with a 42 MB budget. On cold start that
 * blob was parsed on the Compose main thread while the device list composed, and every newly
 * downloaded render re-encoded and rewrote the whole blob. Device renders are now split across a
 * few small shards, so a read only parses the shard that holds the image and a write only rewrites
 * that shard. Decoded bitmaps keep a small main-thread-only memory cache for instant repaints.
 */
internal object DeviceImageCache {
    // Render bitmaps are ~305×638 (≈0.8 MB decoded each); keep the memory cache small so scrolling
    // the device list does not spend its time chasing GC.
    private const val MAX_MEMORY_ENTRIES = 24
    private const val SHARD_COUNT = 16
    private const val SHARD_BASE64_BYTES = 2 * 1024 * 1024
    private const val MAX_ENTRY_BASE64_BYTES = 2 * 1024 * 1024
    private const val LEGACY_EMPTY_BLOB = """{"entries":[]}"""

    /** Decoded renders; only touched on the main thread. */
    private val memory = LinkedHashMap<String, ImageBitmap>()
    private val shards = arrayOfNulls<ImageStore>(SHARD_COUNT)
    private val storeMutex = Mutex()
    private val scope = CoroutineScope(SupervisorJob() + ioDispatcher)

    /**
     * Wires up the per-shard files. [legacyStorage] is the old single-blob file; it is truncated
     * in the background so a device that cached a lot under the old layout gets that space back.
     */
    fun bind(
        shardStorage: (String) -> AppBlobStorage,
        legacyStorage: AppBlobStorage? = null,
    ) {
        for (index in 0 until SHARD_COUNT) {
            shards[index] = ImageStore(
                shardStorage("hyperos_images_$index.json"),
                maxBase64Bytes = SHARD_BASE64_BYTES,
                maxEntryBase64Bytes = MAX_ENTRY_BASE64_BYTES,
            )
        }
        if (legacyStorage != null) {
            scope.launch {
                runCatching { legacyStorage.write(LEGACY_EMPTY_BLOB.encodeToByteArray()) }
            }
        }
    }

    /** Memory-only lookup, safe to call while composing. */
    fun peek(url: String): ImageBitmap? {
        val key = url.trim()
        return if (key.isEmpty()) null else memory[key]
    }

    /** Publishes a decoded render to the main-thread memory cache. */
    fun remember(url: String, bitmap: ImageBitmap) {
        val key = url.trim()
        if (key.isEmpty()) return
        if (!memory.containsKey(key) && memory.size >= MAX_MEMORY_ENTRIES) {
            memory.keys.firstOrNull()?.let { oldest -> memory.remove(oldest) }
        }
        memory[key] = bitmap
    }

    /** Reads and decodes one render from its shard without blocking the caller's thread. */
    suspend fun read(url: String): ImageBitmap? {
        val key = url.trim()
        if (key.isEmpty()) return null
        return withContext(Dispatchers.Default) {
            storeMutex.withLock {
                val bytes = shardOf(key)?.read(key) ?: return@withLock null
                runCatching { bytes.decodeToImageBitmap() }.getOrNull()
            }
        }
    }

    /** Stores the original bytes in the key's shard. */
    suspend fun persist(url: String, bytes: ByteArray) {
        val key = url.trim()
        if (key.isEmpty() || bytes.isEmpty()) return
        withContext(Dispatchers.Default) {
            storeMutex.withLock {
                shardOf(key)?.write(key, bytes)
            }
        }
    }

    private fun shardOf(key: String): ImageStore? =
        shards[(key.hashCode() and Int.MAX_VALUE) % SHARD_COUNT]
}
