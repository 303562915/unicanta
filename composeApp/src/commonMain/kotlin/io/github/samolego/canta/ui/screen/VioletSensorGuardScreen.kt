package io.github.samolego.canta.ui.screen

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import io.github.samolego.canta.core.CantaHandler
import io.github.samolego.canta.core.CantaPlatform
import io.github.samolego.canta.core.TweakRun
import io.github.samolego.canta.data.app.AppInfo
import io.github.samolego.canta.data.violet.VioletTools
import io.github.samolego.canta.generated.resources.Res
import io.github.samolego.canta.generated.resources.violet_busy
import io.github.samolego.canta.generated.resources.violet_no_privilege
import io.github.samolego.canta.generated.resources.violet_sensor_empty
import io.github.samolego.canta.generated.resources.violet_sensor_loading
import io.github.samolego.canta.generated.resources.violet_sensor_note
import io.github.samolego.canta.generated.resources.violet_sensor_protected_count
import io.github.samolego.canta.generated.resources.violet_sensor_restore_all
import io.github.samolego.canta.generated.resources.violet_sensor_search
import io.github.samolego.canta.generated.resources.violet_sensor_title
import io.github.samolego.canta.ui.component.ScreenTopBar
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource

@Composable
fun VioletSensorGuardScreen(
    handler: CantaHandler,
    platform: CantaPlatform,
    onNavigateBack: () -> Unit,
) {
    var apps by remember { mutableStateOf<List<AppInfo>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var loadError by remember { mutableStateOf<String?>(null) }
    var protected by remember { mutableStateOf(emptySet<String>()) }
    var query by remember { mutableStateOf("") }
    val userId = remember { platform.currentUserId() }
    var busy by remember { mutableStateOf(false) }
    var busyPackage by remember { mutableStateOf<String?>(null) }
    var result by remember { mutableStateOf<TweakRun?>(null) }
    val scope = rememberCoroutineScope()
    val noPrivilegeText = stringResource(Res.string.violet_no_privilege)

    fun persist(next: Set<String>) {
        protected = next
        platform.writeToolPref(VioletTools.PREF_SENSOR_PACKAGES, next.joinToString("\n"))
    }

    LaunchedEffect(Unit) {
        val stored = platform.readToolPref(VioletTools.PREF_SENSOR_PACKAGES)
            .orEmpty()
            .lineSequence()
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .toSet()
        protected = stored
        if (stored.isNotEmpty()) {
            for (pkg in stored) {
                val script = VioletTools.sensorGuardScript(pkg, userId, enable = true) ?: continue
                val run = handler.runTweakCommand(script, 30_000L)
                if (!run.ok) result = run
            }
        }
        val loaded = runCatching { handler.loadApps() }.getOrNull()
        if (loaded == null || (loaded.isEmpty() && !handler.isAuthorized)) {
            loadError = noPrivilegeText
        } else {
            apps = loaded.filter { !it.isUninstalled }.sortedBy { it.name.lowercase() }
        }
        loading = false
    }

    fun toggle(pkg: String, enable: Boolean) {
        if (busy || !handler.supportsTweakCommands) return
        val script = VioletTools.sensorGuardScript(pkg, userId, enable) ?: return
        busy = true
        busyPackage = pkg
        scope.launch {
            try {
                val run = handler.runTweakCommand(script, 30_000L)
                result = run
                if (run.ok) {
                    persist(if (enable) protected + pkg else protected - pkg)
                }
            } finally {
                busyPackage = null
                busy = false
            }
        }
    }

    fun restoreAll() {
        if (busy || protected.isEmpty() || !handler.supportsTweakCommands) return
        busy = true
        val snapshot = protected.toList()
        scope.launch {
            try {
                val remaining = snapshot.toMutableSet()
                val log = StringBuilder()
                for (pkg in snapshot) {
                    busyPackage = pkg
                    val script = VioletTools.sensorGuardScript(pkg, userId, enable = false) ?: continue
                    val run = handler.runTweakCommand(script, 30_000L)
                    log.append(pkg).append(": ").append(if (run.ok) "OK" else run.output.ifBlank { "FAILED" }).append('\n')
                    if (run.ok) {
                        remaining.remove(pkg)
                        persist(remaining)
                    }
                }
                result = TweakRun(ok = remaining.isEmpty(), output = log.toString().trim())
            } finally {
                busyPackage = null
                busy = false
            }
        }
    }

    val filtered = remember(apps, query) {
        val q = query.trim()
        if (q.isEmpty()) apps else apps.filter {
            it.name.contains(q, ignoreCase = true) || it.packageName.contains(q, ignoreCase = true)
        }
    }

    Scaffold(
        topBar = {
            ScreenTopBar(
                onNavigateBack = onNavigateBack,
                title = stringResource(Res.string.violet_sensor_title),
            )
        },
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding).padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            item {
                VioletCard {
                    Text(
                        text = stringResource(Res.string.violet_sensor_protected_count, protected.size),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        text = stringResource(Res.string.violet_sensor_note),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (busy) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                            val busyText = stringResource(Res.string.violet_busy)
                            Text(
                                text = busyPackage?.let { "$busyText $it" } ?: busyText,
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                    }
                    violetFailureMessage(result?.failure)?.let {
                        Text(text = it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                    }
                    result?.let { VioletOutput(it.output) }
                    TextButton(
                        onClick = { restoreAll() },
                        enabled = !busy && protected.isNotEmpty() && handler.supportsTweakCommands,
                    ) {
                        Text(stringResource(Res.string.violet_sensor_restore_all))
                    }
                }
            }
            item {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    singleLine = true,
                    label = { Text(stringResource(Res.string.violet_sensor_search)) },
                    modifier = Modifier.fillMaxWidth().showVioletKeyboardOnFocus(),
                )
            }
            if (loading) {
                item {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                        Text(stringResource(Res.string.violet_sensor_loading), style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
            loadError?.let { message ->
                item {
                    Text(text = message, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                }
            }
            if (!loading && loadError == null && filtered.isEmpty()) {
                item {
                    Text(
                        text = stringResource(Res.string.violet_sensor_empty),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            items(filtered, key = { it.packageName }) { app ->
                Row(
                    modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(text = app.name, style = MaterialTheme.typography.bodyMedium, maxLines = 1)
                        Text(
                            text = app.packageName,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                        )
                    }
                    Switch(
                        checked = app.packageName in protected,
                        onCheckedChange = { enable -> toggle(app.packageName, enable) },
                        enabled = !busy && handler.supportsTweakCommands,
                    )
                }
            }
        }
    }
}
