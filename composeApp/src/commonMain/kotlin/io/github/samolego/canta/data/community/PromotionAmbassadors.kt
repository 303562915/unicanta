package io.github.samolego.canta.data.community

import io.github.samolego.canta.data.imagebed.ImageBed
import io.github.samolego.canta.util.currentTimeMillis
import io.ktor.client.request.delete
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.URLProtocol
import io.ktor.http.Url
import io.ktor.http.isSuccess
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.encodeToString
import kotlin.random.Random

private const val AMBASSADOR_TIMEOUT_MS = 30_000L
private const val AMBASSADOR_UPLOAD_TIMEOUT_MS = 120_000L
private const val AMBASSADOR_CLEANUP_TIMEOUT_MS = 8_000L
internal const val AMBASSADOR_MAX_COUNT = 2_000_000_000
internal val AMBASSADOR_PLATFORMS = listOf("coolapk", "bilibili", "douyin", "other")

internal fun validAmbassadorPostUrl(value: String): Boolean {
    val text = value.trim()
    if (text.length !in 8..500 || text.any { it.isWhitespace() || it.code < 32 || it.code == 127 }) return false
    if (!text.startsWith("https://", ignoreCase = true) && !text.startsWith("http://", ignoreCase = true)) return false
    // Ktor fills an omitted host with localhost, so validate the raw authority first.
    val authority = text.substringAfter("://").substringBefore('/').substringBefore('?').substringBefore('#')
    if (authority.isEmpty()) return false
    return runCatching {
        val url = Url(text)
        (url.protocol == URLProtocol.HTTP || url.protocol == URLProtocol.HTTPS) &&
            url.host.isNotBlank() && url.user.isNullOrEmpty() && url.password.isNullOrEmpty()
    }.getOrDefault(false)
}

internal fun ambassadorCount(value: String): Int? =
    if (value.isEmpty()) 0 else value.takeIf { text -> text.all { it in '0'..'9' } }
        ?.toIntOrNull()?.takeIf { it in 0..AMBASSADOR_MAX_COUNT }

@Serializable
data class AmbassadorRule(val level: Int = 0, val views: Int = 0, val favorites: Int = 0, val likes: Int = 0)

@Serializable
data class AmbassadorClaim(
    val id: String = "",
    val owner: String = "",
    val name: String = "",
    val platform: String = "",
    val post_url: String = "",
    val evidence_url: String = "",
    val views: Int = 0,
    val favorites: Int = 0,
    val likes: Int = 0,
    val note: String = "",
    val status: String = "",
    val requested_level: Int = 0,
    val reviewed_level: Int? = null,
    val review_note: String = "",
    val created_at: String = "",
    val reviewed_at: String? = null,
)

@Serializable
data class AmbassadorEntry(
    val rank: Int = 0,
    val claim_id: String = "",
    val owner: String = "",
    val name: String = "",
    val level: Int = 0,
    val approved_count: Int = 0,
    val granted_at: String = "",
)

@Serializable
data class AmbassadorOverview(
    val items: List<AmbassadorClaim> = emptyList(),
    val leaderboard: List<AmbassadorEntry> = emptyList(),
    val me: AmbassadorEntry? = null,
    val recent_grants: List<AmbassadorEntry> = emptyList(),
    val rules: Map<String, List<AmbassadorRule>> = emptyMap(),
)

class PromotionAmbassadorStore(private val client: CommunityClient) {
    private val json = Json { ignoreUnknownKeys = true }
    private data class Response(val text: String?, val status: Int?)
    private data class UploadedEvidence(val id: String, val url: String)

    var lastError: String? = null
        private set
    var lastFailureWasNetwork: Boolean = false
        private set
    var functionMissing: Boolean = false
        private set

    private fun fail(reason: String): Boolean {
        lastError = reason
        return false
    }

    private suspend fun request(method: String, body: String? = null, identityProof: String? = null): Response {
        lastError = null
        lastFailureWasNetwork = false
        functionMissing = false
        var status: Int? = null
        val answer = try {
            withTimeoutOrNull(AMBASSADOR_TIMEOUT_MS) {
                val proof = identityProof ?: client.token()
                val response = if (method == "GET") {
                    client.httpClient.get(EDGE_API_BASE_URL + "/api/v1/promotion-ambassadors") {
                        if (proof.isNotEmpty()) {
                            header(HttpHeaders.Authorization, "Bearer $proof")
                            header("X-Canta-Token", proof)
                        }
                    }
                } else {
                    client.httpClient.post(EDGE_API_BASE_URL + "/api/v1/promotion-ambassadors") {
                        header(HttpHeaders.ContentType, ContentType.Application.Json.toString())
                        if (proof.isNotEmpty()) {
                            header(HttpHeaders.Authorization, "Bearer $proof")
                            header("X-Canta-Token", proof)
                        }
                        setBody(body.orEmpty())
                    }
                }
                status = response.status.value
                val text = response.bodyAsText()
                if (response.status.isSuccess()) {
                    BackendHealth.reportReachable()
                    text
                } else {
                    val reason = runCatching {
                        json.parseToJsonElement(text).jsonObject["error"]?.jsonPrimitive?.contentOrNull
                    }.getOrNull()?.takeIf { it.isNotBlank() } ?: "request_refused"
                    lastError = reason
                    functionMissing = response.status.value == 404
                    BackendHealth.reportRefusal()
                    null
                }
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) { null }
        if (answer == null && lastError == null) {
            lastError = "network_error"
            lastFailureWasNetwork = true
            BackendHealth.reportUnreachable()
        }
        return Response(answer, status)
    }

    suspend fun overview(): AmbassadorOverview? = request("GET").text?.let { text ->
        val result = runCatching {
            val fields = json.parseToJsonElement(text).jsonObject
            require(fields.keys.containsAll(listOf("items", "leaderboard", "recent_grants", "rules")))
            json.decodeFromString<AmbassadorOverview>(text)
        }.getOrNull()
        if (result == null) {
            lastError = "invalid_response"
            BackendHealth.reportRefusal()
        }
        result
    }

    suspend fun submit(platform: String, postUrl: String, image: ByteArray, views: Int, favorites: Int, likes: Int, note: String): Boolean {
        lastError = null
        lastFailureWasNetwork = false
        functionMissing = false
        if (platform !in AMBASSADOR_PLATFORMS || !validAmbassadorPostUrl(postUrl)) return fail("invalid_material")
        if (listOf(views, favorites, likes).any { it !in 0..AMBASSADOR_MAX_COUNT }) return fail("invalid_counts")
        if (note.trim().length > 500) return fail("invalid_note")
        if (image.isEmpty() || image.size > ImageBed.MAX_BYTES || !ImageBed.isWebReadable(image)) return fail("invalid_evidence")
        val proof = client.token()
        if (proof.isBlank()) return fail("identity_required")
        val evidence = uploadEvidence(image, proof) ?: return fail("evidence_upload_failed")
        val body = json.encodeToString(
            buildJsonObject {
                put("platform", platform)
                put("post_url", postUrl.trim())
                put("evidence_url", evidence.url)
                put("views", views)
                put("favorites", favorites)
                put("likes", likes)
                put("note", note.trim())
            },
        )
        val response = request("POST", body, identityProof = proof)
        val responseText = response.text
        if (responseText == null) {
            // Only an explicit client refusal proves this upload was not accepted.
            // A timeout, transport failure, or server error may follow a persisted claim.
            if (response.status?.let { it in 400..499 && it != 408 } == true) {
                deleteEvidence(evidence.id)
            }
            return false
        }
        val accepted = runCatching {
            val ok = json.parseToJsonElement(responseText).jsonObject["ok"]?.jsonPrimitive
            ok != null && !ok.isString && ok.booleanOrNull == true
        }.getOrDefault(false)
        if (!accepted) {
            BackendHealth.reportRefusal()
            return fail("invalid_response")
        }
        return true
    }

    private suspend fun uploadEvidence(bytes: ByteArray, proof: String): UploadedEvidence? {
        val owner = ImageBed.sha256Hex(proof.encodeToByteArray()).take(16)
        val ext = when {
            ImageBed.contentTypeOf(bytes).contains("png") -> "png"
            ImageBed.contentTypeOf(bytes).contains("webp") -> "webp"
            ImageBed.contentTypeOf(bytes).contains("gif") -> "gif"
            else -> "jpg"
        }
        val id = "${ImageBed.ROOT}/推广申报/$owner-${currentTimeMillis()}-${Random.nextInt(1, Int.MAX_VALUE)}.$ext"
        val boundary = ImageBed.newBoundary()
        val body = ImageBed.multipartBody(
            boundary = boundary,
            fields = listOf(
                "uid" to ImageBed.TOKEN,
                "folder" to ImageBed.folderOf(id),
                "fileName" to ImageBed.fileNameOf(id),
                "overwrite" to "0",
            ),
            fileName = ImageBed.fileNameOf(id),
            contentType = ImageBed.contentTypeOf(bytes),
            bytes = bytes,
        )
        return try {
            withTimeoutOrNull(AMBASSADOR_UPLOAD_TIMEOUT_MS) {
                val response = client.httpClient.post(ImageBed.UPLOAD_URL) {
                    header(HttpHeaders.ContentType, "multipart/form-data; boundary=$boundary")
                    setBody(body)
                }
                if (!response.status.isSuccess()) return@withTimeoutOrNull null
                val fields = json.parseToJsonElement(response.bodyAsText()).jsonObject
                if (fields["code"]?.jsonPrimitive?.intOrNull != 0) return@withTimeoutOrNull null
                fields["url"]?.jsonPrimitive?.contentOrNull?.takeIf(::validAmbassadorPostUrl)
                    ?.let { UploadedEvidence(id, it) }
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) { null }
    }

    private suspend fun deleteEvidence(id: String): Boolean = withContext(NonCancellable) {
        try {
            withTimeoutOrNull(AMBASSADOR_CLEANUP_TIMEOUT_MS) {
                val response = client.httpClient.delete(ImageBed.BASE_URL + "/api/delete") {
                    url { parameters.append("id", id) }
                    header(HttpHeaders.Authorization, "Bearer ${ImageBed.TOKEN}")
                }
                if (!response.status.isSuccess()) return@withTimeoutOrNull false
                val code = json.parseToJsonElement(response.bodyAsText()).jsonObject["code"]?.jsonPrimitive
                code != null && !code.isString && code.intOrNull == 0
            } ?: false
        } catch (_: Exception) {
            // Cleanup is best effort and must preserve the claim's original refusal.
            false
        }
    }
}
