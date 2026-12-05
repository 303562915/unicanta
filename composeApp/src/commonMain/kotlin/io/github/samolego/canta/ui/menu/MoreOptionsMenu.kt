package io.github.samolego.canta.ui.menu

import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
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
import io.github.samolego.canta.generated.resources.google_services
import io.github.samolego.canta.generated.resources.logs
import io.github.samolego.canta.generated.resources.tab_frozen
import io.github.samolego.canta.ui.navigation.Screen

/**
 * 应用页右上角那个「更多」。
 *
 * 五样：标记说明、「可卸/可停」标记的开关、冻结池、Google 服务、日志。**设置与预设都已撤掉**——
 * 它们各自有正经入口（设置从底栏「我的」进，预设从设置页进），放在这个下拉里等于同一页两处门。
 * 之前的「我的」也是同一个理由撤的。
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
        /** 「Google 服务」预设：一页里把那一组包冻掉或停掉。 */
        onOpenGoogleServices: () -> Unit = {},
        /** 「冻结池」：池子成员与设备上冻着的包都在那一页，点一下冻结/解冻。 */
        onOpenFrozenPool: () -> Unit = {},
) {

    DropdownMenu(
            expanded = showMenu,
            onDismissRequest = onDismiss,
            modifier = Modifier.width(200.dp)
    ) {
        // Badge info dialog
        DropdownMenuItem(
                text = { Text(stringResource(Res.string.badge_info)) },
                onClick = {
                    showBadgeInfoDialog()
                    onDismiss()
                }
        )

        // 「可卸 / 可停」标记：一个开关项，选中就带一枚勾。点完就关菜单——它管的是背后的列表，
        // 关上才看得见列表变成什么样。
        val check: (@Composable () -> Unit)? = if (capabilityBadgesOn) {
            { Icon(Icons.Default.Check, contentDescription = null) }
        } else {
            null
        }
        DropdownMenuItem(
                text = { Text("可卸 / 可停标记") },
                trailingIcon = check,
                onClick = {
                    onToggleCapabilityBadges()
                    onDismiss()
                }
        )

        // 「冻结池」：池子成员与设备上冻着的应用都在那一页（和 Hail 首页一样点一下冻结/解冻），
        // 原先的「其他冻结」页已并入它，不再有第二个入口。
        DropdownMenuItem(
                text = { Text(stringResource(Res.string.tab_frozen)) },
                onClick = {
                    onOpenFrozenPool()
                    onDismiss()
                }
        )

        // 「Google 服务」预设：一次冻结或停用 Google 那一组包；对话框挂在列表页的状态上。
        DropdownMenuItem(
                text = { Text(stringResource(Res.string.google_services)) },
                onClick = {
                    onOpenGoogleServices()
                    onDismiss()
                }
        )

        // Logs page
        DropdownMenuItem(
                text = { Text(stringResource(Res.string.logs)) },
                onClick = {
                    navigateToPage(Screen.Logs.route)
                    onDismiss()
                }
        )
    }
}
