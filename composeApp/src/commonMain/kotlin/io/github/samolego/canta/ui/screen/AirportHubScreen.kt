package io.github.samolego.canta.ui.screen

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Text
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import io.github.samolego.canta.ui.fl.FlGlyphs
import io.github.samolego.canta.ui.fl.FlGlass
import io.github.samolego.canta.ui.fl.FlNavBarStyle
import io.github.samolego.canta.ui.fl.FlSurfaceLevel
import io.github.samolego.canta.ui.fl.FlText
import io.github.samolego.canta.ui.fl.colorOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import io.github.samolego.canta.core.CantaPlatform
import io.github.samolego.canta.data.community.AirportSavedStore
import io.github.samolego.canta.data.community.PlanRepository
import io.github.samolego.canta.data.recommend.CommunityAirport
import io.github.samolego.canta.ui.component.BottomBarItem
import io.github.samolego.canta.ui.component.CollapsingBottomBar
import io.github.samolego.canta.ui.component.FloatingPillBar
import io.github.samolego.canta.ui.component.dockBackdrop
import io.github.samolego.canta.ui.component.rememberDockBackdrop
import io.github.samolego.canta.ui.component.ScreenTopBar
import io.github.samolego.canta.ui.component.dockScroll
import io.github.samolego.canta.ui.component.dockedBarInset
import io.github.samolego.canta.ui.component.rememberDockVisibility
import io.github.samolego.canta.util.IdentitySetup
import io.github.samolego.canta.util.currentTimeMillis
import io.github.samolego.canta.generated.resources.ah_crowd
import io.github.samolego.canta.generated.resources.ah_rank
import io.github.samolego.canta.generated.resources.ah_rank_n
import io.github.samolego.canta.generated.resources.ah_share
import io.github.samolego.canta.generated.resources.ah_start_crowd
import io.github.samolego.canta.generated.resources.ah_title
import io.github.samolego.canta.generated.resources.ar_search_placeholder
import io.github.samolego.canta.generated.resources.clear_search
import org.jetbrains.compose.resources.stringResource
import io.github.samolego.canta.generated.resources.Res
import io.github.samolego.canta.generated.resources.af_title

/**
 * 「机场」独立页：**排行 / 众筹**两格（点开一条是第三页：机场详情）。
 *
 * 为什么只剩两格：机场不再有"候选池 → 过线才上推荐"这一套——所有机场直接上，认同一票就是点赞，
 * 票数只说明多少人觉得它值得看。所以「推荐」和「投票」合成一张榜（[AirportRankTab]），
 * 价目也不再单独一格：列表只突出月价 / 流量，速度与设备留在详情；筛选收进右上角面板。
 *
 * 两格共用一个 [AirportTabState]：榜上点的一票、详情页里投的票与取到的订阅，回来都是同一份。
 *
 * @param state 机场列表的跨页快照，由调用方持有（与机场详情页共用）。
 * @param onOpenAirport 点开一条机场：交给调用方导航到 [AirportDetailScreen]。
 */
@Composable
fun AirportHubScreen(
    platform: CantaPlatform,
    repository: PlanRepository?,
    author: String,
    authorId: String,
    state: AirportTabState,
    /** 本机收藏的机场编号：榜单用它给已收藏的条目画星标。 */
    savedAirports: AirportSavedStore? = null,
    /** 导航栈新建机场页时更新；新入口从榜首开始，详情返回则沿用原位置。 */
    scrollResetKey: String = "",
    /**
     * 返回箭头：这一页从设置页那一行进来，是第二页，不再占底栏，所以调用方会传它。
     * 留成可空是为了让"把它挂回某个一级页面"的那种用法还能不画箭头。
     */
    onNavigateBack: (() -> Unit)? = null,
    onOpenAirport: (CommunityAirport) -> Unit = {},
    /** 众筹「进群」：交给调用方导航到群聊（`Screen.ChatGroup`）。 */
    onOpenGroup: (Long) -> Unit = {},
    setupGate: IdentitySetup = IdentitySetup.UNSET,
    /**
     * 身份读出来了没有：`author` / `authorId` 由调用方挂起读取，首帧还是空串。false 时两格都
     * 先不发请求（见 [AirportRankTab] / [AirportCrowdTab] 的同名参数）。
     */
    identityReady: Boolean = true,
    dockedNavBar: Boolean = false,
    liquidGlass: Int = 0,
    lensSeeThrough: Boolean = true,
) {
    /** 0 排行 / 1 众筹。存着它，从这里进详情再回来还停在原来那一格。 */
    var tab by rememberSaveable { mutableIntStateOf(0) }
    /** 榜单的筛选条件：右上角按钮打开底部面板改它，切 tab 也还在。 */
    var filters by rememberSaveable(stateSaver = AirportFiltersSaver) { mutableStateOf(AirportFilters()) }
    var filtersSheetVisible by rememberSaveable { mutableStateOf(false) }
    /** 顶部搜索词：按机场名 / 套餐名 / 地区过滤榜单；切 tab 回来仍然保留。 */
    var query by rememberSaveable { mutableStateOf("") }
    /** 右下角那颗按钮：「分享一个机场」/「发起众筹」。用递增计数把动作分别传给两个 tab。 */
    var rankComposerTick by remember { mutableIntStateOf(0) }
    var crowdComposerTick by remember { mutableIntStateOf(0) }
    val scheme = MaterialTheme.colorScheme

    // 进这一页**不再无条件重拉**：以前每次 `refresh()` 都把 `loadedKey` 归位，屏幕上先空一屏
    // 等网络（国内线路慢的时候就是一屏空白 + 转圈），用户只能自己下拉刷新第二次。
    //
    // 现在只在「已经有列表、而且上一次问过后端超过 [AirportStaleMillis]」时静默重拉一次。
    // 没有列表、或者上一次失败了（`AirportRankTab` 会把 `loadedKey` 归位）时不用管这里：
    // 榜单自己进来就会拉，那一趟本来就会发出。
    LaunchedEffect(state) {
        val stale = state.loadedAt > 0 && currentTimeMillis() - state.loadedAt > AirportStaleMillis
        if (state.airports.isNotEmpty() && stale) state.refresh()
    }

    // 条数挂在标签上：数字由榜单自己写回（社区条目 + 价目条目合并后的条数），
    // 与列表里实际看到的条数是同一个来源，不会出现"标签 68、列表 66"。
    val rankLabel = if (state.mergedCount > 0) {
            stringResource(Res.string.ah_rank_n, state.mergedCount)
        } else {
            stringResource(Res.string.ah_rank)
        }
    // 只给内容层挂 backdrop；底栏本身在另一层，不包含在这个 layer 里，避免底栏透到自己。
    val glass = FlGlass.ofStored(liquidGlass)
    val dockBackdrop = rememberDockBackdrop(glass)
    val dockedSpace = if (dockedNavBar) dockedBarInset() else 0.dp

    Box(modifier = Modifier.fillMaxSize()) {
        Scaffold(
            topBar = {
                Column {
                    ScreenTopBar(
                        onNavigateBack = onNavigateBack,
                        title = stringResource(Res.string.ah_title),
                        actions = {
                            if (tab == 0) {
                                Box(contentAlignment = Alignment.TopEnd) {
                                    Icon(
                                        imageVector = Icons.Default.Tune,
                                        contentDescription = stringResource(Res.string.af_title),
                                        tint = if (filters.active) scheme.primary else scheme.onSurface,
                                        modifier = Modifier
                                            .size(40.dp)
                                            .clickable(role = Role.Button) { filtersSheetVisible = true }
                                            .padding(10.dp),
                                    )
                                    if (filters.active) {
                                        Box(
                                            modifier = Modifier
                                                .size(7.dp)
                                                .clip(RoundedCornerShape(percent = 50))
                                                .background(scheme.primary),
                                        )
                                    }
                                }
                            }
                        },
                        // 机场页内容多，顶栏比默认的 56dp 收一点；返回按钮仍是 44dp，不会挤。
                        height = 48.dp,
                    )
                    if (tab == 0) {
                        AirportSearchField(
                            value = query,
                            onValueChange = { query = it },
                        )
                    }
                }
            },
        // 状态栏那一层屏幕已经让过位了：Scaffold 再让一次就会把 topBar 顶下去一大截。
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        // 底部那颗按钮跟帖子页同一套：垫 96dp，绕开底栏。
        floatingActionButton = {
            Box(modifier = Modifier.padding(bottom = 96.dp)) {
                FloatingActionButton(
                    onClick = { if (tab == 0) rankComposerTick++ else crowdComposerTick++ },
                    containerColor = scheme.primaryContainer,
                    contentColor = scheme.onPrimaryContainer,
                ) {
                    Icon(
                        imageVector = Icons.Default.Add,
                        contentDescription = stringResource(
                if (tab == 0) Res.string.ah_share else Res.string.ah_start_crowd,
            ),
                    )
                }
            }
        },
    ) { padding ->
        // 两格靠底部胶囊栏切（与商城页同一套）：顶栏上那条分段条要么占掉一整行，要么被条件条
        // 挤在中间，划走就看不见了；底栏一直是两支，切一格不用回头找。
        val (dock, dockScroll) = rememberDockVisibility()
        // 换一格就把底栏放回来：上一格划到底藏起来的状态不该带到新的一格里。
        LaunchedEffect(tab) { dock.show() }
        Box(modifier = Modifier.fillMaxSize().padding(padding).dockScroll(dockScroll)) {
            Box(
                modifier = Modifier.fillMaxSize().dockBackdrop(dockBackdrop).padding(bottom = dockedSpace),
            ) {
                when (tab) {
                // 一张榜：所有机场，认同一票就是点赞，带价格 / 流量 / 周期筛选（见 [AirportRankTab]）。
                0 -> AirportRankTab(
                    repository = repository,
                    platform = platform,
                    author = author,
                    authorId = authorId,
                    state = state,
                    scrollResetKey = scrollResetKey,
                    filters = filters,
                    query = query,
                    savedAirportIds = savedAirports?.savedIds()?.toSet().orEmpty(),
                    openComposerTick = rankComposerTick,
                    modifier = Modifier.fillMaxSize(),
                    setupGate = setupGate,
                    onOpenAirport = onOpenAirport,
                    identityReady = identityReady,
                )

                // 合买：另一条数据线（`CrowdAirport`），见 [AirportCrowdTab]。
                else -> AirportCrowdTab(
                    repository = repository,
                    platform = platform,
                    author = author,
                    authorId = authorId,
                    openComposerTick = crowdComposerTick,
                    modifier = Modifier.fillMaxSize(),
                    setupGate = setupGate,
                    onOpenGroup = onOpenGroup,
                    identityReady = identityReady,
                )
                }
            }

            CollapsingBottomBar(
                visible = if (dockedNavBar) true else dock.visible,
                modifier = Modifier.align(Alignment.BottomCenter),
            ) {
                FloatingPillBar(
                    items = listOf(
                        BottomBarItem("rank", FlGlyphs.sort, rankLabel, tab == 0),
                        BottomBarItem("crowd", FlGlyphs.send, stringResource(Res.string.ah_crowd), tab == 1),
                    ),
                    onSelect = { key -> tab = if (key == "crowd") 1 else 0 },
                    backdrop = dockBackdrop,
                    style = if (dockedNavBar) FlNavBarStyle.Docked else FlNavBarStyle.Floating,
                    glass = glass,
                    lensSeeThrough = lensSeeThrough,
                    // 只有两格：收窄成胶囊，不让两格拉满整屏。
                    contentWidth = 220.dp,
                )
            }
        }
        if (filtersSheetVisible && tab == 0) {
            AirportFiltersSheet(
                filters = filters,
                onChange = { filters = it },
                onDismiss = { filtersSheetVisible = false },
            )
        }
    }
}
}

/**
 * 机场页顶部的搜索框：沿用全站 Fl 胶囊搜索的底色，左边放放大镜，右边空出清空按钮。
 * 比通用 [io.github.samolego.canta.ui.fl.FlSearchField] 多这两颗图标，放在这里不牵动首页和冻结池。
 */
@Composable
private fun AirportSearchField(
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    val fill = FlSurfaceLevel.Page.raised.colorOf(scheme)
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 2.dp)
            // 高度写死，输入前后都占同一行；清空按钮也始终留出固定的一格。
            .height(40.dp)
            .clip(RoundedCornerShape(percent = 50))
            .background(fill)
            .padding(start = 14.dp, end = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = Icons.Default.Search,
            contentDescription = null,
            tint = scheme.primary,
            modifier = Modifier.size(18.dp),
        )
        Spacer(Modifier.width(8.dp))
        Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
            if (value.isEmpty()) {
                Text(
                    text = stringResource(Res.string.ar_search_placeholder),
                    style = FlText.subheadline,
                    color = scheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            BasicTextField(
                value = value,
                onValueChange = onValueChange,
                modifier = Modifier.fillMaxWidth(),
                textStyle = FlText.subheadline.copy(color = scheme.onSurface),
                singleLine = true,
                cursorBrush = SolidColor(scheme.primary),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            )
        }
        // 固定占位：空着的时候也保留这块宽度，输入/清空都不会让搜索框跳一下。
        Box(modifier = Modifier.size(32.dp), contentAlignment = Alignment.Center) {
            if (value.isNotEmpty()) {
                Box(
                    modifier = Modifier
                        .size(28.dp)
                        .clip(RoundedCornerShape(percent = 50))
                        .clickable(role = Role.Button) { onValueChange("") },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Default.Close,
                        contentDescription = stringResource(Res.string.clear_search),
                        tint = scheme.onSurfaceVariant,
                        modifier = Modifier.size(16.dp),
                    )
                }
            }
        }
    }
}
