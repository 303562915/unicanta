package io.github.samolego.canta.ui.component

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import io.github.samolego.canta.ui.fl.FlText
import kotlin.math.roundToInt

/**
 * Anchors for the first-run tour on the app list, filled by the screen that owns each area.
 * The overlay itself lives at the app root so it can dim everything, including the bottom bar.
 */
class MainGuideAnchors {
    var search by mutableStateOf<Rect?>(null)
    var checkbox by mutableStateOf<Rect?>(null)
    var fab by mutableStateOf<Rect?>(null)
    var tabs by mutableStateOf<Rect?>(null)
    var disabledTab by mutableStateOf<Rect?>(null)
    var onSearchClicked: (() -> Unit)? = null
}

/** Anchors for the first-run tour on the plans page (device selector + version row). */
class PlanGuideAnchors {
    var deviceTitle by mutableStateOf<Rect?>(null)
    var builds by mutableStateOf<Rect?>(null)
    var switchRow by mutableStateOf<Rect?>(null)
    var onDeviceClicked: (() -> Unit)? = null
}

/**
 * Coach-mark overlay: dims the whole screen, leaves a small spotlight around [anchor] (root
 * coordinates) and shows one tooltip card next to it. The spotlight itself stays click-through so
 * the user can actually tap the highlighted control; the dimmed area swallows taps.
 *
 * [anchor] null means "no spotlight" and the card is centred.
 */
@Composable
fun CoachMarkOverlay(
    anchor: Rect?,
    title: String,
    body: String,
    stepLabel: String?,
    nextLabel: String,
    skipLabel: String?,
    onNext: () -> Unit,
    onSkip: () -> Unit,
    modifier: Modifier = Modifier,
    step: Int = 0,
    total: Int = 0,
    nextEnabled: Boolean = true,
) {
    val density = LocalDensity.current
    val dim = Color.Black.copy(alpha = 0.62f)
    val holePad = 5.dp
    val margin = 16.dp
    val gap = 14.dp

    var overlayOrigin by remember { mutableStateOf(Offset.Zero) }
    var cardHeightPx by remember { mutableStateOf(0) }

    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .onGloballyPositioned { overlayOrigin = it.positionInRoot() },
    ) {
        val screenW = constraints.maxWidth
        val screenH = constraints.maxHeight
        val padPx = with(density) { holePad.toPx() }

        // Bounds arrive in root coordinates; the overlay may itself sit a little inside the root,
        // so shift them to the overlay's own origin before drawing or positioning the card.
        val hole = anchor?.let { raw ->
            Rect(
                raw.left - overlayOrigin.x - padPx,
                raw.top - overlayOrigin.y - padPx,
                raw.right - overlayOrigin.x + padPx,
                raw.bottom - overlayOrigin.y + padPx,
            )
        }?.let {
            Rect(
                it.left.coerceIn(0f, screenW.toFloat()),
                it.top.coerceIn(0f, screenH.toFloat()),
                it.right.coerceIn(0f, screenW.toFloat()),
                it.bottom.coerceIn(0f, screenH.toFloat()),
            )
        }

        if (hole != null) {
            // Border only: the spotlight itself has no pointer-input layer, so taps land on the
            // real control underneath.
            Canvas(modifier = Modifier.fillMaxSize()) {
                drawRoundRect(
                    color = Color.White.copy(alpha = 0.9f),
                    topLeft = Offset(hole.left, hole.top),
                    size = Size(hole.right - hole.left, hole.bottom - hole.top),
                    cornerRadius = CornerRadius(14.dp.toPx(), 14.dp.toPx()),
                    style = Stroke(width = 2.dp.toPx()),
                )
            }
            // Four clickable dim blocks around the hole: they swallow taps outside the spotlight.
            DimBlock(0f, 0f, screenW.toFloat(), hole.top, dim)
            DimBlock(0f, hole.bottom, screenW.toFloat(), screenH - hole.bottom, dim)
            DimBlock(0f, hole.top, hole.left, hole.bottom - hole.top, dim)
            DimBlock(hole.right, hole.top, screenW - hole.right, hole.bottom - hole.top, dim)
        } else {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(dim)
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = {},
                    ),
            )
        }

        val cardWidth = (maxWidth - margin * 2).coerceAtMost(340.dp)
        val marginPx = with(density) { margin.toPx() }
        val gapPx = with(density) { gap.toPx() }
        val cardWidthPx = with(density) { cardWidth.toPx() }
        val x = (hole?.let { it.center.x - cardWidthPx / 2f } ?: ((screenW - cardWidthPx) / 2f))
            .coerceIn(marginPx, (screenW - cardWidthPx - marginPx).coerceAtLeast(marginPx))
        val desiredY = when {
            hole == null -> (screenH - cardHeightPx) / 2f
            cardHeightPx == 0 || hole.bottom + gapPx + cardHeightPx <= screenH - marginPx ->
                hole.bottom + gapPx
            else -> hole.top - gapPx - cardHeightPx
        }
        val y = if (cardHeightPx == 0) {
            desiredY.coerceIn(0f, screenH.toFloat())
        } else {
            desiredY.coerceIn(marginPx, (screenH - cardHeightPx - marginPx).coerceAtLeast(marginPx))
        }

        Surface(
            shape = RoundedCornerShape(16.dp),
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 6.dp,
            shadowElevation = 10.dp,
            modifier = Modifier
                .offset { IntOffset(x.roundToInt(), y.roundToInt()) }
                .width(cardWidth)
                .onGloballyPositioned { cardHeightPx = it.size.height },
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = stepLabel.orEmpty(),
                        style = FlText.caption2,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    if (total > 1) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            repeat(total) { index ->
                                val active = index == step
                                Box(
                                    modifier = Modifier
                                        .size(if (active) 8.dp else 6.dp)
                                        .background(
                                            if (active) MaterialTheme.colorScheme.primary
                                            else MaterialTheme.colorScheme.outlineVariant,
                                            CircleShape,
                                        ),
                                )
                            }
                        }
                    }
                }
                Text(
                    text = title,
                    style = FlText.headline,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text = body,
                    style = FlText.footnote,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Row(
                    modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
                    horizontalArrangement = Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (skipLabel != null) {
                        TextButton(onClick = onSkip) { Text(skipLabel) }
                        Spacer(Modifier.width(8.dp))
                    }
                    Button(onClick = onNext, enabled = nextEnabled) { Text(nextLabel) }
                }
            }
        }
    }
}

/** One clickable dim rectangle around the spotlight; the hole region has none, so it passes taps. */
@Composable
private fun DimBlock(x: Float, y: Float, w: Float, h: Float, color: Color) {
    if (w <= 0f || h <= 0f) return
    val density = LocalDensity.current
    Box(
        modifier = Modifier
            .offset { IntOffset(x.roundToInt(), y.roundToInt()) }
            .size(width = with(density) { w.toDp() }, height = with(density) { h.toDp() })
            .background(color)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = {},
            ),
    )
}
