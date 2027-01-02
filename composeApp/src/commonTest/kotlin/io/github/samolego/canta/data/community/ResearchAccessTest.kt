package io.github.samolego.canta.data.community

import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.content.TextContent
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class ResearchAccessTest {
    private val apps = listOf(ResearchApp("com.example.reader", "阅读器"))

    @Test
    fun statusCheckUsesOnlyIdentityAndRecognizesEachServerState() = runBlocking {
        var status = ""
        val client = HttpClient(MockEngine { request ->
            assertEquals(HttpMethod.Post, request.method)
            assertEquals("/api/v1/research-access", request.url.encodedPath)
            assertEquals("Bearer account", request.headers[HttpHeaders.Authorization])
            assertEquals("{}", (request.body as TextContent).text)
            respond("""{"status":"$status"}""")
        })
        val access = ResearchAccess(client)
        for (expected in ResearchStatus.entries) {
            status = expected.name.lowercase()
            assertEquals(expected, access.fetchResearchStatus("account"))
        }
        client.close()
    }

    @Test
    fun applicationSendsOnlyConsentAndThePreviewedFields() = runBlocking {
        var requests = 0
        val client = HttpClient(MockEngine { request ->
            requests++
            assertEquals(HttpMethod.Post, request.method)
            assertEquals("/api/v1/research-access/apply", request.url.encodedPath)
            assertEquals("Bearer account", request.headers[HttpHeaders.Authorization])
            val payload = (request.body as TextContent).text
            assertEquals(
                Json.parseToJsonElement("""{"consent":true,"apps":[{"packageName":"com.example.reader","name":"阅读器"}]}"""),
                Json.parseToJsonElement(payload),
            )
            respond("""{"status":"pending"}""")
        })
        val access = ResearchAccess(client)
        assertNull(access.fetchResearchStatus(""))
        assertNull(access.submitResearchApplication(" ", apps))
        assertNull(access.submitResearchApplication("account", emptyList()))
        assertEquals(ResearchStatus.PENDING, access.submitResearchApplication("account", apps))
        assertEquals(1, requests)
        client.close()
    }

    @Test
    fun unknownMalformedAndFailedResponsesGrantNoAccess() = runBlocking {
        val client = HttpClient(MockEngine { request ->
            when (request.headers[HttpHeaders.Authorization]) {
                "Bearer unknown" -> respond("""{"status":"unknown"}""")
                "Bearer malformed" -> respond("not JSON")
                else -> respond("""{"status":"approved"}""", HttpStatusCode.Forbidden)
            }
        })
        val access = ResearchAccess(client)
        assertNull(access.fetchResearchStatus("unknown"))
        assertNull(access.fetchResearchStatus("malformed"))
        assertNull(access.submitResearchApplication("blocked", apps))
        client.close()
    }

    @Test
    fun explicitCredentialRefusalsAreDifferentFromAnUnavailableStatus() = runBlocking {
        var responseStatus = HttpStatusCode.OK
        var responseBody = """{"status":"approved"}"""
        var calls = 0
        var transportFailed = false
        val client = HttpClient(MockEngine {
            calls++
            if (transportFailed) throw IllegalStateException("offline")
            respond(responseBody, responseStatus)
        })
        try {
            val access = ResearchAccess(client)
            assertEquals(ResearchStatusResult(denied = true), access.fetchResearchStatusResult(" "))
            assertEquals(0, calls)
            for (status in listOf(HttpStatusCode.Unauthorized, HttpStatusCode.Forbidden)) {
                responseStatus = status
                assertEquals(ResearchStatusResult(denied = true), access.fetchResearchStatusResult("account"))
                assertNull(access.fetchResearchStatus("account"))
            }
            for (status in listOf(HttpStatusCode.TooManyRequests, HttpStatusCode.InternalServerError, HttpStatusCode.ServiceUnavailable)) {
                responseStatus = status
                assertEquals(ResearchStatusResult(), access.fetchResearchStatusResult("account"))
            }
            responseStatus = HttpStatusCode.OK
            for (body in listOf("not JSON", "{}", """{"status":"unknown"}""")) {
                responseBody = body
                assertEquals(ResearchStatusResult(), access.fetchResearchStatusResult("account"))
            }
            transportFailed = true
            assertEquals(ResearchStatusResult(), access.fetchResearchStatusResult("account"))
            transportFailed = false
            responseBody = """{"status":"approved"}"""
            assertEquals(ResearchStatusResult(ResearchStatus.APPROVED), access.fetchResearchStatusResult("account"))
        } finally {
            client.close()
        }
    }

    @Test
    fun invitationUsesAccountIdentityAndTheServerRewardAndProgress() = runBlocking {
        var response = """{"code":"AbC_9-x","invite_count":7,"reward_points":83,"ambassador_threshold":11,"redeemed":false,"can_invite":true}"""
        var calls = 0
        val client = HttpClient(MockEngine { request ->
            calls++
            assertEquals(HttpMethod.Post, request.method)
            assertEquals("/api/v1/research-access/invite", request.url.encodedPath)
            assertEquals("Bearer account", request.headers[HttpHeaders.Authorization])
            assertEquals("{}", (request.body as TextContent).text)
            respond(response)
        })
        try {
            val access = ResearchAccess(client)
            assertNull(access.fetchResearchInvitation(" "))
            assertEquals(0, calls)
            assertEquals(ResearchInvitation("AbC_9-x", 7, 83, 11, false, true), access.fetchResearchInvitation("account"))
            response = """{"code":null,"invite_count":0,"reward_points":83,"ambassador_threshold":11,"redeemed":true,"can_invite":false}"""
            assertEquals(ResearchInvitation(null, 0, 83, 11, true, false), access.fetchResearchInvitation("account"))
        } finally {
            client.close()
        }
    }

    @Test
    fun malformedInvitationDataIsNeverAnEligiblePersonalCode() = runBlocking {
        val valid = """{"code":"AbC_9-x","invite_count":2,"reward_points":83,"ambassador_threshold":11,"redeemed":false,"can_invite":true}"""
        var response = valid
        val client = HttpClient(MockEngine { respond(response) })
        try {
            val access = ResearchAccess(client)
            for (body in listOf(
                "not JSON",
                "{}",
                valid.replace("\"invite_count\":2", "\"invite_count\":-1"),
                valid.replace("\"reward_points\":83", "\"reward_points\":0"),
                valid.replace("\"ambassador_threshold\":11", "\"ambassador_threshold\":0"),
                valid.replace("\"AbC_9-x\"", "null"),
                valid.replace("AbC_9-x", "not a code"),
                valid.replace("AbC_9-x", "a".repeat(65)),
            )) {
                response = body
                assertNull(access.fetchResearchInvitation("account"), body)
            }
        } finally {
            client.close()
        }
    }

    @Test
    fun redemptionTrimsOuterWhitespaceAndPreservesTheCodeCase() = runBlocking {
        val sentCodes = mutableListOf<String>()
        var expectedCode = ""
        val client = HttpClient(MockEngine { request ->
            assertEquals(HttpMethod.Post, request.method)
            assertEquals("/api/v1/research-access/redeem", request.url.encodedPath)
            assertEquals("Bearer account", request.headers[HttpHeaders.Authorization])
            val payload = (request.body as TextContent).text
            assertEquals(Json.parseToJsonElement("""{"code":"$expectedCode"}"""), Json.parseToJsonElement(payload))
            sentCodes += expectedCode
            respond("""{"status":"approved"}""")
        })
        try {
            val access = ResearchAccess(client)
            for (code in listOf("AbC_9-x", "aBc_9-X", "A", "aB_9-x" + "Z".repeat(58))) {
                expectedCode = code
                assertEquals(ResearchStatus.APPROVED, access.redeemResearchInvitation("account", " \t$code\n "))
            }
            assertEquals(listOf("AbC_9-x", "aBc_9-X", "A", "aB_9-x" + "Z".repeat(58)), sentCodes)
        } finally {
            client.close()
        }
    }

    @Test
    fun invalidCodesAndMissingIdentityNeverSendARedemption() = runBlocking {
        var calls = 0
        val client = HttpClient(MockEngine { calls++; respond("""{"status":"approved"}""") })
        try {
            val access = ResearchAccess(client)
            assertNull(access.redeemResearchInvitation(" \t", "valid"))
            for (code in listOf("", " \t \n", "a b", "a\nb", "a/b", "a?b", "a#b", "邀请码", "a".repeat(65))) {
                assertNull(access.redeemResearchInvitation("account", code), code)
            }
            assertEquals(0, calls)
        } finally {
            client.close()
        }
    }

    @Test
    fun redemptionSucceedsOnlyForAnApprovedSuccessResponse() = runBlocking {
        var response = ""
        var responseStatus = HttpStatusCode.OK
        val client = HttpClient(MockEngine { respond(response, responseStatus) })
        try {
            val access = ResearchAccess(client)
            for (status in ResearchStatus.entries) {
                response = """{"status":"${status.name.lowercase()}"}"""
                assertEquals(status.takeIf { it == ResearchStatus.APPROVED }, access.redeemResearchInvitation("account", "AbC_9-x"))
            }
            for (body in listOf("not JSON", "{}", """{"status":"unknown"}""")) {
                response = body
                assertNull(access.redeemResearchInvitation("account", "AbC_9-x"))
            }
            response = """{"status":"approved"}"""
            for (status in listOf(HttpStatusCode.Unauthorized, HttpStatusCode.Forbidden, HttpStatusCode.Conflict, HttpStatusCode.ServiceUnavailable)) {
                responseStatus = status
                assertNull(access.redeemResearchInvitation("account", "AbC_9-x"))
            }
        } finally {
            client.close()
        }
    }

    @Test
    fun entryConfigurationIsAnonymousAndAcceptsOnlyJsonBooleans() = runBlocking {
        var response = ""
        val client = HttpClient(MockEngine { request ->
            assertEquals(HttpMethod.Get, request.method)
            assertEquals("/api/v1/research-access/config", request.url.encodedPath)
            assertNull(request.headers[HttpHeaders.Authorization])
            respond(response)
        })
        try {
            val access = ResearchAccess(client)
            response = """{"restricted":true,"updated_at":"2027-01-02T12:00:00Z"}"""
            assertEquals(true, access.fetchEntryRestricted())
            response = """{"restricted":false}"""
            assertEquals(false, access.fetchEntryRestricted())
            for (body in listOf(
                "not JSON", "{}", "[]", "null",
                """{"restricted":"true"}""",
                """{"restricted":"false"}""",
                """{"restricted":1}""",
                """{"restricted":null}""",
                """{"restricted":[]}""",
            )) {
                response = body
                assertNull(access.fetchEntryRestricted(), body)
            }
        } finally {
            client.close()
        }
    }

    @Test
    fun verifiedEmailRequiresBothVerifiedAccountFieldsAndNeverTheLegacyEmail() = runBlocking {
        var response = ""
        var calls = 0
        val client = HttpClient(MockEngine { request ->
            calls++
            assertEquals(HttpMethod.Get, request.method)
            assertEquals("/api/v1/profile-email", request.url.encodedPath)
            assertEquals("Bearer account", request.headers[HttpHeaders.Authorization])
            respond(response)
        })
        try {
            val access = ResearchAccess(client)
            assertNull(access.fetchVerifiedEmail(" "))
            assertEquals(0, calls)
            response = """{"loginEnabled":true,"loginEmail":"verified@example.test","email":"legacy@example.test"}"""
            assertEquals(true, access.fetchVerifiedEmail("account"))
            for (body in listOf(
                """{"loginEnabled":false,"loginEmail":"verified@example.test","email":"legacy@example.test"}""",
                """{"loginEnabled":true,"loginEmail":"","email":"legacy@example.test"}""",
                """{"loginEnabled":true,"loginEmail":"   "}""",
            )) {
                response = body
                assertEquals(false, access.fetchVerifiedEmail("account"), body)
            }
            for (body in listOf(
                "not JSON", "{}", "[]",
                """{"email":"legacy@example.test"}""",
                """{"loginEnabled":true,"email":"legacy@example.test"}""",
                """{"loginEnabled":"true","loginEmail":"verified@example.test"}""",
                """{"loginEnabled":1,"loginEmail":"verified@example.test"}""",
                """{"loginEnabled":null,"loginEmail":"verified@example.test"}""",
                """{"loginEnabled":true,"loginEmail":null}""",
                """{"loginEnabled":true,"loginEmail":123}""",
                """{"loginEnabled":true,"loginEmail":true}""",
                """{"loginEnabled":true,"loginEmail":{}}""",
            )) {
                response = body
                assertNull(access.fetchVerifiedEmail("account"), body)
            }
        } finally {
            client.close()
        }
    }

    @Test
    fun unavailableConfigurationAndEmailRemainUnknown() = runBlocking {
        var responseStatus = HttpStatusCode.ServiceUnavailable
        var transportFailed = false
        val client = HttpClient(MockEngine { request ->
            if (transportFailed) throw IllegalStateException("offline")
            val body = if (request.url.encodedPath.endsWith("/config")) {
                """{"restricted":false}"""
            } else {
                """{"loginEnabled":true,"loginEmail":"verified@example.test"}"""
            }
            respond(body, responseStatus)
        })
        try {
            val access = ResearchAccess(client)
            for (status in listOf(HttpStatusCode.Unauthorized, HttpStatusCode.Forbidden, HttpStatusCode.ServiceUnavailable)) {
                responseStatus = status
                assertNull(access.fetchEntryRestricted())
                assertNull(access.fetchVerifiedEmail("account"))
            }
            transportFailed = true
            assertNull(access.fetchEntryRestricted())
            assertNull(access.fetchVerifiedEmail("account"))
        } finally {
            client.close()
        }
    }
}
