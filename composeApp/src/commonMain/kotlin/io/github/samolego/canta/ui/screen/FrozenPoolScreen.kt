package io.github.samolego.canta.ui.screen

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Android
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.samolego.canta.core.CantaHandler
import io.github.samolego.canta.core.CantaPlatform
import io.github.samolego.canta.data.app.AppInfo
import io.github.samolego.canta.data.app.googleServiceApps
import io.github.samolego.canta.generated.resources.Res
import io.github.samolego.canta.generated.resources.frozen_pool_copy
import io.github.samolego.canta.generated.resources.frozen_pool_description
import io.github.samolego.canta.generated.resources.frozen_pool_details
import io.github.samolego.canta.generated.resources.frozen_pool_empty
import io.github.samolego.canta.generated.resources.frozen_pool_frozen
import io.github.samolego.canta.generated.resources.frozen_pool_google_freeze
import io.github.samolego.canta.generated.resources.frozen_pool_google_thaw
import io.github.samolego.canta.generated.resources.frozen_pool_select
import io.github.samolego.canta.generated.resources.frozen_pool_select_done
import io.github.samolego.canta.generated.resources.frozen_pool_thaw
import io.github.samolego.canta.generated.resources.frozen_pool_thaw_all
import io.github.samolego.canta.generated.resources.frozen_pool_thaw_selected
import io.github.samolego.canta.generated.resources.frozen_pool_thawed
import io.github.samolego.canta.generated.resources.tab_frozen
import io.github.samolego.canta.ui.AppSort
import io.github.samolego.canta.ui.comparator
import io.github.samolego.canta.ui.component.ScreenTopBar
import io.github.samolego.canta.ui.viewmodel.AppListViewModel
import io.github.samolego.canta.ui.viewmodel.SettingsViewModel
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.getString
import org.jetbrains.compose.resources.stringResource

/** 一格冻结应用：图标 48dp，下面一行名字，和 Hail 的 `item_home` 一个形状。 */
private val TILE_MIN_WIDTH = 96.dp

/**
 * 冻结池：只收被 suspend（暂停）的包，按 Hail 的首页那套操作来：
 *
 *  - **点一下** = 解冻这个包（不是进详情页）；
 *  - **长按** = 一页小菜单（解冻 / 应用详情 / 复制包名）；
 *  - **多选**：顶栏「多选」打开后，点格子是选中而不是解冻；长按已选格子 = 解冻选中；
 *  - **右下角按钮**：平时 = 全部解冻，多选时 = 解冻选中。
 *
 * 和 Hail 的差别只在没有标签/白名单/延迟冻结这些它自己的产品线；解冻、多选、全选的行为是对齐的。
 */
@OptIn(ExperimentalFoundationApi::class)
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

    var sort by remember { mutableStateOf(AppSort.NAME) }
    var sortMenu by remember { mutableStateOf(false) }
    var multiSelect by remember { mutableStateOf(false) }
    var menuFor by remember { mutableStateOf<String?>(null) }
    val selected = remember { mutableStateListOf<String>() }

    val frozen by remember {
        derivedStateOf {
            appListViewModel.apps
                .filter { it.isSuspended && !it.isUninstalled }
                .sortedWith(sort.comparator())
        }
    }
    val googlePackages = remember { googleServiceApps.mapTo(HashSet()) { it.packageName } }

    fun thaw(packages: List<String>) {
        if (packages.isEmpty()) return
        scope.launch {
            val done = appListViewModel.applySuspended(packages, suspended = false)
            if (done > 0) platform.showMessage(getString(Res.string.frozen_pool_thawed, done))
            selected.clear()
        }
    }

    /** 把设备上还装着的 Google 组整组冻上；冻结后它们会出现在下面这个池子里。 */
    fun freezeGoogleGroup() {
        val google = appListViewModel.apps
            .filter { !it.isUninstalled && it.packageName in googlePackages }
            .map { it.packageName }
        scope.launch {
            if (google.isEmpty()) {
                platform.showMessage(getString(Res.string.frozen_pool_empty))
                return@launch
            }
            val done = appListViewModel.applySuspended(google, suspended = true)
            if (done > 0) platform.showMessage(getString(Res.string.frozen_pool_frozen, done))
        }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        ScreenTopBar(
            onNavigateBack = onNavigateBack,
            title = stringResource(Res.string.tab_frozen),
            actions = {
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
                TextButton(
                    onClick = {
                        multiSelect = !multiSelect
                        if (!multiSelect) selected.clear()
                    },
                ) {
                    Text(
                        stringResource(
                            if (multiSelect) Res.string.frozen_pool_select_done else Res.string.frozen_pool_select
                        )
                    )
                }
            },
        )

        Text(
            text = stringResource(Res.string.frozen_pool_description),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
        )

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
                LazyVerticalGrid(
                    columns = GridCells.Adaptive(TILE_MIN_WIDTH),
                    contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 8.dp, bottom = 96.dp),
                    modifier = Modifier.fillMaxSize(),
                ) {
                    items(frozen, key = { it.packageName }) { app ->
                        Box(Modifier.animateItem()) {
                            FrozenTile(
                                app = app,
                                checked = app.packageName in selected,
                                onClick = {
                                    if (multiSelect) {
                                        if (app.packageName in selected) {
                                            selected.remove(app.packageName)
                                        } else {
                                            selected.add(app.packageName)
                                        }
                                    } else {
                                        thaw(listOf(app.packageName))
                                    }
                                },
                                onLongClick = {
                                    if (multiSelect && app.packageName in selected) {
                                        thaw(selected.toList())
                                    } else {
                                        menuFor = app.packageName
                                    }
                                },
                                menuExpanded = menuFor == app.packageName,
                                onMenuDismiss = { menuFor = null },
                                onThaw = {
                                    menuFor = null
                                    thaw(listOf(app.packageName))
                                },
                                onDetails = {
                                    menuFor = null
                                    onOpenApp(app.packageName)
                                },
                                onCopy = {
                                    menuFor = null
                                    platform.copyToClipboard(app.packageName)
                                },
                            )
                        }
                    }
                }

                Surface(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .navigationBarsPadding()
                        .padding(horizontal = 8.dp, vertical = 8.dp),
                    shape = MaterialTheme.shapes.large,
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    tonalElevation = 3.dp,
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp),
                        horizontalArrangement = Arrangement.spacedBy(2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        // 全部解冻 / 多选时解冻选中；后面两颗是 Google 组自己的批量开关。
                        TextButton(
                            onClick = {
                                if (multiSelect) thaw(selected.toList()) else thaw(frozen.map { it.packageName })
                            },
                        ) {
                            Text(
                                if (multiSelect) {
                                    stringResource(Res.string.frozen_pool_thaw_selected) + " (${selected.size})"
                                } else {
                                    stringResource(Res.string.frozen_pool_thaw_all)
                                }
                            )
                        }
                        TextButton(
                            onClick = {
                                thaw(
                                    frozen.filter { it.packageName in googlePackages }.map { it.packageName }
                                )
                            },
                            enabled = frozen.any { it.packageName in googlePackages },
                        ) {
                            Text(stringResource(Res.string.frozen_pool_google_thaw))
                        }
                        TextButton(
                            onClick = { freezeGoogleGroup() },
                            enabled = handler.supportsSuspending,
                        ) {
                            Text(stringResource(Res.string.frozen_pool_google_freeze))
                        }
                    }
                }
            }
        }
    }
}

/** 一格：图标 + 名称；长按弹小菜单。选中时底色高亮（多选模式）。 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun FrozenTile(
    app: AppInfo,
    checked: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    menuExpanded: Boolean,
    onMenuDismiss: () -> Unit,
    onThaw: () -> Unit,
    onDetails: () -> Unit,
    onCopy: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    Box {
        Column(
            modifier = Modifier
                .combinedClickable(onClick = onClick, onLongClick = onLongClick)
                .clip(RoundedCornerShape(16.dp))
                .background(if (checked) scheme.primaryContainer else Color.Transparent)
                .padding(horizontal = 6.dp, vertical = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            if (app.icon != null) {
                // 冻着的图标按 Hail 的画法压暗：一眼能看出这一格现在是停着的。
                Image(
                    bitmap = app.icon,
                    contentDescription = app.name,
                    alpha = 0.45f,
                    modifier = Modifier.size(48.dp),
                )
            } else {
                Icon(
                    Icons.Default.Android,
                    contentDescription = app.name,
                    tint = scheme.onSurfaceVariant.copy(alpha = 0.45f),
                    modifier = Modifier.size(48.dp),
                )
            }
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = app.name,
                style = MaterialTheme.typography.bodySmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center,
            )
        }
        DropdownMenu(expanded = menuExpanded, onDismissRequest = onMenuDismiss) {
            DropdownMenuItem(
                text = { Text(stringResource(Res.string.frozen_pool_thaw)) },
                onClick = onThaw,
            )
            DropdownMenuItem(
                text = { Text(stringResource(Res.string.frozen_pool_details)) },
                onClick = onDetails,
            )
            DropdownMenuItem(
                text = { Text(stringResource(Res.string.frozen_pool_copy)) },
                onClick = onCopy,
            )
        }
    }
}
