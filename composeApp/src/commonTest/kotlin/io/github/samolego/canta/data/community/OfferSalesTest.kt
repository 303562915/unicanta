package io.github.samolego.canta.data.community

import io.github.samolego.canta.ui.screen.appendOlder
import io.github.samolego.canta.ui.screen.filterSales
import io.github.samolego.canta.ui.screen.salesByDay
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals

class OfferSalesTest {
    private suspend fun load(body: String, status: Int = 200, before: Long? = null): SalesResult {
        val client = HttpClient(MockEngine { request ->
            assertEquals("/api/v1/point-offers/manage", request.url.encodedPath)
            respond(
                body,
                HttpStatusCode.fromValue(status),
                headers = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString()),
            )
        })
        return try {
            withContext(Dispatchers.Default) {
                CdkStore(CommunityClient(client, identityToken = { "fixture" })).loadSales(7, before)
            }
        } finally {
            client.close()
        }
    }

    @Test
    fun emptyAndErrorsAreDistinct() = runTest {
        val empty = """{"ok":true,"id":7,"sales":[],"count":0,"earned":0,"more":false}"""
        assertEquals(SalesResult.Page(OfferSales(emptyList(), 0, 0, false)), load(empty))
        assertEquals(SalesResult.Failure.INVALID, load(empty.replace("\"id\":7", "\"id\":8")))
        assertEquals(SalesResult.Failure.INVALID, load(empty.replace("false", "true")))
        assertEquals(SalesResult.Failure.INVALID, load("<html>missing</html>"))
        assertEquals(SalesResult.Failure.IDENTITY, load("{}", 401))
        assertEquals(SalesResult.Failure.UNAVAILABLE, load("{}", 404))
        assertEquals(SalesResult.Failure.UNAVAILABLE, load("", 405))
        assertEquals(SalesResult.Failure.RATE_LIMIT, load("{}", 429))
        assertEquals(SalesResult.Failure.SERVICE, load("{}", 503))
    }

    @Test
    fun beijingMidnightAndImportedOrderDoNotChangeCursor() {
        val old = OfferSale(90, 17, "2026-12-31T15:59:59.000000Z")
        val fresh = OfferSale(79, 5, "2026-12-31T16:00:00Z")
        val rows = listOf(old, fresh, OfferSale(70, 3, ""))
        val days = salesByDay(rows)
        assertEquals(listOf("2027-01-01", "2026-12-31", ""), days.keys.toList())
        assertEquals(listOf(fresh), days.filterSales("2027-01").values.flatten())
        assertEquals(listOf(old), days.filterSales(" #90 ").values.flatten())
        assertEquals(70L, rows.last().id)
    }

    @Test
    fun newSalesBetweenPagesDoNotChangeSnapshotTotals() {
        val newest = OfferSale(13, 12, "")
        val older = OfferSale(12, 5, "")
        val first = OfferSales(listOf(newest), 17, 2, true)
        val last = OfferSales(listOf(older), 23, 3, false)
        assertEquals(OfferSales(listOf(newest, older), 17, 2, false), first.appendOlder(last))
    }

    @Test
    fun pageUsesOriginalPriceAndRequiresCursorProgress() = runTest {
        val body = """{"ok":true,"id":7,"sales":[{"id":12,"price":5,"created_at":"2026-12-31T18:05:00Z"}],"earned":17,"count":2,"more":false}"""
        val row = OfferSale(12, 5, "2026-12-31T18:05:00Z")
        assertEquals(SalesResult.Page(OfferSales(listOf(row), 17, 2, false)), load(body, before = 13))
        assertEquals(SalesResult.Failure.INVALID, load(body, before = 12))
    }
}
