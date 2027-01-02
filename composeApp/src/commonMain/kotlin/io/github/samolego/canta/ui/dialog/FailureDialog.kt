package io.github.samolego.canta.ui.dialog

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import io.github.samolego.canta.data.history.OperationKind
import io.github.samolego.canta.generated.resources.Res
import io.github.samolego.canta.generated.resources.ok
import io.github.samolego.canta.ui.component.CantaDialog
import io.github.samolego.canta.ui.screen.DOWNLOAD_PAGE_URL
import org.jetbrains.compose.resources.stringResource
import io.github.samolego.canta.generated.resources.fd_details
import io.github.samolego.canta.generated.resources.fd_disable
import io.github.samolego.canta.generated.resources.fd_download_hint
import io.github.samolego.canta.generated.resources.fd_enable
import io.github.samolego.canta.generated.resources.fd_many_refused
import io.github.samolego.canta.generated.resources.fd_one_refused
import io.github.samolego.canta.generated.resources.fd_open_download
import io.github.samolego.canta.generated.resources.fd_reinstall
import io.github.samolego.canta.generated.resources.fd_uninstall

/**
 * Why a batch did nothing at all — the case the app used to answer with silence.
 *
 * One block per distinct reason: a batch of ten usually fails for one cause, and repeating the
 * same sentence ten times buries it. Each block is the device's refusal in words that can be acted
 * on, then the next step worth trying.
 *
 * @param attempts how many packages the batch tried in total.
 * @param reasons what the device said and what to do about it, already distinct.
 * @param kind what was being attempted: it titles the dialog.
 * @param onOpenDownloadPage where to send someone whose apps would not come back: our own download
 *   page, printed in full so the link can also be copied and passed on by hand.
 */
@Composable
fun FailureDialog(
    attempts: Int,
    reasons: List<Pair<String, String>>,
    kind: OperationKind,
    onDismissRequest: () -> Unit,
    onOpenDownloadPage: (() -> Unit)? = null,
) {
    CantaDialog(
        onDismissRequest = onDismissRequest,
        title = when (kind) {
            OperationKind.UNINSTALL -> stringResource(Res.string.fd_uninstall)
            OperationKind.REINSTALL -> stringResource(Res.string.fd_reinstall)
            OperationKind.DISABLE -> stringResource(Res.string.fd_disable)
            OperationKind.ENABLE -> stringResource(Res.string.fd_enable)
        },
        dismissible = false,
        scrollable = true,
        buttons = {
            TextButton(onClick = onDismissRequest) { Text(stringResource(Res.string.ok)) }
        },
    ) {
        Column {
            Text(
                text = if (attempts == 1) {
                    stringResource(Res.string.fd_one_refused)
                } else {
                    stringResource(Res.string.fd_many_refused, attempts)
                },
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Bold,
            )
            reasons.forEach { (reason, advice) ->
                Spacer(Modifier.height(10.dp))
                Text(
                    text = reason,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.error,
                )
                if (advice.isNotEmpty()) {
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = advice,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            Spacer(Modifier.height(12.dp))
            Text(
                text = stringResource(Res.string.fd_details),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (onOpenDownloadPage != null) {
                Spacer(Modifier.height(12.dp))
                Text(
                    text = stringResource(Res.string.fd_download_hint, DOWNLOAD_PAGE_URL),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                TextButton(onClick = onOpenDownloadPage) { Text(stringResource(Res.string.fd_open_download)) }
            }
        }
    }
}