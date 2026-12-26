package io.github.samolego.canta.ui.component

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.setValue
import kotlin.math.abs
import kotlin.math.sqrt

/**
 * 从 v3ray 的 `com.v2ray.ang.ui.mobile.compose.glass.DockMotion` 搬来的弹簧。
 *
 * Compose 的 `Animatable` 每次换目标都会以零速度重新开始，而 dock 每帧都在换目标，
 * 拖起来就一顿一顿、不跟手；这里按 Flutter `SpringSimulation` 的半隐式欧拉积分，
 * 换目标时保留当前速度和加速度，所以拖动连续、松手保留手指给的速度。
 */
class DockSpring(initial: Float) {

    var value by mutableFloatStateOf(initial)
        private set
    var target = initial
        private set
    var velocity = 0f
        private set
    var acceleration = 0f
        private set

    private var stiffness = 0f
    private var dampingRatio = 1f

    val active: Boolean
        get() = abs(target - value) > VALUE_EPSILON || abs(velocity) > VELOCITY_EPSILON

    /** 直接落到某个值，不带运动。 */
    fun jumpTo(value: Float) {
        this.value = value
        target = value
        velocity = 0f
        acceleration = 0f
    }

    /** 换目标，但不打断正在进行的运动。 */
    fun to(target: Float, stiffness: Float, dampingRatio: Float) {
        this.target = target
        this.stiffness = stiffness
        this.dampingRatio = dampingRatio
    }

    /** 推进一帧，[dt] 由调用方限制在 1/240..1/60 之间保证积分稳定。 */
    fun step(dt: Float) {
        if (!active) {
            value = target
            velocity = 0f
            acceleration = 0f
            return
        }
        val spring = stiffness * (target - value)
        val damping = 2f * sqrt(stiffness) * dampingRatio * velocity
        acceleration = spring - damping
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

/**
 * dock 的所有弹簧：lens 是选中位置（单位：格），lift 是镜片抬升，swell 是整条底栏按下放大，
 * jelly 是镜片随速度的拉伸/压扁，stretch 是拖过两端时底栏的橡皮筋，glow/glowSpread 是触摸光。
 */
class DockMotion(initialLens: Float, private val onWake: () -> Unit = {}) {

    val lens = DockSpring(initialLens)
    val lift = DockSpring(0f)
    val swell = DockSpring(0f)
    val jelly = DockSpring(0f)
    val stretch = DockSpring(0f)
    val glow = DockSpring(0f)
    val glowSpread = DockSpring(0f)

    private val springs = listOf(lens, lift, swell, jelly, stretch, glow, glowSpread)

    fun anyActive(): Boolean = springs.any { it.active }

    fun step(dt: Float) {
        for (spring in springs) spring.step(dt)
    }

    fun wake() = onWake()
}
