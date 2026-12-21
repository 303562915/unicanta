package io.github.samolego.canta.ui.component

import androidx.compose.ui.graphics.ImageBitmap
import io.github.samolego.canta.data.community.ImageStore
import org.jetbrains.compose.resources.decodeToImageBitmap

/**
 * Dedicated on-disk cache for HyperOS device renders.
 *
 * Avatars share a small 2 MB budget and are often replaced; device renders are a larger static
 * set. Keeping them separate stops one list from evicting the other and keeps repeat visits local.
 */
internal object DeviceImageCache {
    private const val MAX_MEMORY_ENTRIES = 200
    private val memory = mutableMapOf<String, ImageBitmap>()
    private var store: ImageStore? = null

    fun bind(imageStore: ImageStore) {
        store = imageStore
    }

    fun read(url: String): ImageBitmap? {
        val key = url.trim()
        if (key.isEmpty()) return null
        memory[key]?.let { return it }
        val bytes = store?.read(key) ?: return null
        return runCatching { bytes.decodeToImageBitmap() }.getOrNull()?.also { bitmap ->
            if (memory.size >= MAX_MEMORY_ENTRIES) memory.clear()
            memory[key] = bitmap
        }
    }

    fun persist(url: String, bytes: ByteArray) {
        val key = url.trim()
        if (key.isNotEmpty() && bytes.isNotEmpty()) store?.write(key, bytes)
    }
}
