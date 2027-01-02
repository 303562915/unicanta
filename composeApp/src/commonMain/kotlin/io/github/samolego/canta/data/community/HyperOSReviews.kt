package io.github.samolego.canta.data.community

import io.ktor.client.HttpClient
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.isSuccess
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/** 一条机型 / 系统版本评价（不是社区帖子）。 */
@Serializable
data class HyperOSReview(
    val id: Long = 0,
    val rating: Int = 0,
    val body: String = "",
    val authorId: String = "",
    val authorName: String = "",
    val deviceModel: String = "",
    val systemName: String = "",
    val createdAt: String = "",
)

/** 某个机型 / 系统版本的评分汇总与最新评价。 */
@Serializable
data class HyperOSReviewSummary(
    val targetType: String = "",
    val targetKey: String = "",
    val targetName: String = "",
    val count: Int = 0,
    val rating: Double = 0.0,
    val reviews: List<HyperOSReview> = emptyList(),
)

@Serializable
private data class HyperOSReviewList(val items: List<HyperOSReviewSummary> = emptyList())

@Serializable
private data class HyperOSReviewSubmission(
    val targetType: String,
    val targetKey: String,
    val targetName: String,
    val rating: Int,
    val body: String,
    val deviceModel: String,
    val systemName: String,
)

/**
 * 澎湃更新「讨论」的评价数据：`/api/v1/hyperos-reviews`。
 * 读口匿名可用；写口带身份 token，一个身份对同一目标只保留一条（重复提交即更新）。
 */
class HyperOSReviewStore(
    private val client: HttpClient,
    private val baseUrl: String = EDGE_API_BASE_URL,
    private val identityToken: suspend () -> String = { "" },
) {
    private val json = Json { ignoreUnknownKeys = true }

    suspend fun list(type: String): List<HyperOSReviewSummary>? = runCatching {
        withTimeoutOrNull(12_000L) {
            val response = client.get("${baseUrl.trimEnd('/')}/api/v1/hyperos-reviews?type=$type")
            if (!response.status.isSuccess()) return@withTimeoutOrNull null
            json.decodeFromString<HyperOSReviewList>(response.bodyAsText()).items
        }
    }.getOrNull()

    suspend fun submit(
        targetType: String,
        targetKey: String,
        targetName: String,
        rating: Int,
        body: String,
        deviceModel: String = "",
        systemName: String = "",
    ): Boolean {
        val token = runCatching { identityToken() }.getOrDefault("").trim()
        if (token.isBlank()) return false
        val payload = json.encodeToString(
            HyperOSReviewSubmission(
                targetType = targetType,
                targetKey = targetKey,
                targetName = targetName,
                rating = rating,
                body = body,
                deviceModel = deviceModel,
                systemName = systemName,
            ),
        )
        return runCatching {
            withTimeoutOrNull(12_000L) {
                val response = client.post("${baseUrl.trimEnd('/')}/api/v1/hyperos-reviews") {
                    header(HttpHeaders.Authorization, "Bearer $token")
                    header(HttpHeaders.ContentType, ContentType.Application.Json.toString())
                    setBody(payload)
                }
                response.status.isSuccess()
            }
        }.getOrNull() ?: false
    }
}
