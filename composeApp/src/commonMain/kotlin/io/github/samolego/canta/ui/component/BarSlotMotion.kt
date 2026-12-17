package io.github.samolego.canta.ui.component

import androidx.compose.runtime.Composable
import kotlin.math.abs

/** Latest sensor sample, kept outside Compose state so SENSOR_DELAY_GAME does not recompose the UI. */
internal class BarSlotMotionState {
    @Volatile
    var tiltX: Float = 0f
        private set

    @Volatile
    var tiltY: Float = 0f
        private set

    @Volatile
    var shakePulse: Float = 0f
        private set

    @Volatile
    var pendingShakeImpulse: Float = 0f
        private set

    @Volatile
    var shakeVersion: Int = 0
        private set

    private var previousShake = 0f
    private var notifiedTiltX = 0f
    private var notifiedTiltY = 0f

    /** Updates the latest sample and returns true only when the sleeping physics loop should wake. */
    fun update(x: Float, y: Float, shake: Float): Boolean {
        tiltX = x
        tiltY = y
        val significantTilt = abs(x - notifiedTiltX) >= 0.025f || abs(y - notifiedTiltY) >= 0.025f
        if (significantTilt) {
            notifiedTiltX = x
            notifiedTiltY = y
        }
        val crossedShakeThreshold = shake > 0.24f && previousShake <= 0.24f
        if (crossedShakeThreshold) {
            val impulse = shake.coerceIn(0f, 1f)
            shakePulse = maxOf(shakePulse, impulse)
            pendingShakeImpulse = (pendingShakeImpulse + impulse).coerceAtMost(2f)
            shakeVersion++
        }
        previousShake = shake
        return significantTilt || crossedShakeThreshold
    }

    fun consumeShakeImpulse(): Float = pendingShakeImpulse.also { pendingShakeImpulse = 0f }

    fun decayShakePulse(deltaSeconds: Float) {
        shakePulse = (shakePulse - deltaSeconds * 1.2f).coerceAtLeast(0f)
    }
}

/** Reports normalized device tilt (-1..1) and brief shake impulses. */
@Composable
internal expect fun BarSlotMotionEffect(state: BarSlotMotionState, onWake: () -> Unit)
