package io.github.samolego.canta.ui.component

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.setValue
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.sqrt

/** A continuously retargetable spring that keeps its velocity when the target changes. */
internal class DockSpring(initial: Float, private val rest: Float = 1e-3f) {
    var value by mutableFloatStateOf(initial)
        private set
    var target: Float = initial
        private set
    var velocity: Float = 0f
        private set
    var acceleration: Float = 0f
        private set

    private var stiffness = 0f
    private var dampingRatio = 1f
    private var restVelocity = 0f

    val active: Boolean
        get() = abs(target - value) > rest || abs(velocity) > restVelocity

    fun jumpTo(value: Float) {
        this.value = value
        target = value
        velocity = 0f
        acceleration = 0f
    }

    fun to(target: Float, stiffness: Float, dampingRatio: Float) {
        this.target = target
        this.stiffness = stiffness
        this.dampingRatio = dampingRatio
        // Prism's unit-mass spring scales the velocity tolerance with its natural frequency.
        restVelocity = rest * sqrt(stiffness)
    }

    fun step(dt: Float) {
        if (!active) {
            value = target
            velocity = 0f
            acceleration = 0f
            return
        }
        // Subdivide a display frame so the stiff touch-glow spring stays stable at 60 Hz.
        val steps = ceil(dt / MAX_STEP_SECONDS).toInt().coerceAtLeast(1)
        val stepSeconds = dt / steps
        val damping = 2f * sqrt(stiffness) * dampingRatio
        var position = value
        repeat(steps) {
            velocity += (stiffness * (target - position) - damping * velocity) * stepSeconds
            position += velocity * stepSeconds
        }
        if (abs(target - position) <= rest && abs(velocity) <= restVelocity) {
            jumpTo(target)
        } else {
            value = position
            acceleration = stiffness * (target - position) - damping * velocity
        }
    }

    private companion object {
        const val MAX_STEP_SECONDS = 1f / 240f
    }
}
