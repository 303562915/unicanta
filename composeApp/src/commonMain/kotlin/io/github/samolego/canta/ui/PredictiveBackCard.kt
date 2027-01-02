package io.github.samolego.canta.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.dp
import androidx.navigation.NavBackStackEntry
import kotlin.math.roundToInt

/** Shared gesture state: Android supplies real back-event coordinates; other targets no-op. */
internal class BackPreview {
    var progress by mutableFloatStateOf(0f)
    var exit by mutableFloatStateOf(0f)
    var verticalDrag by mutableFloatStateOf(0f)
    var hasCommitted by mutableStateOf(false)
    var widthPx by mutableIntStateOf(0)
    var heightPx by mutableIntStateOf(0)
    var trackingGesture by mutableStateOf(false)
    var edge by mutableIntStateOf(BACK_EDGE_LEFT)
    var visible by mutableStateOf(false)
    var foregroundEntry by mutableStateOf<NavBackStackEntry?>(null)
    var backgroundEntry by mutableStateOf<NavBackStackEntry?>(null)

    private var cornerKey = 0
    private var cornerShape: Shape = RoundedCornerShape(0.dp)

    fun outline(progress: Float): Shape {
        val halfDp = (backCardCornerDp(progress) * 2f).roundToInt()
        if (halfDp != cornerKey) {
            cornerKey = halfDp
            cornerShape = RoundedCornerShape((halfDp * 0.5f).dp)
        }
        return cornerShape
    }

    fun resetMotion() {
        progress = 0f
        verticalDrag = 0f
        exit = 0f
    }

    fun clear() {
        resetMotion()
        visible = false
        trackingGesture = false
        hasCommitted = false
        foregroundEntry = null
        backgroundEntry = null
    }
}

internal const val BACK_EDGE_LEFT = 0
internal const val BACK_EDGE_RIGHT = 1

@Composable
internal expect fun PredictiveBackGesture(
    enabled: Boolean,
    preview: BackPreview,
    canHandleBack: () -> Boolean,
    onPreviewStart: () -> Unit,
)

/** Normalize actual finger travel to V3ray's card-shaping range, not system trigger progress. */
internal fun backDragFraction(
    startX: Float,
    touchX: Float,
    widthPx: Int,
    fromRight: Boolean,
    initialFraction: Float = 0f,
): Float {
    if (widthPx <= 0 || !startX.isFinite() || !touchX.isFinite()) return initialFraction
    val travel = if (fromRight) startX - touchX else touchX - startX
    return (initialFraction + travel / (widthPx * 0.32f)).coerceIn(0f, 1f / 0.32f)
}

internal fun backVerticalDragFraction(
    startY: Float,
    touchY: Float,
    heightPx: Int,
    initial: Float = 0f,
): Float {
    if (heightPx <= 0 || !startY.isFinite() || !touchY.isFinite()) return initial
    return (initial + 0.86f * (touchY - startY) / heightPx).coerceIn(-0.48f, 0.48f)
}

internal fun predictiveBackTranslationFraction(progress: Float, exit: Float, fromRight: Boolean): Float {
    val direction = if (fromRight) -1f else 1f
    val p = progress.coerceAtMost(1f)
    val beyondCard = progress - p
    val drag = p * (0.07f + 0.15f * p * p) + beyondCard * (0.52f - 0.076f * beyondCard)
    return direction * (drag + (1f - drag) * exit)
}

internal fun backCardDrag(horizontal: Float, vertical: Float): Float =
    maxOf(horizontal, kotlin.math.abs(vertical) * 2f).coerceAtMost(1f)

internal fun backCardProgress(drag: Float, exit: Float): Float {
    val p = drag.coerceIn(0f, 1f)
    return p + (1f - p) * exit
}

internal fun backCardScale(progress: Float): Float = 1f - 0.15f * progress

internal fun backCardCornerDp(progress: Float): Float = 48f * progress

internal fun Modifier.backPreviewBounds(preview: BackPreview): Modifier = onSizeChanged {
    preview.widthPx = it.width
    preview.heightPx = it.height
}

internal fun Modifier.backPreviewForeground(preview: BackPreview): Modifier = graphicsLayer {
    val p = preview.progress
    val exit = preview.exit
    val fromRight = preview.edge == BACK_EDGE_RIGHT
    val card = backCardProgress(backCardDrag(p, preview.verticalDrag), exit)
    scaleX = backCardScale(card)
    scaleY = scaleX
    transformOrigin = TransformOrigin.Center
    translationX = size.width * predictiveBackTranslationFraction(p, exit, fromRight)
    translationY = size.height * preview.verticalDrag
    clip = card > 0f
    if (clip) shape = preview.outline(card)
}

/** Draw the same dimming layer over the revealed destination and block taps during the gesture. */
@Composable
internal fun BackPreviewScrim(preview: BackPreview) {
    Box(
        Modifier
            .fillMaxSize()
            .drawBehind {
                val p = backCardProgress(backCardDrag(preview.progress, preview.verticalDrag), preview.exit)
                val alpha = 0.32f * (p * 8f).coerceAtMost(1f) * (1f - preview.exit)
                if (alpha > 0f) drawRect(Color.Black, alpha = alpha)
            }
            .pointerInput(Unit) {
                awaitPointerEventScope {
                    while (true) {
                        awaitPointerEvent(PointerEventPass.Initial).changes.forEach { it.consume() }
                    }
                }
            }
    )
}

/** Keep real NavHost entries underneath and move only the gesture's outgoing destination. */
@Composable
internal fun BackPreviewDestination(
    entry: NavBackStackEntry,
    preview: BackPreview,
    content: @Composable () -> Unit,
) {
    val isForeground = preview.visible && preview.foregroundEntry === entry
    val isBackground = preview.visible && preview.backgroundEntry === entry
    val foregroundModifier = if (isForeground) {
        Modifier.backPreviewForeground(preview).background(MaterialTheme.colorScheme.surface)
    } else {
        Modifier
    }

    Box(Modifier.fillMaxSize().then(foregroundModifier)) {
        content()
        if (isBackground) BackPreviewScrim(preview)
    }
}
