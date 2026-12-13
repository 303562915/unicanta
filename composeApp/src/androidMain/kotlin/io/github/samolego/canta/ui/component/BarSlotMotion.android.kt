package io.github.samolego.canta.ui.component

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.SystemClock
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner

@Composable
internal actual fun BarSlotMotionEffect(onShake: () -> Unit) {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val currentOnShake = rememberUpdatedState(onShake)

    DisposableEffect(context, lifecycle) {
        val manager = context.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
        val sensor = manager?.getDefaultSensor(Sensor.TYPE_LINEAR_ACCELERATION)
            ?: manager?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
        if (manager == null || sensor == null) {
            onDispose { }
        } else {
            var registered = false
            var gravityX = 0f
            var gravityY = 0f
            var gravityZ = 0f
            var lastShakeAt = 0L
            val listener = object : SensorEventListener {
                override fun onSensorChanged(event: SensorEvent) {
                    val acceleration = event.values
                    val (x, y, z) = if (sensor.type == Sensor.TYPE_ACCELEROMETER) {
                        val smoothing = 0.86f
                        gravityX = smoothing * gravityX + (1f - smoothing) * acceleration[0]
                        gravityY = smoothing * gravityY + (1f - smoothing) * acceleration[1]
                        gravityZ = smoothing * gravityZ + (1f - smoothing) * acceleration[2]
                        Triple(
                            acceleration[0] - gravityX,
                            acceleration[1] - gravityY,
                            acceleration[2] - gravityZ,
                        )
                    } else {
                        Triple(acceleration[0], acceleration[1], acceleration[2])
                    }
                    val magnitude = kotlin.math.sqrt(x * x + y * y + z * z)
                    val now = SystemClock.elapsedRealtime()
                    if (magnitude > SHAKE_THRESHOLD && now - lastShakeAt > SHAKE_COOLDOWN_MS) {
                        lastShakeAt = now
                        currentOnShake.value()
                    }
                }

                override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
            }

            fun startListening() {
                if (!registered) {
                    registered = manager.registerListener(listener, sensor, SensorManager.SENSOR_DELAY_GAME)
                }
            }

            fun stopListening() {
                if (registered) {
                    manager.unregisterListener(listener)
                    registered = false
                }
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

private const val SHAKE_THRESHOLD = 2.8f
private const val SHAKE_COOLDOWN_MS = 750L
