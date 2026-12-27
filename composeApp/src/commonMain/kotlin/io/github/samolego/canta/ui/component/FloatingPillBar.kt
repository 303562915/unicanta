package io.github.samolego.canta.ui.component

/*
 * Direct Kotlin/Compose port of Prism UI's GPL-3.0 NavigationDock and
 * LensContent implementation (commit c661c8040033daac613f12e8bedae0f4d061e69f).
 * The original source is preserved in reference/flclash and its license is
 * recorded in third_party/FlClash-LICENSE.txt and third_party/PrismUI-LICENSE.txt.
 */

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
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
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.dropShadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.shadow.Shadow as DropShadow
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.changedToUpIgnoreConsumed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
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
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.isSpecified
import androidx.compose.ui.unit.sp
import com.kyant.backdrop.Backdrop
import com.kyant.backdrop.backdrops.LayerBackdrop
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import com.kyant.backdrop.drawBackdrop
import com.kyant.backdrop.effects.blur
import com.kyant.backdrop.effects.colorControls
import com.kyant.backdrop.effects.lens
import com.kyant.backdrop.highlight.Highlight
import com.kyant.backdrop.shadow.Shadow
import io.github.samolego.canta.ui.fl.FlGlass
import io.github.samolego.canta.ui.fl.FlGlyph
import io.github.samolego.canta.ui.fl.FlGlyphIcon
import io.github.samolego.canta.ui.fl.FlNavBarStyle
import io.github.samolego.canta.ui.fl.FlSurfaceLevel
import io.github.samolego.canta.ui.fl.colorOf
import io.github.samolego.canta.ui.fl.isDark
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sign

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

// ---------------------------------------------------------------------------
// 布局常量：prism_ui/navigation_dock.dart（FlClash）与 v3ray MainNavigationBar.kt 同一套数。
// 参考源码在仓库 reference/flclash/。
// ---------------------------------------------------------------------------
private val DockBarHeight = 62.dp
private val DockBarPadding = 4.dp
private val DockEdgeMargin = 21.dp
private val DockShadowRoom = 8.dp
private val DockMaxItemExtent = 86.dp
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
// Direct Kotlin port of Prism UI `lib/navigation_dock.dart` / `lib/lens_content.dart`.
// Source commit: c661c8040033daac613f12e8bedae0f4d061e69f.
private const val DockLensGrowth = 8f
private const val DockJellyAspect = 1.4f
private const val DockOverdrag = 0.35f
private const val DockPullLimit = 7f / 32f

// v3ray / FlClash 的弹簧参数（MainNavigationBar.kt 420-455 行）。
private const val DockFollowStiffness = 1024f
private const val DockFollowRatio = 0.9f
private const val DockTravelStiffness = 260f
private const val DockTravelRatio = 0.72f
private const val DockSwellStiffness = 311f
private const val DockSwellRatio = 0.593f
private const val DockLiftStiffness = 420f
private const val DockTrackStiffness = 2000f
private const val DockLiftSnap = 0.975f
private const val DockLiftRelease = 0.04f
private const val DockGlowPeak = 0.06f
private const val DockGlowReachDp = 28f
private const val DockGlowInStiffness = 4000f
private const val DockGlowOutStiffness = 160f
private const val DockJellyStretch = 0.2f
private const val DockJellySquash = 0.15f
private const val DockJellySpeed = 3f
private const val DockJellyBrake = 25f
private const val DockTabPressScale = 1.16f
private const val DockPressGrowthDp = 16f

private fun dockRubberBand(overshoot: Float, limit: Float): Float {
    val pull = 1f - 1f / (abs(overshoot) * 0.55f / limit + 1f)
    return limit * pull * (if (overshoot < 0f) -1f else 1f)
}

private fun dockSaturate(value: Float): Float = 1f - 2f / ((kotlin.math.exp(2f * value.toDouble()) + 1.0).toFloat())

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
        return index + (dx - centers[index]) / pitchAt(index.toFloat())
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

// ---------------------------------------------------------------------------
// 入口：和原来一样的签名。
// ---------------------------------------------------------------------------
@Composable
fun FloatingPillBar(
    items: List<BottomBarItem>,
    onSelect: (String) -> Unit,
    onReselect: (String) -> Unit = {},
    backdrop: LayerBackdrop? = null,
    style: FlNavBarStyle = FlNavBarStyle.Floating,
    glass: FlGlass = FlGlass.Standard,
    lensSeeThrough: Boolean = true,
    barAlpha: Float? = null,
    equalItemWidths: Boolean = false,
    contentWidth: Dp? = null,
    onGlassActiveChange: (Boolean) -> Unit = {},
    modifier: Modifier = Modifier,
) {
    if (items.isEmpty()) return
    if (style == FlNavBarStyle.Docked) {
        DockedDock(items, onSelect, onReselect, modifier)
        return
    }
    FloatingDock(
        items = items,
        onSelect = onSelect,
        onReselect = onReselect,
        backdrop = backdrop,
        glass = glass,
        lensSeeThrough = lensSeeThrough,
        contentWidth = contentWidth,
        onGlassActiveChange = onGlassActiveChange,
        modifier = modifier,
    )
}

// ---------------------------------------------------------------------------
// 按 v3ray MainNavigationBar.kt 的 GlassDockLayout 移植：
//  - 弹簧用 DockMotion + withFrameNanos 帧循环（换目标保留速度，跟手）；
//  - 镜片与底板都是 width(maxLens).fillMaxHeight()、默认中心原点缩放，上下对称；
//  - 镜片里的图标是「隐形主色行」被 layerBackdrop 录下来，由镜片折射/放大，不再单独缩放内容。
// ---------------------------------------------------------------------------
@Composable
private fun FloatingDock(
    items: List<BottomBarItem>,
    onSelect: (String) -> Unit,
    onReselect: (String) -> Unit,
    backdrop: LayerBackdrop?,
    glass: FlGlass,
    lensSeeThrough: Boolean,
    contentWidth: Dp?,
    onGlassActiveChange: (Boolean) -> Unit,
    modifier: Modifier,
) {
    val colors = MaterialTheme.colorScheme
    val dark = colors.isDark
    val density = LocalDensity.current
    val haptics = LocalHapticFeedback.current
    val ltr = LocalLayoutDirection.current == LayoutDirection.Ltr
    val viewConfiguration = LocalViewConfiguration.current
    val textMeasurer = rememberTextMeasurer()

    val glassEnabled = glass != FlGlass.None
    // 玻璃主体采样页面；选中镜片另采样独立的导航内容层，两个材质各自着色，避免白色叠加。
    val glassOn = glassEnabled
    val lensGlass = glassOn && lensSeeThrough && backdrop != null

    val systemBottom = WindowInsets.systemBars.asPaddingValues().calculateBottomPadding()
    val bottomMargin = maxOf(DockEdgeMargin, systemBottom)

    val selectedIndex = items.indexOfFirst { it.selected }.coerceAtLeast(0)
    val lastIndex = items.lastIndex
    val tabsCount = items.size

    val currentItems by rememberUpdatedState(items)
    val currentSelected by rememberUpdatedState(selectedIndex)
    val currentOnSelect by rememberUpdatedState(onSelect)
    val currentOnReselect by rememberUpdatedState(onReselect)
    val currentOnGlassActiveChange by rememberUpdatedState(onGlassActiveChange)

    // 仅玻璃档位录制页面；关闭玻璃时通知宿主停止额外离屏层。
    LaunchedEffect(glassOn, backdrop) {
        currentOnGlassActiveChange(glassOn && backdrop != null)
    }
    DisposableEffect(Unit) { onDispose { currentOnGlassActiveChange(false) } }

    val labelStyle = TextStyle(
        fontWeight = FontWeight.Medium,
        fontSize = DockLabelSize,
        lineHeight = DockLabelLeading,
    )
    val barShape: Shape = RoundedCornerShape(percent = 50)
    val surface = FlSurfaceLevel.floatingOf(colors).colorOf(colors)
    val containerColor = surface
    val shadowColor = Color.Black
    val shadowStrength = if (dark) 3f else 1f
    val hairlineColor = when {
        !glassOn -> colors.outlineVariant.copy(alpha = 0.45f)
        dark -> Color.White.copy(alpha = 0.12f)
        else -> Color.Black.copy(alpha = 0.105f)
    }
    val platterColor = if (dark) lerp(colors.secondary, Color.Black, 0.88f) else colors.secondaryContainer
    // Prism UI LiquidGlassStyle.pill: 28% sharp + 72% sigma-15.6 haze, with its measured tint.
    val glassTint = if (dark) colors.surfaceContainerHighest.copy(alpha = 0.48f) else Color(0x93F4F4F4)

    // Prism UI LensContent keeps a separate captured tab row; the copy itself has no white plate.
    val tabsBackdrop = if (lensGlass) rememberLayerBackdrop() else null
    val lensBackdrop = tabsBackdrop
    // LensGlass samples the rendered dock surface, not only the page behind it.
    val barBackdrop = if (lensGlass) rememberLayerBackdrop() else null

    Box(
        modifier = modifier.fillMaxWidth(),
        contentAlignment = Alignment.BottomCenter,
    ) {
        val cap: Dp = if (tabsCount >= DockFullWidthCount) Dp.Unspecified else (DockMaxItemExtent * tabsCount + DockBarPadding * 4)
        Box(
            modifier = Modifier
                .padding(
                    start = DockEdgeMargin,
                    end = DockEdgeMargin,
                    top = DockShadowRoom,
                    bottom = bottomMargin,
                )
                .height(DockBarHeight)
                .then(if (cap.isSpecified) Modifier.widthIn(max = cap) else Modifier)
                .fillMaxWidth(),
        ) {
            DockBarContent(
                items = items,
                labels = items.map { it.label },
                labelStyle = labelStyle,
                selectedIndex = selectedIndex,
                lastIndex = lastIndex,
                backdrop = backdrop,
                lensBackdrop = lensBackdrop,
                tabsBackdrop = tabsBackdrop,
                barBackdrop = barBackdrop,
                glass = glass,
                glassOn = glassOn,
                lensGlass = lensGlass,
                containerColor = containerColor,
                platterColor = platterColor,
                glassTint = glassTint,
                shadowColor = shadowColor,
                shadowStrength = shadowStrength,
                hairlineColor = hairlineColor,
                barShape = barShape,
                textMeasurer = textMeasurer,
                density = density,
                ltr = ltr,
                haptics = haptics,
                viewConfiguration = viewConfiguration,
                currentItems = { currentItems },
                currentSelected = { currentSelected },
                currentOnSelect = { currentOnSelect(it) },
                currentOnReselect = { currentOnReselect(it) },
            )
        }
    }
}

@Composable
private fun DockGlassSurface(
    backdrop: Backdrop,
    shape: Shape,
    tint: Color,
    saturation: Float,
    modifier: Modifier = Modifier,
) {
    Box(modifier = modifier) {
        // Prism pill: draw the sharp sample first; overlay 72% haze to leave 28% sharp visible.
        Box(
            modifier = Modifier
                .fillMaxSize()
                .drawBackdrop(
                    backdrop = backdrop,
                    shape = { shape },
                    effects = { colorControls(saturation = saturation) },
                    highlight = null,
                    shadow = null,
                ),
        )
        Box(
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer { alpha = 0.72f }
                .drawBackdrop(
                    backdrop = backdrop,
                    shape = { shape },
                    effects = {
                        colorControls(saturation = saturation)
                        blur(15.6.dp.toPx())
                    },
                    highlight = null,
                    shadow = null,
                ),
        )
        Box(
            modifier = Modifier
                .fillMaxSize()
                .clip(shape)
                .background(tint),
        )
    }
}

@Composable
private fun DockBarContent(
    items: List<BottomBarItem>,
    labels: List<String>,
    labelStyle: TextStyle,
    selectedIndex: Int,
    lastIndex: Int,
    backdrop: LayerBackdrop?,
    lensBackdrop: Backdrop?,
    tabsBackdrop: LayerBackdrop?,
    barBackdrop: LayerBackdrop?,
    glass: FlGlass,
    glassOn: Boolean,
    lensGlass: Boolean,
    containerColor: Color,
    platterColor: Color,
    glassTint: Color,
    shadowColor: Color,
    shadowStrength: Float,
    hairlineColor: Color,
    barShape: Shape,
    textMeasurer: androidx.compose.ui.text.TextMeasurer,
    density: Density,
    ltr: Boolean,
    haptics: androidx.compose.ui.hapticfeedback.HapticFeedback,
    viewConfiguration: androidx.compose.ui.platform.ViewConfiguration,
    currentItems: () -> List<BottomBarItem>,
    currentSelected: () -> Int,
    currentOnSelect: (String) -> Unit,
    currentOnReselect: (String) -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val isDark = scheme.isDark
    val glassSaturation = if (isDark) 1.925f else 2.1f
    val tabsCount = items.size

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val barWidthPx = constraints.maxWidth.toFloat()
        val innerPadPx = with(density) { DockBarPadding.toPx() }
        val contentWidthPx = (barWidthPx - innerPadPx * 2f).coerceAtLeast(1f)
        val innerHeightPx = (constraints.maxHeight - innerPadPx * 2f).coerceAtLeast(1f)

        val labelWidthsPx = remember(labels, labelStyle) {
            labels.map { label ->
                textMeasurer.measure(
                    AnnotatedString(label),
                    style = labelStyle,
                    maxLines = 1,
                ).size.width.toFloat()
            }
        }
        val metrics = remember(contentWidthPx, labelWidthsPx) {
            dockLayout(contentWidthPx / density.density, labelWidthsPx.map { it / density.density })
        }
        val metricsState = rememberUpdatedState(metrics)
        val contentState = rememberUpdatedState(contentWidthPx)
        val innerPadState = rememberUpdatedState(innerPadPx)
        val ltrState = rememberUpdatedState(ltr)
        val selectedState = rememberUpdatedState(selectedIndex)

        val labelInsetPx = with(density) { DockLabelInset.toPx() }
        val renderedLabelStyle = remember(labelStyle, metrics, labelWidthsPx) {
            var scale = 1f
            metrics.cells.forEachIndexed { index, cell ->
                val room = cell * density.density - labelInsetPx * 2f
                val width = labelWidthsPx[index]
                if (room > 0f && width > room) scale = min(scale, room / width)
            }
            labelStyle.copy(fontSize = labelStyle.fontSize * max(scale, DockMinLabelScale))
        }


        // ---- 弹簧 + 帧循环（v3ray DockMotion） ----
        val wakeChannel = remember { Channel<Unit>(Channel.CONFLATED) }
        val motion = remember { DockMotion(selectedIndex.toFloat()) { wakeChannel.trySend(Unit) } }
        var pressedIndex by remember { mutableIntStateOf(-1) }
        var dragging by remember { mutableStateOf(false) }
        var dropping by remember { mutableStateOf(false) }
        var pressX by remember { mutableFloatStateOf(0f) }
        val glowX = remember { mutableFloatStateOf(0f) }
        val glowY = remember { mutableFloatStateOf(0f) }
        val lastTapAt = remember { longArrayOf(0L) }

        LaunchedEffect(motion) {
            var lastFrame = 0L
            while (isActive) {
                if (!motion.anyActive()) {
                    wakeChannel.receive()
                    lastFrame = 0L
                }
                withFrameNanos { now ->
                    val dt = if (lastFrame == 0L) {
                        1f / 60f
                    } else {
                        ((now - lastFrame) / 1_000_000_000f).coerceIn(1f / 240f, 1f / 60f)
                    }
                    lastFrame = now
                    val velocity = motion.lens.velocity
                    val braking = max(0f, -motion.lens.acceleration * sign(velocity))
                    motion.jelly.to(
                        DockJellyStretch * dockSaturate(abs(velocity) / DockJellySpeed) -
                            DockJellySquash * dockSaturate(braking / DockJellyBrake),
                        100f,
                        0.4f,
                    )
                    motion.step(dt)
                    if (dropping && pressedIndex < 0 && motion.lift.value >= DockLiftSnap &&
                        abs(motion.lens.target - motion.lens.value) <= DockLiftRelease
                    ) {
                        dropping = false
                        motion.lift.to(0f, DockLiftStiffness, 1f)
                    }
                }
            }
        }

        val positionAt: (Float) -> Float = { x ->
            val local = x - innerPadState.value
            val dx = if (ltrState.value) local else contentState.value - local
            val raw = metricsState.value.positionOf(dx / density.density)
            val last = lastIndex.toFloat()
            when {
                raw < 0f -> dockRubberBand(raw, DockOverdrag)
                raw > last -> last + dockRubberBand(raw - last, DockOverdrag)
                else -> raw
            }
        }
        val indexAt: (Float) -> Int = { position ->
            metricsState.value.indexAt(metricsState.value.centerAt(position)).coerceIn(0, lastIndex)
        }

        val tap: (Int, Long) -> Unit = { index, uptime ->
            val current = currentSelected()
            if (index != current) {
                lastTapAt[0] = 0L
                currentItems().getOrNull(index)?.let { currentOnSelect(it.key) }
            } else {
                val previous = lastTapAt[0]
                if (previous != 0L && uptime - previous in 1..viewConfiguration.doubleTapTimeoutMillis) {
                    lastTapAt[0] = 0L
                    currentItems().getOrNull(index)?.let { currentOnReselect(it.key) }
                } else {
                    lastTapAt[0] = uptime
                }
            }
        }
        val select: (Int) -> Unit = { index ->
            currentItems().getOrNull(index)?.let { currentOnSelect(it.key) }
        }

        val gestureModifier = Modifier.pointerInput(motion, tabsCount) {
            val slop = min(viewConfiguration.touchSlop, 2.dp.toPx())
            val tracker = VelocityTracker()
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false)
                var pressed = indexAt(positionAt(down.position.x))
                pressedIndex = pressed
                pressX = down.position.x
                dragging = false
                dropping = false
                tracker.resetTracking()
                tracker.addPosition(down.uptimeMillis, down.position)
                glowX.floatValue = down.position.x
                glowY.floatValue = down.position.y
                motion.glowSpread.jumpTo(0f)
                motion.glow.to(1f, DockGlowInStiffness, 1f)
                motion.swell.to(1f, DockSwellStiffness, DockSwellRatio)
                motion.lift.to(1f, DockLiftStiffness, 1f)
                motion.lens.to(pressed.toFloat(), DockTravelStiffness, DockTravelRatio)
                motion.wake()

                var wasDragging = false
                while (true) {
                    val event = awaitPointerEvent()
                    val change = event.changes.firstOrNull { it.id == down.id } ?: break
                    val up = change.changedToUpIgnoreConsumed()
                    if (up || !change.pressed) {
                        tracker.addPosition(change.uptimeMillis, change.position)
                        val velocityX = tracker.calculateVelocity().x
                        val target = if (up && wasDragging) {
                            val pitch = metricsState.value.pitchAt(motion.lens.target) * density.density
                            val direction = if (ltrState.value) 1f else -1f
                            val lead = velocityX / pitch.coerceAtLeast(1f) * direction * 0.1f
                            (motion.lens.target + lead).roundToInt()
                                .coerceIn(pressed - 1, pressed + 1)
                                .coerceIn(0, lastIndex)
                        } else {
                            pressed
                        }
                        pressedIndex = -1
                        dragging = false
                        dropping = true
                        motion.lens.to(
                            (if (up) target else selectedState.value).toFloat(),
                            DockTravelStiffness,
                            DockTravelRatio,
                        )
                        motion.swell.to(0f, DockSwellStiffness, DockSwellRatio)
                        motion.stretch.to(0f, DockTrackStiffness, 1f)
                        motion.glow.to(0f, DockGlowOutStiffness, 1f)
                        motion.glowSpread.to(1f, DockGlowOutStiffness, 1f)
                        motion.wake()
                        if (up) {
                            if (wasDragging) select(target) else tap(target, change.uptimeMillis)
                        }
                        break
                    }

                    tracker.addPosition(change.uptimeMillis, change.position)
                    glowX.floatValue = change.position.x
                    glowY.floatValue = change.position.y
                    if (!dragging && abs(change.position.x - pressX) >= slop) {
                        dragging = true
                        wasDragging = true
                    }
                    if (dragging) {
                        change.consume()
                        val width = size.width.toFloat()
                        val overshoot = change.position.x - change.position.x.coerceIn(0f, width)
                        val limit = minOf(size.width, size.height) * DockPullLimit
                        motion.stretch.to(dockRubberBand(overshoot, limit), DockTrackStiffness, 1f)
                        val position = positionAt(change.position.x)
                        motion.lens.to(position, DockFollowStiffness, DockFollowRatio)
                        val slot = indexAt(position)
                        if (slot != pressedIndex) {
                            pressedIndex = slot
                            pressed = slot
                            haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                        }
                    }
                    motion.wake()
                }
            }
        }

        // 外部选中变化时镜片滑过去（不抬升）；第一次跳过。
        var selectionSeen by remember { mutableStateOf(false) }
        LaunchedEffect(selectedIndex) {
            if (selectionSeen) {
                if (pressedIndex < 0) {
                    motion.lens.to(selectedIndex.toFloat(), DockTravelStiffness, DockTravelRatio)
                    motion.wake()
                }
            } else {
                selectionSeen = true
            }
        }

        // Read the springs in composition so every frame invalidates the dock's layers.
        // Reading them only inside draw/layer lambdas left the lens visually static.
        val lensPosition = motion.lens.value
        val liftProgress = motion.lift.value
        val jellyValue = motion.jelly.value
        val stretchValue = motion.stretch.value
        val swellValue = motion.swell.value
        val glowValue = motion.glow.value
        val glowSpreadValue = motion.glowSpread.value

        val lensSurfaceBackdrop = barBackdrop ?: backdrop
        // Prism lensRect: both axes grow with lift and share the jelly geometry.
        // The same Rect is used by the lens layers and by the normal-row exclusion clip.
        val lensRectForDraw: () -> Rect = {
            val progress = liftProgress
            val lens = metricsState.value.lensAt(lensPosition) * density.density
            val center = metricsState.value.centerAt(lensPosition) * density.density
            val growth = with(density) { (DockLensGrowth * 2f).dp.toPx() } * progress
            val width = (lens + growth) * (1f + jellyValue)
            val heightScale = (1f - jellyValue * DockJellyAspect).coerceAtLeast(0.2f)
            val height = (innerHeightPx + growth) * heightScale
            val centerX = if (ltrState.value) center else contentWidthPx - center
            val centerY = innerHeightPx / 2f
            Rect(
                left = centerX - width / 2f,
                top = centerY - height / 2f,
                right = centerX + width / 2f,
                bottom = centerY + height / 2f,
            )
        }
        val lensRect = lensRectForDraw()
        val lensOffset = IntOffset(lensRect.left.roundToInt(), lensRect.top.roundToInt())
        val lensWidth = with(density) { lensRect.width.toDp() }
        val lensHeight = with(density) { lensRect.height.toDp() }

        Box(
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    val width = size.width.coerceAtLeast(1f)
                    val grow = min(with(density) { DockPressGrowthDp.dp.toPx() } / width, 0.25f)
                    val pull = stretchValue
                    val scale = 1f + grow * swellValue
                    scaleX = scale * (1f + abs(pull) / width * 0.5f)
                    scaleY = scale
                    translationX = pull
                }
                .then(gestureModifier)
                .then(
                    if (glassOn) {
                        Modifier
                            .dropShadow(
                                shape = barShape,
                                shadow = DropShadow(
                                    radius = 24.dp,
                                    color = shadowColor,
                                    offset = DpOffset(0.dp, 8.dp),
                                    alpha = 0.08f * shadowStrength,
                                ),
                            )
                            .dropShadow(
                                shape = barShape,
                                shadow = DropShadow(
                                    radius = 3.dp,
                                    color = shadowColor,
                                    offset = DpOffset(0.dp, 1.dp),
                                    alpha = 0.04f * shadowStrength,
                                ),
                            )
                            .border(0.67.dp, hairlineColor, barShape)
                    } else {
                        Modifier.background(containerColor, barShape)
                    },
                ),
        ) {
            // 主体 pill 是 Prism 的两段 haze：28% 清晰背景 + 72% sigma=15.6 模糊，
            // 最后只叠一次主题 tint；避免用单次模糊或重复白底模拟。
            if (glassOn && backdrop != null) {
                DockGlassSurface(
                    backdrop = backdrop,
                    shape = barShape,
                    tint = glassTint,
                    saturation = glassSaturation,
                    modifier = Modifier
                        .fillMaxSize()
                        .then(if (barBackdrop != null) Modifier.layerBackdrop(barBackdrop) else Modifier),
                )
            } else {
                Box(modifier = Modifier.fillMaxSize().background(containerColor, barShape))
            }

            // 触摸光（v3ray glow）：裁在胶囊内，压在玻璃上、图标下。
            if (glassOn) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .clip(barShape)
                        .drawBehind {
                            val glow = glowValue
                            if (glow > 0f) {
                                val strength = DockGlowPeak * glow * glow
                                val reach = DockGlowReachDp.dp.toPx() * (1f + 3f * glowSpreadValue)
                                drawRect(
                                    Brush.radialGradient(
                                        0f to Color.White.copy(alpha = strength),
                                        1f to Color.Transparent,
                                        center = Offset(
                                            glowX.floatValue.coerceIn(0f, size.width),
                                            glowY.floatValue.coerceIn(0f, size.height),
                                        ),
                                        radius = reach,
                                    ),
                                )
                            }
                        },
                )
            }

            // 内容不裁到胶囊：长按镜片抬高时要能超出底栏上下（FlClash 的 lift）。
            Box(modifier = Modifier.fillMaxSize()) {
                Box(modifier = Modifier.fillMaxSize().padding(DockBarPadding)) {
                    // 1) 选中底板：静止态维持主题选中色；抬升时淡出，由独立镜片层接管材质。
                    Box(
                        modifier = Modifier
                            .graphicsLayer { alpha = (1f - liftProgress).coerceIn(0f, 1f) }
                            .offset { lensOffset }
                            .width(lensWidth)
                            .height(lensHeight)
                            .clip(barShape)
                            .background(platterColor.copy(alpha = 0.85f)),
                    )

                    // 2) 外层 LensGlass：在可见导航行之前，和 Prism 的 _GlassLens 顺序一致。
                    if (lensGlass && lensBackdrop != null && lensSurfaceBackdrop != null) {
                        Box(
                            modifier = Modifier
                                .offset { lensOffset }
                                .width(lensWidth)
                                .height(lensHeight)
                                .drawBackdrop(
                                    backdrop = lensSurfaceBackdrop,
                                    shape = { RoundedCornerShape(percent = 50) },
                                    effects = {
                                        val progress = liftProgress
                                        lens(
                                            5.5.dp.toPx() * progress,
                                            4.3.dp.toPx() * progress,
                                            chromaticAberration = glass == FlGlass.Extreme,
                                        )
                                    },
                                    highlight = {
                                        Highlight(
                                            width = 1.1.dp,
                                            blurRadius = 0.55.dp,
                                            alpha = liftProgress * 0.6f,
                                        )
                                    },
                                    shadow = {
                                        Shadow(
                                            radius = 5.dp,
                                            offset = DpOffset(0.dp, 8.dp),
                                            alpha = liftProgress *
                                                (if (isDark) 0.165f else 0.055f),
                                            color = shadowColor,
                                        )
                                    },
                                ),
                        )
                    }

                    // 3) 可见的图标行：选中格主色，其它 onSurfaceVariant。
                    //    镜片抬起时用 Difference 裁掉镜片胶囊，内部改由 LensContent 绘制主色拷贝。
                    Row(
                        modifier = Modifier
                            .fillMaxSize()
                            .then(
                                if (lensGlass) {
                                    Modifier.drawWithContent {
                                        if (liftProgress > 0.001f) {
                                            val rect = lensRectForDraw()
                                            val radius = min(rect.width, rect.height) / 2f
                                            val lensPath = Path().apply {
                                                addRoundRect(
                                                    RoundRect(
                                                        rect = rect,
                                                        cornerRadius = CornerRadius(radius, radius),
                                                    )
                                                )
                                            }
                                            clipPath(lensPath, ClipOp.Difference) {
                                                this@drawWithContent.drawContent()
                                            }
                                        } else {
                                            drawContent()
                                        }
                                    }
                                } else {
                                    Modifier
                                },
                            )
                            .padding(horizontal = with(density) { metrics.inset.dp }),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        items.forEachIndexed { index, item ->
                            DockEntry(
                                item = item,
                                tinted = index == selectedIndex,
                                widthDp = metrics.cells[index],
                                labelStyle = renderedLabelStyle,
                                scale = { 1f },
                                onActivate = {
                                    if (index == currentSelected()) currentOnReselect(item.key)
                                    else currentOnSelect(item.key)
                                },
                            )
                        }
                    }

                    // 3) Prism UI LensContent: capture the tab row in its own layer; the copy has no
                    //    background plate. Only the selected content is lifted to primary.
                    if (tabsBackdrop != null) {
                        Row(
                            modifier = Modifier
                                .fillMaxSize()
                                .clearAndSetSemantics {}
                                .alpha(0f)
                                .layerBackdrop(tabsBackdrop)
                                .padding(horizontal = with(density) { metrics.inset.dp }),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            items.forEachIndexed { index, item ->
                                DockEntry(
                                    item = item,
                                    tinted = true,
                                    widthDp = metrics.cells[index],
                                    labelStyle = renderedLabelStyle,
                                    scale = { 1f + (DockTabPressScale - 1f) * liftProgress },
                                    onActivate = {},
                                )
                            }
                        }
                    }

                    // 4) 内层 LensContent：Standard 显示清晰主色，Extreme 额外折射；无白色底板。
                    //    与 Prism LensContent 一样，只放大透镜内的内容拷贝，不缩放整行采样层。
                    if (lensGlass && lensBackdrop != null) {
                        Box(
                            modifier = Modifier
                                .offset { lensOffset }
                                .width(lensWidth)
                                .height(lensHeight)
                                .drawBackdrop(
                                    backdrop = lensBackdrop,
                                    shape = { RoundedCornerShape(percent = 50) },
                                    effects = {
                                        if (glass == FlGlass.Extreme) {
                                            val progress = liftProgress
                                            lens(
                                                11.2.dp.toPx() * progress,
                                                14.dp.toPx() * progress,
                                                depthEffect = true,
                                                chromaticAberration = true,
                                            )
                                        }
                                    },
                                    highlight = null,
                                    shadow = null,
                                    onDrawBackdrop = { drawBackdrop ->
                                        val copyScale = 1f + (DockTabPressScale - 1f) * liftProgress
                                        val center = Offset(size.width / 2f, size.height / 2f)
                                        withTransform({ scale(copyScale, copyScale, center) }) {
                                            drawBackdrop()
                                        }
                                    },
                                ),
                        )
                    }
                }
            }
        }
    }
}

// ---------------------------------------------------------------------------
// 停靠形态：普通实色底栏（不是玻璃 dock）。
// ---------------------------------------------------------------------------
@Composable
private fun DockedDock(
    items: List<BottomBarItem>,
    onSelect: (String) -> Unit,
    onReselect: (String) -> Unit,
    modifier: Modifier,
) {
    val colors = MaterialTheme.colorScheme
    val systemBottom = WindowInsets.systemBars.asPaddingValues().calculateBottomPadding()
    val selectedIndex = items.indexOfFirst { it.selected }.coerceAtLeast(0)
    val labelStyle = TextStyle(
        fontWeight = FontWeight.Medium,
        fontSize = DockLabelSize,
        lineHeight = DockLabelLeading,
    )
    Row(
        modifier = modifier
            .fillMaxWidth()
            .background(FlSurfaceLevel.floatingOf(colors).colorOf(colors))
            .padding(bottom = systemBottom),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        items.forEachIndexed { index, item ->
            DockEntry(
                item = item,
                tinted = index == selectedIndex,
                widthDp = null,
                labelStyle = labelStyle,
                scale = { 1f },
                modifier = Modifier.weight(1f).height(DockBarHeight),
                onActivate = {
                    if (index == selectedIndex) onReselect(item.key) else onSelect(item.key)
                },
            )
        }
    }
}

@Composable
private fun DockEntry(
    item: BottomBarItem,
    tinted: Boolean,
    widthDp: Float?,
    labelStyle: TextStyle,
    scale: () -> Float,
    modifier: Modifier = Modifier,
    onActivate: () -> Unit,
) {
    val color = if (tinted) {
        MaterialTheme.colorScheme.primary
    } else {
        MaterialTheme.colorScheme.onSurfaceVariant
    }
    Column(
        modifier = modifier
            .then(if (widthDp != null) Modifier.width(widthDp.dp) else Modifier)
            .fillMaxHeight()
            .semantics(mergeDescendants = true) {
                role = Role.Tab
                selected = item.selected
                onClick(label = item.label) {
                    onActivate()
                    true
                }
            }
            .graphicsLayer {
                val s = scale()
                scaleX = s
                scaleY = s
            }
            .padding(bottom = DockContentLift),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(DockLabelGap, Alignment.CenterVertically),
    ) {
        Box(contentAlignment = Alignment.Center) {
            FlGlyphIcon(
                glyph = item.glyph,
                size = DockIconSize,
                tint = color,
                fill = 1f,
            )
            if (item.badge > 0) {
                UnreadBadge(
                    count = item.badge,
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .offset(x = 6.dp, y = 1.dp),
                )
            } else if (item.dot) {
                UnreadDot(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .offset(x = 2.dp, y = (-1).dp),
                )
            }
        }
        Text(
            text = item.label,
            color = color,
            style = labelStyle,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(horizontal = DockLabelInset),
        )
    }
}
