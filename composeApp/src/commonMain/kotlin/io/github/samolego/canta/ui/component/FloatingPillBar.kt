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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.GraphicsLayerScope
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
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
import com.kyant.backdrop.shadow.InnerShadow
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
    modifier: Modifier = Modifier,
) {
    if (items.isEmpty()) return

    val colors = MaterialTheme.colorScheme
    val dark = colors.isDark
    val floating = style == FlNavBarStyle.Floating
    val shape: Shape = if (floating) RoundedCornerShape(percent = 50) else RectangleShape
    val lensShape: Shape = if (floating) RoundedCornerShape(percent = 50) else RoundedCornerShape(14.dp)

    val glassEnabled = glass != FlGlass.None
    val hasBarGlass = glassEnabled && floating && backdrop != null
    val hasLensGlass = hasBarGlass && lensSeeThrough
    val neutral = if (dark) Color(0xFF121212) else Color(0xFFFAFAFA)
    val barColor = when {
        !glassEnabled -> FlSurfaceLevel.floatingOf(colors).colorOf(colors).let { color ->
            if (barAlpha != null) color.copy(alpha = barAlpha) else color
        }
        !floating -> neutral.copy(alpha = barAlpha ?: 0.94f)
        hasBarGlass -> neutral.copy(alpha = (barAlpha ?: 0.40f).coerceAtMost(GlassTintCeiling))
        else -> neutral.copy(alpha = barAlpha ?: 0.86f)
    }
    val accent = colors.primary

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

    val lensPosition = lensIndex.value
    val pressProgress = if (glassEnabled) press.value.coerceIn(0f, 1f) else 0f
    val scaleXValue = if (glassEnabled) lensScaleX.value else 1f
    val scaleYValue = if (glassEnabled) lensScaleY.value else 1f
    val tintedIndex = pressedIndex ?: selectedIndex
    val labelStyle = TextStyle(
        fontWeight = FontWeight.Medium,
        fontSize = LabelSize,
        lineHeight = LabelLine,
    )

    // The hidden row is recorded independently, just like LiquidBottomTabs' tabsBackdrop.
    val tabsBackdrop = if (hasLensGlass) rememberLayerBackdrop() else null
    val lensBackdrop = if (hasLensGlass && backdrop != null && tabsBackdrop != null) {
        rememberCombinedBackdrop(backdrop, tabsBackdrop)
    } else {
        backdrop
    }

    LaunchedEffect(selectedIndex, lensIndex) {
        if (pressedIndex == null) lensIndex.animateTo(selectedIndex.toFloat(), IndexSpring)
    }

    Box(modifier = modifier.fillMaxWidth()) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(
                    start = if (floating) EdgeMargin else 0.dp,
                    end = if (floating) EdgeMargin else 0.dp,
                    top = if (floating) ShadowRoom else 0.dp,
                    bottom = barBottomMargin,
                ),
        ) {
            val barLayerBlock: GraphicsLayerScope.() -> Unit = {
                val growth = if (size.width > 0f) 16.dp.toPx() / size.width else 0f
                val scale = 1f + pressProgress * growth
                scaleX = scale
                scaleY = scale
            }

            val barModifier = Modifier
                .fillMaxWidth()
                .height(BarHeight + insetInBar)
                .then(
                    if (hasBarGlass && backdrop != null) {
                        Modifier.drawBackdrop(
                            backdrop = backdrop,
                            shape = { shape },
                            effects = {
                                vibrancy()
                                blur(8.dp.toPx())
                                lens(24.dp.toPx(), 24.dp.toPx())
                            },
                            layerBlock = barLayerBlock,
                            onDrawSurface = { drawRect(barColor) },
                        )
                    } else {
                        Modifier
                            .shadow(
                                elevation = if (floating && glassEnabled) 10.dp else 0.dp,
                                shape = shape,
                                clip = false,
                            )
                            .graphicsLayer(barLayerBlock)
                            .clip(shape)
                            .background(barColor, shape)
                            .then(
                                if (glassEnabled) {
                                    Modifier.border(1.dp, Color.White.copy(alpha = if (dark) 0.10f else 0.55f), shape)
                                } else {
                                    Modifier
                                },
                            )
                    },
                )

            Box(modifier = barModifier) {
                BoxWithConstraints(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(bottom = insetInBar)
                        .pointerInput(items.size, glassEnabled) {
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
                                    scope.launch { press.animateTo(0f, PressSpring) }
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

                    // Resting platter / pressed solid fallback.
                    Box(
                        modifier = Modifier
                            .padding(horizontal = BarPadding)
                            .offset { IntOffset((lensPosition * tabWidthPx).roundToInt(), 0) }
                            .size(tabWidth, SelectedHeight)
                            .graphicsLayer {
                                scaleX = scaleXValue
                                scaleY = scaleYValue
                                if (graphicsEnabled(glass)) {
                                    alpha = if (hasLensGlass) 1f - pressProgress else 1f
                                }
                            }
                            .drawBehind {
                                if (!glassEnabled || !lensSeeThrough) {
                                    drawRoundRect(
                                        color = colors.secondaryContainer,
                                        cornerRadius = CornerRadius(minOf(size.width, size.height) / 3f),
                                    )
                                    return@drawBehind
                                }
                                val radius = if (floating) {
                                    minOf(size.width, size.height) / 2f
                                } else {
                                    14.dp.toPx()
                                }
                                val corner = CornerRadius(radius)
                                drawRoundRect(
                                    color = Color.Black.copy(alpha = if (dark) 0.22f else 0.10f),
                                    topLeft = Offset(0f, 2.dp.toPx()),
                                    size = size,
                                    cornerRadius = corner,
                                )
                                drawRoundRect(
                                    color = if (dark) Color(0xFF141922).copy(alpha = 0.78f)
                                    else Color(0xFFF4F6FC).copy(alpha = 0.92f),
                                    cornerRadius = corner,
                                )
                                drawRoundRect(
                                    brush = Brush.verticalGradient(
                                        0f to Color.White.copy(alpha = if (dark) 0.16f else 0.95f),
                                        1f to Color.Transparent,
                                    ),
                                    size = Size(size.width, size.height * 0.40f),
                                    cornerRadius = corner,
                                )
                                drawRoundRect(
                                    color = if (dark) Color.White.copy(alpha = 0.28f)
                                    else Color(0xFF9AA0AE).copy(alpha = 0.85f),
                                    cornerRadius = corner,
                                    style = Stroke(width = 1.dp.toPx()),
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
                                scale = 1f,
                                labelStyle = labelStyle,
                                onActivate = {
                                    if (index == selectedIndex) currentOnReselect(item.key)
                                    else currentOnSelect(item.key)
                                },
                            )
                        }
                    }

                    if (hasLensGlass && backdrop != null && tabsBackdrop != null) {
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
                                        lens(
                                            24.dp.toPx() * pressProgress,
                                            24.dp.toPx() * pressProgress,
                                        )
                                    },
                                    highlight = { Highlight.Default.copy(alpha = pressProgress) },
                                    onDrawSurface = { drawRect(barColor) },
                                )
                                .graphicsLayer { colorFilter = ColorFilter.tint(accent) }
                                .padding(horizontal = BarPadding),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            items.forEach { item ->
                                DockEntry(
                                    item = item,
                                    tinted = true,
                                    scale = if (glass == FlGlass.Extreme) {
                                        lerp(1f, 1.2f, pressProgress)
                                    } else {
                                        1f
                                    },
                                    labelStyle = labelStyle,
                                    onActivate = {},
                                )
                            }
                        }
                    }

                    if (hasLensGlass && lensBackdrop != null && pressProgress > 0.001f) {
                        Box(
                            modifier = Modifier
                                .padding(horizontal = BarPadding)
                                .offset { IntOffset((lensPosition * tabWidthPx).roundToInt(), 0) }
                                .size(tabWidth, SelectedHeight)
                                .drawBackdrop(
                                    backdrop = lensBackdrop,
                                    shape = { lensShape },
                                    effects = {
                                        lens(
                                            10.dp.toPx() * pressProgress,
                                            14.dp.toPx() * pressProgress,
                                            chromaticAberration = true,
                                        )
                                    },
                                    highlight = { Highlight.Default.copy(alpha = pressProgress) },
                                    shadow = { Shadow(alpha = pressProgress) },
                                    innerShadow = {
                                        InnerShadow(
                                            radius = 8.dp * pressProgress,
                                            alpha = pressProgress,
                                        )
                                    },
                                    layerBlock = {
                                        scaleX = scaleXValue
                                        scaleY = scaleYValue
                                    },
                                    onDrawSurface = {
                                        val restingTint = if (dark) {
                                            Color.White.copy(alpha = 0.10f)
                                        } else {
                                            Color.Black.copy(alpha = 0.10f)
                                        }
                                        drawRect(restingTint, alpha = 1f - pressProgress)
                                        drawRect(Color.Black.copy(alpha = 0.03f * pressProgress))
                                    },
                                ),
                        )
                    }
                }
            }
        }
    }
}

private fun graphicsEnabled(glass: FlGlass): Boolean = glass != FlGlass.None

@Composable
private fun RowScope.DockEntry(
    item: BottomBarItem,
    tinted: Boolean,
    scale: Float,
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
                scaleX = scale
                scaleY = scale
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
