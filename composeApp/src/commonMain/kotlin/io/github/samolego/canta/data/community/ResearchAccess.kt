package io.github.samolego.canta.data.community

import io.ktor.client.HttpClient
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpHeaders
import io.ktor.http.isSuccess
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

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

@Serializable
internal data class ResearchInvitation(
    val code: String? = null,
    @SerialName("invite_count") val inviteCount: Int,
    @SerialName("reward_points") val rewardPoints: Int,
    @SerialName("ambassador_threshold") val ambassadorThreshold: Int,
    val redeemed: Boolean,
    @SerialName("can_invite") val canInvite: Boolean,
)

@Serializable
private data class ResearchInviteRedemption(val code: String)

internal data class ResearchStatusResult(val status: ResearchStatus? = null, val denied: Boolean = false)

internal class ResearchAccess(private val client: HttpClient) {
    private val edge = EdgeWrite(client, EDGE_API_BASE_URL)
    private val json = Json { ignoreUnknownKeys = true }

    suspend fun fetchEntryRestricted(): Boolean? {
        val response = get("$PATH/config") ?: return null
        return try {
            val value = json.parseToJsonElement(response).jsonObject["restricted"] as? JsonPrimitive
            value?.takeUnless { it.isString }?.booleanOrNull
        } catch (_: IllegalArgumentException) {
            null
        }
    }

    /** Only the verified login account is proof of email ownership, never the legacy mail field. */
    suspend fun fetchVerifiedEmail(token: String): Boolean? {
        if (token.isBlank()) return null
        val response = get("/api/v1/profile-email", token) ?: return null
        return try {
            val account = json.parseToJsonElement(response).jsonObject
            val enabled = account["loginEnabled"]?.jsonPrimitive?.takeUnless { it.isString }?.booleanOrNull ?: return null
            val email = account["loginEmail"]?.jsonPrimitive?.takeIf { it.isString }?.contentOrNull ?: return null
            enabled && email.isNotBlank()
        } catch (_: IllegalArgumentException) {
            null
        }
    }

    private suspend fun get(path: String, token: String = ""): String? = try {
        withTimeoutOrNull(10_000L) {
            val response = client.get("$EDGE_API_BASE_URL$path") {
                if (token.isNotBlank()) header(HttpHeaders.Authorization, "Bearer $token")
            }
            if (response.status.isSuccess()) response.bodyAsText() else null
        }
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: Exception) {
        null
    }

    suspend fun fetchResearchStatus(token: String): ResearchStatus? {
        return fetchResearchStatusResult(token).status
    }

    /** A confirmed rejection of credentials revokes cached access; an outage does not. */
    suspend fun fetchResearchStatusResult(token: String): ResearchStatusResult {
        if (token.isBlank()) return ResearchStatusResult(denied = true)
        val response = edge.postJsonResponse(PATH, "{}", token) ?: return ResearchStatusResult()
        if (response.statusCode == 401 || response.statusCode == 403) return ResearchStatusResult(denied = true)
        if (response.statusCode !in 200..299) return ResearchStatusResult()
        return try {
            ResearchStatusResult(status = json.decodeFromString<ResearchAccessResponse>(response.body).status)
        } catch (_: SerializationException) {
            ResearchStatusResult()
        }
    }

    /** Submit the preview confirmed by the user once, without storing or queuing the list. */
    suspend fun submitResearchApplication(token: String, apps: List<ResearchApp>): ResearchStatus? {
        if (!EDGE_WRITE_ENABLED || token.isBlank() || apps.isEmpty()) return null
        val body = json.encodeToString(ResearchApplication(consent = true, apps = apps))
        return request("$PATH/apply", token, body)
    }

    suspend fun fetchResearchInvitation(token: String): ResearchInvitation? {
        if (!EDGE_WRITE_ENABLED || token.isBlank()) return null
        val response = edge.postJson("$PATH/invite", "{}", token) ?: return null
        val invitation = try {
            json.decodeFromString<ResearchInvitation>(response)
        } catch (_: SerializationException) {
            return null
        }
        return invitation.takeIf {
            it.inviteCount >= 0 && it.rewardPoints > 0 && it.ambassadorThreshold > 0 &&
                (it.code == null || INVITE_CODE.matches(it.code)) &&
                (!it.canInvite || it.code != null)
        }
    }

    suspend fun redeemResearchInvitation(token: String, code: String): ResearchStatus? {
        val normalized = code.trim()
        if (!EDGE_WRITE_ENABLED || token.isBlank() || !INVITE_CODE.matches(normalized)) return null
        return request("$PATH/redeem", token, json.encodeToString(ResearchInviteRedemption(normalized)))
            ?.takeIf { it == ResearchStatus.APPROVED }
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
        val INVITE_CODE = Regex("[A-Za-z0-9_-]{1,64}")
    }
}
