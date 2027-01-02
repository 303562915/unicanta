package io.github.samolego.canta.ui.component

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.samolego.canta.generated.resources.Res
import io.github.samolego.canta.generated.resources.banned_hidden_body
import io.github.samolego.canta.generated.resources.banned_seal
import io.github.samolego.canta.generated.resources.banned_tag
import org.jetbrains.compose.resources.stringResource

/**
 * 「这个账号被封了」的那一组标记：头像上的印戳、名字旁的「已封」、正文位置的骨架。
 *
 * 三处必须是同一套语言，否则同一个人在评论里是灰条、在主页是红字，读起来像两种不同的毛病：
 *  * [BannedStampOverlay] 盖在头像上——红圈 + 一道斜杠 + 角上一枚「封」章，跟盖章作废的纸一样；
 *  * [BannedBadge] 跟在名字后面，说明"为什么这行没有内容"；
 *  * [BannedBodySkeleton] 占正文那一块，**不显示一个字**（正文就是被码掉的东西）。
 *
 * 内容本身不是没到货，而是被运营封了，所以骨架旁边配一行小字；只有正文那几行是纯灰条。
 */

/** 头像上的印戳：红圈、斜杠、角上一枚写着「封」的小圆章。 */
@Composable
fun BannedStampOverlay(
    size: Dp,
    modifier: Modifier = Modifier,
    shape: Shape = CircleShape,
) {
    val seal = MaterialTheme.colorScheme.error
    Box(
        modifier = modifier
            .size(size)
            .clip(shape),
    ) {
        // 一层薄红把照片压下去：还能认出是谁，但一眼看得出"这张头像被作废了"。
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(seal.copy(alpha = 0.32f)),
        )
        Canvas(modifier = Modifier.fillMaxSize()) {
            val stroke = this.size.minDimension * 0.095f
            drawLine(
                color = seal,
                start = Offset(0f, this.size.height),
                end = Offset(this.size.width, 0f),
                strokeWidth = stroke,
                cap = StrokeCap.Round,
            )
        }
        Box(
            modifier = Modifier
                .fillMaxSize()
                .border(width = (size.value * 0.055f).dp, color = seal, shape = shape),
        )
        // 章跟着头像缩：26dp 的行内头像上它只有 11dp，仍然读得出是一个"封"字。
        val badge = (size.value * 0.46f).dp
        Box(
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .size(badge)
                .clip(CircleShape)
                .background(seal),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = stringResource(Res.string.banned_seal),
                color = Color.White,
                fontSize = (badge.value * 0.60f).sp,
                lineHeight = (badge.value * 0.66f).sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
            )
        }
    }
}

/** 名字旁那枚「已封」：红底白字，和「作者」「我」同一套小胶囊。 */
@Composable
fun BannedBadge(modifier: Modifier = Modifier) {
    NameTag(
        label = stringResource(Res.string.banned_tag),
        container = MaterialTheme.colorScheme.error,
        content = Color.White,
        modifier = modifier,
    )
}

/**
 * 被封账号的正文位置：几条灰条，下面一行小字说明为什么什么都没有。
 *
 * [rows] 是灰条的条数（评论两行、方案一行标题加一行备注就够）。[label] 为 null 时只画灰条，
 * 留给"这行本来就没正文"的位置（方案卡的标题行）。
 */
@Composable
fun BannedBodySkeleton(
    modifier: Modifier = Modifier,
    rows: Int = 2,
    label: String? = null,
    widthFraction: Float = 1f,
) {
    val colors = MaterialTheme.colorScheme
    Column(modifier = modifier.fillMaxWidth(widthFraction)) {
        repeat(rows) { index ->
            BannedSkeletonBar(
                widthFraction = if (index == rows - 1) 0.62f else 1f,
                modifier = Modifier.padding(top = if (index == 0) 0.dp else 6.dp),
            )
        }
        if (label != null) {
            Text(
                text = label,
                fontSize = 10.sp,
                lineHeight = 14.sp,
                color = colors.error.copy(alpha = 0.85f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 6.dp),
            )
        }
    }
}

/** 一条灰条：跟 `AuthorMark.kt` 里的骨架同一套渐变，读起来像"被盖住了"，而不是一个灰洞。 */
@Composable
private fun BannedSkeletonBar(
    widthFraction: Float,
    modifier: Modifier = Modifier,
    height: Dp = 9.dp,
) {
    val base = MaterialTheme.colorScheme.surfaceVariant
    // 固定透明度：这里不是"加载中"，不该有呼吸动画——一明一暗会读成"马上就有内容了"。
    Box(
        modifier = modifier
            .fillMaxWidth(widthFraction)
            .height(height)
            .clip(RoundedCornerShape(50))
            .background(
                Brush.horizontalGradient(
                    listOf(
                        base.copy(alpha = 0.60f),
                        base.copy(alpha = 0.85f),
                        base.copy(alpha = 0.60f),
                    ),
                ),
            ),
    )
}

/** 一整块的说明：主页、方案详情这类"整页内容都不显示"的地方用它。 */
@Composable
fun BannedNotice(
    modifier: Modifier = Modifier,
    title: String,
    body: String? = null,
) {
    val colors = MaterialTheme.colorScheme
    // 默认那句在函数体里取，而不是写在参数默认值上：默认值里调用 composable 是允许的，
    // 但这个组件的调用点全是"已经有一句更具体的话要写"，留一个 null 更好读。
    val text = body ?: stringResource(Res.string.banned_hidden_body)
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(colors.error.copy(alpha = 0.10f))
            .border(width = 1.dp, color = colors.error.copy(alpha = 0.35f), shape = RoundedCornerShape(14.dp))
            .padding(horizontal = 14.dp, vertical = 12.dp),
    ) {
        Text(
            text = title,
            fontSize = 13.sp,
            lineHeight = 18.sp,
            fontWeight = FontWeight.SemiBold,
            color = colors.error,
        )
        Text(
            text = text,
            fontSize = 11.sp,
            lineHeight = 15.sp,
            color = colors.onSurfaceVariant,
            modifier = Modifier.padding(top = 2.dp),
        )
    }
}
