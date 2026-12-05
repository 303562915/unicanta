package io.github.samolego.canta.ui.screen

import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Android
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.samolego.canta.core.CantaHandler
import io.github.samolego.canta.core.CantaPlatform
import io.github.samolego.canta.data.app.googleServiceApps
import io.github.samolego.canta.data.history.OperationKind
import io.github.samolego.canta.generated.resources.Res
import io.github.samolego.canta.generated.resources.google_services
import io.github.samolego.canta.generated.resources.other_frozen_add_home
import io.github.samolego.canta.generated.resources.other_frozen_desc
import io.github.samolego.canta.generated.resources.other_frozen_empty
import io.github.samolego.canta.generated.resources.other_frozen_thaw
import io.github.samolego.canta.generated.resources.other_frozen_thaw_all
import io.github.samolego.canta.generated.resources.other_frozen_title
import io.github.samolego.canta.ui.component.ScreenTopBar
import io.github.samolego.canta.ui.dialog.GoogleServicesDialog
import io.github.samolego.canta.ui.viewmodel.AppListViewModel
import io.github.samolego.canta.ui.viewmodel.SettingsViewModel
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource

/**
 * 「其他冻结」：这台设备上冻着、但**不在首页池子里**的包，加上 Google 服务那一组。
 *
 * 首页（底栏第一格）管的是用户自己选进去的应用；可冻结的来源不止那一个——别的工具冻的、
 * 锁屏自动冻的、Google 预设冻的，都会落在系统里而这个页面把它们收进来。每行两个动作：
 * 解冻，或者「加入首页」把它收进池子（之后就在首页管了）。
 *
 * 入口在「我的」页（`Screen.OtherFrozen`），不占底栏。
 */
@Composable
fun OtherFrozenScreen(
    handler: CantaHandler,
    platform: CantaPlatform,
    appListViewModel: AppListViewModel,
    settingsViewModel: SettingsViewModel,
    onNavigateBack: () -> Unit,
    onOpenApp: (String) -> Unit = {},
) {
    val scope = rememberCoroutineScope()

    val poolRaw by settingsViewModel.poolPackages.collectAsStateWithLifecycle()
    val pool = remember(poolRaw) {
        poolRaw.split(',').filter { it.isNotBlank() }.toSet()
    }

    var showGoogleServices by remember { mutableStateOf(false) }

    // 直接算：`appListViewModel.apps` 是 Compose state，重组时读到的就是最新一份。
    val apps = appListViewModel.apps
        .filter { it.isSuspended && !it.isUninstalled && it.packageName !in pool }
        .sortedBy { it.name }
    val googleNames = remember { googleServiceApps.mapTo(HashSet()) { it.packageName } }
    val googleApps = appListViewModel.apps.filter {
        !it.isUninstalled && it.packageName in googleNames
    }

    Column(modifier = Modifier.fillMaxSize()) {
        ScreenTopBar(
            onNavigateBack = onNavigateBack,
            title = stringResource(Res.string.other_frozen_title),
            actions = {
                // Google 服务那一组预设：冻/停都从这一个对话框发起，和原来的入口同一个实现。
                TextButton(onClick = { showGoogleServices = true }) {
                    Text(stringResource(Res.string.google_services))
                }
                TextButton(
                    onClick = {
                        scope.launch {
                            appListViewModel.applySuspended(apps.map { it.packageName }, suspended = false)
                        }
                    },
                    enabled = apps.isNotEmpty(),
                ) {
                    Text(stringResource(Res.string.other_frozen_thaw_all))
                }
            },
        )

        Text(
            text = stringResource(Res.string.other_frozen_desc),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
        )

        if (apps.isEmpty()) {
            Text(
                text = stringResource(Res.string.other_frozen_empty),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 24.dp, vertical = 48.dp),
            )
        } else {
            LazyColumn(modifier = Modifier.fillMaxSize()) {
                items(apps, key = { it.packageName }) { app ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onOpenApp(app.packageName) }
                            .padding(horizontal = 16.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (app.icon != null) {
                            Image(
                                bitmap = app.icon,
                                contentDescription = app.name,
                                modifier = Modifier.size(40.dp),
                            )
                        } else {
                            Icon(
                                Icons.Default.Android,
                                contentDescription = app.name,
                                modifier = Modifier.size(40.dp),
                            )
                        }
                        Spacer(modifier = Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = app.name,
                                style = MaterialTheme.typography.bodyMedium,
                                maxLines = 1,
                            )
                            Text(
                                text = app.packageName,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                            )
                        }
                        TextButton(
                            onClick = {
                                scope.launch {
                                    appListViewModel.applySuspended(
                                        listOf(app.packageName),
                                        suspended = false,
                                    )
                                }
                            },
                        ) {
                            Text(stringResource(Res.string.other_frozen_thaw))
                        }
                        TextButton(
                            onClick = {
                                settingsViewModel.savePoolPackages((pool + app.packageName).toList())
                            },
                        ) {
                            Text(stringResource(Res.string.other_frozen_add_home))
                        }
                    }
                }
            }
        }
    }

    if (showGoogleServices) {
        GoogleServicesDialog(
            apps = googleApps,
            canSuspend = handler.supportsSuspending,
            onFreeze = { packages ->
                scope.launch { appListViewModel.applySuspended(packages, suspended = true) }
                showGoogleServices = false
            },
            onDisable = { packages ->
                // 「停用」走 disable-user：Google 组里那些不让 suspend 的包靠它。
                scope.launch { appListViewModel.applyPackages(packages, OperationKind.DISABLE) }
                showGoogleServices = false
            },
            onDismiss = { showGoogleServices = false },
        )
    }
}
