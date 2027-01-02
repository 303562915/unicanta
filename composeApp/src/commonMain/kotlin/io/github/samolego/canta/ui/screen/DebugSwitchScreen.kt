package io.github.samolego.canta.ui.screen

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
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
import androidx.compose.material3.Button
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.samolego.canta.core.CantaHandler
import io.github.samolego.canta.core.CantaPlatform
import io.github.samolego.canta.core.DebugSwitchState
import io.github.samolego.canta.data.app.AppInfo
import io.github.samolego.canta.generated.resources.Res
import io.github.samolego.canta.generated.resources.cancel
import io.github.samolego.canta.generated.resources.debug_switch_add_app
import io.github.samolego.canta.generated.resources.debug_switch_adb_copy
import io.github.samolego.canta.generated.resources.debug_switch_adb_hint
import io.github.samolego.canta.generated.resources.debug_switch_auth_needed
import io.github.samolego.canta.generated.resources.debug_switch_blocked
import io.github.samolego.canta.generated.resources.debug_switch_delay_seconds
import io.github.samolego.canta.generated.resources.debug_switch_grant
import io.github.samolego.canta.generated.resources.debug_switch_grant_done
import io.github.samolego.canta.generated.resources.debug_switch_grant_failed
import io.github.samolego.canta.generated.resources.debug_switch_held
import io.github.samolego.canta.generated.resources.debug_switch_intro
import io.github.samolego.canta.generated.resources.debug_switch_keep_off
import io.github.samolego.canta.generated.resources.debug_switch_last_off
import io.github.samolego.canta.generated.resources.debug_switch_last_restore
import io.github.samolego.canta.generated.resources.debug_switch_launch
import io.github.samolego.canta.generated.resources.debug_switch_launch_hint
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
import io.github.samolego.canta.generated.resources.debug_switch_section_system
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
 * 工具页「调试开关」二级页。分三块，从上到下：
 *
 *  1. 系统调试开关：USB / 无线 / （小米）USB 安装 / USB 调试（安全设置），点一下切换；
 *  2. 按应用自动关闭：名单里的应用打开时关掉「开发者选项」，退出后按设置延时或手动恢复；
 *  3. 名单里的每个应用都能「启动」——先关调试、杀旧进程、再打开，银行类应用启动即检测也不会漏。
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

    // 页面开着时每秒重读一次：在系统设置里手动改了 / 刚授完权限，回来不用退出重进。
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

    /** 名单应用的「启动」：先关调试、杀掉旧进程、再启动，退出后仍按规则恢复。 */
    fun launchRuleApp(pkg: String) {
        scope.launch {
            if (handler.supportsTweakCommands) {
                handler.runTweakCommand("am force-stop $pkg", 5_000)
            }
            platform.launchAppWithDebugOff(pkg)?.let { platform.showMessage(it) }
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
            verticalArrangement = Arrangement.spacedBy(10.dp),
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

            // ① 还没授权：只留一件事——用 Shizuku 授权。
            if (!state.canWrite) {
                SettingCard {
                    Text(
                        text = stringResource(Res.string.debug_switch_auth_needed),
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(bottom = 8.dp),
                    )
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Button(onClick = { grant() }, enabled = !busy) {
                            Text(stringResource(Res.string.debug_switch_grant))
                        }
                        if (busy) {
                            Spacer(modifier = Modifier.size(10.dp))
                            CircularProgressIndicator(modifier = Modifier.size(18.dp))
                        }
                    }
                    if (authError.isNotEmpty()) {
                        Text(
                            text = authError,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                            modifier = Modifier.padding(top = 8.dp),
                        )
                    }
                    // 应用内授权走不通时（没有特权路由或上一次没成功），给出电脑上可直接
                    // 执行的等价命令，不用让新人自己翻用法。
                    if (authError.isNotEmpty() || !handler.supportsTweakCommands) {
                        val pkg = platform.appPackageName()
                        val command = "adb shell pm grant $pkg android.permission.WRITE_SECURE_SETTINGS\n" +
                            "adb shell appops set $pkg GET_USAGE_STATS allow"
                        Text(
                            text = stringResource(Res.string.debug_switch_adb_hint),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(top = 10.dp),
                        )
                        Text(
                            text = command,
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.padding(top = 4.dp),
                        )
                        TextButton(onClick = { platform.copyToClipboard(command) }) {
                            Text(stringResource(Res.string.debug_switch_adb_copy))
                        }
                    }
                }
            }

            // ② 系统调试开关。
            DebugSectionLabel(stringResource(Res.string.debug_switch_section_system))
            Card(
                shape = RoundedCornerShape(14.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
            ) {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 2.dp),
                ) {
                    val swEnabled = state.canWrite && !state.blocked
                    ToggleRow(
                        title = stringResource(Res.string.debug_switch_usb),
                        checked = state.usb,
                        enabled = swEnabled,
                        onCheckedChange = { on -> toggle(usb = on, wireless = null) },
                    )
                    HorizontalDivider()
                    ToggleRow(
                        title = stringResource(Res.string.debug_switch_wireless),
                        checked = state.wireless,
                        enabled = swEnabled,
                        onCheckedChange = { on -> toggle(usb = null, wireless = on) },
                    )
                    HorizontalDivider()
                    ToggleRow(
                        title = stringResource(Res.string.debug_switch_usb_install),
                        checked = state.usbInstall,
                        enabled = swEnabled,
                        onCheckedChange = { on -> toggleUsbInstall(on) },
                    )
                    HorizontalDivider()
                    ToggleRow(
                        title = stringResource(Res.string.debug_switch_secure_adb),
                        subtitle = stringResource(Res.string.debug_switch_secure_adb_hint),
                        checked = state.secureAdb,
                        enabled = !state.blocked && handler.supportsTweakCommands,
                        onCheckedChange = { on -> toggleSecureAdb(on) },
                    )
                }
            }

            // ③ 按应用自动关闭：打开名单应用时关掉开发者选项，离开后恢复。
            Card(
                shape = RoundedCornerShape(14.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
            ) {
                Column(modifier = Modifier.fillMaxWidth().padding(14.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = stringResource(Res.string.debug_switch_rules_title),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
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
                        modifier = Modifier.padding(top = 2.dp),
                    )

                    // 还没给使用情况访问：把缺什么、点哪里说清楚。
                    if (!state.usageAccess) {
                        Text(
                            text = stringResource(Res.string.debug_switch_usage_needed),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                            modifier = Modifier.padding(top = 10.dp),
                        )
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.padding(top = 2.dp),
                        ) {
                            Button(onClick = { grantUsage() }, enabled = !busy) {
                                Text(stringResource(Res.string.debug_switch_usage_grant))
                            }
                            TextButton(onClick = { platform.openUsageAccessSettings() }) {
                                Text(stringResource(Res.string.debug_switch_usage_open))
                            }
                        }
                    }

                    // 运行状态：监听心跳 / 上次动作 / 出错原因，只在开了规则时显示。
                    if (state.rulesEnabled) {
                        val statusColor = if (state.watching) {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        } else {
                            MaterialTheme.colorScheme.error
                        }
                        val statusText = if (state.watching) {
                            stringResource(Res.string.debug_switch_watching) +
                                state.lastForeground.ifEmpty { "—" }
                        } else {
                            stringResource(Res.string.debug_switch_not_watching)
                        }
                        Text(
                            text = statusText,
                            style = MaterialTheme.typography.bodySmall,
                            color = statusColor,
                            modifier = Modifier.padding(top = 10.dp),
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

                    // 被我们关掉、还没恢复的调试：醒目提示 + 一键恢复。
                    if (state.held) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 10.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(MaterialTheme.colorScheme.secondaryContainer)
                                .padding(start = 12.dp, end = 4.dp, top = 2.dp, bottom = 2.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = stringResource(Res.string.debug_switch_held, state.heldPkg),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSecondaryContainer,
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

                    // 名单：一行一个应用；「启动」= 先关调试再打开，避免银行应用启动瞬间就检测。
                    if (state.rules.isEmpty()) {
                        Text(
                            text = stringResource(Res.string.debug_switch_no_apps),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(top = 10.dp),
                        )
                    } else {
                        Text(
                            text = stringResource(Res.string.debug_switch_launch_hint),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(top = 10.dp),
                        )
                        state.rules.forEach { pkg ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = pkg,
                                    style = MaterialTheme.typography.bodyMedium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f),
                                )
                                TextButton(onClick = { launchRuleApp(pkg) }) {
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

                    TextButton(
                        onClick = { picking = true },
                        modifier = Modifier.padding(top = 2.dp),
                    ) {
                        Text(stringResource(Res.string.debug_switch_add_app))
                    }

                    HorizontalDivider(modifier = Modifier.padding(top = 6.dp, bottom = 6.dp))

                    // 保持关闭：退出名单应用也不自动恢复，银行应用什么时候查都是关的。
                    ToggleRow(
                        title = stringResource(Res.string.debug_switch_keep_off),
                        checked = state.keepOff,
                        onCheckedChange = { on ->
                            platform.setDebugWatchOptions(keepOff = on)?.let { platform.showMessage(it) }
                            refresh()
                        },
                    )

                    if (!state.keepOff) {
                        Text(
                            text = stringResource(Res.string.debug_switch_restore_delay),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(top = 4.dp, bottom = 6.dp),
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf(3_000L, 10_000L, 30_000L).forEach { ms ->
                                ChoiceChip(
                                    label = stringResource(
                                        Res.string.debug_switch_delay_seconds,
                                        (ms / 1000).toInt(),
                                    ),
                                    selected = state.restoreDelayMs == ms,
                                    onClick = {
                                        platform.setDebugWatchOptions(restoreDelayMs = ms)
                                            ?.let { platform.showMessage(it) }
                                        refresh()
                                    },
                                )
                            }
                        }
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

/** 分区小标题：告诉用户这一块管什么。 */
@Composable
private fun DebugSectionLabel(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelLarge,
        fontWeight = FontWeight.SemiBold,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(start = 4.dp, top = 6.dp),
    )
}

/** 一张圆角卡片，内部统一 14dp 边距。 */
@Composable
private fun SettingCard(content: @Composable ColumnScope.() -> Unit) {
    Card(
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.fillMaxWidth().padding(14.dp), content = content)
    }
}

/** 一行「标题（+ 可选小字说明） + 开关」；开关在右侧，整行高度够手指点。 */
@Composable
private fun ToggleRow(
    title: String,
    checked: Boolean,
    enabled: Boolean = true,
    subtitle: String? = null,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge,
            )
            if (!subtitle.isNullOrEmpty()) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 2.dp),
                )
            }
        }
        Spacer(modifier = Modifier.size(8.dp))
        Switch(checked = checked, onCheckedChange = onCheckedChange, enabled = enabled)
    }
}

/** 小号选择块：用于「延时恢复」的 3 / 10 / 30 秒，选中项用主题色指出。 */
@Composable
private fun ChoiceChip(label: String, selected: Boolean, onClick: () -> Unit) {
    val background = if (selected) {
        MaterialTheme.colorScheme.secondaryContainer
    } else {
        MaterialTheme.colorScheme.surfaceContainerHighest
    }
    val foreground = if (selected) {
        MaterialTheme.colorScheme.onSecondaryContainer
    } else {
        MaterialTheme.colorScheme.onSurfaceVariant
    }
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(8.dp))
            .background(background)
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 8.dp),
    ) {
        Text(text = label, style = MaterialTheme.typography.labelLarge, color = foreground)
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
                    modifier = Modifier.fillMaxWidth().showVioletKeyboardOnFocus(),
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
