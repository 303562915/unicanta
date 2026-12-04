package io.github.samolego.canta.ui.dialog

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import io.github.samolego.canta.ui.component.CantaDialog
import io.github.samolego.canta.generated.resources.Res
import io.github.samolego.canta.generated.resources.rb_continue
import io.github.samolego.canta.generated.resources.rb_hint
import io.github.samolego.canta.generated.resources.rb_skip
import io.github.samolego.canta.generated.resources.rb_title
import org.jetbrains.compose.resources.stringResource

/** Most package names listed in the resume dialog; the rest is summarised. */
private const val MAX_SHOWN = 8

/**
 * Shown once at start when an uninstall batch never finished: the app went away, or the device
 * was unplugged, in the middle of it. The packages below never got an answer — not refused,
 * simply never tried — and the selection that named them died with the screen.
 *
 * Finishing is offered rather than done: apps that were already handled are not on the list, but
 * only the user knows whether the batch was abandoned on purpose.
 */
@Composable
fun ResumeBatchDialog(
    packages: List<String>,
    onResume: () -> Unit,
    onDismiss: () -> Unit,
) {
    val shown = packages.take(MAX_SHOWN)
    val rest = packages.size - shown.size

    CantaDialog(
        onDismissRequest = onDismiss,
        title = stringResource(Res.string.rb_title),
        buttons = {
            TextButton(onClick = onDismiss) { Text(stringResource(Res.string.rb_skip)) }
            TextButton(onClick = onResume) { Text(stringResource(Res.string.rb_continue)) }
        },
    ) {
        Text(
            text = "上次那批卸载没走完，这 ${packages.size} 个还没动手：" +
                shown.joinToString(", ") + if (rest > 0) ", …" else "",
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            text = stringResource(Res.string.rb_hint),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}