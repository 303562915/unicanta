package io.github.samolego.canta.ui.screen

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.samolego.canta.core.CantaPlatform
import io.github.samolego.canta.data.haoka.HaokaProductDetail
import io.github.samolego.canta.data.haoka.HaokaRepository
import io.github.samolego.canta.data.haoka.HaokaStoreFilter
import io.github.samolego.canta.data.haoka.HaokaStoreProduct
import io.github.samolego.canta.data.haoka.promotionLink
import io.github.samolego.canta.ui.component.ScreenTopBar
import io.github.samolego.canta.ui.fl.FlSurfaceLevel
import io.github.samolego.canta.ui.fl.colorOf
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.decodeToImageBitmap
import org.jetbrains.compose.resources.stringResource
import io.github.samolego.canta.generated.resources.Res
import io.github.samolego.canta.generated.resources.haoka_city
import io.github.samolego.canta.generated.resources.haoka_detail_title
import io.github.samolego.canta.generated.resources.haoka_details
import io.github.samolego.canta.generated.resources.haoka_empty
import io.github.samolego.canta.generated.resources.haoka_load_failed
import io.github.samolego.canta.generated.resources.haoka_load_more
import io.github.samolego.canta.generated.resources.haoka_loading
import io.github.samolego.canta.generated.resources.haoka_more_failed
import io.github.samolego.canta.generated.resources.haoka_no_link
import io.github.samolego.canta.generated.resources.haoka_off_shelf_tip
import io.github.samolego.canta.generated.resources.haoka_open
import io.github.samolego.canta.generated.resources.haoka_province
import io.github.samolego.canta.generated.resources.haoka_retry
import io.github.samolego.canta.generated.resources.haoka_search_hint
import io.github.samolego.canta.generated.resources.haoka_title
import io.github.samolego.canta.generated.resources.haoka_total
import io.github.samolego.canta.generated.resources.refresh
import io.github.samolego.canta.generated.resources.search

private val HaokaOperators = listOf("精选", "移动", "联通", "电信", "广电", "特殊品", "宽带")
private val HaokaPriceTimeOptions = listOf("优惠时间", "半年", "一年", "两年")
private val HaokaDataOptions = listOf("可用流量", "100G以内", "100G-200G", "200G以上")
private val HaokaMinutesOptions = listOf("通话时长", "100分钟以内", "100-200分钟", "200分钟以上")

private val HaokaChargeRegex = Regex("(?:首充|强充)\\s*(\\d+)")

/**
 * 172 号卡（用户端）：从「关于 → 贡献者」下面进来。
 *
 * 只做用户在意的：月租、流量、通话、首充、下单年龄、归属地、套餐说明、配送/激活、禁发区域。
 * 返佣 / 结算规则 / 商品编码 / 代理账号这些代理侧信息不展示；上架下架由平台接口决定，
 * 列表只列在售商品，右上角刷新即可拿到最新的上下架结果，详情里发现下架会拦下办理。
 */
@Composable
internal fun HaokaScreen(
    platform: CantaPlatform,
    repository: HaokaRepository,
    onNavigateBack: () -> Unit,
) {
    var refreshKey by remember { mutableIntStateOf(0) }
    var detailProduct by remember { mutableStateOf<HaokaStoreProduct?>(null) }

    Scaffold(
        topBar = {
            ScreenTopBar(
                title = stringResource(Res.string.haoka_title),
                onNavigateBack = onNavigateBack,
                actions = {
                    IconButton(onClick = { refreshKey++ }) {
                        Icon(
                            imageVector = Icons.Rounded.Refresh,
                            contentDescription = stringResource(Res.string.refresh),
                        )
                    }
                },
            )
        },
    ) { padding ->
        HaokaStorePane(
            repository = repository,
            platform = platform,
            refreshKey = refreshKey,
            modifier = Modifier.padding(padding),
            onOpenDetail = { detailProduct = it },
        )
    }

    detailProduct?.let { product ->
        HaokaProductDetailSheet(
            product = product,
            repository = repository,
            platform = platform,
            onDismiss = { detailProduct = null },
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun HaokaStorePane(
    repository: HaokaRepository,
    platform: CantaPlatform,
    refreshKey: Int,
    modifier: Modifier = Modifier,
    onOpenDetail: (HaokaStoreProduct) -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val scope = rememberCoroutineScope()
    var titleInput by rememberSaveable { mutableStateOf("") }
    var provinceInput by rememberSaveable { mutableStateOf("全部") }
    var cityInput by rememberSaveable { mutableStateOf("全部") }
    var filter by remember { mutableStateOf(HaokaStoreFilter()) }
    var products by remember { mutableStateOf(emptyList<HaokaStoreProduct>()) }
    var total by remember { mutableIntStateOf(0) }
    var page by remember { mutableIntStateOf(0) }
    var loading by remember { mutableStateOf(true) }
    var loadingMore by remember { mutableStateOf(false) }
    var hasMore by remember { mutableStateOf(false) }
    var loadMoreJob by remember { mutableStateOf<Job?>(null) }
    var ticket by remember { mutableIntStateOf(0) }
    var error by remember { mutableStateOf("") }
    var moreError by remember { mutableStateOf("") }
    var reload by remember { mutableIntStateOf(0) }

    LaunchedEffect(filter, reload, refreshKey) {
        // 筛选条件变了或点了刷新：上一轮的“加载更多”结果作废，别拼进新列表。
        loadMoreJob?.cancel()
        loadMoreJob = null
        loadingMore = false
        ticket++
        loading = true
        error = ""
        moreError = ""
        val result = repository.fetchStoreProducts(filter, 1)
        val payload = result.data
        if (payload != null) {
            products = payload.items
            total = payload.total
            page = 1
            hasMore = payload.hasMore
        } else {
            products = emptyList()
            total = 0
            page = 0
            hasMore = false
            error = result.error.orEmpty()
        }
        loading = false
    }

    val applySearch: () -> Unit = {
        filter = filter.copy(
            title = titleInput.trim(),
            province = provinceInput.trim().ifBlank { "全部" },
            city = cityInput.trim().ifBlank { "全部" },
        )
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
                        moreError = result.error.orEmpty()
                    }
                    loadingMore = false
                }
            }
        }
    }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 8.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = titleInput,
                    onValueChange = { titleInput = it },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    placeholder = { Text(stringResource(Res.string.haoka_search_hint)) },
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = { applySearch() }),
                    trailingIcon = {
                        TextButton(onClick = applySearch) {
                            Text(stringResource(Res.string.search))
                        }
                    },
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = provinceInput,
                        onValueChange = { provinceInput = it },
                        modifier = Modifier.weight(1f),
                        singleLine = true,
                        label = { Text(stringResource(Res.string.haoka_province)) },
                    )
                    OutlinedTextField(
                        value = cityInput,
                        onValueChange = { cityInput = it },
                        modifier = Modifier.weight(1f),
                        singleLine = true,
                        label = { Text(stringResource(Res.string.haoka_city)) },
                    )
                }
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    HaokaOperators.forEach { op ->
                        HaokaFilterChip(op, selected = filter.operator == op) {
                            if (filter.operator != op) filter = filter.copy(operator = op)
                        }
                    }
                }
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    HaokaFilterDropdown(filter.priceTime, HaokaPriceTimeOptions) { value ->
                        if (filter.priceTime != value) filter = filter.copy(priceTime = value)
                    }
                    HaokaFilterDropdown(filter.liuLiang, HaokaDataOptions) { value ->
                        if (filter.liuLiang != value) filter = filter.copy(liuLiang = value)
                    }
                    HaokaFilterDropdown(filter.tongHua, HaokaMinutesOptions) { value ->
                        if (filter.tongHua != value) filter = filter.copy(tongHua = value)
                    }
                }
            }
        }

        if (loading) {
            item { HaokaLoadingRow() }
        } else if (products.isEmpty()) {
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
            items(products) { product ->
                HaokaStoreProductCard(
                    product = product,
                    repository = repository,
                    platform = platform,
                    onOpenDetail = { onOpenDetail(product) },
                )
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
                    TextButton(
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
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun HaokaStoreProductCard(
    product: HaokaStoreProduct,
    repository: HaokaRepository,
    platform: CantaPlatform,
    onOpenDetail: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val link = product.promotionLink()
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(FlSurfaceLevel.Card.colorOf(scheme))
            .clickable { onOpenDetail() }
            .padding(12.dp),
    ) {
        Row(verticalAlignment = Alignment.Top) {
            HaokaRemoteImage(
                url = product.image,
                repository = repository,
                modifier = Modifier.size(96.dp).clip(RoundedCornerShape(8.dp)),
            )
            Spacer(Modifier.width(10.dp))
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = product.name,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Row(verticalAlignment = Alignment.Bottom) {
                    Text(
                        text = "¥${product.nowPrice}",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = scheme.error,
                    )
                    if (product.priceUnit.isNotBlank()) {
                        Spacer(Modifier.width(4.dp))
                        Text(
                            text = product.priceUnit,
                            style = MaterialTheme.typography.labelSmall,
                            color = scheme.onSurfaceVariant,
                        )
                    }
                    if (product.oldPrice.isNotBlank() && product.oldPrice != product.nowPrice) {
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = "原价 ¥${product.oldPrice}",
                            style = MaterialTheme.typography.labelSmall,
                            color = scheme.onSurfaceVariant,
                            textDecoration = TextDecoration.LineThrough,
                        )
                    }
                }
                if (product.taocan.isNotBlank()) {
                    Text(
                        text = product.taocan,
                        style = MaterialTheme.typography.bodySmall,
                        color = scheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                val dataParts = buildList {
                    if (haokaHasAmount(product.generalData)) add("${product.generalData}G 通用")
                    if (haokaHasAmount(product.directData)) add("${product.directData}G 定向")
                    if (haokaHasAmount(product.minutes)) add("${product.minutes} 分钟")
                }
                if (dataParts.isNotEmpty()) {
                    Text(
                        text = dataParts.joinToString(" · "),
                        style = MaterialTheme.typography.labelSmall,
                        color = scheme.onSurfaceVariant,
                    )
                }
            }
        }

        // 首充 / 下单年龄 / 归属地：接口有就画，没有就不臆造。
        val chargeAmount = haokaChargeAmount(product.keywords)
        val ageValue = haokaAgeValue(product.age1, product.age2)
        val belongValue = haokaBelongValue(product.keywords)
        val attrs = buildList {
            if (chargeAmount.isNotBlank()) add("首充" to chargeAmount)
            if (ageValue.isNotBlank()) add("下单年龄" to ageValue)
            if (belongValue.isNotBlank()) add("归属地" to belongValue)
        }
        if (attrs.isNotEmpty()) {
            Spacer(Modifier.height(8.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                attrs.forEach { (label, value) ->
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = value,
                            style = MaterialTheme.typography.labelMedium,
                            color = scheme.onSurface,
                        )
                        Text(
                            text = label,
                            style = MaterialTheme.typography.labelSmall,
                            color = scheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }

        if (product.keywords.isNotEmpty()) {
            Spacer(Modifier.height(8.dp))
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                product.keywords.forEach { keyword -> HaokaTag(keyword) }
            }
        }

        Spacer(Modifier.height(10.dp))
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            OutlinedButton(
                onClick = onOpenDetail,
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
            ) {
                Text(stringResource(Res.string.haoka_details))
            }
            Button(
                onClick = { if (link.isNotBlank()) platform.openUrl(link) },
                enabled = link.isNotBlank(),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
            ) {
                Text(stringResource(Res.string.haoka_open))
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun HaokaProductDetailSheet(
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
                    Text(
                        text = d.name.ifBlank { product.name },
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                    )
                    if (!d.onShelf) {
                        Text(
                            text = d.offShelfMessage.ifBlank { offShelfTip },
                            style = MaterialTheme.typography.bodySmall,
                            color = scheme.error,
                        )
                    }

                    val priceLine = buildString {
                        append("¥${d.nowPrice.ifBlank { product.nowPrice }}")
                        val unit = product.priceUnit
                        if (unit.isNotBlank()) append(" · $unit")
                        if (d.oldPrice.isNotBlank() && d.oldPrice != d.nowPrice.ifBlank { product.nowPrice }) {
                            append("（原价 ¥${d.oldPrice}）")
                        }
                    }
                    Text(
                        text = priceLine,
                        style = MaterialTheme.typography.titleMedium,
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
private fun HaokaRemoteImage(
    url: String,
    repository: HaokaRepository,
    modifier: Modifier,
) {
    var bitmap by remember(url) { mutableStateOf<ImageBitmap?>(null) }
    LaunchedEffect(url) {
        if (url.isBlank()) return@LaunchedEffect
        val bytes = repository.fetchImageBytes(url) ?: return@LaunchedEffect
        bitmap = runCatching { bytes.decodeToImageBitmap() }.getOrNull()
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
                contentScale = ContentScale.Crop,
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
        style = MaterialTheme.typography.labelSmall,
        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
        color = if (selected) scheme.onPrimary else scheme.onSurfaceVariant,
        modifier = Modifier
            .clip(RoundedCornerShape(percent = 50))
            .background(if (selected) scheme.primary else scheme.surfaceContainerHigh)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 4.dp),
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

@Composable
private fun HaokaFilterDropdown(
    value: String,
    options: List<String>,
    onSelect: (String) -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        Text(
            text = "$value ▾",
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier
                .clip(RoundedCornerShape(percent = 50))
                .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                .clickable { expanded = true }
                .padding(horizontal = 10.dp, vertical = 5.dp),
        )
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            options.forEach { option ->
                DropdownMenuItem(
                    text = { Text(option) },
                    onClick = {
                        expanded = false
                        onSelect(option)
                    },
                )
            }
        }
    }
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
