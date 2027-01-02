package io.github.samolego.canta.ui.component

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * 点赞礼花：一束朝一个方向冲出去的火星 + 一层万花筒花瓣，1.4 秒走完。
 *
 * 为什么单独抽一个组件：方案详情页和「推荐方案」列表里的赞是同一件事，两处必须长得一样。
 * 早先各写一份的年代，两边的动画参数会悄悄跑偏（一个 620ms、一个 1300ms），改一处忘一处；
 * 现在只有这里一份画法。
 *
 * 用法：
 * ```
 * val burst = rememberLikeBurstState()
 * Box(contentAlignment = Alignment.Center) {
 *     LikeBurstOverlay(burst)                 // 画在按钮外面一大圈
 *     Button(...) { scope.launch { burst.play() } }
 * }
 * ```
 * 注意 [LikeBurstOverlay] 必须放进一个有 **居中对齐** 的容器：它自己报 0 尺寸（见 [likeBurstLayout]），
 * 位置完全由父容器的对齐决定，因此不会把这一行撑大。
 */
@Stable
class LikeBurstState internal constructor() {
    internal val progress = Animatable(0f)

    /** 从头放一遍。同一时刻再调一次 = 重新开始，不会叠出两层礼花。 */
    suspend fun play() {
        progress.snapTo(0f)
        progress.animateTo(1f, tween(LIKE_BURST_MILLIS, easing = LinearEasing))
    }
}

/** 礼花走完一圈要多久。改这里，两个页面一起变。 */
const val LIKE_BURST_MILLIS = 1400

@Composable
fun rememberLikeBurstState(): LikeBurstState = remember { LikeBurstState() }

private val BurstColors = listOf(
    Color(0xFFFF5A5F), Color(0xFFFFC145), Color(0xFF35C7A5),
    Color(0xFF4D9FFF), Color(0xFFB06CFF), Color(0xFFFF8A3D),
    Color(0xFFFFE066), Color(0xFF66E0FF),
)

/**
 * 画布本身：直径 [diameter] 见方，但报 0 尺寸，所以它只画、不占位。
 *
 * `layout` 里把量出来的方块往左上各挪半格，于是方块的中心正好落在父容器给出的那个点上——
 * 也就是按钮的正中心。少了这一步，烟花会从按钮的左上角起步，看着像从旁边飞过去的。
 */
@Composable
fun LikeBurstOverlay(
    state: LikeBurstState,
    diameter: Dp = 190.dp,
) {
    Canvas(
        Modifier.layout { measurable, _ ->
            val side = diameter.roundToPx()
            val placeable = measurable.measure(Constraints.fixed(side, side))
            layout(0, 0) { placeable.place(-side / 2, -side / 2) }
        },
    ) {
        val progress = state.progress.value
        if (progress <= 0f || progress >= 1f) return@Canvas
        val eased = FastOutSlowInEasing.transform(progress)
        val fade = (1f - progress).coerceIn(0f, 1f)
        val center = Offset(size.width / 2f, size.height / 2f)
        val maxRadius = size.minDimension / 2f
        // 礼花往左上冲：点赞按钮几乎总在卡片的右下角，只有这个方向有一整块空地让它跑完，
        // 换成往上或往右都会被卡片的圆角切掉一半。
        val jetAngle = (-128f) * (PI.toFloat() / 180f)
        val jetDir = Offset(cos(jetAngle), sin(jetAngle))

        // 起手那下白闪，只活在前 18% 里。
        if (progress < 0.18f) {
            val flash = 1f - progress / 0.18f
            drawCircle(
                color = Color.White.copy(alpha = 0.55f * flash),
                radius = maxRadius * 0.13f * (0.5f + flash),
                center = center,
            )
        }

        // 万花筒：六瓣、每瓣三层、正中一分正反镜像，转一点角度让它活着。
        repeat(6) { petal ->
            val base = petal * 60f + eased * 30f
            repeat(3) { layer ->
                val spread = (layer - 1) * 15f
                repeat(2) { side ->
                    val sign = if (side == 0) 1f else -1f
                    val angle = (base + spread * sign) * (PI.toFloat() / 180f)
                    val direction = Offset(cos(angle), sin(angle))
                    val reach = maxRadius * (0.26f + 0.62f * eased)
                    val color = BurstColors[(petal + layer * 2) % BurstColors.size]
                    drawCircle(
                        color = color.copy(alpha = 0.85f * fade),
                        radius = (2.8f - 1.3f * eased).dp.toPx(),
                        center = center + direction * reach,
                    )
                }
            }
        }

        // 花心一圈短弧，让中间不是空的。
        drawCircle(
            color = BurstColors[6 % BurstColors.size].copy(alpha = 0.35f * fade),
            radius = maxRadius * (0.12f + 0.20f * eased),
            center = center,
            style = Stroke(width = 1.6.dp.toPx()),
        )

        // 礼花本体：十八颗火星挤在一条 ±16° 的窄锥里朝左上冲，越靠后出发的飞得越远。
        val sparks = 18
        repeat(sparks) { index ->
            val launch = index * 0.032f
            val local = ((eased - launch) / (1f - 0.032f * sparks)).coerceIn(0f, 1f)
            if (local <= 0f) return@repeat
            // 每颗在自己的车道里偏一点角度，冲出去才是「一束」而不是一条线。
            val lane = ((index % 9) - 4) / 4f
            val angle = jetAngle + lane * 16f * (PI.toFloat() / 180f)
            val direction = Offset(cos(angle), sin(angle))
            val travel = maxRadius * (0.15f + 1.05f * local)
            val head = center + direction * travel
            // 尾巴跟着速度拖长，最后收干净。
            val tail = head - direction * (maxRadius * 0.34f * (0.25f + local))
            val color = BurstColors[index % BurstColors.size]
            drawLine(
                color = color.copy(alpha = 0.8f * fade),
                start = tail,
                end = head,
                strokeWidth = (2.4f - 1.0f * local).dp.toPx(),
            )
            drawCircle(
                color = color.copy(alpha = fade),
                radius = (3.2f - 1.5f * local).dp.toPx(),
                center = head,
            )
        }

        // 礼花尾端撒下来的碎屑：反方向飘一点，像礼花落下来。
        repeat(10) { index ->
            val local = (eased * 1.1f - index * 0.05f).coerceIn(0f, 1f)
            if (local <= 0f) return@repeat
            val side = ((index % 5) - 2) / 2f
            val angle = (jetAngle + 180f + side * 40f) * (PI.toFloat() / 180f)
            val direction = Offset(cos(angle), sin(angle))
            val drift = maxRadius * (0.18f + 0.5f * local)
            drawCircle(
                color = BurstColors[(index + 4) % BurstColors.size].copy(alpha = 0.55f * fade),
                radius = 1.7.dp.toPx(),
                center = center + jetDir * (maxRadius * 0.25f * local) + direction * drift,
            )
        }
    }
}
