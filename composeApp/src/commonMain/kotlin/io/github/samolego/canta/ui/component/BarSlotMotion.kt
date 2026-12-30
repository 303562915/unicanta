package io.github.samolego.canta.ui.component

import androidx.compose.runtime.Composable
import kotlin.math.abs
import kotlin.math.sqrt

/** Latest sensor values live outside Compose snapshot state; only physics poses are frame state. */
internal class BarSlotMotionState {
    @Volatile private var gravityX = 0f
    @Volatile private var gravityY = 0f
    @Volatile private var linearX = 0f
    @Volatile private var linearY = 0f
    @Volatile private var angularVelocityZ = 0f
    @Volatile private var angularAccelerationZ = 0f
    @Volatile private var relativeTiltX = 0f
    @Volatile private var relativeTiltY = 0f
    @Volatile private var shakePulse = 0f
    @Volatile private var shakeMagnitude = 0f
    @Volatile private var landscapeActive = false
    private var horizontalSinceNanos = 0L

    /** True after the phone has been held sideways for three seconds. */
    val motionActive: Boolean get() = landscapeActive

    /**
     * Arms motion after three seconds near the 90-degree sideways pose. Returning toward upright
     * (or laying the phone flat) leaves the range and stops it immediately.
     * Returns true only when the active state changes.
     */
    fun updateOrientation(gravityX: Float, gravityY: Float, timestampNanos: Long): Boolean {
        val horizontal = abs(gravityX) >= HORIZONTAL_G && abs(gravityY) <= HORIZONTAL_AXIS_G
        val wasActive = landscapeActive
        if (!horizontal) {
            horizontalSinceNanos = 0L
            landscapeActive = false
        } else {
            if (horizontalSinceNanos == 0L) horizontalSinceNanos = timestampNanos
            if (!landscapeActive && timestampNanos - horizontalSinceNanos >= HOLD_NANOS) {
                landscapeActive = true
            }
        }
        return wasActive != landscapeActive
    }

    private var previousShake = 0f
    private var notifiedGravityX = 0f
    private var notifiedGravityY = 0f

    /** Gravity and linear acceleration are normalized to g in the tray frame (x right, y up). */
    fun updateAcceleration(
        gravityX: Float,
        gravityY: Float,
        linearX: Float,
        linearY: Float,
        linearZ: Float,
        relativeTiltX: Float,
        relativeTiltY: Float,
    ): Boolean {
        this.gravityX = gravityX
        this.gravityY = gravityY
        this.linearX = linearX
        this.linearY = linearY
        this.relativeTiltX = relativeTiltX
        this.relativeTiltY = relativeTiltY

        val magnitude = sqrt(linearX * linearX + linearY * linearY + linearZ * linearZ)
        shakeMagnitude = magnitude
        val significantGravity = abs(gravityX - notifiedGravityX) >= 0.02f ||
            abs(gravityY - notifiedGravityY) >= 0.02f
        if (significantGravity) {
            notifiedGravityX = gravityX
            notifiedGravityY = gravityY
        }
        val shakeEdge = magnitude > SHAKE_EDGE_G && previousShake <= SHAKE_EDGE_G
        if (shakeEdge) shakePulse = maxOf(shakePulse, (magnitude / 1.6f).coerceIn(0f, 1f))
        previousShake = magnitude
        return significantGravity || shakeEdge || magnitude > SHAKE_WAKE_G
    }

    /** Angular velocity and acceleration are sensor-derived radians/second and radians/second². */
    fun updateRotation(omegaZ: Float, alphaZ: Float): Boolean {
        angularVelocityZ = omegaZ
        angularAccelerationZ = alphaZ
        return abs(omegaZ) > GYRO_WAKE_RAD || abs(alphaZ) > ANGULAR_WAKE_RAD
    }

    fun frame(): DockMotionFrame = DockMotionFrame(
        gravityX = gravityX,
        gravityY = gravityY,
        linearAccelerationX = linearX,
        linearAccelerationY = linearY,
        angularVelocityZ = angularVelocityZ,
        angularAccelerationZ = angularAccelerationZ,
        relativeTiltX = relativeTiltX,
        relativeTiltY = relativeTiltY,
        linearShakeMagnitude = shakeMagnitude,
        shakePulse = shakePulse,
    )

    fun decayShakePulse(deltaSeconds: Float) {
        shakePulse = (shakePulse - deltaSeconds * SHAKE_PULSE_DECAY).coerceAtLeast(0f)
    }

    fun reset() {
        gravityX = 0f
        gravityY = 0f
        linearX = 0f
        linearY = 0f
        angularVelocityZ = 0f
        angularAccelerationZ = 0f
        relativeTiltX = 0f
        relativeTiltY = 0f
        shakePulse = 0f
        shakeMagnitude = 0f
        landscapeActive = false
        horizontalSinceNanos = 0L
        previousShake = 0f
        notifiedGravityX = 0f
        notifiedGravityY = 0f
    }

    private companion object {
        const val SHAKE_EDGE_G = 0.35f
        const val SHAKE_WAKE_G = 0.08f
        const val GYRO_WAKE_RAD = 0.18f
        const val ANGULAR_WAKE_RAD = 2f
        const val SHAKE_PULSE_DECAY = 1.2f
        const val HORIZONTAL_G = 0.97f
        const val HORIZONTAL_AXIS_G = 0.24f
        const val HOLD_NANOS = 3_000_000_000L
    }
}

/** Lifecycle-bound Android sensor bridge; other targets intentionally remain inert. */
@Composable
internal expect fun BarSlotMotionEffect(state: BarSlotMotionState, onWake: () -> Unit)
