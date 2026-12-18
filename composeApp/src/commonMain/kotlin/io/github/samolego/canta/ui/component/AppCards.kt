package io.github.samolego.canta.ui.component

import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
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
import androidx.compose.runtime.mutableStateMapOf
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
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import kotlin.math.abs
import kotlin.math.atan
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt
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

private class SlotPhysics {
    var x by mutableFloatStateOf(0f)
    var y by mutableFloatStateOf(0f)
    var vx = 0f
    var vy = 0f
    var anchorX = 0f
    var initialized = false
}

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
    val visualOrder = remember {
        mutableStateListOf(*AppBarSlotOrder.merge(savedOrder).toTypedArray())
    }
    val slotsById = remember(preview) { preview.associateBy { it.id } }
    val currentOrderChange by rememberUpdatedState(onOrderChange)
    val motionState = remember { BarSlotMotionState() }
    val motionWake = remember { Channel<Unit>(Channel.CONFLATED) }
    val physics = remember { mutableStateMapOf<String, SlotPhysics>() }
    val rowWidthPx = remember { mutableFloatStateOf(0f) }
    var draggingLabel by remember { mutableStateOf<String?>(null) }
    val currentDragActive = rememberUpdatedState(draggingLabel != null)
    LaunchedEffect(savedOrder, showTweaks, showPosts, preview.map { it.id }) {
        val litIds = preview.filter { it.lit }.mapTo(mutableSetOf()) { it.id }
        val litFirst = AppBarSlotOrder.litFirst(savedOrder, litIds)
        if (order != litFirst) {
            order.clear()
            order.addAll(litFirst)
            visualOrder.clear()
            visualOrder.addAll(litFirst)
            currentOrderChange(litFirst.joinToString("|"))
            motionWake.trySend(Unit)
        }
    }
    BarSlotMotionEffect(motionState) { motionWake.trySend(Unit) }
    LaunchedEffect(order, motionWake) {
        snapshotFlow { order.toList() }.collect { savedOrderNow ->
            if (visualOrder != savedOrderNow) {
                visualOrder.clear()
                visualOrder.addAll(savedOrderNow)
            }
            motionWake.trySend(Unit)
        }
    }
    LaunchedEffect(rowWidthPx, motionWake) {
        snapshotFlow { rowWidthPx.floatValue }.collect { motionWake.trySend(Unit) }
    }
    LaunchedEffect(order, rowWidthPx, motionState, motionWake) {
        var lastFrame = 0L
        var lastShakeVersion = motionState.shakeVersion
        var accumulator = 0f
        while (true) {
            val tiltQuiet = abs(motionState.tiltX) + abs(motionState.tiltY) < 0.08f
            val restingStep = if (rowWidthPx.floatValue > 0f && order.isNotEmpty()) {
                rowWidthPx.floatValue / order.size / density
            } else {
                52f
            }
            val restCenters = order.mapIndexed { index, _ -> (index - (order.lastIndex / 2f)) * restingStep }
            val settledHome = physics.all { (id, body) ->
                val index = order.indexOf(id)
                val homeX = restCenters.getOrNull(index) ?: body.anchorX
                abs(body.x - homeX) < 1f && abs(body.y) < 1f
            }
            val slowBodies = physics.values.all { abs(it.vx) + abs(it.vy) < 4f }
            val shakeQuiet = motionState.shakeMagnitude < 0.12f
            // Keep integrating while any tilt is held: a steady incline must keep pulling the balls downhill.
            val maySleep = slowBodies && shakeQuiet && motionState.shakePulse < 0.01f && tiltQuiet && settledHome
            if (maySleep && motionState.shakeVersion == lastShakeVersion) {
                motionWake.receive()
                lastFrame = 0L
            }
            val frame = withFrameNanos { it }
            val dt = if (lastFrame == 0L) 1f / 60f else ((frame - lastFrame) / 1_000_000_000f).coerceIn(0f, 0.05f)
            lastFrame = frame
            val fixedStep = 1f / 240f
            val maxSubSteps = 8
            accumulator = (accumulator + dt).coerceAtMost(fixedStep * maxSubSteps)
            val subStepCount = (accumulator / fixedStep).toInt().coerceAtMost(maxSubSteps)
            accumulator -= subStepCount * fixedStep
            val ids = order.toList()
            if (ids.isEmpty()) continue

            val stepDp = if (rowWidthPx.floatValue > 0f) rowWidthPx.floatValue / ids.size / density else 52f
            val radius = minOf(19f, stepDp * 0.42f)
            val diameter = radius * 2f
            val anchors = ids.indices.map { (it - (ids.lastIndex / 2f)) * stepDp }
            val tiltX = motionState.tiltX
            val tiltY = motionState.tiltY
            val tiltMagnitude = abs(tiltX) + abs(tiltY)
            val shakeX = motionState.shakeAccelerationX
            val shakeY = motionState.shakeAccelerationY
            val shakeZ = motionState.shakeAccelerationZ
            val shakeQuietNow = motionState.shakeMagnitude < 0.12f
            val magnetActive = shakeQuietNow && motionState.shakePulse < 0.01f && tiltMagnitude < 0.08f
            val gravityX = (tiltX * 1500f - shakeX * 140f).coerceIn(-2600f, 2600f)
            // Down-screen gravity keeps a visible pile at the tray floor while the device is moving;
            // relative pitch adds/removes the component as the handset tips.
            val gravityY = (900f + tiltY * 1500f - shakeY * 140f - shakeZ * 120f).coerceIn(-3000f, 3000f)
            val halfWidth = stepDp * ids.size / 2f
            val minX = -halfWidth + radius
            val maxX = halfWidth - radius
            val minY = -78f
            val maxY = 0f

            ids.forEachIndexed { index, id ->
                val body = physics.getOrPut(id) { SlotPhysics() }
                val anchorX = anchors[index]
                if (!body.initialized) {
                    body.x = anchorX
                    body.y = 0f
                    body.anchorX = anchorX
                    body.initialized = true
                } else if (body.anchorX != anchorX) {
                    body.x += anchorX - body.anchorX
                    body.anchorX = anchorX
                }
            }

            repeat(subStepCount) {
                val subDt = fixedStep
                ids.forEach { id ->
                    val body = physics.getValue(id)
                    // At rest the slot magnets act as wells. Once tilted or shaken, phone-frame gravity
                    // and inertial acceleration take over and the icons move as free rigid bodies.
                    val springStrength = if (magnetActive) 28f else 0f
                    // A shake also rotates the tray a little: its angular acceleration creates
                    // opposite vertical impulses on opposite sides instead of moving every ball as a strip.
                    val shakeTorque = shakeX * 8f + shakeZ * 28f
                    val normalizedSide = (body.x / halfWidth.coerceAtLeast(1f)).coerceIn(-1f, 1f)
                    val accelerationX = if (magnetActive) {
                        (body.anchorX - body.x) * springStrength
                    } else {
                        gravityX - shakeTorque * (body.y / 48f)
                    }
                    val accelerationY = if (magnetActive) {
                        -body.y * springStrength
                    } else {
                        gravityY - shakeTorque * normalizedSide
                    }
                    body.vx += accelerationX * subDt
                    body.vy += accelerationY * subDt
                    // Critical-like damping while magnetic forces return each icon to its slot;
                    // preserve the looser air drag while the icons are free to collide.
                    val dampingRate = if (magnetActive) 7.5f else 0.48f
                    val damping = kotlin.math.exp((-dampingRate * subDt).toDouble()).toFloat()
                    body.vx *= damping
                    body.vy *= damping
                    body.x += body.vx * subDt
                    body.y += body.vy * subDt
                }

                // Sequential circle contacts with restitution and Coulomb-like tangent friction,
                // following the fixed-step / iterative contact-solver pattern used by Box2D and Matter.js.
                repeat(6) {
                    for (i in 0 until ids.lastIndex) {
                        for (j in i + 1 until ids.size) {
                            val left = physics.getValue(ids[i])
                            val right = physics.getValue(ids[j])
                            val dx = right.x - left.x
                            val dy = right.y - left.y
                            val distanceSquared = dx * dx + dy * dy
                            if (distanceSquared < diameter * diameter) {
                                val distance = sqrt(distanceSquared)
                                val angle = (i * ids.size + j + 1) * 2.3999631f
                                val nx = if (distance > 0.001f) dx / distance else kotlin.math.cos(angle)
                                val ny = if (distance > 0.001f) dy / distance else sin(angle)
                                val overlap = diameter - distance
                                val correction = (overlap - 0.02f).coerceAtLeast(0f) * 0.82f
                                left.x -= nx * correction * 0.5f
                                left.y -= ny * correction * 0.5f
                                right.x += nx * correction * 0.5f
                                right.y += ny * correction * 0.5f

                                val relativeNormalSpeed = (right.vx - left.vx) * nx + (right.vy - left.vy) * ny
                                if (relativeNormalSpeed < 0f) {
                                    val normalImpulse = -(1f + 0.52f) * relativeNormalSpeed * 0.5f
                                    left.vx -= normalImpulse * nx
                                    left.vy -= normalImpulse * ny
                                    right.vx += normalImpulse * nx
                                    right.vy += normalImpulse * ny

                                    // Coulomb friction is bounded by this contact's normal impulse;
                                    // do not apply a fresh percentage drag on every solver iteration.
                                    val tx = -ny
                                    val ty = nx
                                    val tangentSpeed = (right.vx - left.vx) * tx + (right.vy - left.vy) * ty
                                    val maxFrictionImpulse = normalImpulse * 0.18f
                                    val frictionImpulse = (-tangentSpeed * 0.5f).coerceIn(-maxFrictionImpulse, maxFrictionImpulse)
                                    left.vx -= frictionImpulse * tx
                                    left.vy -= frictionImpulse * ty
                                    right.vx += frictionImpulse * tx
                                    right.vy += frictionImpulse * ty
                                }
                            }
                        }
                    }

                    // Resolve the four tray walls after each contact pass so coincident balls cannot
                    // all be clamped onto the same edge and remain overlapped.
                    ids.forEach { id ->
                        val body = physics.getValue(id)
                        if (body.x < minX) {
                            body.x = minX
                            if (body.vx < 0f) body.vx = -body.vx * 0.42f
                            body.vy *= 0.96f
                        } else if (body.x > maxX) {
                            body.x = maxX
                            if (body.vx > 0f) body.vx = -body.vx * 0.42f
                            body.vy *= 0.96f
                        }
                        if (body.y < minY) {
                            body.y = minY
                            if (body.vy < 0f) body.vy = -body.vy * 0.42f
                            body.vx *= 0.96f
                        } else if (body.y > maxY) {
                            body.y = maxY
                            if (body.vy > 0f) body.vy = -body.vy * 0.42f
                            body.vx *= 0.96f
                        }
                    }
                }
            }

            val physicalOrder = if (!currentDragActive.value) visualOrder.sortedBy { physics[it]?.x ?: 0f } else visualOrder.toList()
            if (physicalOrder != visualOrder) {
                visualOrder.clear()
                visualOrder.addAll(physicalOrder)
            }
            motionState.decayShakePulse(dt)
            lastShakeVersion = motionState.shakeVersion
        }
    }
    val haptics = LocalHapticFeedback.current
    val displayed = visualOrder.mapNotNull { slotsById[it] }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = AppCardInset, vertical = AppCardRowInset)
            .clip(RoundedCornerShape(AppCardCorner))
            .background(FlSurfaceLevel.Card.colorOf(scheme))
            .padding(horizontal = 10.dp, vertical = 11.dp),
    ) {
        // 给图标一段可见的“瓶身”空间，让球能向上滚；描边/底线把上方活动区和槽位区分开。
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(140.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(scheme.surfaceContainerLow.copy(alpha = 0.5f))
                .border(1.dp, scheme.outlineVariant.copy(alpha = 0.35f), RoundedCornerShape(14.dp))
                .onSizeChanged { rowWidthPx.floatValue = it.width.toFloat() },
            contentAlignment = Alignment.BottomCenter,
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .animateContentSize(spring(dampingRatio = 0.82f, stiffness = 380f)),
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
                                .zIndex(if (dragging) 1f else 0f)
                                .graphicsLayer {
                                    scaleX = lift
                                    scaleY = lift
                                    val body = physics[id]
                                    val visualAnchorPx = (index - (displayed.lastIndex / 2f)) * size.width
                                    translationX = (body?.x ?: 0f) * density - visualAnchorPx
                                    translationY = (body?.y ?: 0f) * density
                                    rotationZ = atan((body?.vx ?: 0f) / 180f) * 10f
                                }
                                .pointerInput(id, slot.lit) {
                                    detectTapGestures(onTap = { slot.onToggle?.invoke() })
                                }
                                .pointerInput(id) {
                                    var dragX = 0f
                                    var currentIndex = order.indexOf(id)
                                    detectDragGesturesAfterLongPress(
                                        onDragStart = {
                                            dragX = 0f
                                            if (visualOrder != order) {
                                                visualOrder.clear()
                                                visualOrder.addAll(order)
                                            }
                                            currentIndex = order.indexOf(id)
                                            draggingLabel = id
                                            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                        },
                                        onDragEnd = { draggingLabel = null },
                                        onDragCancel = { draggingLabel = null },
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
                        ) {
                            BarSlotChip(
                                slot,
                                Modifier.fillMaxWidth(),
                                onClick = null,
                                dragging = dragging,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun BarSlotChip(
    slot: BarSlot,
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = slot.onToggle,
    dragging: Boolean = false,
) {
    val scheme = MaterialTheme.colorScheme
    val lit = slot.lit
    val toggle = onClick
    val pressScale by animateFloatAsState(
        targetValue = if (dragging) 1.12f else if (lit) 1.04f else 1f,
        animationSpec = spring(dampingRatio = 0.62f, stiffness = 420f),
        label = "bar-slot-press",
    )
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(10.dp))
            .then(if (toggle != null) Modifier.clickable(onClick = toggle) else Modifier)
            .padding(vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Box(
            modifier = Modifier
                .size(36.dp)
                .scale(pressScale)
                .clip(RoundedCornerShape(percent = 50))
                .background(if (lit) scheme.primary else scheme.surfaceContainerHighest),
            contentAlignment = Alignment.Center,
        ) {
            FlGlyphIcon(
                glyph = slot.glyph,
                size = 18.dp,
                tint = if (lit) scheme.onPrimary else scheme.onSurfaceVariant,
                fill = if (lit) 1f else 0f,
            )
        }
        Text(
            text = slot.label,
            style = FlText.caption2,
            color = if (lit) scheme.onSurface else scheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
