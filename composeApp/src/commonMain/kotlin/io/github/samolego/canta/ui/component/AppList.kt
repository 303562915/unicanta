package io.github.samolego.canta.ui.component

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import io.github.samolego.canta.data.app.AppBadgeInfo
import io.github.samolego.canta.data.app.AppInfo
import io.github.samolego.canta.data.app.Filter
import io.github.samolego.canta.data.app.capabilityOf
import io.github.samolego.canta.data.community.LevelFixResult
import io.github.samolego.canta.data.community.PackageAdditionsRepository
import io.github.samolego.canta.data.community.PlanRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.getString
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource
import androidx.compose.ui.unit.dp
import io.github.samolego.canta.generated.resources.Res
import io.github.samolego.canta.generated.resources.app_list_incomplete
import io.github.samolego.canta.generated.resources.clear_selected_apps
import io.github.samolego.canta.generated.resources.filter_empty_combined_hint
import io.github.samolego.canta.generated.resources.loading_apps
import io.github.samolego.canta.generated.resources.loading_badges
import io.github.samolego.canta.generated.resources.no_apps_found
import io.github.samolego.canta.generated.resources.num_selected_apps
import io.github.samolego.canta.generated.resources.package_name_copied
import io.github.samolego.canta.generated.resources.package_report_already
import io.github.samolego.canta.generated.resources.package_report_ok
import io.github.samolego.canta.generated.resources.app_launcher_icon_action_hint
import io.github.samolego.canta.generated.resources.app_launcher_icon_failed
import io.github.samolego.canta.generated.resources.app_launcher_icon_hidden
import io.github.samolego.canta.generated.resources.app_launcher_icon_restored
import io.github.samolego.canta.generated.resources.app_launcher_icon_unavailable
import io.github.samolego.canta.generated.resources.app_restore_launcher_icon
import io.github.samolego.canta.generated.resources.app_hide_launcher_icon
import io.github.samolego.canta.generated.resources.cancel
import io.github.samolego.canta.generated.resources.select_all
import io.github.samolego.canta.generated.resources.selected_apps
import io.github.samolego.canta.ui.AppSort
import io.github.samolego.canta.ui.AppsType
import io.github.samolego.canta.ui.comparator
import io.github.samolego.canta.core.CantaHandler
import io.github.samolego.canta.core.CantaPlatform
import io.github.samolego.canta.ui.dialog.AppInfoDialog
import io.github.samolego.canta.ui.dialog.PackageMissingHint
import io.github.samolego.canta.ui.dialog.PackageReportDialog
import io.github.samolego.canta.ui.fl.FlProgressBar
import io.github.samolego.canta.ui.viewmodel.AppListViewModel
import io.github.samolego.canta.ui.viewmodel.SettingsViewModel
import org.jetbrains.compose.resources.StringResource

/** Space below the last row so the FAB never covers it. */
private val FAB_CLEARANCE = 64.dp

/** Room a list keeps at its foot for the floating bar drawn over the page. */
private val FLOATING_BAR_ROOM = 96.dp

/** Narrowest app tile; wider windows get more columns. */
private val MIN_TILE_WIDTH = 360.dp

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun AppList(
    appType: AppsType = AppsType.INSTALLED,
    appListModel: AppListViewModel,
    settingsViewModel: SettingsViewModel,
    platform: CantaPlatform,
    handler: CantaHandler,
    /** 已经没用：全选现在默认隐藏、选中一个应用才出现，见下面那段。留着只为不打破调用方。 */
    @Suppress("UNUSED_PARAMETER")
    enableSelectAll: Boolean = false,
    /**
     * Packages Canta itself uninstalled, from the records tab's log. Everything else on this list is
     * a package the phone never installed for the user — the AOSP installer a vendor replaced, a
     * vault this build does not use. 只在别的清单要用这件事时才有意义：这一格已经叫「未安装」，
     * 逐行再贴一枚「本来没装」是重复（见 [NeverInstalledBadge]）。
     */
    uninstalledByCanta: Set<String> = emptySet(),
    /**
     * 点一个包要去的详情页（包名进路由）。设置里「点击应用打开详情页」关着的时候不用它，
     * 那时点一下还是弹 [AppInfoDialog]。
     */
    onOpenAppPage: (String) -> Unit = {},
    /**
     * 社区仓储：只在「搜不到」那一屏用到（把一个总库里没有的包上报进去）。
     *
     * null = 这个调用点接不上后端（测试、或社区功能整体关掉），那一屏就照旧只写一行「没有找到」。
     */
    repository: PlanRepository? = null,
    /** 上报时署谁的名字，与评论、方案同一份身份。 */
    author: String = "",
    /** 身份号：上报的票记在它名下，一人一包一票靠它。 */
    authorId: String = "",
    /**
     * 每行要不要标出「可卸 / 可停」（见 [capabilityOf]）。
     *
     * **出厂关**：那是诊断信息，一屏十一行、每行两枚彩块，第一次装的人会当成状态告警。开关在
     * 应用页右上角那个菜单里，跟「日志」挨着（`MoreOptionsMenu`）。
     */
    showCapabilityBadges: Boolean = false,
    /** 这一页的排列方式；默认按名称（与原版 Canta 一致）。 */
    sort: AppSort = AppSort.NAME,
    /** First-run tour anchors; the list reports the first usable checkbox so it can be spotlighted. */
    guideAnchors: MainGuideAnchors? = null,
) {
    var showAppDialog by remember { mutableStateOf<AppInfo?>(null) }
    var launcherActionApp by remember { mutableStateOf<AppInfo?>(null) }
    var launcherIconHidden by remember { mutableStateOf<Boolean?>(null) }
    var launcherActionBusy by remember { mutableStateOf(false) }

    LaunchedEffect(launcherActionApp, handler) {
        val app = launcherActionApp ?: return@LaunchedEffect
        launcherIconHidden = try {
            handler.launcherIconHidden(app.packageName)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            null
        }
    }

    // 存的是"弹窗"，所以这里读的是它的反：出厂是"点一下直接进详情页"。
    val appTapOpensDialog by settingsViewModel.appTapOpensDialog.collectAsStateWithLifecycle()

    /** 点一行：默认开详情页，开关关掉就退回弹窗。 */
    fun openApp(app: AppInfo) {
        if (appTapOpensDialog) showAppDialog = app else onOpenAppPage(app.packageName)
    }

    // 复制包名：列表里最常见的动作是把它拿去问 AI，所以点包名就落到剪贴板，再 toast 一句。
    val copiedMessage = stringResource(Res.string.package_name_copied)
    fun copyPackage(packageName: String) {
        platform.copyToClipboard(packageName)
        platform.showMessage(copiedMessage)
    }

    /**
     * 「已停用」那一页要不要也列出**系统自动停用**的应用（设置在设置页，出厂关）。
     *
     * 这一页默认只收"自己动手停的"：`isDisabledByUser` 为真的包，加上被暂停的。厂家出厂就
     * 关掉的预装（`isDisabled` 为真、但没人在这里动过它）不在里面——那是系统的决定，不是
     * 用户要做的事，混进来只会让人以为"我停过这么多"。想核对全部停用状态的人，在设置页
     * 打开那一行就能看到完整的清单。
     */
    val showSystemDisabled by settingsViewModel.showDisabledApps.collectAsStateWithLifecycle()

    /** 这一页现在收哪些包：默认"自己停的"，页首那行勾上之后是"所有停着的"。 */
    fun visibleOn(page: AppsType, app: AppInfo): Boolean = when {
        page == AppsType.DISABLED && showSystemDisabled -> (app.isDisabled || app.isSuspended) && !app.isUninstalled
        else -> page.matches(app)
    }

    val appList by remember(appType, sort, showSystemDisabled) {
        derivedStateOf {
            // 「已停用 / 冻结池」是收容页：去那里是找停掉的东西，不能因为默认勾着
            // 「只看系统应用」就被筛掉（见 AppListViewModel.appListForRecovery）。
            val source = when (appType) {
                AppsType.DISABLED, AppsType.FROZEN -> appListModel.appListForRecovery
                else -> appListModel.appList
            }
            source
                .filter { app -> visibleOn(appType, app) }
                .sortedWith(sort.comparator())
        }
    }

    // The tour points at the first checkbox the user can actually tick: unsafe packages are
    // disabled unless the user opted in, and pointing at a greyed-out checkbox would teach the
    // wrong thing.
    val guidePackage = remember(appType, appList) {
        if (appType == AppsType.INSTALLED) {
            appList.firstOrNull { it.badgeInfo != AppBadgeInfo.UNSAFE }?.packageName
        } else {
            null
        }
    }

    // ---- 搜不到时上报一个「总库里没有的包」
    //
    // 这一屏是唯一知道"用户想找一个包、而本机没有它"的地方：搜索框里有字、列表是空的。
    // 正好也是上报的入口该出现的地方 —— 让人再去别处找入口，他根本不知道该去哪找。
    val scope = rememberCoroutineScope()
    val additions = remember(repository) { repository?.let { PackageAdditionsRepository(it) } }
    var showReport by remember { mutableStateOf(false) }
    var reporting by remember { mutableStateOf(false) }
    var reportError by remember { mutableStateOf<String?>(null) }
    var deviceLabel by remember { mutableStateOf("") }
    // 这台机器的 ROM：每一行「可卸 / 可停」的判断都要它（见 [capabilityOf]）。跟设备名一起读一次，
    // 换机器、换用户时 effect 重跑。
    var deviceRom by remember { mutableStateOf("") }
    LaunchedEffect(handler) {
        val profile = runCatching { handler.deviceProfile() }.getOrNull()
        deviceLabel = profile?.shortLabel().orEmpty()
        deviceRom = profile?.rom.orEmpty()
    }
    // 现在这条链实际在走的通道：同一台机器换通道，结论会不一样（小米的 shell 停不了系统包，root 另说）。
    val privilege = handler.privilegeKind
    // 与上面那张表同一套判定：「已停用」页勾上"显示系统停用"后，勾选的系统停用包也算在这一页里，
    // 否则勾了却在操作条上看不见。
    val selectedAppList by remember(appType, showSystemDisabled) {
        derivedStateOf {
            appListModel.selectedAppsSorted.filter { app -> visibleOn(appType, app) }
        }
    }
    /** The list is showing removals, so "Canta never touched this" is only a question here. */
    fun neverInstalled(app: AppInfo): Boolean =
        appType == AppsType.UNINSTALLED && app.packageName !in uninstalledByCanta
    val scores by appListModel.scores.collectAsStateWithLifecycle()
    val allowUnsafeUninstalls by settingsViewModel.allowUnsafeUninstalls.collectAsStateWithLifecycle()

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .fillMaxHeight(),
    ) {
        if (showAppDialog != null) {
            AppInfoDialog(
                appInfo = showAppDialog!!,
                score = scores[showAppDialog!!.packageName],
                platform = platform,
                handler = handler,
                onDismiss = { showAppDialog = null },
            )
        }
        launcherActionApp?.let { app ->
            val hidden = launcherIconHidden
            val launcherControlAvailable = handler.supportsLauncherIconControl && handler.isAuthorized
            AlertDialog(
                onDismissRequest = { if (!launcherActionBusy) launcherActionApp = null },
                title = { Text(app.name) },
                text = {
                    Text(
                        stringResource(
                            if (hidden == null || !launcherControlAvailable) Res.string.app_launcher_icon_unavailable
                            else Res.string.app_launcher_icon_action_hint
                        )
                    )
                },
                confirmButton = {
                    TextButton(
                        enabled = hidden != null && launcherControlAvailable && !launcherActionBusy,
                        onClick = {
                            val shouldHide = hidden != true
                            launcherActionBusy = true
                            scope.launch {
                                try {
                                    val result = handler.setLauncherIconHidden(app.packageName, shouldHide)
                                    if (result.ok) {
                                        launcherIconHidden = shouldHide
                                        platform.showMessage(
                                            getString(
                                                if (shouldHide) Res.string.app_launcher_icon_hidden
                                                else Res.string.app_launcher_icon_restored
                                            )
                                        )
                                        launcherActionApp = null
                                    } else {
                                        launcherIconHidden = runCatching {
                                            handler.launcherIconHidden(app.packageName)
                                        }.getOrNull()
                                        platform.showMessage(getString(Res.string.app_launcher_icon_failed))
                                    }
                                } catch (cancelled: CancellationException) {
                                    throw cancelled
                                } catch (_: Exception) {
                                    launcherIconHidden = runCatching {
                                        handler.launcherIconHidden(app.packageName)
                                    }.getOrNull()
                                    platform.showMessage(getString(Res.string.app_launcher_icon_failed))
                                } finally {
                                    launcherActionBusy = false
                                }
                            }
                        },
                    ) {
                        Text(
                            stringResource(
                                if (hidden == true) Res.string.app_restore_launcher_icon
                                else Res.string.app_hide_launcher_icon
                            )
                        )
                    }
                },
                dismissButton = {
                    TextButton(
                        enabled = !launcherActionBusy,
                        onClick = { launcherActionApp = null },
                    ) { Text(stringResource(Res.string.cancel)) }
                },
            )
        }

        // 上报一张「总库里没有的包」的表。仓储为 null 时这块整段不画（见参数注释）。
        if (showReport) {
            val current = additions
            if (current != null) {
                PackageReportDialog(
                    initialPackage = appListModel.searchQuery.trim(),
                    deviceLabel = deviceLabel,
                    submitting = reporting,
                    error = reportError,
                    onDismiss = {
                        if (!reporting) {
                            showReport = false
                            reportError = null
                        }
                    },
                    onSubmit = { pkg, name, removal, notes ->
                        reporting = true
                        reportError = null
                        scope.launch {
                            val result = current.report(
                                pkg = pkg,
                                name = name,
                                // 对话框里存的是枚举名，后端与名单要的是 `Recommended` 这套写法。
                                removal = AppBadgeInfo.entries
                                    .firstOrNull { it.name == removal }?.listName ?: removal,
                                notes = notes,
                                device = deviceLabel,
                                author = author,
                                authorId = authorId,
                            )
                            when (result) {
                                is LevelFixResult.Ok -> {
                                    showReport = false
                                    val value = result.value
                                    platform.showMessage(
                                        if (value.published) {
                                            getString(Res.string.package_report_already)
                                        } else {
                                            // 门槛是「提交即进库」（见 package_addition_needed），所以这里
                                            // 说的话是"已经进库、等下发"，不再是"还差几票"。
                                            getString(Res.string.package_report_ok)
                                        }
                                    )
                                }
                                is LevelFixResult.Failed -> reportError = result.reason
                            }
                            reporting = false
                        }
                    },
                )
            }
        }

        // Said before the list, not after a search that finds nothing: a list that is missing two
        // thirds of the phone has to explain itself, or the empty tabs look like a broken app.
        if (appListModel.listIncomplete) {
            Text(
                text = stringResource(Res.string.app_list_incomplete),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
            )
        }

        // 只在「这一屏真的一条都还没有」时才整页等扫描：有本地快照时列表先画出来，
        // 刷新中的状态交给下面那条细进度条说（isLoadingBadges 与它同期为真）。
        if (appListModel.isLoading && appList.isEmpty()) {
            LoadingAppsInfo()
        } else {
            if (appListModel.isLoadingBadges) {
                LoadingBadgesIndicator()
            }
            // 全选只在「已经选了东西」之后才出现：什么都没选时那一行复选框只是挡住列表，
            // 而且一不小心就把整屏删了。现在是默认隐藏、勾一个应用才出现，和旧版的隐藏手势无关
            // （[enableSelectAll] 保留只为不打破调用方签名）。
            val visiblePackages = appList.map { it.packageName }
            if (visiblePackages.isNotEmpty() && selectedAppList.isNotEmpty()) {
                // Derived from the selection, and scoped to the visible apps, so it
                // stays in sync and never clears selections on the other tab.
                SelectAllOption(
                    checked = visiblePackages.all { it in appListModel.selectedApps },
                    onCheckedChange = { selectAll ->
                        if (selectAll) {
                            appListModel.selectedApps.addAll(visiblePackages)
                        } else {
                            visiblePackages.forEach { appListModel.selectedApps.remove(it) }
                        }
                    }
                )
            }

            if (selectedAppList.isNotEmpty()) {
                Dropdown(
                    title = stringResource(Res.string.selected_apps),
                    subtitle = pluralStringResource(
                        Res.plurals.num_selected_apps,
                        selectedAppList.size,
                        selectedAppList.size
                    ),
                    modifier = Modifier.padding(8.dp),
                    backgroundColor = MaterialTheme.colorScheme.surfaceVariant,
                    // The expanded list is capped so a large selection does not push the
                    // app list off the screen; the FAB sits at the foot of the page, not
                    // under this card, so the list needs no trailing clearance.
                    maxHeight = 288.dp,
                    content = {
                        LazyColumn {
                            item {
                                Box(
                                    modifier = Modifier.fillMaxWidth().padding(all = 8.dp),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Button(
                                        onClick = {
                                            // 清的是整个选择，不只是本页看得见的那些：这张清单只是
                                            // 那一份集合的画法，按它自己的行数清会留下别的页勾的包，
                                            // 界面看着「清空了」而动作按钮照样亮着。按钮点着的那一刻
                                            // 集合已经清空，所以它上面数的行数是准的。
                                            appListModel.selectedApps.clear()
                                        }
                                    ) {
                                        Text(
                                            pluralStringResource(
                                                Res.plurals.clear_selected_apps,
                                                selectedAppList.size,
                                                selectedAppList.size
                                            )
                                        )
                                    }
                                }
                            }
                            items(selectedAppList) { appInfo ->
                                Box(
                                    modifier = Modifier.padding(vertical = 2.dp).padding(horizontal = 16.dp)
                                ) {
                                    SelectedAppTile(
                                        appInfo = appInfo,
                                        score = scores[appInfo.packageName],
                                        neverInstalled = neverInstalled(appInfo),
                                        onCopyPackage = { copyPackage(appInfo.packageName) },
                                        onCheckChanged = {
                                            appListModel.selectedApps.remove(appInfo.packageName)
                                        },
                                        onOpen = { openApp(appInfo) },
                                    )
                                }
                            }
                        }
                    }
                )
            }

            if (appList.isNotEmpty()) {
                // Adaptive columns: single column on phone portrait, multiple
                // tiles per row on tablets, desktop and wide browser windows.
                //
                // The bar's own room is added *inside* the scrolling area rather than by
                // padding the page: a page that reserves a strip outside its list shows an
                // empty band at the foot, which the other pages do not have. Nothing is
                // added at the top, since the bar above already carries the status-bar inset.
                val pageInsets = WindowInsets.safeDrawing.asPaddingValues()
                val bottomRoom = pageInsets.calculateBottomPadding() + FLOATING_BAR_ROOM
                // 双击底栏「应用」那一格：这张格子表自己滚回顶部。
                // 位置带记忆：新打开从顶部开始，只有从应用详情返回才落回原来那几行（见 [rememberOpenedFresh]）。
                val gridState = rememberRememberedGridState(
                    "apps:${appType.name}",
                    restore = !rememberOpenedFresh("apps:${appType.name}"),
                )
                ScrollToTopEffect(gridState)
                LazyVerticalGrid(
                    columns = GridCells.Adaptive(minSize = MIN_TILE_WIDTH),
                    state = gridState,
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(bottom = bottomRoom),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    items(appList, key = { it.packageName }) { appInfo ->
                        // 这里的勾选框 = 选中待卸载（`selectedApps`，右下角 FAB 按它亮）。
                        // 「勾上 = 收进冻结池」是另一套语义，归 FrozenPoolScreen 的「应用」tab 管，
                        // 别再把两处勾选混进同一个框（15e4aac3 的教训）。
                        AppTile(
                            modifier = Modifier.padding(vertical = 2.dp),
                            appInfo = appInfo,
                            score = scores[appInfo.packageName],
                            isSelected = appListModel.selectedApps.contains(appInfo.packageName),
                            neverInstalled = neverInstalled(appInfo),
                            enabled = appInfo.badgeInfo != AppBadgeInfo.UNSAFE || allowUnsafeUninstalls,
                            onCopyPackage = { copyPackage(appInfo.packageName) },
                            onCheckChanged = { checked ->
                                if (checked) {
                                    appListModel.selectedApps.add(appInfo.packageName)
                                } else {
                                    appListModel.selectedApps.remove(appInfo.packageName)
                                }
                            },
                            onOpen = { openApp(appInfo) },
                            onLongPress = if (
                                appType == AppsType.INSTALLED && handler.supportsLauncherIconControl &&
                                handler.isAuthorized
                            ) {
                                {
                                    launcherIconHidden = null
                                    launcherActionApp = appInfo
                                }
                            } else {
                                null
                            },
                            // 只在「已安装」这一格说这件事：另外两格做的是恢复 / 启用，拿卸载与
                            // 停用的判断贴在那两行上只会说错话。而且出厂不画——要它的人在菜单里
                            // 打开那一条（见 [showCapabilityBadges]）。
                            capability = if (appType == AppsType.INSTALLED && showCapabilityBadges) {
                                capabilityOf(appInfo, deviceRom, privilege)
                            } else {
                                null
                            },
                            checkboxAnchor = if (guideAnchors != null && appInfo.packageName == guidePackage) {
                                { rect -> guideAnchors.checkbox = rect }
                            } else {
                                null
                            },
                        )
                    }
                    item(span = { GridItemSpan(maxLineSpan) }) {
                        Spacer(modifier = Modifier.height(FAB_CLEARANCE))
                    }
                }
            } else {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .fillMaxHeight(),
                    contentAlignment = Alignment.Center
                ) {
                    // 搜索框里有字而列表一条都没有 = 这台机器上没有这个包。这时给出的不是「再试
                    // 一次」，而是「把它报给总库」：包被人删掉之后本机就扫不到它，上游名单也未必
                    // 收过它，两边都没有的时候，能查/能删的唯一办法就是有人先把它写进库里。
                    if (additions != null && appListModel.searchQuery.isNotBlank()) {
                        PackageMissingHint(
                            query = appListModel.searchQuery.trim(),
                            onReport = {
                                reportError = null
                                showReport = true
                            },
                            // 总库认识这个包时，直接打开它那一页：说明、级别、别人的投票都在那里。
                            // 详情页本来就带 fallback（本机没有包时用总库那条画），所以这一下不会
                            // 打开一页空白。
                            onOpen = { onOpenAppPage(appListModel.searchQuery.trim()) },
                        )
                    } else {
                        // 勾选框与分类是叠加的（见 FiltersMenu）：这个组合筛出空列表时，
                        // 光一句「未找到应用」会让人以为筛选坏了，所以补一句怎么拆开。
                        val stacked = appListModel.selectedFilter != Filter.any &&
                            (appListModel.onlySystem || appListModel.onlyUser)
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(stringResource(Res.string.no_apps_found))
                            if (stacked) {
                                Spacer(modifier = Modifier.height(6.dp))
                                Text(
                                    text = stringResource(Res.string.filter_empty_combined_hint),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    textAlign = TextAlign.Center,
                                    modifier = Modifier.padding(horizontal = 32.dp),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * The badge network check is a wait with no length, so it wears the same bar the update card uses
 * while it downloads: a hairline that moves, instead of a spinner that reads as a stuck clock.
 */
@Composable
fun LoadingBadgesIndicator() {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp),
    ) {
        FlProgressBar()
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = stringResource(Res.string.loading_badges),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
fun SelectAllOption(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    CheckboxRow(
        checked = checked,
        onCheckedChange = onCheckedChange,
        label = stringResource(Res.string.select_all),
        // Same end inset as the app tiles' list items, so the checkboxes line up.
        modifier = Modifier.padding(horizontal = 16.dp),
        textStyle = MaterialTheme.typography.bodyLarge,
    )
}

/**
 * The same bar as [LoadingBadgesIndicator], centred: the whole page is waiting for the package
 * list itself, and no part of the content is on screen yet.
 */
@Composable
fun LoadingAppsInfo() {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .fillMaxHeight(), contentAlignment = Alignment.Center
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 32.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            FlProgressBar(modifier = Modifier.width(180.dp))
            Spacer(modifier = Modifier.size(16.dp))
            Text(stringResource(Res.string.loading_apps))
        }
    }
}
