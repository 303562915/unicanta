package io.github.samolego.canta.ui.screen

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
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
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.samolego.canta.core.CantaPlatform
import io.github.samolego.canta.data.battery.BatteryHealthStore
import io.github.samolego.canta.data.battery.BatteryHistoryRow
import io.github.samolego.canta.data.battery.BatteryLogParser
import io.github.samolego.canta.data.battery.BatteryRanking
import io.github.samolego.canta.data.battery.toHistoryRow
import io.github.samolego.canta.generated.resources.Res
import io.github.samolego.canta.generated.resources.battery_follow_qr
import io.github.samolego.canta.generated.resources.battery_cancel
import io.github.samolego.canta.generated.resources.battery_charging_cycles
import io.github.samolego.canta.generated.resources.battery_close
import io.github.samolego.canta.generated.resources.battery_cycle_unit
import io.github.samolego.canta.generated.resources.battery_cycles
import io.github.samolego.canta.generated.resources.battery_design
import io.github.samolego.canta.generated.resources.battery_detail_brand
import io.github.samolego.canta.generated.resources.battery_detail_memory
import io.github.samolego.canta.generated.resources.battery_detail_model
import io.github.samolego.canta.generated.resources.battery_detail_not_reported
import io.github.samolego.canta.generated.resources.battery_detail_screen
import io.github.samolego.canta.generated.resources.battery_detail_storage
import io.github.samolego.canta.generated.resources.battery_detail_system
import io.github.samolego.canta.generated.resources.battery_detail_title
import io.github.samolego.canta.generated.resources.battery_detail_wear
import io.github.samolego.canta.generated.resources.battery_detail_wear_estimate
import io.github.samolego.canta.generated.resources.battery_estimated
import io.github.samolego.canta.generated.resources.battery_example_honor
import io.github.samolego.canta.generated.resources.battery_example_redmi
import io.github.samolego.canta.generated.resources.battery_example_samsung
import io.github.samolego.canta.generated.resources.battery_example_vivo
import io.github.samolego.canta.generated.resources.battery_example_xiaomi
import io.github.samolego.canta.generated.resources.battery_faq_content
import io.github.samolego.canta.generated.resources.battery_faq_subtitle
import io.github.samolego.canta.generated.resources.battery_faq_title
import io.github.samolego.canta.generated.resources.battery_follow_long_press
import io.github.samolego.canta.generated.resources.battery_follow_subtitle
import io.github.samolego.canta.generated.resources.battery_follow_title
import io.github.samolego.canta.generated.resources.battery_guide_content
import io.github.samolego.canta.generated.resources.battery_guide_subtitle
import io.github.samolego.canta.generated.resources.battery_guide_title
import io.github.samolego.canta.generated.resources.battery_hardware
import io.github.samolego.canta.generated.resources.battery_health
import io.github.samolego.canta.generated.resources.battery_history_empty
import io.github.samolego.canta.generated.resources.battery_history_failed
import io.github.samolego.canta.generated.resources.battery_hint
import io.github.samolego.canta.generated.resources.battery_home_cta
import io.github.samolego.canta.generated.resources.battery_home_intro
import io.github.samolego.canta.generated.resources.battery_home_title
import io.github.samolego.canta.generated.resources.battery_last_learned
import io.github.samolego.canta.generated.resources.battery_loading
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
import io.github.samolego.canta.generated.resources.battery_rank_unlock_message
import io.github.samolego.canta.generated.resources.battery_rank_unlock_title
import io.github.samolego.canta.generated.resources.battery_read_failed
import io.github.samolego.canta.generated.resources.battery_report_title
import io.github.samolego.canta.generated.resources.battery_retry
import io.github.samolego.canta.generated.resources.battery_tab_ranking
import io.github.samolego.canta.generated.resources.battery_tab_reports
import io.github.samolego.canta.generated.resources.battery_title
import io.github.samolego.canta.generated.resources.battery_update
import io.github.samolego.canta.generated.resources.battery_upload_failed
import io.github.samolego.canta.generated.resources.battery_uploaded
import io.github.samolego.canta.generated.resources.battery_uploading
import io.github.samolego.canta.generated.resources.battery_watch_ad
import io.github.samolego.canta.ui.component.ScreenTopBar
import io.github.samolego.canta.ui.fl.FlGlyph
import io.github.samolego.canta.ui.fl.FlGlyphs
import io.github.samolego.canta.ui.fl.FlGlyphIcon
import io.github.samolego.canta.util.BeijingTime
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.datetime.toLocalDateTime
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource
import kotlin.time.ExperimentalTime
import kotlin.time.Instant

/**
 * 电池健康：报告列表、排名与报告详情共用简洁白底布局，密度和视觉层级对齐小米参考图。
 */
@Composable
fun BatteryHealthScreen(
    platform: CantaPlatform,
    store: BatteryHealthStore,
    onNavigateBack: () -> Unit,
    onOpenUpdates: () -> Unit = {},
) {
    val scope = rememberCoroutineScope()
    var page by remember { mutableStateOf(BatteryPage.HOME) }
    var selected by remember { mutableStateOf<BatteryHistoryRow?>(null) }
    var filterBrand by remember { mutableStateOf<String?>(null) }
    var showHistory by remember { mutableStateOf(false) }
    var showRankingUnlock by remember { mutableStateOf(false) }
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
    val followLongPress = stringResource(Res.string.battery_follow_long_press)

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
                        selected = record.toHistoryRow()
                    } else {
                        platform.showMessage(if (store.lastError == "no_identity") noIdentity else uploadFailed)
                    }
                } finally {
                    uploading = false
                }
            } finally {
                parsing = false
            }
        }
    }

    LaunchedEffect(Unit) { refreshHistory() }
    LaunchedEffect(page, refreshTick) { if (page == BatteryPage.RANKING) refreshRanking() }

    val report = selected
    if (report != null) {
        BatteryReportDetail(
            row = report,
            onNavigateBack = { selected = null },
            bottomContent = {
                BatteryBottomBar(
                    selected = BatteryBarItem.REPORTS,
                    onUpdate = onOpenUpdates,
                    onReports = { showHistory = true },
                    onRanking = { showRankingUnlock = true },
                )
            },
        )
    } else {
        when (page) {
            BatteryPage.HOME -> BatteryHomeScreen(
                onNavigateBack = onNavigateBack,
                onMyReports = {
                    filterBrand = null
                    selected = history.firstOrNull()
                    if (selected == null) page = BatteryPage.REPORTS
                },
                onExample = { brand ->
                    filterBrand = brand
                    selected = history.firstOrNull { row -> rowMatchesBrand(row, brand) }
                        ?: batteryExampleRows(brand).firstOrNull()
                    if (selected == null) page = BatteryPage.REPORTS
                },
                onGuide = { page = BatteryPage.GUIDE },
                onFaq = { page = BatteryPage.FAQ },
                onFollowLongPress = { platform.showMessage(followLongPress) },
                onMeasure = { measure() },
                uploading = uploading,
                parsing = parsing,
            )
            BatteryPage.REPORTS -> BatteryReportScreen(
                history = history.filter { row -> filterBrand?.let { rowMatchesBrand(row, it) } ?: true },
                loaded = historyLoaded,
                failed = historyFailed,
                brand = filterBrand,
                onBack = { page = BatteryPage.HOME },
                onMeasure = { measure() },
                onOpen = { selected = it },
                onRank = { showRankingUnlock = true },
                onReports = { showHistory = true },
                onUpdate = onOpenUpdates,
            )
            BatteryPage.RANKING -> RankingPage(
                ranking = ranking,
                loaded = rankingLoaded,
                failed = rankingFailed,
                noReport = rankingNoReport,
                onBack = { page = BatteryPage.HOME },
                onOpen = { selected = it },
                onRetry = {
                    scope.launch {
                        rankingFailed = false
                        rankingLoaded = false
                        refreshRanking()
                    }
                },
                onUpdate = onOpenUpdates,
                onReports = { filterBrand = null; page = BatteryPage.REPORTS },
            )
            BatteryPage.GUIDE -> BatteryInfoPage(
                title = stringResource(Res.string.battery_guide_title),
                content = stringResource(Res.string.battery_guide_content),
                onBack = { page = BatteryPage.HOME },
            )
            BatteryPage.FAQ -> BatteryInfoPage(
                title = stringResource(Res.string.battery_faq_title),
                content = stringResource(Res.string.battery_faq_content),
                onBack = { page = BatteryPage.HOME },
            )
        }
    }

    if (showHistory) {
        BatteryHistorySheet(
            history = history,
            loaded = historyLoaded,
            failed = historyFailed,
            onDismiss = { showHistory = false },
            onOpen = { row -> showHistory = false; selected = row },
        )
    }
    if (showRankingUnlock) {
        RankingUnlockDialog(
            onDismiss = { showRankingUnlock = false },
            onUnlock = {
                showRankingUnlock = false
                selected = null
                rankingLoaded = false
                rankingFailed = false
                rankingNoReport = false
                page = BatteryPage.RANKING
            },
        )
    }
}

private enum class BatteryPage { HOME, REPORTS, RANKING, GUIDE, FAQ }
private enum class BatteryBarItem { UPDATE, REPORTS, RANKING }

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun BatteryHomeScreen(
    onNavigateBack: () -> Unit,
    onMyReports: () -> Unit,
    onExample: (String) -> Unit,
    onGuide: () -> Unit,
    onFaq: () -> Unit,
    onFollowLongPress: () -> Unit,
    onMeasure: () -> Unit,
    uploading: Boolean,
    parsing: Boolean,
) {
    val green = androidx.compose.ui.graphics.Color(0xFF07BC68)
    Scaffold(
        topBar = {
            ScreenTopBar(
                title = stringResource(Res.string.battery_title),
                onNavigateBack = onNavigateBack,
            )
        },
    ) { padding ->
        Column(
            modifier = Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Column(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 26.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(18.dp),
            ) {
                Text(
                    text = stringResource(Res.string.battery_home_title),
                    style = MaterialTheme.typography.headlineLarge,
                    fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.Center,
                )
                Text(
                    text = stringResource(Res.string.battery_home_intro),
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
                androidx.compose.foundation.layout.FlowRow(
                    horizontalArrangement = Arrangement.Center,
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    listOf(
                        stringResource(Res.string.battery_tab_reports) to "history",
                        stringResource(Res.string.battery_example_xiaomi) to "Xiaomi",
                        stringResource(Res.string.battery_example_vivo) to "vivo",
                        stringResource(Res.string.battery_example_honor) to "Honor",
                        stringResource(Res.string.battery_example_redmi) to "RedMagic",
                        stringResource(Res.string.battery_example_samsung) to "Samsung",
                    ).forEach { (label, brand) ->
                        Text(
                            text = label,
                            modifier = Modifier.clickable { if (brand == "history") onMyReports() else onExample(brand) }
                                .padding(horizontal = 7.dp, vertical = 6.dp),
                            style = MaterialTheme.typography.titleMedium,
                            color = green,
                            fontWeight = FontWeight.Medium,
                        )
                    }
                }
                Spacer(Modifier.height(70.dp))
                Button(
                    onClick = onMeasure,
                    shape = RoundedCornerShape(32.dp),
                    modifier = Modifier.height(62.dp),
                    colors = androidx.compose.material3.ButtonDefaults.buttonColors(containerColor = green),
                ) {
                    Text(
                        text = if (uploading) stringResource(Res.string.battery_uploading)
                        else if (parsing) stringResource(Res.string.battery_parsing)
                        else stringResource(Res.string.battery_home_cta),
                        modifier = Modifier.padding(horizontal = 22.dp),
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
                Spacer(Modifier.height(72.dp))
            }
            Spacer(
                Modifier.fillMaxWidth().height(10.dp)
                    .background(MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.5f)),
            )
            BatteryHomeLink(
                title = stringResource(Res.string.battery_guide_title),
                subtitle = stringResource(Res.string.battery_guide_subtitle),
                onClick = onGuide,
            )
            BatteryHomeLink(
                title = stringResource(Res.string.battery_faq_title),
                subtitle = stringResource(Res.string.battery_faq_subtitle),
                onClick = onFaq,
            )
            BatteryFollowCard(
                title = stringResource(Res.string.battery_follow_title),
                subtitle = stringResource(Res.string.battery_follow_subtitle),
                onLongPress = onFollowLongPress,
            )
        }
    }
}

@Composable
private fun BatteryInfoPage(title: String, content: String, onBack: () -> Unit) {
    Scaffold(
        topBar = { ScreenTopBar(title = title, onNavigateBack = onBack) },
    ) { padding ->
        Column(
            Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(22.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Text(title, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
            Text(content, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun BatteryFollowCard(title: String, subtitle: String, onLongPress: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 20.dp)
            .pointerInput(Unit) { detectTapGestures(onLongPress = { onLongPress() }) },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
            Text(title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
            Text(subtitle, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Image(
            painter = painterResource(Res.drawable.battery_follow_qr),
            contentDescription = subtitle,
            modifier = Modifier.size(76.dp),
        )
    }
}

@Composable
private fun BatteryHomeLink(title: String, subtitle: String, onClick: () -> Unit, divider: Boolean = true) {
    Column(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 24.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(vertical = 20.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                Text(title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
                Text(subtitle, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Text("›", style = MaterialTheme.typography.headlineMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (divider) Spacer(Modifier.fillMaxWidth().height(1.dp).background(MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)))
    }
}

@Composable
private fun BatteryReportScreen(
    history: List<BatteryHistoryRow>,
    loaded: Boolean,
    failed: Boolean,
    brand: String?,
    onBack: () -> Unit,
    onMeasure: () -> Unit,
    onOpen: (BatteryHistoryRow) -> Unit,
    onRank: () -> Unit,
    onReports: () -> Unit,
    onUpdate: () -> Unit,
) {
    Scaffold(
        topBar = { ScreenTopBar(title = stringResource(Res.string.battery_title), onNavigateBack = onBack) },
        bottomBar = {
            BatteryBottomBar(
                selected = BatteryBarItem.REPORTS,
                onUpdate = onUpdate,
                onReports = onReports,
                onRanking = onRank,
            )
        },
    ) { padding ->
        Column(
            Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            val grouped = remember(history, brand) {
                groupReports(history.filter { brand == null || rowMatchesBrand(it, brand) })
            }
            if (brand != null) {
                Text(
                    text = brand,
                    modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                )
            }
            Text(
                text = stringResource(Res.string.battery_hint),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            OutlinedButton(onClick = onMeasure, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(Res.string.battery_pick))
            }
            when {
                grouped.isNotEmpty() -> grouped.forEach { (title, rows) ->
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            text = title,
                            modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp))
                                .background(androidx.compose.ui.graphics.Color(0xFFE5F6ED))
                                .padding(vertical = 12.dp, horizontal = 14.dp),
                            style = MaterialTheme.typography.titleMedium,
                            color = androidx.compose.ui.graphics.Color(0xFF10B76A),
                            fontWeight = FontWeight.SemiBold,
                            textAlign = TextAlign.Center,
                        )
                        rows.forEach { row -> MiniReportCard(row) { onOpen(row) } }
                    }
                }
                failed -> Text(stringResource(Res.string.battery_history_failed), color = MaterialTheme.colorScheme.error)
                !loaded -> Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
                else -> Text(stringResource(Res.string.battery_history_empty), color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun MiniReportCard(row: BatteryHistoryRow, onClick: () -> Unit) {
    val green = androidx.compose.ui.graphics.Color(0xFF8DCB20)
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(2.dp)).background(MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.48f))
            .clickable(onClick = onClick).padding(horizontal = 18.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Box(Modifier.size(10.dp).clip(CircleShape).background(green))
            Text(
                formatEpoch(row.log_capture_time),
                modifier = Modifier.weight(1f),
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                row.system_version.substringBefore('.').let { branch ->
                    val version = row.system_version.substringBeforeLast('.')
                    if (version.isBlank()) branch else version
                },
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            MiniMetric(formatPercent(row.healthPercent), stringResource(Res.string.battery_health), Modifier.weight(1f), true)
            MiniMetric(row.hardware_capacity.toString(), stringResource(Res.string.battery_hardware), Modifier.weight(1f), unit = "mAh")
            MiniMetric(row.cycle_count.toString(), stringResource(Res.string.battery_cycles), Modifier.weight(0.68f), unit = stringResource(Res.string.battery_cycle_unit), alignEnd = true)
        }
    }
}

@Composable
private fun MiniMetric(
    value: String,
    label: String,
    modifier: Modifier = Modifier,
    emphasized: Boolean = false,
    unit: String = "",
    alignEnd: Boolean = false,
) {
    Column(modifier, horizontalAlignment = if (alignEnd) Alignment.End else Alignment.Start, verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(value, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (unit.isNotBlank()) Text(unit, style = MaterialTheme.typography.bodySmall, maxLines = 1)
        }
        Text(label, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun RankingPage(
    ranking: BatteryRanking?,
    loaded: Boolean,
    failed: Boolean,
    noReport: Boolean,
    onBack: () -> Unit,
    onOpen: (BatteryHistoryRow) -> Unit,
    onRetry: () -> Unit,
    onUpdate: () -> Unit,
    onReports: () -> Unit,
) {
    Scaffold(
        topBar = { ScreenTopBar(title = stringResource(Res.string.battery_tab_ranking), onNavigateBack = onBack) },
        bottomBar = {
            BatteryBottomBar(BatteryBarItem.RANKING, onUpdate, onReports) { }
        },
    ) { padding ->
        RankingTab(
            ranking = ranking,
            loaded = loaded,
            failed = failed,
            noReport = noReport,
            onOpen = onOpen,
            onRetry = onRetry,
            modifier = Modifier.fillMaxSize().padding(padding),
        )
    }
}

@Composable
private fun BatteryBottomBar(
    selected: BatteryBarItem,
    onUpdate: () -> Unit,
    onReports: () -> Unit,
    onRanking: () -> Unit,
) {
    val foreground = MaterialTheme.colorScheme.onSurface
    Row(
        Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surface).padding(horizontal = 10.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.SpaceEvenly,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        BatteryBarItemView(FlGlyphs.refresh, stringResource(Res.string.battery_update), selected == BatteryBarItem.UPDATE, foreground, onUpdate)
        BatteryBarItemView(FlGlyphs.logs, stringResource(Res.string.battery_tab_reports), selected == BatteryBarItem.REPORTS, foreground, onReports)
        BatteryBarItemView(FlGlyphs.lock, stringResource(Res.string.battery_tab_ranking), selected == BatteryBarItem.RANKING, foreground, onRanking)
    }
}

@Composable
private fun BatteryBarItemView(glyph: FlGlyph, label: String, selected: Boolean, color: androidx.compose.ui.graphics.Color, onClick: () -> Unit) {
    Row(
        Modifier.clip(RoundedCornerShape(8.dp)).clickable(onClick = onClick).padding(horizontal = 8.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        FlGlyphIcon(glyph = glyph, size = 19.dp, tint = color)
        Text(label, style = MaterialTheme.typography.titleSmall, color = color, fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal, maxLines = 1)
    }
}

@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
private fun BatteryHistorySheet(
    history: List<BatteryHistoryRow>,
    loaded: Boolean,
    failed: Boolean,
    onDismiss: () -> Unit,
    onOpen: (BatteryHistoryRow) -> Unit,
) {
    val groups = remember(history) { groupReports(history) }
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
        containerColor = MaterialTheme.colorScheme.surface,
    ) {
        Column(
            Modifier.fillMaxWidth().heightIn(max = 680.dp).verticalScroll(rememberScrollState())
                .padding(horizontal = 18.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            groups.forEach { (title, rows) ->
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        title,
                        modifier = Modifier.fillMaxWidth().background(androidx.compose.ui.graphics.Color(0xFFE5F6ED)).padding(vertical = 12.dp),
                        textAlign = TextAlign.Center,
                        style = MaterialTheme.typography.titleMedium,
                        color = androidx.compose.ui.graphics.Color(0xFF10B76A),
                        fontWeight = FontWeight.SemiBold,
                    )
                    rows.forEach { row -> MiniReportCard(row) { onOpen(row) } }
                }
            }
            if (groups.isEmpty()) {
                Text(
                    text = when { failed -> stringResource(Res.string.battery_history_failed); loaded -> stringResource(Res.string.battery_history_empty); else -> stringResource(Res.string.battery_loading) },
                    modifier = Modifier.fillMaxWidth().padding(vertical = 36.dp),
                    textAlign = TextAlign.Center,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun RankingUnlockDialog(onDismiss: () -> Unit, onUnlock: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(Res.string.battery_rank_unlock_title), textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth()) },
        text = { Text(stringResource(Res.string.battery_rank_unlock_message), textAlign = TextAlign.Center) },
        confirmButton = { TextButton(onClick = onUnlock) { Text(stringResource(Res.string.battery_watch_ad)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(Res.string.battery_cancel)) } },
        shape = RoundedCornerShape(22.dp),
    )
}

@Composable
private fun SimpleInfoDialog(title: String, message: String, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { Text(message) },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(Res.string.battery_close)) } },
    )
}

@Composable
private fun TabButton(
    label: String,
    selected: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val primary = MaterialTheme.colorScheme.primary
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    Column(
        modifier = modifier
            .clickable(onClick = onClick)
            .padding(vertical = 10.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(7.dp),
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.titleSmall,
            color = if (selected) primary else muted,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
        )
        Box(
            modifier = Modifier
                .fillMaxWidth(0.56f)
                .height(3.dp)
                .clip(CircleShape)
                .background(if (selected) primary else MaterialTheme.colorScheme.surface),
        )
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
            .padding(horizontal = 20.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(
            text = stringResource(Res.string.battery_hint),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        OutlinedButton(onClick = onMeasure, enabled = !parsing && !uploading) {
            Text(
                if (uploading) stringResource(Res.string.battery_uploading)
                else if (parsing) stringResource(Res.string.battery_parsing)
                else stringResource(Res.string.battery_pick),
            )
        }
        if (failed && groups.isNotEmpty()) {
            Text(
                text = stringResource(Res.string.battery_history_failed),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
            )
        }
        when {
            groups.isNotEmpty() -> groups.forEach { (title, rows) ->
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = title,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f))
                            .padding(vertical = 12.dp, horizontal = 14.dp),
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.primary,
                        fontWeight = FontWeight.SemiBold,
                        textAlign = TextAlign.Center,
                    )
                    rows.forEach { row -> ReportCard(row) { onOpen(row) } }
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
    val scheme = MaterialTheme.colorScheme
    val cycleUnit = stringResource(Res.string.battery_cycle_unit)
    Card(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick),
        shape = RoundedCornerShape(10.dp),
        colors = CardDefaults.cardColors(containerColor = scheme.surfaceContainerHighest.copy(alpha = 0.72f)),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Box(
                    Modifier.size(7.dp).clip(CircleShape).background(scheme.primary),
                )
                Text(
                    text = formatEpoch(row.log_capture_time),
                    modifier = Modifier.weight(1f),
                    style = MaterialTheme.typography.bodyMedium,
                    color = scheme.onSurfaceVariant,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.weight(0.12f))
                Text(
                    text = row.system_version,
                    style = MaterialTheme.typography.bodyMedium,
                    color = scheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                CardMetric(
                    stringResource(Res.string.battery_health),
                    formatPercent(row.healthPercent),
                    Modifier.weight(1f),
                    emphasized = true,
                )
                CardMetric(
                    stringResource(Res.string.battery_hardware),
                    row.hardware_capacity.toString(),
                    Modifier.weight(1f),
                    unit = "mAh",
                )
                CardMetric(
                    stringResource(Res.string.battery_cycles),
                    row.cycle_count.toString(),
                    Modifier.weight(1f),
                    unit = cycleUnit,
                    alignEnd = true,
                )
            }
        }
    }
}

@Composable
private fun CardMetric(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
    emphasized: Boolean = false,
    alignEnd: Boolean = false,
    unit: String = "",
) {
    Column(
        modifier = modifier,
        horizontalAlignment = if (alignEnd) Alignment.End else Alignment.Start,
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Row(
            verticalAlignment = Alignment.Bottom,
            horizontalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            Text(
                text = value,
                style = if (emphasized) MaterialTheme.typography.titleLarge else MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis,
            )
            if (unit.isNotBlank()) {
                Text(
                    text = unit,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                )
            }
        }
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis,
        )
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
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        when {
            ranking != null -> {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.42f))
                        .padding(horizontal = 18.dp, vertical = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    Text(
                        text = stringResource(Res.string.battery_rank_found, ranking.total),
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        text = stringResource(
                            Res.string.battery_rank_compare,
                            formatPercent(ranking.average_health),
                            formatPercent(ranking.my_health),
                        ),
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        text = stringResource(
                            Res.string.battery_rank_position,
                            ranking.rank,
                            formatPercent(ranking.beat_percent),
                        ),
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                }
                Text(
                    text = stringResource(Res.string.battery_rank_recent, ranking.recent.size),
                    modifier = Modifier.padding(start = 4.dp, top = 2.dp),
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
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
private fun BatteryReportDetail(
    row: BatteryHistoryRow,
    onNavigateBack: () -> Unit,
    bottomContent: @Composable () -> Unit,
) {
    val design = row.design_capacity
    val notReported = stringResource(Res.string.battery_detail_not_reported)
    val wearEstimateNote = stringResource(Res.string.battery_detail_wear_estimate)
    Scaffold(
        topBar = {
            ScreenTopBar(
                title = stringResource(Res.string.battery_report_title),
                onNavigateBack = onNavigateBack,
            )
        },
        bottomBar = bottomContent,
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .background(MaterialTheme.colorScheme.background),
            verticalArrangement = Arrangement.spacedBy(0.dp),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Column(
                    modifier = Modifier
                        .weight(2.1f)
                        .clip(RoundedCornerShape(8.dp))
                        .background(MaterialTheme.colorScheme.surface)
                        .padding(horizontal = 18.dp, vertical = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(3.dp),
                ) {
                    Text(
                        text = row.system_version,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = modelLabel(row),
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = formatEpoch(row.log_capture_time),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Column(
                    modifier = Modifier
                        .weight(0.9f)
                        .clip(RoundedCornerShape(8.dp))
                        .background(MaterialTheme.colorScheme.surface)
                        .padding(horizontal = 14.dp, vertical = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(3.dp),
                ) {
                    FlGlyphIcon(
                        glyph = FlGlyphs.battery,
                        size = 24.dp,
                        tint = MaterialTheme.colorScheme.primary,
                    )
                    Text(
                        text = design.toString(),
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = stringResource(Res.string.battery_design),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(20.dp),
            ) {
                Column(Modifier.weight(1f).padding(end = 8.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                    Text(stringResource(Res.string.battery_hardware), style = MaterialTheme.typography.titleMedium)
                    Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            row.hardware_capacity.toString(),
                            style = MaterialTheme.typography.headlineSmall,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(percentOf(row.hardware_capacity, design), style = MaterialTheme.typography.bodyMedium)
                    }
                    Text(
                        stringResource(Res.string.battery_note_capacity),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Column(Modifier.weight(1f).padding(start = 8.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                    Text(stringResource(Res.string.battery_charging_cycles), style = MaterialTheme.typography.titleMedium)
                    Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                        Text(
                            row.cycle_count.toString(),
                            style = MaterialTheme.typography.headlineSmall,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(stringResource(Res.string.battery_cycle_unit), style = MaterialTheme.typography.bodyMedium)
                    }
                    Text(
                        stringResource(Res.string.battery_note_ranking),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 16.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                    CapacityColumn(
                        label = stringResource(Res.string.battery_estimated),
                        value = row.estimated_battery_capacity,
                        design = design,
                        modifier = Modifier.weight(1f),
                    )
                    CapacityColumn(
                        label = stringResource(Res.string.battery_last_learned),
                        value = row.last_learned_battery_capacity,
                        design = design,
                        modifier = Modifier.weight(1f),
                    )
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                    CapacityColumn(
                        label = stringResource(Res.string.battery_min_learned),
                        value = row.min_learned_battery_capacity,
                        design = design,
                        modifier = Modifier.weight(1f),
                    )
                    CapacityColumn(
                        label = stringResource(Res.string.battery_max_learned),
                        value = row.max_learned_battery_capacity,
                        design = design,
                        modifier = Modifier.weight(1f),
                    )
                }
            }

            Spacer(
                Modifier
                    .fillMaxWidth()
                    .padding(top = 8.dp)
                    .height(12.dp)
                    .background(MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.55f)),
            )

            Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp)) {
                DetailRow(stringResource(Res.string.battery_detail_brand), row.phone_brand)
                DetailRow(stringResource(Res.string.battery_detail_model), row.nickname)
                DetailRow(stringResource(Res.string.battery_detail_system), row.system_version)
                DetailRow(stringResource(Res.string.battery_health), formatPercent(row.healthPercent))
                DetailRow(stringResource(Res.string.battery_log_time), formatEpoch(row.log_capture_time))
                DetailRow(
                    stringResource(Res.string.battery_detail_screen),
                    row.screen_vendor.ifBlank { notReported },
                    secondary = row.screen_size,
                    glyph = FlGlyphs.display,
                )
                DetailRow(
                    stringResource(Res.string.battery_detail_memory),
                    hardwareLabel(row.memory_size_gb, row.memory_vendor).ifBlank { notReported },
                    glyph = FlGlyphs.memory,
                )
                DetailRow(
                    stringResource(Res.string.battery_detail_storage),
                    row.storage_size_gb.takeIf { it > 0 }?.let { "${it}GB" } ?: notReported,
                    secondary = listOf(row.storage_vendor, row.storage_model).filter { it.isNotBlank() }.joinToString("，"),
                    glyph = FlGlyphs.dns,
                )
                DetailRow(
                    stringResource(Res.string.battery_detail_wear),
                    row.storage_health_a.takeIf { it.isNotBlank() }?.let { "A $it" } ?: wearEstimateNote,
                    secondary = row.storage_health_b.takeIf { it.isNotBlank() }?.let { "B $it" }.orEmpty(),
                    glyph = FlGlyphs.battery,
                )
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.42f))
                    .padding(horizontal = 20.dp, vertical = 16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = stringResource(Res.string.battery_notes_title),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    text = stringResource(Res.string.battery_note_health),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun CapacityColumn(label: String, value: Int, design: Int, modifier: Modifier = Modifier) {
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(7.dp)) {
        Text(
            text = label,
            style = MaterialTheme.typography.titleMedium,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(
                text = value.toString(),
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis,
            )
            Text(text = percentOf(value, design), style = MaterialTheme.typography.bodyMedium, maxLines = 1)
        }
        Text(
            text = "$value mAh",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun DetailRow(label: String, value: String, secondary: String = "", glyph: FlGlyph = FlGlyphs.proxies) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 13.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        FlGlyphIcon(
            glyph = glyph,
            modifier = Modifier.size(20.dp),
            tint = MaterialTheme.colorScheme.primary,
        )
        Text(text = label, modifier = Modifier.weight(0.8f), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
        Column(modifier = Modifier.weight(1.2f), horizontalAlignment = Alignment.End) {
            Text(
                text = value,
                style = MaterialTheme.typography.bodyLarge,
                textAlign = TextAlign.End,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            if (secondary.isNotBlank()) {
                Text(
                    text = secondary,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.End,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

/** 按「品牌 + 机型代号」分组，最新一份在最前的组排最上面；组头形如 `Xiaomi shennong (10)`。 */
private fun groupReports(rows: List<BatteryHistoryRow>): List<Pair<String, List<BatteryHistoryRow>>> =
    rows.groupBy { row ->
        val brand = row.phone_brand.trim().lowercase()
        val normalizedBrand = when {
            brand.contains("redmi") || brand.contains("红米") -> "红米"
            brand.contains("xiaomi") || brand.contains("小米") -> "小米"
            brand.contains("vivo") -> "vivo"
            brand.contains("honor") || brand.contains("荣耀") -> "荣耀"
            brand.contains("nubia") || brand.contains("努比亚") -> "努比亚"
            brand.contains("samsung") || brand.contains("三星") -> "三星"
            else -> row.phone_brand.trim()
        }
        normalizedBrand to row.nickname.trim()
    }
        .map { (key, value) ->
            val model = value.firstOrNull()?.market_name?.trim().orEmpty().ifBlank { key.second }
            val label = listOf(key.first, model).filter { it.isNotEmpty() }.joinToString(" ")
            "$label (${value.size})" to value.sortedByDescending { it.log_capture_time }
        }
        .sortedByDescending { it.second.firstOrNull()?.log_capture_time ?: 0L }

private fun batteryExampleRows(brand: String): List<BatteryHistoryRow> {
    val normalized = brand.lowercase()
    val values = when {
        normalized == "xiaomi" -> Triple("Xiaomi", "Xiaomi 17", 7000)
        normalized == "vivo" -> Triple("vivo", "vivo X200", 6000)
        normalized == "honor" -> Triple("Honor", "荣耀 Magic8", 7000)
        normalized == "redmagic" -> Triple("nubia", "RedMagic 10 Pro", 7050)
        normalized == "samsung" -> Triple("Samsung", "Galaxy S25 Ultra", 5000)
        else -> return emptyList()
    }
    val (phoneBrand, model, design) = values
    return listOf(
        BatteryHistoryRow(
            log_capture_time = 1761914598L,
            estimated_battery_capacity = design,
            last_learned_battery_capacity = (design * 0.97).toInt(),
            min_learned_battery_capacity = (design * 0.97).toInt(),
            max_learned_battery_capacity = (design * 0.97).toInt(),
            phone_brand = phoneBrand,
            nickname = model,
            market_name = model,
            system_version = "OS3.0.25.0.WPCCNXM",
            design_capacity = design,
            cycle_count = 16,
            hardware_capacity = (design * 0.97).toInt(),
        ),
    )
}

private fun rowMatchesBrand(row: BatteryHistoryRow, brand: String): Boolean {
    val value = "${row.phone_brand} ${row.nickname} ${row.market_name}".lowercase()
    return when (brand.lowercase()) {
        "xiaomi" -> value.contains("xiaomi") || value.contains("小米")
        "redmagic" -> value.contains("redmagic") || value.contains("红魔") || value.contains("nubia")
        "redmi" -> value.contains("redmi") || value.contains("红米")
        "vivo" -> value.contains("vivo") || value.contains("iqoo")
        "honor" -> value.contains("honor") || value.contains("荣耀")
        "nubia" -> value.contains("nubia") || value.contains("努比亚")
        "samsung" -> value.contains("samsung") || value.contains("三星")
        else -> value.contains(brand.lowercase())
    }
}

private fun modelLabel(row: BatteryHistoryRow): String {
    val model = row.market_name.trim().ifBlank { row.nickname.trim() }
    return listOf(row.phone_brand.trim(), model).filter { it.isNotEmpty() }.joinToString(" ")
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
    val rounded = kotlin.math.round(value * 100.0) / 100.0
    return "$rounded%"
}

private fun percentOf(value: Int, design: Int): String =
    if (design > 0) formatPercent(value * 100.0 / design) else ""

private fun hardwareLabel(sizeGb: Int, vendor: String): String = buildList {
    if (sizeGb > 0) add("${sizeGb}GB")
    if (vendor.isNotBlank()) add(vendor)
}.joinToString("，")