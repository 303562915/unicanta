package io.github.samolego.canta.ui.component

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.samolego.canta.data.community.PostBoost

/**
 * 帖子下面的 boost「弹幕」：一颗一颗小胶囊（头像 20dp + 一句话），从右往左慢慢飘过，
 * 飘完一圈再来一圈。
 *
 * ---
 * ### 这是 fluxdo `widgets/post/post_boost/boost_danmaku.dart` 的对应物
 *
 * 那边用 `Ticker` + `VisibilityDetector` 手推每条弹幕的 x，多轨道、按「上一条的右边缘」挑轨道、
 * 60 px/s 匀速、`maxTrackCount = 3`、单条发射间隔 1.4 s ± 0.7 s 抖动，一条发完即止（队列空就停表）。
 * 本文件保留那套**外观**（多轨道、右进左出、同轨道不重叠、胶囊圆角 12 + `surfaceContainerHighest`
 * α0.4 的底 + 20dp 头像，取自 `boost_bubble.dart:69-105`），换成 Compose 的排期模型：
 * 每条弹幕的「哪条轨道 / 什么时候出发 / 多久循环一次」在组合时算一次（[planTickerSlots]），
 * 之后每帧只递增一个时钟，位移由时钟推出来。
 *
 * 与 Flutter 版的三处**有意不同**，都是为了「少一条弹幕也有节奏」：
 * 1. **一圈接一圈，而不发完即停**：帖子底下的 boost 通常只有一两条，发完就停等于一闪而过、
 *    之后整块空着；这里改成循环，轨道空了下一轮自然补上。
 * 2. **每条走完全程的时间固定**（[TICKER_PASS_MILLIS]），不是「每秒多少像素」：这样一条轨道被占用
 *    的时长是常数，节奏可算，句子长短不会让某条轨道忽挤忽空（同 `PlanDanmaku.kt` 里的理由）。
 * 3. **速度更慢**：Flutter 那条是 60 px/s 的「视频弹幕」速度，压在帖子正文上太抢眼；这里一条横贯
 *    一屏要 9 秒。
 *
 * ### 与静态气泡（`BoostRow`）的分工
 *
 * - `BoostRow`（`ui/screen/PostsSection.kt`）：**不动**的那一排。一条一颗气泡，能点、能展开同一句话
 *   的 `×N` 分组、末尾还挂着「＋ boost」，是这功能的**主入口**。
 * - `PostBoostTicker`（本文件）：**会动**的装饰层。职责只有「让 boost 在帖子上飘一下」，位置可以在
 *   `BoostRow` 上面/下面/盖在正文上，由调用方决定。
 *
 * 两边都画 boost 是故意的（fluxdo 也是 `BoostDanmaku` 与 `BoostList` 同时在）：静态那排负责「看见
 * 有哪些 boost、点进去」，弹幕负责「帖子是活的」。
 *
 * ### 本组件**不负责**什么
 *
 * - **不处理点击**：没有 `onClick` 参数，弹幕只是背景动画。要「点弹幕看这条 boost」，在 `BoostRow`
 *   里点，或者由调用方在别处接（本组件内部没有 `clickable`，盖在正文上不会吃掉手势）。
 * - **不自带数据源**：不拉 `post_boosts_for`、不缓存、不刷新，`boosts` 传什么就飘什么。
 * - **不做分组**：同一句话被多个人 boost，静态气泡会合成一颗带 `×N` 的；弹幕这边一条一颗——
 *    一条一颗才像弹幕，合并了的 `×N` 交给 `BoostRow`。
 * - **不排序、不按时间过滤**：进来什么顺序就什么顺序。
 * - **不管可见性**：Flutter 版挂 `VisibilityDetector` 才驱动动画；这里依赖「不组合就不跑」——
 *    调用方放在 `LazyColumn` 的 item 里，滚出屏幕被回收时 `LaunchedEffect` 自动取消。
 *
 * ### 高度
 *
 * 轨道数 = 弹幕条数（1~3 条轨道，见 [TICKER_MAX_LANES]），层高 = 轨道数 × [TickerLaneHeight]，
 * 所以最多 3 × 28dp = 84dp。[enabled] 为 `false`、或者一条能飘的 boost 都没有时**直接返回空**，
 * 一个 dp 都不占。
 *
 * @param boosts 要飘的 boost，顺序即出场顺序。空正文的会被丢掉。
 * @param modifier 外部修饰符。层本身会 `fillMaxWidth()` + 固定高度 + 裁剪，横向铺满调用方的宽度。
 * @param enabled 关掉时整块不组合：不启动动画、不占高度。
 */
@Composable
fun PostBoostTicker(
    boosts: List<PostBoost>,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    if (!enabled) return

    // 整理（去空、去重、截断）只跟数据有关，一次就够；`boosts` 内容不变就别重算。
    val pills = remember(boosts) { tickerPills(boosts) }
    if (pills.isEmpty()) return

    // 一条一颗轨道、封顶三条：只有一条 boost 时铺三条轨道，两条空的只会让这一层白高 56dp。
    val lanes = pills.size.coerceIn(1, TICKER_MAX_LANES)
    val slots = remember(pills.size, lanes) { planTickerSlots(pills.size, lanes) }
    if (slots.isEmpty()) return

    // 一个每帧 +1 的时间轴。它只在每颗胶囊自己的组合作用域里被读（见 [FlyingCapsule]），
    // 所以每帧失效的只有那几颗小胶囊，本层的容器、外层帖子的其余部分都不重组。
    val clock = remember(slots) { mutableLongStateOf(0L) }
    LaunchedEffect(slots) {
        val startedAt = withFrameNanos { it }
        while (true) {
            withFrameNanos { now -> clock.value = (now - startedAt) / 1_000_000L }
        }
    }

    val density = LocalDensity.current
    BoxWithConstraints(
        modifier = modifier
            .fillMaxWidth()
            .height(TickerLaneHeight * lanes)
            // 从右边进场的那一截在层外面，这里裁掉，看着才是「从边缘冒出来」。
            .clipToBounds(),
    ) {
        // 视口宽度就是这一层的宽度：所有胶囊都从 `spanPx` 起步，走到 `-自身宽度` 才算走完。
        val spanPx = constraints.maxWidth.toFloat()
        if (spanPx <= 0f) return@BoxWithConstraints
        // 量不到自身宽度时（第一帧之前）用的上界，保证「走完」时一定已经完全离开左边。
        val maxPillPx = with(density) { TickerPillMaxWidth.toPx() }
        pills.forEachIndexed { index, pill ->
            val slot = slots.getOrNull(index) ?: return@forEachIndexed
            FlyingCapsule(
                pill = pill,
                slot = slot,
                spanPx = spanPx,
                maxPillPx = maxPillPx,
                clock = clock,
                density = density,
            )
        }
    }
}

// ---------------------------------------------------------------------------
// 尺寸与节奏
// ---------------------------------------------------------------------------

/** 一条胶囊横贯一屏要多久（毫秒）：「缓慢飘过」，比 fluxdo 那版 60 px/s 慢一截。 */
private const val TICKER_PASS_MILLIS = 9_000L

/**
 * 同一条轨道上，上一条**完全**离开左边之后，空这么久再放下一条进场。
 *
 * 排期本身就保证了「上一条走完才轮下一条」（见 [planTickerSlots]），这段间隔是给眼睛留的一口气：
 * 紧贴着换人看着像卡顿，空太久又断档。900ms 大约是一次呼吸。
 */
private const val TICKER_GAP_MILLIS = 900L

/** 轨道高度。胶囊本身高 26dp（20dp 头像 + 上下各 3dp 内边距），留 2dp 让上下两行不贴在一起。 */
private val TickerLaneHeight = 28.dp

/** 最多几条轨道。三条以上压在帖子正文上就开始挡字了。 */
private const val TICKER_MAX_LANES = 3

/** 最多飘几条。再多的话一轮要转很久，「刚才那条是谁说的」就记不住了。 */
private const val TICKER_MAX_PILLS = 8

/** 一条弹幕最多几个字。boost 本身限十几个字，这里是兜底，免得老数据里冒出一整段。 */
private const val TICKER_MAX_CHARS = 32

/** 胶囊最大宽度：超过就省略号。 */
private val TickerPillMaxWidth = 200.dp

/** 胶囊圆角（`boost_bubble.dart:75-77` 的 `borderRadius(12)`）。 */
private val TickerPillRadius = 12.dp

/** 开头这一段（占全程的比例）从全透明升到不透明：进场不是硬切。 */
private const val TICKER_FADE_IN = 0.14f

/** 结尾这一段淡出：走到左边是渐渐没有，而不是被边界一刀切掉。 */
private const val TICKER_FADE_OUT = 0.12f

/** 正文里的换行/连续空格压成一个空格——弹幕只有一行，换行会变成怪异的空隙。 */
private val TickerSpaces = Regex("\\s+")

// ---------------------------------------------------------------------------
// 数据整理
// ---------------------------------------------------------------------------

/**
 * 一颗要飘的胶囊。[key] 只用来做 `remember` 的身份，[seed] 是头像的身份号
 * （与 `BoostRow` 里一致：优先 `authorId`，没有就用昵称）。
 */
@Immutable
private data class TickerPill(
    val key: String,
    val author: String,
    val seed: String,
    val text: String,
)

/**
 * `PostBoost` 列表整理成能飘的胶囊：去空正文、去重、截断、封顶 [TICKER_MAX_PILLS] 条。
 *
 * 正文为空的不显示：一颗只有头像、没有字的胶囊，看的人不知道它在说什么。
 */
private fun tickerPills(raw: List<PostBoost>): List<TickerPill> {
    val seen = HashSet<String>(raw.size)
    val out = ArrayList<TickerPill>(minOf(raw.size, TICKER_MAX_PILLS))
    raw.forEach { boost ->
        val text = boost.body.replace(TickerSpaces, " ").trim()
        if (text.isEmpty()) return@forEach
        val author = boost.author.trim()
        val seed = boost.authorId.ifBlank { author }
        if (!seen.add("$seed|$text")) return@forEach
        out += TickerPill(
            key = "$seed|$text",
            author = author.ifBlank { "匿" },
            seed = seed,
            text = if (text.length > TICKER_MAX_CHARS) text.take(TICKER_MAX_CHARS) + "…" else text,
        )
        if (out.size >= TICKER_MAX_PILLS) return out
    }
    return out
}

// ---------------------------------------------------------------------------
// 排期
// ---------------------------------------------------------------------------

/**
 * 一条胶囊的排期：哪条轨道、什么时候出发、这条轨道的循环周期。
 *
 * 出发时刻和周期一起排的道理：同一条轨道必须「上一条完全离开左边，下一条才从右边进场」，
 * 所以下一条只能在上一条出发 `走完全程 + 间隔` 之后出发；一条轨道上所有条加起来就是它的循环周期。
 */
private data class TickerSlot(
    val lane: Int,
    val startMs: Long,
    val cycleMs: Long,
)

/**
 * 把 [count] 条胶囊按轨道轮流分下去（`index % lanes`），再在每条轨道里按顺序排出发时刻。
 *
 * 两个要点：
 * 1. **轮流分**而不是先铺满第一条轨道：这样第一屏就有好几条在不同高度上同时飘，而不是从最上面
 *    那条开始一条一条往下排。
 * 2. **每条轨道的第一条错开出发**（`lane * period / lanes`）：所有轨道都从 0 开始的话，几条会一起
 *    从右边冲进来、一起走完消失，屏幕上就成了「一波一波」；错开一个周期后，任意时刻都有一半左右的
 *    轨道正在走，也就不会有整层同时空掉的那一帧（「空轨道闪烁」的来源）。
 *
 * 循环周期不把开头的错开偏移算进去，否则每条轨道的第一条会在下一轮里越错越远。
 */
private fun planTickerSlots(count: Int, lanes: Int): List<TickerSlot> {
    if (count <= 0 || lanes <= 0) return emptyList()
    val period = TICKER_PASS_MILLIS + TICKER_GAP_MILLIS
    val offsets = LongArray(lanes) { lane -> lane * period / lanes }
    // 每条轨道排到哪儿了：下一条同轨道的胶囊从这里出发。
    val cursor = offsets.copyOf()
    val drafted = ArrayList<TickerSlot>(count)
    for (index in 0 until count) {
        val lane = index % lanes
        drafted += TickerSlot(lane = lane, startMs = cursor[lane], cycleMs = 0L)
        cursor[lane] = cursor[lane] + period
    }
    return drafted.map { slot -> slot.copy(cycleMs = cursor[slot.lane] - offsets[slot.lane]) }
}

// ---------------------------------------------------------------------------
// 一颗会飘的胶囊
// ---------------------------------------------------------------------------

/**
 * 一颗胶囊：横向位置用 `offset` 定，纵向是轨道号 × 轨道高（排版阶段定一次，只有横向每帧在变）。
 *
 * 每帧的位移**只**在这个函数里算出来，所以帧失效的范围就是这一颗胶囊；它里面的 [TickerCapsule]
 * （头像 + 文字）参数不变，会被跳过，不会跟着每帧重组。
 */
@Composable
private fun FlyingCapsule(
    pill: TickerPill,
    slot: TickerSlot,
    spanPx: Float,
    maxPillPx: Float,
    clock: State<Long>,
    density: Density,
) {
    // 自身宽度：走完一整程要按它算，否则短句子会「还没走到左边就从头开始」。
    var measuredPx by remember(pill.key) { mutableIntStateOf(0) }
    val travelPx = spanPx + if (measuredPx > 0) measuredPx.toFloat() else maxPillPx

    // 进度 0..1，超过 1 表示这一轮已经走完、正在等下一次出发（同一轨道的下一条在飘）。
    // `derivedStateOf` 让「时钟 → 进度」的换算跟着 `slot` 缓存住：只有时钟变了才重算，
    // 也只有读它的这一颗胶囊失效。
    val progress by remember(slot) {
        derivedStateOf {
            (clock.value - slot.startMs).mod(slot.cycleMs).toFloat() /
                TICKER_PASS_MILLIS.toFloat()
        }
    }

    val moving = progress < 1f
    val xPx = if (moving) spanPx - progress * travelPx else spanPx
    val fade = if (moving) {
        // 一头一尾各淡一段：进场淡入，离场淡出，中间的 alpha 是满的。
        minOf(progress / TICKER_FADE_IN, (1f - progress) / TICKER_FADE_OUT).coerceIn(0f, 1f)
    } else {
        0f
    }

    Box(
        modifier = Modifier
            .offset(x = with(density) { xPx.toDp() }, y = TickerLaneHeight * slot.lane)
            .alpha(fade)
            .onSizeChanged { size ->
                if (size.width != measuredPx) measuredPx = size.width
            },
    ) {
        TickerCapsule(pill)
    }
}

/**
 * 胶囊本身：头像 20dp + 一句话，圆角 12，`surfaceContainerHighest` 压到 α0.4
 * （配色与内边距逐项照 `boost_bubble.dart:69-105`）。
 *
 * 参数全是稳定值、且不读时钟，所以外层每帧重组时它会被跳过。
 */
@Composable
private fun TickerCapsule(pill: TickerPill) {
    val scheme = MaterialTheme.colorScheme
    Row(
        modifier = Modifier
            .widthIn(max = TickerPillMaxWidth)
            .clip(RoundedCornerShape(TickerPillRadius))
            .background(scheme.surfaceContainerHighest.copy(alpha = 0.4f))
            // 左边 3dp 把头像往圆角里贴紧（与静态气泡同一个摆法），右边 6dp 收口。
            .padding(start = 3.dp, end = 6.dp, top = 3.dp, bottom = 3.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        PostAvatar(name = pill.author, seed = pill.seed, size = 20.dp)
        Spacer(Modifier.width(4.dp))
        Text(
            text = pill.text,
            style = MaterialTheme.typography.bodySmall.copy(
                fontSize = 12.sp,
                lineHeight = 14.sp,
                color = scheme.onSurface,
            ),
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
