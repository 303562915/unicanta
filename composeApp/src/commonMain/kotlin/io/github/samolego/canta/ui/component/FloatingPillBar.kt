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
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.GraphicsLayerScope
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
private val BarHeight = 64.dp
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
// The lens never shrinks below what still holds a glyph and a little air:
// 28 dp icon + 2×2 dp label inset + 8 dp breathing room. FlClash caps its
// dock at five destinations, so its 84 dp floor would overlap neighbours on
// our bar, which can hold up to eight; a 40 dp floor lets the lens follow
// the slot count instead.
private const val MinLensWidth = 60f
private const val FullWidthCount = 5
private const val MinLabelScale = 0.9f

// Lens motion stretches along the travel, reaching 20 % at three slots per second.
private const val JellyStretch = 0.2f
private const val JellySpeed = 3f
private const val JellySquash = 0.15f
private const val JellyBrake = 25f
private const val JellyAspect = 1.4f
// AndroidLiquidGlass' LiquidBottomTabs scales the tab content to 1.2 while pressed.
private const val LensMagnify = 0.20f
// 拖出两端时整条按拖动方向拉伸的比例（prism_ui 的 `_pullStretch`）。
private const val PullStretch = 0.5f
// 整条能跟着指针走多远：prism_ui 的 `_pullLimit = 7 / 32`，乘条高约 13 dp。
private const val PullLimit = 7f / 32f
// Out-of-bounds pull follows a continuously integrated spring.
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
private val LiftSpring = spring<Float>(dampingRatio = 1f, stiffness = 1000f, visibilityThreshold = 0.001f)
private const val LensPressedScale = 78f / 56f
private val LensScaleXSpring = spring<Float>(dampingRatio = 0.6f, stiffness = 250f, visibilityThreshold = 0.001f)
private val LensScaleYSpring = spring<Float>(dampingRatio = 0.7f, stiffness = 250f, visibilityThreshold = 0.001f)
// FlClash 的果冻参数（软、明显回弹）现在由帧循环每帧按镜头的速度与减速写值，
// 与参考实现的 `_jelly = 100 / 0.4` 同一套，不再需要 Compose 的 spring 规格。
// 拖动中镜头的跟随：参考实现的 `_followSpring = 1024 / 0.9`。以前照搬到 `Animatable` 上，
// 每个 move 事件都要取消并重开一次弹簧，速度被反复清零，镜头在手指附近冲过头再被拉回（抽风），
// 所以那一版改成了 `snapTo` 一帧到位——硬跟手，但丢掉了参考那点弹性。现在镜头由 [DockSpring]
// 逐帧积分（见文件里的帧循环）：改目标不打断运动、松手保留手指给的速度，两者都有了。
// Reference bar touch light: quick reveal and soft release.
private val GlowIn = tween<Float>(durationMillis = 100)
private val GlowOut = tween<Float>(durationMillis = 500)

/** A pill: the bar and its lens both round to half their shortest side. */
private val Stadium: Shape = RoundedCornerShape(percent = 50)

// LiquidBottomTabs reference (Kyant0/AndroidLiquidGlass): light blur, 24dp body lens,
// crisp pressed lens, a small inner shadow, and a cool/neutral glass tint.
private val GlassBlurStandard = 8.dp
private val GlassLensStandard = 24.dp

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
     * 液态玻璃档位：[FlGlass.None] 关闭，[FlGlass.Standard] 标准（无内容放大），
     * [FlGlass.Extreme] 极致（按参考库放大选中格内部图标与文字）。
     */
    glass: FlGlass = FlGlass.Standard,
    /**
     * 选中胶囊（镜头）能不能「看穿」到背后的页面。开着时采样背后的页面并折射；
     * 关着时退成主题色实底，不采样背后，也不做镜头折射。
     */
    lensSeeThrough: Boolean = true,
    /** Optional alpha override retained for existing secondary-page callers. */
    barAlpha: Float? = null,
    /** Equal-width destinations for compact multi-page hubs. */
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
    val plainSelection = glass == FlGlass.None
    val barShape: Shape = if (floating) Stadium else RectangleShape
    // Both glass presets use AndroidLiquidGlass' LiquidBottomTabs treatment.
    val referenceGlass = glass != FlGlass.None
    val useReferenceSurface = referenceGlass && floating && backdrop != null

    // Liquid-glass treatment: the dock drops to a translucent film and picks up a
    // white sheen and a hairline rim, the frosted look FlClash gives its dock.
    // 三档：关 = 实底；标准 = 半透明 + 模糊；超强 = 更透、模糊更厚、光边更亮。
    // 玻璃关掉就是实底，这时"不透明度"没有意义；开着时用自己调过的值，没调过就按档走。
    //
    // 有 backdrop（能真模糊）时底色必须压得低：0.55 这种alpha会把模糊层盖成一整块实色，
    // 看着跟关掉玻璃没区别——这就是"液态玻璃不出来"最常见的样子。滑杆也一起封顶，
    // 调到 100% 时仍然留 20% 给背后的内容。
    // LiquidBottomTabs: neutral container surface at 40% over the blurred page.
    val barBaseColor = if (referenceGlass) {
        if (dark) Color(0xFF121212) else Color(0xFFFAFAFA)
    } else {
        barColor
    }
    val barGlassColor = barBaseColor.copy(
        alpha = when {
            glass == FlGlass.None -> barAlpha ?: 1f
            !floating -> barAlpha ?: 0.94f
            barAlpha != null && backdrop == null -> barAlpha
            barAlpha != null -> barAlpha.coerceAtMost(GlassTintCeiling)
            else -> 0.40f
        },
    )
    // Fallback sheen/rim when no backdrop layer is available.
    val barHighlight = if (referenceGlass) {
        Color.White.copy(alpha = if (dark) 0.10f else 0.16f)
    } else {
        Color.Transparent
    }
    val barEdgeColor = if (referenceGlass) {
        Color.White.copy(alpha = if (dark) 0.30f else 0.65f)
    } else {
        Color.Transparent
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
        lineHeight = LabelLine,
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
    val lensScaleX = remember { Animatable(1f) }
    val lensScaleY = remember { Animatable(1f) }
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
    val lensLiftSpring = LiftSpring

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

    // Each axis uses a continuously integrated spring, so changing a target preserves velocity.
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
        val barLift = lift.value
        // 参考实现把整条的按压/拖动变换放在 drawBackdrop 的 layerBlock 里：
        // 画面和内容缩放，但采样的背景不跟着缩放（见 Interactive Glass Bottom Bar 文档）。
        val barLayerBlock: GraphicsLayerScope.() -> Unit = {
            val side = maxOf(size.width, size.height)
            val growth = if (side > 0f) minOf(0.25f, 16f / side) else 0f
            val scale = 1f + barLift * growth
            val pullRatio = if (size.width > 0f) abs(pull) / size.width else 0f
            scaleX = scale * (1f + pullRatio * PullStretch)
            scaleY = scale
            translationX = pull
        }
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
            .then(if (useReferenceSurface) Modifier else Modifier.graphicsLayer(barLayerBlock))
        Box(
            modifier = barFrameModifier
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
                .then(if (referenceGlass) Modifier else Modifier.clip(barShape))
                // AndroidLiquidGlass LiquidBottomTabs: vibrancy + light blur + 24dp body lens
                // over a 40% translucent surface.
                .then(
                    if (floating && backdrop != null && glass != FlGlass.None) {
                        Modifier.drawBackdrop(
                            backdrop = backdrop,
                            shape = { barShape },
                            effects = {
                                vibrancy()
                                blur(GlassBlurStandard.toPx())
                                lens(GlassLensStandard.toPx(), GlassLensStandard.toPx())
                            },
                            layerBlock = barLayerBlock,
                            onDrawSurface = { drawRect(barGlassColor) },
                        )
                    } else {
                        Modifier.background(barGlassColor, barShape)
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
                    if (!useReferenceSurface && glass != FlGlass.None) {
                        Modifier.border(BorderStroke(1.dp, barEdgeColor), barShape)
                    } else {
                        Modifier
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
                                    glow.animateTo(1f, GlowIn)
                                }
                                if (!plainSelection) {
                                    scope.launch { lensScaleX.animateTo(LensPressedScale, LensScaleXSpring) }
                                    scope.launch { lensScaleY.animateTo(LensPressedScale, LensScaleYSpring) }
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
                                scope.launch { glow.animateTo(0f, GlowOut) }
                                scope.launch { glowSpread.animateTo(1f, GlowOut) }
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
                                if (!plainSelection) {
                                    scope.launch { lensScaleX.animateTo(1f, LensScaleXSpring) }
                                    scope.launch { lensScaleY.animateTo(1f, LensScaleYSpring) }
                                    scope.launch { lift.animateTo(0f, lensLiftSpring) }
                                }
                                scope.launch {
                                    // 取消时回当前选中项，与 prism_ui 的 `_selectedIndex` 一致。
                                    val target = (released ?: currentSelected).toFloat()
                                    moveLens(target)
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
                        lensScaleX = lensScaleX.value,
                        lensScaleY = lensScaleY.value,
                        lift = lift,
                        jelly = jelly,
                        glass = glass,
                        backdrop = backdrop,
                        barGlassColor = barGlassColor,
                        lensSeeThrough = lensSeeThrough,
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
    lensScaleX: Float,
    lensScaleY: Float,
    lift: Animatable<Float, AnimationVector1D>,
    jelly: Animatable<Float, AnimationVector1D>,
    glass: FlGlass,
    /** 背后那一层的句柄：选中块自己也是一片玻璃，要有它才能在边缘做折射（见下面的玻璃层）。 */
    backdrop: LayerBackdrop?,
    barGlassColor: Color,
    /** 看穿开关：开着才让镜头采样背后并折射；关着退成主题色实色块。 */
    lensSeeThrough: Boolean,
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
    // The lifted lens samples both the page and a private, tinted copy of the tab row.
    // Keep a copy of the tab row in its own backdrop so the selected glass lens can refract
    // both the page and the glyphs, as in AndroidLiquidGlass' LiquidBottomTabs.
    val liquidTabLens = glass != FlGlass.None && floating && backdrop != null && lensSeeThrough
    val referenceLens = liquidTabLens
    val tabsBackdrop = if (liquidTabLens) rememberLayerBackdrop() else null
    val lensBackdrop = if (backdrop != null && tabsBackdrop != null) {
        rememberCombinedBackdrop(backdrop, tabsBackdrop)
    } else {
        backdrop
    }
    val platter = if (dark) {
        Color(0xFF141922)
    } else {
        Color(0xFFF4F6FC)
    }
    val lensGlass = if (glass == FlGlass.None) {
        scheme.secondaryContainer
    } else {
        platter.copy(alpha = if (dark) 0.78f else 0.92f)
    }
    val lensHighlight = if (glass == FlGlass.None) {
        Color.Transparent
    } else {
        Color.White.copy(alpha = if (dark) 0.16f else 0.95f)
    }
    val lensEdge = when {
        glass == FlGlass.None -> Color.Transparent
        dark -> Color.White.copy(alpha = 0.28f)
        else -> Color(0xFF9AA0AE).copy(alpha = 0.85f)
    }
    val lensShadow = Color.Black.copy(alpha = if (dark) 0.22f else 0.10f)
    val plainSelectedFill = scheme.secondaryContainer
    val labelStyle = TextStyle(
        fontWeight = FontWeight.Medium,
        fontSize = LabelSize,
        lineHeight = LabelLine,
    )
    val labelInset = LabelInset.value * density.density
    val labelGap = LabelGap
    // Scale labels together so the row keeps one consistent typographic size.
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
    val lensAlpha = lensGlass.alpha
    // 参考实现里 platter 是 `alpha = 1 - lift`：按住时跟着抬起淡掉，把位置交给玻璃透镜。
    val liftFade = if (glassLensLayer && !plainSelection) {
        1f - liftValue.coerceIn(0f, 1f)
    } else {
        1f
    }
    // 静止时就是那块淡色 platter；有真玻璃可接手时，抬起后才把它淡掉。
    val lensFill = lensGlass.copy(alpha = lensAlpha * liftFade)
    val lensRadiusPercent = if (floating) 50 else 34
    // FlClash 的 `lensed = glass && _lifted`：抬起时内容要拆成两遍画——镜头外那一份原尺寸、
    // 镜头里那一份放大 `_lensMagnify` 且单独折射（`_LensContent`）。
    val lensed = glassLensLayer && liftValue > 0.001f && !plainSelection

    BoxWithConstraints(modifier = Modifier.fillMaxSize().padding(BarPadding)) {
        val areaWidth = constraints.maxWidth.toFloat()
        val areaHeight = constraints.maxHeight.toFloat()
        val stretch = jellyValue
        // Keep the layout box at the resting tab size. The reference scales the glass
        // layer around its center, so both top and bottom halves expand equally.
        val lensWidth = layout.lensAt(lensPosition) * (1f + stretch)
        val lensHeight = areaHeight * (1f - stretch * JellyAspect)
        val lensLeft = layout.centerAt(lensPosition) - lensWidth / 2f
        val lensTop = (areaHeight - lensHeight) / 2f
        // Floating selection stays a full capsule; docked style uses a softer corner.
        val lensCorner = if (floating) {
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
                        tinted = inLens || index == tintedIndex,
                        liftValue = if (!referenceLens && glass == FlGlass.Extreme && index == tintedIndex) {
                            liftValue
                        } else {
                            boost
                        },
                        textStyle = textStyle,
                        labelGap = labelGap,
                        onClick = { onSelect(index) },
                        modifier = Modifier
                            .width(with(density) { layout.cells[index].toDp() })
                            .fillMaxHeight()
                            .padding(bottom = 0.dp),
                    )
                }
            }
        }
        // Paint the touch light over the bar tint but below the platter,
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
        // The selected platter sits behind both the visible row and the pressed glass lens.
        // At rest it is the raised white/neutral capsule; while pressed it fades out and the
        // reference glass lens takes over.
        Box(
                modifier = Modifier
                .fillMaxSize()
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
                    val width = layout.lensAt(lens.value) * (1f + stretch) * lensScaleX
                    val height = size.height * (1f - stretch * JellyAspect) * lensScaleY
                    // 同上面 lensLeft：位置不夹，出界交给 clipToBounds。
                    val left = layout.centerAt(lens.value) - width / 2f
                    val top = (size.height - height) / 2f
                    // Floating lens stays a full capsule; docked style keeps a smaller radius.
                    val radius = if (floating) {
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
                            vibrancy()
                            blur(GlassBlurStandard.toPx())
                            lens(
                                GlassLensStandard.toPx() * liftValue,
                                GlassLensStandard.toPx() * liftValue,
                            )
                        },
                        highlight = { Highlight.Default.copy(alpha = liftValue) },
                        shadow = null,
                        onDrawSurface = { drawRect(barGlassColor) },
                    )
                    .graphicsLayer { colorFilter = ColorFilter.tint(scheme.primary) },
            ) {
                entries(if (glass == FlGlass.Extreme) liftValue else 0f, true)
            }
        }
        if (lensed && lensSeeThrough && lensBackdrop != null) {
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
                        layerBlock = {
                            scaleX = lensScaleX
                            scaleY = lensScaleY
                        },
                        effects = {
                            lens(
                                10.dp.toPx() * glassProgress,
                                14.dp.toPx() * glassProgress,
                                chromaticAberration = true,
                            )
                        },
                        highlight = { Highlight.Default.copy(alpha = glassProgress) },
                        shadow = { Shadow(alpha = glassProgress) },
                        innerShadow = {
                            InnerShadow(
                                radius = 8.dp * glassProgress,
                                alpha = glassProgress,
                            )
                        },
                        onDrawSurface = {
                            val restingTint = if (dark) {
                                Color.White.copy(alpha = 0.10f)
                            } else {
                                Color.Black.copy(alpha = 0.10f)
                            }
                            drawRect(restingTint, alpha = 1f - glassProgress)
                            drawRect(Color.Black.copy(alpha = 0.03f * glassProgress))
                        },
                    )
            )
        }
        // 图标与文字。FlClash 档抬起时拆成两份画（`_LensContent`）：镜头外那份原尺寸，镜头里那份
        // 放大 `_lensMagnify`——内容本来就在同一行上，按镜头轮廓裁一刀就分开了。
        // [inLens] 是 FlClash `_RenderLensTint` 的 `inside` 副本：放大与染色都属于"落在镜头里的
        // 内容"，不是"按住的那一格"——镜头边压到的邻格同样放大、同样染成主题色，边缘才会鼓起来。
        //
        // The visible row stays at its normal size; only the hidden row is magnified by the lens.
        // （见上面的 `tabsBackdrop` 段）。以前两样都做，按住时等于"图标自己变大"再叠一次"透镜放大"，
        // 比参考粗一圈，正是"按住的手感不一样"里最直观的一条。
        entries(0f, false)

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
