package io.github.samolego.canta.data.community

import io.ktor.client.HttpClient
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlin.random.Random

/** Anonymous one-time answer about where the user heard about UniCanta; no identity token is sent. */
class DiscoverySurveyStore(private val client: HttpClient) {
    private val edgeWrite by lazy { EdgeWrite(client, EDGE_API_BASE_URL) }

    /** Writes only the source, optional link, and an opaque retry key to Cloudflare D1. */
    suspend fun submit(source: String, link: String, submissionId: String): Boolean {
        if (source !in SOURCES || submissionId.length != 32 || submissionId.any { it !in HEX }) return false
        val normalizedLink = link.trim().takeIf { source == "douyin" || source == "other" }.orEmpty()
        val body = buildJsonObject {
            put("id", submissionId)
            put("source", source)
            put("link", normalizedLink)
        }.toString()
        return edgeWrite.postJson(PATH, body) != null
    }

    companion object {
        private const val PATH = "/api/v1/discovery-survey"
        private const val HEX = "0123456789abcdef"
        private val SOURCES = setOf("douyin", "coolapk", "friend", "other", "skipped")

        /** Stable opaque request key used only to make offline retries idempotent. */
        fun newSubmissionId(): String = buildString(32) {
            repeat(32) { append(HEX[Random.nextInt(HEX.length)]) }
        }
    }
}
