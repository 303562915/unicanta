package io.github.samolego.canta.ui.screen

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.samolego.canta.core.CantaHandler
import io.github.samolego.canta.core.CantaPlatform
import io.github.samolego.canta.core.DebugSwitchState
import io.github.samolego.canta.data.app.AppInfo
import io.github.samolego.canta.generated.resources.Res
import io.github.samolego.canta.generated.resources.cancel
import io.github.samolego.canta.generated.resources.debug_switch_add_app
import io.github.samolego.canta.generated.resources.debug_switch_auth_needed
import io.github.samolego.canta.generated.resources.debug_switch_blocked
import io.github.samolego.canta.generated.resources.debug_switch_delay_seconds
import io.github.samolego.canta.generated.resources.debug_switch_dev_off
import io.github.samolego.canta.generated.resources.debug_switch_grant
import io.github.samolego.canta.generated.resources.debug_switch_grant_done
import io.github.samolego.canta.generated.resources.debug_switch_grant_failed
import io.github.samolego.canta.generated.resources.debug_switch_held
import io.github.samolego.canta.generated.resources.debug_switch_intro
import io.github.samolego.canta.generated.resources.debug_switch_keep_off
import io.github.samolego.canta.generated.resources.debug_switch_last_off
import io.github.samolego.canta.generated.resources.debug_switch_launch
import io.github.samolego.canta.generated.resources.debug_switch_last_restore
import io.github.samolego.canta.generated.resources.debug_switch_no_apps
import io.github.samolego.canta.generated.resources.debug_switch_not_watching
import io.github.samolego.canta.generated.resources.debug_switch_pick_title
import io.github.samolego.canta.generated.resources.debug_switch_remove
import io.github.samolego.canta.generated.resources.debug_switch_restore_delay
import io.github.samolego.canta.generated.resources.debug_switch_restore_now
import io.github.samolego.canta.generated.resources.debug_switch_rules_desc
import io.github.samolego.canta.generated.resources.debug_switch_rules_title
import io.github.samolego.canta.generated.resources.debug_switch_search
import io.github.samolego.canta.generated.resources.debug_switch_secure_adb
import io.github.samolego.canta.generated.resources.debug_switch_secure_adb_hint
import io.github.samolego.canta.generated.resources.debug_switch_title
import io.github.samolego.canta.generated.resources.debug_switch_unsupported
import io.github.samolego.canta.generated.resources.debug_switch_usage_grant
import io.github.samolego.canta.generated.resources.debug_switch_usage_needed
import io.github.samolego.canta.generated.resources.debug_switch_usage_open
import io.github.samolego.canta.generated.resources.debug_switch_usb
import io.github.samolego.canta.generated.resources.debug_switch_usb_install
import io.github.samolego.canta.generated.resources.debug_switch_watching
import io.github.samolego.canta.generated.resources.debug_switch_wireless
import io.github.samolego.canta.ui.component.ScreenTopBar
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.jetbrains.compose.resources.stringResource

/**
 * 工具页「调试开关」二级页（照 debugger-kit 的核心功能搬过来）：
 *
 *  - 一键切 USB 调试 / 无线调试：直接写 Global 设置，不走设置页那个倒计时确认；
 *  - 用 Shizuku 一次性把 `WRITE_SECURE_SETTINGS` 与「使用情况访问」授给本应用；
 *  - 按应用自动关调试：名单里的应用打开时关掉调试，退出 3 秒后恢复。
 *
 * 真正干活的在 Android 侧（DebugSwitchManager / DebugWatchService），这里只画界面、调 CantaPlatform。
 */
@Composable
fun DebugSwitchScreen(
    handler: CantaHandler,
    platform: CantaPlatform,
    onNavigateBack: () -> Unit,
) {
    var state by remember { mutableStateOf(DebugSwitchState()) }
    var busy by remember { mutableStateOf(false) }
    var authError by remember { mutableStateOf("") }
    var picking by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    val title = stringResource(Res.string.debug_switch_title)
    val unsupportedMsg = stringResource(Res.string.debug_switch_unsupported)
    val grantDone = stringResource(Res.string.debug_switch_grant_done)
    val grantFailed = stringResource(Res.string.debug_switch_grant_failed)

    fun refresh() {
        state = platform.debugSwitchState()
    }

    // 页面开着时每秒重读一次：在系统设置里手动改了调试 / 刚授完使用情况访问，回来不用退出重进。
    LaunchedEffect(Unit) {
        while (true) {
            state = platform.debugSwitchState()
            delay(1_000)
        }
    }

    /** 切 USB / 无线调试：失败把原因弹出来（toast），成功重读状态。 */
    fun toggle(usb: Boolean?, wireless: Boolean?) {
        val err = platform.setDebugSwitch(usb, wireless)
        if (err != null) platform.showMessage(err)
        refresh()
    }

    /** 保存名单 / 总开关：失败弹原因，成功重读。 */
    fun saveRules(rules: List<String>, enabled: Boolean) {
        val err = platform.setDebugWatch(rules, enabled)
        if (err != null) platform.showMessage(err)
        refresh()
    }

    /** 用 Shizuku 一次性授权：写系统设置 + 使用情况访问。 */
    fun grant() {
        if (busy) return
        scope.launch {
            busy = true
            val pkg = platform.appPackageName()
            val script = buildString {
                append("pm grant ").append(pkg).append(" android.permission.WRITE_SECURE_SETTINGS\n")
                append("appops set ").append(pkg).append(" GET_USAGE_STATS allow")
            }
            val run = handler.runTweakCommand(script, 20_000)
            busy = false
            authError = if (run.ok) "" else run.output.trim().ifEmpty { "Shizuku 没有回话" }
            platform.showMessage(if (run.ok) grantDone else grantFailed)
            refresh()
        }
    }

    /** 用 Shizuku 单独补授「使用情况访问」：写权限已经在手、只差这一项时用。 */
    fun grantUsage() {
        if (busy) return
        scope.launch {
            busy = true
            val pkg = platform.appPackageName()
            val run = handler.runTweakCommand("appops set $pkg GET_USAGE_STATS allow", 20_000)
            busy = false
            authError = if (run.ok) "" else run.output.trim().ifEmpty { "Shizuku 没有回话" }
            platform.showMessage(if (run.ok) grantDone else grantFailed)
            refresh()
        }
    }

    /**
     * MIUI / HyperOS「USB 安装」：Global `usb_install_enabled` + 属性 `persist.security.adbinstall` 一起写。
     * Global 走已授的 WRITE_SECURE_SETTINGS；属性走特权 shell（Shizuku / root），失败只提示不中断。
     */
    fun toggleUsbInstall(on: Boolean) {
        scope.launch {
            val err = platform.setUsbInstall(on)
            if (err != null) platform.showMessage(err)
            if (handler.supportsTweakCommands) {
                val r = handler.runTweakCommand(
                    "setprop persist.security.adbinstall ${if (on) 1 else 0}",
                    10_000,
                )
                if (!r.ok) {
                    platform.showMessage(r.output.trim().ifEmpty { "写 persist.security.adbinstall 失败" })
                }
            }
            refresh()
        }
    }

    /**
     * MIUI / HyperOS「USB 调试（安全设置）」：写属性 `persist.security.adbinput`。
     * 需要 root 身份的 shell（root 通道，或 Shizuku 以 root 运行）；部分机型重启后才对模拟输入生效。
     */
    fun toggleSecureAdb(on: Boolean) {
        scope.launch {
            val r = handler.runTweakCommand(
                "setprop persist.security.adbinput ${if (on) 1 else 0}",
                10_000,
            )
            if (!r.ok) {
                platform.showMessage(r.output.trim().ifEmpty { "写 persist.security.adbinput 失败（需要 root）" })
            }
            refresh()
        }
    }

    Scaffold(
        topBar = { ScreenTopBar(onNavigateBack = onNavigateBack, title = title) },
    ) { padding ->
        if (!platform.supportsDebugSwitch) {
            Text(
                text = unsupportedMsg,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.fillMaxSize().padding(padding).padding(18.dp),
            )
            return@Scaffold
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = stringResource(Res.string.debug_switch_intro),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            if (state.blocked) {
                Text(
                    text = stringResource(Res.string.debug_switch_blocked),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.error,
                )
            }

            // 还没授权：引导用 Shizuku 一次性授权（两个权限一起给）。
            if (!state.canWrite) {
                Card(
                    shape = RoundedCornerShape(12.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
                ) {
                    Column(modifier = Modifier.fillMaxWidth().padding(14.dp)) {
                        Text(
                            text = stringResource(Res.string.debug_switch_auth_needed),
                            style = MaterialTheme.typography.bodyMedium,
                        )
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            TextButton(onClick = { grant() }, enabled = !busy) {
                                Text(stringResource(Res.string.debug_switch_grant))
                            }
                            if (busy) {
                                Spacer(modifier = Modifier.height(18.dp))
                                CircularProgressIndicator(modifier = Modifier.size(18.dp))
                            }
                        }
                        if (authError.isNotEmpty()) {
                            Text(
                                text = authError,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error,
                            )
                        }
                    }
                }
            }

            // USB / 无线调试两个开关。
            Card(
                shape = RoundedCornerShape(12.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
            ) {
                Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 6.dp)) {
                    val enabled = state.canWrite && !state.blocked
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = stringResource(Res.string.debug_switch_usb),
                            style = MaterialTheme.typography.bodyLarge,
                            modifier = Modifier.weight(1f),
                        )
                        Switch(
                            checked = state.usb,
                            onCheckedChange = { on -> toggle(usb = on, wireless = null) },
                            enabled = enabled,
                        )
                    }
                    HorizontalDivider()
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = stringResource(Res.string.debug_switch_wireless),
                            style = MaterialTheme.typography.bodyLarge,
                            modifier = Modifier.weight(1f),
                        )
                        Switch(
                            checked = state.wireless,
                            onCheckedChange = { on -> toggle(usb = null, wireless = on) },
                            enabled = enabled,
                        )
                    }
                    HorizontalDivider()
                    // 小米私有开关之一：USB 安装（Global + persist.security.adbinstall）。
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = stringResource(Res.string.debug_switch_usb_install),
                            style = MaterialTheme.typography.bodyLarge,
                            modifier = Modifier.weight(1f),
                        )
                        Switch(
                            checked = state.usbInstall,
                            onCheckedChange = { on -> toggleUsbInstall(on) },
                            enabled = enabled,
                        )
                    }
                    HorizontalDivider()
                    // 小米私有开关之二：USB 调试（安全设置）——写 persist.security.adbinput。
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = stringResource(Res.string.debug_switch_secure_adb),
                            style = MaterialTheme.typography.bodyLarge,
                            modifier = Modifier.weight(1f),
                        )
                        Switch(
                            checked = state.secureAdb,
                            onCheckedChange = { on -> toggleSecureAdb(on) },
                            enabled = !state.blocked && handler.supportsTweakCommands,
                        )
                    }
                    Text(
                        text = stringResource(Res.string.debug_switch_secure_adb_hint),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(bottom = 8.dp),
                    )
                }
            }

            // 按应用自动关调试。
            Card(
                shape = RoundedCornerShape(12.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
            ) {
                Column(modifier = Modifier.fillMaxWidth().padding(14.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = stringResource(Res.string.debug_switch_rules_title),
                            style = MaterialTheme.typography.titleMedium,
                            modifier = Modifier.weight(1f),
                        )
                        Switch(
                            checked = state.rulesEnabled,
                            onCheckedChange = { on -> saveRules(state.rules, on) },
                        )
                    }
                    Text(
                        text = stringResource(Res.string.debug_switch_rules_desc),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )

                    // 开发者选项总开关：银行类应用常查它，不只是 adb_enabled。
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = stringResource(Res.string.debug_switch_dev_off),
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.weight(1f),
                        )
                        Switch(
                            checked = state.devOffEnabled,
                            onCheckedChange = { on ->
                                platform.setDebugWatchOptions(devOffEnabled = on)?.let { platform.showMessage(it) }
                                refresh()
                            },
                        )
                    }

                    // 退出后延时恢复：从名单应用切到短信 / 验证码再回来，别来回拨开关。
                    Text(
                        text = stringResource(Res.string.debug_switch_restore_delay),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 2.dp),
                    )
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        listOf(3_000L, 10_000L, 30_000L).forEach { ms ->
                            val selected = state.restoreDelayMs == ms
                            TextButton(onClick = {
                                platform.setDebugWatchOptions(restoreDelayMs = ms)?.let { platform.showMessage(it) }
                                refresh()
                            }) {
                                Text(
                                    text = stringResource(
                                        Res.string.debug_switch_delay_seconds,
                                        (ms / 1000).toInt(),
                                    ),
                                    color = if (selected) {
                                        MaterialTheme.colorScheme.primary
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    },
                                )
                            }
                        }
                    }

                    // 保持关闭：退出名单应用也不自动恢复，银行应用什么时候查都是关的。
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = stringResource(Res.string.debug_switch_keep_off),
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.weight(1f),
                        )
                        Switch(
                            checked = state.keepOff,
                            onCheckedChange = { on ->
                                platform.setDebugWatchOptions(keepOff = on)?.let { platform.showMessage(it) }
                                refresh()
                            },
                        )
                    }

                    if (state.held) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = stringResource(Res.string.debug_switch_held, state.heldPkg),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.weight(1f),
                            )
                            TextButton(onClick = {
                                platform.restoreDebugNow()
                                refresh()
                            }) {
                                Text(stringResource(Res.string.debug_switch_restore_now))
                            }
                        }
                    }

                    if (state.rulesEnabled) {
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = if (state.watching) {
                                stringResource(Res.string.debug_switch_watching) +
                                    state.lastForeground.ifEmpty { "—" }
                            } else {
                                stringResource(Res.string.debug_switch_not_watching)
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = if (state.watching) {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            } else {
                                MaterialTheme.colorScheme.error
                            },
                        )
                        val actionText = when {
                            state.lastAction.startsWith("off:") ->
                                stringResource(Res.string.debug_switch_last_off) +
                                    state.lastAction.removePrefix("off:")
                            state.lastAction == "restore" ->
                                stringResource(Res.string.debug_switch_last_restore)
                            else -> ""
                        }
                        if (actionText.isNotEmpty()) {
                            Text(
                                text = actionText,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        if (state.lastError.isNotEmpty()) {
                            Text(
                                text = state.lastError,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error,
                            )
                        }
                    }

                    if (!state.usageAccess) {
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = stringResource(Res.string.debug_switch_usage_needed),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                        )
                        TextButton(onClick = { grantUsage() }, enabled = !busy) {
                            Text(stringResource(Res.string.debug_switch_usage_grant))
                        }
                        TextButton(onClick = { platform.openUsageAccessSettings() }) {
                            Text(stringResource(Res.string.debug_switch_usage_open))
                        }
                    }

                    if (state.rules.isEmpty()) {
                        Text(
                            text = stringResource(Res.string.debug_switch_no_apps),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(top = 8.dp),
                        )
                    } else {
                        state.rules.forEach { pkg ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = pkg,
                                    style = MaterialTheme.typography.bodySmall,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f),
                                )
                                TextButton(onClick = {
                                    // 先关调试、再把旧进程杀掉、最后才启动：银行类应用启动瞬间就查，
                                    // 残留进程还可能带着上次的检测结果，所以连进程一起换新的。
                                    scope.launch {
                                        if (handler.supportsTweakCommands) {
                                            handler.runTweakCommand("am force-stop $pkg", 5_000)
                                        }
                                        platform.launchAppWithDebugOff(pkg)?.let { platform.showMessage(it) }
                                        refresh()
                                    }
                                }) {
                                    Text(stringResource(Res.string.debug_switch_launch))
                                }
                                TextButton(onClick = {
                                    val next = state.rules - pkg
                                    // 删掉最后一个应用时总开关一起关掉，服务才会停。
                                    saveRules(next, state.rulesEnabled && next.isNotEmpty())
                                }) {
                                    Text(stringResource(Res.string.debug_switch_remove))
                                }
                            }
                        }
                    }

                    TextButton(onClick = { picking = true }) {
                        Text(stringResource(Res.string.debug_switch_add_app))
                    }
                }
            }

            Spacer(modifier = Modifier.height(24.dp))
        }
    }

    if (picking) {
        DebugAppPickerDialog(
            handler = handler,
            onPick = { pkg ->
                picking = false
                if (pkg !in state.rules) saveRules(state.rules + pkg, state.rulesEnabled)
            },
            onDismiss = { picking = false },
        )
    }
}

/** 从已安装应用里挑一个加入名单；带搜索框，点一行就选中。 */
@Composable
private fun DebugAppPickerDialog(
    handler: CantaHandler,
    onPick: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val pickTitle = stringResource(Res.string.debug_switch_pick_title)
    val searchLabel = stringResource(Res.string.debug_switch_search)
    val noneLabel = stringResource(Res.string.debug_switch_no_apps)
    val cancelLabel = stringResource(Res.string.cancel)

    var query by remember { mutableStateOf("") }
    var apps by remember { mutableStateOf<List<AppInfo>?>(null) }

    LaunchedEffect(Unit) {
        apps = runCatching {
            withContext(Dispatchers.Default) { handler.loadApps() }
        }.getOrDefault(emptyList())
            .filter { !it.isUninstalled }
            .sortedBy { it.name.lowercase() }
    }

    val filtered = remember(apps, query) {
        val all = apps.orEmpty()
        if (query.isBlank()) all else all.filter {
            it.name.contains(query, ignoreCase = true) || it.packageName.contains(query, ignoreCase = true)
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(pickTitle) },
        text = {
            Column(modifier = Modifier.fillMaxWidth()) {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    singleLine = true,
                    label = { Text(searchLabel) },
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(modifier = Modifier.height(8.dp))
                when {
                    apps == null -> Box(
                        modifier = Modifier.fillMaxWidth().height(140.dp),
                        contentAlignment = Alignment.Center,
                    ) { CircularProgressIndicator() }
                    filtered.isEmpty() -> Text(
                        text = noneLabel,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    else -> LazyColumn(modifier = Modifier.fillMaxWidth().heightIn(max = 360.dp)) {
                        items(filtered, key = { it.packageName }) { app ->
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { onPick(app.packageName) }
                                    .padding(vertical = 9.dp),
                            ) {
                                Text(
                                    text = app.name,
                                    style = MaterialTheme.typography.bodyMedium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = app.packageName,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text(cancelLabel) }
        },
    )
}
