package io.github.samolego.canta.data.community

/**
 * Static device artwork is cache-first, unlike replaceable user avatars.
 * Check both known URLs locally before issuing any request (including a known-missing Hub URL).
 * The downloader persists the original bytes through the existing ImageStore.
 */
internal suspend fun <T : Any> loadHyperOSArtwork(
    primaryUrl: String,
    fallbackUrl: String?,
    cached: suspend (String) -> T?,
    download: suspend (String) -> T?,
    findFallback: suspend () -> String?,
    rememberFallback: (String) -> Unit,
): T? {
    cached(primaryUrl)?.let { return it }
    fallbackUrl?.let { url -> cached(url)?.let { return it } }
    download(primaryUrl)?.let { return it }
    val alternate = fallbackUrl ?: findFallback() ?: return null
    val image = cached(alternate) ?: download(alternate)
    if (image != null) rememberFallback(alternate)
    return image
}
