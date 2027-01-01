package io.github.samolego.canta.ui.screen

import io.github.samolego.canta.data.community.TitleLeaderboardEntry
import io.github.samolego.canta.data.community.TitleScoreWeights
import io.github.samolego.canta.generated.resources.Res
import io.github.samolego.canta.generated.resources.ts_rank_feedback
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class TitleScoreDetailsTest {
    @Test
    fun emptyProfileKeepsEveryCategoryAndFeedbackRate() {
        val rows = TitleLeaderboardEntry().scoreDetails(TitleScoreWeights())
        assertEquals(14, rows.map { it.label }.distinct().size)
        assertTrue(rows.all { it.count == 0 && it.points == 0 })
        assertEquals(5, rows.single { it.label == Res.string.ts_rank_feedback }.weight)
    }

    @Test
    fun splitRowsReplaceTotalsAndUseTheBoardWeights() {
        val entry = TitleLeaderboardEntry(
            feedback = 2, sharedPlans = 1, recommendations = 1, postReplies = 2,
            comments = 4, planComments = 1, appComments = 1, recommendComments = 1, airportComments = 1,
            fixes = 3, descriptionFixes = 1, levelFixes = 1, packageAdditions = 1,
        )
        val rows = entry.scoreDetails(TitleScoreWeights(comments = 2, fixes = 4))
        assertEquals(14, rows.size)
        assertEquals(10, rows.single { it.label == Res.string.ts_rank_feedback }.points)
        assertEquals(10 + 4 + 3 + 2 + 8 + 12, rows.sumOf { it.points })
    }

    @Test
    fun legacyTotalsAreStillAccountedForWhenDetailsAreMissing() {
        val entry = TitleLeaderboardEntry(plans = 2, comments = 5, fixes = 1, sponsors = 1, score = 21)
        val rows = entry.scoreDetails(TitleScoreWeights())
        assertEquals(entry.score, rows.sumOf { it.points })
    }
}
