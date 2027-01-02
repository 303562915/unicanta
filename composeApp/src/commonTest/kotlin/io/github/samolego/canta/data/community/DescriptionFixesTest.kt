package io.github.samolego.canta.data.community

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * 描述修正的门槛：总票数至少 10，且认同率至少 80%（8/10、16/20 通过）。
 */
class DescriptionFixesTest {

    @Test
    fun ruleIsTenTotalVotesAndEightyPercent() {
        assertEquals(10, DescriptionFix.VOTES_NEEDED)
        assertEquals(0.8f, DescriptionFix.SHARE_NEEDED)
        assertEquals(10, DescriptionFix().needed)
        assertEquals(0.8f, DescriptionFix().shareNeeded)
    }

    @Test
    fun eightOfTenAndSixteenOfTwentyPass() {
        val eightOfTen = DescriptionFix(agrees = 8, disagrees = 2)
        assertEquals(10, eightOfTen.votes)
        assertEquals(0, eightOfTen.missingVotes)
        assertTrue(eightOfTen.satisfied)

        val sixteenOfTwenty = DescriptionFix(agrees = 16, disagrees = 4)
        assertEquals(20, sixteenOfTwenty.votes)
        assertEquals(0, sixteenOfTwenty.missingVotes)
        assertTrue(sixteenOfTwenty.satisfied)
    }

    @Test
    fun sevenOfTenFailsAndNineVotesDoNotMeetTheMinimum() {
        val sevenOfTen = DescriptionFix(agrees = 7, disagrees = 3)
        assertEquals(0, sevenOfTen.missingVotes)
        assertFalse(sevenOfTen.satisfied)

        val nineUnanimous = DescriptionFix(agrees = 9, disagrees = 0)
        assertEquals(1, nineUnanimous.missingVotes)
        assertFalse(nineUnanimous.satisfied)
    }
}
