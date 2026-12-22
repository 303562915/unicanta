package io.github.samolego.canta.data.recommend

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Guards the two things a proposed app is judged by: the link has to be a GitHub project, and the
 * counts decide whether it joins the page — 10 agrees with 2 disagrees is in, 10 with 3 is not.
 */
class SuggestedAppTest {

    @Test
    fun acceptsProjectPagesAndKeepsTheRoot() {
        assertEquals("https://github.com/ImranR98/Obtainium", githubProjectUrl("https://github.com/ImranR98/Obtainium"))
        // A tab someone was reading is one tap further; the entry opens the project.
        assertEquals(
            "https://github.com/ImranR98/Obtainium",
            githubProjectUrl("https://github.com/ImranR98/Obtainium/releases/tag/v1.0?tab=readme"),
        )
        assertEquals("https://github.com/ImranR98/Obtainium", githubProjectUrl("  ImranR98/Obtainium  "))
        assertEquals("https://github.com/ImranR98/Obtainium", githubProjectUrl("github.com/ImranR98/Obtainium"))
        assertEquals("https://github.com/ImranR98/Obtainium", githubProjectUrl("http://github.com/ImranR98/Obtainium"))
        // A clone URL is still the project.
        assertEquals("https://github.com/ImranR98/Obtainium", githubProjectUrl("https://github.com/ImranR98/Obtainium.git"))
    }

    @Test
    fun refusesAnythingThatIsNotAGithubProject() {
        assertNull(githubProjectUrl(""))
        assertNull(githubProjectUrl("   "))
        assertNull(githubProjectUrl("https://gitlab.com/owner/repo"))
        assertNull(githubProjectUrl("https://github.com/"))
        assertNull(githubProjectUrl("https://github.com/owner"))
        assertNull(githubProjectUrl("https://example.com/owner/repo"))
        assertNull(githubProjectUrl("ftp://github.com/owner/repo"))
        assertNull(githubProjectUrl("https://github.com/owner/repo.git.git"))
        assertNull(githubProjectUrl("Obtainium"))
    }

    @Test
    fun ownerOfIsTheAccountBehindTheLink() {
        assertEquals("ImranR98", githubOwnerOf("https://github.com/ImranR98/Obtainium"))
        assertEquals("", githubOwnerOf("https://gitlab.com/owner/repo"))
    }

    @Test
    fun ruleIsTenAgreeingVotesAndEightyPercent() {
        assertEquals(10, SuggestedApp.VOTES_NEEDED)
        assertEquals(0.8f, SuggestedApp.SHARE_NEEDED)
        // The defaults a row from a backend that names no rule falls back to are the same rule.
        assertEquals(10, SuggestedApp().needed)
        assertEquals(0.8f, SuggestedApp().shareNeeded)
    }

    @Test
    fun tenAgreesWithTwoDisagreesPassesButThreeDoNot() {
        // 10/12 = 83.3%: both the minimum agreeing votes and the 80% share clear.
        val passes = SuggestedApp(agrees = 10, disagrees = 2, needed = 10, shareNeeded = 0.8f)
        assertEquals(12, passes.votes)
        assertEquals(10, passes.agrees)
        assertEquals(0, passes.missingVotes)
        assertTrue(passes.satisfied)

        // 10/13 = 76.9%: the same approvals miss the share bar.
        val fails = SuggestedApp(agrees = 10, disagrees = 3, needed = 10, shareNeeded = 0.8f)
        assertEquals(0, fails.missingVotes)
        assertFalse(fails.satisfied)

        // Exactly 80% is inclusive: 20 agrees / 5 disagrees = 80%.
        val exact = SuggestedApp(agrees = 20, disagrees = 5, needed = 10, shareNeeded = 0.8f)
        assertTrue(exact.satisfied)

        // Nine agrees, even with no disagrees, still misses the minimum agreeing-vote count.
        val short = SuggestedApp(agrees = 9, disagrees = 0, needed = 10, shareNeeded = 0.8f)
        assertEquals(1, short.missingVotes)
        assertFalse(short.satisfied)
    }

    @Test
    fun optimisticVoteChangesSelectionAndCountsImmediately() {
        val fresh = SuggestedApp(agrees = 2, disagrees = 1)
        val up = fresh.optimisticVote(true)
        assertEquals(3, up.agrees)
        assertEquals(1, up.disagrees)
        assertEquals(true, up.mine)
        assertFalse(up.mineKnown)

        val switched = up.optimisticVote(false)
        assertEquals(2, switched.agrees)
        assertEquals(2, switched.disagrees)
        assertEquals(false, switched.mine)

        assertEquals(up, up.optimisticVote(true))
    }

    @Test
    fun noVotesMeansNoShare() {
        val fresh = SuggestedApp()
        assertEquals(0, fresh.votes)
        assertNull(fresh.share)
        assertEquals(10, fresh.missingVotes)
        assertFalse(fresh.satisfied)
        assertEquals("?", fresh.tileMark)
        assertEquals("O", SuggestedApp(name = "Obtainium").tileMark)
    }
}