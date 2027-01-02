package io.github.samolego.canta.ui.screen

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.animateIntAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import io.github.samolego.canta.core.CantaPlatform
import io.github.samolego.canta.data.community.AmbassadorOverview
import io.github.samolego.canta.data.community.PromotionAmbassadorStore
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.samolego.canta.data.community.TitleGrantRecord
import io.github.samolego.canta.data.community.TitleItem
import io.github.samolego.canta.data.community.TitleLeaderboard
import io.github.samolego.canta.data.community.TitleLeaderboardEntry
import io.github.samolego.canta.data.community.TitleScoreWeights
import io.github.samolego.canta.data.community.TitleSheet
import io.github.samolego.canta.data.community.TitleStore
import io.github.samolego.canta.data.community.UserTitle
import io.github.samolego.canta.data.community.consumeNewTitleUnlocks
import io.github.samolego.canta.generated.resources.Res
import io.github.samolego.canta.generated.resources.pi_close
import io.github.samolego.canta.generated.resources.ts_auto_note
import io.github.samolego.canta.generated.resources.ts_backend_none
import io.github.samolego.canta.generated.resources.ts_coverage
import io.github.samolego.canta.generated.resources.ts_earned_n
import io.github.samolego.canta.generated.resources.ts_have
import io.github.samolego.canta.generated.resources.ts_hero_kicker
import io.github.samolego.canta.generated.resources.ts_hero_subtitle
import io.github.samolego.canta.generated.resources.ts_intro
import io.github.samolego.canta.generated.resources.ts_load_failed
import io.github.samolego.canta.generated.resources.ts_loading
import io.github.samolego.canta.generated.resources.ts_no_identity
import io.github.samolego.canta.generated.resources.ts_not_have
import io.github.samolego.canta.generated.resources.ts_no_recent_grants
import io.github.samolego.canta.generated.resources.ts_progress_label
import io.github.samolego.canta.generated.resources.ts_recent_grants
import io.github.samolego.canta.generated.resources.ts_recent_subtitle
import io.github.samolego.canta.generated.resources.ts_rank_airport_comments
import io.github.samolego.canta.generated.resources.ts_rank_app_comments
import io.github.samolego.canta.generated.resources.ts_rank_comments
import io.github.samolego.canta.generated.resources.ts_rank_description_fixes
import io.github.samolego.canta.generated.resources.ts_rank_feedback
import io.github.samolego.canta.generated.resources.ts_rank_group_content
import io.github.samolego.canta.generated.resources.ts_rank_group_community
import io.github.samolego.canta.generated.resources.ts_rank_group_fixes
import io.github.samolego.canta.generated.resources.ts_rank_group_support
import io.github.samolego.canta.generated.resources.ts_rank_legacy_comments
import io.github.samolego.canta.generated.resources.ts_rank_legacy_fixes
import io.github.samolego.canta.generated.resources.ts_rank_level_fixes
import io.github.samolego.canta.generated.resources.ts_rank_package_additions
import io.github.samolego.canta.generated.resources.ts_rank_plan_comments
import io.github.samolego.canta.generated.resources.ts_rank_post_replies
import io.github.samolego.canta.generated.resources.ts_rank_recommend_comments
import io.github.samolego.canta.generated.resources.ts_rank_recommendations
import io.github.samolego.canta.generated.resources.ts_rank_shared_plans
import io.github.samolego.canta.generated.resources.ts_rank_empty
import io.github.samolego.canta.generated.resources.ts_rank_failed
import io.github.samolego.canta.generated.resources.ts_rank_fixes
import io.github.samolego.canta.generated.resources.ts_rank_loading
import io.github.samolego.canta.generated.resources.ts_rank_people
import io.github.samolego.canta.generated.resources.ts_rank_plans
import io.github.samolego.canta.generated.resources.ts_rank_points_unit
import io.github.samolego.canta.generated.resources.ts_rank_posts
import io.github.samolego.canta.generated.resources.ts_rank_sponsors
import io.github.samolego.canta.generated.resources.ts_rank_subtitle
import io.github.samolego.canta.generated.resources.ts_rank_title
import io.github.samolego.canta.generated.resources.ts_rank_you
import io.github.samolego.canta.generated.resources.ts_rank_not_listed
import io.github.samolego.canta.generated.resources.ts_rank_rank_n
import io.github.samolego.canta.generated.resources.ts_rank_zero_hint
import io.github.samolego.canta.generated.resources.ts_rank_name_hint
import io.github.samolego.canta.generated.resources.ts_rank_details
import io.github.samolego.canta.generated.resources.ts_rank_detail_title
import io.github.samolego.canta.generated.resources.ts_rank_detail_rule
import io.github.samolego.canta.generated.resources.ts_rank_count
import io.github.samolego.canta.generated.resources.ts_rank_weight
import io.github.samolego.canta.generated.resources.ts_rank_subtotal
import io.github.samolego.canta.generated.resources.ts_rank_outside
import io.github.samolego.canta.generated.resources.ts_rank_unavailable
import io.github.samolego.canta.generated.resources.ts_rank_score
import io.github.samolego.canta.generated.resources.ts_section_auto
import io.github.samolego.canta.generated.resources.ts_section_manual
import io.github.samolego.canta.generated.resources.ts_ambassador_tab
import io.github.samolego.canta.generated.resources.ts_ambassador_title
import io.github.samolego.canta.generated.resources.ts_tab_rank
import io.github.samolego.canta.generated.resources.ts_tab_titles
import io.github.samolego.canta.generated.resources.ts_title
import io.github.samolego.canta.ui.component.ScreenTopBar
import io.github.samolego.canta.ui.component.TitleChip
import io.github.samolego.canta.ui.component.TitleUnlockOverlay
import io.github.samolego.canta.ui.component.UserAvatar
import io.github.samolego.canta.ui.component.personAvatarUrl
import io.github.samolego.canta.ui.component.titleColorOf
import io.github.samolego.canta.ui.component.titleMutedColor
import io.github.samolego.canta.ui.fl.FlSegment
import io.github.samolego.canta.ui.fl.FlSegmentedControl
import io.github.samolego.canta.ui.fl.isDark
import kotlinx.coroutines.delay
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource
import kotlin.math.roundToInt

private enum class TitlesTab { Collection, Ambassador, Ranking, Recent }

/**
 * 称号页：称号图鉴、收集进度和社区贡献排行榜。
 *
 * 页面只读取后端 `titles_for` 的目录/判定结果；视觉上使用 Compose 原生弹簧、渐变、数字滚动和
 * 进度动画，风格对齐项目的液态玻璃卡片。
 */
@Composable
fun TitlesScreen(
    store: TitleStore?,
    owner: String,
    viewer: String,
    onNavigateBack: () -> Unit,
    onOpenProfile: (String) -> Unit = {},
    ambassadorStore: PromotionAmbassadorStore? = null,
    platform: CantaPlatform? = null,
) {
    val cachedSheet = remember(owner, store) { store?.cachedTitles(owner) }
    var sheet by remember(owner, store) { mutableStateOf<TitleSheet?>(cachedSheet) }
    var loading by remember(owner, store) { mutableStateOf(cachedSheet == null) }
    var failed by remember(owner, store) { mutableStateOf(false) }
    var selectedTab by remember { mutableStateOf(TitlesTab.Collection) }
    val cachedLeaderboard = remember(store, viewer) { store?.cachedLeaderboard(viewer) }
    var leaderboard by remember(store, viewer) { mutableStateOf<TitleLeaderboard?>(cachedLeaderboard) }
    var leaderboardLoading by remember(store, viewer) { mutableStateOf(false) }
    var leaderboardFailed by remember(store, viewer) { mutableStateOf(false) }
    var leaderboardLoaded by remember(store, viewer) { mutableStateOf(false) }
    var pendingUnlocks by remember(owner) { mutableStateOf<List<TitleItem>>(emptyList()) }
    var detailOpen by remember(store, viewer) { mutableStateOf(false) }
    var ambassador by remember(ambassadorStore, viewer) { mutableStateOf<AmbassadorOverview?>(null) }
    var ambassadorLoading by remember(ambassadorStore, viewer) { mutableStateOf(false) }
    var ambassadorFailed by remember(ambassadorStore, viewer) { mutableStateOf(false) }
    var ambassadorRefresh by remember(ambassadorStore, viewer) { mutableStateOf(0) }
    var rulesOpen by remember(ambassadorStore) { mutableStateOf(false) }
    var submitOpen by remember(ambassadorStore, viewer) { mutableStateOf(false) }
    var selectedAmbassadorLevel by remember(ambassadorStore) { mutableStateOf<Int?>(null) }

    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { ambassadorRefresh += 1 }

    LaunchedEffect(store, owner, selectedTab == TitlesTab.Collection, ambassadorRefresh) {
        if (selectedTab != TitlesTab.Collection) return@LaunchedEffect
        loading = sheet == null
        failed = false
        val cached = store?.cachedTitles(owner)
        if (cached != null) {
            val unlocked = consumeNewTitleUnlocks(owner, cached)
            if (unlocked.isNotEmpty()) pendingUnlocks = (pendingUnlocks + unlocked).distinctBy { it.key }
        }
        val fresh = store?.titlesFor(owner)
        if (fresh != null) {
            sheet = fresh
            val unlocked = consumeNewTitleUnlocks(owner, fresh)
            if (unlocked.isNotEmpty()) pendingUnlocks = (pendingUnlocks + unlocked).distinctBy { it.key }
        }
        failed = fresh == null && sheet == null
        loading = false
    }

    LaunchedEffect(selectedTab, ambassadorStore, viewer, ambassadorRefresh, submitOpen) {
        if (selectedTab == TitlesTab.Ambassador && !submitOpen) {
            ambassadorLoading = true
            ambassadorFailed = false
            try {
                val fresh = ambassadorStore?.overview()
                if (fresh != null) ambassador = fresh
                ambassadorFailed = fresh == null
            } finally {
                ambassadorLoading = false
            }
        }
    }

    LaunchedEffect(selectedTab != TitlesTab.Collection && selectedTab != TitlesTab.Ambassador, store, viewer) {
        if (selectedTab != TitlesTab.Collection && selectedTab != TitlesTab.Ambassador && !leaderboardLoaded) {
            leaderboardLoading = leaderboard == null
            leaderboardFailed = false
            val fresh = store?.leaderboard(viewer)
            leaderboardLoaded = fresh != null
            if (fresh != null) leaderboard = fresh
            leaderboardFailed = fresh == null && leaderboard == null
            leaderboardLoading = false
        }
    }

    val allItems = sheet?.items.orEmpty()
    val promotionKeys = setOf("promotion_ambassador_l1", "promotion_ambassador_l2", "promotion_ambassador_l3")
    val auto = allItems.filter { it.key != "staff" && it.key !in promotionKeys }
    val promotion = allItems.filter { it.key in promotionKeys }
    val manual = allItems.filter { it.key == "staff" }
    val tabPosition by animateFloatAsState(
        targetValue = selectedTab.ordinal.toFloat(),
        animationSpec = tween(durationMillis = 280, easing = FastOutSlowInEasing),
        label = "titles-tab-position",
    )

    Scaffold(
        topBar = { ScreenTopBar(title = stringResource(Res.string.ts_title), onNavigateBack = onNavigateBack) },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
        ) {
            FlSegmentedControl(
                segments = listOf(
                    FlSegment("collection", stringResource(Res.string.ts_tab_titles)),
                    FlSegment("ambassador", stringResource(Res.string.ts_ambassador_tab)),
                    FlSegment("ranking", stringResource(Res.string.ts_tab_rank)),
                    FlSegment("recent", stringResource(Res.string.ts_recent_grants)),
                ),
                selectedIndex = selectedTab.ordinal,
                onSelect = { index -> selectedTab = TitlesTab.entries[index] },
                position = tabPosition,
                insetHorizontal = 16.dp,
                verticalPadding = 4.dp,
            )
            AnimatedContent(
                targetState = selectedTab,
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                transitionSpec = {
                    val forward = targetState.ordinal > initialState.ordinal
                    (slideInHorizontally(tween(260)) { if (forward) it / 4 else -it / 4 } + fadeIn(tween(220)))
                        .togetherWith(
                            slideOutHorizontally(tween(190)) { if (forward) -it / 4 else it / 4 } + fadeOut(tween(150)),
                        )
                },
                label = "titles-tab-content",
            ) { tab ->
                when (tab) {
                    TitlesTab.Collection -> TitlesCollectionTab(
                        store = store,
                        sheet = sheet,
                        loading = loading,
                        failed = failed,
                        owner = owner,
                        auto = auto,
                        promotion = promotion,
                        manual = manual,
                    )

                    TitlesTab.Ambassador -> PromotionAmbassadorTab(
                        overview = ambassador,
                        loading = ambassadorLoading,
                        failed = ambassadorFailed,
                        functionMissing = ambassadorStore?.functionMissing == true,
                        hasIdentity = viewer.isNotBlank(),
                        canSubmit = ambassadorStore != null && platform != null,
                        onRules = { rulesOpen = true },
                        onLevel = { selectedAmbassadorLevel = it },
                        onSubmit = { submitOpen = true },
                        onRefresh = { ambassadorRefresh += 1 },
                        onOpenProfile = onOpenProfile,
                        onOpenPost = { platform?.openUrl(it) },
                    )

                    TitlesTab.Ranking -> TitlesRankingTab(
                        leaderboard = leaderboard,
                        loading = leaderboardLoading,
                        failed = leaderboardFailed,
                        hasIdentity = viewer.isNotBlank(),
                        onOpenEntry = { entry ->
                            if (entry.owner == viewer.trim()) detailOpen = true
                            else if (entry.owner.isNotBlank()) onOpenProfile(entry.owner)
                        },
                    )

                    TitlesTab.Recent -> TitlesRecentGrantsTab(
                        leaderboard = leaderboard,
                        loading = leaderboardLoading,
                        failed = leaderboardFailed,
                        onOpenProfile = onOpenProfile,
                    )
                }
            }
        }
    }
    if (pendingUnlocks.isNotEmpty()) {
        TitleUnlockOverlay(titles = pendingUnlocks, onDismiss = { pendingUnlocks = emptyList() })
    }
    val board = leaderboard
    val me = board?.me
    if (detailOpen && board != null && me != null) {
        RankingScoreDialog(me, board.weights, rankingStatus(me, board.items.size)) {
            detailOpen = false
        }
    }
    if (rulesOpen) {
        AmbassadorRulesSheet(ambassador?.rules.orEmpty()) { rulesOpen = false }
    }
    if (selectedAmbassadorLevel != null) {
        AmbassadorLevelSheet(selectedAmbassadorLevel ?: 1, ambassador?.rules.orEmpty()) { selectedAmbassadorLevel = null }
    }
    if (submitOpen && ambassadorStore != null && platform != null && viewer.isNotBlank()) {
        AmbassadorSubmitSheet(
            store = ambassadorStore,
            platform = platform,
            onDismiss = { submitOpen = false },
            onSubmitted = {
                submitOpen = false
                ambassadorRefresh += 1
                selectedTab = TitlesTab.Ambassador
            },
        )
    }
}

@Composable
private fun TitlesCollectionTab(
    store: TitleStore?,
    sheet: TitleSheet?,
    loading: Boolean,
    failed: Boolean,
    owner: String,
    auto: List<TitleItem>,
    promotion: List<TitleItem>,
    manual: List<TitleItem>,
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(top = 6.dp, bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        item(key = "hero") { TitlesHero(sheet = sheet, ownerMissing = owner.isEmpty()) }
        item(key = "note") { TitlesNote() }

        if (loading && sheet == null) {
            item(key = "loading") { StateCard(stringResource(Res.string.ts_loading), isError = false) }
        } else if (failed && sheet == null) {
            item(key = "failed") {
                val text = if (store?.functionMissing == true) {
                    stringResource(Res.string.ts_backend_none)
                } else {
                    stringResource(Res.string.ts_load_failed)
                }
                StateCard(text, isError = true)
            }
        }

        if (auto.isNotEmpty()) {
            item(key = "auto-head") { SectionHead(stringResource(Res.string.ts_section_auto), auto.size) }
            itemsIndexed(auto, key = { _, title -> title.key }) { index, title ->
                AnimatedTitleCard(title = title, sheet = sheet, index = index)
            }
        }
        if (promotion.isNotEmpty()) {
            item(key = "promotion-head") { SectionHead(stringResource(Res.string.ts_ambassador_title), promotion.size) }
            itemsIndexed(promotion, key = { _, title -> title.key }) { index, title ->
                AnimatedTitleCard(title = title, sheet = sheet, index = index + auto.size)
            }
        }
        if (manual.isNotEmpty()) {
            item(key = "manual-head") { SectionHead(stringResource(Res.string.ts_section_manual), manual.size) }
            itemsIndexed(manual, key = { _, title -> title.key }) { index, title ->
                AnimatedTitleCard(title = title, sheet = sheet, index = index + auto.size)
            }
        }
    }
}

@Composable
private fun TitlesRankingTab(
    leaderboard: TitleLeaderboard?,
    loading: Boolean,
    failed: Boolean,
    onOpenEntry: (TitleLeaderboardEntry) -> Unit,
    hasIdentity: Boolean,
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(top = 6.dp, bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        item(key = "rank-head") { RankingHero(total = leaderboard?.total ?: 0) }
        if (leaderboard != null) {
            item(key = "own-ranking") {
                val me = leaderboard.me
                if (me != null) {
                    OwnRankingCard(me, rankingStatus(me, leaderboard.items.size)) { onOpenEntry(me) }
                } else {
                    StateCard(
                        stringResource(if (hasIdentity) Res.string.ts_rank_unavailable else Res.string.ts_no_identity),
                        isError = false,
                    )
                }
            }
        }

        if (loading && leaderboard == null) {
            item(key = "rank-loading") { StateCard(stringResource(Res.string.ts_rank_loading), isError = false) }
        } else if (failed && leaderboard == null) {
            item(key = "rank-failed") { StateCard(stringResource(Res.string.ts_rank_failed), isError = true) }
        } else {
            val items = leaderboard?.items.orEmpty()
            if (items.isEmpty()) {
                item(key = "rank-empty") { StateCard(stringResource(Res.string.ts_rank_empty), isError = false) }
            } else {
                item(key = "podium") { Podium(items.take(3), onOpenEntry) }
                items(items.drop(3), key = { it.owner.ifBlank { it.name } }) { entry ->
                    RankingRow(entry = entry, topScore = items.first().score.coerceAtLeast(1), onClick = { onOpenEntry(entry) })
                }
            }
        }
    }
}

@Composable
private fun TitlesHero(sheet: TitleSheet?, ownerMissing: Boolean) {
    val scheme = MaterialTheme.colorScheme
    val earned = sheet?.earned?.size ?: 0
    val total = sheet?.items?.size ?: 0
    val fraction = if (total > 0) earned.toFloat() / total.toFloat() else 0f
    val animatedFraction by animateFloatAsState(
        targetValue = fraction.coerceIn(0f, 1f),
        animationSpec = tween(durationMillis = 820, easing = FastOutSlowInEasing),
        label = "title-hero-progress",
    )
    val shape = RoundedCornerShape(28.dp)
    val background = Brush.linearGradient(
        colors = listOf(
            scheme.primary,
            if (scheme.isDark) Color(0xFF5B4B9A) else Color(0xFF7C6BE8),
            scheme.tertiary,
        ),
    )
    Box(
        modifier = Modifier
            .padding(horizontal = 16.dp)
            .fillMaxWidth()
            .clip(shape)
            .background(background)
            .border(1.dp, Color.White.copy(alpha = 0.24f), shape),
    ) {
        Canvas(Modifier.matchParentSize()) {
            drawCircle(
                color = Color.White.copy(alpha = 0.10f),
                radius = size.minDimension * 0.62f,
                center = Offset(size.width * 0.95f, size.height * 0.06f),
            )
            drawCircle(
                color = Color.White.copy(alpha = 0.07f),
                radius = size.minDimension * 0.40f,
                center = Offset(size.width * 0.08f, size.height * 0.98f),
            )
        }
        Row(
            modifier = Modifier.fillMaxWidth().padding(20.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(
                    text = stringResource(Res.string.ts_hero_kicker),
                    style = MaterialTheme.typography.labelSmall.copy(letterSpacing = 1.4.sp),
                    color = Color.White.copy(alpha = 0.78f),
                    fontWeight = FontWeight.SemiBold,
                )
                Spacer(Modifier.height(8.dp))
                Row(verticalAlignment = Alignment.Bottom) {
                    RollingNumber(
                        value = earned,
                        style = MaterialTheme.typography.displaySmall.copy(fontSize = 48.sp),
                        color = Color.White,
                    )
                    Text(
                        text = " / $total",
                        style = MaterialTheme.typography.titleMedium,
                        color = Color.White.copy(alpha = 0.72f),
                        modifier = Modifier.padding(bottom = 8.dp),
                    )
                }
                Text(
                    text = stringResource(Res.string.ts_progress_label),
                    style = MaterialTheme.typography.labelMedium,
                    color = Color.White.copy(alpha = 0.82f),
                )
                Spacer(Modifier.height(7.dp))
                Text(
                    text = stringResource(Res.string.ts_hero_subtitle),
                    style = MaterialTheme.typography.bodySmall,
                    color = Color.White.copy(alpha = 0.84f),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                if (ownerMissing) {
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = stringResource(Res.string.ts_no_identity),
                        style = MaterialTheme.typography.labelSmall,
                        color = Color.White.copy(alpha = 0.70f),
                    )
                }
            }
            Spacer(Modifier.width(12.dp))
            Box(modifier = Modifier.size(82.dp), contentAlignment = Alignment.Center) {
                Canvas(Modifier.fillMaxSize()) {
                    val stroke = 8.dp.toPx()
                    drawArc(
                        color = Color.White.copy(alpha = 0.20f),
                        startAngle = -90f,
                        sweepAngle = 360f,
                        useCenter = false,
                        style = Stroke(stroke, cap = StrokeCap.Round),
                    )
                    if (animatedFraction > 0f) {
                        drawArc(
                            color = Color.White,
                            startAngle = -90f,
                            sweepAngle = 360f * animatedFraction,
                            useCenter = false,
                            style = Stroke(stroke, cap = StrokeCap.Round),
                        )
                    }
                }
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        text = "${(animatedFraction * 100f).roundToInt()}%",
                        style = MaterialTheme.typography.titleLarge,
                        color = Color.White,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(
                        text = stringResource(Res.string.ts_earned_n, earned, total),
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 8.sp),
                        color = Color.White.copy(alpha = 0.78f),
                        maxLines = 1,
                    )
                }
            }
        }
    }
}

@Composable
private fun TitlesNote() {
    val scheme = MaterialTheme.colorScheme
    Column(
        modifier = Modifier
            .padding(horizontal = 16.dp)
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .background(scheme.surfaceContainerLow.copy(alpha = 0.72f))
            .border(1.dp, scheme.outlineVariant.copy(alpha = 0.35f), RoundedCornerShape(20.dp))
            .padding(horizontal = 14.dp, vertical = 12.dp),
    ) {
        Text(
            text = stringResource(Res.string.ts_intro),
            style = MaterialTheme.typography.bodySmall,
            color = scheme.onSurface.copy(alpha = 0.86f),
        )
        Spacer(Modifier.height(6.dp))
        Text(
            text = stringResource(Res.string.ts_auto_note),
            style = MaterialTheme.typography.labelSmall,
            color = titleMutedColor(),
        )
    }
}

@Composable
private fun rankingStatus(entry: TitleLeaderboardEntry, visibleCount: Int): String = when {
    entry.rank <= 0 -> stringResource(Res.string.ts_rank_not_listed)
    entry.rank > visibleCount -> stringResource(Res.string.ts_rank_outside, visibleCount, entry.rank)
    else -> stringResource(Res.string.ts_rank_rank_n, entry.rank)
}

@Composable
private fun OwnRankingCard(entry: TitleLeaderboardEntry, status: String, onClick: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(22.dp)
    val details = stringResource(Res.string.ts_rank_details)
    Row(
        modifier = Modifier.padding(horizontal = 16.dp).fillMaxWidth()
            .clip(shape)
            .background(scheme.surfaceContainerHigh.copy(alpha = 0.88f))
            .border(1.dp, scheme.primary.copy(alpha = 0.22f), shape)
            .clickable(onClickLabel = details, onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        LeaderboardAvatar(entry.name, entry.owner, entry.avatarUrl, 46.dp, scheme.primary)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                text = stringResource(Res.string.ts_rank_you),
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                color = scheme.onSurface,
            )
            Text(status, style = MaterialTheme.typography.labelMedium, color = scheme.primary)
            if (entry.rank == 0) {
                Text(
                    text = stringResource(if (entry.score == 0) Res.string.ts_rank_zero_hint else Res.string.ts_rank_name_hint),
                    style = MaterialTheme.typography.labelSmall,
                    color = titleMutedColor(),
                )
            }
        }
        Column(horizontalAlignment = Alignment.End) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                RollingNumber(entry.score, MaterialTheme.typography.titleLarge, scheme.primary)
                Spacer(Modifier.width(4.dp))
                Text(stringResource(Res.string.ts_rank_points_unit), style = MaterialTheme.typography.labelSmall, color = titleMutedColor())
            }
            Text(details, style = MaterialTheme.typography.labelSmall, color = scheme.primary)
        }
    }
}

@Composable
private fun RankingHero(total: Int) {
    val scheme = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(26.dp)
    Box(
        modifier = Modifier
            .padding(horizontal = 16.dp)
            .fillMaxWidth()
            .clip(shape)
            .background(
                Brush.linearGradient(
                    listOf(
                        scheme.primaryContainer.copy(alpha = 0.88f),
                        scheme.tertiaryContainer.copy(alpha = 0.58f),
                        scheme.surfaceContainerHigh.copy(alpha = 0.90f),
                    ),
                ),
            )
            .border(1.dp, scheme.primary.copy(alpha = 0.18f), shape)
            .padding(18.dp),
    ) {
        Column {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = stringResource(Res.string.ts_rank_title),
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    color = scheme.onPrimaryContainer,
                    modifier = Modifier.weight(1f),
                )
                if (total > 0) {
                    Text(
                        text = stringResource(Res.string.ts_rank_people, total),
                        style = MaterialTheme.typography.labelSmall,
                        color = scheme.onPrimaryContainer.copy(alpha = 0.72f),
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .background(Color.White.copy(alpha = 0.42f))
                            .padding(horizontal = 9.dp, vertical = 5.dp),
                    )
                }
            }
            Spacer(Modifier.height(6.dp))
            Text(
                text = stringResource(Res.string.ts_rank_subtitle),
                style = MaterialTheme.typography.bodySmall,
                color = scheme.onPrimaryContainer.copy(alpha = 0.78f),
            )
        }
    }
}

@Composable
private fun TitlesRecentGrantsTab(
    leaderboard: TitleLeaderboard?,
    loading: Boolean,
    failed: Boolean,
    onOpenProfile: (String) -> Unit,
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(top = 6.dp, bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        item(key = "recent-head") { RecentGrantsHero(total = leaderboard?.recentGrants?.size ?: 0) }
        if (loading && leaderboard == null) {
            item(key = "recent-loading") { StateCard(stringResource(Res.string.ts_rank_loading), isError = false) }
        } else if (failed && leaderboard == null) {
            item(key = "recent-failed") { StateCard(stringResource(Res.string.ts_rank_failed), isError = true) }
        } else {
            val records = leaderboard?.recentGrants.orEmpty()
            if (records.isEmpty()) {
                item(key = "recent-empty") { StateCard(stringResource(Res.string.ts_no_recent_grants), isError = false) }
            } else {
                itemsIndexed(records.take(20), key = { _, record -> "${record.owner}|${record.title}|${record.grantedAt}" }) { index, record ->
                    RecentGrantRow(
                        record = record,
                        index = index,
                        onClick = { if (record.owner.isNotBlank()) onOpenProfile(record.owner) },
                    )
                }
            }
        }
    }
}

@Composable
private fun RecentGrantsHero(total: Int) {
    val scheme = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(26.dp)
    Box(
        modifier = Modifier
            .padding(horizontal = 16.dp)
            .fillMaxWidth()
            .clip(shape)
            .background(
                Brush.linearGradient(
                    listOf(
                        scheme.tertiaryContainer.copy(alpha = 0.84f),
                        scheme.primaryContainer.copy(alpha = 0.62f),
                        scheme.surfaceContainerHigh.copy(alpha = 0.90f),
                    ),
                ),
            )
            .border(1.dp, scheme.tertiary.copy(alpha = 0.20f), shape)
            .padding(18.dp),
    ) {
        Column {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = stringResource(Res.string.ts_recent_grants),
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    color = scheme.onTertiaryContainer,
                    modifier = Modifier.weight(1f),
                )
                if (total > 0) {
                    Text(
                        text = total.toString(),
                        style = MaterialTheme.typography.labelSmall,
                        color = scheme.onTertiaryContainer.copy(alpha = 0.72f),
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .background(Color.White.copy(alpha = 0.42f))
                            .padding(horizontal = 9.dp, vertical = 5.dp),
                    )
                }
            }
            Spacer(Modifier.height(6.dp))
            Text(
                text = stringResource(Res.string.ts_recent_subtitle),
                style = MaterialTheme.typography.bodySmall,
                color = scheme.onTertiaryContainer.copy(alpha = 0.78f),
            )
        }
    }
}

@Composable
private fun RecentGrantRow(record: TitleGrantRecord, index: Int, onClick: () -> Unit) {
    val appear = rememberEntranceProgress(delayMs = 70 + index.coerceAtMost(10) * 38)
    val scheme = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(20.dp)
    val accent = titleColorOf(record.variant)
    Row(
        modifier = Modifier
            .padding(horizontal = 16.dp)
            .fillMaxWidth()
            .graphicsLayer {
                alpha = appear
                translationY = (1f - appear) * 14.dp.toPx()
            }
            .clip(shape)
            .clickable(enabled = record.owner.isNotBlank(), onClick = onClick)
            .background(scheme.surfaceContainerHigh.copy(alpha = 0.82f))
            .border(1.dp, accent.copy(alpha = 0.20f), shape)
            .padding(horizontal = 12.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        LeaderboardAvatar(
            name = record.name,
            owner = record.owner,
            avatarUrl = "",
            size = 44.dp,
            accent = accent,
        )
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = record.name.ifBlank { record.owner },
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = scheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                if (record.label.isNotBlank()) {
                    Spacer(Modifier.width(8.dp))
                    TitleChip(
                        title = UserTitle(key = record.title, label = record.label, variant = record.variant),
                        fontSize = 8.sp,
                    )
                }
            }
            Spacer(Modifier.height(4.dp))
            Text(
                text = formatGrantTime(record.grantedAt),
                style = MaterialTheme.typography.labelSmall,
                color = titleMutedColor(),
            )
        }
    }
}

private fun formatGrantTime(value: String): String {
    val text = value.trim()
    return if (text.length >= 16) text.substring(0, 16).replace('T', ' ') else text.ifBlank { "—" }
}

@Composable
private fun Podium(entries: List<TitleLeaderboardEntry>, onOpenEntry: (TitleLeaderboardEntry) -> Unit) {
    if (entries.isEmpty()) return
    val second = entries.getOrNull(1)
    val first = entries.getOrNull(0)
    val third = entries.getOrNull(2)
    Row(
        modifier = Modifier.padding(horizontal = 16.dp).fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.Bottom,
    ) {
        if (second != null) {
            PodiumCard(second, 2, Modifier.weight(1f).padding(top = 28.dp), delayMs = 130, onClick = { onOpenEntry(second) })
        }
        if (first != null) {
            PodiumCard(first, 1, Modifier.weight(1.12f), delayMs = 20, onClick = { onOpenEntry(first) })
        }
        if (third != null) {
            PodiumCard(third, 3, Modifier.weight(1f).padding(top = 38.dp), delayMs = 210, onClick = { onOpenEntry(third) })
        }
    }
}

@Composable
private fun PodiumCard(
    entry: TitleLeaderboardEntry,
    rank: Int,
    modifier: Modifier = Modifier,
    delayMs: Int,
    onClick: () -> Unit,
) {
    val appear = rememberEntranceProgress(delayMs)
    val scheme = MaterialTheme.colorScheme
    val accent = podiumColor(rank)
    val shape = RoundedCornerShape(22.dp)
    Column(
        modifier = modifier
            .graphicsLayer {
                alpha = appear
                translationY = (1f - appear) * 24.dp.toPx()
                scaleX = 0.94f + 0.06f * appear
                scaleY = 0.94f + 0.06f * appear
            }
            .clip(shape)
            .clickable(onClick = onClick)
            .background(
                Brush.verticalGradient(
                    listOf(accent.copy(alpha = 0.24f), scheme.surfaceContainerHigh.copy(alpha = 0.92f)),
                ),
            )
            .border(1.dp, accent.copy(alpha = 0.38f), shape)
            .padding(horizontal = 7.dp, vertical = 10.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Row(
            modifier = Modifier
                .clip(RoundedCornerShape(50))
                .background(accent.copy(alpha = 0.18f))
                .padding(horizontal = 8.dp, vertical = 3.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "#$rank",
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.ExtraBold,
                color = accent,
            )
        }
        Spacer(Modifier.height(7.dp))
        LeaderboardAvatar(name = entry.name, owner = entry.owner, avatarUrl = entry.avatarUrl, size = if (rank == 1) 62.dp else 52.dp, accent = accent)
        Spacer(Modifier.height(7.dp))
        Text(
            text = entry.name.ifBlank { stringResource(Res.string.ts_rank_empty) },
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.SemiBold,
            color = scheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Spacer(Modifier.height(2.dp))
        Row(verticalAlignment = Alignment.Bottom) {
            RollingNumber(
                value = entry.score,
                style = MaterialTheme.typography.titleLarge.copy(fontSize = 22.sp),
                color = accent,
            )
            Spacer(Modifier.width(3.dp))
            Text(
                text = stringResource(Res.string.ts_rank_points_unit),
                style = MaterialTheme.typography.labelSmall,
                color = titleMutedColor(),
                modifier = Modifier.padding(bottom = 3.dp),
            )
        }
        if (entry.titles.isNotEmpty()) {
            Spacer(Modifier.height(6.dp))
            TitleChip(title = entry.titles.first(), fontSize = 8.sp)
        }
    }
}

@Composable
private fun RankingRow(entry: TitleLeaderboardEntry, topScore: Int, onClick: () -> Unit) {
    val appear = rememberEntranceProgress(delayMs = 80 + (entry.rank.coerceAtLeast(1) * 28))
    val scheme = MaterialTheme.colorScheme
    val progress by animateFloatAsState(
        targetValue = (entry.score.toFloat() / topScore.toFloat()).coerceIn(0f, 1f),
        animationSpec = tween(durationMillis = 680, easing = FastOutSlowInEasing),
        label = "rank-progress",
    )
    val accent = if (entry.rank <= 3) podiumColor(entry.rank) else scheme.primary
    val contributionParts = listOf(
        Res.string.ts_rank_plans to entry.plans,
        Res.string.ts_rank_comments to entry.comments,
        Res.string.ts_rank_fixes to entry.fixes,
        Res.string.ts_rank_posts to entry.posts,
        Res.string.ts_rank_sponsors to entry.sponsors,
        Res.string.ts_rank_feedback to entry.feedback,
        Res.string.ts_rank_shared_plans to entry.sharedPlans,
        Res.string.ts_rank_recommendations to entry.recommendations,
        Res.string.ts_rank_post_replies to entry.postReplies,
    ).filter { it.second > 0 }.map { (label, count) -> "${stringResource(label)} $count" }.joinToString("  ·  ")

    Row(
        modifier = Modifier
            .padding(horizontal = 16.dp)
            .fillMaxWidth()
            .graphicsLayer {
                alpha = appear
                translationY = (1f - appear) * 14.dp.toPx()
            }
            .clip(RoundedCornerShape(20.dp))
            .clickable(onClick = onClick)
            .background(scheme.surfaceContainerHigh.copy(alpha = 0.84f))
            .border(1.dp, scheme.outlineVariant.copy(alpha = 0.34f), RoundedCornerShape(20.dp))
            .padding(horizontal = 12.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = "#${entry.rank}",
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.ExtraBold,
            color = accent,
            modifier = Modifier.width(30.dp),
        )
        LeaderboardAvatar(name = entry.name, owner = entry.owner, avatarUrl = entry.avatarUrl, size = 42.dp, accent = accent)
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = entry.name.ifBlank { stringResource(Res.string.ts_rank_empty) },
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = scheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                if (entry.titles.isNotEmpty()) {
                    TitleChip(title = entry.titles.first(), fontSize = 7.sp)
                    Spacer(Modifier.width(6.dp))
                }
                RollingNumber(
                    value = entry.score,
                    style = MaterialTheme.typography.labelLarge,
                    color = accent,
                )
                Text(
                    text = " ${stringResource(Res.string.ts_rank_points_unit)}",
                    style = MaterialTheme.typography.labelSmall,
                    color = titleMutedColor(),
                )
            }
            if (contributionParts.isNotEmpty()) {
                Spacer(Modifier.height(4.dp))
                Text(
                    text = contributionParts,
                    style = MaterialTheme.typography.labelSmall,
                    color = titleMutedColor(),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Spacer(Modifier.height(7.dp))
            ThinProgress(fraction = progress, color = accent)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun RankingScoreDialog(
    entry: TitleLeaderboardEntry,
    weights: TitleScoreWeights,
    status: String,
    onDismiss: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val groups = remember(entry, weights) { entry.scoreDetailGroups(weights) }
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = false),
        shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
        containerColor = scheme.surface,
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().heightIn(max = 720.dp)
                .verticalScroll(rememberScrollState()).padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(stringResource(Res.string.ts_rank_detail_title),
                style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            Text(stringResource(Res.string.ts_rank_detail_rule),
                style = MaterialTheme.typography.labelSmall, color = titleMutedColor())
            Row(
                modifier = Modifier.fillMaxWidth().background(scheme.primaryContainer.copy(alpha = 0.5f), RoundedCornerShape(18.dp))
                    .padding(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                LeaderboardAvatar(entry.name, entry.owner, entry.avatarUrl, 38.dp, scheme.primary)
                Spacer(Modifier.width(9.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = entry.name.ifBlank { entry.owner },
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = scheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(status, style = MaterialTheme.typography.labelSmall, color = scheme.onSurfaceVariant)
                }
                Spacer(Modifier.width(6.dp))
                Column(horizontalAlignment = Alignment.End, modifier = Modifier.weight(0.72f)) {
                    Text(stringResource(Res.string.ts_rank_score), style = MaterialTheme.typography.labelSmall,
                        color = scheme.onSurfaceVariant)
                    Text("${entry.score} ${stringResource(Res.string.ts_rank_points_unit)}",
                        style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, color = scheme.primary)
                }
            }
            groups.forEach { (heading, rows) ->
                Column(Modifier.fillMaxWidth().background(scheme.surfaceContainerLow, RoundedCornerShape(16.dp))
                    .padding(horizontal = 12.dp, vertical = 5.dp)) {
                    ScoreDetailRow(heading, null)
                    HorizontalDivider(color = scheme.outlineVariant.copy(alpha = 0.45f))
                    rows.forEach { row -> ScoreDetailRow(row.label, row) }
                }
            }
            TextButton(onClick = onDismiss, modifier = Modifier.align(Alignment.End)) {
                Text(stringResource(Res.string.pi_close))
            }
            Spacer(Modifier.height(8.dp))
        }
    }
}

internal data class ScoreDetail(val label: StringResource, val count: Int, val weight: Int) {
    val points: Int get() = count * weight
}

internal fun TitleLeaderboardEntry.scoreDetails(weights: TitleScoreWeights): List<ScoreDetail> = buildList {
    add(ScoreDetail(Res.string.ts_rank_feedback, feedback, weights.feedback))
    add(ScoreDetail(Res.string.ts_rank_plans, plans, weights.plans))
    add(ScoreDetail(Res.string.ts_rank_shared_plans, sharedPlans, weights.sharedPlans))
    add(ScoreDetail(Res.string.ts_rank_recommendations, recommendations, weights.recommendations))
    add(ScoreDetail(Res.string.ts_rank_posts, posts, weights.posts))
    add(ScoreDetail(Res.string.ts_rank_post_replies, postReplies, weights.postReplies))
    add(ScoreDetail(Res.string.ts_rank_plan_comments, planComments, weights.comments))
    add(ScoreDetail(Res.string.ts_rank_app_comments, appComments, weights.comments))
    add(ScoreDetail(Res.string.ts_rank_recommend_comments, recommendComments, weights.comments))
    add(ScoreDetail(Res.string.ts_rank_airport_comments, airportComments, weights.comments))
    // 旧缓存只有汇总值；只补未能归类的部分，避免把合计和明细重复相加。
    val otherComments = comments - planComments - appComments - recommendComments - airportComments
    if (otherComments > 0) add(ScoreDetail(Res.string.ts_rank_legacy_comments, otherComments, weights.comments))
    add(ScoreDetail(Res.string.ts_rank_description_fixes, descriptionFixes, weights.fixes))
    add(ScoreDetail(Res.string.ts_rank_level_fixes, levelFixes, weights.fixes))
    add(ScoreDetail(Res.string.ts_rank_package_additions, packageAdditions, weights.fixes))
    val otherFixes = fixes - descriptionFixes - levelFixes - packageAdditions
    if (otherFixes > 0) add(ScoreDetail(Res.string.ts_rank_legacy_fixes, otherFixes, weights.fixes))
    add(ScoreDetail(Res.string.ts_rank_sponsors, sponsors, weights.sponsors))
}

private fun TitleLeaderboardEntry.scoreDetailGroups(weights: TitleScoreWeights): List<Pair<StringResource, List<ScoreDetail>>> {
    val rows = scoreDetails(weights)
    return listOf(
        Res.string.ts_rank_group_content to setOf(
            Res.string.ts_rank_plans, Res.string.ts_rank_shared_plans,
            Res.string.ts_rank_recommendations, Res.string.ts_rank_posts,
        ),
        Res.string.ts_rank_group_community to setOf(
            Res.string.ts_rank_post_replies, Res.string.ts_rank_plan_comments, Res.string.ts_rank_app_comments,
            Res.string.ts_rank_recommend_comments, Res.string.ts_rank_airport_comments, Res.string.ts_rank_legacy_comments,
        ),
        Res.string.ts_rank_group_fixes to setOf(
            Res.string.ts_rank_description_fixes, Res.string.ts_rank_level_fixes,
            Res.string.ts_rank_package_additions, Res.string.ts_rank_legacy_fixes,
        ),
        Res.string.ts_rank_group_support to setOf(Res.string.ts_rank_feedback, Res.string.ts_rank_sponsors),
    ).mapNotNull { (heading, labels) ->
        rows.filter { it.label in labels }.takeIf { it.isNotEmpty() }?.let { heading to it }
    }
}

@Composable
private fun ScoreDetailRow(label: StringResource, row: ScoreDetail?) {
    val scheme = MaterialTheme.colorScheme
    val earned = (row?.points ?: 0) > 0
    val style = if (row == null) MaterialTheme.typography.labelSmall else MaterialTheme.typography.bodySmall
    val color = if (earned) scheme.onSurface else scheme.onSurfaceVariant
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(stringResource(label), style = style, color = if (row == null) scheme.primary else color,
            fontWeight = if (row == null || earned) FontWeight.SemiBold else FontWeight.Normal,
            modifier = Modifier.weight(2.6f).padding(end = 4.dp))
        Text(row?.count?.toString() ?: stringResource(Res.string.ts_rank_count),
            style = style, color = color, textAlign = TextAlign.Center, modifier = Modifier.weight(1f))
        Text(row?.weight?.toString() ?: stringResource(Res.string.ts_rank_weight),
            style = style, color = color, textAlign = TextAlign.Center, modifier = Modifier.weight(1.1f))
        Text(
            text = row?.points?.toString() ?: stringResource(Res.string.ts_rank_subtotal),
            style = style,
            fontWeight = if (earned) FontWeight.Bold else FontWeight.Medium,
            color = if (earned) scheme.onPrimaryContainer else color,
            textAlign = TextAlign.Center,
            modifier = Modifier.weight(1.2f)
                .background(if (earned) scheme.primaryContainer else Color.Transparent, RoundedCornerShape(9.dp))
                .padding(vertical = 2.dp),
        )
    }
}

@Composable
private fun SectionHead(text: String, count: Int) {
    Row(
        modifier = Modifier.padding(start = 18.dp, end = 18.dp, top = 8.dp, bottom = 1.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .width(7.dp)
                .height(7.dp)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.76f)),
        )
        Spacer(Modifier.width(8.dp))
        Text(
            text = text,
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurface,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.weight(1f),
        )
        Text(
            text = count.toString(),
            style = MaterialTheme.typography.labelSmall,
            color = titleMutedColor(),
            modifier = Modifier
                .clip(RoundedCornerShape(50))
                .background(MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.72f))
                .padding(horizontal = 8.dp, vertical = 3.dp),
        )
    }
}

@Composable
private fun AnimatedTitleCard(
    title: TitleItem,
    sheet: TitleSheet?,
    index: Int,
) {
    val appear = rememberEntranceProgress(delayMs = index.coerceAtMost(9) * 48)
    val scheme = MaterialTheme.colorScheme
    val color = titleColorOf(title.variant)
    val fraction = when {
        title.need > 1 -> (title.value.toFloat() / title.need.toFloat()).coerceIn(0f, 1f)
        title.have -> 1f
        else -> 0f
    }
    val animatedFraction by animateFloatAsState(
        targetValue = fraction,
        animationSpec = tween(durationMillis = 760, easing = FastOutSlowInEasing),
        label = "title-progress-${title.key}",
    )
    val shape = RoundedCornerShape(22.dp)
    val background = if (title.have) {
        Brush.linearGradient(
            listOf(color.copy(alpha = 0.22f), scheme.surfaceContainerHigh.copy(alpha = 0.96f), scheme.surfaceContainer.copy(alpha = 0.96f)),
        )
    } else {
        Brush.linearGradient(listOf(scheme.surfaceContainerHigh.copy(alpha = 0.72f), scheme.surfaceContainer.copy(alpha = 0.72f)))
    }
    Row(
        modifier = Modifier
            .padding(horizontal = 16.dp)
            .fillMaxWidth()
            .graphicsLayer {
                alpha = appear
                translationY = (1f - appear) * 18.dp.toPx()
                scaleX = 0.97f + 0.03f * appear
                scaleY = 0.97f + 0.03f * appear
            }
            .clip(shape)
            .background(background)
            .border(1.dp, color.copy(alpha = if (title.have) 0.34f else 0.12f), shape)
            .padding(14.dp),
        verticalAlignment = Alignment.Top,
    ) {
        Box(
            modifier = Modifier
                .size(46.dp)
                .clip(RoundedCornerShape(16.dp))
                .background(
                    Brush.radialGradient(
                        listOf(color.copy(alpha = if (title.have) 0.30f else 0.15f), color.copy(alpha = 0.06f)),
                    ),
                )
                .border(1.dp, color.copy(alpha = if (title.have) 0.24f else 0.10f), RoundedCornerShape(16.dp)),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = title.label.take(1).ifBlank { "✦" },
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                color = if (title.have) color else color.copy(alpha = 0.48f),
            )
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                TitleChip(
                    title = UserTitle(key = title.key, label = title.label, variant = title.variant),
                    fontSize = 10.sp,
                )
                Spacer(Modifier.width(8.dp))
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .background(
                            if (title.have) color.copy(alpha = 0.14f)
                            else scheme.surfaceVariant.copy(alpha = 0.72f),
                        )
                        .padding(horizontal = 8.dp, vertical = 4.dp),
                ) {
                    Text(
                        text = if (title.have) stringResource(Res.string.ts_have) else stringResource(Res.string.ts_not_have),
                        style = MaterialTheme.typography.labelSmall,
                        color = if (title.have) color else titleMutedColor(),
                        fontWeight = if (title.have) FontWeight.SemiBold else FontWeight.Normal,
                    )
                }
            }
            Spacer(Modifier.height(6.dp))
            Text(
                text = title.desc.ifBlank { title.label },
                style = MaterialTheme.typography.titleSmall,
                fontWeight = if (title.have) FontWeight.SemiBold else FontWeight.Medium,
                color = if (title.have) scheme.onSurface else scheme.onSurface.copy(alpha = 0.84f),
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = title.how,
                style = MaterialTheme.typography.bodySmall,
                color = titleMutedColor(),
            )
            if (title.need > 1) {
                Spacer(Modifier.height(9.dp))
                ThinProgress(fraction = animatedFraction, color = color)
                Spacer(Modifier.height(5.dp))
                val extra = if (title.key.startsWith("reviewer_") && sheet != null) {
                    stringResource(Res.string.ts_coverage, sheet.targets)
                } else {
                    ""
                }
                Text(
                    text = "${title.value} / ${title.need} ${title.unit}$extra",
                    style = MaterialTheme.typography.labelSmall,
                    color = titleMutedColor(),
                )
            }
        }
    }
}

@Composable
private fun StateCard(text: String, isError: Boolean) {
    val scheme = MaterialTheme.colorScheme
    Text(
        text = text,
        style = MaterialTheme.typography.bodySmall,
        color = if (isError) scheme.error else titleMutedColor(),
        modifier = Modifier
            .padding(horizontal = 16.dp)
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(scheme.surfaceContainerLow.copy(alpha = 0.68f))
            .padding(horizontal = 14.dp, vertical = 16.dp),
    )
}

@Composable
private fun LeaderboardAvatar(
    name: String,
    owner: String,
    avatarUrl: String,
    size: Dp,
    accent: Color,
) {
    val url = avatarUrl.ifBlank {
        if (owner.startsWith("demo-")) "" else personAvatarUrl(owner)
    }
    UserAvatar(
        name = name,
        url = url,
        size = size,
        background = accent.copy(alpha = 0.90f),
        letterColor = Color.White,
    )
}

@Composable
private fun RollingNumber(value: Int, style: TextStyle, color: Color) {
    val animated by animateIntAsState(
        targetValue = value,
        animationSpec = tween(durationMillis = 760, easing = FastOutSlowInEasing),
        label = "rolling-number",
    )
    Text(
        text = animated.toString(),
        style = style,
        fontWeight = FontWeight.Bold,
        color = color,
    )
}

@Composable
private fun rememberEntranceProgress(delayMs: Int): Float {
    val progress = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        if (delayMs > 0) delay(delayMs.toLong())
        progress.animateTo(
            targetValue = 1f,
            animationSpec = spring(dampingRatio = 0.78f, stiffness = 280f),
        )
    }
    return progress.value
}

/** 3dp 的细进度条：Material 的进度组件在这一行里偏高，自己画一条更贴。 */
@Composable
private fun ThinProgress(fraction: Float, color: Color) {
    val shape = RoundedCornerShape(50)
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(6.dp)
            .clip(shape)
            .background(color.copy(alpha = 0.14f)),
    ) {
        if (fraction > 0.001f) {
            Box(
                modifier = Modifier
                    .fillMaxHeight()
                    .fillMaxWidth(fraction)
                    .clip(shape)
                    .background(Brush.horizontalGradient(listOf(color.copy(alpha = 0.72f), color))),
            )
        }
    }
}

private fun podiumColor(rank: Int): Color = when (rank) {
    1 -> Color(0xFFD9A441)
    2 -> Color(0xFF8EA0B5)
    3 -> Color(0xFFB4774B)
    else -> Color(0xFF6D7DFF)
}
