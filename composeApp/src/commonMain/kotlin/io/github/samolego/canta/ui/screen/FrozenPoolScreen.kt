package io.github.samolego.canta.ui.screen

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import io.github.samolego.canta.core.CantaHandler
import io.github.samolego.canta.core.CantaPlatform
import io.github.samolego.canta.generated.resources.Res
import io.github.samolego.canta.generated.resources.frozen_pool_description
import io.github.samolego.canta.generated.resources.frozen_pool_empty
import io.github.samolego.canta.generated.resources.frozen_pool_thaw_all
import io.github.samolego.canta.generated.resources.frozen_pool_thaw_selected
import io.github.samolego.canta.generated.resources.frozen_pool_thawed
import io.github.samolego.canta.generated.resources.tab_frozen
import io.github.samolego.canta.ui.AppSort
import io.github.samolego.canta.ui.AppsType
import io.github.samolego.canta.ui.component.AppList
import io.github.samolego.canta.ui.component.ScreenTopBar
import io.github.samolego.canta.ui.viewmodel.AppListViewModel
import io.github.samolego.canta.ui.viewmodel.SettingsViewModel
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.getString
import org.jetbrains.compose.resources.stringResource

/**
 * 冻结池：只收被 suspend（暂停）的包，一页里勾选解冻。
 *
 * 和「已停用」那一格的分工：那一格收「停用 + 冻结」，因为对用户来说都是"停着"；这一页只收
 * 冻结——图标还在桌面、点开提示暂停的那种，恢复动作是 unsuspend 而不是 enable。hover 不存在的
 * 概念，这里说的是它和 Hail 那种"冻结列表"对齐的部分：多选、全选、一键全部解冻。
 *
 * @param onOpenApp 点一行去哪（通常是这个包的详情页）。
 * @param onNavigateBack 二级页的返回。
 */
@Composable
fun FrozenPoolScreen(
    handler: CantaHandler,
    platform: CantaPlatform,
    appListViewModel: AppListViewModel,
    settingsViewModel: SettingsViewModel,
    onOpenApp: (String) -> Unit = {},
    onNavigateBack: () -> Unit,
) {
    val scope = rememberCoroutineScope()

    // 排列方式：默认按名称（和原版一致），另外可以按包名、或者把 Google 服务顶到最上面。
    var sort by remember { mutableStateOf(AppSort.NAME) }
    var sortMenu by remember { mutableStateOf(false) }

    val frozen by remember {
        derivedStateOf { appListViewModel.apps.filter { it.isSuspended } }
    }
    val selectedFrozen by remember {
        derivedStateOf {
            val frozenNames = frozen.mapTo(HashSet()) { it.packageName }
            appListViewModel.selectedApps.filter { it in frozenNames }
        }
    }

    /** 解冻一组包；成功几个说几个，失败的由列表自己留在原地并进记录。 */
    fun thaw(packages: List<String>) {
        if (packages.isEmpty()) return
        scope.launch {
            val done = appListViewModel.applySuspended(packages, suspended = false)
            if (done > 0) platform.showMessage(getString(Res.string.frozen_pool_thawed, done))
        }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        ScreenTopBar(
            onNavigateBack = onNavigateBack,
            title = stringResource(Res.string.tab_frozen),
        )

        Row(
            modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = stringResource(Res.string.frozen_pool_description),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f).padding(vertical = 8.dp),
            )
            // 排序切换：和 Hail 的排序菜单一个意思，只是选项换成这一页用得上的三种。
            Box {
                TextButton(onClick = { sortMenu = true }) {
                    Text(stringResource(sort.label))
                }
                DropdownMenu(expanded = sortMenu, onDismissRequest = { sortMenu = false }) {
                    AppSort.entries.forEach { option ->
                        DropdownMenuItem(
                            text = { Text(stringResource(option.label)) },
                            onClick = {
                                sort = option
                                sortMenu = false
                            },
                        )
                    }
                }
            }
        }

        if (frozen.isEmpty()) {
            Text(
                text = stringResource(Res.string.frozen_pool_empty),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 48.dp),
            )
        } else {
            Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                AppList(
                    appType = AppsType.FROZEN,
                    appListModel = appListViewModel,
                    settingsViewModel = settingsViewModel,
                    platform = platform,
                    handler = handler,
                    onOpenAppPage = onOpenApp,
                    sort = sort,
                )
                // 底部条浮在列表上：和主页面那颗 FAB 同一个位置，列表底部已经留了 96dp 的位。
                Surface(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .navigationBarsPadding()
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                    shape = MaterialTheme.shapes.large,
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    tonalElevation = 3.dp,
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        TextButton(onClick = { thaw(frozen.map { it.packageName }) }) {
                            Text(stringResource(Res.string.frozen_pool_thaw_all))
                        }
                        Button(
                            onClick = { thaw(selectedFrozen) },
                            enabled = selectedFrozen.isNotEmpty(),
                        ) {
                            Text(
                                stringResource(Res.string.frozen_pool_thaw_selected) +
                                    " (${selectedFrozen.size})"
                            )
                        }
                    }
                }
            }
        }
    }
}
