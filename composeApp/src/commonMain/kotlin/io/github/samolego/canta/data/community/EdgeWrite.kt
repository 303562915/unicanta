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
 * 社区**写**路径（身份绑定 + 评论增 / 删 / 赞）走不走 Cloudflare：**默认开**。
 *
 * 为什么开：Supabase 数据面整体 402（`exceed_egress_quota`），`canta_users` / `community_comments`
 * 已经连着几天零写入。边缘那三个端点线上验过（`POST /api/v1/identity-bind`、
 * `POST|DELETE /api/v1/comments`、`POST /api/v1/comments/like`），不经过 Supabase。
 *
 * 但**关掉它不能比现在更糟**：下面每个调用点都是「先试边缘，拿不到就原样走 Supabase RPC」，
 * 那几行一行没删。边缘挂了 / 限速 / 超时 / 返回体解析不动，都只是多花一次超时，然后回到今天的行为。
 * 开关为 false 时边缘那几支一行都不执行。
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
 * 一次边缘写最多等这么久。
 *
 * 比 Supabase 的 30 秒短得多，理由与 [CommentEdgeRead] 那条读超时一样：边缘是**候选**快源，
 * 等不到就回 Supabase 那趟（`rpc` 自己有 30 秒且会重试一次）。反过来，边缘卡 10 秒再等 60 秒
 * 的 Supabase，才是一次「点了发送转半天」的完整来源。
 */
private const val EDGE_WRITE_TIMEOUT_MS = 10_000L

/**
 * 边缘写接口的最小客户端：一次请求、一段正文，**拿不到就答 null**。
 *
 * 这个类不判断「成功/失败该往哪儿走」——那是调用方的事：null 一律表示「这次没拿到，请走原来的路」，
 * 于是调用方的 Supabase 分支可以原样保留。它也不写 `lastError` / `lastFailureWasNetwork`：
 * 那两个字段说的是「这一次调用的结论」，而边缘只是其中一次尝试；抢着写只会让一次成功的
 * Supabase 回退看起来像失败（`rpc` 成功时会自己清掉）。
 *
 * 鉴权只认请求头里的 token（`Authorization: Bearer` / `X-Canta-Token`，两个都发，谁先被读到都行）；
 * token 为空就不带鉴权头——那种调用后端必然 401，正好落回 Supabase 那趟。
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
                // 只有 2xx 才算写进去了。503 / 429 / 401 / 400 都不是「写成功」，也不是「没有这件事」，
                // 所以既不用它、也不记成失败——让调用方回 Supabase。
                if (response.status.isSuccess()) {
                    // 边缘收下了这一笔 = 社区服务可用。清掉「Supabase 402 → 社区暂停」那张卡片，
                    // 否则新版写全走边缘、明明发得出去，界面却还挂着「本月出口流量已用尽」。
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
