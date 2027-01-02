@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package io.github.samolego.canta.ui.screen

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.LocationOn
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.ReceiptLong
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.SimCard
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarBorder
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.samolego.canta.core.CantaPlatform
import io.github.samolego.canta.data.haoka.HaokaCatalogChanges
import io.github.samolego.canta.data.haoka.HaokaProductDetail
import io.github.samolego.canta.data.haoka.HaokaProvince
import io.github.samolego.canta.data.haoka.HaokaRepository
import io.github.samolego.canta.data.haoka.HaokaStoreFilter
import io.github.samolego.canta.data.haoka.HaokaStoreProduct
import io.github.samolego.canta.data.haoka.HaokaWatchStore
import io.github.samolego.canta.data.haoka.HAOKA_WATCH_BROADBAND
import io.github.samolego.canta.data.haoka.HAOKA_WATCH_MOBILE
import io.github.samolego.canta.data.haoka.HaokaWatchSubscription
import io.github.samolego.canta.data.haoka.promotionLink
import io.github.samolego.canta.ui.component.ScreenTopBar
import io.github.samolego.canta.ui.fl.FlSurfaceLevel
import io.github.samolego.canta.ui.fl.colorOf
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.decodeToImageBitmap
import org.jetbrains.compose.resources.stringResource
import io.github.samolego.canta.generated.resources.Res
import io.github.samolego.canta.generated.resources.haoka_all
import io.github.samolego.canta.generated.resources.haoka_other_operator
import io.github.samolego.canta.generated.resources.haoka_badge_activity
import io.github.samolego.canta.generated.resources.haoka_badge_hot
import io.github.samolego.canta.generated.resources.haoka_badge_new
import io.github.samolego.canta.generated.resources.haoka_changes_new_title
import io.github.samolego.canta.generated.resources.haoka_changes_note
import io.github.samolego.canta.generated.resources.haoka_changes_removed_title
import io.github.samolego.canta.generated.resources.haoka_changes_summary
import io.github.samolego.canta.generated.resources.haoka_changes_title
import io.github.samolego.canta.generated.resources.haoka_changes_view
import io.github.samolego.canta.generated.resources.haoka_city
import io.github.samolego.canta.generated.resources.haoka_confirm
import io.github.samolego.canta.generated.resources.haoka_detail_title
import io.github.samolego.canta.generated.resources.haoka_details
import io.github.samolego.canta.generated.resources.haoka_empty
import io.github.samolego.canta.generated.resources.haoka_filter
import io.github.samolego.canta.generated.resources.haoka_filter_any
import io.github.samolego.canta.generated.resources.haoka_filter_data
import io.github.samolego.canta.generated.resources.haoka_filter_minutes
import io.github.samolego.canta.generated.resources.haoka_filter_period
import io.github.samolego.canta.generated.resources.haoka_in_sale
import io.github.samolego.canta.generated.resources.haoka_load_failed
import io.github.samolego.canta.generated.resources.haoka_load_more
import io.github.samolego.canta.generated.resources.haoka_loading
import io.github.samolego.canta.generated.resources.haoka_more_failed
import io.github.samolego.canta.generated.resources.haoka_no_link
import io.github.samolego.canta.generated.resources.haoka_off_shelf
import io.github.samolego.canta.generated.resources.haoka_off_shelf_tip
import io.github.samolego.canta.generated.resources.haoka_open
import io.github.samolego.canta.generated.resources.haoka_order_lookup
import io.github.samolego.canta.generated.resources.haoka_tongcha
import io.github.samolego.canta.generated.resources.haoka_province
import io.github.samolego.canta.generated.resources.haoka_recommended
import io.github.samolego.canta.generated.resources.haoka_region_all
import io.github.samolego.canta.generated.resources.haoka_region_hint
import io.github.samolego.canta.generated.resources.haoka_region_unavailable
import io.github.samolego.canta.generated.resources.haoka_reset
import io.github.samolego.canta.generated.resources.haoka_retry
import io.github.samolego.canta.generated.resources.haoka_sales
import io.github.samolego.canta.generated.resources.haoka_search_hint
import io.github.samolego.canta.generated.resources.haoka_select_region
import io.github.samolego.canta.generated.resources.haoka_private_title
import io.github.samolego.canta.generated.resources.haoka_title
import io.github.samolego.canta.generated.resources.haoka_total
import io.github.samolego.canta.generated.resources.haoka_use_location
import io.github.samolego.canta.generated.resources.haoka_updates_view
import io.github.samolego.canta.generated.resources.haoka_watch_broadband
import io.github.samolego.canta.generated.resources.haoka_watch_email
import io.github.samolego.canta.generated.resources.haoka_watch_email_hint
import io.github.samolego.canta.generated.resources.haoka_watch_failed
import io.github.samolego.canta.generated.resources.haoka_watch_mobile
import io.github.samolego.canta.generated.resources.haoka_watch_note
import io.github.samolego.canta.generated.resources.haoka_watch_product
import io.github.samolego.canta.generated.resources.haoka_watch_products_count
import io.github.samolego.canta.generated.resources.haoka_watch_saved
import io.github.samolego.canta.generated.resources.haoka_watch_test
import io.github.samolego.canta.generated.resources.haoka_watch_test_failed
import io.github.samolego.canta.generated.resources.haoka_watch_test_sent
import io.github.samolego.canta.generated.resources.haoka_watch_title
import io.github.samolego.canta.generated.resources.search

internal const val HAOKA_STORE_ORDER_LOOKUP_URL = "https://web.haokalingqu.com/Search/Index"

private val HaokaCarrierFilters = listOf(
    HaokaCarrier.MOBILE,
    HaokaCarrier.UNICOM,
    HaokaCarrier.TELECOM,
    HaokaCarrier.BROADCAST,
)

private data class HaokaFilterOption(val label: String, val value: String)

/** 把整份筛选条件存下来：旋屏 / 进程重建后搜索框和列表口径保持一致。 */
private val HaokaFilterSaver = listSaver<HaokaStoreFilter, String>(
    save = {
        listOf(it.title, it.province, it.city, it.priceTime, it.liuLiang, it.tongHua, it.operator)
    },
    restore = {
        if (it.size < 7) {
            HaokaStoreFilter()
        } else {
            HaokaStoreFilter(
                title = it[0],
                province = it[1],
                city = it[2],
                priceTime = it[3],
                liuLiang = it[4],
                tongHua = it[5],
                operator = it[6],
            )
        }
    },
)

private val HaokaChargeRegex = Regex("(?:首充|强充)\\s*(\\d+)")

/** 已解码的主图缓存：列表滚回来时不用再解码；与仓库的字节缓存配合，最多 60 张。 */
private object HaokaBitmapCache {
    private val cache = LinkedHashMap<String, ImageBitmap>()
    fun get(url: String): ImageBitmap? = cache[url]
    fun put(url: String, bitmap: ImageBitmap) {
        if (cache.size >= 60) cache.keys.firstOrNull()?.let { cache.remove(it) }
        cache[url] = bitmap
    }
}

/**
 * 流量卡（用户端）：从「关于 → 贡献者」下面进来。
 *
 * 只做用户在意的：月租、流量、通话、首充、下单年龄、归属地、套餐说明、配送/激活、禁发区域。
 * 返佣 / 结算规则 / 商品编码 / 代理账号这些代理侧信息不展示；上架下架由平台接口决定，
 * 列表只列在售商品，下拉即可拿到最新的上下架结果，详情里发现下架会拦下办理。
 */
@Composable
internal fun HaokaScreen(
    platform: CantaPlatform,
    repository: HaokaRepository,
    watchStore: HaokaWatchStore? = null,
    onOpenUpdates: () -> Unit = {},
    onNavigateBack: () -> Unit,
) {
    var refreshKey by remember { mutableIntStateOf(0) }
    var isRefreshing by remember { mutableStateOf(false) }
    val pullState = rememberPullToRefreshState()
    var detailProduct by remember { mutableStateOf<HaokaStoreProduct?>(null) }
    var showWatches by remember { mutableStateOf(false) }
    var watchSub by remember { mutableStateOf(watchStore?.local() ?: HaokaWatchSubscription()) }
    var watchBusy by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val watchSavedText = stringResource(Res.string.haoka_watch_saved)
    val watchFailedText = stringResource(Res.string.haoka_watch_failed)
    val watchEmailHintText = stringResource(Res.string.haoka_watch_email_hint)
    val watchTestSentText = stringResource(Res.string.haoka_watch_test_sent)
    val watchTestFailedText = stringResource(Res.string.haoka_watch_test_failed)

    LaunchedEffect(watchStore) {
        val store = watchStore ?: return@LaunchedEffect
        store.load()?.let { watchSub = it }
    }

    val updateWatches: (HaokaWatchSubscription) -> Unit = { next ->
        watchSub = next
        if (watchStore != null) {
            watchBusy = true
            scope.launch {
                val ok = watchStore.save(next)
                platform.showMessage(
                    if (ok) watchSavedText
                    else if (watchStore.lastError == "email_not_bound") watchEmailHintText
                    else watchFailedText
                )
                if (!ok) watchSub = watchStore.local()
                watchBusy = false
            }
        }
    }
    val toggleProductWatch: (HaokaStoreProduct) -> Unit = { product ->
        if (!watchBusy) {
            val key = product.productIdStr.ifBlank { product.productId }
            if (key.isNotBlank()) {
                val productIds = if (key in watchSub.productIds) {
                    watchSub.productIds - key
                } else {
                    watchSub.productIds + key
                }
                updateWatches(watchSub.copy(productIds = productIds))
            }
        }
    }

    Scaffold(
        topBar = {
            ScreenTopBar(
                title = stringResource(Res.string.haoka_title),
                onNavigateBack = onNavigateBack,
                actions = {
                    IconButton(onClick = { showWatches = true }) {
                        Icon(
                            imageVector = Icons.Rounded.Notifications,
                            contentDescription = stringResource(Res.string.haoka_watch_title),
                        )
                    }
                },
            )
        },
    ) { padding ->
        PullToRefreshBox(
            isRefreshing = isRefreshing,
            onRefresh = {
                isRefreshing = true
                refreshKey++
            },
            state = pullState,
            modifier = Modifier.fillMaxSize().padding(padding),
        ) {
            HaokaStorePane(
                repository = repository,
                platform = platform,
                refreshKey = refreshKey,
                watchedProductIds = watchSub.productIds.toSet(),
                watchBusy = watchBusy,
                onToggleWatch = toggleProductWatch,
                onRefreshFinished = { isRefreshing = false },
                onOpenUpdates = onOpenUpdates,
                modifier = Modifier.fillMaxSize(),
                onOpenDetail = { detailProduct = it },
            )
        }
    }

    detailProduct?.let { product ->
        HaokaProductDetailSheet(
            product = product,
            repository = repository,
            platform = platform,
            onDismiss = { detailProduct = null },
        )
    }

    if (showWatches) {
        HaokaWatchSheet(
            subscription = watchSub,
            emailNotifySupported = watchStore != null,
            busy = watchBusy,
            onChange = updateWatches,
            onOpenUpdates = {
                showWatches = false
                onOpenUpdates()
            },
            onTest = {
                if (watchStore != null) {
                    scope.launch {
                        watchBusy = true
                        val ok = watchStore.sendTest()
                        platform.showMessage(
                            if (ok) watchTestSentText
                            else if (watchStore.lastError == "email_not_bound") watchEmailHintText
                            else watchTestFailedText
                        )
                        watchBusy = false
                    }
                }
            },
            onDismiss = { showWatches = false },
        )
    }
}

@Composable
private fun HaokaStorePane(
    repository: HaokaRepository,
    platform: CantaPlatform,
    refreshKey: Int,
    watchedProductIds: Set<String>,
    watchBusy: Boolean,
    onToggleWatch: (HaokaStoreProduct) -> Unit,
    onRefreshFinished: () -> Unit,
    onOpenUpdates: () -> Unit,
    modifier: Modifier = Modifier,
    onOpenDetail: (HaokaStoreProduct) -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val scope = rememberCoroutineScope()
    val listState = rememberLazyListState()
    val offShelfTip = stringResource(Res.string.haoka_off_shelf_tip)
    val noLinkText = stringResource(Res.string.haoka_no_link)
    val loadFailed = stringResource(Res.string.haoka_load_failed)
    var titleInput by rememberSaveable { mutableStateOf("") }
    var filter by rememberSaveable(stateSaver = HaokaFilterSaver) {
        mutableStateOf(HaokaStoreFilter())
    }
    var provinces by remember { mutableStateOf(emptyList<HaokaProvince>()) }
    var provincesLoading by remember { mutableStateOf(true) }
    var provincesError by remember { mutableStateOf("") }
    var provincesReload by remember { mutableIntStateOf(0) }
    var showLocationSheet by remember { mutableStateOf(false) }
    var showFilterSheet by remember { mutableStateOf(false) }
    var showTongcha by remember { mutableStateOf(false) }
    var catalogChanges by remember { mutableStateOf<HaokaCatalogChanges?>(null) }
    var addedIds by remember { mutableStateOf(emptySet<String>()) }
    var hotIds by remember { mutableStateOf(emptySet<String>()) }
    var showChanges by remember { mutableStateOf(false) }
    var products by remember { mutableStateOf(emptyList<HaokaStoreProduct>()) }
    var displayedFilter by remember { mutableStateOf<HaokaStoreFilter?>(null) }
    val motion = rememberHaokaMotion(products, listState) { item ->
        item.productIdStr.ifBlank { item.productId }.ifBlank { item.name }
    }
    var total by remember { mutableIntStateOf(0) }
    var page by remember { mutableIntStateOf(0) }
    var loading by remember { mutableStateOf(true) }
    var loadingMore by remember { mutableStateOf(false) }
    var hasMore by remember { mutableStateOf(false) }
    var loadMoreJob by remember { mutableStateOf<Job?>(null) }
    var ticket by remember { mutableIntStateOf(0) }
    var orderingId by remember { mutableStateOf<String?>(null) }
    var error by remember { mutableStateOf("") }
    var moreError by remember { mutableStateOf("") }
    val retryText = stringResource(Res.string.haoka_retry)
    var reload by remember { mutableIntStateOf(0) }

    // 地区列表（省份 → 城市）：给地区选择弹层用。
    LaunchedEffect(provincesReload) {
        provincesLoading = true
        provincesError = ""
        provinces = emptyList()
        val result = repository.fetchProvinces()
        val payload = result.data
        if (payload != null) {
            provinces = payload
            provincesError = ""
        } else {
            provincesError = result.error.orEmpty()
        }
        provincesLoading = false
    }

    LaunchedEffect(filter, reload, refreshKey) {
        // 筛选条件变了或点了刷新：上一轮的“加载更多”结果作废，别拼进新列表。
        loadMoreJob?.cancel()
        loadMoreJob = null
        loadingMore = false
        val requestTicket = ++ticket
        val requestedFilter = filter
        loading = true
        error = ""
        moreError = ""
        // 下拉时保留同一筛选的列表，避免先卸载整屏，把请求失败误表现成全部下架。
        val keepRows = displayedFilter == filter && products.isNotEmpty()
        if (!keepRows) products = emptyList()
        // 换了条件 / 刷新后回到顶部，别停在上一次列表的中间。
        if (listState.firstVisibleItemIndex > 0) listState.scrollToItem(0)
        val result = repository.fetchStoreProducts(
            requestedFilter,
            1,
            forceRefresh = refreshKey > 0 || reload > 0,
        )
        ensureActive()
        if (requestTicket != ticket || requestedFilter != filter) return@LaunchedEffect
        val payload = result.data
        if (payload != null) {
            displayedFilter = requestedFilter
            products = payload.items
            total = payload.total
            page = 1
            hasMore = payload.hasMore
        } else if (keepRows) {
            platform.showMessage(loadFailed.replace("%1\$s", result.error.orEmpty()))
        } else {
            products = emptyList()
            total = 0
            page = 0
            hasMore = false
            error = result.error.orEmpty()
        }
        loading = false
        onRefreshFinished()
    }

    // 全店快照对比：首次进入（10 分钟节流）和下拉刷新时检查新上架 / 已下架，并算热销前几名。
    LaunchedEffect(refreshKey) {
        val result = repository.checkCatalogChanges(force = refreshKey > 0) ?: return@LaunchedEffect
        hotIds = result.hotIds
        addedIds = result.added.map { it.id }.toSet()
        catalogChanges = if (result.added.isNotEmpty() || result.removed.isNotEmpty()) result else null
    }

    val applySearch: () -> Unit = {
        filter = filter.copy(title = titleInput.trim())
        reload++
    }

    val loadMore: () -> Unit = {
        if (!loading && !loadingMore && page > 0 && hasMore) {
            loadingMore = true
            moreError = ""
            val startedWith = filter
            val myTicket = ticket + 1
            ticket = myTicket
            loadMoreJob = scope.launch {
                val next = page + 1
                val result = repository.fetchStoreProducts(startedWith, next)
                val payload = result.data
                // 期间换了筛选条件 / 点了刷新 / 又点了一次加载更多：这页结果作废，也不去动新一轮的状态。
                if (myTicket == ticket && startedWith == filter) {
                    if (payload != null) {
                        if (payload.items.isEmpty()) {
                            hasMore = false
                            total = products.size
                        } else {
                            products = products + payload.items
                            total = payload.total
                            page = next
                            hasMore = payload.hasMore
                        }
                    } else {
                        moreError = result.error.orEmpty().ifBlank { retryText }
                    }
                    loadingMore = false
                }
            }
        }
    }

    // 点“立即办理”先查一次详情：已下架就不跳转了，避免列表缓存过期时放进已下架商品。
    val openOrder: (HaokaStoreProduct) -> Unit = { product ->
        if (orderingId == null) {
            orderingId = product.productIdStr.ifBlank { product.productId }
            scope.launch {
                val detail = repository.fetchProductDetail(product.productIdStr, forceRefresh = true).data
                val url = detail?.orderUrl?.takeIf { it.isNotBlank() } ?: product.promotionLink()
                when {
                    detail != null && !detail.onShelf -> platform.showMessage(offShelfTip)
                    url.isBlank() -> platform.showMessage(noLinkText)
                    else -> platform.openUrl(url)
                }
                orderingId = null
            }
        }
    }

    // 滑到列表底部附近自动加载下一页：不用手点“加载更多”，一路滑到底就是全部商品。
    LaunchedEffect(listState) {
        snapshotFlow {
            val info = listState.layoutInfo
            // 等新一页真正排版后再触发，避免用上一帧的加载行位置连续翻页。
            val rows = motion.rows
            hasMore && !loading && !loadingMore && moreError.isBlank() &&
                rows.isNotEmpty() && rows.size == products.size && rows.last().item == products.lastOrNull() &&
                info.visibleItemsInfo.any { visible ->
                    visible.key == rows.last().key || visible.key == rows.getOrNull(rows.lastIndex - 1)?.key
                }
        }
            .distinctUntilChanged()
            .collect { shouldLoad -> if (shouldLoad) loadMore() }
    }

    val activeFilterCount = listOf(
        filter.priceTime != "优惠时间",
        filter.liuLiang != "可用流量",
        filter.tongHua != "通话时长",
    ).count { it }
    val locationLabel = when {
        filter.province == "全部" -> stringResource(Res.string.haoka_region_all)
        filter.city.isBlank() || filter.city == "全部" -> filter.province
        else -> "${filter.province} · ${filter.city}"
    }
    val filterLabel = stringResource(Res.string.haoka_filter) +
        if (activeFilterCount > 0) " · $activeFilterCount" else ""

    LazyColumn(
        modifier = modifier.fillMaxSize().background(FlSurfaceLevel.Page.colorOf(scheme)),
        state = listState,
        contentPadding = PaddingValues(start = 14.dp, end = 14.dp, top = 8.dp, bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                HaokaServiceBar(
                    onOrderLookup = { platform.openUrl(HAOKA_STORE_ORDER_LOOKUP_URL) },
                    onTongcha = { showTongcha = true },
                    onPrivateCards = onOpenUpdates,
                )
                HaokaSearchBar(
                    query = titleInput,
                    onQueryChange = { titleInput = it },
                    onSearch = applySearch,
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    HaokaSelectorPill(
                        icon = Icons.Rounded.LocationOn,
                        label = locationLabel,
                        modifier = Modifier.weight(1f),
                        onClick = { showLocationSheet = true },
                    )
                    HaokaSelectorPill(
                        icon = Icons.Rounded.Tune,
                        label = filterLabel,
                        modifier = Modifier.weight(0.68f),
                        onClick = { showFilterSheet = true },
                    )
                }
                HaokaOperatorRow(
                    selected = filter.operator,
                    onSelect = { op -> if (filter.operator != op) filter = filter.copy(operator = op) },
                    onCarrierSelect = { carrier ->
                        if (filter.operator != carrier) filter = filter.copy(operator = carrier)
                    },
                )
            }
        }

        catalogChanges?.let { changes ->
            item {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(scheme.primaryContainer)
                        .clickable { showChanges = true }
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        Text(
                            text = stringResource(Res.string.haoka_changes_title),
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold,
                            color = scheme.onPrimaryContainer,
                        )
                        Text(
                            text = stringResource(
                                Res.string.haoka_changes_summary,
                                changes.added.size,
                                changes.removed.size,
                            ),
                            style = MaterialTheme.typography.labelSmall,
                            color = scheme.onPrimaryContainer,
                        )
                    }
                    Text(
                        text = stringResource(Res.string.haoka_changes_view),
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = scheme.primary,
                    )
                }
            }
        }

        if ((loading && products.isEmpty()) || (products.isNotEmpty() && motion.rows.isEmpty())) {
            item { HaokaLoadingRow() }
        } else if (motion.rows.isEmpty()) {
            item {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(top = 32.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    if (error.isNotBlank()) {
                        Text(
                            text = stringResource(Res.string.haoka_load_failed, error),
                            style = MaterialTheme.typography.bodySmall,
                            color = scheme.error,
                        )
                        OutlinedButton(onClick = { reload++ }) {
                            Text(stringResource(Res.string.haoka_retry))
                        }
                    } else {
                        Text(
                            text = stringResource(Res.string.haoka_empty),
                            style = MaterialTheme.typography.bodyMedium,
                            color = scheme.onSurfaceVariant,
                        )
                    }
                }
            }
        } else {
            item {
                Text(
                    text = stringResource(Res.string.haoka_total, if (total > 0) total else products.size),
                    style = MaterialTheme.typography.labelSmall,
                    color = scheme.onSurfaceVariant,
                )
            }
            items(motion.rows, key = { it.key }) { row ->
                val product = row.item
                val productKey = product.productIdStr.ifBlank { product.productId }
                HaokaMotionCard(motion, row.key) {
                    HaokaStoreProductCard(
                        product = product,
                        repository = repository,
                        ordering = orderingId == productKey,
                        isNew = productKey in addedIds,
                        isHot = productKey in hotIds,
                        hasActivity = haokaHasPromo(product),
                        watched = productKey in watchedProductIds,
                        watchBusy = watchBusy,
                        onToggleWatch = { if (!motion.departing(row.key)) onToggleWatch(product) },
                        onOpenDetail = { if (!motion.departing(row.key)) onOpenDetail(product) },
                        onOrder = { if (!motion.departing(row.key)) openOrder(product) },
                    )
                }
            }
            if (moreError.isNotBlank()) {
                item {
                    Text(
                        text = stringResource(Res.string.haoka_more_failed, moreError),
                        style = MaterialTheme.typography.labelSmall,
                        color = scheme.error,
                    )
                }
            }
            if (hasMore) {
                item {
                    OutlinedButton(
                        onClick = loadMore,
                        enabled = !loadingMore,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        if (loadingMore) {
                            CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                        } else {
                            Text(stringResource(Res.string.haoka_load_more))
                        }
                    }
                }
            }
        }
    }

    if (showLocationSheet) {
        HaokaLocationSheet(
            provinces = provinces,
            loading = provincesLoading,
            error = provincesError,
            initialProvince = filter.province,
            initialCity = filter.city,
            onRetry = { provincesReload++ },
            onApply = { province, city ->
                if (filter.province != province || filter.city != city) {
                    filter = filter.copy(province = province, city = city)
                }
            },
            onUseLocation = {
                scope.launch {
                    val location = repository.fetchLocation().data
                    if (location != null) {
                        if (filter.province != location.province || filter.city != location.city) {
                            filter = filter.copy(province = location.province, city = location.city)
                        }
                        showLocationSheet = false
                    }
                }
            },
            onDismiss = { showLocationSheet = false },
        )
    }
    if (showFilterSheet) {
        HaokaFilterSheet(
            current = filter,
            onApply = { next -> filter = next },
            onDismiss = { showFilterSheet = false },
        )
    }
    if (showTongcha) {
        HaokaTongchaDialog(
            onOpenUrl = { url -> platform.openUrl(url) },
            onDismiss = { showTongcha = false },
        )
    }
    catalogChanges?.let { changes ->
        if (showChanges) {
            HaokaChangesSheet(changes = changes, onDismiss = { showChanges = false })
        }
    }
}

/** 圆角搜索条：放大镜 + 输入 + 清空 + 右侧圆形搜索按钮（与 H5 首页的灰底搜索框同一种观感）。 */
@Composable
private fun HaokaSearchBar(
    query: String,
    onQueryChange: (String) -> Unit,
    onSearch: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(scheme.surfaceContainerHigh)
            .padding(start = 14.dp, end = 6.dp, top = 5.dp, bottom = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = Icons.Rounded.Search,
            contentDescription = null,
            tint = scheme.onSurfaceVariant,
            modifier = Modifier.size(20.dp),
        )
        Spacer(Modifier.width(8.dp))
        BasicTextField(
            value = query,
            onValueChange = onQueryChange,
            modifier = Modifier.weight(1f),
            singleLine = true,
            textStyle = MaterialTheme.typography.bodyMedium.copy(color = scheme.onSurface),
            cursorBrush = SolidColor(scheme.primary),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { onSearch() }),
            decorationBox = { inner ->
                Box(contentAlignment = Alignment.CenterStart) {
                    if (query.isEmpty()) {
                        Text(
                            text = stringResource(Res.string.haoka_search_hint),
                            style = MaterialTheme.typography.bodyMedium,
                            color = scheme.onSurfaceVariant,
                        )
                    }
                    inner()
                }
            },
        )
        if (query.isNotEmpty()) {
            IconButton(
                onClick = {
                    onQueryChange("")
                    onSearch()
                },
                modifier = Modifier.size(34.dp),
            ) {
                Icon(
                    imageVector = Icons.Rounded.Close,
                    contentDescription = null,
                    tint = scheme.onSurfaceVariant,
                    modifier = Modifier.size(18.dp),
                )
            }
        }
        Box(
            modifier = Modifier
                .size(36.dp)
                .clip(CircleShape)
                .background(scheme.primary)
                .clickable(role = Role.Button, onClick = onSearch),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = Icons.Rounded.Search,
                contentDescription = stringResource(Res.string.search),
                tint = scheme.onPrimary,
                modifier = Modifier.size(19.dp),
            )
        }
    }
}

/** 地区 / 筛选的胶囊按钮。 */
@Composable
private fun HaokaSelectorPill(
    icon: ImageVector,
    label: String,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .background(scheme.surfaceContainerHigh)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = scheme.primary,
            modifier = Modifier.size(18.dp),
        )
        Spacer(Modifier.width(6.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = scheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        Icon(
            imageVector = Icons.Rounded.KeyboardArrowDown,
            contentDescription = null,
            tint = scheme.onSurfaceVariant,
            modifier = Modifier.size(18.dp),
        )
    }
}

private data class HaokaServiceAction(
    val label: String,
    val icon: ImageVector,
    val onClick: () -> Unit,
)

/** 服务集中在搜索上方；空间不足时整项换行，图标始终在文字前。 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun HaokaServiceBar(
    onOrderLookup: () -> Unit,
    onTongcha: () -> Unit,
    onPrivateCards: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val actions = listOf(
        HaokaServiceAction(stringResource(Res.string.haoka_order_lookup), Icons.Rounded.ReceiptLong, onOrderLookup),
        HaokaServiceAction(stringResource(Res.string.haoka_tongcha), Icons.Rounded.VerifiedUser, onTongcha),
        HaokaServiceAction(stringResource(Res.string.haoka_private_title), Icons.Rounded.SimCard, onPrivateCards),
    )
    val labelStyle = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Medium)
    val measurer = rememberTextMeasurer()
    val labelWidth = actions.maxOf { action ->
        measurer.measure(action.label, style = labelStyle, maxLines = 1).size.width
    }
    val minItemWidth = with(LocalDensity.current) { labelWidth.toDp() } + 46.dp
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = scheme.surfaceContainerLow,
        border = BorderStroke(1.dp, scheme.outlineVariant.copy(alpha = 0.45f)),
    ) {
        BoxWithConstraints(Modifier.padding(4.dp)) {
            val columns = if (maxWidth >= minItemWidth * 3 + 8.dp) 3 else 1
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
                maxItemsInEachRow = columns,
            ) {
                actions.forEach { action ->
                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .clickable(role = Role.Button, onClick = action.onClick)
                            .padding(horizontal = 10.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(
                            6.dp,
                            if (columns == 3) Alignment.CenterHorizontally else Alignment.Start,
                        ),
                    ) {
                        Icon(
                            imageVector = action.icon,
                            contentDescription = null,
                            tint = scheme.primary,
                            modifier = Modifier.size(18.dp),
                        )
                        Text(
                            text = action.label,
                            modifier = Modifier.weight(1f, fill = false),
                            style = labelStyle,
                            color = scheme.onSurface,
                        )
                    }
                }
            }
        }
    }
}

/** 分类与运营商分两行；运营商在常规宽度下四等分，大字号下整项换行。 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun HaokaOperatorRow(
    selected: String,
    onSelect: (String) -> Unit,
    onCarrierSelect: (String) -> Unit,
) {
    val allLabel = stringResource(Res.string.haoka_all)
    val measurer = rememberTextMeasurer()
    val labelStyle = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold)
    val labelWidth = HaokaCarrierFilters.maxOf { carrier ->
        measurer.measure(carrier.operatorFilter, style = labelStyle, maxLines = 1).size.width
    }
    val minItemWidth = (with(LocalDensity.current) { labelWidth.toDp() } + 28.dp).coerceAtLeast(48.dp)
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            HaokaOperatorChip(label = allLabel, selected = selected == "精选") { onSelect("精选") }
            HaokaOperatorChip(label = "宽带", selected = selected == "宽带") { onSelect("宽带") }
            HaokaOperatorChip(
                label = stringResource(Res.string.haoka_other_operator),
                selected = selected == "特殊品",
            ) { onSelect("特殊品") }
        }
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val columns = when {
                maxWidth >= minItemWidth * 4 + 24.dp -> 4
                maxWidth >= minItemWidth * 2 + 8.dp -> 2
                else -> 1
            }
            FlowRow(
                modifier = Modifier.fillMaxWidth().selectableGroup(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                maxItemsInEachRow = columns,
            ) {
                HaokaCarrierFilters.forEach { carrier ->
                    val operator = carrier.operatorFilter
                    HaokaCarrierFilter(
                        carrier = carrier,
                        selected = selected == operator,
                        onClick = { onCarrierSelect(operator) },
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }
    }
}

@Composable
private fun HaokaCarrierFilter(
    carrier: HaokaCarrier,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val operator = carrier.operatorFilter
    val scheme = MaterialTheme.colorScheme
    val tint = haokaOperatorColor(operator)
    Row(
        modifier = modifier
            .heightIn(min = 48.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(if (selected) tint.copy(alpha = 0.12f) else scheme.surfaceContainerLow)
            .selectable(selected = selected, role = Role.RadioButton, onClick = onClick)
            .padding(horizontal = 4.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterHorizontally),
    ) {
        HaokaCarrierLogo(carrier, size = 16.dp)
        Text(
            text = operator,
            modifier = Modifier.weight(1f, fill = false),
            style = MaterialTheme.typography.labelMedium,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            color = if (selected) tint else scheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun HaokaOperatorChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(percent = 50))
            .background(if (selected) scheme.primary else scheme.surfaceContainerHigh)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Box(
            modifier = Modifier
                .size(6.dp)
                .clip(CircleShape)
                .background(if (selected) scheme.onPrimary else haokaOperatorColor(label)),
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            color = if (selected) scheme.onPrimary else scheme.onSurfaceVariant,
        )
    }
}

private fun haokaOperatorColor(label: String): Color = when (label) {
    "移动" -> Color(0xFF1E88E5)
    "联通" -> Color(0xFFE53935)
    "电信" -> Color(0xFF1565C0)
    "广电" -> Color(0xFF7B1FA2)
    "精选" -> Color(0xFFF59E0B)
    "特殊品" -> Color(0xFF6D4C41)
    "宽带" -> Color(0xFF00897B)
    else -> Color(0xFF9E9E9E)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun HaokaStoreProductCard(
    product: HaokaStoreProduct,
    repository: HaokaRepository,
    ordering: Boolean,
    isNew: Boolean,
    isHot: Boolean,
    hasActivity: Boolean,
    watched: Boolean,
    watchBusy: Boolean,
    onToggleWatch: () -> Unit,
    onOpenDetail: () -> Unit,
    onOrder: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val link = product.promotionLink()
    val salesText = haokaSalesText(product.sales)
    val newLabel = stringResource(Res.string.haoka_badge_new)
    val hotLabel = stringResource(Res.string.haoka_badge_hot)
    val promoLabel = stringResource(Res.string.haoka_badge_activity)
    val recommendedLabel = stringResource(Res.string.haoka_recommended)
    val badges = buildList {
        if (isNew) add(newLabel to Color(0xFF16A34A))
        if (isHot) add(hotLabel to Color(0xFFEA580C))
        if (product.recommended) add(recommendedLabel to scheme.error)
        if (hasActivity) add(promoLabel to Color(0xFFD97706))
    }
    val chargeAmount = haokaChargeAmount(product.keywords)
    val ageValue = haokaAgeValue(product.age1, product.age2)
    val belongValue = haokaBelongValue(product.keywords)
    val attrs = buildList {
        if (chargeAmount.isNotBlank()) add("首充" to chargeAmount)
        if (ageValue.isNotBlank()) add("下单年龄" to ageValue)
        if (belongValue.isNotBlank()) add("归属地" to belongValue)
    }
    val dataParts = buildList {
        if (haokaHasAmount(product.generalData)) add("${product.generalData}G 通用")
        if (haokaHasAmount(product.directData)) add("${product.directData}G 定向")
        if (haokaHasAmount(product.minutes)) add("${product.minutes} 分钟")
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(FlSurfaceLevel.Card.colorOf(scheme))
            .border(0.5.dp, scheme.outlineVariant.copy(alpha = 0.35f), RoundedCornerShape(16.dp))
            .clickable { onOpenDetail() }
            .padding(14.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = product.name,
                modifier = Modifier.weight(1f),
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                color = scheme.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            HaokaCarrierLogo(product.isp, size = 28.dp)
        }
        if (badges.isNotEmpty()) {
            Spacer(Modifier.height(6.dp))
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                badges.forEach { (text, color) ->
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(percent = 50))
                            .background(color.copy(alpha = 0.14f))
                            .padding(horizontal = 8.dp, vertical = 3.dp),
                    ) {
                        Text(
                            text = text,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = color,
                        )
                    }
                }
            }
        }

        Spacer(Modifier.height(10.dp))
        Row(verticalAlignment = Alignment.Top) {
            // 商品图整张完整显示（Contain），不再裁掉海报两边的字。
            Box(modifier = Modifier.size(width = 112.dp, height = 104.dp)) {
                HaokaRemoteImage(
                    url = product.image,
                    repository = repository,
                    modifier = Modifier.matchParentSize().clip(RoundedCornerShape(12.dp)),
                )
            }
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                Row(verticalAlignment = Alignment.Bottom) {
                    Text(
                        text = if (product.nowPrice.isBlank()) "¥--" else "¥${product.nowPrice}",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        color = scheme.error,
                    )
                    if (product.priceUnit.isNotBlank()) {
                        Spacer(Modifier.width(4.dp))
                        Text(
                            text = product.priceUnit,
                            style = MaterialTheme.typography.labelSmall,
                            color = scheme.onSurfaceVariant,
                            maxLines = 1,
                        )
                    }
                    if (product.oldPrice.isNotBlank() && product.oldPrice != product.nowPrice) {
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = "¥${product.oldPrice}",
                            style = MaterialTheme.typography.labelSmall,
                            color = scheme.onSurfaceVariant,
                            textDecoration = TextDecoration.LineThrough,
                            maxLines = 1,
                        )
                    }
                    if (salesText.isNotBlank()) {
                        Spacer(Modifier.weight(1f))
                        Text(
                            text = stringResource(Res.string.haoka_sales, salesText),
                            style = MaterialTheme.typography.labelSmall,
                            color = scheme.onSurfaceVariant,
                            maxLines = 1,
                        )
                    }
                }
                if (dataParts.isNotEmpty()) {
                    Text(
                        text = dataParts.joinToString(" · "),
                        style = MaterialTheme.typography.labelMedium,
                        color = scheme.onSurface,
                    )
                }
                if (attrs.isNotEmpty()) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        attrs.forEach { (label, value) ->
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = value,
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    color = scheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = label,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = scheme.onSurfaceVariant,
                                    maxLines = 1,
                                )
                            }
                        }
                    }
                }
            }
        }

        if (product.keywords.isNotEmpty()) {
            Spacer(Modifier.height(10.dp))
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                product.keywords.forEach { keyword -> HaokaTag(keyword) }
            }
        }

        Spacer(Modifier.height(12.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(
                onClick = onToggleWatch,
                enabled = !watchBusy,
                modifier = Modifier.size(40.dp),
            ) {
                Icon(
                    imageVector = if (watched) Icons.Rounded.Star else Icons.Rounded.StarBorder,
                    contentDescription = stringResource(Res.string.haoka_watch_product),
                    tint = if (watched) Color(0xFFD97706) else scheme.onSurfaceVariant,
                )
            }
            OutlinedButton(
                onClick = onOpenDetail,
                modifier = Modifier.weight(1f),
                shape = RoundedCornerShape(percent = 50),
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
            ) {
                Text(stringResource(Res.string.haoka_details))
            }
            Button(
                onClick = onOrder,
                enabled = !ordering && link.isNotBlank(),
                modifier = Modifier.weight(1f),
                shape = RoundedCornerShape(percent = 50),
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
            ) {
                if (ordering) {
                    CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                } else {
                    Text(stringResource(Res.string.haoka_open))
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
internal fun HaokaProductDetailSheet(
    product: HaokaStoreProduct,
    repository: HaokaRepository,
    platform: CantaPlatform,
    onDismiss: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val offShelfTip = stringResource(Res.string.haoka_off_shelf_tip)
    var loading by remember(product.productIdStr) { mutableStateOf(true) }
    var error by remember(product.productIdStr) { mutableStateOf("") }
    var detail by remember(product.productIdStr) { mutableStateOf<HaokaProductDetail?>(null) }
    var retry by remember(product.productIdStr) { mutableIntStateOf(0) }

    LaunchedEffect(product.productIdStr, retry) {
        loading = true
        error = ""
        val result = repository.fetchProductDetail(product.productIdStr)
        val payload = result.data
        if (payload != null) {
            detail = payload
        } else {
            detail = null
            error = result.error.orEmpty()
        }
        loading = false
    }

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(start = 16.dp, end = 16.dp, bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = stringResource(Res.string.haoka_detail_title),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
            )

            val loaded = detail
            when {
                loading -> HaokaLoadingRow()

                loaded == null -> {
                    Text(
                        text = stringResource(Res.string.haoka_load_failed, error),
                        style = MaterialTheme.typography.bodySmall,
                        color = scheme.error,
                    )
                    OutlinedButton(onClick = { retry++ }) {
                        Text(stringResource(Res.string.haoka_retry))
                    }
                }

                else -> {
                    val d = loaded
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        HaokaRemoteImage(
                            url = d.image.ifBlank { product.image },
                            repository = repository,
                            modifier = Modifier.size(56.dp).clip(RoundedCornerShape(10.dp)),
                        )
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(5.dp),
                        ) {
                            Text(
                                text = d.name.ifBlank { product.name },
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold,
                            )
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(percent = 50))
                                    .background(
                                        if (d.onShelf) scheme.primary.copy(alpha = 0.12f)
                                        else scheme.error.copy(alpha = 0.12f),
                                    )
                                    .padding(horizontal = 8.dp, vertical = 3.dp),
                            ) {
                                Text(
                                    text = if (d.onShelf) {
                                        stringResource(Res.string.haoka_in_sale)
                                    } else {
                                        stringResource(Res.string.haoka_off_shelf)
                                    },
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = if (d.onShelf) scheme.primary else scheme.error,
                                )
                            }
                        }
                    }
                    if (!d.onShelf) {
                        Text(
                            text = d.offShelfMessage.ifBlank { offShelfTip },
                            style = MaterialTheme.typography.bodySmall,
                            color = scheme.error,
                        )
                    }

                    val currentPrice = d.nowPrice.ifBlank { product.nowPrice }
                    val priceLine = buildString {
                        append(if (currentPrice.isBlank()) "¥--" else "¥$currentPrice")
                        val unit = product.priceUnit
                        if (unit.isNotBlank()) append(" · $unit")
                        if (d.oldPrice.isNotBlank() && d.oldPrice != currentPrice) {
                            append("（原价 ¥${d.oldPrice}）")
                        }
                    }
                    Text(
                        text = priceLine,
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        color = scheme.error,
                    )

                    val dataParts = buildList {
                        val general = d.generalData.ifBlank { product.generalData }
                        val direct = d.directData.ifBlank { product.directData }
                        val minutes = d.minutes.ifBlank { product.minutes }
                        if (haokaHasAmount(general)) add("${general}G 通用流量")
                        if (haokaHasAmount(direct)) add("${direct}G 定向流量")
                        if (haokaHasAmount(minutes)) add("${minutes} 分钟通话")
                    }
                    if (dataParts.isNotEmpty()) {
                        Text(
                            text = dataParts.joinToString(" · "),
                            style = MaterialTheme.typography.bodySmall,
                            color = scheme.onSurfaceVariant,
                        )
                    }

                    HaokaDetailRow("运营商", d.operator.ifBlank { product.isp })
                    HaokaDetailRow("套餐内容", d.taocan.ifBlank { product.taocan })
                    HaokaDetailRow("归属地", haokaBelongValue(product.keywords))
                    HaokaDetailRow("首充", haokaChargeAmount(product.keywords))
                    HaokaDetailRow("下单年龄", d.ages.ifBlank { haokaAgeValue(product.age1, product.age2) })
                    HaokaDetailRow("合约期", d.contractPeriod)
                    HaokaDetailRow("配送方式", d.expressMeth)
                    HaokaDetailRow("激活方式", d.actMeth)
                    HaokaDetailRow("注销方式", d.offMeth)
                    HaokaDetailRow("禁发区域", d.noCitys)
                    HaokaDetailRow("套餐说明", d.packageDetail)
                    HaokaDetailRow("优惠说明", d.offerDetail)
                    if (d.range.isNotBlank() && d.range != "无") {
                        HaokaDetailRow("其他说明", d.range)
                    }

                    if (product.keywords.isNotEmpty()) {
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            product.keywords.forEach { keyword -> HaokaTag(keyword) }
                        }
                    }

                    val orderUrl = d.orderUrl.ifBlank { product.promotionLink() }
                    Spacer(Modifier.height(4.dp))
                    Button(
                        onClick = { if (orderUrl.isNotBlank()) platform.openUrl(orderUrl) },
                        enabled = d.onShelf && orderUrl.isNotBlank(),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(stringResource(Res.string.haoka_open))
                    }
                    if (d.onShelf && orderUrl.isBlank()) {
                        Text(
                            text = stringResource(Res.string.haoka_no_link),
                            style = MaterialTheme.typography.labelSmall,
                            color = scheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun HaokaWatchSheet(
    subscription: HaokaWatchSubscription,
    emailNotifySupported: Boolean,
    busy: Boolean,
    onChange: (HaokaWatchSubscription) -> Unit,
    onOpenUpdates: () -> Unit,
    onTest: () -> Unit,
    onDismiss: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val mobileSelected = HAOKA_WATCH_MOBILE in subscription.categories
    val broadbandSelected = HAOKA_WATCH_BROADBAND in subscription.categories
    val emailReady = subscription.email.isNotBlank()
    fun toggle(category: String) {
        val categories = if (category in subscription.categories) {
            subscription.categories - category
        } else {
            subscription.categories + category
        }
        onChange(subscription.copy(categories = categories))
    }

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(start = 18.dp, end = 18.dp, bottom = 30.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Text(
                text = stringResource(Res.string.haoka_watch_title),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
            )
            Text(
                text = stringResource(Res.string.haoka_watch_note),
                style = MaterialTheme.typography.bodySmall,
                color = scheme.onSurfaceVariant,
            )
            if (subscription.productIds.isNotEmpty()) {
                Text(
                    text = stringResource(Res.string.haoka_watch_products_count, subscription.productIds.size),
                    style = MaterialTheme.typography.labelMedium,
                    color = scheme.primary,
                )
            }
            HaokaWatchOption(
                title = stringResource(Res.string.haoka_watch_mobile),
                selected = mobileSelected,
                enabled = emailReady && !busy,
                onClick = { toggle(HAOKA_WATCH_MOBILE) },
            )
            HaokaWatchOption(
                title = stringResource(Res.string.haoka_watch_broadband),
                selected = broadbandSelected,
                enabled = emailReady && !busy,
                onClick = { toggle(HAOKA_WATCH_BROADBAND) },
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(Res.string.haoka_watch_email),
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Medium,
                    )
                    Text(
                        text = subscription.email.ifBlank {
                            stringResource(Res.string.haoka_watch_email_hint)
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = scheme.onSurfaceVariant,
                    )
                }
                Switch(
                    checked = subscription.emailNotify,
                    enabled = emailNotifySupported && emailReady && !busy,
                    onCheckedChange = { onChange(subscription.copy(emailNotify = it)) },
                )
            }
            OutlinedButton(
                onClick = onTest,
                enabled = emailNotifySupported && !busy && subscription.email.isNotBlank(),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(stringResource(Res.string.haoka_watch_test))
            }
            TextButton(
                onClick = onOpenUpdates,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(stringResource(Res.string.haoka_updates_view))
            }
        }
    }
}

@Composable
private fun HaokaWatchOption(
    title: String,
    selected: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(if (selected) scheme.primaryContainer else scheme.surfaceContainerHigh)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = title,
            modifier = Modifier.weight(1f),
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            color = if (selected) scheme.onPrimaryContainer else scheme.onSurface,
        )
        if (selected) {
            Text(
                text = stringResource(Res.string.haoka_confirm),
                style = MaterialTheme.typography.labelMedium,
                color = scheme.primary,
            )
        }
    }
}

/** 地区选择弹层：先选省份，再选城市；“全省/全市”用“全部”表示，与接口约定一致。 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun HaokaLocationSheet(
    provinces: List<HaokaProvince>,
    loading: Boolean,
    error: String,
    initialProvince: String,
    initialCity: String,
    onRetry: () -> Unit,
    onApply: (String, String) -> Unit,
    onUseLocation: () -> Unit,
    onDismiss: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var selectedProvince by remember(initialProvince, initialCity) { mutableStateOf(initialProvince) }
    var selectedCity by remember(initialProvince, initialCity) { mutableStateOf(initialCity) }
    val cityOptions = remember(provinces, selectedProvince) {
        val base = provinces.firstOrNull { it.name == selectedProvince }?.cities.orEmpty()
        listOf("全部") + base.filter { it != "全部" }
    }

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(start = 16.dp, end = 16.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = stringResource(Res.string.haoka_select_region),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f),
                )
                TextButton(onClick = onUseLocation) {
                    Text(
                        text = stringResource(Res.string.haoka_use_location),
                        style = MaterialTheme.typography.labelMedium,
                    )
                }
            }
            Text(
                text = stringResource(Res.string.haoka_region_hint),
                style = MaterialTheme.typography.labelSmall,
                color = scheme.onSurfaceVariant,
            )
            when {
                loading -> HaokaLoadingRow()

                provinces.isEmpty() -> {
                    Text(
                        text = error.ifBlank { stringResource(Res.string.haoka_region_unavailable) },
                        style = MaterialTheme.typography.bodySmall,
                        color = scheme.error,
                    )
                    OutlinedButton(onClick = onRetry) {
                        Text(stringResource(Res.string.haoka_retry))
                    }
                }

                else -> {
                    Text(
                        text = stringResource(Res.string.haoka_province),
                        style = MaterialTheme.typography.labelMedium,
                        color = scheme.onSurfaceVariant,
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        provinces.forEach { province ->
                            HaokaFilterChip(province.name, selected = selectedProvince == province.name) {
                                if (selectedProvince != province.name) {
                                    selectedProvince = province.name
                                    selectedCity = "全部"
                                }
                            }
                        }
                    }
                    if (selectedProvince != "全部") {
                        Spacer(Modifier.height(2.dp))
                        Text(
                            text = stringResource(Res.string.haoka_city),
                            style = MaterialTheme.typography.labelMedium,
                            color = scheme.onSurfaceVariant,
                        )
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            cityOptions.forEach { city ->
                                HaokaFilterChip(city, selected = selectedCity == city) {
                                    selectedCity = city
                                }
                            }
                        }
                    }
                }
            }
            Button(
                onClick = {
                    onApply(
                        selectedProvince.ifBlank { "全部" },
                        selectedCity.ifBlank { "全部" },
                    )
                    onDismiss()
                },
                enabled = provinces.isNotEmpty(),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(stringResource(Res.string.haoka_confirm))
            }
        }
    }
}

/** 筛选弹层：优惠时长 / 流量 / 通话三组胶囊，重置与确定。 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun HaokaFilterSheet(
    current: HaokaStoreFilter,
    onApply: (HaokaStoreFilter) -> Unit,
    onDismiss: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var priceTime by remember(current) { mutableStateOf(current.priceTime) }
    var liuLiang by remember(current) { mutableStateOf(current.liuLiang) }
    var tongHua by remember(current) { mutableStateOf(current.tongHua) }
    val any = stringResource(Res.string.haoka_filter_any)
    val periodOptions = listOf(
        HaokaFilterOption(any, "优惠时间"),
        HaokaFilterOption("半年", "半年"),
        HaokaFilterOption("一年", "一年"),
        HaokaFilterOption("两年", "两年"),
    )
    val dataOptions = listOf(
        HaokaFilterOption(any, "可用流量"),
        HaokaFilterOption("100G以内", "100G以内"),
        HaokaFilterOption("100G-200G", "100G-200G"),
        HaokaFilterOption("200G以上", "200G以上"),
    )
    val minuteOptions = listOf(
        HaokaFilterOption(any, "通话时长"),
        HaokaFilterOption("100分钟以内", "100分钟以内"),
        HaokaFilterOption("100-200分钟", "100-200分钟"),
        HaokaFilterOption("200分钟以上", "200分钟以上"),
    )

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(start = 16.dp, end = 16.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Text(
                text = stringResource(Res.string.haoka_filter),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
            )
            HaokaFilterGroup(
                title = stringResource(Res.string.haoka_filter_period),
                options = periodOptions,
                selectedValue = priceTime,
                onSelect = { priceTime = it },
            )
            HaokaFilterGroup(
                title = stringResource(Res.string.haoka_filter_data),
                options = dataOptions,
                selectedValue = liuLiang,
                onSelect = { liuLiang = it },
            )
            HaokaFilterGroup(
                title = stringResource(Res.string.haoka_filter_minutes),
                options = minuteOptions,
                selectedValue = tongHua,
                onSelect = { tongHua = it },
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                OutlinedButton(
                    onClick = {
                        priceTime = "优惠时间"
                        liuLiang = "可用流量"
                        tongHua = "通话时长"
                    },
                    modifier = Modifier.weight(1f),
                ) {
                    Text(stringResource(Res.string.haoka_reset))
                }
                Button(
                    onClick = {
                        onApply(
                            current.copy(
                                priceTime = priceTime,
                                liuLiang = liuLiang,
                                tongHua = tongHua,
                            ),
                        )
                        onDismiss()
                    },
                    modifier = Modifier.weight(1f),
                ) {
                    Text(stringResource(Res.string.haoka_confirm))
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun HaokaFilterGroup(
    title: String,
    options: List<HaokaFilterOption>,
    selectedValue: String,
    onSelect: (String) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(
            text = title,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            options.forEach { option ->
                HaokaFilterChip(option.label, selected = selectedValue == option.value) {
                    onSelect(option.value)
                }
            }
        }
    }
}

/** 新上架 / 已下架明细：本机快照对比的结果（不是平台推送）。 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun HaokaChangesSheet(
    changes: HaokaCatalogChanges,
    onDismiss: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val newColor = Color(0xFF16A34A)
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(start = 16.dp, end = 16.dp, bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = stringResource(Res.string.haoka_changes_title),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
            )
            Text(
                text = stringResource(Res.string.haoka_changes_note),
                style = MaterialTheme.typography.labelSmall,
                color = scheme.onSurfaceVariant,
            )
            if (changes.added.isNotEmpty()) {
                Text(
                    text = stringResource(Res.string.haoka_changes_new_title) + " · ${changes.added.size}",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = newColor,
                )
                changes.added.forEach { item -> HaokaChangeRow(item.name, newColor) }
            }
            if (changes.removed.isNotEmpty()) {
                Spacer(Modifier.height(4.dp))
                Text(
                    text = stringResource(Res.string.haoka_changes_removed_title) + " · ${changes.removed.size}",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = scheme.onSurfaceVariant,
                )
                changes.removed.forEach { item -> HaokaChangeRow(item.name, scheme.onSurfaceVariant) }
            }
        }
    }
}

@Composable
private fun HaokaChangeRow(name: String, dotColor: Color) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Box(
            modifier = Modifier
                .size(6.dp)
                .clip(CircleShape)
                .background(dotColor),
        )
        Text(
            text = name,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.weight(1f),
        )
    }
}

@Composable
private fun HaokaDetailRow(label: String, value: String) {
    if (value.isBlank()) return
    Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.width(76.dp),
        )
        Spacer(Modifier.width(8.dp))
        Text(
            text = value,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.weight(1f),
        )
    }
}

@Composable
internal fun HaokaRemoteImage(
    url: String,
    repository: HaokaRepository,
    modifier: Modifier,
) {
    var bitmap by remember(url) { mutableStateOf(HaokaBitmapCache.get(url)) }
    LaunchedEffect(url) {
        if (bitmap != null || url.isBlank()) return@LaunchedEffect
        val bytes = repository.fetchImageBytes(url) ?: return@LaunchedEffect
        val decoded = runCatching { bytes.decodeToImageBitmap() }.getOrNull() ?: return@LaunchedEffect
        HaokaBitmapCache.put(url, decoded)
        bitmap = decoded
    }
    Box(
        modifier = modifier.background(MaterialTheme.colorScheme.surfaceContainerHigh),
        contentAlignment = Alignment.Center,
    ) {
        val image = bitmap
        if (image != null) {
            Image(
                bitmap = image,
                contentDescription = null,
                contentScale = ContentScale.Fit,
                modifier = Modifier.matchParentSize(),
            )
        }
    }
}

@Composable
private fun HaokaLoadingRow() {
    Row(
        modifier = Modifier.fillMaxWidth().padding(top = 36.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CircularProgressIndicator(modifier = Modifier.size(22.dp), strokeWidth = 2.dp)
        Spacer(Modifier.width(8.dp))
        Text(
            text = stringResource(Res.string.haoka_loading),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun HaokaFilterChip(text: String, selected: Boolean, onClick: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Text(
        text = text,
        style = MaterialTheme.typography.labelMedium,
        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
        color = if (selected) scheme.onPrimary else scheme.onSurfaceVariant,
        modifier = Modifier
            .clip(RoundedCornerShape(percent = 50))
            .background(if (selected) scheme.primary else scheme.surfaceContainerHigh)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 7.dp),
    )
}

@Composable
private fun HaokaTag(text: String) {
    val scheme = MaterialTheme.colorScheme
    Text(
        text = text,
        style = MaterialTheme.typography.labelSmall,
        color = scheme.onSurfaceVariant,
        modifier = Modifier
            .clip(RoundedCornerShape(percent = 50))
            .background(scheme.surfaceContainerHigh)
            .padding(horizontal = 8.dp, vertical = 3.dp),
    )
}

/** 从关键词里找首充/强充金额；找不到返回空串（不臆造）。 */
private fun haokaChargeAmount(keywords: List<String>): String {
    val hit = keywords.firstNotNullOfOrNull { HaokaChargeRegex.find(it) } ?: return ""
    return "¥${hit.groupValues[1]}"
}

/** 从关键词里找归属地说明（如“收货地归属地” → “收货地”）；找不到返回空串。 */
private fun haokaBelongValue(keywords: List<String>): String {
    val hit = keywords.firstOrNull { it.contains("归属地") } ?: return ""
    val value = hit.replace("归属地", "").trim()
    return value.ifBlank { "按运营商规定" }
}

private fun haokaAgeValue(age1: Int, age2: Int): String = when {
    age1 > 0 && age2 > 0 -> "$age1-$age2 周岁"
    age1 > 0 -> "$age1 周岁起"
    age2 > 0 -> "$age2 周岁以下"
    else -> ""
}

/** 流量 / 分钟这类数字字段：0 不展示，避免“0G 定向 / 0 分钟”这种噪音。 */
private fun haokaHasAmount(value: String): Boolean {
    val trimmed = value.trim()
    if (trimmed.isEmpty()) return false
    val number = trimmed.toDoubleOrNull()
    return if (number != null) number > 0 else true
}

/** 是否带优惠活动（关键词 / 套餐文案里有活动、权益、首充、赠送这类字样）。 */
private fun haokaHasPromo(product: HaokaStoreProduct): Boolean {
    val text = buildString {
        append(product.name)
        append(' ')
        append(product.taocan)
        product.keywords.forEach { keyword ->
            append(' ')
            append(keyword)
        }
    }
    return listOf("活动", "权益", "首充", "复充", "赠送", "免费领取", "优惠").any { text.contains(it) }
}

/** 领取人数：上万缩成“30.8万+”，不显示一长串原始数字。 */
private fun haokaSalesText(sales: Long): String = when {
    sales <= 0L -> ""
    sales >= 10000L -> {
        val wan = sales / 10000L
        val rest = (sales % 10000L) / 1000L
        "${wan}.${rest}万+"
    }
    else -> "$sales"
}
