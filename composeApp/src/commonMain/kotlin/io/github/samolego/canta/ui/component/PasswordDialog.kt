package io.github.samolego.canta.ui.component

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import io.github.samolego.canta.generated.resources.Res
import io.github.samolego.canta.generated.resources.cancel
import io.github.samolego.canta.generated.resources.pf_recovery_device_id
import io.github.samolego.canta.generated.resources.pf_recovery_device_id_none
import io.github.samolego.canta.generated.resources.pf_recovery_failed
import io.github.samolego.canta.generated.resources.pf_recovery_hint
import io.github.samolego.canta.generated.resources.pf_recovery_label
import io.github.samolego.canta.generated.resources.pf_recovery_restore
import io.github.samolego.canta.generated.resources.pf_recovery_restored
import io.github.samolego.canta.generated.resources.pf_recovery_saved
import io.github.samolego.canta.generated.resources.pf_recovery_set
import io.github.samolego.canta.generated.resources.pf_recovery_too_short
import io.github.samolego.canta.util.DeviceIdentity
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource

/**
 * 身份密码：一个输入框，两种动作。
 *
 * 「设为密码」把当前身份绑到这个口令上；「用密码找回」反过来，凭口令把原来那个身份收回来。
 * 两个动作都要等后端答话，所以按下去先锁按钮，答完给一句实话（成功/失败各一句），**不关窗**：
 * 失败的常见原因（口令被占用、断网）需要用户改一个再试，关掉就得重进。
 *
 * 单独抽成一个组件，是因为**两个地方**要用它：个人设置页的那一行，以及启动时设备标识不可用
 * （`ANDROID_ID` 空 / 全零 / 全 F）自动弹出的那一次。两处行为必须完全一致，各写一份迟早跑偏。
 */
@Composable
fun PasswordDialog(
    androidId: String,
    onDismiss: () -> Unit,
    onSet: suspend (String) -> Boolean,
    onRestore: suspend (String) -> Boolean,
    /** 自动弹出时多说一句「为什么现在问你」，手动打开时不用。 */
    reason: String? = null,
) {
    var value by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()

    val tooShort = stringResource(Res.string.pf_recovery_too_short)
    val failed = stringResource(Res.string.pf_recovery_failed)
    val saved = stringResource(Res.string.pf_recovery_saved)
    val restored = stringResource(Res.string.pf_recovery_restored)
    val hintText = stringResource(Res.string.pf_recovery_hint)
    val setLabel = stringResource(Res.string.pf_recovery_set)
    val restoreLabel = stringResource(Res.string.pf_recovery_restore)

    val trimmed = value.trim()
    val longEnough = trimmed.length >= DeviceIdentity.RECOVERY_CODE_MIN

    fun submit(block: suspend (String) -> Boolean, okText: String) {
        if (!longEnough || busy) {
            message = tooShort
            return
        }
        scope.launch {
            busy = true
            message = null
            val ok = runCatching { block(trimmed) }.getOrDefault(false)
            busy = false
            message = if (ok) okText else failed
        }
    }

    CantaDialog(
        onDismissRequest = { if (!busy) onDismiss() },
        title = stringResource(Res.string.pf_recovery_label),
        buttons = {
            TextButton(onClick = onDismiss, enabled = !busy) { Text(stringResource(Res.string.cancel)) }
            TextButton(onClick = { submit(onRestore, restored) }, enabled = !busy) { Text(restoreLabel) }
            TextButton(onClick = { submit(onSet, saved) }, enabled = !busy) { Text(setLabel) }
        },
    ) {
        Column {
            // 自动弹出那一次先说一句为什么：否则用户打开软件就撞上一个没头没尾的输入框。
            reason?.let { line ->
                Text(
                    text = line,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.padding(bottom = 8.dp),
                )
            }
            // 设备标识：这台机器要设密码的原因就写在上面——读不到它，设备键只能靠一份文件。
            Text(
                text = if (androidId.isBlank()) {
                    stringResource(Res.string.pf_recovery_device_id_none)
                } else {
                    stringResource(Res.string.pf_recovery_device_id, androidId)
                },
                style = MaterialTheme.typography.bodySmall,
                fontFamily = FontFamily.Monospace,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(bottom = 8.dp),
            )
            OutlinedTextField(
                value = value,
                onValueChange = { value = it },
                modifier = Modifier.fillMaxWidth(),
                textStyle = MaterialTheme.typography.bodyMedium,
                shape = RoundedCornerShape(10.dp),
                singleLine = true,
                placeholder = {
                    Text(text = hintText, style = MaterialTheme.typography.bodySmall)
                },
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { submit(onSet, saved) }),
            )
            if (!longEnough && trimmed.isNotEmpty()) {
                Text(
                    text = tooShort,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.padding(top = 6.dp),
                )
            }
            message?.let { line ->
                Text(
                    text = line,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (line == saved || line == restored) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.error
                    },
                    modifier = Modifier.padding(top = 6.dp),
                )
            }
        }
    }
}
