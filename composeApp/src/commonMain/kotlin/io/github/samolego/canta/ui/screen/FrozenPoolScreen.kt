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
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.ScrollableTabRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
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
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.samolego.canta.core.CantaHandler
import io.github.samolego.canta.core.CantaPlatform
import io.github.samolego.canta.data.app.AppInfo
import io.github.samolego.canta.data.app.PoolTag
import io.github.samolego.canta.data.app.decodePoolTags
import io.github.samolego.canta.data.app.encodePoolTags
import io.github.samolego.canta.data.app.googleServiceApps
import io.github.samolego.canta.data.app.labelsOf
import io.github.samolego.canta.data.app.withPackage
import io.github.samolego.canta.data.app.withoutPackage
import io.github.samolego.canta.data.app.withoutPackageEverywhere
import io.github.samolego.canta.generated.resources.Res
import io.github.samolego.canta.generated.resources.frozen_pool_add
import io.github.samolego.canta.generated.resources.frozen_pool_copy
import io.github.samolego.canta.generated.resources.frozen_pool_description
import io.github.samolego.canta.generated.resources.frozen_pool_details
import io.github.samolego.canta.generated.resources.frozen_pool_empty
import io.github.samolego.canta.generated.resources.frozen_pool_freeze
import io.github.samolego.canta.generated.resources.frozen_pool_freeze_all
import io.github.samolego.canta.generated.resources.frozen_pool_frozen
import io.github.samolego.canta.generated.resources.frozen_pool_google_freeze
import io.github.samolego.canta.generated.resources.frozen_pool_google_thaw
import io.github.samolego.canta.generated.resources.frozen_pool_remove
import io.github.samolego.canta.generated.resources.frozen_pool_defer_minutes
import io.github.samolego.canta.generated.resources.frozen_pool_deferred
import io.github.samolego.canta.generated.resources.frozen_pool_new_tag
import io.github.samolego.canta.generated.resources.frozen_pool_tags
import io.github.samolego.canta.generated.resources.frozen_pool_all
import io.github.samolego.canta.generated.resources.frozen_pool_defer_failed
import io.github.samolego.canta.generated.resources.frozen_pool_whitelist_add
import io.github.samolego.canta.generated.resources.frozen_pool_whitelist_remove
import io.github.samolego.canta.generated.resources.cancel
import io.github.samolego.canta.generated.resources.ok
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
import io.github.samolego.canta.ui.dialog.FrozenPoolPickerDialog
import io.github.samolego.canta.ui.dialog.TagPickerDialog
import io.github.samolego.canta.ui.viewmodel.AppListViewModel
import io.github.samolego.canta.ui.viewmodel.SettingsViewModel
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.getString
import org.jetbrains.compose.resources.stringResource

/** 一格冻结应用：图标 48dp，下面一行名字，和 Hail 的 `item_home` 一个形状。 */
private val TILE_MIN_WIDTH = 96.dp

/**
 * 冻结池：池子里是**用户自己选来管理的应用**（与 Hail 的首页同一套模型），不是"系统里当前
 * suspend 的"那一堆——后者只是结果，会随锁屏自动冻结、别的工具、系统策略自己变。
 *
 *  - **点一下** = 切换：冻着的解冻，没冻的冻结；
 *  - **长按** = 菜单（冻结/解冻、加入/移出池子、应用详情、复制包名）；
 *  - **顶栏「添加」** = 从这台设备装着的应用里挑几个摆进池子；
 *  - **多选**：点格子选中，长按已选 = 批量切换；
 *  - **底部**：全部冻结 / 全部解冻 / Google 冻结 / Google 解冻。
 *
 * 现有的 suspend 状态也会显示进来（别的工具冻上的、锁屏自动冻的），点一下就能解冻；但它们不
 * 自动成为池子成员，直到用户用「添加」把它们收进来。
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun FrozenPoolScreen(
    handler: CantaHandler,
    platform: CantaPlatform,
    appListViewModel: AppListViewModel,
    settingsViewModel: SettingsViewModel,
    onOpenApp: (String) -> Unit = {},
    /** null = 这一页是底栏自己的一格，顶栏不画返回箭头（见 [ScreenTopBar]）。 */
    onNavigateBack: (() -> Unit)? = null,
) {
    val scope = rememberCoroutineScope()

    var sort by remember { mutableStateOf(AppSort.NAME) }
    var sortMenu by remember { mutableStateOf(false) }
    var multiSelect by remember { mutableStateOf(false) }
    var menuFor by remember { mutableStateOf<String?>(null) }
    var showPicker by remember { mutableStateOf(false) }
    val selected = remember { mutableStateListOf<String>() }

    val poolRaw by settingsViewModel.poolPackages.collectAsStateWithLifecycle()
    val pool = remember(poolRaw) {
        poolRaw.split(',').filter { it.isNotBlank() }.toSet()
    }
    val tagsRaw by settingsViewModel.poolTags.collectAsStateWithLifecycle()
    val tags = remember(tagsRaw) { decodePoolTags(tagsRaw) }
    val whitelistRaw by settingsViewModel.poolWhitelist.collectAsStateWithLifecycle()
    val whitelist = remember(whitelistRaw) {
        whitelistRaw.split(',').filter { it.isNotBlank() }.toSet()
    }
    var activeTag by remember { mutableStateOf<String?>(null) }
    var tagTarget by remember { mutableStateOf<String?>(null) }
    var newTagDialog by remember { mutableStateOf(false) }

    val shown by remember(pool, sort, activeTag, tags) {
        derivedStateOf {
            val tagPackages = activeTag?.let { name ->
                tags.firstOrNull { it.name == name }?.packages?.toSet()
            }
            appListViewModel.apps
                .filter { !it.isUninstalled && (it.packageName in pool || it.isSuspended) }
                .filter { tagPackages == null || it.packageName in tagPackages }
                .sortedWith(sort.comparator())
        }
    }
    val googlePackages = remember { googleServiceApps.mapTo(HashSet()) { it.packageName } }

    fun toggle(packages: List<String>, freeze: Boolean) {
        if (packages.isEmpty()) return
        // 解冻/冻结是先撤掉还没触发的延迟冻结：用户手动改主意了，闹钟就不该再把它冻上。
        packages.forEach { platform.cancelDeferredFreeze(it) }
        scope.launch {
            val done = appListViewModel.applySuspended(packages, suspended = freeze)
            if (done > 0) {
                platform.showMessage(
                    getString(
                        if (freeze) Res.string.frozen_pool_frozen else Res.string.frozen_pool_thawed,
                        done,
                    )
                )
            }
            selected.clear()
        }
    }

    fun addToPool(packages: List<String>) {
        if (packages.isEmpty()) return
        settingsViewModel.savePoolPackages((pool + packages).toList())
        showPicker = false
    }

    fun removeFromPool(packageName: String) {
        settingsViewModel.savePoolPackages((pool - packageName).toList())
        // 移出池子就一并摘掉它在所有标签里的归属，不然重新加回来会静默继承旧标签。
        settingsViewModel.savePoolTags(encodePoolTags(tags.withoutPackageEverywhere(packageName)))
        platform.cancelDeferredFreeze(packageName)
        if (packageName in selected) selected.remove(packageName)
    }

    Column(modifier = Modifier.fillMaxSize()) {
        ScreenTopBar(
            onNavigateBack = onNavigateBack,
            title = stringResource(Res.string.tab_frozen),
            actions = {
                TextButton(onClick = { showPicker = true }) {
                    Text(stringResource(Res.string.frozen_pool_add))
                }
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

        // 标签分页：和 Hail 一样是顶部 Tab（全部 / 各标签），点一个只看那一组。
        ScrollableTabRow(
            selectedTabIndex = tags.indexOfFirst { it.name == activeTag } + 1,
            edgePadding = 12.dp,
        ) {
            Tab(
                selected = activeTag == null,
                onClick = { activeTag = null },
                text = { Text(stringResource(Res.string.frozen_pool_all)) },
            )
            tags.forEach { tag ->
                Tab(
                    selected = activeTag == tag.name,
                    onClick = { activeTag = tag.name },
                    text = { Text(tag.name) },
                )
            }
            Tab(
                selected = false,
                onClick = { newTagDialog = true },
                text = { Text("＋") },
            )
        }

        if (shown.isEmpty()) {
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
                    items(shown, key = { it.packageName }) { app ->
                        Box(Modifier.animateItem()) {
                            FrozenTile(
                                app = app,
                                checked = app.packageName in selected,
                                inPool = app.packageName in pool,
                                onClick = {
                                    if (multiSelect) {
                                        if (app.packageName in selected) {
                                            selected.remove(app.packageName)
                                        } else {
                                            selected.add(app.packageName)
                                        }
                                    } else {
                                        // Hail 的首页：点一下 = 启动应用；冻着的先解冻再启动。
                                        scope.launch {
                                            if (app.isSuspended) {
                                                appListViewModel.applySuspended(
                                                    listOf(app.packageName),
                                                    suspended = false,
                                                )
                                            }
                                            platform.launchApp(app.packageName)
                                        }
                                    }
                                },
                                onLongClick = {
                                    if (multiSelect && app.packageName in selected) {
                                        // 多选时按当前状态决定方向：有冻着的一律先解冻，否则全部冻结。
                                        val pick = selected.toList()
                                        val anyFrozen = pick.any { pkg ->
                                            appListViewModel.apps.firstOrNull { it.packageName == pkg }?.isSuspended == true
                                        }
                                        toggle(pick, !anyFrozen)
                                    } else {
                                        menuFor = app.packageName
                                    }
                                },
                                menuExpanded = menuFor == app.packageName,
                                onMenuDismiss = { menuFor = null },
                                onToggle = {
                                    menuFor = null
                                    toggle(listOf(app.packageName), !app.isSuspended)
                                },
                                onPoolToggle = {
                                    menuFor = null
                                    if (app.packageName in pool) removeFromPool(app.packageName) else addToPool(listOf(app.packageName))
                                },
                                inWhitelist = app.packageName in whitelist,
                                onWhitelistToggle = {
                                    menuFor = null
                                    settingsViewModel.savePoolWhitelist(
                                        if (app.packageName in whitelist) {
                                            (whitelist - app.packageName).toList()
                                        } else {
                                            (whitelist + app.packageName).toList()
                                        }
                                    )
                                },
                                onTags = {
                                    menuFor = null
                                    tagTarget = app.packageName
                                },
                                onDefer = { minutes ->
                                    menuFor = null
                                    val scheduled = platform.scheduleDeferredFreeze(app.packageName, minutes)
                                    scope.launch {
                                        if (scheduled) {
                                            platform.showMessage(
                                                getString(Res.string.frozen_pool_deferred, minutes)
                                            )
                                        } else {
                                            platform.showMessage(getString(Res.string.frozen_pool_defer_failed))
                                        }
                                    }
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
                        modifier = Modifier.padding(horizontal = 2.dp, vertical = 2.dp),
                        horizontalArrangement = Arrangement.spacedBy(0.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        val label = MaterialTheme.typography.labelMedium
                        TextButton(
                            onClick = {
                                if (multiSelect) {
                                    toggle(selected.toList(), freeze = true)
                                } else {
                                    toggle(
                                        shown.filter { !it.isSuspended && it.packageName !in whitelist }
                                            .map { it.packageName },
                                        freeze = true,
                                    )
                                }
                            },
                            enabled = handler.supportsSuspending &&
                                if (multiSelect) selected.isNotEmpty() else shown.any { !it.isSuspended },
                        ) {
                            Text(
                                stringResource(
                                    if (multiSelect) Res.string.frozen_pool_freeze
                                    else Res.string.frozen_pool_freeze_all
                                ),
                                style = label,
                            )
                        }
                        TextButton(
                            onClick = {
                                if (multiSelect) {
                                    toggle(selected.toList(), freeze = false)
                                } else {
                                    toggle(shown.filter { it.isSuspended }.map { it.packageName }, freeze = false)
                                }
                            },
                            enabled = if (multiSelect) selected.isNotEmpty() else shown.any { it.isSuspended },
                        ) {
                            Text(
                                stringResource(
                                    if (multiSelect) Res.string.frozen_pool_thaw_selected else Res.string.frozen_pool_thaw_all
                                ),
                                style = label,
                            )
                        }
                        TextButton(
                            onClick = {
                                toggle(
                                    shown.filter { it.packageName in googlePackages }.map { it.packageName },
                                    freeze = true,
                                )
                            },
                            enabled = handler.supportsSuspending && shown.any { it.packageName in googlePackages },
                        ) {
                            Text(stringResource(Res.string.frozen_pool_google_freeze), style = label)
                        }
                        TextButton(
                            onClick = {
                                toggle(
                                    shown.filter { it.packageName in googlePackages }.map { it.packageName },
                                    freeze = false,
                                )
                            },
                            enabled = shown.any { it.packageName in googlePackages },
                        ) {
                            Text(stringResource(Res.string.frozen_pool_google_thaw), style = label)
                        }
                    }
                }
            }
        }
    }

    if (showPicker) {
        FrozenPoolPickerDialog(
            apps = appListViewModel.apps.filter { !it.isUninstalled && it.packageName !in pool },
            onAdd = ::addToPool,
            onDismiss = { showPicker = false },
        )
    }

    // 给某个包挑标签：确定时按勾选结果重写它在各标签里的归属；新建的标签同时挂到这个包上。
    val tagPkg = tagTarget
    if (tagPkg != null) {
        TagPickerDialog(
            allTags = tags.map { it.name },
            selected = tags.labelsOf(tagPkg).toSet(),
            onConfirm = { picked ->
                var next = tags
                tags.forEach { tag ->
                    next = if (tag.name in picked) {
                        next.withPackage(tag.name, tagPkg)
                    } else {
                        next.withoutPackage(tag.name, tagPkg)
                    }
                }
                settingsViewModel.savePoolTags(encodePoolTags(next))
            },
            onCreateTag = { name ->
                settingsViewModel.savePoolTags(encodePoolTags(tags + PoolTag(name, listOf(tagPkg))))
            },
            onDismiss = { tagTarget = null },
        )
    }

    // 新建一个空标签（顶栏那个「＋」）：先建出来，再给包挂上去。
    if (newTagDialog) {
        var name by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { newTagDialog = false },
            title = { Text(stringResource(Res.string.frozen_pool_new_tag)) },
            text = {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    singleLine = true,
                    placeholder = { Text(stringResource(Res.string.frozen_pool_new_tag)) },
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val trimmed = name.trim()
                        // 重名不新建：标签名是唯一键，重复会让 chip 与分组都对不上。
                        if (trimmed.isNotEmpty() && tags.none { it.name == trimmed }) {
                            settingsViewModel.savePoolTags(encodePoolTags(tags + PoolTag(trimmed)))
                            newTagDialog = false
                        }
                    },
                ) { Text(stringResource(Res.string.ok)) }
            },
            dismissButton = {
                TextButton(onClick = { newTagDialog = false }) {
                    Text(stringResource(Res.string.cancel))
                }
            },
        )
    }
}

/** 一格：图标 + 名称；长按弹小菜单。选中时底色高亮（多选模式）。 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun FrozenTile(
    app: AppInfo,
    checked: Boolean,
    inPool: Boolean,
    inWhitelist: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    menuExpanded: Boolean,
    onMenuDismiss: () -> Unit,
    onToggle: () -> Unit,
    onPoolToggle: () -> Unit,
    onWhitelistToggle: () -> Unit,
    onTags: () -> Unit,
    onDefer: (Int) -> Unit,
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
                    alpha = if (app.isSuspended) 0.45f else 1f,
                    modifier = Modifier.size(48.dp),
                )
            } else {
                Icon(
                    Icons.Default.Android,
                    contentDescription = app.name,
                    tint = scheme.onSurfaceVariant.copy(alpha = if (app.isSuspended) 0.45f else 1f),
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
                text = {
                    Text(
                        stringResource(
                            if (app.isSuspended) Res.string.frozen_pool_thaw else Res.string.frozen_pool_freeze
                        )
                    )
                },
                onClick = onToggle,
            )
            DropdownMenuItem(
                text = {
                    Text(
                        stringResource(
                            if (inPool) Res.string.frozen_pool_remove else Res.string.frozen_pool_add
                        )
                    )
                },
                onClick = onPoolToggle,
            )
            DropdownMenuItem(
                text = { Text(stringResource(Res.string.frozen_pool_tags)) },
                onClick = onTags,
            )
            DropdownMenuItem(
                text = {
                    Text(
                        stringResource(
                            if (inWhitelist) Res.string.frozen_pool_whitelist_remove
                            else Res.string.frozen_pool_whitelist_add
                        )
                    )
                },
                onClick = onWhitelistToggle,
            )
            // 延迟冻结：到点由 AlarmManager 的广播醒来执行 suspend。
            listOf(5, 15, 30, 60).forEach { minutes ->
                DropdownMenuItem(
                    text = { Text(stringResource(Res.string.frozen_pool_defer_minutes, minutes)) },
                    onClick = { onDefer(minutes) },
                )
            }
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
