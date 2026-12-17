package io.github.samolego.canta.ui.screen

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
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
import androidx.compose.material3.ScrollableTabRow
import androidx.compose.material3.Tab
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
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import io.github.samolego.canta.data.community.HyperOSCatalogStore
import io.github.samolego.canta.data.community.HyperOSDevice
import io.github.samolego.canta.data.community.HyperOSRelease
import io.github.samolego.canta.generated.resources.Res
import io.github.samolego.canta.generated.resources.hyperos_catalog_empty
import io.github.samolego.canta.generated.resources.hyperos_catalog_loading
import io.github.samolego.canta.generated.resources.hyperos_catalog_pushed_devices
import io.github.samolego.canta.generated.resources.hyperos_catalog_stable
import io.github.samolego.canta.generated.resources.hyperos_catalog_beta
import io.github.samolego.canta.generated.resources.hyperos_catalog_dev
import io.github.samolego.canta.generated.resources.hyperos_catalog_recovery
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
            ScrollableTabRow(selectedTabIndex = tab, containerColor = MaterialTheme.colorScheme.surface) {
                CatalogTabs.forEachIndexed { index, title ->
                    Tab(selected = tab == index, onClick = { onTabSelect(index) }, text = { Text(title) })
                }
            }
            if (loading && !loaded) {
                Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                    CircularProgressIndicator()
                }
            } else when (tab) {
                0, 1 -> {
                    FilterRow(
                        values = listOf("全部", "稳定版", "测试版", "开发版"),
                        selected = releaseTypeLabel(releaseType),
                        onSelect = onReleaseTypeSelect,
                    )
                    ReleaseList(releases, loading)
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
                items(devices, key = { it.codename }) { device ->
                    Column(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surface).padding(horizontal = 18.dp, vertical = 16.dp)) {
                        Text(device.deviceName, style = MaterialTheme.typography.titleMedium)
                        Text("${device.brand} · ${device.codename}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        val supportInfo = device.supports.ifEmpty { device.regions }
                        Text("支持信息：${supportInfo.ifEmpty { listOf("以官方推送为准") }.joinToString("、")}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        device.android.takeIf(List<*>::isNotEmpty)?.let { versions ->
                            Text("Android：${versions.joinToString("、")}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f))
                }
            }
        }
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
    val declared = device.series.firstOrNull { it.isNotBlank() }?.trim()
    if (declared != null) return when {
        declared.contains("mix", ignoreCase = true) -> "MIX"
        declared.contains("civi", ignoreCase = true) -> "Civi"
        declared.contains("pad", ignoreCase = true) || declared.contains("平板") -> "平板"
        declared.contains("数字") || declared.matches(Regex("\\d+")) -> "数字"
        else -> "其他"
    }
    val value = device.deviceName.lowercase()
    return when {
        "mix" in value -> "MIX"
        "civi" in value -> "Civi"
        "pad" in value || "平板" in value -> "平板"
        Regex(".*(?:小米|xiaomi)\\s*\\d+.*").matches(value) -> "数字"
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
private fun ReleaseRow(release: HyperOSRelease) {
    Column(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surface).padding(horizontal = 18.dp, vertical = 14.dp)) {
        Text(release.title, style = MaterialTheme.typography.titleMedium)
        val typeLabel = when (release.releaseType) {
            "stable" -> Res.string.hyperos_catalog_stable
            "beta" -> Res.string.hyperos_catalog_beta
            else -> Res.string.hyperos_catalog_dev
        }
        Text("${stringResource(typeLabel)} · ${release.updateVersion}", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
        Text(stringResource(Res.string.hyperos_catalog_week, release.week, release.releaseDate), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        release.description.takeIf(String::isNotBlank)?.let { Text(it, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 5.dp)) }
        release.devices.takeIf(List<*>::isNotEmpty)?.let { rows ->
            Text(stringResource(Res.string.hyperos_catalog_pushed_devices, rows.joinToString("、") { it.deviceName }), style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 5.dp))
            rows.firstOrNull()?.recovery?.takeIf(String::isNotBlank)?.let { Text(stringResource(Res.string.hyperos_catalog_recovery, it), style = MaterialTheme.typography.bodySmall) }
        }
    }
    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f))
}

@Composable
private fun FilterRow(values: List<String>, selected: String, onSelect: (String) -> Unit) {
    Row(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surface).horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(18.dp)) {
        values.forEach { value ->
            Text(value, modifier = Modifier.clickable { onSelect(value) }.padding(vertical = 5.dp),
                color = if (value == selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.labelLarge)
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
