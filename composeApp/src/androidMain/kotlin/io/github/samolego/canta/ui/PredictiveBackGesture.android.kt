package io.github.samolego.canta.ui

import android.content.Context
import android.content.ContextWrapper
import android.os.Build
import android.window.BackEvent
import android.window.OnBackAnimationCallback
import android.window.OnBackInvokedDispatcher
import androidx.activity.BackEventCompat
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedDispatcher
import androidx.annotation.RequiresApi
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

@Composable
internal actual fun PredictiveBackGesture(
    enabled: Boolean,
    preview: BackPreview,
    canHandleBack: () -> Boolean,
    onPreviewStart: () -> Unit,
) {
    val context = LocalContext.current
    val activity = remember(context) { context.findComponentActivity() } ?: return
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
        PredictiveBackGestureApi34(activity, enabled, preview, canHandleBack, onPreviewStart)
    }
}

/** API 34 supplies the actual finger coordinates and swipe edge used by V3ray's card geometry. */
@Suppress("VisibleForTests")
@RequiresApi(Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
@Composable
private fun PredictiveBackGestureApi34(
    activity: ComponentActivity,
    enabled: Boolean,
    preview: BackPreview,
    canHandleBack: () -> Boolean,
    onPreviewStart: () -> Unit,
) {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val dispatcher = activity.onBackPressedDispatcher
    val systemDispatcher = activity.onBackInvokedDispatcher
    val scope = rememberCoroutineScope()
    val canHandle by rememberUpdatedState(canHandleBack)
    val beginPreview by rememberUpdatedState(onPreviewStart)

    var resetJob by remember(preview) { mutableStateOf<Job?>(null) }
    var settleJob by remember(preview) { mutableStateOf<Job?>(null) }
    var pendingBack by remember(preview) { mutableStateOf(false) }
    var forwardedGesture by remember(preview) { mutableStateOf(false) }

    DisposableEffect(lifecycle, preview, dispatcher) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) {
                resetJob?.cancel()
                settleJob?.cancel()
                if (pendingBack) {
                    pendingBack = false
                    forwardedGesture = false
                    dispatcher.onBackPressed()
                } else if (forwardedGesture) {
                    forwardedGesture = false
                    dispatcher.cancelPredictiveBack()
                }
                preview.clear()
            }
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }

    DisposableEffect(activity, dispatcher, systemDispatcher, enabled, preview) {
        if (!enabled) {
            onDispose { }
        } else {
            @Suppress("VisibleForTests")
            fun dispatchStarted(event: BackEventCompat) = dispatcher.dispatchOnBackStarted(event)

            @Suppress("VisibleForTests")
            fun dispatchProgressed(event: BackEventCompat) = dispatcher.dispatchOnBackProgressed(event)

            @Suppress("VisibleForTests")
            fun dispatchCancelled() = dispatcher.dispatchOnBackCancelled()

            fun clearAfterCommit() {
                scope.launch {
                    // Let NavHost consume the commit and resolve the no-second-animation transition.
                    withFrameNanos { }
                    withFrameNanos { }
                    preview.clear()
                }
            }

            fun completePendingBack() {
                if (!pendingBack) return
                settleJob?.cancel()
                pendingBack = false
                forwardedGesture = false
                preview.hasCommitted = true
                dispatcher.onBackPressed()
                clearAfterCommit()
            }

            fun flushPendingBack() {
                if (!pendingBack) return
                settleJob?.cancel()
                completePendingBack()
            }

            var touchStartX = 0f
            var touchStartY = 0f
            var verticalStart = 0f
            var dragStart = 0f

            val callback = object : OnBackAnimationCallback {
                override fun onBackStarted(backEvent: BackEvent) {
                    flushPendingBack()
                    if (!preview.hasCommitted && canHandle() &&
                        (backEvent.swipeEdge == BackEvent.EDGE_LEFT || backEvent.swipeEdge == BackEvent.EDGE_RIGHT)
                    ) {
                        resetJob?.cancel()
                        if (!preview.visible || preview.edge != backEvent.swipeEdge) preview.resetMotion()
                        preview.exit = 0f
                        touchStartX = backEvent.touchX
                        touchStartY = backEvent.touchY
                        verticalStart = preview.verticalDrag
                        preview.edge = backEvent.swipeEdge
                        preview.trackingGesture = true
                        dragStart = preview.progress
                        beginPreview()
                        preview.visible = true
                    }
                    forwardedGesture = true
                    dispatchStarted(BackEventCompat(backEvent))
                }

                override fun onBackProgressed(backEvent: BackEvent) {
                    if (preview.trackingGesture) {
                        preview.progress = backDragFraction(
                            touchStartX,
                            backEvent.touchX,
                            preview.widthPx,
                            fromRight = preview.edge == BACK_EDGE_RIGHT,
                            initialFraction = dragStart,
                        )
                        preview.verticalDrag = backVerticalDragFraction(
                            touchStartY,
                            backEvent.touchY,
                            preview.heightPx,
                            verticalStart,
                        )
                    }
                    if (forwardedGesture) dispatchProgressed(BackEventCompat(backEvent))
                }

                override fun onBackCancelled() {
                    if (forwardedGesture) dispatchCancelled()
                    forwardedGesture = false
                    if (!preview.trackingGesture) return
                    preview.trackingGesture = false
                    resetJob?.cancel()
                    resetJob = scope.launch {
                        val startX = preview.progress
                        val startY = preview.verticalDrag
                        animate(
                            1f,
                            0f,
                            animationSpec = tween(180, easing = LinearOutSlowInEasing),
                        ) { value, _ ->
                            preview.progress = startX * value
                            preview.verticalDrag = startY * value
                        }
                        preview.clear()
                    }
                }

                override fun onBackInvoked() {
                    if (pendingBack) {
                        completePendingBack()
                        return
                    }
                    if (preview.hasCommitted) return
                    val showedPreview = preview.visible &&
                        (preview.trackingGesture || preview.progress > 0f || preview.verticalDrag != 0f)
                    preview.trackingGesture = false
                    if (!showedPreview) {
                        forwardedGesture = false
                        preview.clear()
                        dispatcher.onBackPressed()
                        return
                    }

                    pendingBack = true
                    settleJob?.cancel()
                    settleJob = scope.launch {
                        animate(
                            0f,
                            1f,
                            animationSpec = tween(280, easing = FastOutSlowInEasing),
                        ) { value, _ -> preview.exit = value }
                        completePendingBack()
                    }
                }
            }

            systemDispatcher.registerOnBackInvokedCallback(
                OnBackInvokedDispatcher.PRIORITY_DEFAULT + 1,
                callback,
            )
            onDispose {
                systemDispatcher.unregisterOnBackInvokedCallback(callback)
                resetJob?.cancel()
                settleJob?.cancel()
                if (pendingBack) {
                    pendingBack = false
                    dispatcher.onBackPressed()
                } else if (forwardedGesture) {
                    dispatcher.cancelPredictiveBack()
                }
                // The effect can be replaced immediately after NavHost pops. Keep the committed
                // state until clearAfterCommit so the card does not animate twice.
                if (!preview.hasCommitted) preview.clear()
            }
        }
    }
}

private tailrec fun Context.findComponentActivity(): ComponentActivity? = when (this) {
    is ComponentActivity -> this
    is ContextWrapper -> baseContext.findComponentActivity()
    else -> null
}

@Suppress("VisibleForTests")
private fun OnBackPressedDispatcher.cancelPredictiveBack() {
    dispatchOnBackCancelled()
}
