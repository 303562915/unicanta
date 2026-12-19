package io.github.samolego.canta.ui.screen

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarBorder
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.samolego.canta.data.cache.ScreenCache
import io.github.samolego.canta.data.community.*
import io.github.samolego.canta.generated.resources.Res
import io.github.samolego.canta.generated.resources.hyperos_device_k100
import io.github.samolego.canta.generated.resources.hyperos_device_k100pro
import io.github.samolego.canta.generated.resources.hyperos_device_k100promax
import io.github.samolego.canta.generated.resources.hyperos_device_k90max
import io.github.samolego.canta.generated.resources.hyperos_device_k90ultra
import io.github.samolego.canta.ui.component.AvatarLoader
import io.github.samolego.canta.ui.component.cachedAvatar
import io.github.samolego.canta.ui.component.relativeStampText
import io.github.samolego.canta.util.DeviceProfile
import io.github.samolego.canta.ui.component.BottomBarItem
import io.github.samolego.canta.ui.component.CollapsingBottomBar
import io.github.samolego.canta.ui.component.FloatingPillBar
import io.github.samolego.canta.ui.component.dockScroll
import io.github.samolego.canta.ui.component.rememberDockVisibility
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import io.github.samolego.canta.ui.fl.FlGlass
import io.github.samolego.canta.ui.fl.FlNavBarStyle
import io.github.samolego.canta.ui.fl.FlGlyphIcon
import io.github.samolego.canta.ui.fl.FlGlyphs
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.math.roundToInt
import org.jetbrains.compose.resources.DrawableResource
import org.jetbrains.compose.resources.painterResource

private val BrandFilters = listOf("收藏", "小米", "红米")
private val BottomDestinations = listOf("讨论", "动态", "机型", "订阅")
private val CatalogTabsForUpdates = listOf("新版本", "时间表", "新评论", "新公告")
private const val D1_SNAPSHOT_CACHE_KEY = "hyperos.catalog.summaries"
private val MainReleaseFilters = listOf("全部", "正式版", "Beta版", "开发版")
private val CatalogBlue = Color(0xFF3455D9)
private val CatalogGreen = Color(0xFF22BE78)
private val BrandLaunchOrder = listOf("小米 18", "小米 17", "小米 15", "小米 14", "小米 13", "小米 12", "REDMI K100", "REDMI K90", "REDMI K80", "REDMI Turbo 5", "REDMI Note 15")

@Composable private fun catalogBackground() = if (isSystemInDarkTheme()) Color(0xFF17191D) else Color(0xFFEEEEEE)
@Composable private fun catalogSurface() = if (isSystemInDarkTheme()) Color(0xFF24272D) else Color.White
@Composable private fun catalogText() = if (isSystemInDarkTheme()) Color(0xFFEEEEF0) else Color(0xFF191919)
@Composable private fun catalogMuted() = if (isSystemInDarkTheme()) Color(0xFFADB0B7) else Color(0xFF6F6F6F)

private fun deviceLaunchDate(device: HyperOSDevice): String = "—"

/** The catalogue has its own visual hierarchy, shared by the four destinations and detail views. */
@Composable
fun HyperOSCatalogScreen(
    store: HyperOSCatalogStore,
    repository: PlanRepository,
    postStore: PostStore,
    reviewStore: HyperOSReviewStore,
    onOpenPost: (Long) -> Unit,
    onNavigateBack: () -> Unit,
    key: Any? = null,
    dockedNavBar: Boolean = false,
    liquidGlass: Int = 0,
    lensSeeThrough: Boolean = true,
    profile: DeviceProfile? = null,
) {
    var destination by remember { mutableIntStateOf(2) }
    var tab by remember { mutableIntStateOf(0) }
    var brand by remember { mutableStateOf("小米") }
    var series by remember { mutableStateOf("数字") }
    var channel by remember { mutableStateOf("稳定版") }
    var moreSeries by remember { mutableStateOf(false) }
    var releases by remember { mutableStateOf(ScreenCache.get<List<HyperOSRelease>>(D1_SNAPSHOT_CACHE_KEY).orEmpty()) }
    var announcements by remember { mutableStateOf<List<HyperOSRelease>>(emptyList()) }
    var devices by remember { mutableStateOf(ScreenCache.get<List<HyperOSDevice>>("hyperos.devices").orEmpty()) }
    var loading by remember { mutableStateOf(false) }
    var loadError by remember { mutableStateOf(false) }
    var selectedDevice by remember { mutableStateOf<HyperOSDevice?>(null) }
    var selectedRelease by remember { mutableStateOf<HyperOSRelease?>(null) }
    var selectedSchedule by remember { mutableStateOf<String?>(null) }
    var subscription by remember { mutableStateOf(ScreenCache.get<HyperOSEmailSubscription>(HYPEROS_SUBSCRIPTION_KEY) ?: HyperOSEmailSubscription()) }
    var actionStatus by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()

    fun refresh(force: Boolean = false) {
        if (loading) return
        scope.launch {
            loading = true
            try {
                val deviceJob = async { store.devices() }
                val summaryJob = async { store.catalogSummaries(forceRefresh = force) }
                val noticeJob = async { store.releases() }
                val fetchedDevices = deviceJob.await()
                val fetchedReleases = summaryJob.await()
                val fetchedNotices = noticeJob.await()
                if (fetchedDevices != null) devices = fetchedDevices
                if (fetchedReleases != null) {
                    releases = fetchedReleases
                    // Refresh a stale snapshot when it is intentionally empty so the update list can
                    // fall back to the uncapped ROM summary fetched by the Hub-backed catalogue.
                    if (fetchedReleases.isEmpty() && force) {
                        val fullHistory = store.catalogSummaries(forceRefresh = true)
                        if (!fullHistory.isNullOrEmpty()) releases = fullHistory
                    }
                }
                if (fetchedNotices != null) announcements = fetchedNotices.filter { it.releaseType == "dev" }
                loadError = fetchedDevices == null || fetchedReleases == null
            } finally { loading = false }
        }
    }
    LaunchedEffect(store, key) { refresh(force = true) }

    // Choose the newest Mainland build (including Beta), not an arbitrary international variant.
    val latest = remember(releases) {
        releases.flatMap { release -> release.devices.flatMap { row ->
            listOf(row.codename to release, row.deviceName.ifBlank { row.codename } to release)
        } }
            .groupBy({ it.first }, { it.second })
            .mapValues { (_, rows) ->
                val mainland = rows.filter { isHyperOSMainlandRelease(it.region, it.updateVersion) }
                mainland.maxWithOrNull(compareBy<HyperOSRelease> { it.releaseDate }.thenBy { it.updateVersion })
            }
    }
    val visibleDevices = remember(devices, brand, series, moreSeries, subscription.deviceCodenames) {
        devices.filter { device ->
            val domestic = isHyperOSMainlandDevice(device)
            val brandMatches = if (brand == "收藏") device.codename in subscription.deviceCodenames else if(brand == "红米") ("redmi" in device.deviceName.lowercase() || "红米" in device.deviceName || "poco" in device.deviceName.lowercase()) else matchesBrand(device, brand)
            val isPoco = "poco" in device.deviceName.lowercase()
            val seriesMatches = series == "全部" || deviceSeries(device, brand) == series || (series == "POCO" && isPoco)
            domestic && brandMatches && (!moreSeries || isPoco) && seriesMatches
        }.sortedWith(hyperOSDeviceOrder())
    }
    val visibleReleases = remember(releases, channel) {
        releases.filter { isHyperOSMainlandRelease(it.region, it.updateVersion) && (channel == "全部" || releaseFilterMatches(it, channel)) }
            .sortedWith(compareByDescending<HyperOSRelease> { it.releaseDate }.thenBy { it.title })
    }

    fun toggleFollow(device: HyperOSDevice) {
        val adding = device.codename !in subscription.deviceCodenames
        val updated = subscription.copy(deviceCodenames = if (adding) subscription.deviceCodenames + device.codename else subscription.deviceCodenames - device.codename)
        if (adding && subscription.email.isBlank()) {
            subscription = updated
            ScreenCache.put(HYPEROS_SUBSCRIPTION_KEY, updated)
            selectedDevice = null
            destination = 3
            actionStatus = "绑定邮箱后保存，即可接收这台机型的更新提醒"
        } else {
            scope.launch {
                val ok = store.saveSubscription(updated.email, updated.deviceCodenames.toList(), updated.enabled)
                if (ok) {
                    subscription = updated
                    ScreenCache.put(HYPEROS_SUBSCRIPTION_KEY, updated)
                }
                actionStatus = if (ok) { if (adding) "已关注" else "已取消关注" } else "关注保存失败，请重试"
            }
        }
    }
    fun back() {
        when {
            selectedRelease != null -> selectedRelease = null
            selectedDevice != null -> { selectedDevice = null; actionStatus = "" }
            selectedSchedule != null -> selectedSchedule = null
            destination != 2 -> destination = 2
            else -> onNavigateBack()
        }
    }

    val dockBackdrop = rememberLayerBackdrop()
    val (dock, dockScroll) = rememberDockVisibility()
    Box(modifier = Modifier.fillMaxSize()) {
    Scaffold(
        modifier = Modifier.fillMaxSize().layerBackdrop(dockBackdrop).dockScroll(dockScroll),
        containerColor = catalogBackground(),
        topBar = {
            Column(Modifier.fillMaxWidth().background(catalogBackground()).statusBarsPadding()) {
                Row(Modifier.fillMaxWidth().height(58.dp), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = { back() }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "返回", tint = catalogText(), modifier = Modifier.size(22.dp)) }
                    Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                        Text(when { selectedRelease != null -> "版本详情"; selectedDevice != null -> "机型详情"; selectedSchedule != null -> "发版时间表"; else -> "澎湃更新 | 微信小程序" }, fontSize = 19.sp, fontWeight = FontWeight.Medium, color = catalogText(), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    IconButton(onClick = { refresh(force = true) }, enabled = !loading) { Icon(Icons.Default.Refresh, "刷新", tint = catalogMuted(), modifier = Modifier.size(23.dp)) }
                }
            }
        },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding).padding(bottom = 96.dp)) {
            when {
                selectedRelease != null -> HyperOSReleaseDetail(selectedRelease!!)
                selectedDevice != null -> HyperOSDeviceDetail(
                    device = selectedDevice!!, latest = latest[selectedDevice!!.codename], repository = repository, store = store,
                    followed = selectedDevice!!.codename in subscription.deviceCodenames,
                    onFollowToggle = { toggleFollow(selectedDevice!!) }, onOpenRelease = { selectedRelease = it }, status = actionStatus,
                )
                selectedSchedule != null -> ReleaseList(releases.filter { scheduleKey(it) == selectedSchedule }, false, onOpenDetail = { selectedRelease = it })
                destination == 0 -> HyperOSReviewsPanel(reviewStore, devices, releases, profile)
                destination == 1 -> {
                    CatalogTabBar(CatalogTabsForUpdates, CatalogTabsForUpdates[tab], { tab = CatalogTabsForUpdates.indexOf(it) })
                    if (loadError && !loading) Text("部分数据加载失败，显示已缓存内容 · 点击右上角刷新", Modifier.padding(horizontal = 14.dp, vertical = 5.dp), fontSize = 11.sp, color = catalogMuted())
                    when(tab) {
                        0 -> {
                            FilterRow(MainReleaseFilters, channel) { channel = it }
                            ReleaseList(visibleReleases, loading && releases.isEmpty(), onOpenDetail = { selectedRelease = it })
                        }
                        1 -> ReleaseTimeline(releases, devices, loading && releases.isEmpty()) { selectedSchedule = it }
                        2 -> HyperOSCommunity(postStore, false, onOpenPost)
                        else -> AnnouncementList(announcements) { selectedRelease = it }
                    }
                }
                destination == 2 -> DeviceCatalog(
                    devices = visibleDevices,
                    latestReleaseByCodename = latest,
                    brandFilter = brand,
                    seriesFilter = series,
                    pocoOnly = moreSeries,
                    onBrandSelect = { value -> brand = value; moreSeries = false; series = when(value) { "小米" -> "数字"; "红米" -> "K系列"; else -> "全部" } },
                    onSeriesSelect = { series = it },
                    onPocoToggle = { moreSeries = it },
                    onOpenDetail = { selectedDevice = it },
                    repository = repository,
                    loading = loading && devices.isEmpty(),
                )
                destination == 3 -> HyperOSEmailBindingPanel(subscription, store) { updated -> subscription = updated; ScreenCache.put(HYPEROS_SUBSCRIPTION_KEY, updated) }
                else -> HyperOSCommunity(postStore, true, onOpenPost)
            }
        }
    }
        CollapsingBottomBar(
            visible = if (dockedNavBar) true else dock.visible,
            modifier = Modifier.align(Alignment.BottomCenter),
        ) {
            FloatingPillBar(
                items = listOf(
                    BottomBarItem("discuss", FlGlyphs.profiles, BottomDestinations[0], destination == 0),
                    BottomBarItem("updates", FlGlyphs.requests, BottomDestinations[1], destination == 1),
                    BottomBarItem("devices", FlGlyphs.dashboard, BottomDestinations[2], destination == 2),
                    BottomBarItem("subscribe", FlGlyphs.star, BottomDestinations[3], destination == 3),
                ),
                onSelect = { key ->
                    val index = when (key) {
                        "discuss" -> 0
                        "updates" -> 1
                        "devices" -> 2
                        else -> 3
                    }
                    destination = index
                    selectedDevice = null
                    selectedRelease = null
                    selectedSchedule = null
                    if (index == 1) {
                        tab = 0
                        channel = "稳定版"
                    }
                    actionStatus = ""
                },
                style = if (dockedNavBar) FlNavBarStyle.Docked else FlNavBarStyle.Floating,
                glass = FlGlass.ofStored(liquidGlass),
                lensSeeThrough = lensSeeThrough,
                backdrop = dockBackdrop,
            )
        }
    }
}

@Composable
private fun CatalogTabBar(values: List<String>, selected: String, onSelect: (String) -> Unit) {
    Row(Modifier.padding(horizontal = 10.dp, vertical = 6.dp).fillMaxWidth().clip(RoundedCornerShape(9.dp)).background(catalogSurface())) {
        values.forEach { value ->
            val active = value == selected
            Column(Modifier.weight(1f).clickable { onSelect(value) }, horizontalAlignment = Alignment.CenterHorizontally) {
                Text(value, modifier = Modifier.padding(vertical = 12.dp), fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = if(active) CatalogBlue else catalogText(), maxLines = 1)
                Box(Modifier.width(22.dp).height(3.dp).background(if(active) CatalogBlue else Color.Transparent))
            }
        }
    }
}

@Composable
private fun CatalogFilterCapsule(label: String, selected: Boolean, onClick: () -> Unit) {
    val shape = RoundedCornerShape(50)
    Box(
        Modifier.heightIn(min = 48.dp).clip(shape)
            .background(if (selected) CatalogBlue.copy(alpha = if (isSystemInDarkTheme()) .24f else .12f) else catalogSurface())
            .border(1.dp, if (selected) CatalogBlue.copy(alpha = .36f) else catalogMuted().copy(alpha = .16f), shape)
            .clickable(onClick = onClick)
            .padding(horizontal = 11.dp, vertical = 6.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(label, fontSize = 12.sp, color = if (selected) CatalogBlue else catalogText(), maxLines = 1)
    }
}

@Composable
private fun FilterRow(values: List<String>, selected: String, onSelect: (String) -> Unit) {
    Row(
        Modifier.padding(horizontal = 10.dp, vertical = 1.dp).fillMaxWidth().horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        values.forEach { value ->
            val active = value == selected
            Box(Modifier.widthIn(min = 72.dp).heightIn(min = 48.dp).clip(RoundedCornerShape(8.dp))
                .background(if(active) CatalogBlue.copy(alpha = .13f) else catalogSurface())
                .border(1.dp, if(active) CatalogBlue.copy(alpha = .2f) else catalogMuted().copy(alpha = .1f), RoundedCornerShape(8.dp))
                .clickable { onSelect(value) }.padding(vertical = 9.dp, horizontal = 8.dp), contentAlignment = Alignment.Center) {
                Text(value, fontSize = 14.sp, color = if(active) CatalogBlue else catalogText(), maxLines = 1)
            }
        }
    }
}

@Composable
private fun DeviceCatalog(
    devices: List<HyperOSDevice>, latestReleaseByCodename: Map<String, HyperOSRelease?>,
    brandFilter: String, seriesFilter: String, pocoOnly: Boolean, onBrandSelect: (String) -> Unit, onSeriesSelect: (String) -> Unit,
    onPocoToggle: (Boolean) -> Unit, onOpenDetail: (HyperOSDevice) -> Unit, repository: PlanRepository, loading: Boolean,
) {
    CatalogTabBar(BrandFilters, brandFilter, onBrandSelect)
    val filters = when {
        brandFilter == "小米" -> listOf("数字", "MIX", "Civi", "平板", "全部")
        brandFilter == "红米" -> listOf("K系列", "Turbo", "Note", "数字", "平板", "POCO", "全部")
        else -> listOf("C", "F", "M", "X", "数字", "平板", "全部")
    }
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 10.dp, vertical = 3.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        filters.forEach { value ->
            CatalogFilterCapsule(value, selected = seriesFilter == value) { onSeriesSelect(value) }
        }
        if (brandFilter == "红米") {
            CatalogFilterCapsule("POCO", selected = pocoOnly) { onPocoToggle(!pocoOnly) }
        }
    }
    if (devices.isEmpty()) { EmptyCatalogState(loading); return }
    if(loading) Text("正在同步机型…", Modifier.padding(horizontal = 14.dp, vertical = 4.dp), fontSize = 11.sp, color = catalogMuted())
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(horizontal = 10.dp, vertical = 7.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        items(devices, key = { "${it.codename}:${it.deviceName}" }) { device ->
            val latestRelease = latestReleaseByCodename[device.deviceName] ?: latestReleaseByCodename[device.codename]
            DeviceRow(device, latestRelease, repository, deviceLaunchDate(device)) { onOpenDetail(device) }
        }
    }
}

@Composable
private fun DeviceRow(device: HyperOSDevice, latestRelease: HyperOSRelease?, repository: PlanRepository, launchDate: String, onOpenDetail: () -> Unit) {
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(catalogSurface()).clickable(onClick = onOpenDetail)
        .padding(horizontal = 10.dp, vertical = 9.dp), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
        DeviceArtwork(device, repository, 52.dp, 68.dp)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
                Text(device.deviceName, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = catalogText(), maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(device.codename.substringAfter('_', missingDelimiterValue = device.codename), fontSize = 11.sp, color = catalogMuted(), maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Text("${latestRelease?.releaseDate?.ifBlank { "暂无推送" } ?: "暂无推送"} · ${latestRelease?.updateVersion ?: "暂无版本"}", fontSize = 12.sp, color = CatalogBlue, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                val supported = device.supports.filter { it.startsWith("OS") || it.startsWith("HyperOS", ignoreCase = true) }.sortedBy { it.removePrefix("HyperOS").removePrefix("OS").toDoubleOrNull() ?: 0.0 }
                if (supported.isEmpty()) {
                    Text("暂无升级计划", fontSize = 12.sp, color = catalogMuted())
                } else {
                    Icon(Icons.Default.Check, null, tint = CatalogGreen, modifier = Modifier.size(14.dp))
                    Text("升级计划", fontSize = 11.sp, color = catalogMuted())
                    supported.takeLast(3).forEach { version ->
                        Text(version, fontSize = 11.sp, color = catalogMuted(), modifier = Modifier.padding(start = 3.dp))
                    }
                }
            }
        }
        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = catalogMuted().copy(alpha = .6f), modifier = Modifier.size(18.dp))
    }
}

@Composable
private fun HyperOSDeviceDetail(
    device: HyperOSDevice, latest: HyperOSRelease?, repository: PlanRepository, store: HyperOSCatalogStore,
    followed: Boolean, onFollowToggle: () -> Unit, onOpenRelease: (HyperOSRelease) -> Unit, status: String,
) {
    var firmware by remember(device.codename, device.deviceName) { mutableStateOf<List<HyperOSRelease>?>(null) }
    var loading by remember(device.codename, device.deviceName) { mutableStateOf(true) }
    var channel by remember(device.codename, device.deviceName) { mutableStateOf("全部") }
    LaunchedEffect(device.codename, device.deviceName, device.sourceUrl) { firmware = store.firmware(device); loading = false }
    val shown = firmware.orEmpty().filter { channel == "全部" || releaseFilterMatches(it, channel) }
    val uri = LocalUriHandler.current
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item {
            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(CatalogBlue).padding(18.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(18.dp), verticalAlignment = Alignment.CenterVertically) {
                    DeviceArtwork(device, repository, 100.dp, 132.dp)
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(device.deviceName, fontSize = 21.sp, fontWeight = FontWeight.SemiBold, color = Color.White)
                        Text("${device.brand} · ${device.codename.substringAfter('_', missingDelimiterValue = device.codename)}", fontSize = 12.sp, color = Color.White.copy(alpha = .82f))
                        Text("机型数量：1", fontSize = 12.sp, color = Color.White.copy(alpha = .8f))
                        Button(onClick = onFollowToggle, shape = RoundedCornerShape(8.dp), colors = ButtonDefaults.buttonColors(containerColor = Color.White, contentColor = CatalogBlue), contentPadding = PaddingValues(horizontal = 22.dp, vertical = 8.dp)) { Text(if(followed) "已关注" else "关注") }
                    }
                }
                if(status.isNotBlank()) Text(status, fontSize = 12.sp, color = Color.White)
            }
        }
        item {
            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(catalogSurface()).padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("系统支持", fontWeight = FontWeight.SemiBold, fontSize = 16.sp, color = catalogText())
                DetailLine("支持版本", device.supports.joinToString(" · "))
                DetailLine("Android", device.android.joinToString(" / "))
                DetailLine("支持地区", device.regions.joinToString(" / "))
                Text("查看机型资料 ›", Modifier.clickable { uri.openUri(device.sourceUrl) }, color = CatalogBlue, fontSize = 13.sp)
            }
        }
        item { Text("固件版本", Modifier.padding(start = 4.dp, top = 4.dp), fontWeight = FontWeight.SemiBold, fontSize = 17.sp, color = catalogText()) }
        item { FilterRow(listOf("全部", "正式版", "Beta版", "开发版"), channel) { channel = it } }
        if (loading) item { Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator(color = CatalogBlue) } }
        else if (shown.isEmpty()) item { Text(if(firmware == null) "固件加载失败，请返回重试" else "该机型暂无此渠道的澎湃OS固件", Modifier.padding(16.dp), color = catalogMuted()) }
        items(shown, key = { it.id }) { release -> ReleaseRow(release) { onOpenRelease(release) } }
    }
}

@Composable
private fun HyperOSReleaseDetail(release: HyperOSRelease) {
    val uri = LocalUriHandler.current
    val clipboard = LocalClipboardManager.current
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item {
            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(catalogSurface()).padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(release.updateVersion, fontSize = 23.sp, fontWeight = FontWeight.SemiBold, color = catalogText())
                Text(release.title, fontSize = 15.sp, color = catalogMuted())
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ReleaseBadge(if(releaseFilterMatches(release, "Beta版")) "Beta" else if(releaseFilterMatches(release, "开发版")) "开发版" else "正式版")
                    Text(release.releaseDate, color = catalogMuted(), fontSize = 13.sp)
                }
                HorizontalDivider(color = catalogMuted().copy(alpha = .12f))
                DetailLine("发布渠道", release.branchName.ifBlank { releaseTypeLabel(release.releaseType) })
                DetailLine("适用地区", release.region.ifBlank { "见固件版本标识" })
                release.devices.distinctBy { it.codename }.forEach { device ->
                    DetailLine("适用机型", device.deviceName.ifBlank { device.codename })
                    DetailLine("Android", device.android.ifBlank { "未提供" })
                }
            }
        }
        item {
            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(catalogSurface()).padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("版本说明", fontSize = 17.sp, fontWeight = FontWeight.SemiBold, color = catalogText())
                Text(release.description.ifBlank { "源站未提供这条固件的更新日志。可查看源数据及固件包信息。" }, fontSize = 14.sp, lineHeight = 22.sp, color = catalogMuted())
                release.devices.distinctBy { it.codename }.forEach { device ->
                    val deviceName = device.deviceName.ifBlank { device.codename }
                    val recoveryUrl = hyperOSDownloadUrl(release.updateVersion, device.recovery)
                    val fastbootUrl = hyperOSDownloadUrl(release.updateVersion, device.fastboot)
                    DetailLine("卡刷包", recoveryUrl?.let { "$deviceName · ${device.recovery.trim()}" } ?: "$deviceName · 源站未提供", link = recoveryUrl, onCopy = recoveryUrl?.let { url -> { clipboard.setText(AnnotatedString(url)) } })
                    DetailLine("线刷包", fastbootUrl?.let { "$deviceName · ${device.fastboot.trim()}" } ?: "$deviceName · 源站未提供", link = fastbootUrl, onCopy = fastbootUrl?.let { url -> { clipboard.setText(AnnotatedString(url)) } })
                }
                OutlinedButton(onClick = { uri.openUri(release.sourceUrl) }, shape = RoundedCornerShape(9.dp), modifier = Modifier.fillMaxWidth()) { Text("查看源数据", color = CatalogBlue) }
            }
        }
    }
}

@Composable
private fun DetailLine(title: String, value: String, link: String? = null, onCopy: (() -> Unit)? = null) {
    val uri = LocalUriHandler.current
    var copied by remember(link) { mutableStateOf(false) }
    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(title, fontSize = 13.sp, color = catalogMuted(), modifier = Modifier.width(66.dp))
        if (link != null) {
            Text(
                value,
                fontSize = 13.sp,
                color = CatalogBlue,
                modifier = Modifier.weight(1f).clickable { uri.openUri(link) },
            )
            if (onCopy != null) {
                Text(
                    if (copied) "已复制" else "复制",
                    fontSize = 12.sp,
                    color = if (copied) CatalogGreen else CatalogBlue,
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .clickable {
                            onCopy()
                            copied = true
                        }
                        .padding(horizontal = 6.dp, vertical = 4.dp),
                )
            }
        } else {
            Text(value.ifBlank { "未提供" }, fontSize = 13.sp, color = catalogText(), modifier = Modifier.weight(1f))
        }
    }
}

/**
 * 小米官方 CDN 的固件地址：`https://cdnorg.d.miui.com/<版本号>/<文件名>`。
 * 源站已经给完整链接时原样使用；文件名为空时返回 null（页面显示「源站未提供」）。
 */
internal fun hyperOSDownloadUrl(version: String, file: String): String? {
    val name = file.trim()
    if (name.isBlank()) return null
    if (name.startsWith("http://", ignoreCase = true) || name.startsWith("https://", ignoreCase = true)) return name
    val build = version.trim()
    if (build.isBlank()) return null
    return "https://cdnorg.d.miui.com/$build/$name"
}

@Composable
private fun ReleaseBadge(label: String) {
    Text(label, Modifier.clip(RoundedCornerShape(4.dp)).background(CatalogBlue.copy(alpha = .1f)).padding(horizontal = 7.dp, vertical = 3.dp), fontSize = 11.sp, color = CatalogBlue)
}

@Composable
private fun ReleaseList(releases: List<HyperOSRelease>, loading: Boolean, onOpenDetail: (HyperOSRelease) -> Unit) {
    if(releases.isEmpty()) { EmptyCatalogState(loading); return }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        items(releases, key = { it.id }) { release -> ReleaseRow(release) { onOpenDetail(release) } }
    }
}

@Composable
private fun ReleaseRow(release: HyperOSRelease, onOpenDetail: () -> Unit) {
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(catalogSurface()).clickable(onClick = onOpenDetail).padding(16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(release.title, fontSize = 16.sp, fontWeight = FontWeight.Medium, color = catalogText(), maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(release.updateVersion, fontSize = 14.sp, color = CatalogBlue, maxLines = 2)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                ReleaseBadge(if(releaseFilterMatches(release, "Beta版")) "Beta" else if(releaseFilterMatches(release, "开发版")) "开发版" else "正式版")
                Icon(Icons.Default.DateRange, null, Modifier.size(14.dp), tint = catalogMuted())
                Text(release.releaseDate, fontSize = 12.sp, color = catalogMuted())
            }
            val names = release.devices.distinctBy { it.codename }.joinToString("、") { it.deviceName.ifBlank { it.codename } }
            if(names.isNotBlank()) Text("推送机型：$names", fontSize = 12.sp, color = catalogMuted(), maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, Modifier.size(22.dp), tint = catalogMuted().copy(alpha = .6f))
    }
}

private fun scheduleKey(release: HyperOSRelease): String {
    val version = Regex("OS([0-9]+[.][0-9]+)").find(release.updateVersion)?.groupValues?.get(1) ?: "其他"
    val type = when {
        release.branchName.contains("Beta", ignoreCase = true) || release.branchName.contains("测试") || release.updateVersion.contains("BETA", ignoreCase = true) -> "beta"
        release.branchName.contains("开发") || release.branchName.contains("Dev", ignoreCase = true) || release.updateVersion.endsWith("DEV", ignoreCase = true) -> "dev"
        else -> "stable"
    }
    return "$version|$type"
}

@Composable
private fun ReleaseTimeline(releases: List<HyperOSRelease>, devices: List<HyperOSDevice>, loading: Boolean, onOpen: (String) -> Unit) {
    var scheduleChannel by remember { mutableStateOf("全部") }
    val groups = remember(releases, scheduleChannel) { releases.filter { isHyperOSMainlandRelease(it.region, it.updateVersion) && (scheduleChannel == "全部" || releaseFilterMatches(it, scheduleChannel)) }.groupBy(::scheduleKey).entries.sortedByDescending { it.key } }
    Column(Modifier.fillMaxSize()) {
        FilterRow(listOf("全部", "正式版", "Beta版", "开发版"), scheduleChannel) { scheduleChannel = it }
        if(groups.isEmpty()) { EmptyCatalogState(loading); return@Column }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item { Text("按源站已收录固件汇总；未公布的推送计划不计入统计。", fontSize = 11.sp, color = catalogMuted(), modifier = Modifier.padding(4.dp)) }
        items(groups, key = { it.key }) { (key, rows) ->
            val count = rows.flatMap { it.devices }.map { it.codename }.distinct().size
            Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(catalogSurface()).clickable { onOpen(key) }.padding(horizontal = 16.dp, vertical = 22.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(9.dp)) {
                    Text("澎湃OS ${key.substringBefore('|')} ${scheduleTypeLabel(key.substringAfter('|'))} · 发版时间表", color = catalogText(), fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                        Icon(Icons.Default.Check, null, Modifier.size(18.dp), tint = CatalogGreen)
                        Text("已收录 $count 台机型", color = catalogText(), fontSize = 14.sp)
                    }
                }
                Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, Modifier.size(22.dp), tint = catalogMuted().copy(alpha = .6f))
            }
        }
    }
    }
}

@Composable
private fun AnnouncementList(announcements: List<HyperOSRelease>, onOpen: (HyperOSRelease) -> Unit) {
    var filter by remember { mutableStateOf("发版公告") }
    val uri = LocalUriHandler.current
    FilterRow(listOf("发版公告", "小米公告", "玩转澎湃", "公众号文章"), filter) { filter = it }
    if(filter == "发版公告") {
        Column(Modifier.fillMaxSize()) {
            Text("MiROMS Hub · 开发版历史公告", Modifier.padding(horizontal = 14.dp, vertical = 10.dp), fontSize = 11.sp, color = catalogMuted())
            ReleaseList(announcements, false, onOpen)
        }
    } else {
        Column(Modifier.padding(16.dp).clip(RoundedCornerShape(10.dp)).background(catalogSurface()).padding(18.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Text(filter, fontWeight = FontWeight.SemiBold, color = catalogText(), fontSize = 17.sp)
            Text("当前数据源未提供此栏目文章；可前往小米社区查看官方公告。", color = catalogMuted(), fontSize = 14.sp, lineHeight = 22.sp)
            OutlinedButton(onClick = { uri.openUri("https://www.xiaomi.cn/") }, shape = RoundedCornerShape(8.dp)) { Text("前往小米社区", color = CatalogBlue) }
        }
    }
}

@Composable
private fun EmptyCatalogState(loading: Boolean) {
    Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
        if(loading) CircularProgressIndicator(color = CatalogBlue)
        else Text("暂无对应数据", color = catalogMuted(), fontSize = 14.sp)
    }
}

private fun releaseFilterMatches(release: HyperOSRelease, filter: String): Boolean {
    val channel = release.branchName
    val beta = channel.contains("Beta", ignoreCase = true) || channel.contains("测试") || release.updateVersion.contains("BETA", ignoreCase = true)
    val dev = channel.contains("开发") || channel.contains("Dev", ignoreCase = true) || release.updateVersion.endsWith("DEV", ignoreCase = true)
    val stable = channel.contains("正式版") || release.updateVersion.endsWith("CNXM")
    return when(filter) {
        "稳定版", "正式版" -> stable && !beta && !dev
        "测试版", "Beta版" -> beta
        "开发版" -> dev
        "全部" -> true
        else -> false
    }
}

private fun releaseTypeLabel(type: String) = when(type) { "stable" -> "正式版"; "beta" -> "测试版"; "dev" -> "开发版"; else -> type }
private fun scheduleTypeLabel(type: String) = if(type == "stable") "正式版" else releaseTypeLabel(type)


internal fun matchesBrand(device: HyperOSDevice, brand: String): Boolean {
    val value = device.deviceName.lowercase()
    return when(brand) {
        "红米" -> "redmi" in value || "红米" in value || "poco" in value
        "POCO" -> "poco" in value
        "小米" -> value.startsWith("小米") || value.startsWith("xiaomi") || value.startsWith("mi ")
        else -> false
    }
}

internal fun deviceSeries(device: HyperOSDevice, brand: String): String {
    val value = device.deviceName.lowercase()
    return when {
        "poco" in value && brand == "红米" -> "POCO"
        "pad" in value || "平板" in value -> "平板"
        "civi" in value -> "Civi"
        "mix" in value || ("fold" in value && "18" !in value) || "flip" in value -> "MIX"
        brand == "红米" && Regex("k[0-9]").containsMatchIn(value) -> "K系列"
        brand == "红米" && "turbo" in value -> "Turbo"
        brand == "红米" && "note" in value -> "Note"
        Regex("(?:小米|xiaomi|mi|redmi|红米)\\s*[0-9]").containsMatchIn(value) -> "数字"
        else -> "其他"
    }
}

/** Natural model generation order; the reference places base/Pro Max/Pro/Fold within a generation. */
internal fun hyperOSDeviceOrder(): Comparator<HyperOSDevice> =
    compareBy<HyperOSDevice> { modelFamilyOrder(it.deviceName) }
        .thenByDescending { deviceModelSortKey(it.deviceName).generation }
        .thenBy { deviceModelSortKey(it.deviceName).variant }
        .thenBy { it.deviceName }

internal fun modelFamilyOrder(name: String): Int = BrandLaunchOrder.indexOfFirst { family ->
    name.startsWith(family, ignoreCase = true)
}.let { if (it < 0) BrandLaunchOrder.size else it }

internal data class HyperOSModelSortKey(val generation: Int, val variant: Int)

internal fun deviceModelSortKey(deviceName: String): HyperOSModelSortKey {
    val name = deviceName.lowercase()
    val generation = Regex("[0-9]+").find(name)?.value?.toIntOrNull() ?: -1
    val suffix = name.substringAfter(Regex("[0-9]+").find(name)?.value ?: "", "").trim()
    val variant = when {
        suffix.isEmpty() -> 0
        suffix.startsWith("pro max") -> 1
        suffix.startsWith("ultra") || suffix.contains("至尊") -> 1
        suffix.startsWith("pro") -> 2
        suffix.startsWith("fold") -> 3
        suffix.startsWith("t pro") -> 4
        suffix.startsWith("t") -> 5
        else -> 6
    }
    return HyperOSModelSortKey(generation, variant)
}

/** Hub does not publish retail-launch dates; only label dates that come from actual firmware rows. */


@Composable
private fun DeviceArtwork(device: HyperOSDevice, repository: PlanRepository, width: Dp = 82.dp, height: Dp = 108.dp) {
    val deviceName = device.deviceName
    val localImage = localDeviceImage(deviceName)
    val hubImageUrl = hyperOSDeviceImageUrl(device)
    // 以 codename + 展示名作为状态键，并立即绘制内存/磁盘缓存图，避免回到列表后重复等待网络。
    var remotePhoto by remember(device.codename, deviceName, hubImageUrl) { mutableStateOf(cachedAvatar(hubImageUrl)) }
    LaunchedEffect(device.codename, deviceName, hubImageUrl) {
        // 缓存图可先展示；后台刷新 Hub 图，失败后限时查 device_images.json。
        var photo = AvatarLoader.load(hubImageUrl) ?: remotePhoto
        if (photo == null) {
            val url = withTimeoutOrNull(4_000L) { repository.deviceImageByName(deviceName)?.image?.takeIf { it.isNotBlank() } }
            if (url != null) photo = AvatarLoader.load(url)
        }
        remotePhoto = photo
    }
    val shape = RoundedCornerShape(12.dp)
    val photoModifier = Modifier.size(width = width, height = height)
    when {
        remotePhoto != null -> Image(
            bitmap = remotePhoto!!,
            contentDescription = deviceName,
            modifier = photoModifier.clip(shape),
            contentScale = ContentScale.Fit,
        )
        localImage != null -> Image(
            painter = painterResource(localImage),
            contentDescription = deviceName,
            modifier = photoModifier.clip(shape),
            contentScale = ContentScale.Crop,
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

/** 用户截图里裁出的 5 张 Redmi K 系列渲染图；其余机型走 Hub / device_images.json。 */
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
private fun HyperOSEmailBindingPanel(
    subscription: HyperOSEmailSubscription,
    store: HyperOSCatalogStore,
    onSubscriptionChange: (HyperOSEmailSubscription) -> Unit,
) {
    var email by remember { mutableStateOf(subscription.email) }
    var status by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    fun validEmail(value: String): Boolean =
        value.contains("@") && value.substringAfter("@").contains(".")

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Text("邮箱更新提醒", style = MaterialTheme.typography.headlineSmall)
        Text(
            "绑定邮箱后，关注的机型有新版本时会发邮件通知；没有新版本不会发送。",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(20.dp),
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 1.dp,
        ) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(
                    value = email,
                    onValueChange = { email = it.trim(); status = "" },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("邮箱地址") },
                    placeholder = { Text("name@example.com") },
                    singleLine = true,
                    shape = RoundedCornerShape(16.dp),
                )
                Button(
                    onClick = {
                        val trimmed = email.trim()
                        if (!validEmail(trimmed)) {
                            status = "邮箱格式不正确"
                        } else {
                            val updated = subscription.copy(email = trimmed, enabled = true)
                            onSubscriptionChange(updated)
                            busy = true
                            status = "正在保存…"
                            scope.launch {
                                val ok = store.saveSubscription(trimmed, updated.deviceCodenames.toList(), true)
                                busy = false
                                status = if (ok) "已保存，关注机型有新版本时会发邮件通知。" else "保存失败，请稍后重试。"
                            }
                        }
                    },
                    modifier = Modifier.fillMaxWidth().height(48.dp),
                    shape = RoundedCornerShape(50),
                    enabled = !busy,
                ) { Text("保存邮箱", style = MaterialTheme.typography.titleSmall) }
                OutlinedButton(
                    onClick = {
                        val trimmed = email.trim()
                        if (!validEmail(trimmed)) {
                            status = "邮箱格式不正确"
                        } else {
                            busy = true
                            status = "正在发送测试邮件…"
                            scope.launch {
                                val ok = store.sendTestEmail(trimmed)
                                busy = false
                                status = if (ok) "测试邮件已发送，请查看收件箱。" else "测试邮件发送失败，请检查邮箱地址或稍后重试。"
                            }
                        }
                    },
                    modifier = Modifier.fillMaxWidth().height(48.dp),
                    shape = RoundedCornerShape(50),
                    enabled = !busy,
                ) { Text("发送测试邮件", style = MaterialTheme.typography.titleSmall) }
                if (status.isNotBlank()) {
                    Text(status, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
        Text(
            "已关注机型：${if (subscription.deviceCodenames.isEmpty()) "暂无（在机型详情页点「关注」添加）" else subscription.deviceCodenames.joinToString("、")}",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

private data class ReviewTarget(val key: String, val name: String, val subtitle: String = "")

/**
 * 澎湃更新「讨论」：按机型 / 系统版本看评价、写评价。
 * 数据来自 `/api/v1/hyperos-reviews`（D1），不展示社区帖子。
 */
@Composable
private fun HyperOSReviewsPanel(
    store: HyperOSReviewStore,
    devices: List<HyperOSDevice>,
    releases: List<HyperOSRelease>,
    profile: DeviceProfile?,
) {
    var kind by remember { mutableStateOf("机型评价") }
    val type = if (kind == "系统评价") "system" else "device"
    var summaries by remember { mutableStateOf<List<HyperOSReviewSummary>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var loadError by remember { mutableStateOf(false) }
    var refreshKey by remember { mutableIntStateOf(0) }
    var selectedKey by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(store, type, refreshKey) {
        loading = true
        loadError = false
        val fetched = store.list(type)
        if (fetched == null) loadError = true else summaries = fetched
        loading = false
    }

    val byKey = remember(summaries) { summaries.associateBy { it.targetKey } }
    val targets = remember(kind, devices, releases, byKey) {
        if (type == "device") {
            devices.map { ReviewTarget(it.codename, it.deviceName, it.brand) }
        } else {
            releases.filter { isHyperOSMainlandRelease(it.region, it.updateVersion) }
                .distinctBy { it.updateVersion }
                .map { ReviewTarget(it.updateVersion, it.updateVersion, it.title) }
        }.sortedWith(compareByDescending<ReviewTarget> { byKey[it.key]?.count ?: 0 }.thenBy { it.name })
    }
    val selected = selectedKey?.let { key ->
        targets.firstOrNull { it.key == key } ?: byKey[key]?.let { ReviewTarget(it.targetKey, it.targetName) }
    }

    Column(Modifier.fillMaxSize()) {
        FilterRow(listOf("机型评价", "系统评价"), kind) { kind = it; selectedKey = null }
        when {
            selected != null -> HyperOSReviewDetail(
                store = store,
                target = selected,
                type = type,
                summary = byKey[selected.key],
                profile = profile,
                onBack = { selectedKey = null },
                onChanged = { refreshKey++ },
            )
            loading && summaries.isEmpty() -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = CatalogBlue)
            }
            targets.isEmpty() -> EmptyCatalogState(false)
            else -> LazyColumn(
                Modifier.fillMaxSize(),
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 7.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (loadError) item {
                    Text("评价加载失败，显示已缓存内容 · 点击右上角刷新", fontSize = 11.sp, color = catalogMuted())
                }
                items(targets, key = { it.key }) { target ->
                    ReviewTargetRow(target, byKey[target.key]) { selectedKey = target.key }
                }
            }
        }
    }
}

@Composable
private fun ReviewTargetRow(target: ReviewTarget, summary: HyperOSReviewSummary?, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(catalogSurface())
            .clickable(onClick = onClick).padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(target.name, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = catalogText(), maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (target.subtitle.isNotBlank()) {
                Text(target.subtitle, fontSize = 11.sp, color = catalogMuted(), maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            if (summary != null && summary.count > 0) {
                Text("★ ${formatReviewRating(summary.rating)} · ${summary.count} 人评价", fontSize = 12.sp, color = CatalogBlue)
            } else {
                Text("暂无评价 · 点此写第一条", fontSize = 12.sp, color = catalogMuted())
            }
        }
        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = catalogMuted().copy(alpha = .6f), modifier = Modifier.size(18.dp))
    }
}

@Composable
private fun HyperOSReviewDetail(
    store: HyperOSReviewStore,
    target: ReviewTarget,
    type: String,
    summary: HyperOSReviewSummary?,
    profile: DeviceProfile?,
    onBack: () -> Unit,
    onChanged: () -> Unit,
) {
    var rating by remember(target.key) { mutableStateOf(0) }
    var body by remember(target.key) { mutableStateOf("") }
    var submitting by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()
    val reviews = summary?.reviews.orEmpty()

    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(10.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, "返回评价列表", tint = catalogText(), modifier = Modifier.size(22.dp))
                }
                Column(Modifier.weight(1f)) {
                    Text(target.name, fontSize = 18.sp, fontWeight = FontWeight.SemiBold, color = catalogText(), maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Text(
                        if (summary != null && summary.count > 0) "★ ${formatReviewRating(summary.rating)} · ${summary.count} 人评价" else "暂无评价",
                        fontSize = 12.sp,
                        color = catalogMuted(),
                    )
                }
            }
        }
        item {
            Column(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(catalogSurface()).padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text("写评价", fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = catalogText())
                Row(verticalAlignment = Alignment.CenterVertically) {
                    (1..5).forEach { star ->
                        IconButton(onClick = { rating = star }, modifier = Modifier.size(40.dp)) {
                            Icon(
                                if (star <= rating) Icons.Rounded.Star else Icons.Rounded.StarBorder,
                                contentDescription = "$star 星",
                                tint = if (star <= rating) CatalogBlue else catalogMuted(),
                                modifier = Modifier.size(28.dp),
                            )
                        }
                    }
                }
                OutlinedTextField(
                    value = body,
                    onValueChange = { if (it.length <= 500) body = it },
                    modifier = Modifier.fillMaxWidth(),
                    placeholder = { Text("说说这台手机 / 这个版本的实际体验…", fontSize = 13.sp) },
                    minLines = 3,
                    maxLines = 5,
                    shape = RoundedCornerShape(10.dp),
                )
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(status, Modifier.weight(1f), fontSize = 12.sp, color = catalogMuted())
                    Button(
                        onClick = {
                            if (rating !in 1..5) {
                                status = "请先选择星级"
                            } else {
                                submitting = true
                                status = "正在发布…"
                                scope.launch {
                                    val ok = store.submit(
                                        targetType = type,
                                        targetKey = target.key,
                                        targetName = target.name,
                                        rating = rating,
                                        body = body.trim(),
                                        deviceModel = profile?.displayModel.orEmpty(),
                                        systemName = profile?.systemLabel().orEmpty(),
                                    )
                                    submitting = false
                                    if (ok) {
                                        rating = 0
                                        body = ""
                                        status = "已发布，可在下方看到你的评价"
                                        onChanged()
                                    } else {
                                        status = "发布失败，请稍后重试"
                                    }
                                }
                            }
                        },
                        enabled = !submitting,
                        shape = RoundedCornerShape(50),
                        colors = ButtonDefaults.buttonColors(containerColor = CatalogBlue, contentColor = Color.White),
                    ) { Text("发布评价", fontSize = 13.sp) }
                }
            }
        }
        if (reviews.isEmpty()) {
            item { Text("还没有人评价，来写第一条吧。", Modifier.padding(12.dp), fontSize = 13.sp, color = catalogMuted()) }
        }
        items(reviews, key = { it.id }) { review -> HyperOSReviewRow(review) }
    }
}

@Composable
private fun HyperOSReviewRow(review: HyperOSReview) {
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(catalogSurface()).padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(review.authorName.ifBlank { "匿名用户" }, Modifier.weight(1f), fontSize = 14.sp, fontWeight = FontWeight.Medium, color = catalogText())
            Text("★ ${review.rating}", fontSize = 12.sp, color = CatalogBlue)
        }
        val meta = listOf(review.deviceModel, review.systemName).filter(String::isNotBlank).joinToString(" · ")
        if (meta.isNotBlank()) Text(meta, fontSize = 11.sp, color = catalogMuted())
        if (review.body.isNotBlank()) Text(review.body, fontSize = 14.sp, lineHeight = 20.sp, color = catalogText())
        if (review.createdAt.isNotBlank()) Text(relativeStampText(review.createdAt), fontSize = 11.sp, color = catalogMuted())
    }
}

private fun formatReviewRating(value: Double): String {
    val tenths = (value * 10).roundToInt()
    return if (tenths % 10 == 0) "${tenths / 10}" else "${tenths / 10}.${tenths % 10}"
}
