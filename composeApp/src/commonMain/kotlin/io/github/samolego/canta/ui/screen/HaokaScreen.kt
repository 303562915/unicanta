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
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.samolego.canta.core.CantaPlatform
import io.github.samolego.canta.data.haoka.HaokaAgentProduct
import io.github.samolego.canta.data.haoka.HaokaConfig
import io.github.samolego.canta.data.haoka.HaokaRepository
import io.github.samolego.canta.data.haoka.HaokaStoreFilter
import io.github.samolego.canta.data.haoka.HaokaStoreProduct
import io.github.samolego.canta.data.haoka.promotionLink
import io.github.samolego.canta.ui.component.ScreenTopBar
import io.github.samolego.canta.ui.fl.FlSegment
import io.github.samolego.canta.ui.fl.FlSegmentedControl
import io.github.samolego.canta.ui.fl.FlSurfaceLevel
import io.github.samolego.canta.ui.fl.colorOf
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.decodeToImageBitmap
import org.jetbrains.compose.resources.stringResource
import io.github.samolego.canta.generated.resources.Res
import io.github.samolego.canta.generated.resources.cancel
import io.github.samolego.canta.generated.resources.haoka_agent_empty
import io.github.samolego.canta.generated.resources.haoka_agent_hint
import io.github.samolego.canta.generated.resources.haoka_agent_need_config
import io.github.samolego.canta.generated.resources.haoka_city
import io.github.samolego.canta.generated.resources.haoka_commission
import io.github.samolego.canta.generated.resources.haoka_config_hint
import io.github.samolego.canta.generated.resources.haoka_config_open
import io.github.samolego.canta.generated.resources.haoka_config_title
import io.github.samolego.canta.generated.resources.haoka_copied
import io.github.samolego.canta.generated.resources.haoka_details
import io.github.samolego.canta.generated.resources.haoka_empty
import io.github.samolego.canta.generated.resources.haoka_load_failed
import io.github.samolego.canta.generated.resources.haoka_load_more
import io.github.samolego.canta.generated.resources.haoka_link_lookup_failed
import io.github.samolego.canta.generated.resources.haoka_loading
import io.github.samolego.canta.generated.resources.haoka_more_failed
import io.github.samolego.canta.generated.resources.haoka_no_link
import io.github.samolego.canta.generated.resources.haoka_off_shelf
import io.github.samolego.canta.generated.resources.haoka_open
import io.github.samolego.canta.generated.resources.haoka_province
import io.github.samolego.canta.generated.resources.haoka_retry
import io.github.samolego.canta.generated.resources.haoka_saved
import io.github.samolego.canta.generated.resources.haoka_save_failed
import io.github.samolego.canta.generated.resources.haoka_search_hint
import io.github.samolego.canta.generated.resources.haoka_secret
import io.github.samolego.canta.generated.resources.haoka_share_link
import io.github.samolego.canta.generated.resources.haoka_shop_id
import io.github.samolego.canta.generated.resources.haoka_tab_agent
import io.github.samolego.canta.generated.resources.haoka_tab_store
import io.github.samolego.canta.generated.resources.haoka_title
import io.github.samolego.canta.generated.resources.haoka_total
import io.github.samolego.canta.generated.resources.haoka_user_id
import io.github.samolego.canta.generated.resources.save
import io.github.samolego.canta.generated.resources.search
import io.github.samolego.canta.generated.resources.settings

private val HaokaOperators = listOf("精选", "移动", "联通", "电信", "广电", "特殊品", "宽带")
private val HaokaPriceTimeOptions = listOf("优惠时间", "半年", "一年", "两年")
private val HaokaDataOptions = listOf("可用流量", "100G以内", "100G-200G", "200G以上")
private val HaokaMinutesOptions = listOf("通话时长", "100分钟以内", "100-200分钟", "200分钟以上")

/**
 * 172 号卡：从「关于 → 贡献者」下面的入口进来。
 *
 * 两格数据：
 * - 商品：店铺接口 ProductEn/Index2，直接带每条商品的推广链接 shareUrl / tuiPath。
 * - 代理商品：官方 GetProductsV2（账号 + 密钥 + MD5 签名），给佣金与资料页，推广链接从店铺接口匹配。
 */
@Composable
internal fun HaokaScreen(
    platform: CantaPlatform,
    repository: HaokaRepository,
    onNavigateBack: () -> Unit,
) {
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var showConfig by remember { mutableStateOf(false) }
    var configVersion by remember { mutableIntStateOf(0) }
    val savedText = stringResource(Res.string.haoka_saved)
    val saveFailedText = stringResource(Res.string.haoka_save_failed)
    val scope = rememberCoroutineScope()
    val config = remember(configVersion) { repository.config() }

    Scaffold(
        topBar = {
            ScreenTopBar(
                title = stringResource(Res.string.haoka_title),
                onNavigateBack = onNavigateBack,
                actions = {
                    IconButton(onClick = { showConfig = true }) {
                        Icon(
                            imageVector = Icons.Rounded.Settings,
                            contentDescription = stringResource(Res.string.settings),
                        )
                    }
                },
            )
        },
    ) { padding ->
        Column(modifier = Modifier.fillMaxSize().padding(padding)) {
            FlSegmentedControl(
                segments = listOf(
                    FlSegment("store", stringResource(Res.string.haoka_tab_store)),
                    FlSegment("agent", stringResource(Res.string.haoka_tab_agent)),
                ),
                selectedIndex = tab,
                onSelect = { tab = it },
                verticalPadding = 4.dp,
            )
            when (tab) {
                0 -> HaokaStorePane(repository, platform, configVersion)
                else -> HaokaAgentPane(
                    repository = repository,
                    platform = platform,
                    configVersion = configVersion,
                    onOpenConfig = { showConfig = true },
                )
            }
        }
    }

    if (showConfig) {
        HaokaConfigDialog(
            initial = config,
            onDismiss = { showConfig = false },
            onSave = { next ->
                scope.launch {
                    if (repository.saveConfig(next)) {
                        configVersion++
                        showConfig = false
                        platform.showMessage(savedText)
                    } else {
                        platform.showMessage(saveFailedText)
                    }
                }
            },
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun HaokaStorePane(
    repository: HaokaRepository,
    platform: CantaPlatform,
    configVersion: Int,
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
    var error by remember { mutableStateOf("") }
    var moreError by remember { mutableStateOf("") }
    var reload by remember { mutableIntStateOf(0) }

    LaunchedEffect(filter, reload, configVersion) {
        // 筛选条件变了：上一轮的“加载更多”结果作废，别拼进新列表。
        loadMoreJob?.cancel()
        loadMoreJob = null
        loadingMore = false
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
            loadMoreJob = scope.launch {
                val next = page + 1
                val result = repository.fetchStoreProducts(startedWith, next)
                val payload = result.data
                // 期间换了筛选条件（或重新搜索）就把这页结果丢掉，别把旧条件的商品拼进新列表。
                if (startedWith == filter) {
                    if (payload != null) {
                        if (payload.items.isEmpty()) {
                            hasMore = false
                        } else {
                            products = products + payload.items
                            total = payload.total
                            page = next
                            hasMore = payload.hasMore
                        }
                    } else {
                        moreError = result.error.orEmpty()
                    }
                }
                loadingMore = false
            }
        }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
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
                HaokaStoreProductCard(product, repository, platform)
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

@Composable
private fun HaokaAgentPane(
    repository: HaokaRepository,
    platform: CantaPlatform,
    configVersion: Int,
    onOpenConfig: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    var products by remember { mutableStateOf(emptyList<HaokaAgentProduct>()) }
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf("") }
    var warning by remember { mutableStateOf("") }
    var needsConfig by remember { mutableStateOf(false) }
    var reload by remember { mutableIntStateOf(0) }

    LaunchedEffect(configVersion, reload) {
        val current = repository.config()
        if (current.userId.isBlank() || current.secret.isBlank()) {
            needsConfig = true
            loading = false
            error = ""
            warning = ""
            products = emptyList()
            return@LaunchedEffect
        }
        needsConfig = false
        loading = true
        error = ""
        warning = ""
        val result = repository.fetchAgentProducts(current)
        val payload = result.data
        if (payload != null) {
            products = payload
            warning = result.warning.orEmpty()
        } else {
            products = emptyList()
            error = result.error.orEmpty()
        }
        loading = false
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 10.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        item {
            Text(
                text = stringResource(Res.string.haoka_agent_hint),
                style = MaterialTheme.typography.labelSmall,
                color = scheme.onSurfaceVariant,
            )
        }
        if (warning.isNotBlank()) {
            item {
                Text(
                    text = stringResource(Res.string.haoka_link_lookup_failed),
                    style = MaterialTheme.typography.labelSmall,
                    color = scheme.error,
                )
            }
        }
        when {
            needsConfig -> item {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(top = 32.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text(
                        text = stringResource(Res.string.haoka_agent_need_config),
                        style = MaterialTheme.typography.bodyMedium,
                        color = scheme.onSurfaceVariant,
                    )
                    Button(onClick = onOpenConfig) {
                        Text(stringResource(Res.string.haoka_config_open))
                    }
                }
            }

            loading -> item { HaokaLoadingRow() }

            error.isNotBlank() && products.isEmpty() -> item {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(top = 32.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = stringResource(Res.string.haoka_load_failed, error),
                        style = MaterialTheme.typography.bodySmall,
                        color = scheme.error,
                    )
                    OutlinedButton(onClick = { reload++ }) {
                        Text(stringResource(Res.string.haoka_retry))
                    }
                }
            }

            products.isEmpty() -> item {
                Text(
                    text = stringResource(Res.string.haoka_agent_empty),
                    style = MaterialTheme.typography.bodyMedium,
                    color = scheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 32.dp),
                )
            }

            else -> items(products) { product ->
                HaokaAgentProductCard(product, repository, platform)
            }
        }
    }
}

@Composable
private fun HaokaStoreProductCard(
    product: HaokaStoreProduct,
    repository: HaokaRepository,
    platform: CantaPlatform,
) {
    val scheme = MaterialTheme.colorScheme
    val copied = stringResource(Res.string.haoka_copied)
    val link = product.promotionLink()
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(FlSurfaceLevel.Card.colorOf(scheme))
            .clickable(enabled = link.isNotBlank()) { platform.openUrl(link) }
            .padding(12.dp),
    ) {
        Row(verticalAlignment = Alignment.Top) {
            HaokaRemoteImage(
                url = product.image,
                repository = repository,
                modifier = Modifier.size(92.dp).clip(RoundedCornerShape(8.dp)),
            )
            Spacer(Modifier.width(10.dp))
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(
                    text = product.name,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                val priceText = if (product.nowPrice.isNotBlank()) "¥${product.nowPrice}" else ""
                Text(
                    text = listOf(product.isp, priceText, product.priceUnit)
                        .filter { it.isNotBlank() }
                        .joinToString(" · "),
                    style = MaterialTheme.typography.labelMedium,
                    color = scheme.primary,
                )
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
                    if (product.generalData.isNotBlank()) add("${product.generalData}G 通用")
                    if (product.directData.isNotBlank()) add("${product.directData}G 定向")
                    if (product.minutes.isNotBlank()) add("${product.minutes} 分钟")
                }
                if (dataParts.isNotEmpty()) {
                    Text(
                        text = dataParts.joinToString(" · "),
                        style = MaterialTheme.typography.labelSmall,
                        color = scheme.onSurfaceVariant,
                    )
                }
                val ageText = haokaAgeLabel(product.age1, product.age2)
                val meta = buildList {
                    if (ageText.isNotBlank()) add(ageText)
                    if (product.sales > 0) add("${product.sales} 人领取")
                }.joinToString(" · ")
                if (meta.isNotBlank()) {
                    Text(
                        text = meta,
                        style = MaterialTheme.typography.labelSmall,
                        color = scheme.onSurfaceVariant,
                    )
                }
            }
        }
        if (product.keywords.isNotEmpty()) {
            Spacer(Modifier.height(6.dp))
            Text(
                text = product.keywords.joinToString(" · "),
                style = MaterialTheme.typography.labelSmall,
                color = scheme.onSurfaceVariant,
            )
        }
        Spacer(Modifier.height(8.dp))
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Button(
                onClick = { if (link.isNotBlank()) platform.openUrl(link) },
                enabled = link.isNotBlank(),
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
            ) {
                Text(stringResource(Res.string.haoka_open))
            }
            OutlinedButton(
                onClick = {
                    if (link.isNotBlank()) {
                        platform.copyToClipboard(link)
                        platform.showMessage(copied)
                    }
                },
                enabled = link.isNotBlank(),
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
            ) {
                Text(stringResource(Res.string.haoka_share_link))
            }
        }
    }
}

@Composable
private fun HaokaAgentProductCard(
    product: HaokaAgentProduct,
    repository: HaokaRepository,
    platform: CantaPlatform,
) {
    val scheme = MaterialTheme.colorScheme
    val copied = stringResource(Res.string.haoka_copied)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(FlSurfaceLevel.Card.colorOf(scheme))
            .padding(12.dp),
    ) {
        Row(verticalAlignment = Alignment.Top) {
            HaokaRemoteImage(
                url = product.mainPic,
                repository = repository,
                modifier = Modifier.size(76.dp).clip(RoundedCornerShape(8.dp)),
            )
            Spacer(Modifier.width(10.dp))
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = product.name,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.weight(1f),
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (!product.onShelf) {
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = stringResource(Res.string.haoka_off_shelf),
                            style = MaterialTheme.typography.labelSmall,
                            color = scheme.error,
                        )
                    }
                }
                val commission = if (product.price.isNotBlank()) {
                    stringResource(Res.string.haoka_commission, product.price)
                } else {
                    ""
                }
                val head = buildList {
                    if (product.operator.isNotBlank()) add(product.operator)
                    if (product.area.isNotBlank()) add(product.area)
                    if (commission.isNotBlank()) add(commission)
                }.joinToString(" · ")
                if (head.isNotBlank()) {
                    Text(
                        text = head,
                        style = MaterialTheme.typography.labelMedium,
                        color = scheme.primary,
                    )
                }
                if (product.taocan.isNotBlank()) {
                    Text(
                        text = product.taocan,
                        style = MaterialTheme.typography.bodySmall,
                        color = scheme.onSurfaceVariant,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                val ageText = haokaAgeLabel(product.age1, product.age2)
                val extras = buildList {
                    if (product.priceTime.isNotBlank()) add(product.priceTime)
                    if (product.backMoneyType.isNotBlank()) add(product.backMoneyType)
                    if (product.skuCount > 0) add("${product.skuCount} 个办理区域")
                    if (ageText.isNotBlank()) add(ageText)
                }.joinToString(" · ")
                if (extras.isNotBlank()) {
                    Text(
                        text = extras,
                        style = MaterialTheme.typography.labelSmall,
                        color = scheme.onSurfaceVariant,
                    )
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (product.netAddr.isNotBlank()) {
                Button(
                    onClick = { platform.openUrl(product.netAddr) },
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
                ) {
                    Text(stringResource(Res.string.haoka_details))
                }
            }
            OutlinedButton(
                onClick = {
                    if (product.shareUrl.isNotBlank()) {
                        platform.copyToClipboard(product.shareUrl)
                        platform.showMessage(copied)
                    }
                },
                enabled = product.shareUrl.isNotBlank(),
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
            ) {
                Text(stringResource(Res.string.haoka_share_link))
            }
        }
        if (product.shareUrl.isBlank()) {
            Spacer(Modifier.height(4.dp))
            Text(
                text = stringResource(Res.string.haoka_no_link),
                style = MaterialTheme.typography.labelSmall,
                color = scheme.onSurfaceVariant,
            )
        }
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

private fun haokaAgeLabel(age1: Int, age2: Int): String = when {
    age1 > 0 && age2 > 0 -> "年龄 $age1-$age2 周岁"
    age1 > 0 -> "$age1 周岁起"
    age2 > 0 -> "$age2 周岁以下"
    else -> ""
}

@Composable
private fun HaokaConfigDialog(
    initial: HaokaConfig,
    onDismiss: () -> Unit,
    onSave: (HaokaConfig) -> Unit,
) {
    var shopId by remember(initial) { mutableStateOf(initial.shopId) }
    var userId by remember(initial) { mutableStateOf(initial.userId) }
    var secret by remember(initial) { mutableStateOf(initial.secret) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(Res.string.haoka_config_title)) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = stringResource(Res.string.haoka_config_hint),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                OutlinedTextField(
                    value = shopId,
                    onValueChange = { shopId = it },
                    label = { Text(stringResource(Res.string.haoka_shop_id)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = userId,
                    onValueChange = { userId = it },
                    label = { Text(stringResource(Res.string.haoka_user_id)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = secret,
                    onValueChange = { secret = it },
                    label = { Text(stringResource(Res.string.haoka_secret)) },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    onSave(HaokaConfig(shopId = shopId, userId = userId, secret = secret))
                },
            ) {
                Text(stringResource(Res.string.save))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(Res.string.cancel))
            }
        },
    )
}
