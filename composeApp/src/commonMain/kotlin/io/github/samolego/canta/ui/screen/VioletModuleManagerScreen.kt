package io.github.samolego.canta.ui.screen

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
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
import io.github.samolego.canta.data.violet.ModuleEngine
import io.github.samolego.canta.data.violet.VioletTools
import io.github.samolego.canta.generated.resources.Res
import io.github.samolego.canta.generated.resources.violet_busy
import io.github.samolego.canta.generated.resources.violet_cancel
import io.github.samolego.canta.generated.resources.violet_confirm
import io.github.samolego.canta.generated.resources.violet_module_apatch
import io.github.samolego.canta.generated.resources.violet_module_clear
import io.github.samolego.canta.generated.resources.violet_module_confirm_reboot
import io.github.samolego.canta.generated.resources.violet_module_done
import io.github.samolego.canta.generated.resources.violet_module_engine
import io.github.samolego.canta.generated.resources.violet_module_install
import io.github.samolego.canta.generated.resources.violet_module_installing
import io.github.samolego.canta.generated.resources.violet_module_kernelsu
import io.github.samolego.canta.generated.resources.violet_module_magisk
import io.github.samolego.canta.generated.resources.violet_module_none
import io.github.samolego.canta.generated.resources.violet_module_note
import io.github.samolego.canta.generated.resources.violet_module_pick
import io.github.samolego.canta.generated.resources.violet_module_pick_failed
import io.github.samolego.canta.generated.resources.violet_module_picked
import io.github.samolego.canta.generated.resources.violet_module_reboot
import io.github.samolego.canta.generated.resources.violet_module_title
import io.github.samolego.canta.generated.resources.violet_root_required
import io.github.samolego.canta.ui.component.ScreenTopBar
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource

private data class PickedModule(val name: String, val path: String)

@Composable
fun VioletModuleManagerScreen(
    handler: CantaHandler,
    platform: CantaPlatform,
    onNavigateBack: () -> Unit,
) {
    var engine by remember { mutableStateOf(ModuleEngine.MAGISK) }
    var picked by remember { mutableStateOf<List<PickedModule>>(emptyList()) }
    var busy by remember { mutableStateOf(false) }
    var picking by remember { mutableStateOf(false) }
    var busyName by remember { mutableStateOf<String?>(null) }
    var result by remember { mutableStateOf<TweakRun?>(null) }
    var notice by remember { mutableStateOf<String?>(null) }
    var doneSuccess by remember { mutableStateOf<Int?>(null) }
    var doneFailed by remember { mutableStateOf<Int?>(null) }
    var askingReboot by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val canRoot = rememberVioletRootAccess(handler)

    val pickFailedText = stringResource(Res.string.violet_module_pick_failed)
    val noneText = stringResource(Res.string.violet_module_none)

    Scaffold(
        topBar = {
            ScreenTopBar(
                onNavigateBack = onNavigateBack,
                title = stringResource(Res.string.violet_module_title),
            )
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(16.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            VioletCard {
                Text(
                    text = stringResource(Res.string.violet_module_note),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            VioletCard {
                Text(
                    text = stringResource(Res.string.violet_module_engine),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                )
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    for (value in ModuleEngine.values()) {
                        val label = when (value) {
                            ModuleEngine.MAGISK -> stringResource(Res.string.violet_module_magisk)
                            ModuleEngine.KERNELSU -> stringResource(Res.string.violet_module_kernelsu)
                            ModuleEngine.APATCH -> stringResource(Res.string.violet_module_apatch)
                        }
                        if (value == engine) {
                            Button(onClick = { engine = value }, enabled = !busy, modifier = Modifier.weight(1f)) {
                                Text(label, maxLines = 1)
                            }
                        } else {
                            TextButton(onClick = { engine = value }, enabled = !busy, modifier = Modifier.weight(1f)) {
                                Text(label, maxLines = 1)
                            }
                        }
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Button(
                        onClick = {
                            if (!busy && !picking) {
                                picking = true
                                notice = null
                                scope.launch {
                                    try {
                                        val path = platform.pickFileToCache(
                                            listOf("application/zip", "application/octet-stream", "*/*"),
                                        )
                                        if (path == null) {
                                            notice = pickFailedText
                                        } else {
                                            picked = picked + PickedModule(path.substringAfterLast('/'), path)
                                        }
                                    } finally {
                                        picking = false
                                    }
                                }
                            }
                        },
                        enabled = !busy && !picking,
                        modifier = Modifier.weight(1f),
                    ) {
                        Text(stringResource(Res.string.violet_module_pick), maxLines = 1)
                    }
                    TextButton(
                        onClick = {
                            picked.forEach { platform.deleteToolCacheFile(it.path) }
                            picked = emptyList()
                            doneSuccess = null
                            doneFailed = null
                            result = null
                        },
                        enabled = !busy && picked.isNotEmpty(),
                    ) {
                        Text(stringResource(Res.string.violet_module_clear))
                    }
                }
                Text(
                    text = stringResource(Res.string.violet_module_picked, picked.size),
                    style = MaterialTheme.typography.bodySmall,
                )
                picked.forEachIndexed { index, module ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = "${index + 1}. ${module.name}",
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.weight(1f),
                            maxLines = 1,
                        )
                        TextButton(
                            onClick = {
                                platform.deleteToolCacheFile(module.path)
                                picked = picked.filterIndexed { i, _ -> i != index }
                            },
                            enabled = !busy,
                        ) {
                            Text(stringResource(Res.string.violet_cancel))
                        }
                    }
                }
                Button(
                    onClick = {
                        if (!busy) {
                            if (picked.isEmpty()) {
                                notice = noneText
                            } else {
                                busy = true
                                notice = null
                                doneSuccess = null
                                doneFailed = null
                                val snapshot = picked
                                scope.launch {
                                    try {
                                        var success = 0
                                        var failed = 0
                                        val failedPaths = mutableSetOf<String>()
                                        val log = StringBuilder()
                                        for ((index, module) in snapshot.withIndex()) {
                                            busyName = module.name
                                            val run = handler.runTweakCommand(
                                                VioletTools.moduleInstallScript(engine, module.path),
                                                180_000L,
                                            )
                                            if (run.ok) {
                                                success++
                                                platform.deleteToolCacheFile(module.path)
                                            } else {
                                                failed++
                                                failedPaths += module.path
                                            }
                                            log.append("[${index + 1}/${snapshot.size}] ${module.name}\n")
                                            log.append(run.output.ifBlank { if (run.ok) "OK" else "FAILED" }).append("\n\n")
                                        }
                                        picked = snapshot.filter { it.path in failedPaths }
                                        result = TweakRun(ok = failed == 0, output = log.toString().trim())
                                        doneSuccess = success
                                        doneFailed = failed
                                    } finally {
                                        busyName = null
                                        busy = false
                                    }
                                }
                            }
                        }
                    },
                    enabled = !busy && canRoot && handler.supportsTweakCommands,
                    modifier = Modifier.fillMaxWidth().height(48.dp),
                ) {
                    Text(stringResource(Res.string.violet_module_install))
                }
                if (!canRoot) {
                    Text(
                        text = stringResource(Res.string.violet_root_required),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
                if (busy) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                        val busyText = if (busyName != null) {
                            stringResource(Res.string.violet_module_installing, busyName!!)
                        } else {
                            stringResource(Res.string.violet_busy)
                        }
                        Text(
                            text = busyText,
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }
                notice?.let {
                    Text(text = it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                }
                val success = doneSuccess
                val failed = doneFailed
                if (success != null && failed != null) {
                    Text(
                        text = stringResource(Res.string.violet_module_done, success, failed),
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
                violetFailureMessage(result?.failure)?.let {
                    Text(text = it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                }
                result?.let { VioletOutput(it.output) }
            }
            VioletCard {
                Button(
                    onClick = { askingReboot = true },
                    enabled = !busy,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(stringResource(Res.string.violet_module_reboot))
                }
            }
        }
    }

    if (askingReboot) {
        AlertDialog(
            onDismissRequest = { askingReboot = false },
            title = { Text(stringResource(Res.string.violet_module_reboot)) },
            text = { Text(stringResource(Res.string.violet_module_confirm_reboot)) },
            confirmButton = {
                TextButton(onClick = {
                    askingReboot = false
                    scope.launch {
                        busy = true
                        result = handler.runTweakCommand(VioletTools.rebootScript(), 30_000L)
                        busy = false
                    }
                }) { Text(stringResource(Res.string.violet_confirm)) }
            },
            dismissButton = {
                TextButton(onClick = { askingReboot = false }) { Text(stringResource(Res.string.violet_cancel)) }
            },
        )
    }
}
