package io.github.samolego.canta.ui.dialog

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import io.github.samolego.canta.data.app.AppBadgeInfo
import io.github.samolego.canta.generated.resources.Res
import io.github.samolego.canta.generated.resources.got_it
import io.github.samolego.canta.ui.component.AppBadge
import io.github.samolego.canta.ui.component.CantaDialog
import io.github.samolego.canta.ui.component.WIDE_DIALOG_WIDTH
import org.jetbrains.compose.resources.stringResource
import io.github.samolego.canta.generated.resources.eb_disable
import io.github.samolego.canta.generated.resources.eb_extra
import io.github.samolego.canta.generated.resources.eb_remove
import io.github.samolego.canta.generated.resources.eb_body
import io.github.samolego.canta.generated.resources.eb_colors

/** Explains what each bloat-list badge means. */
@Composable
fun ExplainBadgesDialog(
    onDismissRequest: () -> Unit,
    capabilityBadgesOn: Boolean = false,
    onToggleCapabilityBadges: () -> Unit = {},
) {
    CantaDialog(
        onDismissRequest = onDismissRequest,
        widthFraction = WIDE_DIALOG_WIDTH,
        buttons = {
            TextButton(onClick = onDismissRequest) { Text(stringResource(Res.string.got_it)) }
        },
    ) {
        LazyColumn(modifier = Modifier.fillMaxWidth().weight(1f, fill = false)) {
            item(key = "capability") {
                Column(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
                        verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
                        horizontalArrangement = androidx.compose.foundation.layout.Arrangement.SpaceBetween,
                    ) {
                        Text(
                            text = stringResource(Res.string.eb_extra),
                            style = MaterialTheme.typography.titleSmall,
                        )
                        Switch(checked = capabilityBadgesOn, onCheckedChange = { onToggleCapabilityBadges() })
                    }
                    Text(
                        text = stringResource(Res.string.eb_body),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    androidx.compose.material3.HorizontalDivider(modifier = Modifier.padding(top = 8.dp))
                }
            }
            items(AppBadgeInfo.entries) { badgeInfo ->
                Row(modifier = Modifier.padding(vertical = 8.dp).fillMaxWidth()) {
                    Box(modifier = Modifier.weight(2f)) { AppBadge(type = badgeInfo) }
                    Text(
                        text = stringResource(badgeInfo.description),
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.weight(3f)
                    )
                }
            }
            // 移除与停用两枚标记共用相同的能力说明，避免把结论误读为包自身属性。
            item(key = "capability-details") {
                Column(modifier = Modifier.padding(top = 8.dp)) {
                    Text(
                        text = stringResource(Res.string.eb_remove),
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(top = 6.dp),
                    )
                    Text(
                        text = stringResource(Res.string.eb_disable),
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(top = 2.dp),
                    )
                    Text(
                        text = stringResource(Res.string.eb_colors),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 6.dp),
                    )
                }
            }
        }
    }
}
