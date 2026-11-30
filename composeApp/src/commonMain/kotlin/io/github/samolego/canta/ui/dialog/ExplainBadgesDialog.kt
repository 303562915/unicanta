package io.github.samolego.canta.ui.dialog

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import io.github.samolego.canta.data.app.AppBadgeInfo
import io.github.samolego.canta.generated.resources.Res
import io.github.samolego.canta.generated.resources.got_it
import io.github.samolego.canta.ui.component.AppBadge
import io.github.samolego.canta.ui.component.CantaDialog
import io.github.samolego.canta.ui.component.WIDE_DIALOG_WIDTH
import org.jetbrains.compose.resources.stringResource

/** Explains what each bloat-list badge means. */
@Composable
fun ExplainBadgesDialog(
    onDismissRequest: () -> Unit
) {
    CantaDialog(
        onDismissRequest = onDismissRequest,
        widthFraction = WIDE_DIALOG_WIDTH,
        buttons = {
            TextButton(onClick = onDismissRequest) { Text(stringResource(Res.string.got_it)) }
        },
    ) {
        LazyColumn(modifier = Modifier.fillMaxWidth().weight(1f, fill = false)) {
            items(AppBadgeInfo.entries) { badgeInfo ->
                Row(modifier = Modifier.padding(vertical = 8.dp).fillMaxWidth()) {
                    Box(modifier = Modifier.weight(2f)) { AppBadge(type = badgeInfo) }
                    Text(
                        text = stringResource(badgeInfo.description),
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.weight(3f)
                    )
                }
            }
            // 下面这两枚不是名单给的档位，是**这台机器此刻**的能力：名单说"这个包是什么"，它们说
            // "这台 ROM 拿它有没有办法"。所以要单独一段，不然在这一屏里找不到它们的解释。
            item(key = "capability") {
                Column(modifier = Modifier.padding(top = 12.dp)) {
                    Text(
                        text = "另有两枚说的是这台机器，不是这个包",
                        style = MaterialTheme.typography.titleSmall,
                    )
                    Text(
                        text = "在右上角菜单里打开「可卸 / 可停标记」，已安装的每一行就多出两枚；" +
                            "结论跟着当前走的权限（Shizuku / root / Dhizuku）变。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 2.dp),
                    )
                    Text(
                        text = "• 可卸 / 卸不了 / 卸? —— 这台 ROM 允不允许把应用卸掉",
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(top = 6.dp),
                    )
                    Text(
                        text = "• 可停 / 停不了 / 停? —— 允不允许停用（冻结）它",
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(top = 2.dp),
                    )
                    Text(
                        text = "绿色 = 能做；红色 = 这条 ROM 一定会拒，别白点一次；" +
                            "橙色 = 厂商名单读不到，试一次才知道。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 6.dp),
                    )
                }
            }
        }
    }
}
