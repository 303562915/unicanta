package io.github.samolego.canta.ui.screen

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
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
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import io.github.samolego.canta.data.community.HyperOSCatalogStore
import io.github.samolego.canta.data.community.HyperOSDevice
import io.github.samolego.canta.data.community.HyperOSRelease
import io.github.samolego.canta.generated.resources.Res
import io.github.samolego.canta.generated.resources.hyperos_catalog_devices
import io.github.samolego.canta.generated.resources.hyperos_catalog_device_line
import io.github.samolego.canta.generated.resources.hyperos_catalog_empty
import io.github.samolego.canta.generated.resources.hyperos_catalog_loading
import io.github.samolego.canta.generated.resources.hyperos_catalog_pushed_devices
import io.github.samolego.canta.generated.resources.hyperos_catalog_stable
import io.github.samolego.canta.generated.resources.hyperos_catalog_beta
import io.github.samolego.canta.generated.resources.hyperos_catalog_dev
import io.github.samolego.canta.generated.resources.hyperos_catalog_recovery
import io.github.samolego.canta.generated.resources.hyperos_catalog_releases
import io.github.samolego.canta.generated.resources.hyperos_catalog_refresh
import io.github.samolego.canta.generated.resources.hyperos_catalog_title
import io.github.samolego.canta.generated.resources.hyperos_catalog_week
import io.github.samolego.canta.ui.component.ScreenTopBar
import org.jetbrains.compose.resources.stringResource
import kotlinx.coroutines.launch

@Composable
fun HyperOSCatalogScreen(
    store: HyperOSCatalogStore,
    onNavigateBack: () -> Unit,
    key: Any? = null,
) {
    var tab by remember { mutableIntStateOf(0) }
    var releases by remember { mutableStateOf<List<HyperOSRelease>>(emptyList()) }
    var devices by remember { mutableStateOf<List<HyperOSDevice>>(emptyList()) }
    var loaded by remember { mutableStateOf(false) }
    var loading by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    fun refresh() {
        scope.launch {
            loading = true
            val newReleases = store.releases()
            val newDevices = store.devices()
            if (newReleases != null) releases = newReleases
            if (newDevices != null) devices = newDevices
            loaded = true
            loading = false
        }
    }
    LaunchedEffect(store, key) { refresh() }

    Scaffold(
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
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            TabRow(selectedTabIndex = tab) {
                listOf(Res.string.hyperos_catalog_releases, Res.string.hyperos_catalog_devices).forEachIndexed { index, title ->
                    Tab(selected = tab == index, onClick = { tab = index }, text = { Text(stringResource(title)) })
                }
            }
            if (loading && !loaded) {
                Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                    CircularProgressIndicator()
                }
            } else if (tab == 0) {
                if (releases.isEmpty()) EmptyCatalogState(loading, { refresh() })
                else LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxSize().padding(12.dp)) {
                    items(releases, key = { it.id }) { release ->
                        Card(
                            modifier = Modifier.fillMaxWidth(),
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        ) {
                            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text(release.title, style = MaterialTheme.typography.titleMedium)
                                val typeLabel = when (release.releaseType) {
                                    "stable" -> Res.string.hyperos_catalog_stable
                                    "beta" -> Res.string.hyperos_catalog_beta
                                    else -> Res.string.hyperos_catalog_dev
                                }
                                Text("${stringResource(typeLabel)} · ${release.updateVersion}", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
                                Text(stringResource(Res.string.hyperos_catalog_week, release.week, release.releaseDate), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                release.description.takeIf(String::isNotBlank)?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
                                release.devices.takeIf(List<*>::isNotEmpty)?.let { rows ->
                                    Text(stringResource(Res.string.hyperos_catalog_pushed_devices, rows.joinToString("、") { it.deviceName }), style = MaterialTheme.typography.bodySmall)
                                    rows.firstOrNull()?.recovery?.takeIf(String::isNotBlank)?.let { Text(stringResource(Res.string.hyperos_catalog_recovery, it), style = MaterialTheme.typography.bodySmall) }
                                }
                            }
                        }
                    }
                }
            } else {
                if (devices.isEmpty()) EmptyCatalogState(loading, { refresh() })
                else LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxSize().padding(12.dp)) {
                    items(devices, key = { it.codename }) { device ->
                        Card(modifier = Modifier.fillMaxWidth()) {
                            Row(Modifier.padding(16.dp).fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Text(device.deviceName, style = MaterialTheme.typography.titleMedium)
                                    Text(stringResource(Res.string.hyperos_catalog_device_line, device.brand, device.codename), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                                Text("›", style = MaterialTheme.typography.headlineSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun EmptyCatalogState(loading: Boolean, onRefresh: () -> Unit) {
    Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        Text(stringResource(if (loading) Res.string.hyperos_catalog_loading else Res.string.hyperos_catalog_empty))
        if (!loading) IconButton(onClick = onRefresh) { Icon(Icons.Default.Refresh, contentDescription = stringResource(Res.string.hyperos_catalog_refresh)) }
    }
}
