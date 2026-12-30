package io.github.samolego.canta.ui.screen

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Android
import androidx.compose.material.icons.rounded.AcUnit
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.WbSunny
import androidx.compose.material3.Checkbox
import io.github.samolego.canta.ui.component.GlassDropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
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
import io.github.samolego.canta.data.app.matchesSearch
import io.github.samolego.canta.data.app.withPackage
import io.github.samolego.canta.data.app.withoutPackage
import io.github.samolego.canta.data.app.withoutPackageEverywhere
import io.github.samolego.canta.data.history.OperationKind
import io.github.samolego.canta.generated.resources.Res
import io.github.samolego.canta.generated.resources.frozen_pool_add
import io.github.samolego.canta.generated.resources.frozen_pool_add_home
import io.github.samolego.canta.generated.resources.frozen_pool_all
import io.github.samolego.canta.generated.resources.frozen_pool_apps_empty
import io.github.samolego.canta.generated.resources.frozen_pool_copy
import io.github.samolego.canta.generated.resources.frozen_pool_defer_failed
import io.github.samolego.canta.generated.resources.frozen_pool_defer_minutes
import io.github.samolego.canta.generated.resources.frozen_pool_deferred
import io.github.samolego.canta.generated.resources.frozen_pool_details
import io.github.samolego.canta.generated.resources.frozen_pool_empty
import io.github.samolego.canta.generated.resources.frozen_pool_export
import io.github.samolego.canta.generated.resources.frozen_pool_extract_apk
import io.github.samolego.canta.generated.resources.frozen_pool_fab_close
import io.github.samolego.canta.generated.resources.frozen_pool_fab_open
import io.github.samolego.canta.generated.resources.frozen_pool_freeze
import io.github.samolego.canta.generated.resources.frozen_pool_freeze_all
import io.github.samolego.canta.generated.resources.frozen_pool_freeze_current
import io.github.samolego.canta.generated.resources.frozen_pool_frozen
import io.github.samolego.canta.generated.resources.frozen_pool_google_freeze
import io.github.samolego.canta.generated.resources.frozen_pool_google_thaw
import io.github.samolego.canta.generated.resources.frozen_pool_import
import io.github.samolego.canta.generated.resources.frozen_pool_pick_first
import io.github.samolego.canta.generated.resources.frozen_pool_pin
import io.github.samolego.canta.generated.resources.frozen_pool_remove
import io.github.samolego.canta.generated.resources.frozen_pool_search_empty
import io.github.samolego.canta.generated.resources.frozen_pool_select
import io.github.samolego.canta.generated.resources.frozen_pool_select_done
import io.github.samolego.canta.generated.resources.frozen_pool_selected_freeze
import io.github.samolego.canta.generated.resources.frozen_pool_selected_thaw
import io.github.samolego.canta.generated.resources.frozen_pool_tags
import io.github.samolego.canta.generated.resources.frozen_pool_thaw
import io.github.samolego.canta.generated.resources.frozen_pool_thaw_all
import io.github.samolego.canta.generated.resources.frozen_pool_thawed
import io.github.samolego.canta.generated.resources.frozen_pool_unpin
import io.github.samolego.canta.generated.resources.frozen_pool_whitelist_add
import io.github.samolego.canta.generated.resources.frozen_pool_whitelist_remove
import io.github.samolego.canta.generated.resources.filter
import io.github.samolego.canta.generated.resources.filter_system_apps
import io.github.samolego.canta.generated.resources.filter_user_apps
import io.github.samolego.canta.generated.resources.more_options
import io.github.samolego.canta.generated.resources.records_action_reinstall
import io.github.samolego.canta.generated.resources.records_action_uninstall
import io.github.samolego.canta.generated.resources.search
import io.github.samolego.canta.generated.resources.sort_by
import io.github.samolego.canta.generated.resources.sort_install
import io.github.samolego.canta.generated.resources.sort_name
import io.github.samolego.canta.generated.resources.tab_apps
import io.github.samolego.canta.generated.resources.tab_frozen
import io.github.samolego.canta.generated.resources.tab_home
import io.github.samolego.canta.ui.component.BottomBarItem
import io.github.samolego.canta.ui.component.FloatingPillBar
import io.github.samolego.canta.ui.component.dockBackdrop
import io.github.samolego.canta.ui.component.dockedBarInset
import io.github.samolego.canta.ui.component.floatingBarInset
import io.github.samolego.canta.ui.component.rememberDockBackdrop
import io.github.samolego.canta.ui.component.ScreenTopBar
import io.github.samolego.canta.ui.dialog.TagPickerDialog
import io.github.samolego.canta.ui.fl.FlBarButton
import io.github.samolego.canta.ui.fl.FlGlyphs
import io.github.samolego.canta.ui.fl.FlNavBarStyle
import io.github.samolego.canta.ui.fl.FlSearchField
import io.github.samolego.canta.ui.viewmodel.AppListViewModel
import io.github.samolego.canta.ui.viewmodel.SettingsViewModel
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.getString
import org.jetbrains.compose.resources.stringResource

/**
 * 冻结池：照 Hail（雹）的前两个页面来——「首页」和「应用」。
 *
 *  - **首页**：一张干净图标网格。点一下启动（冻着的先解冻再启动），长按弹菜单
 *    （冻结/解冻、加入/移出池子、标签、白名单、延迟冻结、应用详情、复制包名），底部一颗
 *    「冻结可见」按钮把当前这一页没冻着的（非白名单）一次性冻上。
 *  - **应用**：单列列表，每行一个勾选框，勾上 = 收进冻结池（Hail 的 Apps 页也是勾选加入）。
 *
 * 设备上冻着、但不在池子里的包也显示在首页里（图标压暗），所以不再单独有「其他冻结」页。
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun FrozenPoolScreen(
    handler: CantaHandler,
    platform: CantaPlatform,
    appListViewModel: AppListViewModel,
    settingsViewModel: SettingsViewModel,
    onOpenApp: (String) -> Unit = {},
    /** 顶栏返回箭头的出口：从应用页右上角菜单或「我的」页进来时给。 */
    onNavigateBack: (() -> Unit)? = null,
) {
    val scope = rememberCoroutineScope()

    // 两个页面：0 = 首页（图标网格），1 = 应用（勾选列表）。
    var tab by remember { mutableStateOf(0) }
    var menu by remember { mutableStateOf(false) }
    var multiSelect by remember { mutableStateOf(false) }
    var searchActive by remember { mutableStateOf(false) }
    var searchQuery by remember { mutableStateOf("") }
    // 点开搜索就聚焦：首页顶栏那条是这么做的，这一页跟同一套（否则还得再点一下输入框）。
    val searchFocus = remember { FocusRequester() }
    var menuFor by remember { mutableStateOf<String?>(null) }
    // 首页右下角折叠入口的展开状态（照帖子页的折叠 FAB）。
    var fabOpen by remember { mutableStateOf(false) }
    val selected = remember { mutableStateListOf<String>() }

    // 应用页（第二个页面）的筛选 / 排序 / 长按菜单，照 Hail 的 Apps 页。
    var appsMenuFor by remember { mutableStateOf<String?>(null) }
    var appsFilter by remember { mutableStateOf(0) } // 0=全部, 1=用户, 2=系统
    var appsSort by remember { mutableStateOf(0) } // 0=名称, 1=安装时间
    var filterMenu by remember { mutableStateOf(false) }
    var sortMenu by remember { mutableStateOf(false) }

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
    val pinnedRaw by settingsViewModel.poolPinned.collectAsStateWithLifecycle()
    val pinned = remember(pinnedRaw) {
        pinnedRaw.split(',').filter { it.isNotBlank() }.toSet()
    }
    // Google 服务那一组：快捷冻结/解冻的预设包。
    val googlePackages = remember { googleServiceApps.mapTo(HashSet()) { it.packageName } }
    // 底部底栏跟主底栏同一套外观：停靠/悬浮、液态玻璃、不透明度都从设置读。
    val dockedNavBar by settingsViewModel.dockedNavBar.collectAsStateWithLifecycle()
    val dockBackdrop = rememberDockBackdrop()
    val floatingSpace = if (dockedNavBar) 0.dp else floatingBarInset()
    var tagTarget by remember { mutableStateOf<String?>(null) }

    /**
     * 首页网格要画的东西。
     *
     * 搜索**跨整台设备**，不是只在池子里翻：原来这里先按「池成员或已冻结」过滤再匹配关键字，
     * 于是搜一个没进池子的应用永远零结果，看着就是「搜索没效果」。现在有关键字时先在全设备已安装里
     * 匹配，池成员 / 冻着的排在前面；没有关键字时才是原来的「池成员 + 设备上冻着的」。
     */
    val shown by remember(pool, pinned, searchQuery) {
        derivedStateOf {
            val q = searchQuery.trim()
            val installed = appListViewModel.apps.filter { !it.isUninstalled }
            if (q.isEmpty()) {
                installed
                    .filter { it.packageName in pool || it.isSuspended }
                    .sortedWith(
                        compareByDescending<AppInfo> { it.packageName in pinned }
                            .thenBy { it.name.lowercase() }
                    )
            } else {
                installed
                    .filter { it.matchesSearch(q) }
                    .sortedWith(
                        compareByDescending<AppInfo> { it.packageName in pool || it.isSuspended }
                            .thenByDescending { it.packageName in pinned }
                            .thenBy { it.name.lowercase() }
                    )
            }
        }
    }

    fun addToPool(packages: List<String>) {
        if (packages.isEmpty()) return
        // 用「组合里那份 + flow 当前值」的并集来算新名单：连着点两行加池子时，第二下不该基于
        // 上一帧的旧快照把第一下刚加进去的包冲掉；并集也保证 flow 还没发出首个值时不会把池子写空。
        val latest = settingsViewModel.poolPackages.value
            .split(',').filter { it.isNotBlank() }.toSet()
        settingsViewModel.savePoolPackages((pool + latest + packages).toList())
    }

    /**
     * 冻结 / 解冻。解冻时 [keepOnThaw] 让包**留在这一页**：
     *
     * 首页显示的是「池子成员 + 设备上冻着的包」，所以一个只是"设备上冻着、还没进池子"的包，
     * 一解冻就满足不了任何一个条件，会当场从网格里消失。用户要的是"解冻了也别走，就摆在这儿，
     * 下次还要接着冻"——所以解冻前先把它收进池子（池子就是这份"记得"的名单）。
     * 真要清掉它，长按菜单里那条「移出池子」还在，那才是明确的移除。
     */
    fun toggle(packages: List<String>, freeze: Boolean, keepOnThaw: Boolean = false) {
        if (packages.isEmpty()) return
        if (!freeze && keepOnThaw) {
            // 只收**真的冻着、会被这次解冻动到**的包：多选里只要有一个冻着就整批走解冻，
            // 那些从没冻过、也没进过池的包不该被顺手永久写进冻结池。
            val thawed = packages.filter { pkg ->
                appListViewModel.apps.firstOrNull { it.packageName == pkg }?.isSuspended == true
            }
            val missing = thawed.filter { it !in pool }
            if (missing.isNotEmpty()) addToPool(missing)
        }
        // 解冻/冻结先撤掉还没触发的延迟冻结：用户手动改主意了，闹钟就不该再把它冻上。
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

    fun removeFromPool(packageName: String) {
        val latest = settingsViewModel.poolPackages.value
            .split(',').filter { it.isNotBlank() }.toSet()
        settingsViewModel.savePoolPackages(((pool + latest) - packageName).toList())
        // 移出池子就一并摘掉它在所有标签里的归属，不然重新加回来会静默继承旧标签。
        settingsViewModel.savePoolTags(encodePoolTags(tags.withoutPackageEverywhere(packageName)))
        platform.cancelDeferredFreeze(packageName)
        if (packageName in selected) selected.remove(packageName)
    }

    // 搜索框一露出来就把焦点交过去（见上面 searchFocus 的说明）。
    LaunchedEffect(searchActive) {
        if (searchActive) {
            withFrameNanos { }
            searchFocus.requestFocus()
        }
    }

    val poolContent: @Composable ColumnScope.() -> Unit = {
        ScreenTopBar(
            onNavigateBack = onNavigateBack,
            title = stringResource(Res.string.tab_frozen),
            actions = {
                // 搜索：点图标展开/收起搜索框。
                FlBarButton(
                    glyph = if (searchActive) FlGlyphs.close else FlGlyphs.search,
                    contentDescription = stringResource(Res.string.search),
                    selected = searchActive,
                    onClick = {
                        searchActive = !searchActive
                        if (!searchActive) searchQuery = ""
                    },
                )
                if (tab == 0) {
                    FlBarButton(
                        glyph = FlGlyphs.check,
                        contentDescription = stringResource(
                            if (multiSelect) Res.string.frozen_pool_select_done else Res.string.frozen_pool_select
                        ),
                        selected = multiSelect,
                        onClick = {
                            multiSelect = !multiSelect
                            if (!multiSelect) selected.clear()
                        },
                    )
                    Box {
                        FlBarButton(
                            glyph = FlGlyphs.more,
                            contentDescription = stringResource(Res.string.more_options),
                            selected = menu,
                            onClick = { menu = !menu },
                        )
                        GlassDropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                            DropdownMenuItem(
                                text = { Text(stringResource(Res.string.frozen_pool_freeze_all)) },
                                onClick = {
                                    menu = false
                                    toggle(
                                        shown.filter { !it.isSuspended && it.packageName !in whitelist }
                                            .map { it.packageName },
                                        freeze = true,
                                    )
                                },
                            )
                            DropdownMenuItem(
                                text = { Text(stringResource(Res.string.frozen_pool_thaw_all)) },
                                onClick = {
                                    menu = false
                                    toggle(
                                        shown.filter { it.isSuspended }.map { it.packageName },
                                        freeze = false,
                                        keepOnThaw = true,
                                    )
                                },
                            )
                            DropdownMenuItem(
                                text = { Text(stringResource(Res.string.frozen_pool_export)) },
                                onClick = {
                                    menu = false
                                    val json = shown.joinToString(
                                        prefix = "[", postfix = "]", separator = ","
                                    ) { "\"${it.packageName}\"" }
                                    platform.copyToClipboard(json)
                                    // getString 是 suspend：点一下就要念资源，得进协程。
                                    scope.launch {
                                        platform.showMessage(getString(Res.string.frozen_pool_export))
                                    }
                                },
                            )
                            DropdownMenuItem(
                                text = { Text(stringResource(Res.string.frozen_pool_import)) },
                                onClick = {
                                    menu = false
                                    val text = platform.readClipboard()
                                    if (text != null) {
                                        val packages = text
                                            .split(',', '[', ']', '"', ' ', '\n', '\t')
                                            .map { it.trim() }
                                            .filter { it.isNotBlank() }
                                        val valid = packages.filter { pkg ->
                                            appListViewModel.apps.any { it.packageName == pkg && !it.isUninstalled }
                                        }
                                        if (valid.isNotEmpty()) addToPool(valid)
                                    }
                                },
                            )
                        }
                    }
                } else {
                    // 应用页：筛选 + 排序，照 Hail 的 Apps 页顶栏。
                    Box {
                        FlBarButton(
                            glyph = FlGlyphs.filter,
                            contentDescription = stringResource(Res.string.filter),
                            selected = filterMenu,
                            onClick = { filterMenu = !filterMenu },
                        )
                        GlassDropdownMenu(expanded = filterMenu, onDismissRequest = { filterMenu = false }) {
                            DropdownMenuItem(
                                text = { Text(stringResource(Res.string.frozen_pool_all)) },
                                onClick = { filterMenu = false; appsFilter = 0 },
                            )
                            DropdownMenuItem(
                                text = { Text(stringResource(Res.string.filter_user_apps)) },
                                onClick = { filterMenu = false; appsFilter = 1 },
                            )
                            DropdownMenuItem(
                                text = { Text(stringResource(Res.string.filter_system_apps)) },
                                onClick = { filterMenu = false; appsFilter = 2 },
                            )
                        }
                    }
                    Box {
                        FlBarButton(
                            glyph = FlGlyphs.sort,
                            contentDescription = stringResource(Res.string.sort_by),
                            selected = sortMenu,
                            onClick = { sortMenu = !sortMenu },
                        )
                        GlassDropdownMenu(expanded = sortMenu, onDismissRequest = { sortMenu = false }) {
                            DropdownMenuItem(
                                text = { Text(stringResource(Res.string.sort_name)) },
                                onClick = { sortMenu = false; appsSort = 0 },
                            )
                            DropdownMenuItem(
                                text = { Text(stringResource(Res.string.sort_install)) },
                                onClick = { sortMenu = false; appsSort = 1 },
                            )
                        }
                    }
                }
            },
        )

        if (searchActive) {
            // 和首页应用列表同一个胶囊搜索框（`FlSearchField`）：同一套圆角、同一层底色、无描边。
            // 这里原来是个 Material 的 OutlinedTextField，方角描边 + 浮动 label，放在这一页上就是
            // 「这套外观没做完」的样子。
            FlSearchField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                placeholder = stringResource(Res.string.search),
                focusRequester = searchFocus,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
            )
        }

        // 「首页 / 应用」两页由底部底栏切换（见下面的 FloatingPillBar）。
        if (tab == 0) {
            // —— 首页：一张干净图标网格，点一下启动、长按出菜单，右下角折叠 FAB ——
            //
            // 空态也套在**同一个 Box** 里：那颗 ＋ 必须和空态文案同时存在，否则文案里说的
            // 「右下角的 ＋」指的是一颗根本没画出来的按钮（空态其实是它唯一被读到的时机）。
            Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                if (shown.isEmpty()) {
                    Text(
                        // 搜索没命中要说"没搜到"，不能再摆「现在没有冻结的应用」——
                        // 那句话在搜索时是假话（池子里可能有一堆，只是关键字对不上）。
                        text = stringResource(
                            if (searchQuery.isNotBlank()) Res.string.frozen_pool_search_empty
                            else Res.string.frozen_pool_empty
                        ),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 48.dp),
                    )
                } else {
                    LazyVerticalGrid(
                        columns = GridCells.Fixed(5),
                        contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 8.dp, bottom = 96.dp + floatingSpace),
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
                                            // 解冻后照样留在这一页（见上面 toggle 的 keepOnThaw 说明）。
                                            if (app.isSuspended && app.packageName !in pool) {
                                                addToPool(listOf(app.packageName))
                                            }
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
                                            toggle(pick, !anyFrozen, keepOnThaw = true)
                                        } else {
                                            menuFor = app.packageName
                                        }
                                    },
                                    menuExpanded = menuFor == app.packageName,
                                    onMenuDismiss = { menuFor = null },
                                    onToggle = {
                                        menuFor = null
                                        toggle(listOf(app.packageName), !app.isSuspended, keepOnThaw = true)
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
                                    inPinned = app.packageName in pinned,
                                    onPinToggle = {
                                        menuFor = null
                                        settingsViewModel.savePoolPinned(
                                            if (app.packageName in pinned) {
                                                (pinned - app.packageName).toList()
                                            } else {
                                                (pinned + app.packageName).toList()
                                            }
                                        )
                                    },
                                    onPinShortcut = {
                                        menuFor = null
                                        platform.addPinShortcut(app.packageName, app.name)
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
                }

                // 右下角折叠 FAB：一颗加号，点开向上弹出动作，照帖子页的折叠入口。
                    //
                    // 多选时**只**给一条「冻结选中 / 解冻选中」：之前多选之后必须再长按某个已选中的
                    // 格子才执行，等于让人猜；现在选完直接点 FAB 就动手。方向与长按一致——
                    // 选中的里只要还有冻着的，就整批先解冻，否则整批冻结。
                    val picked = if (multiSelect && selected.isNotEmpty()) selected.toList() else emptyList()
                    val pickedAnyFrozen = picked.any { pkg ->
                        appListViewModel.apps.firstOrNull { it.packageName == pkg }?.isSuspended == true
                    }
                    val fabItems = if (picked.isNotEmpty()) {
                        listOf(
                            PoolFabItem(
                                label = if (pickedAnyFrozen) {
                                    stringResource(Res.string.frozen_pool_selected_thaw, picked.size)
                                } else {
                                    stringResource(Res.string.frozen_pool_selected_freeze, picked.size)
                                },
                                icon = if (pickedAnyFrozen) Icons.Rounded.WbSunny else Icons.Rounded.AcUnit,
                                enabled = if (pickedAnyFrozen) true else handler.supportsSuspending,
                                onClick = {
                                    fabOpen = false
                                    toggle(picked, !pickedAnyFrozen, keepOnThaw = true)
                                },
                            )
                        )
                    } else if (multiSelect) {
                        // 多选开着但一个都没选：三项一条都不许给——不然「冻结可见」会在多选里
                        // 一次冻掉整页，和"多选只给一条"的规矩正好打架。这里摆一条提示并禁掉。
                        listOf(
                            PoolFabItem(
                                label = stringResource(Res.string.frozen_pool_pick_first),
                                icon = Icons.Rounded.Add,
                                enabled = false,
                                onClick = {},
                            )
                        )
                    } else {
                        listOf(
                            PoolFabItem(
                                label = stringResource(Res.string.frozen_pool_freeze_current),
                                icon = Icons.Rounded.Add,
                                // 通道不支持 suspend 时点了也不动（Hail 此时也是先引导去选工作模式）。
                                enabled = handler.supportsSuspending,
                                onClick = {
                                    fabOpen = false
                                    toggle(
                                        shown.filter { !it.isSuspended && it.packageName !in whitelist }
                                            .map { it.packageName },
                                        freeze = true,
                                    )
                                },
                            ),
                            PoolFabItem(
                                label = stringResource(Res.string.frozen_pool_google_freeze),
                                icon = Icons.Rounded.AcUnit,
                                enabled = handler.supportsSuspending &&
                                    shown.any { it.packageName in googlePackages },
                                onClick = {
                                    fabOpen = false
                                    toggle(
                                        shown.filter { it.packageName in googlePackages }.map { it.packageName },
                                        freeze = true,
                                    )
                                },
                            ),
                            PoolFabItem(
                                label = stringResource(Res.string.frozen_pool_google_thaw),
                                icon = Icons.Rounded.WbSunny,
                                enabled = shown.any { it.packageName in googlePackages },
                                onClick = {
                                    fabOpen = false
                                    // 和其它解冻路径同一条规矩：解冻完别从这一页消失。
                                    toggle(
                                        shown.filter { it.packageName in googlePackages }.map { it.packageName },
                                        freeze = false,
                                        keepOnThaw = true,
                                    )
                                },
                            ),
                        )
                    }
                    PoolFab(
                        open = fabOpen,
                        onToggle = { fabOpen = !fabOpen },
                        items = fabItems,
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .padding(bottom = floatingSpace)
                            .padding(16.dp),
                    )
                }
        } else {
            // —— 应用：单列勾选列表，勾上 = 收进冻结池；支持搜索 / 筛选 / 排序 / 长按菜单（照 Hail 的 Apps 页） ——
            // 搜索以前只作用在首页那一格，这一页的列表一点都不动，用户就是在这里说"搜索没有用的"。
            //
            // 有搜索词时**跳过筛选**：全部/用户/系统是浏览时的筛法，搜索是找一个具体的东西。
            // 叠加起来的话，搜一个正好被筛选挡住的包，界面只会说"没有装着的应用"，而它其实就在本机
            //（同 `AppListViewModel.appList` 的既定规则）。
            val q = searchQuery.trim()
            val apps = appListViewModel.apps
                .filter { !it.isUninstalled }
                .filter { q.isEmpty() || it.matchesSearch(q) }
                .filter {
                    q.isNotEmpty() || when (appsFilter) {
                        1 -> !it.isSystemApp
                        2 -> it.isSystemApp
                        else -> true
                    }
                }
                .sortedWith(
                    when (appsSort) {
                        1 -> compareByDescending<AppInfo> { it.firstInstallTime ?: 0L }
                        else -> compareBy { it.name.lowercase() }
                    }
                )
            if (apps.isEmpty()) {
                // 搜索 / 筛选之后列表空掉时给一句，别让人对着白屏以为卡住了。
                Text(
                    text = stringResource(
                        if (q.isNotBlank()) Res.string.frozen_pool_search_empty
                        else Res.string.frozen_pool_apps_empty
                    ),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 48.dp),
                )
            } else {
                Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                    LazyVerticalGrid(
                        columns = GridCells.Fixed(1),
                        contentPadding = PaddingValues(bottom = 16.dp + floatingSpace),
                        modifier = Modifier.fillMaxSize(),
                    ) {
                        items(apps, key = { it.packageName }) { app ->
                            AppsRow(
                                app = app,
                                checked = app.packageName in pool,
                                onClick = {
                                    if (app.packageName in pool) removeFromPool(app.packageName) else addToPool(listOf(app.packageName))
                                },
                                onLongClick = { appsMenuFor = app.packageName },
                                menuExpanded = appsMenuFor == app.packageName,
                                onMenuDismiss = { appsMenuFor = null },
                                onDetails = { onOpenApp(app.packageName) },
                                onCopy = { platform.copyToClipboard(app.packageName) },
                                onUninstall = {
                                    appsMenuFor = null
                                    scope.launch {
                                        appListViewModel.applyPackages(listOf(app.packageName), OperationKind.UNINSTALL)
                                    }
                                },
                                onReinstall = {
                                    appsMenuFor = null
                                    scope.launch {
                                        appListViewModel.applyPackages(listOf(app.packageName), OperationKind.REINSTALL)
                                    }
                                },
                                onExtractApk = {
                                    appsMenuFor = null
                                    platform.extractApk(app.packageName)
                                },
                            )
                        }
                    }
                }
            }
        }
    }

    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.BottomCenter) {
        Column(
            modifier = Modifier.fillMaxSize()
                .dockBackdrop(dockBackdrop)
                .padding(bottom = if (dockedNavBar) dockedBarInset() else 0.dp),
            content = poolContent,
        )
        FloatingPillBar(
            items = listOf(
                BottomBarItem("home", FlGlyphs.lock, stringResource(Res.string.tab_home), tab == 0),
                BottomBarItem("apps", FlGlyphs.appsList, stringResource(Res.string.tab_apps), tab == 1),
            ),
            onSelect = { key -> tab = if (key == "apps") 1 else 0 },
            style = if (dockedNavBar) FlNavBarStyle.Docked else FlNavBarStyle.Floating,
            backdrop = dockBackdrop,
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
}

/** 应用页里的一行：图标 + 名字/包名 + 右侧勾选框，整行可点切换「是否收进冻结池」，长按出菜单。 */
@Composable
private fun AppsRow(
    app: AppInfo,
    checked: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    menuExpanded: Boolean,
    onMenuDismiss: () -> Unit,
    onDetails: () -> Unit,
    onCopy: () -> Unit,
    onUninstall: () -> Unit,
    onReinstall: () -> Unit,
    onExtractApk: () -> Unit,
) {
    Box {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .combinedClickable(onClick = onClick, onLongClick = onLongClick)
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
            Checkbox(checked = checked, onCheckedChange = null)
        }
        GlassDropdownMenu(expanded = menuExpanded, onDismissRequest = onMenuDismiss) {
            DropdownMenuItem(
                text = { Text(stringResource(Res.string.frozen_pool_details)) },
                onClick = {
                    onMenuDismiss()
                    onDetails()
                },
            )
            DropdownMenuItem(
                text = { Text(stringResource(Res.string.frozen_pool_copy)) },
                onClick = {
                    onMenuDismiss()
                    onCopy()
                },
            )
            DropdownMenuItem(
                text = { Text(stringResource(Res.string.records_action_uninstall)) },
                onClick = {
                    onMenuDismiss()
                    onUninstall()
                },
            )
            DropdownMenuItem(
                text = { Text(stringResource(Res.string.records_action_reinstall)) },
                onClick = {
                    onMenuDismiss()
                    onReinstall()
                },
            )
            DropdownMenuItem(
                text = { Text(stringResource(Res.string.frozen_pool_extract_apk)) },
                onClick = {
                    onMenuDismiss()
                    onExtractApk()
                },
            )
        }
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
    inPinned: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    menuExpanded: Boolean,
    onMenuDismiss: () -> Unit,
    onToggle: () -> Unit,
    onPoolToggle: () -> Unit,
    onWhitelistToggle: () -> Unit,
    onPinToggle: () -> Unit,
    onPinShortcut: () -> Unit,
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
                // 搜索会把整台设备的应用一起摆出来，所以「在池子里」和「只是搜到的」要能一眼分开：
                // 池成员用正常前景色，池外的名字压淡（长按菜单里第一条才是「加入池子」）。
                color = if (inPool) Color.Unspecified else scheme.onSurfaceVariant,
            )
        }
        GlassDropdownMenu(expanded = menuExpanded, onDismissRequest = onMenuDismiss) {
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
            DropdownMenuItem(
                text = {
                    Text(
                        stringResource(
                            if (inPinned) Res.string.frozen_pool_unpin else Res.string.frozen_pool_pin
                        )
                    )
                },
                onClick = onPinToggle,
            )
            DropdownMenuItem(
                text = { Text(stringResource(Res.string.frozen_pool_add_home)) },
                onClick = onPinShortcut,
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

/**
 * 折叠入口里的一项：文字 + 图标 + 能不能点 + 点了干什么。
 *
 * 做成数据而不是一串固定参数，是因为**多选时这个入口只剩一项**
 * （「冻结选中 N 个 / 解冻选中 N 个」），条目数会变；固定参数那种写法会逼出一个
 * `if (多选)` 包住整颗 FAB 的分支。
 */
private class PoolFabItem(
    val label: String,
    val icon: ImageVector,
    val enabled: Boolean,
    val onClick: () -> Unit,
)

/**
 * 冻结池首页右下角的折叠入口：一颗 ＋，点开向上弹出动作
 * （平时三项：冻结可见 / Google 冻结 / Google 解冻；多选时一项：冻结或解冻选中），
 * 再点收起（图标变 ×）。与帖子页的折叠 FAB 同一套形态。
 */
@Composable
private fun PoolFab(
    open: Boolean,
    onToggle: () -> Unit,
    items: List<PoolFabItem>,
    modifier: Modifier = Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    // 展开进度：0 = 收起，1 = 展开；圆角、底色、图标尺寸都跟着插值。
    val spatial = spring<Float>(dampingRatio = 0.6f, stiffness = 800f)
    val expand = animateFloatAsState(
        targetValue = if (open) 1f else 0f,
        animationSpec = spatial,
        label = "pool-fab-expand",
    )
    val tint = expand.value
    val fill = androidx.compose.ui.graphics.lerp(scheme.primaryContainer, scheme.primary, tint)
    val ink = androidx.compose.ui.graphics.lerp(scheme.onPrimaryContainer, scheme.onPrimary, tint)
    val corner = RoundedCornerShape((16f + (28f - 16f) * tint).dp)

    Column(
        horizontalAlignment = Alignment.End,
        // 收起态不能留间距：三个菜单项收起后高度归零，但 spacedBy 算的是"孩子之间"，
        // 于是 FAB 上方永远空出两格缝。展开时才上间距。
        verticalArrangement = if (open) Arrangement.spacedBy(4.dp) else Arrangement.Top,
        modifier = modifier,
    ) {
        // 条目数随多选变化（三项 / 一项），所以这里按列表铺开，而不是写死三次调用。
        // key 用 label：同一时刻 label 不会重复（冻结选中 N / 解冻选中 N 互斥）。
        items.forEach { item ->
            PoolFabAction(
                visible = open,
                icon = item.icon,
                label = item.label,
                enabled = item.enabled,
                onClick = item.onClick,
            )
        }
        Box(
            modifier = Modifier
                .size(56.dp)
                .clip(corner)
                .background(fill)
                .clickable(
                    role = Role.Button,
                    onClickLabel = stringResource(
                        if (open) Res.string.frozen_pool_fab_close else Res.string.frozen_pool_fab_open,
                    ),
                    onClick = onToggle,
                ),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                Icons.Rounded.Close.takeIf { open } ?: Icons.Rounded.Add,
                contentDescription = null,
                modifier = Modifier.size((24f - 4f * tint).dp),
                tint = ink,
            )
        }
    }
}

/** FAB 弹出来的一项：图标 + 一行字。禁用时压暗并吞掉点击，和原来底部那排按钮的语义一致。 */
@Composable
private fun PoolFabAction(
    visible: Boolean,
    icon: ImageVector,
    label: String,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(
            animationSpec = spring(dampingRatio = 1f, stiffness = 3800f),
        ) + scaleIn(
            initialScale = 0.2f,
            animationSpec = spring(dampingRatio = 0.6f, stiffness = 800f),
        ),
        exit = fadeOut(
            animationSpec = spring(dampingRatio = 1f, stiffness = 3800f),
        ) + scaleOut(
            targetScale = 0.2f,
            animationSpec = spring(dampingRatio = 0.6f, stiffness = 800f),
        ),
    ) {
        val scheme = MaterialTheme.colorScheme
        Row(
            modifier = Modifier
                .heightIn(min = 56.dp)
                .clip(RoundedCornerShape(50))
                .background(scheme.primaryContainer)
                .alpha(if (enabled) 1f else 0.38f)
                .clickable(role = Role.Button, onClickLabel = label, enabled = enabled, onClick = onClick),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                modifier = Modifier.padding(start = 24.dp, end = 24.dp, top = 8.dp, bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                // 菜单项：primaryContainer 胶囊、图标在右、文字在左，与那颗展开成 primary 的 FAB 同一族。
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelLarge,
                    color = scheme.onPrimaryContainer,
                    maxLines = 1,
                )
                Spacer(modifier = Modifier.width(8.dp))
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    modifier = Modifier.size(24.dp),
                    tint = scheme.onPrimaryContainer,
                )
            }
        }
    }
}
