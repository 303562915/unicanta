package io.github.samolego.canta.data.community

import io.ktor.client.HttpClient
import io.ktor.client.request.HttpRequestBuilder
import io.ktor.client.request.delete
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.isSuccess
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withTimeoutOrNull

/**
 * 启用社区写入的 Cloudflare 接口。关闭时不发送这些写请求。
 */
const val EDGE_WRITE_ENABLED: Boolean = true

/**
 * 边缘写接口的入口。
 *
 * **没有另立地址**：与 [COMMUNITY_SNAPSHOT_BASE_URL] 是同一个 Pages 域名（同一个 Worker），
 * 这里只是给「写」起个名字，免得哪天换域名改一处忘另一处。
 */
const val EDGE_API_BASE_URL: String = COMMUNITY_SNAPSHOT_BASE_URL

/**
 * 一次边缘写的超时，避免连接无响应时长时间卡住页面。
 */
private const val EDGE_WRITE_TIMEOUT_MS = 10_000L

/**
 * 边缘写接口的最小客户端：一次请求、一段正文，**拿不到就答 null**。
 *
 * null 表示本次请求没有取得成功正文，由调用方保留缓存或显示失败。
 * 需要区分业务拒绝与传输失败时使用 [EdgeWrite.postJsonResponse]。
 *
 * 鉴权只认请求头里的 token（`Authorization: Bearer` / `X-Canta-Token`，两个都发，谁先被读到都行）；
 * token 为空就不带鉴权头，由端点执行对应的访问规则。
 */
internal data class EdgeWriteResponse(val statusCode: Int, val body: String)

internal class EdgeWrite(
    private val client: HttpClient,
    baseUrl: String,
) {
    /** 去掉首尾空白与末尾斜杠，免得拼出 `//api/v1/comments`；空串表示没配地址。 */
    private val base: String = baseUrl.trim().trimEnd('/')

    /** `POST` 一段 JSON 正文；2xx 答正文，其余（4xx / 5xx / 超时 / 网络错）一律答 null。 */
    suspend fun postJson(
        path: String,
        body: String,
        token: String = "",
        timeoutMs: Long = EDGE_WRITE_TIMEOUT_MS,
    ): String? = send(path, body, token, remove = false, timeoutMs = timeoutMs)

    /** 与 [postJson] 同样发送 POST，但保留业务响应状态；传输失败、超时、空地址仍为 null。 */
    suspend fun postJsonResponse(path: String, body: String, token: String = ""): EdgeWriteResponse? =
        sendResponse(path, body, token)

    /** 同 [postJson]，动词换成 `DELETE`：边缘的删评论把 id 放在正文里。 */
    suspend fun deleteJson(path: String, body: String, token: String = ""): String? =
        send(path, body, token, remove = true)

    private suspend fun send(
        path: String,
        body: String,
        token: String,
        remove: Boolean,
        timeoutMs: Long = EDGE_WRITE_TIMEOUT_MS,
    ): String? {
        if (base.isEmpty()) return null
        val text = try {
            // 超时（TimeoutCancellationException）由 withTimeoutOrNull 自己收掉，这里拿到 null。
            withTimeoutOrNull(timeoutMs) {
                val response = if (remove) {
                    client.delete("$base$path") {
                        edgeHeaders(token)
                        setBody(body)
                    }
                } else {
                    client.post("$base$path") {
                        edgeHeaders(token)
                        setBody(body)
                    }
                }
                // 只有 2xx 才算成功；业务拒绝不应被当成空数据。
                if (response.status.isSuccess()) {
                    // 边缘已响应本次请求，标记社区链路可用。
                    BackendHealth.reportReachable()
                    response.bodyAsText()
                } else {
                    null
                }
            }
        } catch (e: CancellationException) {
            // 调用方取消（页面关掉、协程被替掉）不是「边缘没答」，得照原样往上传。
            throw e
        } catch (_: Exception) {
            // 连不上、被挡、读响应体出错：都算「这次没拿到」。
            null
        }
        return text?.takeIf { it.isNotBlank() }
    }

    private suspend fun sendResponse(path: String, body: String, token: String): EdgeWriteResponse? {
        if (base.isEmpty()) return null
        return try {
            withTimeoutOrNull(EDGE_WRITE_TIMEOUT_MS) {
                val response = client.post("$base$path") {
                    edgeHeaders(token)
                    setBody(body)
                }
                val text = response.bodyAsText()
                if (response.status.isSuccess()) BackendHealth.reportReachable()
                EdgeWriteResponse(response.status.value, text)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
    }
}

/** 边缘写接口要的两个头；token 为空就不带，让后端自己答 401。 */
private fun HttpRequestBuilder.edgeHeaders(token: String) {
    header(HttpHeaders.ContentType, ContentType.Application.Json.toString())
    val proof = token.trim()
    if (proof.isNotEmpty()) {
        header(HttpHeaders.Authorization, "Bearer $proof")
        header("X-Canta-Token", proof)
    }
}
