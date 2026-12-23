package io.github.samolego.canta.data.community

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * 级别修正的门槛：每个维度至少 10 张有效票（不含「不知道」），最高选项占 80%。
 */
class LevelBallotsTest {

    @Test
    fun ruleIsTenDecidedVotesAndEightyPercent() {
        assertEquals(10, LevelFix.VOTES_NEEDED)
        assertEquals(0.8f, LevelFix.SHARE_NEEDED)
        assertEquals(10, LevelBallots().needed)
        assertEquals(0.8f, LevelBallots().shareNeeded)
    }

    @Test
    fun unknownDoesNotEnterTheDecidedDenominator() {
        val ballots = LevelBallots(
            votes = mapOf(
                LevelBallotDimensions.LEVEL to mapOf("Expert" to 8, "unknown" to 5, "Advanced" to 2),
            ),
        )
        assertEquals(10, ballots.decidedTotalOf(LevelBallotDimensions.LEVEL))
        assertEquals(80, ballots.percent(LevelBallotDimensions.LEVEL, "Expert"))
        assertEquals("Expert", ballots.topChoiceOf(LevelBallotDimensions.LEVEL))
    }

    @Test
    fun topChoiceIgnoresUnknownAndEmptyDimensions() {
        val ballots = LevelBallots(
            votes = mapOf(
                LevelBallotDimensions.IMPACT to mapOf("unknown" to 9, "bootloop" to 1),
            ),
        )
        assertEquals("bootloop", ballots.topChoiceOf(LevelBallotDimensions.IMPACT))
        assertNull(ballots.topChoiceOf(LevelBallotDimensions.SYSTEM))
    }

    @Test
    fun levelFixSatisfactionUsesTotalVotesAndShare() {
        assertTrue(LevelFix(agrees = 8, disagrees = 2).satisfied)
        assertTrue(LevelFix(agrees = 16, disagrees = 4).satisfied)
        assertFalse(LevelFix(agrees = 7, disagrees = 3).satisfied)
        assertFalse(LevelFix(agrees = 9, disagrees = 0).satisfied)
    }
}
