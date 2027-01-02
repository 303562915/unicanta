package io.github.samolego.canta.ui

import io.github.samolego.canta.data.community.ResearchAccess
import io.github.samolego.canta.data.community.ResearchApp
import io.github.samolego.canta.data.community.ResearchStatus
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpStatusCode
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ResearchAccessStateTest {
    @Test
    fun unavailableStatusPreservesConfirmedApprovalAndPendingApplication() = runBlocking {
        for (initial in listOf(ResearchStatus.APPROVED, ResearchStatus.PENDING)) {
            val server = ResearchServer()
            try {
                val saved = mutableListOf<ResearchStatus>()
                val state = ResearchAccessState(
                    ResearchAccess(server.client), "account",
                    initialRestricted = true, initialStatus = initial, saveStatus = { saved += it },
                )
                for ((body, responseStatus) in listOf(
                    """{"status":"approved"}""" to HttpStatusCode.ServiceUnavailable,
                    "not JSON" to HttpStatusCode.OK,
                    """{"status":"unknown"}""" to HttpStatusCode.OK,
                )) {
                    server.answer(STATUS_PATH, body, responseStatus)
                    state.refresh()
                    assertEquals(initial, state.status)
                    assertEquals(initial == ResearchStatus.APPROVED, state.hasAccess)
                    assertTrue(state.loadFailed)
                    assertFalse(state.accessDenied)
                    assertTrue(saved.isEmpty())
                }
                server.offline += STATUS_PATH
                state.refresh()
                assertEquals(initial, state.status)
                assertTrue(state.loadFailed)
                assertTrue(saved.isEmpty())
                server.offline.clear()
                server.answer(STATUS_PATH, """{"status":"locked"}""")
                state.refresh()
                assertEquals(ResearchStatus.LOCKED, state.status)
                assertFalse(state.hasAccess)
                assertFalse(state.loadFailed)
                assertEquals(listOf(ResearchStatus.LOCKED), saved)
            } finally {
                server.client.close()
            }
        }
    }

    @Test
    fun credentialRefusalClearsApprovalAndInvitationEvenWhenTheEntryIsOpen() = runBlocking {
        for (refusal in listOf(HttpStatusCode.Unauthorized, HttpStatusCode.Forbidden)) {
            val server = ResearchServer()
            try {
                val saved = mutableListOf<ResearchStatus>()
                val state = ResearchAccessState(
                    ResearchAccess(server.client), "account",
                    initialRestricted = false, initialStatus = ResearchStatus.APPROVED, saveStatus = { saved += it },
                )
                state.refreshInvitation()
                assertNotNull(state.invitation)
                server.answer(STATUS_PATH, """{"status":"approved"}""", refusal)
                state.refresh()
                assertEquals(ResearchStatus.LOCKED, state.status)
                assertTrue(state.accessDenied)
                assertFalse(state.hasAccess)
                assertFalse(state.loadFailed)
                assertNull(state.invitation)
                assertEquals(listOf(ResearchStatus.LOCKED), saved)

                server.answer(CONFIG_PATH, """{"restricted":false}""")
                state.refreshConfig()
                assertFalse(state.hasAccess)
                server.answer(STATUS_PATH, """{"status":"approved"}""", HttpStatusCode.ServiceUnavailable)
                state.refresh()
                assertTrue(state.accessDenied)
                assertTrue(state.loadFailed)
                assertFalse(state.hasAccess)
                assertEquals(listOf(ResearchStatus.LOCKED), saved)

                server.answer(STATUS_PATH, """{"status":"approved"}""")
                state.refresh()
                assertEquals(ResearchStatus.APPROVED, state.status)
                assertFalse(state.accessDenied)
                assertFalse(state.loadFailed)
                assertTrue(state.hasAccess)
                assertEquals(listOf(ResearchStatus.LOCKED, ResearchStatus.APPROVED), saved)
            } finally {
                server.client.close()
            }
        }
    }

    @Test
    fun missingIdentityRevokesCachedApprovalWithoutSendingARequest() = runBlocking {
        val server = ResearchServer()
        try {
            val saved = mutableListOf<ResearchStatus>()
            val state = ResearchAccessState(
                ResearchAccess(server.client), " \t", initialRestricted = false,
                initialStatus = ResearchStatus.APPROVED, saveStatus = { saved += it },
            )
            state.refresh()
            assertTrue(state.accessDenied)
            assertFalse(state.hasAccess)
            assertEquals(ResearchStatus.LOCKED, state.status)
            assertEquals(listOf(ResearchStatus.LOCKED), saved)
            assertTrue(server.calls.isEmpty())
        } finally {
            server.client.close()
        }
    }

    @Test
    fun temporarilyOpeningTheEntryDoesNotGrantInvitationEligibility() = runBlocking {
        val server = ResearchServer()
        try {
            val savedConfig = mutableListOf<Boolean>()
            val savedStatus = mutableListOf<ResearchStatus>()
            val state = ResearchAccessState(
                ResearchAccess(server.client), "account", initialRestricted = true, initialStatus = ResearchStatus.LOCKED,
                saveRestricted = { savedConfig += it }, saveStatus = { savedStatus += it },
            )
            assertFalse(state.hasAccess)
            server.answer(CONFIG_PATH, """{"restricted":false}""")
            state.refreshConfig()
            assertTrue(state.hasAccess)
            assertEquals(ResearchStatus.LOCKED, state.status)
            assertTrue(savedStatus.isEmpty())
            server.answer(INVITATION_PATH, """{"code":null,"invite_count":0,"reward_points":83,"ambassador_threshold":11,"redeemed":false,"can_invite":false}""")
            state.refreshInvitation()
            val invitation = assertNotNull(state.invitation)
            assertFalse(invitation.canInvite)
            assertNull(invitation.code)

            server.answer(CONFIG_PATH, """{"restricted":true}""")
            state.refreshConfig()
            assertFalse(state.hasAccess)
            assertEquals(listOf(false, true), savedConfig)
            server.answer(STATUS_PATH, """{"status":"approved"}""")
            state.refresh()
            assertTrue(state.restricted)
            assertTrue(state.hasAccess)
            assertEquals(listOf(ResearchStatus.APPROVED), savedStatus)
        } finally {
            server.client.close()
        }
    }

    @Test
    fun invalidOrUnavailableConfigurationKeepsTheLastConfirmedSetting() = runBlocking {
        for (initial in listOf(false, true)) {
            val server = ResearchServer()
            try {
                val saved = mutableListOf<Boolean>()
                val state = ResearchAccessState(
                    ResearchAccess(server.client), "account", initialRestricted = initial, saveRestricted = { saved += it },
                )
                for ((body, responseStatus) in listOf(
                    "{}" to HttpStatusCode.OK,
                    """{"restricted":"false"}""" to HttpStatusCode.OK,
                    """{"restricted":false}""" to HttpStatusCode.ServiceUnavailable,
                )) {
                    server.answer(CONFIG_PATH, body, responseStatus)
                    state.refreshConfig()
                    assertEquals(initial, state.restricted)
                    assertTrue(saved.isEmpty())
                }
                server.offline += CONFIG_PATH
                state.refreshConfig()
                assertEquals(initial, state.restricted)
                assertTrue(saved.isEmpty())
                server.offline.clear()
                server.answer(CONFIG_PATH, """{"restricted":${!initial}}""")
                state.refreshConfig()
                assertEquals(!initial, state.restricted)
                assertEquals(listOf(!initial), saved)
            } finally {
                server.client.close()
            }
        }
    }

    @Test
    fun emailFailureStaysUnknownAndCanBeRetriedWithoutSubmittingAnApplication() = runBlocking {
        val server = ResearchServer()
        try {
            val state = ResearchAccessState(ResearchAccess(server.client), "account", initialRestricted = true)
            server.answer(EMAIL_PATH, """{"loginEnabled":true,"loginEmail":"verified@example.test"}""", HttpStatusCode.ServiceUnavailable)
            state.refreshEmail()
            assertNull(state.emailBound)
            assertTrue(state.emailLoadFailed)
            state.retry()
            assertEquals(1, state.retryCount)
            server.answer(EMAIL_PATH, """{"loginEnabled":true,"loginEmail":"verified@example.test"}""")
            state.refreshEmail()
            assertEquals(true, state.emailBound)
            assertFalse(state.emailLoadFailed)
            server.answer(EMAIL_PATH, """{"loginEnabled":false,"loginEmail":"verified@example.test"}""")
            state.refreshEmail()
            assertEquals(false, state.emailBound)
            assertFalse(state.emailLoadFailed)
            assertEquals(listOf(EMAIL_PATH, EMAIL_PATH, EMAIL_PATH), server.calls)
        } finally {
            server.client.close()
        }
    }

    @Test
    fun approvedRedemptionClearsDenialAndTransientErrorsAndPersistsApproval() = runBlocking {
        val server = ResearchServer()
        try {
            val saved = mutableListOf<ResearchStatus>()
            val state = ResearchAccessState(
                ResearchAccess(server.client), "account", initialRestricted = true,
                initialStatus = ResearchStatus.APPROVED, saveStatus = { saved += it },
            )
            server.answer(STATUS_PATH, "forbidden", HttpStatusCode.Forbidden)
            state.refresh()
            assertTrue(state.accessDenied)
            server.answer(INVITATION_PATH, "unavailable", HttpStatusCode.ServiceUnavailable)
            state.refreshInvitation()
            assertTrue(state.invitationLoadFailed)
            server.answer(STATUS_PATH, "unavailable", HttpStatusCode.ServiceUnavailable)
            state.refresh()
            assertTrue(state.loadFailed)
            assertTrue(state.redeemInvitation("AbC_9-x"))
            assertEquals(ResearchStatus.APPROVED, state.status)
            assertTrue(state.hasAccess)
            assertFalse(state.accessDenied)
            assertFalse(state.loadFailed)
            assertFalse(state.invitationLoadFailed)
            assertFalse(state.invitationLoading)
            assertNull(state.invitation)
            assertEquals(listOf(ResearchStatus.LOCKED, ResearchStatus.APPROVED), saved)
            assertFalse(server.calls.contains(EMAIL_PATH))
            assertFalse(server.calls.contains(APPLY_PATH))
        } finally {
            server.client.close()
        }
    }

    @Test
    fun failedOrUnapprovedRedemptionPreservesTheExistingApplicationAndCache() = runBlocking {
        val server = ResearchServer()
        try {
            val saved = mutableListOf<ResearchStatus>()
            val state = ResearchAccessState(
                ResearchAccess(server.client), "account", initialRestricted = true,
                initialStatus = ResearchStatus.PENDING, saveStatus = { saved += it },
            )
            assertFalse(state.redeemInvitation(" "))
            assertTrue(server.calls.isEmpty())
            for ((body, responseStatus) in listOf(
                """{"status":"pending"}""" to HttpStatusCode.OK,
                """{"status":"locked"}""" to HttpStatusCode.OK,
                """{"status":"rejected"}""" to HttpStatusCode.OK,
                """{"status":"approved"}""" to HttpStatusCode.ServiceUnavailable,
            )) {
                server.answer(REDEEM_PATH, body, responseStatus)
                assertFalse(state.redeemInvitation("AbC_9-x"))
                assertEquals(ResearchStatus.PENDING, state.status)
                assertFalse(state.hasAccess)
                assertTrue(saved.isEmpty())
            }
        } finally {
            server.client.close()
        }
    }

    @Test
    fun invitationRefreshKeepsLastGoodDataOnFailureAndAcceptsNewEligibility() = runBlocking {
        val server = ResearchServer()
        try {
            val state = ResearchAccessState(ResearchAccess(server.client), "account")
            state.refreshInvitation()
            val previous = assertNotNull(state.invitation)
            assertTrue(previous.canInvite)
            assertFalse(state.invitationLoadFailed)
            server.answer(INVITATION_PATH, "unavailable", HttpStatusCode.ServiceUnavailable)
            state.refreshInvitation()
            assertEquals(previous, state.invitation)
            assertTrue(state.invitationLoadFailed)
            assertFalse(state.invitationLoading)
            server.answer(INVITATION_PATH, """{"code":null,"invite_count":0,"reward_points":83,"ambassador_threshold":11,"redeemed":false,"can_invite":false}""")
            state.refreshInvitation()
            assertFalse(assertNotNull(state.invitation).canInvite)
            assertNull(state.invitation?.code)
            assertFalse(state.invitationLoadFailed)
            assertFalse(state.invitationLoading)
        } finally {
            server.client.close()
        }
    }

    @Test
    fun successfulApplicationIsPersistedAndCannotBeSubmittedAgainWhilePending() = runBlocking {
        val server = ResearchServer()
        try {
            val saved = mutableListOf<ResearchStatus>()
            val state = ResearchAccessState(
                ResearchAccess(server.client), "account", initialRestricted = true,
                initialStatus = ResearchStatus.LOCKED, saveStatus = { saved += it },
            )
            val apps = listOf(ResearchApp("com.example.reader", "Reader"))
            assertTrue(state.submit(apps))
            assertEquals(ResearchStatus.PENDING, state.status)
            assertFalse(state.hasAccess)
            assertEquals(listOf(ResearchStatus.PENDING), saved)
            assertFalse(state.submit(apps))
            assertEquals(listOf(APPLY_PATH), server.calls)
        } finally {
            server.client.close()
        }
    }

    @Test
    fun failedApplicationKeepsThePreviousStateAndRefreshesEmailEligibility() = runBlocking {
        val server = ResearchServer()
        try {
            val saved = mutableListOf<ResearchStatus>()
            val state = ResearchAccessState(
                ResearchAccess(server.client), "account", initialRestricted = true,
                initialStatus = ResearchStatus.REJECTED, saveStatus = { saved += it },
            )
            server.answer(APPLY_PATH, "unavailable", HttpStatusCode.ServiceUnavailable)
            server.answer(EMAIL_PATH, """{"loginEnabled":false,"loginEmail":""}""")
            assertFalse(state.submit(listOf(ResearchApp("com.example.reader", "Reader"))))
            assertEquals(ResearchStatus.REJECTED, state.status)
            assertFalse(state.hasAccess)
            assertTrue(saved.isEmpty())
            assertEquals(false, state.emailBound)
            assertFalse(state.emailLoadFailed)
            assertEquals(listOf(APPLY_PATH, EMAIL_PATH), server.calls)
        } finally {
            server.client.close()
        }
    }
}

private const val STATUS_PATH = "/api/v1/research-access"
private const val CONFIG_PATH = "$STATUS_PATH/config"
private const val INVITATION_PATH = "$STATUS_PATH/invite"
private const val REDEEM_PATH = "$STATUS_PATH/redeem"
private const val APPLY_PATH = "$STATUS_PATH/apply"
private const val EMAIL_PATH = "/api/v1/profile-email"

private class ResearchServer {
    val calls = mutableListOf<String>()
    val offline = mutableSetOf<String>()
    private val responses = mutableMapOf(
        STATUS_PATH to ("""{"status":"locked"}""" to HttpStatusCode.OK),
        CONFIG_PATH to ("""{"restricted":true}""" to HttpStatusCode.OK),
        INVITATION_PATH to ("""{"code":"AbC_9-x","invite_count":2,"reward_points":83,"ambassador_threshold":11,"redeemed":false,"can_invite":true}""" to HttpStatusCode.OK),
        REDEEM_PATH to ("""{"status":"approved"}""" to HttpStatusCode.OK),
        APPLY_PATH to ("""{"status":"pending"}""" to HttpStatusCode.OK),
        EMAIL_PATH to ("""{"loginEnabled":true,"loginEmail":"verified@example.test"}""" to HttpStatusCode.OK),
    )
    val client = HttpClient(MockEngine { request ->
        val path = request.url.encodedPath
        calls += path
        if (path in offline) throw IllegalStateException("offline")
        val (body, status) = responses[path] ?: throw AssertionError("Unexpected request: $path")
        respond(body, status)
    })

    fun answer(path: String, body: String, status: HttpStatusCode = HttpStatusCode.OK) {
        responses[path] = body to status
    }
}
