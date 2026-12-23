package io.github.samolego.canta.ui.component

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.backhandler.BackHandler
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.SubcomposeLayout
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.findRootCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.kyant.backdrop.backdrops.LayerBackdrop
import com.kyant.backdrop.drawBackdrop
import com.kyant.backdrop.effects.blur
import com.kyant.backdrop.effects.lens
import com.kyant.backdrop.effects.vibrancy
import com.kyant.backdrop.highlight.Highlight
import com.kyant.backdrop.shadow.InnerShadow
import com.kyant.backdrop.shadow.Shadow
import io.github.samolego.canta.ui.fl.FlGlass
import io.github.samolego.canta.ui.fl.isDark
import kotlin.math.roundToInt

/**
 * 全应用共用的液态玻璃下拉菜单（替换 Material3 的 DropdownMenu）。
 *
 * 为什么不是直接给 DropdownMenu 换底色：DropdownMenu 走的是 Popup，另开一个窗口，
 * 看不到、也采不到主窗口底下的页面层，最多只能做成半透明灰底。这里改成在主窗口内
 * 画一层全屏宿主（[GlassMenuHost]），菜单面板用 AndroidLiquidGlass 的 `drawBackdrop`
 * 对页面那一层做模糊 / 增艳 / 折射（标准档轻折射，极致档再加色散），再叠高光与内阴影。
 *
 * 调用方式与 Material3 的 `DropdownMenu` 一致；锚点仍取「调用处所在的父布局」，
 * 和原来的 Popup 对齐方式相同。没有宿主（预览、独立入口）或调用方在另一个窗口
 * （Dialog / ModalBottomSheet 里）时退回 Material3 的 DropdownMenu，避免菜单画到
 * 别的窗口后面去。
 */
@Composable
fun GlassDropdownMenu(
    expanded: Boolean,
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
    offset: DpOffset = DpOffset(0.dp, 0.dp),
    content: @Composable ColumnScope.() -> Unit,
) {
    val host = LocalGlassMenuHost.current
    if (host == null) {
        FallbackDropdownMenu(expanded, onDismissRequest, modifier, offset, content)
        return
    }

    val anchorBounds = remember { mutableStateOf(IntRect.Zero) }
    val anchorRoot = remember { mutableStateOf<LayoutCoordinates?>(null) }
    val hostRoot = host.rootCoordinates
    // 零尺寸的锚点：取调用处父布局在窗口里的位置，和 Material3 Popup 的锚点一致。
    // 注意不能用 boundsInWindow()：零尺寸的父布局（例如 PostImage 用 offset 摆的锚点）
    // 会直接返回 Rect.Zero，菜单就跑回左上角；Popup 本身用的是 positionInWindow + size。
    Box(
        modifier = Modifier.onGloballyPositioned { coordinates ->
            val root = coordinates.findRootCoordinates()
            if (anchorRoot.value !== root) anchorRoot.value = root
            val other = hostRoot != null && root !== hostRoot
            if (!other) {
                val parent = coordinates.parentLayoutCoordinates ?: coordinates
                val pos = parent.positionInWindow()
                val size = parent.size
                val x = pos.x.roundToInt()
                val y = pos.y.roundToInt()
                val bounds = IntRect(x, y, x + size.width, y + size.height)
                if (anchorBounds.value != bounds) anchorBounds.value = bounds
            }
        },
    )
    val otherWindow = hostRoot != null && anchorRoot.value != null && anchorRoot.value !== hostRoot
    val dismissState = rememberUpdatedState(onDismissRequest)
    val contentState = rememberUpdatedState(content)
    val modifierState = rememberUpdatedState(modifier)
    val offsetState = rememberUpdatedState(offset)
    val request = remember {
        GlassMenuRequest(anchorBounds, dismissState, contentState, modifierState, offsetState)
    }
    DisposableEffect(host, expanded, otherWindow) {
        if (expanded && !otherWindow) host.request = request
        onDispose {
            if (host.request === request) host.request = null
        }
    }
    if (otherWindow) {
        // 在 Dialog / ModalBottomSheet 自己的窗口里：主窗口的玻璃宿主会被盖住，退回原菜单。
        FallbackDropdownMenu(expanded, onDismissRequest, modifier, offset, content)
    }
}

/**
 * 玻璃菜单宿主：放在主窗口根布局的最上层，只负责定位、收起与画玻璃。
 * 宿主始终存在（用来记主窗口的 root coordinates），没有菜单时不画任何东西、不拦触摸。
 */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun GlassMenuHost(
    host: GlassMenuHostState,
    backdrop: LayerBackdrop?,
    glass: FlGlass,
    modifier: Modifier = Modifier,
) {
    val density = LocalDensity.current
    val layoutDirection = LocalLayoutDirection.current
    val shape: Shape = remember { RoundedCornerShape(24.dp) }
    var hostPosition by remember { mutableStateOf(IntOffset.Zero) }

    Box(
        modifier = modifier
            .fillMaxSize()
            .onGloballyPositioned { coordinates ->
                host.rootCoordinates = coordinates.findRootCoordinates()
                val position = coordinates.positionInWindow()
                val rounded = IntOffset(position.x.roundToInt(), position.y.roundToInt())
                if (hostPosition != rounded) hostPosition = rounded
            },
    ) {
        val request = host.request ?: return@Box

        BackHandler(enabled = true) { request.onDismissRequest.value() }

        // 点菜单外面收起；这一层盖住整屏，底下的页面收不到这一下。
        Box(
            modifier = Modifier
                .matchParentSize()
                .pointerInput(request) {
                    detectTapGestures { request.onDismissRequest.value() }
                },
        )

        SubcomposeLayout(modifier = Modifier.fillMaxSize()) { constraints ->
            val windowSize = IntSize(constraints.maxWidth, constraints.maxHeight)
            val marginH = with(density) { 8.dp.roundToPx() }
            val marginV = with(density) { 48.dp.roundToPx() }
            val maxW = (windowSize.width - marginH * 2).coerceAtLeast(0)
            val maxH = (windowSize.height - marginV * 2).coerceAtLeast(0)
            val anchor = request.anchor.value.translate(-hostPosition.x, -hostPosition.y)
            val placeable = subcompose(request) {
                GlassMenuPanel(request = request, backdrop = backdrop, glass = glass, shape = shape)
            }.map { it.measure(Constraints(maxWidth = maxW, maxHeight = maxH)) }.firstOrNull()
            val menuSize = placeable?.let { IntSize(it.width, it.height) } ?: IntSize.Zero
            val position = calculateGlassMenuPosition(
                anchor = anchor,
                windowSize = windowSize,
                menuSize = menuSize,
                layoutDirection = layoutDirection,
                offset = request.offset.value,
                density = density,
                horizontalMargin = marginH,
                verticalMargin = marginV,
            )
            layout(windowSize.width, windowSize.height) {
                placeable?.place(position.x, position.y)
            }
        }
    }
}

@Composable
private fun GlassMenuPanel(
    request: GlassMenuRequest,
    backdrop: LayerBackdrop?,
    glass: FlGlass,
    shape: Shape,
) {
    val colors = MaterialTheme.colorScheme
    val dark = colors.isDark
    val scrollState = rememberScrollState()
    val focusRequester = remember { FocusRequester() }
    val appear = remember(request) { Animatable(0f) }
    LaunchedEffect(request) {
        appear.animateTo(1f, spring(dampingRatio = 0.85f, stiffness = 900f))
    }
    LaunchedEffect(request) {
        withFrameNanos { }
        runCatching { focusRequester.requestFocus() }
    }

    // 菜单始终走透明玻璃：主题页「液态玻璃」的「关闭」只管底栏，不让菜单退成实色。
    val effectiveGlass = if (glass == FlGlass.None) FlGlass.Standard else glass
    val glassOn = backdrop != null
    // 底色 90% 不透明（只留一点透光）：太透会看不清字，这是用户定的档。
    val tint = if (dark) {
        Color(0xFF121212).copy(alpha = 0.90f)
    } else {
        Color(0xFFFAFAFA).copy(alpha = 0.90f)
    }
    val fallbackColor = colors.surfaceContainer
    val sheen = if (dark) 0.06f else 0.10f

    val panelModifier = Modifier
        .then(request.modifier.value)
        // 面板占据命中区，别让下面的遮罩把空白处当成「点外面」。这里只接收事件、
        // 不 consume：父节点在 Main 阶段 consume 会让子节点 clickable 在 Final 阶段
        // 判定为被取消，导致菜单项和分类 chip 点不动（尤其是有轻微滑动时）。
        .pointerInput(Unit) {
            awaitPointerEventScope {
                while (true) {
                    awaitPointerEvent()
                }
            }
        }
        .focusRequester(focusRequester)
        .focusable()
        .graphicsLayer {
            scaleX = 0.92f + 0.08f * appear.value
            scaleY = 0.92f + 0.08f * appear.value
            alpha = appear.value
        }
        .then(
            if (glassOn && backdrop != null) {
                Modifier.drawBackdrop(
                    backdrop = backdrop,
                    shape = { shape },
                    effects = {
                        vibrancy()
                        blur(8.dp.toPx())
                        if (effectiveGlass == FlGlass.Extreme) {
                            lens(
                                24.dp.toPx(),
                                44.dp.toPx(),
                                depthEffect = true,
                                chromaticAberration = true,
                            )
                        } else {
                            lens(16.dp.toPx(), 28.dp.toPx(), depthEffect = true)
                        }
                    },
                    highlight = { Highlight.Default },
                    shadow = {
                        Shadow(
                            radius = 28.dp,
                            color = Color.Black.copy(alpha = if (dark) 0.45f else 0.24f),
                        )
                    },
                    innerShadow = {
                        InnerShadow(radius = 10.dp, alpha = if (dark) 0.35f else 0.25f)
                    },
                    onDrawSurface = {
                        drawRect(tint)
                        drawRect(
                            brush = Brush.verticalGradient(
                                colors = listOf(Color.White.copy(alpha = sheen), Color.Transparent),
                                startY = 0f,
                                endY = size.height * 0.5f,
                            ),
                        )
                    },
                )
            } else {
                Modifier
                    .shadow(elevation = 12.dp, shape = shape, clip = false)
                    .clip(shape)
                    .background(fallbackColor, shape)
                    .border(1.dp, colors.outlineVariant.copy(alpha = 0.5f), shape)
            },
        )
        .padding(vertical = 8.dp)
        .width(IntrinsicSize.Max)
        .verticalScroll(scrollState)

    Column(modifier = panelModifier) {
        CompositionLocalProvider(LocalContentColor provides colors.onSurface) {
            request.content.value(this)
        }
    }
}

/** 没有玻璃宿主时的退路：和 Material3 原来一样的 Popup 菜单，外观不变。 */
@Composable
private fun FallbackDropdownMenu(
    expanded: Boolean,
    onDismissRequest: () -> Unit,
    modifier: Modifier,
    offset: DpOffset,
    content: @Composable ColumnScope.() -> Unit,
) {
    DropdownMenu(
        expanded = expanded,
        onDismissRequest = onDismissRequest,
        modifier = modifier,
        offset = offset,
        content = content,
    )
}

/**
 * 菜单落点：先贴锚点起点、再贴锚点终点、最后贴窗口边；纵向先放锚点下方、再上方、最后贴边。
 * 边距照 Material3：左右 8dp，上下 48dp。
 */
private fun calculateGlassMenuPosition(
    anchor: IntRect,
    windowSize: IntSize,
    menuSize: IntSize,
    layoutDirection: LayoutDirection,
    offset: DpOffset,
    density: Density,
    horizontalMargin: Int,
    verticalMargin: Int,
): IntOffset {
    val offsetX = with(density) { offset.x.roundToPx() } *
        if (layoutDirection == LayoutDirection.Ltr) 1 else -1
    val offsetY = with(density) { offset.y.roundToPx() }
    val maxX = windowSize.width - horizontalMargin - menuSize.width
    val maxY = windowSize.height - verticalMargin - menuSize.height

    fun fit(candidates: List<Int>, margin: Int, max: Int): Int {
        if (max < margin) return margin
        return candidates.firstOrNull { it in margin..max }
            ?: candidates.last().coerceIn(margin, max)
    }

    val xCandidates = listOf(
        anchor.left + offsetX,
        anchor.right - menuSize.width + offsetX,
        (if (anchor.center.x < windowSize.width / 2) horizontalMargin else maxX) + offsetX,
    )
    val yCandidates = listOf(
        anchor.bottom + offsetY,
        anchor.top - menuSize.height + offsetY,
        (if (anchor.center.y < windowSize.height / 2) verticalMargin else maxY) + offsetY,
    )
    return IntOffset(
        fit(xCandidates, horizontalMargin, maxX),
        fit(yCandidates, verticalMargin, maxY),
    )
}

private typealias MenuContent = @Composable ColumnScope.() -> Unit

@Stable
class GlassMenuHostState {
    internal var request by mutableStateOf<GlassMenuRequest?>(null)

    /** 菜单开着没有：CantaApp 的预测性返回要在菜单开着时让路给菜单的 BackHandler。 */
    val isOpen: Boolean get() = request != null

    /** 主窗口的 root coordinates；调用方在别的窗口里时靠它分辨出来。 */
    internal var rootCoordinates by mutableStateOf<LayoutCoordinates?>(null)
}

internal class GlassMenuRequest(
    val anchor: State<IntRect>,
    val onDismissRequest: State<() -> Unit>,
    val content: State<MenuContent>,
    val modifier: State<Modifier>,
    val offset: State<DpOffset>,
)

val LocalGlassMenuHost = staticCompositionLocalOf<GlassMenuHostState?> { null }
