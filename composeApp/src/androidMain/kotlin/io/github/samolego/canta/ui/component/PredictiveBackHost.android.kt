package io.github.samolego.canta.ui.component

import androidx.activity.BackEventCompat
import androidx.activity.OnBackPressedCallback
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer

@Composable
actual fun PredictiveBackHost(
    enabled: Boolean,
    onBack: () -> Unit,
    content: @Composable () -> Unit
) {
    val progress = remember { mutableFloatStateOf(0f) }
    val currentOnBack = rememberUpdatedState(onBack)
    val currentEnabled = rememberUpdatedState(enabled)
    val dispatcher = LocalOnBackPressedDispatcherOwner.current?.onBackPressedDispatcher

    val callback = remember(dispatcher) {
        object : OnBackPressedCallback(false) {
            override fun handleOnBackStarted(backEvent: BackEventCompat) = Unit

            override fun handleOnBackProgressed(backEvent: BackEventCompat) {
                // Follow the finger: the system reports 0..1 as the gesture moves, so snap to it
                // instead of tweening, which would lag behind the touch.
                progress.floatValue = backEvent.progress.coerceIn(0f, 1f)
            }

            override fun handleOnBackPressed() {
                // The gesture crossed the commit threshold: the page has already slid away, so
                // reset and hand off to the navigation stack.
                progress.floatValue = 0f
                currentOnBack.value()
            }

            override fun handleOnBackCancelled() {
                // Released below the threshold (or dragged back): spring the page back in place.
                progress.floatValue = 0f
            }
        }
    }

    DisposableEffect(dispatcher, callback) {
        dispatcher?.addCallback(callback)
        onDispose { callback.remove() }
    }

    // The switch flips while the page is composed, so keep the callback's enabled flag in sync
    // without re-registering (which would drop an in-flight gesture).
    SideEffect { callback.isEnabled = currentEnabled.value }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val widthPx = constraints.maxWidth.toFloat()
        Box(
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    val p = progress.floatValue.coerceIn(0f, 1f)
                    val scale = 1f - p * 0.08f
                    scaleX = scale
                    scaleY = scale
                    translationX = widthPx * 0.25f * p
                }
        ) {
            content()
        }
    }
}
