package io.github.samolego.canta.ui.component

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxScope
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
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
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.isSpecified
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.isSpecified
import androidx.compose.ui.unit.sp
import com.kyant.backdrop.backdrops.LayerBackdrop
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberCombinedBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import com.kyant.backdrop.drawBackdrop
import com.kyant.backdrop.effects.blur
import com.kyant.backdrop.effects.colorControls
import com.kyant.backdrop.effects.lens
import com.kyant.backdrop.effects.vibrancy
import com.kyant.backdrop.highlight.Highlight
import com.kyant.backdrop.shadow.InnerShadow
import com.kyant.backdrop.shadow.Shadow
import io.github.samolego.canta.ui.fl.FlGlass
import io.github.samolego.canta.ui.fl.FlGlyph
import io.github.samolego.canta.ui.fl.FlGlyphIcon
import io.github.samolego.canta.ui.fl.FlNavBarStyle
import io.github.samolego.canta.ui.fl.FlSurfaceLevel
import io.github.samolego.canta.ui.fl.colorOf
import io.github.samolego.canta.ui.fl.isDark
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sign

/** One destination of the floating bottom bar. */
data class BottomBarItem(
    val key: String,
    val glyph: FlGlyph,
    val label: String,
    val selected: Boolean,
    /** Something new is waiting behind this destination: drawn as the red dot over the glyph. */
    val dot: Boolean = false,
    /**
     * How many of them are new, when that count is known: the dot becomes a red pill with the
     * number in it, the marker a chat app puts on a tab. 0 keeps the plain [dot].
     */
    val badge: Int = 0,
)

// Geometry of the dock FlClash draws on every mobile view (prism_ui's
// NavigationDock): 62 dp bar, 4 dp inner padding, 21 dp side margin, 86 dp
// maximum slot, an 8 dp band above the bar for its drop shadow, a 28 dp glyph
// over a 10 sp label, and a lens that overhangs its slot by the inner padding.
private val BarHeight = 62.dp
private val BarPadding = 4.dp
private val EdgeMargin = 21.dp
private val ShadowRoom = 8.dp
private val IconSize = 28.dp
private val LabelSize = 10.sp
private val LabelLine = 14.5.sp
private val LabelGap = 2.dp
private val LabelInset = 2.dp
private const val MaxItemExtent = 86f
private const val WidestPhone = 440f
private const val TitleRoom = 12f
private const val MinCell = 54f
private const val CrowdedOverlap = 8.25f
private const val MinFourLens = 94f
// The lens never shrinks below what still holds a glyph and a little air:
// 28 dp icon + 2×2 dp label inset + 8 dp breathing room. FlClash caps its
// dock at five destinations, so its 84 dp floor would overlap neighbours on
// our bar, which can hold up to eight; a 40 dp floor lets the lens follow
// the slot count instead.
private const val MinLensWidth = 60f
private const val FullWidthCount = 5
private const val MinLabelScale = 0.9f

// Lens motion: 8 dp of growth on every side while it is lifted, and a stretch
// along the travel that reaches 20 % at three slots per second.
private const val LensGrowth = 8f
private const val SelectedLensRestScale = 1.12f
private const val SelectedLensPressScale = 0.20f
private const val JellyStretch = 0.2f
private const val JellySpeed = 3f
private const val JellySquash = 0.15f
private const val JellyBrake = 25f
private const val JellyAspect = 1.4f
// FlClash 的 `_lensMagnify`：抬起时镜头按住的这一格，内容整体放大 16%。
private const val LensMagnify = 0.16f
// 拖出两端时整条按拖动方向拉伸的比例（prism_ui 的 `_pullStretch`）。
private const val PullStretch = 0.5f
// 整条能跟着指针走多远：prism_ui 的 `_pullLimit = 7 / 32`，乘条高约 13 dp。
private const val PullLimit = 7f / 32f
// 整条被拉出去的那一段的跟随弹簧：v3ray 的 `_trackSpring`（2000 / 1，无回弹），交给帧循环
// 连续积分。以前每次指针事件重开一次 `animateTo`，重开等于把速度清零，拖到两端时整条会滞后、
// 回抽——那正是"按住往左右拖"时手感的差别所在。
private const val PullTrackStiffness = 2000f
// 触摸光晕：按下时在手指出开一圈柔光（`_glowReach` / `_glowGrowth` / `_glowPeak`）。
private const val GlowReach = 28f
private const val GlowGrowth = 3f
private const val GlowPeak = 0.06f
// The reference glow keeps 70% as a soft wash over the whole glass pane.
private const val GlowWash = 0.7f
private const val Overdrag = 0.35f
// 快速滑动松手时，lens 惯性投影时长（秒），FlClash 用 100 ms。
private const val FlingProjection = 0.1f
// FlClash's springs, converted from their durations and bounces.
// V3Ray 档的抬起沿用参考实现的 420 / 1；其它档保留各自原来的抬起弹簧。
private val LiftSpring = spring<Float>(dampingRatio = 1f, stiffness = 632f)
// The V3Ray lens uses the same lift spring constants as its reference bar.
private val V3RayLiftSpring = spring<Float>(dampingRatio = 1f, stiffness = 420f)
private val PressSpring = spring<Float>(dampingRatio = 0.593f, stiffness = 311f)
// FlClash 的果冻参数（软、明显回弹）现在由帧循环每帧按镜头的速度与减速写值，
// 与参考实现的 `_jelly = 100 / 0.4` 同一套，不再需要 Compose 的 spring 规格。
// 拖动中镜头的跟随：参考实现的 `_followSpring = 1024 / 0.9`。以前照搬到 `Animatable` 上，
// 每个 move 事件都要取消并重开一次弹簧，速度被反复清零，镜头在手指附近冲过头再被拉回（抽风），
// 所以那一版改成了 `snapTo` 一帧到位——硬跟手，但丢掉了参考那点弹性。现在镜头由 [DockSpring]
// 逐帧积分（见文件里的帧循环）：改目标不打断运动、松手保留手指给的速度，两者都有了。
// FlClash 的旧档用定时渐变；V3Ray 档用参考实现的 4000 / 160 弹簧。
private val GlowIn = tween<Float>(durationMillis = 100)
private val GlowOut = tween<Float>(durationMillis = 500)
private val V3RayGlowInSpring = spring<Float>(dampingRatio = 1f, stiffness = 4000f)
private val V3RayGlowOutSpring = spring<Float>(dampingRatio = 1f, stiffness = 160f)

/** A pill: the bar and its lens both round to half their shortest side. */
private val Stadium: Shape = RoundedCornerShape(percent = 50)

// LiquidBottomTabs reference (Kyant0/AndroidLiquidGlass): light blur, 24dp body lens,
// crisp pressed lens, a small inner shadow, and a cool/neutral glass tint.
private val GlassBlurStandard = 8.dp
private val GlassLensStandard = 24.dp
private val GlassBlurUltra = 8.dp
private val GlassLensUltra = 24.dp
private val GlassBlurMaximum = 12.dp
private val GlassLensMaximum = 30.dp
// V3Ray keeps its original, heavier glass parameters.
private val V3RayGlassBlur = 16.dp
private val V3RayGlassLens = 36.dp

/** 有模糊层时，底色最多占这么多：再高就把底下的模糊盖死了。 */
private const val GlassTintCeiling = 0.80f

/** Per-destination geometry in the padded inner span of the dock. */
private data class DockLayout(
    val inset: Float,
    val cells: List<Float>,
    val lenses: List<Float>,
) {
    val centers: List<Float> = run {
        var start = inset
        cells.map { cell ->
            (start + cell / 2f).also { start += cell }
        }
    }
    val lastIndex: Int get() = cells.lastIndex

    fun pitchAt(position: Float): Float {
        if (lastIndex < 1) return cells.firstOrNull() ?: 1f
        val index = position.toInt().coerceIn(0, lastIndex - 1)
        return centers[index + 1] - centers[index]
    }

    fun centerAt(position: Float): Float {
        if (cells.isEmpty()) return 0f
        if (lastIndex < 1) return centers.first() + position * pitchAt(0f)
        val index = position.toInt().coerceIn(0, lastIndex - 1)
        return centers[index] + (position - index) * pitchAt(position)
    }

    fun lensAt(position: Float): Float {
        if (lenses.isEmpty()) return 0f
        val clamped = position.coerceIn(0f, lastIndex.toFloat())
        val index = clamped.toInt()
        if (index >= lastIndex) return lenses[lastIndex]
        return lenses[index] + (lenses[index + 1] - lenses[index]) * (clamped - index)
    }

    fun indexAt(x: Float): Int {
        if (cells.isEmpty()) return 0
        var end = inset
        for (index in 0 until lastIndex) {
            end += cells[index]
            if (x < end) return index
        }
        return lastIndex.coerceAtLeast(0)
    }

    fun positionAt(x: Float): Float {
        if (centers.isEmpty()) return 0f
        if (lastIndex < 1) return 0f
        var index = 0
        while (index < lastIndex - 1 && x > centers[index + 1]) index++
        return index + (x - centers[index]) / pitchAt(index.toFloat())
    }
}

private data class DockSpread(
    val rest: Float,
    val reach: Float,
    val most: Float,
    val loose: Float,
    val slack: Float,
)

private fun evenDockLayout(span: Float, count: Int, lens: Float, pad: Float): DockLayout {
    if (count <= 1) {
        return DockLayout(
            inset = pad,
            cells = if (count == 1) listOf((span - pad * 2f).coerceAtLeast(0f)) else emptyList(),
            lenses = if (count == 1) listOf(span) else emptyList(),
        )
    }
    val overlap = (lens * count - span) / (count - 1)
    val cell = (lens - overlap).coerceAtLeast(0f)
    return DockLayout(
        inset = overlap / 2f,
        cells = List(count) { cell },
        lenses = List(count) { lens },
    )
}

/** Existing FlClash presets keep their equal-width cells and minimum lens. */
private fun dockLayout(span: Float, count: Int, pad: Float, minLens: Float): DockLayout {
    if (count <= 1) return evenDockLayout(span, count, span, pad)
    val pitch = (span - pad * 2f) / count
    if (pitch + pad * 2f >= minLens) {
        return evenDockLayout(span, count, pitch + pad * 2f, pad)
    }
    val lens = minOf(minLens, span)
    val closed = (span - lens) / (count - 1)
    return DockLayout(
        inset = (lens - closed) / 2f,
        cells = List(count) { closed },
        lenses = List(count) { lens },
    )
}

/**
 * V3Ray's title-aware 4/5-destination layout: cells fit the labels first,
 * while resting lenses overlap by the same measured amounts as the reference.
 */
private fun v3RayDockLayout(
    span: Float,
    titleWidths: List<Float>,
    pad: Float,
    density: Float,
): DockLayout {
    val count = titleWidths.size
    if (count <= 3) {
        val lens = (span + pad * 2f * (count - 1)) / count.coerceAtLeast(1)
        return evenDockLayout(span, count, lens, pad)
    }

    val titleRoom = TitleRoom * density
    val minCell = MinCell * density
    val widest = titleWidths.maxOrNull() ?: 0f
    val rooms = titleWidths.map { maxOf(minCell, it + titleRoom) }
    val shortTitles = widest + titleRoom <= minCell
    val spread = if (count == 4) {
        DockSpread(
            (if (shortTitles) 40f / 3f else 28f / 3f) * density,
            40f * density,
            22f * density,
            28f * density,
            82f * density,
        )
    } else {
        DockSpread(8.25f * density, 34f * density, 20f * density, 22f * density, 78f * density)
    }

    fun titled(overlap: Float): DockLayout {
        val room = (span - overlap).coerceAtLeast(0f)
        val total = rooms.sum()
        val cells = if (total <= room || total == 0f) {
            rooms.map { it * room / total.coerceAtLeast(1f) }
        } else {
            val floor = minOf(
                room / rooms.size,
                (IconSize.value + LabelInset.value * 2f) * density,
            )
            val sorted = rooms.sortedDescending()
            var cut = 0f
            var taken = 0f
            for (number in 1..sorted.size) {
                taken += sorted[number - 1]
                cut = (taken - (room - (sorted.size - number) * floor)) / number
                if (number == sorted.size || sorted[number] - cut <= floor) break
            }
            rooms.map { maxOf(it - cut, floor) }
        }
        return DockLayout(
            inset = overlap / 2f,
            cells = cells,
            lenses = cells.map { it + overlap },
        )
    }

    if (span < rooms.sum() + spread.slack) return titled(CrowdedOverlap * density)

    val lens = maxOf(
        (span + spread.rest * (count - 1)) / count,
        widest + spread.reach,
    )
    if ((lens * count - span) / (count - 1) > spread.most) {
        return titled(spread.loose)
    }
    return evenDockLayout(
        span,
        count,
        if (count == 4 && shortTitles) maxOf(lens, MinFourLens * density) else lens,
        pad,
    )
}

/** The slot under [x], as a fraction: 0 at the first destination's centre. */
private fun dockPositionAt(x: Float, layout: DockLayout, lastIndex: Int): Float {
    if (lastIndex < 0) return 0f
    val position = layout.positionAt(x)
    return when {
        position < 0f -> rubberBand(position, Overdrag)
        position > lastIndex -> lastIndex + rubberBand(position - lastIndex, Overdrag)
        else -> position
    }
}

private fun dockIndexAt(position: Float, layout: DockLayout): Int {
    if (layout.lastIndex < 0) return 0
    return layout.indexAt(layout.centerAt(position)).coerceIn(0, layout.lastIndex)
}

/** Pulls harder the further the finger goes, never past [limit]. */
private fun rubberBand(overshoot: Float, limit: Float): Float {
    val pull = 1f - 1f / (abs(overshoot) * 0.55f / limit + 1f)
    return limit * pull * sign(overshoot)
}

private fun saturate(value: Float): Float = 1f - 2f / (exp(2f * value) + 1f)

/**
 * 果冻目标值：移动越快拉伸越大，减速越快压扁越狠（FlClash 的 _wobble）。
 * [velocity] 是 lens 值（index）每秒，[acceleration] 是它每秒的增量。
 */
private fun jellyTarget(velocity: Float, acceleration: Float): Float {
    val braking = maxOf(0f, -acceleration * sign(velocity))
    return JellyStretch * saturate(abs(velocity) / JellySpeed) -
        JellySquash * saturate(braking / JellyBrake)
}

/**
 * The floating capsule bar FlClash puts over its content: a translucent-looking
 * dock detached from every edge, whose selection is a lens that springs between
 * destinations, swells under a press, follows a dragged finger across the bar,
 * and swells the whole bar while it is held.
 *
 * Presses are read as raw pointers rather than per-item clickables, as FlClash
 * does: a tap has nothing to win from a gesture arena, and the lens can start
 * travelling on touch-down instead of on release. Each destination still exposes
 * a tab role to accessibility services.
 */
@Composable
fun FloatingPillBar(
    items: List<BottomBarItem>,
    onSelect: (String) -> Unit,
    /**
     * 落在**已经是当前这一格**上的那一下：双击同一格时由这里回顶部。
     *
     * 判定照系统的双击窗口（`doubleTapTimeoutMillis`）：第一次点在同一格上只记时间，第二次
     * 落在窗口里才算双击。切到别的格会把这个时间清掉，不然「A → B → A」会被读成双击。
     */
    onReselect: (String) -> Unit = {},
    /**
     * 底栏背后那一层的句柄：宿主把整页挂上 `Modifier.layerBackdrop(backdrop)`，这里就能把
     * 页面**真的模一遍**垫在胶囊下面。传 null 只剩半透明底色——这也是没有 RenderEffect 的
     * 平台（桌面 / web / 低于 API 31）上的样子。
     */
    backdrop: LayerBackdrop? = null,
    /**
     * 底栏形态（主题页「导航栏样式」）：悬浮胶囊（出厂）还是停靠整条。
     *
     * 停靠时它退回 FlClash 停靠导航栏的样子：贴满宽度、方角、没有投影，选中胶囊也收成一块
     * 圆角底纹——悬浮那一套的浮起感在停靠形态下没有意义。
     */
    style: FlNavBarStyle = FlNavBarStyle.Floating,
    /**
     * 液态玻璃强度（主题页「液态玻璃」）。[FlGlass.None] 退回不透明实底；
     * [FlGlass.Ultra] 对齐 v3ray 的加强档，[FlGlass.Maximum] 对齐其最强档参数方向。
     */
    glass: FlGlass = FlGlass.Standard,
    /**
     * 选中胶囊（镜头）能不能「看穿」到背后的页面。开着（出厂，主题页开关）时镜头采样背后的
     * 页面做折射；关着时退成一块跟着 [barAlpha] 走的实色，不采样背后、也不做镜头折射。
     */
    lensSeeThrough: Boolean = true,
    /** Use identical slot widths for compact destination bars such as the recommendation hub. */
    equalItemWidths: Boolean = false,
    modifier: Modifier = Modifier,
) {
    if (items.isEmpty()) {
        return
    }

    val colors = MaterialTheme.colorScheme
    val dark = colors.isDark
    // The dock stands one surface level above the page, its lens one above that, as
    // FlClash's NavigationDock does.
    val barColor = FlSurfaceLevel.floatingOf(colors).colorOf(colors)
    // Modifier.shadow takes the colours explicitly: a black-tinted drop in light
    // mode, a solid black in dark mode (this Compose version's ColorScheme no
    // longer carries a `shadow` member).
    val shadowColor = if (dark) Color.Black else Color(0x33000000)

    // 停靠（FlClash 的「停靠」那一档）只改外形：贴满、方角、不投影。
    val floating = style == FlNavBarStyle.Floating
    // 只有玻璃关闭时才退回静态选中块。V3Ray 无论悬浮还是停靠都保留参考实现的
    // 按下抬起、镜头滑到目标、松手回弹落下这套选择动画。
    val plainSelection = glass == FlGlass.None
    val barShape: Shape = if (floating) Stadium else RectangleShape
    // Standard / Ultra / Maximum follow AndroidLiquidGlass' LiquidBottomTabs glass treatment.
    // V3Ray stays on its colorControls + pressed-lens path for backwards compatibility.
    val referenceGlass = glass != FlGlass.None && glass != FlGlass.V3Ray
    val useReferenceSurface = referenceGlass && floating && backdrop != null

    // Liquid-glass treatment: the dock drops to a translucent film and picks up a
    // white sheen and a hairline rim, the frosted look FlClash gives its dock.
    // 三档：关 = 实底；标准 = 半透明 + 模糊；超强 = 更透、模糊更厚、光边更亮。
    // 玻璃关掉就是实底，这时"不透明度"没有意义；开着时用自己调过的值，没调过就按档走。
    //
    // 有 backdrop（能真模糊）时底色必须压得低：0.55 这种alpha会把模糊层盖成一整块实色，
    // 看着跟关掉玻璃没区别——这就是"液态玻璃不出来"最常见的样子。滑杆也一起封顶，
    // 调到 100% 时仍然留 20% 给背后的内容。
    val glassTint = when (glass) {
        FlGlass.None -> 1f
        FlGlass.Standard -> 0.40f
        FlGlass.Ultra -> 0.34f
        FlGlass.Maximum -> 0.28f
        FlGlass.V3Ray -> if (dark) 0.48f else 0.576f
    }
    // V3ray's standard pane is neutral milk in light mode and a seven-tone lift of the
    // surface-container in dark mode. The other presets retain UniCanta's own surface tint.
    val v3rayBarColor = remember(colors.surfaceContainer, dark) {
        if (dark) {
            colors.surfaceContainer.atTone(colors.surfaceContainer.toneOf() + 7f)
        } else {
            Color(0xFFF4F4F4)
        }
    }
    val barBaseColor = if (glass == FlGlass.V3Ray && floating) v3rayBarColor else barColor
    val barGlassColor = barBaseColor.copy(
        alpha = when {
            glass == FlGlass.None -> 1f
            // 停靠不走背后那层模糊（见下面 drawBackdrop 的条件）：没有模糊就不能这么透，
            // 否则页面内容原样透上来，整条看着像一块没画完的区域。默认压到接近实底。
            !floating -> barAlpha ?: 0.94f
            barAlpha != null && backdrop == null -> barAlpha
            barAlpha != null -> barAlpha.coerceAtMost(GlassTintCeiling)
            else -> glassTint
        },
    )
    // Static sheen/rim used when the platform has no backdrop to sample.
    val barHighlight = when (glass) {
        FlGlass.None -> Color.Transparent
        FlGlass.Standard -> Color.White.copy(alpha = if (dark) 0.06f else 0.10f)
        FlGlass.Ultra -> Color.White.copy(alpha = if (dark) 0.10f else 0.16f)
        FlGlass.Maximum -> Color.White.copy(alpha = if (dark) 0.12f else 0.20f)
        FlGlass.V3Ray -> Color.Transparent
    }
    val barEdgeColor = when (glass) {
        FlGlass.None -> Color.Transparent
        FlGlass.Standard -> Color.White.copy(alpha = if (dark) 0.18f else 0.55f)
        FlGlass.Ultra -> Color.White.copy(alpha = if (dark) 0.28f else 0.75f)
        FlGlass.Maximum -> Color.White.copy(alpha = if (dark) 0.34f else 0.85f)
        FlGlass.V3Ray -> if (dark || !floating) {
            Color.Transparent
        } else {
            Color.Black.copy(alpha = 0.105f)
        }
    }

    val density = LocalDensity.current
    val systemBottom = WindowInsets.systemBars.asPaddingValues().calculateBottomPadding()
    // 悬浮时离屏幕底边留 21dp，让胶囊"浮"起来；停靠时不留那条缝——它本来就是贴着底边的一整条，
    // 只把系统导航栏那一段让进条内（见下面的 insetInBar）。
    val bottomMargin = maxOf(EdgeMargin, systemBottom)
    val barBottomMargin = if (floating) bottomMargin else 0.dp
    val insetInBar = if (floating) 0.dp else systemBottom
    // The bar grows with the label's scaled line so a larger font is not clipped.
    val scaledLabelLine = with(density) { LabelSize.toDp() }
    val barHeight = BarHeight + (scaledLabelLine - 10.dp).coerceAtLeast(0.dp)
    val dockTextMeasurer = rememberTextMeasurer()
    val dockLabelStyle = TextStyle(
        fontWeight = FontWeight.Medium,
        fontSize = LabelSize,
        lineHeight = if (glass == FlGlass.V3Ray) V3RayLabelLine else LabelLine,
    )
    val dockLabelWidths = remember(items.map { it.label }, dockLabelStyle, dockTextMeasurer) {
        items.map { item ->
            dockTextMeasurer.measure(
                AnnotatedString(item.label),
                dockLabelStyle,
                maxLines = 1,
            ).size.width.toFloat()
        }
    }

    val selectedIndex = items.indexOfFirst { it.selected }.coerceAtLeast(0)
    // 镜头（选中块）与越界拉伸各一个连续积分的弹簧，由下面同一个帧循环推进。
    val dockLens = remember { DockSpring(selectedIndex.toFloat()) }
    val pullSpring = remember { DockSpring(0f) }
    val lens = remember { Animatable(selectedIndex.toFloat()) }
    val lift = remember { Animatable(0f) }
    val swell = remember { Animatable(0f) }
    val jelly = remember { Animatable(0f) }
    var pressedIndex by remember { mutableStateOf<Int?>(null) }
    // 触摸光晕：按下时在手指出扩散一圈柔光（prism_ui 的 `_glow` / `_glowSpread`）。
    // 0..1 两层各用一个 Animatable：一层管亮度（平方后当强度），一层管扩散半径。
    val glow = remember { Animatable(0f) }
    val glowSpread = remember { Animatable(0f) }
    var glowAt by remember { mutableStateOf(Offset.Unspecified) }
    val glowValue = glow.value
    val glowSpreadValue = glowSpread.value
    val scope = rememberCoroutineScope()
    val haptics = LocalHapticFeedback.current
    val currentItems by rememberUpdatedState(items)
    val currentSelected by rememberUpdatedState(selectedIndex)
    val currentOnSelect by rememberUpdatedState(onSelect)
    val currentOnReselect by rememberUpdatedState(onReselect)
    // 上一次「点的是当前这一格」的释放时刻（指针事件的 uptimeMillis）。0 表示没有待配对的点击。
    val lastReselectAt = remember { longArrayOf(0L) }
    val lensLiftSpring = if (glass == FlGlass.V3Ray) V3RayLiftSpring else LiftSpring

    // 参考实现的 `_wake`：弹簧都停下时帧循环 park 在这里，改一次目标就唤醒一次，
    // 不用 16ms 轮询（按下的第一帧也不会被吞掉）。
    val wake = remember { Channel<Unit>(Channel.CONFLATED) }

    // 落位一律交给同一个镜头弹簧（参考实现的 260 / 0.72）：按下、拖动、松手走同一条运动曲线，
    // 不再分"玻璃滑行 / 普通直接跳"两种，按住与点击的手感才一致。
    fun moveLens(target: Float) {
        dockLens.to(target, 260f, 0.72f)
        wake.trySend(Unit)
    }

    // 拖动中镜头追手指（参考实现的 `_followSpring = 1024 / 0.9`）。
    fun followLens(position: Float) {
        dockLens.to(position, 1024f, 0.9f)
        wake.trySend(Unit)
    }

    // 越界拉伸（参考实现的 `_trackSpring = 2000 / 1`）。
    fun pullTo(target: Float) {
        pullSpring.to(target, PullTrackStiffness, 1f)
        wake.trySend(Unit)
    }

    // v3ray 的做法：每个轴一个连续积分的弹簧，改目标不打断运动、松手保留手指给的速度。
    // 镜头、越界拉伸和果冻都由这一个循环推进；都静止时 park 在 [wake] 上，不向帧钟要帧。
    LaunchedEffect(dockLens, pullSpring) {
        var lastFrame = 0L
        while (true) {
            if (!dockLens.active && !pullSpring.active) {
                dockLens.step(0f)
                pullSpring.step(0f)
                if (jelly.value != 0f) jelly.snapTo(0f)
                lastFrame = 0L
                wake.receive()
                continue
            }
            val frame = withFrameNanos { it }
            val dt = if (lastFrame == 0L) 0f else ((frame - lastFrame) / 1e9f).coerceIn(0f, 1f / 30f)
            if (dt > 0f) {
                dockLens.step(dt)
                pullSpring.step(dt)
            }
            if (abs(lens.value - dockLens.value) > 0.0001f) {
                lens.snapTo(dockLens.value)
            }
            // 果冻：镜头的速度决定横向拉伸，它的减速决定纵向压扁（参考实现的 `_jelly`）。
            val jellyTarget = jellyTarget(dockLens.velocity, dockLens.acceleration)
            if (abs(jellyTarget) > 0.0005f) jelly.snapTo(jellyTarget)
            else if (jelly.value != 0f) jelly.snapTo(0f)
            lastFrame = frame
        }
    }

    // A selection made elsewhere (a deep link, a preset) still slides the lens.
    LaunchedEffect(selectedIndex) {
        if (pressedIndex == null) moveLens(selectedIndex.toFloat())
    }

    Box(
        modifier = modifier.fillMaxWidth(),
        contentAlignment = Alignment.BottomCenter,
    ) {
        // Below five destinations the dock stops growing and centres itself, as
        // FlClash's does; four slots leave it narrower than the screen.
        // 停靠形态永远是整条：以前这条上限按槽位算宽度，四格时它只有屏幕的一半、
        // 还居中——那正是"选了停靠却没变"的来源。
        val cap: Dp = if (!floating) {
            Dp.Unspecified
        } else if (items.size >= FullWidthCount) {
            (WidestPhone - EdgeMargin.value * 2f).dp
        } else {
            (MaxItemExtent * items.size + BarPadding.value * 4f).dp
        }
        // 在组合阶段读一次：`graphicsLayer` 的 block 里读 State 不会让图层更新。
        val pull = pullSpring.value
        val barFrameModifier = Modifier
            .padding(
                // 停靠形态贴满两侧、贴着投影那点空当也不要：它本来就是"落在屏幕底下的一整条"。
                start = if (floating) EdgeMargin else 0.dp,
                end = if (floating) EdgeMargin else 0.dp,
                top = if (floating) ShadowRoom else 0.dp,
                bottom = barBottomMargin,
            )
            .height(barHeight + insetInBar)
            .then(if (cap.isSpecified) Modifier.widthIn(max = cap) else Modifier)
            .fillMaxWidth()
            // A press swells the bar the way FlClash's ElasticPress does: it
            // only paints, layout and hit testing still see the resting size.
            .graphicsLayer {
                val side = maxOf(size.width, size.height)
                val growth = if (side > 0f) minOf(0.25f, 16f / side) else 0f
                val scale = 1f + swell.value * growth
                // 拖出两端时跟着手指走：整条沿拖动方向拉长（prism_ui 的 `_pullStretch = 0.5`），
                // 松手后 pull 归零、弹簧把它收回去。
                val pullRatio = if (size.width > 0f) abs(pull) / size.width else 0f
                scaleX = scale * (1f + pullRatio * PullStretch)
                scaleY = scale
                translationX = pull
            }
        Box(
            modifier = barFrameModifier
                // V3ray uses a second, tight shadow below the broad shadow. This pass
                // wraps the clipped glass surface, so it stays visible just outside the pill.
                .then(
                    if (floating && glass == FlGlass.V3Ray && backdrop != null) {
                        Modifier.drawBackdrop(
                            backdrop = backdrop,
                            shape = { barShape },
                            effects = {},
                            onDrawBackdrop = {},
                            shadow = {
                                Shadow(
                                    radius = 3.dp,
                                    offset = DpOffset(0.dp, 1.dp),
                                    color = Color.Black,
                                    alpha = if (dark) 0.12f else 0.04f,
                                )
                            },
                        )
                    } else {
                        Modifier
                    }
                )
                // Reference glass lets drawBackdrop draw its own highlight and shadow.
                // V3Ray keeps the Material elevation fallback it had before.
                .shadow(
                    elevation = if (floating && glass != FlGlass.None && backdrop == null) {
                        10.dp
                    } else {
                        0.dp
                    },
                    shape = barShape,
                    clip = false,
                    ambientColor = shadowColor.copy(alpha = if (dark) 0.30f else 0.10f),
                    spotColor = shadowColor.copy(alpha = if (dark) 0.40f else 0.16f),
                )
                .then(if (useReferenceSurface) Modifier else Modifier.clip(barShape))
                // AndroidLiquidGlass LiquidBottomTabs: vibrancy + light blur + 24dp body lens
                // over a 40% translucent surface.
                .then(
                    if (floating && backdrop != null && glass != FlGlass.None) {
                        Modifier.drawBackdrop(
                            backdrop = backdrop,
                            shape = { barShape },
                            effects = {
                                if (glass == FlGlass.V3Ray) {
                                    colorControls(saturation = if (dark) 1.925f else 2.1f)
                                } else {
                                    vibrancy()
                                }
                                when (glass) {
                                    FlGlass.Standard -> {
                                        blur(GlassBlurStandard.toPx())
                                        lens(GlassLensStandard.toPx(), GlassLensStandard.toPx())
                                    }
                                    FlGlass.Ultra -> {
                                        blur(GlassBlurUltra.toPx())
                                        lens(GlassLensUltra.toPx(), GlassLensUltra.toPx())
                                    }
                                    FlGlass.Maximum -> {
                                        blur(GlassBlurMaximum.toPx())
                                        lens(GlassLensMaximum.toPx(), GlassLensMaximum.toPx())
                                    }
                                    FlGlass.V3Ray -> {
                                        blur(V3RayGlassBlur.toPx())
                                        lens(V3RayGlassLens.toPx(), V3RayGlassLens.toPx())
                                    }
                                    FlGlass.None -> Unit
                                }
                            },
                            highlight = if (glass == FlGlass.V3Ray) {
                                null
                            } else {
                                { Highlight.Default }
                            },
                            shadow = if (glass == FlGlass.V3Ray) {
                                {
                                    Shadow(
                                        radius = 24.dp,
                                        offset = DpOffset(0.dp, 8.dp),
                                        color = Color.Black,
                                        alpha = if (dark) 0.24f else 0.08f,
                                    )
                                }
                            } else {
                                { Shadow.Default }
                            },
                            onDrawSurface = { drawRect(barGlassColor) },
                        )
                    } else {
                        Modifier.background(barGlassColor)
                    }
                )
                .then(
                    if (!useReferenceSurface) {
                        Modifier.drawBehind {
                            if (barHighlight != Color.Transparent) {
                                drawRect(
                                    brush = Brush.verticalGradient(
                                        0f to barHighlight,
                                        1f to Color.Transparent,
                                    ),
                                    topLeft = Offset.Zero,
                                    size = Size(size.width, size.height * 0.5f),
                                )
                            }
                        }
                    } else {
                        Modifier
                    }
                )
                .then(
                    when {
                        glass == FlGlass.V3Ray && floating && !dark -> Modifier.border(
                            BorderStroke(0.67.dp, Color.Black.copy(alpha = 0.105f)),
                            barShape,
                        )
                        !useReferenceSurface && glass != FlGlass.None -> Modifier.border(
                            BorderStroke(1.dp, barEdgeColor),
                            barShape,
                        )
                        else -> Modifier
                    }
                ),
        ) {
            BoxWithConstraints(
                // 停靠时条内让出系统导航栏的高度，图标与文字不会被那一条压住。
                modifier = Modifier.fillMaxSize().padding(bottom = insetInBar),
            ) {
                val pad = BarPadding.value * density.density
                val span = constraints.maxWidth.toFloat() - pad * 2
                val minLens = MinLensWidth * density.density
                val layout = remember(
                    span,
                    items.map { it.label },
                    dockLabelWidths,
                    pad,
                    minLens,
                    glass,
                    equalItemWidths,
                ) {
                    if (equalItemWidths) {
                        evenDockLayout(span, items.size, span / items.size.coerceAtLeast(1), pad)
                    } else if (glass == FlGlass.V3Ray) {
                        v3RayDockLayout(span, dockLabelWidths, pad, density.density)
                    } else {
                        dockLayout(span, items.size, pad, minLens)
                    }
                }
                val lastIndex = items.size - 1

                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .pointerInput(layout, items.size) {
                            val inner = BarPadding.value * density.density
                            awaitEachGesture {
                                val down = awaitFirstDown(requireUnconsumed = false)
                                val velocityTracker = VelocityTracker()
                                velocityTracker.addPosition(down.uptimeMillis, down.position)
                                var index = dockIndexAt(
                                    dockPositionAt(down.position.x - inner, layout, lastIndex),
                                    layout,
                                )
                                pressedIndex = index
                                pullTo(0f)
                                // 按下（不等抬起）镜头就用参考实现的 260 / 0.72 滑到手指那一格。
                                moveLens(index.toFloat())
                                // 光晕落在手指处（坐标要减去条内的 4dp 内边距）。
                                glowAt = down.position - Offset(inner, inner)
                                scope.launch {
                                    glowSpread.snapTo(0f)
                                    if (glass == FlGlass.V3Ray) {
                                        glow.animateTo(1f, V3RayGlowInSpring)
                                    } else {
                                        glow.animateTo(1f, GlowIn)
                                    }
                                }
                                if (!plainSelection) {
                                    scope.launch { swell.animateTo(1f, PressSpring) }
                                    scope.launch { lift.animateTo(1f, lensLiftSpring) }
                                }

                                var dragging = false
                                var committed = true
                                var releasedAt = 0L
                                while (true) {
                                    val event = awaitPointerEvent()
                                    val change = event.changes.firstOrNull { it.id == down.id }
                                    if (change == null) {
                                        committed = false
                                        break
                                    }
                                    if (!change.pressed) {
                                        releasedAt = change.uptimeMillis
                                        break
                                    }
                                    if (!change.positionChanged()) {
                                        continue
                                    }
                                    if (!dragging &&
                                        abs(change.position.x - down.position.x) >= viewConfiguration.touchSlop
                                    ) {
                                        dragging = true
                                    }
                                    if (dragging) {
                                        // The lens rides the finger, so the slot it
                                        // covers is the one a release would pick.
                                        velocityTracker.addPosition(change.uptimeMillis, change.position)
                                        val rawX = change.position.x - inner
                                        val position =
                                            dockPositionAt(rawX, layout, lastIndex)
                                        // 镜头交给手指，按参考实现的 1024 / 0.9 追：目标每帧都在改，
                                        // 但连续积分的弹簧不被打断，速度也不清零（见文件头那段注释）。
                                        followLens(position)
                                        // 光晕跟着手指走（prism_ui 每次 move 都更新 `_glowAt`）。
                                        glowAt = change.position - Offset(inner, inner)
                                        // 越出两端多出来的那几像素：整条跟着走一点，
                                        // 松手后归零（FlClash 的 `_stretch`）。
                                        //
                                        // 与 prism_ui 一致：只有指针**越过底栏矩形**才算拉出去
                                        // （`dx - dx.clamp(0, width)`），并以橡皮筋封顶在条高的
                                        // 7/32（`_pullLimit`，约 13 dp）。以前用首尾槽的中心当边界、
                                        // 又不封顶，拖到两侧再往外走时整条会被无限拉出去并随手指微抖
                                        // 来回跳——这就是那段抽动的来源。
                                        val barWidth = (size.width - inner * 2).coerceAtLeast(1f)
                                        val overshoot = rawX - rawX.coerceIn(0f, barWidth)
                                        // 目标值交给连续积分的弹簧，不是每个事件重开一次动画。
                                        pullTo(
                                            rubberBand(
                                                overshoot,
                                                (size.height * PullLimit).coerceAtLeast(1f),
                                            ),
                                        )
                                        val moved = dockIndexAt(position, layout)
                                        if (moved != index) {
                                            index = moved
                                            pressedIndex = moved
                                            haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                                        }
                                        change.consume()
                                    }
                                }

                                // 松手后整条的拉伸自己归零（参考实现的 `_release`，弹簧跟着收回去）。
                                pullTo(0f)
                                // 松手：光淡掉、同时往外散一圈（`_glowOutSpring`）。
                                scope.launch {
                                    if (glass == FlGlass.V3Ray) {
                                        glow.animateTo(0f, V3RayGlowOutSpring)
                                    } else {
                                        glow.animateTo(0f, GlowOut)
                                    }
                                }
                                scope.launch {
                                    if (glass == FlGlass.V3Ray) {
                                        glowSpread.animateTo(1f, V3RayGlowOutSpring)
                                    } else {
                                        glowSpread.animateTo(1f, GlowOut)
                                    }
                                }
                                val pressed = pressedIndex
                                pressedIndex = null
                                // 快速滑动松手：lens 带着惯性落到相邻项（最多一个），
                                // 而不是停在手指最后压住的那一格。
                                // 指针被系统收走时（`committed = false`，例如手指滑到屏幕边缘触发了
                                // 返回手势）不算松手：prism_ui 的 `_release(commit: false)` 会把镜头
                                // 送回当前选中项，也不提交选择。
                                val released: Int? = when {
                                    !committed -> null
                                    dragging && pressed != null -> {
                                        val lead = velocityTracker.calculateVelocity().x /
                                            layout.pitchAt(dockLens.target) * FlingProjection
                                        (pressed + lead).roundToInt()
                                            .coerceIn(pressed - 1, pressed + 1)
                                            .coerceIn(0, lastIndex)
                                    }
                                    else -> pressed
                                }
                                if (!plainSelection) scope.launch { swell.animateTo(0f, PressSpring) }
                                scope.launch {
                                    // 取消时回当前选中项，与 prism_ui 的 `_selectedIndex` 一致。
                                    val target = (released ?: currentSelected).toFloat()
                                    moveLens(target)
                                    // 参考实现：抬到顶才落下——落位与抬起是同时进行的，不是先滑完再抬
                                    // （`_liftSnap = 0.975`）。普通选中没有"抬起来"这件事，整段跳过。
                                    if (!plainSelection) {
                                        if (lift.value < 0.975f) {
                                            lift.animateTo(1f, lensLiftSpring)
                                        }
                                        lift.animateTo(0f, lensLiftSpring)
                                    }
                                }
                                if (committed && released != null &&
                                    released in currentItems.indices
                                ) {
                                    val key = currentItems[released].key
                                    if (released != currentSelected) {
                                        // 换页：上一个「待配对的点击」作废，A→B→A 不算双击。
                                        lastReselectAt[0] = 0L
                                        currentOnSelect(key)
                                    } else {
                                        val previous = lastReselectAt[0]
                                        if (previous != 0L &&
                                            releasedAt - previous <= viewConfiguration.doubleTapTimeoutMillis
                                        ) {
                                            lastReselectAt[0] = 0L
                                            currentOnReselect(key)
                                        } else {
                                            lastReselectAt[0] = releasedAt
                                        }
                                    }
                                }
                            }
                        },
                ) {
                    DockContents(
                        items = items,
                        selectedIndex = selectedIndex,
                        tintedIndex = pressedIndex ?: selectedIndex,
                        layout = layout,
                        labelWidths = dockLabelWidths,
                        lens = lens,
                        lift = lift,
                        jelly = jelly,
                        glass = glass,
                        backdrop = backdrop,
                        barGlassColor = barGlassColor,
                        lensSeeThrough = lensSeeThrough,
                        barAlpha = barAlpha,
                        glow = glowValue,
                        glowSpread = glowSpreadValue,
                        glowAt = glowAt,
                        barShape = barShape,
                        floating = floating,
                        plainSelection = plainSelection,
                        onSelect = { index ->
                            // 无障碍那一下没有「双击」可言：落在当前格上就直接回顶部。
                            currentItems.getOrNull(index)?.let { item ->
                                if (index == currentSelected) {
                                    currentOnReselect(item.key)
                                } else {
                                    currentOnSelect(item.key)
                                }
                            }
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun BoxScope.DockContents(
    items: List<BottomBarItem>,
    selectedIndex: Int,
    /** 镜头外要染成主题色的那一格：按下时是手指压着的那格，否则是当前选中格。 */
    tintedIndex: Int,
    layout: DockLayout,
    labelWidths: List<Float>,
    lens: Animatable<Float, AnimationVector1D>,
    lift: Animatable<Float, AnimationVector1D>,
    jelly: Animatable<Float, AnimationVector1D>,
    glass: FlGlass,
    /** 背后那一层的句柄：选中块自己也是一片玻璃，要有它才能在边缘做折射（见下面的玻璃层）。 */
    backdrop: LayerBackdrop?,
    /** The pane tint copied into V3ray's hidden row layer before its lifted lens samples it. */
    barGlassColor: Color,
    /** 看穿开关：开着才让镜头采样背后并折射；关着退成跟随 [barAlpha] 的实色块。 */
    lensSeeThrough: Boolean,
    /** 底栏自己的不透明度；镜头在「看穿」关着时跟随它。 */
    barAlpha: Float?,
    /** 触摸光晕的亮度（0..1，平方后当强度）、扩散（0..1）和落点。 */
    glow: Float,
    glowSpread: Float,
    glowAt: Offset,
    barShape: Shape,
    floating: Boolean,
    /** 玻璃关掉时的"普通选中"：不画镜头，只画一块静态底。 */
    plainSelection: Boolean,
    onSelect: (Int) -> Unit,
) {
    val density = LocalDensity.current
    val scheme = MaterialTheme.colorScheme
    val dark = scheme.isDark
    val glowClipShape = barShape
    // V3ray's lifted lens samples both the page and a private, tinted copy of the tab row.
    // Keep a copy of the tab row in its own backdrop so the selected glass lens can refract
    // both the page and the glyphs, as in AndroidLiquidGlass' LiquidBottomTabs.
    val liquidTabLens = glass != FlGlass.None && floating && backdrop != null && lensSeeThrough
    val referenceLens = liquidTabLens && glass != FlGlass.V3Ray
    val tabsBackdrop = if (liquidTabLens) rememberLayerBackdrop() else null
    val lensBackdrop = if (backdrop != null && tabsBackdrop != null) {
        rememberCombinedBackdrop(backdrop, tabsBackdrop)
    } else {
        backdrop
    }
    // FlClash 档位保留各自 platter 透明度；V3Ray 档改用参考实现的次色 tone 90/4 选中底。
    // 关掉玻璃时选中块退回 Material 那种"实心指示块"：不再是"比底栏更亮的一层玻璃"，
    // 而是一块和底色明确不同色的实色——这样"关掉"在屏幕上是看得见的变化，而不是只是少了点光。
    //
    // 玻璃开着时这块底是「主题色相的浅调」，不是 surface 那个近白色（FlClash 的 `_Lens` 用
    // secondary 的 HCT tone 90/4 + 85% 不透明度）。以前这里直接用近白的 surface 色再刷一层
    // 95% 白高光，玻璃底栏上就成了一颗跟着手指走的白色长圆——正是群里反馈的那块。
    val platter = if (dark) {
        Color(0xFF141922)
    } else {
        Color(0xFFF4F6FC)
    }
    val v3raySelectionColor = remember(scheme.secondary, dark) {
        scheme.secondary.atTone(if (dark) 4f else 90f)
    }
    val v3rayPlatter = v3raySelectionColor.copy(alpha = 0.85f)
    val lensGlass = when (glass) {
        FlGlass.None -> scheme.secondaryContainer
        FlGlass.Standard -> platter.copy(alpha = if (dark) 0.78f else 0.92f)
        FlGlass.Ultra -> platter.copy(alpha = if (dark) 0.58f else 0.74f)
        FlGlass.Maximum -> platter.copy(alpha = if (dark) 0.48f else 0.64f)
        // Match V3ray's secondary-hue platter (tone 90 light / tone 4 dark, at 85 %).
        FlGlass.V3Ray -> v3rayPlatter
    }
    val lensHighlight = when (glass) {
        FlGlass.None -> Color.Transparent
        FlGlass.Standard -> Color.White.copy(alpha = if (dark) 0.14f else 0.22f)
        FlGlass.Ultra -> Color.White.copy(alpha = if (dark) 0.18f else 0.28f)
        FlGlass.Maximum -> Color.White.copy(alpha = if (dark) 0.22f else 0.32f)
        // V3ray draws a restrained rim on the lifted glass, not a white gradient over the idle pill.
        FlGlass.V3Ray -> Color.Transparent
    }
    // 玻璃关掉时不描边：一圈亮边本身就会让方块看起来像块玻璃。
    // 开着时也只留一道很浅的光边（浅色下用白而不是灰），重了就会读成一个"框"。
    val lensEdge = when {
        glass == FlGlass.None || glass == FlGlass.V3Ray -> Color.Transparent
        dark -> Color.White.copy(alpha = if (glass == FlGlass.Maximum) 0.34f else 0.28f)
        else -> Color(0xFF9AA0AE).copy(alpha = if (glass == FlGlass.Maximum) 0.95f else 0.85f)
    }
    // FlClash 的镜头投影只在抬起时有（0.055*lift）；常驻状态压到很轻。
    val lensShadow = if (glass == FlGlass.V3Ray) {
        Color.Transparent
    } else {
        Color.Black.copy(alpha = if (dark) 0.22f else 0.10f)
    }
    // 普通选中那块底：在可组合作用域里取一次，`drawBehind` 里不能再调 MaterialTheme。
    val plainSelectedFill = if (glass == FlGlass.V3Ray) {
        v3raySelectionColor
    } else {
        scheme.secondaryContainer
    }
    val labelStyle = TextStyle(
        fontWeight = FontWeight.Medium,
        fontSize = LabelSize,
        lineHeight = if (glass == FlGlass.V3Ray) V3RayLabelLine else LabelLine,
    )
    val labelInset = LabelInset.value * density.density
    val labelGap = if (glass == FlGlass.V3Ray) V3RayLabelGap else LabelGap
    val growth = (LensGrowth * 2f).dp.value * density.density
    // V3Ray measures each title against its own adaptive cell, then scales all
    // labels together so the row keeps one consistent typographic size.
    var scale = 1f
    for (index in items.indices) {
        val room = (layout.cells.getOrElse(index) { 0f } - labelInset * 2f).coerceAtLeast(0f)
        val width = labelWidths.getOrElse(index) { 0f }
        if (width > room && width > 0f) scale = minOf(scale, room / width)
    }
    val textStyle = labelStyle.copy(fontSize = LabelSize * maxOf(scale, MinLabelScale))
    val horizontalInset = with(density) { layout.inset.toDp() }
    // 抬起值（按下/长按那一档）。FlClash 用它串起三件事：platter 淡出、`_GlassLens` 出现、
    // 镜头里的内容放大 `_lensMagnify`。这里同样一处读、几处共用。
    val liftValue = lift.value
    val lensPosition = lens.value
    val jellyValue = jelly.value
    // 只有确实拿得到 backdrop 时，抬起才把 platter 淡掉交给真玻璃层。没有 backdrop 的
    // 停靠场景仍保留可见的选中底，避免按一下整颗镜头直接消失。
    val glassLensLayer = glass != FlGlass.None && floating && backdrop != null && lensSeeThrough
    val lensAlpha = if (glassLensLayer && !plainSelection) {
        lensGlass.alpha
    } else {
        barAlpha ?: lensGlass.alpha
    }
    // 参考实现里 platter 是 `alpha = 1 - lift`：按住时跟着抬起淡掉，把位置交给玻璃透镜。
    // 以前 V3Ray 这一档让它恒亮（所以按住时底下那块浅色一直没消失，玻璃顶不上去）。
    val liftFade = if (glassLensLayer && !plainSelection) {
        1f - liftValue.coerceIn(0f, 1f)
    } else {
        1f
    }
    // 静止时就是那块淡色 platter；有真玻璃可接手时，抬起后才把它淡掉。
    val lensFill = lensGlass.copy(alpha = lensAlpha * liftFade)
    val lensRadiusPercent = if (glass == FlGlass.V3Ray || floating) 50 else 34
    // FlClash 的 `lensed = glass && _lifted`：抬起时内容要拆成两遍画——镜头外那一份原尺寸、
    // 镜头里那一份放大 `_lensMagnify` 且单独折射（`_LensContent`）。
    // V3Ray's touch magnification is independent of backdrop sampling / see-through:
    // the content must still scale when the glass shader is unavailable or disabled.
    val lensed = glassLensLayer && liftValue > 0.001f && !plainSelection

    BoxWithConstraints(modifier = Modifier.fillMaxSize().padding(BarPadding)) {
        val areaWidth = constraints.maxWidth.toFloat()
        val areaHeight = constraints.maxHeight.toFloat()
        val stretch = jellyValue
        val grow = growth * liftValue
        val lensWidth = ((layout.lensAt(lensPosition) + grow) * (1f + stretch))
            .coerceAtMost(areaWidth)
        val lensHeight = ((areaHeight + grow) * (1f - stretch * JellyAspect))
            .coerceAtMost(areaHeight)
        // 位置不再夹在绘制区内：prism_ui 的 `lensRect` 只按 `centerAt(position)` 算，
        // 到两端（以及抬起膨胀 8dp）时允许露出条外，由下面那层 `clipToBounds` 裁掉。
        // 以前这里 coerceIn 住，镜头在两端会先钉住不动而整条还在被拉——两截速度不一样，
        // 看起来就是"抖"。
        val lensLeft = layout.centerAt(lensPosition) - lensWidth / 2f
        val lensTop = ((areaHeight - lensHeight) / 2f).coerceAtLeast(0f)
        // V3Ray 的 lens 始终是 AppShape.full（完整胶囊），停靠模式也不改成方圆块。
        val lensCorner = if (glass == FlGlass.V3Ray || floating) {
            minOf(lensWidth, lensHeight) / 2f
        } else {
            minOf(lensWidth, lensHeight) / 3f
        }
        val lensRect = Rect(lensLeft, lensTop, lensLeft + lensWidth, lensTop + lensHeight)
        // 镜头那条轮廓：玻璃层用它当形状，内容用它分"里面/外面"两份。
        val lensPath = Path().apply {
            addRoundRect(RoundRect(lensRect, CornerRadius(lensCorner)))
        }
        val entries: @Composable (Float, Boolean) -> Unit = { boost, inLens ->
            Row(
                modifier = Modifier.fillMaxSize().padding(horizontal = horizontalInset),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                items.forEachIndexed { index, item ->
                    BarEntry(
                        item = item,
                        selected = index == selectedIndex,
                        // V3Ray 抬起时按镜头轮廓局部着色，静止时仍给当前选中项完整主题色；
                        // 其余预设保留原来的整格选中/按下着色。
                        tinted = inLens || if (glass == FlGlass.V3Ray) {
                            !lensed && index == selectedIndex
                        } else {
                            index == tintedIndex
                        },
                        liftValue = boost,
                        textStyle = textStyle,
                        labelGap = labelGap,
                        onClick = { onSelect(index) },
                        modifier = Modifier
                            .width(with(density) { layout.cells[index].toDp() })
                            .fillMaxHeight()
                            .padding(bottom = if (glass == FlGlass.V3Ray) V3RayContentLift else 0.dp),
                    )
                }
            }
        }
        // V3ray paints the touch light over the bar tint but below the platter,
        // destination row and lifted lens, so the glow never washes out the glyphs.
        if (glowAt.isSpecified && glow > 0.001f) {
            Box(
                modifier = Modifier.fillMaxSize().clip(glowClipShape).drawBehind {
                    val strength = GlowPeak * glow * glow
                    val localStrength = strength * (1f - GlowWash)
                    val reach = (GlowReach * (1f + GlowGrowth * glowSpread)).dp.toPx()
                    // prism_ui's shader mixes 70% pane-wide wash with a Gaussian
                    // centered on the finger. Sample exp(-distance² / reach²) at
                    // several radii so the Compose gradient keeps the same soft falloff.
                    drawRect(Color.White.copy(alpha = strength * GlowWash))
                    drawCircle(
                        brush = Brush.radialGradient(
                            0f to Color.White.copy(alpha = localStrength),
                            (1f / 6f) to Color.White.copy(alpha = localStrength * 0.7788f),
                            (1f / 3f) to Color.White.copy(alpha = localStrength * 0.3679f),
                            0.5f to Color.White.copy(alpha = localStrength * 0.1054f),
                            (2f / 3f) to Color.White.copy(alpha = localStrength * 0.0183f),
                            (5f / 6f) to Color.White.copy(alpha = localStrength * 0.0019f),
                            1f to Color.White.copy(alpha = localStrength * 0.0001f),
                            center = glowAt,
                            radius = reach * 3f,
                        ),
                        radius = reach * 3f,
                        center = glowAt,
                    )
                },
            )
        }
        // Reference layout: the visible tab row sits below the selected lens overlay, which
        // samples a tinted copy of this row through the combined backdrop.
        if (referenceLens) {
            entries(0f, false)
        }
        // The lens: a stadium that rests over the selected slot, overhanging it
        // by the bar's inner padding, and grows and stretches while pressed.
        if (!referenceLens) {
            Box(
                modifier = Modifier
                .fillMaxSize()
                // V3Ray pull/lens is clipped by its dock surface; retaining a second bounds clip
                // here would cut off the reference lens growth at the left and right ends.
                .then(if (glass == FlGlass.V3Ray) Modifier else Modifier.clipToBounds())
                .drawBehind {
                    if (plainSelection) {
                        // 普通选中：一块贴住槽位的圆角底，尺寸只跟槽位走（不跟手指、不跟速度）。
                        val slotWidth = layout.pitchAt(lens.value).coerceAtMost(size.width)
                        val slotLeft = (layout.centerAt(lens.value) - slotWidth / 2f)
                            .coerceIn(0f, (size.width - slotWidth).coerceAtLeast(0f))
                        val blockHeight = size.height - 2.dp.toPx()
                        drawRoundRect(
                            color = plainSelectedFill,
                            topLeft = Offset(slotLeft + 2.dp.toPx(), 1.dp.toPx()),
                            size = Size(slotWidth - 4.dp.toPx(), blockHeight),
                            cornerRadius = CornerRadius(minOf(blockHeight, slotWidth) / 3f),
                        )
                        return@drawBehind
                    }
                    val stretch = jelly.value
                    val grow = growth * lift.value
                    // 宽度不超过绘制区，位置夹在绘制区内：lens 是一格的高亮，不是一块盖住
                    // 整条底栏的板子。
                    val width = ((layout.lensAt(lens.value) + grow) * (1f + stretch))
                        .let { if (glass == FlGlass.V3Ray) it else it.coerceAtMost(size.width) }
                    val height = ((size.height + grow) * (1f - stretch * JellyAspect))
                        .let { if (glass == FlGlass.V3Ray) it else it.coerceAtMost(size.height) }
                    // 同上面 lensLeft：位置不夹，出界交给 clipToBounds。
                    val left = layout.centerAt(lens.value) - width / 2f
                    val top = ((size.height - height) / 2f).coerceAtLeast(0f)
                    // V3Ray 参考实现里镜头始终是完整胶囊；其他样式仍保留停靠态的较小圆角。
                    val radius = if (glass == FlGlass.V3Ray || floating) {
                        minOf(width, height) / 2f
                    } else {
                        minOf(width, height) / 3f
                    }
                    val corner = CornerRadius(radius)
                    // 投影让选中胶囊从底栏上浮起来，玻璃才有立体感；玻璃关掉时不画。
                    if (glass != FlGlass.None && lensSeeThrough) {
                        val shadowOffset = 2.dp.toPx()
                        drawRoundRect(
                            color = lensShadow,
                            topLeft = Offset(left, top + shadowOffset),
                            size = Size(width, height),
                            cornerRadius = corner,
                        )
                    }
                    // 玻璃本体：静止是淡色 platter，抬起时淡出（见 lensFill）。
                    drawRoundRect(
                        color = lensFill,
                        topLeft = Offset(left, top),
                        size = Size(width, height),
                        cornerRadius = corner,
                    )
                    // 顶部高光更锐利，压在最上 40% 内，浅色下几乎纯白。玻璃关掉时不画；
                    // 抬起那一段由玻璃层自己画（它在上面，画在这里会被盖掉）。
                    if (!lensed && lensSeeThrough && lensHighlight != Color.Transparent) {
                        drawRoundRect(
                            brush = Brush.verticalGradient(0f to lensHighlight, 1f to Color.Transparent),
                            topLeft = Offset(left, top),
                            size = Size(width, height * 0.40f),
                            cornerRadius = corner,
                        )
                    }
                    // 描边用对比色，白底上也能看清轮廓。玻璃关掉时这一圈不画（见 lensEdge）；
                    // 抬起时同理，那一圈由玻璃层压在它自己上面。
                    if (!lensed && lensSeeThrough && lensEdge != Color.Transparent) {
                        drawRoundRect(
                            color = lensEdge,
                            topLeft = Offset(left, top),
                            size = Size(width, height),
                            cornerRadius = corner,
                            style = Stroke(width = 1.dp.toPx()),
                        )
                    }
                },
            )
        }
        // 选中块的那一片玻璃：跟整条底栏一样采样背后的页面，边缘按镜头半径弯折。这就是
        // FlClash 长按时胶囊边缘"放大"的那一手（prism_ui 的 `_GlassLens` +
        // `LiquidGlassStyle.lens`，镜头里的内容另有 `_lensMagnify = 0.16` 的放大）。
        // 只在抬起时出现：FlClash 的 `_GlassLens` 在 `lift <= 0` 时是 `SizedBox.shrink()`。
        // 参考实现的这一行副本**一直**挂在里面（`alpha(0f)` 只挡住画面，图层照旧录制进
        // `tabsBackdrop`）。以前只在抬起时才组合，按住的第一帧透镜里还没录到行，看起来就是
        // 图标先消失一下再浮上来；现在静止时也挂着，抬起立刻有东西可折射。
        if (liquidTabLens && backdrop != null && tabsBackdrop != null) {
            // The hidden row is recorded independently; the selected glass can refract its
            // icons together with the page instead of showing a tinted flat pill.
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .clearAndSetSemantics {}
                    .alpha(0f)
                    .layerBackdrop(tabsBackdrop)
                    .drawBackdrop(
                        backdrop = backdrop,
                        shape = { Stadium },
                        effects = {
                            if (glass == FlGlass.V3Ray) {
                                colorControls(saturation = if (dark) 1.925f else 2.1f)
                                blur(V3RayGlassBlur.toPx())
                                lens(
                                    V3RayGlassLens.toPx() * liftValue,
                                    V3RayGlassLens.toPx() * liftValue,
                                )
                            } else {
                                vibrancy()
                                when (glass) {
                                    FlGlass.Ultra -> {
                                        blur(GlassBlurUltra.toPx())
                                        lens(
                                            GlassLensUltra.toPx() * liftValue,
                                            GlassLensUltra.toPx() * liftValue,
                                        )
                                    }
                                    FlGlass.Maximum -> {
                                        blur(GlassBlurMaximum.toPx())
                                        lens(
                                            GlassLensMaximum.toPx() * liftValue,
                                            GlassLensMaximum.toPx() * liftValue,
                                        )
                                    }
                                    else -> {
                                        blur(GlassBlurStandard.toPx())
                                        lens(
                                            GlassLensStandard.toPx() * liftValue,
                                            GlassLensStandard.toPx() * liftValue,
                                        )
                                    }
                                }
                            }
                        },
                        highlight = { Highlight.Default.copy(alpha = liftValue) },
                        shadow = null,
                        onDrawSurface = { drawRect(barGlassColor) },
                    ),
            ) {
                entries(liftValue, true)
            }
        }
        if ((lensed || referenceLens) && lensSeeThrough && lensBackdrop != null) {
            val glassProgress = liftValue
            Box(
                modifier = Modifier
                    .offset { IntOffset(lensLeft.roundToInt(), lensTop.roundToInt()) }
                    .size(
                        with(density) { lensWidth.toDp() },
                        with(density) { lensHeight.toDp() },
                    )
                    .drawBackdrop(
                        backdrop = lensBackdrop,
                        shape = { RoundedCornerShape(percent = lensRadiusPercent) },
                        effects = {
                            if (glass == FlGlass.V3Ray) {
                                lens(
                                    6.dp.toPx() * glassProgress,
                                    6.dp.toPx() * glassProgress,
                                )
                            } else {
                                lens(
                                    10.dp.toPx() * glassProgress,
                                    14.dp.toPx() * glassProgress,
                                    chromaticAberration = true,
                                )
                            }
                        },
                        highlight = if (glass == FlGlass.V3Ray) {
                            {
                                Highlight(
                                    width = 1.1.dp,
                                    blurRadius = 0.55.dp,
                                    alpha = glassProgress * 0.6f,
                                )
                            }
                        } else {
                            { Highlight.Default.copy(alpha = glassProgress) }
                        },
                        shadow = if (glass == FlGlass.V3Ray) {
                            {
                                Shadow(
                                    radius = 5.dp,
                                    offset = DpOffset(0.dp, 8.dp),
                                    alpha = glassProgress * (if (dark) 0.165f else 0.055f),
                                    color = Color.Black,
                                )
                            }
                        } else {
                            { Shadow(alpha = glassProgress) }
                        },
                        innerShadow = if (glass == FlGlass.V3Ray) {
                            null
                        } else {
                            {
                                InnerShadow(
                                    radius = 8.dp * glassProgress,
                                    alpha = glassProgress,
                                )
                            }
                        },
                        onDrawSurface = {
                            if (glass == FlGlass.V3Ray) {
                                drawRect(lensGlass.copy(alpha = 0.14f * glassProgress))
                            } else {
                                val restingTint = if (dark) {
                                    Color.White.copy(alpha = 0.10f)
                                } else {
                                    Color.Black.copy(alpha = 0.10f)
                                }
                                drawRect(restingTint, alpha = 1f - glassProgress)
                                drawRect(Color.Black.copy(alpha = 0.03f * glassProgress))
                            }
                        },
                    )
                    .then(
                        if (glass == FlGlass.V3Ray) {
                            Modifier.drawWithContent {
                                drawContent()
                                // 光边和最上面那道高光压在玻璃之上，不然会被它的底色盖掉。
                                val radius = size.minDimension / 2f
                                if (lensHighlight != Color.Transparent) {
                                    drawRoundRect(
                                        brush = Brush.verticalGradient(
                                            0f to lensHighlight.copy(alpha = lensHighlight.alpha * glassProgress),
                                            1f to Color.Transparent,
                                        ),
                                        size = Size(size.width, size.height * 0.40f),
                                        cornerRadius = CornerRadius(radius),
                                    )
                                }
                                if (lensEdge != Color.Transparent) {
                                    drawRoundRect(
                                        color = lensEdge.copy(alpha = lensEdge.alpha * glassProgress),
                                        cornerRadius = CornerRadius(radius),
                                        style = Stroke(width = 1.dp.toPx()),
                                    )
                                }
                            }
                        } else {
                            Modifier
                        }
                    ),
            )
        }
        // 图标与文字。FlClash 档抬起时拆成两份画（`_LensContent`）：镜头外那份原尺寸，镜头里那份
        // 放大 `_lensMagnify`——内容本来就在同一行上，按镜头轮廓裁一刀就分开了。
        // [inLens] 是 FlClash `_RenderLensTint` 的 `inside` 副本：放大与染色都属于"落在镜头里的
        // 内容"，不是"按住的那一格"——镜头边压到的邻格同样放大、同样染成主题色，边缘才会鼓起来。
        //
        // V3Ray 档不拆：参考实现的**可见行永远原尺寸**，放大只发生在被镜头采样的那层隐形副本里
        // （见上面的 `tabsBackdrop` 段）。以前两样都做，按住时等于"图标自己变大"再叠一次"透镜放大"，
        // 比参考粗一圈，正是"按住的手感不一样"里最直观的一条。
        if (!referenceLens) {
            if (lensed && glass != FlGlass.V3Ray) {
                Box(
                    modifier = Modifier.fillMaxSize().drawWithContent {
                        // `clipPath` 的 block receiver 是 DrawScope，而 `drawContent()` 只在
                        // ContentDrawScope 上：先把"画内容"这一步记下来再交给裁剪。
                        val content = this
                        val lensDraw: DrawScope.() -> Unit = { content.drawContent() }
                        clipPath(lensPath, ClipOp.Difference) { lensDraw() }
                    },
                ) {
                    entries(0f, false)
                }
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        // 这份是画出来的第二遍（镜头里那份），不该再报一遍语义：读屏只听外面那一份。
                        .clearAndSetSemantics {}
                        .drawWithContent {
                            // 镜头里那一份：放大之后由这条轮廓裁住，边缘正好压在玻璃上。
                            val content = this
                            val lensDraw: DrawScope.() -> Unit = { content.drawContent() }
                            clipPath(lensPath) { lensDraw() }
                        },
                ) {
                    entries(liftValue, true)
                }
            } else {
                entries(0f, false)
            }
        }

    }
}

@Composable
private fun BarEntry(
    item: BottomBarItem,
    selected: Boolean,
    tinted: Boolean,
    /** 抬起值：FlClash 的 `_motion(1 + _lensMagnify * lift)` 就是拿它放大镜头里每一格的内容。 */
    liftValue: Float,
    textStyle: TextStyle,
    labelGap: Dp,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    // 镜头里那一份整片都染主题色（FlClash 在 `_paintTinted` 里用 `srcIn` 把整格内容染成
    // `colorScheme.primary`）；镜头外只有当前这一格（选中/按下）亮主题色，其余淡色。
    val color = if (tinted) {
        MaterialTheme.colorScheme.primary
    } else {
        MaterialTheme.colorScheme.onSurfaceVariant
    }
    // 照 `_lensMagnify = 0.16`：落在镜头里的每一格都按 `1 + 0.16 * lift` 放大，松手回到原尺寸。
    // FlClash 的 `_RenderLensTint` 对每个 destination 都挂这层变换，所以镜头边缘压到的邻格
    // 也是放大的；只放大按住那一格的话，镜头边上是原尺寸的灰字，看着就像"图标自己被放大"。
    val contentScale = 1f + LensMagnify * liftValue.coerceIn(0f, 1f)
    Column(
        modifier = modifier
            .graphicsLayer {
                scaleX = contentScale
                scaleY = contentScale
            }
            .semantics(mergeDescendants = true) {
                role = Role.Tab
                this.selected = selected
                onClick(label = item.label) {
                    onClick()
                    true
                }
            },
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Box(contentAlignment = Alignment.Center) {
            FlGlyphIcon(
                glyph = item.glyph,
                size = IconSize,
                tint = color,
                // FlClash fills every dock glyph and lets the lens tint the one it covers.
                fill = 1f,
            )
            // The dot sits on the glyph's top corner rather than beside the label: the label is
            // already tight in a five-slot bar, and the corner is where every chat app puts it.
            // A count, when the page knows one, takes the dot's place — a number says "three new
            // votes" where a dot only says "something".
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
        Spacer(modifier = Modifier.height(labelGap))
        // Every label stays visible: an icon alone makes people guess which tab
        // they are on.
        Text(
            text = item.label,
            modifier = Modifier.padding(horizontal = LabelInset),
            color = color,
            style = textStyle,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis,
        )
    }
}


/** Re-tone a colour in Lab while keeping its hue and chroma, matching V3ray's HCT-tone choices. */
private fun Color.atTone(tone: Float): Color {
    val (_, a, b) = toLab()
    return fromLab(tone.coerceIn(0f, 100f), a, b)
}

private fun Color.toneOf(): Float = toLab().first.coerceIn(0f, 100f)

private fun Color.toLab(): Triple<Float, Float, Float> {
    fun linear(channel: Float): Float =
        if (channel <= 0.04045f) channel / 12.92f else ((channel + 0.055f) / 1.055f).pow(2.4f)
    fun cbrt(value: Float): Float = sign(value) * abs(value).pow(1f / 3f)
    fun f(value: Float): Float =
        if (value > 0.008856f) cbrt(value) else (903.2963f * value + 16f) / 116f

    val r = linear(red)
    val g = linear(green)
    val bl = linear(blue)
    val x = (0.4124564f * r + 0.3575761f * g + 0.1804375f * bl) / 0.95047f
    val y = 0.2126729f * r + 0.7151522f * g + 0.0721750f * bl
    val z = (0.0193339f * r + 0.1191920f * g + 0.9503041f * bl) / 1.08883f
    val fx = f(x)
    val fy = f(y)
    val fz = f(z)
    return Triple(116f * fy - 16f, 500f * (fx - fy), 200f * (fy - fz))
}

private fun fromLab(l: Float, a: Float, b: Float): Color {
    val fy = (l + 16f) / 116f
    val fx = fy + a / 500f
    val fz = fy - b / 200f
    fun inverse(value: Float): Float =
        if (value * value * value > 0.008856f) value * value * value
        else (116f * value - 16f) / 903.2963f
    fun srgb(channel: Float): Float {
        val value = channel.coerceIn(0f, 1f)
        return if (value <= 0.0031308f) 12.92f * value else 1.055f * value.pow(1f / 2.4f) - 0.055f
    }

    val x = inverse(fx) * 0.95047f
    val y = inverse(fy)
    val z = inverse(fz) * 1.08883f
    val r = 3.2404542f * x - 1.5371385f * y - 0.4985314f * z
    val g = -0.9692660f * x + 1.8760108f * y + 0.0415560f * z
    val bl = 0.0556434f * x - 0.2040259f * y + 1.0572252f * z
    return Color(srgb(r), srgb(g), srgb(bl))
}
