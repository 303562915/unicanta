package io.github.samolego.canta.ui.screen

import io.github.samolego.canta.data.recommend.PointOffer
import io.github.samolego.canta.data.recommend.PointShelf
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class CdkRedeemGateTest {
    @Test
    fun onlyIdleGateCanStartAnotherRedemption() {
        assertTrue(canRedeem(RedeemGate.IDLE, hasStore = true, hasIdentity = true))
        assertFalse(canRedeem(RedeemGate.RUNNING, hasStore = true, hasIdentity = true))
        assertFalse(canRedeem(RedeemGate.REFRESHING, hasStore = true, hasIdentity = true))
        assertFalse(canRedeem(RedeemGate.UNCONFIRMED, hasStore = true, hasIdentity = true))
        assertFalse(canRedeem(RedeemGate.IDLE, hasStore = false, hasIdentity = true))
        assertFalse(canRedeem(RedeemGate.IDLE, hasStore = true, hasIdentity = false))
    }

    @Test
    fun acceptedAndRejectedResultsWaitForAppliedRefresh() {
        for (outcome in listOf(RedeemOutcome.ACCEPTED, RedeemOutcome.REJECTED)) {
            val gate = gateAfterResult(outcome)
            assertEquals(RedeemGate.REFRESHING, gate)
            assertEquals(gate, gateAfterRefresh(gate, succeeded = false))
            assertEquals(RedeemGate.IDLE, gateAfterRefresh(gate, succeeded = true))
        }
    }

    @Test
    fun gateUnlocksOnlyWhenFreshBalanceAndOffersAreDisplayed() {
        val offer = PointOffer(id = 4, title = "fixture", price = 10, stock = 2)
        val fresh = PointShelf(balance = 30, offers = listOf(offer))
        assertFalse(redeemSnapshotApplied(fresh, 20, fresh.offers, false, null, 0, 0))
        assertFalse(redeemSnapshotApplied(fresh, fresh.balance, emptyList(), false, null, 0, 0))
        assertTrue(redeemSnapshotApplied(fresh, 30, listOf(offer), false, null, 0, 0))
    }

    @Test
    fun hostRefreshMustAdvanceRelevantRevisionsEvenWhenValuesAlreadyMatch() {
        val offer = PointOffer(id = 4, title = "fixture", price = 10, stock = 2)
        val fresh = PointShelf(balance = 30, offers = listOf(offer))
        // The fence points at the next request after review. Same-valued host state and an older
        // in-flight request must both leave the gate closed.
        val fence = RedeemSnapshotFence(walletRevision = 6, shelfRevision = 10, waitForWallet = true, waitForShelf = true)
        assertFalse(redeemSnapshotApplied(fresh, 30, listOf(offer), true, fence, walletAppliedRevision = 5, shelfAppliedRevision = 9))
        assertFalse(redeemSnapshotApplied(fresh, 30, listOf(offer), true, fence, walletAppliedRevision = 6, shelfAppliedRevision = 9))
        assertTrue(redeemSnapshotApplied(fresh, 30, listOf(offer), true, fence, walletAppliedRevision = 6, shelfAppliedRevision = 10))
        val shelfOnlyFence = RedeemSnapshotFence(5, 10, waitForWallet = false, waitForShelf = true)
        assertFalse(redeemSnapshotApplied(fresh, 31, listOf(offer), true, shelfOnlyFence, walletAppliedRevision = 6, shelfAppliedRevision = 9))
        assertTrue(redeemSnapshotApplied(fresh, 30, listOf(offer), true, shelfOnlyFence, walletAppliedRevision = 6, shelfAppliedRevision = 10))
    }

    @Test
    fun hostCallbacksReturnExactRequestRevisionsForTheFence() {
        val fence = hostRedeemFence(
            walletTargetRevision = 8,
            shelfTargetRevision = 13,
            walletRevision = 7,
            shelfRevision = 12,
        )
        assertEquals(8, fence.walletRevision)
        assertEquals(13, fence.shelfRevision)
        assertTrue(fence.waitForWallet)
        assertTrue(fence.waitForShelf)
    }

    @Test
    fun cancellationRemainsUnconfirmedUntilReviewedRefreshSucceeds() {
        val gate = gateAfterCancellation()
        assertEquals(RedeemGate.UNCONFIRMED, gate)
        assertEquals(gate, gateAfterRefresh(gate, succeeded = false, userReviewedUnconfirmedOrder = true))
        assertEquals(RedeemGate.IDLE, gateAfterRefresh(gate, succeeded = true, userReviewedUnconfirmedOrder = true))
    }

    @Test
    fun uncertainResultNeedsAnExplicitReviewedRefresh() {
        val gate = gateAfterResult(RedeemOutcome.UNCERTAIN)
        assertEquals(RedeemGate.UNCONFIRMED, gate)
        assertEquals(gate, gateAfterRefresh(gate, succeeded = true))
        assertEquals(gate, gateAfterRefresh(gate, succeeded = false, userReviewedUnconfirmedOrder = true))
        assertEquals(
            RedeemGate.IDLE,
            gateAfterRefresh(gate, succeeded = true, userReviewedUnconfirmedOrder = true),
        )
    }
}
