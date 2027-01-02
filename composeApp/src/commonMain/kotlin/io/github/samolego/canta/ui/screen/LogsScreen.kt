package io.github.samolego.canta.ui.screen

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import org.jetbrains.compose.resources.stringResource
import androidx.compose.ui.unit.dp
import io.github.samolego.canta.core.CantaPlatform
import io.github.samolego.canta.generated.resources.Res
import io.github.samolego.canta.generated.resources.cancel
import io.github.samolego.canta.generated.resources.copy_logs
import io.github.samolego.canta.generated.resources.delete
import io.github.samolego.canta.generated.resources.log_copied
import io.github.samolego.canta.generated.resources.logs
import io.github.samolego.canta.generated.resources.logs_clear
import io.github.samolego.canta.generated.resources.logs_clear_confirm_body
import io.github.samolego.canta.generated.resources.logs_cleared
import io.github.samolego.canta.generated.resources.logs_filter_all
import io.github.samolego.canta.generated.resources.logs_filter_all_channels
import io.github.samolego.canta.generated.resources.logs_filter_update
import io.github.samolego.canta.generated.resources.logs_filter_update_empty
import io.github.samolego.canta.generated.resources.logs_route_filter
import io.github.samolego.canta.generated.resources.logs_route_filter_empty
import io.github.samolego.canta.ui.component.ScreenTopBar
import io.github.samolego.canta.util.LogUtils

/** 安装链路里的渠道名；和 AndroidCantaPlatform 里写的日志前缀一致，日志页按它筛。 */
private val UPDATE_CHANNELS = listOf(
    "Shizuku·临时目录（推送）",
    "Shizuku·临时目录",
    "Shizuku·应用目录",
    "Shizuku·下载目录",
    "root",
)

/** 一条日志算不算落在 [channel] 上：渠道名后面跟空格（`X 装不上`）或冒号（`root：…`）。 */
private fun isInChannel(message: String, channel: String): Boolean =
    message.startsWith("$channel ") || message.startsWith("$channel：")

/** 安装过程筛选：仅保留实际安装调用及其结果、耗时和成功通道。 */
private fun isInstallLog(entry: LogUtils.LogEntry): Boolean =
    entry.tag.startsWith(LogUtils.UPDATE_TAG) && listOf(
        "开始安装", "开始自动安装", "安装阶段：", "开始尝试安装通道：", "安装成功", "装上了：", "走 ", "没装上", "交给系统安装器：",
        "pm 说失败，但包已经被替换了", "Shizuku·", "root：", "Shizuku 没在运行", "运行时没就绪",
    ).any(entry.message::contains)

/**
 * 落盘的「上次」行是否属于当前要删的分类。行格式 `epoch|LEVEL|tag|message`，
 * 见 `UpdateLogFile.android.kt`，判定口径与内存里的一致。
 */
private fun isDroppedPersistedLine(
    line: String,
    onlyUpdate: Boolean,
    onlyRoute: Boolean,
    onlyInstall: Boolean,
    channel: String?,
): Boolean {
    if (onlyRoute) return false
    if (onlyInstall) {
        val parts = line.split('|', limit = 4)
        return parts.size < 4 || !isInstallLog(LogUtils.LogEntry(
            level = LogUtils.LogLevel.INFO,
            tag = parts[2],
            message = parts[3].replace("\\n", "\n"),
            timestamp = parts[0].toLongOrNull() ?: 0L,
        ))
    }
    // 「全部」连落盘的更新历史一起删；「路线」从不落盘，也就没有它的行。
    if (!onlyUpdate) return true
    val parts = line.split('|', limit = 4)
    val tag = parts.getOrNull(2).orEmpty()
    val message = parts.getOrNull(3).orEmpty()
    return tag.startsWith(LogUtils.UPDATE_TAG) && (channel == null || isInChannel(message, channel))
}

@Composable
fun LogsScreen(
    platform: CantaPlatform,
    onNavigateBack: () -> Unit,
) {
    // 订阅而不是一次性读：日志是任意线程写进来的（见 LogUtils），这里跟着重画；同时也是
    // 修「后台线程写日志、主线程正在重组」那条 snapshot 崩溃的地方——StateFlow 不参与快照系统。
    val logs by LogUtils.logs.collectAsStateWithLifecycle()
    val logsCopiedText = stringResource(Res.string.log_copied)

    // 「更新」只看这一条链路（检查 → 下载 → 安装）：它横跨 UpdateCenter 与 AndroidCantaPlatform，
    // 平时混在设备/包列表那几千行里，事后找不到「哪条通道报了错、最后又是怎么装上的」。
    var onlyUpdate by remember { mutableStateOf(false) }
    var onlyInstall by remember { mutableStateOf(false) }
    /**
     * 「路线」只看选源那几行：方案 / 推荐 / 包分数 / 机场目录 / 更新包各自最后走了哪条
     * （图床 → Pages → raw → 磁盘 / 随包）。见 `LogUtils.ROUTE_TAG`。
     */
    var onlyRoute by remember { mutableStateOf(false) }
    /** 「更新」下再按渠道筛；null = 全部渠道。切「全部」或重选「更新」时清掉。 */
    var selectedChannel by remember { mutableStateOf<String?>(null) }
    // 上一次运行落盘的那一份（tag 带 `·上次`）：装成功时进程会被换掉，本次的内存日志到不了这里。
    var persisted by remember { mutableStateOf<List<LogUtils.LogEntry>>(emptyList()) }
    LaunchedEffect(Unit) { persisted = LogUtils.persistedUpdateEntries() }
    val shown = remember(logs, onlyUpdate, onlyInstall, onlyRoute, persisted, selectedChannel) {
        val base = when {
            onlyInstall -> persisted.filter(::isInstallLog) + logs.filter(::isInstallLog)
            onlyUpdate -> persisted + logs.filter { it.tag.startsWith(LogUtils.UPDATE_TAG) }
            onlyRoute -> logs.filter { it.tag.startsWith(LogUtils.ROUTE_TAG) }
            else -> logs
        }
        val channel = selectedChannel
        if (onlyUpdate && channel != null) base.filter { isInChannel(it.message, channel) } else base
    }

    // 删除的判定和筛选是同一套：界面上看着哪一屏，删掉的就是哪一屏。
    // 「更新」分类里的 `·上次` 行 tag 是 `Update·上次`，startsWith 同样命中。
    val inScope: (LogUtils.LogEntry) -> Boolean = { entry ->
        val channel = selectedChannel
        when {
            onlyInstall -> isInstallLog(entry)
            onlyUpdate -> entry.tag.startsWith(LogUtils.UPDATE_TAG) &&
                (channel == null || isInChannel(entry.message, channel))
            onlyRoute -> entry.tag.startsWith(LogUtils.ROUTE_TAG)
            else -> true
        }
    }
    var confirmClear by remember { mutableStateOf(false) }
    // 「全部」连落盘的更新历史一起删，但那批不在 [shown] 里（只有「更新」分类才读出来），计数单独补。
    val clearCount = shown.count(inScope) + if (!onlyUpdate && !onlyInstall && !onlyRoute) persisted.size else 0

    Scaffold(
        topBar = {
            Column {
                ScreenTopBar(
                    onNavigateBack = onNavigateBack,
                    title = stringResource(Res.string.logs),
                    actions = {
                        IconButton(onClick = { confirmClear = true }) {
                            Icon(
                                Icons.Default.Delete,
                                contentDescription = stringResource(Res.string.logs_clear),
                            )
                        }
                    },
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = 8.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    FilterChip(
                        selected = !onlyUpdate && !onlyInstall && !onlyRoute,
                        onClick = {
                            onlyUpdate = false
                            onlyInstall = false
                            onlyRoute = false
                            selectedChannel = null
                        },
                        label = { Text(stringResource(Res.string.logs_filter_all)) },
                    )
                    FilterChip(
                        selected = onlyUpdate,
                        onClick = {
                            onlyUpdate = true
                            onlyInstall = false
                            onlyRoute = false
                            selectedChannel = null
                        },
                        label = { Text(stringResource(Res.string.logs_filter_update)) },
                    )
                    FilterChip(
                        selected = onlyInstall,
                        onClick = {
                            onlyUpdate = false
                            onlyInstall = true
                            onlyRoute = false
                            selectedChannel = null
                        },
                        label = { Text("更新安装") },
                    )
                    FilterChip(
                        selected = onlyRoute,
                        onClick = {
                            onlyUpdate = false
                            onlyInstall = false
                            onlyRoute = true
                            selectedChannel = null
                        },
                        label = { Text(stringResource(Res.string.logs_route_filter)) },
                    )
                }
                // 只在「更新」下按渠道筛：安装失败是每条渠道各写一条（`X 装不上：…` / `root：…`），
                // 点哪个渠道就只留哪条，方便定位是哪条通道翻车。
                if (onlyUpdate) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState())
                            .padding(horizontal = 8.dp, vertical = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        FilterChip(
                            selected = selectedChannel == null,
                            onClick = { selectedChannel = null },
                            label = { Text(stringResource(Res.string.logs_filter_all_channels)) },
                        )
                        UPDATE_CHANNELS.forEach { channel ->
                            FilterChip(
                                selected = selectedChannel == channel,
                                onClick = { selectedChannel = channel },
                                label = { Text(channel) },
                            )
                        }
                    }
                }
            }
        },
        floatingActionButton = {
            FloatingActionButton(
                onClick = {
                    platform.copyToClipboard(shown.joinToString("\n") { it.format() })
                    platform.showMessage(logsCopiedText)
                }
            ) {
                Icon(
                    Icons.Default.ContentCopy,
                    contentDescription = stringResource(Res.string.copy_logs)
                )
            }
        }
    ) { padding ->
        LazyColumn(modifier = Modifier.fillMaxSize().padding(padding)) {
            if (shown.isEmpty() && (onlyUpdate || onlyInstall || onlyRoute)) {
                item {
                    Text(
                        text = stringResource(
                            if (onlyRoute) Res.string.logs_route_filter_empty
                            else Res.string.logs_filter_update_empty
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(16.dp),
                    )
                }
            }
            // 序号进 key：同一毫秒同一 tag 的两行在旧写法里会撞 key，LazyColumn 会直接抛。
            itemsIndexed(shown, key = { index, entry -> "$index:${entry.timestamp}:${entry.tag}" }) { _, logEntry ->
                LogEntryChip(logEntry, platform)
            }
        }
    }

    // 按分类删：确认框里的数字就是即将被删掉的行数（含「全部」时那份落盘的更新历史）。
    if (confirmClear) {
        val confirmBody = stringResource(Res.string.logs_clear_confirm_body, clearCount)
        val clearedText = stringResource(Res.string.logs_cleared, clearCount)
        AlertDialog(
            onDismissRequest = { confirmClear = false },
            title = { Text(stringResource(Res.string.logs_clear)) },
            text = { Text(confirmBody) },
            confirmButton = {
                TextButton(
                    onClick = {
                        LogUtils.clear(
                            predicate = inScope,
                            keepPersisted = { line ->
                                !isDroppedPersistedLine(line, onlyUpdate, onlyRoute, onlyInstall, selectedChannel)
                            },
                        )
                        // 落盘那份删完，界面上的「上次」列表也得跟着掉，否则切分类才刷新。
                        persisted = persisted.filterNot(inScope)
                        confirmClear = false
                        platform.showMessage(clearedText)
                    }
                ) {
                    Text(stringResource(Res.string.delete))
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmClear = false }) {
                    Text(stringResource(Res.string.cancel))
                }
            },
        )
    }
}

@Composable
private fun LogEntryChip(logEntry: LogUtils.LogEntry, platform: CantaPlatform) {
    var expanded by remember { mutableStateOf(false) }
    val logCopiedText = stringResource(Res.string.log_copied)

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 8.dp)
            .padding(horizontal = 8.dp)
            .combinedClickable(
                onClick = { expanded = !expanded },
                onLongClick = {
                    platform.copyToClipboard(logEntry.format())
                    platform.showMessage(logCopiedText)
                }
            ),
        color = logEntry.level.color.copy(alpha = 0.2f),
        shape = RoundedCornerShape(8.dp)
    ) {
        Column(modifier = Modifier.padding(8.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = "${logEntry.level} ${logEntry.tag}",
                    style = MaterialTheme.typography.bodyMedium
                )
                Text(
                    text = logEntry.getFormattedTime(),
                    style = MaterialTheme.typography.bodySmall
                )
            }

            AnimatedVisibility(visible = expanded) {
                Text(
                    text = logEntry.message,
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(top = 4.dp)
                )
            }
        }
    }
}
