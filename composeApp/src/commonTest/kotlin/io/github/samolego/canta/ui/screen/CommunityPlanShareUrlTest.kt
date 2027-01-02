package io.github.samolego.canta.ui.screen

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class CommunityPlanShareUrlTest {

    @Test
    fun parsesCommunityPlanShareLinks() {
        assertEquals(42L, communityPlanIdFromShareUrl("https://303562915.github.io/unicanta/#share/42"))
    }

    @Test
    fun rejectsOtherOrMalformedLinks() {
        assertNull(communityPlanIdFromShareUrl("https://example.com/#share/42"))
        assertNull(communityPlanIdFromShareUrl("https://303562915.github.io/unicanta/#share/0"))
        assertNull(communityPlanIdFromShareUrl("https://303562915.github.io/unicanta/#share/42/extra"))
        assertNull(communityPlanIdFromShareUrl("https://303562915.github.io/unicanta/#share/42?from=post"))
    }

    @Test
    fun parsesPackageSharedPlanAndAirportCardLinks() {
        assertEquals("com.example.app", communityPackageFromCardUrl("package://com.example.app"))
        assertNull(communityPackageFromCardUrl("https://example.com/package://com.example.app"))
        assertNull(communityPackageFromCardUrl("package://   "))
        assertEquals(
            7L,
            communitySharedPlanIdFromCardUrl("https://303562915.github.io/unicanta/#shared-plan/7"),
        )
        assertNull(communitySharedPlanIdFromCardUrl("https://303562915.github.io/unicanta/#shared-plan/0"))
        assertEquals(
            9L,
            communityAirportIdFromCardUrl("https://303562915.github.io/unicanta/#airport/9"),
        )
        assertNull(communityAirportIdFromCardUrl("https://303562915.github.io/unicanta/#airport/0"))
    }
}
