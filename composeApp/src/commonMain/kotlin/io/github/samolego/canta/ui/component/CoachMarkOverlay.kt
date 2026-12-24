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
import androidx.compose.foundation.layout.width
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
 * Anchors for the first-run tour, filled by the screen that owns each area. The overlay itself
 * lives at the app root so it can dim everything, including the bottom bar.
 */
class MainGuideAnchors {
    var topBar by mutableStateOf<Rect?>(null)
    var tabs by mutableStateOf<Rect?>(null)
    var list by mutableStateOf<Rect?>(null)
}

/**
 * Coach-mark overlay: dims the whole screen, cuts a spotlight around [anchor] (root coordinates)
 * and shows one tooltip card next to it. Taps on the dimmed area are swallowed; the tooltip's own
 * buttons stay clickable.
 *
 * [anchor] null means "no spotlight" and the card is centred.
 */
@Composable
fun CoachMarkOverlay(
    anchor: Rect?,
    title: String,
    body: String,
    stepLabel: String,
    nextLabel: String,
    skipLabel: String,
    onNext: () -> Unit,
    onSkip: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val density = LocalDensity.current
    val dim = Color.Black.copy(alpha = 0.62f)
    val holePad = 6.dp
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

        Canvas(modifier = Modifier.fillMaxSize()) {
            if (hole == null) {
                drawRect(dim, Offset.Zero, Size(size.width, size.height))
            } else {
                // Four rectangles around the hole instead of a BlendMode clear: no offscreen layer
                // needed, works the same on Android, desktop and wasm.
                if (hole.top > 0f) drawRect(dim, Offset(0f, 0f), Size(size.width, hole.top))
                if (hole.bottom < size.height) {
                    drawRect(dim, Offset(0f, hole.bottom), Size(size.width, size.height - hole.bottom))
                }
                if (hole.left > 0f) {
                    drawRect(dim, Offset(0f, hole.top), Size(hole.left, hole.bottom - hole.top))
                }
                if (hole.right < size.width) {
                    drawRect(dim, Offset(hole.right, hole.top), Size(size.width - hole.right, hole.bottom - hole.top))
                }
                drawRoundRect(
                    color = Color.White.copy(alpha = 0.9f),
                    topLeft = Offset(hole.left, hole.top),
                    size = Size(hole.right - hole.left, hole.bottom - hole.top),
                    cornerRadius = CornerRadius(14.dp.toPx(), 14.dp.toPx()),
                    style = Stroke(width = 2.dp.toPx()),
                )
            }
        }

        // Swallow taps on the dimmed area so the screen underneath does not react.
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Transparent)
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = {},
                ),
        )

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
                Text(
                    text = stepLabel,
                    style = FlText.caption2,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.primary,
                )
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
                    TextButton(onClick = onSkip) { Text(skipLabel) }
                    Spacer(Modifier.width(8.dp))
                    Button(onClick = onNext) { Text(nextLabel) }
                }
            }
        }
    }
}
