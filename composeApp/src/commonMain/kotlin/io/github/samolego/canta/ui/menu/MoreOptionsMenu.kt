package io.github.samolego.canta.ui.menu

import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Label
import androidx.compose.material.icons.filled.ListAlt
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import org.jetbrains.compose.resources.stringResource
import androidx.compose.ui.unit.dp
import io.github.samolego.canta.generated.resources.Res
import io.github.samolego.canta.generated.resources.badge_info
import io.github.samolego.canta.generated.resources.logs
import io.github.samolego.canta.ui.navigation.Screen

/**
 * 应用页右上角那个「更多」。
 *
 * 三样：标记说明、「可卸/可停」标记的开关、日志。**设置、预设、冻结池、Google 服务都已撤掉**——
 * 它们各自有正经入口（设置从底栏「我的」进，预设从设置页进，冻结池从「我的」进，Google 服务
 * 在冻结池页里一键冻/解冻），放在这个下拉里等于同一页两处门。之前的「我的」也是同一个理由撤的。
 *
 * 那个开关留在这一格，是因为它管的就是这一页的列表：谁在列表上想看清"这台机器拿这个包有没有
 * 办法"，手就在这一格，不必为此跳去设置。出厂关着——见 [io.github.samolego.canta.data.proto.AppSettingsProto.showCapabilityBadges]。
 */
@Composable
fun MoreOptionsMenu(
        showMenu: Boolean,
        showBadgeInfoDialog: () -> Unit,
        navigateToPage: (route: String) -> Unit,
        onDismiss: () -> Unit,
        /** 「可卸 / 可停」那两枚标记现在开着没有：开着的菜单项右边打勾。 */
        capabilityBadgesOn: Boolean = false,
        onToggleCapabilityBadges: () -> Unit = {},
) {

    DropdownMenu(
            expanded = showMenu,
            onDismissRequest = onDismiss,
            modifier = Modifier.width(264.dp)
    ) {
        // Badge info dialog
        DropdownMenuItem(
                text = { Text(stringResource(Res.string.badge_info)) },
                leadingIcon = { Icon(Icons.Default.Info, contentDescription = null) },
                onClick = {
                    showBadgeInfoDialog()
                    onDismiss()
                }
        )

        // 能力徽标使用常驻开关样式，状态无需进出菜单反复确认。
        DropdownMenuItem(
                text = {
                    androidx.compose.foundation.layout.Column {
                        Text("可卸 / 可停标记", style = MaterialTheme.typography.bodyLarge)
                        Text(
                            "在应用列表显示操作能力",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                },
                leadingIcon = { Icon(Icons.Default.Label, contentDescription = null) },
                trailingIcon = {
                    Switch(checked = capabilityBadgesOn, onCheckedChange = null)
                },
                onClick = onToggleCapabilityBadges,
        )

        // Logs page
        DropdownMenuItem(
                text = { Text(stringResource(Res.string.logs)) },
                leadingIcon = { Icon(Icons.Default.ListAlt, contentDescription = null) },
                onClick = {
                    navigateToPage(Screen.Logs.route)
                    onDismiss()
                }
        )
    }
}
