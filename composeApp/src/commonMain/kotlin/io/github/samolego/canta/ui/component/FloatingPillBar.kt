package io.github.samolego.canta.ui.component

import androidx.compose.animation.core.Animatable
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
import androidx.compose.foundation.layout.RowScope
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
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.dropShadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.GraphicsLayerScope
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.shadow.Shadow as DropShadow
import androidx.compose.ui.util.lerp
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kyant.backdrop.backdrops.LayerBackdrop
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberCombinedBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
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
import kotlin.math.abs
import kotlin.math.roundToInt

/** One destination of the floating bottom bar. */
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

private val BarHeight = 64.dp
private val SelectedHeight = 56.dp
private val BarPadding = 4.dp
private val EdgeMargin = 21.dp
private val ShadowRoom = 8.dp
private val IconSize = 28.dp
private val LabelSize = 10.sp
private val LabelLine = 14.5.sp
private val LabelGap = 2.dp
private val PressedScale = 78f / 56f
private const val GlassTintCeiling = 0.80f

private val IndexSpring = spring<Float>(dampingRatio = 1f, stiffness = 1000f, visibilityThreshold = 0.001f)
private val PressSpring = spring<Float>(dampingRatio = 1f, stiffness = 1000f, visibilityThreshold = 0.001f)
private val ScaleXSpring = spring<Float>(dampingRatio = 0.6f, stiffness = 250f, visibilityThreshold = 0.001f)
private val ScaleYSpring = spring<Float>(dampingRatio = 0.7f, stiffness = 250f, visibilityThreshold = 0.001f)

/**
 * Bottom navigation bar following the structure of AndroidLiquidGlass' `LiquidBottomTabs`:
 * the whole bar samples the page once, a hidden tinted row is sampled by the selected lens,
 * and the lens layer is scaled around its centre while held.
 *
 * The resting selection is a raised platter, kept from the app's previous dock look. While
 * pressed, the platter fades out and the reference glass lens takes over.
 */
@Composable
fun FloatingPillBar(
    items: List<BottomBarItem>,
    onSelect: (String) -> Unit,
    onReselect: (String) -> Unit = {},
    backdrop: LayerBackdrop? = null,
    style: FlNavBarStyle = FlNavBarStyle.Floating,
    glass: FlGlass = FlGlass.Standard,
    lensSeeThrough: Boolean = true,
    /** Optional alpha override retained for callers that fine-tune a dock surface. */
    barAlpha: Float? = null,
    /** Every destination already gets an equal width; kept for source compatibility. */
    equalItemWidths: Boolean = false,
    /** 只有两格时收窄胶囊；null = 维持原来的占满整行。 */
    contentWidth: Dp? = null,
    /** 镜片玻璃（要采样页面背景）开始/结束：宿主据此只在需要时录制页面背景。 */
    onGlassActiveChange: (Boolean) -> Unit = {},
    modifier: Modifier = Modifier,
) {
    if (items.isEmpty()) return

    val colors = MaterialTheme.colorScheme
    val dark = colors.isDark
    val floating = style == FlNavBarStyle.Floating
    val shape: Shape = if (floating) RoundedCornerShape(percent = 50) else RectangleShape
    val lensShape: Shape = if (floating) RoundedCornerShape(percent = 50) else RoundedCornerShape(14.dp)

    val glassEnabled = glass != FlGlass.None
    // 没接 backdrop 的二级页也保留主页那种半透明胶囊观感；有 backdrop 的页面仍走真正的模糊玻璃。
    val glassFallback = glassEnabled && backdrop == null
    val barColor = FlSurfaceLevel.floatingOf(colors).colorOf(colors).copy(alpha = if (glassFallback) 0.72f else 1f)
    // FlClash 的 pill 玻璃底色（LiquidGlassStyle.pill）：亮色 0x93F4F4F4（白 57.6%），
    // 暗色 surfaceContainer 48%。只给长按镜片采样的那层背景用（那层平时 alpha=0 不可见），
    // 不能用 barColor：它是不透明实底，会把镜片变成一块实心白胶囊。
    val glassPillTint = if (dark) {
        colors.surfaceContainer.copy(alpha = 0.48f)
    } else {
        Color(0x93F4F4F4)
    }
    // Fixed-width sizing belongs to the floating capsule; a docked bar must span the screen.
    val resolvedContentWidth = contentWidth ?: if (floating) {
        when (items.size) {
            2 -> 220.dp
            3 -> 300.dp
            4 -> 340.dp
            else -> null
        }
    } else {
        null
    }

    val density = LocalDensity.current
    val systemBottom = WindowInsets.systemBars.asPaddingValues().calculateBottomPadding()
    val barBottomMargin = if (floating) maxOf(EdgeMargin, systemBottom) else 0.dp
    val insetInBar = if (floating) 0.dp else systemBottom
    val haptics = LocalHapticFeedback.current

    val scope = rememberCoroutineScope()
    val selectedIndex = items.indexOfFirst { it.selected }.coerceAtLeast(0)
    val lastIndex = items.lastIndex
    val lensIndex = remember { Animatable(selectedIndex.toFloat()) }
    val press = remember { Animatable(0f) }
    val lensScaleX = remember { Animatable(1f) }
    val lensScaleY = remember { Animatable(1f) }

    val currentItems by rememberUpdatedState(items)
    val currentSelected by rememberUpdatedState(selectedIndex)
    val currentOnSelect by rememberUpdatedState(onSelect)
    val currentOnReselect by rememberUpdatedState(onReselect)

    var pressedIndex by remember { mutableStateOf<Int?>(null) }
    // 照 FlClash 的 dock：镜片玻璃只在按下（lifted）期间存在，松手动画结束后撤掉。
    // 之前这层常驻（虽然 alpha=0），切页时每帧都要重新录一遍页面背景再模糊，所以卡。
    var lensLifted by remember { mutableStateOf(false) }

    val tintedIndex = pressedIndex ?: selectedIndex
    val labelStyle = TextStyle(
        fontWeight = FontWeight.Medium,
        fontSize = LabelSize,
        lineHeight = LabelLine,
    )
    val hasLensGlass = glassEnabled && floating && backdrop != null && lensSeeThrough
    val tabsBackdrop = if (hasLensGlass) rememberLayerBackdrop() else null
    val lensBackdrop = if (hasLensGlass && backdrop != null && tabsBackdrop != null) {
        rememberCombinedBackdrop(backdrop, tabsBackdrop)
    } else {
        backdrop
    }
    val currentOnGlassActiveChange by rememberUpdatedState(onGlassActiveChange)
    DisposableEffect(Unit) {
        onDispose {
            if (lensLifted) currentOnGlassActiveChange(false)
        }
    }
    LaunchedEffect(hasLensGlass) {
        if (!hasLensGlass && lensLifted) {
            lensLifted = false
            currentOnGlassActiveChange(false)
        }
    }

    LaunchedEffect(selectedIndex, lensIndex) {
        if (pressedIndex == null) lensIndex.animateTo(selectedIndex.toFloat(), IndexSpring)
    }

    Box(modifier = modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        Box(
            modifier = Modifier
                .then(if (resolvedContentWidth != null) Modifier.width(resolvedContentWidth) else Modifier.fillMaxWidth())
                .padding(
                    start = if (floating) EdgeMargin else 0.dp,
                    end = if (floating) EdgeMargin else 0.dp,
                    top = if (floating) ShadowRoom else 0.dp,
                    bottom = barBottomMargin,
                ),
        ) {
            val barLayerBlock: GraphicsLayerScope.() -> Unit = {
                val p = if (glassEnabled) press.value.coerceIn(0f, 1f) else 0f
                val growth = if (size.width > 0f) 16.dp.toPx() / size.width else 0f
                val scale = 1f + p * growth
                scaleX = scale
                scaleY = scale
            }

            // FlClash 的 dock 不用系统 elevation，而是两层很淡的模糊阴影叠出来：
            // 一层大模糊往下落 8dp，一层贴边小模糊落 1dp；亮色 8% / 4%，暗色 ×3。
            val shadowStrength = if (dark) 3f else 1f

            val barModifier = Modifier
                .fillMaxWidth()
                .height(BarHeight + insetInBar)
                .then(
                    if (floating) {
                        Modifier
                            .dropShadow(
                                shape = shape,
                                shadow = DropShadow(
                                    radius = 24.dp,
                                    color = Color.Black,
                                    offset = DpOffset(0.dp, 8.dp),
                                    alpha = 0.08f * shadowStrength,
                                ),
                            )
                            .dropShadow(
                                shape = shape,
                                shadow = DropShadow(
                                    radius = 3.dp,
                                    color = Color.Black,
                                    offset = DpOffset(0.dp, 1.dp),
                                    alpha = 0.04f * shadowStrength,
                                ),
                            )
                    } else {
                        Modifier
                    },
                )
                .graphicsLayer(barLayerBlock)
                .background(barColor, shape)
                .border(1.dp, colors.outlineVariant.copy(alpha = 0.45f), shape)

            Box(modifier = barModifier) {
                BoxWithConstraints(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(bottom = insetInBar)
                        .pointerInput(items.size, glassEnabled, hasLensGlass) {
                            val padPx = BarPadding.toPx()
                            var lastTapAt = 0L
                            awaitEachGesture {
                                val down = awaitFirstDown(requireUnconsumed = false)
                                val usable = (size.width - padPx * 2f).coerceAtLeast(1f)
                                val tabWidth = usable / currentItems.size.coerceAtLeast(1)
                                fun indexAt(x: Float): Int {
                                    val raw = ((x - padPx) / tabWidth).toInt()
                                    return raw.coerceIn(0, lastIndex)
                                }

                                val startIndex = indexAt(down.position.x)
                                pressedIndex = startIndex
                                scope.launch { lensIndex.animateTo(startIndex.toFloat(), IndexSpring) }
                                if (glassEnabled) {
                                    scope.launch { press.animateTo(1f, PressSpring) }
                                    scope.launch { lensScaleX.animateTo(PressedScale, ScaleXSpring) }
                                    scope.launch { lensScaleY.animateTo(PressedScale, ScaleYSpring) }
                                }
                                if (hasLensGlass) {
                                    lensLifted = true
                                    currentOnGlassActiveChange(true)
                                }

                                var dragging = false
                                var committed = true
                                var releasedAt = down.uptimeMillis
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
                                    if (!change.positionChanged()) continue

                                    if (!dragging && abs(change.position.x - down.position.x) > viewConfiguration.touchSlop) {
                                        dragging = true
                                    }
                                    if (dragging) {
                                        val position = (((change.position.x - padPx) / tabWidth) - 0.5f)
                                            .coerceIn(0f, lastIndex.toFloat())
                                        scope.launch { lensIndex.snapTo(position) }
                                        val next = position.roundToInt().coerceIn(0, lastIndex)
                                        if (next != pressedIndex) {
                                            pressedIndex = next
                                            haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                                        }
                                        change.consume()
                                    }
                                }

                                val finalIndex = (pressedIndex ?: startIndex).coerceIn(0, lastIndex)
                                pressedIndex = null
                                scope.launch {
                                    val target = if (committed) finalIndex else currentSelected
                                    lensIndex.animateTo(target.toFloat(), IndexSpring)
                                }
                                if (glassEnabled) {
                                    scope.launch {
                                        press.animateTo(0f, PressSpring)
                                        // 镜片落回且没有新的按下，才撤掉玻璃层（同 FlClash 的 lift）。
                                        if (hasLensGlass && pressedIndex == null) {
                                            lensLifted = false
                                            currentOnGlassActiveChange(false)
                                        }
                                    }
                                    scope.launch { lensScaleX.animateTo(1f, ScaleXSpring) }
                                    scope.launch { lensScaleY.animateTo(1f, ScaleYSpring) }
                                }

                                if (committed) {
                                    val item = currentItems.getOrNull(finalIndex) ?: return@awaitEachGesture
                                    if (finalIndex != currentSelected) {
                                        lastTapAt = 0L
                                        currentOnSelect(item.key)
                                    } else if (!dragging &&
                                        releasedAt - lastTapAt in 1..viewConfiguration.doubleTapTimeoutMillis
                                    ) {
                                        lastTapAt = 0L
                                        currentOnReselect(item.key)
                                    } else if (!dragging) {
                                        lastTapAt = releasedAt
                                    } else {
                                        lastTapAt = 0L
                                    }
                                }
                            }
                        },
                    contentAlignment = Alignment.CenterStart,
                ) {
                    val tabWidth = (maxWidth - BarPadding * 2) / items.size.toFloat()
                    val tabWidthPx = with(density) { tabWidth.toPx() }

                    Box(
                        modifier = Modifier
                            .padding(horizontal = BarPadding)
                            .offset { IntOffset((lensIndex.value * tabWidthPx).roundToInt(), 0) }
                            .size(tabWidth, SelectedHeight)
                            .graphicsLayer {
                                scaleX = if (glassEnabled) lensScaleX.value else 1f
                                scaleY = if (glassEnabled) lensScaleY.value else 1f
                                alpha = if (hasLensGlass) {
                                    1f - press.value.coerceIn(0f, 1f)
                                } else {
                                    1f
                                }
                            }
                            .drawBehind {
                                val radius = if (floating) {
                                    minOf(size.width, size.height) / 2f
                                } else {
                                    14.dp.toPx()
                                }
                                drawRoundRect(
                                    color = colors.primary.copy(alpha = 0.30f),
                                    cornerRadius = CornerRadius(radius),
                                )
                            },
                    )

                    Row(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(vertical = BarPadding)
                            .padding(horizontal = BarPadding),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        items.forEachIndexed { index, item ->
                            DockEntry(
                                item = item,
                                tinted = index == tintedIndex,
                                scale = { 1f },
                                labelStyle = labelStyle,
                                onActivate = {
                                    if (index == selectedIndex) currentOnReselect(item.key)
                                    else currentOnSelect(item.key)
                                },
                            )
                        }
                    }

                    if (hasLensGlass && lensLifted && backdrop != null && tabsBackdrop != null) {
                        Row(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(vertical = BarPadding)
                                .clearAndSetSemantics {}
                                .alpha(0f)
                                .layerBackdrop(tabsBackdrop)
                                .drawBackdrop(
                                    backdrop = backdrop,
                                    shape = { RoundedCornerShape(percent = 50) },
                                    effects = {
                                        vibrancy()
                                        blur(8.dp.toPx())
                                        if (glass == FlGlass.Extreme) {
                                            val p = press.value.coerceIn(0f, 1f)
                                            lens(24.dp.toPx() * p, 24.dp.toPx() * p)
                                        }
                                    },
                                    highlight = {
                                        Highlight.Default.copy(alpha = press.value.coerceIn(0f, 1f))
                                    },
                                    onDrawSurface = { drawRect(glassPillTint) },
                                )
                                .graphicsLayer { colorFilter = ColorFilter.tint(colors.primary) }
                                .padding(horizontal = BarPadding),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            items.forEach { item ->
                                DockEntry(
                                    item = item,
                                    tinted = true,
                                    scale = {
                                        if (glass == FlGlass.Extreme) {
                                            lerp(1f, 1.2f, press.value.coerceIn(0f, 1f))
                                        } else {
                                            1f
                                        }
                                    },
                                    labelStyle = labelStyle,
                                    onActivate = {},
                                )
                            }
                        }
                    }

                    if (hasLensGlass && lensLifted && lensBackdrop != null) {
                        // 长按镜片照 FlClash 的 LiquidGlassStyle.lens：
                        // tint 透明（没有白/黑底色）、无内阴影；折射标准档也有（极致档才加色散），
                        // 高光 1.1dp 白边（亮 0.6 / 暗 0.3），外投影 5dp 模糊、下移 8dp、亮 5.5% / 暗 ×3。
                        Box(
                            modifier = Modifier
                                .padding(horizontal = BarPadding)
                                .offset { IntOffset((lensIndex.value * tabWidthPx).roundToInt(), 0) }
                                .size(tabWidth, SelectedHeight)
                                .drawBackdrop(
                                    backdrop = lensBackdrop,
                                    shape = { lensShape },
                                    effects = {
                                        val p = press.value.coerceIn(0f, 1f)
                                        lens(
                                            8.dp.toPx() * p,
                                            6.dp.toPx() * p,
                                            chromaticAberration = glass == FlGlass.Extreme,
                                        )
                                    },
                                    highlight = {
                                        val p = press.value.coerceIn(0f, 1f)
                                        Highlight(
                                            width = 1.3.dp,
                                            blurRadius = 1.8.dp,
                                            alpha = (if (dark) 0.45f else 0.85f) * p,
                                        )
                                    },
                                    shadow = {
                                        val p = press.value.coerceIn(0f, 1f)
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
                                        scaleX = if (glassEnabled) lensScaleX.value else 1f
                                        scaleY = if (glassEnabled) lensScaleY.value else 1f
                                    },
                                )
                                // 边缘光晕 + FlClash 的 hairline：0.67dp、约 12.6% 黑，只在按下时出现。
                                .drawWithContent {
                                    drawContent()
                                    val p = press.value.coerceIn(0f, 1f)
                                    val radius = CornerRadius(minOf(size.width, size.height) / 2f)
                                    drawRoundRect(
                                        color = Color.White.copy(alpha = 0.24f * p),
                                        style = Stroke(width = 2.4.dp.toPx()),
                                        cornerRadius = radius,
                                    )
                                    drawRoundRect(
                                        color = Color.Black.copy(alpha = 0.126f * p),
                                        style = Stroke(width = 0.67.dp.toPx()),
                                        cornerRadius = radius,
                                    )
                                },
                        )
                    }

                }
            }
        }
    }
}

@Composable
private fun RowScope.DockEntry(
    item: BottomBarItem,
    tinted: Boolean,
    scale: () -> Float,
    labelStyle: TextStyle,
    onActivate: () -> Unit,
) {
    val color = if (tinted) {
        MaterialTheme.colorScheme.primary
    } else {
        MaterialTheme.colorScheme.onSurfaceVariant
    }
    Column(
        modifier = Modifier
            .weight(1f)
            .fillMaxHeight()
            .graphicsLayer {
                val s = scale()
                scaleX = s
                scaleY = s
            }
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
                size = IconSize,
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
        Spacer(modifier = Modifier.height(LabelGap))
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
