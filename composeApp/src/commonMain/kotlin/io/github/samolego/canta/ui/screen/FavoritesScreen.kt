package io.github.samolego.canta.ui.screen

import androidx.compose.foundation.Image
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.NotificationsNone
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.samolego.canta.data.app.AppInfo
import io.github.samolego.canta.data.community.AirportSavedStore
import io.github.samolego.canta.data.community.AppSavedStore
import io.github.samolego.canta.data.community.CommunityPlan
import io.github.samolego.canta.data.community.CommunityPost
import io.github.samolego.canta.data.recommend.CommunityAirport
import io.github.samolego.canta.data.community.FavoriteKind
import io.github.samolego.canta.data.community.FavoriteMailPrefs
import io.github.samolego.canta.data.community.FavoriteUpdateStore
import io.github.samolego.canta.data.community.MAIL_PREF_AIRPORT_PREFIX
import io.github.samolego.canta.data.community.MAIL_PREF_APP_PREFIX
import io.github.samolego.canta.data.community.PlanRepository
import io.github.samolego.canta.data.community.PlanSavedStore
import io.github.samolego.canta.data.community.PostReadStore
import io.github.samolego.canta.data.community.PostStore
import io.github.samolego.canta.data.community.SharedPlan
import io.github.samolego.canta.data.community.SharedPlanSavedStore
import io.github.samolego.canta.data.community.appFavoriteVersion
import io.github.samolego.canta.data.community.favoriteVersion
import io.github.samolego.canta.ui.component.AppIconImage
import io.github.samolego.canta.ui.component.PostImageCache
import io.github.samolego.canta.ui.component.ScreenTopBar
import io.github.samolego.canta.ui.component.UnreadDot
import io.github.samolego.canta.ui.fl.FlSurfaceLevel
import io.github.samolego.canta.ui.fl.FlText
import io.github.samolego.canta.ui.fl.colorOf
import io.github.samolego.canta.generated.resources.Res
import io.github.samolego.canta.generated.resources.app_comments_heading
import io.github.samolego.canta.generated.resources.fv_apps_loading
import io.github.samolego.canta.generated.resources.fv_airports_loading
import io.github.samolego.canta.generated.resources.fv_mail_airports_section
import io.github.samolego.canta.generated.resources.fv_mail_apps_section
import io.github.samolego.canta.generated.resources.fv_mail_icon_a11y
import io.github.samolego.canta.generated.resources.fv_mail_settings_empty
import io.github.samolego.canta.generated.resources.fv_mail_settings_title
import io.github.samolego.canta.generated.resources.fv_more_airports
import io.github.samolego.canta.generated.resources.fv_more_apps
import io.github.samolego.canta.generated.resources.fv_more_plans
import io.github.samolego.canta.generated.resources.fv_more_posts
import io.github.samolego.canta.generated.resources.fv_more_shared_plans
import io.github.samolego.canta.generated.resources.fv_no_airports
import io.github.samolego.canta.generated.resources.fv_no_apps
import io.github.samolego.canta.generated.resources.fv_no_plans
import io.github.samolego.canta.generated.resources.fv_no_posts
import io.github.samolego.canta.generated.resources.fv_no_shared_plans
import io.github.samolego.canta.generated.resources.fv_plans_failed
import io.github.samolego.canta.generated.resources.fv_plans_loading
import io.github.samolego.canta.generated.resources.fv_post_counts
import io.github.samolego.canta.generated.resources.fv_post_unsaved
import io.github.samolego.canta.generated.resources.fv_posts
import io.github.samolego.canta.generated.resources.fv_posts_failed
import io.github.samolego.canta.generated.resources.fv_posts_loading
import io.github.samolego.canta.generated.resources.fv_posts_offline
import io.github.samolego.canta.generated.resources.fv_shared_plans_failed
import io.github.samolego.canta.generated.resources.fv_shared_plans_loading
import io.github.samolego.canta.generated.resources.fv_shared_plans_offline
import io.github.samolego.canta.generated.resources.share_apps_count
import io.github.samolego.canta.generated.resources.share_icon_fallback
import io.github.samolego.canta.generated.resources.fv_all_empty
import io.github.samolego.canta.generated.resources.fv_all_loading
import io.github.samolego.canta.generated.resources.fv_all_unavailable
import io.github.samolego.canta.generated.resources.fv_tab_all
import io.github.samolego.canta.generated.resources.fv_tab_airports
import io.github.samolego.canta.generated.resources.fv_tab_airports_n
import io.github.samolego.canta.generated.resources.fv_tab_apps
import io.github.samolego.canta.generated.resources.fv_tab_apps_n
import io.github.samolego.canta.generated.resources.fv_tab_plans
import io.github.samolego.canta.generated.resources.fv_tab_plans_n
import io.github.samolego.canta.generated.resources.fv_tab_posts
import io.github.samolego.canta.generated.resources.fv_tab_posts_n
import io.github.samolego.canta.generated.resources.fv_tab_shared_plans
import io.github.samolego.canta.generated.resources.fv_tab_shared_plans_n
import io.github.samolego.canta.generated.resources.fv_title
import io.github.samolego.canta.generated.resources.fv_unsave_a11y
import io.github.samolego.canta.generated.resources.fv_untitled
import kotlinx.coroutines.CancellationException
import org.jetbrains.compose.resources.stringResource

/** 一次从后端问回几条：收藏里可能存着两百条，逐个 RPC 打过去不合适，也打不完。 */
private const val FavoritesPage = 20

/** 收藏页「应用」栏的一行：包名、本机应用（名称/图标，可能找不到）、评论总数（可能没读到）。 */
private data class FavoriteAppRow(
    val packageName: String,
    val info: AppInfo?,
    val comments: Int?,
)

/** 收藏页「机场」栏的一行：编号、名称、评论总数（可能没读到）。 */
private data class FavoriteAirportRow(
    val airportId: Long,
    val name: String,
    val url: String,
    val comments: Int?,
)

/**
 * 收藏页：五种内容分栏，另有「全部」汇总栏——「方案」「帖子」「分享集」「应用」与「机场」。
 *
 * 分类栏避免将不同形态的社区条目混排；「全部」按内容类型分组一览。分享集 / 应用 / 机场的收藏编号都只在本机保存，
 * 正文、评论数通过 loader 按 ID / 包名拉取，不新增后端收藏 schema。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FavoritesScreen(
    repository: PlanRepository,
    /** 帖子那一侧的数据层；null 时「帖子」栏只说"连不上。 */
    posts: PostStore?,
    savedPlans: PlanSavedStore,
    postReads: PostReadStore,
    /** 收藏内容的更新基线：哪几条有新回复/新改动，以及用户看过没有。 */
    favoriteUpdates: FavoriteUpdateStore,
    /** 收藏的应用包名（见 [AppSavedStore]）。 */
    savedApps: AppSavedStore,
    /** 收藏的机场编号（见 [AirportSavedStore]）。 */
    savedAirports: AirportSavedStore,
    /** 收藏项（应用 / 机场）的邮件通知开关：默认开。 */
    mailPrefs: FavoriteMailPrefs,
    onOpenPlan: (Long) -> Unit,
    onOpenPost: (Long) -> Unit,
    onNavigateBack: () -> Unit,
    /** 分享集收藏 store；lead 会负责在 CantaApp 中构造并接线。 */
    savedSharedPlans: SharedPlanSavedStore? = null,
    /** 按本机收藏 ID 加载分享集；返回 null 表示加载失败，成功结果按收藏 ID 顺序显示。 */
    loadSharedPlans: (suspend (List<Long>) -> List<SharedPlan>?)? = null,
    onOpenSharedPlan: (Long) -> Unit = {},
    /** 打开一个收藏应用的详情页。 */
    onOpenApp: (String) -> Unit = {},
    /** 取消收藏应用之后调一次：上层把收藏应用同步到服务端（邮件提醒用）。 */
    onSavedAppsChanged: () -> Unit = {},
    /** 打开一个收藏的机场详情页。 */
    onOpenAirport: (Long) -> Unit = {},
    /** 取消收藏机场之后调一次：上层把收藏机场同步到服务端（邮件提醒用）。 */
    onSavedAirportsChanged: () -> Unit = {},
    /** 方案 / 帖子 / 分享集收藏变化后调一次：上层同步到服务端（重装恢复用）。 */
    onLocalFavoritesChanged: () -> Unit = {},
    /** 按包名找本机应用（名称/图标）；找不到时列表退回包名显示。 */
    lookupApp: (String) -> AppInfo? = { null },
    /** 读某个应用的评论总数（更新检测用）；null 表示这一趟没读到。 */
    loadAppCommentCount: (suspend (String) -> Int?)? = null,
    /** 按编号找机场名；找不到时列表退回 #编号。 */
    lookupAirportName: (Long) -> String? = { null },
    /** 读某个机场的评论总数（更新检测用）；null 表示这一趟没读到。 */
    loadAirportCommentCount: (suspend (Long) -> Int?)? = null,
    /** 按收藏编号加载机场详情；实现方先命中本机磁盘缓存，再查询缺失编号。 */
    loadAirportDetails: (suspend (List<Long>) -> Map<Long, CommunityAirport>?)? = null,
) {
    val scheme = MaterialTheme.colorScheme
    val sharedSavedStore = savedSharedPlans
    // 收藏页每次打开都从「全部」开始；分类仍可由用户手动切换。
    var tab by remember { mutableIntStateOf(5) }
    // 哪几条有更新：跟着 store 的版本号重算（后台检查、打开条目、取消收藏都会动它）。
    val updateRevision by favoriteUpdates.revision.collectAsStateWithLifecycle()
    val updatedPlanIds = remember(updateRevision) { favoriteUpdates.updatedIds(FavoriteKind.PLAN) }
    val updatedPostIds = remember(updateRevision) { favoriteUpdates.updatedIds(FavoriteKind.POST) }
    val updatedSharedPlanIds = remember(updateRevision) { favoriteUpdates.updatedIds(FavoriteKind.SHARED_PLAN) }
    val updatedAppKeys = remember(updateRevision) { favoriteUpdates.updatedKeys(FavoriteKind.APP) }
    val updatedAirportIds = remember(updateRevision) { favoriteUpdates.updatedIds(FavoriteKind.AIRPORT) }
    var planIds by remember { mutableStateOf(savedPlans.savedIds()) }
    var postIds by remember { mutableStateOf(postReads.savedIds()) }
    var appIds by remember { mutableStateOf(savedApps.savedPackages()) }
    /** 「应用」栏已经按哪一份收藏编号加载过：切走再切回来不重复打一轮评论请求。 */
    var loadedAppIds by remember { mutableStateOf<List<String>>(emptyList()) }
    var appRows by remember { mutableStateOf<List<FavoriteAppRow>>(emptyList()) }
    var appsLoading by remember { mutableStateOf(savedApps.savedPackages().isNotEmpty()) }
    var airportIds by remember { mutableStateOf(savedAirports.savedIds()) }
    var loadedAirportIds by remember { mutableStateOf<List<Long>>(emptyList()) }
    var airportRows by remember { mutableStateOf<List<FavoriteAirportRow>>(emptyList()) }
    var airportsLoading by remember { mutableStateOf(savedAirports.savedIds().isNotEmpty()) }
    var airportDetails by remember { mutableStateOf<Map<Long, CommunityAirport>>(emptyMap()) }
    var showMailSheet by rememberSaveable { mutableStateOf(false) }
    var sharedPlanIds by remember(savedSharedPlans) { mutableStateOf(savedSharedPlans?.savedIds().orEmpty()) }
    var planRows by remember { mutableStateOf<List<CommunityPlan>>(emptyList()) }
    var postRows by remember { mutableStateOf<List<CommunityPost>>(emptyList()) }
    var sharedPlanRows by remember { mutableStateOf<List<SharedPlan>>(emptyList()) }
    var planLoading by remember { mutableStateOf(savedPlans.savedIds().isNotEmpty()) }
    var postLoading by remember { mutableStateOf(postReads.savedIds().isNotEmpty() && posts != null) }
    var sharedPlansLoading by remember(savedSharedPlans) {
        mutableStateOf(savedSharedPlans != null && loadSharedPlans != null && savedSharedPlans.savedIds().isNotEmpty())
    }
    var sharedPlansFailed by remember { mutableStateOf(false) }
    var sharedPlansReload by remember { mutableIntStateOf(0) }
    var firstResume by remember { mutableStateOf(true) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        sharedPlanIds = savedSharedPlans?.savedIds().orEmpty()
        // 在应用详情页取消收藏再返回：这一栏要跟着去掉那一条。
        appIds = savedApps.savedPackages()
        airportIds = savedAirports.savedIds()
        if (firstResume) firstResume = false else sharedPlansReload++
    }

    // 方案：编号变了就重问这一批（收藏 / 取消收藏都走这里）。
    LaunchedEffect(planIds, tab) {
        if (planIds.isEmpty()) {
            planRows = emptyList()
            planLoading = false
        } else {
            planLoading = planRows.isEmpty() || (tab == 5 && planRows.size < planIds.size)
            val ids = if (tab == 5) planIds else planIds.take(FavoritesPage)
            planRows = ids.mapNotNull { id -> repository.planById(id) }
            planLoading = false
        }
    }
    LaunchedEffect(postIds, tab) {
        val store = posts
        if (store == null || postIds.isEmpty()) {
            postRows = emptyList()
            postLoading = false
        } else {
            postLoading = postRows.isEmpty() || (tab == 5 && postRows.size < postIds.size)
            val ids = if (tab == 5) postIds else postIds.take(FavoritesPage)
            postRows = ids.mapNotNull { id -> store.get(id)?.post }
            postLoading = false
        }
    }
    // 这几条已经拉到了：把它们记进「收藏更新」这一份，第一条只建基线不亮红点，
    // 之后的消息/正文变化由这里（或后台检查）与基线比出来。
    LaunchedEffect(planRows) {
        planRows.forEach { plan ->
            favoriteUpdates.observe(FavoriteKind.PLAN, plan.id, plan.favoriteVersion())
        }
    }
    LaunchedEffect(postRows) {
        postRows.forEach { post ->
            favoriteUpdates.observe(FavoriteKind.POST, post.id, post.favoriteVersion())
        }
    }
    LaunchedEffect(sharedPlanRows) {
        sharedPlanRows.forEach { plan ->
            favoriteUpdates.observe(FavoriteKind.SHARED_PLAN, plan.id, plan.favoriteVersion())
        }
    }
    // 应用的评论数没有整表快照：切到「应用」栏时再把这几个收藏各读一次评论线程；
    // 读不到的不写基线。已经按同一份收藏编号加载过就不再重打（切走再切回来不重复请求），
    // 这次没读到的评论数沿用上一次的，不让一行「读不到」把已有数字盖掉。
    LaunchedEffect(appIds, tab) {
        if (tab != 3 && tab != 5) return@LaunchedEffect
        val ids = if (tab == 5) appIds else appIds.take(FavoritesPage)
        if (ids == loadedAppIds) return@LaunchedEffect
        if (ids.isEmpty()) {
            appRows = emptyList()
            appsLoading = false
            loadedAppIds = emptyList()
            return@LaunchedEffect
        }
        appsLoading = appRows.isEmpty() || (tab == 5 && appRows.size < appIds.size)
        val previous = appRows.associateBy { it.packageName }
        val rows = ids.map { packageName ->
            val info = lookupApp(packageName)
            val fresh = if (tab == 5) null else loadAppCommentCount?.let { loader ->
                try {
                    loader(packageName)
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    null
                }
            }
            FavoriteAppRow(packageName, info, fresh ?: previous[packageName]?.comments)
        }
        appRows = rows
        loadedAppIds = ids
        appsLoading = false
    }
    LaunchedEffect(appRows) {
        appRows.forEach { row ->
            row.comments?.let { favoriteUpdates.observe(FavoriteKind.APP, row.packageName, appFavoriteVersion(it)) }
        }
    }
    // 收藏页从机场列表缓存按收藏 ID 补齐名称和官网链接；本机没有的编号才定向查询。
    LaunchedEffect(airportIds, tab) {
        if (tab != 4 && tab != 5) return@LaunchedEffect
        val ids = if (tab == 5) airportIds else airportIds.take(FavoritesPage)
        if (ids.isEmpty()) {
            airportRows = emptyList()
            airportsLoading = false
            loadedAirportIds = emptyList()
            return@LaunchedEffect
        }
        airportsLoading = airportRows.isEmpty() || (tab == 5 && airportRows.size < airportIds.size)
        val missingIds = ids.filterNot { id -> id in airportDetails || id in checkedAirportDetailIds }
        if (missingIds.isNotEmpty() && loadAirportDetails != null) {
            val loaded = try {
                loadAirportDetails.invoke(missingIds)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                null
            }
            if (loaded != null) {
                airportDetails = airportDetails + loaded
                checkedAirportDetailIds = checkedAirportDetailIds + missingIds
            }
        }
        val previous = airportRows.associateBy { it.airportId }
        val rows = ids.map { id ->
            val name = lookupAirportName(id)?.takeIf { it.isNotBlank() }
                ?: airportDetails[id]?.name?.takeIf { it.isNotBlank() }
                ?: "#$id"
            val url = airportDetails[id]?.url?.takeIf { it.isNotBlank() }.orEmpty()
            val fresh = if (tab == 5) null else loadAirportCommentCount?.let { loader ->
                try {
                    loader(id)
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    null
                }
            }
            FavoriteAirportRow(id, name, url, fresh ?: previous[id]?.comments)
        }
        airportRows = rows
        loadedAirportIds = ids
        airportsLoading = false
    }
    LaunchedEffect(airportRows) {
        airportRows.forEach { row ->
            row.comments?.let { favoriteUpdates.observe(FavoriteKind.AIRPORT, row.airportId, appFavoriteVersion(it)) }
        }
    }

    val currentSharedPlansLoader by rememberUpdatedState(loadSharedPlans)
    val visibleSharedPlanRows = sharedPlanRows.filter { it.id in sharedPlanIds }
    LaunchedEffect(sharedPlanIds, savedSharedPlans, sharedPlansReload, tab) {
        val loader = currentSharedPlansLoader
        if (sharedSavedStore == null || loader == null || sharedPlanIds.isEmpty()) {
            sharedPlanRows = emptyList()
            sharedPlansFailed = false
            sharedPlansLoading = false
        } else {
            sharedPlansLoading = true
            val ids = if (tab == 5) sharedPlanIds else sharedPlanIds.take(FavoritesPage)
            val loaded = runCatching { loader(ids) }.getOrNull()
            sharedPlansFailed = loaded == null
            sharedPlanRows = loaded.orEmpty()
                .filter { it.id in ids }
                .sortedBy { sharedPlanIds.indexOf(it.id) }
            sharedPlansLoading = false
        }
    }

    var notice by remember { mutableStateOf<String?>(null) }

    Scaffold(
        topBar = {
            ScreenTopBar(
                title = stringResource(Res.string.fv_title),
                onNavigateBack = onNavigateBack,
                actions = {
                    IconButton(onClick = { showMailSheet = true }) {
                        Icon(
                            imageVector = Icons.Default.NotificationsNone,
                            contentDescription = stringResource(Res.string.fv_mail_icon_a11y),
                            tint = MaterialTheme.colorScheme.onSurface,
                        )
                    }
                },
            )
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .background(scheme.surfaceContainerLowest),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 14.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                FavoritesPill(
                    label = stringResource(Res.string.fv_tab_all),
                    selected = tab == 5,
                    onClick = { tab = 5 },
                )
                FavoritesPill(
                    label = if (planIds.isEmpty()) stringResource(Res.string.fv_tab_plans)
                    else stringResource(Res.string.fv_tab_plans_n, planIds.size),
                    selected = tab == 0,
                    onClick = { tab = 0 },
                    showDot = updatedPlanIds.isNotEmpty(),
                )
                FavoritesPill(
                    label = if (postIds.isEmpty()) stringResource(Res.string.fv_tab_posts)
                    else stringResource(Res.string.fv_tab_posts_n, postIds.size),
                    selected = tab == 1,
                    onClick = { tab = 1 },
                    showDot = updatedPostIds.isNotEmpty(),
                )
                FavoritesPill(
                    label = if (sharedPlanIds.isEmpty()) stringResource(Res.string.fv_tab_shared_plans)
                    else stringResource(Res.string.fv_tab_shared_plans_n, sharedPlanIds.size),
                    selected = tab == 2,
                    onClick = { tab = 2 },
                    showDot = updatedSharedPlanIds.isNotEmpty(),
                )
                FavoritesPill(
                    label = if (appIds.isEmpty()) stringResource(Res.string.fv_tab_apps)
                    else stringResource(Res.string.fv_tab_apps_n, appIds.size),
                    selected = tab == 3,
                    onClick = { tab = 3 },
                    showDot = updatedAppKeys.isNotEmpty(),
                )
                FavoritesPill(
                    label = if (airportIds.isEmpty()) stringResource(Res.string.fv_tab_airports)
                    else stringResource(Res.string.fv_tab_airports_n, airportIds.size),
                    selected = tab == 4,
                    onClick = { tab = 4 },
                    showDot = updatedAirportIds.isNotEmpty(),
                )
            }
            notice?.let { line ->
                Text(
                    text = line,
                    style = FlText.caption2,
                    color = scheme.outline,
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 2.dp),
                )
            }
            when (tab) {
                0 -> LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(start = 12.dp, end = 12.dp, bottom = 24.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    when {
                        planIds.isEmpty() -> item("plans-empty") {
                            FavoritesEmpty(stringResource(Res.string.fv_no_plans))
                        }
                        planRows.isEmpty() && planLoading -> item("plans-loading") {
                            FavoritesEmpty(stringResource(Res.string.fv_plans_loading))
                        }
                        planRows.isEmpty() -> item("plans-unreadable") {
                            FavoritesEmpty(stringResource(Res.string.fv_plans_failed))
                        }
                        else -> {
                            items(planRows, key = { plan -> "fav-plan-${plan.id}" }) { plan ->
                                PlanCard(
                                    plan = plan,
                                    mine = false,
                                    foreign = false,
                                    saved = true,
                                    updated = plan.id in updatedPlanIds,
                                    onOpen = {
                                        favoriteUpdates.acknowledge(
                                            FavoriteKind.PLAN,
                                            plan.id,
                                            plan.favoriteVersion(),
                                        )
                                        onOpenPlan(plan.id)
                                    },
                                    onToggleSave = {
                                        val stillSaved = savedPlans.toggleSaved(plan.id)
                                        if (!stillSaved) favoriteUpdates.forget(FavoriteKind.PLAN, plan.id)
                                        planIds = savedPlans.savedIds()
                                        onLocalFavoritesChanged()
                                    },
                                )
                            }
                            if (planIds.size > planRows.size) {
                                item("plans-more") {
                                    FavoritesEmpty(
                                        stringResource(
                Res.string.fv_more_plans,
                planIds.size - planRows.size,
                FavoritesPage,
            ),
                                    )
                                }
                            }
                        }
                    }
                }
                1 -> LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(start = 12.dp, end = 12.dp, bottom = 24.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    when {
                        posts == null -> item("posts-offline") {
                            FavoritesEmpty(stringResource(Res.string.fv_posts_offline))
                        }
                        postIds.isEmpty() -> item("posts-empty") {
                            FavoritesEmpty(stringResource(Res.string.fv_no_posts))
                        }
                        postRows.isEmpty() && postLoading -> item("posts-loading") {
                            FavoritesEmpty(stringResource(Res.string.fv_posts_loading))
                        }
                        postRows.isEmpty() -> item("posts-unreadable") {
                            FavoritesEmpty(stringResource(Res.string.fv_posts_failed))
                        }
                        else -> {
                            items(postRows, key = { post -> "fav-post-${post.id}" }) { post ->
                                val postUnsaved = stringResource(Res.string.fv_post_unsaved)
                                FavoritePostCard(
                                    post = post,
                                    updated = post.id in updatedPostIds,
                                    onOpen = {
                                        favoriteUpdates.acknowledge(
                                            FavoriteKind.POST,
                                            post.id,
                                            post.favoriteVersion(),
                                        )
                                        onOpenPost(post.id)
                                    },
                                    onToggleSave = {
                                        val stillSaved = postReads.toggleSaved(post.id)
                                        if (!stillSaved) favoriteUpdates.forget(FavoriteKind.POST, post.id)
                                        postIds = postReads.savedIds()
                                        notice = postUnsaved
                                        onLocalFavoritesChanged()
                                    },
                                )
                            }
                            if (postIds.size > postRows.size) {
                                item("posts-more") {
                                    FavoritesEmpty(
                                        stringResource(
                Res.string.fv_more_posts,
                postIds.size - postRows.size,
                FavoritesPage,
            ),
                                    )
                                }
                            }
                        }
                    }
                }
                2 -> LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(start = 12.dp, end = 12.dp, bottom = 24.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    when {
                        sharedSavedStore == null -> item("shared-plans-offline") {
                            FavoritesEmpty(stringResource(Res.string.fv_shared_plans_offline))
                        }
                        sharedPlanIds.isEmpty() -> item("shared-plans-empty") {
                            FavoritesEmpty(stringResource(Res.string.fv_no_shared_plans))
                        }
                        currentSharedPlansLoader == null -> item("shared-plans-offline") {
                            FavoritesEmpty(stringResource(Res.string.fv_shared_plans_offline))
                        }
                        visibleSharedPlanRows.isEmpty() && sharedPlansLoading -> item("shared-plans-loading") {
                            FavoritesEmpty(stringResource(Res.string.fv_shared_plans_loading))
                        }
                        visibleSharedPlanRows.isEmpty() && sharedPlansFailed -> item("shared-plans-failed") {
                            FavoritesEmpty(stringResource(Res.string.fv_shared_plans_failed))
                        }
                        visibleSharedPlanRows.isEmpty() -> item("shared-plans-unreadable") {
                            FavoritesEmpty(stringResource(Res.string.fv_shared_plans_failed))
                        }
                        else -> {
                            items(visibleSharedPlanRows, key = { plan -> "fav-shared-plan-${plan.id}" }) { plan ->
                                FavoriteSharedPlanCard(
                                    plan = plan,
                                    updated = plan.id in updatedSharedPlanIds,
                                    onOpen = {
                                        favoriteUpdates.acknowledge(
                                            FavoriteKind.SHARED_PLAN,
                                            plan.id,
                                            plan.favoriteVersion(),
                                        )
                                        onOpenSharedPlan(plan.id)
                                    },
                                    onToggleSave = {
                                        val stillSaved = sharedSavedStore?.toggleSaved(plan.id)
                                        if (stillSaved == false) {
                                            favoriteUpdates.forget(FavoriteKind.SHARED_PLAN, plan.id)
                                        }
                                        sharedPlanIds = sharedSavedStore?.savedIds().orEmpty()
                                        onLocalFavoritesChanged()
                                    },
                                )
                            }
                            if (sharedPlanIds.size > sharedPlanRows.size) {
                                item("shared-plans-more") {
                                    FavoritesEmpty(
                                        stringResource(
                                            Res.string.fv_more_shared_plans,
                                            sharedPlanIds.size - sharedPlanRows.size,
                                            FavoritesPage,
                                        ),
                                    )
                                }
                            }
                        }
                    }
                }
                3 -> LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(start = 12.dp, end = 12.dp, bottom = 24.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    when {
                        appIds.isEmpty() -> item("apps-empty") {
                            FavoritesEmpty(stringResource(Res.string.fv_no_apps))
                        }
                        appRows.isEmpty() && appsLoading -> item("apps-loading") {
                            FavoritesEmpty(stringResource(Res.string.fv_apps_loading))
                        }
                        else -> {
                            items(appRows, key = { row -> "fav-app-${row.packageName}" }) { row ->
                                FavoriteAppCard(
                                    row = row,
                                    updated = row.packageName in updatedAppKeys,
                                    onOpen = {
                                        favoriteUpdates.acknowledge(
                                            FavoriteKind.APP,
                                            row.packageName,
                                            row.comments?.let { appFavoriteVersion(it) },
                                        )
                                        onOpenApp(row.packageName)
                                    },
                                    onToggleSave = {
                                        val stillSaved = savedApps.toggleSaved(row.packageName)
                                        if (!stillSaved) {
                                            favoriteUpdates.forget(FavoriteKind.APP, row.packageName)
                                        }
                                        appIds = savedApps.savedPackages()
                                        onSavedAppsChanged()
                                    },
                                )
                            }
                            if (appIds.size > appRows.size) {
                                item("apps-more") {
                                    FavoritesEmpty(
                                        stringResource(
                                            Res.string.fv_more_apps,
                                            appIds.size - appRows.size,
                                            FavoritesPage,
                                        ),
                                    )
                                }
                            }
                        }
                    }
                }
                4 -> LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(start = 12.dp, end = 12.dp, bottom = 24.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    when {
                        airportIds.isEmpty() -> item("airports-empty") {
                            FavoritesEmpty(stringResource(Res.string.fv_no_airports))
                        }
                        airportRows.isEmpty() && airportsLoading -> item("airports-loading") {
                            FavoritesEmpty(stringResource(Res.string.fv_airports_loading))
                        }
                        else -> {
                            items(airportRows, key = { row -> "fav-airport-${row.airportId}" }) { row ->
                                FavoriteAirportCard(
                                    row = row,
                                    updated = row.airportId in updatedAirportIds,
                                    onOpen = {
                                        favoriteUpdates.acknowledge(
                                            FavoriteKind.AIRPORT,
                                            row.airportId,
                                            row.comments?.let { appFavoriteVersion(it) },
                                        )
                                        onOpenAirport(row.airportId)
                                    },
                                    onToggleSave = {
                                        val stillSaved = savedAirports.toggleSaved(row.airportId)
                                        if (!stillSaved) {
                                            favoriteUpdates.forget(FavoriteKind.AIRPORT, row.airportId)
                                        }
                                        airportIds = savedAirports.savedIds()
                                        onSavedAirportsChanged()
                                    },
                                )
                            }
                            if (airportIds.size > airportRows.size) {
                                item("airports-more") {
                                    FavoritesEmpty(
                                        stringResource(
                                            Res.string.fv_more_airports,
                                            airportIds.size - airportRows.size,
                                            FavoritesPage,
                                        ),
                                    )
                                }
                            }
                        }
                    }
                }
                else -> LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(start = 12.dp, end = 12.dp, bottom = 24.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    val allIdsEmpty = planIds.isEmpty() && postIds.isEmpty() && sharedPlanIds.isEmpty() && appIds.isEmpty() && airportIds.isEmpty()
                    val allLoading = planLoading || postLoading || appsLoading || airportsLoading || sharedPlansLoading
                    val visibleCount = planRows.size + postRows.size + visibleSharedPlanRows.size + appRows.size + airportRows.size
                    val savedCount = planIds.size + postIds.size + sharedPlanIds.size + appIds.size + airportIds.size
                    if (allIdsEmpty) {
                        item("all-empty") { FavoritesEmpty(stringResource(Res.string.fv_all_empty)) }
                    }
                    if (planRows.isNotEmpty()) {
                        item("all-plans-title") { FavoriteSectionTitle(stringResource(Res.string.fv_tab_plans_n, planRows.size)) }
                        items(planRows, key = { "all-plan-${it.id}" }) { plan ->
                            PlanCard(
                                plan = plan, mine = false, foreign = false, saved = true,
                                updated = plan.id in updatedPlanIds,
                                onOpen = {
                                    favoriteUpdates.acknowledge(FavoriteKind.PLAN, plan.id, plan.favoriteVersion())
                                    onOpenPlan(plan.id)
                                },
                                onToggleSave = {
                                    if (!savedPlans.toggleSaved(plan.id)) favoriteUpdates.forget(FavoriteKind.PLAN, plan.id)
                                    planIds = savedPlans.savedIds()
                                    onLocalFavoritesChanged()
                                },
                            )
                        }
                    }
                    if (postRows.isNotEmpty()) {
                        item("all-posts-title") { FavoriteSectionTitle(stringResource(Res.string.fv_tab_posts_n, postRows.size)) }
                        items(postRows, key = { "all-post-${it.id}" }) { post ->
                            FavoritePostCard(
                                post = post, updated = post.id in updatedPostIds,
                                onOpen = {
                                    favoriteUpdates.acknowledge(FavoriteKind.POST, post.id, post.favoriteVersion())
                                    onOpenPost(post.id)
                                },
                                onToggleSave = {
                                    if (!postReads.toggleSaved(post.id)) favoriteUpdates.forget(FavoriteKind.POST, post.id)
                                    postIds = postReads.savedIds()
                                    onLocalFavoritesChanged()
                                },
                            )
                        }
                    }
                    if (visibleSharedPlanRows.isNotEmpty()) {
                        item("all-shared-title") { FavoriteSectionTitle(stringResource(Res.string.fv_tab_shared_plans_n, visibleSharedPlanRows.size)) }
                        items(visibleSharedPlanRows, key = { "all-shared-${it.id}" }) { plan ->
                            FavoriteSharedPlanCard(
                                plan = plan, updated = plan.id in updatedSharedPlanIds,
                                onOpen = {
                                    favoriteUpdates.acknowledge(FavoriteKind.SHARED_PLAN, plan.id, plan.favoriteVersion())
                                    onOpenSharedPlan(plan.id)
                                },
                                onToggleSave = {
                                    if (sharedSavedStore?.toggleSaved(plan.id) == false) favoriteUpdates.forget(FavoriteKind.SHARED_PLAN, plan.id)
                                    sharedPlanIds = sharedSavedStore?.savedIds().orEmpty()
                                    onLocalFavoritesChanged()
                                },
                            )
                        }
                    }
                    if (appRows.isNotEmpty()) {
                        item("all-apps-title") { FavoriteSectionTitle(stringResource(Res.string.fv_tab_apps_n, appRows.size)) }
                        items(appRows, key = { "all-app-${it.packageName}" }) { row ->
                            FavoriteAppCard(
                                row = row, updated = row.packageName in updatedAppKeys,
                                onOpen = {
                                    favoriteUpdates.acknowledge(
                                        FavoriteKind.APP,
                                        row.packageName,
                                        row.comments?.let { appFavoriteVersion(it) },
                                    )
                                    onOpenApp(row.packageName)
                                },
                                onToggleSave = {
                                    if (!savedApps.toggleSaved(row.packageName)) favoriteUpdates.forget(FavoriteKind.APP, row.packageName)
                                    appIds = savedApps.savedPackages()
                                    onSavedAppsChanged()
                                },
                            )
                        }
                    }
                    if (airportRows.isNotEmpty()) {
                        item("all-airports-title") { FavoriteSectionTitle(stringResource(Res.string.fv_tab_airports_n, airportRows.size)) }
                        items(airportRows, key = { "all-airport-${it.airportId}" }) { row ->
                            FavoriteAirportCard(
                                row = row, updated = row.airportId in updatedAirportIds,
                                onOpen = {
                                    favoriteUpdates.acknowledge(
                                        FavoriteKind.AIRPORT,
                                        row.airportId,
                                        row.comments?.let { appFavoriteVersion(it) },
                                    )
                                    onOpenAirport(row.airportId)
                                },
                                onToggleSave = {
                                    if (!savedAirports.toggleSaved(row.airportId)) favoriteUpdates.forget(FavoriteKind.AIRPORT, row.airportId)
                                    airportIds = savedAirports.savedIds()
                                    onSavedAirportsChanged()
                                },
                            )
                        }
                    }
                    if (allLoading) {
                        item("all-loading") { FavoritesEmpty(stringResource(Res.string.fv_all_loading)) }
                    } else if (savedCount > visibleCount) {
                        item("all-unavailable") { FavoritesEmpty(stringResource(Res.string.fv_all_unavailable)) }
                    }
                }
            }
        }
    }

    // 右上角铃铛：哪些收藏要通过邮件收新评论提醒（默认全开）；上弹面板，开关直接落盘并重新同步服务端。
    if (showMailSheet) {
        ModalBottomSheet(onDismissRequest = { showMailSheet = false }) {
            var prefsTick by remember { mutableIntStateOf(0) }
            val appList = savedApps.savedPackages()
            val airportList = savedAirports.savedIds()
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp)
                    .padding(bottom = 28.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    text = stringResource(Res.string.fv_mail_settings_title),
                    style = FlText.title3,
                    color = scheme.onSurface,
                )
                Text(
                    text = stringResource(Res.string.fv_mail_settings_empty),
                    style = FlText.caption2,
                    color = scheme.onSurfaceVariant,
                )
                if (appList.isNotEmpty()) {
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = stringResource(Res.string.fv_mail_apps_section),
                        style = FlText.caption1.copy(fontWeight = FontWeight.SemiBold),
                        color = scheme.onSurfaceVariant,
                    )
                    appList.forEach { pkg ->
                        val key = "$MAIL_PREF_APP_PREFIX$pkg"
                        val checked = remember(prefsTick, key) { mailPrefs.isEnabled(key) }
                        MailToggleRow(
                            label = lookupApp(pkg)?.name?.takeIf { it.isNotBlank() } ?: pkg,
                            checked = checked,
                            onCheckedChange = { enabled ->
                                mailPrefs.setEnabled(key, enabled)
                                prefsTick++
                                onSavedAppsChanged()
                            },
                        )
                    }
                }
                if (airportList.isNotEmpty()) {
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = stringResource(Res.string.fv_mail_airports_section),
                        style = FlText.caption1.copy(fontWeight = FontWeight.SemiBold),
                        color = scheme.onSurfaceVariant,
                    )
                    airportList.forEach { id ->
                        val key = "$MAIL_PREF_AIRPORT_PREFIX$id"
                        val checked = remember(prefsTick, key) { mailPrefs.isEnabled(key) }
                        MailToggleRow(
                            label = lookupAirportName(id)?.takeIf { it.isNotBlank() } ?: "#$id",
                            checked = checked,
                            onCheckedChange = { enabled ->
                                mailPrefs.setEnabled(key, enabled)
                                prefsTick++
                                onSavedAirportsChanged()
                            },
                        )
                    }
                }
            }
        }
    }
}

/** 一栏的选择：选中填主色，未选中是抬起一层的底色；[showDot] 表示这一栏里有更新。 */
@Composable
private fun FavoritesPill(label: String, selected: Boolean, onClick: () -> Unit, showDot: Boolean = false) {
    val scheme = MaterialTheme.colorScheme
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(percent = 50))
            .background(if (selected) scheme.primary else FlSurfaceLevel.Page.raised.colorOf(scheme))
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            style = FlText.caption1.copy(fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal),
            color = if (selected) scheme.onPrimary else scheme.onSurfaceVariant,
        )
        if (showDot) {
            Spacer(Modifier.width(5.dp))
            UnreadDot(size = 6.dp)
        }
    }
}

/** 「全部」页签里的分类标题。 */
@Composable
private fun FavoriteSectionTitle(text: String) {
    Text(
        text = text,
        style = FlText.caption1.copy(fontWeight = FontWeight.SemiBold),
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.fillMaxWidth().padding(start = 4.dp, top = 12.dp, bottom = 2.dp),
    )
}

/** 空态那一行：整宽一句灰字。 */
@Composable
private fun FavoritesEmpty(text: String) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 28.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            style = FlText.footnote,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/** 分享集收藏卡：封面优先使用已有分享封面，否则复用应用图标拼图。 */
@Composable
private fun FavoriteSharedPlanCard(
    plan: SharedPlan,
    updated: Boolean,
    onOpen: () -> Unit,
    onToggleSave: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    var coverBitmap by remember(plan.id, plan.coverImage) { mutableStateOf<ImageBitmap?>(null) }
    LaunchedEffect(plan.id, plan.coverImage) {
        val address = plan.coverImage
        coverBitmap = if (address.startsWith("http://") || address.startsWith("https://")) {
            PostImageCache.load(address)
        } else {
            null
        }
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(FlSurfaceLevel.Page.raised.colorOf(scheme))
            .clickable(onClick = onOpen)
            .padding(start = 10.dp, top = 10.dp, end = 8.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(68.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(scheme.surfaceContainerHigh),
            contentAlignment = Alignment.Center,
        ) {
            if (coverBitmap != null) {
                Image(
                    bitmap = coverBitmap!!,
                    contentDescription = null,
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.Crop,
                )
            } else {
                SharePlanIconCollage(
                    apps = plan.apps.take(4),
                    fallback = stringResource(Res.string.share_icon_fallback),
                    cell = 27.dp,
                )
            }
        }
        Spacer(Modifier.width(10.dp))
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = plan.title.ifBlank { stringResource(Res.string.fv_untitled) },
                    style = FlText.footnote.copy(fontWeight = FontWeight.SemiBold),
                    color = scheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                if (updated) {
                    Spacer(Modifier.width(6.dp))
                    UnreadDot(size = 6.dp)
                }
            }
            Text(
                text = plan.summary.ifBlank { plan.model.ifBlank { plan.rom } },
                style = FlText.caption2,
                color = scheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = buildString {
                    append(stringResource(Res.string.share_apps_count, plan.appCount))
                    if (plan.author.isNotBlank()) append(" · @${plan.author}")
                },
                style = FlText.caption2,
                color = scheme.outline,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Box(
            modifier = Modifier
                .size(32.dp)
                .clip(RoundedCornerShape(percent = 50))
                .clickable(onClick = onToggleSave),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = Icons.Rounded.Star,
                contentDescription = stringResource(Res.string.fv_unsave_a11y),
                modifier = Modifier.size(18.dp),
                tint = scheme.primary,
            )
        }
    }
}

/** 收藏里的一条应用：图标 + 名称（找不到本机应用时退回包名）+ 评论数 + 取消收藏。 */
@Composable
private fun FavoriteAppCard(
    row: FavoriteAppRow,
    updated: Boolean,
    onOpen: () -> Unit,
    onToggleSave: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(FlSurfaceLevel.Page.raised.colorOf(scheme))
            .clickable(onClick = onOpen)
            .padding(start = 12.dp, top = 10.dp, end = 8.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val info = row.info
        if (info != null) {
            AppIconImage(info, size = 40.dp)
        } else {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(scheme.surfaceContainerHigh),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = row.packageName.take(1).uppercase(),
                    style = FlText.footnote.copy(fontWeight = FontWeight.SemiBold),
                    color = scheme.onSurfaceVariant,
                )
            }
        }
        Spacer(Modifier.width(10.dp))
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = info?.name?.takeIf { it.isNotBlank() } ?: row.packageName,
                    style = FlText.footnote.copy(fontWeight = FontWeight.SemiBold),
                    color = scheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                if (updated) {
                    Spacer(Modifier.width(6.dp))
                    UnreadDot(size = 6.dp)
                }
            }
            Text(
                text = row.packageName,
                style = FlText.caption2,
                color = scheme.outline,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            row.comments?.let { count ->
                Text(
                    text = stringResource(Res.string.app_comments_heading, count),
                    style = FlText.caption2,
                    color = scheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        Box(
            modifier = Modifier
                .size(28.dp)
                .clip(RoundedCornerShape(percent = 50))
                .clickable(onClick = onToggleSave),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = Icons.Rounded.Star,
                contentDescription = stringResource(Res.string.fv_unsave_a11y),
                modifier = Modifier.size(16.dp),
                tint = scheme.primary,
            )
        }
    }
}

/**
 * 收藏里的一条帖子：一张自己的小卡，因为帖子卡的样式在 `PostsSection` 里是私有的，
 * 而这里只需要「标题 + 摘要 + 回复数 + 取消收藏」这几样。
 */
@Composable
private fun FavoritePostCard(post: CommunityPost, updated: Boolean, onOpen: () -> Unit, onToggleSave: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(FlSurfaceLevel.Page.raised.colorOf(scheme))
            .clickable(onClick = onOpen)
            .padding(start = 12.dp, top = 10.dp, end = 8.dp, bottom = 10.dp),
        verticalAlignment = Alignment.Top,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = stringResource(Res.string.fv_posts),
                    fontSize = 10.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = scheme.primary,
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .background(scheme.primary.copy(alpha = 0.14f))
                        .padding(horizontal = 5.dp, vertical = 1.dp),
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = post.title.ifBlank { stringResource(Res.string.fv_untitled) },
                    style = FlText.footnote.copy(fontWeight = FontWeight.SemiBold),
                    color = scheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                if (updated) {
                    Spacer(Modifier.width(6.dp))
                    UnreadDot(size = 6.dp)
                }
            }
            if (post.excerpt.isNotBlank()) {
                Spacer(Modifier.height(3.dp))
                Text(
                    text = post.excerpt,
                    style = FlText.caption2,
                    color = scheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Spacer(Modifier.height(4.dp))
            Text(
                text = buildString {
                    append(stringResource(Res.string.fv_post_counts, post.comments, post.likes))
                    if (post.author.isNotBlank()) append(" · @${post.author}")
                },
                style = FlText.caption2,
                color = scheme.outline,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Box(
            modifier = Modifier
                .size(28.dp)
                .clip(RoundedCornerShape(percent = 50))
                .clickable(onClick = onToggleSave),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = Icons.Rounded.Star,
                contentDescription = stringResource(Res.string.fv_unsave_a11y),
                modifier = Modifier.size(16.dp),
                tint = scheme.primary,
            )
        }
    }
}

/** 收藏里的一条机场：名称 + 编号 + 评论数 + 取消收藏。 */
@Composable
private fun FavoriteAirportCard(
    row: FavoriteAirportRow,
    updated: Boolean,
    onOpen: () -> Unit,
    onToggleSave: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val uriHandler = LocalUriHandler.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(FlSurfaceLevel.Page.raised.colorOf(scheme))
            .clickable(onClick = onOpen)
            .padding(start = 12.dp, top = 10.dp, end = 8.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = row.name,
                    style = FlText.footnote.copy(fontWeight = FontWeight.SemiBold),
                    color = scheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                if (updated) {
                    Spacer(Modifier.width(6.dp))
                    UnreadDot(size = 6.dp)
                }
            }
            Text(
                text = "#${row.airportId}",
                style = FlText.caption2,
                color = scheme.outline,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (row.url.isNotBlank()) {
                Text(
                    text = row.url,
                    style = FlText.caption2,
                    color = scheme.primary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.clickable {
                        runCatching { uriHandler.openUri(row.url) }
                    },
                )
            }
            row.comments?.let { count ->
                Text(
                    text = stringResource(Res.string.app_comments_heading, count),
                    style = FlText.caption2,
                    color = scheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        Box(
            modifier = Modifier
                .size(28.dp)
                .clip(RoundedCornerShape(percent = 50))
                .clickable(onClick = onToggleSave),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = Icons.Rounded.Star,
                contentDescription = stringResource(Res.string.fv_unsave_a11y),
                modifier = Modifier.size(16.dp),
                tint = scheme.primary,
            )
        }
    }
}

/** 通知设置面板里的一行：收藏项名字 + 邮件开关。 */
@Composable
private fun MailToggleRow(label: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            style = FlText.footnote,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        Spacer(Modifier.width(8.dp))
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}
