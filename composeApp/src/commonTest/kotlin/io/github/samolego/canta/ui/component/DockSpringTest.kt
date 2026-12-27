package io.github.samolego.canta.ui.component

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class DockSpringTest {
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
