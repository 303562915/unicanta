package io.github.samolego.canta.data.recommend

import kotlin.test.Test
import kotlin.test.assertEquals

class AirportSignupPreferenceTest {

    @Test
    fun d1InviteLinkWinsOverCatalog() {
        assertEquals(
            "https://new.example/register?code=NEW",
            preferredAirportSignupUrl(
                "https://new.example/register?code=NEW",
                "https://old.example/register?code=OLD",
            ),
        )
    }

    @Test
    fun catalogFallbackWhenD1IsBareOfficialSite() {
        assertEquals(
            "https://old.example/register?code=OLD",
            preferredAirportSignupUrl("https://example.com", "https://old.example/register?code=OLD"),
        )
    }

    @Test
    fun d1BareSiteIsUsedWhenCatalogHasNoSignup() {
        assertEquals("https://example.com", preferredAirportSignupUrl("https://example.com", ""))
    }

    @Test
    fun blankInputsProduceEmptyUrl() {
        assertEquals("", preferredAirportSignupUrl(null, null))
        assertEquals("", preferredAirportSignupUrl("  ", "  "))
    }
}
