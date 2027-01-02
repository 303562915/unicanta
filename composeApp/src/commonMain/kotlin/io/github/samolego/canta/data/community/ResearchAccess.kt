package io.github.samolego.canta.data.community

import io.ktor.client.HttpClient
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

@Serializable
internal enum class ResearchStatus {
    @SerialName("locked") LOCKED,
    @SerialName("eligible") ELIGIBLE,
    @SerialName("pending") PENDING,
    @SerialName("approved") APPROVED,
    @SerialName("rejected") REJECTED,
}

@Serializable
private data class ResearchAccessResponse(val status: ResearchStatus)

@Serializable
private data class ResearchApplication(val consent: Boolean, val apps: List<ResearchApp>)

internal class ResearchAccess(client: HttpClient) {
    private val edge = EdgeWrite(client, EDGE_API_BASE_URL)
    private val json = Json { ignoreUnknownKeys = true }

    suspend fun fetchResearchStatus(token: String): ResearchStatus? {
        if (token.isBlank()) return null
        return request(PATH, token, "{}")
    }

    /** Submit the preview confirmed by the user once, without storing or queuing the list. */
    suspend fun submitResearchApplication(token: String, apps: List<ResearchApp>): ResearchStatus? {
        if (!EDGE_WRITE_ENABLED || token.isBlank() || apps.isEmpty()) return null
        val body = json.encodeToString(ResearchApplication(consent = true, apps = apps))
        return request("$PATH/apply", token, body)
    }

    private suspend fun request(path: String, token: String, body: String): ResearchStatus? {
        val response = edge.postJson(path, body, token) ?: return null
        return try {
            json.decodeFromString<ResearchAccessResponse>(response).status
        } catch (_: SerializationException) {
            null
        }
    }

    private companion object {
        const val PATH = "/api/v1/research-access"
    }
}
