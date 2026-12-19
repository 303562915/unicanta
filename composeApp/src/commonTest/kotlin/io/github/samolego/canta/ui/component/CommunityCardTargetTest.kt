package io.github.samolego.canta.ui.component

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class CommunityCardTargetTest {
    @Test
    fun acceptsInternalCardUris() {
        assertEquals(CommunityCardTarget.Plan(42), communityCardTargetOf("canta://plan/42"))
        assertEquals(CommunityCardTarget.App("app", "via"), communityCardTargetOf("canta://app/via"))
        assertEquals(CommunityCardTarget.App("suggestion", "123"), communityCardTargetOf("canta://suggestion/123"))
        assertEquals(CommunityCardTarget.Airport(7), communityCardTargetOf("canta://airport/7"))
    }

    @Test
    fun keepsOldShareLinksWorking() {
        assertEquals(
            CommunityCardTarget.Plan(42),
            communityCardTargetOf("https://303562915.github.io/unicanta/#share/42"),
        )
        assertEquals(
            CommunityCardTarget.Airport(7),
            communityCardTargetOf("https://303562915.github.io/unicanta/#airport/7"),
        )
    }

    @Test
    fun rejectsUnrelatedAndMalformedLinks() {
        assertNull(communityCardTargetOf("https://github.com/example/project"))
        assertNull(communityCardTargetOf("canta://plan/0"))
        assertNull(communityCardTargetOf("canta://plan/42/extra"))
        assertNull(communityCardTargetOf("canta://unknown/42"))
    }

    @Test
    fun buildsCompactInternalUris() {
        assertEquals("canta://plan/42", communityPlanUri(42))
        assertEquals("canta://app/via", communityAppUri("app", "via"))
        assertEquals("canta://airport/7", communityAirportUri(7))
    }
}
