@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package io.github.samolego.canta.ui.screen

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.samolego.canta.core.CantaPlatform
import io.github.samolego.canta.data.haoka.HaokaProductDetail
import io.github.samolego.canta.data.haoka.HaokaRecentProduct
import io.github.samolego.canta.data.haoka.HaokaRepository
import io.github.samolego.canta.data.haoka.HaokaStoreProduct
import io.github.samolego.canta.data.haoka.HaokaUpdateEvent
import io.github.samolego.canta.data.haoka.HaokaWatchStore
import io.github.samolego.canta.generated.resources.Res
import io.github.samolego.canta.generated.resources.haoka_open
import io.github.samolego.canta.generated.resources.haoka_pull_refresh
import io.github.samolego.canta.generated.resources.haoka_updates_added
import io.github.samolego.canta.generated.resources.haoka_updates_broadband
import io.github.samolego.canta.generated.resources.haoka_updates_empty_added
import io.github.samolego.canta.generated.resources.haoka_updates_empty_removed
import io.github.samolego.canta.generated.resources.haoka_updates_failed
import io.github.samolego.canta.generated.resources.haoka_updates_loading
import io.github.samolego.canta.generated.resources.haoka_updates_mobile
import io.github.samolego.canta.generated.resources.haoka_updates_removed
import io.github.samolego.canta.generated.resources.haoka_updates_tab_added
import io.github.samolego.canta.generated.resources.haoka_updates_tab_removed
import io.github.samolego.canta.generated.resources.haoka_updates_title
import io.github.samolego.canta.generated.resources.haoka_details
import io.github.samolego.canta.ui.component.ScreenTopBar
import io.github.samolego.canta.ui.fl.FlSurfaceLevel
import io.github.samolego.canta.ui.fl.colorOf
import kotlinx.coroutines.ensureActive
import org.jetbrains.compose.resources.stringResource

private const val TAB_ADDED = 0
private const val TAB_REMOVED = 1

internal fun haokaUpdateRowKey(event: HaokaUpdateEvent): String = when {
    event.kind != "removed" -> "${event.kind}:${event.productId}"
    event.id != 0L -> "removed:${event.id}"
    else -> "removed:${event.productId}:${event.createdAt}"
}

@Composable
internal fun HaokaUpdatesScreen(
    store: HaokaWatchStore?,
    repository: HaokaRepository,
    platform: CantaPlatform,
    onNavigateBack: () -> Unit,
) {
    var updates by remember { mutableStateOf(emptyList<HaokaUpdateEvent>()) }
    var recentNew by remember { mutableStateOf(emptyList<HaokaRecentProduct>()) }
    var detailEvent by remember { mutableStateOf<HaokaUpdateEvent?>(null) }
    var loading by remember { mutableStateOf(true) }
    var isRefreshing by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    var reloadKey by remember { mutableIntStateOf(0) }
    var selectedTab by remember { mutableIntStateOf(TAB_ADDED) }
    val scheme = MaterialTheme.colorScheme
    val pullState = rememberPullToRefreshState()
    val failedTemplate = stringResource(Res.string.haoka_updates_failed)

    LaunchedEffect(store, reloadKey) {
        loading = updates.isEmpty() && recentNew.isEmpty()
        error = ""
        val result = store?.loadUpdates(forceRefresh = reloadKey > 0)
        ensureActive() // 被新一轮刷新取消时，不用旧请求回退的缓存覆盖当前列表。
        if (result != null) {
            updates = result.events
            recentNew = result.recentNew
        } else {
            error = "网络连接失败"
            if (updates.isNotEmpty() || recentNew.isNotEmpty()) {
                platform.showMessage(failedTemplate.replace("%1\$s", error))
            }
        }
        loading = false
        isRefreshing = false
    }

    val addedEvents = remember(updates, recentNew) {
        val recent = recentNew.filter { it.id.isNotBlank() }.map { item ->
            HaokaUpdateEvent(
                category = item.category,
                kind = "added",
                productId = item.id,
                name = item.name,
                createdAt = item.createdAt,
            )
        }
        (updates.filter { it.kind == "added" } + recent).distinctBy { it.productId }
    }
    val removedEvents = remember(updates) { updates.filter { it.kind == "removed" } }
    Scaffold(
        topBar = {
            ScreenTopBar(
                title = stringResource(Res.string.haoka_updates_title),
                onNavigateBack = onNavigateBack,
            )
        },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding).background(FlSurfaceLevel.Page.colorOf(scheme))) {
            HaokaUpdateTabs(selectedTab, addedEvents.size, removedEvents.size) { selectedTab = it }
            PullToRefreshBox(
                isRefreshing = isRefreshing,
                onRefresh = {
                    // 首次加载仍可能回退到磁盘缓存，不用强刷取消它。
                    if (!loading && !isRefreshing) {
                        isRefreshing = true
                        reloadKey++
                    }
                },
                state = pullState,
                modifier = Modifier.fillMaxWidth().weight(1f),
            ) {
                AnimatedContent(
                    targetState = selectedTab,
                    transitionSpec = {
                        val direction = if (targetState > initialState) 1 else -1
                        (slideInHorizontally(tween(260)) { direction * it / 5 } + fadeIn(tween(200)))
                            .togetherWith(slideOutHorizontally(tween(180)) { -direction * it / 6 } + fadeOut(tween(140)))
                    },
                    label = "haoka-tab",
                ) { tab ->
                    HaokaEventList(
                        tab = tab,
                        active = tab == selectedTab,
                        events = if (tab == TAB_ADDED) addedEvents else removedEvents,
                        loading = loading,
                        error = error,
                        failedTemplate = failedTemplate,
                        repository = repository,
                        platform = platform,
                        onOpenDetail = { detailEvent = it },
                    )
                }
            }
        }
    }

    detailEvent?.let { event ->
        HaokaProductDetailSheet(
            product = event.toStoreProduct(),
            repository = repository,
            platform = platform,
            onDismiss = { detailEvent = null },
        )
    }
}

@Composable
private fun HaokaEventList(
    tab: Int,
    active: Boolean,
    events: List<HaokaUpdateEvent>,
    loading: Boolean,
    error: String,
    failedTemplate: String,
    repository: HaokaRepository,
    platform: CantaPlatform,
    onOpenDetail: (HaokaUpdateEvent) -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val listState = rememberLazyListState()
    // 上架合并两种来源，使用商品身份；同一商品多次下架则保留独立事件。
    val motion = rememberHaokaMotion(events, listState, ::haokaUpdateRowKey)
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        state = listState,
        contentPadding = PaddingValues(start = 14.dp, end = 14.dp, top = 8.dp, bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        when {
            loading || (motion.rows.isEmpty() && events.isNotEmpty()) -> item {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(top = 36.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    CircularProgressIndicator(modifier = Modifier.size(24.dp), strokeWidth = 2.dp)
                    Text(
                        text = stringResource(Res.string.haoka_updates_loading),
                        style = MaterialTheme.typography.bodySmall,
                        color = scheme.onSurfaceVariant,
                    )
                }
            }
            error.isNotBlank() && motion.rows.isEmpty() -> item {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(top = 32.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = failedTemplate.replace("%1\$s", error),
                        style = MaterialTheme.typography.bodySmall,
                        color = scheme.error,
                    )
                    Text(
                        text = stringResource(Res.string.haoka_pull_refresh),
                        style = MaterialTheme.typography.labelSmall,
                        color = scheme.onSurfaceVariant,
                    )
                }
            }
            motion.rows.isEmpty() -> item {
                Text(
                    text = stringResource(
                        if (tab == TAB_ADDED) Res.string.haoka_updates_empty_added
                        else Res.string.haoka_updates_empty_removed,
                    ),
                    modifier = Modifier.fillMaxWidth().padding(top = 36.dp),
                    style = MaterialTheme.typography.bodyMedium,
                    color = scheme.onSurfaceVariant,
                )
            }
            else -> items(motion.rows, key = { it.key }) { row ->
                HaokaMotionCard(motion, row.key, fromLeft = tab == TAB_REMOVED) {
                    HaokaUpdateCard(
                        event = row.item,
                        repository = repository,
                        platform = platform,
                        enabled = active && !motion.departing(row.key),
                        onOpenDetail = { onOpenDetail(row.item) },
                    )
                }
            }
        }
    }
}

@Composable
private fun HaokaUpdateTabs(selected: Int, added: Int, removed: Int, onSelect: (Int) -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val position by animateFloatAsState(
        targetValue = selected.toFloat(),
        animationSpec = spring(dampingRatio = 0.79f, stiffness = 520f),
        label = "haoka-thumb",
    )
    val tint by animateColorAsState(
        targetValue = if (selected == TAB_ADDED) Color(0xFF16A34A) else scheme.error,
        animationSpec = tween(210),
        label = "haoka-tint",
    )
    BoxWithConstraints(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)
            .height(38.dp).clip(CircleShape).background(scheme.surfaceContainerHigh).padding(3.dp),
    ) {
        val slot = maxWidth / 2
        Box(
            Modifier.offset(x = slot * position).width(slot).height(32.dp)
                .background(scheme.surface, CircleShape)
                .background(
                    Brush.verticalGradient(listOf(tint.copy(alpha = 0.06f), tint.copy(alpha = 0.18f))),
                    CircleShape,
                )
                .border(
                    1.dp,
                    Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.52f), tint.copy(alpha = 0.32f))),
                    CircleShape,
                ),
        )
        Row(Modifier.fillMaxSize().selectableGroup()) {
            for (index in TAB_ADDED..TAB_REMOVED) {
                val active = index == selected
                val color by animateColorAsState(
                    if (active) scheme.onSurface else scheme.onSurfaceVariant,
                    label = "haoka-label",
                )
                Row(
                    modifier = Modifier.weight(1f).height(32.dp).clip(CircleShape)
                        .selectable(selected = active, role = Role.Tab, onClick = { onSelect(index) }),
                    horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = stringResource(
                            if (index == TAB_ADDED) Res.string.haoka_updates_tab_added
                            else Res.string.haoka_updates_tab_removed,
                        ),
                        color = color,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                    )
                    AnimatedContent(
                        targetState = if (index == TAB_ADDED) added else removed,
                        transitionSpec = {
                            val direction = if (targetState > initialState) 1 else -1
                            (slideInVertically(tween(225)) { direction * it } + fadeIn(tween(150)))
                                .togetherWith(slideOutVertically(tween(180)) { -direction * it } + fadeOut(tween(130)))
                        },
                        label = "haoka-count",
                    ) { count ->
                        Text(
                            text = count.toString(),
                            color = color,
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun HaokaUpdateCard(
    event: HaokaUpdateEvent,
    repository: HaokaRepository,
    platform: CantaPlatform,
    enabled: Boolean,
    onOpenDetail: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    var detail by remember(event.productId) { mutableStateOf<HaokaProductDetail?>(null) }
    LaunchedEffect(event.productId) {
        detail = repository.fetchProductDetail(event.productId).data
    }
    val d = detail
    val added = event.kind == "added"
    val badgeColor = if (added) Color(0xFF16A34A) else scheme.error
    val category = when (event.category) {
        "broadband" -> stringResource(Res.string.haoka_updates_broadband)
        else -> stringResource(Res.string.haoka_updates_mobile)
    }
    val generalData = d?.generalData.orEmpty()
    val directData = d?.directData.orEmpty()
    val minutes = d?.minutes.orEmpty()
    val nowPrice = d?.nowPrice.orEmpty()
    val operator = d?.operator.orEmpty()
    val dataParts = buildList {
        if (generalData.isNotBlank()) add("${generalData}G 通用")
        if (directData.isNotBlank()) add("${directData}G 定向")
        if (minutes.isNotBlank()) add("${minutes} 分钟")
    }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(FlSurfaceLevel.Card.colorOf(scheme))
            .border(0.5.dp, scheme.outlineVariant.copy(alpha = 0.35f), RoundedCornerShape(16.dp))
            .clickable(enabled = enabled, onClick = onOpenDetail)
            .animateContentSize(tween(210))
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.Top,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(width = 112.dp, height = 104.dp)
                    .clip(RoundedCornerShape(12.dp)),
            ) {
                HaokaRemoteImage(
                    url = d?.image.orEmpty(),
                    repository = repository,
                    modifier = Modifier.matchParentSize(),
                )
            }
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = if (added) stringResource(Res.string.haoka_updates_added) else stringResource(Res.string.haoka_updates_removed),
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = badgeColor,
                    )
                    Text(
                        text = category,
                        style = MaterialTheme.typography.labelSmall,
                        color = scheme.onSurfaceVariant,
                    )
                }
                Text(
                    text = d?.name?.ifBlank { event.name } ?: event.name,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = scheme.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                if (nowPrice.isNotBlank()) {
                    Text(
                        text = "¥$nowPrice",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = scheme.error,
                    )
                }
                if (dataParts.isNotEmpty()) {
                    Text(
                        text = dataParts.joinToString(" · "),
                        style = MaterialTheme.typography.labelMedium,
                        color = scheme.onSurface,
                    )
                }
                if (operator.isNotBlank()) {
                    Text(
                        text = "运营商：$operator",
                        style = MaterialTheme.typography.labelSmall,
                        color = scheme.onSurfaceVariant,
                    )
                }
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            OutlinedButton(
                onClick = onOpenDetail,
                enabled = enabled,
                modifier = Modifier.weight(1f),
                shape = RoundedCornerShape(percent = 50),
            ) {
                Text(stringResource(Res.string.haoka_details))
            }
            Button(
                onClick = {
                    val url = d?.orderUrl.orEmpty()
                    if (url.isNotBlank()) platform.openUrl(url)
                },
                enabled = enabled && d?.onShelf == true && d?.orderUrl?.isNotBlank() == true,
                modifier = Modifier.weight(1f),
                shape = RoundedCornerShape(percent = 50),
            ) {
                Text(stringResource(Res.string.haoka_open))
            }
        }
        if (event.createdAt.isNotBlank()) {
            Text(
                text = event.createdAt.replace('T', ' ').take(16),
                style = MaterialTheme.typography.labelSmall,
                color = scheme.onSurfaceVariant,
            )
        }
    }
}

private fun HaokaUpdateEvent.toStoreProduct(): HaokaStoreProduct = HaokaStoreProduct(
    productId = productId,
    productIdStr = productId,
    name = name,
    image = "",
    isp = "",
    taocan = "",
    nowPrice = "",
    oldPrice = "",
    priceUnit = "",
    generalData = "",
    directData = "",
    minutes = "",
    age1 = 0,
    age2 = 0,
    keywords = emptyList(),
    sales = 0L,
    shareUrl = "",
    tuiPath = "",
)
