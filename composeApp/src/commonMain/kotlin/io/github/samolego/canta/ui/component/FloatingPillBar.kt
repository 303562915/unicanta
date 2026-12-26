package io.github.samolego.canta.ui.component

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.SpringSpec
import androidx.compose.animation.core.spring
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.dropShadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.shadow.Shadow as DropShadow
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kyant.backdrop.backdrops.LayerBackdrop
import com.kyant.backdrop.drawBackdrop
import com.kyant.backdrop.effects.blur
import com.kyant.backdrop.effects.lens
import com.kyant.backdrop.effects.vibrancy
import com.kyant.backdrop.highlight.Highlight
import com.kyant.backdrop.shadow.Shadow
import io.github.samolego.canta.ui.fl.FlGlass
import io.github.samolego.canta.ui.fl.FlGlyph
import io.github.samolego.canta.ui.fl.FlGlyphIcon
import io.github.samolego.canta.ui.fl.FlNavBarStyle
import io.github.samolego.canta.ui.fl.FlSurfaceLevel
import io.github.samolego.canta.ui.fl.colorOf
import io.github.samolego.canta.ui.fl.isDark
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.pow
import kotlin.math.roundToInt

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
// 从 FlClash 的 plugins/prism_ui/lib/navigation_dock.dart 逐项搬过来的常量。
// 参考文件在仓库 reference/flclash/ 下。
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
private val DockWidestPhone = 440.dp
private val DockIconSize = 28.dp
private val DockLabelGap = 1.dp
private val DockLabelInset = 2.dp
private val DockLabelSize = 10.sp
private val DockLabelLeading = 12.sp
private val DockContentLift = 1.dp
private val DockMinLabelSize = 9.sp
// FlClash 的 _lensMagnify = 0.16（镜片里内容放大 16%）；用户明确要"清晰、不要放大"，这里置 0。
private const val DockLensMagnify = 0f
private const val DockLensGrowth = 8f
private const val DockLiftSnap = 0.975f
private const val DockLiftRelease = 0.04f
private const val DockJellyAspect = 1.4f
private const val DockOverdrag = 0.35f
private const val DockPullLimit = 7f / 32f
private const val DockPullStretch = 0.5f

// FlClash 的 SpringDescription：withDampingRatio 的照抄；withDurationAndBounce 按
// stiffness = (2π/period)^2、dampingRatio = 1 - bounce 换算成 Compose 的 spring()。
private fun dockSpring(dampingRatio: Float, stiffness: Float): SpringSpec<Float> =
    spring(dampingRatio = dampingRatio, stiffness = stiffness, visibilityThreshold = 0.001f)

private fun dockSpring(durationMs: Int, bounce: Float = 0f): SpringSpec<Float> {
    val period = durationMs / 1000f
    val stiffness = (2f * PI.toFloat() / period).pow(2)
    return dockSpring(dampingRatio = 1f - bounce, stiffness = stiffness)
}

private val DockTrackSpring = dockSpring(120)
private val DockPressSpring = dockSpring(dampingRatio = 0.593f, stiffness = 311f)
private val DockFollowSpring = dockSpring(dampingRatio = 0.9f, stiffness = 1024f)
private val DockLiftSpring = dockSpring(250)
private val DockTravelSpring = dockSpring(400, bounce = 0.15f)
private val DockJellySpring = dockSpring(dampingRatio = 0.4f, stiffness = 100f)
private val DockSettleSpring = dockSpring(500, bounce = 0.32f)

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
        return index + (dx - centers[index]) / pitchAt(index.toFloat())
    }

    /** 镜片在 position 处时的矩形：[left, top, width, height]，相对底栏内容区左上角（dp）。 */
    fun lensRect(position: Float, stretch: Float, height: Float, lift: Float): FloatArray {
        val growth = DockLensGrowth * 2f * lift
        val width = (lensAt(position) + growth) * (1f + stretch)
        val lensHeight = (height + growth) * (1f - stretch * DockJellyAspect)
        return floatArrayOf(
            centerAt(position) - width / 2f,
            (height - lensHeight) / 2f,
            width,
            lensHeight,
        )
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

/** navigation_dock.dart 的 _dockLayout：按标题宽度排 cell / lens。 */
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
// 入口：和原来一样的签名，内部换成 FlClash 的 dock。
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
    /** 保留旧参数；FlClash 的 dock 没有 alpha 覆盖，这里忽略。 */
    barAlpha: Float? = null,
    /** 保留旧参数；FlClash 按标题宽度排布，这里忽略。 */
    equalItemWidths: Boolean = false,
    /** 只有两格等场景收窄胶囊；null = FlClash 的默认宽度。 */
    contentWidth: Dp? = null,
    /** 玻璃要采样页面背景的开始/结束（宿主据此只在需要时录制页面）。 */
    onGlassActiveChange: (Boolean) -> Unit = {},
    modifier: Modifier = Modifier,
) {
    if (items.isEmpty()) return
    if (style == FlNavBarStyle.Docked) {
        DockedDock(items, onSelect, onReselect, glass, backdrop, modifier)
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
// navigation_dock.dart 的 NavigationDock + FloatingNavigationBar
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
    val glassEnabled = glass != FlGlass.None
    val barGlass = glassEnabled && backdrop != null
    val haptics = LocalHapticFeedback.current
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    val textMeasurer = rememberTextMeasurer()
    val systemBottom = WindowInsets.systemBars.asPaddingValues().calculateBottomPadding()
    val bottomMargin = maxOf(DockEdgeMargin, systemBottom)

    val selectedIndex = items.indexOfFirst { it.selected }.coerceAtLeast(0)
    val lastIndex = items.lastIndex

    val lens = remember { Animatable(selectedIndex.toFloat()) }
    val lift = remember { Animatable(0f) }
    val swell = remember { Animatable(0f) }
    val stretch = remember { Animatable(0f) }

    val currentItems by rememberUpdatedState(items)
    val currentSelected by rememberUpdatedState(selectedIndex)
    val currentOnSelect by rememberUpdatedState(onSelect)
    val currentOnReselect by rememberUpdatedState(onReselect)
    val currentOnGlassActiveChange by rememberUpdatedState(onGlassActiveChange)

    // 镜片玻璃只在按下（lifted）期间存在，同 FlClash 的 `glass && _lifted`。
    var lensLifted by remember { mutableStateOf(false) }

    // 底栏玻璃要采样本页背景：常驻录制只发生在玻璃底栏显示期间。
    LaunchedEffect(barGlass) { currentOnGlassActiveChange(barGlass) }
    DisposableEffect(Unit) { onDispose { currentOnGlassActiveChange(false) } }

    LaunchedEffect(selectedIndex) {
        if (!lensLifted) lens.animateTo(selectedIndex.toFloat(), DockTravelSpring)
    }

    val labelStyle = TextStyle(
        fontSize = DockLabelSize,
        lineHeight = DockLabelLeading,
        fontWeight = FontWeight.Medium,
    )
    val pillShape: Shape = RoundedCornerShape(percent = 50)
    val platterColor = if (dark) lerp(colors.secondary, Color.Black, 0.88f) else colors.secondaryContainer
    val barColor = FlSurfaceLevel.floatingOf(colors).colorOf(colors)
    val shadowStrength = if (dark) 3f else 1f
    // FlClash 的 LiquidGlassStyle.pill 底色：亮 0x93F4F4F4（白 57.6%），暗 surfaceContainer 48%。
    val glassTint = if (dark) colors.surfaceContainer.copy(alpha = 0.48f) else Color(0x93F4F4F4)
    val hairlineColor = when {
        !barGlass -> colors.outlineVariant.copy(alpha = 0.45f)
        dark -> Color.White.copy(alpha = 0.12f)
        else -> Color.Black.copy(alpha = 0.105f)
    }

    Box(
        modifier = modifier.fillMaxWidth().padding(top = DockShadowRoom, bottom = bottomMargin),
        contentAlignment = Alignment.Center,
    ) {
        BoxWithConstraints(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            val defaultBarWidth = if (items.size >= DockFullWidthCount) {
                DockWidestPhone - DockEdgeMargin * 2
            } else {
                DockMaxItemExtent * items.size + DockBarPadding * 4
            }
            val available = (maxWidth - DockEdgeMargin * 2).coerceAtLeast(0.dp)
            val barWidth = minOf(available, contentWidth ?: defaultBarWidth)
            val barHeight = DockBarHeight
            val innerWidthDp = (barWidth - DockBarPadding * 2).value
            val innerHeightDp = (barHeight - DockBarPadding * 2).value

            val labelWidthsDp = items.map { item ->
                val px = textMeasurer.measure(
                    text = AnnotatedString(item.label),
                    style = labelStyle,
                    maxLines = 1,
                    softWrap = false,
                ).size.width
                with(density) { px.toDp().value }
            }
            val layout = remember(innerWidthDp, labelWidthsDp) { dockLayout(innerWidthDp, labelWidthsDp) }
            val currentLayout by rememberUpdatedState(layout)

            val baseLensWidth = (layout.lenses.maxOrNull() ?: 1f).coerceAtLeast(1f)
            val baseLensHeight = innerHeightDp.coerceAtLeast(1f)

            val lensRect: () -> FloatArray = {
                layout.lensRect(
                    position = lens.value,
                    stretch = stretch.value,
                    height = innerHeightDp,
                    lift = lift.value,
                )
            }

            val barModifier = Modifier
                .width(barWidth)
                .height(barHeight)
                .dropShadow(
                    shape = pillShape,
                    shadow = DropShadow(
                        radius = 24.dp,
                        color = Color.Black,
                        offset = DpOffset(0.dp, 8.dp),
                        alpha = 0.08f * shadowStrength,
                    ),
                )
                .dropShadow(
                    shape = pillShape,
                    shadow = DropShadow(
                        radius = 3.dp,
                        color = Color.Black,
                        offset = DpOffset(0.dp, 1.dp),
                        alpha = 0.04f * shadowStrength,
                    ),
                )
                .graphicsLayer {
                    val grow = minOf(0.25f, 16f / barWidth.value.coerceAtLeast(1f))
                    val scale = 1f + swell.value.coerceIn(0f, 1f) * grow
                    scaleX = scale
                    scaleY = scale
                }
                .then(
                    if (barGlass && backdrop != null) {
                        Modifier.drawBackdrop(
                            backdrop = backdrop,
                            shape = { pillShape },
                            effects = {
                                vibrancy()
                                blur(8.dp.toPx())
                            },
                            onDrawSurface = { drawRect(glassTint) },
                        )
                    } else {
                        Modifier.background(barColor, pillShape)
                    },
                )
                .border(0.67.dp, hairlineColor, pillShape)
                .clip(pillShape)
                .pointerInput(items.size, barGlass) {
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        val padPx = DockBarPadding.toPx()
                        val barPx = size.width.toFloat()
                        fun positionAt(x: Float): Float {
                            val position = currentLayout.positionOf(x - padPx)
                            return when {
                                position < 0f -> dockRubberBand(position, DockOverdrag)
                                position > lastIndex -> lastIndex + dockRubberBand(position - lastIndex, DockOverdrag)
                                else -> position
                            }
                        }
                        fun indexAt(position: Float): Int =
                            currentLayout.indexAt(currentLayout.centerAt(position)).coerceIn(0, lastIndex)

                        val startPosition = positionAt(down.position.x)
                        var pressed = indexAt(startPosition)
                        var dragging = false
                        var committed = true

                        lensLifted = true
                        scope.launch { lift.animateTo(1f, DockLiftSpring) }
                        scope.launch { swell.animateTo(1f, DockPressSpring) }
                        scope.launch { lens.animateTo(pressed.toFloat(), DockTravelSpring) }

                        while (true) {
                            val event = awaitPointerEvent()
                            val change = event.changes.firstOrNull { it.id == down.id }
                            if (change == null) {
                                committed = false
                                break
                            }
                            if (!change.pressed) break
                            if (!change.positionChanged()) continue

                            if (!dragging && abs(change.position.x - down.position.x) > viewConfiguration.touchSlop) {
                                dragging = true
                            }
                            if (dragging) {
                                val overshoot = change.position.x - change.position.x.coerceIn(0f, barPx)
                                scope.launch {
                                    stretch.animateTo(
                                        dockRubberBand(overshoot, barPx * DockPullLimit),
                                        DockTrackSpring,
                                    )
                                }
                                val position = positionAt(change.position.x)
                                scope.launch { lens.animateTo(position, DockFollowSpring) }
                                val next = indexAt(position)
                                if (next != pressed) {
                                    pressed = next
                                    haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                                }
                                change.consume()
                            }
                        }

                        val target = if (committed) pressed else currentSelected
                        if (committed) {
                            val item = currentItems.getOrNull(pressed)
                            if (item != null) {
                                if (pressed != currentSelected) currentOnSelect(item.key)
                                else if (!dragging) currentOnReselect(item.key)
                            }
                        }
                        scope.launch { stretch.animateTo(0f, DockPressSpring) }
                        scope.launch { swell.animateTo(0f, DockPressSpring) }
                        scope.launch {
                            lens.animateTo(target.toFloat(), DockTravelSpring)
                            lift.animateTo(0f, DockLiftSpring)
                            lensLifted = false
                        }
                    }
                }

            Box(modifier = barModifier) {
                Box(modifier = Modifier.fillMaxSize().padding(DockBarPadding)) {
                    // 1) 选中格底板（FlClash _Lens）：亮色 secondaryContainer（HCT 90 档），暗色近黑；
                    //    按下时随 lift 淡出，让位给玻璃镜片。
                    Box(
                        modifier = Modifier
                            .offset {
                                val rect = lensRect()
                                IntOffset(rect[0].dp.roundToPx(), rect[1].dp.roundToPx())
                            }
                            .size(baseLensWidth.dp, baseLensHeight.dp)
                            .graphicsLayer {
                                val rect = lensRect()
                                transformOrigin = TransformOrigin(0f, 0f)
                                scaleX = rect[2] / baseLensWidth
                                scaleY = rect[3] / baseLensHeight
                                alpha = if (barGlass) 1f - lift.value.coerceIn(0f, 1f) else 1f
                            }
                            .background(platterColor.copy(alpha = 0.85f), pillShape),
                    )

                    // 2) 长按镜片玻璃（FlClash _GlassLens / LiquidGlassStyle.lens）：
                    //    透明 tint + 折射（标准档也有，极致档才加色散）+ 白边 + 外投影。
                    if (barGlass && lensSeeThrough && lensLifted && backdrop != null) {
                        Box(
                            modifier = Modifier
                                .offset {
                                    val rect = lensRect()
                                    IntOffset(rect[0].dp.roundToPx(), rect[1].dp.roundToPx())
                                }
                                .size(baseLensWidth.dp, baseLensHeight.dp)
                                .drawBackdrop(
                                    backdrop = backdrop,
                                    shape = { pillShape },
                                    effects = {
                                        val p = lift.value.coerceIn(0f, 1f)
                                        vibrancy()
                                        blur(8.dp.toPx() * p)
                                        lens(
                                            5.5.dp.toPx() * p,
                                            4.3.dp.toPx() * p,
                                            chromaticAberration = glass == FlGlass.Extreme,
                                        )
                                    },
                                    highlight = {
                                        val p = lift.value.coerceIn(0f, 1f)
                                        Highlight(
                                            width = 1.1.dp,
                                            blurRadius = 1.5.dp,
                                            alpha = (if (dark) 0.3f else 0.6f) * p,
                                        )
                                    },
                                    shadow = {
                                        val p = lift.value.coerceIn(0f, 1f)
                                        Shadow(
                                            radius = 5.dp,
                                            offset = DpOffset(0.dp, 8.dp),
                                            color = Color.Black.copy(
                                                alpha = 0.055f * if (dark) 3f else 1f,
                                            ),
                                            alpha = p,
                                        )
                                    },
                                    layerBlock = {
                                        val rect = lensRect()
                                        transformOrigin = TransformOrigin(0f, 0f)
                                        scaleX = rect[2] / baseLensWidth
                                        scaleY = rect[3] / baseLensHeight
                                    },
                                    onDrawSurface = {
                                        val p = lift.value.coerceIn(0f, 1f)
                                        drawRect(glassTint.copy(alpha = glassTint.alpha * p))
                                    },
                                ),
                        )
                        // hairline 压在高光之上（FlClash hairline 0.42 × 0.3 ≈ 12.6% 黑，0.67dp）。
                        Box(
                            modifier = Modifier
                                .offset {
                                    val rect = lensRect()
                                    IntOffset(rect[0].dp.roundToPx(), rect[1].dp.roundToPx())
                                }
                                .size(baseLensWidth.dp, baseLensHeight.dp)
                                .graphicsLayer {
                                    val rect = lensRect()
                                    transformOrigin = TransformOrigin(0f, 0f)
                                    scaleX = rect[2] / baseLensWidth
                                    scaleY = rect[3] / baseLensHeight
                                }
                                .drawBehind {
                                    val p = lift.value.coerceIn(0f, 1f)
                                    drawRoundRect(
                                        color = Color.Black.copy(alpha = 0.126f * p),
                                        style = Stroke(width = 0.67.dp.toPx()),
                                        cornerRadius = CornerRadius(
                                            minOf(size.width, size.height) / 2f,
                                        ),
                                    )
                                },
                        )
                    }

                    // 3) 图标与文字（底栏上那一排，onSurfaceVariant）。
                    Row(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(horizontal = layout.inset.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        items.forEachIndexed { index, item ->
                            DockEntry(
                                item = item,
                                tinted = false,
                                widthDp = layout.cells[index],
                                labelStyle = labelStyle,
                                onActivate = {
                                    if (index == currentSelected) currentOnReselect(item.key)
                                    else currentOnSelect(item.key)
                                },
                            )
                        }
                    }

                    // 4) 镜片里的主色内容（FlClash LensContent / _LensPart.inside）：
                    //    裁到镜片形状内，图标文字用 primary；不做放大（DockLensMagnify = 0）。
                    Box(
                        modifier = Modifier
                            .offset {
                                val rect = lensRect()
                                IntOffset(rect[0].dp.roundToPx(), rect[1].dp.roundToPx())
                            }
                            .size(baseLensWidth.dp, baseLensHeight.dp)
                            .graphicsLayer {
                                val rect = lensRect()
                                transformOrigin = TransformOrigin(0f, 0f)
                                scaleX = rect[2] / baseLensWidth
                                scaleY = rect[3] / baseLensHeight
                                clip = true
                                shape = pillShape
                            },
                    ) {
                        Row(
                            modifier = Modifier
                                .graphicsLayer {
                                    val rect = lensRect()
                                    transformOrigin = TransformOrigin(0f, 0f)
                                    translationX = -rect[0].dp.toPx()
                                    translationY = -rect[1].dp.toPx()
                                }
                                .width(innerWidthDp.dp)
                                .height(innerHeightDp.dp)
                                .padding(horizontal = layout.inset.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            items.forEachIndexed { index, item ->
                                DockEntry(
                                    item = item,
                                    tinted = true,
                                    widthDp = layout.cells[index],
                                    labelStyle = labelStyle,
                                    onActivate = {},
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

// ---------------------------------------------------------------------------
// 停靠形态：FlClash 的停靠底栏是普通 Material NavigationBar（不是玻璃 dock）。
// ---------------------------------------------------------------------------
@Composable
private fun DockedDock(
    items: List<BottomBarItem>,
    onSelect: (String) -> Unit,
    onReselect: (String) -> Unit,
    glass: FlGlass,
    backdrop: LayerBackdrop?,
    modifier: Modifier,
) {
    val colors = MaterialTheme.colorScheme
    val systemBottom = WindowInsets.systemBars.asPaddingValues().calculateBottomPadding()
    val selectedIndex = items.indexOfFirst { it.selected }.coerceAtLeast(0)
    val labelStyle = TextStyle(
        fontSize = DockLabelSize,
        lineHeight = DockLabelLeading,
        fontWeight = FontWeight.Medium,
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
            },
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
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
        Spacer(modifier = Modifier.height(DockLabelGap))
        Text(
            text = item.label,
            color = color,
            style = labelStyle,
            maxLines = 1,
            softWrap = false,
            textAlign = TextAlign.Center,
        )
    }
}
