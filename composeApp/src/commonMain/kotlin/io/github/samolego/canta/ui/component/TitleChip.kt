package io.github.samolego.canta.ui.component

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.samolego.canta.data.community.UserTitle

/**
 * 称号的配色。`variant` 由后端给（gold / red / cyan / green），这里只负责落成颜色。
 *
 * 用固定色而不是主题主色：称号要能一眼分出种类，全跟着主题走的话，换一个主题十二种颜色
 * 全变、辨识度也就没了。暗色主题下这几个值仍然读得清（都取中等明度，不取纯色）。
 */
fun titleColorOf(variant: String): Color = when (variant) {
    "gold" -> Color(0xFFC9971C)
    "red" -> Color(0xFFC4554F)
    "cyan" -> Color(0xFF2A8F86)
    "green" -> Color(0xFF3E8E5A)
    else -> Color(0xFF6B7280)
}

/**
 * 名字后面那枚小标签：两三个字、圆角、淡底同色字。
 *
 * 字号默认 8sp，跟聊天里名字那一行（9sp）比再小一档——它是补充信息，不能抢名字。
 * 行高靠 [TextStyle] 给死，避免中文字体把整行撑高。
 */
@Composable
fun TitleChip(
    title: UserTitle,
    modifier: Modifier = Modifier,
    fontSize: TextUnit = 8.sp,
) {
    if (title.label.isEmpty()) return
    val color = titleColorOf(title.variant)
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(3.dp))
            .background(color.copy(alpha = 0.14f))
            .padding(horizontal = 4.dp, vertical = 1.dp),
    ) {
        Text(
            text = title.label,
            style = TextStyle(
                fontSize = fontSize,
                color = color,
                fontWeight = FontWeight.Medium,
            ),
            maxLines = 1,
        )
    }
}

/** 已获得 / 未获得两种状态的一点颜色差，称号页与主页共用。 */
@Composable
fun titleMutedColor(): Color = MaterialTheme.colorScheme.outline.copy(alpha = 0.55f)
