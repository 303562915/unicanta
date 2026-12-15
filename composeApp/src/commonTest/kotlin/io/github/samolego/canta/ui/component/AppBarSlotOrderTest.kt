package io.github.samolego.canta.ui.component

import kotlin.test.Test
import kotlin.test.assertEquals

class AppBarSlotOrderTest {
    @Test
    fun prioritizesLitSlotsAndPreservesOrderWithinEachGroup() {
        assertEquals(
            listOf("home", "settings", "plans", "messages", "posts", "tweaks", "share"),
            AppBarSlotOrder.litFirst(
                saved = "posts|home|settings|plans|tweaks|messages",
                litSlots = setOf("home", "settings", "plans", "messages"),
            ),
        )
    }

    @Test
    fun addsMissingSlotsAndMovesThemBehindTheLitSlots() {
        assertEquals(
            listOf("plans", "home", "messages", "settings", "posts", "share", "tweaks"),
            AppBarSlotOrder.litFirst(
                saved = "posts|plans",
                litSlots = setOf("home", "plans", "messages", "settings"),
            ),
        )
    }
}
