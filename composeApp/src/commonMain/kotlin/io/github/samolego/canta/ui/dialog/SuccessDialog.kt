package io.github.samolego.canta.ui.dialog

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import io.github.samolego.canta.core.CantaPlatform
import io.github.samolego.canta.data.history.OperationKind
import io.github.samolego.canta.generated.resources.Res
import io.github.samolego.canta.generated.resources.ok
import io.github.samolego.canta.generated.resources.success
import io.github.samolego.canta.generated.resources.success_disabled
import io.github.samolego.canta.generated.resources.success_enabled
import io.github.samolego.canta.generated.resources.success_reinstalled
import io.github.samolego.canta.generated.resources.success_uninstalled
import io.github.samolego.canta.generated.resources.sd_export_restore
import io.github.samolego.canta.generated.resources.sd_keep_exit
import io.github.samolego.canta.generated.resources.sd_step_export
import io.github.samolego.canta.generated.resources.sd_step_remember
import io.github.samolego.canta.generated.resources.sd_step_usb
import io.github.samolego.canta.generated.resources.sd_warning
import io.github.samolego.canta.ui.component.CantaDialog
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource
import org.jetbrains.compose.resources.StringResource

@Composable
fun SuccessDialog(
    platform: CantaPlatform,
    count: Int,
    /** What the batch did, which is what the line below says it did. */
    kind: OperationKind,
    onDismissRequest: () -> Unit,
    /**
     * Opens the restore-script picker. Only an uninstall passes it: putting packages back is a
     * reinstall, and freezing is undone by one tap — neither leaves the phone needing a rescue file.
     */
    onExportRestore: (() -> Unit)? = null,
) {
    CantaDialog(
        onDismissRequest = onDismissRequest,
        title = stringResource(Res.string.success, "🎉"),
        dismissible = false,
        scrollable = true,
        buttons = {
            if (onExportRestore != null) {
                TextButton(onClick = onExportRestore) { Text(stringResource(Res.string.sd_export_restore)) }
            }
            TextButton(onClick = onDismissRequest) { Text(stringResource(Res.string.ok)) }
        },
    ) {
        Text(
            text = pluralStringResource(
                when (kind) {
                    OperationKind.UNINSTALL -> Res.plurals.success_uninstalled
                    OperationKind.REINSTALL -> Res.plurals.success_reinstalled
                    OperationKind.DISABLE -> Res.plurals.success_disabled
                    OperationKind.ENABLE -> Res.plurals.success_enabled
                },
                count,
                count
            ),
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.Bold,
        )
        // 卸载之后、重启之前：这一刻手机看起来完全正常，真正出问题的是下一次开机。
        // 所以清单放在成功提示里——人刚删完东西、正准备重启，是唯一会读它的时候。
        if (onExportRestore != null) {
            val colors = MaterialTheme.colorScheme
            Spacer(Modifier.height(12.dp))
            Text(
                text = stringResource(Res.string.sd_keep_exit),
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold,
                color = colors.onSurface,
            )
            Text(
                text = stringResource(Res.string.sd_step_usb),
                style = MaterialTheme.typography.bodySmall,
                color = colors.onSurfaceVariant,
            )
            Text(
                text = stringResource(Res.string.sd_step_export),
                style = MaterialTheme.typography.bodySmall,
                color = colors.onSurfaceVariant,
            )
            Text(
                text = stringResource(Res.string.sd_step_remember),
                style = MaterialTheme.typography.bodySmall,
                color = colors.onSurfaceVariant,
            )
            Text(
                text = stringResource(Res.string.sd_warning),
                style = MaterialTheme.typography.bodySmall,
                color = colors.error,
            )
        }
    }
}
