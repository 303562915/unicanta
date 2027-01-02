package io.github.samolego.canta.ui.lock

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.backhandler.BackHandler
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import io.github.samolego.canta.core.CantaPlatform
import io.github.samolego.canta.ui.component.ScreenTopBar
import io.github.samolego.canta.util.currentTimeMillis
import kotlinx.coroutines.delay

/**
 * Credential gate shown before the hidden learning entry opens the original home page.
 * Legacy and malformed credential configurations fail closed. Biometric success is accepted only
 * through the platform callback; platforms that implement the documented no-op success convention
 * therefore keep their existing behavior.
 */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun LearningPrivacyGate(
    platform: CantaPlatform,
    mode: LaunchUnlockMode,
    pattern: String = "",
    passwordVerifier: String = "",
    onCancel: () -> Unit,
    onUnlocked: () -> Unit,
    /** Called only after an authenticated device-biometric / device-credential recovery succeeds. */
    onRecover: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    BackHandler(enabled = true) { onCancel() }
    var typedPattern by remember(mode, pattern) { mutableStateOf("") }
    var password by remember(mode, passwordVerifier) { mutableStateOf("") }
    var message by remember(mode, pattern, passwordVerifier) { mutableStateOf<String?>(null) }
    var passwordFailures by remember(mode, passwordVerifier) {
        mutableIntStateOf(LearningPasswordThrottle.failuresNow())
    }
    var lockoutUntil by remember(mode, passwordVerifier) {
        mutableLongStateOf(LearningPasswordThrottle.lockoutUntilNow())
    }
    var now by remember { mutableLongStateOf(currentTimeMillis()) }
    val locked = lockoutUntil > now

    LaunchedEffect(lockoutUntil) {
        while (lockoutUntil > currentTimeMillis()) {
            now = currentTimeMillis()
            delay(1_000L)
        }
        now = currentTimeMillis()
        if (lockoutUntil != 0L && now >= lockoutUntil) {
            lockoutUntil = 0L
            passwordFailures = 0
            LearningPasswordThrottle.reset()
            message = null
        }
    }

    val expectedPattern = remember(pattern) { pattern.takeIf { LaunchPattern.isValid(it) } ?: "" }
    val tryPattern: (String) -> Unit = patternAttempt@{ next ->
        if (locked) return@patternAttempt
        typedPattern = next
        message = null
        if (expectedPattern.isEmpty() || !LaunchPattern.isValid(expectedPattern)) {
            typedPattern = ""
            message = "凭证未正确配置，请返回设置页配置后再试。"
        } else if (!expectedPattern.startsWith(next)) {
            typedPattern = ""
            val failure = LearningPasswordThrottle.recordFailure(currentTimeMillis())
            passwordFailures = failure.first
            if (failure.second > 0L) {
                lockoutUntil = failure.second
                message = "连续 5 次错误，已锁定 30 秒。"
            } else {
                message = "顺序不匹配（${5 - failure.first} 次后锁定）。"
            }
        } else if (next.length == expectedPattern.length && LaunchPattern.matches(next, expectedPattern)) {
            LearningPasswordThrottle.reset()
            onUnlocked()
        }
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        topBar = { ScreenTopBar(title = "学习隐私验证", onNavigateBack = onCancel) },
    ) { padding ->
        Column(
            modifier = Modifier.fillMaxSize().padding(padding).padding(horizontal = 24.dp, vertical = 20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            when (mode) {
                LaunchUnlockMode.Legacy -> {
                    Text("尚未配置可用的隐私凭证。请返回主页并在设置中配置九宫格、密码或生物识别。")
                }
                LaunchUnlockMode.Pattern -> {
                    Text("按设置时的固定顺序点击数字格。", style = MaterialTheme.typography.bodyLarge)
                    Spacer(Modifier.height(18.dp))
                    (0..2).forEach { row ->
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            (1..3).forEach { col ->
                                val cell = (row * 3 + col).toString()
                                OutlinedButton(
                                    onClick = { tryPattern(typedPattern + cell) },
                                    enabled = !locked && cell !in typedPattern,
                                    modifier = Modifier.width(76.dp).height(64.dp),
                                    contentPadding = PaddingValues(0.dp),
                                ) { Text(cell, style = MaterialTheme.typography.titleLarge) }
                            }
                        }
                        Spacer(Modifier.height(10.dp))
                    }
                    Text("已输入 ${typedPattern.length} 格", style = MaterialTheme.typography.bodyMedium)
                    if (locked) {
                        val secondsLeft = ((lockoutUntil - now + 999L) / 1_000L).toInt().coerceAtLeast(1)
                        Text("请等待 $secondsLeft 秒后重试。", color = MaterialTheme.colorScheme.error)
                    }
                    TextButton(onClick = { typedPattern = ""; message = null }) { Text("重置") }
                }
                LaunchUnlockMode.Password -> {
                    Text("输入隐私密码", style = MaterialTheme.typography.bodyLarge)
                    Spacer(Modifier.height(12.dp))
                    PasswordField(
                        value = password,
                        onValueChange = { password = it; message = null },
                        enabled = !locked,
                        label = "密码",
                    )
                    Spacer(Modifier.height(10.dp))
                    Button(
                        onClick = {
                            if (LaunchPassword.matches(password, passwordVerifier)) {
                                password = ""
                                passwordFailures = 0
                                LearningPasswordThrottle.reset()
                                onUnlocked()
                            } else {
                                password = ""
                                val failure = LearningPasswordThrottle.recordFailure(currentTimeMillis())
                                passwordFailures = failure.first
                                if (failure.second > 0L) {
                                    lockoutUntil = failure.second
                                    message = "连续 5 次错误，已锁定 30 秒。"
                                } else {
                                    message = "密码错误（${5 - failure.first} 次后锁定）。"
                                }
                            }
                        },
                        enabled = !locked && password.isNotEmpty() && LaunchPassword.isValidVerifier(passwordVerifier),
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text("验证") }
                    if (locked) {
                        val secondsLeft = ((lockoutUntil - now + 999L) / 1_000L).toInt().coerceAtLeast(1)
                        Text("请等待 $secondsLeft 秒后重试。", color = MaterialTheme.colorScheme.error)
                    }
                }
                LaunchUnlockMode.Biometric -> {
                    Text("使用设备生物识别验证。", style = MaterialTheme.typography.bodyLarge)
                    Spacer(Modifier.height(14.dp))
                    if (platform.supportsSecureBiometricAuthentication) {
                        Button(
                            onClick = {
                                platform.requireBiometric(
                                    title = "学习隐私验证",
                                    subtitle = "验证成功后进入学习主页",
                                ) { onUnlocked() }
                            },
                        ) { Text("使用生物识别") }
                    } else {
                        Text(
                            "当前平台没有可用的系统生物识别验证，请改用密码、九宫格或取消返回。",
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                }
            }
            if (onRecover != null && mode != LaunchUnlockMode.Biometric &&
                platform.supportsSecureBiometricAuthentication
            ) {
                Spacer(Modifier.height(10.dp))
                TextButton(
                    onClick = {
                        platform.requireBiometric(
                            title = "恢复学习入口",
                            subtitle = "验证设备身份后恢复访问并重新配置隐私凭证",
                        ) { onRecover() }
                    },
                ) { Text("忘记凭证？验证设备身份恢复") }
            }
            message?.let {
                Spacer(Modifier.height(12.dp))
                Text(it, color = MaterialTheme.colorScheme.error)
            }
            Spacer(Modifier.height(18.dp))
            TextButton(onClick = onCancel) { Text("取消并返回学习主页") }
        }
    }
}

@Composable
private fun PasswordField(
    value: String,
    onValueChange: (String) -> Unit,
    enabled: Boolean,
    label: String,
) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        modifier = Modifier.fillMaxWidth(),
        singleLine = true,
        enabled = enabled,
        visualTransformation = PasswordVisualTransformation(),
        label = { Text(label) },
    )
}

private const val PASSWORD_LOCKOUT_MILLIS = 30_000L

/** Process-wide lockout so dismissing and reopening the gate cannot reset the five-attempt limit. */
private object LearningPasswordThrottle {
    private var failures = 0
    private var lockoutUntil = 0L

    private fun clearExpired(now: Long) {
        if (lockoutUntil != 0L && now >= lockoutUntil) {
            failures = 0
            lockoutUntil = 0L
        }
    }

    fun failuresNow(now: Long = currentTimeMillis()): Int {
        clearExpired(now)
        return failures
    }

    fun lockoutUntilNow(now: Long = currentTimeMillis()): Long {
        clearExpired(now)
        return lockoutUntil
    }

    /** Returns (failure count, lockout-until epoch millis or 0). */
    fun recordFailure(now: Long): Pair<Int, Long> {
        clearExpired(now)
        if (lockoutUntil > now) return failures to lockoutUntil
        failures += 1
        if (failures >= 5) {
            failures = 0
            lockoutUntil = now + PASSWORD_LOCKOUT_MILLIS
            return 5 to lockoutUntil
        }
        return failures to 0L
    }

    fun reset() {
        failures = 0
        lockoutUntil = 0L
    }
}
