package io.github.samolego.canta.data.community

import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class HyperOSArtworkCacheTest {
    @Test
    fun primaryLocalHitNeverRequestsNetworkOrFallback() = runBlocking {
        val image = loadHyperOSArtwork(
            primaryUrl = "hub", fallbackUrl = null,
            cached = { url -> if (url == "hub") "disk image" else null },
            download = { error("cache hit must not download") },
            findFallback = { error("cache hit must not query metadata") },
            rememberFallback = { error("no alternate was used") },
        )
        assertEquals("disk image", image)
    }

    @Test
    fun savedFallbackHitSkipsEvenTheMissingHubRequest() = runBlocking {
        val image = loadHyperOSArtwork(
            primaryUrl = "hub", fallbackUrl = "alternate",
            cached = { url -> if (url == "alternate") "cached fallback" else null },
            download = { error("fallback cache hit must not request the Hub") },
            findFallback = { error("saved URL must not query metadata again") },
            rememberFallback = {},
        )
        assertEquals("cached fallback", image)
    }

    @Test
    fun firstDownloadPersistsUrlAndNextVisitUsesLocalImage() = runBlocking {
        val images = mutableMapOf<String, String>()
        val downloads = mutableListOf<String>()
        var saved: String? = null
        var lookups = 0
        suspend fun visit(): String? = loadHyperOSArtwork(
            primaryUrl = "hub", fallbackUrl = saved,
            cached = { images[it] },
            download = { url ->
                downloads += url
                if (url == "hub") null else "downloaded image".also { images[url] = it }
            },
            findFallback = { lookups++; "alternate" },
            rememberFallback = { saved = it },
        )
        assertEquals("downloaded image", visit())
        assertEquals("downloaded image", visit())
        assertEquals(listOf("hub", "alternate"), downloads)
        assertEquals(1, lookups)
        assertEquals("alternate", saved)
    }

    @Test
    fun totalMissReturnsNullWithoutInventingCachedImage() = runBlocking {
        val image = loadHyperOSArtwork<String>(
            primaryUrl = "hub", fallbackUrl = null,
            cached = { null }, download = { null }, findFallback = { null },
            rememberFallback = { error("failed downloads must not save a URL") },
        )
        assertNull(image)
    }
}
