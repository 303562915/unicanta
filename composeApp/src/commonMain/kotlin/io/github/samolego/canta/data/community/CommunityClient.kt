package io.github.samolego.canta.data.community

import io.ktor.client.HttpClient
import kotlinx.coroutines.CancellationException

/** Shared HTTP client and device identity for the Cloudflare community stores. */
class CommunityClient(
    val httpClient: HttpClient,
    private val identityToken: suspend () -> String = { "" },
) {
    /** A missing credential is left empty so the endpoint can enforce its own access rules. */
    suspend fun token(): String = try {
        identityToken().trim()
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: Exception) {
        ""
    }
}
