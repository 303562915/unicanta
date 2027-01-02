package io.github.samolego.canta.ui.screen

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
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
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.samolego.canta.core.CantaHandler
import io.github.samolego.canta.core.CantaPlatform
import io.github.samolego.canta.core.TweakRun
import io.github.samolego.canta.data.violet.PartitionEntry
import io.github.samolego.canta.data.violet.VioletTools
import io.github.samolego.canta.generated.resources.Res
import io.github.samolego.canta.generated.resources.violet_busy
import io.github.samolego.canta.generated.resources.violet_cancel
import io.github.samolego.canta.generated.resources.violet_confirm
import io.github.samolego.canta.generated.resources.violet_failed
import io.github.samolego.canta.generated.resources.violet_partition_confirm_dump
import io.github.samolego.canta.generated.resources.violet_partition_confirm_wipe
import io.github.samolego.canta.generated.resources.violet_partition_confirm_write
import io.github.samolego.canta.generated.resources.violet_partition_dump
import io.github.samolego.canta.generated.resources.violet_partition_empty
import io.github.samolego.canta.generated.resources.violet_partition_loading
import io.github.samolego.canta.generated.resources.violet_partition_note
import io.github.samolego.canta.generated.resources.violet_partition_path
import io.github.samolego.canta.generated.resources.violet_partition_pick_failed
import io.github.samolego.canta.generated.resources.violet_partition_select
import io.github.samolego.canta.generated.resources.violet_partition_size
import io.github.samolego.canta.generated.resources.violet_partition_title
import io.github.samolego.canta.generated.resources.violet_partition_wipe
import io.github.samolego.canta.generated.resources.violet_partition_write
import io.github.samolego.canta.generated.resources.violet_root_required
import io.github.samolego.canta.ui.component.ScreenTopBar
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource

private sealed interface PartitionAction {
    data class Dump(val entry: PartitionEntry) : PartitionAction
    data class Wipe(val entry: PartitionEntry) : PartitionAction
    data class Write(val entry: PartitionEntry, val imagePath: String) : PartitionAction
}

@Composable
fun VioletPartitionManagerScreen(
    handler: CantaHandler,
    platform: CantaPlatform,
    onNavigateBack: () -> Unit,
) {
    var partitions by remember { mutableStateOf<List<PartitionEntry>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var selected by remember { mutableStateOf<PartitionEntry?>(null) }
    var busy by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf<TweakRun?>(null) }
    var pendingAction by remember { mutableStateOf<PartitionAction?>(null) }
    var notice by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val pickFailedText = stringResource(Res.string.violet_partition_pick_failed)
    val canRoot = rememberVioletRootAccess(handler)

    LaunchedEffect(Unit) {
        loading = true
        val run = handler.runTweakCommand(VioletTools.partitionsListScript(), 30_000L)
        result = run
        if (run.ok) {
            partitions = VioletTools.parsePartitions(run.output)
        }
        loading = false
    }

    fun execute(action: PartitionAction) {
        if (busy) return
        busy = true
        notice = null
        scope.launch {
            try {
                val run = when (action) {
                    is PartitionAction.Dump -> handler.runTweakCommand(VioletTools.partitionDumpScript(action.entry), 60L * 60L * 1000L)
                    is PartitionAction.Wipe -> handler.runTweakCommand(VioletTools.partitionWipeScript(action.entry), 5L * 60L * 1000L)
                    is PartitionAction.Write -> handler.runTweakCommand(VioletTools.partitionWriteScript(action.entry, action.imagePath), 60L * 60L * 1000L)
                }
                result = run
            } finally {
                if (action is PartitionAction.Write) {
                    platform.deleteToolCacheFile(action.imagePath)
                }
                busy = false
            }
        }
    }

    Scaffold(
        topBar = {
            ScreenTopBar(
                onNavigateBack = onNavigateBack,
                title = stringResource(Res.string.violet_partition_title),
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
                        text = stringResource(Res.string.violet_partition_note),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (busy) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                            Text(stringResource(Res.string.violet_busy), style = MaterialTheme.typography.bodySmall)
                        }
                    }
                    if (!canRoot) {
                        Text(
                            text = stringResource(Res.string.violet_root_required),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                    notice?.let {
                        Text(text = it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                    }
                    violetFailureMessage(result?.failure)?.let {
                        Text(text = it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                    }
                    result?.let { run ->
                        if (!run.ok && run.failure == null) {
                            Text(
                                text = stringResource(Res.string.violet_failed),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error,
                            )
                        }
                        VioletOutput(run.output)
                    }
                }
            }
            item {
                val entry = selected
                VioletCard {
                    Text(
                        text = entry?.name ?: stringResource(Res.string.violet_partition_select),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                    )
                    if (entry != null) {
                        Text(
                            text = stringResource(Res.string.violet_partition_path, entry.path),
                            style = MaterialTheme.typography.bodySmall,
                            fontFamily = FontFamily.Monospace,
                            fontSize = 11.sp,
                        )
                        Text(
                            text = stringResource(Res.string.violet_partition_size, formatVioletBytes(entry.sizeBytes)),
                            style = MaterialTheme.typography.bodySmall,
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Button(
                                onClick = { pendingAction = PartitionAction.Dump(entry) },
                                enabled = !busy && canRoot && handler.supportsTweakCommands,
                                modifier = Modifier.weight(1f),
                            ) {
                                Text(stringResource(Res.string.violet_partition_dump), maxLines = 1)
                            }
                            Button(
                                onClick = {
                                    if (!busy) {
                                        busy = true
                                        notice = null
                                        scope.launch {
                                            try {
                                                val path = platform.pickFileToCache(listOf("*/*"))
                                                if (path == null) {
                                                    notice = pickFailedText
                                                } else {
                                                    pendingAction = PartitionAction.Write(entry, path)
                                                }
                                            } finally {
                                                busy = false
                                            }
                                        }
                                    }
                                },
                                enabled = !busy && canRoot && handler.supportsTweakCommands,
                                modifier = Modifier.weight(1f),
                            ) {
                                Text(stringResource(Res.string.violet_partition_write), maxLines = 1)
                            }
                        }
                        TextButton(
                            onClick = { pendingAction = PartitionAction.Wipe(entry) },
                            enabled = !busy && canRoot && handler.supportsTweakCommands,
                        ) {
                            Text(stringResource(Res.string.violet_partition_wipe), color = MaterialTheme.colorScheme.error)
                        }
                    }
                }
            }
            if (loading) {
                item {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                        Text(stringResource(Res.string.violet_partition_loading), style = MaterialTheme.typography.bodySmall)
                    }
                }
            } else if (partitions.isEmpty()) {
                item {
                    Text(
                        text = stringResource(Res.string.violet_partition_empty),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            items(partitions, key = { it.name }) { entry ->
                val isSelected = entry.name == selected?.name
                Card(
                    modifier = Modifier.fillMaxWidth().clickable(enabled = !busy) { selected = entry },
                    colors = CardDefaults.cardColors(
                        containerColor = if (isSelected) {
                            MaterialTheme.colorScheme.primaryContainer
                        } else {
                            MaterialTheme.colorScheme.surfaceContainerLow
                        },
                    ),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = entry.name,
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                            modifier = Modifier.weight(1f),
                        )
                        Text(
                            text = formatVioletBytes(entry.sizeBytes),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }

    val action = pendingAction
    if (action != null) {
        val entry = when (action) {
            is PartitionAction.Dump -> action.entry
            is PartitionAction.Wipe -> action.entry
            is PartitionAction.Write -> action.entry
        }
        val message = when (action) {
            is PartitionAction.Dump -> stringResource(Res.string.violet_partition_confirm_dump, entry.name)
            is PartitionAction.Wipe -> stringResource(Res.string.violet_partition_confirm_wipe, entry.name)
            is PartitionAction.Write -> stringResource(Res.string.violet_partition_confirm_write, entry.name)
        }
        val detail = buildString {
            append(message)
            append("\n\n")
            append(entry.path)
            if (action is PartitionAction.Write) {
                append("\n")
                append(action.imagePath.substringAfterLast('/'))
            }
        }
        AlertDialog(
            onDismissRequest = { pendingAction = null },
            title = { Text(entry.name) },
            text = { Text(detail) },
            confirmButton = {
                TextButton(onClick = {
                    pendingAction = null
                    execute(action)
                }) { Text(stringResource(Res.string.violet_confirm)) }
            },
            dismissButton = {
                TextButton(onClick = { pendingAction = null }) { Text(stringResource(Res.string.violet_cancel)) }
            },
        )
    }
}
