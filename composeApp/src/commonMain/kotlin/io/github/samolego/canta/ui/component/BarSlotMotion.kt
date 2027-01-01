package io.github.samolego.canta.ui.component

import androidx.compose.runtime.Composable
import kotlin.concurrent.Volatile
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
    @Volatile private var orientationProgress = 0f
    private var horizontalSinceNanos = 0L
    private var notifiedProgress = 0f

    /** True after the phone has been held sideways for three seconds. */
    val motionActive: Boolean get() = landscapeActive
    val tiltProgress: Float get() = orientationProgress

    /**
     * Arms motion after three seconds near the 90-degree sideways pose. Returning upright or flat
     * stops immediately. Progress changes wake the preview so its countdown bar remains visible.
     */
    fun updateOrientation(gravityX: Float, gravityY: Float, timestampNanos: Long): Boolean {
        val x = abs(gravityX)
        val y = abs(gravityY)
        val sideways = if (horizontalSinceNanos == 0L && !landscapeActive) {
            x >= HORIZONTAL_START_G && y <= HORIZONTAL_START_AXIS_G
        } else {
            // Hysteresis keeps normal hand wobble from resetting the three-second countdown.
            x >= HORIZONTAL_KEEP_G && y <= HORIZONTAL_KEEP_AXIS_G
        }
        val wasActive = landscapeActive
        val oldProgress = orientationProgress
        if (!sideways) {
            horizontalSinceNanos = 0L
            landscapeActive = false
            orientationProgress = 0f
        } else if (landscapeActive) {
            orientationProgress = 1f
        } else {
            if (horizontalSinceNanos == 0L) horizontalSinceNanos = timestampNanos
            val elapsed = (timestampNanos - horizontalSinceNanos).coerceAtLeast(0L)
            orientationProgress = (elapsed.toFloat() / HOLD_NANOS).coerceIn(0f, 1f)
            if (orientationProgress >= 1f) landscapeActive = true
        }
        val progressChanged = abs(orientationProgress - notifiedProgress) >= PROGRESS_WAKE_STEP ||
            (oldProgress > 0f && orientationProgress == 0f)
        if (progressChanged) notifiedProgress = orientationProgress
        return wasActive != landscapeActive || progressChanged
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
        orientationProgress = 0f
        horizontalSinceNanos = 0L
        notifiedProgress = 0f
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
        const val HORIZONTAL_START_G = 0.94f
        const val HORIZONTAL_START_AXIS_G = 0.34f
        const val HORIZONTAL_KEEP_G = 0.95f
        const val HORIZONTAL_KEEP_AXIS_G = 0.31f
        const val HOLD_NANOS = 3_000_000_000L
        const val PROGRESS_WAKE_STEP = 0.02f
    }
}

/** Lifecycle-bound Android sensor bridge; other targets intentionally remain inert. */
@Composable
internal expect fun BarSlotMotionEffect(state: BarSlotMotionState, onWake: () -> Unit)
