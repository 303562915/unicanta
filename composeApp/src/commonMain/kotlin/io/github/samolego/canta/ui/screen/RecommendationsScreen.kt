package io.github.samolego.canta.ui.screen

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.HowToVote
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.ThumbDown
import androidx.compose.material.icons.filled.ThumbUp
import androidx.compose.material.icons.filled.ViewList
import androidx.compose.material.icons.Icons
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.samolego.canta.core.CantaPlatform
import io.github.samolego.canta.data.cache.ScreenCache
import io.github.samolego.canta.data.cache.stableMerge
import io.github.samolego.canta.data.community.PlanRepository
import io.github.samolego.canta.data.app.AppInfo
import io.github.samolego.canta.data.community.SharedPlan
import io.github.samolego.canta.data.community.SharedPlanStore
import io.github.samolego.canta.data.recommend.appliedQueueFingerprint
import io.github.samolego.canta.data.recommend.githubOwnerOf
import io.github.samolego.canta.data.recommend.githubRepoOf
import io.github.samolego.canta.data.recommend.githubProjectUrl
import io.github.samolego.canta.data.recommend.recommendProjectKey
import io.github.samolego.canta.data.recommend.Recommendations
import io.github.samolego.canta.data.recommend.RecommendAppMetadata
import io.github.samolego.canta.data.recommend.RecommendedApp
import io.github.samolego.canta.data.recommend.SuggestedApp
import io.github.samolego.canta.generated.resources.recommend_cat_ai
import io.github.samolego.canta.generated.resources.recommend_cat_audio
import io.github.samolego.canta.generated.resources.recommend_cat_browser
import io.github.samolego.canta.generated.resources.recommend_cat_connect
import io.github.samolego.canta.generated.resources.recommend_cat_dev
import io.github.samolego.canta.generated.resources.recommend_cat_files
import io.github.samolego.canta.generated.resources.recommend_cat_input
import io.github.samolego.canta.generated.resources.recommend_cat_office
import io.github.samolego.canta.generated.resources.recommend_cat_privacy
import io.github.samolego.canta.generated.resources.recommend_cat_privilege
import io.github.samolego.canta.generated.resources.recommend_cat_reading
import io.github.samolego.canta.generated.resources.recommend_cat_root
import io.github.samolego.canta.generated.resources.recommend_cat_store
import io.github.samolego.canta.generated.resources.recommend_cat_system
import io.github.samolego.canta.generated.resources.recommend_cat_tools
import io.github.samolego.canta.generated.resources.recommend_cat_media
import io.github.samolego.canta.generated.resources.recommend_cat_video
import io.github.samolego.canta.generated.resources.recommend_cat_vpn
import io.github.samolego.canta.generated.resources.recommend_details
import io.github.samolego.canta.generated.resources.recommend_empty
import io.github.samolego.canta.generated.resources.rec_catalog_load_failed
import io.github.samolego.canta.generated.resources.app_community_retry
import io.github.samolego.canta.generated.resources.recommend_featured
import io.github.samolego.canta.generated.resources.recommend_tab_list
import io.github.samolego.canta.generated.resources.recommend_tab_share
import io.github.samolego.canta.generated.resources.share_action
import io.github.samolego.canta.generated.resources.share_tab_all_sets
import io.github.samolego.canta.generated.resources.share_tab_my_sets
import io.github.samolego.canta.generated.resources.recommend_tab_vote
import io.github.samolego.canta.generated.resources.recommend_title
import io.github.samolego.canta.generated.resources.recommend_apk_version_prerelease
import io.github.samolego.canta.generated.resources.recommend_apk_download_short
import io.github.samolego.canta.generated.resources.Res
import io.github.samolego.canta.generated.resources.cancel
import io.github.samolego.canta.generated.resources.rec_agree
import io.github.samolego.canta.generated.resources.rec_all
import io.github.samolego.canta.generated.resources.rec_all_listed
import io.github.samolego.canta.generated.resources.rec_category
import io.github.samolego.canta.generated.resources.rec_check_network
import io.github.samolego.canta.generated.resources.rec_clear_search
import io.github.samolego.canta.generated.resources.rec_close_search
import io.github.samolego.canta.generated.resources.rec_collapse
import io.github.samolego.canta.generated.resources.rec_disagree
import io.github.samolego.canta.generated.resources.rec_downvote
import io.github.samolego.canta.generated.resources.rec_enough_share
import io.github.samolego.canta.generated.resources.rec_err_load
import io.github.samolego.canta.generated.resources.rec_expand
import io.github.samolego.canta.generated.resources.rec_intro_hint
import io.github.samolego.canta.generated.resources.rec_intro_label
import io.github.samolego.canta.generated.resources.rec_license_label
import io.github.samolego.canta.generated.resources.rec_listed
import io.github.samolego.canta.generated.resources.rec_listed_share
import io.github.samolego.canta.generated.resources.rec_load_error
import io.github.samolego.canta.generated.resources.rec_missing_votes
import io.github.samolego.canta.generated.resources.rec_name_hint
import io.github.samolego.canta.generated.resources.rec_name_label
import io.github.samolego.canta.generated.resources.rec_repo_hint
import io.github.samolego.canta.generated.resources.rec_repo_invalid
import io.github.samolego.canta.generated.resources.rec_repo_label
import io.github.samolego.canta.generated.resources.rec_rule
import io.github.samolego.canta.generated.resources.rec_search_apps
import io.github.samolego.canta.generated.resources.rec_search_empty
import io.github.samolego.canta.generated.resources.rec_search_hint
import io.github.samolego.canta.generated.resources.rec_section_community
import io.github.samolego.canta.generated.resources.rec_settled_wait
import io.github.samolego.canta.generated.resources.rec_share_part
import io.github.samolego.canta.generated.resources.rec_submit
import io.github.samolego.canta.generated.resources.rec_submit_failed
import io.github.samolego.canta.generated.resources.rec_submit_duplicate
import io.github.samolego.canta.generated.resources.rec_submit_offline
import io.github.samolego.canta.generated.resources.rec_submitted
import io.github.samolego.canta.generated.resources.rec_submitting
import io.github.samolego.canta.generated.resources.rec_suggest
import io.github.samolego.canta.generated.resources.rec_suggest_rule
import io.github.samolego.canta.generated.resources.rec_suggest_sub
import io.github.samolego.canta.generated.resources.rec_upvote
import io.github.samolego.canta.generated.resources.rec_vote_ended
import io.github.samolego.canta.generated.resources.rec_vote_failed
import io.github.samolego.canta.generated.resources.rec_vote_offline
import io.github.samolego.canta.generated.resources.share_empty
import io.github.samolego.canta.ui.component.BottomBarItem
import io.github.samolego.canta.ui.component.CollapsingBottomBar
import io.github.samolego.canta.ui.component.FloatingPillBar
import io.github.samolego.canta.ui.component.dockBackdrop
import io.github.samolego.canta.ui.component.rememberDockBackdrop
import io.github.samolego.canta.ui.component.PostImageCache
import io.github.samolego.canta.ui.component.dockScroll
import io.github.samolego.canta.ui.component.rememberDockVisibility
import io.github.samolego.canta.ui.component.rememberOpenedFresh
import io.github.samolego.canta.ui.component.rememberRememberedListState
import io.github.samolego.canta.ui.component.ScreenTopBar
import io.github.samolego.canta.ui.component.ScrollToTopEffect
import io.github.samolego.canta.ui.fl.colorOf
import io.github.samolego.canta.ui.fl.FlGlyphIcon
import io.github.samolego.canta.ui.fl.FlGlyphs
import io.github.samolego.canta.ui.fl.FlSurfaceLevel
import io.github.samolego.canta.util.IdentitySetup
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import org.jetbrains.compose.resources.decodeToImageBitmap
import org.jetbrains.compose.resources.stringResource



/** Room kept under the last row for the floating bar, which draws over the content. */
private val BarRoom = 96.dp

/** The tile that stands in for an app icon: the catalog carries no images. */
private val TileSize = 46.dp

/** The tile of a featured app in the horizontal recommendation rail. */
private val FeaturedTileSize = 42.dp

/** The tile of one list card: a little smaller than the grid cell, since the row is tighter now. */
private val CardTileSize = 44.dp

/** The tile of a proposed app's row, which has to stay one line tall. */
private val RowTileSize = 30.dp

/** Same fixed two-slot vote rail as the airport rank rows. */
private val RecommendVoteSlotWidth = 72.dp
private val RecommendVoteGap = 4.dp
private val RecommendVoteGroupWidth = 148.dp

/** The first half of the page: everything the catalog lists, pinned entries and categories alike. */
private const val TAB_LIST = 0

/** The second half: the community's queue — the form that files one, and the votes it collects. */
private const val TAB_VOTE = 1

/** 第三格：分享集——别人整套留着用的是什么。 */
private const val TAB_SHARE = 2

/** 第四格：我的分享集。 */
private const val TAB_MINE = 3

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
     * 推荐目录（[Recommendations]）**不进来**：它有自己独立的磁盘缓存和远端 D1 拉取逻辑，
     * 和这一份社区队列缓存分开，互不覆盖。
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
 * The first half keeps featured recommendations in a horizontal rail and the remaining apps in a
 * vertical card list. The category chips at the top filter both; descriptions stay on the detail
 * page rather than taking space in the catalog. Which of an entry's replacement packages this phone
 * still has is settled on that page rather than here — see [RecommendDetailScreen].
 *
 * The second half is the community's queue: anybody may put an app up, provided it is open source
 * and lives on GitHub, and the votes decide whether it joins the list — at least ten upvotes, with
 * eighty per cent of all votes agreeing. Those rows are one line tall with the two counts in them, because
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
 * @param onOpenApp opens the app detail page of a package, which is where the removal controls are;
 *   nothing is uninstalled from this page itself.
 * @param onOpenDetail 条目被点开：参数是「来源 + id」（`app` / `suggestion`，见
 *   [Screen.RecommendDetail]）。两格共用这一个回调：页面里"打开详情"这件事对目录条目、
 *   社区条目是同一个动作，差的是来源那一段，而来源本来就是路由的一个参数。
 * @param onVoteQueueSeen the queue as it stood when the vote tab was opened, so the caller can
 *   store it and put out the red dot that said somebody had voted.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RecommendationsScreen(
    platform: CantaPlatform,
    repository: PlanRepository? = null,
    /**
     * 返回箭头：这一页现在是被人从设置页打开的第二页，不再占底栏，所以要能退回去。
     * null（默认）时不画箭头，留给将来把它挂回某个一级页面的情形。
     */
    onNavigateBack: (() -> Unit)? = null,
    /** 兑换中心（码池）：机场那一块里的「发布一批码 / 兑换 / 我的码」。 */
    author: String = "",
    authorId: String = "",
    /** Legacy preference value retained for callers; the catalog now uses its mixed fixed layout. */
    asGrid: Boolean = true,
    /** Legacy callback retained for callers; layout is fixed to featured rail + vertical list. */
    onToggleLayout: () -> Unit = {},
    onOpenApp: (String) -> Unit = {},
    /** 条目被点开：`source` 是 `app` / `suggestion`，`key` 是那一条的 id。 */
    onOpenDetail: (String, String) -> Unit = { _, _ -> },
    /** 普通列表行的下载按钮：调用方进入详情并自动开始稳定版下载。 */
    onDownloadApp: (String, String) -> Unit = onOpenDetail,
    /** 自上次看过投票页以来，新进精选的条目数，红点显示在顶栏投票按钮上。 */
    newApplied: Int = 0,
    onVoteQueueSeen: (String) -> Unit = {},
    /** 名字与头像设过了没有：没设过提交键灰掉（见 [IdentitySetup]）。 */
    setupGate: IdentitySetup = IdentitySetup.UNSET,
    /**
     * 第三格「应用集」的数据层。null 时仍画空态（老后端 / 桌面测试）。
     */
    shareStore: SharedPlanStore? = null,
    pickShareImage: suspend () -> ByteArray? = { null },
    uploadShareCover: suspend (String, ByteArray) -> String? = { _, _ -> null },
    /** 分享时写进去的机型与 ROM：读的人好判断能不能照抄。 */
    shareModel: String = "",
    shareRom: String = "",
    /** 本机已装应用：分享表单从这里勾清单。 */
    loadApps: suspend () -> List<AppInfo> = { emptyList() },
    /** 与刚才那批 AppInfo 对应的图标流；装机清单卡片要画真实应用图标。 */
    loadIcons: suspend () -> Map<String, androidx.compose.ui.graphics.ImageBitmap> = { emptyMap() },
    /** 点开一份应用集：整页看清单与投票（见 [Screen.SharedPlan]）。 */
    onOpenSharedPlan: (Long) -> Unit = {},
    /** 当前详情页是否属于当前身份；仅作者可编辑或删除。 */
    canManageSharedPlan: (Long) -> Boolean = { false },
    /** 打开自己的应用集管理表单。 */
    onManageSharedPlan: (Long) -> Unit = {},
    /** 删除自己的一份应用集。 */
    onDeleteSharedPlan: suspend (Long) -> Boolean = { false },
    /** 新建一份推荐分享集。 */
    onCreateSharedPlan: () -> Unit = {},
    onSharePlan: (SharedPlan) -> Unit = {},
) {
    val scope = rememberCoroutineScope()
    // 下面这些提示在协程 / 回调里赋值，那里读不了 stringResource，先在这里取好。
    val txtErrLoad = stringResource(Res.string.rec_err_load)
    val txtSubmitOffline = stringResource(Res.string.rec_submit_offline)
    val txtSubmitted = stringResource(Res.string.rec_submitted)
    val txtSubmitFailed = stringResource(Res.string.rec_submit_failed)
    val txtSubmitDuplicate = stringResource(Res.string.rec_submit_duplicate)
    val txtVoteOffline = stringResource(Res.string.rec_vote_offline)
    val txtVoteFailed = stringResource(Res.string.rec_vote_failed)
    val txtCheckNetwork = stringResource(Res.string.rec_check_network)

    // 上一次进来画出来的那一份：先画它，网络回来再顶掉（见 [RecommendationsSnapshot]）。
    // 身份是这一格的一部分：队列里的「我投过没有」按身份算。
    val cacheOwner = authorId.ifEmpty { author }
    val cacheKey = recommendationsCacheKey(cacheOwner)
    val cached = remember(cacheKey) { ScreenCache.get<RecommendationsSnapshot>(cacheKey) }
    // 打包目录是本地资源，不经过缓存：读一次就有，冷启动也不会慢。
    // 首帧先取**进程里已经解好的那份**（启动时预热，见 `Recommendations.warmUp`）：以前初值是 null，
    // 每次都先空一屏，用户第一下滑的就是一条空列表——只有 overscroll 的"一点点"。
    var catalog by remember(cacheKey) { mutableStateOf(Recommendations.peek()) }
    var catalogLoading by remember(cacheKey) { mutableStateOf(catalog == null) }
    var catalogReloads by remember(cacheKey) { mutableIntStateOf(0) }
    // null 表示收起，空串表示展开但未输入。恢复页面时输入框和筛选条件一起恢复。
    var searchText by rememberSaveable { mutableStateOf<String?>(null) }
    val searchExpanded = searchText != null
    val query = searchText.orEmpty()
    /**
     * 选中的分类。默认是「全部」（空串）：一进来就看整个目录，想只看一类再点那颗 chip。
     * 「全部」在横条**第一个**，与下面按分类分的组标题对得上。
     */
    var categoryPick by rememberSaveable { mutableStateOf("") }
    /** Which bottom-bar page is showing; the catalog opens first. */
    val tabs = rememberPagerState(initialPage = TAB_LIST, pageCount = { 4 })
    val selectedTab = tabs.currentPage

    // 搜索框放在分段控件（TAB）下面，**默认收起**；点顶栏那颗搜索图标才展开并聚焦，再点一下
    // （输入框空着时那颗 X）收起。往上滑（内容往下滚）且没在输入时也自动收起。
    val searchFocus = remember { FocusRequester() }
    var requestSearchFocus by remember { mutableStateOf(false) }
    // 「曾经聚焦过」标记：展开那一帧 onFocusChanged 会先报一次 false，不能当成用户点走了。
    // 收起时清掉，避免下次展开被残留状态误收起。
    var searchFocusHeld by remember { mutableStateOf(false) }
    LaunchedEffect(searchExpanded) {
        if (!searchExpanded) searchFocusHeld = false
    }
    val headerScroll = remember(selectedTab) {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                if (selectedTab != TAB_LIST) return Offset.Zero
                if (searchText?.isBlank() != true) return Offset.Zero
                // 手指上滑（available.y < 0）：收起搜索框，把那一行让回给内容。
                if (available.y < 0f) searchText = null
                return Offset.Zero
            }
        }
    }

    // 四个页面共用 PagerState 作为唯一选中状态。底栏点击直接驱动 pager；左右滑动时
    // 底栏选中态跟随 currentPage，避免 tab state 与 pager state 分别更新而出现错页。
    LaunchedEffect(tabs) {
        snapshotFlow { tabs.currentPage to tabs.isScrollInProgress }.collect { (page, scrolling) ->
            if (!scrolling && page == TAB_LIST && searchText?.isBlank() == true) {
                searchText = null
            }
        }
    }
    // One scroll position per half, kept here rather than inside the tab: rebuilt on every switch,
    // a list would come back to its top and lose the row the reader was on.
    //
    // 列表位置落盘（见 [rememberRememberedListState]）：从详情页返回也停在原来那一行。
    //
    // 但**这一屏是新打开的时候不读回来**：进来先看到第一个分类的第一条，而不是上一次停在哪就落在哪
    // （哪怕是几天前、甚至搜索过滤时留下的行号）。辨别见 [rememberOpenedFresh]。
    val freshOpen = rememberOpenedFresh("recommend")
    val listColumnState = rememberRememberedListState("recommend:list", restore = !freshOpen)
    val voteQueueState = rememberRememberedListState("recommend:votes", restore = !freshOpen)
    // 底栏双击当前那一格时整页回顶部：这一页已经不在底栏里，但这个信号对所有页面都一样，
    // 从别的地方发出来（比如首页双击）时也照样生效。
    ScrollToTopEffect(listColumnState)
    ScrollToTopEffect(voteQueueState)

    // The open half: the queue of proposed apps, how the votes stand, and the form that files one.
    // 队列先从缓存摆上：有上一份时这一半立刻有内容，不再等那一趟网络。
    var suggested by remember(cacheKey) { mutableStateOf(cached?.suggested.orEmpty()) }
    var suggestReloads by remember { mutableIntStateOf(0) }
    var voteRefreshing by remember { mutableStateOf(false) }
    var suggestError by remember { mutableStateOf<String?>(null) }
    var votingId by remember { mutableStateOf(0L) }
    /** 请求未返回前只覆盖屏幕，不写进 ScreenCache；返回后由服务端结果替换。 */
    var pendingVotes by remember(cacheKey) { mutableStateOf<Map<Long, SuggestedApp>>(emptyMap()) }
    var composerOpen by remember { mutableStateOf(false) }
    var submitting by remember { mutableStateOf(false) }
    var submitError by remember { mutableStateOf<String?>(null) }

    // 首帧先用内存 / 磁盘缓存，随后统一走远端 D1 优先的 load。
    LaunchedEffect(cacheKey, catalogReloads) {
        catalogLoading = catalog == null
        try {
            when (val result = Recommendations.loadResult(force = catalogReloads > 0)) {
                is Recommendations.LoadResult.Available -> catalog = result.catalog
                Recommendations.LoadResult.Unavailable -> Unit
            }
        } finally {
            catalogLoading = false
        }
    }

    LaunchedEffect(repository, cacheOwner, suggestReloads) {
        try {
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
                suggestError = repo.lastError ?: txtErrLoad
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
            suggestError = txtErrLoad
        } finally {
            // 无论成功、失败还是刷新途中被取消，都收起下拉刷新指示器。
            voteRefreshing = false
        }
    }

    val loaded = catalog
    // 未确认的投票只覆盖屏幕；`suggested` 和磁盘缓存始终保留服务端已确认的那一份。
    val displayedSuggested = remember(suggested, pendingVotes) {
        suggested.map { pendingVotes[it.id] ?: it }
    }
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
    LaunchedEffect(selectedTab, suggested, cacheOwner) {
        if (selectedTab == TAB_VOTE) onVoteQueueSeen(appliedQueueFingerprint(suggested, cacheOwner))
    }
    // 目录条目与已上榜的社区条目合并后按分类筛选；只有目录里标了 featured 的才进上方横滑推荐栏，
    // 社区上榜条目（GKD 等）留在各自分类列表里，避免几十条全挤进横排后等于看不见。
    val mergedApps = remember(loaded, displayedSuggested) {
        val shipped = loaded?.apps.orEmpty()
        val pinned = displayedSuggested.filter { it.applied }.map { it.asPinned() }
        // 同一条东西两边都有时只留一条（目录那条）：比较用 [recommendProjectKey]，
        // 大小写、`www.`、末尾斜杠、`.git` 的写法差异不算两条。
        (shipped + pinned).distinctBy { recommendProjectKey(it.url) }
    }
    val byCategory = remember(mergedApps) { mergedApps.groupBy { it.category } }
    val allGroups = remember(byCategory) {
        Recommendations.CATEGORIES.mapNotNull { key -> byCategory[key]?.let { key to it } }
    }
    // 选中某个分类就只留那一组；分类横条（[CategoryRail]）改的就是这一个键。
    val categoryCounts = remember(allGroups) { allGroups.associate { (key, apps) -> key to apps.size } }
    // 刷新后旧分类可能已下架，列表和分类栏都回退到「全部」。
    val activeCategory = categoryPick.takeIf { it in categoryCounts }.orEmpty()
    val groups = remember(allGroups, activeCategory) {
        if (activeCategory.isEmpty()) allGroups else allGroups.filter { it.first == activeCategory }
    }
    // 顶部分类筛选决定下面两种排列里实际展示的条目；分类标题和数量不再重复插入列表。
    val visibleApps = remember(groups) { groups.flatMap { it.second } }
    val featuredApps = remember(visibleApps) { visibleApps.filter { it.featured } }
    val regularApps = remember(visibleApps) { visibleApps.filterNot { it.featured } }
    // 搜索覆盖目录与已上榜社区条目；分类名按界面当前语言也能搜。
    val categoryLabels = Recommendations.CATEGORIES.associateWith { categoryLabel(it) }
    val found = remember(mergedApps, query, categoryLabels) {
        val needle = query.trim()
        if (needle.isEmpty()) emptyList() else mergedApps.filter { app ->
            app.matches(needle, categoryLabels[app.category].orEmpty())
        }
    }
    val searching = query.isNotBlank()
    val metadataRows = if (searching) found.filterNot { it.featured } else regularApps
    val metadataWindowStart = ((listColumnState.firstVisibleItemIndex - 2).coerceAtLeast(0) / 24) * 24
    val metadataTargets = remember(searching, metadataRows, metadataWindowStart) {
        metadataRows.drop(metadataWindowStart).take(30).map { it.url }.distinct()
    }
    val metadataWindowKey = remember(metadataTargets) { metadataTargets.joinToString("|") }
    var appMetadata by remember { mutableStateOf<Map<String, RecommendAppMetadata>>(emptyMap()) }
    var retriedMetadataWindows by remember { mutableStateOf(setOf<String>()) }
    LaunchedEffect(metadataTargets, repository, metadataWindowKey) {
        val repo = repository ?: return@LaunchedEffect
        if (metadataTargets.isEmpty()) return@LaunchedEffect
        repo.recommendAppMetadata(metadataTargets)?.let { fresh ->
            appMetadata = appMetadata + fresh
        }
        if (metadataWindowKey !in retriedMetadataWindows) {
            kotlinx.coroutines.delay(8_000L)
            retriedMetadataWindows = retriedMetadataWindows + metadataWindowKey
            repo.recommendAppMetadata(metadataTargets)?.let { fresh ->
                appMetadata = appMetadata + fresh
            }
        }
    }
    val displayFeatured = remember(featuredApps, appMetadata) {
        featuredApps.map { app -> app.withRecommendMetadata(appMetadata[recommendProjectKey(app.url)]) }
    }
    val displayRegular = remember(regularApps, found, searching, appMetadata) {
        (if (searching) found.filterNot { it.featured } else regularApps)
            .map { app -> app.withRecommendMetadata(appMetadata[recommendProjectKey(app.url)]) }
    }
    val canVote = authorId.isNotEmpty() || author.isNotEmpty()

    val submit: (String, String, String, String, String) -> Unit = submit@{ name, url, summary, category, license ->
        val repo = repository
        if (repo == null) {
            submitError = txtSubmitOffline
            return@submit
        }
        scope.launch {
            submitting = true
            submitError = null
            // 同一个项目只收一条：目录里已经有了（FlClash 就是这样，目录一条、社区又提了一条），
            // 或者社区里已经有人提过，就别再插一行。后端也挡一道
            // （见 `recommend_suggestion_add`），这里先挡是为了不白跑一趟网络，并当场说清是哪一条。
            val key = recommendProjectKey(url)
            // 目录那条是 RecommendedApp、队列那条是 SuggestedApp：先把名字取成 String?，
            // 否则 elvis 会把两边推成公共父类 Any，`listed.name` 就解析不了。
            val listedName = loaded?.apps
                ?.firstOrNull { recommendProjectKey(it.url) == key }?.name
                ?: suggested.firstOrNull { recommendProjectKey(it.url) == key }?.name
            if (listedName != null) {
                submitting = false
                submitError = txtSubmitDuplicate.replace("%1\$s", listedName)
                return@launch
            }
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
                platform.showMessage(txtSubmitted)
            } else {
                submitError = repo.lastError ?: txtSubmitFailed
            }
        }
    }

    val vote: (SuggestedApp, Boolean) -> Unit = { app, agree ->
        if (votingId == 0L) {
            val repo = repository
            if (repo == null) {
                platform.showMessage(txtVoteOffline)
            } else {
                // 先把这一票画到屏幕上：点赞 / 点踩要立刻变色；网络回来前不写缓存，失败就撤掉。
                val optimistic = app.optimisticVote(agree)
                pendingVotes = pendingVotes + (app.id to optimistic)
                // Lifted out of the coroutine on purpose: two taps that arrive in the same frame
                // both pass the check above, and the second one would then overwrite the marker
                // the first is still using.
                votingId = app.id
                scope.launch {
                    try {
                        val fresh = repo.voteSuggestedApp(app.id, authorId.ifEmpty { author }, agree)
                        if (fresh == null) {
                            platform.showMessage(txtVoteFailed.replace("%1\$s", repo.lastError ?: txtCheckNetwork))
                        } else {
                            suggested = suggested.map { current ->
                                if (current.id == app.id) {
                                    current.copy(
                                        agrees = fresh.agrees,
                                        disagrees = fresh.disagrees,
                                        applied = fresh.applied,
                                        mine = agree,
                                        mineKnown = true,
                                    )
                                } else {
                                    current
                                }
                            }
                        }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Throwable) {
                        platform.showMessage(txtVoteFailed.replace("%1\$s", repo.lastError ?: txtCheckNetwork))
                    } finally {
                        votingId = 0L
                        pendingVotes = pendingVotes - app.id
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
    val shareTabLabel = stringResource(Res.string.recommend_tab_share)
    val myShareTabLabel = stringResource(Res.string.share_tab_my_sets)

    val (dock, dockScroll) = rememberDockVisibility()
    LaunchedEffect(selectedTab) { dock.show() }

    Scaffold(
        topBar = {
            Column {
                // 从设置页进来，是第二页：顶栏带返回箭头。版式那颗按钮属于列表那一格，
                // 投票队列是一列行、没有可重排的东西。
                ScreenTopBar(
                    onNavigateBack = onNavigateBack,
                    title = stringResource(Res.string.recommend_title),
                    actions = {
                        if (selectedTab == TAB_LIST) {
                            IconButton(
                                onClick = {
                                    // 再点一下就是收起：这颗搜索图标是"显示 / 收起"同一个开关。
                                    if (searchExpanded) {
                                        searchText = null
                                    } else {
                                        searchText = ""
                                        requestSearchFocus = true
                                    }
                                },
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Search,
                                    contentDescription = stringResource(Res.string.rec_search_apps),
                                )
                            }
                        }
                        if (selectedTab == TAB_VOTE) {
                            IconButton(onClick = openSuggest) {
                                Icon(
                                    imageVector = Icons.Default.Add,
                                    contentDescription = stringResource(Res.string.rec_suggest),
                                )
                            }
                        } else if (selectedTab == TAB_SHARE || selectedTab == TAB_MINE) {
                            IconButton(onClick = onCreateSharedPlan) {
                                Icon(
                                    imageVector = Icons.Default.Add,
                                    contentDescription = stringResource(Res.string.share_action),
                                )
                            }
                        }
                    },
                )
                // 投票入口移到顶栏最右侧；投票页同一位置快速返回目录，外层返回仍交给路由。
                // 搜索框：点顶栏那颗搜索图标才展开；再点 X 或上滑收起。
                if (selectedTab == TAB_LIST && searchExpanded) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 4.dp),
                    ) {
                        CatalogSearchField(
                            query = query,
                            onQueryChange = { searchText = it },
                            focusRequester = searchFocus,
                            requestFocus = requestSearchFocus,
                            onFocusRequested = { requestSearchFocus = false },
                            onFocusChange = { focused ->
                                // 只在「曾经聚焦、现在失焦、且没输入」时收起；初次展开报的 false 不算。
                                if (focused) {
                                    searchFocusHeld = true
                                } else if (searchFocusHeld && query.isBlank()) {
                                    searchText = null
                                }
                            },
                            onDismiss = { searchText = null },
                            modifier = Modifier.fillMaxWidth().height(40.dp),
                        )
                    }
                }
            }
        },
    ) { padding ->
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
        val downloadApp: (RecommendedApp) -> Unit = { app ->
            val communityId = app.id.removePrefix(COMMUNITY_ID_PREFIX)
            if (communityId != app.id) {
                onDownloadApp(RECOMMEND_SOURCE_SUGGESTION, communityId)
            } else {
                onDownloadApp(RECOMMEND_SOURCE_APP, app.id)
            }
        }

        // 每一格各占一页：内容自己纵向滚，横向这一档留给翻页。`padding` 由各分支自己带，
        // 所以这里不再叠一层，否则翻页时左右两页的留白会对不齐。
        Box(
            modifier = Modifier.fillMaxSize().dockScroll(dockScroll),
        ) {
            val dockBackdrop = rememberDockBackdrop()
            HorizontalPager(
                state = tabs,
                modifier = Modifier.fillMaxSize().nestedScroll(headerScroll).dockBackdrop(dockBackdrop),
            ) { shown ->
            if (shown == TAB_VOTE) {
                // 已上榜的从投票队列里移走：票已经够了、决定已经下了，再在这里列一次只是在请人
                // 对一件定下来的事重投一次。上榜的那条在上面的推荐列表里（featured 组）出现。
                // 目录里已经收了的项目同样不进来：那一条已经"在列表里了"，再投一次就是重复收录
                // （FlClash 就是目录一条、社区又提一条）。同一项目在队列里也只留最早的那一条。
                // 队列按认同数从多到少；平票沿用后端顺序，避免每次刷新跳动。
                val queue = remember(displayedSuggested, loaded) {
                    val listed = loaded?.apps.orEmpty().map { recommendProjectKey(it.url) }.toSet()
                    displayedSuggested.filter { !it.applied }
                        .filter { recommendProjectKey(it.url) !in listed }
                        .distinctBy { recommendProjectKey(it.url) }
                        .sortedByDescending { it.agrees }
                }
                // 云端即时结算后队列会从几十条骤减到几条；旧滚动位置若还停在已经不存在的行，
                // LazyColumn 会整屏空白。队列长度变化时把越界位置拉回第一条。
                LaunchedEffect(queue.size) {
                    val lastIndex = if (queue.isEmpty()) 0 else queue.size + 1
                    if (voteQueueState.firstVisibleItemIndex > lastIndex) {
                        voteQueueState.scrollToItem(0)
                    }
                }
                // The queue on its own page: what others filed, one line each, and the form that adds
                // one. Nothing of the catalog here — this half is a list to work through.
                PullToRefreshBox(
                    isRefreshing = voteRefreshing,
                    onRefresh = {
                        if (!voteRefreshing) {
                            voteRefreshing = true
                            suggestReloads++
                        }
                    },
                    modifier = Modifier.fillMaxSize().padding(padding),
                ) {
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        state = voteQueueState,
                        contentPadding = PaddingValues(bottom = BarRoom),
                    ) {
                        if (queue.isNotEmpty()) {
                            item(key = "community-head") {
                                SectionHeader(label = stringResource(Res.string.rec_section_community), count = queue.size, inset = 16.dp)
                            }
                            items(queue, key = { "suggest-${it.id}" }) { entry ->
                                SuggestedRow(
                                    app = entry,
                                    voting = votingId == entry.id,
                                    canVote = canVote,
                                    inset = 16.dp,
                                    onVote = { agree -> vote(entry, agree) },
                                    onOpen = { openSuggestion(entry) },
                                )
                            }
                        } else if (displayedSuggested.isNotEmpty()) {
                            // 拉到了内容、但每一条都已经上榜：这不是"没人推荐"，说清楚去哪儿看。
                            item(key = "all-applied") {
                                CommunityHint(text = stringResource(Res.string.rec_all_listed), inset = 16.dp)
                            }
                        } else if (suggestError != null) {
                            // 委托属性不参与智能转换：先落到局部。
                            val suggestErrorText = suggestError.orEmpty()
                            item(key = "suggest-error") {
                                CommunityHint(text = stringResource(Res.string.rec_load_error, suggestErrorText), inset = 16.dp)
                            }
                        }
                        item(key = "community-foot") { CommunityFoot(inset = 16.dp) }
                    }
                }
            } else if (shown == TAB_SHARE || shown == TAB_MINE) {
                // 第三 / 四格：全部分享集与我的分享集拆成两个一级页面，共用同一份列表加载。
                val store = shareStore
                val mineOnly = shown == TAB_MINE
                if (store == null) {
                    Column(modifier = Modifier.fillMaxSize().padding(padding)) {
                        CommunityHint(text = stringResource(Res.string.share_empty), inset = 16.dp)
                    }
                } else {
                    SharePlanSection(
                        store = store,
                        platform = platform,
                        pickImage = pickShareImage,
                        uploadCover = uploadShareCover,
                        author = author,
                        authorId = authorId,
                        model = shareModel,
                        rom = shareRom,
                        loadApps = loadApps,
                        loadIcons = loadIcons,
                        onOpenPlan = onOpenSharedPlan,
                        canManagePlan = canManageSharedPlan,
                        onManagePlan = onManageSharedPlan,
                        onDeletePlan = onDeleteSharedPlan,
                        onCreatePlan = onCreateSharedPlan,
                        mineOnly = mineOnly,
                        onMineOnlyChange = {},
                        onSharePlan = onSharePlan,
                        showModeTabs = false,
                        showAddButton = false,
                        modifier = Modifier.padding(padding),
                    )
                }
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize().padding(padding),
                    state = listColumnState,
                    contentPadding = PaddingValues(bottom = BarRoom),
                ) {
                    if (loaded == null) {
                        item(key = "catalog-status") {
                            Column(
                                modifier = Modifier.fillMaxWidth().padding(24.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                            ) {
                                if (catalogLoading) {
                                    CircularProgressIndicator()
                                } else {
                                    Text(
                                        text = stringResource(Res.string.rec_catalog_load_failed),
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                    TextButton(onClick = {
                                        if (!catalogLoading) {
                                            catalogLoading = true
                                            catalogReloads++
                                        }
                                    }) { Text(stringResource(Res.string.app_community_retry)) }
                                }
                            }
                        }
                    }
                    // 全局搜索期间不展示分类选中态，清空后仍回到原分类。
                    if (!searching && categoryCounts.isNotEmpty()) {
                        item(key = "categories") {
                            CategoryRail(
                                selected = activeCategory,
                                counts = categoryCounts,
                                onSelect = { categoryPick = it },
                            )
                        }
                    }
                    if (!searching && loaded != null && visibleApps.isEmpty()) {
                        item(key = "empty") { EmptyNote() }
                    }

                    if (searching) {
                        if (found.isEmpty() && loaded != null) {
                            item(key = "no-hits") {
                                NoHits(query = query, inset = 16.dp, onClear = { searchText = "" })
                            }
                        } else {
                            val foundFeatured = found.filter { it.featured }.map { app ->
                                app.withRecommendMetadata(appMetadata[recommendProjectKey(app.url)])
                            }
                            val foundRegular = found.filterNot { it.featured }.map { app ->
                                app.withRecommendMetadata(appMetadata[recommendProjectKey(app.url)])
                            }
                            if (foundFeatured.isNotEmpty()) {
                                item(key = "search-featured") {
                                    FeaturedRail(apps = foundFeatured, onClick = openDetails)
                                }
                            }
                            items(foundRegular, key = { "hit-${it.id}" }) { app ->
                                RecommendationCard(
                                    app = app,
                                    onClick = { openDetails(app) },
                                    onDownload = { downloadApp(app) },
                                )
                            }
                        }
                    } else {
                        if (displayFeatured.isNotEmpty()) {
                            item(key = "featured") {
                                FeaturedRail(
                                    apps = displayFeatured,
                                    onClick = openDetails,
                                )
                            }
                        }
                        items(displayRegular, key = { it.id }) { app ->
                            RecommendationCard(
                                app = app,
                                onClick = { openDetails(app) },
                                onDownload = { downloadApp(app) },
                            )
                        }
                    }
                }
            }
            }

            CollapsingBottomBar(
                visible = dock.visible,
                modifier = Modifier.align(Alignment.BottomCenter),
            ) {
                FloatingPillBar(
                    backdrop = dockBackdrop,
                    items = listOf(
                        BottomBarItem("list", FlGlyphs.appsList, listTabLabel, selectedTab == TAB_LIST),
                        BottomBarItem("vote", FlGlyphs.star, voteTabLabel, selectedTab == TAB_VOTE),
                        BottomBarItem("share", FlGlyphs.upload, shareTabLabel, selectedTab == TAB_SHARE),
                        BottomBarItem("mine", FlGlyphs.profiles, myShareTabLabel, selectedTab == TAB_MINE),
                    ),
                    onSelect = { key ->
                        val page = when (key) {
                            "vote" -> TAB_VOTE
                            "share" -> TAB_SHARE
                            "mine" -> TAB_MINE
                            else -> TAB_LIST
                        }
                        if (page != tabs.currentPage) {
                            scope.launch { tabs.animateScrollToPage(page) }
                        }
                    },
                    onReselect = {},
                    equalItemWidths = true,
                )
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
private fun RecommendedApp.withRecommendMetadata(metadata: RecommendAppMetadata?): RecommendedApp {
    val communityCount = downloadCount
    return copy(
        latestVersion = metadata?.latestVersion ?: latestVersion,
        latestPrerelease = metadata?.prerelease ?: latestPrerelease,
        downloadCount = communityCount?.takeIf { it > 0L } ?: metadata?.downloadCount ?: communityCount,
    )
}

private fun SuggestedApp.asPinned(): RecommendedApp = RecommendedApp(
    id = "$COMMUNITY_ID_PREFIX$id",
    name = name,
    author = author,
    category = category,
    url = url,
    summary = summary,
    license = license,
    icon = icon,
    mark = tileMark,
    openSource = url.startsWith("https://github.com/", ignoreCase = true) ||
        url.startsWith("https://www.github.com/", ignoreCase = true),
    latestVersion = latestVersion,
    latestPrerelease = latestPrerelease,
    downloadCount = downloadCount,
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

/** What the queue is and what it takes to leave it: the rule, said once, at the end of the list. */
@Composable
private fun CommunityFoot(inset: Dp = 6.dp) {
    Text(
        text = stringResource(
                Res.string.rec_rule,
                SuggestedApp.VOTES_NEEDED,
                (SuggestedApp.SHARE_NEEDED * 100).toInt().toString() + "%",
            ),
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
            .clip(RoundedCornerShape(15.dp))
            .background(scheme.surfaceContainerLow)
            .border(1.dp, scheme.outlineVariant.copy(alpha = 0.28f), RoundedCornerShape(15.dp))
            .clickable(
                onClickLabel = stringResource(Res.string.recommend_details, app.name),
                role = Role.Button,
                onClick = onOpen,
            )
            .padding(start = 9.dp, end = 6.dp, top = 7.dp, bottom = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        AppTile(
            mark = app.tileMark,
            accent = accent,
            size = RowTileSize,
            corner = 10.dp,
            icon = app.icon.ifEmpty { null },
        )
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
                        text = stringResource(Res.string.rec_listed),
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
                text = voteStateText(app),
                style = MaterialTheme.typography.labelSmall,
                color = if (app.applied) scheme.primary else scheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Spacer(modifier = Modifier.width(6.dp))
        // 与机场榜单一致：右侧两格固定宽度并靠右对齐，票数位数或选中状态都不再推动整组按钮。
        Box(
            modifier = Modifier.width(RecommendVoteGroupWidth),
            contentAlignment = Alignment.CenterEnd,
        ) {
            if (app.applied) {
                // The ballot is closed: an entry that cleared the bar has nothing left to vote on, so
                // the row shows the state instead of two pills that would only re-count the same votes.
                SettledVote()
            } else {
                Row(horizontalArrangement = Arrangement.spacedBy(RecommendVoteGap)) {
                    CompactVote(
                        label = stringResource(Res.string.rec_agree),
                        count = app.agrees,
                        selected = app.mine == true,
                        color = SuggestAgree,
                        enabled = canVote && !voting,
                        onClick = { onVote(true) },
                        showCheck = false,
                        modifier = Modifier.width(RecommendVoteSlotWidth),
                    )
                    CompactVote(
                        label = stringResource(Res.string.rec_disagree),
                        count = app.disagrees,
                        selected = app.mine == false,
                        color = SuggestDisagree,
                        enabled = canVote && !voting,
                        onClick = { onVote(false) },
                        showCheck = false,
                        modifier = Modifier.width(RecommendVoteSlotWidth),
                    )
                }
            }
        }
    }
}

/** The one line under a proposed app's name: how far it is from the bar, in the fewest words. */
@Composable
internal fun voteStateOf(app: SuggestedApp): String = when {
    app.applied -> stringResource(Res.string.rec_listed_share, ((app.share ?: 0f) * 100).toInt().toString() + "%")
    app.missingVotes > 0 ->
        stringResource(Res.string.rec_missing_votes, app.missingVotes) +
                (app.share?.let { stringResource(Res.string.rec_share_part, (it * 100).toInt().toString() + "%") } ?: "")
    (app.share ?: 0f) < app.shareNeeded ->
        stringResource(Res.string.rec_enough_share, ((app.share ?: 0f) * 100).toInt().toString() + "%")
    else -> stringResource(Res.string.rec_settled_wait)
}

/** 当前状态行；百分比按认同率从红到绿渐变，其余文字保持正文颜色。 */
@Composable
internal fun voteStateText(app: SuggestedApp): AnnotatedString {
    val text = voteStateOf(app)
    val percentColor = lerp(
        SuggestDisagree,
        SuggestAgree,
        (app.share ?: 0f).coerceIn(0f, 1f),
    )
    return remember(text, percentColor) {
        buildAnnotatedString {
            append(text)
            Regex("""\d+%""").findAll(text).forEach { match ->
                addStyle(
                    SpanStyle(color = percentColor, fontWeight = FontWeight.SemiBold),
                    match.range.first,
                    match.range.last + 1,
                )
            }
        }
    }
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
    /** 非 null 时用实心拇指图标代替文字：true = 点赞，false = 倒点赞（机场那一列用）。 */
    up: Boolean? = null,
    modifier: Modifier = Modifier,
    showCheck: Boolean = true,
) {
    val scheme = MaterialTheme.colorScheme
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(percent = 50))
            .background(if (selected) color else FlSurfaceLevel.Page.raised.colorOf(scheme))
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 3.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (up != null) {
            Icon(
                imageVector = if (up) Icons.Filled.ThumbUp else Icons.Filled.ThumbDown,
                contentDescription = stringResource(
                    if (up) Res.string.rec_upvote else Res.string.rec_downvote,
                ),
                tint = if (selected) Color.White else scheme.onSurface,
                modifier = Modifier.size(13.dp),
            )
            if (count > 0) {
                Spacer(modifier = Modifier.width(3.dp))
                Text(
                    text = count.toString(),
                    fontSize = 11.sp,
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                    color = if (selected) Color.White else scheme.onSurface,
                    maxLines = 1,
                )
            }
        } else {
            if (selected && showCheck) {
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
}

/**
 * The catalogue's category rail: one horizontally scrolling row of chips above the list, with a
 * small round chevron pinned at its right end that flips it into a wrapping grid so every category
 * is visible at once.
 *
 * 分类现在是筛选项（点一下只看那一类），横着放比竖着排的标题更像"筛子"。但 13 个分类一行
 * 装不下，得划来划去才看得到后面的「科学上网」；所以收起时在**右端**钉一颗小箭头——它不是分类
 * chip，也不跟着那一行划走——点一下把整条铺成多行，所有分类一眼看全；展开后这颗箭头跟在最后
 * 一块分类后面，把整行宽度让给分类（见下面 `expanded` 分支里的说明）。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CategoryRail(
    selected: String,
    counts: Map<String, Int>,
    onSelect: (String) -> Unit,
) {
    val total = remember(counts) { counts.values.sum() }
    var expanded by rememberSaveable { mutableStateOf(false) }

    // 收起状态：横条占满左边，「▾」钉在右端不跟着划走。
    // 展开状态：分类铺成多行，**占满整行宽度**——不再给箭头留一整列（留了那一列，箭头底下就是
    // 一条空白，分类全被挤到左边，看着像没对齐）。这时「▴」跟在最后一块分类后面，跟分类一起流。
    val railPadding = PaddingValues(start = 14.dp, end = 14.dp, top = 8.dp, bottom = 2.dp)
    if (expanded) {
        FlowRow(
            modifier = Modifier
                .fillMaxWidth()
                .padding(railPadding),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            // 「全部」排第一：它是默认那一档，后面才是各分类。
            CategoryChip(
                label = stringResource(Res.string.rec_all),
                count = total,
                selected = selected.isEmpty(),
                onClick = { onSelect("") },
            )
            for (key in Recommendations.CATEGORIES) {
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
            // 收起箭头排在最后一块之后：它只占自己那一小块，不占列，所以多行分类能用满宽度。
            CategoryToggle(expanded = true, onClick = { expanded = false })
        }
    } else {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(railPadding),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            LazyRow(
                modifier = Modifier.weight(1f),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                // 「全部」排在最前：它是默认那一档（页面一进来就停在这里），各分类跟在后面。
                item(key = "cat-all") {
                    CategoryChip(
                        label = stringResource(Res.string.rec_all),
                        count = total,
                        selected = selected.isEmpty(),
                        onClick = { onSelect("") },
                    )
                }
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
            }
            Spacer(modifier = Modifier.width(6.dp))
            CategoryToggle(expanded = false, onClick = { expanded = true })
        }
    }
}

/**
 * 「展开 / 收起」的小圆图标，不是带字的 chip。
 *
 * 收起时它钉在横条**右端**（外面那一层 Row 用 `weight` 把横滑那行推到左边）；展开铺成多行时
 * 它跟在最后一块分类后面——这样分类能用满整行宽度，不会因为给它留一整列而在箭头底下空出
 * 一条白（用户 2026-12-05 指出的问题）。
 *
 * 以前是一颗写着「展开 ▾」的胶囊：宽度跟一个分类名差不多，挤掉了横条里的一格，而且"展开"两个
 * 字本身比它要展开的内容还显眼。现在只留一个箭头——收起时朝下、展开时转 180° 朝上，
 * 用同一颗按钮的旋转表达两种状态（[animateFloatAsState]，不是换图标），手指不用重新找位置。
 *
 * 圆底用的是未选中 chip 的 `surfaceContainerHigh`：它读起来还是这一排的一部分，但不是筛选项。
 * 文字只留给读屏（[contentDescription]），界面上不再占宽。
 */
@Composable
internal fun CategoryToggle(expanded: Boolean, onClick: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val rotation by animateFloatAsState(
        targetValue = if (expanded) 180f else 0f,
        label = "category-toggle",
    )
    val label = stringResource(if (expanded) Res.string.rec_collapse else Res.string.rec_expand)
    Box(
        modifier = Modifier
            .size(32.dp)
            .clip(CircleShape)
            .background(scheme.surfaceContainerHigh)
            .clickable(role = Role.Button, onClick = onClick)
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) {
        FlGlyphIcon(
            glyph = FlGlyphs.chevronDown,
            size = 16.dp,
            tint = scheme.onSurfaceVariant,
            modifier = Modifier.rotate(rotation),
        )
    }
}

/** One chip of [CategoryRail]: label, count, and a filled state for the one in use. */
@Composable
internal fun CategoryChip(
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
            .padding(horizontal = 13.dp, vertical = 7.dp),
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

/** The featured recommendations shown in the reference design: a compact horizontal rail. */
@Composable
private fun FeaturedRail(
    apps: List<RecommendedApp>,
    onClick: (RecommendedApp) -> Unit,
) {
    Column(modifier = Modifier.fillMaxWidth().padding(top = 10.dp, bottom = 8.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = stringResource(Res.string.recommend_featured),
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.weight(1f),
            )
            Text(
                text = apps.size.toString(),
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSecondaryContainer,
                modifier = Modifier
                    .clip(RoundedCornerShape(percent = 50))
                    .background(MaterialTheme.colorScheme.secondaryContainer)
                    .padding(horizontal = 8.dp, vertical = 3.dp),
            )
        }
        LazyRow(
            contentPadding = PaddingValues(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            items(apps, key = { "featured-${it.id}" }) { app ->
                FeaturedAppCard(app = app, onClick = { onClick(app) })
            }
        }
    }
}

@Composable
private fun FeaturedAppCard(
    app: RecommendedApp,
    onClick: () -> Unit,
) {
    val accent = remember(app.accent, app.id) { accentOf(app.accent, app.id) }
    val scheme = MaterialTheme.colorScheme
    Column(
        modifier = Modifier
            .width(88.dp)
            .clip(RoundedCornerShape(18.dp))
            .background(scheme.surfaceContainerLow)
            .border(1.dp, scheme.outlineVariant.copy(alpha = 0.32f), RoundedCornerShape(18.dp))
            .clickable(
                onClickLabel = stringResource(Res.string.recommend_details, app.name),
                role = Role.Button,
                onClick = onClick,
            )
            .padding(horizontal = 6.dp, vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(7.dp),
    ) {
        AppTile(
            mark = app.tileMark,
            accent = accent,
            size = FeaturedTileSize,
            corner = 16.dp,
            icon = app.icon.ifEmpty { null },
        )
        Text(
            text = app.name,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.Medium,
            color = MaterialTheme.colorScheme.onSurface,
            textAlign = TextAlign.Center,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/**
 * One app as a row: tile, name with its licence on the same line, and no description.
 *
 * 许可证跟在名字后面；目录页只保留图标、名称和许可证，不显示介绍文案。点卡片进入详情查看完整信息。
 * 右侧外链图标省略：整张卡点击后进入详情页。
 */
@Composable
private fun RecommendationCard(
    app: RecommendedApp,
    onClick: () -> Unit,
    onDownload: () -> Unit,
) {
    val accent = remember(app.accent, app.id) { accentOf(app.accent, app.id) }
    val scheme = MaterialTheme.colorScheme
    val category = categoryLabel(app.category)
    val canDownload = githubProjectUrl(app.url) != null

    val cardShape = RoundedCornerShape(18.dp)
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 4.dp)
            .clip(cardShape)
            .clickable(
                onClickLabel = stringResource(Res.string.recommend_details, app.name),
                role = Role.Button,
                onClick = onClick,
            ),
        shape = cardShape,
        colors = CardDefaults.cardColors(containerColor = scheme.surfaceContainerLow),
        border = androidx.compose.foundation.BorderStroke(1.dp, scheme.outlineVariant.copy(alpha = 0.32f)),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            AppTile(
                mark = app.tileMark,
                accent = accent,
                size = 46.dp,
                corner = 12.dp,
                icon = app.icon.ifEmpty { null },
            )
            Spacer(modifier = Modifier.width(12.dp))
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = app.name,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = category,
                        style = MaterialTheme.typography.bodySmall,
                        color = scheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    app.downloadCount?.let { count ->
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("↓ ${count.coerceAtLeast(0)}", style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant, maxLines = 1)
                    }
                    if (app.latestPrerelease) {
                        Spacer(modifier = Modifier.width(5.dp))
                        Text(
                            text = stringResource(Res.string.recommend_apk_version_prerelease),
                            style = MaterialTheme.typography.labelSmall,
                            color = scheme.onSurfaceVariant,
                            maxLines = 1,
                        )
                    }
                }
                app.latestVersion?.takeIf { it.isNotBlank() }?.let { version ->
                    Text(
                        text = version.removePrefix("v").removePrefix("V"),
                        style = MaterialTheme.typography.bodySmall,
                        color = scheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            if (canDownload) {
                Spacer(modifier = Modifier.width(6.dp))
                OutlinedButton(
                    onClick = onDownload,
                    modifier = Modifier.height(32.dp),
                    shape = RoundedCornerShape(10.dp),
                    border = androidx.compose.foundation.BorderStroke(1.dp, scheme.outline),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
                ) {
                    Text(
                        text = stringResource(Res.string.recommend_apk_download_short),
                        color = scheme.primary,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Medium,
                        fontSize = 12.sp,
                        maxLines = 1,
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
                text = stringResource(Res.string.rec_suggest),
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                color = scheme.onSurface,
            )
            Text(
                text = stringResource(Res.string.rec_suggest_sub),
                style = MaterialTheme.typography.labelSmall,
                color = scheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/** The category keys, in the order the form lists them; mirrors [Recommendations.CATEGORIES]. */
private val ComposerCategories = listOf(
    "vpn", "ai", "root", "privilege",
    "system", "store", "privacy", "files",
    "browser", "input", "office", "dev", "connect",
    "video", "audio", "reading",
)

/**
 * The submission form: the GitHub project page, what the app is called, where it belongs, one
 * sentence about it and its licence.
 *
 * The link field is the gate: [githubProjectUrl] has to recognise what was typed before the button
 * comes alive, because "open source, on GitHub" is the only promise the list makes and a form that
 * accepts anything would break it on the first submission.
 */
@OptIn(ExperimentalMaterial3Api::class)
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
    var autoName by remember { mutableStateOf("") }
    var summary by remember { mutableStateOf("") }
    var license by remember { mutableStateOf("") }
    var category by remember { mutableStateOf("tools") }

    val normalized = githubProjectUrl(url)
    // 贴了 GitHub 地址就把仓库名填进名字栏（用户自己改过就不覆盖），免得只写「输入法」这种通称。
    val repoName = githubRepoOf(normalized.orEmpty())
    LaunchedEffect(repoName) {
        if (repoName.isNotEmpty() && (name.isBlank() || name == autoName)) {
            name = repoName
            autoName = repoName
        }
    }
    val canSend = normalized != null && name.trim().isNotEmpty() && !submitting && setupGate.ready
    val fieldShape = RoundedCornerShape(14.dp)
    val fieldColors = OutlinedTextFieldDefaults.colors(
        focusedBorderColor = scheme.primary,
        unfocusedBorderColor = scheme.outlineVariant,
        disabledBorderColor = scheme.outlineVariant.copy(alpha = 0.5f),
        focusedContainerColor = scheme.surfaceContainerHigh,
        unfocusedContainerColor = scheme.surfaceContainerHigh,
        disabledContainerColor = scheme.surfaceContainerHigh.copy(alpha = 0.5f),
        cursorColor = scheme.primary,
    )
    val chipShape = RoundedCornerShape(12.dp)

    // 表单从**下面滑上来**，和这一页第三格「分享方案」那张同一个形态：两处都是"填一份东西交上去"，
    // 一个是居中的弹窗、一个是底表，读起来像两套设计。
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = scheme.surfaceContainer,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 18.dp)
                .padding(bottom = 24.dp),
        ) {
        Text(
            text = stringResource(Res.string.rec_suggest),
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
        )
        Spacer(modifier = Modifier.height(8.dp))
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
            stringResource(
                Res.string.rec_suggest_rule,
                SuggestedApp.VOTES_NEEDED,
                (SuggestedApp.SHARE_NEEDED * 100).toInt().toString() + "%",
            ),
            style = MaterialTheme.typography.labelSmall,
            color = scheme.onSurfaceVariant,
        )

        Spacer(modifier = Modifier.height(10.dp))
        OutlinedTextField(
            value = url,
            onValueChange = { url = it.take(300) },
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
            shape = fieldShape,
            colors = fieldColors,
            textStyle = MaterialTheme.typography.bodySmall,
            isError = url.isNotBlank() && normalized == null,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
            label = { Text(stringResource(Res.string.rec_repo_label)) },
            placeholder = { Text("https://github.com/owner/repo") },
        )
        Spacer(modifier = Modifier.height(4.dp))
        Text(
            text = if (url.isNotBlank() && normalized == null) {
                stringResource(Res.string.rec_repo_invalid)
            } else {
                stringResource(Res.string.rec_repo_hint)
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
            shape = fieldShape,
            colors = fieldColors,
            textStyle = MaterialTheme.typography.bodySmall,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
            label = { Text(stringResource(Res.string.rec_name_label)) },
            placeholder = { Text(stringResource(Res.string.rec_name_hint)) },
        )

        Spacer(modifier = Modifier.height(10.dp))
        Text(
                text = stringResource(Res.string.rec_category),
                style = MaterialTheme.typography.labelMedium,
                color = scheme.onSurface,
            )
        Spacer(modifier = Modifier.height(6.dp))
        ComposerCategories.chunked(4).forEach { rowKeys ->
            Row(
                modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                rowKeys.forEach { key ->
                    val chosen = category == key
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 40.dp)
                            .clip(chipShape)
                            .background(if (chosen) scheme.primary else scheme.surfaceContainerHigh)
                            .border(
                                1.dp,
                                if (chosen) Color.Transparent else scheme.outlineVariant.copy(alpha = 0.55f),
                                chipShape,
                            )
                            .clickable { category = key }
                            .padding(horizontal = 4.dp, vertical = 8.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = categoryLabel(key),
                            style = MaterialTheme.typography.labelMedium.copy(fontSize = 11.sp),
                            fontWeight = if (chosen) FontWeight.SemiBold else FontWeight.Normal,
                            color = if (chosen) scheme.onPrimary else scheme.onSurface,
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis,
                            textAlign = TextAlign.Center,
                        )
                    }
                }
                // 最后一行不足 4 个时补占位，保持每格宽度与前面几行一致。
                repeat(4 - rowKeys.size) {
                    Spacer(modifier = Modifier.weight(1f))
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
            shape = fieldShape,
            colors = fieldColors,
            textStyle = MaterialTheme.typography.bodySmall,
            label = { Text(stringResource(Res.string.rec_intro_label)) },
            placeholder = { Text(stringResource(Res.string.rec_intro_hint)) },
        )

        Spacer(modifier = Modifier.height(8.dp))
        OutlinedTextField(
            value = license,
            onValueChange = { license = it.take(40) },
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
            shape = fieldShape,
            colors = fieldColors,
            textStyle = MaterialTheme.typography.bodySmall,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
            label = { Text(stringResource(Res.string.rec_license_label)) },
            placeholder = { Text("GPL-3.0、MIT…") },
        )

        if (error != null) {
            Spacer(modifier = Modifier.height(8.dp))
            Text(text = error, style = MaterialTheme.typography.labelSmall, color = scheme.error)
        }

        Spacer(modifier = Modifier.height(10.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            TextButton(onClick = onDismiss, modifier = Modifier.weight(1f)) {
                Text(stringResource(Res.string.cancel))
            }
            Button(
                enabled = canSend,
                onClick = {
                    if (!setupGate.ready) return@Button
                    onSubmit(name.trim(), normalized.orEmpty(), summary.trim(), category, license.trim())
                },
                modifier = Modifier.weight(1f),
            ) {
                Text(stringResource(if (submitting) Res.string.rec_submitting else Res.string.rec_submit))
            }
        }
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
internal fun rememberTileIcon(source: String?): ImageBitmap? {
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
    "tools" -> stringResource(Res.string.recommend_cat_tools)
    "media" -> stringResource(Res.string.recommend_cat_media)
    "ai" -> stringResource(Res.string.recommend_cat_ai)
    "root" -> stringResource(Res.string.recommend_cat_root)
    "privilege" -> stringResource(Res.string.recommend_cat_privilege)
    "store" -> stringResource(Res.string.recommend_cat_store)
    "privacy" -> stringResource(Res.string.recommend_cat_privacy)
    "files" -> stringResource(Res.string.recommend_cat_files)
    "browser" -> stringResource(Res.string.recommend_cat_browser)
    "input" -> stringResource(Res.string.recommend_cat_input)
    "office" -> stringResource(Res.string.recommend_cat_office)
    "dev" -> stringResource(Res.string.recommend_cat_dev)
    "connect" -> stringResource(Res.string.recommend_cat_connect)
    "video" -> stringResource(Res.string.recommend_cat_video)
    "audio" -> stringResource(Res.string.recommend_cat_audio)
    "reading" -> stringResource(Res.string.recommend_cat_reading)
    "vpn" -> stringResource(Res.string.recommend_cat_vpn)
    else -> key
}

/**
 * The catalog's search box: the same capsule the posts page uses (same colour, same 40dp height,
 * same 14sp text). 位置与收缩**不在这个函数里**：它是一条放在分段控件（TAB）下面的输入框，
 * 由 `RecommendationsScreen` 的 `topBar` 决定何时展开 / 收起（见 `searchExpanded`）。
 *
 * 它搜的除了文字还有被替换的系统包名：从精简名单里粘一个包名过来问"这个能换成什么"是常态，
 * 那时答案是应用名，而不是他手里的那个包名。
 *
 * [requestFocus] 是"点搜索图标展开并聚焦"那一下，用完回调 [onFocusRequested] 清掉。
 *
 * [onDismiss] 是右侧那颗收起按钮（只在输入框空着时出现）：展开后得有一个"关掉它"的出口，
 * 否则只能靠失焦——而点空白处不会让输入框失焦，键盘会一直挂着。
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
    onDismiss: (() -> Unit)? = null,
) {
    val scheme = MaterialTheme.colorScheme
    val focusManager = LocalFocusManager.current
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
                            text = stringResource(Res.string.rec_search_hint),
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
                                onClickLabel = stringResource(Res.string.rec_clear_search),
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
                } else if (onDismiss != null) {
                    // 空着的时候这颗是"收起搜索框"：清空与收起对空输入框是同一件事，不必两颗。
                    Box(
                        modifier = Modifier
                            .size(40.dp)
                            .clip(CircleShape)
                            .clickable(
                                role = Role.Button,
                                onClickLabel = stringResource(Res.string.rec_close_search),
                                onClick = {
                                    focusManager.clearFocus()
                                    onDismiss()
                                },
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
private fun NoHits(query: String, inset: Dp = 6.dp, onClear: () -> Unit) {
    Column(
        modifier = Modifier.fillMaxWidth().padding(start = inset, end = inset, top = 14.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text(
            text = stringResource(Res.string.rec_search_empty, query),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        TextButton(onClick = onClear, contentPadding = PaddingValues(horizontal = 0.dp, vertical = 2.dp)) {
            Text(stringResource(Res.string.rec_clear_search))
        }
    }
}
