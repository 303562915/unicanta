package io.github.samolego.canta.ui.screen

import androidx.compose.foundation.background
import androidx.compose.foundation.Image
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.samolego.canta.data.cache.ScreenCache
import io.github.samolego.canta.data.community.HyperOSCatalogStore
import io.github.samolego.canta.data.community.HyperOSDevice
import io.github.samolego.canta.data.community.HyperOSRelease
import io.github.samolego.canta.data.community.HyperOSEmailSubscription
import io.github.samolego.canta.data.community.PlanRepository
import io.github.samolego.canta.ui.component.AvatarLoader
import io.github.samolego.canta.generated.resources.Res
import io.github.samolego.canta.generated.resources.hyperos_device_k100
import io.github.samolego.canta.generated.resources.hyperos_device_k100pro
import io.github.samolego.canta.generated.resources.hyperos_device_k100promax
import io.github.samolego.canta.generated.resources.hyperos_device_k90max
import io.github.samolego.canta.generated.resources.hyperos_device_k90ultra
import io.github.samolego.canta.generated.resources.hyperos_catalog_empty
import io.github.samolego.canta.generated.resources.hyperos_catalog_loading
import io.github.samolego.canta.generated.resources.hyperos_catalog_stable
import io.github.samolego.canta.generated.resources.hyperos_catalog_beta
import io.github.samolego.canta.generated.resources.hyperos_catalog_dev
import io.github.samolego.canta.generated.resources.hyperos_catalog_refresh
import io.github.samolego.canta.generated.resources.hyperos_catalog_title
import io.github.samolego.canta.generated.resources.hyperos_catalog_week
import io.github.samolego.canta.ui.component.ScreenTopBar
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.DrawableResource
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource

private val CatalogTabs = listOf("新版本", "时间表", "新评论", "新公告")
private val AnnouncementFilters = listOf("发版公告", "小米公告", "玩转澎湃", "公众号文章")
private val BrandFilters = listOf("收藏", "小米", "红米", "POCO")
private val SeriesFilters = listOf("全部", "数字", "MIX", "Civi", "平板", "其他")
private val BottomDestinations = listOf("动态", "机型", "订阅")
private const val HYPEROS_FAVORITES_KEY = "hyperos.favorite_devices"
private const val HYPEROS_SUBSCRIPTION_KEY = "hyperos.email_subscription"
private const val HYPEROS_UPDATES_TAB = 1
private const val HYPEROS_NOTICES_TAB = 3

@Composable
fun HyperOSCatalogScreen(
    store: HyperOSCatalogStore,
    repository: PlanRepository,
    onNavigateBack: () -> Unit,
    key: Any? = null,
) {
    var tab by remember { mutableIntStateOf(0) }
    var releaseType by remember { mutableStateOf("全部") }
    var announcementFilter by remember { mutableIntStateOf(0) }
    var brandFilter by remember { mutableStateOf("小米") }
    var seriesFilter by remember { mutableStateOf("全部") }
    var pageMode by remember { mutableStateOf("内容") }
    var releases by remember { mutableStateOf<List<HyperOSRelease>>(emptyList()) }
    var devices by remember { mutableStateOf<List<HyperOSDevice>>(emptyList()) }
    var loaded by remember { mutableStateOf(false) }
    var loading by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    fun refresh() {
        scope.launch {
            loading = true
            try {
                val newReleases = store.releases()
                val newDevices = store.devices()
                if (newReleases != null) releases = newReleases
                if (newDevices != null) devices = newDevices
                loaded = true
            } finally {
                loading = false
            }
        }
    }
    LaunchedEffect(store, key) { refresh() }

    val visibleReleases = remember(releases, releaseType) {
        releases.filter { releaseType == "全部" || it.releaseType == releaseType }
            .sortedByDescending { it.releaseDate }
    }
    val latestReleaseByCodename = remember(releases) {
        releases.flatMap { release -> release.devices.map { device -> device.codename to release } }
            .groupBy({ it.first }, { it.second })
            .mapValues { (_, rows) -> rows.maxByOrNull { it.releaseDate } }
    }
    val favoriteDeviceCodenames = remember { ScreenCache.get<Set<String>>(HYPEROS_FAVORITES_KEY).orEmpty() }
    var favoriteCodenames by remember { mutableStateOf(favoriteDeviceCodenames) }
    var subscription by remember { mutableStateOf(ScreenCache.get<HyperOSEmailSubscription>(HYPEROS_SUBSCRIPTION_KEY) ?: HyperOSEmailSubscription()) }
    var monitorStatus by remember { mutableStateOf("") }
    var selectedDevice by remember { mutableStateOf<HyperOSDevice?>(null) }
    var selectedRelease by remember { mutableStateOf<HyperOSRelease?>(null) }
    val clipboard = LocalClipboardManager.current
    val visibleDevices = remember(devices, brandFilter, seriesFilter, favoriteCodenames) {
        devices.filter { device ->
            val brand = normalizedBrand(device.brand, device.deviceName)
            val matchesBrand = if (brandFilter == "收藏") device.codename in favoriteCodenames else brand == brandFilter
            matchesBrand && (seriesFilter == "全部" || deviceSeries(device) == seriesFilter)
        }.sortedBy { it.deviceName }
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f),
        topBar = {
            ScreenTopBar(
                onNavigateBack = onNavigateBack,
                title = stringResource(Res.string.hyperos_catalog_title),
                actions = {
                    IconButton(onClick = { refresh() }, enabled = !loading) {
                        Icon(Icons.Default.Refresh, contentDescription = stringResource(Res.string.hyperos_catalog_refresh))
                    }
                },
            )
        },
        bottomBar = {
            Row(
                Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surface).padding(vertical = 10.dp),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                BottomDestinations.forEachIndexed { index, label ->
                    val selected = (index == 0 && pageMode == "内容" && tab == HYPEROS_UPDATES_TAB) || (index == 1 && pageMode == "机型") || (index == 2 && pageMode == "订阅")
                    Text(
                        label,
                        modifier = Modifier.clickable {
                            when (index) {
                                0 -> { pageMode = "内容"; tab = HYPEROS_UPDATES_TAB }
                                1 -> pageMode = "机型"
                                else -> pageMode = "订阅"
                            }
                        }.padding(horizontal = 18.dp, vertical = 5.dp),
                        color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                        style = MaterialTheme.typography.titleSmall,
                    )
                }
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f))
        },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            when {
                selectedDevice != null -> HyperOSDeviceDetail(device = selectedDevice!!, latest = latestReleaseByCodename[selectedDevice!!.codename], repository = repository, onBack = { selectedDevice = null })
                selectedRelease != null -> HyperOSReleaseDetail(release = selectedRelease!!, onBack = { selectedRelease = null })
                pageMode == "机型" -> DeviceCatalog(
                    devices = visibleDevices,
                    latestReleaseByCodename = latestReleaseByCodename,
                    brandFilter = brandFilter,
                    seriesFilter = seriesFilter,
                    onBrandSelect = { brandFilter = it; seriesFilter = "全部" },
                    onSeriesSelect = { seriesFilter = it },
                    favoriteCodenames = favoriteCodenames,
                    onFavoriteToggle = { codename ->
                        favoriteCodenames = if (codename in favoriteCodenames) favoriteCodenames - codename else favoriteCodenames + codename
                        ScreenCache.put(HYPEROS_FAVORITES_KEY, favoriteCodenames)
                    },
                    onOpenDetail = { selectedDevice = it },
                    repository = repository,
                    loading = loading && !loaded,
                )
                pageMode == "讨论" -> EmptyCatalogMessage("暂无讨论内容")
                pageMode == "订阅" -> HyperOSEmailSubscriptionPanel(
                    devices = devices,
                    subscription = subscription,
                    onSubscriptionChange = { updated ->
                        subscription = updated
                        ScreenCache.put(HYPEROS_SUBSCRIPTION_KEY, updated)
                    },
                    monitorStatus = monitorStatus,
                    onCheckMonitor = {
                        scope.launch {
                            monitorStatus = "正在检查监控地址…"
                            val result = store.releases()
                            monitorStatus = if (result != null) "连接正常 · 已读取 ${result.size} 条版本数据" else "请求失败 · 请稍后刷新重试"
                        }
                    },
                    onCopyMonitor = {
                        clipboard.setText(AnnotatedString(HYPEROS_MONITOR_URL))
                        monitorStatus = "监控地址已复制到剪贴板。"
                    },
                )
                else -> CatalogContent(
                    tab = tab,
                    onTabSelect = { tab = it },
                    loading = loading && !loaded,
                    loaded = loaded,
                    releases = visibleReleases,
                    releaseType = releaseType,
                    onReleaseTypeSelect = { releaseType = releaseTypeValue(it) },
                    announcementFilter = announcementFilter,
                    onAnnouncementFilterSelect = { announcementFilter = AnnouncementFilters.indexOf(it).coerceAtLeast(0) },
                    onOpenReleaseDetail = { selectedRelease = it },
                )
            }
        }
    }
}

@Composable
private fun CatalogContent(
    tab: Int,
    onTabSelect: (Int) -> Unit,
    loading: Boolean,
    loaded: Boolean,
    releases: List<HyperOSRelease>,
    releaseType: String,
    onReleaseTypeSelect: (String) -> Unit,
    announcementFilter: Int,
    onAnnouncementFilterSelect: (String) -> Unit,
    onOpenReleaseDetail: (HyperOSRelease) -> Unit,
) {
            TabRow(selectedTabIndex = tab, containerColor = MaterialTheme.colorScheme.surface) {
                CatalogTabs.forEachIndexed { index, title ->
                    Tab(selected = tab == index, onClick = { onTabSelect(index) }, text = { Text(title) })
                }
            }
            if (loading && !loaded) {
                Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                    CircularProgressIndicator()
                }
            } else when (tab) {
                2 -> EmptyCatalogMessage("暂无评论数据")
                0, 1 -> {
                    FilterRow(
                        values = listOf("全部", "稳定版", "测试版", "开发版"),
                        selected = releaseTypeLabel(releaseType),
                        onSelect = onReleaseTypeSelect,
                    )
                    if (tab == 0) ReleaseList(releases, loading, onOpenDetail = { onOpenReleaseDetail(it) }) else ReleaseTimeline(releases, loading, onOpenDetail = { onOpenReleaseDetail(it) })
                }
                HYPEROS_NOTICES_TAB -> {
                    FilterRow(
                        values = AnnouncementFilters,
                        selected = AnnouncementFilters[announcementFilter],
                        onSelect = onAnnouncementFilterSelect,
                    )
                    EmptyCatalogMessage("暂无公告数据")
                }
            }
}

@Composable
private fun DeviceCatalog(
    devices: List<HyperOSDevice>,
    latestReleaseByCodename: Map<String, HyperOSRelease?>,
    brandFilter: String,
    seriesFilter: String,
    onBrandSelect: (String) -> Unit,
    onSeriesSelect: (String) -> Unit,
    favoriteCodenames: Set<String>,
    onFavoriteToggle: (String) -> Unit,
    onOpenDetail: (HyperOSDevice) -> Unit,
    repository: PlanRepository,
    loading: Boolean,
) {
    Column(Modifier.fillMaxSize()) {
        FilterRow(BrandFilters, brandFilter, onBrandSelect)
        FilterRow(SeriesFilters, seriesFilter, onSeriesSelect)
        if (loading) {
            Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) { CircularProgressIndicator() }
        } else if (devices.isEmpty()) {
            EmptyCatalogMessage("该品牌暂无机型数据")
        } else {
            LazyColumn(modifier = Modifier.fillMaxSize()) {
                items(devices, key = { "device-${it.codename}" }) { device ->
                    val latest = latestReleaseByCodename[device.codename]
                    DeviceRow(device = device, latestRelease = latest, favorite = device.codename in favoriteCodenames, repository = repository, onFavoriteToggle = { onFavoriteToggle(device.codename) }, onOpenDetail = { onOpenDetail(device) })
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f))
                }
            }
        }
    }
}

@Composable
private fun DeviceRow(device: HyperOSDevice, latestRelease: HyperOSRelease?, favorite: Boolean, repository: PlanRepository, onFavoriteToggle: () -> Unit, onOpenDetail: () -> Unit = {}) {
    Row(
        Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surface).clickable(onClick = onOpenDetail).padding(horizontal = 14.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        DeviceArtwork(device.deviceName, repository, width = 60.dp, height = 80.dp)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(device.deviceName, style = MaterialTheme.typography.titleMedium, maxLines = 1, modifier = Modifier.weight(1f))
                Text("(${device.codename})", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Text("发布日期：${latestRelease?.releaseDate?.ifBlank { "—" } ?: "—"}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("最新版本：${latestRelease?.updateVersion ?: "暂无版本"}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, modifier = Modifier.weight(1f))
                if (latestRelease?.releaseDate?.startsWith("2026-12") == true) Text("new", style = MaterialTheme.typography.labelSmall, color = Color(0xFFD86D75))
            }
            val upgrade = device.supports.filter { it.startsWith("OS") }
            Text("升级计划：${if (upgrade.isEmpty()) "以官方推送为准" else upgrade.joinToString("  ✔ ")}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
        }
        Text(if (favorite) "★" else "☆", Modifier.clickable(onClick = onFavoriteToggle).padding(horizontal = 2.dp), color = if (favorite) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.headlineSmall)
    }
}

@Composable
private fun HyperOSDeviceDetail(device: HyperOSDevice, latest: HyperOSRelease?, repository: PlanRepository, onBack: () -> Unit) {
    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f))) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("‹", Modifier.clickable(onClick = onBack).padding(horizontal = 8.dp), style = MaterialTheme.typography.headlineMedium)
            Text("机型详情", style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
        }
        LazyColumn(Modifier.fillMaxSize()) {
            item {
                Row(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.primary).padding(20.dp), horizontalArrangement = Arrangement.spacedBy(18.dp), verticalAlignment = Alignment.CenterVertically) {
                    DeviceArtwork(device.deviceName, repository, width = 96.dp, height = 128.dp)
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(device.deviceName, style = MaterialTheme.typography.headlineSmall, color = Color.White)
                        Text("${device.brand} · ${device.codename}", style = MaterialTheme.typography.bodyLarge, color = Color.White.copy(alpha = 0.85f))
                        Text("机型数量：1", style = MaterialTheme.typography.bodyMedium, color = Color.White.copy(alpha = 0.8f))
                    }
                }
            }
            item { DetailSectionTitle("系统支持") }
            item { DetailLine("支持版本", device.supports.ifEmpty { listOf("以官方推送为准") }.joinToString("、")) }
            item { DetailLine("Android", device.android.ifEmpty { listOf("—") }.joinToString("、")) }
            item { DetailLine("地区", device.regions.ifEmpty { listOf("—") }.joinToString("、")) }
            item { DetailSectionTitle("最新推送") }
            item { DetailLine("发布日期", latest?.releaseDate.orEmpty().ifBlank { "暂无记录" }) }
            item { DetailLine("版本", latest?.updateVersion.orEmpty().ifBlank { "暂无记录" }) }
            item { DetailLine("类型", latest?.releaseType?.let(::releaseTypeLabel).orEmpty().ifBlank { "暂无记录" }) }
            item { DetailLine("说明", latest?.description.orEmpty().ifBlank { "暂无详细说明" }) }
        }
    }
}

@Composable
private fun HyperOSReleaseDetail(release: HyperOSRelease, onBack: () -> Unit) {
    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f))) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("‹", Modifier.clickable(onClick = onBack).padding(horizontal = 8.dp), style = MaterialTheme.typography.headlineMedium)
            Text("版本详情", style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
        }
        LazyColumn(Modifier.fillMaxSize()) {
            item {
                Column(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.primary).padding(22.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(release.updateVersion, style = MaterialTheme.typography.headlineSmall, color = Color.White)
                    Text(release.title, style = MaterialTheme.typography.titleMedium, color = Color.White.copy(alpha = 0.9f))
                    Text("${releaseTypeLabel(release.releaseType)} · ${release.releaseDate.ifBlank { "日期未知" }}", style = MaterialTheme.typography.bodyLarge, color = Color.White.copy(alpha = 0.85f))
                }
            }
            item { DetailSectionTitle("推送机型") }
            items(release.devices, key = { "detail-${it.codename}" }) { row -> DetailLine(row.deviceName, "${row.codename} · Android ${row.android.ifBlank { "—" }}") }
            item { DetailSectionTitle("更新说明") }
            item { DetailLine("内容", release.description.ifBlank { "暂无详细更新说明" }) }
            item { DetailLine("官方来源", release.sourceUrl) }
        }
    }
}

@Composable
private fun DetailSectionTitle(text: String) {
    Text(text, Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 14.dp), style = MaterialTheme.typography.titleMedium)
}

@Composable
private fun DetailLine(title: String, value: String) {
    Row(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surface).padding(horizontal = 20.dp, vertical = 14.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        Text(title, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.width(92.dp))
        Text(value, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
    }
    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))
}

@Composable
private fun DeviceArtwork(deviceName: String, repository: PlanRepository, width: Dp = 82.dp, height: Dp = 108.dp) {
    val localImage = localDeviceImage(deviceName)
    var remotePhoto by remember(deviceName) { mutableStateOf<ImageBitmap?>(null) }
    LaunchedEffect(deviceName, localImage) {
        if (localImage == null) {
            val url = repository.deviceImageByName(deviceName)?.image?.takeIf { it.isNotBlank() }
            remotePhoto = url?.let { AvatarLoader.load(it) }
        }
    }
    val shape = RoundedCornerShape(12.dp)
    val photoModifier = Modifier.size(width = width, height = height)
    when {
        localImage != null -> Image(
            painter = painterResource(localImage),
            contentDescription = deviceName,
            modifier = photoModifier.clip(shape),
            contentScale = ContentScale.Crop,
        )
        remotePhoto != null -> Image(
            bitmap = remotePhoto!!,
            contentDescription = deviceName,
            modifier = photoModifier.clip(shape),
            contentScale = ContentScale.Fit,
        )
        else -> Box(
            photoModifier.background(MaterialTheme.colorScheme.surfaceVariant, shape)
                .border(1.dp, MaterialTheme.colorScheme.outlineVariant, shape),
            contentAlignment = Alignment.Center,
        ) {
            Text(deviceName.take(2), style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** 用户截图里裁出的 5 张 Redmi K 系列渲染图；其余机型走 device_images.json。 */
private fun localDeviceImage(deviceName: String): DrawableResource? {
    val name = deviceName.lowercase()
    return when {
        "k100 pro max" in name -> Res.drawable.hyperos_device_k100promax
        "k100 pro" in name -> Res.drawable.hyperos_device_k100pro
        "k100" in name -> Res.drawable.hyperos_device_k100
        "k90 max" in name -> Res.drawable.hyperos_device_k90max
        "k90" in name -> Res.drawable.hyperos_device_k90ultra
        else -> null
    }
}

@Composable
private fun HyperOSEmailSubscriptionPanel(
    devices: List<HyperOSDevice>,
    subscription: HyperOSEmailSubscription,
    onSubscriptionChange: (HyperOSEmailSubscription) -> Unit,
    monitorStatus: String,
    onCheckMonitor: () -> Unit,
    onCopyMonitor: () -> Unit,
) {
    Column(
        Modifier.fillMaxSize().padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text("关注机型更新", style = MaterialTheme.typography.titleLarge)
        Text("监控地址可直接查看版本列表；机型与邮箱偏好目前只保存在本机，尚未启用服务器邮件推送。", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        OutlinedTextField(
            value = subscription.email,
            onValueChange = { onSubscriptionChange(subscription.copy(email = it.trim())) },
            modifier = Modifier.fillMaxWidth(),
            label = { Text("邮箱地址（选填）") },
            supportingText = { Text("用于记录关注偏好；当前版本不会提交邮箱或发送邮件。") },
            singleLine = true,
        )
        Text("监控地址", style = MaterialTheme.typography.titleMedium)
        OutlinedTextField(value = HYPEROS_MONITOR_URL, onValueChange = {}, modifier = Modifier.fillMaxWidth(), readOnly = true, singleLine = true)
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedButton(onClick = onCheckMonitor) { Text("立即检查") }
            OutlinedButton(onClick = onCopyMonitor) { Text("复制地址") }
        }
        if (monitorStatus.isNotBlank()) Text(monitorStatus, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text("选择机型（${subscription.deviceCodenames.size}）", style = MaterialTheme.typography.titleMedium)
        LazyColumn(Modifier.weight(1f)) {
            items(devices, key = { "subscribe-${it.codename}" }) { device ->
                val selected = device.codename in subscription.deviceCodenames
                Row(
                    Modifier.fillMaxWidth().clickable {
                        val changed = if (selected) subscription.deviceCodenames - device.codename else subscription.deviceCodenames + device.codename
                        onSubscriptionChange(subscription.copy(deviceCodenames = changed))
                    }.padding(vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(if (selected) "☑" else "□", color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(end = 12.dp))
                    Text("${device.deviceName} · ${device.codename}", style = MaterialTheme.typography.bodyLarge)
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
            }
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
            Text("启用关注提醒", style = MaterialTheme.typography.bodyLarge)
            Switch(
                checked = subscription.enabled,
                enabled = subscription.email.contains("@") && subscription.deviceCodenames.isNotEmpty(),
                onCheckedChange = { onSubscriptionChange(subscription.copy(enabled = it)) },
            )
        }
        Text(if (subscription.enabled) "已保存本机关注偏好。邮件提醒服务尚未接通，当前不会发送邮件。" else "填写邮箱并勾选机型后开启。偏好只保存在本机。", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

private const val HYPEROS_MONITOR_URL = "https://unicanta-edge.pages.dev/api/v1/hyperos-catalog?type=releases"

private fun normalizedBrand(brand: String, deviceName: String): String {
    val value = "$brand $deviceName".lowercase()
    return when {
        "poco" in value -> "POCO"
        "redmi" in value || "红米" in value -> "红米"
        else -> "小米"
    }
}

private fun deviceSeries(device: HyperOSDevice): String {
    val declared = device.series.map(String::trim).filter(String::isNotBlank)
    val value = (declared.joinToString(" ") + " " + device.deviceName).lowercase()
    return when {
        "mix" in value -> "MIX"
        "civi" in value -> "Civi"
        "pad" in value || "平板" in value -> "平板"
        "数字" in value || Regex(".*(?:小米|xiaomi)\\s*\\d+.*").matches(value) -> "数字"
        else -> "其他"
    }
}

@Composable
private fun ReleaseList(releases: List<HyperOSRelease>, loading: Boolean, onOpenDetail: (HyperOSRelease) -> Unit = {}) {
    if (releases.isEmpty()) EmptyCatalogState(loading)
    else LazyColumn(modifier = Modifier.fillMaxSize(), state = rememberLazyListState()) {
        items(releases, key = { it.id }) { release -> ReleaseRow(release, onOpenDetail = { onOpenDetail(release) }) }
    }
}

@Composable
private fun ReleaseTimeline(releases: List<HyperOSRelease>, loading: Boolean, onOpenDetail: (HyperOSRelease) -> Unit = {}) {
    if (releases.isEmpty()) {
        EmptyCatalogState(loading)
        return
    }
    val grouped = releases.groupBy { it.releaseDate.ifBlank { "日期未知" } }.toSortedMap(compareByDescending { it })
    LazyColumn(modifier = Modifier.fillMaxSize()) {
        grouped.forEach { (date, rows) ->
            item(key = "date-$date") {
                Text(date, Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 12.dp), style = MaterialTheme.typography.titleMedium)
            }
            items(rows, key = { "timeline-${it.id}" }) { release -> ReleaseRow(release, onOpenDetail = { onOpenDetail(release) }) }
        }
    }
}

@Composable
private fun ReleaseRow(release: HyperOSRelease, onOpenDetail: () -> Unit = {}) {
    Column(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surface).clickable(onClick = onOpenDetail).padding(horizontal = 26.dp, vertical = 18.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
        Text(release.title, style = MaterialTheme.typography.titleMedium)
        val typeLabel = when (release.releaseType) {
            "stable" -> Res.string.hyperos_catalog_stable
            "beta" -> Res.string.hyperos_catalog_beta
            else -> Res.string.hyperos_catalog_dev
        }
        Text("${stringResource(typeLabel)} · ${release.updateVersion}", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
        Text(stringResource(Res.string.hyperos_catalog_week, release.week, release.releaseDate), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        val devices = release.devices.take(2).joinToString("、") { row ->
            row.deviceName + row.codename.takeIf(String::isNotBlank)?.let { "（$it）" }.orEmpty()
        }
        if (devices.isNotBlank()) Text("推送机型：$devices", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f))
}

@Composable
private fun FilterRow(values: List<String>, selected: String, onSelect: (String) -> Unit) {
    Row(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surface).horizontalScroll(rememberScrollState()).padding(horizontal = 18.dp, vertical = 9.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        values.forEach { value ->
            val selectedItem = value == selected
            val shape = RoundedCornerShape(14.dp)
            Text(
                value,
                modifier = Modifier
                    .background(if (selectedItem) MaterialTheme.colorScheme.primary.copy(alpha = 0.12f) else Color.Transparent, shape)
                    .clickable { onSelect(value) }
                    .padding(horizontal = 14.dp, vertical = 8.dp),
                color = if (selectedItem) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.labelLarge,
            )
        }
    }
    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f))
}

@Composable
private fun EmptyCatalogState(loading: Boolean) {
    Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        Text(stringResource(if (loading) Res.string.hyperos_catalog_loading else Res.string.hyperos_catalog_empty))
    }
}

@Composable
private fun EmptyCatalogMessage(message: String) {
    Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) { Text(message) }
}

private fun releaseTypeLabel(value: String): String = when (value) {
    "stable" -> "稳定版"
    "beta" -> "测试版"
    "dev" -> "开发版"
    else -> "全部"
}

private fun releaseTypeValue(label: String): String = when (label) {
    "稳定版" -> "stable"
    "测试版" -> "beta"
    "开发版" -> "dev"
    else -> "全部"
}
