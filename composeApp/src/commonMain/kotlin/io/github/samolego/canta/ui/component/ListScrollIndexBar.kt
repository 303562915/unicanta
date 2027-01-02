package io.github.samolego.canta.ui.component

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

private val IndexBarTouchWidth = 16.dp
private val IndexBarEndPadding = 4.dp
private val IndexBarVerticalPadding = 8.dp
private val IndexBarMinThumb = 44.dp
private val IndexBarShape = RoundedCornerShape(percent = 50)

private data class IndexBarPosition(
    val first: Int,
    val last: Int,
    val fraction: Float,
    val viewportFraction: Float,
)

/**
 * Right-edge fast scroll index for long lazy lists.
 *
 * The track stays faint so it is discoverable without taking over the page; while the list
 * scrolls or the bar is touched it widens, and a floating pill shows the visible rank range
 * ("101–104 / 500"). Pressing or dragging anywhere on the right edge jumps the list directly
 * to that position instead of requiring hundreds of swipes.
 */
@Composable
fun ListScrollIndexBar(
    listState: LazyListState,
    totalItems: Int,
    modifier: Modifier = Modifier,
    /** Below this many items the bar stays hidden: short lists do not need a position map. */
    minimumItems: Int = 40,
) {
    if (totalItems <= minimumItems) return
    val scheme = MaterialTheme.colorScheme
    var holding by remember { mutableStateOf(false) }
    val jumpJob = remember { arrayOfNulls<Job>(1) }
    val scope = rememberCoroutineScope()

    val scrolling = listState.isScrollInProgress
    val active = holding || scrolling
    var labelVisible by remember { mutableStateOf(false) }
    LaunchedEffect(active) {
        if (active) {
            labelVisible = true
        } else {
            delay(1300)
            labelVisible = false
        }
    }

    val position by remember(listState, totalItems) {
        derivedStateOf {
            val info = listState.layoutInfo
            val visible = info.visibleItemsInfo
            val lastIndex = totalItems - 1
            if (visible.isEmpty()) {
                val first = listState.firstVisibleItemIndex.coerceIn(0, lastIndex)
                val fraction = if (lastIndex <= 0) 0f else first.toFloat() / lastIndex.toFloat()
                IndexBarPosition(first, first, fraction.coerceIn(0f, 1f), 0.08f)
            } else {
                val first = visible.first().index.coerceIn(0, lastIndex)
                val last = visible.last().index.coerceIn(first, lastIndex)
                // The list bottoms out at first = total - visible, so measure progress against
                // that instead of total - 1: otherwise the thumb stops short of the track end
                // and snaps back up after a drag to the bottom.
                val maxFirst = (totalItems - visible.size).coerceAtLeast(1)
                val fraction = first.toFloat() / maxFirst.toFloat()
                val viewport = (visible.size.toFloat() / totalItems.toFloat()).coerceIn(0.08f, 0.45f)
                IndexBarPosition(first, last, fraction.coerceIn(0f, 1f), viewport)
            }
        }
    }

    val thumbWidth by animateDpAsState(if (active) 6.dp else 3.dp)
    val thumbAlpha by animateFloatAsState(if (active) 1f else 0.55f)
    val trackAlpha by animateFloatAsState(if (active) 0.24f else 0.10f)

    BoxWithConstraints(modifier = modifier) {
        val trackHeight = (maxHeight - IndexBarVerticalPadding * 2f).coerceAtLeast(0.dp)
        val thumbHeight = (trackHeight * position.viewportFraction)
            .coerceAtLeast(IndexBarMinThumb.coerceAtMost(trackHeight))
        val thumbTop = IndexBarVerticalPadding + (trackHeight - thumbHeight) * position.fraction
        val labelHeight = 30.dp
        val labelTop = (thumbTop + thumbHeight / 2f - labelHeight / 2f)
            .coerceIn(0.dp, (maxHeight - labelHeight).coerceAtLeast(0.dp))

        Box(
            modifier = Modifier
                .align(Alignment.CenterEnd)
                .padding(
                    end = IndexBarEndPadding,
                    top = IndexBarVerticalPadding,
                    bottom = IndexBarVerticalPadding,
                )
                .width(thumbWidth)
                .fillMaxHeight()
                .clip(IndexBarShape)
                .background(scheme.onSurface.copy(alpha = trackAlpha)),
        )
        Box(
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(end = IndexBarEndPadding)
                .offset(y = thumbTop)
                .width(thumbWidth)
                .height(thumbHeight)
                .clip(IndexBarShape)
                .background(scheme.primary.copy(alpha = thumbAlpha)),
        )
        Box(
            modifier = Modifier
                .align(Alignment.CenterEnd)
                .fillMaxHeight()
                .width(IndexBarTouchWidth)
                .pointerInput(totalItems, listState) {
                    val top = IndexBarVerticalPadding.toPx()
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        val span = (size.height - top * 2).coerceAtLeast(1f)
                        fun jump(y: Float) {
                            val fraction = ((y - top) / span).coerceIn(0f, 1f)
                            val visibleCount = listState.layoutInfo.visibleItemsInfo.size.coerceAtLeast(1)
                            val maxFirst = (totalItems - visibleCount).coerceAtLeast(0)
                            val target = (fraction * maxFirst).roundToInt().coerceIn(0, maxFirst)
                            jumpJob[0]?.cancel()
                            jumpJob[0] = scope.launch { listState.scrollToItem(target) }
                        }
                        holding = true
                        down.consume()
                        jump(down.position.y)
                        try {
                            val id = down.id
                            while (true) {
                                val event = awaitPointerEvent()
                                val change = event.changes.firstOrNull { it.id == id } ?: break
                                if (!change.pressed) break
                                change.consume()
                                jump(change.position.y)
                            }
                        } finally {
                            holding = false
                        }
                    }
                },
        )
        AnimatedVisibility(
            visible = labelVisible,
            modifier = Modifier
                .align(Alignment.TopEnd)
                .offset(x = -(IndexBarTouchWidth - 2.dp), y = labelTop),
            enter = fadeIn() + slideInHorizontally { it / 4 },
            exit = fadeOut() + slideOutHorizontally { it / 4 },
        ) {
            Row(
                modifier = Modifier
                    .shadow(6.dp, IndexBarShape)
                    .clip(IndexBarShape)
                    .background(scheme.surfaceContainerHigh)
                    .border(1.dp, scheme.primary.copy(alpha = 0.28f), IndexBarShape)
                    .padding(horizontal = 10.dp, vertical = 5.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "${position.first + 1}–${position.last + 1}",
                    style = MaterialTheme.typography.labelMedium.copy(
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Bold,
                    ),
                    color = scheme.primary,
                )
                Text(
                    text = " / $totalItems",
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontFamily = FontFamily.Monospace,
                    ),
                    color = scheme.onSurfaceVariant,
                )
            }
        }
    }
}
