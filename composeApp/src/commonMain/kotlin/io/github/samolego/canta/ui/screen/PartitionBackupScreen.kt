package io.github.samolego.canta.ui.screen

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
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
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.samolego.canta.core.CantaHandler
import io.github.samolego.canta.core.TweakFailure
import io.github.samolego.canta.core.TweakRun
import io.github.samolego.canta.data.backup.PartitionBackup
import io.github.samolego.canta.generated.resources.Res
import io.github.samolego.canta.generated.resources.partition_backup_broken
import io.github.samolego.canta.generated.resources.partition_backup_copied
import io.github.samolego.canta.generated.resources.partition_backup_copy_output
import io.github.samolego.canta.generated.resources.partition_backup_done
import io.github.samolego.canta.generated.resources.partition_backup_failed
import io.github.samolego.canta.generated.resources.partition_backup_lead
import io.github.samolego.canta.generated.resources.partition_backup_output_label
import io.github.samolego.canta.generated.resources.partition_backup_output_path
import io.github.samolego.canta.generated.resources.partition_backup_privilege
import io.github.samolego.canta.generated.resources.partition_backup_req_root
import io.github.samolego.canta.generated.resources.partition_backup_req_space
import io.github.samolego.canta.generated.resources.partition_backup_req_stay
import io.github.samolego.canta.generated.resources.partition_backup_req_title
import io.github.samolego.canta.generated.resources.partition_backup_running
import io.github.samolego.canta.generated.resources.partition_backup_scope
import io.github.samolego.canta.generated.resources.partition_backup_start
import io.github.samolego.canta.generated.resources.partition_backup_timeout
import io.github.samolego.canta.generated.resources.partition_backup_title
import io.github.samolego.canta.generated.resources.partition_backup_unsupported
import io.github.samolego.canta.ui.component.ScreenTopBar
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource

/**
 * 备份字库（整机底层分区）：root 下读取 by-name 分区表，跳过 userdata/cache，
 * 把镜像、MD5 和 fastboot 还原脚本写到手机存储。只备份，不自动刷写。
 */
@Composable
fun PartitionBackupScreen(
    handler: CantaHandler,
    onNavigateBack: () -> Unit,
) {
    var running by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf<TweakRun?>(null) }
    var copied by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val clipboard = LocalClipboardManager.current

    Scaffold(
        topBar = {
            ScreenTopBar(
                onNavigateBack = onNavigateBack,
                title = stringResource(Res.string.partition_backup_title),
            )
        },
    ) { padding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                ) {
                    Text(
                        text = stringResource(Res.string.partition_backup_lead),
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.padding(16.dp),
                    )
                }
            }
            item {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                ) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            text = stringResource(Res.string.partition_backup_req_title),
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Text(text = stringResource(Res.string.partition_backup_req_root), style = MaterialTheme.typography.bodySmall)
                        Text(text = stringResource(Res.string.partition_backup_req_space), style = MaterialTheme.typography.bodySmall)
                        Text(text = stringResource(Res.string.partition_backup_req_stay), style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
            item {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                ) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(text = stringResource(Res.string.partition_backup_scope), style = MaterialTheme.typography.bodySmall)
                        Text(text = stringResource(Res.string.partition_backup_output_path), style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
            item {
                Button(
                    onClick = {
                        if (running) return@Button
                        scope.launch {
                            running = true
                            copied = false
                            try {
                                result = handler.runTweakCommand(PartitionBackup.BACKUP_SCRIPT, PartitionBackup.TIMEOUT_MS)
                            } finally {
                                running = false
                            }
                        }
                    },
                    enabled = !running && handler.supportsTweakCommands,
                    modifier = Modifier.fillMaxWidth().height(48.dp),
                ) {
                    Text(stringResource(Res.string.partition_backup_start))
                }
            }
            if (!handler.supportsTweakCommands) {
                item {
                    Text(
                        text = stringResource(Res.string.partition_backup_unsupported),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }
            if (running) {
                item {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                        Text(
                            text = stringResource(Res.string.partition_backup_running),
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }
            }
            result?.let { run ->
                item {
                    PartitionBackupResult(
                        run = run,
                        copied = copied,
                        onCopy = { output ->
                            clipboard.setText(AnnotatedString(output))
                            copied = true
                        },
                    )
                }
            }
            item { Spacer(modifier = Modifier.height(24.dp)) }
        }
    }
}

@Composable
private fun PartitionBackupResult(
    run: TweakRun,
    copied: Boolean,
    onCopy: (String) -> Unit,
) {
    val failure = when (run.failure) {
        TweakFailure.Unsupported -> stringResource(Res.string.partition_backup_unsupported)
        TweakFailure.NoPrivilege -> stringResource(Res.string.partition_backup_privilege)
        TweakFailure.Timeout -> stringResource(Res.string.partition_backup_timeout)
        TweakFailure.Broken -> stringResource(Res.string.partition_backup_broken)
        null -> null
    }
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
    ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                text = failure ?: stringResource(
                    if (run.ok) Res.string.partition_backup_done else Res.string.partition_backup_failed,
                ),
                style = MaterialTheme.typography.titleSmall,
                color = if (run.ok) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
                fontWeight = FontWeight.SemiBold,
            )
            if (run.output.isNotBlank()) {
                Text(
                    text = stringResource(Res.string.partition_backup_output_label),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    text = run.output,
                    style = MaterialTheme.typography.bodySmall,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 11.sp,
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(MaterialTheme.colorScheme.surfaceContainerHighest, RoundedCornerShape(8.dp))
                        .padding(10.dp),
                )
                TextButton(onClick = { onCopy(run.output) }) {
                    Text(
                        text = stringResource(
                            if (copied) Res.string.partition_backup_copied else Res.string.partition_backup_copy_output,
                        ),
                    )
                }
            }
        }
    }
}
