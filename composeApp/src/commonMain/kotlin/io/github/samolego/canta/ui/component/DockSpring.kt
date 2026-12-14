package io.github.samolego.canta.ui.component

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.setValue
import kotlin.math.abs
import kotlin.math.sqrt

/** A continuously retargetable spring matching v3ray's DockSpring integration. */
internal class DockSpring(initial: Float) {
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

    val active: Boolean
        get() = abs(target - value) > VALUE_EPSILON || abs(velocity) > VELOCITY_EPSILON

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
    }

    fun step(dt: Float) {
        if (!active) {
            value = target
            velocity = 0f
            acceleration = 0f
            return
        }
        acceleration = stiffness * (target - value) -
            2f * sqrt(stiffness) * dampingRatio * velocity
        velocity += acceleration * dt
        value += velocity * dt
        if (abs(target - value) <= VALUE_EPSILON && abs(velocity) <= VELOCITY_EPSILON) {
            value = target
            velocity = 0f
            acceleration = 0f
        }
    }

    private companion object {
        const val VALUE_EPSILON = 0.0005f
        const val VELOCITY_EPSILON = 0.005f
    }
}
