package io.github.samolego.canta.ui.screen

import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.samolego.canta.data.cache.ScreenCache
import io.github.samolego.canta.data.community.AccountDevice
import io.github.samolego.canta.data.community.AccountDevices
import io.github.samolego.canta.data.community.AccountDevicesResult
import io.github.samolego.canta.data.community.UserEmailAccount
import io.github.samolego.canta.data.community.UserEmailAccountSummary
import io.github.samolego.canta.data.community.UserEmailLoginResult
import io.github.samolego.canta.data.community.UserEmailStore
import io.github.samolego.canta.generated.resources.Res
import io.github.samolego.canta.generated.resources.cancel
import io.github.samolego.canta.generated.resources.ok
import io.github.samolego.canta.generated.resources.pf_email_bound_notice
import io.github.samolego.canta.generated.resources.pf_email_load_failed
import io.github.samolego.canta.generated.resources.pf_email_loading
import io.github.samolego.canta.generated.resources.pf_email_login_notice
import io.github.samolego.canta.generated.resources.pf_email_recover
import io.github.samolego.canta.generated.resources.pf_email_title
import io.github.samolego.canta.generated.resources.pf_email_unbound
import io.github.samolego.canta.generated.resources.pf_recovery_desc
import io.github.samolego.canta.generated.resources.pf_recovery_label
import io.github.samolego.canta.generated.resources.pf_recovery_off
import io.github.samolego.canta.generated.resources.pf_recovery_on
import io.github.samolego.canta.ui.component.CantaDialog
import io.github.samolego.canta.ui.component.PasswordDialog
import io.github.samolego.canta.ui.component.ScreenTopBar
import io.github.samolego.canta.ui.component.SettingsChevron
import io.github.samolego.canta.ui.component.UserAvatar
import io.github.samolego.canta.ui.component.personAvatarUrl
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource

const val AccountRoute = "account"

private fun accountSummaryCacheKey(owner: String) = "account.security.summary.v1:$owner"
private fun accountDevicesCacheKey(owner: String) = "account.security.devices.v1:$owner"

@Composable
fun AccountCenter(
    owner: String,
    emailStore: UserEmailStore?,
    devices: AccountDevices,
    onEmailLogin: suspend (String, String, Long) -> UserEmailLoginResult,
    onEmailCodeLogin: suspend (String, String, Long) -> UserEmailLoginResult,
    onEmailSwitch: suspend (String, Long) -> UserEmailLoginResult,
    onSet: suspend (String) -> Boolean,
    onRestore: suspend (String) -> Boolean,
    onBack: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val cachedSummary = remember(owner) {
        owner.takeIf { it.isNotBlank() }?.let { ScreenCache.get<UserEmailAccountSummary>(accountSummaryCacheKey(it)) }
    }
    val cachedDevices = remember(owner) {
        owner.takeIf { it.isNotBlank() }?.let { ScreenCache.get<List<AccountDevice>>(accountDevicesCacheKey(it)) }
    }
    var currentUserId by remember(owner) { mutableStateOf(owner.toLongOrNull() ?: 0L) }
    var email by remember { mutableStateOf(cachedSummary?.email.orEmpty()) }
    var emailLoading by remember { mutableStateOf(cachedSummary == null) }
    var emailFailed by remember { mutableStateOf(false) }
    var emailReload by remember { mutableIntStateOf(0) }
    var showEmail by remember { mutableStateOf<String?>(null) }
    var showRecovery by remember { mutableStateOf(false) }
    var recoverySet by remember { mutableStateOf(cachedSummary?.recoveryConfigured == true) }
    var notice by remember { mutableStateOf<String?>(null) }
    var linkedAccounts by remember { mutableStateOf(cachedSummary?.accounts.orEmpty()) }
    var linkedLoading by remember { mutableStateOf(cachedSummary == null) }
    var switchingTo by remember { mutableStateOf<Long?>(null) }
    var devicesList by remember(owner) { mutableStateOf(cachedDevices.orEmpty()) }
    var devicesLoading by remember(owner) { mutableStateOf(cachedDevices == null) }
    var devicesFailed by remember(owner) { mutableStateOf(false) }
    var devicesReload by remember { mutableIntStateOf(0) }
    var removeDevice by remember { mutableStateOf<AccountDevice?>(null) }
    var removing by remember { mutableStateOf(false) }
    val boundNotice = stringResource(Res.string.pf_email_bound_notice)
    val loginNotice = stringResource(Res.string.pf_email_login_notice)
    val openEmail: (() -> Unit)? = when {
        emailLoading -> null
        emailFailed -> ({ emailReload += 1 })
        else -> ({ showEmail = if (email.isBlank()) "bind" else "login" })
    }

    // One summary request on entry / explicit refresh. It carries the stable device key so a
    // reinstall can recover the old account and its email without sending the user to bind again.
    LaunchedEffect(emailStore, emailReload) {
        emailLoading = cachedSummary == null && email.isBlank() && linkedAccounts.isEmpty()
        linkedLoading = cachedSummary == null && linkedAccounts.isEmpty()
        emailFailed = false
        if (emailStore == null) {
            emailLoading = false
            linkedLoading = false
            return@LaunchedEffect
        }
        val summary = emailStore.accountSummary()
        if (summary == null) {
            if (email.isBlank()) emailFailed = true
        } else {
            if (summary.currentUserId > 0L) currentUserId = summary.currentUserId
            email = summary.email
            recoverySet = summary.recoveryConfigured
            linkedAccounts = summary.accounts
            val cacheOwner = summary.currentUserId.takeIf { it > 0L }?.toString() ?: owner
            if (cacheOwner.isNotBlank()) {
                ScreenCache.put(accountSummaryCacheKey(cacheOwner), summary)
            }
        }
        linkedLoading = false
        emailLoading = false
    }
    LaunchedEffect(owner, devicesReload) {
        devicesLoading = cachedDevices == null && devicesList.isEmpty()
        devicesFailed = false
        if (owner.isBlank()) {
            devicesLoading = false
            return@LaunchedEffect
        }
        when (val result = devices.list()) {
            is AccountDevicesResult.Success -> {
                devicesList = result.devices
                ScreenCache.put(accountDevicesCacheKey(owner), result.devices)
            }
            AccountDevicesResult.Failed -> {
                if (devicesList.isEmpty()) devicesFailed = true
            }
        }
        devicesLoading = false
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
                emailReload++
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
    var showDevices by remember(owner) { mutableStateOf(false) }
    var revokeFailed by remember(removeDevice) { mutableStateOf(false) }
    val deviceLabel = when {
        devicesList.isNotEmpty() -> "${devicesList.size} 台设备"
        else -> "登录设备"
    }
    if (showDevices && removeDevice == null) {
        CantaDialog(
            onDismissRequest = { showDevices = false },
            title = "登录设备",
            scrollable = true,
            buttons = { TextButton(onClick = { showDevices = false }) { Text("关闭") } },
        ) {
            when {
                devicesLoading -> LoadingLine("正在读取设备")
                devicesFailed -> TextButton(onClick = { devicesReload++ }) { Text("读取失败，点此重试") }
                devicesList.isEmpty() -> EmptyLine("暂无设备记录")
                else -> devicesList.forEachIndexed { index, device ->
                    DeviceRow(device, canRemove = !device.current, onRemove = { removeDevice = device }, last = index == devicesList.lastIndex)
                }
            }
        }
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
                            val updated = devicesList.filterNot { it.id == target.id }
                            devicesList = updated
                            if (owner.isNotBlank()) ScreenCache.put(accountDevicesCacheKey(owner), updated)
                            notice = "已移除该设备的登录权限"
                            removeDevice = null
                        } else {
                            revokeFailed = true
                        }
                        removing = false
                    }
                }) { Text(stringResource(Res.string.ok)) }
            },
        ) {
            Text("「${target.name}」将退出当前账号，本地数据仍会保留。")
            if (revokeFailed) Text("移除失败，请稍后重试", color = MaterialTheme.colorScheme.error)
        }
    }

    Scaffold(
        topBar = { ScreenTopBar(onNavigateBack = onBack, title = "账号与安全") },
    ) { padding ->
        Column(
            modifier = Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            AccountPanel(title = "邮箱账号", subtitle = "一个邮箱，管理你的多个 UniCanta 账号") {
                AccountCard(
                    title = stringResource(Res.string.pf_email_title),
                    description = when {
                        emailLoading -> stringResource(Res.string.pf_email_loading)
                        emailFailed -> stringResource(Res.string.pf_email_load_failed)
                        email.isNotBlank() -> email
                        else -> stringResource(Res.string.pf_email_unbound)
                    },
                    badge = if (email.isNotBlank()) "已绑定" else "未绑定",
                    onClick = openEmail,
                )
                AccountCard(
                    title = "登录已有账号 / 换邮箱",
                    description = "使用密码或邮箱验证码登录",
                    onClick = { showEmail = "login" },
                )
                AccountCard(
                    title = stringResource(Res.string.pf_email_recover),
                    description = "忘记登录密码时，用邮箱验证码重新设置",
                    onClick = { showEmail = "recover" },
                    last = true,
                )
            }

            AccountPanel(title = "找回方式", subtitle = "已绑定邮箱时优先使用邮箱验证码") {
                Text(
                    text = "旧版本个人主页里设置的「密码」就是旧版恢复码；它不是登录密码。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                )
                if (recoverySet) {
                    SoftDivider()
                    AccountCard(
                        title = stringResource(Res.string.pf_recovery_label),
                        description = stringResource(Res.string.pf_recovery_desc),
                        badge = stringResource(Res.string.pf_recovery_on),
                        onClick = { showRecovery = true },
                        last = true,
                    )
                } else {
                    Text(
                        text = if (email.isBlank()) "先绑定邮箱，用邮箱验证码找回账号；旧版恢复码仍可继续使用。"
                        else "你已绑定邮箱，可以直接用邮箱找回账号，无需设置旧版恢复码。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                    )
                }
            }

            AccountPanel(title = "账号与设备") {
                val accounts = linkedAccounts.takeIf { email.isNotBlank() }.orEmpty()
                if (linkedLoading && accounts.isEmpty()) {
                    LoadingLine("正在加载账号")
                } else {
                    if (accounts.none { it.userId == currentUserId }) {
                        TextButton(enabled = switchingTo == null, onClick = { showDevices = true }) {
                            Text("登录设备" + if (devicesList.isEmpty()) "" else " · $deviceLabel")
                        }
                    }
                    accounts.forEachIndexed { index, account ->
                            LinkedAccountRow(
                                account = account,
                                selected = account.userId == currentUserId,
                                switching = switchingTo == account.userId,
                                enabled = switchingTo == null,
                                deviceLabel = deviceLabel,
                                onClick = {
                                    if (switchingTo != null) return@LinkedAccountRow
                                    if (account.userId == currentUserId) {
                                        showDevices = true
                                        return@LinkedAccountRow
                                    }
                                    val previousUserId = currentUserId
                                    currentUserId = account.userId
                                    switchingTo = account.userId
                                    notice = null
                                    scope.launch {
                                        val result = runCatching { onEmailSwitch(email, account.userId) }
                                            .getOrElse { UserEmailLoginResult(error = "service_unavailable") }
                                        switchingTo = null
                                        if (result.success) {
                                            currentUserId = result.userId
                                            ScreenCache.put(
                                                accountSummaryCacheKey(result.userId.toString()),
                                                UserEmailAccountSummary(
                                                    currentUserId = result.userId,
                                                    email = email,
                                                    recoveryConfigured = recoverySet,
                                                    accounts = linkedAccounts,
                                                ),
                                            )
                                            notice = "已切换到 ${result.displayName.ifBlank { "账号 #${result.userId}" }}"
                                        } else {
                                            currentUserId = previousUserId
                                            notice = switchError(result.error)
                                        }
                                    }
                                },
                                last = index == accounts.lastIndex,
                            )
                    }
                }
            }
            notice?.let {
                Text(
                    text = it,
                    color = MaterialTheme.colorScheme.primary,
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                )
            }
            Spacer(Modifier.height(12.dp))
        }
    }
}

@Composable
private fun AccountPanel(title: String, subtitle: String = "", content: @Composable () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Column(Modifier.padding(horizontal = 4.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            if (subtitle.isNotBlank()) Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Column(
            modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp))
                .background(MaterialTheme.colorScheme.surfaceContainerLow)
                .border(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f), RoundedCornerShape(24.dp)),
        ) { content() }
    }
}

@Composable
private fun AccountCard(
    title: String,
    description: String,
    onClick: (() -> Unit)?,
    badge: String = "",
    last: Boolean = false,
) {
    Column {
        Row(
            modifier = Modifier.fillMaxWidth().then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Medium)
                Text(description, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
            if (badge.isNotBlank()) {
                Text(badge, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(start = 8.dp))
            }
            if (onClick != null) SettingsChevron()
        }
        if (!last) SoftDivider()
    }
}

@Composable
private fun LinkedAccountRow(
    account: UserEmailAccount,
    selected: Boolean,
    switching: Boolean,
    enabled: Boolean,
    deviceLabel: String,
    onClick: () -> Unit,
    last: Boolean,
) {
    Column {
        Row(
            modifier = Modifier.fillMaxWidth().then(if (enabled) Modifier.clickable(onClick = onClick) else Modifier)
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            UserAvatar(
                name = account.displayName.ifBlank { "C" },
                url = personAvatarUrl(account.userId.toString()),
                size = 36.dp,
            )
            Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                Text(account.displayName.ifBlank { "账号 #${account.userId}" }, style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                val detail = listOfNotNull(
                    if (selected && !switching) "当前" else null,
                    if (account.displayName.isNotBlank()) "#${account.userId}" else null,
                ).joinToString(" · ")
                if (detail.isNotEmpty()) Text(detail, style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            when {
                switching -> CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                selected -> {
                    Text(deviceLabel, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                    SettingsChevron()
                }
                enabled -> Text("切换", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        if (!last) SoftDivider()
    }
}

@Composable
private fun DeviceRow(device: AccountDevice, canRemove: Boolean, onRemove: () -> Unit, last: Boolean) {
    Column {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(
                    text = device.name,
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
                Text("当前设备", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
            }
        }
        if (!last) SoftDivider()
    }
}

@Composable
private fun SoftDivider() {
    Box(Modifier.fillMaxWidth().padding(horizontal = 16.dp).height(1.dp).background(MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)))
}

@Composable
private fun LoadingLine(text: String) {
    Row(modifier = Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
        CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
        Text(text + "…", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(start = 10.dp))
    }
}

@Composable
private fun EmptyLine(text: String) {
    Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(16.dp))
}

private fun switchError(error: String): String = when (error) {
    "account_not_linked" -> "这个账号没有绑定当前邮箱，请重新登录验证"
    "email_not_linked" -> "当前登录状态不属于这个邮箱，请重新登录验证"
    "unauthorized", "identity_unavailable" -> "登录状态已失效，请重新登录"
    "banned" -> "当前账号状态异常"
    "network_error" -> "网络连接失败，请稍后重试"
    else -> "账号切换失败，请稍后重试"
}
