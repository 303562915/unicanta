package io.github.samolego.canta.ui.component

/*
 * Direct Kotlin/Compose port of Prism UI's GPL-3.0 NavigationDock and
 * LensContent implementation (commit c661c8040033daac613f12e8bedae0f4d061e69f).
 * The original source is preserved in reference/flclash and its license is
 * recorded in third_party/FlClash-LICENSE.txt and third_party/PrismUI-LICENSE.txt.
 */

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.dropShadow
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.graphics.shadow.Shadow as DropShadow
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.changedToUp
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kyant.backdrop.Backdrop
import com.kyant.backdrop.backdrops.LayerBackdrop
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberCanvasBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import com.kyant.backdrop.drawBackdrop
import com.kyant.backdrop.effects.blur
import com.kyant.backdrop.effects.colorControls
import com.kyant.backdrop.effects.lens
import com.kyant.backdrop.isRenderEffectSupported
import com.kyant.backdrop.isRuntimeShaderSupported
import com.materialkolor.hct.Hct
import io.github.samolego.canta.ui.fl.FlGlass
import io.github.samolego.canta.ui.fl.FlGlyph
import io.github.samolego.canta.ui.fl.FlGlyphIcon
import io.github.samolego.canta.ui.fl.FlNavBarStyle
import io.github.samolego.canta.ui.fl.FlSurfaceLevel
import io.github.samolego.canta.ui.fl.FlText
import io.github.samolego.canta.ui.fl.colorOf
import io.github.samolego.canta.ui.fl.isDark
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.isActive

/** One destination of the bottom bar. */
data class BottomBarItem(
    val key: String,
    val glyph: FlGlyph,
    val label: String,
    val selected: Boolean,
    /** Something new is waiting behind this destination: drawn as the red dot over the glyph. */
    val dot: Boolean = false,
    /** A known unread count replaces the dot with a numbered badge. */
    val badge: Int = 0,
)

internal data class DockAppearance(
    val glass: FlGlass = FlGlass.ofStored(0),
    val lensSeeThrough: Boolean = true,
    val barAlpha: Float? = null,
)

internal val LocalDockAppearance = compositionLocalOf { DockAppearance() }

/** Record only the content below a secondary dock, never the dock itself. */
@Composable
internal fun rememberDockBackdrop(
    glass: FlGlass = LocalDockAppearance.current.glass,
): LayerBackdrop? =
    if (glass != FlGlass.None && isRenderEffectSupported()) rememberLayerBackdrop() else null

internal fun Modifier.dockBackdrop(layer: LayerBackdrop?): Modifier =
    if (layer == null) this else layerBackdrop(layer)

// ---------------------------------------------------------------------------
// 尺寸沿用 Prism UI 的 navigation_dock.dart 和 navigation_bar.dart。
// 参考源码在仓库 reference/flclash/。
// ---------------------------------------------------------------------------
private val DockBarHeight = 62.dp
private val DockBarPadding = 4.dp
private val DockEdgeMargin = 21.dp
private val DockHitSlop = 8.dp
private val DockedBarHeight = 80.dp
private val DockMaxItemExtent = 86.dp
private val DockWidestPhone = 440.dp
private val DockTouchSlop = 18.dp
private val DockMinCell = 54.dp
private val DockTitleRoom = 12.dp
private val DockCrowdedOverlap = 20.dp
private val DockMinFourLens = 94.dp
private const val DockFullWidthCount = 5
private val DockIconSize = 28.dp
private val DockLabelGap = 1.dp
private val DockLabelInset = 2.dp
private val DockLabelSize = 10.sp
private val DockLabelLeading = 12.sp
private val DockContentLift = 1.dp
private val DockMinLabelScale = 0.9f
private const val DockLensGrowth = 8f
private const val DockJellyAspect = 1.4f
private const val DockOverdrag = 0.35f
private const val DockPullLimit = 7f / 32f

private const val DockVisibleLift = 1f / 255f
private const val DockGlowPeak = 0.06f
private const val DockGlowReachDp = 28f
private const val DockPressGrowthDp = 16f
private val DockShape = RoundedCornerShape(percent = 50)

// Some light palettes assign identical colors to the card and the next level.
internal fun ColorScheme.dockIndicatorColor(): Color {
    val surface = FlSurfaceLevel.floatingOf(this)
    val indicator = surface.raised.colorOf(this)
    return if (indicator == surface.colorOf(this)) surfaceContainerHigh else indicator
}

/** Prism's pill tint. Without a blurred sample the extra veil keeps labels readable. */
internal fun ColorScheme.dockGlassTint(hasBackdrop: Boolean, barAlpha: Float?): Color {
    val tint = if (isDark) {
        val card = Hct.fromInt(surfaceContainer.toArgb())
        val raised = Hct.from(card.hue, card.chroma, (card.tone + 7.0).coerceAtMost(100.0))
        Color(raised.toInt()).copy(alpha = 0.48f)
    } else {
        Color(0x93F4F4F4)
    }
    val defaultAlpha = if (hasBackdrop) tint.alpha else tint.alpha + 0.2f
    return tint.copy(alpha = (barAlpha ?: defaultAlpha).coerceIn(0f, 1f))
}

internal fun ColorScheme.dockGlassIndicator(): Color {
    val seed = Hct.fromInt(secondary.toArgb())
    return Color(Hct.from(seed.hue, seed.chroma, if (isDark) 4.0 else 90.0).toInt())
}

private fun dockRubberBand(overshoot: Float, limit: Float): Float {
    val pull = 1f - 1f / (abs(overshoot) * 0.55f / limit + 1f)
    return limit * pull * (if (overshoot < 0f) -1f else 1f)
}

// ---------------------------------------------------------------------------
// navigation_dock.dart 的 _DockLayout：每个目的地占一个 cell，lens 落在 cell 中心。
// 数值单位都是 dp。
// ---------------------------------------------------------------------------
private class DockLayout(
    val inset: Float,
    val cells: List<Float>,
    val lenses: List<Float>,
) {
    val centers: List<Float> = buildList {
        var start = inset
        for (cell in cells) {
            add(start + cell / 2f)
            start += cell
        }
    }

    private val lastIndex: Int get() = cells.size - 1

    fun pitchAt(position: Float): Float {
        if (lastIndex < 1) return if (cells.isEmpty()) 1f else cells[0]
        val index = position.toInt().coerceIn(0, lastIndex - 1)
        return centers[index + 1] - centers[index]
    }

    fun centerAt(position: Float): Float {
        if (cells.isEmpty()) return 0f
        if (lastIndex < 1) return centers[0] + position * pitchAt(0f)
        val index = position.toInt().coerceIn(0, lastIndex - 1)
        return centers[index] + (position - index) * pitchAt(position)
    }

    fun lensAt(position: Float): Float {
        if (cells.isEmpty()) return 0f
        val clamped = position.coerceIn(0f, lastIndex.toFloat())
        val index = clamped.toInt()
        if (index >= lastIndex) return lenses[lastIndex]
        return lenses[index] + (lenses[index + 1] - lenses[index]) * (clamped - index)
    }

    fun indexAt(dx: Float): Int {
        var end = inset
        for (index in 0 until lastIndex) {
            end += cells[index]
            if (dx < end) return index
        }
        return maxOf(lastIndex, 0)
    }

    fun positionOf(dx: Float): Float {
        if (cells.isEmpty()) return 0f
        var index = 0
        while (index < lastIndex - 1 && dx > centers[index + 1]) index++
        return index + (dx - centers[index]) / pitchAt(index.toFloat()).coerceAtLeast(0.001f)
    }

    companion object {
        fun even(span: Float, count: Int, lens: Float): DockLayout {
            if (count <= 1) {
                return DockLayout(
                    inset = DockBarPadding.value,
                    cells = if (count == 1) listOf(maxOf(span - DockBarPadding.value * 2f, 0f)) else emptyList(),
                    lenses = if (count == 1) listOf(span) else emptyList(),
                )
            }
            val overlap = (lens * count - span) / (count - 1)
            return DockLayout(
                inset = overlap / 2f,
                cells = List(count) { maxOf(lens - overlap, 0f) },
                lenses = List(count) { lens },
            )
        }

        fun titled(span: Float, rooms: List<Float>, overlap: Float): DockLayout {
            val room = maxOf(span - overlap, 0f)
            val total = rooms.sum()
            val cells = if (total <= room) rooms.map { it * room / total } else squeeze(rooms, room)
            return DockLayout(
                inset = overlap / 2f,
                cells = cells,
                lenses = cells.map { it + overlap },
            )
        }

        private fun squeeze(rooms: List<Float>, room: Float): List<Float> {
            val floor = minOf(room / rooms.size, DockIconSize.value + DockLabelInset.value * 2f)
            val wide = rooms.sortedDescending()
            var cut = 0f
            var taken = 0f
            for (count in 1..wide.size) {
                taken += wide[count - 1]
                cut = (taken - (room - (wide.size - count) * floor)) / count
                if (count == wide.size || wide[count] - cut <= floor) break
            }
            return rooms.map { maxOf(it - cut, floor) }
        }
    }
}

private class DockSpread(
    val rest: Float,
    val reach: Float,
    val most: Float,
    val loose: Float,
    val slack: Float,
)

private val DockFiveSpread = DockSpread(rest = 8.25f, reach = 34f, most = 20f, loose = 22f, slack = 78f)

private fun dockFourSpread(shortTitles: Boolean) = DockSpread(
    rest = if (shortTitles) 40f / 3f else 28f / 3f,
    reach = 40f,
    most = 22f,
    loose = 28f,
    slack = 82f,
)

private fun dockLayout(span: Float, titles: List<Float>): DockLayout {
    val count = titles.size
    if (count <= 3) {
        return DockLayout.even(
            span,
            count,
            (span + DockBarPadding.value * 2f * (count - 1)) / maxOf(count, 1),
        )
    }
    val widest = titles.max()
    val rooms = titles.map { maxOf(DockMinCell.value, it + DockTitleRoom.value) }
    val shortTitles = widest + DockTitleRoom.value <= DockMinCell.value
    val spread = if (count == 4) dockFourSpread(shortTitles) else DockFiveSpread
    val wanted = rooms.sum()
    if (span < wanted + spread.slack) return DockLayout.titled(span, rooms, DockCrowdedOverlap.value)
    val lens = maxOf((span + spread.rest * (count - 1)) / count, widest + spread.reach)
    if ((lens * count - span) / (count - 1) > spread.most) return DockLayout.titled(span, rooms, spread.loose)
    return DockLayout.even(span, count, if (count == 4 && shortTitles) maxOf(lens, DockMinFourLens.value) else lens)
}

@Composable
private fun floatingBarHeight() =
    DockBarHeight + with(LocalDensity.current) { DockLabelSize.toDp() } - DockLabelSize.value.dp

@Composable
private fun floatingBottomMargin() =
    maxOf(DockEdgeMargin, WindowInsets.systemBars.asPaddingValues().calculateBottomPadding())

@Composable
internal fun floatingBarInset(): Dp = floatingBarHeight() + floatingBottomMargin()

@Composable
fun FloatingPillBar(
    items: List<BottomBarItem>,
    onSelect: (String) -> Unit,
    onReselect: (String) -> Unit = {},
    backdrop: LayerBackdrop? = null,
    style: FlNavBarStyle = FlNavBarStyle.Floating,
    glass: FlGlass = LocalDockAppearance.current.glass,
    lensSeeThrough: Boolean = LocalDockAppearance.current.lensSeeThrough,
    barAlpha: Float? = LocalDockAppearance.current.barAlpha,
    equalItemWidths: Boolean = false,
    contentWidth: Dp? = null,
    onBackdropActiveChange: (Boolean) -> Unit = {},
    modifier: Modifier = Modifier,
) {
    if (items.isEmpty()) return
    if (style == FlNavBarStyle.Docked) {
        DockedDock(items, onSelect, onReselect, barAlpha, modifier)
        return
    }
    val density = LocalDensity.current
    val bottomMargin = floatingBottomMargin()
    val barHeight = floatingBarHeight()
    val cap = if (items.size >= DockFullWidthCount) {
        DockWidestPhone - DockEdgeMargin * 2
    } else {
        DockMaxItemExtent * items.size + DockBarPadding * 4
    }
    val glassOn = glass != FlGlass.None && backdrop != null && isRenderEffectSupported()
    val backdropActive = glassOn
    val currentOnBackdropActiveChange by rememberUpdatedState(onBackdropActiveChange)
    DisposableEffect(backdropActive, backdrop) {
        currentOnBackdropActiveChange(backdropActive)
        onDispose { currentOnBackdropActiveChange(false) }
    }
    val labelStyle = MaterialTheme.typography.labelSmall.copy(
        fontWeight = FontWeight.Medium,
        fontSize = DockLabelSize,
        lineHeight = DockLabelLeading,
        letterSpacing = 0.sp,
    )
    val textMeasurer = rememberTextMeasurer()
    val labels = items.map { it.label }
    val widths = remember(labels, labelStyle, textMeasurer, density) {
        labels.map {
            textMeasurer.measure(AnnotatedString(it), style = labelStyle, maxLines = 1).size.width / density.density
        }
    }
    val selectedIndex = items.indexOfFirst { it.selected }.coerceAtLeast(0)
    val motion = rememberDockMotion(selectedIndex, items.map { it.key })
    val lensRaised by remember(motion, lensSeeThrough) {
        derivedStateOf {
            lensSeeThrough && motion.lift.value > DockVisibleLift
        }
    }
    val ltr = LocalLayoutDirection.current == LayoutDirection.Ltr
    val glowAt = remember { mutableStateOf(Offset.Zero) }

    // The 8 dp around the visible pill belong to its touch target. Measure the artwork inside it.
    Box(modifier = modifier.fillMaxWidth(), contentAlignment = Alignment.BottomCenter) {
        BoxWithConstraints(
            modifier = Modifier
                .padding(horizontal = DockEdgeMargin - DockHitSlop)
                .padding(bottom = bottomMargin - DockHitSlop)
                .height(barHeight + DockHitSlop * 2)
                .widthIn(max = minOf(cap, contentWidth ?: cap) + DockHitSlop * 2)
                .fillMaxWidth(),
        ) {
            val hitInset = with(density) { DockHitSlop.roundToPx() }
            val innerInset = with(density) { DockBarPadding.roundToPx() }
            val barWidth = constraints.maxWidth - 2 * hitInset
            val innerWidth = (barWidth - 2 * innerInset).coerceAtLeast(1)
            val innerHeight = (constraints.maxHeight - 2 * (hitInset + innerInset)).coerceAtLeast(1)
            val metrics = remember(innerWidth, widths, density, equalItemWidths) {
                val widest = widths.max()
                val titles = if (equalItemWidths) List(widths.size) { widest } else widths
                dockLayout(innerWidth / density.density, titles)
            }
            val renderedLabelStyle = remember(labelStyle, metrics, widths) {
                val scale = widths.indices.minOf { index ->
                    val room = metrics.cells[index] - DockLabelInset.value * 2
                    room / widths[index].coerceAtLeast(1f)
                }.coerceIn(DockMinLabelScale, 1f)
                labelStyle.copy(fontSize = labelStyle.fontSize * scale)
            }
            val scheme = MaterialTheme.colorScheme
            val dockSurfaceLayer = rememberGraphicsLayer()
            val dockSurfaceBackdrop = rememberCanvasBackdrop {
                translate(-DockBarPadding.toPx(), -DockBarPadding.toPx()) {
                    drawLayer(dockSurfaceLayer)
                }
            }
            val surface = remember(scheme, glass, glassOn, barAlpha) {
                if (glass == FlGlass.None) {
                    FlSurfaceLevel.floatingOf(scheme).colorOf(scheme).copy(alpha = barAlpha?.coerceIn(0f, 1f) ?: 1f)
                } else {
                    scheme.dockGlassTint(glassOn, barAlpha)
                }
            }
            val gestures = dockGestures(
                items, selectedIndex, motion, metrics, ltr, onSelect, onReselect,
                onGlow = { glowAt.value = it },
            )
            Box(
                modifier = Modifier.fillMaxSize()
                    .then(gestures)
                    .padding(DockHitSlop)
                    .graphicsLayer {
                        val width = size.width.coerceAtLeast(1f)
                        val grow = min(DockPressGrowthDp.dp.toPx() / width, 0.25f)
                        val scale = 1f + grow * motion.swell.value
                        val pull = motion.stretch.value
                        scaleX = scale * (1f + abs(pull) / width * 0.5f)
                        scaleY = scale
                        translationX = pull
                    }
                    .then(if (glass == FlGlass.None) Modifier.dockShadow(scheme.isDark) else Modifier),
            ) {
                Box(
                    Modifier.fillMaxSize().drawWithContent {
                        dockSurfaceLayer.record { this@drawWithContent.drawContent() }
                        this@drawWithContent.drawContent()
                    },
                ) {
                    if (lensRaised && glass != FlGlass.None) {
                        DockPressedGlassSurface(
                            motion = motion,
                            glowAt = { glowAt.value },
                            tint = surface,
                        )
                    } else if (glassOn && backdrop != null) {
                        DockGlassSurface(
                            backdrop = backdrop,
                            glass = glass,
                            motion = motion,
                            glowAt = { glowAt.value },
                            tint = surface,
                        )
                    } else {
                        Box(Modifier.fillMaxSize().background(surface, DockShape))
                    }
                }
                // Lift and overshoot can take the lens beyond both ends of the surface.
                Box(modifier = Modifier.fillMaxSize().padding(DockBarPadding)) {
                    DockSelection(
                        items = items,
                        metrics = metrics,
                        motion = motion,
                        labelStyle = renderedLabelStyle,
                        innerWidth = innerWidth,
                        innerHeight = innerHeight,
                        glass = glass,
                        lensRaised = lensRaised,
                        dockSurfaceBackdrop = dockSurfaceBackdrop,
                        onActivate = { index ->
                            val item = items[index]
                            if (index == selectedIndex) onReselect(item.key) else onSelect(item.key)
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun rememberDockMotion(selectedIndex: Int, keys: List<String>): DockMotion {
    val wake = remember(keys) { Channel<Unit>(Channel.CONFLATED) }
    val motion = remember(keys) { DockMotion(selectedIndex, keys.size) { wake.trySend(Unit) } }
    LaunchedEffect(motion, selectedIndex) { motion.select(selectedIndex) }
    LaunchedEffect(motion) {
        var lastFrame = 0L
        while (isActive) {
            if (!motion.anyActive()) {
                wake.receive()
                lastFrame = 0L
            }
            withFrameNanos { now ->
                val dt = if (lastFrame == 0L) 1f / 60f else (now - lastFrame) / 1_000_000_000f
                lastFrame = now
                motion.step(dt.coerceIn(1f / 240f, 1f / 15f))
            }
        }
    }
    return motion
}

@Composable
private fun dockGestures(
    items: List<BottomBarItem>,
    selectedIndex: Int,
    motion: DockMotion,
    metrics: DockLayout,
    ltr: Boolean,
    onSelect: (String) -> Unit,
    onReselect: (String) -> Unit,
    onGlow: (Offset) -> Unit,
): Modifier {
    val density = LocalDensity.current
    val haptics = LocalHapticFeedback.current
    val doubleTapTimeout = LocalViewConfiguration.current.doubleTapTimeoutMillis
    val currentSelected by rememberUpdatedState(selectedIndex)
    val currentOnSelect by rememberUpdatedState(onSelect)
    val currentOnReselect by rememberUpdatedState(onReselect)
    val hitInset = with(density) { DockHitSlop.roundToPx().toFloat() }
    val innerStart = hitInset + with(density) { DockBarPadding.roundToPx() }
    val lastIndex = items.lastIndex

    fun positionAt(x: Float, width: Int): Float {
        val local = (if (ltr) x else width - x) - innerStart
        val raw = metrics.positionOf(local / density.density)
        return when {
            raw < 0f -> dockRubberBand(raw, DockOverdrag)
            raw > lastIndex -> lastIndex + dockRubberBand(raw - lastIndex, DockOverdrag)
            else -> raw
        }
    }
    fun indexAt(position: Float) = metrics.indexAt(metrics.centerAt(position))

    return Modifier.pointerHoverIcon(PointerIcon.Hand)
        .pointerInput(motion, metrics, ltr) {
            try {
                awaitPointerEventScope {
                    while (true) {
                        val event = awaitPointerEvent()
                        val pointer = event.changes.firstOrNull() ?: continue
                        if (pointer.type == PointerType.Touch || pointer.pressed) continue
                        when (event.type) {
                            PointerEventType.Exit -> motion.leave()
                            PointerEventType.Enter, PointerEventType.Move, PointerEventType.Release -> {
                                if (pointer.position.x !in 0f..size.width.toFloat() ||
                                    pointer.position.y !in 0f..size.height.toFloat()
                                ) {
                                    motion.leave()
                                    continue
                                }
                                val position = positionAt(pointer.position.x, size.width)
                                motion.pointAt(position, indexAt(position))
                            }
                        }
                    }
                }
            } finally {
                motion.leave()
            }
        }
        .pointerInput(motion, metrics, ltr) {
            val slop = DockTouchSlop.toPx()
            val tracker = VelocityTracker()
            var previousTap = 0L
            try {
                awaitEachGesture {
                    try {
                        val down = awaitFirstDown()
                        down.consume()
                        var pressed = indexAt(positionAt(down.position.x, size.width))
                        var dragging = false
                        tracker.resetTracking()
                        tracker.addPosition(down.uptimeMillis, down.position)
                        onGlow(down.position - Offset(hitInset, hitInset))
                        motion.press(pressed)
                        while (true) {
                            val event = awaitPointerEvent()
                            val change = event.changes.firstOrNull { it.id == down.id }
                            if (change == null || change.isConsumed) {
                                previousTap = 0L
                                break
                            }
                            tracker.addPosition(change.uptimeMillis, change.position)
                            if (change.changedToUp()) {
                                change.consume()
                                val target = if (dragging) {
                                    val pitch = metrics.pitchAt(motion.lens.target) * density.density
                                    val direction = if (ltr) 1f else -1f
                                    val lead = tracker.calculateVelocity().x / pitch.coerceAtLeast(1f) * direction * 0.1f
                                    (motion.lens.target + lead).roundToInt()
                                        .coerceIn(pressed - 1, pressed + 1)
                                        .coerceIn(0, lastIndex)
                                } else {
                                    pressed
                                }
                                if (target != pressed) haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                                motion.release(target)
                                val key = items[target].key
                                if (target != currentSelected) {
                                    previousTap = 0L
                                    currentOnSelect(key)
                                } else if (!dragging) {
                                    val elapsed = change.uptimeMillis - previousTap
                                    if (previousTap != 0L && elapsed in 1..doubleTapTimeout) {
                                        previousTap = 0L
                                        currentOnReselect(key)
                                    } else {
                                        previousTap = change.uptimeMillis
                                    }
                                }
                                break
                            }
                            onGlow(change.position - Offset(hitInset, hitInset))
                            if (!dragging && abs(change.position.x - down.position.x) < slop) continue
                            dragging = true
                            previousTap = 0L
                            change.consume()
                            val x = change.position.x - hitInset
                            val width = (size.width - hitInset * 2).coerceAtLeast(1f)
                            val height = (size.height - hitInset * 2).coerceAtLeast(1f)
                            val overshoot = x - x.coerceIn(0f, width)
                            val pull = dockRubberBand(overshoot, min(width, height) * DockPullLimit)
                            val position = positionAt(change.position.x, size.width)
                            motion.drag(position, pull)
                            val slot = indexAt(position)
                            if (slot != pressed) {
                                pressed = slot
                                haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                            }
                        }
                    } finally {
                        motion.cancelPress()
                    }
                }
            } finally {
                motion.cancelPress()
            }
        }
}

private fun Modifier.dockShadow(dark: Boolean): Modifier {
    val strength = if (dark) 3f else 1f
    return dropShadow(
        DockShape,
        DropShadow(radius = 24.dp, color = Color.Black, offset = DpOffset(0.dp, 8.dp), alpha = 0.08f * strength),
    ).dropShadow(
        DockShape,
        DropShadow(radius = 3.dp, color = Color.Black, offset = DpOffset(0.dp, 1.dp), alpha = 0.04f * strength),
    )
}

@Composable
private fun DockPressedGlassSurface(
    motion: DockMotion,
    glowAt: () -> Offset,
    tint: Color,
) {
    val scheme = MaterialTheme.colorScheme
    val dark = scheme.isDark
    val substrate = FlSurfaceLevel.floatingOf(scheme).colorOf(scheme)
    val fill = tint.compositeOver(substrate).copy(alpha = 1f)
    val outline = if (dark) Color.White.copy(alpha = 0.08f) else Color.Black.copy(alpha = 0.09f)
    Box(
        modifier = Modifier
            .fillMaxSize()
            .clip(DockShape)
            .background(fill)
            .border(0.67.dp, outline, DockShape)
            .drawBehind {
                val rim = Color.White.copy(alpha = if (dark) 0.26f else 0.5f)
                val band = (1.3.dp.toPx() / size.height.coerceAtLeast(1f)).coerceAtMost(0.5f)
                drawRect(
                    Brush.verticalGradient(
                        0f to rim,
                        band to Color.Transparent,
                        1f - band to Color.Transparent,
                        1f to Color.White.copy(alpha = if (dark) 0.08f else 0.2f),
                    ),
                )
                val glow = motion.glow.value
                if (glow > 0f) {
                    val strength = DockGlowPeak * glow * glow
                    val reach = DockGlowReachDp.dp.toPx() * (1f + 3f * motion.glowSpread.value)
                    drawRect(
                        Brush.radialGradient(
                            0f to Color.White.copy(alpha = strength * 0.34f),
                            0.5f to Color.White.copy(alpha = strength * 0.12f),
                            1f to Color.Transparent,
                            center = glowAt(),
                            radius = reach * 2f,
                        ),
                    )
                }
            },
    )
}

@Composable
private fun DockGlassSurface(
    backdrop: Backdrop,
    glass: FlGlass,
    motion: DockMotion,
    glowAt: () -> Offset,
    tint: Color,
) {
    val scheme = MaterialTheme.colorScheme
    val dark = scheme.isDark
    val saturation = if (dark) 1.925f else 2.1f
    val extreme = glass == FlGlass.Extreme && isRuntimeShaderSupported()
    val outline = if (dark) Color.Transparent else Color.Black.copy(alpha = 0.105f)
    Box(modifier = Modifier.fillMaxSize().clip(DockShape).border(0.67.dp, outline, DockShape)) {
        // Only Ultra mixes in a sharp sample. Standard frosts the entire background.
        if (extreme) {
            Box(
                modifier = Modifier.fillMaxSize().drawBackdrop(
                    backdrop = backdrop,
                    shape = { DockShape },
                    effects = {
                        colorControls(saturation = saturation)
                        lens(20.dp.toPx(), 60.dp.toPx())
                    },
                    highlight = null,
                    shadow = null,
                ),
            )
        }
        Box(
            modifier = Modifier.fillMaxSize()
                .graphicsLayer { alpha = if (extreme) 0.72f else 1f }
                .drawBackdrop(
                    backdrop = backdrop,
                    shape = { DockShape },
                    effects = {
                        colorControls(saturation = saturation)
                        blur(15.6.dp.toPx())
                        lens(20.dp.toPx(), 60.dp.toPx())
                    },
                    highlight = null,
                    shadow = null,
                ),
        )
        Box(
            modifier = Modifier.fillMaxSize().background(tint).drawBehind {
                // Prism lights the long edges and lets the rim fade around the ends.
                val rim = Color.White.copy(alpha = if (dark) 0.35f else 0.6f)
                val band = (1.3.dp.toPx() / size.height.coerceAtLeast(1f)).coerceAtMost(0.5f)
                drawRect(
                    Brush.verticalGradient(
                        0f to rim, band to Color.Transparent,
                        1f - band to Color.Transparent, 1f to rim,
                    ),
                )
                val glow = motion.glow.value
                if (glow > 0f) {
                    val strength = DockGlowPeak * glow * glow
                    val reach = DockGlowReachDp.dp.toPx() * (1f + 3f * motion.glowSpread.value)
                    drawRect(Color.White.copy(alpha = strength * 0.7f))
                    drawRect(
                        Brush.radialGradient(
                            0f to Color.White.copy(alpha = strength * 0.3f),
                            0.5f to Color.White.copy(alpha = strength * 0.11f),
                            1f to Color.Transparent,
                            center = glowAt(),
                            radius = reach * 2f,
                        ),
                    )
                }
            },
        )
    }
}

/** One physical rectangle drives the platter, both content clips and the refracted copy. */
@Composable
private fun DockSelection(
    items: List<BottomBarItem>,
    metrics: DockLayout,
    motion: DockMotion,
    labelStyle: TextStyle,
    innerWidth: Int,
    innerHeight: Int,
    glass: FlGlass,
    lensRaised: Boolean,
    dockSurfaceBackdrop: Backdrop,
    onActivate: (Int) -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val density = LocalDensity.current.density
    val ltr = LocalLayoutDirection.current == LayoutDirection.Ltr
    val lift = motion.lift.value.coerceIn(0f, 1f)
    val jelly = motion.jelly.value
    val position = motion.lens.value
    val growth = DockLensGrowth * 2 * density * lift
    val lens = metrics.lensAt(position) * density
    val width = ((lens + growth) * (1f + jelly)).roundToInt().coerceAtLeast(1)
    val height = ((innerHeight + growth) * (1f - jelly * DockJellyAspect)).roundToInt().coerceAtLeast(1)
    val center = metrics.centerAt(position) * density
    val left = ((if (ltr) center else innerWidth - center) - width / 2f).roundToInt()
    val top = ((innerHeight - height) / 2f).roundToInt()
    val lensPath = remember(left, top, width, height) {
        val rect = Rect(left.toFloat(), top.toFloat(), (left + width).toFloat(), (top + height).toFloat())
        val radius = min(width, height) / 2f
        Path().apply { addRoundRect(RoundRect(rect = rect, cornerRadius = CornerRadius(radius, radius))) }
    }
    val lensFrame = Modifier.layout { measurable, constraints ->
        val lensLayer = measurable.measure(Constraints.fixed(width, height))
        layout(constraints.maxWidth, constraints.maxHeight) { lensLayer.place(left, top) }
    }
    val raisedGlass = lensRaised
    if (raisedGlass) {
        Box(
            modifier = lensFrame.drawBackdrop(
                backdrop = dockSurfaceBackdrop,
                shape = { DockShape },
                effects = {
                    if (glass == FlGlass.Extreme) {
                        lens(5.5.dp.toPx() * lift, 4.3.dp.toPx() * lift, chromaticAberration = true)
                    } else {
                        lens(3.5.dp.toPx() * lift, 2.5.dp.toPx() * lift)
                    }
                },
                highlight = null,
                shadow = null,
            ),
        )
        Box(
            modifier = Modifier.fillMaxSize().drawWithContent {
                clipPath(lensPath, ClipOp.Difference) { this@drawWithContent.drawContent() }
            },
        ) {
            Box(
                modifier = lensFrame.dropShadow(
                    DockShape,
                    DropShadow(
                        radius = 5.dp,
                        offset = DpOffset(0.dp, 8.dp),
                        alpha = lift * if (scheme.isDark) 0.165f else 0.055f,
                        color = Color.Black,
                    ),
                ),
            )
        }
    }
    val indicator = if (glass != FlGlass.None) {
        remember(scheme) { scheme.dockGlassIndicator() }.copy(alpha = 0.85f)
    } else scheme.dockIndicatorColor()
    val fill = indicator.copy(alpha = if (raisedGlass) indicator.alpha * (1f - lift) else indicator.alpha)
    if (fill.alpha > 0f) Box(modifier = lensFrame.background(fill, DockShape))
    if (raisedGlass) {
        Box(
            modifier = lensFrame.border(
                1.1.dp,
                Brush.verticalGradient(
                    0f to Color.White.copy(alpha = lift * if (scheme.isDark) 0.38f else 0.8f),
                    0.55f to scheme.onSurface.copy(alpha = lift * 0.12f),
                    1f to Color.White.copy(alpha = lift * if (scheme.isDark) 0.24f else 0.65f),
                ),
                DockShape,
            ),
        )
    }
    Box(
        modifier = Modifier.fillMaxSize().drawBehind {
            val alpha = motion.hoverShow.value.coerceIn(0f, 1f)
            if (alpha > 0f && !raisedGlass) {
                val hover = motion.hover.value
                val x = metrics.centerAt(hover) * density
                val w = metrics.lensAt(hover) * density
                val radius = min(w, size.height) / 2f
                drawRoundRect(
                    color = scheme.onSurface.copy(alpha = 0.08f * alpha),
                    topLeft = Offset((if (ltr) x else size.width - x) - w / 2f, 0f),
                    size = size.copy(width = w),
                    cornerRadius = CornerRadius(radius, radius),
                )
            }
        },
    )
    // Cut the entire moving silhouette out of the neutral row, including in solid mode.
    // Only this row owns focus, accessibility actions and the badge descriptions.
    DockRow(
        items, metrics, motion, labelStyle, scheme.onSurfaceVariant, 1f,
        modifier = Modifier.drawWithContent {
            clipPath(lensPath, ClipOp.Difference) { this@drawWithContent.drawContent() }
        },
        onActivate = onActivate,
    )
    val refractContent = raisedGlass && glass == FlGlass.Extreme &&
        isRenderEffectSupported() && isRuntimeShaderSupported()
    val layer = if (refractContent) rememberGraphicsLayer() else null
    val primary = scheme.primary
    val lit = if (raisedGlass && scheme.isDark) {
        val light = 1f + 0.33f * lift
        primary.copy(
            red = min(primary.red * light, 1f),
            green = min(primary.green * light, 1f),
            blue = min(primary.blue * light, 1f),
        )
    } else primary
    DockRow(
        items, metrics, motion, labelStyle, lit, 1f + 0.16f * lift,
        modifier = Modifier.clearAndSetSemantics {}.drawWithContent {
            if (layer != null) {
                layer.record { this@drawWithContent.drawContent() }
            } else {
                clipPath(lensPath) { this@drawWithContent.drawContent() }
            }
        },
        onActivate = null,
    )
    if (layer != null) {
        val copy = rememberCanvasBackdrop {
            translate(-left.toFloat(), -top.toFloat()) { drawLayer(layer) }
        }
        Box(
            modifier = lensFrame.drawBackdrop(
                backdrop = copy,
                shape = { DockShape },
                effects = {
                    lens(11.2.dp.toPx() * lift, 14.dp.toPx() * lift, depthEffect = true, chromaticAberration = true)
                },
                highlight = null,
                shadow = null,
            ),
        )
    }
}

@Composable
private fun DockRow(
    items: List<BottomBarItem>,
    metrics: DockLayout,
    motion: DockMotion,
    labelStyle: TextStyle,
    color: Color,
    scale: Float,
    modifier: Modifier,
    onActivate: ((Int) -> Unit)?,
) {
    val direction = if (LocalLayoutDirection.current == LayoutDirection.Ltr) 1f else -1f
    Row(
        modifier = modifier.fillMaxSize().padding(horizontal = metrics.inset.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        items.forEachIndexed { index, item ->
            val activation = if (onActivate != null) {
                Modifier.dockTab(item) { onActivate(index) }
            } else Modifier
            Column(
                modifier = Modifier.width(metrics.cells[index].dp).fillMaxHeight()
                    .then(activation)
                    .graphicsLayer {
                        translationX = motion.parallax[index].value * size.width * direction
                        scaleX = scale
                        scaleY = scale
                    }
                    .padding(start = DockLabelInset, end = DockLabelInset, bottom = DockContentLift),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(DockLabelGap, Alignment.CenterVertically),
            ) {
                DockIcon(item, DockIconSize, color, fill = 1f)
                Text(
                    text = item.label,
                    color = color,
                    style = labelStyle,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.Center,
                )
            }
        }
    }
}

@Composable
private fun Modifier.dockTab(item: BottomBarItem, onActivate: () -> Unit): Modifier {
    var focused by remember { mutableStateOf(false) }
    val scheme = MaterialTheme.colorScheme
    return semantics(mergeDescendants = true) {
        role = Role.Tab
        selected = item.selected
        onClick(label = item.label) {
            onActivate()
            true
        }
    }.onKeyEvent { event ->
        when (event.key) {
            Key.Enter, Key.NumPadEnter, Key.Spacebar, Key.DirectionCenter -> {
                if (event.type == KeyEventType.KeyUp) onActivate()
                true
            }
            else -> false
        }
    }.onFocusChanged { focused = it.isFocused }
        .focusable()
        .then(
            if (focused) {
                Modifier.background(scheme.onSurface.copy(alpha = 0.1f), DockShape)
                    .border(2.dp, scheme.primary, DockShape)
            } else Modifier,
        )
}

@Composable
private fun DockIcon(item: BottomBarItem, size: Dp, color: Color, fill: Float, scale: Float = 1f) {
    Box(contentAlignment = Alignment.Center) {
        FlGlyphIcon(
            glyph = item.glyph,
            size = size,
            tint = color,
            fill = fill,
            modifier = Modifier.graphicsLayer {
                scaleX = scale
                scaleY = scale
            },
        )
        if (item.badge > 0) {
            UnreadBadge(
                count = item.badge,
                modifier = Modifier.align(Alignment.TopEnd).offset(x = 6.dp, y = 1.dp),
            )
        } else if (item.dot) {
            UnreadDot(modifier = Modifier.align(Alignment.TopEnd).offset(x = 2.dp, y = (-1).dp))
        }
    }
}

// Prism UI navigation_bar.dart uses a 500 ms expanding indicator and a 350 ms glyph fill/pop.
private val IndicatorStart = CubicBezierEasing(0.3f, 0f, 0.8f, 0.15f)
private val IndicatorEnd = CubicBezierEasing(0.05f, 0.7f, 0.1f, 1f)
private val IndicatorEasing = Easing { t ->
    if (t < 1f / 6f) IndicatorStart.transform(t * 6f) * 0.4f
    else 0.4f + IndicatorEnd.transform((t * 6f - 1f) / 5f) * 0.6f
}
private val GlyphEasing = CubicBezierEasing(0.645f, 0.045f, 0.355f, 1f)

@Composable
internal fun dockedBarInset(): Dp =
    DockedBarHeight + WindowInsets.systemBars.asPaddingValues().calculateBottomPadding()

@Composable
private fun DockedDock(
    items: List<BottomBarItem>,
    onSelect: (String) -> Unit,
    onReselect: (String) -> Unit,
    barAlpha: Float?,
    modifier: Modifier,
) {
    val colors = MaterialTheme.colorScheme
    val systemBottom = WindowInsets.systemBars.asPaddingValues().calculateBottomPadding()
    val surfaceAlpha = barAlpha?.coerceIn(0f, 1f) ?: 1f
    val selectedIndex = items.indexOfFirst { it.selected }.coerceAtLeast(0)
    val currentOnSelect by rememberUpdatedState(onSelect)
    val currentOnReselect by rememberUpdatedState(onReselect)
    Row(
        modifier = modifier.fillMaxWidth()
            .background(FlSurfaceLevel.floatingOf(colors).colorOf(colors).copy(alpha = surfaceAlpha))
            .padding(bottom = systemBottom)
            .height(DockedBarHeight),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        items.forEachIndexed { index, item ->
            key(item.key) {
                val selected = index == selectedIndex
                val activate = {
                    if (selected) currentOnReselect(item.key) else currentOnSelect(item.key)
                }
                Column(
                    modifier = Modifier.weight(1f).fillMaxHeight()
                        .pointerHoverIcon(PointerIcon.Hand)
                        .pointerInput(item.key, selected) {
                            if (selected) {
                                detectTapGestures(
                                    onDoubleTap = { activate() },
                                )
                            } else {
                                detectTapGestures(onTap = { activate() })
                            }
                        }
                        .dockTab(item, activate),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterVertically),
                ) {
                    DockedIcon(item, selected)
                    Text(
                        text = item.label,
                        color = if (selected) colors.onSurface else colors.onSurfaceVariant,
                        style = FlText.caption1.copy(fontWeight = FlText.emphasized),
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

@Composable
private fun DockedIcon(item: BottomBarItem, selected: Boolean) {
    val colors = MaterialTheme.colorScheme
    val target = if (selected) 1f else 0f
    val indicator by animateFloatAsState(target, tween(500, easing = IndicatorEasing))
    val fill by animateFloatAsState(target, tween(350, easing = GlyphEasing))
    val pop = remember { Animatable(1f) }
    var wasSelected by remember { mutableStateOf(selected) }
    LaunchedEffect(selected) {
        val shouldPop = selected && !wasSelected
        wasSelected = selected
        if (shouldPop) {
            pop.snapTo(0f)
            pop.animateTo(1f, tween(350, easing = LinearEasing))
        } else {
            pop.snapTo(1f)
        }
    }
    Box(modifier = Modifier.size(64.dp, 32.dp), contentAlignment = Alignment.Center) {
        Box(
            modifier = Modifier.fillMaxSize().graphicsLayer {
                alpha = indicator
                scaleX = indicator
            }.background(colors.dockIndicatorColor(), DockShape),
        )
        DockIcon(
            item = item,
            size = 24.dp,
            color = if (selected) colors.primary else colors.onSurfaceVariant,
            fill = fill,
            scale = 1f + 0.1f * sin(PI * pop.value).toFloat(),
        )
    }
}
