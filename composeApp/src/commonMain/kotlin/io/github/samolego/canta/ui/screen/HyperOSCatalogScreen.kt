package io.github.samolego.canta.ui.screen

import androidx.compose.foundation.BorderStroke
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
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Android
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.NotificationsNone
import androidx.compose.material.icons.filled.PhoneAndroid
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarBorder
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.backhandler.BackHandler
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
import io.github.samolego.canta.ui.fl.FlGlyphIcon
import io.github.samolego.canta.ui.fl.FlGlyphs
import io.github.samolego.canta.util.BeijingTime
import kotlinx.datetime.DayOfWeek
import kotlinx.datetime.LocalDate
import kotlinx.datetime.toLocalDateTime
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.math.roundToInt
import kotlin.time.Clock
import kotlin.time.ExperimentalTime
import org.jetbrains.compose.resources.DrawableResource
import org.jetbrains.compose.resources.painterResource

private val BrandFilters = listOf("收藏", "小米", "红米")
private val BottomDestinations = listOf("讨论", "动态", "机型", "订阅")
private val CatalogTabsForUpdates = listOf("新版本", "时间表", "新评论", "新公告")
private const val D1_SNAPSHOT_CACHE_KEY = "hyperos.catalog.summaries"
private val MainReleaseFilters = listOf("全部", "公开", "内测", "Beta", "撤包")
private val CatalogBlue = Color(0xFF3455D9)
private val CatalogGreen = Color(0xFF22BE78)
private val BrandLaunchOrder = listOf("小米 18", "小米 17", "小米 15", "小米 14", "小米 13", "小米 12", "REDMI K100", "REDMI K90", "REDMI K80", "REDMI Turbo 5", "REDMI Note 15")

@Composable private fun catalogBackground() = if (isSystemInDarkTheme()) Color(0xFF17191D) else Color(0xFFEEEEEE)
@Composable private fun catalogSurface() = if (isSystemInDarkTheme()) Color(0xFF24272D) else Color.White
@Composable private fun catalogText() = if (isSystemInDarkTheme()) Color(0xFFEEEEF0) else Color(0xFF191919)
@Composable private fun catalogMuted() = if (isSystemInDarkTheme()) Color(0xFFADB0B7) else Color(0xFF6F6F6F)

// The Hub catalogue has no retail-launch date; never substitute a ROM release date.
internal fun deviceLaunchDate(device: HyperOSDevice): String = device.launchDate.ifBlank { "未提供" }

/** The catalogue has its own visual hierarchy, shared by the four destinations and detail views. */
@OptIn(ExperimentalComposeUiApi::class)
@Suppress("DEPRECATION")
@Composable
fun HyperOSCatalogScreen(
    store: HyperOSCatalogStore,
    repository: PlanRepository,
    postStore: PostStore,
    reviewStore: HyperOSReviewStore,
    onOpenPost: (Long) -> Unit,
    onNavigateBack: () -> Unit,
    key: Any? = null,
    profile: DeviceProfile? = null,
) {
    var destination by remember { mutableIntStateOf(2) }
    var tab by remember { mutableIntStateOf(0) }
    var brand by remember { mutableStateOf("小米") }
    var series by remember { mutableStateOf("数字") }
    var channel by remember { mutableStateOf("公开") }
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
    LaunchedEffect(store, key) {
        refresh(force = true)
        // 邮箱与关注机型存在服务端；下次打开页面时回填，本机缓存读不到也能恢复。
        val remote = store.subscription()
        if (remote != null && (remote.email.isNotBlank() || remote.deviceCodenames.isNotEmpty())) {
            subscription = remote
            ScreenCache.put(HYPEROS_SUBSCRIPTION_KEY, remote)
        }
    }

    // Choose the newest Mainland build (including Beta), not an arbitrary international variant.
    val latest = remember(releases) {
        releases.flatMap { release -> release.devices.flatMap { row ->
            listOf(row.codename to release, row.deviceName.ifBlank { row.codename } to release)
        } }
            .groupBy({ it.first }, { it.second })
            .mapValues { (_, rows) ->
                val mainland = rows.filter { isHyperOSMainlandRelease(it.region, it.updateVersion) }
                mainland.maxWithOrNull(hyperOSReleaseOrder())
            }
    }
    val visibleDevices = remember(devices, brand, series, subscription.deviceCodenames) {
        devices.filter { device ->
            val domestic = isHyperOSMainlandDevice(device)
            val brandMatches = if (brand == "收藏") device.codename in subscription.deviceCodenames else if(brand == "红米") ("redmi" in device.deviceName.lowercase() || "红米" in device.deviceName || "poco" in device.deviceName.lowercase()) else matchesBrand(device, brand)
            val isPoco = "poco" in device.deviceName.lowercase()
            val seriesMatches = series == "全部" || deviceSeries(device, brand) == series || (series == "POCO" && isPoco)
            domestic && brandMatches && seriesMatches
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
                val ok = store.saveSubscription(updated)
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
    // 机型详情 / 版本详情 / 时间表都在本页内部，系统返回先退这些子页，别直接弹回「我的」。
    BackHandler(enabled = selectedRelease != null || selectedDevice != null || selectedSchedule != null || destination != 2) { back() }

    val (dock, dockScroll) = rememberDockVisibility()
    Box(modifier = Modifier.fillMaxSize()) {
    Scaffold(
        modifier = Modifier.fillMaxSize().dockScroll(dockScroll),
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
        Column(Modifier.fillMaxSize().padding(padding)) {
            when {
                selectedRelease != null -> HyperOSReleaseDetail(selectedRelease!!)
                selectedDevice != null -> HyperOSDeviceDetail(
                    device = selectedDevice!!, repository = repository, store = store,
                    modelCount = devices.count { it.codename == selectedDevice!!.codename }.coerceAtLeast(1),
                    followed = selectedDevice!!.codename in subscription.deviceCodenames,
                    onFollowToggle = { toggleFollow(selectedDevice!!) }, onOpenRelease = { selectedRelease = it }, status = actionStatus,
                )
                selectedSchedule != null -> ReleaseList(releases.filter { scheduleKey(it) == selectedSchedule }, false, repository, devices, onOpenDetail = { selectedRelease = it })
                destination == 0 -> HyperOSReviewsPanel(reviewStore, devices, releases, profile)
                destination == 1 -> {
                    CatalogTabBar(CatalogTabsForUpdates, CatalogTabsForUpdates[tab], { tab = CatalogTabsForUpdates.indexOf(it) })
                    if (loadError && !loading) Text("部分数据加载失败，显示已缓存内容 · 点击右上角刷新", Modifier.padding(horizontal = 14.dp, vertical = 5.dp), fontSize = 11.sp, color = catalogMuted())
                    when(tab) {
                        0 -> {
                            FilterRow(MainReleaseFilters, channel) { channel = it }
                            ReleaseList(visibleReleases, loading && releases.isEmpty(), repository, devices, onOpenDetail = { selectedRelease = it })
                        }
                        1 -> ReleaseTimeline(releases, devices, loading && releases.isEmpty()) { selectedSchedule = it }
                        2 -> HyperOSCommunity(postStore, false, onOpenPost)
                        else -> AnnouncementList(announcements, repository, devices) { selectedRelease = it }
                    }
                }
                destination == 2 -> DeviceCatalog(
                    devices = visibleDevices,
                    latestReleaseByCodename = latest,
                    brandFilter = brand,
                    seriesFilter = series,
                    onBrandSelect = { value -> brand = value; series = when(value) { "小米" -> "数字"; "红米" -> "K系列"; else -> "全部" } },
                    onSeriesSelect = { series = it },
                    onOpenDetail = { selectedDevice = it },
                    repository = repository,
                    loading = loading && devices.isEmpty(),
                )
                destination == 3 -> HyperOSEmailBindingPanel(subscription, devices, store) { updated -> subscription = updated; ScreenCache.put(HYPEROS_SUBSCRIPTION_KEY, updated) }
                else -> HyperOSCommunity(postStore, true, onOpenPost)
            }
        }
    }
        CollapsingBottomBar(
            visible = dock.visible,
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
                        channel = "公开"
                    }
                    actionStatus = ""
                },
            )
        }
    }
}

@Composable
private fun CatalogTabBar(values: List<String>, selected: String, onSelect: (String) -> Unit) {
    Row(Modifier.padding(horizontal = 10.dp, vertical = 4.dp).heightIn(min = 38.dp).fillMaxWidth().clip(RoundedCornerShape(9.dp)).background(catalogSurface())) {
        values.forEach { value ->
            val active = value == selected
            Column(Modifier.weight(1f).clickable { onSelect(value) }, horizontalAlignment = Alignment.CenterHorizontally) {
                Text(value, modifier = Modifier.padding(vertical = 6.dp), fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = if(active) CatalogBlue else catalogText(), maxLines = 1)
                Box(Modifier.width(22.dp).height(3.dp).background(if(active) CatalogBlue else Color.Transparent))
            }
        }
    }
}

@Composable
private fun FilterChip(label: String, active: Boolean, onClick: () -> Unit) {
    val shape = RoundedCornerShape(8.dp)
    Box(
        Modifier.heightIn(min = 32.dp).clip(shape)
            .background(if (active) CatalogBlue.copy(alpha = if (isSystemInDarkTheme()) .22f else .10f) else catalogSurface())
            .border(1.dp, if (active) CatalogBlue.copy(alpha = .28f) else catalogMuted().copy(alpha = .14f), shape)
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 5.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            label,
            fontSize = 13.sp,
            fontWeight = if (active) FontWeight.Medium else FontWeight.Normal,
            color = if (active) CatalogBlue else catalogText(),
            maxLines = 1,
        )
    }
}

@Composable
private fun CatalogFilterCapsule(label: String, selected: Boolean, onClick: () -> Unit) {
    FilterChip(label, active = selected, onClick = onClick)
}

@Composable
private fun FilterRow(values: List<String>, selected: String, onSelect: (String) -> Unit) {
    Row(
        Modifier.padding(horizontal = 10.dp, vertical = 2.dp).fillMaxWidth().horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        values.forEach { value ->
            FilterChip(value, active = value == selected) { onSelect(value) }
        }
    }
}

@Composable
private fun DeviceCatalog(
    devices: List<HyperOSDevice>, latestReleaseByCodename: Map<String, HyperOSRelease?>,
    brandFilter: String, seriesFilter: String, onBrandSelect: (String) -> Unit, onSeriesSelect: (String) -> Unit,
    onOpenDetail: (HyperOSDevice) -> Unit, repository: PlanRepository, loading: Boolean,
) {
    Column(Modifier.fillMaxSize()) {
        CatalogTabBar(BrandFilters, brandFilter, onBrandSelect)
        val filters = when (brandFilter) {
            "小米" -> listOf("数字", "MIX", "Civi", "平板")
            "红米" -> listOf("K系列", "Turbo", "Note", "数字", "平板", "POCO")
            else -> listOf("全部", "数字", "K系列", "平板")
        }
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 3.dp),
            horizontalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            filters.forEach { value ->
                val active = seriesFilter == value
                Box(
                    Modifier.weight(1f).height(30.dp).clip(RoundedCornerShape(5.dp))
                        .background(if (active) CatalogBlue else catalogSurface())
                        .clickable { onSeriesSelect(value) },
                    contentAlignment = Alignment.Center,
                ) {
                    Text(value, fontSize = 12.sp, color = if (active) Color.White else catalogText(), maxLines = 1)
                }
            }
        }
        if (devices.isEmpty()) { EmptyCatalogState(loading); return@Column }
        if (loading) Text("正在同步机型…", Modifier.padding(horizontal = 14.dp, vertical = 4.dp), fontSize = 11.sp, color = catalogMuted())
        // Each category owns its scroll state, so switching categories cannot leave the first card clipped.
        key(brandFilter, seriesFilter) {
            LazyColumn(
                Modifier.weight(1f).fillMaxWidth(),
                contentPadding = PaddingValues(start = 10.dp, end = 10.dp, top = 5.dp, bottom = 100.dp),
                verticalArrangement = Arrangement.spacedBy(7.dp),
            ) {
                items(devices, key = { "${it.codename}:${it.deviceName}" }) { device ->
                    val latestRelease = latestReleaseByCodename[device.deviceName] ?: latestReleaseByCodename[device.codename]
                    DeviceRow(device, latestRelease, repository) { onOpenDetail(device) }
                }
            }
        }
    }
}

@OptIn(ExperimentalTime::class)
internal fun isRecentHyperOSRelease(release: HyperOSRelease?, today: LocalDate = Clock.System.now().toLocalDateTime(BeijingTime.zone).date): Boolean {
    val date = release?.releaseDate?.toHyperOSDate() ?: return false
    return today.toEpochDays() - date.toEpochDays() in 0L..7L
}

@Composable
private fun DeviceRow(device: HyperOSDevice, latestRelease: HyperOSRelease?, repository: PlanRepository, onOpenDetail: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).background(catalogSurface())
            .clickable(onClick = onOpenDetail).padding(horizontal = 12.dp, vertical = 7.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        DeviceArtwork(device, repository, 55.dp, 64.dp)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
            Text(
                buildAnnotatedString {
                    append(device.deviceName)
                    withStyle(SpanStyle(color = catalogMuted(), fontSize = 11.sp, fontWeight = FontWeight.Normal)) {
                        append(" (${device.codename})")
                    }
                },
                fontSize = 16.sp, lineHeight = 18.sp, fontWeight = FontWeight.SemiBold, color = catalogText(),
                maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            Text("发布日期：${deviceLaunchDate(device)}", fontSize = 11.sp, lineHeight = 13.sp, color = catalogMuted())
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    "最新版本：${latestRelease?.updateVersion?.takeIf(String::isNotBlank) ?: "暂无推送"}",
                    Modifier.weight(1f, fill = false), fontSize = 11.sp, lineHeight = 13.sp, color = catalogMuted(),
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
                if (isRecentHyperOSRelease(latestRelease)) Text("new", fontSize = 10.sp, lineHeight = 12.sp, color = Color(0xFFE34E54))
            }
            val supported = device.supports.filter { it.startsWith("OS") || it.startsWith("HyperOS", ignoreCase = true) }
                .sortedBy { it.removePrefix("HyperOS").removePrefix("OS").toDoubleOrNull() ?: 0.0 }
            Text(
                buildAnnotatedString {
                    append("升级计划：")
                    if (supported.isEmpty()) append("未提供")
                    supported.forEach { version ->
                        withStyle(SpanStyle(color = CatalogGreen)) { append("✓") }
                        append("$version ")
                    }
                },
                fontSize = 11.sp, lineHeight = 13.sp, color = catalogMuted(), maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

internal fun firmwareCategory(release: HyperOSRelease): String = when {
    isDemoRelease(release) -> "其他版本"
    release.releaseType.equals("beta", true) ||
        release.branchName.contains("Beta", true) || release.branchName.contains("测试") ||
        release.updateVersion.contains("BETA", true) -> "Beta"
    release.releaseType.equals("dev", true) || release.branchName.contains("开发") ||
        release.branchName.contains("Dev", true) || release.updateVersion.endsWith("DEV", true) -> "其他版本"
    release.releaseType.equals("stable", true) || release.branchName.contains("正式版") -> "正式版"
    else -> "其他版本"
}

internal data class FirmwarePackages(val recovery: Boolean, val fastboot: Boolean)

internal fun firmwarePackages(release: HyperOSRelease): FirmwarePackages = FirmwarePackages(
    recovery = release.devices.any { hyperOSDownloadUrl(release.updateVersion, it.recovery) != null },
    fastboot = release.devices.any { hyperOSDownloadUrl(release.updateVersion, it.fastboot) != null },
)

internal fun firmwareDateLabel(date: String): String = releaseDateKey(date).takeIf(String::isNotBlank)?.takeLast(5) ?: "未知"

@Composable
private fun HyperOSDeviceDetail(
    device: HyperOSDevice, repository: PlanRepository, store: HyperOSCatalogStore, modelCount: Int,
    followed: Boolean, onFollowToggle: () -> Unit, onOpenRelease: (HyperOSRelease) -> Unit, status: String,
) {
    var firmware by remember(device.codename, device.deviceName) { mutableStateOf<List<HyperOSRelease>?>(null) }
    var loading by remember(device.codename, device.deviceName) { mutableStateOf(true) }
    var channel by remember(device.codename, device.deviceName) { mutableStateOf("正式版") }
    var showSystem by remember(device.codename) { mutableStateOf(false) }
    LaunchedEffect(device.codename, device.deviceName, device.sourceUrl) {
        try { firmware = store.firmware(device) } finally { loading = false }
    }
    val categories = listOf("正式版", "Beta", "其他版本")
    val grouped = remember(firmware) {
        firmware.orEmpty().distinctBy { it.id }.groupBy(::firmwareCategory)
            .mapValues { (_, rows) -> rows.sortedWith(hyperOSReleaseOrder().reversed()) }
    }
    val shown = grouped[channel].orEmpty()
    val uri = LocalUriHandler.current
    if (showSystem) {
        AlertDialog(
            onDismissRequest = { showSystem = false },
            title = { Text("系统支持") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("升级计划：${device.supports.joinToString(" / ").ifBlank { "未提供" }}")
                    Text("Android：${device.android.joinToString(" / ").ifBlank { "未提供" }}")
                    Text("以下各固件的 Android 版本以条目自身数据为准。")
                }
            },
            confirmButton = { TextButton(onClick = { showSystem = false }) { Text("确定") } },
        )
    }
    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 10.dp, end = 10.dp, top = 6.dp, bottom = 100.dp),
    ) {
        item(key = "device") {
            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp))) {
                Row(
                    Modifier.fillMaxWidth().background(Color(0xFF25262B)).padding(horizontal = 12.dp, vertical = 9.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text("机型代号：${device.codename}", fontSize = 12.sp, lineHeight = 14.sp, color = Color.White)
                    Text("机型数量：$modelCount", fontSize = 12.sp, lineHeight = 14.sp, color = Color.White)
                }
                Row(
                    Modifier.fillMaxWidth().background(CatalogBlue).padding(horizontal = 14.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically,
                ) {
                    DeviceArtwork(device, repository, 72.dp, 84.dp)
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Text(device.deviceName, fontSize = 19.sp, lineHeight = 22.sp, fontWeight = FontWeight.SemiBold, color = Color.White)
                        Text("发布日期：${deviceLaunchDate(device)}", fontSize = 12.sp, lineHeight = 14.sp, color = Color.White.copy(alpha = .85f))
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Row(Modifier.clickable { uri.openUri(device.sourceUrl) }.padding(vertical = 3.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                                Icon(Icons.Default.Info, null, Modifier.size(13.dp), tint = Color.White)
                                Text("源资料", fontSize = 12.sp, lineHeight = 14.sp, color = Color.White)
                            }
                            Row(Modifier.clickable { showSystem = true }.padding(vertical = 3.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                                Icon(Icons.Default.Settings, null, Modifier.size(13.dp), tint = Color.White)
                                Text("系统", fontSize = 12.sp, lineHeight = 14.sp, color = Color.White)
                            }
                            Row(Modifier.clickable(onClick = onFollowToggle).padding(vertical = 3.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                                Icon(if (followed) Icons.Rounded.Star else Icons.Rounded.StarBorder, null, Modifier.size(13.dp), tint = Color.White)
                                Text(if (followed) "已关注" else "关注", fontSize = 12.sp, lineHeight = 14.sp, color = Color.White)
                            }
                        }
                        if (status.isNotBlank()) Text(status, fontSize = 11.sp, color = Color.White)
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
        }
        item(key = "channels") {
            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).background(catalogSurface())) {
                categories.forEachIndexed { index, label ->
                    Row(
                        Modifier.fillMaxWidth().clickable { channel = label }.padding(horizontal = 12.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically,
                    ) {
                        val active = channel == label
                        Box(
                            Modifier.size(16.dp).clip(RoundedCornerShape(50))
                                .border(1.dp, if (active) CatalogBlue else catalogMuted().copy(alpha = .35f), RoundedCornerShape(50)),
                            contentAlignment = Alignment.Center,
                        ) {
                            if (active) Box(Modifier.size(8.dp).clip(RoundedCornerShape(50)).background(CatalogBlue))
                        }
                        Text(label, Modifier.weight(1f), fontSize = 13.sp, color = catalogText())
                        Text(if (loading) "…" else grouped[label].orEmpty().size.toString(), fontSize = 12.sp, color = catalogMuted())
                    }
                    if (index != categories.lastIndex) HorizontalDivider(color = catalogMuted().copy(alpha = .1f), modifier = Modifier.padding(horizontal = 12.dp))
                }
            }
            Spacer(Modifier.height(8.dp))
        }
        if (loading) item(key = "loading") {
            Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator(color = CatalogBlue) }
        } else if (shown.isEmpty()) item(key = "empty") {
            Text(if (firmware == null) "固件加载失败，请返回重试" else "该机型暂无此渠道的澎湃OS固件", Modifier.padding(16.dp), color = catalogMuted())
        }
        items(shown, key = { "${channel}:${it.id}" }) { release ->
            val index = shown.indexOf(release)
            Column(
                Modifier.fillMaxWidth().clip(
                    RoundedCornerShape(
                        topStart = if (index == 0) 8.dp else 0.dp, topEnd = if (index == 0) 8.dp else 0.dp,
                        bottomStart = if (index == shown.lastIndex) 8.dp else 0.dp, bottomEnd = if (index == shown.lastIndex) 8.dp else 0.dp,
                    ),
                ).background(catalogSurface()),
            ) {
                FirmwareRow(release, onOpenRelease)
                if (index != shown.lastIndex) HorizontalDivider(
                    color = catalogMuted().copy(alpha = .12f), modifier = Modifier.padding(horizontal = 12.dp),
                )
            }
        }
        if (!loading && shown.isNotEmpty()) item(key = "package-note") {
            Text("✓ 源站提供包信息  ·  ✗ 源站未提供（不代表撤包）", Modifier.padding(horizontal = 4.dp, vertical = 8.dp), fontSize = 10.sp, color = catalogMuted())
        }
    }
}

@Composable
private fun FirmwareRow(release: HyperOSRelease, onOpen: (HyperOSRelease) -> Unit) {
    val packages = firmwarePackages(release)
    val android = release.devices.map { it.android }.filter(String::isNotBlank).distinct().joinToString("/")
    Row(
        Modifier.fillMaxWidth().clickable { onOpen(release) }.padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                val status = releaseStatusLabel(release)
                val statusColor = when (status) {
                    "公开" -> CatalogGreen
                    "Beta" -> Color(0xFFE27878)
                    else -> catalogMuted()
                }
                Text(status, Modifier.clip(RoundedCornerShape(3.dp)).background(statusColor.copy(alpha = .13f)).padding(horizontal = 5.dp, vertical = 2.dp), fontSize = 10.sp, lineHeight = 12.sp, color = statusColor)
                Text(release.updateVersion, fontSize = 14.sp, lineHeight = 16.sp, fontWeight = FontWeight.Medium, color = catalogText(), maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                    Icon(Icons.Default.DateRange, null, Modifier.size(12.dp), tint = catalogMuted())
                    Text(firmwareDateLabel(release.releaseDate), fontSize = 10.sp, lineHeight = 12.sp, color = catalogMuted())
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                    Icon(Icons.Default.Android, "Android", Modifier.size(12.dp), tint = catalogMuted())
                    Text(android.ifBlank { "未知" }, fontSize = 10.sp, lineHeight = 12.sp, color = catalogMuted(), maxLines = 1)
                }
                FirmwarePackageLabel("卡刷包", packages.recovery)
                FirmwarePackageLabel("线刷包", packages.fastboot)
            }
        }
        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, "查看固件与下载链接", Modifier.size(17.dp), tint = catalogMuted())
    }
}

@Composable
private fun FirmwarePackageLabel(label: String, available: Boolean) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(2.dp)) {
        Icon(
            if (available) Icons.Default.Check else Icons.Default.Close,
            if (available) "源站提供$label" else "源站未提供$label",
            Modifier.size(12.dp), tint = if (available) CatalogGreen else catalogMuted(),
        )
        Text(label, fontSize = 10.sp, lineHeight = 12.sp, color = catalogMuted())
    }
}

@Composable
private fun HyperOSReleaseDetail(release: HyperOSRelease) {
    val uri = LocalUriHandler.current
    val clipboard = LocalClipboardManager.current
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 10.dp, end = 10.dp, top = 10.dp, bottom = 100.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item {
            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(catalogSurface()).padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(release.updateVersion, fontSize = 23.sp, fontWeight = FontWeight.SemiBold, color = catalogText())
                Text(release.title, fontSize = 15.sp, color = catalogMuted())
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ReleaseBadge(releaseStatusLabel(release))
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

internal data class DatedReleaseGroup(val key: String, val releases: List<HyperOSRelease>)

/** Same-day builds are shown as a single continuous list below a date header. */
internal fun groupHyperOSReleasesByDate(releases: List<HyperOSRelease>): List<DatedReleaseGroup> =
    releases.groupBy { releaseDateKey(it.releaseDate) }
        .entries
        .sortedByDescending { it.key }
        .map { (key, rows) ->
            DatedReleaseGroup(
                key = key,
                releases = rows.sortedWith(compareBy<HyperOSRelease> { releaseChannelRank(it) }.thenBy { it.updateVersion }),
            )
        }

internal fun releaseDateKey(raw: String): String =
    runCatching { LocalDate.parse(raw.trim()).toString() }.getOrNull() ?: ""

private fun releaseChannelRank(release: HyperOSRelease): Int {
    val channel = release.branchName
    return when {
        channel.contains("正式版") -> 0
        channel.contains("Beta", ignoreCase = true) || channel.contains("测试") -> 1
        channel.contains("开发") || channel.contains("Dev", ignoreCase = true) || release.updateVersion.endsWith("DEV", true) -> 2
        else -> 3
    }
}

private fun isDemoRelease(release: HyperOSRelease): Boolean =
    release.branchName.contains("演示") || release.branchName.contains("Demo", ignoreCase = true)

@OptIn(ExperimentalTime::class)
private fun releaseDateLabel(date: String): String {
    val parsed = runCatching { LocalDate.parse(date) }.getOrNull() ?: return "日期未知"
    val current = Clock.System.now().toLocalDateTime(BeijingTime.zone).date
    val weekday = when (parsed.dayOfWeek) {
        DayOfWeek.MONDAY -> "周一"
        DayOfWeek.TUESDAY -> "周二"
        DayOfWeek.WEDNESDAY -> "周三"
        DayOfWeek.THURSDAY -> "周四"
        DayOfWeek.FRIDAY -> "周五"
        DayOfWeek.SATURDAY -> "周六"
        DayOfWeek.SUNDAY -> "周日"
    }
    return when {
        parsed == current -> "今天 $weekday"
        current.toEpochDays() - parsed.toEpochDays() == 1L -> "昨天 $weekday"
        else -> "${parsed.monthNumber}月${parsed.dayOfMonth}日 $weekday"
    }
}

@Composable
private fun ReleaseList(releases: List<HyperOSRelease>, loading: Boolean, repository: PlanRepository, devices: List<HyperOSDevice>, onOpenDetail: (HyperOSRelease) -> Unit) {
    if (releases.isEmpty()) { EmptyCatalogState(loading); return }
    val groups = remember(releases) { groupHyperOSReleasesByDate(releases) }
    val newestReleaseId = remember(releases) { releases.maxByOrNull { it.releaseDate + it.updateVersion }?.id.orEmpty() }
    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 10.dp, end = 10.dp, top = 4.dp, bottom = 100.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        groups.forEach { group ->
            item(key = "date:${group.key}") {
                Text(
                    if (group.key.isBlank()) "日期未知" else releaseDateLabel(group.key),
                    Modifier.fillMaxWidth().padding(start = 4.dp, end = 4.dp, top = 7.dp, bottom = 2.dp),
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = catalogText(),
                )
            }
            item(key = "group:${group.key}") {
                Column(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(13.dp)).background(catalogSurface())
                        .border(1.dp, catalogMuted().copy(alpha = .10f), RoundedCornerShape(13.dp)),
                ) {
                    group.releases.forEachIndexed { index, release ->
                        ReleaseRow(
                            release = release,
                            repository = repository,
                            isNew = release.id == newestReleaseId,
                            divider = index != group.releases.lastIndex,
                            onOpenDetail = onOpenDetail,
                        )
                    }
                }
            }
        }
    }
}

internal fun releaseStatusLabel(release: HyperOSRelease): String = when {
    release.releaseType.equals("withdrawn", true) || release.branchName.contains("撤包") -> "撤包"
    release.releaseType.equals("beta", true) || release.branchName.contains("Beta", true) ||
        release.branchName.contains("测试") || release.updateVersion.contains("BETA", true) -> "Beta"
    release.releaseType.equals("dev", true) || release.branchName.contains("开发") ||
        release.branchName.contains("Dev", true) || release.updateVersion.endsWith("DEV", true) -> "内测"
    release.branchName.contains("正式版") || release.releaseType.equals("stable", true) -> "公开"
    else -> "版本"
}

@OptIn(ExperimentalTime::class)
@Composable
private fun ReleaseRow(
    release: HyperOSRelease,
    repository: PlanRepository,
    isNew: Boolean,
    divider: Boolean,
    onOpenDetail: (HyperOSRelease) -> Unit,
) {
    val status = releaseStatusLabel(release)
    val statusColor = when (status) {
        "公开" -> CatalogGreen
        "Beta" -> Color(0xFFE27878)
        "内测" -> Color(0xFFE7A444)
        else -> catalogMuted()
    }
    val devices = release.devices.distinctBy { it.codename }
    val deviceText = devices.joinToString("、") { it.deviceName.ifBlank { it.codename } }
    val codenameText = devices.map { it.codename }.distinct().joinToString("、")
    val daysSinceRelease = release.releaseDate.toHyperOSDate()?.let { date ->
        val now = Clock.System.now().toLocalDateTime(BeijingTime.zone).date
        (now.toEpochDays() - date.toEpochDays()).toInt().coerceAtLeast(0)
    }
    val dayText = when {
        daysSinceRelease == null -> release.branchName.ifBlank { releaseTypeLabel(release.releaseType) }
        status == "内测" -> "今天是内测的第 ${daysSinceRelease + 1} 天"
        status == "公开" -> "公开发布 · 第 ${daysSinceRelease + 1} 天"
        else -> release.branchName.ifBlank { releaseTypeLabel(release.releaseType) }
    }
    Row(
        Modifier.fillMaxWidth().clickable { onOpenDetail(release) }.padding(horizontal = 13.dp, vertical = 11.dp),
        verticalAlignment = Alignment.Top,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        // Firmware rows use a compact device preview on the left, matching the original four-line card.
        val previewDevice = devices.firstOrNull()?.let { device ->
            HyperOSDevice(device.codename, device.deviceName, "", "", supports = listOf("OS"), regions = listOf("cn"))
        }
        if (previewDevice != null) {
            DeviceArtwork(previewDevice, repository, 42.dp, 52.dp)
        } else {
            Icon(Icons.Default.PhoneAndroid, null, tint = catalogMuted(), modifier = Modifier.size(42.dp).padding(top = 4.dp))
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    status,
                    Modifier.clip(RoundedCornerShape(5.dp)).background(statusColor.copy(alpha = .13f)).padding(horizontal = 7.dp, vertical = 3.dp),
                    color = statusColor,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(release.updateVersion, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = catalogText(), maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (isNew) Text("new", fontSize = 10.sp, fontWeight = FontWeight.Bold, color = Color(0xFFE76B72), fontStyle = androidx.compose.ui.text.font.FontStyle.Italic)
            }
            Text(
                buildString {
                    append(deviceText.ifBlank { release.title })
                    if (codenameText.isNotBlank()) append("  ($codenameText)")
                },
                fontSize = 12.sp,
                color = catalogMuted(),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Icon(Icons.Default.NotificationsNone, null, tint = catalogMuted(), modifier = Modifier.size(15.dp))
                Text(dayText, fontSize = 11.sp, color = catalogMuted(), maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("♧", fontSize = 12.sp, color = catalogMuted())
                Text(
                    if (release.releaseDate.isBlank()) "来源日期未知" else "来源日期 ${release.releaseDate}",
                    fontSize = 10.sp,
                    color = catalogMuted(),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = catalogMuted().copy(alpha = .55f), modifier = Modifier.size(18.dp).padding(top = 16.dp))
    }
    if (divider) HorizontalDivider(color = catalogMuted().copy(alpha = .10f), thickness = 1.dp)
}

private fun String.toHyperOSDate(): LocalDate? = runCatching { LocalDate.parse(trim()) }.getOrNull()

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
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 10.dp, end = 10.dp, top = 10.dp, bottom = 100.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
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
private fun AnnouncementList(announcements: List<HyperOSRelease>, repository: PlanRepository, devices: List<HyperOSDevice>, onOpen: (HyperOSRelease) -> Unit) {
    var filter by remember { mutableStateOf("发版公告") }
    val uri = LocalUriHandler.current
    FilterRow(listOf("发版公告", "小米公告", "玩转澎湃", "公众号文章"), filter) { filter = it }
    if(filter == "发版公告") {
        Column(Modifier.fillMaxSize()) {
            Text("MiROMS Hub · 开发版历史公告", Modifier.padding(horizontal = 14.dp, vertical = 10.dp), fontSize = 11.sp, color = catalogMuted())
            ReleaseList(announcements, false, repository, devices, onOpen)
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
    val withdrawn = channel.contains("撤包") || release.releaseType.equals("withdrawn", ignoreCase = true)
    val demo = isDemoRelease(release)
    return when(filter) {
        "稳定版", "正式版", "公开" -> stable && !beta && !dev
        "测试版", "Beta版", "Beta" -> beta
        "开发版", "内测" -> dev
        "撤包" -> withdrawn
        "全部" -> !demo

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
        else -> Box(photoModifier, contentAlignment = Alignment.Center) {
            Icon(
                Icons.Default.PhoneAndroid,
                "$deviceName（暂无机型图片）",
                Modifier.fillMaxSize(.65f),
                tint = catalogMuted().copy(alpha = .6f),
            )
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
        "k90 至尊" in name || "k90 ultra" in name -> Res.drawable.hyperos_device_k90ultra
        else -> null
    }
}


@Composable
private fun HyperOSEmailBindingPanel(
    subscription: HyperOSEmailSubscription,
    devices: List<HyperOSDevice>,
    store: HyperOSCatalogStore,
    onSubscriptionChange: (HyperOSEmailSubscription) -> Unit,
) {
    var selectedTab by remember { mutableStateOf("公告订阅") }
    var series by remember(selectedTab) { mutableStateOf(if (selectedTab == "订阅红米") "K系列" else "数字") }
    var email by remember(subscription.email) { mutableStateOf(subscription.email) }
    var status by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    fun update(next: HyperOSEmailSubscription, success: String) {
        onSubscriptionChange(next)
        if (!validSubscriptionEmail(next.email)) {
            status = "已暂存本机，保存邮箱后会同步账号。"
            return
        }
        status = "正在保存…"
        busy = true
        scope.launch {
            val ok = store.saveSubscription(next)
            busy = false
            status = if (ok) success else "保存失败，当前选择仍保留在本机。"
        }
    }

    Column(Modifier.fillMaxSize()) {
        CatalogTabBar(
            listOf("公告订阅", "订阅小米", "订阅红米"),
            selectedTab,
        ) { selectedTab = it; status = "" }
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState())
                .padding(start = 16.dp, end = 16.dp, top = 10.dp, bottom = 100.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            when (selectedTab) {
                "订阅小米", "订阅红米" -> {
                    val redmi = selectedTab == "订阅红米"
                    val seriesOptions = if (redmi) listOf("K系列", "Turbo", "Note", "数字", "平板") else listOf("数字", "MIX", "Civi", "平板")
                    val visible = subscriptionDevices(devices, redmi, series)
                    FilterRow(seriesOptions, series) { series = it }
                    SubscriptionCard {
                        Column {
                            visible.forEachIndexed { index, device ->
                                SubscriptionToggleRow(
                                    label = device.deviceName,
                                    checked = device.codename in subscription.deviceCodenames,
                                    enabled = email.isNotBlank() && !busy,
                                    onCheckedChange = { checked ->
                                        val codenames = if (checked) subscription.deviceCodenames + device.codename
                                            else subscription.deviceCodenames - device.codename
                                        update(
                                            subscription.copy(deviceCodenames = codenames, enabled = true),
                                            if (checked) "已订阅 ${device.deviceName}" else "已取消 ${device.deviceName}",
                                        )
                                    },
                                    divider = index < visible.lastIndex,
                                )
                            }
                        }
                    }
                    Text(
                        if (email.isBlank()) "先在下方保存邮箱，才可以接收机型更新通知。"
                        else "选中机型有新的国内正式版或 Beta 版本时，更新检查才会向该邮箱发送邮件。",
                        fontSize = 12.sp,
                        lineHeight = 18.sp,
                        color = catalogMuted(),
                    )
                }
                else -> {
                    SubscriptionCard {
                        Column {
                            SubscriptionToggleRow(
                                label = "小米公告 · 每周进展",
                                checked = subscription.weeklyProgress,
                                enabled = !busy,
                                onCheckedChange = { checked -> update(subscription.copy(weeklyProgress = checked), "小米公告订阅已更新") },
                                divider = true,
                            )
                            SubscriptionToggleRow(
                                label = "澎湃 OS 发版公告",
                                checked = subscription.romAnnouncements,
                                enabled = !busy,
                                onCheckedChange = { checked -> update(subscription.copy(romAnnouncements = checked), "发版公告订阅已更新") },
                                divider = true,
                            )
                            SubscriptionToggleRow(
                                label = "玩转澎湃 OS",
                                checked = subscription.hyperosGuides,
                                enabled = !busy,
                                onCheckedChange = { checked -> update(subscription.copy(hyperosGuides = checked), "玩转澎湃订阅已更新") },
                                divider = false,
                            )
                        }
                    }
                    Text(
                        "公告订阅开关已保存到账号偏好。只有原服务提供对应公告推送时才会发送；“增加次数”入口未加入。",
                        fontSize = 12.sp,
                        lineHeight = 18.sp,
                        color = catalogMuted(),
                    )
                }
            }

            SubscriptionCard {
                Column(verticalArrangement = Arrangement.spacedBy(11.dp)) {
                    Text("邮箱提醒", fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = catalogText())
                    OutlinedTextField(
                        value = email,
                        onValueChange = { email = it.trim(); status = "" },
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text("邮箱地址") },
                        placeholder = { Text("name@example.com") },
                        singleLine = true,
                        shape = RoundedCornerShape(11.dp),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = CatalogBlue,
                            unfocusedBorderColor = catalogMuted().copy(alpha = .25f),
                        ),
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = {
                                val trimmed = email.trim()
                                if (!validSubscriptionEmail(trimmed)) {
                                    status = "邮箱格式不正确"
                                } else {
                                    email = trimmed
                                    update(subscription.copy(email = trimmed, enabled = true), "邮箱和订阅偏好已保存")
                                }
                            },
                            modifier = Modifier.weight(1f).height(42.dp),
                            shape = RoundedCornerShape(10.dp),
                            enabled = !busy,
                            colors = ButtonDefaults.buttonColors(containerColor = CatalogBlue, contentColor = Color.White),
                        ) { Text("保存", fontSize = 13.sp) }
                        OutlinedButton(
                            onClick = {
                                val trimmed = email.trim()
                                if (!validSubscriptionEmail(trimmed)) {
                                    status = "邮箱格式不正确"
                                } else {
                                    busy = true
                                    status = "正在发送测试邮件…"
                                    scope.launch {
                                        val ok = store.sendTestEmail(trimmed)
                                        busy = false
                                        status = if (ok) "测试邮件已发送" else "发送失败，请检查邮箱或稍后重试。"
                                    }
                                }
                            },
                            modifier = Modifier.weight(1f).height(42.dp),
                            shape = RoundedCornerShape(10.dp),
                            enabled = !busy,
                            border = BorderStroke(1.dp, catalogMuted().copy(alpha = .25f)),
                        ) { Text("测试邮件", fontSize = 13.sp, color = CatalogBlue) }
                    }
                    if (status.isNotBlank()) Text(status, fontSize = 12.sp, color = catalogMuted())
                }
            }
            if (selectedTab != "公告订阅") {
                Text(
                    "已关注：${if (subscription.deviceCodenames.isEmpty()) "暂无" else subscription.deviceCodenames.joinToString("、")}",
                    fontSize = 12.sp,
                    color = catalogMuted(),
                )
            }
        }
    }
}

@Composable
private fun SubscriptionCard(content: @Composable () -> Unit) {
    val shape = RoundedCornerShape(13.dp)
    Column(
        Modifier.fillMaxWidth().clip(shape).background(catalogSurface())
            .border(1.dp, catalogMuted().copy(alpha = .10f), shape).padding(horizontal = 13.dp, vertical = 4.dp),
    ) { content() }
}

@Composable
private fun SubscriptionToggleRow(
    label: String,
    checked: Boolean,
    enabled: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    divider: Boolean,
) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 54.dp).clickable(enabled = enabled) { onCheckedChange(!checked) },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(label, Modifier.weight(1f), fontSize = 14.sp, color = catalogText(), maxLines = 2, overflow = TextOverflow.Ellipsis)
        Switch(checked = checked, onCheckedChange = onCheckedChange, enabled = enabled)
    }
    if (divider) HorizontalDivider(color = catalogMuted().copy(alpha = .08f), thickness = 1.dp)
}

private fun validSubscriptionEmail(value: String): Boolean =
    value.contains("@") && value.substringAfter("@").contains(".")

private fun subscriptionDevices(devices: List<HyperOSDevice>, redmi: Boolean, series: String): List<HyperOSDevice> =
    devices.filter { device ->
        isHyperOSMainlandDevice(device) &&
            (if (redmi) ("redmi" in device.deviceName.lowercase() || "红米" in device.deviceName || "poco" in device.deviceName.lowercase())
            else matchesBrand(device, "小米")) &&
            (series == "全部" || deviceSeries(device, if (redmi) "红米" else "小米") == series)
    }.sortedWith(hyperOSDeviceOrder())
private data class ReviewTarget(val key: String, val name: String, val subtitle: String = "")

/**
 * 澎湃更新「讨论」：按机型 / 系统版本看评价、写评价。
 * 数据来自 `/api/v1/hyperos-reviews`（D1），不展示社区帖子。
 */
@OptIn(ExperimentalComposeUiApi::class)
@Suppress("DEPRECATION")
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
    // 评价详情也是本页子页：系统返回先回评价列表。
    BackHandler(enabled = selectedKey != null) { selectedKey = null }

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
                contentPadding = PaddingValues(start = 10.dp, end = 10.dp, top = 6.dp, bottom = 100.dp),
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
    val shape = RoundedCornerShape(14.dp)
    Row(
        Modifier.fillMaxWidth().clip(shape).background(catalogSurface())
            .border(1.dp, catalogMuted().copy(alpha = .10f), shape)
            .clickable(onClick = onClick).padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(target.name, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = catalogText(), maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (target.subtitle.isNotBlank()) {
                Text(target.subtitle, fontSize = 11.sp, color = catalogMuted(), maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            if (summary == null || summary.count == 0) {
                Text("暂无评价 · 来写第一条", fontSize = 12.sp, color = catalogMuted())
            }
        }
        if (summary != null && summary.count > 0) {
            Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                    Icon(Icons.Rounded.Star, null, tint = CatalogBlue, modifier = Modifier.size(15.dp))
                    Text(formatReviewRating(summary.rating), fontSize = 18.sp, fontWeight = FontWeight.SemiBold, color = catalogText())
                }
                Text("${summary.count} 人评价", fontSize = 11.sp, color = catalogMuted())
            }
        }
        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = catalogMuted().copy(alpha = .55f), modifier = Modifier.size(18.dp))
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
        contentPadding = PaddingValues(start = 10.dp, end = 10.dp, top = 10.dp, bottom = 100.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                IconButton(onClick = onBack, modifier = Modifier.size(36.dp)) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, "返回评价列表", tint = catalogText(), modifier = Modifier.size(20.dp))
                }
                Column(Modifier.weight(1f)) {
                    Text(target.name, fontSize = 18.sp, fontWeight = FontWeight.SemiBold, color = catalogText(), maxLines = 2, overflow = TextOverflow.Ellipsis)
                    if (target.subtitle.isNotBlank()) {
                        Text(target.subtitle, fontSize = 11.sp, color = catalogMuted(), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
        item {
            val shape = RoundedCornerShape(16.dp)
            Row(
                Modifier.fillMaxWidth().clip(shape).background(catalogSurface())
                    .border(1.dp, catalogMuted().copy(alpha = .10f), shape).padding(16.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Text(
                    if (summary != null && summary.count > 0) formatReviewRating(summary.rating) else "—",
                    fontSize = 32.sp,
                    fontWeight = FontWeight.Bold,
                    color = CatalogBlue,
                )
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    StarRow(rating = summary?.rating ?: 0.0)
                    Text(
                        if (summary != null && summary.count > 0) "${summary.count} 人评价" else "暂无评价，来写第一条",
                        fontSize = 12.sp,
                        color = catalogMuted(),
                    )
                }
            }
        }
        item {
            val shape = RoundedCornerShape(16.dp)
            Column(
                Modifier.fillMaxWidth().clip(shape).background(catalogSurface())
                    .border(1.dp, catalogMuted().copy(alpha = .10f), shape).padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text("写评价", fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = catalogText())
                Row(verticalAlignment = Alignment.CenterVertically) {
                    (1..5).forEach { star ->
                        IconButton(onClick = { rating = star }, modifier = Modifier.size(40.dp)) {
                            Icon(
                                if (star <= rating) Icons.Rounded.Star else Icons.Rounded.StarBorder,
                                contentDescription = "$star 星",
                                tint = if (star <= rating) CatalogBlue else catalogMuted().copy(alpha = .55f),
                                modifier = Modifier.size(30.dp),
                            )
                        }
                    }
                    if (rating > 0) {
                        Text(ratingLabel(rating), fontSize = 12.sp, color = CatalogBlue, modifier = Modifier.padding(start = 6.dp))
                    }
                }
                OutlinedTextField(
                    value = body,
                    onValueChange = { if (it.length <= 500) body = it },
                    modifier = Modifier.fillMaxWidth(),
                    placeholder = { Text("说说这台手机 / 这个版本的实际体验…", fontSize = 13.sp) },
                    minLines = 3,
                    maxLines = 5,
                    shape = RoundedCornerShape(12.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = CatalogBlue,
                        unfocusedBorderColor = catalogMuted().copy(alpha = .25f),
                        focusedContainerColor = catalogBackground(),
                        unfocusedContainerColor = catalogBackground(),
                    ),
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
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = CatalogBlue, contentColor = Color.White),
                        contentPadding = PaddingValues(horizontal = 18.dp, vertical = 8.dp),
                    ) { Text("发布评价", fontSize = 13.sp) }
                }
            }
        }
        if (reviews.isEmpty()) {
            item { Text("还没有人评价，来写第一条吧。", Modifier.padding(12.dp), fontSize = 13.sp, color = catalogMuted()) }
        } else {
            item {
                Text(
                    "全部评价 · ${summary?.count ?: reviews.size}",
                    Modifier.padding(start = 4.dp, top = 4.dp),
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = catalogText(),
                )
            }
        }
        items(reviews, key = { it.id }) { review -> HyperOSReviewRow(review) }
    }
}

@Composable
private fun StarRow(rating: Double) {
    val filled = rating.roundToInt().coerceIn(0, 5)
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(1.dp)) {
        (1..5).forEach { index ->
            Icon(
                if (index <= filled) Icons.Rounded.Star else Icons.Rounded.StarBorder,
                contentDescription = null,
                tint = if (index <= filled) CatalogBlue else catalogMuted().copy(alpha = .45f),
                modifier = Modifier.size(16.dp),
            )
        }
    }
}

private fun ratingLabel(rating: Int): String = when (rating) {
    1 -> "很差"
    2 -> "较差"
    3 -> "一般"
    4 -> "不错"
    5 -> "很好"
    else -> ""
}

@Composable
private fun HyperOSReviewRow(review: HyperOSReview) {
    val shape = RoundedCornerShape(14.dp)
    Column(
        Modifier.fillMaxWidth().clip(shape).background(catalogSurface())
            .border(1.dp, catalogMuted().copy(alpha = .10f), shape).padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(9.dp)) {
            Box(
                Modifier.size(32.dp).clip(RoundedCornerShape(50)).background(CatalogBlue.copy(alpha = .12f)),
                contentAlignment = Alignment.Center,
            ) {
                Text(review.authorName.trim().take(1).ifBlank { "匿" }, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = CatalogBlue)
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                Text(review.authorName.ifBlank { "匿名用户" }, fontSize = 14.sp, fontWeight = FontWeight.Medium, color = catalogText())
                val meta = listOf(review.deviceModel, review.systemName).filter(String::isNotBlank).joinToString(" · ")
                if (meta.isNotBlank()) Text(meta, fontSize = 11.sp, color = catalogMuted(), maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            StarRow(rating = review.rating.toDouble())
        }
        if (review.body.isNotBlank()) {
            Text(review.body, fontSize = 14.sp, lineHeight = 21.sp, color = catalogText())
        }
        if (review.createdAt.isNotBlank()) {
            Text(relativeStampText(review.createdAt), fontSize = 11.sp, color = catalogMuted())
        }
    }
}

private fun formatReviewRating(value: Double): String {
    val tenths = (value * 10).roundToInt()
    return if (tenths % 10 == 0) "${tenths / 10}" else "${tenths / 10}.${tenths % 10}"
}