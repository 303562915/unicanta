package io.github.samolego.canta.ui.component

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * 分享面板里的一个渠道：一个圆形图标加一行小字。
 *
 * [onClick] 由调用方给：复制就走「复制 + 关面板」，发送到会话就「关面板 + 打开选会话」。
 */
data class ShareSheetChannel(
    val key: String,
    val label: String,
    val icon: ImageVector,
    val onClick: () -> Unit,
)

/**
 * 从底部弹出的分享面板（抖音式）：顶部一排圆形渠道图标，点谁走谁。
 *
 * 为什么是底部 sheet 而不是中间弹窗：分享是「把手上的东西交给谁」的动作，底下一排图标是
 * 手机系统分享面板（也包含抖音）的通用形态——渠道平铺在眼前，不用先在一列列表里找。
 *
 * 渠道顺序由调用方给，通常「复制」在最前、「发送到会话」靠后；图标行可横向滚，塞得下就不滚。
 *
 * 这里只管渠道那一行，不碰会话列表：选会话仍走 [PickConversationDialog]，由调用方在某个渠道的
 * [ShareSheetChannel.onClick] 里把它打开——两件事在同一个点击里完成，不是两层各自为政。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ShareSheet(
    onDismiss: () -> Unit,
    channels: List<ShareSheetChannel>,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 12.dp, end = 12.dp, bottom = 28.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                channels.forEach { channel ->
                    ShareChannelCell(channel = channel)
                }
            }
        }
    }
}

/** 渠道那一个格子：圆底图标在上、标签在下，整格都能点。 */
@Composable
private fun ShareChannelCell(channel: ShareSheetChannel) {
    val scheme = MaterialTheme.colorScheme
    Column(
        modifier = Modifier
            .clip(RoundedCornerShape(14.dp))
            .clickable(role = Role.Button, onClick = channel.onClick)
            .padding(horizontal = 6.dp, vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Box(
            modifier = Modifier
                .size(52.dp)
                .clip(CircleShape)
                .background(scheme.surfaceContainerHigh),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = channel.icon,
                contentDescription = channel.label,
                modifier = Modifier.size(24.dp),
                tint = scheme.onSurface,
            )
        }
        Text(
            text = channel.label,
            fontSize = 11.sp,
            color = scheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
