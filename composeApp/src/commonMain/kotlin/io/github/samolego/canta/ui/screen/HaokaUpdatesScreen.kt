@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package io.github.samolego.canta.ui.screen

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SecondaryTabRow
import androidx.compose.material3.Tab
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
import androidx.compose.ui.graphics.Color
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
import io.github.samolego.canta.generated.resources.haoka_updates_added
import io.github.samolego.canta.generated.resources.haoka_updates_broadband
import io.github.samolego.canta.generated.resources.haoka_pull_refresh
import io.github.samolego.canta.generated.resources.haoka_updates_checked
import io.github.samolego.canta.generated.resources.haoka_updates_empty_added
import io.github.samolego.canta.generated.resources.haoka_updates_empty_removed
import io.github.samolego.canta.generated.resources.haoka_updates_failed
import io.github.samolego.canta.generated.resources.haoka_updates_history_title
import io.github.samolego.canta.generated.resources.haoka_updates_latest_title
import io.github.samolego.canta.generated.resources.haoka_updates_loading
import io.github.samolego.canta.generated.resources.haoka_updates_mobile
import io.github.samolego.canta.generated.resources.haoka_updates_note
import io.github.samolego.canta.generated.resources.haoka_updates_removed
import io.github.samolego.canta.generated.resources.haoka_updates_tab_added
import io.github.samolego.canta.generated.resources.haoka_updates_tab_removed
import io.github.samolego.canta.generated.resources.haoka_updates_title
import io.github.samolego.canta.generated.resources.haoka_details
import io.github.samolego.canta.ui.component.ScreenTopBar
import io.github.samolego.canta.ui.fl.FlSurfaceLevel
import io.github.samolego.canta.ui.fl.colorOf
import org.jetbrains.compose.resources.stringResource

private const val TAB_ADDED = 0
private const val TAB_REMOVED = 1

@Composable
internal fun HaokaUpdatesScreen(
    store: HaokaWatchStore?,
    repository: HaokaRepository,
    platform: CantaPlatform,
    onNavigateBack: () -> Unit,
) {
    var updates by remember { mutableStateOf(emptyList<HaokaUpdateEvent>()) }
    var recentNew by remember { mutableStateOf(emptyList<HaokaRecentProduct>()) }
    var recentUpdatedAt by remember { mutableStateOf("") }
    var checkedAt by remember { mutableStateOf("") }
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
        loading = updates.isEmpty()
        error = ""
        val result = store?.loadUpdates()
        if (result != null) {
            updates = result.events
            recentNew = result.recentNew
            recentUpdatedAt = result.recentUpdatedAt
            checkedAt = result.checkedAt
        } else {
            error = "网络连接失败"
        }
        loading = false
        isRefreshing = false
    }

    val addedEvents = updates.filter { it.kind == "added" }
    val removedEvents = updates.filter { it.kind == "removed" }
    val selectedEvents = if (selectedTab == TAB_ADDED) addedEvents else removedEvents
    val shownCheckedAt = checkedAt.ifBlank { recentUpdatedAt }

    Scaffold(
        topBar = {
            ScreenTopBar(
                title = stringResource(Res.string.haoka_updates_title),
                onNavigateBack = onNavigateBack,
            )
        },
    ) { padding ->
        PullToRefreshBox(
            isRefreshing = isRefreshing,
            onRefresh = {
                isRefreshing = true
                reloadKey++
            },
            state = pullState,
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
        ) {
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .background(FlSurfaceLevel.Page.colorOf(scheme)),
                contentPadding = PaddingValues(start = 14.dp, end = 14.dp, top = 8.dp, bottom = 28.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            text = stringResource(Res.string.haoka_updates_note),
                            style = MaterialTheme.typography.bodySmall,
                            color = scheme.onSurfaceVariant,
                        )
                        if (shownCheckedAt.isNotBlank()) {
                            Text(
                                text = stringResource(
                                    Res.string.haoka_updates_checked,
                                    shownCheckedAt.replace('T', ' ').take(16),
                                ),
                                style = MaterialTheme.typography.labelSmall,
                                color = scheme.onSurfaceVariant,
                            )
                        }
                    }
                }
                item {
                    SecondaryTabRow(
                        selectedTabIndex = selectedTab,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Tab(
                            selected = selectedTab == TAB_ADDED,
                            onClick = { selectedTab = TAB_ADDED },
                            text = { Text("${stringResource(Res.string.haoka_updates_tab_added)} · ${addedEvents.size}") },
                            icon = {
                                Icon(
                                    imageVector = Icons.Rounded.KeyboardArrowUp,
                                    contentDescription = stringResource(Res.string.haoka_updates_added),
                                    tint = Color(0xFF16A34A),
                                )
                            },
                        )
                        Tab(
                            selected = selectedTab == TAB_REMOVED,
                            onClick = { selectedTab = TAB_REMOVED },
                            text = { Text("${stringResource(Res.string.haoka_updates_tab_removed)} · ${removedEvents.size}") },
                            icon = {
                                Icon(
                                    imageVector = Icons.Rounded.KeyboardArrowDown,
                                    contentDescription = stringResource(Res.string.haoka_updates_removed),
                                    tint = scheme.error,
                                )
                            },
                        )
                    }
                }
                if (selectedTab == TAB_ADDED && recentNew.isNotEmpty()) {
                    item {
                        Text(
                            text = stringResource(Res.string.haoka_updates_latest_title) + " · ${recentNew.size}",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = scheme.onSurface,
                        )
                    }
                    items(recentNew, key = { "recent-${it.id}" }) { item ->
                        val event = HaokaUpdateEvent(
                            category = item.category,
                            kind = "added",
                            productId = item.id,
                            name = item.name,
                            createdAt = item.createdAt,
                        )
                        HaokaUpdateCard(
                            event = event,
                            repository = repository,
                            platform = platform,
                            onOpenDetail = { detailEvent = event },
                        )
                    }
                }
                item {
                    Text(
                        text = stringResource(Res.string.haoka_updates_history_title),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = scheme.onSurface,
                    )
                }
                when {
                    loading -> item {
                        Box(modifier = Modifier.fillMaxWidth().padding(top = 36.dp), contentAlignment = Alignment.Center) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                CircularProgressIndicator(modifier = Modifier.size(24.dp), strokeWidth = 2.dp)
                                Text(
                                    text = stringResource(Res.string.haoka_updates_loading),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = scheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                    error.isNotBlank() -> item {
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
                    selectedEvents.isEmpty() -> item {
                        Text(
                            text = stringResource(
                                if (selectedTab == TAB_ADDED) {
                                    Res.string.haoka_updates_empty_added
                                } else {
                                    Res.string.haoka_updates_empty_removed
                                },
                            ),
                            modifier = Modifier.fillMaxWidth().padding(top = 36.dp),
                            style = MaterialTheme.typography.bodyMedium,
                            color = scheme.onSurfaceVariant,
                        )
                    }
                    else -> items(selectedEvents, key = { "event-${it.id}" }) { event ->
                        HaokaUpdateCard(
                            event = event,
                            repository = repository,
                            platform = platform,
                            onOpenDetail = { detailEvent = event },
                        )
                    }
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
private fun HaokaUpdateCard(
    event: HaokaUpdateEvent,
    repository: HaokaRepository,
    platform: CantaPlatform,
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
            .clickable { onOpenDetail() }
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
                enabled = d?.onShelf == true && d?.orderUrl?.isNotBlank() == true,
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
