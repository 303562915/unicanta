package io.github.samolego.canta.ui.screen

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import io.github.samolego.canta.data.community.HyperOSCatalogStore
import io.github.samolego.canta.data.community.HyperOSDevice
import io.github.samolego.canta.data.community.HyperOSRelease
import io.github.samolego.canta.generated.resources.Res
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
import org.jetbrains.compose.resources.stringResource

private val CatalogTabs = listOf("新版本", "时间表", "新评论", "新公告")
private val AnnouncementFilters = listOf("发版公告", "小米公告", "玩转澎湃", "公众号文章")
private val BrandFilters = listOf("小米", "红米", "POCO")
private val SeriesFilters = listOf("全部", "数字", "MIX", "Civi", "平板", "其他")
private val BottomDestinations = listOf("讨论", "动态", "机型", "订阅")

@Composable
fun HyperOSCatalogScreen(
    store: HyperOSCatalogStore,
    onNavigateBack: () -> Unit,
    key: Any? = null,
) {
    var tab by remember { mutableIntStateOf(0) }
    var releaseType by remember { mutableStateOf("全部") }
    var announcementFilter by remember { mutableIntStateOf(0) }
    var brandFilter by remember { mutableStateOf(BrandFilters.first()) }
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
    val visibleDevices = remember(devices, brandFilter, seriesFilter) {
        devices.filter { device ->
            val brand = normalizedBrand(device.brand, device.deviceName)
            brand == brandFilter && (seriesFilter == "全部" || deviceSeries(device) == seriesFilter)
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
                    val selected = (index == 1 && pageMode == "内容" && tab == 0) || (index == 2 && pageMode == "机型")
                    Text(
                        label,
                        modifier = Modifier.clickable {
                            when (index) {
                                0 -> pageMode = "讨论"
                                1 -> { pageMode = "内容"; tab = 0 }
                                2 -> pageMode = "机型"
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
            when (pageMode) {
                "机型" -> DeviceCatalog(
                    devices = visibleDevices,
                    latestReleaseByCodename = latestReleaseByCodename,
                    brandFilter = brandFilter,
                    seriesFilter = seriesFilter,
                    onBrandSelect = { brandFilter = it; seriesFilter = "全部" },
                    onSeriesSelect = { seriesFilter = it },
                    loading = loading && !loaded,
                )
                "讨论" -> EmptyCatalogMessage("暂无讨论内容")
                "订阅" -> EmptyCatalogMessage("暂无订阅内容")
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
                0 -> {
                    FilterRow(
                        values = listOf("全部", "稳定版", "测试版", "开发版"),
                        selected = releaseTypeLabel(releaseType),
                        onSelect = onReleaseTypeSelect,
                    )
                    ReleaseList(releases, loading)
                }
                1 -> {
                    FilterRow(
                        values = listOf("全部", "稳定版", "测试版", "开发版"),
                        selected = releaseTypeLabel(releaseType),
                        onSelect = onReleaseTypeSelect,
                    )
                    ReleaseTimeline(releases, loading)
                }
                2 -> EmptyCatalogMessage("暂无评论数据")
                else -> {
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
                    DeviceRow(device = device, latestRelease = latest)
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f))
                }
            }
        }
    }
}

@Composable
private fun DeviceRow(device: HyperOSDevice, latestRelease: HyperOSRelease?) {
    Row(
        Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surface).padding(horizontal = 22.dp, vertical = 14.dp),
        horizontalArrangement = Arrangement.spacedBy(18.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        DeviceArtwork(device = device)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(device.deviceName, style = MaterialTheme.typography.titleMedium)
            Text("${device.brand} · ${device.codename}", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text("支持信息：以官方推送为准", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            latestRelease?.let { release ->
                Text("最新版本：${release.updateVersion}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                Text("发布日期：${release.releaseDate.ifBlank { "—" }}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            device.supports.takeIf(List<*>::isNotEmpty)?.let { supports ->
                Text("升级计划：${supports.joinToString("、")}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            device.android.takeIf(List<*>::isNotEmpty)?.let { versions ->
                Text("Android：${versions.joinToString("、")}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun DeviceArtwork(device: HyperOSDevice) {
    val accent = when (normalizedBrand(device.brand, device.deviceName)) {
        "红米" -> Color(0xFFC84C66)
        "POCO" -> Color(0xFFE1B741)
        else -> Color(0xFF4F78C7)
    }
    val shape = RoundedCornerShape(13.dp)
    Column(
        Modifier.size(width = 94.dp, height = 132.dp)
            .background(MaterialTheme.colorScheme.surfaceVariant, shape)
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f), shape)
            .padding(8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(
                Modifier.width(32.dp).height(70.dp).background(accent.copy(alpha = 0.72f), RoundedCornerShape(7.dp)).padding(4.dp),
                verticalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                repeat(if (device.deviceName.contains("Pro", ignoreCase = true) || device.deviceName.contains("Max", ignoreCase = true)) 3 else 2) {
                    Spacer(Modifier.size(7.dp).background(Color(0xFF20232A), RoundedCornerShape(50)))
                }
            }
            Column(
                Modifier.width(36.dp).height(82.dp).background(accent, RoundedCornerShape(8.dp)).border(1.dp, Color.White.copy(alpha = 0.55f), RoundedCornerShape(8.dp)).padding(4.dp),
                verticalArrangement = Arrangement.SpaceEvenly,
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Spacer(Modifier.size(width = 24.dp, height = 33.dp).background(Color.White.copy(alpha = 0.16f), RoundedCornerShape(8.dp)))
                Spacer(Modifier.size(width = 24.dp, height = 33.dp).background(Color.Black.copy(alpha = 0.12f), RoundedCornerShape(8.dp)))
            }
        }
        Spacer(Modifier.height(6.dp))
        Text(normalizedBrand(device.brand, device.deviceName), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
    }
}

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
private fun ReleaseList(releases: List<HyperOSRelease>, loading: Boolean) {
    if (releases.isEmpty()) EmptyCatalogState(loading)
    else LazyColumn(modifier = Modifier.fillMaxSize(), state = rememberLazyListState()) {
        items(releases, key = { it.id }) { release -> ReleaseRow(release) }
    }
}

@Composable
private fun ReleaseTimeline(releases: List<HyperOSRelease>, loading: Boolean) {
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
            items(rows, key = { "timeline-${it.id}" }) { release -> ReleaseRow(release) }
        }
    }
}

@Composable
private fun ReleaseRow(release: HyperOSRelease) {
    Column(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surface).padding(horizontal = 26.dp, vertical = 18.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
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
