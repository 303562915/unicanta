package io.github.samolego.canta.ui.component

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlin.math.sqrt

@Composable
internal actual fun BarSlotMotionEffect(state: BarSlotMotionState, onWake: () -> Unit) {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val currentOnWake = rememberUpdatedState(onWake)

    DisposableEffect(context, lifecycle, state) {
        val manager = context.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
        val sensor = manager?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
        if (manager == null || sensor == null) {
            onDispose { }
        } else {
            var registered = false
            var gravityX = 0f
            var gravityY = 0f
            var gravityZ = 0f
            var gravityInitialized = false
            var referenceGravityX = 0f
            var referenceGravityY = 0f
            var filteredX = 0f
            var filteredY = 0f
            val listener = object : SensorEventListener {
                override fun onSensorChanged(event: SensorEvent) {
                    if (!gravityInitialized) {
                        gravityX = event.values[0]
                        gravityY = event.values[1]
                        gravityZ = event.values[2]
                        referenceGravityX = gravityX
                        referenceGravityY = gravityY
                        gravityInitialized = true
                    }
                    val alpha = 0.82f
                    gravityX = alpha * gravityX + (1f - alpha) * event.values[0]
                    gravityY = alpha * gravityY + (1f - alpha) * event.values[1]
                    gravityZ = alpha * gravityZ + (1f - alpha) * event.values[2]
                    // Treat the phone pose at subscription start as the tray's level reference,
                    // so normal portrait-hold gravity does not constantly pull balls upward/downward.
                    val tiltX = (-(gravityX - referenceGravityX) / SensorManager.GRAVITY_EARTH).coerceIn(-1f, 1f)
                    val tiltY = ((gravityY - referenceGravityY) / SensorManager.GRAVITY_EARTH).coerceIn(-2f, 2f)
                    filteredX = filteredX * 0.68f + tiltX * 0.32f
                    filteredY = filteredY * 0.68f + tiltY * 0.32f
                    val shakeX = event.values[0] - gravityX
                    val shakeY = event.values[1] - gravityY
                    val shakeZ = event.values[2] - gravityZ
                    val shake = (sqrt(shakeX * shakeX + shakeY * shakeY + shakeZ * shakeZ) / 16f).coerceIn(0f, 1f)
                    if (state.update(filteredX, filteredY, shakeX, shakeY, shakeZ, shake)) currentOnWake.value()
                }

                override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
            }
            fun startListening() {
                if (!registered) registered = manager.registerListener(listener, sensor, SensorManager.SENSOR_DELAY_GAME)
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
