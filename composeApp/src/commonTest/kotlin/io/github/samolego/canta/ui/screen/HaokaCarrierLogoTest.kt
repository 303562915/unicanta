package io.github.samolego.canta.ui.screen

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class HaokaCarrierLogoTest {
    @Test
    fun mapsChineseAndEnglishProviderNamesToTheFourCarrierIcons() {
        assertEquals(HaokaCarrier.MOBILE, haokaCarrierOf("移动"))
        assertEquals(HaokaCarrier.MOBILE, haokaCarrierOf("中国移动"))
        assertEquals(HaokaCarrier.MOBILE, haokaCarrierOf("CMCC"))
        assertEquals(HaokaCarrier.MOBILE, haokaCarrierOf("China Mobile"))
        assertEquals(HaokaCarrier.UNICOM, haokaCarrierOf("联通"))
        assertEquals(HaokaCarrier.UNICOM, haokaCarrierOf("China Unicom"))
        assertEquals(HaokaCarrier.TELECOM, haokaCarrierOf("电信"))
        assertEquals(HaokaCarrier.TELECOM, haokaCarrierOf("China Telecom"))
        assertEquals(HaokaCarrier.BROADCAST, haokaCarrierOf("中国广电"))
        assertEquals(HaokaCarrier.BROADCAST, haokaCarrierOf("CBN"))
    }

    @Test
    fun filterChipValuesMatchTheShopApiOperatorNames() {
        assertEquals("移动", HaokaCarrier.MOBILE.operatorFilter)
        assertEquals("联通", HaokaCarrier.UNICOM.operatorFilter)
        assertEquals("电信", HaokaCarrier.TELECOM.operatorFilter)
        assertEquals("广电", HaokaCarrier.BROADCAST.operatorFilter)
    }

    @Test
    fun orderLookupOpensThePublicShopEntryWithoutInventingQueryParameters() {
        assertEquals(
            "https://web.haokalingqu.com/Search/Index",
            HAOKA_STORE_ORDER_LOOKUP_URL,
        )
    }

    @Test
    fun unknownAndNonMobileProvidersHaveNoCarrierLogo() {
        assertNull(haokaCarrierOf("精选"))
        assertNull(haokaCarrierOf("宽带"))
        assertNull(haokaCarrierOf(""))
    }

    @Test
    fun tongchaUsesOfficialChannelsDistinctFromOrderLookup() {
        assertEquals("https://getsimnum.caict.ac.cn/m/#/", HaokaOfficialLinks.SIM_CARD_COUNT)
        assertEquals(
            listOf("移动", "联通", "电信"),
            HaokaOfficialOrderChannels.map { it.label },
        )
        assertEquals(
            listOf("联通", "电信"),
            HaokaOfficialCancelChannels.map { it.label },
        )
        assertEquals(
            "https://dev.coc.10086.cn/coc/web/coc2020/cardqueryorder/",
            HaokaOfficialOrderChannels.first().url,
        )
        assert(HaokaOfficialLinks.SIM_CARD_COUNT != HAOKA_STORE_ORDER_LOOKUP_URL)
    }
}
