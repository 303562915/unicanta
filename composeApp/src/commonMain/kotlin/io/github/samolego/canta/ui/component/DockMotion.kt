package io.github.samolego.canta.ui.component

/**
 * dock 的所有弹簧：lens 是选中位置（单位：格），lift 是镜片抬升，swell 是整条底栏按下放大，
 * jelly 是镜片随速度的拉伸/压扁，stretch 是拖过两端时底栏的橡皮筋，glow/glowSpread 是触摸光。
 */
internal class DockMotion(initialLens: Float, private val onWake: () -> Unit = {}) {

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
