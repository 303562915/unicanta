package io.github.samolego.canta.data.community

import io.github.samolego.canta.core.CantaAppDependencies
import io.github.samolego.canta.util.DeviceIdentity
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

/**
 * 应用内浏览器账号密码的云备份通道。
 *
 * 上传的 `payload` 已在客户端用身份 token 派生的密钥做过 AES-GCM 加密，这里只负责发/收
 * 那段密文；后端按身份（`private.identity_of(token)`）存一行。`CantaApp` 启动时把共用的
 * RPC 装进来，Android 的浏览器 Activity 直接用。
 */
object BrowserVaultCloud {
    private const val MAX_PAYLOAD_CHARS = 200_000
    private val lock = Mutex()
    private val json = Json { ignoreUnknownKeys = true }

    @Volatile
    private var rpc: CommunityRpc? = null

    fun install(rpc: CommunityRpc) {
        this.rpc = rpc
    }

    /** 当前身份 token；没装 RPC 或还没身份时返回空串。 */
    suspend fun token(): String = rpc?.token().orEmpty()

    val lastError: String? get() = rpc?.lastError
    val lastFailureWasNetwork: Boolean get() = rpc?.lastFailureWasNetwork == true

    suspend fun save(payload: String): Boolean = lock.withLock {
        val client = rpc ?: return@withLock false
        if (payload.isEmpty() || payload.length > MAX_PAYLOAD_CHARS) return@withLock false
        val token = client.token()
        if (token.isEmpty()) return@withLock false
        val body = buildJsonObject {
            put("p_payload", payload)
            put("p_token", token)
        }.toString()
        val answer = client.post("browser_vault_save", body) ?: return@withLock false
        runCatching {
            json.parseToJsonElement(answer).jsonObject["ok"]?.jsonPrimitive?.booleanOrNull == true
        }.getOrDefault(false)
    }

    /** 读回密文；云端没有记录、没身份或网络失败都返回 null。 */
    suspend fun load(): String? = lock.withLock {
        val client = rpc ?: return@withLock null
        val token = client.token()
        if (token.isEmpty()) return@withLock null
        val body = buildJsonObject { put("p_token", token) }.toString()
        val answer = client.post("browser_vault_load", body) ?: return@withLock null
        runCatching {
            json.parseToJsonElement(answer).jsonObject["payload"]?.jsonPrimitive?.contentOrNull
                ?.takeIf { it.isNotEmpty() }
        }.getOrNull()
    }

    suspend fun clear(): Boolean = lock.withLock {
        val client = rpc ?: return@withLock false
        val token = client.token()
        if (token.isEmpty()) return@withLock false
        val body = buildJsonObject { put("p_token", token) }.toString()
        val answer = client.post("browser_vault_clear", body) ?: return@withLock false
        runCatching {
            json.parseToJsonElement(answer).jsonObject["ok"]?.jsonPrimitive?.booleanOrNull == true
        }.getOrDefault(false)
    }
}

/**
 * 用整份 app 依赖装好云备份通道。逻辑留在 composeApp 里，androidApp 只调这个函数，
 * 编译期不用碰 Ktor 的 HttpClient 类型。
 */
fun installBrowserVault(deps: CantaAppDependencies) {
    BrowserVaultCloud.install(
        CommunityRpc(
            deps.httpClient,
            identityToken = { DeviceIdentity.ensure(deps.settings) },
        ),
    )
}
