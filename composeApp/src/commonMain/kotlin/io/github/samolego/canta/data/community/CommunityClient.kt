package io.github.samolego.canta.data.community

import io.ktor.client.HttpClient

/** Shared HTTP client and device identity for the Cloudflare community stores. */
class CommunityClient(
    val httpClient: HttpClient,
    private val identityToken: suspend () -> String = { "" },
) {
    /** A missing credential is left empty so the endpoint can enforce its own access rules. */
    suspend fun token(): String = runCatching { identityToken() }.getOrDefault("").trim()
}
