package io.github.samolego.canta.ui.screen

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items as gridItems
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.ViewList
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.produceState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.samolego.canta.core.CantaPlatform
import io.github.samolego.canta.core.PrivilegeChoice
import io.github.samolego.canta.core.PrivilegeKind
import io.github.samolego.canta.core.PrivilegeStatus
import io.github.samolego.canta.data.cache.ScreenCache
import kotlinx.serialization.Serializable
import io.github.samolego.canta.data.community.PlanRepository
import io.github.samolego.canta.data.recommend.RecommendedApp
import io.github.samolego.canta.data.recommend.Recommendations
import io.github.samolego.canta.data.recommend.SuggestedApp
import io.github.samolego.canta.data.recommend.githubOwnerOf
import io.github.samolego.canta.data.recommend.githubProjectUrl
import io.github.samolego.canta.data.recommend.appliedQueueFingerprint
import io.github.samolego.canta.generated.resources.Res
import io.github.samolego.canta.generated.resources.recommend_cat_files
import io.github.samolego.canta.generated.resources.recommend_cat_media
import io.github.samolego.canta.generated.resources.recommend_cat_privacy
import io.github.samolego.canta.generated.resources.recommend_cat_store
import io.github.samolego.canta.generated.resources.recommend_cat_system
import io.github.samolego.canta.generated.resources.recommend_cat_tools
import io.github.samolego.canta.generated.resources.recommend_cat_vpn
import io.github.samolego.canta.generated.resources.recommend_details
import io.github.samolego.canta.generated.resources.recommend_empty
import io.github.samolego.canta.generated.resources.recommend_footer
import io.github.samolego.canta.generated.resources.recommend_closed_source
import io.github.samolego.canta.generated.resources.recommend_switch_grid
import io.github.samolego.canta.generated.resources.recommend_switch_list
import io.github.samolego.canta.generated.resources.recommend_tab_list
import io.github.samolego.canta.generated.resources.recommend_tab_vote
import io.github.samolego.canta.generated.resources.recommend_title
import io.github.samolego.canta.generated.resources.privilege_chooser_dhizuku_note
import io.github.samolego.canta.generated.resources.settings_privilege_dhizuku
import io.github.samolego.canta.generated.resources.settings_privilege_root
import io.github.samolego.canta.generated.resources.settings_privilege_shizuku
import io.github.samolego.canta.ui.component.CantaDialog
import io.github.samolego.canta.ui.component.PostImageCache
import io.github.samolego.canta.ui.component.rememberRememberedGridState
import io.github.samolego.canta.ui.component.rememberRememberedListState
import io.github.samolego.canta.ui.component.ScrollToTopEffect
import io.github.samolego.canta.data.cache.stableMerge
import io.github.samolego.canta.ui.component.ScreenTopBar
import io.github.samolego.canta.ui.component.WIDE_DIALOG_WIDTH
import io.github.samolego.canta.ui.dialog.privilegeStatusText
import io.github.samolego.canta.ui.fl.FlSegment
import io.github.samolego.canta.ui.fl.FlSegmentedControl
import io.github.samolego.canta.ui.fl.FlSurfaceLevel
import io.github.samolego.canta.ui.fl.FlTopBarHeight
import io.github.samolego.canta.ui.fl.colorOf
import io.github.samolego.canta.util.IdentitySetup
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.decodeToImageBitmap
import org.jetbrains.compose.resources.stringResource

/** Room kept under the last row for the floating bar, which draws over the content. */
private val BarRoom = 96.dp

/** The tile that stands in for an app icon: the catalog carries no images. */
private val TileSize = 46.dp

/** The tile of a grid cell, which has no room for a summary under it. */
private val CellTileSize = 56.dp

/** The tile of one list card: a little smaller than the grid cell, since the row is tighter now. */
private val CardTileSize = 44.dp

/** The tile of a proposed app's row, which has to stay one line tall. */
private val RowTileSize = 30.dp

/** Narrowest cell the grid will lay out, which settles on four columns on a phone. */
private val MinCellWidth = 76.dp

/** The first half of the page: everything the catalog lists, pinned entries and categories alike. */
private const val TAB_LIST = 0

/** The second half: the community's queue — the form that files one, and the votes it collects. */
private const val TAB_VOTE = 1

/**
 * 社区条目被包成目录卡片（[SuggestedApp.asPinned]）时 id 的前缀。
 *
 * 派生的 id 必须和目录条目分得开：详情页是按 id 在目录里找的，撞上一个同名目录条目就会打开错的
 * 那一条；反过来，带这个前缀就说明"这条的真身在社区队列里"——见 `RecommendationsScreen` 里的
 * `openDetails`：它按前缀把条目交回社区源，否则点开会是"这条推荐没找到"。
 */
internal const val COMMUNITY_ID_PREFIX: String = "community-"

/** Green for "这个应用该进列表", the same pass colour the other votes use. */
internal val SuggestAgree = Color(0xFF2FA84F)

/** Grey-red for "不认同"; quieter than [SuggestAgree], because a rejected entry is not a fault. */
internal val SuggestDisagree = Color(0xFFC0564C)

/** Fallback tile colours, for a catalog entry that names no accent. */
private val FallbackAccents = listOf(
    Color(0xFF5C6BC0),
    Color(0xFF26A69A),
    Color(0xFFEF6C00),
    Color(0xFF8E24AA),
    Color(0xFF1E88E5),
)

/**
 * 这一页的一屏快照，进程级存着（见 [ScreenCache]）：进来先把上一份画出来，网络回来再顶掉。
 *
 * 为什么需要它：这一页每次被导航进来都是新的 Composable 实例，`remember` 跟着一起没了，于是
 * 「切到别的页面再切回来」固定是「转圈 → 等网络 → 才出现」。两半各有各的原因——目录那一半要
 * 经一次 suspend 的打包资源读取才落到 state 里，第一帧仍是 `null`；真正贵的是社区队列那一半，
 * 那是一趟网络往返，每次进来都转圈就是从这来的。
 *
 * 只放画一屏要用的只读数据：打包目录和社区队列。**不放** `MutableState`、协程、回调、对话框
 * 开关——`detail` / `suggestionDetail` / `composerOpen` 这些重新进来本该是关着的。
 *
 * 两份捆成一份：它们一起决定这一页长什么样，分开存会出现「队列到了、目录还是空的」中间态。
 */
@Serializable
private data class RecommendationsSnapshot(
    /**
     * 只存社区队列。
     *
     * 打包目录（[Recommendations]）**不进来**：它是随包发出去的静态资源，`Recommendations.bundled()`
     * 读一次就有，存进缓存既没有收益，还要求那个类本身可序列化——它带着非数据的内部集合，
     * 为了缓存去改它的形状不划算。
     */
    val suggested: List<SuggestedApp>,
)

/**
 * 快照的键：带上身份。队列里每一条的「我投过没有」（[SuggestedApp.mine]）是某个身份自己的答案，
 * 不同身份共用一格会把别人的票画成本机的。惯例见 [ScreenCache]（`"screen:<页面>:<身份>"`）。
 */
private fun recommendationsCacheKey(owner: String): String = "screen:recommendations:$owner"

/**
 * The recommendations page, in two halves kept apart on purpose, because they answer two different
 * questions: what is worth installing, and what other people want added to that.
 *
 * The first half is the list: a wall of icons by default — a name under each tile, four to a row,
 * the way an app store shows them — and the toolbar button switches it to one card per app with the
 * summary spelled out. The author is not printed under the name: a tap opens the page where the
 * whole entry is, and a name written twice on two lines reads as a bug, not as credit. The
 * arrangement is a stored setting, not a per-visit whim: coming back shows what was chosen. Which of
 * an entry's replacement packages this phone still has is settled on that page rather than here —
 * see [RecommendDetailScreen].
 *
 * The second half is the community's queue: anybody may put an app up, provided it is open source
 * and lives on GitHub, and the votes decide whether it joins the list — forty-five votes in all, of
 * which eighty per cent have to agree. Those rows are one line tall with the two counts in them, because
 * the queue is a list to work through, not a page of essays: the summary and the proposer are in the
 * sheet a tap opens.
 *
 * Both halves are read from the state of this one composable, so switching between them costs
 * nothing: the catalog is read once, the queue once, and the scroll position of each half is its own.
 *
 * 分格：应用推荐 / 应用投票。两格读的是同一份社区队列（推荐是目录 + 已上榜，投票是候选池），
 * 共用一条快照。**机场不在这里**：推荐 / 投票 / 众筹三格搬到了独立页
 * （[AirportHubScreen]，从设置页进），那一块读的是另一张表、另一套门槛，混在这条分段控件上
 * 会让一页同时回答两个系统的问题。
 *
 * 两格里的条目点开是整页详情（[RecommendDetailScreen]）。
 *
 * 详情不再是弹窗：评论要读、要回、要滚，弹窗放不下（见 [Screen.RecommendDetail]）。
 * 这一页只负责"点了哪个条目"，把「来源 + id」交回调用方，由它去导航。
 *
 * @param repository the community backend, for the second half; null leaves it out.
 * @param author the name this install's submissions are signed with.
 * @param authorId the identity number behind [author]: what "mine" and one vote per identity key on.
 * @param asGrid false for the one-card-per-app arrangement of the first half.
 * @param onOpenApp opens the app detail page of a package, which is where the removal controls are;
 *   nothing is uninstalled from this page itself.
 * @param onOpenDetail 条目被点开：参数是「来源 + id」（`app` / `suggestion`，见
 *   [Screen.RecommendDetail]）。两格共用这一个回调：页面里"打开详情"这件事对目录条目、
 *   社区条目是同一个动作，差的是来源那一段，而来源本来就是路由的一个参数。
 * @param onVoteQueueSeen the queue as it stood when the vote tab was opened, so the caller can
 *   store it and put out the red dot that said somebody had voted.
 */
@Composable
fun RecommendationsScreen(
    platform: CantaPlatform,
    repository: PlanRepository? = null,
    /** 兑换中心（码池）：机场那一块里的「发布一批码 / 兑换 / 我的码」。 */
    author: String = "",
    authorId: String = "",
    asGrid: Boolean = true,
    onToggleLayout: () -> Unit = {},
    onOpenApp: (String) -> Unit = {},
    /** 条目被点开：`source` 是 `app` / `suggestion`，`key` 是那一条的 id。 */
    onOpenDetail: (String, String) -> Unit = { _, _ -> },
    /** 自上次看过投票那一格以来，新进精选的条目数：那个点就画在投票标签上。 */
    newApplied: Int = 0,
    onVoteQueueSeen: (String) -> Unit = {},
    /** 名字与头像设过了没有：没设过提交键灰掉（见 [IdentitySetup]）。 */
    setupGate: IdentitySetup = IdentitySetup.UNSET,
    /**
     * 这台手机现在能走哪几条权限，来自 `CantaHandler.privilegeChoices()`。空列表 = 不画那张卡。
     *
     * 放在这一页是因为这一页本来就在推 Shizuku / Dhizuku：装完那一步之后"还差授权"没人告诉
     * 用户，得自己想起来去设置里翻。卡上只读状态，动作是打开管理器本身——授权只能在那里给，
     * 这一页不代替它弹任何东西。
     */
    privilegeChoices: List<PrivilegeChoice> = emptyList(),
    /** 某条通道被点：`installed` 为假表示那台手机上还没有它，调用方该把用户送去下载页。 */
    onPrivilegeRoute: (PrivilegeKind, Boolean) -> Unit = { _, _ -> },
    /** 卡上那句「设置里切换」：权限的整张选择表在设置里，这一页只摆状态。 */
    onOpenPrivilegeSettings: () -> Unit = {},
) {
    val scope = rememberCoroutineScope()
    // 上一次进来画出来的那一份：先画它，网络回来再顶掉（见 [RecommendationsSnapshot]）。
    // 身份是这一格的一部分：队列里的「我投过没有」按身份算。
    val cacheOwner = authorId.ifEmpty { author }
    val cacheKey = recommendationsCacheKey(cacheOwner)
    val cached = remember(cacheKey) { ScreenCache.get<RecommendationsSnapshot>(cacheKey) }
    // 打包目录是本地资源，不经过缓存：读一次就有，冷启动也不会慢。
    var catalog by remember(cacheKey) { mutableStateOf<Recommendations?>(null) }
    /** What the search box holds; empty shows the whole catalog, categories and all. */
    var query by rememberSaveable { mutableStateOf("") }
    /**
     * 选中的分类。默认就是第一个分类（不是「全部」）：一进来先看一类，比一屏塞下全部更好挑；
     * 「全部」留在横条最后，想一次扫完再点它，那时 [categoryPick] 是空串，按分组显示。
     */
    var categoryPick by rememberSaveable { mutableStateOf(Recommendations.CATEGORIES.first()) }
    /** Which half is showing. The list is what the bar leads here for, so it opens first. */
    var tab by rememberSaveable { mutableIntStateOf(TAB_LIST) }

    // 顶栏那颗搜索胶囊：上滑时随内容收进顶栏（与帖子页同一个手感，见 PostsSection 的 headerScroll）。
    // 收到底就只剩顶栏右上角那一颗搜索图标，点它展开并聚焦；搜索框里有字、或正在输入时锁着不收。
    val searchFocus = remember { FocusRequester() }
    var searchFocused by remember { mutableStateOf(false) }
    var requestSearchFocus by remember { mutableStateOf(false) }
    val searchRange = with(LocalDensity.current) { 44.dp.toPx() }
    var searchOffset by remember { mutableStateOf(0f) }
    val searchProgress = (searchOffset / searchRange).coerceIn(0f, 1f)
    val headerScroll = remember(searchRange, searchFocused, query, tab) {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                if (tab != TAB_LIST) return Offset.Zero
                if (searchFocused || query.isNotBlank()) return Offset.Zero
                val previous = searchOffset
                searchOffset = (searchOffset - available.y).coerceIn(0f, searchRange)
                return Offset(0f, previous - searchOffset)
            }
        }
    }
    LaunchedEffect(searchFocused, query, tab) {
        if (searchFocused || query.isNotBlank() || tab != TAB_LIST) searchOffset = 0f
    }

    // 四格也能左右滑：点标签换一格，手指左右滑也换。`tabs` 只管手势，`tab` 仍然是"现在看的是哪一格"——
    // 顶栏那个版式按钮、投票那一格的点、以及各分支的判断都还读 `tab`，滑动只负责把它改掉。
    val tabs = rememberPagerState(initialPage = tab, pageCount = { 2 })
    // 两个方向必须分开写，否则会互相打断：以前是 `currentPage` 一变就写回 `tab`，而 `tab` 一变又
    // `animateScrollToPage`——翻页动画走到一半，`currentPage` 先跳到目标页，写回 `tab`，于是又起一次
    // 动画去同一个地方，前一次被取消。手指离开时动画已经没人推了，页面就停在两张中间。
    //
    // 现在：**只有停稳之后**才把页码写回 `tab`（滚动过程中 `isScrollInProgress` 为真，一律不理）。
    LaunchedEffect(tabs) {
        snapshotFlow { tabs.currentPage to tabs.isScrollInProgress }.collect { (shown, scrolling) ->
            if (!scrolling && shown != tab) tab = shown
        }
    }
    // 反向：`tab` 被改（点标签）就翻过去，**不再看 `isScrollInProgress`**。加那道门会漏掉一种情况：
    // 惯性还在滑的时候点标签，程序跳过不翻页，紧接着上面那条写回把 `tab` 改回落稳的那一页——
    // 用户看到的是"点了没反应，标签自己弹回去"。这条路径不会成环：写回只在停稳时发生。
    LaunchedEffect(tab, tabs) {
        if (tabs.currentPage != tab) tabs.animateScrollToPage(tab)
    }
    // One scroll position per half, kept here rather than inside the tab: rebuilt on every switch,
    // a list would come back to its top and lose the row the reader was on.
    //
    // 位置还落盘（见 [rememberRememberedGridState] / [rememberRememberedListState]）：冷启动再进来
    // 也停在原来那一行，不是从顶部重新看一遍。
    val listGridState = rememberRememberedGridState("recommend:grid")
    val listColumnState = rememberRememberedListState("recommend:list")
    val voteQueueState = rememberRememberedListState("recommend:votes")
    // 双击底栏「推荐」那一格：两半各自回顶部——只有那份不在顶上的才会真滚。
    ScrollToTopEffect(listGridState)
    ScrollToTopEffect(listColumnState)
    ScrollToTopEffect(voteQueueState)
    // 滑回顶部：搜索胶囊重新展开。与帖子页同一条判据（列表在第一项、且偏移为 0）。
    LaunchedEffect(listGridState) {
        snapshotFlow {
            listGridState.firstVisibleItemIndex == 0 && listGridState.firstVisibleItemScrollOffset == 0
        }.collect { atTop -> if (atTop) searchOffset = 0f }
    }
    LaunchedEffect(listColumnState) {
        snapshotFlow {
            listColumnState.firstVisibleItemIndex == 0 && listColumnState.firstVisibleItemScrollOffset == 0
        }.collect { atTop -> if (atTop) searchOffset = 0f }
    }

    // The open half: the queue of proposed apps, how the votes stand, and the form that files one.
    // 队列先从缓存摆上：有上一份时这一半立刻有内容，不再等那一趟网络。
    var suggested by remember(cacheKey) { mutableStateOf(cached?.suggested.orEmpty()) }
    var suggestReloads by remember { mutableIntStateOf(0) }
    var suggestError by remember { mutableStateOf<String?>(null) }
    var votingId by remember { mutableStateOf(0L) }
    var composerOpen by remember { mutableStateOf(false) }
    var submitting by remember { mutableStateOf(false) }
    var submitError by remember { mutableStateOf<String?>(null) }

    // 有缓存就不必再读一遍打包资源（重读也是一样的内容）；key 里带 [cacheKey]，是因为换身份时
    // 上面的 state 会跟着键重建，那时不重跑这个 effect 就会永远停在转圈上。
    LaunchedEffect(cacheKey) {
        if (catalog == null) catalog = Recommendations.bundled()
    }

    LaunchedEffect(repository, cacheOwner, suggestReloads) {
        val repo = repository ?: return@LaunchedEffect
        val fresh = repo.suggestedApps(cacheOwner)
        if (fresh != null) {
            // 就地合并（见 [stableMerge]）：票数没变的那几条沿用旧实例，整屏不重画。
            val merged = stableMerge(suggested, fresh) { it.id }
            if (merged !== suggested) suggested = merged
            suggestError = null
        } else {
            // A backend without the function is not a failure of the page: it simply has no
            // proposals, and `lastError` is the function-missing message. A call that never
            // arrived leaves `lastError` null, which is the case that needs words of its own.
            suggestError = repo.lastError ?: "社区推荐拉不到，检查一下网络或代理再刷新。"
        }
    }

    val loaded = catalog
    // 每拿到新的一屏就写回缓存：下次进来先画它，再在后台刷新。写的就是「屏幕上现在这一份」——
    // 队列那趟拉失败时 `suggested` 没被清空，所以一次断网不会把已经看到的队列从缓存里抹掉。
    LaunchedEffect(cacheKey, suggested) {
        if (cacheKey.isNotEmpty()) {
            ScreenCache.put(cacheKey, RecommendationsSnapshot(suggested))
        }
    }
    // Looking at the queue is what makes it read: the fingerprint goes back to the caller, which
    // stores it and takes the dot off the tab. Opening the page is not enough — the list half says
    // nothing about votes — so this waits for the vote half and for the queue to have arrived.
    // 打开投票那一格就算看过：写回的是「此刻与我有关的、上榜的 id 列表」，不是票数。队列空的
    // 时候也写：看过的那一刻一条有关的都没有上榜，本身是一个状态。
    LaunchedEffect(tab, suggested, cacheOwner) {
        if (tab == TAB_VOTE) onVoteQueueSeen(appliedQueueFingerprint(suggested, cacheOwner))
    }
    // 目录条目 + 上榜的社区条目一起按分类归组：**没有单独的「本站推荐」组**，推荐的条目留在
    // 自己的分类里，只在介绍文字的颜色上不同（见 [AppGridCell] / [RecommendationCard]）。
    val byCategory = remember(loaded, suggested) {
        val shipped = loaded?.apps.orEmpty()
        val pinned = suggested.filter { it.applied }.map { it.asPinned() }
        (shipped + pinned)
            .distinctBy { it.url.trim().trimEnd('/').lowercase() }
            .groupBy { it.category }
    }
    val allGroups = remember(byCategory) {
        Recommendations.CATEGORIES.mapNotNull { key -> byCategory[key]?.let { key to it } }
    }
    // 选中某个分类就只留那一组；分类横条（[CategoryRail]）改的就是这一个键。
    val groups = remember(allGroups, categoryPick) {
        if (categoryPick.isEmpty()) allGroups else allGroups.filter { it.first == categoryPick }
    }
    // While a search is running the category headings go away: a result is a result wherever it is
    // filed, and a heading with one row under it is noise. 搜索**不按分类过滤**：默认停在第一个
    // 分类上，要是连搜索也只看这一类，"搜 via 搜不到"就成了一个说不清的问题。
    val found = remember(loaded, query) { loaded?.search(query).orEmpty() }
    val searching = query.isNotBlank()
    /** 每个分类有几个条目：分类横条上的数字从这一份来，不另算一遍。 */
    val categoryCounts = remember(allGroups) { allGroups.associate { (key, apps) -> key to apps.size } }
    val canVote = authorId.isNotEmpty() || author.isNotEmpty()

    val submit: (String, String, String, String, String) -> Unit = submit@{ name, url, summary, category, license ->
        val repo = repository
        if (repo == null) {
            submitError = "社区后端没连上，提交没发出去。"
            return@submit
        }
        scope.launch {
            submitting = true
            submitError = null
            val id = repo.addSuggestedApp(
                name = name,
                url = url,
                summary = summary,
                category = category,
                license = license,
                author = author.ifEmpty { githubOwnerOf(url) },
                authorId = authorId,
            )
            submitting = false
            if (id != null) {
                composerOpen = false
                suggestReloads++
                platform.showMessage("已提交，等大家投票")
            } else {
                submitError = repo.lastError ?: "没发出去：检查一下网络再试"
            }
        }
    }

    val vote: (SuggestedApp, Boolean) -> Unit = { app, agree ->
        if (votingId == 0L) {
            val repo = repository
            if (repo == null) {
                platform.showMessage("社区后端没连上，投票没发出去。")
            } else {
                // Lifted out of the coroutine on purpose: two taps that arrive in the same frame
                // both pass the check above, and the second one would then overwrite the marker
                // the first is still using.
                votingId = app.id
                scope.launch {
                    val fresh = repo.voteSuggestedApp(app.id, authorId.ifEmpty { author }, agree)
                    votingId = 0L
                    if (fresh == null) {
                        platform.showMessage("没投上：${repo.lastError ?: "检查一下网络再试"}")
                    } else {
                        suggestReloads++
                    }
                }
            }
        }
    }

    val openSuggest: () -> Unit = { composerOpen = true }
    // 两格时每格有一半宽度，标签仍然只放短词；数字拼进标签会跟着字宽抖，计数一律画在内容区的
    // SectionHeader 里。
    val listTabLabel = stringResource(Res.string.recommend_tab_list)
    val voteTabLabel = stringResource(Res.string.recommend_tab_vote)

    Scaffold(
        topBar = {
            // 与帖子页同一套排法（见 PostsSection 的 headerSleep）：顶栏 + 一行"展开时留给搜索胶囊"
            // 的高度，胶囊本身是一个**绝对定位的浮层**——展开时挂在顶栏正下方，上滑时一路滑进顶栏
            // 右上角那一格（宽 40、右边界 20+48+8），所以它和那颗搜索图标是同一个东西的两个状态，
            // 不是两个各自独立的控件。分段控件在浮层**下面**，不会被盖住。
            BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
                val morph = FastOutSlowInEasing.transform(searchProgress)
                // ScreenTopBar 用默认高度 FlTopBarHeight（状态栏由它自己加），这里按同一份数算坐标。
                val barTop = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
                val barBottom = barTop + FlTopBarHeight
                Column {
                    // A page the bottom bar leads to: no chevron. The layout button belongs to the
                    // list half: the queue is a list of rows, nothing to rearrange there.
                    ScreenTopBar(
                        title = stringResource(Res.string.recommend_title),
                        actions = {
                            if (tab == TAB_LIST) {
                                // 搜索那一格：位置与胶囊的终点重合，收上去时看起来就是"落进这一格"。
                                // 没收起时它只占位，版式按钮不会因为图标出现 / 消失而左右跳。
                                Box(modifier = Modifier.size(40.dp), contentAlignment = Alignment.Center) {
                                    if (searchProgress >= 0.98f) {
                                        IconButton(onClick = {
                                            searchOffset = 0f
                                            requestSearchFocus = true
                                        }) {
                                            Icon(
                                                imageVector = Icons.Default.Search,
                                                contentDescription = "搜索应用",
                                            )
                                        }
                                    }
                                }
                                IconButton(onClick = onToggleLayout) {
                                    Icon(
                                        imageVector = if (asGrid) Icons.Default.ViewList else Icons.Default.GridView,
                                        contentDescription = stringResource(
                                            if (asGrid) Res.string.recommend_switch_list else Res.string.recommend_switch_grid,
                                        ),
                                    )
                                }
                            }
                        },
                    )
                    // 展开时这一行是胶囊的位置，收起时归零——分段控件跟着贴上顶栏。
                    if (tab == TAB_LIST) {
                        Spacer(modifier = Modifier.height(40.dp * (1f - morph)))
                    }
                    // 两块当一个控制：应用目录、社区投票。机场那一整块（推荐 / 投票 / 众筹）在
                    // 设置页进去的独立页里（[AirportHubScreen]），不再挤在这条控件上。
                    FlSegmentedControl(
                        segments = listOf(
                            FlSegment("list", listTabLabel),
                            FlSegment("vote", voteTabLabel),
                        ),
                        selectedIndex = tab,
                        onSelect = { tab = it },
                        // 新上榜的点画在「投票」这一格上：那条消息是投票区的，不是整页的。
                        // 组件自己把它画在标签右上角，不占布局、不参与读屏文本。
                        dots = if (newApplied > 0) setOf(TAB_VOTE) else emptySet(),
                        // 紧贴顶栏：默认 8dp 会在标题和这条控件之间留出一条没人用的缝。
                        verticalPadding = 4.dp,
                    )
                }
                // 浮层：胶囊本体。展开时挂在顶栏正下方（左右 16dp），收起时一路滑进顶栏右上角
                // 那一格（宽 40、右边界 = 20dp inset + 48dp 版式按钮 + 8dp 间距 = 76dp）。
                // y 从"顶栏内容底边"插值到"顶栏内容区垂直居中"，所以看起来是"钻上去落进那一格"。
                if (tab == TAB_LIST) {
                    val capsuleWidth = (maxWidth - 92.dp) * (1f - morph) + 40.dp * morph
                    val capsuleX = 16.dp + (maxWidth - 132.dp) * morph
                    val capsuleY = barBottom - 56.dp * morph
                    Box(
                        modifier = Modifier
                            .offset(x = capsuleX, y = capsuleY)
                            .width(capsuleWidth)
                            .height(40.dp),
                    ) {
                        if (morph < 0.98f) {
                            CatalogSearchField(
                                query = query,
                                onQueryChange = { query = it },
                                focusRequester = searchFocus,
                                requestFocus = requestSearchFocus,
                                onFocusRequested = { requestSearchFocus = false },
                                onFocusChange = { searchFocused = it },
                                modifier = Modifier.fillMaxSize(),
                            )
                        }
                    }
                }
            }
        },
    ) { padding ->
        if (loaded == null) {
            Box(modifier = Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) {
                CircularProgressIndicator()
            }
            return@Scaffold
        }

        // 点开一个条目：这一页只说出「来源 + id」，详情那一整页由调用方导航过去
        // （见 [Screen.RecommendDetail]）。这里不再留 detail / suggestionDetail 两个开关。
        //
        // 上榜的社区条目是从队列里包成目录卡片的（id 带 [COMMUNITY_ID_PREFIX]，见 [asPinned]）：
        // 它在目录里并不存在，按 `app` 源去找必然是"这条推荐没找到"。所以带前缀的一律交回社区源，
        // 用去掉前缀的那个数字 id 去取。
        val openDetails: (RecommendedApp) -> Unit = { app ->
            val communityId = app.id.removePrefix(COMMUNITY_ID_PREFIX)
            if (communityId != app.id) {
                onOpenDetail(RECOMMEND_SOURCE_SUGGESTION, communityId)
            } else {
                onOpenDetail(RECOMMEND_SOURCE_APP, app.id)
            }
        }
        val openSuggestion: (SuggestedApp) -> Unit = { app ->
            onOpenDetail(RECOMMEND_SOURCE_SUGGESTION, app.id.toString())
        }

        // 每一格各占一页：内容自己纵向滚，横向这一档留给翻页。`padding` 由各分支自己带，
        // 所以这里不再叠一层，否则翻页时左右两页的留白会对不齐。
        HorizontalPager(
            state = tabs,
            modifier = Modifier.fillMaxSize().nestedScroll(headerScroll),
        ) { shown ->
            if (shown == TAB_VOTE) {
                // 已上榜的从投票队列里移走：票已经够了、决定已经下了，再在这里列一次只是在请人
                // 对一件定下来的事重投一次。上榜的那条在上面的推荐列表里（featured 组）出现。
                val queue = remember(suggested) { suggested.filter { !it.applied } }
                // The queue on its own page: what others filed, one line each, and the form that adds
                // one. Nothing of the catalog here — this half is a list to work through.
                LazyColumn(
                    modifier = Modifier.fillMaxSize().padding(padding),
                    state = voteQueueState,
                    contentPadding = PaddingValues(bottom = BarRoom),
                ) {
                    item(key = "suggest-new") { SuggestEntryRow(onClick = openSuggest, inset = 16.dp) }
                    if (queue.isNotEmpty()) {
                        item(key = "community-head") {
                            SectionHeader(label = "大家推荐的", count = queue.size, inset = 16.dp)
                        }
                        items(queue.size, key = { "suggest-$it" }) { index ->
                            val entry = queue[index]
                            SuggestedRow(
                                app = entry,
                                voting = votingId == entry.id,
                                canVote = canVote,
                                inset = 16.dp,
                                onVote = { agree -> vote(entry, agree) },
                                onOpen = { openSuggestion(entry) },
                            )
                        }
                    } else if (suggested.isNotEmpty()) {
                        // 拉到了内容、但每一条都已经上榜：这不是"没人推荐"，说清楚去哪儿看。
                        item(key = "all-applied") {
                            CommunityHint(text = "都上榜了，去上面的推荐列表看", inset = 16.dp)
                        }
                    } else if (suggestError != null) {
                        item(key = "suggest-error") {
                            CommunityHint(text = "社区推荐暂时没拉到：$suggestError", inset = 16.dp)
                        }
                    }
                    item(key = "community-foot") { CommunityFoot(inset = 16.dp) }
                }
            } else if (asGrid) {
                LazyVerticalGrid(
                    columns = GridCells.Adaptive(minSize = MinCellWidth),
                    modifier = Modifier.fillMaxSize().padding(padding),
                    state = listGridState,
                    contentPadding = PaddingValues(start = 10.dp, end = 10.dp, bottom = BarRoom),
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    // 权限来源摆在分类之前：这一页推的就是那几个运行时，装完了"还差授权"这件事
                    // 得在同一个地方说，否则用户只会在下一次冻结失败时才发现。
                    item(key = "privilege", span = { GridItemSpan(maxLineSpan) }) {
                        PrivilegeCard(
                            choices = privilegeChoices,
                            onRoute = onPrivilegeRoute,
                            onOpenSettings = onOpenPrivilegeSettings,
                        )
                    }
                    item(key = "categories", span = { GridItemSpan(maxLineSpan) }) {
                        CategoryRail(
                            selected = categoryPick,
                            counts = categoryCounts,
                            onSelect = { categoryPick = it },
                        )
                    }

                    if (loaded.apps.isEmpty()) {
                        item(key = "empty", span = { GridItemSpan(maxLineSpan) }) { EmptyNote() }
                    }

                    if (searching) {
                        if (found.isEmpty()) {
                            item(key = "no-hits", span = { GridItemSpan(maxLineSpan) }) {
                                NoHits(query = query)
                            }
                        }
                        gridItems(found, key = { "hit-${it.id}" }) { app ->
                            AppGridCell(app = app, onClick = { openDetails(app) })
                        }
                        item(key = "footer", span = { GridItemSpan(maxLineSpan) }) {
                            FooterNote(found.size)
                        }
                    } else {
                        groups.forEach { (category, apps) ->
                            // 上面那颗分类 chip 已经写着"现在看的是哪一类"，这里只在「全部」时
                            // 才需要分组标题；不然同一句话会出现两次。
                            if (categoryPick.isEmpty()) {
                                item(key = "head-$category", span = { GridItemSpan(maxLineSpan) }) {
                                    SectionHeader(label = categoryLabel(category), count = apps.size)
                                }
                            }
                            gridItems(apps, key = { it.id }) { app ->
                                AppGridCell(app = app, onClick = { openDetails(app) })
                            }
                        }

                        item(key = "footer", span = { GridItemSpan(maxLineSpan) }) {
                            FooterNote(loaded.apps.size)
                        }
                    }
                }
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize().padding(padding),
                    state = listColumnState,
                    contentPadding = PaddingValues(bottom = BarRoom),
                ) {
                    // 同上一处（网格那一半）：两条分支共用一张卡，位置也一致。
                    item(key = "privilege") {
                        PrivilegeCard(
                            choices = privilegeChoices,
                            onRoute = onPrivilegeRoute,
                            onOpenSettings = onOpenPrivilegeSettings,
                        )
                    }
                    item(key = "categories") {
                        CategoryRail(
                            selected = categoryPick,
                            counts = categoryCounts,
                            onSelect = { categoryPick = it },
                        )
                    }

                    if (loaded.apps.isEmpty()) {
                        item(key = "empty") { EmptyNote() }
                    }

                    if (searching) {
                        if (found.isEmpty()) {
                            item(key = "no-hits") { NoHits(query = query, inset = 16.dp) }
                        }
                        items(found, key = { "hit-${it.id}" }) { app ->
                            RecommendationCard(app = app, onClick = { openDetails(app) })
                        }
                        item(key = "footer") { FooterNote(found.size, inset = 16.dp) }
                    } else {
                        groups.forEach { (category, apps) ->
                            // 同上一处：选着某一类时不再重复画它的标题，「全部」时才分组。
                            if (categoryPick.isEmpty()) {
                                item(key = "head-$category") {
                                    SectionHeader(label = categoryLabel(category), count = apps.size, inset = 16.dp)
                                }
                            }
                            items(apps, key = { it.id }) { app ->
                                RecommendationCard(app = app, onClick = { openDetails(app) })
                            }
                        }

                        item(key = "footer") { FooterNote(loaded.apps.size, inset = 16.dp) }
                    }
                }
            }
        }
    }

    if (composerOpen) {
        SuggestComposerDialog(
            submitting = submitting,
            error = submitError,
            onDismiss = {
                composerOpen = false
                submitError = null
            },
            onSubmit = submit,
            setupGate = setupGate,
        )
    }
}

/**
 * A proposal that cleared the bar, drawn with the same cards the shipped entries use: the queue and
 * the list are two views of one page, and an entry the queue marks as accepted has to look the same
 * once it is under the pinned heading. The id is prefixed so it cannot collide with a shipped one.
 */
private fun SuggestedApp.asPinned(): RecommendedApp = RecommendedApp(
    id = "$COMMUNITY_ID_PREFIX$id",
    name = name,
    author = author,
    category = category,
    url = url,
    summary = summary,
    license = license,
    mark = tileMark,
    featured = true,
)

/**
 * The author of an app, for the page that spells an entry out — or nothing when it would only
 * repeat the name it already stands under.
 *
 * internal 而不是 private：详情整页（[RecommendDetailScreen]）与列表要写同一行"作者 X · 许可证"，
 * 两处各写一遍迟早会一处判重、一处不判，同一个作者在一页上出现两次。
 */
internal fun authorLineOf(name: String, author: String): String? {
    val trimmed = author.trim()
    if (trimmed.isEmpty()) return null
    val plain = trimmed.filter { it.isLetterOrDigit() }.lowercase()
    if (plain.isEmpty() || plain == name.trim().filter { it.isLetterOrDigit() }.lowercase()) return null
    return trimmed
}

/** A category heading, with how many apps are filed under it; [inset] lines it up with the row below. */
@Composable
private fun SectionHeader(label: String, count: Int, inset: Dp = 6.dp) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(start = inset, end = inset, top = 14.dp, bottom = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.primary,
        )
        Spacer(modifier = Modifier.width(6.dp))
        Text(
            text = count.toString(),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/** One quiet line of explanation, for the cases where the list below it is missing. */
@Composable
private fun CommunityHint(text: String, inset: Dp = 6.dp) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.fillMaxWidth().padding(start = inset, end = inset, top = 6.dp, bottom = 2.dp),
    )
}

/**
 * 这一页顶上的「权限来源」卡：三条通道各自走到哪一步，以及差的那一步在哪个应用里给。
 *
 * 只读状态、只开管理器，不在这里弹授权——root 的授权在 root 管理器自己的弹窗里，Shizuku 的在
 * 它自己的服务页，Dhizuku 的在它的批准页，代它弹一次等于多一条要跟它保持同步的路。整张表的
 * 选择（切换通道、重新检测）仍在设置里，卡上那句话就是把用户送过去。
 *
 * 措辞不自己另写一套：状态词与 Dhizuku 的能力边界都取自 [privilegeStatusText] 与
 * `privilege_chooser_dhizuku_note`，同一件事在两页只有一种说法。
 */
@Composable
private fun PrivilegeCard(
    choices: List<PrivilegeChoice>,
    onRoute: (PrivilegeKind, Boolean) -> Unit,
    onOpenSettings: () -> Unit,
) {
    // NONE 不是一条通道，只是"什么都没有"的占位；它出现时这张卡整体不画。
    val routes = remember(choices) { choices.filter { it.kind != PrivilegeKind.NONE } }
    if (routes.isEmpty()) return

    val scheme = MaterialTheme.colorScheme
    val current = routes.firstOrNull { it.current }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 16.dp, end = 16.dp, top = 6.dp, bottom = 2.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(scheme.surfaceContainerLow)
            .padding(start = 12.dp, end = 8.dp, top = 6.dp, bottom = 10.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = "权限来源",
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold,
                color = scheme.onSurface,
                modifier = Modifier.weight(1f),
            )
            TextButton(
                onClick = onOpenSettings,
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
            ) {
                Text(text = "设置里切换", style = MaterialTheme.typography.labelSmall)
            }
        }
        Text(
            text = when {
                // 顺序也是这样：先判 null（`current` 才智能转换），再判 Dhizuku——它共享的是
                // 设备所有者，不是 shell，能做的事少一半，得单独说。
                current == null -> "现在还没有可用的权限：挑一条装上或授权，冻结和卸载才动得了。"
                current.kind == PrivilegeKind.DHIZUKU ->
                    "现在走的是 ${privilegeName(current.kind)}：只能冻结和卸载，装回来要 Shizuku 或 root。"
                else -> "现在走的是 ${privilegeName(current.kind)}。"
            },
            style = MaterialTheme.typography.labelSmall,
            color = scheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 2.dp),
        )
        routes.forEach { choice ->
            val granted = choice.status == PrivilegeStatus.ACTIVE
            // 一条通道能不能点：已经授权且在用的没什么可做，本机没有 su 时 root 也没得下。
            val action = when {
                !choice.installed && choice.kind == PrivilegeKind.ROOT -> null
                granted && choice.current -> null
                !choice.installed -> "去下载"
                else -> "打开"
            }
            Row(
                modifier = Modifier.fillMaxWidth().padding(top = 7.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    modifier = Modifier
                        .size(7.dp)
                        .clip(CircleShape)
                        .background(
                            when {
                                granted -> scheme.primary
                                choice.installed -> scheme.tertiary
                                else -> scheme.outline
                            },
                        ),
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = privilegeName(choice.kind),
                    style = MaterialTheme.typography.labelMedium,
                    color = scheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    text = if (choice.current && granted) {
                        "在用 · ${privilegeStatusText(choice)}"
                    } else {
                        privilegeStatusText(choice)
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = if (granted) scheme.primary else scheme.onSurfaceVariant,
                    maxLines = 1,
                )
                if (action != null) {
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(
                        text = action,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Medium,
                        color = scheme.primary,
                        maxLines = 1,
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .clickable(role = Role.Button) { onRoute(choice.kind, choice.installed) }
                            .padding(horizontal = 8.dp, vertical = 4.dp),
                    )
                }
            }
        }
        if (routes.any { it.kind == PrivilegeKind.DHIZUKU }) {
            Text(
                text = stringResource(Res.string.privilege_chooser_dhizuku_note),
                style = MaterialTheme.typography.labelSmall,
                color = scheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 8.dp),
            )
        }
    }
}

/** 通道的名字，与设置页那一行同名（[io.github.samolego.canta.ui.dialog.PrivilegeChooserDialog] 用的同一份）。 */
@Composable
private fun privilegeName(kind: PrivilegeKind): String = when (kind) {
    PrivilegeKind.ROOT -> stringResource(Res.string.settings_privilege_root)
    PrivilegeKind.SHIZUKU -> stringResource(Res.string.settings_privilege_shizuku)
    PrivilegeKind.DHIZUKU -> stringResource(Res.string.settings_privilege_dhizuku)
    PrivilegeKind.NONE -> ""
}

/** What the queue is and what it takes to leave it: the rule, said once, at the end of the list. */
@Composable
private fun CommunityFoot(inset: Dp = 6.dp) {
    Text(
        text = "满 ${SuggestedApp.VOTES_NEEDED} 票、且认同率到 " +
            "${(SuggestedApp.SHARE_NEEDED * 100).toInt()}% 就进「精选」；票数掉下去会自动退回来。",
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.fillMaxWidth().padding(start = inset, end = inset, top = 10.dp, bottom = 8.dp),
    )
}

/**
 * One app as a row: tile, name, and the state of its vote — one line tall, because the queue is a
 * list to work through rather than a page of essays. The summary and who proposed it are in the
 * sheet a tap opens; the two counts sit at the end of the row, small enough to be read at a glance
 * without turning the row into a dashboard.
 */
@Composable
private fun SuggestedRow(
    app: SuggestedApp,
    voting: Boolean,
    canVote: Boolean,
    inset: Dp,
    onVote: (Boolean) -> Unit,
    onOpen: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val accent = remember(app.id, app.category) { accentOf("", "${app.id}-${app.category}") }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = inset, end = inset, top = 4.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(scheme.surfaceContainerLow)
            .clickable(
                onClickLabel = stringResource(Res.string.recommend_details, app.name),
                role = Role.Button,
                onClick = onOpen,
            )
            .padding(start = 9.dp, end = 6.dp, top = 7.dp, bottom = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        AppTile(mark = app.tileMark, accent = accent, size = RowTileSize, corner = 10.dp)
        Spacer(modifier = Modifier.width(9.dp))
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = app.name,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                if (app.applied) {
                    Spacer(modifier = Modifier.width(5.dp))
                    Text(
                        text = "已上榜",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = Color.White,
                        modifier = Modifier
                            .clip(RoundedCornerShape(percent = 50))
                            .background(SuggestAgree)
                            .padding(horizontal = 5.dp, vertical = 1.dp),
                    )
                }
            }
            Text(
                text = voteStateOf(app),
                style = MaterialTheme.typography.labelSmall,
                color = if (app.applied) scheme.primary else scheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Spacer(modifier = Modifier.width(6.dp))
        if (app.applied) {
            // The ballot is closed: an entry that cleared the bar has nothing left to vote on, so
            // the row shows the state instead of two pills that would only re-count the same votes.
            SettledVote()
        } else {
            CompactVote(
                label = "认同",
                count = app.agrees,
                selected = app.mine == true,
                color = SuggestAgree,
                enabled = canVote && !voting,
                onClick = { onVote(true) },
            )
            Spacer(modifier = Modifier.width(4.dp))
            CompactVote(
                label = "不认同",
                count = app.disagrees,
                selected = app.mine == false,
                color = SuggestDisagree,
                enabled = canVote && !voting,
                onClick = { onVote(false) },
            )
        }
    }
}

/** The one line under a proposed app's name: how far it is from the bar, in the fewest words. */
internal fun voteStateOf(app: SuggestedApp): String = when {
    app.applied -> "已上榜 · 认同率 ${((app.share ?: 0f) * 100).toInt()}%"
    app.missingVotes > 0 ->
        "还差 ${app.missingVotes} 票" + (app.share?.let { " · 认同 ${(it * 100).toInt()}%" } ?: "")
    (app.share ?: 0f) < app.shareNeeded ->
        "票数够了 · 认同率 ${((app.share ?: 0f) * 100).toInt()}%，还差 " +
            "${(app.shareNeeded * 100).toInt()}%"
    else -> "已达成条件，等待结算"
}

/**
 * The end of a proposal's run: it cleared the bar, so the ballot is closed and the two vote pills
 * give way to one state chip. There is nothing left to press — the counts are the record of how it
 * got here, not something a later tap is supposed to move.
 *
 * [label] is for the case where "closed" is not the whole story: an airport that passed the vote
 * has also **moved to another tab**, and saying where it went is more useful than "投票结束".
 */
@Composable
internal fun SettledVote(label: String = "投票结束") {
    val scheme = MaterialTheme.colorScheme
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(percent = 50))
            .background(scheme.secondaryContainer)
            .padding(horizontal = 9.dp, vertical = 3.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            fontSize = 11.sp,
            fontWeight = FontWeight.SemiBold,
            color = scheme.onSecondaryContainer,
            maxLines = 1,
        )
    }
}

/**
 * One side of a proposal's vote, small: a pill the height of the row's text, holding the label and
 * the count together. Filled once this install picked it, a raised surface while it did not.
 */
@Composable
internal fun CompactVote(
    label: String,
    count: Int,
    selected: Boolean,
    color: Color,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(percent = 50))
            .background(if (selected) color else FlSurfaceLevel.Page.raised.colorOf(scheme))
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 3.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (selected) {
            Text(text = "✓", fontSize = 9.sp, color = Color.White)
            Spacer(modifier = Modifier.width(3.dp))
        }
        Text(
            text = if (count > 0) "$label $count" else label,
            fontSize = 11.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            color = if (selected) Color.White else scheme.onSurface,
            maxLines = 1,
        )
    }
}

/**
 * One app as a tile: the icon stand-in and its name, nothing else. The author is not repeated under
 * it — a tap opens the page where the whole entry is, author and licence included, and a name
 * written twice on two lines reads as a bug rather than as credit.
 *
 * 站内推荐不再给图标加外圈颜色（用户要求去掉）：这一格只靠位置和分组说话，开源的条目由
 * 图标右上角那枚「开源」小标认出来。
 */
@Composable
private fun AppGridCell(
    app: RecommendedApp,
    onClick: () -> Unit,
) {
    val accent = remember(app.accent, app.id) { accentOf(app.accent, app.id) }
    val badge = if (!app.openSource) stringResource(Res.string.recommend_closed_source) else null
    Column(
        modifier = Modifier
            .clip(RoundedCornerShape(16.dp))
            .clickable(
                onClickLabel = stringResource(Res.string.recommend_details, app.name),
                role = Role.Button,
                onClick = onClick,
            )
            .padding(vertical = 8.dp, horizontal = 2.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        AppTile(
            mark = app.tileMark,
            accent = accent,
            size = CellTileSize,
            corner = 16.dp,
            badge = badge,
            icon = app.icon.ifEmpty { null },
        )
        Text(
            text = app.name,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.Medium,
            // 推荐（featured）的条目就用这一种颜色认出来：它们和别的条目同在一个分类里，
            // 不再单独占一个「本站推荐」组。
            color = if (app.featured) {
                MaterialTheme.colorScheme.primary
            } else {
                MaterialTheme.colorScheme.onSurface
            },
            textAlign = TextAlign.Center,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/**
 * The catalogue's category rail: one horizontally scrolling row of chips above the list.
 *
 * 一行横着的分类（"全部" + 六个分类），点一下只看那一类；再点「全部」回到分组视图。
 * 横着放而不是横着分组标题：分类是**筛选项**，不是内容本身的层级，竖着摆会让人以为列表被切成
 * 好几个页面。
 */
@Composable
private fun CategoryRail(
    selected: String,
    counts: Map<String, Int>,
    onSelect: (String) -> Unit,
) {
    val total = remember(counts) { counts.values.sum() }
    LazyRow(
        modifier = Modifier.fillMaxWidth(),
        contentPadding = PaddingValues(start = 14.dp, end = 14.dp, top = 8.dp, bottom = 2.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        items(Recommendations.CATEGORIES, key = { "cat-$it" }) { key ->
            val count = counts[key] ?: 0
            if (count > 0) {
                CategoryChip(
                    label = categoryLabel(key),
                    count = count,
                    selected = selected == key,
                    onClick = { onSelect(key) },
                )
            }
        }
        // 「全部」排在最后：页面默认落在第一个分类上，想一次扫完整个目录才点它。
        item(key = "cat-all") {
            CategoryChip(
                label = "全部",
                count = total,
                selected = selected.isEmpty(),
                onClick = { onSelect("") },
            )
        }
    }
}

/** One chip of [CategoryRail]: label, count, and a filled state for the one in use. */
@Composable
private fun CategoryChip(
    label: String,
    count: Int,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(percent = 50))
            .background(if (selected) scheme.primary else FlSurfaceLevel.Page.raised.colorOf(scheme))
            .clickable(role = Role.Tab, onClick = onClick)
            .padding(horizontal = 11.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            fontSize = 12.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            color = if (selected) scheme.onPrimary else scheme.onSurface,
            maxLines = 1,
        )
        if (count > 0) {
            Spacer(modifier = Modifier.width(4.dp))
            Text(
                text = count.toString(),
                fontSize = 10.sp,
                color = if (selected) scheme.onPrimary.copy(alpha = 0.75f) else scheme.onSurfaceVariant,
                maxLines = 1,
            )
        }
    }
}

/**
 * One app as a row: tile, name with its licence on the same line, and one sentence about it.
 *
 * 收紧过（用户要求）：许可证跟在名字后面，不再单独占一行；名字最多两行、介绍一行，超了截断；
 * 右侧那个外链图标去掉了——整张卡点下去就是进详情页，不需要再画一个"点这里"的符号。
 * 站内推荐也不再加外框颜色：分组标题已经说明了它是什么。
 */
@Composable
private fun RecommendationCard(
    app: RecommendedApp,
    onClick: () -> Unit,
) {
    val accent = remember(app.accent, app.id) { accentOf(app.accent, app.id) }
    val license = app.license.trim()
    val badge = if (!app.openSource) stringResource(Res.string.recommend_closed_source) else null

    Card(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 3.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(
                    onClickLabel = stringResource(Res.string.recommend_details, app.name),
                    role = Role.Button,
                    onClick = onClick,
                )
                .padding(horizontal = 12.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            AppTile(
                mark = app.tileMark,
                accent = accent,
                size = CardTileSize,
                corner = 13.dp,
                badge = badge,
                icon = app.icon.ifEmpty { null },
            )
            Spacer(modifier = Modifier.width(10.dp))
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = app.name,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    if (license.isNotEmpty()) {
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = license,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                if (app.summary.isNotBlank()) {
                    Text(
                        text = app.summary,
                        style = MaterialTheme.typography.bodySmall,
                        // 推荐（featured）的那几条：介绍文字用主题色分开，和同分类里的其它条目一眼可辨。
                        color = if (app.featured) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

/**
 * The row that opens the submission form: the one place on this page where the reader writes
 * instead of reading. It sits above the queue because that is the order of the flow — file one, and
 * it lands in the list underneath.
 */
@Composable
private fun SuggestEntryRow(onClick: () -> Unit, inset: Dp = 6.dp) {
    val scheme = MaterialTheme.colorScheme
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = inset, end = inset, top = 10.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(FlSurfaceLevel.Block.colorOf(scheme))
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(26.dp)
                .clip(RoundedCornerShape(9.dp))
                .background(scheme.primary),
            contentAlignment = Alignment.Center,
        ) {
            Text(text = "+", color = scheme.onPrimary, fontSize = 17.sp, fontWeight = FontWeight.Bold)
        }
        Spacer(modifier = Modifier.width(10.dp))
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = "推荐一个开源应用",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                color = scheme.onSurface,
            )
            Text(
                text = "只收 GitHub 上的开源项目，提交后由大家投票。",
                style = MaterialTheme.typography.labelSmall,
                color = scheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/** The six category keys, in the order the page lists them. */
private val ComposerCategories = listOf("system", "store", "privacy", "files", "media", "tools", "vpn")

/**
 * The submission form: the GitHub project page, what the app is called, where it belongs, one
 * sentence about it and its licence.
 *
 * The link field is the gate: [githubProjectUrl] has to recognise what was typed before the button
 * comes alive, because "open source, on GitHub" is the only promise the list makes and a form that
 * accepts anything would break it on the first submission.
 */
@Composable
private fun SuggestComposerDialog(
    submitting: Boolean,
    error: String?,
    onDismiss: () -> Unit,
    onSubmit: (String, String, String, String, String) -> Unit,
    /** 名字与头像设过了没有：没设过提交键灰掉并说一句为什么（见 [IdentitySetup]）。 */
    setupGate: IdentitySetup = IdentitySetup.UNSET,
) {
    val scheme = MaterialTheme.colorScheme
    var url by remember { mutableStateOf("") }
    var name by remember { mutableStateOf("") }
    var summary by remember { mutableStateOf("") }
    var license by remember { mutableStateOf("") }
    var category by remember { mutableStateOf("tools") }

    val normalized = githubProjectUrl(url)
    val canSend = normalized != null && name.trim().isNotEmpty() && !submitting && setupGate.ready

    CantaDialog(
        onDismissRequest = onDismiss,
        title = "推荐一个开源应用",
        widthFraction = WIDE_DIALOG_WIDTH,
        scrollable = true,
        buttons = {
            TextButton(onClick = onDismiss) { Text("取消") }
            Button(
                enabled = canSend,
                onClick = {
                    if (!setupGate.ready) return@Button
                    onSubmit(name.trim(), normalized.orEmpty(), summary.trim(), category, license.trim())
                },
            ) { Text(if (submitting) "正在提交…" else "提交") }
        },
    ) {
        // 差哪一步先摆出来：藏在灰按钮里没人看得懂。
        if (!setupGate.ready) {
            Text(
                text = setupGate.prompt,
                style = MaterialTheme.typography.labelSmall,
                color = scheme.error,
            )
            Spacer(modifier = Modifier.height(6.dp))
        }
        Text(
            text = "只收 GitHub 上的开源项目。提交后大家投票：满 " +
                "${SuggestedApp.VOTES_NEEDED} 票、且认同率到 " +
                "${(SuggestedApp.SHARE_NEEDED * 100).toInt()}% 才进「精选」；票数掉下去也会自动退出。",
            style = MaterialTheme.typography.labelSmall,
            color = scheme.onSurfaceVariant,
        )

        Spacer(modifier = Modifier.height(10.dp))
        OutlinedTextField(
            value = url,
            onValueChange = { url = it.take(300) },
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
            textStyle = MaterialTheme.typography.bodySmall,
            isError = url.isNotBlank() && normalized == null,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
            label = { Text("GitHub 项目地址") },
            placeholder = { Text("https://github.com/owner/repo") },
        )
        Spacer(modifier = Modifier.height(4.dp))
        Text(
            text = if (url.isNotBlank() && normalized == null) {
                "这不像一个 GitHub 项目地址；只有 owner/repo 也行。"
            } else {
                "粘贴项目主页或 owner/repo；仓库下的子页面会收成项目根。"
            },
            style = MaterialTheme.typography.labelSmall,
            color = if (url.isNotBlank() && normalized == null) scheme.error else scheme.onSurfaceVariant,
        )

        Spacer(modifier = Modifier.height(8.dp))
        OutlinedTextField(
            value = name,
            onValueChange = { name = it.take(60) },
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
            textStyle = MaterialTheme.typography.bodySmall,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
            label = { Text("应用名") },
            placeholder = { Text("别人在列表里看到的名字") },
        )

        Spacer(modifier = Modifier.height(10.dp))
        Text(text = "分类", style = MaterialTheme.typography.labelMedium, color = scheme.onSurface)
        Spacer(modifier = Modifier.height(6.dp))
        ComposerCategories.chunked(3).forEach { rowKeys ->
            Row(
                modifier = Modifier.fillMaxWidth().padding(bottom = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                rowKeys.forEach { key ->
                    val chosen = category == key
                    Text(
                        text = categoryLabel(key),
                        style = MaterialTheme.typography.labelMedium,
                        color = if (chosen) Color.White else scheme.onSurface,
                        modifier = Modifier
                            .clip(RoundedCornerShape(percent = 50))
                            .background(if (chosen) scheme.primary else FlSurfaceLevel.Page.raised.colorOf(scheme))
                            .clickable { category = key }
                            .padding(horizontal = 10.dp, vertical = 6.dp),
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(4.dp))
        OutlinedTextField(
            value = summary,
            onValueChange = { summary = it.take(300) },
            modifier = Modifier.fillMaxWidth(),
            minLines = 2,
            maxLines = 5,
            textStyle = MaterialTheme.typography.bodySmall,
            label = { Text("一句话介绍（可选）") },
            placeholder = { Text("它解决什么问题，为什么值得装") },
        )

        Spacer(modifier = Modifier.height(8.dp))
        OutlinedTextField(
            value = license,
            onValueChange = { license = it.take(40) },
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
            textStyle = MaterialTheme.typography.bodySmall,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
            label = { Text("许可证（可选）") },
            placeholder = { Text("GPL-3.0、MIT…") },
        )

        if (error != null) {
            Spacer(modifier = Modifier.height(8.dp))
            Text(text = error, style = MaterialTheme.typography.labelSmall, color = scheme.error)
        }
    }
}

/**
 * 打包在 APK 里的图标（`files/…png`）：读一次就留在进程里。
 *
 * 「科学上网」那 20 个条目现在走图床直链（见 [rememberTileIcon]），这条路留给"没有图床也要带图"
 * 的条目；同一个图标在网格、列表、详情页里各出现一次，每次都 `Res.readBytes` + 解码是白花。
 * 读失败返回 null，格子退回色块。
 */
private object BundledIcons {
    private val cache = mutableMapOf<String, ImageBitmap?>()

    suspend fun load(path: String): ImageBitmap? {
        if (cache.containsKey(path)) return cache[path]
        val bitmap = runCatching { Res.readBytes(path).decodeToImageBitmap() }.getOrNull()
        cache[path] = bitmap
        return bitmap
    }
}

/**
 * 一个条目的图标：[source] 是图床直链（`http…`）就走 [PostImageCache]（内存缓存 + 20 秒超时，
 * 与正文图同一张表），否则当成打包资源读。为空（条目没有图）或不认识时返回 null，
 * 格子退回 [mark] 画的色块——图床不通的时候列表也不会空一格。
 */
@Composable
private fun rememberTileIcon(source: String?): ImageBitmap? {
    if (source.isNullOrBlank()) return null
    val bitmap by produceState<ImageBitmap?>(initialValue = null, source) {
        value = if (source.startsWith("http", ignoreCase = true)) {
            PostImageCache.load(source)
        } else {
            BundledIcons.load(source)
        }
    }
    return bitmap
}

/**
 * The stand-in icon: a rounded tile filled with the app's accent colour and its mark drawn white on
 * top, so a list with no images still reads as a list of apps rather than a list of links. [ring]
 * draws an outline around it.
 *
 * [icon] 是这个条目自带的图标：图床直链（`https://…/file/unicanta/推荐图标/x.png`）或打包在
 * APK 里的路径（`files/…png`）。有图就画图，没有才退回 [mark] 那个色块——两类条目因此能出现在
 * 同一屏里而不显得像两套设计。
 *
 * [badge] 是"图标右上角那一块"（"闭源"），不是浮在图标上的小胶囊：右上角画一块四分之一圆，
 * 字贴在那个角里，整块被图标的圆角裁掉，和图标是一体的。null 时什么都不画。
 */
@Composable
internal fun AppTile(
    mark: String,
    accent: Color,
    size: Dp,
    corner: Dp,
    ring: Color? = null,
    badge: String? = null,
    icon: String? = null,
) {
    val shape = RoundedCornerShape(corner)
    val bitmap = rememberTileIcon(icon)
    Box(modifier = Modifier.size(size).clip(shape)) {
        if (bitmap != null) {
            Image(
                bitmap = bitmap,
                contentDescription = null,
                modifier = Modifier.matchParentSize(),
                contentScale = ContentScale.Crop,
            )
            if (ring != null) {
                Box(Modifier.matchParentSize().border(1.5.dp, ring, shape))
            }
        } else {
            Box(
                modifier = Modifier
                    .matchParentSize()
                    .background(Brush.linearGradient(listOf(lerp(accent, Color.White, 0.18f), lerp(accent, Color.Black, 0.18f))))
                    .then(if (ring != null) Modifier.border(1.5.dp, ring, shape) else Modifier),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = mark,
                    color = Color.White,
                    fontWeight = FontWeight.Bold,
                    // Two characters need to be smaller to stay inside the tile.
                    fontSize = when {
                        mark.length > 1 -> if (size < RowTileSize) 10.sp else 15.sp
                        size > TileSize -> 23.sp
                        size < RowTileSize -> 14.sp
                        else -> 19.sp
                    },
                    maxLines = 1,
                )
            }
        }
        if (badge != null) {
            Canvas(modifier = Modifier.matchParentSize()) {
                val radius = this.size.minDimension * 0.66f
                drawArc(
                    color = Color.Black.copy(alpha = 0.45f),
                    startAngle = 90f,
                    sweepAngle = 90f,
                    useCenter = true,
                    topLeft = Offset(this.size.width - radius, 0f),
                    size = Size(radius, radius),
                )
            }
            Text(
                text = badge,
                color = Color.White,
                fontSize = if (size < RowTileSize) 6.sp else 7.sp,
                lineHeight = 8.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                modifier = Modifier.align(Alignment.TopEnd).padding(top = 2.dp, end = 3.dp),
            )
        }
    }
}

/** Shown when the catalog is empty, or could not be read. */
@Composable
private fun EmptyNote() {
    Text(
        text = stringResource(Res.string.recommend_empty),
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.fillMaxWidth().padding(24.dp),
    )
}

/** Closes the page: where the list comes from, and how many entries it holds. */
@Composable
private fun FooterNote(count: Int, inset: Dp = 6.dp) {
    if (count == 0) return
    Text(
        text = stringResource(Res.string.recommend_footer),
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.fillMaxWidth().padding(start = inset, end = inset, top = 14.dp, bottom = 8.dp),
    )
}

/** The accent named by the entry, or one picked from its id so every card still differs. */
internal fun accentOf(accent: String, id: String): Color {
    val hex = accent.removePrefix("#").trim()
    val parsed = hex.toLongOrNull(16)?.let { value ->
        when (hex.length) {
            6 -> Color(0xFF000000L or value)
            8 -> Color(value)
            else -> null
        }
    }
    return parsed ?: FallbackAccents[(id.hashCode() and Int.MAX_VALUE) % FallbackAccents.size]
}

/** Localised heading of a category key. */
@Composable
internal fun categoryLabel(key: String): String = when (key) {
    "system" -> stringResource(Res.string.recommend_cat_system)
    "store" -> stringResource(Res.string.recommend_cat_store)
    "privacy" -> stringResource(Res.string.recommend_cat_privacy)
    "files" -> stringResource(Res.string.recommend_cat_files)
    "media" -> stringResource(Res.string.recommend_cat_media)
    "tools" -> stringResource(Res.string.recommend_cat_tools)
    "vpn" -> stringResource(Res.string.recommend_cat_vpn)
    else -> key
}

/**
 * The catalog's search box: the same capsule the posts page uses (same colour, same 40dp height,
 * same 14sp text). 位置与收缩**不在这个函数里**：它是一个浮层，由 `RecommendationsScreen` 的
 * `topBar` 按 [progress] 算出坐标与宽度（与帖子页那一颗同一个做法），这里只画胶囊本身。
 *
 * 它搜的除了文字还有被替换的系统包名：从精简名单里粘一个包名过来问"这个能换成什么"是常态，
 * 那时答案是应用名，而不是他手里的那个包名。
 *
 * [requestFocus] 是"从顶栏那颗图标展开并聚焦"那一下，用完回调 [onFocusRequested] 清掉。
 */
@Composable
private fun CatalogSearchField(
    query: String,
    onQueryChange: (String) -> Unit,
    focusRequester: FocusRequester,
    requestFocus: Boolean,
    onFocusRequested: () -> Unit,
    onFocusChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    BasicTextField(
        value = query,
        onValueChange = onQueryChange,
        singleLine = true,
        textStyle = TextStyle(color = scheme.onSurface, fontSize = 14.sp),
        cursorBrush = SolidColor(scheme.primary),
        modifier = modifier
            .focusRequester(focusRequester)
            .onFocusChanged { onFocusChange(it.isFocused) }
            .clip(RoundedCornerShape(20.dp))
            // 与帖子页同一档颜色：比页面亮一点、半透明，不是整块实心的灰。
            .background(scheme.surfaceContainerHighest.copy(alpha = 0.5f)),
        decorationBox = { inner ->
            Row(
                modifier = Modifier.fillMaxSize(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Spacer(modifier = Modifier.width(14.dp))
                Icon(
                    imageVector = Icons.Default.Search,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                    tint = scheme.primary,
                )
                Spacer(modifier = Modifier.width(8.dp))
                Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                    if (query.isEmpty()) {
                        Text(
                            text = "搜应用、作者，或系统包名",
                            fontSize = 14.sp,
                            color = scheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    inner()
                }
                if (query.isNotEmpty()) {
                    Box(
                        modifier = Modifier
                            .size(40.dp)
                            .clip(CircleShape)
                            .clickable(
                                role = Role.Button,
                                onClickLabel = "清空搜索",
                                onClick = { onQueryChange("") },
                            ),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                            tint = scheme.onSurfaceVariant,
                        )
                    }
                } else {
                    Spacer(modifier = Modifier.width(12.dp))
                }
            }
        },
    )
    LaunchedEffect(requestFocus) {
        if (requestFocus) {
            focusRequester.requestFocus()
            onFocusRequested()
        }
    }
}

/** Nothing matched: say what was searched, so a typo is visible rather than mysterious. */
@Composable
private fun NoHits(query: String, inset: Dp = 6.dp) {
    Text(
        text = "没有匹配「$query」的应用。",
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.fillMaxWidth().padding(start = inset, end = inset, top = 14.dp),
    )
}
