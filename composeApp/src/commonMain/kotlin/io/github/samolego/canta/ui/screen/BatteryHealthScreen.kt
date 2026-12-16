package io.github.samolego.canta.ui.screen

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import io.github.samolego.canta.core.CantaPlatform
import io.github.samolego.canta.data.battery.BatteryHealthStore
import io.github.samolego.canta.data.battery.BatteryHistoryRow
import io.github.samolego.canta.data.battery.BatteryLogParser
import io.github.samolego.canta.data.battery.BatteryRanking
import io.github.samolego.canta.data.battery.toHistoryRow
import io.github.samolego.canta.generated.resources.Res
import io.github.samolego.canta.generated.resources.battery_charging_cycles
import io.github.samolego.canta.generated.resources.battery_cycle_unit
import io.github.samolego.canta.generated.resources.battery_cycles
import io.github.samolego.canta.generated.resources.battery_design
import io.github.samolego.canta.generated.resources.battery_detail_brand
import io.github.samolego.canta.generated.resources.battery_detail_model
import io.github.samolego.canta.generated.resources.battery_detail_system
import io.github.samolego.canta.generated.resources.battery_detail_title
import io.github.samolego.canta.generated.resources.battery_estimated
import io.github.samolego.canta.generated.resources.battery_hardware
import io.github.samolego.canta.generated.resources.battery_health
import io.github.samolego.canta.generated.resources.battery_history_empty
import io.github.samolego.canta.generated.resources.battery_history_failed
import io.github.samolego.canta.generated.resources.battery_hint
import io.github.samolego.canta.generated.resources.battery_last_learned
import io.github.samolego.canta.generated.resources.battery_log_time
import io.github.samolego.canta.generated.resources.battery_max_learned
import io.github.samolego.canta.generated.resources.battery_min_learned
import io.github.samolego.canta.generated.resources.battery_no_identity
import io.github.samolego.canta.generated.resources.battery_no_report
import io.github.samolego.canta.generated.resources.battery_note_capacity
import io.github.samolego.canta.generated.resources.battery_note_health
import io.github.samolego.canta.generated.resources.battery_note_ranking
import io.github.samolego.canta.generated.resources.battery_notes_title
import io.github.samolego.canta.generated.resources.battery_parse_failed
import io.github.samolego.canta.generated.resources.battery_parsing
import io.github.samolego.canta.generated.resources.battery_pick
import io.github.samolego.canta.generated.resources.battery_rank_compare
import io.github.samolego.canta.generated.resources.battery_rank_failed
import io.github.samolego.canta.generated.resources.battery_rank_found
import io.github.samolego.canta.generated.resources.battery_rank_position
import io.github.samolego.canta.generated.resources.battery_rank_recent
import io.github.samolego.canta.generated.resources.battery_read_failed
import io.github.samolego.canta.generated.resources.battery_report_title
import io.github.samolego.canta.generated.resources.battery_retry
import io.github.samolego.canta.generated.resources.battery_tab_ranking
import io.github.samolego.canta.generated.resources.battery_tab_reports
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
 * 电池健康：参照小米「电池健康报告」小程序的布局——
 *  - 「我的报告」：选小米 bugreport 解析并上传，按机型分组列出每份报告，点一份看详情；
 *  - 「我的排名」：同机型 + 相近循环次数里的平均健康度、名次与最近 50 份，点一份也能看详情。
 */
@Composable
fun BatteryHealthScreen(
    platform: CantaPlatform,
    store: BatteryHealthStore,
    onNavigateBack: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    var tab by remember { mutableStateOf(0) }
    var selected by remember { mutableStateOf<BatteryHistoryRow?>(null) }
    var parsing by remember { mutableStateOf(false) }
    var uploading by remember { mutableStateOf(false) }
    var history by remember { mutableStateOf<List<BatteryHistoryRow>>(emptyList()) }
    var historyLoaded by remember { mutableStateOf(false) }
    var historyFailed by remember { mutableStateOf(false) }
    var refreshTick by remember { mutableIntStateOf(0) }
    var ranking by remember { mutableStateOf<BatteryRanking?>(null) }
    var rankingLoaded by remember { mutableStateOf(false) }
    var rankingFailed by remember { mutableStateOf(false) }
    var rankingNoReport by remember { mutableStateOf(false) }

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

    suspend fun refreshRanking() {
        val value = store.ranking()
        if (value == null) {
            ranking = null
            if (store.lastError == "no_report") {
                rankingNoReport = true
                rankingFailed = false
            } else {
                rankingNoReport = false
                rankingFailed = true
            }
            rankingLoaded = true
        } else {
            ranking = value
            rankingNoReport = false
            rankingFailed = false
            rankingLoaded = true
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
                uploading = true
                try {
                    if (store.upload(record)) {
                        platform.showMessage(uploaded)
                        refreshHistory()
                        refreshTick += 1
                    } else {
                        platform.showMessage(if (store.lastError == "no_identity") noIdentity else uploadFailed)
                    }
                } finally {
                    uploading = false
                }
                selected = record.toHistoryRow()
            } finally {
                parsing = false
            }
        }
    }

    LaunchedEffect(Unit) { refreshHistory() }
    LaunchedEffect(tab, refreshTick) { if (tab == 1) refreshRanking() }

    val report = selected
    if (report != null) {
        BatteryReportDetail(report = report, onNavigateBack = { selected = null })
        return
    }

    Scaffold(
        topBar = {
            ScreenTopBar(
                title = stringResource(Res.string.battery_title),
                onNavigateBack = onNavigateBack,
            )
        },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                TabButton(stringResource(Res.string.battery_tab_reports), tab == 0, Modifier.weight(1f)) { tab = 0 }
                TabButton(stringResource(Res.string.battery_tab_ranking), tab == 1, Modifier.weight(1f)) { tab = 1 }
            }
            if (tab == 0) {
                ReportsTab(
                    history = history,
                    loaded = historyLoaded,
                    failed = historyFailed,
                    parsing = parsing,
                    uploading = uploading,
                    onMeasure = { measure() },
                    onOpen = { selected = it },
                )
            } else {
                RankingTab(
                    ranking = ranking,
                    loaded = rankingLoaded,
                    failed = rankingFailed,
                    noReport = rankingNoReport,
                    onOpen = { selected = it },
                    onRetry = {
                        scope.launch {
                            rankingFailed = false
                            rankingLoaded = false
                            refreshRanking()
                        }
                    },
                )
            }
        }
    }
}

@Composable
private fun TabButton(
    label: String,
    selected: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    if (selected) {
        Button(onClick = onClick, modifier = modifier) { Text(label, maxLines = 1) }
    } else {
        OutlinedButton(onClick = onClick, modifier = modifier) { Text(label, maxLines = 1) }
    }
}

@Composable
private fun ReportsTab(
    history: List<BatteryHistoryRow>,
    loaded: Boolean,
    failed: Boolean,
    parsing: Boolean,
    uploading: Boolean,
    onMeasure: () -> Unit,
    onOpen: (BatteryHistoryRow) -> Unit,
) {
    val groups = remember(history) { groupReports(history) }
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(
            text = stringResource(Res.string.battery_hint),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Button(onClick = onMeasure, enabled = !parsing && !uploading) {
            Text(
                if (uploading) stringResource(Res.string.battery_uploading)
                else if (parsing) stringResource(Res.string.battery_parsing)
                else stringResource(Res.string.battery_pick),
            )
        }
        // 列表还在但这次刷新失败了：保留旧列表，同时明确提示这不是最新数据。
        if (failed && groups.isNotEmpty()) {
            Text(
                text = stringResource(Res.string.battery_history_failed),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
            )
        }
        when {
            groups.isNotEmpty() -> groups.forEach { (title, rows) ->
                Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)) {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = title,
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.primary,
                            fontWeight = FontWeight.Bold,
                        )
                        rows.forEach { row -> ReportCard(row) { onOpen(row) } }
                    }
                }
            }
            failed -> Text(
                text = stringResource(Res.string.battery_history_failed),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.error,
            )
            !loaded -> Box(
                modifier = Modifier.fillMaxWidth().padding(24.dp),
                contentAlignment = Alignment.Center,
            ) { CircularProgressIndicator() }
            else -> Text(
                text = stringResource(Res.string.battery_history_empty),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun ReportCard(row: BatteryHistoryRow, onClick: () -> Unit) {
    val cycleUnit = stringResource(Res.string.battery_cycle_unit)
    Card(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHighest),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Box(
                    Modifier.size(8.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primary),
                )
                Text(
                    text = formatEpoch(row.log_capture_time),
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium,
                )
                Spacer(Modifier.weight(1f))
                Text(
                    text = row.system_version,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                CardMetric(
                    stringResource(Res.string.battery_health),
                    formatPercent(row.healthPercent),
                    Modifier.weight(1f),
                )
                CardMetric(
                    stringResource(Res.string.battery_hardware),
                    "${row.hardware_capacity} mAh",
                    Modifier.weight(1f),
                )
                CardMetric(
                    stringResource(Res.string.battery_cycles),
                    "${row.cycle_count} $cycleUnit",
                    Modifier.weight(1f),
                )
            }
        }
    }
}

@Composable
private fun CardMetric(label: String, value: String, modifier: Modifier = Modifier) {
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(text = value, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
    }
}

@Composable
private fun RankingTab(
    ranking: BatteryRanking?,
    loaded: Boolean,
    failed: Boolean,
    noReport: Boolean,
    onOpen: (BatteryHistoryRow) -> Unit,
    onRetry: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        when {
            ranking != null -> {
                Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)) {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text(
                            text = stringResource(Res.string.battery_rank_found, ranking.total),
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.primary,
                            fontWeight = FontWeight.Bold,
                        )
                        Text(
                            text = stringResource(
                                Res.string.battery_rank_compare,
                                formatPercent(ranking.average_health),
                                formatPercent(ranking.my_health),
                            ),
                            style = MaterialTheme.typography.bodyMedium,
                        )
                        Text(
                            text = stringResource(
                                Res.string.battery_rank_position,
                                ranking.rank,
                                formatPercent(ranking.beat_percent),
                            ),
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    }
                }
                Text(
                    text = stringResource(Res.string.battery_rank_recent, ranking.recent.size),
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                ranking.recent.forEach { row -> ReportCard(row) { onOpen(row) } }
            }
            noReport -> Text(
                text = stringResource(Res.string.battery_no_report),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            failed -> {
                Text(
                    text = stringResource(Res.string.battery_rank_failed),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.error,
                )
                OutlinedButton(onClick = onRetry) { Text(stringResource(Res.string.battery_retry)) }
            }
            !loaded -> Box(
                modifier = Modifier.fillMaxWidth().padding(24.dp),
                contentAlignment = Alignment.Center,
            ) { CircularProgressIndicator() }
            else -> Text(
                text = stringResource(Res.string.battery_no_report),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun BatteryReportDetail(row: BatteryHistoryRow, onNavigateBack: () -> Unit) {
    val design = row.design_capacity
    Scaffold(
        topBar = {
            ScreenTopBar(
                title = stringResource(Res.string.battery_report_title),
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
            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)) {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            Text(
                                text = row.system_version,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Text(
                                text = modelLabel(row),
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.Bold,
                            )
                            Text(
                                text = stringResource(Res.string.battery_report_title),
                                style = MaterialTheme.typography.titleMedium,
                            )
                            Text(
                                text = formatEpoch(row.log_capture_time),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Column(
                            horizontalAlignment = Alignment.End,
                            verticalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            Text(
                                text = design.toString(),
                                style = MaterialTheme.typography.headlineSmall,
                                fontWeight = FontWeight.Bold,
                            )
                            Text(
                                text = stringResource(Res.string.battery_design),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        StatTile(
                            stringResource(Res.string.battery_hardware),
                            "${row.hardware_capacity} mAh",
                            percentOf(row.hardware_capacity, design),
                            Modifier.weight(1f),
                        )
                        StatTile(
                            stringResource(Res.string.battery_charging_cycles),
                            row.cycle_count.toString(),
                            stringResource(Res.string.battery_cycle_unit),
                            Modifier.weight(1f),
                        )
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        StatTile(
                            stringResource(Res.string.battery_estimated),
                            "${row.estimated_battery_capacity} mAh",
                            percentOf(row.estimated_battery_capacity, design),
                            Modifier.weight(1f),
                        )
                        StatTile(
                            stringResource(Res.string.battery_last_learned),
                            "${row.last_learned_battery_capacity} mAh",
                            percentOf(row.last_learned_battery_capacity, design),
                            Modifier.weight(1f),
                        )
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        StatTile(
                            stringResource(Res.string.battery_min_learned),
                            "${row.min_learned_battery_capacity} mAh",
                            percentOf(row.min_learned_battery_capacity, design),
                            Modifier.weight(1f),
                        )
                        StatTile(
                            stringResource(Res.string.battery_max_learned),
                            "${row.max_learned_battery_capacity} mAh",
                            percentOf(row.max_learned_battery_capacity, design),
                            Modifier.weight(1f),
                        )
                    }
                }
            }
            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)) {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = stringResource(Res.string.battery_detail_title),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                    )
                    MetricRow(stringResource(Res.string.battery_detail_brand), row.phone_brand)
                    MetricRow(stringResource(Res.string.battery_detail_model), row.nickname)
                    MetricRow(stringResource(Res.string.battery_detail_system), row.system_version)
                    MetricRow(stringResource(Res.string.battery_health), formatPercent(row.healthPercent))
                    MetricRow(stringResource(Res.string.battery_log_time), formatEpoch(row.log_capture_time))
                }
            }
            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)) {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = stringResource(Res.string.battery_notes_title),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(
                        text = stringResource(Res.string.battery_note_capacity),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        text = stringResource(Res.string.battery_note_health),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        text = stringResource(Res.string.battery_note_ranking),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

@Composable
private fun StatTile(label: String, value: String, hint: String, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(10.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerHighest)
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(text = value, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Medium)
        Text(text = hint, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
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

/** 按「品牌 + 机型代号」分组，最新一份在最前的组排最上面；组头形如 `Xiaomi shennong (10)`。 */
private fun groupReports(rows: List<BatteryHistoryRow>): List<Pair<String, List<BatteryHistoryRow>>> =
    rows.groupBy { it.phone_brand.trim() to it.nickname.trim() }
        .map { (key, value) ->
            val label = listOf(key.first, key.second).filter { it.isNotEmpty() }.joinToString(" ")
            "$label (${value.size})" to value.sortedByDescending { it.log_capture_time }
        }
        .sortedByDescending { it.second.firstOrNull()?.log_capture_time ?: 0L }

private fun modelLabel(row: BatteryHistoryRow): String =
    listOf(row.phone_brand.trim(), row.nickname.trim()).filter { it.isNotEmpty() }.joinToString(" ")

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
    val rounded = kotlin.math.round(value * 100.0) / 100.0
    return "$rounded%"
}

private fun percentOf(value: Int, design: Int): String =
    if (design > 0) formatPercent(value * 100.0 / design) else ""
