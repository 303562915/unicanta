package io.github.samolego.canta.ui.component

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import kotlinx.coroutines.channels.Channel
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import kotlinx.coroutines.flow.collect
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import org.jetbrains.compose.resources.stringResource
import io.github.samolego.canta.generated.resources.Res
import io.github.samolego.canta.generated.resources.tab_home
import io.github.samolego.canta.generated.resources.tab_messages
import io.github.samolego.canta.generated.resources.tab_mine
import io.github.samolego.canta.generated.resources.tab_posts
import io.github.samolego.canta.generated.resources.tab_rules
import io.github.samolego.canta.generated.resources.tab_tweaks
import io.github.samolego.canta.ui.fl.FlGlyph
import io.github.samolego.canta.ui.fl.FlGlyphIcon
import io.github.samolego.canta.ui.fl.FlGlyphs
import io.github.samolego.canta.ui.fl.FlSurfaceLevel
import io.github.samolego.canta.ui.fl.FlText
import io.github.samolego.canta.ui.fl.colorOf
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * 卡片式页面（关于、设置）共用的几何：左右留白与卡片圆角。
 *
 * 原来这两页各写一份 [CardInset]/[CardCorner]，设置页从关于页借布局，所以挪到这里一份。
 */
internal val AppCardInset = 13.dp
internal val AppCardCorner = 12.dp

/**
 * 卡片自己的上下呼吸：紧贴卡片边缘的那一点留白，不算「行距」。
 *
 * 它的存在只为触感（手指点到卡片边缘时不至于贴死），**不是**卡片之间的间距——
 * 行与行之间隔多远由页面统一给，见 [AppCardRowGap]。
 */
internal val AppCardRowInset = 4.dp

/**
 * 卡片列的行距：一页里每两张卡片之间该隔多远，只有这一个数字。
 *
 * 原来两页各写各的：有的地方 `Spacer(10.dp)`、有的地方什么都没有（只靠卡片自带的 4dp），
 * 于是同一页里上半截松、下半截挤——「设置」「关于」两张挨在一起只有 8dp，而「我的方案」
 * 「收藏」之间是 18dp。现在页面的 `Column` 一律
 * `verticalArrangement = Arrangement.spacedBy(AppCardRowGap)`，卡片自己不再额外加 `Spacer`。
 */
internal val AppCardRowGap = 6.dp

/**
 * 一张卡片里的一个开关：[title] 一行，[subtitle] 可选一行小字。
 *
 * 整行都是可点的目标，右侧是 [SettingsSwitch]。
 */
@Composable
fun AppToggleCard(
    glyph: FlGlyph,
    title: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    subtitle: String = "",
) {
    val scheme = MaterialTheme.colorScheme
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = AppCardInset, vertical = AppCardRowInset)
            .clip(RoundedCornerShape(AppCardCorner))
            .background(FlSurfaceLevel.Card.colorOf(scheme))
            .clickable { onCheckedChange(!checked) }
            .padding(horizontal = 14.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        FlGlyphIcon(glyph = glyph, size = 19.dp, tint = scheme.primary, fill = 0.2f)
        Spacer(Modifier.width(11.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = FlText.subheadline,
                color = scheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (subtitle.isNotEmpty()) {
                Text(
                    text = subtitle,
                    style = FlText.caption2,
                    color = scheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        Spacer(Modifier.width(8.dp))
        SettingsSwitch(checked)
    }
}

/**
 * 一张通向别处的卡片：页面、对话框或站外地址。[subtitle] 是地址或当前取值，
 * [showDot] 在标题旁点一个小红点，表示那页有新东西。
 *
 * [trailing] 是箭头左边那格取值（「3 个」「已开启」这类）。它和 [subtitle] 的分工：
 * 副标题说**那页是干什么的**（一句固定的话），这一格说**现在是多少**（会变的数）。
 * 把会变的数塞进副标题，读的人每次都要重新扫一遍整句才找得到。
 */
@Composable
fun AppLinkCard(
    glyph: FlGlyph,
    title: String,
    subtitle: String = "",
    onClick: () -> Unit,
    showDot: Boolean = false,
    trailing: String = "",
    modifier: Modifier = Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = AppCardInset, vertical = AppCardRowInset)
            .clip(RoundedCornerShape(AppCardCorner))
            .background(FlSurfaceLevel.Card.colorOf(scheme))
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        FlGlyphIcon(glyph = glyph, size = 19.dp, tint = scheme.primary, fill = 0.2f)
        Spacer(Modifier.width(11.dp))
        Column(modifier = Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = title,
                    style = FlText.subheadline,
                    color = scheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (showDot) {
                    Spacer(Modifier.width(6.dp))
                    UnreadDot()
                }
            }
            if (subtitle.isNotEmpty()) {
                Text(
                    text = subtitle,
                    style = FlText.caption2,
                    color = scheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (trailing.isNotEmpty()) {
            Spacer(Modifier.width(8.dp))
            Text(
                text = trailing,
                style = FlText.caption1,
                color = scheme.onSurfaceVariant,
                maxLines = 1,
            )
        }
        SettingsChevron()
    }
}

/**
 * 一张卡片里的多行入口：把本页那些"跳去别处"的行并进同一张卡，行与行之间用发丝线隔开——
 * 少了每张卡各一圈的圆角与 10dp 行距，同样几行能少滚小半屏。
 *
 * 几何与 [AppLinkCard] 一致（左右 [AppCardInset]、圆角 [AppCardCorner]、上下 [AppCardRowInset]），
 * 所以它和单行卡片在同一页里并排时不会像换了一套控件。
 */
@Composable
fun AppLinkGroup(
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = AppCardInset, vertical = AppCardRowInset)
            .clip(RoundedCornerShape(AppCardCorner))
            .background(FlSurfaceLevel.Card.colorOf(MaterialTheme.colorScheme)),
        content = content,
    )
}

/**
 * [AppLinkGroup] 里的一行：图标 + 标题（可带红点）+ 可选尾文字 + 箭头，下沿一条发丝线。
 *
 * 行内留白与 [AppLinkCard] 同高（`14.dp` 横向、`12.dp` 纵向），所以单行卡片并成一组后，
 * 每一行的触感没变，只是中间的空隙从"卡片间距"换成了"一条线"。
 */
@Composable
fun AppLinkGroupRow(
    glyph: FlGlyph,
    title: String,
    onClick: () -> Unit,
    showDot: Boolean = false,
    trailing: String = "",
    divider: Boolean = true,
) {
    val scheme = MaterialTheme.colorScheme
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(onClick = onClick)
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            FlGlyphIcon(glyph = glyph, size = 19.dp, tint = scheme.primary, fill = 0.2f)
            Spacer(Modifier.width(11.dp))
            Row(
                modifier = Modifier.weight(1f),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = title,
                    style = FlText.subheadline,
                    color = scheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (showDot) {
                    Spacer(Modifier.width(6.dp))
                    UnreadDot()
                }
            }
            if (trailing.isNotEmpty()) {
                Spacer(Modifier.width(8.dp))
                Text(
                    text = trailing,
                    style = FlText.caption1,
                    color = scheme.onSurfaceVariant,
                    maxLines = 1,
                )
            }
            SettingsChevron()
        }
        if (divider) {
            HorizontalDivider(
                modifier = Modifier.padding(horizontal = 14.dp),
                thickness = 0.6.dp,
                color = scheme.outlineVariant.copy(alpha = 0.45f),
            )
        }
    }
}

/** 两列一行的间距，比整行卡片之间的 10dp 略窄，看起来像同一条带子上的两块。 */
private val PairGap = 8.dp

/**
 * 把两张**文字短**的卡片摆在同一行，各占一半。设置页里「机型图片」「点开详情」这类只写一行标题的
 * 卡片，一张占一行太费高度——一屏滚两下才看得完，而真正需要读的是大段说明，那些仍然独占一行。
 *
 * 几何与 [AppLinkCard] / [AppToggleCard] 对齐：左右仍然是 [AppCardInset]，卡片圆角与底色不变，
 * 所以跳着看过去并不觉得换了一套控件。**只有标题**：两半都窄，副标题写不下就挤成省略号了。
 */
@Composable
fun AppCardPair(content: @Composable RowScope.() -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = AppCardInset, vertical = AppCardRowInset),
        horizontalArrangement = Arrangement.spacedBy(PairGap),
    ) {
        content()
    }
}

/**
 * [AppCardPair] 里的一半：标题一行，右边一条通往别处的箭头。
 *
 * 和 [AppLinkCard] 的区别只有几何——没有自己的左右留白（外面由 [AppCardPair] 给），也没有副标题。
 * 写成 [RowScope] 扩展是因为它要用 `weight(1f)` 跟另一半平分宽度，而 weight 只在 Row 里成立。
 */
@Composable
fun RowScope.AppLinkTile(
    glyph: FlGlyph,
    title: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    /** 一行小字（当前取值之类）；写不下会省略，所以只放短的。 */
    subtitle: String = "",
    /** 标题旁的一枚小色点：设置页「主题」那一格用来把当前强调色画出来。 */
    swatch: Color? = null,
) {
    val scheme = MaterialTheme.colorScheme
    Row(
        modifier = modifier
            .weight(1f)
            .clip(RoundedCornerShape(AppCardCorner))
            .background(FlSurfaceLevel.Card.colorOf(scheme))
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        FlGlyphIcon(glyph = glyph, size = 19.dp, tint = scheme.primary, fill = 0.2f)
        Spacer(Modifier.width(9.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = FlText.subheadline,
                color = scheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (subtitle.isNotEmpty()) {
                Text(
                    text = subtitle,
                    style = FlText.caption2,
                    color = scheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (swatch != null) {
            Spacer(Modifier.width(8.dp))
            Box(
                modifier = Modifier
                    .size(12.dp)
                    .clip(CircleShape)
                    .background(swatch),
            )
        }
        SettingsChevron()
    }
}

/**
 * [AppCardPair] 里的一半：标题，右边一个开关。同样是 [RowScope] 扩展，理由同上。
 *
 * [glyph] 可以给 null：两格并排时空出的那 28dp 正好够标题多放两个字，标题长的格子就把它让出来。
 * [subtitle] 是标题下面一行小字（写不下会省略），只放"这两个开关有什么区别"这类必须说清的一句。
 */
@Composable
fun RowScope.AppToggleTile(
    glyph: FlGlyph? = null,
    title: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    subtitle: String = "",
) {
    val scheme = MaterialTheme.colorScheme
    Row(
        modifier = modifier
            .weight(1f)
            .clip(RoundedCornerShape(AppCardCorner))
            .background(FlSurfaceLevel.Card.colorOf(scheme))
            .clickable { onCheckedChange(!checked) }
            .padding(horizontal = 12.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (glyph != null) {
            FlGlyphIcon(glyph = glyph, size = 19.dp, tint = scheme.primary, fill = 0.2f)
            Spacer(Modifier.width(9.dp))
        }
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.Center,
        ) {
            Text(
                text = title,
                style = FlText.subheadline,
                color = scheme.onSurface,
                // 半宽只有 90dp 上下：六字标题（「需要身份认证」）一行放不下，折两行比省略号好读。
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            if (subtitle.isNotEmpty()) {
                Text(
                    text = subtitle,
                    style = FlText.caption2,
                    color = scheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        Spacer(Modifier.width(6.dp))
        SettingsSwitch(checked)
    }
}

/** 底栏的一个槽位：[glyph]、[label]、是否点亮，以及点亮与否能不能点。 */
private data class BarSlot(
    val id: String,
    val glyph: FlGlyph,
    val label: String,
    val lit: Boolean,
    val onToggle: (() -> Unit)?,
)

/** Stable slot keys shared by the settings preview and the actual navigation bar. */
object AppBarSlotOrder {
    val defaults = listOf("home", "plans", "tweaks", "posts", "messages", "settings")

    fun merge(saved: String): List<String> {
        val available = defaults.toSet()
        val stored = saved.split('|').filter { it in available }.distinct()
        return stored + defaults.filterNot { it in stored }
    }

    fun litFirst(saved: String, litSlots: Set<String>): List<String> =
        merge(saved).sortedBy { it !in litSlots }
}

/**
 * 底栏槽位：上面一行是**预览**（底栏最终长什么样，按真实顺序排），下面一行是两个可选开关。
 *
 * 预览按真实底栏顺序：首页、方案（原「安全」）、[工具]、[帖子]、消息、我的——可选的
 * 两格只有在点亮后才"跑到"预览行里，一眼看出点亮后底栏多哪几格、在什么位置。
 *
 * 「应用推荐」与「机场」**不在这张卡里**：它们已经从底栏挪走，入口在「我的」页那张内容卡里
 * （见 `MineScreen` 的 `onOpenRecommendations` / `onOpenAirports`）。
 */
@Composable
fun AppBarSlotsCard(
    showTweaks: Boolean,
    showPosts: Boolean,
    onToggleTweaks: (Boolean) -> Unit,
    onTogglePosts: (Boolean) -> Unit,
    savedOrder: String = "",
    onOrderChange: (String) -> Unit = {},
) {
    val scheme = MaterialTheme.colorScheme
    val density = LocalDensity.current.density
    val preview = listOf(
        BarSlot("home", FlGlyphs.dashboard, stringResource(Res.string.tab_home), lit = true, onToggle = null),
        BarSlot("plans", FlGlyphs.rules, stringResource(Res.string.tab_rules), lit = true, onToggle = null),

        BarSlot(
            "tweaks",
            FlGlyphs.tools,
            stringResource(Res.string.tab_tweaks),
            lit = showTweaks,
            onToggle = { onToggleTweaks(!showTweaks) },
        ),
        BarSlot(
            "posts",
            FlGlyphs.resources,
            stringResource(Res.string.tab_posts),
            lit = showPosts,
            onToggle = { onTogglePosts(!showPosts) },
        ),
        BarSlot("messages", FlGlyphs.requests, stringResource(Res.string.tab_messages), lit = true, onToggle = null),
        BarSlot("settings", FlGlyphs.settings, stringResource(Res.string.tab_mine), lit = true, onToggle = null),
    )
    val order = remember {
        mutableStateListOf(*AppBarSlotOrder.merge(savedOrder).toTypedArray())
    }
    val slotsById = remember(preview) { preview.associateBy { it.id } }
    val currentOrderChange by rememberUpdatedState(onOrderChange)
    val motionState = remember { BarSlotMotionState() }
    val motionWake = remember { Channel<Unit>(Channel.CONFLATED) }
    val world = remember { DockPhysicsWorld() }
    var motionActive by remember { mutableStateOf(false) }
    var tiltProgress by remember { mutableFloatStateOf(0f) }
    var poses by remember { mutableStateOf<Map<String, DockBallPose>>(emptyMap()) }
    val rowWidthPx = remember { mutableFloatStateOf(0f) }
    var draggingLabel by remember { mutableStateOf<String?>(null) }
    val currentDragActive = rememberUpdatedState(draggingLabel != null)
    LaunchedEffect(savedOrder, showTweaks, showPosts, preview.map { it.id }) {
        val litIds = preview.filter { it.lit }.mapTo(mutableSetOf()) { it.id }
        val litFirst = AppBarSlotOrder.litFirst(savedOrder, litIds)
        if (order != litFirst) {
            order.clear()
            order.addAll(litFirst)
            currentOrderChange(litFirst.joinToString("|"))
            motionWake.trySend(Unit)
        }
    }
    BarSlotMotionEffect(motionState) { motionWake.trySend(Unit) }
    LaunchedEffect(order, motionWake) {
        snapshotFlow { order.toList() }.collect { motionWake.trySend(Unit) }
    }
    LaunchedEffect(rowWidthPx, motionWake) {
        snapshotFlow { rowWidthPx.floatValue }.collect { motionWake.trySend(Unit) }
    }
    LaunchedEffect(world, density, motionState, motionWake) {
        var lastFrame = 0L
        var sleeping = false
        while (true) {
            if (sleeping) {
                motionWake.receive()
                sleeping = false
                lastFrame = 0L
            }
            val frame = withFrameNanos { it }
            val dt = if (lastFrame == 0L) 1f / 60f else
                ((frame - lastFrame) / 1_000_000_000f).coerceIn(0f, 0.05f)
            lastFrame = frame
            val measuredWidthDp = rowWidthPx.floatValue / density
            if (measuredWidthDp <= 0f) continue
            val widthDp = maxOf(measuredWidthDp, world.requiredWidth(order.size))
            world.configure(order.toList(), widthDp, DockPhysicsWorld.DEFAULT_PLAY_HEIGHT_DP)
            motionActive = motionState.motionActive
            tiltProgress = motionState.tiltProgress
            if (currentDragActive.value) {
                sleeping = false
                continue
            }
            val snapshot = world.advance(dt, motionState.frame(), motionEnabled = motionActive)
            poses = snapshot.balls.associateBy { it.id }
            if (motionActive && snapshot.slotOrder != order) {
                order.clear()
                order.addAll(snapshot.slotOrder)
                currentOrderChange(snapshot.slotOrder.joinToString("|"))
                world.configure(snapshot.slotOrder, widthDp, DockPhysicsWorld.DEFAULT_PLAY_HEIGHT_DP)
            }
            motionState.decayShakePulse(dt)
            sleeping = !motionActive || snapshot.settled
        }
    }
    val haptics = LocalHapticFeedback.current
    val displayed = order.mapNotNull { slotsById[it] }
    val measuredRowWidthDp = rowWidthPx.floatValue / density
    val worldWidthDp = maxOf(measuredRowWidthDp, world.requiredWidth(order.size))
    val worldWidth = worldWidthDp.dp
    val motionFrameColor by animateColorAsState(
        targetValue = if (motionActive) scheme.primary else scheme.outlineVariant.copy(alpha = 0.35f),
        label = "dock-motion-frame",
    )
    val tiltProgressColor by animateColorAsState(
        targetValue = if (motionActive) scheme.primary else scheme.primary.copy(alpha = 0.9f),
        label = "dock-tilt-progress",
    )
    val frameHeight = 100.dp
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = AppCardInset, vertical = 2.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        // One frame contains both the physical playfield and the labels below it.
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(frameHeight)
                .onSizeChanged { rowWidthPx.floatValue = it.width.toFloat() },
            contentAlignment = Alignment.BottomCenter,
        ) {
            Canvas(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(frameHeight)
                    .zIndex(2f),
            ) {
                val radius = 18.dp.toPx()
                val stroke = 1.5.dp.toPx()
                val inset = stroke / 2f
                val drawSize = Size(size.width - stroke, size.height - stroke)
                val corner = CornerRadius(radius - inset, radius - inset)
                drawRoundRect(
                    color = motionFrameColor,
                    topLeft = Offset(inset, inset),
                    size = drawSize,
                    cornerRadius = corner,
                    style = Stroke(width = stroke),
                )
                val progress = tiltProgress.coerceIn(0f, 1f)
                if (progress > 0f) {
                    val left = inset
                    val top = inset
                    val right = size.width - inset
                    val bottom = size.height - inset
                    val r = (radius - inset).coerceAtLeast(0f)
                    val straightX = (drawSize.width - 2f * r).coerceAtLeast(0f)
                    val straightY = (drawSize.height - 2f * r).coerceAtLeast(0f)
                    val arc = PI.toFloat() * r / 2f
                    val perimeter = 2f * straightX + 2f * straightY + 4f * arc
                    var remaining = perimeter * progress
                    var cursorX = left + r
                    var cursorY = top
                    val path = Path()
                    path.moveTo(cursorX, cursorY)

                    fun line(dx: Float, dy: Float) {
                        if (remaining <= 0f) return
                        val length = sqrt(dx * dx + dy * dy).coerceAtLeast(0.001f)
                        val fraction = (remaining / length).coerceIn(0f, 1f)
                        cursorX += dx * fraction
                        cursorY += dy * fraction
                        path.lineTo(cursorX, cursorY)
                        remaining -= length * fraction
                        if (fraction < 1f || remaining <= 0.0001f) remaining = 0f
                    }

                    fun arcQuarter(centerX: Float, centerY: Float, startAngle: Float) {
                        if (remaining <= 0f) return
                        val sweep = (remaining / arc).coerceIn(0f, 1f) * 90f
                        path.arcTo(
                            Rect(centerX - r, centerY - r, centerX + r, centerY + r),
                            startAngle,
                            sweep,
                            false,
                        )
                        remaining -= arc * (sweep / 90f)
                        if (sweep < 90f || remaining <= 0.0001f) remaining = 0f
                        val radians = (startAngle + sweep) * PI / 180.0
                        cursorX = (centerX + r * cos(radians)).toFloat()
                        cursorY = (centerY + r * sin(radians)).toFloat()
                    }

                    line(straightX, 0f)
                    arcQuarter(right - r, top + r, -90f)
                    line(0f, straightY)
                    arcQuarter(right - r, bottom - r, 0f)
                    line(-straightX, 0f)
                    arcQuarter(left + r, bottom - r, 90f)
                    line(0f, -straightY)
                    arcQuarter(left + r, top + r, 180f)
                    drawPath(
                        path = path,
                        color = tiltProgressColor,
                        style = Stroke(width = stroke, cap = StrokeCap.Round),
                    )
                }
            }
            Box(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .requiredWidth(worldWidth)
                    .height(76.dp),
                contentAlignment = Alignment.BottomCenter,
            ) {
            Row(
                modifier = Modifier.requiredWidth(worldWidth).height(DockPhysicsWorld.DEFAULT_PLAY_HEIGHT_DP.dp),
                verticalAlignment = Alignment.Bottom,
            ) {
                displayed.forEachIndexed { index, slot ->
                    val id = slot.id
                    key(id) {
                        val dragging = draggingLabel == id
                        val lift by animateFloatAsState(
                            targetValue = if (dragging) 1.12f else 1f,
                            animationSpec = spring(dampingRatio = 0.62f, stiffness = 420f),
                            label = "bar-slot-drag-lift-$id",
                        )
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight()
                                .zIndex(if (dragging) 1f else 0f)
                                .graphicsLayer {
                                    val body = poses[id]
                                    val visualAnchorPx = (index - (displayed.lastIndex / 2f)) * size.width
                                    // Each circle starts bottom-aligned at center y=18dp. Only its physical
                                    // center is translated; no clipping or size animation surrounds this row.
                                    translationX = (body?.x?.times(density) ?: visualAnchorPx) - visualAnchorPx
                                    translationY = -((body?.y ?: DockPhysicsWorld.BALL_RADIUS_DP) -
                                        DockPhysicsWorld.BALL_RADIUS_DP) * density
                                }
                                .pointerInput(id) {
                                    var dragX = 0f
                                    var currentIndex = order.indexOf(id)
                                    detectDragGesturesAfterLongPress(
                                        onDragStart = {
                                            dragX = 0f
                                            currentIndex = order.indexOf(id)
                                            draggingLabel = id
                                            motionWake.trySend(Unit)
                                            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                        },
                                        onDragEnd = {
                                            draggingLabel = null
                                            motionWake.trySend(Unit)
                                        },
                                        onDragCancel = {
                                            draggingLabel = null
                                            motionWake.trySend(Unit)
                                        },
                                        onDrag = { change, amount ->
                                            change.consume()
                                            dragX += amount.x
                                            val step = size.width.toFloat().coerceAtLeast(1f)
                                            var moved = false
                                            val groupStart = order.indexOfFirst { slotsById[it]?.lit == slot.lit }
                                            val groupEnd = order.indexOfLast { slotsById[it]?.lit == slot.lit }
                                            while (dragX > step / 2f && currentIndex < groupEnd) {
                                                val from = order.indexOf(id)
                                                if (from < groupEnd) {
                                                    order.removeAt(from)
                                                    order.add(from + 1, id)
                                                    currentIndex = from + 1
                                                    moved = true
                                                    dragX -= step
                                                } else break
                                            }
                                            while (dragX < -step / 2f && currentIndex > groupStart) {
                                                val from = order.indexOf(id)
                                                if (from > 0) {
                                                    order.removeAt(from)
                                                    order.add(from - 1, id)
                                                    currentIndex = from - 1
                                                    moved = true
                                                    dragX += step
                                                } else break
                                            }
                                            if (moved) currentOrderChange(order.joinToString("|"))
                                        },
                                    )
                                },
                                contentAlignment = Alignment.BottomCenter,
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(36.dp)
                                    .graphicsLayer {
                                        scaleX = lift
                                        scaleY = lift
                                        rotationZ = -(poses[id]?.angle ?: 0f) * 57.29578f
                                    }
                                    .clip(CircleShape)
                                    .background(if (slot.lit) scheme.primary else scheme.surfaceContainerHighest)
                                    .pointerInput(id, slot.lit) {
                                        detectTapGestures(onTap = { slot.onToggle?.invoke() })
                                    },
                                contentAlignment = Alignment.Center,
                            ) {
                                FlGlyphIcon(
                                    glyph = slot.glyph,
                                    size = 18.dp,
                                    tint = if (slot.lit) scheme.onPrimary else scheme.onSurfaceVariant,
                                    fill = if (slot.lit) 1f else 0f,
                                )
                            }
                        }
                    }
                }
            }
            }
            Row(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .requiredWidth(worldWidth)
                    .padding(top = 2.dp, bottom = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(0.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                displayed.forEach { slot ->
                    Box(
                        modifier = Modifier.weight(1f)
                            .then(if (slot.onToggle != null) Modifier.clickable { slot.onToggle.invoke() } else Modifier),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = slot.label,
                            style = FlText.caption2,
                            color = if (slot.lit) scheme.onSurface else scheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
    }
}
