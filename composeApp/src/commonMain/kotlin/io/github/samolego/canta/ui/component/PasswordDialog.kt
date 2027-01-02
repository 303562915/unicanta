package io.github.samolego.canta.ui.component

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import io.github.samolego.canta.generated.resources.Res
import io.github.samolego.canta.generated.resources.cancel
import io.github.samolego.canta.generated.resources.pf_recovery_code_label
import io.github.samolego.canta.generated.resources.pf_recovery_confirm_label
import io.github.samolego.canta.generated.resources.pf_recovery_failed
import io.github.samolego.canta.generated.resources.pf_recovery_hint
import io.github.samolego.canta.generated.resources.pf_recovery_hide_code
import io.github.samolego.canta.generated.resources.pf_recovery_mismatch
import io.github.samolego.canta.generated.resources.pf_recovery_mode_restore
import io.github.samolego.canta.generated.resources.pf_recovery_mode_set
import io.github.samolego.canta.generated.resources.pf_recovery_restore
import io.github.samolego.canta.generated.resources.pf_recovery_restore_description
import io.github.samolego.canta.generated.resources.pf_recovery_restore_title
import io.github.samolego.canta.generated.resources.pf_recovery_restored
import io.github.samolego.canta.generated.resources.pf_recovery_saved
import io.github.samolego.canta.generated.resources.pf_recovery_set
import io.github.samolego.canta.generated.resources.pf_recovery_set_description
import io.github.samolego.canta.generated.resources.pf_recovery_set_title
import io.github.samolego.canta.generated.resources.pf_recovery_show_code
import io.github.samolego.canta.generated.resources.pf_recovery_too_short
import io.github.samolego.canta.util.DeviceIdentity
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource

@Composable
private fun RecoveryCodeField(
    fieldValue: String,
    label: String,
    hint: String,
    visible: Boolean,
    onToggleVisibility: () -> Unit,
    onValueChange: (String) -> Unit,
) {
    OutlinedTextField(
        value = fieldValue,
        onValueChange = onValueChange,
        modifier = Modifier.fillMaxWidth(),
        textStyle = MaterialTheme.typography.bodyMedium,
        shape = RoundedCornerShape(12.dp),
        singleLine = true,
        label = { Text(label) },
        placeholder = { Text(hint, style = MaterialTheme.typography.bodySmall) },
        visualTransformation = if (visible) VisualTransformation.None else PasswordVisualTransformation(),
        trailingIcon = {
            IconButton(onClick = onToggleVisibility) {
                Icon(
                    imageVector = if (visible) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility,
                    contentDescription = stringResource(
                        if (visible) Res.string.pf_recovery_hide_code else Res.string.pf_recovery_show_code,
                    ),
                )
            }
        },
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done),
    )
}

/**
 * 备用账号恢复码：设置与找回是两个明确模式，共用现有回调以保持调用端兼容。
 *
 * 两个动作都必须点各自的明确按钮才会提交；键盘完成键不会触发设置或找回。恢复码默认遮罩，
 * 设置时要求再次确认，弹窗不展示设备标识。
 */
@Suppress("UNUSED_PARAMETER")
@Composable
fun PasswordDialog(
    androidId: String,
    onDismiss: () -> Unit,
    onSet: suspend (String) -> Boolean,
    onRestore: suspend (String) -> Boolean,
    /** 自动弹出时多说一句「为什么现在问你」，手动打开时不用。 */
    reason: String? = null,
) {
    var mode by rememberSaveable { mutableStateOf("set") }
    var value by rememberSaveable { mutableStateOf("") }
    var confirmation by rememberSaveable { mutableStateOf("") }
    var visible by rememberSaveable { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()

    val tooShort = stringResource(Res.string.pf_recovery_too_short)
    val mismatch = stringResource(Res.string.pf_recovery_mismatch)
    val failed = stringResource(Res.string.pf_recovery_failed)
    val saved = stringResource(Res.string.pf_recovery_saved)
    val restored = stringResource(Res.string.pf_recovery_restored)
    val hintText = stringResource(Res.string.pf_recovery_hint)
    val trimmed = value.trim()
    val longEnough = trimmed.length >= DeviceIdentity.RECOVERY_CODE_MIN
    val matches = mode != "set" || trimmed == confirmation.trim()
    val canSubmit = longEnough && matches && !busy

    fun chooseMode(next: String) {
        if (busy || mode == next) return
        mode = next
        value = ""
        confirmation = ""
        visible = false
        message = null
    }

    fun submit() {
        if (busy) return
        if (!longEnough) {
            message = tooShort
            return
        }
        if (mode == "set" && !matches) {
            message = mismatch
            return
        }
        val action = if (mode == "set") onSet else onRestore
        val successText = if (mode == "set") saved else restored
        scope.launch {
            busy = true
            message = null
            val ok = runCatching { action(trimmed) }.getOrDefault(false)
            busy = false
            if (ok) {
                value = ""
                confirmation = ""
                visible = false
            }
            message = if (ok) successText else failed
        }
    }

    CantaDialog(
        onDismissRequest = { if (!busy) onDismiss() },
        title = stringResource(
            if (mode == "set") Res.string.pf_recovery_set_title else Res.string.pf_recovery_restore_title,
        ),
        buttons = {
            TextButton(onClick = onDismiss, enabled = !busy) { Text(stringResource(Res.string.cancel)) }
            TextButton(onClick = { submit() }, enabled = canSubmit) {
                Text(stringResource(if (mode == "set") Res.string.pf_recovery_set else Res.string.pf_recovery_restore))
            }
        },
    ) {
        Column {
            reason?.let { line ->
                Text(
                    text = line,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.padding(bottom = 8.dp),
                )
            }
            Text(
                text = stringResource(
                    if (mode == "set") Res.string.pf_recovery_set_description
                    else Res.string.pf_recovery_restore_description,
                ),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(bottom = 10.dp),
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f))
                    .padding(4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                listOf("set", "restore").forEach { option ->
                    val selected = mode == option
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(9.dp))
                            .background(
                                if (selected) MaterialTheme.colorScheme.primaryContainer
                                else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0f),
                            )
                            .clickable(enabled = !busy) { chooseMode(option) }
                            .padding(horizontal = 8.dp, vertical = 10.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = stringResource(
                                if (option == "set") Res.string.pf_recovery_mode_set
                                else Res.string.pf_recovery_mode_restore,
                            ),
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                            color = if (selected) MaterialTheme.colorScheme.onPrimaryContainer
                            else MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
            androidx.compose.foundation.layout.Spacer(Modifier.height(8.dp))
            RecoveryCodeField(
                fieldValue = value,
                label = stringResource(Res.string.pf_recovery_code_label),
                hint = hintText,
                visible = visible,
                onToggleVisibility = { visible = !visible },
                onValueChange = { value = it.take(200); message = null },
            )
            if (mode == "set") {
                androidx.compose.foundation.layout.Spacer(Modifier.height(8.dp))
                RecoveryCodeField(
                    fieldValue = confirmation,
                    label = stringResource(Res.string.pf_recovery_confirm_label),
                    hint = hintText,
                    visible = visible,
                    onToggleVisibility = { visible = !visible },
                    onValueChange = { confirmation = it.take(200); message = null },
                )
                if (confirmation.isNotEmpty() && !matches) {
                    Text(
                        text = mismatch,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.padding(top = 6.dp),
                    )
                }
            }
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
