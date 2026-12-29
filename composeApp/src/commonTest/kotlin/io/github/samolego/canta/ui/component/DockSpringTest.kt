package io.github.samolego.canta.ui.component

import io.github.samolego.canta.data.proto.AppSettingsProto
import io.github.samolego.canta.ui.fl.FlGlass
import io.github.samolego.canta.ui.fl.FlPalette
import io.github.samolego.canta.ui.fl.FlSurfaceLevel
import io.github.samolego.canta.ui.fl.colorOf
import io.github.samolego.canta.ui.fl.pureBlack
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

class DockSpringTest {
    @Test
    fun defaultDockIsSolidAndExplicitModesRoundTrip() {
        assertEquals(FlGlass.None, FlGlass.ofStored(AppSettingsProto().liquidGlass))
        assertEquals(FlGlass.None, FlGlass.ofStored(1))
        assertEquals(FlGlass.Standard, FlGlass.ofStored(3))
        assertEquals(FlGlass.Extreme, FlGlass.ofStored(4))
        for (mode in FlGlass.entries) assertEquals(mode, FlGlass.ofStored(mode.stored))
    }

    @Test
    fun glassTintMatchesPrismAndFallsBackToATranslucentVeil() {
        for (scheme in listOf(FlPalette.light, FlPalette.dark, FlPalette.dark.pureBlack())) {
            val alpha = if (scheme == FlPalette.light) 147f / 255f else 0.48f
            assertEquals(alpha, scheme.dockGlassTint(true, null).alpha, 0.003f)
            assertEquals(alpha + 0.2f, scheme.dockGlassTint(false, null).alpha, 0.003f)
            assertEquals(0.25f, scheme.dockGlassTint(true, 0.25f).alpha, 0.003f)
            assertEquals(1f, scheme.dockGlassTint(false, 1f).alpha)
        }
    }

    @Test
    fun restingIndicatorStandsOutOnEverySolidSurface() {
        for (scheme in listOf(FlPalette.light, FlPalette.dark, FlPalette.dark.pureBlack())) {
            val surface = FlSurfaceLevel.floatingOf(scheme).colorOf(scheme)
            assertEquals(1f, surface.alpha)
            assertNotEquals(surface, scheme.dockIndicatorColor())
        }
    }

    @Test
    fun quickTapLiftsFullyAndSettlesAtTheNewDestination() {
        val motion = DockMotion(initialIndex = 0, count = 5)
        assertEquals(0f, motion.jelly.value)
        motion.press(4)
        motion.release(4)
        motion.select(4)
        var peak = 0f
        repeat(240) {
            motion.step(1f / 60f)
            peak = maxOf(peak, motion.lift.value)
        }
        assertTrue(peak >= 0.975f)
        assertEquals(4f, motion.lens.value)
        assertEquals(0f, motion.lift.value)
        assertEquals(0f, motion.jelly.value)
        assertTrue(!motion.anyActive())
    }

    @Test
    fun cancelledDragImmediatelyLowersLensAndReleasesPull() {
        val motion = DockMotion(initialIndex = 1, count = 3)
        motion.pointAt(1.4f, 1)
        repeat(60) { motion.step(1f / 60f) }
        assertTrue(motion.lens.value > 1f)
        assertTrue(motion.parallax[1].value > 0f)
        assertEquals(0f, motion.parallax[0].value)
        motion.press(1)
        motion.drag(2.2f, 8f)
        repeat(30) { motion.step(1f / 60f) }
        motion.cancelPress()
        assertEquals(0f, motion.lift.value)
        repeat(240) { motion.step(1f / 60f) }
        assertEquals(1f, motion.lens.value)
        assertEquals(0f, motion.stretch.value)
        assertEquals(0f, motion.hoverShow.value)
        assertTrue(!motion.anyActive())
    }

    @Test
    fun stiffTouchGlowRisesSmoothlyAt60Hz() {
        val spring = DockSpring(0f)
        spring.to(1f, stiffness = 4000f, dampingRatio = 1f)

        repeat(60) {
            val previous = spring.value
            spring.step(1f / 60f)
            assertTrue(spring.value in previous..1f)
        }

        assertEquals(1f, spring.value)
        assertTrue(!spring.active)
    }

    @Test
    fun retargetKeepsVelocityAndMovesTowardNewTarget() {
        val spring = DockSpring(0f)
        spring.to(1f, stiffness = 1024f, dampingRatio = 0.9f)
        repeat(12) { spring.step(1f / 60f) }
        val velocityBeforeRetarget = spring.velocity
        assertTrue(velocityBeforeRetarget > 0f)

        spring.to(2f, stiffness = 1024f, dampingRatio = 0.9f)
        assertEquals(velocityBeforeRetarget, spring.velocity)
        val valueBeforeStep = spring.value
        spring.step(1f / 60f)
        assertTrue(spring.value > valueBeforeStep)
    }

    @Test
    fun jumpToClearsMotion() {
        val spring = DockSpring(0f)
        spring.to(1f, stiffness = 1024f, dampingRatio = 0.9f)
        spring.step(1f / 60f)
        spring.jumpTo(3f)

        assertEquals(3f, spring.value)
        assertEquals(3f, spring.target)
        assertEquals(0f, spring.velocity)
        assertEquals(0f, spring.acceleration)
        assertTrue(!spring.active)
    }
}
