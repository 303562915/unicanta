package io.github.samolego.canta.ui.screen

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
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
import io.github.samolego.canta.core.CantaPlatform
import io.github.samolego.canta.data.battery.BatteryHealthStore
import io.github.samolego.canta.data.battery.BatteryHistoryRow
import io.github.samolego.canta.data.battery.BatteryLogParser
import io.github.samolego.canta.data.battery.BatteryRecord
import io.github.samolego.canta.generated.resources.Res
import io.github.samolego.canta.generated.resources.battery_cycle_unit
import io.github.samolego.canta.generated.resources.battery_cycles
import io.github.samolego.canta.generated.resources.battery_design
import io.github.samolego.canta.generated.resources.battery_estimated
import io.github.samolego.canta.generated.resources.battery_hardware
import io.github.samolego.canta.generated.resources.battery_health
import io.github.samolego.canta.generated.resources.battery_history
import io.github.samolego.canta.generated.resources.battery_history_empty
import io.github.samolego.canta.generated.resources.battery_history_failed
import io.github.samolego.canta.generated.resources.battery_hint
import io.github.samolego.canta.generated.resources.battery_last_learned
import io.github.samolego.canta.generated.resources.battery_log_time
import io.github.samolego.canta.generated.resources.battery_max_learned
import io.github.samolego.canta.generated.resources.battery_min_learned
import io.github.samolego.canta.generated.resources.battery_no_identity
import io.github.samolego.canta.generated.resources.battery_parse_failed
import io.github.samolego.canta.generated.resources.battery_parsing
import io.github.samolego.canta.generated.resources.battery_pick
import io.github.samolego.canta.generated.resources.battery_read_failed
import io.github.samolego.canta.generated.resources.battery_title
import io.github.samolego.canta.generated.resources.battery_upload_failed
import io.github.samolego.canta.generated.resources.battery_uploaded
import io.github.samolego.canta.generated.resources.battery_uploading
import io.github.samolego.canta.ui.component.ScreenTopBar
import io.github.samolego.canta.util.BeijingTime
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.datetime.toLocalDateTime
import org.jetbrains.compose.resources.stringResource
import kotlin.time.ExperimentalTime
import kotlin.time.Instant

/**
 * 电池健康：挑一份小米 bugreport 压缩包 → 在设备上解析出电池容量 / 循环次数 / 健康度 →
 * 自动上传到服务器（按身份归属）→ 下面列自己的历史记录（与参考项目
 * Ozx-68102/XiaomiLog2Battery 同一套字段与健康度口径）。
 */
@Composable
fun BatteryHealthScreen(
    platform: CantaPlatform,
    store: BatteryHealthStore,
    onNavigateBack: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    var parsing by remember { mutableStateOf(false) }
    var uploading by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf<BatteryRecord?>(null) }
    var history by remember { mutableStateOf<List<BatteryHistoryRow>>(emptyList()) }
    var historyLoaded by remember { mutableStateOf(false) }
    var historyFailed by remember { mutableStateOf(false) }

    val readFailed = stringResource(Res.string.battery_read_failed)
    val parseFailed = stringResource(Res.string.battery_parse_failed)
    val uploaded = stringResource(Res.string.battery_uploaded)
    val uploadFailed = stringResource(Res.string.battery_upload_failed)
    val noIdentity = stringResource(Res.string.battery_no_identity)

    suspend fun refreshHistory() {
        val rows = store.history()
        if (rows == null) {
            historyFailed = true
        } else {
            history = rows
            historyFailed = false
            historyLoaded = true
        }
    }

    suspend fun upload(record: BatteryRecord) {
        uploading = true
        try {
            if (store.upload(record)) {
                platform.showMessage(uploaded)
                refreshHistory()
            } else {
                platform.showMessage(if (store.lastError == "no_identity") noIdentity else uploadFailed)
            }
        } finally {
            uploading = false
        }
    }

    fun measure() {
        if (parsing || uploading) return
        scope.launch {
            parsing = true
            try {
                val parser = BatteryLogParser()
                val ok = platform.readBugreportLines { line -> parser.feed(line) }
                if (!ok) {
                    platform.showMessage(readFailed)
                    return@launch
                }
                val record = withContext(Dispatchers.Default) { parser.finish() }
                if (record == null) {
                    platform.showMessage(parseFailed)
                    return@launch
                }
                result = record
                upload(record)
            } finally {
                parsing = false
            }
        }
    }

    LaunchedEffect(Unit) { refreshHistory() }

    Scaffold(
        topBar = {
            ScreenTopBar(
                title = stringResource(Res.string.battery_title),
                onNavigateBack = onNavigateBack,
            )
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = stringResource(Res.string.battery_hint),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Button(
                onClick = { measure() },
                enabled = !parsing && !uploading,
            ) {
                Text(
                    if (uploading) stringResource(Res.string.battery_uploading)
                    else if (parsing) stringResource(Res.string.battery_parsing)
                    else stringResource(Res.string.battery_pick),
                )
            }
            result?.let { record -> ResultCard(record) }
            HistoryCard(history, historyLoaded, historyFailed)
        }
    }
}

@Composable
private fun ResultCard(record: BatteryRecord) {
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(
                text = "${record.nickname} · ${record.system_version}",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
            )
            MetricRow(stringResource(Res.string.battery_log_time), formatEpoch(record.log_capture_time))
            MetricRow(stringResource(Res.string.battery_health), formatPercent(record.healthPercent))
            MetricRow(
                stringResource(Res.string.battery_estimated),
                "${record.estimated_battery_capacity} mAh",
            )
            MetricRow(
                stringResource(Res.string.battery_last_learned),
                "${record.last_learned_battery_capacity} mAh",
            )
            MetricRow(
                stringResource(Res.string.battery_min_learned),
                "${record.min_learned_battery_capacity} mAh",
            )
            MetricRow(
                stringResource(Res.string.battery_max_learned),
                "${record.max_learned_battery_capacity} mAh",
            )
            MetricRow(stringResource(Res.string.battery_hardware), "${record.hardware_capacity} mAh")
            MetricRow(stringResource(Res.string.battery_design), "${record.design_capacity} mAh")
            MetricRow(stringResource(Res.string.battery_cycles), record.cycle_count.toString())
        }
    }
}

@Composable
private fun HistoryCard(
    rows: List<BatteryHistoryRow>,
    loaded: Boolean,
    failed: Boolean,
) {
    val cycleUnit = stringResource(Res.string.battery_cycle_unit)
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                text = stringResource(Res.string.battery_history),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
            )
            when {
                rows.isNotEmpty() -> rows.forEachIndexed { index, row ->
                    if (index > 0) HorizontalDivider()
                    HistoryRow(row, cycleUnit)
                }
                !loaded && !failed -> Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                }
                failed -> Text(
                    text = stringResource(Res.string.battery_history_failed),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.error,
                )
                else -> Text(
                    text = stringResource(Res.string.battery_history_empty),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun HistoryRow(row: BatteryHistoryRow, cycleUnit: String) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = formatEpoch(row.log_capture_time),
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
            )
            Text(
                text = formatPercent(row.healthPercent),
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
            )
        }
        Text(
            text = "${row.nickname} · ${row.system_version}",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            text = "${row.estimated_battery_capacity} / ${row.hardware_capacity} / ${row.design_capacity} mAh · " +
                "${row.cycle_count} $cycleUnit",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun MetricRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(text = value, style = MaterialTheme.typography.bodyMedium)
    }
}

/** 上传记录的时间戳：界面统一按北京时间显示（与 `BeijingTime` 一致）。 */
@OptIn(ExperimentalTime::class)
private fun formatEpoch(seconds: Long): String {
    if (seconds <= 0L) return ""
    return runCatching {
        val dt = Instant.fromEpochMilliseconds(seconds * 1000L).toLocalDateTime(BeijingTime.zone)
        val date = dt.date.toString()
        val hh = dt.hour.toString().padStart(2, '0')
        val mm = dt.minute.toString().padStart(2, '0')
        "$date $hh:$mm"
    }.getOrDefault("")
}

private fun formatPercent(value: Double): String {
    val rounded = kotlin.math.round(value * 10.0) / 10.0
    return "$rounded%"
}
