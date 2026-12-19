package io.github.samolego.canta.ui.screen

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class CommunityPlanShareUrlTest {
    @Test
    fun opensLegacyPlanShareUrlInTheApp() {
        assertEquals(42L, communityPlanIdFromShareUrl("https://303562915.github.io/unicanta/#share/42"))
    }

    @Test
    fun leavesOtherAndMalformedUrlsAlone() {
        assertNull(communityPlanIdFromShareUrl("https://example.com/#share/42"))
        assertNull(communityPlanIdFromShareUrl("https://303562915.github.io/unicanta/#share/0"))
        assertNull(communityPlanIdFromShareUrl("https://303562915.github.io/unicanta/#share/42/extra"))
        assertNull(communityPlanIdFromShareUrl("https://303562915.github.io/unicanta/#share/42?from=post"))
    }
}
