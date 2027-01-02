package io.github.samolego.canta.data.community

import io.ktor.client.HttpClient
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.isSuccess
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/** 一次 RPC 最多等多久：与 PlanRepository 的 RPC_TIMEOUT_MS 同一个数。 */
private const val RPC_TIMEOUT_MS = 30_000L

/**
 * 社区后端的最小 RPC 客户端：一次 POST、一段 JSON、一句失败说明。
 *
 * 为什么单独存在：推荐页新加的两块（CDK 兑换、帖子）各自成文件，各自有自己的仓储；它们
 * 不该再往 `PlanRepository` 里挤——那个类已经一千七百多行，两个新文件同时改它必然撞车。
 *
 * 判定规则与 `PlanRepository.call` / `rpc` 完全一致（PostgREST 的 `PGRST202` 视为「这个部署还没
 * 有这个函数」），两处要一起看：改一处时别忘了另一处。
 */
class CommunityRpc(
    private val client: HttpClient,
    private val baseUrl: String = EDGE_API_BASE_URL,
    private val apiKey: String = "",
    /**
     * 这台手机的身份凭据。与 PlanRepository 的构造参数同名同义：认不出来的写操作由后端拒绝，
     * 而不是按客户端自报的号码记账。
     */
    private val identityToken: suspend () -> String = { "" },
) {
    private val json = Json { ignoreUnknownKeys = true }

    /** 上一次调用为什么没成：后端自己的一句话（拒绝）或 null（网络没通）。 */
    var lastError: String? = null
        private set

    /** 上一次失败是不是"根本没答"（没有路由、被挡、超时），而不是"答了但拒绝"。 */
    var lastFailureWasNetwork: Boolean = false
        private set

    /** 这次写调用要带的凭据；取不到就是空串，后端据此拒绝记在某个身份名下。 */
    suspend fun token(): String = try {
        identityToken().trim()
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: Exception) {
        ""
    }

    /**
     * 公开快照读（[PublicSnapshotAdapter]）复用的那一个 `HttpClient`。
     *
     * 只给它用：真正的写/读 RPC 必须走 [post]，那里带着 apikey、超时和「被拒 / 没通」的区分。
     * 快照那条路是匿名 GET，不该被 RPC 的失败状态影响，也不该影响 RPC 的状态。
     */
    val httpClient: HttpClient get() = client

    /**
     * 这一次读成功了：把上一次留下的失败痕迹清掉。
     *
     * 快照路径**不发 rpc**，所以不主动清的话，`lastError` / `lastFailureWasNetwork` 会保持上一次
     * 调用的残留值，页面就拿着一个旧理由把一份刚拿到手的列表判成「没读到」。这与
     * `PlanRepository.markAnswered()` 是同一个理由。
     */
    fun clearFailure() {
        lastError = null
        lastFailureWasNetwork = false
    }

    /** 新的直接 Edge 读写调用收到明确 HTTP 错误时复用同一健康状态。 */
    fun markRefused(reason: String) {
        lastError = reason.take(200).ifBlank { "request_refused" }
        lastFailureWasNetwork = false
        BackendHealth.reportRefusal()
    }

    /** Record an HTTP response without changing the response into a network error. */
    fun markAnswered() {
        lastError = null
        lastFailureWasNetwork = false
        BackendHealth.reportReachable()
    }

    /** A direct Edge request failed before receiving an HTTP response. */
    fun markUnreachable() {
        lastError = null
        lastFailureWasNetwork = true
        BackendHealth.reportUnreachable()
    }

    /**
     * 调一次 `POST baseUrl + name`。成功返回响应正文；被拒返回 null 并把理由写进 [lastError]；
     * 根本没通返回 null 并把 [lastFailureWasNetwork] 置 true。
     *
     * 三种结果不靠一个 sealed 类型来表达，只靠两个局部变量：正文、以及被拒时的理由。
     * 这样做的好处是它没有类型推断的余地——`withTimeoutOrNull` 的 lambda 里既可能答一段
     * JSON、也可能什么都不答，用一个简单可空的 String 承接最不容易被推断成 Any。
     */
    suspend fun post(name: String, body: String): String? {
        /** 后端明确拒绝时的那句话；null 表示没有被拒（成功或没通）。 */
        var refusal: String? = null

        val answer = runCatching {
            withTimeoutOrNull(RPC_TIMEOUT_MS) {
                val response = client.post(baseUrl + name) {
                    header("apikey", apiKey)
                    header(HttpHeaders.ContentType, ContentType.Application.Json.toString())
                    setBody(body)
                }
                if (response.status.isSuccess()) {
                    response.bodyAsText()
                } else {
                    val raw = runCatching { response.bodyAsText() }.getOrDefault("")
                    // PostgREST 的拒绝带一个 `message`：留着那句话，页面上就能说清后端不喜欢什么。
                    val message = runCatching {
                        json.parseToJsonElement(raw).jsonObject["message"]?.jsonPrimitive?.contentOrNull
                    }.getOrNull().orEmpty()
                    refusal = message.ifBlank { raw.take(200) }.ifBlank { "HTTP ${response.status.value}" }
                    null
                }
            }
        }.getOrNull()

        return when {
            answer != null -> {
                lastFailureWasNetwork = false
                lastError = null
                BackendHealth.reportReachable()
                answer
            }
            refusal != null -> {
                lastFailureWasNetwork = false
                lastError = refusal
                // 后端答了话，只是不要这次请求：链路是通的，别把"被拒"说成"没连上"。
                BackendHealth.reportRefusal()
                null
            }
            else -> {
                lastFailureWasNetwork = true
                lastError = null
                BackendHealth.reportUnreachable()
                null
            }
        }
    }

    /**
     * 上一次失败只是因为「这个部署还没有这个函数」。
     *
     * 新功能在灰度里就靠它：老后端答 `PGRST202`，页面据此藏起那一块，而不是弹一个红字。
     */
    val functionMissing: Boolean
        get() = lastError?.let { it.contains("PGRST202") || it.contains("Could not find the function") } == true
}
