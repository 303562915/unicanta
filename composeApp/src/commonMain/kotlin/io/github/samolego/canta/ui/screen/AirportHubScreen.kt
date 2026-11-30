package io.github.samolego.canta.ui.screen

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.FilterList
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import io.github.samolego.canta.core.CantaPlatform
import io.github.samolego.canta.data.community.PlanRepository
import io.github.samolego.canta.data.recommend.CommunityAirport
import io.github.samolego.canta.ui.component.ScreenTopBar
import io.github.samolego.canta.ui.fl.FlSegment
import io.github.samolego.canta.ui.fl.FlSegmentedControl
import io.github.samolego.canta.util.IdentitySetup

/**
 * 「机场」独立页：**排行 / 众筹**两格（点开一条是第三页：机场详情）。
 *
 * 为什么只剩两格：机场不再有"候选池 → 过线才上推荐"这一套——所有机场直接上，认同一票就是点赞，
 * 票数只说明多少人觉得它值得看。所以「推荐」和「投票」合成一张榜（[AirportRankTab]），
 * 价目也不再单独一格：价格 / 流量 / 速度 / 设备按名字并在同一条里，筛选项就摆在榜上面。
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
    /**
     * 返回箭头：只在"这一页是被人从别处打开的"时才给。
     *
     * 现在它是底栏的一格（设置 → 底栏槽位点亮后），与别的底栏页一样**不画箭头**，
     * 所以调用方不传；留这个参数是为了将来从别处深链进来时还能返回。
     */
    onNavigateBack: (() -> Unit)? = null,
    onOpenAirport: (CommunityAirport) -> Unit = {},
    /** 众筹「进群」：交给调用方导航到群聊（`Screen.ChatGroup`）。 */
    onOpenGroup: (Long) -> Unit = {},
    setupGate: IdentitySetup = IdentitySetup.UNSET,
) {
    /** 0 排行 / 1 众筹。存着它，从这里进详情再回来还停在原来那一格。 */
    var tab by rememberSaveable { mutableIntStateOf(0) }
    /** 榜单的筛选条件：右上角那颗按钮打开底部面板改它，切 tab 也还在。 */
    var filters by remember { mutableStateOf(AirportFilters()) }
    var filterOpen by remember { mutableStateOf(false) }

    // 每次从底栏/别处进这一页都重新拉一次：上一次可能是在后端抽风时拉的，那时列表留在空、
    // `loadedKey` 又已经被写上（旧逻辑），进来就是一片空。`refresh()` 把这两件事一起归位。
    LaunchedEffect(state) { state.refresh() }

    // 条数挂在标签上：数字由榜单自己写回（社区条目 + 价目条目合并后的条数），
    // 与列表里实际看到的条数是同一个来源，不会出现"标签 68、列表 66"。
    val rankLabel = if (state.mergedCount > 0) "排行 ${state.mergedCount}" else "排行"

    Scaffold(
        topBar = {
            Column {
                ScreenTopBar(
                    onNavigateBack = onNavigateBack,
                    title = "机场",
                    actions = {
                        // 右上角只留筛选（刷新改成下拉了）：点开从底下弹出条件面板。
                        IconButton(onClick = { filterOpen = true }) {
                            Icon(
                                imageVector = Icons.Default.FilterList,
                                contentDescription = "筛选",
                                tint = if (filters.active) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                },
                            )
                        }
                    },
                )
                FlSegmentedControl(
                    segments = listOf(
                        FlSegment("rank", rankLabel),
                        FlSegment("crowd", "众筹"),
                    ),
                    selectedIndex = tab,
                    onSelect = { tab = it },
                    // 贴近顶栏：这一条默认上下各留 8dp，和上面的标题之间空出多余的一条缝。
                    verticalPadding = 0.dp,
                )
            }
        },
    ) { padding ->
        when (tab) {
            // 一张榜：所有机场，认同一票就是点赞，带价格 / 流量 / 周期筛选（见 [AirportRankTab]）。
            0 -> AirportRankTab(
                repository = repository,
                platform = platform,
                author = author,
                authorId = authorId,
                state = state,
                filters = filters,
                modifier = Modifier.fillMaxSize().padding(padding),
                setupGate = setupGate,
                onOpenAirport = onOpenAirport,
            )

            // 合买：另一条数据线（`CrowdAirport`），见 [AirportCrowdTab]。
            else -> AirportCrowdTab(
                repository = repository,
                platform = platform,
                author = author,
                authorId = authorId,
                modifier = Modifier.fillMaxSize().padding(padding),
                setupGate = setupGate,
                onOpenGroup = onOpenGroup,
            )
        }
    }

    // 筛选面板：底部弹出，条件与榜单共用同一份状态。
    if (filterOpen) {
        AirportFiltersSheet(
            filters = filters,
            onChange = { filters = it },
            onDismiss = { filterOpen = false },
        )
    }
}
