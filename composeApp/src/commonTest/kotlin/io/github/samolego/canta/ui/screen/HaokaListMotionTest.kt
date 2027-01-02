package io.github.samolego.canta.ui.screen

import io.github.samolego.canta.data.haoka.HaokaUpdateEvent
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals

class HaokaListMotionTest {
    private data class Card(val id: String, val name: String)

    @Test
    fun insertingAtTheTopKeepsExistingItemIdentity() {
        val before = haokaRows(listOf(Card("a", "A"), Card("b", "B"))) { it.id }
        val after = haokaRows(listOf(Card("new", "New"), Card("a", "A"), Card("b", "B"))) { it.id }
        assertEquals(before.map { it.key }, after.drop(1).map { it.key })
        assertEquals(setOf(after.first().key), after.map { it.key }.toSet() - before.map { it.key }.toSet())
    }

    @Test
    fun changingTextOrOrderDoesNotCreateANewIdentity() {
        val before = haokaRows(listOf(Card("a", "Old"), Card("b", "B"))) { it.id }
        val after = haokaRows(listOf(Card("b", "B"), Card("a", "Updated"))) { it.id }
        assertEquals(before[0].key, after[1].key)
        assertEquals(before[1].key, after[0].key)
        assertEquals("Updated", after[1].item.name)
    }

    @Test
    fun duplicateProductIdsNeverProduceDuplicateLazyKeys() {
        val rows = haokaRows(listOf(Card("a", "A"), Card("a", "A"), Card("b", "B"))) { it.id }
        assertEquals(3, rows.map { it.key }.toSet().size)
        assertNotEquals(rows[0].key, rows[1].key)
    }

    @Test
    fun appendingAPagePreservesThePreviousPagesKeys() {
        val first = listOf(Card("a", "A"), Card("b", "B"))
        val before = haokaRows(first) { it.id }
        val after = haokaRows(first + listOf(Card("b", "B"), Card("c", "C"))) { it.id }
        assertEquals(before.map { it.key }, after.take(2).map { it.key })
        assertEquals(4, after.map { it.key }.toSet().size)
    }

    @Test
    fun recentNewAndAddedEventUseTheSameProductIdentity() {
        val recent = HaokaUpdateEvent(kind = "added", productId = "a")
        val event = recent.copy(id = 42L, createdAt = "2027-01-01T01:00:00Z")
        assertEquals(haokaUpdateRowKey(recent), haokaUpdateRowKey(event))
    }

    @Test
    fun repeatedRemovalHistoryKeepsSeparateStableIdentities() {
        val first = HaokaUpdateEvent(kind = "removed", productId = "a", createdAt = "2027-01-01T01:00:00Z")
        val second = first.copy(createdAt = "2027-01-01T02:00:00Z")
        assertNotEquals(haokaUpdateRowKey(first), haokaUpdateRowKey(second))
        assertNotEquals(haokaUpdateRowKey(first.copy(id = 1L)), haokaUpdateRowKey(first.copy(id = 2L)))
    }

    @Test
    fun emptyListHasNoRowsToAnimate() {
        assertEquals(emptyList(), haokaRows(emptyList<Card>()) { it.id })
    }
}
