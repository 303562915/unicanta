package io.github.samolego.canta.ui.component

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class BarSlotMotionTest {
    @Test
    fun sidewaysHoldShowsProgressAndActivatesAtThreeSeconds() {
        val state = BarSlotMotionState()
        val start = 1_000_000_000L

        assertFalse(state.updateOrientation(0.98f, 0.1f, start))
        assertEquals(0f, state.tiltProgress)

        assertTrue(state.updateOrientation(0.98f, 0.1f, start + 1_500_000_000L))
        assertEquals(0.5f, state.tiltProgress, 0.01f)
        assertFalse(state.motionActive)

        assertTrue(state.updateOrientation(0.98f, 0.1f, start + 3_000_000_000L))
        assertEquals(1f, state.tiltProgress)
        assertTrue(state.motionActive)

        assertTrue(state.updateOrientation(0.90f, 0.43f, start + 3_100_000_000L))
        assertEquals(0f, state.tiltProgress)
        assertFalse(state.motionActive)
    }

    @Test
    fun returningUprightClearsProgressAndRestartsTheHold() {
        val state = BarSlotMotionState()
        val start = 1_000_000_000L

        state.updateOrientation(0.98f, 0.1f, start)
        state.updateOrientation(0.98f, 0.1f, start + 1_000_000_000L)
        assertEquals(1f / 3f, state.tiltProgress, 0.02f)

        assertTrue(state.updateOrientation(0f, -1f, start + 1_100_000_000L))
        assertEquals(0f, state.tiltProgress)
        assertFalse(state.motionActive)

        state.updateOrientation(0.98f, 0.1f, start + 1_200_000_000L)
        state.updateOrientation(0.98f, 0.1f, start + 4_100_000_000L)
        assertFalse(state.motionActive)
        state.updateOrientation(0.98f, 0.1f, start + 4_200_000_000L)
        assertTrue(state.motionActive)
    }
}
