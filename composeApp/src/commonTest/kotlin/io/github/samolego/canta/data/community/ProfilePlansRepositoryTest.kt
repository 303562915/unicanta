package io.github.samolego.canta.data.community

import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.mock.respondError
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.content.TextContent
import io.ktor.http.headersOf
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** Regression coverage for the profile and owner-plan Cloudflare read paths. */
class ProfilePlansRepositoryTest {

    private val jsonHeaders = headersOf(HttpHeaders.ContentType, "application/json")
    private val edgeHost = "unicanta-edge.pages.dev"
    private val fixtureToken = "fixture-token-profile-plans"

    @Test
    fun userProfileReadsObjectAndSendsNumericViewerInBody() = runBlocking {
        var requestCount = 0
        var requestBody = ""
        var authorization: String? = null
        var cantaToken: String? = null
        val engine = MockEngine { request ->
            requestCount++
            assertEquals(HttpMethod.Post, request.method)
            assertEquals(edgeHost, request.url.host)
            assertEquals("/api/v1/user-profile", request.url.encodedPath)
            requestBody = (request.body as? TextContent)?.text.orEmpty()
            authorization = request.headers[HttpHeaders.Authorization]
            cantaToken = request.headers["X-Canta-Token"]
            respond(
                "{\"owner\":\"10003\",\"name\":\"Alice\",\"plans\":4,\"votes\":7,\"comments\":2}",
                HttpStatusCode.OK,
                jsonHeaders,
            )
        }
        val repository = SocialRepository(
            client = HttpClient(engine),
            identityToken = { fixtureToken },
        )

        val result = repository.userProfileResult("10003", "10002")

        val success = assertIs<UserProfileResult.Success>(result)
        val profile = assertNotNull(success.profile)
        assertEquals("10003", profile.owner)
        assertEquals("Alice", profile.name)
        assertEquals(4, profile.plans)
        assertEquals(7, profile.votes)
        assertEquals(1, requestCount)
        val body = Json.parseToJsonElement(requestBody).jsonObject
        assertEquals("10003", body["p_owner"]?.toString()?.trim('\"'))
        assertEquals("10002", body["p_viewer"]?.toString()?.trim('\"'))
        assertFalse(requestBody.contains(fixtureToken), "identity token belongs in headers, not JSON")
        assertEquals("Bearer $fixtureToken", authorization)
        assertEquals(fixtureToken, cantaToken)
    }

    @Test
    fun userProfileAcceptsSingleRowArray() = runBlocking {
        val engine = MockEngine {
            respond(
                "[{\"owner\":\"10003\",\"name\":\"Array user\",\"plans\":1}]",
                HttpStatusCode.OK,
                jsonHeaders,
            )
        }
        val repository = SocialRepository(HttpClient(engine))

        val result = repository.userProfileResult("10003")

        val success = assertIs<UserProfileResult.Success>(result)
        assertEquals("Array user", assertNotNull(success.profile).name)
    }

    @Test
    fun userProfileRejectsEmptyMultipleAndMismatchedRows() = runBlocking {
        val invalidResponses = listOf(
            "[]",
            "[{\"owner\":\"10003\"},{\"owner\":\"10003\"}]",
            "{\"owner\":\"10004\"}",
        )

        invalidResponses.forEach { responseBody ->
            val engine = MockEngine {
                respond(responseBody, HttpStatusCode.OK, jsonHeaders)
            }
            val repository = SocialRepository(HttpClient(engine))

            val result = repository.userProfileResult("10003")

            assertIs<UserProfileResult.Failed>(result, responseBody)
        }
    }

    @Test
    fun userProfileRejectsInvalidOwnerWithoutSendingRequest() = runBlocking {
        var requestCount = 0
        val engine = MockEngine {
            requestCount++
            respondError(HttpStatusCode.BadRequest)
        }
        val repository = SocialRepository(HttpClient(engine))

        val result = repository.userProfileResult("not-a-number")

        assertIs<UserProfileResult.Failed>(result)
        assertEquals(0, requestCount)
    }

    @Test
    fun userProfileDoesNotPutTokenViewerIntoBody() = runBlocking {
        var requestBody = ""
        val engine = MockEngine { request ->
            requestBody = (request.body as? TextContent)?.text.orEmpty()
            respond("{\"owner\":\"10003\"}", HttpStatusCode.OK, jsonHeaders)
        }
        val repository = SocialRepository(
            client = HttpClient(engine),
            identityToken = { fixtureToken },
        )

        val result = repository.userProfileResult("10003", fixtureToken)

        assertIs<UserProfileResult.Success>(result)
        val body = Json.parseToJsonElement(requestBody).jsonObject
        assertEquals("", body["p_viewer"]?.toString()?.trim('\"'))
        assertFalse(requestBody.contains(fixtureToken))
    }

    @Test
    fun plansByOwnerRequestsOwnerAndReturnsPlans() = runBlocking {
        var requestCount = 0
        var queryOwner = ""
        var queryLimit = ""
        var authorization: String? = null
        val engine = MockEngine { request ->
            requestCount++
            assertEquals(HttpMethod.Get, request.method)
            assertEquals(edgeHost, request.url.host)
            assertEquals("/api/v1/plans", request.url.encodedPath)
            queryOwner = request.url.parameters["owner"].orEmpty()
            queryLimit = request.url.parameters["limit"].orEmpty()
            authorization = request.headers[HttpHeaders.Authorization]
            respond(
                "{\"items\":[{\"id\":41,\"owner\":\"10003\",\"title\":\"Safe plan\",\"packages\":[],\"votes\":3,\"comments\":1}]}",
                HttpStatusCode.OK,
                jsonHeaders,
            )
        }
        val repository = PlanRepository(
            client = HttpClient(engine),
            identityToken = { fixtureToken },
        )

        val result = repository.plansByOwnerResult("10003")

        val success = assertIs<PlansByOwnerResult.Success>(result)
        assertEquals(listOf(41L), success.plans.map { it.id })
        assertEquals("10003", success.plans.single().owner)
        assertEquals("Safe plan", success.plans.single().title)
        assertEquals(1, requestCount)
        assertEquals("10003", queryOwner)
        assertEquals("100", queryLimit)
        assertEquals("Bearer $fixtureToken", authorization)
    }

    @Test
    fun plansByOwnerTreatsValidEmptyItemsAsSuccess() = runBlocking {
        val engine = MockEngine {
            respond("{\"items\":[]}", HttpStatusCode.OK, jsonHeaders)
        }
        val repository = PlanRepository(HttpClient(engine))

        val result = repository.plansByOwnerResult("10003")

        val success = assertIs<PlansByOwnerResult.Success>(result)
        assertTrue(success.plans.isEmpty())
    }

    @Test
    fun plansByOwnerClassifiesHttpAndMalformedResponsesAsNetworkFailure() = runBlocking {
        val responses = listOf(
            HttpStatusCode.ServiceUnavailable to "{\"error\":\"down\"}",
            HttpStatusCode.OK to "not-json",
        )

        responses.forEach { (status, responseBody) ->
            val engine = MockEngine {
                respond(responseBody, status, jsonHeaders)
            }
            val repository = PlanRepository(HttpClient(engine))

            val result = repository.plansByOwnerResult("10003")

            assertIs<PlansByOwnerResult.NetworkFailure>(result, "$status: $responseBody")
        }
    }

    @Test
    fun plansByOwnerRejectsRowsFromAnotherOwner() = runBlocking {
        val engine = MockEngine {
            respond(
                "{\"items\":[{\"id\":42,\"owner\":\"10004\",\"title\":\"Other user\",\"packages\":[]}]}",
                HttpStatusCode.OK,
                jsonHeaders,
            )
        }
        val repository = PlanRepository(HttpClient(engine))

        val result = repository.plansByOwnerResult("10003")

        val failed = assertIs<PlansByOwnerResult.Failed>(result)
        assertEquals("方案所属用户与请求不符", failed.reason)
    }

    @Test
    fun plansByOwnerRejectsInvalidOwnerWithoutSendingRequest() = runBlocking {
        var requestCount = 0
        val engine = MockEngine {
            requestCount++
            respondError(HttpStatusCode.BadRequest)
        }
        val repository = PlanRepository(HttpClient(engine))

        val result = repository.plansByOwnerResult("0")

        assertIs<PlansByOwnerResult.Failed>(result)
        assertEquals(0, requestCount)
    }
}
