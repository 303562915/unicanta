package io.github.samolego.canta.ui.screen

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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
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
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.samolego.canta.core.CantaHandler
import io.github.samolego.canta.core.TweakFailure
import io.github.samolego.canta.core.TweakRun
import io.github.samolego.canta.data.audio.AudioWhitelist
import io.github.samolego.canta.util.DeviceContext
import io.github.samolego.canta.util.FailureReportDevice
import io.github.samolego.canta.util.PackageTelemetry
import io.github.samolego.canta.util.TweakReport
import io.github.samolego.canta.ui.component.ScreenTopBar
import kotlinx.coroutines.launch
import io.github.samolego.canta.generated.resources.Res
import io.github.samolego.canta.generated.resources.aw_active
import io.github.samolego.canta.generated.resources.aw_already_off
import io.github.samolego.canta.generated.resources.aw_busy
import io.github.samolego.canta.generated.resources.aw_bypass
import io.github.samolego.canta.generated.resources.aw_bypassed
import io.github.samolego.canta.generated.resources.aw_copy
import io.github.samolego.canta.generated.resources.aw_diagnostics
import io.github.samolego.canta.generated.resources.aw_disable_help
import io.github.samolego.canta.generated.resources.aw_disable_lowpower
import io.github.samolego.canta.generated.resources.aw_done_no_output
import io.github.samolego.canta.generated.resources.aw_effects_note
import io.github.samolego.canta.generated.resources.aw_engine_note
import io.github.samolego.canta.generated.resources.aw_entries_header
import io.github.samolego.canta.generated.resources.aw_fail_broken
import io.github.samolego.canta.generated.resources.aw_fail_nopriv
import io.github.samolego.canta.generated.resources.aw_fail_timeout
import io.github.samolego.canta.generated.resources.aw_fail_unsupported
import io.github.samolego.canta.generated.resources.aw_failed_no_output
import io.github.samolego.canta.generated.resources.aw_filter_hint
import io.github.samolego.canta.generated.resources.aw_installed_state
import io.github.samolego.canta.generated.resources.aw_k90_note
import io.github.samolego.canta.generated.resources.aw_level_value
import io.github.samolego.canta.generated.resources.aw_log
import io.github.samolego.canta.generated.resources.aw_lowpower_note
import io.github.samolego.canta.generated.resources.aw_no_file
import io.github.samolego.canta.generated.resources.aw_no_file_short
import io.github.samolego.canta.generated.resources.aw_no_match
import io.github.samolego.canta.generated.resources.aw_no_scene
import io.github.samolego.canta.generated.resources.aw_no_trackefx
import io.github.samolego.canta.generated.resources.aw_none_note
import io.github.samolego.canta.generated.resources.aw_not_installed_state
import io.github.samolego.canta.generated.resources.aw_not_set
import io.github.samolego.canta.generated.resources.aw_parse_failed
import io.github.samolego.canta.generated.resources.aw_read_empty
import io.github.samolego.canta.generated.resources.aw_reading
import io.github.samolego.canta.generated.resources.aw_refresh
import io.github.samolego.canta.generated.resources.aw_restore
import io.github.samolego.canta.generated.resources.aw_restore_factory
import io.github.samolego.canta.generated.resources.aw_root_needed
import io.github.samolego.canta.generated.resources.aw_scene_k100
import io.github.samolego.canta.generated.resources.aw_scene_k90
import io.github.samolego.canta.generated.resources.aw_send_dev
import io.github.samolego.canta.generated.resources.aw_state_unknown
import io.github.samolego.canta.generated.resources.aw_stuck
import io.github.samolego.canta.generated.resources.aw_switch_useless
import io.github.samolego.canta.generated.resources.aw_title
import io.github.samolego.canta.generated.resources.aw_unlock_effects
import io.github.samolego.canta.generated.resources.aw_config_file
import io.github.samolego.canta.generated.resources.aw_effects_header
import io.github.samolego.canta.generated.resources.aw_effects_title
import io.github.samolego.canta.generated.resources.aw_list_file
import io.github.samolego.canta.generated.resources.aw_list_is_suppressed
import io.github.samolego.canta.generated.resources.aw_lowpower_header
import io.github.samolego.canta.generated.resources.aw_lowpower_title
import io.github.samolego.canta.generated.resources.aw_manual
import io.github.samolego.canta.generated.resources.aw_more_n
import io.github.samolego.canta.generated.resources.aw_no_path
import io.github.samolego.canta.generated.resources.aw_template_note
import io.github.samolego.canta.generated.resources.aw_unlock_help
import io.github.samolego.canta.generated.resources.aw_unlock_help2
import org.jetbrains.compose.resources.stringResource
import io.github.samolego.canta.generated.resources.aw_installed

/**
 * 音频白名单：一页看完「谁被压、开关是谁」，并且能当场开合。
 *
 * 音频这块只有这一个入口：工具页那一行点进来就是这里，读状态、解除、恢复、看名单、筛应用全在这一页，
 * 没有第二张卡、第二份脚本。三份 shell 文本都在 `files/audio_whitelist_*.sh` 里，由 [AudioWhitelist] 读，
 * 改一处不会让另一处变成旧行为。
 */
@Composable
fun AudioWhitelistScreen(
    handler: CantaHandler,
    telemetry: PackageTelemetry,
    cantaVersion: String,
    onNavigateBack: () -> Unit,
    /**
     * 打开的是哪一条方案，由工具页那两个按钮决定（路由参数 `mode`）：
     * - `scene`：K100 Pro Max，非 root 写场景开关；
     * - `lowpower`：K90 Pro Max，root 改低功耗清单；
     * - 其它（默认 `auto`）：按本机检测自动分流，保留老入口的行为。
     */
    mode: String = "auto",
) {
    var state by remember { mutableStateOf<AudioWhitelist.State?>(null) }
    var failure by remember { mutableStateOf<String?>(null) }
    var loading by remember { mutableStateOf(true) }
    /** The label of the action in flight, null when nothing is running. */
    var busy by remember { mutableStateOf<String?>(null) }
    var log by remember { mutableStateOf("") }
    var query by remember { mutableStateOf("") }
    var bypass by remember { mutableStateOf<String?>(null) }
    var restore by remember { mutableStateOf<String?>(null) }
    /** 低功耗清单的两个脚本（K90 Pro Max 这一类真正压外放的那份）。 */
    var lowPowerDisable by remember { mutableStateOf<String?>(null) }
    var lowPowerRestore by remember { mutableStateOf<String?>(null) }
    /** 音效配置的两个脚本（K90 标准版没有清单，压外放的是 audio_effects_config.json）。 */
    var effectsUnlock by remember { mutableStateOf<String?>(null) }
    var effectsRestore by remember { mutableStateOf<String?>(null) }
    /** 「本机没有名单文件」这一页已经报过一次了；同一次进入不重复写。 */
    var reportedUnsupported by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    // 这里几个标签既当状态文字又当按钮文字，回调里读不了 stringResource，先取好。
    val txtRunBypass = stringResource(Res.string.aw_bypass)
    val txtRunRestore = stringResource(Res.string.aw_restore)
    val txtRunDisableLowPower = stringResource(Res.string.aw_disable_lowpower)
    val txtRunRestoreFactory = stringResource(Res.string.aw_restore_factory)
    val txtRunUnlockEffects = stringResource(Res.string.aw_unlock_effects)
    val txtReadEmpty = stringResource(Res.string.aw_read_empty)
    val txtFailUnsupported = stringResource(Res.string.aw_fail_unsupported)
    val txtFailNoPrivilege = stringResource(Res.string.aw_fail_nopriv)
    val txtFailTimeout = stringResource(Res.string.aw_fail_timeout)
    val txtFailBroken = stringResource(Res.string.aw_fail_broken)
    val txtDoneNoOutput = stringResource(Res.string.aw_done_no_output)
    val txtFailedNoOutput = stringResource(Res.string.aw_failed_no_output)

    val clipboard = LocalClipboardManager.current

    /**
     * 把这一页此刻的事实报到后端：「用不了」这类反馈只有本机诊断行说得清。
     *
     * 用户点「解除」或「恢复」之后调，报的是操作**之后**的状态。读取本身平时不上报（不然每开一次
     * 页面就写一行，数据里全是「有人打开过」），只有一个例外：「本机没有名单文件」这个结论第一次
     * 读出来时报一行——那是我们自己机器上永远看不到、而反馈里最多的一种。
     *
     * 恢复失败也要报，而且必须报：属性写成 -1 之后如果再也改不回来，这台机器就一直是「解除了」的样子，
     * 而我们从没在那台机器上看到过它的屏幕。
     */
    fun report(
        stage: String,
        result: TweakRun?,
        snapshot: AudioWhitelist.State?,
        overrideOutcome: String? = null,
    ) {
        val outcome = overrideOutcome ?: when {
            result == null -> TweakReport.OUTCOME_FAILED
            result.failure != null -> TweakReport.OUTCOME_BLOCKED
            result.ok -> TweakReport.OUTCOME_OK
            // 脚本自己的判定：没有配置文件 = 这台机器没有这套东西，比「失败」准确得多。
            snapshot != null && !snapshot.supported -> TweakReport.OUTCOME_UNSUPPORTED
            else -> TweakReport.OUTCOME_FAILED
        }
        scope.launch {
            telemetry.recordTweak(
                TweakReport(
                    v = 1,
                    platform = "android",
                    tweak = AudioWhitelist.TWEAK_ID,
                    stage = stage,
                    outcome = outcome,
                    code = codeOf(result, failure, txtFailUnsupported, txtFailNoPrivilege, txtFailTimeout, txtFailBroken),
                    level = snapshot?.level.orEmpty(),
                    configPath = snapshot?.configPath.orEmpty(),
                    entries = snapshot?.entries?.size ?: 0,
                    installed = snapshot?.entries?.count { it.installed } ?: 0,
                    diagnostics = snapshot?.diagnostics.orEmpty().joinToString("\n"),
                    output = result?.output.orEmpty(),
                    cantaVersion = cantaVersion,
                    device = deviceOf(handler),
                )
            )
        }
    }

    /** Reads the phone's list and switch again; the only source of truth this page has. */
    suspend fun refresh() {
        loading = true
        failure = null
        val run = handler.runTweakCommand(AudioWhitelist.script())
        loading = false
        when {
            run.failure != null -> {
                failure = failureText(run.failure, txtFailUnsupported, txtFailNoPrivilege, txtFailTimeout, txtFailBroken)
                state = null
            }
            !run.ok -> failure = run.output.ifBlank { txtReadEmpty }
            else -> {
                val parsed = AudioWhitelist.parse(run.output)
                state = parsed
                // 「本机没有这份名单」是反馈最多的一种，也是唯一没法从我们自己机器上复现的一种：
                // K90 / K90 Pro Max 这类机器 /odm 里到底有什么，只能靠它们自己送上来。所以这一条
                // 在页面第一次读出这个结论时报一行（诊断行里没有包列表），同一页重复刷新不再写。
                if (!parsed.supported && !reportedUnsupported) {
                    reportedUnsupported = true
                    report(TweakReport.STAGE_READ, null, parsed, TweakReport.OUTCOME_UNSUPPORTED)
                }
            }
        }
    }

    LaunchedEffect(Unit) {
        bypass = runCatching { AudioWhitelist.bypassScript() }.getOrNull()
        restore = runCatching { AudioWhitelist.restoreScript() }.getOrNull()
        lowPowerDisable = runCatching { AudioWhitelist.lowPowerDisableScript() }.getOrNull()
        lowPowerRestore = runCatching { AudioWhitelist.lowPowerRestoreScript() }.getOrNull()
        effectsUnlock = runCatching { AudioWhitelist.effectsUnlockScript() }.getOrNull()
        effectsRestore = runCatching { AudioWhitelist.effectsRestoreScript() }.getOrNull()
        refresh()
    }

    /** Runs one of the two scripts, keeps what it printed, then re-reads the state. */
    fun run(label: String, script: String?, restore: Boolean = false) {
        if (script.isNullOrBlank()) return
        scope.launch {
            busy = label
            val result = handler.runTweakCommand(script)
            log = result.output.ifBlank { if (result.ok) txtDoneNoOutput else txtFailedNoOutput }
            busy = null
            refresh()
            // 报的是**操作之后**的状态：解除是否真的把开关写成了 -1。
            // 「恢复清单」也是恢复，所以按前缀判，不按完全相等。
            report(
                stage = if (restore) TweakReport.STAGE_RESTORE else TweakReport.STAGE_RUN,
                result = result,
                snapshot = state,
            )
        }
    }

    val current = state
    val entries = current?.entries.orEmpty()
    val keyword = query.trim()
    val shown = if (keyword.isEmpty()) {
        entries
    } else {
        entries.filter {
            it.label.contains(keyword, ignoreCase = true) || it.packageName.contains(keyword, ignoreCase = true)
        }
    }
    val installedCount = entries.count { it.installed }
    val diagnostics = current?.diagnostics.orEmpty()
    // 两条方案：`scene` = K100 非 root 写场景开关；`lowpower` = K90 root 改低功耗清单。
    // 默认 `auto`（老入口）两条都显示，按本机检测自动分流。
    val sceneOnly = mode == "scene"
    val lowPowerOnly = mode == "lowpower"

    Scaffold(
        topBar = {
            ScreenTopBar(
                onNavigateBack = onNavigateBack,
                title = when (mode) {
                    "scene" -> stringResource(Res.string.aw_scene_k100)
                    "lowpower" -> stringResource(Res.string.aw_scene_k90)
                    else -> stringResource(Res.string.aw_title)
                },
            )
        },
    ) { padding ->
        LazyColumn(modifier = Modifier.fillMaxSize().padding(padding)) {
            // 场景开关（K100 非 root 那条路）：auto 或 scene 显示。
            if (!lowPowerOnly) {
                item(key = "status") {
                StatusCard(
                    state = current,
                    loading = loading,
                    failure = failure,
                    busy = busy,
                    // 名单文件找不到也允许解除：是不是「空转」由脚本自己的输出和用户听感说明，
                    // 不该由我们替他把按钮置灰（K90 Pro Max 就是这种机器）。恢复同样始终允许——
                    // 这台机器上可能已经被人点过解除，得留一条路改回 1。
                    // 「解除」在有低功耗清单的机器上不点亮：它写的是场景开关，而这类机器的引擎根本不读那条属性
                    // ——点亮它只会让人再点一次、再失望一次。恢复仍可点：万一之前被写成了 -1，得留一条改回去的路。
                    canBypass = bypass != null && current != null && current.bypassed != true &&
                        !current.hasLowPower,
                    canRestore = restore != null && current?.bypassed == true,
                    onBypass = { run(txtRunBypass, bypass) },
                    onRestore = { run(txtRunRestore, restore, restore = true) },
                    onRefresh = { scope.launch { refresh() } },
                    onCopyManual = {
                        clipboard.setText(
                            AnnotatedString("su -c \"setprop ${AudioWhitelist.PROP} ''\"\nsu -c reboot"),
                        )
                    },
                )
                }
                item(key = "explain") { ExplainCard() }
                // scene 模式点错了：这台其实是 K90（有低功耗清单、没有场景开关）。
                if (sceneOnly && current?.hasLowPower == true) {
                    item(key = "scene-wrong-machine") {
                        Text(
                            text = stringResource(Res.string.aw_k90_note),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 6.dp),
                        )
                    }
                }
            }

            // K90 Pro Max 这一类：没有 trackefx 名单，但有一份低功耗外放清单，B 站/抖音的声音就是被它压的。
            // 这份能改——把 template 的 volume 和 power_save 都改成 1.0（root，改前自动备份；直写失败就生成模块），
            // 不必再去点上面那个对它无效的开关。scene 模式（K100）不显示这张卡。
            if (!sceneOnly) {
                current?.takeIf { it.hasLowPower }?.let { snapshot ->
                    item(key = "lowpower") {
                        LowPowerCard(
                            state = snapshot,
                            busy = busy,
                            // 没有 root 就点不动：/odm 只读，Shizuku 的 shell 身份写不进去。
                            // 让按钮亮着、点完再报错，就是刚才那位 K90pm 用户的「解除不了」。
                            // `maybe`（装了 root 管理器但没授权）仍然放行——点了会弹授权框，那才是他要的下一步。
                            canDisable = lowPowerDisable != null && snapshot.canElevate,
                            canRestore = lowPowerRestore != null && snapshot.canElevate,
                            onDisable = { run(txtRunDisableLowPower, lowPowerDisable) },
                            onRestore = { run(txtRunRestoreFactory, lowPowerRestore, restore = true) },
                        )
                    }
                }
                // 音效配置（K90 标准版）：没有 lowpower 清单，但有 audio_effects_config.json，
                // 它的 app_profiles 按应用把抖音/B站塞进降音效 profile —— 这台压外放的是这一份。
                current?.takeIf { it.hasEffects }?.let { snapshot ->
                    item(key = "effects") {
                        EffectsCard(
                            state = snapshot,
                            busy = busy,
                            canUnlock = effectsUnlock != null && snapshot.canElevate,
                            canRestore = effectsRestore != null && snapshot.canElevate,
                            onUnlock = { run(txtRunUnlockEffects, effectsUnlock) },
                            onRestore = { run(txtRunRestoreFactory, effectsRestore, restore = true) },
                        )
                    }
                }
                // lowpower 模式（K90）却既没清单也没音效配置：点错了按钮，或这台机器确实没有这套东西。
                if (lowPowerOnly && current != null && !current.hasLowPower && !current.hasEffects) {
                    item(key = "lowpower-missing") {
                        Text(
                            text = stringResource(Res.string.aw_none_note),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 10.dp),
                        )
                    }
                }
            }

            // trackefx 名单列表（K100 那条路）：auto 或 scene 显示。
            if (!lowPowerOnly) {
                if (entries.isNotEmpty()) {
                item(key = "list-head") {
                    Column(modifier = Modifier.fillMaxWidth().padding(start = 18.dp, end = 18.dp, top = 16.dp)) {
                        Text(
                            text = stringResource(Res.string.aw_entries_header, entries.size, installedCount),
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                        )
                        OutlinedTextField(
                            value = query,
                            onValueChange = { query = it },
                            label = { Text(stringResource(Res.string.aw_filter_hint)) },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                        )
                    }
                }
                items(shown, key = { it.packageName }) { entry -> EntryRow(entry) }
                if (shown.isEmpty()) {
                    item(key = "no-match") {
                        Text(
                            text = stringResource(Res.string.aw_no_match),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 10.dp),
                        )
                    }
                }
            } else if (current != null && !current.supported) {
                item(key = "no-config") {
                    Text(
                        text = if (current.hasLowPower) {
                            // 已经有低功耗清单的机器：不要再引导他去点上面那个开关，答案在下面那张卡里。
                            stringResource(Res.string.aw_no_trackefx)
                        } else {
                            stringResource(Res.string.aw_no_file)
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 10.dp),
                    )
                }
            }
            }

            if (log.isNotEmpty()) {
                item(key = "log") {
                    LogCard(log = log, onCopy = { clipboard.setText(AnnotatedString(log)) })
                }
            }

            // 这个功能是从别的工具的字节码里反推出来的，没有任何公开文档：说不生效的时候，
            // 只有这一屏原生数据能说明是哪种机器、哪种 ROM、哪一步对不上。所以它常驻在页面上。
            if (diagnostics.isNotEmpty()) {
                item(key = "diagnostics") {
                    DiagnosticsCard(
                        lines = diagnostics,
                        onCopy = { clipboard.setText(AnnotatedString(diagnostics.joinToString("\n"))) },
                    )
                }
            }

            item(key = "space") { Spacer(modifier = Modifier.height(88.dp)) }
        }
    }
}

/** The switch itself: what it says now, and the two buttons that change it. */
@Composable
private fun StatusCard(
    state: AudioWhitelist.State?,
    loading: Boolean,
    failure: String?,
    busy: String?,
    canBypass: Boolean,
    canRestore: Boolean,
    onBypass: () -> Unit,
    onRestore: () -> Unit,
    onRefresh: () -> Unit,
    /** 删不掉那条属性时，把手工命令放进剪贴板。 */
    onCopyManual: () -> Unit,
) {
    val headline = when {
        failure != null -> stringResource(Res.string.aw_state_unknown)
        state == null -> if (loading) {
                stringResource(Res.string.aw_reading)
            } else {
                stringResource(Res.string.aw_state_unknown)
            }
        // 有低功耗清单的机器必须排在最前面：这类机器的开关往往已经被点成 -1（`bypassed`），
        // 如果把 `!supported && bypassed` 放前面，就永远显示「多半没有效果」，看不到「要改的是下面那份」
        // —— 群里那位 K90pm 骂的「还是一样」就是这个分支顺序的锅。
        !state.supported && state.hasLowPower -> stringResource(Res.string.aw_no_scene)
        // 没有名单文件时，属性值说明不了「效果如何」：名单可能由云控下发，本机没有文件不等于这道处理不存在。
        !state.supported && state.bypassed -> stringResource(Res.string.aw_already_off)
        !state.supported -> stringResource(Res.string.aw_no_file_short)
        state.bypassed -> stringResource(Res.string.aw_bypassed)
        state.active -> stringResource(Res.string.aw_active)
        else -> stringResource(
                    Res.string.aw_level_value,
                    state.level.ifEmpty { stringResource(Res.string.aw_not_set) },
                )
    }
    val accent = when {
        failure != null -> MaterialTheme.colorScheme.error
        state != null && !state.supported -> MaterialTheme.colorScheme.onSurfaceVariant
        state?.bypassed == true -> MaterialTheme.colorScheme.primary
        else -> MaterialTheme.colorScheme.onSurface
    }

    Card(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 6.dp),
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Text(
                text = headline,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                color = accent,
            )
            Text(
                text = "${AudioWhitelist.PROP} = ${state?.level?.ifEmpty { stringResource(Res.string.aw_not_set) } ?: "?"}",
                style = MaterialTheme.typography.bodySmall,
                fontFamily = FontFamily.Monospace,
                fontSize = 11.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 6.dp),
            )
            // 不把 Restore 当成成功：RESTORE_DELETE_FAIL 表示这条属性删不掉，
            // 机器上还留着一条本不该存在的值；写成「成功」只会让人以为已经回到出厂。
            val restoreStuck = failure?.contains("RESTORE_DELETE_FAIL") == true
            if (failure != null) {
                Text(
                    text = if (restoreStuck) stringResource(Res.string.aw_stuck, failure ?: "") else failure,
                    style = MaterialTheme.typography.bodySmall,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.padding(top = 8.dp),
                )
            }
            if (busy != null) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(top = 10.dp),
                ) {
                    CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                    Text(
                        text = stringResource(Res.string.aw_busy, busy ?: ""),
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(start = 8.dp),
                    )
                }
            }
            // 有低功耗清单时把这个开关为什么点不亮说清楚，不然置灰本身又成了一个「用不了」。
            if (state?.hasLowPower == true && state.bypassed != true) {
                Text(
                    text = stringResource(Res.string.aw_switch_useless),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 6.dp),
                )
            }
            Row(
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.padding(top = 6.dp),
            ) {
                TextButton(onClick = onBypass, enabled = canBypass && busy == null) { Text(stringResource(Res.string.aw_bypass)) }
                TextButton(onClick = onRestore, enabled = canRestore && busy == null) { Text(stringResource(Res.string.aw_restore)) }
                TextButton(onClick = onRefresh, enabled = busy == null) { Text(stringResource(Res.string.aw_refresh)) }
            }
            // 删不掉那条属性时，把最后一步交给用户自己跑：这一步要 root，而且得重启才可能回落。
            if (failure?.contains("RESTORE_DELETE_FAIL") == true) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 2.dp)) {
                    Text(
                        text = stringResource(Res.string.aw_manual, AudioWhitelist.PROP),
                        style = MaterialTheme.typography.bodySmall,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 10.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(onClick = onCopyManual) { Text(stringResource(Res.string.aw_copy)) }
                }
            }
        }
    }
}

/** Why the list is the list it is: the sentence that stops people from adding their own apps. */
@Composable
private fun ExplainCard() {
    Card(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 2.dp),
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Text(
                text = stringResource(Res.string.aw_list_is_suppressed),
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
            )
            Text(
                stringResource(Res.string.aw_engine_note),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 6.dp),
            )
        }
    }
}

/**
 * 低功耗外放清单：K90 Pro Max 这一代真正把 B 站/抖音声音压小的东西。
 *
 * 它有按钮，因为这是这台机器上**唯一**能让外放变响的动作：把清单里所有 template 的 volume 改成 1.0，
 * 先试直写 /odm（少数可写机器当场生效），写不进去就生成 KernelSU / Magisk 模块（bind mount，重启生效）。
 * 上面那个场景开关对这类机器是空转，不在这里点它。
 */
@Composable
private fun LowPowerCard(
    state: AudioWhitelist.State,
    busy: String?,
    canDisable: Boolean,
    canRestore: Boolean,
    onDisable: () -> Unit,
    onRestore: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    Card(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 2.dp),
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Text(
                text = stringResource(Res.string.aw_lowpower_title),
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
            )
            Text(
                text = stringResource(
                    Res.string.aw_list_file,
                    state.lowPowerPath.ifEmpty { stringResource(Res.string.aw_no_path) },
                ),
                style = MaterialTheme.typography.bodySmall,
                fontFamily = FontFamily.Monospace,
                fontSize = 10.sp,
                color = scheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 6.dp),
            )
            Text(
                text = stringResource(Res.string.aw_lowpower_note),
                style = MaterialTheme.typography.bodySmall,
                color = scheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 6.dp),
            )
            if (state.lowPowerPackages.isNotEmpty()) {
                Text(
                    text = stringResource(
                    Res.string.aw_lowpower_header,
                    state.lowPowerPackages.size,
                    state.lowPowerInstalled,
                ),
                    style = MaterialTheme.typography.labelMedium,
                    color = scheme.onSurface,
                    modifier = Modifier.padding(top = 10.dp),
                )
                state.lowPowerPackages.take(20).forEach { entry ->
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = entry.label,
                            style = MaterialTheme.typography.bodySmall,
                            color = if (entry.installed) scheme.onSurface else scheme.onSurfaceVariant,
                            modifier = Modifier.weight(1f),
                        )
                        if (entry.installed) {
                            Text(
                                text = stringResource(Res.string.aw_installed),
                                style = MaterialTheme.typography.labelSmall,
                                color = scheme.primary,
                            )
                        }
                    }
                }
                if (state.lowPowerPackages.size > 20) {
                    Text(
                        text = stringResource(Res.string.aw_more_n, state.lowPowerPackages.size - 20),
                        style = MaterialTheme.typography.labelSmall,
                        color = scheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                }
            } else {
                Text(
                    text = stringResource(Res.string.aw_parse_failed),
                    style = MaterialTheme.typography.bodySmall,
                    color = scheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 8.dp),
                )
            }
            if (state.lowPowerPackages.isNotEmpty()) {
                Text(
                    text = stringResource(Res.string.aw_template_note),
                    style = MaterialTheme.typography.labelMedium,
                    color = scheme.onSurface,
                    modifier = Modifier.padding(top = 10.dp),
                )
                AudioWhitelist.LOWPOWER_TEMPLATES.forEach { (_, res) ->
                    Text(
                        text = "· " + stringResource(res),
                        style = MaterialTheme.typography.bodySmall,
                        color = scheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 2.dp),
                    )
                }
                Text(
                    text = if (state.rootAccess == "no") {
                        stringResource(Res.string.aw_root_needed)
                    } else {
                        stringResource(Res.string.aw_disable_help)
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = scheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 10.dp),
                )
                Row(
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(top = 2.dp),
                ) {
                    TextButton(onClick = onDisable, enabled = canDisable && busy == null) { Text(stringResource(Res.string.aw_disable_lowpower)) }
                    TextButton(onClick = onRestore, enabled = canRestore && busy == null) { Text(stringResource(Res.string.aw_restore_factory)) }
                }
            }
        }
    }
}

/**
 * 音效配置（K90 标准版）：没有 lowpower 清单，压外放的是 audio_effects_config.json 的 app_profiles，
 * 按应用把抖音/B站塞进降音效 profile。清空 app_profiles = 统一回默认音效。
 */
@Composable
private fun EffectsCard(
    state: AudioWhitelist.State,
    busy: String?,
    canUnlock: Boolean,
    canRestore: Boolean,
    onUnlock: () -> Unit,
    onRestore: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    Card(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 2.dp),
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Text(
                text = stringResource(Res.string.aw_effects_title),
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
            )
            Text(
                text = stringResource(
                    Res.string.aw_config_file,
                    state.effectsPath.ifEmpty { stringResource(Res.string.aw_no_path) },
                ),
                style = MaterialTheme.typography.bodySmall,
                fontFamily = FontFamily.Monospace,
                fontSize = 10.sp,
                color = scheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 6.dp),
            )
            Text(
                text = stringResource(Res.string.aw_effects_note),
                style = MaterialTheme.typography.bodySmall,
                color = scheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 6.dp),
            )
            if (state.effectsPackages.isNotEmpty()) {
                Text(
                    text = stringResource(
                    Res.string.aw_effects_header,
                    state.effectsPackages.size,
                    state.effectsPackages.count { it.installed },
                ),
                    style = MaterialTheme.typography.labelMedium,
                    color = scheme.onSurface,
                    modifier = Modifier.padding(top = 10.dp),
                )
                state.effectsPackages.take(20).forEach { entry ->
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = entry.label,
                            style = MaterialTheme.typography.bodySmall,
                            color = if (entry.installed) scheme.onSurface else scheme.onSurfaceVariant,
                            modifier = Modifier.weight(1f),
                        )
                        if (entry.installed) {
                            Text(text = stringResource(Res.string.aw_installed), style = MaterialTheme.typography.labelSmall, color = scheme.primary)
                        }
                    }
                }
            }
            Text(
                text = if (state.rootAccess == "no") {
                    stringResource(Res.string.aw_unlock_help)
                } else {
                    stringResource(Res.string.aw_unlock_help2)
                },
                style = MaterialTheme.typography.bodySmall,
                color = scheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 10.dp),
            )
            Row(
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.padding(top = 2.dp),
            ) {
                TextButton(onClick = onUnlock, enabled = canUnlock && busy == null) { Text(stringResource(Res.string.aw_unlock_effects)) }
                TextButton(onClick = onRestore, enabled = canRestore && busy == null) { Text(stringResource(Res.string.aw_restore_factory)) }
            }
        }
    }
}

/** One app the config names, with where it stands on this phone. */
@Composable
private fun EntryRow(entry: AudioWhitelist.Entry) {
    Card(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 2.dp),
        shape = RoundedCornerShape(10.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = entry.label,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = entry.packageName,
                    style = MaterialTheme.typography.bodySmall,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 10.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Text(
                text = stringResource(
                        if (entry.installed) Res.string.aw_installed_state else Res.string.aw_not_installed_state,
                    ),
                style = MaterialTheme.typography.labelSmall,
                color = if (entry.installed) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = 10.dp),
            )
        }
    }
}

/** What the last action printed, verbatim: the failure codes are the diagnosis. */
@Composable
private fun LogCard(log: String, onCopy: () -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 8.dp),
        shape = RoundedCornerShape(10.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHighest),
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = stringResource(Res.string.aw_log),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f),
                )
                TextButton(onClick = onCopy) { Text(stringResource(Res.string.aw_copy), fontSize = 11.sp) }
            }
            Text(
                text = log,
                style = MaterialTheme.typography.bodySmall,
                fontFamily = FontFamily.Monospace,
                fontSize = 11.sp,
            )
        }
    }
}

/**
 * 这台机器自己的音频事实，原样列出来：有哪些 scene / trackefx 属性、两个 global 设置里现在是什么、
 * 配置文件开头长什么样。说不生效时，只有这一段能区分「开关换了名字」和「这台 ROM 根本没有这套东西」。
 */
@Composable
private fun DiagnosticsCard(lines: List<String>, onCopy: () -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 4.dp),
        shape = RoundedCornerShape(10.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = stringResource(Res.string.aw_diagnostics),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f),
                )
                TextButton(onClick = onCopy) { Text(stringResource(Res.string.aw_copy), fontSize = 11.sp) }
            }
            Text(
                text = stringResource(Res.string.aw_send_dev),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(bottom = 6.dp),
            )
            Text(
                text = lines.joinToString("\n"),
                style = MaterialTheme.typography.bodySmall,
                fontFamily = FontFamily.Monospace,
                fontSize = 10.sp,
            )
        }
    }
}

/** 报给后端用的失败代号：脚本自己打的、失败枚举、最后一行输出，取第一个能用的。 */
private fun codeOf(
    result: TweakRun?,
    failure: String?,
    unsupportedText: String,
    noPrivilegeText: String,
    timeoutText: String,
    brokenText: String,
): String {
    if (result == null) return failure?.take(60).orEmpty()
    result.failure?.let { return it.name.uppercase() }
    val known = listOf(
        "STATE_FAIL", "SET_FAIL", "TIMEOUT",
        "RESTORE_FAIL", "RESTORE_SET_FAIL", "RESTORE_NO_KEY", "RESTORE_DELETE_FAIL",
        // 低功耗清单那两个脚本自己的判定：没有 root、备份失败、/odm 写不进去、模块写不进、还原失败。
        "BACKUP_FAIL", "ODM_WRITE_BLOCKED", "MODULE_WRITE_FAIL", "ODM_RESTORE_BLOCKED",
    )
    result.output.lineSequence().forEach { line ->
        known.firstOrNull { it in line }?.let { return it }
    }
    return if (result.ok) "" else result.output.lineSequence().lastOrNull()?.take(60).orEmpty()
}

/** 这台机器在这份报告里的样子：只带机型/ROM/代号，不带任何身份。 */
private suspend fun deviceOf(handler: CantaHandler): FailureReportDevice {
    val context = runCatching { handler.deviceContext() }.getOrNull() ?: DeviceContext.UNKNOWN
    val profile = runCatching { handler.deviceProfile() }.getOrNull()
    return FailureReportDevice(
        brand = context.brand,
        rom = context.rom,
        romVersion = context.romVersion,
        sdk = context.sdk,
        model = profile?.model.orEmpty(),
        codename = profile?.device.orEmpty(),
    )
}

/**
 * Why the shell never answered, in a sentence a reader can act on.
 *
 * 四句话由调用方传进来：唯一调用点在 `refresh()` 这个 suspend 函数里，那里读不了
 * `stringResource`，所以文案在组合里取好再传下来。
 */
private fun failureText(
    failure: TweakFailure,
    unsupportedText: String,
    noPrivilegeText: String,
    timeoutText: String,
    brokenText: String,
): String = when (failure) {
    TweakFailure.Unsupported -> unsupportedText
    TweakFailure.NoPrivilege -> noPrivilegeText
    TweakFailure.Timeout -> timeoutText
    TweakFailure.Broken -> brokenText
}
