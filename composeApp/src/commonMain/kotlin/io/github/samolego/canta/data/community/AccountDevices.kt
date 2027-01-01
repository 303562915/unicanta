package io.github.samolego.canta.data.community

import io.ktor.client.HttpClient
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
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

/** A device that has signed in to the current Canta account. */
@Serializable
data class AccountDevice(
    val id: String,
    val name: String,
    val model: String = "",
    val rom: String = "",
    val lastSeenAt: String = "",
    val current: Boolean = false,
)

sealed interface AccountDevicesResult {
    data class Success(val devices: List<AccountDevice>) : AccountDevicesResult
    data object Failed : AccountDevicesResult
}

/** Account device sessions are keyed by this install's token and device key on the edge. */
class AccountDevices(
    private val client: HttpClient,
    private val identityToken: suspend () -> String,
    private val deviceKey: () -> String,
    private val baseUrl: String = EDGE_API_BASE_URL,
) {
    private val json = Json { ignoreUnknownKeys = true }

    suspend fun list(): AccountDevicesResult {
        val response = request(
            buildJsonObject {
                put("action", "list")
                put("deviceKey", deviceKey().trim())
            },
        ) ?: return AccountDevicesResult.Failed
        if (!response.status.isSuccess()) return AccountDevicesResult.Failed
        return runCatching {
            val rows = json.parseToJsonElement(response.bodyAsText()).jsonObject["devices"]?.jsonArray.orEmpty()
            AccountDevicesResult.Success(rows.mapNotNull { element ->
                val row = element.jsonObject
                val id = row["id"]?.jsonPrimitive?.contentOrNull.orEmpty()
                if (id.isBlank()) null else AccountDevice(
                    id = id,
                    name = row["name"]?.jsonPrimitive?.contentOrNull.orEmpty().ifBlank { "Canta 设备" },
                    model = row["model"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                    rom = row["rom"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                    lastSeenAt = row["lastSeenAt"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                    current = row["current"]?.jsonPrimitive?.contentOrNull == "true",
                )
            })
        }.getOrElse { AccountDevicesResult.Failed }
    }

    suspend fun revoke(deviceId: String): Boolean {
        val response = request(
            buildJsonObject {
                put("action", "revoke")
                put("deviceId", deviceId)
                put("deviceKey", deviceKey().trim())
            },
        ) ?: return false
        return response.status.isSuccess()
    }

    private suspend fun request(body: kotlinx.serialization.json.JsonObject) = runCatching {
        withTimeoutOrNull(20_000L) {
            val token = identityToken().trim()
            if (token.isBlank()) return@withTimeoutOrNull null
            client.post("${baseUrl.trimEnd('/')}/api/v1/account-devices") {
                header(HttpHeaders.Authorization, "Bearer $token")
                header(HttpHeaders.ContentType, ContentType.Application.Json.toString())
                setBody(body.toString())
            }
        }
    }.getOrNull()
}
