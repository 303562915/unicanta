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
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

@Serializable
data class UserEmailAccount(
    val userId: Long,
    val displayName: String = "",
)

@Serializable
data class UserEmailAccountSummary(
    val currentUserId: Long = 0L,
    val email: String = "",
    val recoveryConfigured: Boolean = false,
    val accounts: List<UserEmailAccount> = emptyList(),
)

data class UserEmailActionResult(
    val error: String = "",
    val status: Int = 0,
    val accounts: List<UserEmailAccount> = emptyList(),
) {
    val success: Boolean get() = error.isBlank()
    val needsAccountSelection: Boolean get() = error == "account_selection_required"
}

data class UserEmailLoginResult(
    val token: String = "",
    val userId: Long = 0L,
    val displayName: String = "",
    val error: String = "",
    val accounts: List<UserEmailAccount> = emptyList(),
) {
    val success: Boolean get() = token.isNotBlank() && userId > 0L && error.isBlank()
    val needsAccountSelection: Boolean get() = error == "account_selection_required"
}

/**
 * 个人资料里的邮箱账号；绑定、登录与找回走 `/api/v1/email-account`。
 *
 * 只有经过验证码验证的邮箱才作为登录凭据。旧通知邮箱不会被当成已验证账号。
 */
class UserEmailStore(
    private val client: HttpClient,
    private val baseUrl: String = EDGE_API_BASE_URL,
    private val identityToken: suspend () -> String = { "" },
    private val deviceKey: () -> String = { "" },
) {
    private val json = Json { ignoreUnknownKeys = true }
    /** 本次进程里最后一次成功读到的邮箱：页面重进 / 网络抖一下时别把已绑定显示成未绑定。 */
    private var cachedEmail: String? = null

    private suspend fun token(): String =
        runCatching { identityToken() }.getOrDefault("").trim()

    /** 读当前绑定的邮箱；没绑是空串，读不到（离线 / 未登录且没有缓存）返回 null。 */
    suspend fun email(): String? {
        val proof = token()
        if (proof.isBlank()) return cachedEmail
        val fetched = runCatching {
            withTimeoutOrNull(20_000L) {
                val response = client.get("${baseUrl.trimEnd('/')}/api/v1/profile-email") {
                    header(HttpHeaders.Authorization, "Bearer $proof")
                }
                if (!response.status.isSuccess()) return@withTimeoutOrNull null
                json.parseToJsonElement(response.bodyAsText()).jsonObject["loginEmail"]?.jsonPrimitive?.contentOrNull.orEmpty()
            }
        }.getOrNull()
        if (fetched != null) cachedEmail = fetched
        return fetched ?: cachedEmail
    }

    /** Read whether this account has an offline identity recovery code configured. */
    suspend fun recoveryConfigured(): Boolean? {
        val proof = token()
        if (proof.isBlank()) return null
        return runCatching {
            withTimeoutOrNull(20_000L) {
                val response = client.get("${baseUrl.trimEnd('/')}/api/v1/profile-email") {
                    header(HttpHeaders.Authorization, "Bearer $proof")
                }
                if (!response.status.isSuccess()) return@withTimeoutOrNull null
                json.parseToJsonElement(response.bodyAsText()).jsonObject["recoveryConfigured"]
                    ?.jsonPrimitive?.booleanOrNull
            }
        }.getOrNull()
    }

    suspend fun requestCode(email: String, purpose: String): UserEmailActionResult {
        val proof = if (purpose == "bind") token() else ""
        if (purpose !in setOf("bind", "recovery", "login")) return UserEmailActionResult("invalid_action")
        if (purpose == "bind" && proof.isBlank()) return UserEmailActionResult("unauthorized")
        val body = buildJsonObject {
            put("action", "request_code")
            put("email", email.trim())
            put("purpose", purpose)
        }
        val (payload, error, status) = accountRequest(body, proof)
        return UserEmailActionResult(
            error = error.ifBlank { if (payload?.get("ok")?.jsonPrimitive?.contentOrNull == "true") "" else "service_unavailable" },
            status = status,
        )
    }

    suspend fun bind(email: String, code: String, password: String): UserEmailActionResult {
        val proof = token()
        if (proof.isBlank()) return UserEmailActionResult("unauthorized")
        val body = buildJsonObject {
            put("action", "bind")
            put("email", email.trim())
            put("code", code.trim())
            put("password", password)
        }
        val (payload, error, status) = accountRequest(body, proof)
        val result = UserEmailActionResult(
            error = error.ifBlank { if (payload?.get("ok")?.jsonPrimitive?.contentOrNull == "true") "" else "service_unavailable" },
            status = status,
        )
        if (result.success) cachedEmail = email.trim().lowercase()
        return result
    }

    suspend fun recover(email: String, code: String, password: String, userId: Long = 0L): UserEmailActionResult {
        val body = buildJsonObject {
            put("action", "recover")
            put("email", email.trim())
            put("code", code.trim())
            put("password", password)
            if (userId > 0L) put("userId", userId)
        }
        val (payload, error, status) = accountRequest(body)
        val accounts = parseAccounts(payload)
        return UserEmailActionResult(
            error = error.ifBlank { if (payload?.get("ok")?.jsonPrimitive?.contentOrNull == "true") "" else "service_unavailable" },
            status = status,
            accounts = accounts,
        )
    }

    suspend fun accounts(email: String): List<UserEmailAccount>? {
        val body = buildJsonObject {
            put("action", "accounts")
            put("email", email.trim())
        }
        val (payload, error, _) = accountRequest(body)
        if (error.isNotBlank()) return null
        return parseAccounts(payload)
    }

    /** Linked accounts are only listed after proving the signed-in session owns this email. */
    suspend fun linkedAccounts(email: String): List<UserEmailAccount>? {
        val proof = token()
        if (proof.isBlank()) return null
        val body = buildJsonObject {
            put("action", "linked_accounts")
            put("email", email.trim())
        }
        val (payload, error, _) = accountRequest(body, proof)
        if (error.isNotBlank()) return null
        return parseAccounts(payload)
    }

    /** One request for the current email, recovery flag and all accounts linked to it. */
    suspend fun accountSummary(): UserEmailAccountSummary? {
        val proof = token()
        if (proof.isBlank()) return null
        val body = buildJsonObject {
            put("action", "linked_accounts")
            val key = runCatching { deviceKey() }.getOrDefault("").trim()
            if (key.isNotBlank()) put("deviceKey", key)
        }
        val (payload, error, _) = accountRequest(body, proof)
        if (error.isNotBlank()) return null
        val email = payload?.get("email")?.jsonPrimitive?.contentOrNull.orEmpty()
        cachedEmail = email
        return UserEmailAccountSummary(
            currentUserId = payload?.get("currentUserId")?.jsonPrimitive?.contentOrNull?.toLongOrNull() ?: 0L,
            email = email,
            recoveryConfigured = payload?.get("recoveryConfigured")?.jsonPrimitive?.booleanOrNull == true,
            accounts = parseAccounts(payload),
        )
    }

    suspend fun login(email: String, password: String, deviceKey: String, userId: Long = 0L): UserEmailLoginResult {
        val deviceToken = token()
        if (deviceToken.isBlank()) return UserEmailLoginResult(error = "identity_unavailable")
        val body = buildJsonObject {
            put("action", "login")
            put("email", email.trim())
            put("password", password)
            put("token", deviceToken)
            put("deviceKey", deviceKey.trim())
            if (userId > 0L) put("userId", userId)
        }
        val (payload, error, _) = accountRequest(body)
        val accounts = parseAccounts(payload)
        if (error.isNotBlank()) return UserEmailLoginResult(error = error, accounts = accounts)
        val userIdValue = payload?.get("userId")?.jsonPrimitive?.contentOrNull?.toLongOrNull() ?: 0L
        if (userIdValue <= 0L) return UserEmailLoginResult(error = "service_unavailable")
        return UserEmailLoginResult(
            token = deviceToken,
            userId = userIdValue,
            displayName = payload?.get("displayName")?.jsonPrimitive?.contentOrNull.orEmpty(),
        )
    }

    suspend fun loginWithCode(email: String, code: String, deviceKey: String, userId: Long = 0L): UserEmailLoginResult {
        val deviceToken = token()
        if (deviceToken.isBlank()) return UserEmailLoginResult(error = "identity_unavailable")
        val body = buildJsonObject {
            put("action", "login_code")
            put("email", email.trim())
            put("code", code.trim())
            put("token", deviceToken)
            put("deviceKey", deviceKey.trim())
            if (userId > 0L) put("userId", userId)
        }
        val (payload, error, _) = accountRequest(body)
        val accounts = parseAccounts(payload)
        if (error.isNotBlank()) return UserEmailLoginResult(error = error, accounts = accounts)
        val userIdValue = payload?.get("userId")?.jsonPrimitive?.contentOrNull?.toLongOrNull() ?: 0L
        if (userIdValue <= 0L) return UserEmailLoginResult(error = "service_unavailable")
        return UserEmailLoginResult(
            token = deviceToken,
            userId = userIdValue,
            displayName = payload?.get("displayName")?.jsonPrimitive?.contentOrNull.orEmpty(),
        )
    }

    /** Switch to an account already linked to the verified email on this signed-in session. */
    suspend fun switchAccount(email: String, userId: Long, deviceKey: String): UserEmailLoginResult {
        val proof = token()
        if (proof.isBlank()) return UserEmailLoginResult(error = "identity_unavailable")
        val body = buildJsonObject {
            put("action", "switch")
            put("email", email.trim())
            put("userId", userId)
            put("deviceKey", deviceKey.trim())
        }
        val (payload, error, _) = accountRequest(body, proof)
        if (error.isNotBlank()) return UserEmailLoginResult(error = error)
        val switchedUserId = payload?.get("userId")?.jsonPrimitive?.contentOrNull?.toLongOrNull() ?: 0L
        if (switchedUserId <= 0L) return UserEmailLoginResult(error = "service_unavailable")
        return UserEmailLoginResult(
            token = proof,
            userId = switchedUserId,
            displayName = payload?.get("displayName")?.jsonPrimitive?.contentOrNull.orEmpty(),
        )
    }

    private fun parseAccounts(payload: kotlinx.serialization.json.JsonObject?): List<UserEmailAccount> =
        payload?.get("accounts")?.jsonArray?.mapNotNull { element ->
            val row = element.jsonObject
            val id = row["userId"]?.jsonPrimitive?.contentOrNull?.toLongOrNull() ?: 0L
            if (id <= 0L) null else UserEmailAccount(
                userId = id,
                displayName = row["displayName"]?.jsonPrimitive?.contentOrNull.orEmpty(),
            )
        }.orEmpty()

    private suspend fun accountRequest(
        body: kotlinx.serialization.json.JsonObject,
        proof: String = "",
    ): Triple<kotlinx.serialization.json.JsonObject?, String, Int> {
        val result = runCatching {
            withTimeoutOrNull(20_000L) {
                val response = client.post("${baseUrl.trimEnd('/')}/api/v1/email-account") {
                    if (proof.isNotBlank()) header(HttpHeaders.Authorization, "Bearer $proof")
                    header(HttpHeaders.ContentType, ContentType.Application.Json.toString())
                    setBody(body.toString())
                }
                val payload = runCatching {
                    json.parseToJsonElement(response.bodyAsText()).jsonObject
                }.getOrNull()
                val status = response.status.value
                if (response.status.isSuccess()) {
                    Triple(payload, "", status)
                } else {
                    Triple(
                        payload,
                        payload?.get("error")?.jsonPrimitive?.contentOrNull
                            ?: when (status) {
                                401 -> "unauthorized"
                                409 -> "conflict"
                                429 -> "rate_limited"
                                503 -> "service_unavailable"
                                else -> "request_failed"
                            },
                        status,
                    )
                }
            }
        }.getOrNull()
        return result ?: Triple(null, "network_error", 0)
    }

}
