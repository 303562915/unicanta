package io.github.samolego.canta.data.community

import io.github.samolego.canta.data.imagebed.ImageBed
import io.ktor.client.HttpClient
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.parameter
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpHeaders
import io.ktor.http.isSuccess
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

internal const val BUG_FEEDBACK_MAX_IMAGES = 5
internal const val BUG_FEEDBACK_TITLE_LIMIT = 100
internal const val BUG_FEEDBACK_BODY_LIMIT = 4_000

internal enum class BugFeedbackScope(val query: String) {
    ALL("all"), FIXED("fixed"), MINE("mine"),
}

@Serializable
internal enum class BugFeedbackStatus {
    @SerialName("pending") PENDING,
    @SerialName("accepted") ACCEPTED,
    @SerialName("fixed") FIXED,
    @SerialName("rejected") REJECTED,
}

@Serializable
internal data class BugFeedbackReply(
    val id: String,
    val authorType: String,
    val authorName: String = "",
    val body: String,
    val createdAt: String,
)

@Serializable
internal data class BugFeedbackItem(
    val id: String,
    val title: String,
    val body: String,
    val images: List<String>,
    val status: BugFeedbackStatus,
    val createdAt: String,
    val updatedAt: String,
    val replies: List<BugFeedbackReply> = emptyList(),
)

@Serializable
internal data class BugFeedbackPage(
    val items: List<BugFeedbackItem>,
    val nextBefore: String? = null,
)

@Serializable
private data class BugFeedbackSubmitBody(
    val requestId: String,
    val title: String,
    val body: String,
    val images: List<String>,
)

@Serializable
private data class BugFeedbackSubmitResult(val item: BugFeedbackItem)

@Serializable
private data class BugFeedbackReplyBody(
    val action: String,
    val reportId: String,
    val body: String,
)

@Serializable
private data class BugFeedbackReplyResult(val reply: BugFeedbackReply)

internal enum class BugFeedbackError {
    SERVICE, IDENTITY, FORBIDDEN, RATE_LIMITED, CONFLICT, IMAGE,
}

internal class BugFeedbackException(val reason: BugFeedbackError) : Exception()

internal class BugFeedbackStore(
    private val client: HttpClient,
    private val identityToken: suspend () -> String,
) {
    private val json = Json { ignoreUnknownKeys = true }
    private val write = EdgeWrite(client, EDGE_API_BASE_URL)

    suspend fun page(scope: BugFeedbackScope, before: String?): BugFeedbackPage = request(10_000L) {
        val token = if (scope == BugFeedbackScope.MINE) requireIdentity() else null
        val response = client.get(EDGE_API_BASE_URL + PATH) {
            parameter("scope", scope.query)
            parameter("limit", 30)
            if (before != null) parameter("before", before)
            if (token != null) header("X-Canta-Token", token)
        }
        if (!response.status.isSuccess()) throw errorFor(response.status.value)
        json.decodeFromString<BugFeedbackPage>(response.bodyAsText())
    }

    suspend fun reply(reportId: String, body: String): BugFeedbackReply {
        val token = request(10_000L) { requireIdentity() }
        return request(12_000L) {
            val payload = json.encodeToString(BugFeedbackReplyBody(action = "reply", reportId = reportId, body = body.trim()))
            val response = write.postJsonResponse(PATH, payload, token)
                ?: throw BugFeedbackException(BugFeedbackError.SERVICE)
            if (response.statusCode !in 200..299) throw errorFor(response.statusCode)
            json.decodeFromString<BugFeedbackReplyResult>(response.body).reply
        }
    }

    suspend fun submit(requestId: String, title: String, body: String, images: List<ByteArray>): BugFeedbackItem {
        require(images.size <= BUG_FEEDBACK_MAX_IMAGES)
        val token = request(10_000L) { requireIdentity() }
        val urls = images.map { uploadImage(requestId, it) }.distinct()
        return request(12_000L) {
            val payload = json.encodeToString(BugFeedbackSubmitBody(requestId, title.trim(), body.trim(), urls))
            val response = write.postJsonResponse(PATH, payload, token)
                ?: throw BugFeedbackException(BugFeedbackError.SERVICE)
            if (response.statusCode !in 200..299) throw errorFor(response.statusCode)
            json.decodeFromString<BugFeedbackSubmitResult>(response.body).item
        }
    }

    private suspend fun requireIdentity(): String = identityToken().trim().ifBlank {
        throw BugFeedbackException(BugFeedbackError.IDENTITY)
    }

    private suspend fun uploadImage(requestId: String, bytes: ByteArray): String = request(120_000L, BugFeedbackError.IMAGE) {
        if (bytes.size !in 1..ImageBed.MAX_BYTES || !ImageBed.isWebReadable(bytes)) {
            throw BugFeedbackException(BugFeedbackError.IMAGE)
        }
        val mime = ImageBed.contentTypeOf(bytes)
        val extension = when (mime) {
            "image/png" -> "png"
            "image/gif" -> "gif"
            "image/webp" -> "webp"
            else -> "jpg"
        }
        val digest = withContext(Dispatchers.Default) { ImageBed.sha256Hex(bytes) }
        val fileName = "$digest.$extension"
        val folder = "${ImageBed.ROOT}/bug-feedback/$requestId"
        val boundary = ImageBed.newBoundary()
        val body = withContext(Dispatchers.Default) {
            ImageBed.multipartBody(
                boundary = boundary,
                fields = listOf(
                    "uid" to ImageBed.TOKEN,
                    "folder" to folder,
                    "fileName" to fileName,
                    "overwrite" to "0",
                ),
                fileName = fileName,
                contentType = mime,
                bytes = bytes,
            )
        }
        val response = client.post(ImageBed.UPLOAD_URL) {
            header(HttpHeaders.ContentType, "multipart/form-data; boundary=$boundary")
            setBody(body)
        }
        // Repeating an upload with the same request ID produces the same object key.
        if (response.status.value != 409 &&
            (!response.status.isSuccess() || json.decodeFromString<ImageUploadResult>(response.bodyAsText()).code != 0)
        ) {
            throw BugFeedbackException(BugFeedbackError.IMAGE)
        }
        ImageBed.fileUrl("$folder/$fileName")
    }

    private suspend fun <T : Any> request(
        timeoutMs: Long,
        failure: BugFeedbackError = BugFeedbackError.SERVICE,
        block: suspend () -> T,
    ): T = try {
        withTimeoutOrNull(timeoutMs) { block() } ?: throw BugFeedbackException(failure)
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (error: BugFeedbackException) {
        throw error
    } catch (_: Exception) {
        throw BugFeedbackException(failure)
    }

    private fun errorFor(status: Int): BugFeedbackException = BugFeedbackException(
        when (status) {
            401 -> BugFeedbackError.IDENTITY
            403 -> BugFeedbackError.FORBIDDEN
            409 -> BugFeedbackError.CONFLICT
            429 -> BugFeedbackError.RATE_LIMITED
            else -> BugFeedbackError.SERVICE
        },
    )

    @Serializable
    private data class ImageUploadResult(val code: Int)

    private companion object {
        const val PATH = "/api/v1/bug-reports"
    }
}
