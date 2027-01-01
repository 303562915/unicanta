package io.github.samolego.canta.data.community

import io.github.samolego.canta.core.CantaAppDependencies
import io.github.samolego.canta.util.DeviceIdentity
import io.ktor.client.HttpClient
import io.ktor.client.request.HttpRequestBuilder
import io.ktor.client.request.delete
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.isSuccess
import kotlin.concurrent.Volatile
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

/**
 * 应用内浏览器账号密码的云备份通道，走 Cloudflare D1（/api/v1/browser-vault）。
 *
 * 上传的 payload 已在客户端用身份 token 派生的密钥做过 AES-GCM，这里只负责发/收那段密文；
 * 服务端按账号合并条目（同 host 更新，显式删除才移除），不再整份覆盖。不再经过 Supabase。
 */
object BrowserVaultCloud {
    private const val MAX_PAYLOAD_CHARS = 200_000
    private const val TIMEOUT_MS = 20_000L
    private const val PATH = "/api/v1/browser-vault"

    private val lock = Mutex()
    private val json = Json { ignoreUnknownKeys = true }

    @Volatile
    private var client: HttpClient? = null

    @Volatile
    private var identityToken: suspend () -> String = { "" }

    @Volatile
    var lastError: String? = null
        private set

    @Volatile
    var lastFailureWasNetwork: Boolean = false
        private set

    fun install(client: HttpClient, identityToken: suspend () -> String) {
        this.client = client
        this.identityToken = identityToken
        lastError = null
        lastFailureWasNetwork = false
    }

    /** 当前身份 token；没装客户端或还没身份时返回空串。 */
    suspend fun token(): String = runCatching { identityToken() }.getOrDefault("").trim()

    suspend fun save(payload: String, deletedHosts: List<String> = emptyList()): Boolean = lock.withLock {
        if (payload.isEmpty() || payload.length > MAX_PAYLOAD_CHARS) {
            lastError = "invalid_payload"
            lastFailureWasNetwork = false
            return@withLock false
        }
        val body = buildJsonObject {
            put("payload", payload)
            if (deletedHosts.isNotEmpty()) {
                put("deleted_hosts", buildJsonArray { deletedHosts.forEach { add(it) } })
            }
        }.toString()
        val reply = call(method = "POST", body = body) ?: return@withLock false
        if (reply.status in 200..299) {
            lastError = null
            lastFailureWasNetwork = false
            true
        } else {
            lastError = errorOf(reply)
            lastFailureWasNetwork = false
            false
        }
    }

    /** 读回密文；云端没有记录、没身份或网络失败都返回 null。 */
    suspend fun load(): String? = lock.withLock {
        val reply = call(method = "GET") ?: return@withLock null
        if (reply.status !in 200..299) {
            lastError = errorOf(reply)
            lastFailureWasNetwork = false
            return@withLock null
        }
        lastError = null
        lastFailureWasNetwork = false
        runCatching {
            json.parseToJsonElement(reply.body)
                .jsonObject["payload"]
                ?.jsonPrimitive
                ?.contentOrNull
                ?.takeIf { it.isNotEmpty() }
        }.getOrNull()
    }

    suspend fun clear(): Boolean = lock.withLock {
        val reply = call(method = "DELETE") ?: return@withLock false
        if (reply.status in 200..299) {
            lastError = null
            lastFailureWasNetwork = false
            true
        } else {
            lastError = errorOf(reply)
            lastFailureWasNetwork = false
            false
        }
    }

    /** 客户端成功解开指定密文后，登记其解密令牌，供之后的设备令牌轮换重加密。 */
    suspend fun rememberToken(proof: String, expectedPayload: String): Boolean = lock.withLock {
        val body = buildJsonObject {
            put("remember_token", true)
            put("expected_payload", expectedPayload)
        }.toString()
        val reply = call(
            method = "POST",
            body = body,
            proofOverride = proof,
        ) ?: return@withLock false
        if (reply.status in 200..299) {
            lastError = null
            lastFailureWasNetwork = false
            true
        } else {
            lastError = errorOf(reply)
            lastFailureWasNetwork = false
            false
        }
    }

    /** 旧密文用轮换前的 token 加密时，让边缘用受保护的旧 token 重加密为当前 token。 */
    suspend fun rekey(): Boolean = lock.withLock {
        val reply = call(method = "POST", body = """{"rekey":true}""") ?: return@withLock false
        if (reply.status in 200..299) {
            lastError = null
            lastFailureWasNetwork = false
            true
        } else {
            lastError = errorOf(reply)
            lastFailureWasNetwork = false
            false
        }
    }

    private data class Reply(val status: Int, val body: String)

    private suspend fun call(
        method: String,
        body: String? = null,
        path: String = PATH,
        proofOverride: String? = null,
    ): Reply? {
        val http = client ?: return null
        val proof = proofOverride?.trim()?.takeIf { it.isNotEmpty() } ?: token()
        if (proof.isEmpty()) {
            lastError = "identity_required"
            lastFailureWasNetwork = false
            return null
        }
        return try {
            val reply = withTimeoutOrNull(TIMEOUT_MS) {
                val response = when (method) {
                    "GET" -> http.get(EDGE_API_BASE_URL + path) {
                        browserVaultHeaders(proof)
                    }
                    "POST" -> http.post(EDGE_API_BASE_URL + path) {
                        browserVaultHeaders(proof)
                        setBody(body.orEmpty())
                    }
                    "DELETE" -> http.delete(EDGE_API_BASE_URL + path) {
                        browserVaultHeaders(proof)
                    }
                    else -> return@withTimeoutOrNull null
                }
                Reply(response.status.value, response.bodyAsText())
            }
            if (reply == null) {
                lastFailureWasNetwork = true
                lastError = null
            } else {
                lastFailureWasNetwork = false
            }
            reply
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            lastFailureWasNetwork = true
            lastError = null
            null
        }
    }

    private fun HttpRequestBuilder.browserVaultHeaders(proof: String) {
        header(HttpHeaders.ContentType, ContentType.Application.Json.toString())
        header(HttpHeaders.Authorization, "Bearer $proof")
        header("X-Canta-Token", proof)
    }

    private fun errorOf(reply: Reply): String {
        val parsed = runCatching {
            val root = json.parseToJsonElement(reply.body).jsonObject
            root["error"]?.jsonPrimitive?.contentOrNull
                ?: root["message"]?.jsonPrimitive?.contentOrNull
        }.getOrNull()
        return parsed?.takeIf { it.isNotBlank() } ?: "HTTP ${reply.status}"
    }
}

/**
 * 用整份 app 依赖装好云备份通道。逻辑留在 composeApp 里，androidApp 只调这个函数。
 */
fun installBrowserVault(deps: CantaAppDependencies) {
    BrowserVaultCloud.install(
        deps.httpClient,
        identityToken = { DeviceIdentity.ensure(deps.settings) },
    )
}
