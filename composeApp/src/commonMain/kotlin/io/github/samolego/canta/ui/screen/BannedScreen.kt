package io.github.samolego.canta.ui.screen

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.samolego.canta.ui.fl.FlText
import io.github.samolego.canta.util.BanRecord

/**
 * 被封号的那台机器启动时唯一能看到的页面。
 *
 * 为什么是"整页"而不是一个弹窗：后端那一层已经把所有写操作封死了，这一页要回答的是另一半——
 * **打不开**。所以它不组合任何导航、不挂任何返回键能绕过的入口，只能复制群号，或者退出应用。
 *
 * 它完全离线：数据来自本机那份封禁档案（见 `util/BanRecord.kt`），一个请求都不发。断网、
 * 换 SIM、清缓存都改不了它——除非后端那条封禁被撤掉，下一次联网启动才会把档案清空。
 */
@Composable
fun BannedScreen(
    record: BanRecord,
    /** 解封要找的地方，写死在客户端里（[io.github.samolego.canta.util.BAN_APPEAL_CONTACT]）。 */
    contact: String,
    onCopyContact: () -> Unit,
    onExit: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 28.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        // 一枚禁止符：这一页不需要好看，只需要一眼看懂"进不去"。
        Box(
            modifier = Modifier
                .size(72.dp)
                .clip(CircleShape)
                .background(colors.errorContainer),
            contentAlignment = Alignment.Center,
        ) {
            Text(text = "✕", fontSize = 34.sp, color = colors.error)
        }
        Spacer(Modifier.height(20.dp))
        Text(text = "你已经被封号", style = FlText.title2, color = colors.onSurface)
        Spacer(Modifier.height(8.dp))
        Text(
            text = record.reasonText,
            style = FlText.subheadline,
            color = colors.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
        // 封的是哪个号、哪天封的：只写知道的那几项，没有就不占一行。
        if (record.userId.isNotEmpty() || record.at.isNotEmpty()) {
            Spacer(Modifier.height(10.dp))
            Text(
                text = buildString {
                    if (record.userId.isNotEmpty()) append("账号 #${record.userId}")
                    if (record.userId.isNotEmpty() && record.at.isNotEmpty()) append(" · ")
                    if (record.at.isNotEmpty()) append("封禁时间 ${record.at.take(10)}")
                },
                style = FlText.caption1,
                color = colors.outline,
                textAlign = TextAlign.Center,
            )
        }
        Spacer(Modifier.height(24.dp))
        Text(
            text = "解封请联系：$contact",
            style = FlText.headline,
            color = colors.onSurface,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(14.dp))
        Button(
            onClick = onCopyContact,
            modifier = Modifier.clip(RoundedCornerShape(50)),
        ) {
            Text(text = "复制群号", style = FlText.headline)
        }
        Spacer(Modifier.height(6.dp))
        TextButton(onClick = onExit) {
            Text(text = "退出应用", style = FlText.subheadline, color = colors.onSurfaceVariant)
        }
        Spacer(Modifier.height(18.dp))
        Text(
            text = "这条记录存在本机，断网也照样显示；解封之后联网打开一次，它自己就消失。",
            style = FlText.caption2,
            color = colors.outline,
            textAlign = TextAlign.Center,
        )
    }
}
