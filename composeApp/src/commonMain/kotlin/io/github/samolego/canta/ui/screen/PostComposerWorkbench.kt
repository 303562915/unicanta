package io.github.samolego.canta.ui.screen

import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredHeight
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt

private const val OPEN_DURATION_MS = 280L
private const val CLOSE_DURATION_MS = 200L

/**
 * State/controller for [PostComposerWorkbench]. Keep it in the host with [rememberPostComposerWorkbenchState]
 * and pass it to the workbench. Calls to [open], [close], and [toggle] can come from host controls.
 */
@Stable
class PostComposerWorkbenchState internal constructor(
    private val scope: CoroutineScope,
    initialFooterHeightPx: Int,
) {
    var progress by mutableFloatStateOf(0f)
        private set
    var isExpanded by mutableStateOf(false)
        private set
    var isMoving by mutableStateOf(false)
        private set
    var isPresenting: Boolean by mutableStateOf(false)
        private set

    internal var footerHeightPx by mutableIntStateOf(initialFooterHeightPx.coerceAtLeast(1))
        private set

    private var settleJob: Job? = null
    private var dragWasExpanded = false
    private var nestedDragActive = false

    fun open() = settle(true)
    fun close() = settle(false)
    fun toggle() = settle(!isExpanded)

    internal fun onFooterMeasured(heightPx: Int) {
        if (heightPx > 0 && footerHeightPx != heightPx) footerHeightPx = heightPx
    }

    internal fun beginDrag() {
        settleJob?.cancel()
        settleJob = null
        dragWasExpanded = isExpanded
        isMoving = true
        isPresenting = true
    }

    internal fun dragBy(deltaPx: Float, extentPx: Float) {
        if (extentPx <= 0f) return
        progress = (progress - deltaPx / extentPx).coerceIn(0f, 1f)
        isPresenting = progress > 0f || isExpanded
    }

    internal fun endDrag(velocityY: Float, flingThresholdPx: Float, cancelled: Boolean = false) {
        if (!isMoving && !nestedDragActive) return
        nestedDragActive = false
        isMoving = false
        if (cancelled) {
            settle(dragWasExpanded)
            return
        }
        val open = when {
            velocityY < -flingThresholdPx -> true
            velocityY > flingThresholdPx -> false
            dragWasExpanded -> progress > 0.84f
            else -> progress > 0.16f
        }
        settle(open)
    }

    private fun settle(open: Boolean) {
        isExpanded = open
        isPresenting = open || progress > 0f || isMoving
        settleJob?.cancel()
        val start = progress
        val target = if (open) 1f else 0f
        val remaining = abs(target - start)
        if (remaining == 0f) {
            progress = target
            isPresenting = open
            isMoving = false
            return
        }
        val duration = ((if (open) OPEN_DURATION_MS else CLOSE_DURATION_MS) * remaining)
            .roundToInt().toLong().coerceAtLeast(1L)
        settleJob = scope.launch {
            val startedAt = withFrameNanosCompat()
            var done = false
            while (!done && isActive) {
                val elapsedMs = ((withFrameNanosCompat() - startedAt) / 1_000_000L).coerceAtLeast(0L)
                val t = (elapsedMs.toFloat() / duration).coerceIn(0f, 1f)
                // Flutter Curves.easeOutCubic, used by ComposerWorkbench._settle.
                val eased = 1f - (1f - t) * (1f - t) * (1f - t)
                progress = start + (target - start) * eased
                done = t >= 1f
            }
            progress = target
            isMoving = false
            isPresenting = open
            settleJob = null
        }
        isMoving = true
    }

    internal fun nestedScrollConnection(extentPx: () -> Float, flingThresholdPx: () -> Float): NestedScrollConnection =
        object : NestedScrollConnection {
            override fun onPostScroll(
                consumed: androidx.compose.ui.geometry.Offset,
                available: androidx.compose.ui.geometry.Offset,
                source: NestedScrollSource,
            ): androidx.compose.ui.geometry.Offset {
                // Compose scroll deltas run opposite to pointer travel: negative available.y at the
                // top edge means the finger is pulling the list downward, matching FluxDo's
                // OverscrollNotification.overscroll < 0 handoff.
                if (!isPresenting || available.y >= 0f) return androidx.compose.ui.geometry.Offset.Zero
                nestedDragActive = true
                if (!isMoving) beginDrag()
                val before = progress
                val pullDownPx = -available.y
                dragBy(pullDownPx, extentPx())
                val consumedPullPx = (before - progress) * extentPx()
                return androidx.compose.ui.geometry.Offset(0f, -consumedPullPx)
            }

            override fun onPreScroll(
                available: androidx.compose.ui.geometry.Offset,
                source: NestedScrollSource,
            ): androidx.compose.ui.geometry.Offset {
                if (!nestedDragActive || available.y <= 0f || progress >= 1f) {
                    return androidx.compose.ui.geometry.Offset.Zero
                }
                // The child is back-scrolling toward the content while the finger moves upward.
                // Consume that opposite-signed scroll delta to restore the drawer before the list moves.
                val before = progress
                dragBy(-available.y, extentPx())
                val consumedY = (progress - before) * extentPx()
                return androidx.compose.ui.geometry.Offset(0f, consumedY)
            }

            override suspend fun onPostFling(
                consumed: Velocity,
                available: Velocity,
            ): Velocity {
                if (nestedDragActive) endDrag(-available.y, flingThresholdPx())
                return Velocity.Zero
            }

            override suspend fun onPreFling(available: Velocity): Velocity {
                if (!nestedDragActive) return Velocity.Zero
                endDrag(-available.y, flingThresholdPx())
                return Velocity(0f, available.y)
            }
        }

    private suspend fun withFrameNanosCompat(): Long = androidx.compose.runtime.withFrameNanos { it }
}

@Composable
fun rememberPostComposerWorkbenchState(): PostComposerWorkbenchState {
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val collapsedFooterHeightPx = with(density) { (48.dp + 52.dp).roundToPx() }
    return remember(scope, collapsedFooterHeightPx) {
        PostComposerWorkbenchState(scope, collapsedFooterHeightPx)
    }
}

/**
 * Compose port of FluxDo's ComposerWorkbench/ComposerIsland.
 * Source references: `composer_workbench.dart` (footer/handle/Stack reveal/drag) and
 * `composer_island.dart` (20dp radius, 8dp horizontal inset, 10dp bottom gap, 4dp inner padding).
 * FluxDo uses GlassSurfaceFrame and toolbar→sheet GlassRecipe interpolation; this port deliberately
 * uses the app's Material Surface because FluxDo's glass package is not available in UniCanta.
 */
@Composable
internal fun PostComposerWorkbench(
    controller: PostComposerWorkbenchState,
    modifier: Modifier = Modifier,
    editor: @Composable () -> Unit,
    footer: @Composable () -> Unit,
    auxiliaryPanel: @Composable () -> Unit = {},
    tools: @Composable () -> Unit,
) {
    val density = LocalDensity.current
    var islandBounds by remember { mutableStateOf<androidx.compose.ui.geometry.Rect?>(null) }
    var workbenchOrigin by remember { mutableStateOf(androidx.compose.ui.geometry.Offset.Zero) }

    Box(
        modifier = modifier.fillMaxSize()
            .onGloballyPositioned { workbenchOrigin = it.positionInRoot() }
            .onPreviewKeyEvent { event ->
                if (event.key == Key.Escape && controller.isPresenting) {
                    controller.close()
                    true
                } else false
            }
            .pointerInput(controller) {
                // Observe on the common ancestor: a full-screen sibling pointer target hides
                // the TextFields from hit testing even while the drawer is collapsed.
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                    if (controller.isPresenting &&
                        islandBounds?.contains(down.position + workbenchOrigin) == false
                    ) {
                        controller.close()
                    }
                    // Do not consume: the same down/up must reach TextField for focus and IME.
                }
            },
    ) {
        editor()
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val footerHeight = with(density) { controller.footerHeightPx.toDp() }
            val handleHeight = 16.dp
            val baseHeight = handleHeight + footerHeight
            val bottomInset = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
            val maxPanelHeight = minOf(400.dp, (maxHeight - bottomInset - baseHeight - 40.dp).coerceAtLeast(0.dp))
            val maxPanelPx = with(density) { maxPanelHeight.toPx() }.coerceAtLeast(1f)
            val flingThresholdPx = with(density) { 240.dp.toPx() }
            val scrollConnection = remember(controller, maxPanelPx, flingThresholdPx) {
                controller.nestedScrollConnection({ maxPanelPx }, { flingThresholdPx })
            }
            val revealed = maxPanelHeight * controller.progress
            val totalHeight = handleHeight + footerHeight + revealed
            val dragState = rememberDraggableState { delta -> controller.dragBy(delta, maxPanelPx) }
            val settleDrag: (Float) -> Unit = { velocity -> controller.endDrag(velocity, flingThresholdPx) }

            Surface(
                modifier = Modifier.align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .padding(start = 8.dp, end = 8.dp, bottom = 10.dp)
                    .onGloballyPositioned { islandBounds = it.boundsInRoot() },
                shape = RoundedCornerShape(20.dp),
                color = MaterialTheme.colorScheme.surface.copy(alpha = 0.96f),
                contentColor = MaterialTheme.colorScheme.onSurface,
                border = BorderStroke(0.75.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)),
                tonalElevation = 4.dp,
            ) {
                Box(
                    modifier = Modifier.fillMaxWidth()
                        .padding(4.dp)
                        .height(totalHeight)
                        .clipToBounds(),
                ) {
                    // Grid keeps its full measured height and is clipped from the top, matching
                    // _ToolsRevealClipper(Rect.fromLTWH(0, 0, width, revealed)).
                    if (maxPanelHeight > 0.dp) {
                        Box(
                            modifier = Modifier.align(Alignment.TopCenter)
                                .padding(top = handleHeight)
                                .fillMaxWidth()
                                .height(revealed)
                                .clipToBounds()
                                .nestedScroll(scrollConnection),
                        ) {
                            Box(
                                modifier = Modifier.align(Alignment.TopStart)
                                    .fillMaxWidth()
                                    .requiredHeight(maxPanelHeight)
                                    .graphicsLayer {
                                        alpha = ((controller.progress - 0.08f) / 0.60f).coerceIn(0f, 1f)
                                        translationY = with(density) { (6f * (1f - controller.progress)).dp.toPx() }
                                    }
                                    .pointerInput(controller.isMoving) {
                                        if (controller.isMoving) {
                                            awaitEachGesture {
                                                awaitFirstDown(requireUnconsumed = false).consume()
                                                do {
                                                    val event = awaitPointerEvent()
                                                    event.changes.forEach { it.consume() }
                                                } while (event.changes.any { it.pressed })
                                            }
                                        }
                                    },
                            ) {
                                tools()
                            }
                        }
                    }

                    Box(
                        modifier = Modifier.align(Alignment.TopCenter)
                            .fillMaxWidth()
                            .height(handleHeight)
                            .clickable { controller.toggle() }
                            .draggable(
                                state = dragState,
                                orientation = Orientation.Vertical,
                                onDragStarted = { controller.beginDrag() },
                                onDragStopped = { velocity -> settleDrag(velocity) },
                            ),
                        contentAlignment = Alignment.Center,
                    ) {
                        Box(
                            Modifier
                                .padding(4.dp)
                                .fillMaxWidth(0.14f)
                                .height(3.dp)
                                .clip(RoundedCornerShape(2.dp)),
                        ) {
                            Surface(color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.35f), modifier = Modifier.fillMaxSize()) {}
                        }
                    }

                    Box(
                        modifier = Modifier.align(Alignment.BottomCenter)
                            .fillMaxWidth()
                            .draggable(
                                state = dragState,
                                orientation = Orientation.Vertical,
                                onDragStarted = { controller.beginDrag() },
                                onDragStopped = { velocity -> settleDrag(velocity) },
                            )
                            .onSizeChanged { controller.onFooterMeasured(it.height) },
                    ) {
                        footer()
                    }
                }
            }
            BoxWithConstraints(Modifier.fillMaxSize()) {
                val panelHeight = minOf(280.dp, (maxHeight - totalHeight - 10.dp).coerceAtLeast(0.dp))
                if (panelHeight > 0.dp) {
                    Box(
                        modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                            .padding(bottom = totalHeight + 10.dp)
                            .height(panelHeight),
                    ) {
                        auxiliaryPanel()
                    }
                }
            }
        }
    }
}
