package io.github.samolego.canta.ui.component

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sign
import kotlin.math.tanh

// Flutter SpringDescription.withDurationAndBounce, with unit mass and non-negative bounce.
private fun DockSpring.animateTo(value: Float, millis: Int, bounce: Float = 0f) {
    val frequency = (2 * PI * 1000 / millis).toFloat()
    to(value, frequency * frequency, 1f - bounce)
}

/** The lens travels in slots, the bar's horizontal pull in pixels. */
internal class DockMotion(initialIndex: Int, count: Int, private val wake: () -> Unit = {}) {
    val lens = DockSpring(initialIndex.toFloat())
    val lift = DockSpring(0f)
    val swell = DockSpring(0f)
    val jelly = DockSpring(0f, rest = 3e-3f)
    val stretch = DockSpring(0f)
    val glow = DockSpring(0f)
    val glowSpread = DockSpring(0f)
    val hover = DockSpring(0f)
    val hoverShow = DockSpring(0f)
    val parallax = List(count) { DockSpring(0f) }

    private val springs = listOf(lens, lift, swell, jelly, stretch, glow, glowSpread, hover, hoverShow) + parallax
    private var selected = initialIndex
    private var pressed = false
    private var dropping = false
    private var hoverIndex: Int? = null

    fun anyActive(): Boolean = springs.any { it.active }

    fun step(dt: Float) {
        val velocity = lens.velocity
        val braking = maxOf(0f, -lens.acceleration * sign(velocity))
        val deformation = 0.2f * tanh(abs(velocity) / 3f) - 0.15f * tanh(braking / 25f)
        jelly.to(deformation, 100f, 0.4f)
        for (spring in springs) spring.step(dt)
        // Even a quick tap must reach full lift and arrive before the lens starts to drop.
        if (dropping && lift.value >= 0.975f && abs(lens.target - lens.value) <= 0.04f) {
            dropping = false
            lift.animateTo(0f, 250)
        }
    }

    private fun rest(): Float = if (hoverIndex == selected) hover.target else selected.toFloat()

    fun select(index: Int) {
        selected = index
        if (!pressed && lens.target != rest()) {
            lens.animateTo(rest(), 400, 0.15f)
            wake()
        }
    }

    fun pointAt(position: Float, index: Int) {
        if (pressed) return
        hoverIndex = index
        val target = index + (position - index) * 0.2f
        if (hoverShow.value == 0f && hoverShow.target == 0f) hover.jumpTo(target)
        hover.animateTo(target, 260, 0.18f)
        hoverShow.animateTo(1f, 200)
        for ((slot, spring) in parallax.withIndex()) {
            val delta = position - slot
            spring.animateTo(if (abs(delta) <= 0.5f) delta * 0.1f else 0f, 260, 0.18f)
        }
        // A mouse release can report hover before the new route has reached the dock.
        if (!dropping && lens.target != rest()) lens.animateTo(rest(), 260, 0.18f)
        swell.animateTo(0.4f, 500, 0.32f)
        wake()
    }

    fun leave() {
        if (hoverIndex == null) return
        hoverIndex = null
        hoverShow.animateTo(0f, 200)
        for (spring in parallax) spring.animateTo(0f, 260, 0.18f)
        lens.animateTo(selected.toFloat(), 260, 0.18f)
        swell.animateTo(0f, 500, 0.32f)
        wake()
    }

    fun press(index: Int) {
        leave()
        pressed = true
        dropping = false
        glowSpread.jumpTo(0f)
        glow.animateTo(1f, 100)
        swell.to(1f, 311f, 0.593f)
        lift.animateTo(1f, 250)
        lens.animateTo(index.toFloat(), 400, 0.15f)
        wake()
    }

    fun drag(position: Float, pull: Float) {
        stretch.animateTo(pull, 120)
        lens.to(position, 1024f, 0.9f)
        wake()
    }

    fun release(index: Int = selected) {
        if (!pressed) return
        pressed = false
        dropping = true
        lens.animateTo(index.toFloat(), 400, 0.15f)
        swell.to(0f, 311f, 0.593f)
        stretch.to(0f, 311f, 0.593f)
        glow.animateTo(0f, 500)
        glowSpread.animateTo(1f, 500)
        wake()
    }

    fun cancelPress() {
        if (!pressed) return
        pressed = false
        dropping = false
        lift.jumpTo(0f)
        lens.animateTo(rest(), 260, 0.18f)
        swell.animateTo(0f, 311, 0.593f)
        stretch.animateTo(0f, 311, 0.593f)
        glow.animateTo(0f, 500)
        glowSpread.animateTo(1f, 500)
        wake()
    }
}
