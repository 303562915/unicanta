package io.github.samolego.canta.ui.component

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.view.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlin.math.exp

@Composable
internal actual fun BarSlotMotionEffect(state: BarSlotMotionState, onWake: () -> Unit) {
    val context = LocalContext.current
    val view = LocalView.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val currentOnWake = rememberUpdatedState(onWake)

    DisposableEffect(context, view, lifecycle, state) {
        val manager = context.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
        val accelerometer = manager?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
        if (manager == null || accelerometer == null) {
            onDispose { }
        } else {
            val gravitySensor = manager.getDefaultSensor(Sensor.TYPE_GRAVITY)
            val gyroscope = manager.getDefaultSensor(Sensor.TYPE_GYROSCOPE)
            var registered = false
            var haveGravitySensorSample = false
            var gravityInitialized = false
            var gravityX = 0f
            var gravityY = 0f
            var gravityZ = 0f
            var referenceGravityScreenX = Float.NaN
            var referenceGravityScreenY = Float.NaN
            var lastAccelerationTime = 0L
            var lastGyroTime = 0L
            var lastRawOmega = 0f
            var filteredOmega = 0f
            var filteredAlpha = 0f

            // Android sensor coordinates follow the natural device orientation. Rotate x/y into
            // the displayed screen plane; z remains the screen-normal component.
            fun screenVector(x: Float, y: Float): Pair<Float, Float> = when (view.display?.rotation) {
                Surface.ROTATION_90 -> y to -x
                Surface.ROTATION_180 -> -x to -y
                Surface.ROTATION_270 -> -y to x
                else -> x to y
            }

            val listener = object : SensorEventListener {
                override fun onSensorChanged(event: SensorEvent) {
                    when (event.sensor.type) {
                        Sensor.TYPE_GRAVITY -> {
                            // Android TYPE_GRAVITY matches the accelerometer's apparent support vector
                            // at rest; negate it to get physical acceleration toward Earth's center.
                            gravityX = -event.values[0]
                            gravityY = -event.values[1]
                            gravityZ = -event.values[2]
                            gravityInitialized = true
                            val screenGravity = screenVector(
                                gravityX / SensorManager.GRAVITY_EARTH,
                                gravityY / SensorManager.GRAVITY_EARTH,
                            )
                            if (!haveGravitySensorSample) {
                                // Capture the visible starting pose to detect relative tilt, but keep
                                // the absolute gravity vector for actual force integration.
                                referenceGravityScreenX = screenGravity.first
                                referenceGravityScreenY = screenGravity.second
                            }
                            haveGravitySensorSample = true
                            if (state.updateOrientation(
                                    gravityX / SensorManager.GRAVITY_EARTH,
                                    gravityY / SensorManager.GRAVITY_EARTH,
                                    event.timestamp,
                                )
                            ) {
                                currentOnWake.value()
                            }
                        }

                        Sensor.TYPE_GYROSCOPE -> {
                            val omega = event.values[2].coerceIn(-8f, 8f)
                            if (lastGyroTime == 0L) {
                                lastRawOmega = omega
                                filteredOmega = omega
                            } else {
                                val dt = ((event.timestamp - lastGyroTime) / 1_000_000_000f)
                                    .coerceIn(0.001f, 0.1f)
                                val smoothing = (1.0 - exp((-dt / 0.06f).toDouble())).toFloat()
                                val alpha = ((omega - lastRawOmega) / dt).coerceIn(-60f, 60f)
                                filteredOmega += (omega - filteredOmega) * smoothing
                                filteredAlpha += (alpha - filteredAlpha) * smoothing
                                lastRawOmega = omega
                            }
                            lastGyroTime = event.timestamp
                            if (state.updateRotation(filteredOmega, filteredAlpha)) currentOnWake.value()
                        }

                        Sensor.TYPE_ACCELEROMETER -> {
                            val x = event.values[0]
                            val y = event.values[1]
                            val z = event.values[2]
                            if (!gravityInitialized) {
                                // Accelerometer reports specific force. At rest, gravity points
                                // opposite the reported acceleration, so negate it for this fallback.
                                gravityX = -x
                                gravityY = -y
                                gravityZ = -z
                                gravityInitialized = true
                            } else if (!haveGravitySensorSample) {
                                // Fallback gravity low-pass with sensor timestamp, not frame time.
                                val dt = if (lastAccelerationTime == 0L) 0.02f else
                                    ((event.timestamp - lastAccelerationTime) / 1_000_000_000f)
                                        .coerceIn(0.001f, 0.1f)
                                val keep = exp((-dt / 0.14f).toDouble()).toFloat()
                                gravityX = keep * gravityX - (1f - keep) * x
                                gravityY = keep * gravityY - (1f - keep) * y
                                gravityZ = keep * gravityZ - (1f - keep) * z
                            }
                            lastAccelerationTime = event.timestamp

                            val g = SensorManager.GRAVITY_EARTH
                            if (!haveGravitySensorSample && state.updateOrientation(
                                    gravityX / g,
                                    gravityY / g,
                                    event.timestamp,
                                )
                            ) {
                                currentOnWake.value()
                            }
                            val gravityScreen = screenVector(gravityX / g, gravityY / g)
                            if (referenceGravityScreenX.isNaN()) {
                                referenceGravityScreenX = gravityScreen.first
                                referenceGravityScreenY = gravityScreen.second
                            }
                            // Specific force f = a - g, hence linear acceleration a = f + g.
                            val linearScreen = screenVector((x + gravityX) / g, (y + gravityY) / g)
                            val relativeTiltX = (gravityScreen.first - referenceGravityScreenX).coerceIn(-2f, 2f)
                            val relativeTiltY = (gravityScreen.second - referenceGravityScreenY).coerceIn(-2f, 2f)
                            if (state.updateAcceleration(
                                    gravityX = gravityScreen.first,
                                    gravityY = gravityScreen.second,
                                    linearX = linearScreen.first,
                                    linearY = linearScreen.second,
                                    linearZ = (z + gravityZ) / g,
                                    relativeTiltX = relativeTiltX,
                                    relativeTiltY = relativeTiltY,
                                )
                            ) {
                                currentOnWake.value()
                            }
                        }
                    }
                }

                override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
            }

            fun startListening() {
                if (registered) return
                state.reset()
                haveGravitySensorSample = false
                gravityInitialized = false
                referenceGravityScreenX = Float.NaN
                referenceGravityScreenY = Float.NaN
                lastAccelerationTime = 0L
                lastGyroTime = 0L
                lastRawOmega = 0f
                filteredOmega = 0f
                filteredAlpha = 0f
                registered = manager.registerListener(listener, accelerometer, SensorManager.SENSOR_DELAY_GAME)
                gravitySensor?.let { manager.registerListener(listener, it, SensorManager.SENSOR_DELAY_GAME) }
                gyroscope?.let { manager.registerListener(listener, it, SensorManager.SENSOR_DELAY_GAME) }
                currentOnWake.value()
            }

            fun stopListening() {
                manager.unregisterListener(listener)
                registered = false
                haveGravitySensorSample = false
                gravityInitialized = false
                state.reset()
            }

            val observer = LifecycleEventObserver { _, event ->
                when (event) {
                    Lifecycle.Event.ON_RESUME -> startListening()
                    Lifecycle.Event.ON_PAUSE -> stopListening()
                    else -> Unit
                }
            }
            lifecycle.addObserver(observer)
            if (lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) startListening()
            onDispose {
                lifecycle.removeObserver(observer)
                stopListening()
            }
        }
    }
}
