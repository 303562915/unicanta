package io.github.samolego.canta.ui.screen

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.ThumbUp
import androidx.compose.material.icons.rounded.Comment
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarBorder
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.samolego.canta.core.CantaHandler
import io.github.samolego.canta.core.CantaPlatform
import io.github.samolego.canta.data.CantaSettings
import io.github.samolego.canta.data.app.AppInfo
import io.github.samolego.canta.data.community.BannedUsers
import io.github.samolego.canta.data.community.CatalogBuild
import io.github.samolego.canta.data.community.CatalogModel
import io.github.samolego.canta.data.community.CommunityPlan
import io.github.samolego.canta.data.community.PackageRank
import io.github.samolego.canta.data.community.PlanCache
import io.github.samolego.canta.data.community.PlanSavedStore
import io.github.samolego.canta.data.community.PlanRepository
import io.github.samolego.canta.data.community.rankPackages
import io.github.samolego.canta.data.community.toCatalogModels
import io.github.samolego.canta.data.community.withoutDuplicates
import io.github.samolego.canta.generated.resources.Res
import io.github.samolego.canta.generated.resources.plan_test_chip
import io.github.samolego.canta.generated.resources.plan_upload_cooldown
import io.github.samolego.canta.generated.resources.plan_upload_fail
import io.github.samolego.canta.generated.resources.plan_upload_failed_network
import io.github.samolego.canta.generated.resources.plan_upload_offline
import io.github.samolego.canta.generated.resources.plan_upload_ok
import io.github.samolego.canta.generated.resources.plan_upload_ok_detail
import io.github.samolego.canta.generated.resources.plan_vote
import io.github.samolego.canta.generated.resources.plans_empty_body
import io.github.samolego.canta.generated.resources.plans_empty_title
import io.github.samolego.canta.generated.resources.plans_reload
import io.github.samolego.canta.generated.resources.plans_reload_failed
import io.github.samolego.canta.generated.resources.plans_upload_cta
import io.github.samolego.canta.generated.resources.plans_upload_gate_none
import io.github.samolego.canta.generated.resources.ranking_empty
import io.github.samolego.canta.generated.resources.ranking_marks
import io.github.samolego.canta.generated.resources.safety_tab_apps
import io.github.samolego.canta.generated.resources.safety_tab_plans
import io.github.samolego.canta.generated.resources.cancel
import io.github.samolego.canta.generated.resources.delete
import io.github.samolego.canta.generated.resources.sr_all_models
import io.github.samolego.canta.generated.resources.sr_all_models_note
import io.github.samolego.canta.generated.resources.sr_all_versions
import io.github.samolego.canta.generated.resources.sr_awaiting_reboot
import io.github.samolego.canta.generated.resources.sr_close_search
import io.github.samolego.canta.generated.resources.sr_delete_body
import io.github.samolego.canta.generated.resources.sr_delete_failed
import io.github.samolego.canta.generated.resources.sr_delete_plan
import io.github.samolego.canta.generated.resources.sr_edit_a11y
import io.github.samolego.canta.generated.resources.sr_no_pkg_match
import io.github.samolego.canta.generated.resources.sr_no_plan_match
import io.github.samolego.canta.generated.resources.sr_no_profile
import io.github.samolego.canta.generated.resources.sr_other_device
import io.github.samolego.canta.generated.resources.sr_other_plan
import io.github.samolego.canta.generated.resources.sr_plan_meta
import io.github.samolego.canta.generated.resources.banned_hidden_body
import io.github.samolego.canta.generated.resources.sr_plans_label
import io.github.samolego.canta.generated.resources.sr_ranking_local_empty
import io.github.samolego.canta.generated.resources.sr_save_a11y
import io.github.samolego.canta.generated.resources.sr_search_hint
import io.github.samolego.canta.generated.resources.sr_sync_time
import io.github.samolego.canta.generated.resources.sr_syncing
import io.github.samolego.canta.generated.resources.sr_tab_apps_local
import io.github.samolego.canta.generated.resources.sr_this_device
import io.github.samolego.canta.generated.resources.sr_unsave_a11y
import io.github.samolego.canta.generated.resources.sr_verified
import io.github.samolego.canta.ui.component.AppBadge
import io.github.samolego.canta.ui.component.AppIconImage
import io.github.samolego.canta.ui.component.AvatarLoader
import io.github.samolego.canta.ui.component.BannedBadge
import io.github.samolego.canta.ui.component.BannedBodySkeleton
import io.github.samolego.canta.ui.component.CantaDialog
import io.github.samolego.canta.ui.component.dataAgeLabel
import io.github.samolego.canta.ui.component.dismissInputOnTap
import io.github.samolego.canta.ui.component.DeviceHero
import io.github.samolego.canta.ui.component.LikeBurstOverlay
import io.github.samolego.canta.ui.component.LikeBurstState
import io.github.samolego.canta.ui.component.ListScrollIndexBar
import io.github.samolego.canta.ui.component.NameTag
import io.github.samolego.canta.ui.component.PlanGuideAnchors
import io.github.samolego.canta.ui.component.PlanScope
import io.github.samolego.canta.ui.component.PlanScopeBar
import io.github.samolego.canta.data.community.CatalogFailureKind
import io.github.samolego.canta.ui.component.PlanScopeDialog
import io.github.samolego.canta.ui.component.ScopeActionIcons
import io.github.samolego.canta.ui.component.ScrollToTopEffect
import io.github.samolego.canta.ui.component.UnreadDot
import io.github.samolego.canta.ui.component.label
import io.github.samolego.canta.ui.component.memoryKey
import io.github.samolego.canta.ui.component.rememberLikeBurstState
import io.github.samolego.canta.ui.component.rememberOpenedFresh
import io.github.samolego.canta.ui.component.rememberRememberedListState
import io.github.samolego.canta.ui.component.storedScopeOf
import io.github.samolego.canta.ui.component.toStoredValue
import io.github.samolego.canta.ui.component.dataAgeText
import io.github.samolego.canta.ui.fl.FlBarButton
import io.github.samolego.canta.ui.fl.FlGlyphs
import io.github.samolego.canta.ui.fl.FlSegment
import io.github.samolego.canta.ui.fl.FlSegmentedControl
import io.github.samolego.canta.ui.dialog.UploadPlanDialog
import io.github.samolego.canta.ui.viewmodel.AppListViewModel
import io.github.samolego.canta.util.DeviceIdentity
import io.github.samolego.canta.util.DeviceProfile
import io.github.samolego.canta.util.currentTimeMillis
import io.github.samolego.canta.util.PackageTelemetry
import io.github.samolego.canta.util.Identity
import io.github.samolego.canta.util.SafetyRules
import io.github.samolego.canta.util.romLabelOf
import io.github.samolego.canta.util.rememberLikeSound
import io.github.samolego.canta.util.romName
import io.ktor.client.HttpClient
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlin.random.Random
import kotlin.time.Clock
import kotlin.time.ExperimentalTime
import org.jetbrains.compose.resources.getString
import org.jetbrains.compose.resources.stringResource

/** Space the floating dock takes at the foot of a page: its height plus its margin. */
private val DOCK_CLEARANCE = 84.dp

/** Icon size of a ranking row: smaller than a tile, so more of them fit. */
private val ROW_ICON = 32.dp

/** How often the plans of this phone are asked for before the page accepts an empty answer. */
private const val PLAN_ATTEMPTS = 3

/**
 * 点赞礼花的画布边长。比卡片里的按钮（约 51×23）大得多：礼花本来就要散到按钮外面去。
 * 画布由 `layout` 报 0 尺寸，所以这个数字只决定「散多远」，不参与布局。
 */
private val PLAN_CARD_BURST = 170.dp

/** Waits between those attempts: a phone that just booted is often not on the network yet. */
private val PLAN_RETRY_DELAYS = longArrayOf(1_000L, 3_000L)

/** How often the device profile is read before the page gives up for this visit. */
private const val PROFILE_ATTEMPTS = 5

/** A line under the header: what the last upload or delete said. */
private data class Notice(val text: String, val error: Boolean = false)

/**
 * 下拉框要画的机型列表：目录 + 「当前选中的那台」。
 *
 * 目录里没有它（行被后端删了、这一版没人上传、目录还没回来）时，把它接在最前面，这样「当前选中」
 * 那一格永远画得出来。已经在目录里的就不重复插——目录那份带着计数与全部版本，更好。
 */
private fun pickerModels(catalog: List<CatalogModel>, opened: CatalogModel?): List<CatalogModel> {
    if (opened == null) return catalog
    val present = catalog.any { it.model.equals(opened.model, ignoreCase = true) }
    return if (present) catalog else listOf(opened) + catalog
}

/** One upload the dialog is about: what it may contain, and what is already ticked. */
private data class UploadRequest(
    val candidates: List<AppInfo>,
    val preselected: Set<String>,
    /** 编辑已有方案时带上：>0 表示更新这条（票数与评论保留），0 = 新建。 */
    val planId: Long = 0L,
    val prefillTitle: String = "",
    val prefillNote: String = "",
    /** 这台机器上自己已有的方案：上传弹窗里用来选择「更新哪条」或「新建一条」。 */
    val existingPlans: List<CommunityPlan> = emptyList(),
)

/**
 * 「上次挑的机型」从哪来。
 *
 * 由调用方传一个 `StateFlow` 进来（见 [io.github.samolego.canta.ui.viewmodel.SettingsViewModel.planScope]）。
 * 那个 `StateFlow` 的初值就是存储里的真值，页面第一帧读到的就是上次那台。
 *
 * 为什么不用 `collectAsStateWithLifecycle`：本项目依赖的 `androidx.lifecycle.compose` 里，
 * `Flow.collectAsStateWithLifecycle` 必需 `initialValue`（还要求 `lifecycle`），漏传就编译不过
 * （2026-11-27 CI 的两个报错就是它）。而且它的语义是「先画 initialValue，等收集到才换」——
 * 给空串就会先画一帧「全部机型」，再跳成上次那台，正是用户报的现象。
 *
 * 这里改用 [rememberStateFlowValue]：以 `flow.value` 起步，第一帧就是真值，语义上不可能先空后跳。
 */
@Composable
private fun rememberedScope(flow: StateFlow<String>, settings: CantaSettings): String {
    // 调用方没给 App 级 flow（测试、网页版、别的入口）时 flow 是空串；那时退回存储的同步读取值，
    // 并照样订阅存储的变化。
    if (flow.value.isNotEmpty()) return rememberStateFlowValue(flow)
    val fallback = remember(settings) { settings.planScopeNow }
    return rememberFlowValue(settings.planScopeFlow, fallback)
}

/**
 * 订阅一个 `StateFlow<String>` 并跟随它的变化，**第一帧就用 [initial] 起步**。
 *
 * 用 `produceState` 而不是 `collectAsStateWithLifecycle(initialValue = "")`：后者那个空串参数
 * 会在页面重新进入时先顶一帧，那一帧就是「全部机型」，随后才跳到上次那台——用户报的就是它。
 */
@Composable
private fun rememberStateFlowValue(flow: StateFlow<String>): String =
    produceState(initialValue = flow.value, flow) {
        flow.collect { value = it }
    }.value

/** 同上，但接收任意 `Flow`：`initial` 由调用方从存储里**同步**读出来，保证第一帧是真的。 */
@Composable
private fun rememberFlowValue(flow: Flow<String>, initial: String): String =
    produceState(initialValue = initial, flow) {
        flow.collect { value = it }
    }.value

/**
 * Two views of the same question, scoped to one phone at a time.
 *
 * *Top removed*: packages ranked by the likes their plans got on that model and ROM version — the
 * more people endorse a plan that removes a package, the higher it sits. Every row is a package
 * that phone could remove, with what the device-aware rules say about it.
 * *Plans*: the plans themselves, most liked first. A plan goes up only after the packages in it
 * were removed, the phone restarted and the restart check passed: there is no password that stands
 * in for that any more, and a plan uploaded by an older build without the proof keeps its "test"
 * mark. Plans this install uploaded can be deleted again.
 *
 * The phone is named the way it is sold ("Redmi K70"), never by the retail model number: that
 * number is what the ROM reports but not what anyone recognises.
 *
 * The phone is a *choice*, not a given: the name on the band opens the model chips, which list
 * every model the backend has plans for — grouped by family, with how many people joined each one —
 * and then the builds of the model that was opened. Both lists are that model's; nothing is
 * silently mixed with this phone's. A plan read there is still readable and still applicable, and
 * the plan's own page says so before it is used: another model's plan is not blocked, it is
 * labelled.
 */
@OptIn(ExperimentalTime::class)
@Composable
fun SafetyRulesScreen(
    handler: CantaHandler,
    appListViewModel: AppListViewModel,
    settings: CantaSettings,
    telemetry: PackageTelemetry? = null,
    onOpenPlan: (Long) -> Unit,
    /** Opens one app's own page from a ranking row. */
    onOpenApp: (String) -> Unit = {},
    /** The community repository of the app; the page makes its own when none is given. */
    repository: PlanRepository? = null,
    /**
     * 共享的 Ktor 客户端（`CantaAppDependencies.httpClient`）：只在上面没传 [repository] 时用。
     *
     * 这一页以前无论有没有传仓储都会 `remember { PlanRepository(HttpClient()) }`，等于进一次页面
     * 就多一份连接池。现在按需用共享的那份。
     */
    httpClient: HttpClient? = null,
    /** The plans this phone saw last time; null keeps the page network-only. */
    planCache: PlanCache? = null,
    /**
     * 把「选择机型」的选择写回设置的那条路；不传就只有页面内的记忆（返回即丢失）。
     *
     * 用回调而不是直接收一个 SettingsViewModel：这一页在测试与网页版里都不需要整个 view model，
     * 只需要一个"记住它"的动作。
     */
    onScopeRemember: (String) -> Unit = {},
    /**
     * 上一次挑的机型（`PlanScope.toStoredValue` 的写法，空串 = 全部机型）。
     *
     * 必须是**已经读好的** `StateFlow`，不是页面自己订阅的 Flow：页面每次重新进入都会重新收集，
     * 首帧只会拿到"还没读到"的值，于是先画一遍「全部机型」再跳回来——就是用户报的那个现象。
     * 传 `SettingsViewModel.planScope` 进来，它跟着 App 一起活，值早就在手上。
     */
    storedScopeFlow: StateFlow<String> = MutableStateFlow(""),
    /**
     * 收起来的方案（见 [PlanSavedStore]）：方案卡右上那颗星读它、写它。
     *
     * 收藏只在本机、不进后端，所以这一页不为此发任何请求；null 时卡片不画那颗星。
     */
    savedPlans: PlanSavedStore? = null,
    /** 上传/删除等结果走 toast（[CantaPlatform.showMessage]）与点赞音，而不是顶部一行小字。 */
    platform: CantaPlatform,
    onNavigateBack: () -> Unit,
    /** Anchors for the first-run tour on this page (device selector + version row). */
    guideAnchors: PlanGuideAnchors? = null,
) {
    var tab by remember { mutableIntStateOf(0) }
    /**
     * 「卸载排行」默认只看本机有的包：全部机型的排行包太多，渲染/滚动会把页面拖死。
     * 已经选中「卸载排行」时再点它一下，可在「只看本机」和「全部」之间切换；
     * 状态跨重建保留，用户不需要每次回来都再点。
     */
    var localOnly by rememberSaveable { mutableStateOf(true) }

    // 两格也能左右滑：点标签换一格，手指左右滑也换。`tabs` 只管手势，`tab` 仍然是"现在看的是哪一格"——
    // 上面那些 `tab == 0/1` 与「上传本机方案」那个按钮的判断都还读它，滑动只负责把它改掉。
    val tabs = rememberPagerState(initialPage = tab, pageCount = { 2 })
    LaunchedEffect(tab) { if (tabs.currentPage != tab) tabs.animateScrollToPage(tab) }
    LaunchedEffect(tabs) {
        snapshotFlow { tabs.currentPage }.collect { shown -> if (shown != tab) tab = shown }
    }
    var profile by remember { mutableStateOf<DeviceProfile?>(null) }
    var rules by remember { mutableStateOf<SafetyRules?>(null) }
    // 收藏只写本机（[PlanSavedStore]），所以页面自己留一个版本号：点了星，列表要当场重画，
    // 而不是等下一次重新组合。
    var savesVersion by remember { mutableIntStateOf(0) }
    val savedPlanIds = remember(savedPlans, savesVersion) {
        savedPlans?.savedIds()?.toSet().orEmpty()
    }
    val togglePlanSave: (CommunityPlan) -> Unit = { plan ->
        savedPlans?.let { store ->
            store.toggleSaved(plan.id)
            savesVersion++
        }
    }
    // Which phone's plans are on screen. Every model by default: with a young community this
    // phone's own list is often empty, and an empty ranking says nothing useful about what the
    // community removes. A chip in the picker narrows it to this phone or to another model.
    //
    // 上次挑的机型存在设置里（见 AppSettingsProto.planScope）：这一页是二级页，去应用详情再返回
    // 会重新组合，只放在 `remember` 里就变回「全部机型」。
    //
    // 现在的判定是：**这个值从哪里来、什么时候到手**。
    //  1. 由 App 级的 `SettingsViewModel.planScope` 提供（参数 `storedScopeFlow`），那个
    //     `StateFlow` 的初值就是存储里的真值，页面第一帧读到的就已经是上次那台；
    //  2. **本页不订阅存储**。页面级的 `collectAsStateWithLifecycle(initialValue = "")` 在每次重新
    //     进入时都会从那个空串开始收集，于是先画一帧「全部机型」，协程读回来后再跳成上次那台 ——
    //     用户报的「每次退出来都先显示全部，然后再跳」就是这一帧。
    //  3. 下面的 `planScope` 只看这个值，不看目录，所以目录什么时候回来都不会改顶部那台。
    val storedScope = rememberedScope(storedScopeFlow, settings)
    // Every model the backend has plans for, with the counts its chips print.
    var catalog by remember { mutableStateOf<List<CatalogModel>>(emptyList()) }
    // **必须在 `catalog` 之下**：`planScope` 要读它。
    var catalogLoading by remember { mutableStateOf(true) }
    // 目录为空时到底是"没连上"还是"后端真没有"：这两种在界面上必须说不同的话，
    // 否则用户只能对着一句合并文案反复点重试。
    var catalogFailure by remember { mutableStateOf(CatalogFailureKind.None) }
    var catalogError by remember { mutableStateOf<String?>(null) }
    // 方案列表 / 机型目录最近一次成功同步的时间（快照可来自图床、Pages 或 raw）。
    // catalogFetchedAt 是本机毫秒；0 = 还没有任何来源成功过。
    var catalogFetchedAt by remember { mutableLongStateOf(0L) }
    // 「多久前拉的」这句话要自己走：时间过去不会触发重组，所以每分钟推一次本机时钟。
    // 只在这一页活着，离开就停，不做常驻节拍。
    var ageNow by remember { mutableLongStateOf(currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(60_000L)
            ageNow = currentTimeMillis()
        }
    }
    var pickerOpen by remember { mutableStateOf(false) }
    // 页面显示哪个机型：**只看上一次的选择**，不看目录。
    //
    // 这是这次改动的核心。以前是「拿存下的型号回目录里反查那一行」，而目录是异步来的、返回时还会
    // 重拉，于是同一份选择在不同帧里可能反查失败 → `PlanScope.All` → 顶部胶囊当场换一台机器。
    // 用户的话就是「你要记住顶部左上角选中的是哪个，他就是哪个，你现在切换过来是啥意思」——
    // 对，选择是用户给的，不是目录推出来的。
    //
    // 现在已经不需要目录参与判定：`storedScopeOf` 从记忆本身还原型号、版本、营销名、品牌，目录只在
    // 后面用来画版本胶囊与计数（见 `openedModel`），缺了也不影响"选的是哪台"。
    val planScope: PlanScope = remember(storedScope) { storedScopeOf(storedScope) }
    // 目录回来之后，把"他机"那个选择换成目录里的那一条：版本胶囊要 builds 与计数才画得出，而
    // `storedScopeOf` 给的那条是空的。**只补这一项、不改选择本身**——型号还是记忆里的那个，
    // 所以顶部那行字不会因为目录到了/没到而换成另一台机器（这正是要修的病）。
    val openedModel: CatalogModel? = remember(planScope, catalog) {
        val opened = planScope as? PlanScope.Other ?: return@remember null
        catalog.firstOrNull { it.model.equals(opened.model.model, ignoreCase = true) } ?: opened.model
    }
    val resolvedScope: PlanScope = remember(planScope, openedModel) {
        (planScope as? PlanScope.Other)?.let { PlanScope.Other(openedModel ?: it.model, it.build) } ?: planScope
    }
    // The package filter of the list under the switch: the switch says which phone, this says
    // which package in it. Not remembered across a reload — a stale filter looks like a shorter
    // list, not like a search that is still on.
    var searchPackages by remember { mutableStateOf(false) }
    var packageQuery by remember { mutableStateOf("") }
    // 搜索要不要连介绍一起认：存的是习惯（见 AppSettingsProto.searchWithDescriptions），出厂**开**。
    // 上一个版本的字段出厂关着，于是"照着介绍里的字搜"只会得到空列表——所以换了新字段号。
    val searchDescriptions by settings.searchWithDescriptionsFlow.collectAsStateWithLifecycle(initialValue = true)

    // The photo at the top is decoration: the About page can turn it off, and the page then keeps
    // the band with the phone's name and the switch but not the picture under it. A plain `Flow`,
    // like the other stored settings, so it needs the value to show before the first read comes
    // back — and the picture is on by default, which is what a fresh install should start with.
    val showDevicePhoto by settings.showDevicePhotoFlow.collectAsStateWithLifecycle(initialValue = false)

    // 顶部机型胶囊点过一次就不再呼吸：提示是为了让人知道那里能换手机，知道了就不该一直闪。
    // 存的是"点过"，见 AppSettingsProto.scopeHintSeen。
    val scopeHintSeen by settings.scopeHintSeenFlow.collectAsStateWithLifecycle(initialValue = false)

    val scope = rememberCoroutineScope()
    val fallbackRepository = remember(httpClient) { PlanRepository(httpClient ?: HttpClient()) }
    val repo = repository ?: fallbackRepository
    // 这一份列表的键：范围一换就是另一份列表（见 `PlanScope.memoryKey`）。
    val listScopeKey = remember(planScope) { planScope.memoryKey() }
    // 页面级的列表快照（见 [ScopeListSnapshot]）：这一页是二级页，点进应用详情再返回会**整页重新
    // 组合**，`remember` 里的东西全没了。没有这一步，返回后列表从空开始：先转圈、再等一趟网络，
    // 用户看到的就是「点进去出来它又刷新了」。先画出上次这一份，再让下面的 `LaunchedEffect`
    // 去后端核对——内容真变了才替换。
    //
    // 键用 `planScope`（不含目录补齐），所以目录晚到不会把记着的这一份丢掉。
    val rememberedPlans = remember(listScopeKey) { ScopeListSnapshot.get(listScopeKey).orEmpty() }
    var plans by remember(listScopeKey) { mutableStateOf(rememberedPlans) }
    var loading by remember(listScopeKey) { mutableStateOf(rememberedPlans.isEmpty()) }
    // 「本机」范围下选中的系统版本：null = 全部版本。
    //
    // 为什么是本地状态、不是 `PlanScope` 的一支：范围说的是"哪台手机"，版本只是这台手机内部再筛
    // 一层（同一台机器 `4.0.2` 与 `4.0.8` 各有各的方案，混在一份列表里只会让人问"这两条为什么
    // 版本不一样"）。所以它不进设置，换页回来就回到「全部版本」；「全部机型 / 他机」的版本细分
    // 仍在 `PlanScope.Other.build` 里，两者互不替代。
    var ownBuild by remember(listScopeKey) { mutableStateOf<CatalogBuild?>(null) }
    // 本机型号在目录里的那一行：版本胶囊的 builds 从它来。目录没回来时是 null，这一行就不画
    // （画出来也点不了）。
    val ownBuildModel: CatalogModel? = remember(catalog, profile) {
        val model = profile?.model ?: return@remember null
        catalog.firstOrNull { it.model.equals(model, ignoreCase = true) }
    }
    // 屏幕上那一份列表：本机范围按选中的版本再筛一层，其余范围原样。缓存、上传/删除后的刷新
    // 仍然读写完整的那一份（[plans]），筛选只发生在画之前 —— 否则切一次版本就要重新拉一遍网络。
    val shownPlans = remember(plans, ownBuild, resolvedScope) {
        if (resolvedScope == PlanScope.ThisPhone) plans.narrowToRomBuild(ownBuild) else plans
    }
    // The device this phone's plans were asked for; retried explicitly when the answer was empty
    // or the request did not arrive.
    var reloads by remember { mutableIntStateOf(0) }
    // 下拉刷新专用的转圈：下拉一触发就立起来，这一轮请求收尾才放下（复位在下面
    // `LaunchedEffect(profile, reloads, …)` 的 finally 里，**不能**盯 `loading`，理由见那处注释）。
    var refreshing by remember { mutableStateOf(false) }
    // True when the last request did not arrive: the list may then be the cached one, not this
    // phone's plans.
    var offline by remember { mutableStateOf(false) }
    var notice by remember { mutableStateOf<Notice?>(null) }
    // 上传/删除成功那一下也响一声，和点赞同一颗音（开关同「点赞提示音」）。
    val sound = rememberLikeSound()
    var upload by remember { mutableStateOf<UploadRequest?>(null) }
    var uploading by remember { mutableStateOf(false) }
    // Whether the community backend answered the preflight: null while it is being asked, and it is
    // what the sheet shows before the upload button is allowed to do anything.
    var reach by remember { mutableStateOf<Boolean?>(null) }
    var reaching by remember { mutableStateOf(false) }
    var pendingDelete by remember { mutableStateOf<CommunityPlan?>(null) }
    // Plans this install already liked: the button keeps its filled state, the count stays put.
    var liked by remember { mutableStateOf(setOf<Long>()) }
    // 边缘带 token 读回来的 `my_vote`（含导入的旧逐人票）是这一页点亮的真值：
    // 明确的 true/false 更新本地 liked；`null`（旧边缘 / 静态快照）保留本轮点击留下的状态。
    LaunchedEffect(plans) {
        val known = plans.filter { it.myVote != null }
        if (known.isNotEmpty()) {
            val serverLiked = known.filter { it.myVote == true }.map { it.id }.toSet()
            val unknownIds = plans.filter { it.myVote == null }.map { it.id }.toSet()
            liked = (liked.filter { it in unknownIds } + serverLiked).toSet()
        }
    }
    // The install's own identity: a token created once, plus the number the backend gave it.
    var identity by remember { mutableStateOf(Identity("")) }

    // 换了范围，列表状态本身会跟着 `listScopeKey` 重建：新范围有快照就先画快照、没有才是空表
    // + 加载中。这里只记住上一次的范围，把上一份留下的提示清掉；**不要**在这儿清列表——
    // 从应用详情返回的那一帧同样会进这个 effect，清一次就是把刚恢复的列表抹掉（"闪一下"的根源）。
    var lastScope by remember { mutableStateOf<PlanScope?>(null) }
    // 键用记忆里的 `planScope`（而非 `resolvedScope`）：目录补上计数/版本胶囊不算"换了范围"，
    // 不该因此清空列表。真正换了机型，`planScope` 必然变。
    LaunchedEffect(planScope) {
        val previous = lastScope
        lastScope = planScope
        if (previous == null || previous == planScope) return@LaunchedEffect
        // 列表本身由 `remember(listScopeKey)` 重建：换范围 = 换一份状态，初值就是新范围那份快照
        // （没有快照才是空表 + 加载中）。这里只管上一范围留下的提示，别再把刚恢复的列表清掉。
        notice = null
    }

    // 列表一变就记进这次运行的快照（返回时画的是它）。空表不记：清空是换范围的中间态，
    // 把空表写进去等于下次返回时依旧从空白开始。
    LaunchedEffect(plans, listScopeKey) {
        // 这一份进程内快照跨页面实例、但不按查看者分格：把个人票态剥掉，换号不会串票。
        if (plans.isNotEmpty()) {
            ScopeListSnapshot.put(
                listScopeKey,
                if (plans.any { it.myVote != null }) plans.map { it.copy(myVote = null) } else plans,
            )
        }
    }

    val apps = appListViewModel.apps
    val ticked = appListViewModel.selectedApps.toList()
    val uninstalledApps = apps.filter { it.isUninstalled }
    val deletedPackages = uninstalledApps.map { it.packageName }
    val tickedApps = apps.filter { it.packageName in ticked }

    val pending by settings.pendingRebootFlow.collectAsStateWithLifecycle(initialValue = emptyList())
    // A package is verified only after a tracked uninstall (or a baseline from before Canta) is
    // still absent after a later boot. Older uninstalls seed a baseline instead of counting as proven.
    val verifiedPackages = pending.filter { it.survived }.mapNotNull { it.pkg }
        .filter { it in deletedPackages }.distinct().toSet()
    val confirmed = verifiedPackages.size
    val awaitingFirstReboot = pending.count { it.baseline && !it.survived && it.pkg in deletedPackages }
    val owner = identity.owner

    /**
     * 把屏幕上这份列表写回缓存。
     *
     * 只在一个范围里写：缓存分「全机型」和「本机」两份，他机的列表从不入缓存。
     *
     * 调用点都是「真的变了」的地方——刷新拿到了新数据、本机投了一票、删掉了一条、上传后重读——
     * 而不是每次重画都写：界面上的列表和缓存必须同步，否则下次进来先画出来的是改动之前那一版，
     * 看着像回退。
     */
    val persistPlans: suspend (List<CommunityPlan>) -> Unit = { next ->
        when (resolvedScope) {
            PlanScope.All -> planCache?.writeAll(next)
            PlanScope.ThisPhone -> profile?.let { planCache?.write(it, next) }
            is PlanScope.Other -> Unit
        }
    }

    // 「本机」的机型信息（`profile`）在返回时不要重新走一遍那 5 次带延迟的轮询：读一次就够，
    // 已经读过就留给状态自己带着——从应用详情退回来的那一瞬间，顶部胶囊和 ROM 那一行得是现成的。
    // 只有真的还没读到（首启、手机刚起来）时才继续每 1.2 秒再问。
    LaunchedEffect(Unit) {
        rules = SafetyRules.bundled()
        if (appListViewModel.apps.isEmpty()) appListViewModel.loadApps()
        // The profile is read from the device, which can still be busy right after a boot: keep
        // asking instead of leaving the page without a device for the rest of the visit.
        if (profile == null) {
            repeat(PROFILE_ATTEMPTS) {
                profile = handler.deviceProfile()
                if (profile != null) return@LaunchedEffect
                delay(1_200L)
            }
        }
    }

    // The reboot check runs at every start, but a boot broadcast can be missed and the app list
    // may have been empty when it ran: asking again here is what makes "重启验证" show up.
    LaunchedEffect(apps.size) {
        if (apps.isNotEmpty()) {
            telemetry?.seedExistingUninstalls(apps)
            appListViewModel.refreshSurvivors()
        }
    }

    // Read the remembered identity first; only a phone that has never signed in asks for a number.
    LaunchedEffect(profile) {
        var current = DeviceIdentity.current(settings)
        if (!current.known) {
            repo.signIn(current.token, profile)?.let { issued ->
                settings.setIdentityUserId(issued)
                current = current.copy(userId = issued)
            }
        }
        identity = current
    }

    // The catalog is what the picker draws: one row per build, folded into models. It is asked for
    // with the plans, so opening the picker right after the page does not sit on an empty list.
    // 登录完成（identity 从未登录的那个值变成带号码的值）后重拉一次：上一次拉的时候后端还不知道
    // 这台机器跑哪一版，而登录那一下会把本机版本一起报上去、并顺手补回自己的老方案，所以必须再看一眼。
    //
    // 三条纪律，缺一条都会让「返回」看起来像在闪：
    //  1. 拉回来的是**空**就不覆盖手上这一份：后端一时没答、或者这一帧没网，凭什么把已经认出来的
    //     机型表清空（清空 → 认不出存的型号 → 顶部胶囊退回「全部机型」→ 用户说"它上面又自动选"）。
    //  2. 内容没变就不写：同一份目录重装一遍只会让下游（范围解析、胶囊行）白跑一轮。
    //  3. `catalogLoading` 只在**还没有**目录时才立起来：返回时那一份仍在手上，不该先画加载圈。
    LaunchedEffect(reloads, identity) {
        if (catalog.isEmpty()) catalogLoading = true
        val builds = repo.catalog()
        // 先判成败再谈内容：`null` 说明这一趟根本没拿到目录，而拿到的是空数组才叫「后端没有」。
        // 用 catalog 自己的判定，不用 repo 上共享的 lastError —— 并发请求会把它覆盖掉。
        catalogFailure = if (builds != null) CatalogFailureKind.None else repo.lastCatalogFailure
        catalogError = if (catalogFailure == CatalogFailureKind.Refused) repo.lastCatalogError else null
        val fresh = builds?.toCatalogModels().orEmpty()
        val snapshotSyncAt = repo.plansSnapshotSyncedAt
        if (snapshotSyncAt > 0L) catalogFetchedAt = snapshotSyncAt
        // 「这份目录是什么时候拉到的」：选择器标题右边那个「N分钟前」用它。
        //
        // **只要拉回来非空就算一次同步**，哪怕内容和手上一样 —— 那正是最有用的信息：
        // 「3 分钟前同步过，后端里就是这些」，于是"刚传的手机怎么没有"有了答案（是后端没有，
        // 不是我这份旧）。反过来，拉回来是空就**不**动这个时间：一次没答上不该把
        // 「5 小时前」洗成「刚刚」，那会让人以为数据是新的。
        if (fresh.isNotEmpty()) {
            if (fresh != catalog) catalog = fresh
            if (snapshotSyncAt == 0L) catalogFetchedAt = currentTimeMillis()
        }
        catalogLoading = false
    }

    // 键用 `planScope`（记忆里的选择）：目录补齐 `resolvedScope` 的计数不该触发重新拉取，
    // 那会让列表重画一次。真正换机型时 `planScope` 一定变。
    LaunchedEffect(profile, reloads, planScope, identity) {
        // 这一轮请求无论从哪条分支出去（包括中途 `return@LaunchedEffect`）都要把下拉转圈落下。
        // **不能**改成盯 `loading`：列表里已经有内容时 `loading = plans.isEmpty()` 始末都是 false，
        // 值没变 → 这个 effect 不会重跑 → 转圈永远停不下来，用户看到的就是「下拉半天转没反应」。
        try {
            when (val scope = resolvedScope) {
                PlanScope.All -> {
                    // 上一份先画出来再问后端：「全部机型」是默认范围，这一页永远用它打开，没缓存就等于
                    // 每次进来都要盯着加载符等一圈网络。排行和方案读的是同一份，所以两页一起受益。
                    if (plans.isEmpty()) {
                        planCache?.readAll()?.takeIf { it.isNotEmpty() }?.let { cached ->
                            plans = cached.withoutDuplicates()
                        }
                    }
                    // 盘缓存也没有时，先用离线/图床快照把列表铺出来；完整的边缘分页刷新随后继续，
                    // 不再让首屏空着等所有游标页翻完。
                    if (plans.isEmpty()) {
                        runCatching { repo.offlinePlans() }
                            .getOrNull()
                            ?.withoutDuplicates()
                            ?.takeIf { it.isNotEmpty() }
                            ?.let { cached ->
                                plans = cached
                                loading = false
                                persistPlans(cached)
                            }
                    }
                    loading = plans.isEmpty()
                    offline = false
                    var fetched: List<CommunityPlan>? = null
                    for (attempt in 0 until PLAN_ATTEMPTS) {
                        val result = repo.plansAll()
                        if (result != null) {
                            fetched = result
                            break
                        }
                        if (attempt < PLAN_ATTEMPTS - 1) delay(PLAN_RETRY_DELAYS[attempt.coerceIn(0, PLAN_RETRY_DELAYS.lastIndex)])
                    }
                    offline = fetched == null
                    // 拉不到就保持屏幕上那一份：清空等于因为一次断网把整页排行抹掉，而「后端没通」和
                    // 「社区里没有方案」在界面上长得一样，区别只剩下面那个重试提示。
                    if (fetched != null) {
                        val clean = fetched.withoutDuplicates()
                        // 内容没变就什么都不做：屏幕上已经是这一份，重写一遍只是白写一次磁盘。
                        // 有变化才换掉画面、写回缓存——这就是「没更新用缓存，更新了就加载更新」。
                        if (clean != plans) {
                            plans = clean
                            persistPlans(clean)
                        }
                    }
                    loading = false
                }

                PlanScope.ThisPhone -> {
                    val target = profile
                    if (target == null) {
                        loading = false
                        return@LaunchedEffect
                    }
                    // Whatever was cached shows immediately, so a page opened right after a reboot is
                    // not empty while the request is in flight.
                    if (plans.isEmpty()) {
                        planCache?.read(target)?.takeIf { it.isNotEmpty() }?.let { cached ->
                            plans = cached.withoutDuplicates()
                        }
                    }
                    loading = plans.isEmpty()
                    var fetched: List<CommunityPlan>? = null
                    for (attempt in 0 until PLAN_ATTEMPTS) {
                        // 「本机」= 这台手机的型号下的**所有系统版本**（与选机型 + 全部版本同一份）；
                        // 版本胶囊再收窄。以前走 `plansFor` 会只剩当前主版本那几条，比选机型少。
                        val result = repo.plansForOwnModel(target)
                        if (!result.isNullOrEmpty()) {
                            fetched = result
                            break
                        }
                        if (attempt < PLAN_ATTEMPTS - 1) delay(PLAN_RETRY_DELAYS[attempt.coerceIn(0, PLAN_RETRY_DELAYS.lastIndex)])
                    }
                    offline = fetched == null
                    // Nothing fetched keeps what is on screen — the cache is the list in that case.
                    if (fetched != null) {
                        val clean = fetched.withoutDuplicates()
                        if (clean != plans) {
                            plans = clean
                            persistPlans(clean)
                        }
                    }
                    loading = false
                }

                is PlanScope.Other -> {
                    // Another model's list is never cached: the cache belongs to this phone's own build,
                    // and a list from another model shown as "yours" after a reboot would be a lie.
                    //
                    // 只有手上是**另一台机器的旧行**时才清屏立加载中。返回时手上已经是这台机器上一份
                    // 对的列表（列表状态也正带着它的滚动位置），先清空再重画一遍正是"闪一下"。
                    if (plans.isNotEmpty() && plans.first().model != scope.model.model) {
                        plans = emptyList()
                    }
                    loading = plans.isEmpty()
                    offline = false
                    var fetched: List<CommunityPlan>? = null
                    for (attempt in 0 until PLAN_ATTEMPTS) {
                        val result = repo.plansForModel(
                            // 品牌留空：同一型号在不同批次里的 brand 会写成 Xiaomi / Redmi（K70 实测
                            // 两种都有），按目录里那一条的品牌硬筛会把同一台机器的方案筛掉几条。
                            brand = "",
                            model = scope.model.model,
                            rom = scope.build?.rom.orEmpty(),
                            romVersion = scope.build?.romVersion ?: 0,
                            romBuild = scope.build?.romBuild.orEmpty(),
                        )
                        if (result != null) {
                            fetched = result
                            break
                        }
                        if (attempt < PLAN_ATTEMPTS - 1) delay(PLAN_RETRY_DELAYS[attempt.coerceIn(0, PLAN_RETRY_DELAYS.lastIndex)])
                    }
                    offline = fetched == null
                    // 拉不到（断网/后端忙）就留着手上那份，不拿空表把它顶掉：清空之后下面那段 map 也
                    // 一样跑，列表会先空一帧再回来，看着还是闪。
                    if (fetched == null && plans.isNotEmpty()) {
                        loading = false
                        return@LaunchedEffect
                    }
                    // 内容没变就不换：返回时手上这份是从快照恢复的，后端答的还是那几条时重写一遍只是
                    // 让列表白重画（看着像又刷了一下）。变了才换，与另外两个范围同一套判断。
                    val next = fetched.orEmpty().withoutDuplicates().map { plan ->
                        // A backend without the device columns sends no model: the scope already says
                        // which phone these rows belong to, and the warning about using them needs it.
                        if (plan.model.isNotBlank()) {
                            plan
                        } else {
                            plan.copy(
                                brand = scope.model.brand,
                                model = scope.model.model,
                                marketName = scope.model.marketName,
                                rom = scope.build?.rom ?: plan.rom,
                                romVersion = scope.build?.romVersion ?: plan.romVersion,
                                romBuild = scope.build?.romBuild ?: plan.romBuild,
                            )
                        }
                    }
                    if (next != plans) plans = next
                    loading = false
                }
            }
        } finally {
            refreshing = false
        }
    }

    // What a plan may contain: everything this phone no longer has, plus whatever is ticked right
    // now. The sheet decides which of them may actually go up — only the reboot-checked ones.
    val candidates = (uninstalledApps + tickedApps).distinctBy { it.packageName }
    val noProfileHint = stringResource(Res.string.sr_no_profile)
    // The preflight: one call, short timeout, and the answer is kept so the sheet can refuse to
    // start an upload it knows cannot leave the phone. Retried from the sheet when it failed.
    val checkReach: () -> Unit = {
        if (!reaching) {
            scope.launch {
                reaching = true
                reach = repo.isReachable()
                reaching = false
            }
        }
    }
    // One way in, and the sheet is where the order of the work is stated: remove, restart, pass the
    // check, then (and only then) name the plan. The button does not pre-empt that with a question.
    // `editing` 非空 = 编辑这条已有的方案：名字/备注预填、包列表按原方案勾，提交时带 planId 更新。
    fun openUpload(editing: CommunityPlan? = null) {
        notice = null
        // profile 是委托属性，Kotlin 不做 smart cast：抄进局部变量 p，后面才能安全当非空用。
        val p = profile
        if (p == null) {
            notice = Notice(noProfileHint, error = true)
            return
        }
        fun show(plan: CommunityPlan?, existing: List<CommunityPlan>) {
            upload = UploadRequest(
                candidates = candidates,
                // Nothing is ticked by default except what passed the boot check: an unverified
                // package is listed to be explained, never to be part of the plan. Editing pre-fills
                // the original package list instead, so the user only adjusts it.
                preselected = if (plan != null) plan.packages.toSet() else verifiedPackages,
                planId = plan?.id ?: 0L,
                prefillTitle = plan?.title.orEmpty(),
                prefillNote = plan?.note.orEmpty(),
                existingPlans = existing,
            )
            // The sheet opens straight away — a probe must not make the button feel dead — and the
            // reachability check runs beside it, so a phone with no route to the backend is told
            // before it fills in a name instead of after an upload that silently does nothing.
            reach = null
            checkReach()
        }
        if (editing == null && owner.isNotEmpty()) {
            // 先列出本机自己已有的方案，交给弹窗让用户选「新建」还是「更新哪一条」。
            // 不再自动挑第一条去覆盖：同一个机型/系统版本要能同时保留多套方案。
            scope.launch {
                val own = repo.ownPlansForBuild(p, owner)
                show(null, own)
            }
            return
        }
        show(editing, listOfNotNull(editing))
    }
    // 点一下投出去，再点一下撤回——与方案详情页那一颗心同一套行为（`plan_vote` / `plan_unvote`）。
    // 两边失败都把 `liked` 退回原样：界面上的「已赞」必须和后端那一行对得上，
    // 否则退出再进来，票数会莫名其妙地多一个或少一个。
    val vote: (CommunityPlan) -> Unit = { plan ->
        val voter = owner.ifEmpty { "u-" + Random.nextLong().toString(16) }
        if (plan.id in liked) {
            liked = liked - plan.id
            scope.launch {
                val votes = repo.unvote(plan.id, voter)
                if (votes == null) {
                    liked = liked + plan.id
                } else {
                    plans = plans.map { if (it.id == plan.id) it.copy(votes = votes, myVote = false) else it }
                    persistPlans(plans)
                }
            }
        } else {
            liked = liked + plan.id
            scope.launch {
                val votes = repo.vote(plan.id, voter)
                if (votes == null) {
                    liked = liked - plan.id
                    return@launch
                }
                plans = plans.map { if (it.id == plan.id) it.copy(votes = votes, myVote = true) else it }
                // 这一票也要进缓存：不然退出再进来，先画出来的还是投票之前那一份票数。
                persistPlans(plans)
            }
        }
    }

    val ownLabel = profile?.displayModel.orEmpty()
    // One place that changes the phone on screen: the sheet and the build capsules both go
    // through it, so the list is never left showing another scope's rows for a frame.
    //
    // 现在只写设置这一处：`planScope` 由 `storedScope` 派生，清列表与"加载中"由上面那个
    // `LaunchedEffect(planScope)` 做——同一次动作只有一条写入路径，不会出现"点了没生效"或者
    // 中间拿旧数据顶着新名字的一帧。
    //
    // 比较用 `resolvedScope`：它就是当前显示的那一台（含目录补齐后的计数/版本），
    // 这样点同一台机器上的另一个版本胶囊才算"变了"。
    val pickScope: (PlanScope) -> Unit = { picked ->
        if (picked.toStoredValue() != planScope.toStoredValue()) onScopeRemember(picked.toStoredValue())
    }
    // 页面显示的那台：顶部标题、胶囊行、下拉框、空状态全用它。
    val opened = resolvedScope as? PlanScope.Other
    val allModels = resolvedScope == PlanScope.All
    // The band names whatever the list below is about. This phone keeps the wording it had; an
    // opened model says so, because a plan read here may be for a phone that is not in hand.
    val heroTitle = when {
        opened != null -> opened.model.label
        allModels -> PlanScope.All.label(ownLabel)
        showDevicePhoto -> ownLabel.ifBlank { "-" }
        else -> stringResource(Res.string.sr_this_device)
    }
    val heroSubtitle = when {
        opened != null -> stringResource(
            Res.string.sr_other_plan,
            opened.build?.versionLabel ?: stringResource(Res.string.sr_all_versions),
        )
        allModels -> stringResource(Res.string.sr_all_models)
        // 本机列表 = 这台手机型号下的**所有系统版本**，版本胶囊再筛：选中某个版本就说那个版本，
        // 没选就说「全部版本」。目录没回来（没有胶囊）时仍显示手上这台的系统号 —— 那时列表还没
        // 拿到别的版本，说的就是这台机器本身。
        else -> ownBuild?.versionLabel
            ?: if (!ownBuildModel?.builds.isNullOrEmpty()) {
                stringResource(Res.string.sr_all_versions)
            } else {
                profile?.let { romLine(it) }.orEmpty()
            }
    }
    // What the empty states and the ranking call the device: the model on screen, or "本机" when
    // the name is being kept off the page.
    val listLabel = when {
        opened != null -> opened.model.label
        allModels -> PlanScope.All.label(ownLabel)
        else -> ownLabel.ifBlank { stringResource(Res.string.sr_this_device) }
    }

    // 顶部机型照片：先不在这里显示（竖图放横带不好排），代码注释保留，以后要再开再解注释。
    /*
    val deviceModel = when {
        !showDevicePhoto || allModels -> ""
        opened != null -> opened.model.model
        else -> profile?.model.orEmpty()
    }
    var devicePhoto by remember(deviceModel) { mutableStateOf<ImageBitmap?>(null) }
    LaunchedEffect(deviceModel) {
        devicePhoto = if (deviceModel.isNotBlank()) {
            repo.deviceImage(deviceModel)?.image?.takeIf { it.isNotBlank() }
                ?.let { AvatarLoader.load(it) }
        } else null
    }
    */

    Scaffold(
        topBar = {
            // The phone is the header: its name and counters on the band, the page switch right
            // under them, and the picture of the model below the switch.
            // The switch covers the name as well as the picture: with it off the page says
            // "本机" and looks nothing up, which is the point of having the switch.
            DeviceHero(
                title = heroTitle,
                subtitle = heroSubtitle,
                // 先不显示机型照片：连灰带一起藏掉。恢复时解注释上面的加载代码，photo = devicePhoto，并把 showPhoto 换回 showDevicePhoto && !allModels。
                showPhoto = false,
                // photo = devicePhoto,
                // The name is the way to another phone: it is drawn as a capsule that says
                // "切换", and that capsule — not the whole heading — is what opens the chips.
                titleModifier = Modifier.onGloballyPositioned { guideAnchors?.deviceTitle = it.boundsInRoot() },
                onTitleClick = {
                    pickerOpen = true
                    guideAnchors?.onDeviceClicked?.invoke()
                    // The first tap answers the hint: stop breathing, and remember it across starts.
                    if (!scopeHintSeen) scope.launch { settings.setScopeHintSeen(true) }
                },
                // Breathes only while the reader has never opened the picker.
                pulseTitleHint = !scopeHintSeen,
                // No plan count on the band: the switch under it already says which tab is
                // which, and a counter there only squeezed the model's system line.
                // 「上传本机方案」的图标按钮贴着计数器：群里有人找半天没找到分享入口，因为它原来只在
                // 「本机」范围下才出现在右下角。现在它常驻顶端，任何范围下都在。
                countersLeading = {
                    // 上传本机方案：淡主色圆底 + 24dp 描边箭头，按下去缩一下（FlBarButton）。
                    // 原来那颗 20dp 的实心 FileUpload 在标题旁边太轻，很多人根本没看见这个入口。
                    FlBarButton(
                        glyph = FlGlyphs.upload,
                        contentDescription = stringResource(Res.string.plans_upload_cta),
                        onClick = { openUpload() },
                        size = 40.dp,
                        iconSize = 24.dp,
                        selected = true,
                        backgroundOverride = MaterialTheme.colorScheme.primary.copy(alpha = 0.12f),
                    )
                },
                counters = buildList {
                    // The reboot proof is this install's own: it means nothing under another model,
                    // and under "全部机型" it would be read as if the whole community were counted.
                    val pending = deletedPackages.size
                    if (pending > 0 && opened == null && !allModels) {
                        add("$confirmed/$pending" to stringResource(Res.string.sr_verified))
                        if (awaitingFirstReboot > 0) {
                            add("$awaitingFirstReboot" to stringResource(Res.string.sr_awaiting_reboot))
                        }
                    }
                    // 只留云端同步时间：机型目录从后端拉到的时间。加载中写「同步中」，还没拉到过就不画。
                    if (catalogLoading) {
                        add(stringResource(Res.string.sr_syncing) to stringResource(Res.string.sr_sync_time))
                    } else if (catalogFetchedAt > 0L) {
                        add(dataAgeText(ageNow - catalogFetchedAt) to stringResource(Res.string.sr_sync_time))
                    }
                },
                footer = {
                    // 版本行现在只说版本号：机型已经在标题胶囊里选过了。原来挤在这一行右端的
                    // 「全」和搜索，搬到切换控件右边——一行只干一件事，顶栏也就短下来。
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(end = 6.dp)
                            .onGloballyPositioned { guideAnchors?.switchRow = it.boundsInRoot() },
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        FlSegmentedControl(
                            segments = listOf(
                                // 「卸载排行」再点一下只显示本机有的包：标签跟着状态变，
                                // 否则点了没有任何反馈，用户不知道现在看的是哪一份。
                                FlSegment(
                                    "apps",
                                    if (localOnly) {
                                        stringResource(Res.string.sr_tab_apps_local)
                                    } else {
                                        "${stringResource(Res.string.safety_tab_apps)} ${apps.size}"
                                    },
                                ),
                                FlSegment("plans", "${stringResource(Res.string.safety_tab_plans)} ${shownPlans.size}"),
                            ),
                            selectedIndex = tab,
                            // 点的是已经选中的「卸载排行」：这一下不换页，切换「只看本机」。
                            onSelect = { index ->
                                if (index == 0 && tab == 0) localOnly = !localOnly else tab = index
                            },
                            // The switch is on the page band now, not on the photo: it takes the
                            // ordinary groove colours and the ordinary side inset.
                            insetHorizontal = 16.dp,
                            // 上下留白收窄一档：这一行右边多了两颗图标，整条顶栏不该跟着变高。
                            verticalPadding = 4.dp,
                            modifier = Modifier.weight(1f),
                        )
                        // 「全」：搜索要不要连介绍一起认。出厂亮着（以前是关的，那一版搜不到介绍
                        // 里的字），点一下可以退回"只搜包名和应用名"。
                        ScopeActionIcons(
                            searching = searchPackages,
                            onSearch = {
                                searchPackages = !searchPackages
                                if (!searchPackages) packageQuery = ""
                            },
                        )
                    }
                    Spacer(Modifier.height(2.dp))
                    PlanScopeBar(
                        scope = resolvedScope,
                        modifier = Modifier.onGloballyPositioned { guideAnchors?.builds = it.boundsInRoot() },
                        // The builds are capsules of their own: picking one changes the list on the
                        // spot instead of making the reader open the sheet for a value the bar can
                        // already show.
                        onSelectBuild = { build ->
                            val other = resolvedScope as? PlanScope.Other
                            if (other != null) {
                                pickScope(PlanScope.Other(other.model, build))
                            } else if (resolvedScope == PlanScope.ThisPhone) {
                                // 本机的版本胶囊只筛这一份列表：不进设置、不换范围。
                                ownBuild = build
                            }
                        },
                        // 「本机」也有这一行（本机型号在目录里的所有 build）：同一台手机各个系统
                        // 版本的方案混在一份列表里，看的人只会问"这两条为什么版本不一样"。
                        ownBuilds = ownBuildModel?.builds.orEmpty(),
                        ownBuild = ownBuild,
                    )
                },
            )
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                // 点列表空白：收起包名筛选框的焦点与输入法。
                .dismissInputOnTap(),
        ) {
            notice?.let { line ->
                Text(
                    text = line.text,
                    fontSize = 10.sp,
                    lineHeight = 13.sp,
                    color = if (line.error) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 4.dp),
                )
            }
            HorizontalDivider()
            if (searchPackages) {
                PackageSearchField(
                    query = packageQuery,
                    onQueryChange = { packageQuery = it },
                    // The list is filtered as the reader types, so leaving is one tap on the ×.
                    onClose = {
                        searchPackages = false
                        packageQuery = ""
                    },
                )
            }
            // 两格各占一页：内容自己纵向滚，横向这一档留给翻页。
            HorizontalPager(
                state = tabs,
                modifier = Modifier.weight(1f).fillMaxWidth(),
            ) { shown ->
                if (shown == 0) {
                    RankingTab(
                        plans = shownPlans,
                        loading = loading,
                        apps = apps,
                        rules = rules,
                        profile = profile,
                        deviceLabel = listLabel,
                        offline = offline,
                        query = packageQuery,
                        descriptions = searchDescriptions,
                        // 位置记忆按「哪个范围」分开存：本机、全部机型、某一台他机，三者的列表不是同一份，
                        // 共用一个键会让从应用详情返回时落到另一份列表的第 N 行。
                        page = "ranking:" + resolvedScope.memoryKey(),
                        // 「卸载排行」再点一下切出来的本机过滤（见页面顶部那个 localOnly）。
                        localOnly = localOnly,
                        onOpenApp = onOpenApp,
                        onRetry = { reloads++ },
                        onRefresh = { refreshing = true; reloads++ },
                        isRefreshing = refreshing,
                    )
                } else {
                    PlansTab(
                        plans = shownPlans,
                        loading = loading,
                        profile = profile,
                        deviceLabel = listLabel,
                        owner = owner,
                        liked = liked,
                        offline = offline,
                        widerScope = opened != null || allModels,
                        query = packageQuery,
                        page = "plans:" + resolvedScope.memoryKey(),
                        onOpenPlan = onOpenPlan,
                        onVote = vote,
                        onDelete = { pendingDelete = it },
                        onEdit = { openUpload(it) },
                        savedIds = savedPlanIds,
                        onToggleSave = togglePlanSave,
                        onRetry = { reloads++ },
                        onRefresh = { refreshing = true; reloads++ },
                        isRefreshing = refreshing,
                    )
                }
            }
        }
    }

    if (pickerOpen) {
        PlanScopeDialog(
            // 记忆里那台一定要在列表里：目录缺它（后端删了行、这一版没人上传、目录还没回来）时
            // 下拉框里也得能看见"当前选中的是这台"，而不是让用户以为选择丢了。
            models = pickerModels(catalog, openedModel),
            ownLabel = ownLabel,
            loading = catalogLoading,
            scope = resolvedScope,
            onSelect = { picked ->
                pickerOpen = false
                pickScope(picked)
            },
            onRetry = { reloads++ },
            onDismiss = { pickerOpen = false },
            // 标题右边那格「N分钟前」：这份机型目录是什么时候从后端拿到的。
            syncedAt = catalogFetchedAt,
            catalogFailure = catalogFailure,
            catalogError = catalogError,
        )
    }

    upload?.let { request ->
        UploadPlanDialog(
            candidates = request.candidates,
            preselected = request.preselected,
            profile = profile,
            verified = verifiedPackages,
            initialTitle = request.prefillTitle,
            initialNote = request.prefillNote,
            publishing = uploading,
            reachable = reach,
            checking = reaching,
            onRecheck = checkReach,
            // 「最精简」那一格按本机规则挑包：规则还没读到时它是灰的，不会凭空勾一堆。
            rules = rules,
            existingPlans = request.existingPlans,
            initialPlanId = request.planId,
            onDismiss = { if (!uploading) upload = null },
            onSubmit = { title, note, packages, targetPlanId ->
                val target = profile
                // The sheet only hands over packages that passed the boot check, so the upload is
                // a verified one by construction: there is no second way in any more.
                if (target != null && packages.isNotEmpty()) {
                    scope.launch {
                        uploading = true
                        // Preflight: only checks that the community server (Cloudflare edge) is
                        // reachable — a normal network is enough — so the upload is not attempted
                        // blind. Checking first turns a silent failure into a line that says what
                        // to do about it.
                        if (!repo.isReachable()) {
                            uploading = false
                            upload = null
                            notice = Notice(getString(Res.string.plan_upload_offline), error = true)
                            return@launch
                        }
                        // 上传方式由用户在弹窗里明确选择：0 = 新建一条（同机型/同版本允许多套），
                        // >0 = 原地更新选中的那条（票数与评论保留）。不再自动合并或删除旧方案。
                        val submitTo = targetPlanId
                        val id = repo.submit(
                            profile = target,
                            title = title,
                            note = note,
                            packages = packages,
                            rebootedAt = Clock.System.now().toString(),
                            reporter = owner,
                            owner = owner,
                            planId = submitTo,
                        )
                        uploading = false
                        upload = null
                        var written: CommunityPlan? = null
                        if (id != null) {
                            // 先本机落一条（立即显示，不等网络刷新）：旧列表里可能有缓存或
                            // 边缘返回的旧快照，这一次写入的结果必须当场出现在「我的方案」里。
                            val nowIso = Clock.System.now().toString()
                            val existing = plans.firstOrNull { it.id == id }
                                ?: request.existingPlans.firstOrNull { it.id == id }
                                ?: request.existingPlans.firstOrNull { it.id == submitTo }
                            val local = CommunityPlan(
                                id = id,
                                title = title,
                                note = note,
                                packages = packages,
                                votes = existing?.votes ?: 0,
                                comments = existing?.comments ?: 0,
                                createdAt = existing?.createdAt ?: nowIso,
                                rebootedAt = nowIso,
                                owner = owner,
                                isTest = false,
                                uploader = existing?.uploader.orEmpty(),
                                brand = target.brand,
                                model = target.model,
                                marketName = target.marketName,
                                rom = target.rom,
                                romVersion = target.romVersion,
                                romBuild = target.romBuild,
                                sdk = target.sdk,
                                myVote = existing?.myVote,
                            )
                            written = local
                            plans = (listOf(local) + plans.filterNot { it.id == id }).withoutDuplicates()
                            persistPlans(plans)
                            invalidateOwnerPlanCaches(owner)
                            notice = Notice(getString(Res.string.plan_upload_ok_detail))
                            // 结果用 toast 讲，再响一声——顶部那行小字太容易漏看。
                            platform.showMessage(getString(Res.string.plan_upload_ok))
                            sound.play()
                        } else {
                            // A call that never arrived and a call the server refused are different
                            // problems: only the first one is about the connection, and telling them
                            // apart is what keeps the line from being a generic "上传失败".
                            val reason = repo.lastError
                            val cooldownSeconds = if (reason?.startsWith("plan_upload_cooldown:") == true) {
                                reason.substringAfter(':').toLongOrNull()
                            } else {
                                null
                            }
                            notice = Notice(
                                text = when {
                                    repo.lastFailureWasNetwork ->
                                        getString(Res.string.plan_upload_failed_network)
                                    cooldownSeconds != null ->
                                        getString(Res.string.plan_upload_cooldown, formatCooldown(cooldownSeconds))
                                    reason.isNullOrBlank() ->
                                        getString(Res.string.plan_upload_fail)
                                    else ->
                                        getString(Res.string.plan_upload_fail) + " · " + reason
                                },
                                error = true,
                            )
                        }
                        // Re-read either way: a failed upload simply leaves the list as it was.
                        // 发布的是本机这一份：范围还停在「他机 / 全部机型」时，先把范围切回本机，
                        // 否则下面那句 plansFor(target) 会把屏幕上的名单换成自己的，标题却还写着
                        // 别人的机型。切范围本身会触发一次本机列表的重新读取。
                        if (resolvedScope == PlanScope.ThisPhone) {
                            // 与 ThisPhone 的首次读同一份列表：本机型号的所有系统版本，
                            // 否则刚传完一刷就少掉别的版本那几条。
                            val refreshed = repo.plansForOwnModel(target)?.withoutDuplicates()
                            if (refreshed != null) {
                                val local = written
                                // 刷新结果里已经有这条就用服务端那一行（作者名、票数、评论、myVote 都更新）；
                                // 只有刷新结果没带上它（旧缓存 / 边缘还没反映）时才用本机刚拼的那条兜底。
                                val next = if (local != null && refreshed.none { it.id == local.id }) {
                                    (listOf(local) + refreshed).withoutDuplicates()
                                } else {
                                    refreshed
                                }
                                plans = next
                                if (next.isNotEmpty()) persistPlans(next)
                            }
                        } else {
                            // 只写设置：列表清空与"加载中"由 `LaunchedEffect(planScope)` 负责。
                            onScopeRemember(PlanScope.ThisPhone.toStoredValue())
                        }
                    }
                }
            },
        )
    }

    pendingDelete?.let { plan ->
        val deleteFailed = stringResource(Res.string.sr_delete_failed)
        CantaDialog(
            onDismissRequest = { pendingDelete = null },
            title = stringResource(Res.string.sr_delete_plan),
            buttons = {
                TextButton(onClick = { pendingDelete = null }) { Text(stringResource(Res.string.cancel)) }
                Button(
                    onClick = {
                        pendingDelete = null
                        scope.launch {
                            val ok = repo.delete(plan.id, owner, identity.token)
                            // 主页「作品」与「我的方案」都缓存过这份名单，删完一起作废：否则自己
                            // 主页下次打开仍先画出这条已删方案（别人看是现拉的，所以正常）。
                            if (ok) invalidateOwnerPlanCaches(owner)
                            notice = if (ok) {
                                null
                            } else {
                                Notice(deleteFailed, error = true)
                            }
                            // Re-read the same list that is on screen: under "全部机型" that is every
                            // model's, and reloading this phone's instead would silently narrow it.
                            val refreshed = when (val current = resolvedScope) {
                                PlanScope.All -> repo.plansAll()
                                PlanScope.ThisPhone -> profile?.let { repo.plansForOwnModel(it) }
                                is PlanScope.Other -> repo.plansForModel(
                                    brand = "",
                                    model = current.model.model,
                                    rom = current.build?.rom.orEmpty(),
                                    romVersion = current.build?.romVersion ?: 0,
                                    romBuild = current.build?.romBuild.orEmpty(),
                                )
                            }
                            // 删掉的那一行也得从缓存里消失，否则下次进来会先把它画回来再刷掉。
                            // 请求没到（null）就别动缓存：那次什么都没删成，屏幕上也还是原来那一份。
                            if (refreshed != null) {
                                plans = refreshed.withoutDuplicates()
                                persistPlans(plans)
                            }
                        }
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError,
                    ),
                ) { Text(stringResource(Res.string.delete)) }
            },
        ) {
            Text(
                text = stringResource(Res.string.sr_delete_body, plan.title),
                fontSize = 12.sp,
                color = MaterialTheme.colorScheme.onSurface,
            )
        }
    }
}

/** "HyperOS 16.0.3 · Android 16", without the doubled space a stock ROM would leave behind. */
private fun romLine(profile: DeviceProfile): String {
    val romPart = romLabelOf(profile.rom, profile.romVersion, profile.romBuild)
    return if (romPart == "Android") {
        "Android ${profile.release}"
    } else {
        "$romPart · Android ${profile.release}"
    }
}

/**
 * 本机列表按一个系统版本再筛一层；[build] 为 null（「全部版本」）时原样返回。
 *
 * 尺子与 `PlanRepository.mineFor` 同一个方向，只是从"型号 + ROM 系列 + 主版本"收到"ROM + 版本号
 * + build 字符串"：
 *  * 版本号 0 表示那一条没报过版本（老客户端 / 后端没这一列），不拿它排除人；
 *  * build 为空的行留着 —— 它们分不清是哪个点更新，删掉只会让人以为那个版本没有方案。
 *
 * 这一层只影响画什么：[plans] 与缓存始终是完整那份，切胶囊不需要重新请求。
 */
private fun List<CommunityPlan>.narrowToRomBuild(build: CatalogBuild?): List<CommunityPlan> {
    build ?: return this
    return filter { plan ->
        plan.rom.equals(build.rom, ignoreCase = true) &&
            (plan.romVersion == build.romVersion || plan.romVersion == 0) &&
            (plan.romBuild.isBlank() || plan.romBuild.equals(build.romBuild, ignoreCase = true))
    }
}

/**
 * The package filter of the list under the switch: it searches what the rows are, not which phone
 * they belong to. The list filters as the reader types — there is no submit step and no separate
 * result page — so the only control next to the field is the way out.
 */
@Composable
private fun PackageSearchField(
    query: String,
    onQueryChange: (String) -> Unit,
    onClose: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 6.dp)
            .clip(RoundedCornerShape(percent = 50))
            .background(scheme.surfaceContainerHighest)
            .padding(start = 12.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = Icons.Default.Search,
            contentDescription = null,
            modifier = Modifier.size(16.dp),
            tint = scheme.onSurfaceVariant,
        )
        BasicTextField(
            value = query,
            onValueChange = onQueryChange,
            modifier = Modifier
                .weight(1f)
                .padding(start = 8.dp, top = 8.dp, bottom = 8.dp)
                .focusRequester(focus),
            textStyle = TextStyle(fontSize = 12.sp, color = scheme.onSurface),
            singleLine = true,
            cursorBrush = SolidColor(scheme.primary),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = {}),
            decorationBox = { inner ->
                if (query.isEmpty()) {
                    Text(
                        // The rows print the package under the app's name, so this is the string
                        // people already have in front of them.
                        text = stringResource(Res.string.sr_search_hint),
                        fontSize = 12.sp,
                        color = scheme.onSurfaceVariant,
                    )
                }
                inner()
            },
        )
        IconButton(onClick = onClose) {
            Icon(
                imageVector = Icons.Default.Close,
                contentDescription = stringResource(Res.string.sr_close_search),
                modifier = Modifier.size(16.dp),
                tint = scheme.onSurfaceVariant,
            )
        }
    }
}

/**
 * Packages ranked by the likes their plans got on this model and ROM version. Votes come from the
 * plans, so a package nobody put in a verified plan does not appear at all.
 */
@Composable
private fun RankingTab(
    plans: List<CommunityPlan>,
    loading: Boolean,
    apps: List<AppInfo>,
    rules: SafetyRules?,
    profile: DeviceProfile?,
    deviceLabel: String,
    offline: Boolean,
    /** Package filter from the switch bar: matched against the package name, the app's label and its description. */
    query: String = "",
    /**
     * 过滤时要不要也认介绍（名单那段说明 + 规则里的 `why`）。开关是页面顶上那颗「全」，
     * **出厂开**：关着的时候"照着介绍搜"只会得到空列表，那正是这一页以前的样子。
     */
    descriptions: Boolean = true,
    /** 位置记忆的键：这一份列表是哪个范围的（见 [rememberRememberedListState]）。 */
    page: String = "ranking",
    /**
     * True 时只列本机手机里有的包（含已卸载记录）：本机没有的包在这个列表里没有操作价值。
     *
     * 开关在页面顶部：「卸载排行」已经选中时再点它一下切换，再点一下切回全部。
     */
    localOnly: Boolean = false,
    onOpenApp: (String) -> Unit,
    onRetry: () -> Unit,
    /** 下拉刷新：重新拉这一份列表。 */
    onRefresh: () -> Unit = {},
    /** 下拉刷新转圈是否还亮着（下拉触发后立起来，列表重新拉到后放下）。 */
    isRefreshing: Boolean = false,
) {
    val ranking = remember(plans) { rankPackages(plans) }
    val byPackage = remember(apps) { apps.associateBy { it.packageName } }
    // What this phone no longer has, asked of the app list rather than of the plans: the ranking is
    // about what should go, so the rows that already went have to be told apart from the ones that
    // are still here — and that verdict belongs to this phone, not to the model the list is about.
    val removed = remember(apps) { apps.filter { it.isUninstalled }.mapTo(mutableSetOf()) { it.packageName } }
    val needle = query.trim()
    // 「只看本机」：已安装与已卸载都算本机有，从没装过的包不进这一页。
    // 过滤放在搜索之前：搜索是在这一份列表上再抽，不是换一份列表。
    val localRanking = if (localOnly) ranking.filter { it.pkg in byPackage } else ranking
    val rows = if (needle.isEmpty()) {
        localRanking
    } else {
        // A filter over the ranking keeps the vote order it was ranked in: a search narrows the
        // list, it does not re-rank it.
        //
        // 命中四样：包名、应用名、名单里那段介绍（详情页显示的就是它）、规则里那段 why。
        // 后两样受顶上那颗「全」管（出厂开着）：按"介绍里说它能删广告"去搜是这一页最常用的
        // 用法，不该先点开一个开关；想只要名字的时候再把它关掉。
        localRanking.filter { row ->
            val app = byPackage[row.pkg]
            row.pkg.contains(needle, ignoreCase = true) ||
                app?.name.orEmpty().contains(needle, ignoreCase = true) ||
                (descriptions && app?.description.orEmpty().contains(needle, ignoreCase = true)) ||
                (descriptions && rules?.ruleFor(row.pkg, profile)?.why.orEmpty().contains(needle, ignoreCase = true))
        }
    }

    // 位置带记忆（见 [rememberRememberedListState]）：点进应用详情再返回、冷启动再进来，都还停在
    // 原来那几行。裸的 `rememberLazyListState` 只能在同一个组合里活着——详情页是导航栈里的新页面，
    // 返回时这一页被重新组合，`remember` 跟着一起没了，列表从第一行开始，看上去就是「点进去返回，
    // 顺序跳到下面去了」。
    val listState = rememberRememberedListState(page = page, restore = !rememberOpenedFresh(page))
    // 双击底栏「安全规则」：这一格回顶部（与其它页同一个信号源，见 [ScrollToTopEffect]）。
    // 两格各有一个列表，各自挂一条，双击时只有正在看的那一格在组合里。
    ScrollToTopEffect(listState)
    // 过滤词变了（包名筛选）要先回顶部：换的是「这一份列表是什么」，不是滚动位置。
    LaunchedEffect(needle) {
        if (needle.isNotEmpty()) listState.scrollToItem(0)
    }

    val pullState = rememberPullToRefreshState()
    PullToRefreshBox(
        isRefreshing = isRefreshing,
        onRefresh = onRefresh,
        state = pullState,
        modifier = Modifier.fillMaxSize(),
    ) {
    when {
        loading -> Text(
            "…",
            style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.padding(12.dp),
        )
        ranking.isEmpty() -> EmptyCard(
            title = stringResource(Res.string.safety_tab_apps),
            body = stringResource(Res.string.ranking_empty, deviceLabel.ifBlank { "-" }),
            onRetry = onRetry,
            retryHint = offline,
        )
        rows.isEmpty() -> Text(
            // 「只看本机」是这一页唯一能自己把列表抽空的开关：这时候空态要说为什么，
            // 而不是继续拿搜索没命中那句话说事。
            text = if (localOnly) {
                stringResource(Res.string.sr_ranking_local_empty)
            } else {
                stringResource(Res.string.sr_no_pkg_match, needle)
            },
            fontSize = 11.sp,
            lineHeight = 15.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
        )
        else -> LazyColumn(
            modifier = Modifier.fillMaxSize(),
            state = listState,
            contentPadding = PaddingValues(vertical = 4.dp),
        ) {
            itemsIndexed(rows, key = { _, row -> row.pkg }) { _, row ->
                RankRowView(
                    rank = row,
                    app = byPackage[row.pkg],
                    // Whether it is gone is not the same question as the rules' verdict, and it is
                    // true under any scope: the phone in hand is the one that did the removing.
                    removed = row.pkg in removed,
                    onClick = { onOpenApp(row.pkg) },
                )
            }
        }
    }
    }
}

/** One ranking row: position, icon, what it is, and how much the community likes removing it. */
@Composable
private fun RankRowView(
    rank: PackageRank,
    app: AppInfo?,
    /** True when this phone no longer has the package: its package line is painted red. */
    removed: Boolean = false,
    onClick: () -> Unit = {},
) {
    // Only the package line changes colour, not the app's name: the name is how the row is read,
    // while the package name is the thing that actually went. Red on that line is the signal, and
    // it is red rather than a tint of the accent so it cannot be mistaken for the chip on the right.
    val goneColor = MaterialTheme.colorScheme.error
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 3.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RankBadge(rank)
        Spacer(Modifier.width(8.dp))
        if (app != null) AppIconImage(app, size = ROW_ICON) else Spacer(Modifier.width(ROW_ICON))
        Spacer(Modifier.width(8.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = app?.name ?: rank.pkg,
                style = MaterialTheme.typography.bodySmall,
                fontSize = 12.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = rank.pkg,
                fontFamily = FontFamily.Monospace,
                fontSize = 9.sp,
                lineHeight = 11.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                // Full strength, not a faded tint: on a list of grey package names this line is the
                // only thing saying the package is no longer on the phone.
                color = if (removed) goneColor else MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        // One number, one line: how many people marked it. How many plans it was marked in is a
        // detail for the package's own page, where there is room to read it next to the plans.
        Text(
            // A mark in this list means "this can go", not "this is good".
            text = stringResource(Res.string.ranking_marks, rank.votes),
            fontSize = 10.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
        )
        Spacer(Modifier.width(6.dp))
        app?.badgeInfo?.let { AppBadge(it) }
    }
}

/** The position of a package in the ranking. */
@Composable
private fun RankBadge(rank: PackageRank) = RankBadge(position = rank.rank)

/**
 * The position, painted differently on the podium so the top three read at a glance. Plans are
 * numbered by the same rule, so the badge is drawn from a plain position too.
 */
@Composable
private fun RankBadge(position: Int) {
    val colors = MaterialTheme.colorScheme
    val (container, content) = when (position) {
        1 -> colors.primary to colors.onPrimary
        2 -> colors.tertiary to colors.onTertiary
        3 -> colors.secondary to colors.onSecondary
        else -> colors.surfaceContainerHighest to colors.onSurfaceVariant
    }
    Box(
        modifier = Modifier
            // 三位数（排行能过 100）以前塞不进 22dp，会被裁掉：按位数给宽度，1–2 位仍是 22dp。
            .widthIn(min = 22.dp)
            .height(22.dp)
            .clip(RoundedCornerShape(6.dp))
            .background(container)
            .padding(horizontal = if (position >= 10) 4.dp else 0.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = "$position",
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold,
            color = content,
        )
    }
}

/**
 * The plans of this phone, most recommended first. Publishing is not a section of this list: it is
 * the floating button the page carries, and the dialog it opens is where the conditions live.
 */
@Composable
private fun PlansTab(
    plans: List<CommunityPlan>,
    loading: Boolean,
    profile: DeviceProfile?,
    deviceLabel: String,
    owner: String,
    liked: Set<Long>,
    offline: Boolean,
    /** True when the list is not this phone's: uploading only ever happens for the phone in hand. */
    widerScope: Boolean = false,
    /** Package filter from the switch bar: a plan is kept when it holds a package that matches. */
    query: String = "",
    /** 位置记忆的键：这一份列表是哪个范围的（见 [rememberRememberedListState]）。 */
    page: String = "plans",
    onOpenPlan: (Long) -> Unit,
    onVote: (CommunityPlan) -> Unit,
    onDelete: (CommunityPlan) -> Unit,
    /** 编辑自己上传的方案（只有 mine 的卡片会画这颗笔）。 */
    onEdit: (CommunityPlan) -> Unit = {},
    /** 收藏了的方案编号：卡片右上那颗星靠它决定实心还是空心。 */
    savedIds: Set<Long> = emptySet(),
    /** 点星：收藏 / 取消收藏。默认什么都不做（这一页不接线时不画星）。 */
    onToggleSave: (CommunityPlan) -> Unit = {},
    onRetry: () -> Unit,
    /** 下拉刷新：重新拉这一份列表。 */
    onRefresh: () -> Unit = {},
    /** 下拉刷新转圈是否还亮着（下拉触发后立起来，列表重新拉到后放下）。 */
    isRefreshing: Boolean = false,
) {
    val needle = query.trim()
    val shown = if (needle.isEmpty()) {
        plans
    } else {
        plans.filter { plan -> plan.packages.any { it.contains(needle, ignoreCase = true) } }
    }
    // 位置带记忆：点进方案详情 / 应用详情再返回，列表还停在原来那几张卡片上。这一屏尤其明显——
    // 它的分支是「加载中 → 空 → 列表」，列表本来就比别的东西晚一两帧出现，没有记忆就等于每次回来
    // 都从第一张读起（而且 `plans` 还会被重新请求换一遍）。
    //
    // 调这个 Composable 是强制的：列表处在分支里，一旦现在不是「有内容」那一支，整段列表连同它的
    // 状态会被销毁、再按新的一份重建，位置当场丢光——**这一行必须留在 `when` 前面**。
    val plansListState = rememberRememberedListState(page = page, restore = !rememberOpenedFresh(page))
    // 双击底栏「安全规则」：方案这一格也回顶部（见 [ScrollToTopEffect]）。
    ScrollToTopEffect(plansListState)
    // 过滤词变了（包名筛选）要先回顶部：换的是「这一份列表是什么」，不是滚动位置。
    LaunchedEffect(needle) {
        if (needle.isNotEmpty()) plansListState.scrollToItem(0)
    }
    val pullState = rememberPullToRefreshState()
    PullToRefreshBox(
        isRefreshing = isRefreshing,
        onRefresh = onRefresh,
        state = pullState,
        modifier = Modifier.fillMaxSize(),
    ) {
        when {
            loading -> Text(
                "…",
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(12.dp),
            )
        plans.isEmpty() -> EmptyCard(
            title = stringResource(Res.string.plans_empty_title, deviceLabel.ifBlank { "-" }),
            body = stringResource(Res.string.plans_empty_body),
            onRetry = onRetry,
            retryHint = offline,
        )
        shown.isEmpty() -> Text(
            text = stringResource(Res.string.sr_no_plan_match, needle),
            fontSize = 11.sp,
            lineHeight = 15.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
        )
        else -> Column(modifier = Modifier.fillMaxSize()) {
            // 上传入口现在跟范围无关、常驻在页面顶端，所以这一行只解释列表是谁的（以及上传的是谁的）。
            if (widerScope) {
                Text(
                    text = stringResource(Res.string.sr_all_models_note),
                    fontSize = 10.sp,
                    lineHeight = 13.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(start = 14.dp, end = 14.dp, top = 2.dp),
                )
            }
            Box(modifier = Modifier.fillMaxSize()) {
                LazyColumn(
                    state = plansListState,
                    modifier = Modifier.fillMaxSize(),
                    // The floating button and the dock hang over the foot of the list: the last card
                    // has to be able to scroll clear of both.
                    contentPadding = PaddingValues(
                        start = 12.dp,
                        end = 12.dp,
                        top = 6.dp,
                        bottom = DOCK_CLEARANCE + 56.dp,
                    ),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    itemsIndexed(shown, key = { _, plan -> plan.id }) { index, plan ->
                        PlanCard(
                            plan = plan,
                            mine = owner.isNotEmpty() && plan.owner == owner,
                            // A plan for another model is still readable, but the card has to say so: the
                            // selection it applies is this phone's, not the one it was proven on.
                            foreign = !plan.matches(profile),
                            // The position *is* the recommendation: the badge on the left says who the
                            // community trusts most, exactly like the package ranking does.
                            rank = index + 1,
                            liked = plan.id in liked,
                            saved = plan.id in savedIds,
                            onOpen = { onOpenPlan(plan.id) },
                            onVote = { onVote(plan) },
                            onDelete = { onDelete(plan) },
                            onEdit = { onEdit(plan) },
                            onToggleSave = { onToggleSave(plan) },
                        )
                    }
                }
                ListScrollIndexBar(
                    listState = plansListState,
                    totalItems = shown.size,
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }
        }
    }
}

/**
 * One plan in the community ranking: its position, its title, what it holds, who uploaded it, and
 * how much people like it. The uploader is a name here — the avatar belongs to the plan's own page,
 * where there is room for it.
 *
 * 同一张卡也是「主页作品」与「收藏 · 方案」两栏的条目（`internal` 就是为了复用）：三处读起来必须
 * 是同一个东西，否则同一条方案在不同页面像三份不同的数据。标题左边那枚「方案」标签说明这一行是
 * 什么，右上那颗星是本机收藏（只写盘，不回后端）。
 */
@Composable
internal fun PlanCard(
    plan: CommunityPlan,
    mine: Boolean,
    foreign: Boolean,
    /** 社区排名里的位置；null 表示这一份不是排名（主页作品、收藏页都用 null）。 */
    rank: Int? = null,
    liked: Boolean = false,
    saved: Boolean = false,
    /** 收藏的这一条自上次看过之后有更新：标题旁点一个小红点。 */
    updated: Boolean = false,
    onOpen: () -> Unit,
    /** 点赞这一条；null 表示这里不投票（主页、收藏页）。 */
    onVote: (() -> Unit)? = null,
    /** 删除这一条（只有自己上传的方案才有）；null 表示不给这个入口。 */
    onDelete: (() -> Unit)? = null,
    /** 编辑这一条（只有自己上传的方案才有）；null 表示不给这个入口。 */
    onEdit: (() -> Unit)? = null,
    /** 收藏 / 取消收藏；null 表示这一处不画星。 */
    onToggleSave: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    // 上传者被封了：这一条方案整个不显示（标题、正文、包数、票数全码住）。
    val bannedIds by BannedUsers.flow.collectAsState()
    val uploaderBanned = plan.owner.isNotBlank() && plan.owner.trim() in bannedIds
    if (uploaderBanned) {
        BannedPlanCard(rank = rank, modifier = modifier)
        return
    }
    val author = plan.authorName
    // 礼花的状态挂在卡片这一层而不是按钮里：画布要画到卡片**外面**去（见下面那个 Box），
    // 而卡片自己会裁切圆角，画在卡片里就等于只放一半。
    val burst = rememberLikeBurstState()

    Box(modifier = modifier.fillMaxWidth()) {
        Card(
            modifier = Modifier.fillMaxWidth().clickable(onClick = onOpen),
            colors = CardDefaults.cardColors(containerColor = colors.surfaceContainer),
            elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
            shape = RoundedCornerShape(16.dp),
        ) {
            Column(modifier = Modifier.padding(start = 12.dp, top = 10.dp, end = 8.dp, bottom = 10.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    // The rank leads: the position itself is the recommendation.
                    if (rank != null) {
                        RankBadge(position = rank)
                        Spacer(Modifier.width(8.dp))
                    }
                    // 这是什么：方案卡上立一枚「方案」标签，帖子那边立「帖子」，收藏页把两类混在一页
                    // 时读者才分得清（两栏各一张卡时也一样，标签是那一行的身份）。
                    NameTag(
                        label = stringResource(Res.string.sr_plans_label),
                        container = colors.primary.copy(alpha = 0.14f),
                        content = colors.primary,
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = plan.title,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    if (updated) {
                        Spacer(Modifier.width(6.dp))
                        UnreadDot(size = 6.dp)
                    }
                    // The test mark goes with the numbers on the right: it qualifies the plan, it is
                    // not part of its name.
                    if (plan.isTest) {
                        Spacer(Modifier.width(6.dp))
                        TestChip()
                    }
                    if (foreign) {
                        Spacer(Modifier.width(6.dp))
                        ForeignChip()
                    }
                    if (onToggleSave != null) {
                        IconButton(onClick = onToggleSave, modifier = Modifier.size(28.dp)) {
                            Icon(
                                imageVector = if (saved) Icons.Rounded.Star else Icons.Rounded.StarBorder,
                                contentDescription = stringResource(
                if (saved) Res.string.sr_unsave_a11y else Res.string.sr_save_a11y,
            ),
                                modifier = Modifier.size(16.dp),
                                tint = if (saved) colors.primary else colors.outline,
                            )
                        }
                    }
                    if (mine && onEdit != null) {
                        IconButton(onClick = onEdit, modifier = Modifier.size(28.dp)) {
                            Icon(
                                Icons.Default.Edit,
                                contentDescription = stringResource(Res.string.sr_edit_a11y),
                                modifier = Modifier.size(14.dp),
                                tint = colors.outline,
                            )
                        }
                    }
                    if (mine && onDelete != null) {
                        IconButton(onClick = onDelete, modifier = Modifier.size(28.dp)) {
                            Icon(
                                Icons.Default.Delete,
                                contentDescription = null,
                                modifier = Modifier.size(14.dp),
                                tint = colors.error,
                            )
                        }
                    }
                }
                if (plan.note.isNotEmpty()) {
                    Text(
                        text = plan.note,
                        fontSize = 11.sp,
                        lineHeight = 14.sp,
                        color = colors.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(top = 2.dp),
                    )
                }
                Row(
                    modifier = Modifier.padding(top = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    // 评论用图标 + 数字，不再写「N 评论」三个字；跟在后面的是包数、日期、作者、
                    // 机型与系统版本。
                    Icon(
                        imageVector = Icons.Rounded.Comment,
                        contentDescription = null,
                        modifier = Modifier.size(12.dp),
                        tint = colors.outline,
                    )
                    Spacer(Modifier.width(3.dp))
                    Text(
                        text = "${plan.comments}",
                        fontSize = 9.sp,
                        color = colors.outline,
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = buildString {
                            append(stringResource(Res.string.sr_plan_meta, plan.packages.size, plan.rebootedAt.take(10)))
                            if (author.isNotEmpty()) append(" · @$author")
                            val phone = plan.marketName.ifBlank { plan.model }
                            val romLabel = romLabelOf(plan.rom, plan.romVersion, plan.romBuild)
                            if (phone.isNotBlank() && romLabel.isNotBlank()) {
                                append("（$phone · $romLabel）")
                            } else if (phone.isNotBlank()) {
                                append("（$phone）")
                            } else if (romLabel.isNotBlank()) {
                                append("（$romLabel）")
                            }
                        },
                        fontSize = 9.sp,
                        color = colors.outline,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    if (onVote != null) {
                        VoteButton(votes = plan.votes, liked = liked, burst = burst, onVote = onVote)
                    }
                }
            }
        }
        // 礼花画在卡片外面。卡片自己裁 16dp 圆角，画在里面只看得见按下那一小块；
        // 这一层贴在卡片右下角、对准点赞按钮的中心，所以它飘出来的火星不会被卡片边缘切掉。
        if (onVote != null) {
            Box(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    // 卡片右内边距 8dp + 按钮半个宽约 26dp、底内边距 10dp + 半个高约 12dp。
                    .offset(x = -34.dp, y = -22.dp),
                contentAlignment = Alignment.Center,
            ) {
                LikeBurstOverlay(burst, PLAN_CARD_BURST)
            }
        }
    }
}

/**
 * 上传者已被封禁的方案：位置、一枚「已封」、几条灰条，**没有标题、没有正文、没有票数**。
 *
 * 为什么不整条从列表里删掉：列表是排名的，"第 3 名"的位置忽然空一格，读的人会以为加载漏了一条。
 * 留一张只有灰条的卡，和第 [rank] 一起说明"这一条在这里，但内容不显示"——与评论区的码住是同一套语言。
 *
 * 不可点：点开也没有内容可看。
 */
@Composable
private fun BannedPlanCard(
    rank: Int?,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    Card(
        modifier = modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = colors.surfaceContainer),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
        shape = RoundedCornerShape(16.dp),
    ) {
        Column(modifier = Modifier.padding(start = 12.dp, top = 10.dp, end = 12.dp, bottom = 10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (rank != null) {
                    RankBadge(position = rank)
                    Spacer(Modifier.width(8.dp))
                }
                NameTag(
                    label = stringResource(Res.string.sr_plans_label),
                    container = colors.primary.copy(alpha = 0.14f),
                    content = colors.primary,
                )
                Spacer(Modifier.width(8.dp))
                BannedBadge()
                Spacer(Modifier.width(8.dp))
                BannedBodySkeleton(rows = 1, modifier = Modifier.weight(1f))
            }
            BannedBodySkeleton(
                modifier = Modifier.padding(top = 8.dp),
                rows = 1,
                label = stringResource(Res.string.banned_hidden_body),
            )
        }
    }
}

/**
 * The like button: it springs and sets off the same firework as the plan's own page — one vote per
 * phone, which is what the backend counts, and a second tap takes it back.
 *
 * 礼花由卡片那一层画（[PLAN_CARD_BURST]），这里只负责放：卡片裁了 16dp 圆角，
 * 画在这个小胶囊里就等于只放半个。
 */
@Composable
private fun VoteButton(
    votes: Int,
    liked: Boolean,
    burst: LikeBurstState,
    onVote: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val scale = remember { Animatable(1f) }
    val sound = rememberLikeSound()
    val colors = MaterialTheme.colorScheme
    val content = if (liked) colors.primary else colors.onSurfaceVariant
    Row(
        modifier = Modifier
            .graphicsLayer {
                scaleX = scale.value
                scaleY = scale.value
            }
            .clickable {
                scope.launch {
                    scale.snapTo(0.86f)
                    scale.animateTo(1.14f, spring(dampingRatio = 0.38f, stiffness = 420f))
                    scale.animateTo(1f, spring(dampingRatio = 0.62f, stiffness = 300f))
                }
                // 只有「投出去」那一下放礼花、响一声；取消点赞只是回弹。
                if (!liked) {
                    scope.launch { burst.play() }
                    sound.play()
                }
                onVote()
            }
            .padding(horizontal = 4.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = Icons.Default.ThumbUp,
            contentDescription = stringResource(Res.string.plan_vote),
            modifier = Modifier.size(13.dp),
            tint = content,
        )
        Spacer(Modifier.width(4.dp))
        Text(
            text = "$votes",
            fontSize = 11.sp,
            fontWeight = FontWeight.SemiBold,
            color = content,
        )
    }
}

/**
 * The "another model" mark: the plan is readable, its device line is not this phone's, and using it
 * will not be blocked — the mark is the warning, not a lock.
 */
@Composable
private fun ForeignChip() {
    Text(
        text = stringResource(Res.string.sr_other_device),
        fontSize = 9.sp,
        lineHeight = 11.sp,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier
            .background(MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.12f), RoundedCornerShape(4.dp))
            .padding(horizontal = 5.dp, vertical = 1.dp),
    )
}

/** The "test" mark: small, unmistakably not a verified plan. */
@Composable
private fun TestChip() {
    Text(
        text = stringResource(Res.string.plan_test_chip),
        fontSize = 9.sp,
        lineHeight = 11.sp,
        color = MaterialTheme.colorScheme.tertiary,
        modifier = Modifier
            .background(MaterialTheme.colorScheme.tertiary.copy(alpha = 0.14f), RoundedCornerShape(4.dp))
            .padding(horizontal = 5.dp, vertical = 1.dp),
    )
}

/** An empty list still has to say why it is empty — and, when nothing loaded, offer another try. */
@Composable
private fun EmptyCard(
    title: String,
    body: String,
    onRetry: (() -> Unit)? = null,
    retryHint: Boolean = false,
) {
    Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 20.dp)) {
        Text(title, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
        Text(
            text = body,
            fontSize = 11.sp,
            lineHeight = 14.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 4.dp),
        )
        if (onRetry != null) {
            Text(
                text = stringResource(
                    if (retryHint) Res.string.plans_reload_failed else Res.string.plans_reload,
                ),
                fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier
                    .padding(top = 10.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .clickable(onClick = onRetry)
                    .padding(horizontal = 8.dp, vertical = 4.dp),
            )
        }
    }
}


/**
 * 这次运行里各「范围」的列表快照：键是 `PlanScope.memoryKey()`。
 *
 * 为什么需要它：安全页是二级页，点进应用详情再返回时整页会重新组合，`remember` 出来的列表
 * 跟着没了。`PlanCache` 只存「全部机型」和「本机」两份（他机的列表**故意不入盘**：那会在下次
 * 冷启动时被当成"你的"），于是「某台他机 / 某个版本」这一档每次返回都要从空白重新拉一遍——
 * 用户看到的就是「点进去出来它又刷新了」。
 *
 * 只在这一次运行里记着、不落盘：冷启动仍然从缓存 + 网络开始，语义与以前一致。条数上限很小，
 * 一个页面同时只会看一两个范围，翻多了就丢最早那一份。
 */
private fun formatCooldown(seconds: Long): String {
    val safe = seconds.coerceAtLeast(0)
    val hours = safe / 3600
    val minutes = (safe % 3600 + 59) / 60
    return when {
        hours > 0 && minutes > 0 -> "${hours}h ${minutes}m"
        hours > 0 -> "${hours}h"
        else -> "${minutes.coerceAtLeast(1)}m"
    }
}

private object ScopeListSnapshot {
    private const val LIMIT = 6
    private val byScope = mutableMapOf<String, List<CommunityPlan>>()

    fun get(key: String): List<CommunityPlan>? = byScope[key]

    fun put(key: String, plans: List<CommunityPlan>) {
        if (plans.isEmpty()) return
        if (key !in byScope && byScope.size >= LIMIT) {
            byScope.keys.firstOrNull()?.let { byScope.remove(it) }
        }
        byScope[key] = plans
    }
}
