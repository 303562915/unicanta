package io.github.samolego.canta.ui.screen

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.samolego.canta.core.CantaHandler
import io.github.samolego.canta.core.TweakFailure
import io.github.samolego.canta.generated.resources.Res
import io.github.samolego.canta.generated.resources.violet_broken
import io.github.samolego.canta.generated.resources.violet_no_privilege
import io.github.samolego.canta.generated.resources.violet_output
import io.github.samolego.canta.generated.resources.violet_timeout
import io.github.samolego.canta.generated.resources.violet_unsupported
import org.jetbrains.compose.resources.stringResource

/** 输入框获得焦点后显式请求软键盘，兼容部分 ROM 只给焦点却不自动弹键盘的情况。 */
fun Modifier.showVioletKeyboardOnFocus(): Modifier = composed {
    val keyboard = LocalSoftwareKeyboardController.current
    var focused by remember { mutableStateOf(false) }
    LaunchedEffect(focused) {
        if (focused) keyboard?.show()
    }
    onFocusChanged { focused = it.isFocused }
}

/** 紫罗兰工具箱共用的卡片容器。 */
@Composable
fun VioletCard(
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    Card(
        modifier = modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            content = content,
        )
    }
}

/** 工具箱首页的一行入口。 */
@Composable
fun VioletToolRow(
    title: String,
    subtitle: String,
    icon: ImageVector,
    onClick: () -> Unit,
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(22.dp),
            )
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(text = title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

/** 命令输出块；统一等宽小字，方便看 dd / shell 报错。 */
@Composable
fun VioletOutput(text: String) {
    if (text.isBlank()) return
    Column(modifier = Modifier.fillMaxWidth().padding(top = 4.dp)) {
        Text(
            text = stringResource(Res.string.violet_output),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            text = text,
            style = MaterialTheme.typography.bodySmall,
            fontFamily = FontFamily.Monospace,
            fontSize = 11.sp,
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 4.dp)
                .background(MaterialTheme.colorScheme.surfaceContainerHighest, RoundedCornerShape(8.dp))
                .padding(10.dp),
        )
    }
}

@Composable
fun violetFailureMessage(failure: TweakFailure?): String? = when (failure) {
    TweakFailure.NoPrivilege -> stringResource(Res.string.violet_no_privilege)
    TweakFailure.Timeout -> stringResource(Res.string.violet_timeout)
    TweakFailure.Unsupported -> stringResource(Res.string.violet_unsupported)
    TweakFailure.Broken -> stringResource(Res.string.violet_broken)
    null -> null
}

/** 当前特权 shell 是否真的是 uid 0；Shizuku 普通 shell（uid 2000）会返回 false。 */
@Composable
fun rememberVioletRootAccess(handler: CantaHandler): Boolean {
    var root by remember { mutableStateOf(false) }
    LaunchedEffect(handler) {
        val run = handler.runTweakCommand("id -u", 30_000L)
        root = run.ok && run.output.trim() == "0"
    }
    return root
}

/** 按字节数给出简短可读大小。 */
fun formatVioletBytes(bytes: Long): String {
    if (bytes <= 0L) return "—"
    val units = arrayOf("B", "KB", "MB", "GB", "TB")
    var value = bytes.toDouble()
    var unit = 0
    while (value >= 1024.0 && unit < units.lastIndex) {
        value /= 1024.0
        unit++
    }
    val text = if (unit == 0) value.toLong().toString() else ((value * 10).toLong() / 10.0).toString()
    return "$text ${units[unit]}"
}
