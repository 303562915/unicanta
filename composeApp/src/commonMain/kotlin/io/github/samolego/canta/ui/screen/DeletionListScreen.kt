package io.github.samolego.canta.ui.screen

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.samolego.canta.core.CantaPlatform
import io.github.samolego.canta.data.app.BackupApp
import io.github.samolego.canta.data.app.BackupTime
import io.github.samolego.canta.data.app.DeletionBackup
import io.github.samolego.canta.data.app.DeletionBackupExport
import io.github.samolego.canta.data.app.DeletionListStore
import io.github.samolego.canta.data.app.DeletionSnapshot
import io.github.samolego.canta.data.app.ImportedBackup
import io.github.samolego.canta.data.history.OperationKind
import io.github.samolego.canta.data.history.RestoreMode
import io.github.samolego.canta.data.community.PlanRepository
import io.github.samolego.canta.generated.resources.Res
import io.github.samolego.canta.generated.resources.cancel
import io.github.samolego.canta.ui.component.AppCardCorner
import io.github.samolego.canta.ui.component.AppCardInset
import io.github.samolego.canta.ui.component.CantaDialog
import io.github.samolego.canta.ui.component.ScreenTopBar
import io.github.samolego.canta.ui.fl.FlBarButton
import io.github.samolego.canta.ui.fl.FlGlyphIcon
import io.github.samolego.canta.ui.fl.FlGlyphs
import io.github.samolego.canta.ui.fl.FlSurfaceLevel
import io.github.samolego.canta.ui.fl.FlText
import io.github.samolego.canta.ui.fl.colorOf
import io.github.samolego.canta.ui.dialog.RestoreExportDialog
import io.github.samolego.canta.util.DeviceProfile
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource

/**
 * 「卸载记录」页：**点备份**，然后看一份份备份。
 *
 * 页面从上到下三段：
 *  1. 顶上一个「备份」按钮 —— 点了就用**此刻**的两份名单（卸载名单 + 冻结名单）存一份，
 *     名字默认就是点的那个时间，之后可以改。
 *  2. 备份列表 —— 每行一份，点开是详情（那条分隔线下面铺开每个包）。
 *  3. 详情里的「恢复这一份」—— 照这份备份把包装回来 / 把停用的启用回来。
 *
 * 导入、分享、重命名、删除都在触手可及的位置；导入的备份和本机做的备份在列表里长得一样，
 * 只是多一行「导入」。
 */
@Composable
fun DeletionListScreen(
    deletionList: DeletionListStore,
    platform: CantaPlatform,
    onNavigateBack: () -> Unit,
    /** 装回 / 启用一个包，返回成功的条数（走应用列表那条路，不在这里另写一套）。 */
    onRestore: suspend (packageName: String, kind: OperationKind) -> Int = { _, _ -> 0 },
    /** 现在这一刻本机的两份名单（卸载名单 / 冻结名单）：备份按钮用它，只用来做备份，不落盘。 */
    currentSnapshot: suspend () -> DeletionSnapshot =
        suspend { DeletionSnapshot() },
    /** 这台手机型号 / ROM 一句话，备份时记进文件。 */
    deviceLabel: suspend () -> String = { "" },
    /**
     * 生成恢复脚本：删掉的包还在系统分区里，`install-existing` 能把标记取消，但那条命令只能在
     * 电脑上通过 adb 打，所以这里生成一个批处理发出去，双击就跑。
     * [RestoreMode.REMOVED] 按记录恢复，[RestoreMode.ALL] 不看记录、一键恢复全部已卸载的包。
     */
    onExportRestoreScript: (RestoreMode) -> Unit = {},
    /** 同步云端用：读写云端那份卸载记录、带身份凭据。null = 没接（测试/网页版），开关不显示。 */
    repository: PlanRepository? = null,
    /** 这台手机的身份证号；[repository.deletionSync] 用它证明"是我本人在同步"。 */
    owner: String = "",
    /** 身份证号对应的凭据；空串时后端拒绝写，开关点下去会提示失败。 */
    token: String = "",
    /**
     * 这台手机是谁（机型 / ROM / 版本）。同步时一起传上去，别人点进这份记录才按**这台机**的
     * 规则算安全标记；拿不到就照旧只算全机型规则。
     */
    deviceProfile: suspend () -> DeviceProfile? = { null },
) {
    val backups by deletionList.backups.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()

    /** 点开的那一份：非空就把它那条铺开，旁边给「恢复这一份」。 */
    var expanded by remember { mutableStateOf<String?>(null) }
    /** 详情里的包列表是否全部铺开：默认只放前几个，一长串包名不该一次挤满屏。 */
    var allPackages by remember { mutableStateOf(false) }
    /** 正在恢复的那一份；带进度（done / total）。 */
    var working by remember { mutableStateOf<Restoring?>(null) }
    var pendingImport by remember { mutableStateOf<ImportedBackup?>(null) }
    var renameTarget by remember { mutableStateOf<DeletionBackup?>(null) }
    var deleteTarget by remember { mutableStateOf<DeletionBackup?>(null) }
    var exportTarget by remember { mutableStateOf<DeletionBackup?>(null) }
    var lastExport by remember { mutableStateOf<DeletionBackupExport?>(null) }
    var snapshotSize by remember { mutableStateOf(0) }
    var busy by remember { mutableStateOf(false) }
    /** 云端那份现在是公开还是私密（开关的初始值）。 */
    var synced by remember { mutableStateOf(false) }
    /** 正在同步云端（开关点了之后等后端回话那一下）。 */
    var syncing by remember { mutableStateOf(false) }
    /** 「恢复脚本」那张小窗开着没有：它问的是导哪一份（按记录 / 全部）。 */
    var restoreDialogShown by remember { mutableStateOf(false) }
    /** 详情里点了「恢复这一份」/「应用到本机」之后等着确认的那一个动作。 */
    var pendingAction by remember { mutableStateOf<BackupAction?>(null) }

    LaunchedEffect(Unit) {
        deletionList.ensureReady()
        runCatching { currentSnapshot() }.getOrNull()?.let { snapshotSize = it.total }
    }
    // 进页读一次云端状态：本人能读到自己那份私密的，所以这里不区分公开/私密，只为对齐开关。
    LaunchedEffect(owner) {
        repository?.deletionGet(owner)?.let { synced = it.isPublic }
    }

    val toggleSync: (Boolean) -> Unit = { enabled ->
        scope.launch {
            syncing = true
            val snapshot = runCatching { currentSnapshot() }.getOrNull() ?: DeletionSnapshot()
            val ok = repository?.deletionSync(
                owner = owner,
                token = token,
                uninstall = snapshot.uninstall.map { it.packageName },
                frozen = snapshot.frozen.map { it.packageName },
                isPublic = enabled,
                // 设备信息失败不影响同步本身：拿不到就只传名单（老行为）。
                profile = runCatching { deviceProfile() }.getOrNull(),
            ) == true
            if (ok) {
                synced = enabled
                platform.showMessage(if (enabled) "已同步到云端，别人能在你的主页看到" else "已设为私密")
            } else {
                platform.showMessage("没同步上：${repository?.lastError ?: "检查网络或身份后再试"}")
            }
            syncing = false
        }
    }

    /**
     * 真正动手的那一步：确认框点了「恢复」/「应用」之后才走到这里。
     *
     * 两个动作都会改这台手机上装了什么、停用了什么，按错了要一个个装回来，所以按钮只负责
     * 把动作挂到 [pendingAction] 上，问过之后才执行。
     */
    fun startAction(action: BackupAction) {
        if (working != null) return
        val backup = action.backup
        working = Restoring(id = backup.id, done = 0, total = backup.total)
        scope.launch {
            val result = when (action.kind) {
                BackupKind.RESTORE -> deletionList.restore(
                    backup = backup,
                    restore = { pkg, kind -> onRestore(pkg, kind) },
                    onProgress = { d, t -> working = Restoring(backup.id, d, t) },
                )
                BackupKind.APPLY -> deletionList.apply(
                    backup = backup,
                    apply = { pkg, kind -> onRestore(pkg, kind) },
                    onProgress = { d, t -> working = Restoring(backup.id, d, t) },
                )
            }
            working = null
            val verb = if (action.kind == BackupKind.RESTORE) "恢复" else "应用"
            val failedNote = if (result.failed.isEmpty()) {
                ""
            } else {
                "，${result.failed.size} 个没$verb（${result.failed.take(3).joinToString("、")}）"
            }
            platform.showMessage("${verb}完成：成功 ${result.succeeded} / ${result.total}$failedNote")
        }
    }

    Scaffold(
        topBar = {
            ScreenTopBar(
                title = "卸载记录",
                onNavigateBack = onNavigateBack,
                actions = {
                    // 恢复脚本：这一页记下的东西，除了在手机上装回来，还能生成一份在电脑上双击就跑的
                    // 批处理（删掉的包还在系统分区，`install-existing` 只能在电脑上打）。放在顶栏，
                    // 和「导入」并排——两个都是"把名单搬进搬出"，不该在列表里各占一行。
                    FlBarButton(
                        glyph = FlGlyphs.send,
                        contentDescription = "恢复脚本",
                        onClick = { restoreDialogShown = true },
                    )
                    // 导入：把别处那一份带进来，和本机做的备份并列排着。
                    FlBarButton(
                        glyph = FlGlyphs.importFile,
                        contentDescription = "导入备份",
                        onClick = {
                            scope.launch {
                                val text = platform.pickTextFile()
                                if (text == null) return@launch
                                val parsed = deletionList.parse(text)
                                if (parsed == null) {
                                    platform.showMessage("这份文件读不懂：要选备份出来的那份 JSON")
                                } else {
                                    pendingImport = parsed
                                }
                            }
                        },
                    )
                    // 同步云端：把此刻的卸载名单 + 冻结名单同步成云端一份，默认关（私密）。
                    // 点一下激活/关闭，激活时图标高亮；弹 toast 说结果。
                    if (repository != null) {
                        FlBarButton(
                            glyph = FlGlyphs.cloudDownload,
                            contentDescription = if (synced) "已同步云端" else "同步到云端",
                            selected = synced,
                            onClick = { if (!syncing) toggleSync(!synced) },
                        )
                    }
                },
            )
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(top = 6.dp, bottom = 28.dp),
        ) {
            BackupButton(
                subtitle = if (snapshotSize > 0) {
                    "这一刻有 $snapshotSize 个包可以记下来"
                } else {
                    "把此刻的卸载名单和冻结名单存成一份"
                },
                enabled = !busy,
                onClick = {
                    scope.launch {
                        busy = true
                        val snapshot = runCatching { currentSnapshot() }.getOrNull() ?: DeletionSnapshot()
                        val device = runCatching { deviceLabel() }.getOrDefault("")
                        if (snapshot.total == 0) {
                            platform.showMessage("现在没有可备份的：没有删掉未装回的包，也没有冻结的包")
                        } else {
                            val backup = deletionList.createBackup(snapshot.uninstall, snapshot.frozen, device)
                            snapshotSize = backup.total
                            expanded = backup.id
                            platform.showMessage("已备份「${backup.name}」：${backup.counts}")
                        }
                        busy = false
                    }
                },
            )

            Spacer(Modifier.height(14.dp))
            Text(
                text = "备份列表（${backups.size}）",
                style = FlText.caption1.copy(fontWeight = FontWeight.SemiBold),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = AppCardInset + 2.dp, vertical = 4.dp),
            )

            if (backups.isEmpty()) {
                Spacer(Modifier.height(10.dp))
                Text(
                    text = "还没有备份。点上面的「备份」按此刻的两份名单存一份；以后换手机用右上角导回来。",
                    style = FlText.footnote,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = AppCardInset + 10.dp),
                )
            }

            backups.forEach { backup ->
                val open = expanded == backup.id
                BackupRow(
                    backup = backup,
                    expanded = open,
                    allPackages = allPackages,
                    restoring = working?.takeIf { it.id == backup.id },
                    onToggle = { expanded = if (open) null else backup.id; allPackages = false },
                    onToggleAllPackages = { allPackages = !allPackages },
                    onRestore = {
                        if (working == null) pendingAction = BackupAction(backup, BackupKind.RESTORE)
                    },
                    onApply = {
                        if (working == null) pendingAction = BackupAction(backup, BackupKind.APPLY)
                    },
                    onRename = { renameTarget = backup },
                    onShare = { exportTarget = backup },
                    onDelete = { deleteTarget = backup },
                )
                Spacer(Modifier.height(6.dp))
            }

            lastExport?.let { exported ->
                Spacer(Modifier.height(10.dp))
                Text(
                    text = if (exported.shared) "已交给分享面板：${exported.fileName}" else "上次保存：${exported.path}",
                    style = FlText.caption2,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(horizontal = AppCardInset + 2.dp),
                )
            }
        }
    }

    // 备份去哪儿：分享出去，还是存到手机（自己挑位置）。
    exportTarget?.let { backup ->
        ExportDialog(
            backup = backup,
            onDismiss = { exportTarget = null },
            onShare = {
                exportTarget = null
                scope.launch {
                    val exported = deletionList.shareAs(backup)
                    lastExport = exported
                    if (!exported.shared) {
                        platform.showMessage(
                            exported.path?.let { "这个版本没有分享面板，已存到 $it" }
                                ?: "这个版本没有分享面板，也没能写文件"
                        )
                    }
                }
            },
            onSaveToDevice = {
                exportTarget = null
                scope.launch {
                    val exported = deletionList.saveAs(backup)
                    lastExport = exported
                    if (exported.path != null) {
                        platform.showMessage("已保存到 ${exported.path}")
                    } else {
                        platform.showMessage("已取消，没有写出文件")
                    }
                }
            },
        )
    }

    renameTarget?.let { backup ->
        RenameDialog(
            backup = backup,
            onDismiss = { renameTarget = null },
            onConfirm = { name ->
                renameTarget = null
                scope.launch {
                    val renamed = deletionList.rename(backup.id, name)
                    platform.showMessage(renamed?.let { "已改名为「${it.name}」" } ?: "这一份已经不在了")
                }
            },
        )
    }

    deleteTarget?.let { backup ->
        CantaDialog(
            onDismissRequest = { deleteTarget = null },
            title = "删除「${backup.name}」",
            buttons = {
                TextButton(onClick = { deleteTarget = null }) {
                    Text(stringResource(Res.string.cancel))
                }
                TextButton(onClick = {
                    deleteTarget = null
                    scope.launch {
                        val gone = deletionList.removeBackup(backup.id)
                        if (expanded == backup.id) expanded = null
                        platform.showMessage(if (gone) "已删除这一份备份" else "这一份已经不在了")
                    }
                }) { Text("删除") }
            },
        ) {
            Text("删的是这一份备份本身，手机上的应用不会被改动。")
        }
    }

    // 恢复 / 应用都先问一句：两个按钮一次改动一大串包，按错了要一个个装回来。问话里把两条
    // 名单各几条写清楚，再让人决定。
    pendingAction?.let { action ->
        val backup = action.backup
        val restore = action.kind == BackupKind.RESTORE
        CantaDialog(
            onDismissRequest = { pendingAction = null },
            title = if (restore) "恢复「${backup.name}」？" else "把「${backup.name}」应用到本机？",
            buttons = {
                TextButton(onClick = { pendingAction = null }) {
                    Text(stringResource(Res.string.cancel))
                }
                TextButton(onClick = {
                    pendingAction = null
                    startAction(action)
                }) {
                    Text(
                        text = if (restore) "恢复" else "应用",
                        color = if (restore) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.error
                        },
                    )
                }
            },
        ) {
            Text(
                text = if (restore) {
                    "会把这份备份里卸载的 ${backup.uninstall.size} 个包装回来、" +
                        "停用的 ${backup.frozen.size} 个启用回来。装回要 Shizuku 或 root，" +
                        "没有授权就用右上角「恢复脚本」在电脑上跑；安装包已经被彻底删掉的包装不回来。"
                } else {
                    "会照这份备份改这台手机：卸载 ${backup.uninstall.size} 个包、停用 ${backup.frozen.size} 个包。" +
                        "卸载会把应用从这台手机删掉；之后要装回来得靠这份备份——安装包还留着的能装回，" +
                        "彻底删掉的只能自己重新安装。"
                },
                style = FlText.footnote,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }

    pendingImport?.let { parsed ->
        ImportConfirmDialog(
            parsed = parsed,
            onDismiss = { pendingImport = null },
            onConfirm = {
                pendingImport = null
                scope.launch {
                    val backup = deletionList.import(parsed.raw)
                    if (backup == null) {
                        platform.showMessage("这份文件恢复不了任何包")
                    } else {
                        expanded = backup.id
                        val rejectedNote =
                            if (parsed.rejected > 0) "，丢掉 ${parsed.rejected} 条看不懂的" else ""
                        platform.showMessage("已导入「${backup.name}」：${backup.uninstall.size} 个包$rejectedNote")
                    }
                }
            },
        )
    }

    // 导出哪一份：只按记录里的，还是不看记录、把全部已卸载的都装回来。
    if (restoreDialogShown) {
        RestoreExportDialog(
            onDismiss = { restoreDialogShown = false },
            onPick = { mode ->
                restoreDialogShown = false
                onExportRestoreScript(mode)
            },
        )
    }
}

/** 正在跑的那一份恢复：哪一份、到第几个。 */
private data class Restoring(val id: String, val done: Int, val total: Int)

/** 详情里那两个按钮各自要干的事：照备份装回来，还是照备份把本机改成一样。 */
private enum class BackupKind { RESTORE, APPLY }

/** 点了按钮、还没在确认框里点头的那一个动作。 */
private data class BackupAction(val backup: DeletionBackup, val kind: BackupKind)

/** 详情里每份名单先露几个：够认出这是哪一次删的，又不至于把页面撑成一张长表。 */
private const val PACKS_PREVIEW = 12

/** 页面上那唯一一个主动作：备份。写文字不写图标，因为不认识图标的人读不出"备份"。 */
@Composable
private fun BackupButton(subtitle: String, enabled: Boolean, onClick: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = AppCardInset)
            .clip(RoundedCornerShape(AppCardCorner))
            .background(if (enabled) scheme.primary else scheme.surfaceContainerHigh)
            .then(if (enabled) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        FlGlyphIcon(
            glyph = FlGlyphs.addCircle,
            size = 20.dp,
            tint = if (enabled) scheme.onPrimary else scheme.onSurfaceVariant,
            fill = 1f,
        )
        Spacer(Modifier.width(11.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = "备份",
                style = FlText.subheadline.copy(fontWeight = FontWeight.SemiBold),
                color = if (enabled) scheme.onPrimary else scheme.onSurfaceVariant,
            )
            Text(
                text = subtitle,
                style = FlText.caption2,
                color = (if (enabled) scheme.onPrimary else scheme.onSurfaceVariant).copy(alpha = 0.85f),
            )
        }
    }
}

/**
 * 列表里的一行：名字、时间、两份名单各几条；点一下把里面每个包铺开。
 *
 * 铺开后那一段就是详情：先用一串小字说清这份备份是什么时候、哪台机器上的，
 * 然后是「恢复这一份」，最后是一份份应用包。
 */
@Composable
private fun BackupRow(
    backup: DeletionBackup,
    expanded: Boolean,
    allPackages: Boolean,
    restoring: Restoring?,
    onToggle: () -> Unit,
    onToggleAllPackages: () -> Unit,
    onRestore: () -> Unit,
    /** 把这份备份应用到本机：冻结名单停用、卸载名单卸载（换手机后重现状态）。 */
    onApply: () -> Unit,
    onRename: () -> Unit,
    onShare: () -> Unit,
    onDelete: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = AppCardInset)
            .clip(RoundedCornerShape(AppCardCorner))
            .background(FlSurfaceLevel.Card.colorOf(scheme)),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(onClick = onToggle)
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .size(34.dp)
                    .clip(RoundedCornerShape(9.dp))
                    .background(scheme.primary.copy(alpha = 0.14f)),
                contentAlignment = Alignment.Center,
            ) {
                FlGlyphIcon(
                    glyph = if (backup.imported) FlGlyphs.importFile else FlGlyphs.copy,
                    size = 18.dp,
                    tint = scheme.primary,
                )
            }
            Spacer(Modifier.width(11.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = backup.name,
                    style = FlText.subheadline,
                    color = scheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = buildString {
                        append(BackupTime.point(backup.createdAt))
                        append(" · ")
                        append(backup.counts)
                        if (backup.imported) append(" · 导入")
                    },
                    style = FlText.caption2,
                    color = scheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Spacer(Modifier.width(6.dp))
            // 转一下箭头就够了：整行可点，铺开详情。
            FlGlyphIcon(
                glyph = if (expanded) FlGlyphs.chevronDown else FlGlyphs.chevronForward,
                size = 16.dp,
                tint = scheme.onSurfaceVariant,
                fill = 0f,
            )
        }

        AnimatedVisibility(visible = expanded) {
            Column(modifier = Modifier.padding(horizontal = 14.dp).padding(bottom = 12.dp)) {
                if (backup.device.isNotEmpty()) {
                    Text(
                        text = "机型：${backup.device}",
                        style = FlText.caption2,
                        color = scheme.onSurfaceVariant,
                    )
                }
                Text(
                    text = "备份于 ${BackupTime.point(backup.createdAt)}",
                    style = FlText.caption2,
                    color = scheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    DetailAction(
                        label = when {
                            restoring != null -> "处理中 ${restoring.done}/${restoring.total}"
                            else -> "恢复这一份"
                        },
                        enabled = restoring == null && backup.total > 0,
                        onClick = onRestore,
                        modifier = Modifier.weight(1f),
                    )
                    DetailAction(
                        label = "应用到本机",
                        enabled = restoring == null && backup.total > 0,
                        onClick = onApply,
                        modifier = Modifier.weight(1f),
                    )
                }
                Spacer(Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    DetailAction(
                        label = "分享/导出",
                        enabled = true,
                        onClick = onShare,
                        modifier = Modifier.weight(1f),
                        secondary = true,
                    )
                    DetailAction(
                        label = "重命名",
                        enabled = true,
                        onClick = onRename,
                        modifier = Modifier.weight(1f),
                        secondary = true,
                    )
                }
                Spacer(Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    DetailAction(
                        label = "删除",
                        enabled = true,
                        onClick = onDelete,
                        modifier = Modifier.weight(1f),
                        secondary = true,
                        danger = true,
                    )
                }
                if (backup.uninstall.isNotEmpty()) {
                    Spacer(Modifier.height(12.dp))
                    SectionHeader("卸载名单（${backup.uninstall.size}）")
                    // 一长串包名不用一次铺满屏：先放前 PACKS_PREVIEW 个，点「展开」再放全。
                    val shown = if (allPackages) backup.uninstall else backup.uninstall.take(PACKS_PREVIEW)
                    shown.forEach { app -> AppRow(app, "装回") }
                    MoreRow(
                        hidden = backup.uninstall.size - shown.size,
                        all = allPackages,
                        onClick = onToggleAllPackages,
                    )
                }
                if (backup.frozen.isNotEmpty()) {
                    Spacer(Modifier.height(12.dp))
                    SectionHeader("冻结名单（${backup.frozen.size}）")
                    val shown = if (allPackages) backup.frozen else backup.frozen.take(PACKS_PREVIEW)
                    shown.forEach { app -> AppRow(app, "启用") }
                    MoreRow(
                        hidden = backup.frozen.size - shown.size,
                        all = allPackages,
                        onClick = onToggleAllPackages,
                    )
                }
                if (backup.total == 0) {
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = "这一份是空的。",
                        style = FlText.footnote,
                        color = scheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

/** 详情里那两段名单的标题。 */
@Composable
private fun SectionHeader(text: String) {
    Text(
        text = text,
        style = FlText.caption1.copy(fontWeight = FontWeight.SemiBold),
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(bottom = 4.dp),
    )
}

/** 一长串应用包先只看前几个，剩下的用这一行收着；点一下铺开 / 收起。 */
@Composable
private fun MoreRow(hidden: Int, all: Boolean, onClick: () -> Unit) {
    if (hidden <= 0 && !all) return
    Text(
        text = if (all) "收起" else "展开剩下 $hidden 个",
        style = FlText.caption1,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier
            .padding(top = 6.dp)
            .clip(RoundedCornerShape(percent = 50))
            .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.10f))
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 5.dp),
    )
}

/** 备份里的一个应用包：应用名、包名、（知道的）版本号，右边写着恢复它会做什么。 */
@Composable
private fun AppRow(app: BackupApp, action: String) {
    val scheme = MaterialTheme.colorScheme
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 2.dp)
            .clip(RoundedCornerShape(9.dp))
            .background(FlSurfaceLevel.Inset.colorOf(scheme))
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = app.shownLabel,
                style = FlText.caption1,
                color = scheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = buildString {
                    append(app.packageName)
                    if (app.versionName.isNotEmpty()) append(" · ${app.versionName}")
                },
                style = FlText.caption2.copy(fontFamily = FontFamily.Monospace),
                color = scheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Spacer(Modifier.width(8.dp))
        Text(text = action, style = FlText.caption2, color = scheme.primary)
    }
}

/** 详情里那几格动作之一。[secondary] 画成淡底主色字，[danger] 画成红字。 */
@Composable
private fun DetailAction(
    label: String,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    secondary: Boolean = false,
    danger: Boolean = false,
) {
    val scheme = MaterialTheme.colorScheme
    val background = when {
        !enabled -> scheme.surfaceContainerHigh
        danger -> scheme.error.copy(alpha = 0.12f)
        secondary -> scheme.primary.copy(alpha = 0.12f)
        else -> scheme.primary
    }
    val foreground = when {
        !enabled -> scheme.onSurfaceVariant
        danger -> scheme.error
        secondary -> scheme.primary
        else -> scheme.onPrimary
    }
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(percent = 50))
            .background(background)
            .then(if (enabled) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(vertical = 10.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            style = FlText.subheadline,
            color = foreground,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** 改名：一个输入框，默认把现名填好，直接删改就行。 */
@Composable
private fun RenameDialog(
    backup: DeletionBackup,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit,
) {
    var text by remember(backup.id) { mutableStateOf(backup.name) }
    CantaDialog(
        onDismissRequest = onDismiss,
        title = "重命名备份",
        buttons = {
            TextButton(onClick = onDismiss) { Text(stringResource(Res.string.cancel)) }
            TextButton(onClick = { onConfirm(text) }) { Text("保存") }
        },
    ) {
        Column {
            OutlinedTextField(
                value = text,
                onValueChange = { text = it },
                label = { Text("备份名字") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(6.dp))
            Text(
                text = "留空就用默认名字：${DeletionBackup.defaultName(backup.createdAt)}",
                style = FlText.caption2,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/** 分享出去 / 存到手机：两条路都给，因为"导出"在不同人手里是不同的事。 */
@Composable
private fun ExportDialog(
    backup: DeletionBackup,
    onDismiss: () -> Unit,
    onShare: () -> Unit,
    onSaveToDevice: () -> Unit,
) {
    CantaDialog(
        onDismissRequest = onDismiss,
        title = "导出「${backup.name}」",
        buttons = {
            TextButton(onClick = onDismiss) { Text(stringResource(Res.string.cancel)) }
        },
    ) {
        Column {
            Text(
                "导出的是一份 JSON（卸载名单 + 冻结名单）。分享给别人或换手机后，用这一页右上角的「导入」带回来。",
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(10.dp))
            OptionRow(
                title = "分享出去",
                subtitle = "发到微信文件传输助手、QQ、邮件或 U 盘",
                onClick = onShare,
            )
            Spacer(Modifier.height(6.dp))
            OptionRow(
                title = "存到手机",
                subtitle = "自己挑文件夹和文件名",
                onClick = onSaveToDevice,
            )
        }
    }
}

/** 对话框里的一行：标题 + 说明，整行可点。 */
@Composable
private fun OptionRow(title: String, subtitle: String, onClick: () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(AppCardCorner))
            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 12.dp),
    ) {
        Text(text = title, style = FlText.subheadline, color = MaterialTheme.colorScheme.onSurface)
        Text(text = subtitle, style = FlText.caption2, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/**
 * 导入确认框：说清这份文件里写了多少条、来自哪台机器、会丢掉几条。
 * 确认之后拿 [ImportedBackup.raw]（原文）真的导进来。
 */
@Composable
private fun ImportConfirmDialog(
    parsed: ImportedBackup,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
) {
    CantaDialog(
        onDismissRequest = onDismiss,
        title = "导入「${parsed.name}」",
        buttons = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(Res.string.cancel))
            }
            TextButton(onClick = onConfirm) { Text("导入") }
        },
    ) {
        Column {
            Text("这份文件里写了 ${parsed.uninstall.size} 个包名，导入后存成一份新备份，随时可以恢复。")
            if (parsed.device.isNotEmpty()) {
                Spacer(Modifier.height(4.dp))
                Text(
                    "来自 ${parsed.device}",
                    style = FlText.caption2,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (parsed.rejected > 0) {
                Spacer(Modifier.height(6.dp))
                Text(
                    "另有 ${parsed.rejected} 条不是合法包名，会被丢掉。",
                    color = MaterialTheme.colorScheme.error,
                )
            }
        }
    }
}