package io.github.samolego.canta.ui.screen

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.samolego.canta.data.community.AccountDevice
import io.github.samolego.canta.data.community.AccountDevices
import io.github.samolego.canta.data.community.AccountDevicesResult
import io.github.samolego.canta.data.community.UserEmailLoginResult
import io.github.samolego.canta.data.community.UserEmailStore
import io.github.samolego.canta.generated.resources.Res
import io.github.samolego.canta.generated.resources.cancel
import io.github.samolego.canta.generated.resources.ok
import io.github.samolego.canta.generated.resources.pf_email_recover
import io.github.samolego.canta.generated.resources.pf_email_unbound
import io.github.samolego.canta.generated.resources.pf_email_bound_notice
import io.github.samolego.canta.generated.resources.pf_email_login_notice
import io.github.samolego.canta.generated.resources.pf_recovery_desc
import io.github.samolego.canta.generated.resources.pf_recovery_label
import io.github.samolego.canta.generated.resources.pf_recovery_off
import io.github.samolego.canta.generated.resources.pf_recovery_on
import io.github.samolego.canta.generated.resources.pf_email_title
import io.github.samolego.canta.generated.resources.pf_email_load_failed
import io.github.samolego.canta.generated.resources.pf_email_loading
import io.github.samolego.canta.ui.component.CantaDialog
import io.github.samolego.canta.ui.component.PasswordDialog
import io.github.samolego.canta.ui.component.ScreenTopBar
import io.github.samolego.canta.ui.component.SettingsChevron
import io.github.samolego.canta.ui.component.SettingsGroup
import io.github.samolego.canta.ui.component.SettingsItem
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource

const val AccountRoute = "account"

@Composable
fun AccountCenter(
    owner: String,
    emailStore: UserEmailStore?,
    devices: AccountDevices,
    onEmailLogin: suspend (String, String, Long) -> UserEmailLoginResult,
    onEmailCodeLogin: suspend (String, String, Long) -> UserEmailLoginResult,
    onSet: suspend (String) -> Boolean,
    onRestore: suspend (String) -> Boolean,
    onBack: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    var email by remember { mutableStateOf("") }
    var emailLoading by remember { mutableStateOf(true) }
    var emailFailed by remember { mutableStateOf(false) }
    var emailReload by remember { mutableIntStateOf(0) }
    var showEmail by remember { mutableStateOf<String?>(null) }
    var showRecovery by remember { mutableStateOf(false) }
    var recoverySet by remember { mutableStateOf(false) }
    var notice by remember { mutableStateOf<String?>(null) }
    var devicesList by remember { mutableStateOf<List<AccountDevice>>(emptyList()) }
    var devicesLoading by remember { mutableStateOf(true) }
    var devicesFailed by remember { mutableStateOf(false) }
    var devicesReload by remember { mutableIntStateOf(0) }
    var removeDevice by remember { mutableStateOf<AccountDevice?>(null) }
    var removing by remember { mutableStateOf(false) }
    val boundNotice = stringResource(Res.string.pf_email_bound_notice)
    val loginNotice = stringResource(Res.string.pf_email_login_notice)

    LaunchedEffect(owner, emailStore, emailReload) {
        emailLoading = true
        emailFailed = false
        if (emailStore == null || owner.isBlank()) {
            emailLoading = false
            return@LaunchedEffect
        }
        val loaded = emailStore.email()
        if (loaded == null) emailFailed = true else email = loaded
        emailLoading = false
    }
    LaunchedEffect(owner, devicesReload) {
        devicesLoading = true
        devicesFailed = false
        if (owner.isBlank()) {
            devicesLoading = false
            return@LaunchedEffect
        }
        when (val result = devices.list()) {
            is AccountDevicesResult.Success -> devicesList = result.devices
            AccountDevicesResult.Failed -> devicesFailed = true
        }
        devicesLoading = false
    }
    LaunchedEffect(owner, emailStore) {
        if (owner.isNotBlank()) {
            emailStore?.recoveryConfigured()?.let { recoverySet = it }
        }
    }

    showEmail?.let { mode ->
        EmailDialog(
            initialMode = mode,
            current = if (mode == "bind") "" else email,
            store = emailStore,
            onDismiss = { showEmail = null },
            onBindSuccess = {
                email = it
                notice = boundNotice
                showEmail = null
            },
            onLogin = onEmailLogin,
            onLoginCode = onEmailCodeLogin,
            onLoginSuccess = {
                email = it
                notice = loginNotice
                showEmail = null
                emailReload++
                devicesReload++
            },
        )
    }
    if (showRecovery) {
        PasswordDialog(
            androidId = "",
            onDismiss = { showRecovery = false },
            onSet = { code -> onSet(code).also { if (it) recoverySet = true } },
            onRestore = { code -> onRestore(code).also { if (it) recoverySet = true } },
        )
    }
    removeDevice?.let { target ->
        CantaDialog(
            onDismissRequest = { if (!removing) removeDevice = null },
            title = "移除设备",
            buttons = {
                TextButton(enabled = !removing, onClick = { removeDevice = null }) {
                    Text(stringResource(Res.string.cancel))
                }
                TextButton(enabled = !removing, onClick = {
                    removing = true
                    scope.launch {
                        if (devices.revoke(target.id)) {
                            devicesList = devicesList.filterNot { it.id == target.id }
                            notice = "已移除该设备的登录权限"
                            removeDevice = null
                        } else {
                            notice = "移除失败，请稍后重试"
                        }
                        removing = false
                    }
                }) { Text(stringResource(Res.string.ok)) }
            },
        ) {
            Text("「${target.name}」将不能再使用当前账号；这台设备上的本地数据仍会保留。")
        }
    }

    Scaffold(
        topBar = { ScreenTopBar(onNavigateBack = onBack, title = "账号与安全") },
    ) { padding ->
        Column(
            modifier = Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState())
                .padding(bottom = 28.dp),
        ) {
            Spacer(Modifier.height(8.dp))
            SettingsGroup(title = "邮箱账号 · 登录其他设备") {
                SettingsItem(
                    title = stringResource(Res.string.pf_email_title),
                    description = when {
                        emailLoading -> stringResource(Res.string.pf_email_loading)
                        emailFailed -> stringResource(Res.string.pf_email_load_failed)
                        email.isNotBlank() -> "已绑定：$email"
                        else -> stringResource(Res.string.pf_email_unbound)
                    },
                    onClick = if (emailLoading) null else if (emailFailed) ({ emailReload++; Unit }) else ({ showEmail = if (email.isBlank()) "bind" else "login"; Unit }),
                    trailing = { SettingsChevron() },
                )
                SettingsItem(
                    title = "登录已有账号 / 切换账号",
                    description = "输入已有账号的邮箱和登录密码，把这台设备登录到同一个账号",
                    onClick = { showEmail = "login" },
                    trailing = { SettingsChevron() },
                )
                SettingsItem(
                    title = stringResource(Res.string.pf_email_recover),
                    description = "忘记登录密码时，用邮箱验证码重新设置",
                    onClick = { showEmail = "recover" },
                    divider = false,
                    trailing = { SettingsChevron() },
                )
            }
            Spacer(Modifier.height(14.dp))
            SettingsGroup(title = "账号找回") {
                Text(
                    text = "现在推荐用邮箱找回：通过邮箱验证码即可重置 UniCanta 登录密码。如果你以前在旧版本个人主页设置过「密码」，那个密码就是现在的旧版恢复码；它不是登录密码。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                )
                HorizontalDivider()
                if (recoverySet) {
                    SettingsItem(
                        title = stringResource(Res.string.pf_recovery_label),
                        description = stringResource(Res.string.pf_recovery_desc),
                        onClick = { showRecovery = true },
                        trailing = {
                            Text(
                                text = stringResource(if (recoverySet) Res.string.pf_recovery_on else Res.string.pf_recovery_off),
                                color = if (recoverySet) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        },
                    )
                } else {
                    Text(
                        text = if (email.isBlank()) {
                            "建议先绑定邮箱，用邮箱验证码找回账号；如果你以前在旧版本设置过「密码」，那个密码就是旧版恢复码。"
                        } else {
                            "你已绑定邮箱，可以直接用邮箱找回账号，无需设置旧版恢复码。"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                    )
                }
            }
            Spacer(Modifier.height(14.dp))
            SettingsGroup(title = "已登录设备") {
                when {
                    devicesLoading -> Text("正在读取设备…", modifier = Modifier.padding(16.dp))
                    devicesFailed -> Text(
                        "设备列表读取失败，点此重试",
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.fillMaxWidth().clickable { devicesReload++ }.padding(16.dp),
                    )
                    devicesList.isEmpty() -> Text("暂无设备记录", modifier = Modifier.padding(16.dp))
                    else -> devicesList.forEachIndexed { index, device ->
                        DeviceRow(device, canRemove = !device.current, onRemove = { removeDevice = device })
                        if (index != devicesList.lastIndex) HorizontalDivider()
                    }
                }
            }
            notice?.let {
                Text(
                    text = it,
                    color = MaterialTheme.colorScheme.primary,
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(horizontal = 24.dp, vertical = 12.dp),
                )
            }
        }
    }
}

@Composable
private fun DeviceRow(device: AccountDevice, canRemove: Boolean, onRemove: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                text = device.name + if (device.current) "（当前设备）" else "",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            val detail = listOf(device.model, device.rom).filter(String::isNotBlank).distinct().joinToString(" · ")
            if (detail.isNotBlank()) {
                Text(detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (device.lastSeenAt.isNotBlank()) {
                Text("最近活跃：${device.lastSeenAt.take(16).replace('T', ' ')}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        if (canRemove) {
            TextButton(onClick = onRemove) { Text("移除") }
        } else {
            Text("当前设备", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
        }
    }
}
