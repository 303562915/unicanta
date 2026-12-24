package io.github.samolego.canta.ui.dialog

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.DisabledByDefault
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import io.github.samolego.canta.data.app.AppBadgeInfo
import io.github.samolego.canta.generated.resources.Res
import io.github.samolego.canta.generated.resources.cap_can_disable
import io.github.samolego.canta.generated.resources.cap_can_remove
import io.github.samolego.canta.generated.resources.eb_disable
import io.github.samolego.canta.generated.resources.eb_extra
import io.github.samolego.canta.generated.resources.eb_remove
import io.github.samolego.canta.generated.resources.eb_body
import io.github.samolego.canta.generated.resources.got_it
import io.github.samolego.canta.ui.component.AppBadge
import io.github.samolego.canta.ui.component.AppBadgeContent
import io.github.samolego.canta.ui.component.CantaDialog
import io.github.samolego.canta.ui.component.WIDE_DIALOG_WIDTH
import org.jetbrains.compose.resources.stringResource

/**
 * Explains what each bloat-list badge means.
 *
 * 默认只显示简写（徽标本身的短标签）：点一行才展开名字与详细说明，「可卸 / 可停」两枚也用
 * 和列表里同一套颜色与图标（AppTile 的 CapabilityChip）。颜色含义不另写一句介绍。
 */
@Composable
fun ExplainBadgesDialog(
    onDismissRequest: () -> Unit,
    capabilityBadgesOn: Boolean = false,
    onToggleCapabilityBadges: () -> Unit = {},
) {
    val expanded = remember { mutableStateMapOf<String, Boolean>() }
    fun toggle(key: String) {
        expanded[key] = expanded[key] != true
    }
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
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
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
                    HorizontalDivider(modifier = Modifier.padding(top = 8.dp))
                }
            }
            items(AppBadgeInfo.entries) { badgeInfo ->
                val key = "badge:${badgeInfo.name}"
                val open = expanded[key] == true
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { toggle(key) }
                        .padding(vertical = 8.dp),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        AppBadge(type = badgeInfo)
                        if (open) {
                            Text(
                                text = stringResource(badgeInfo.nameRes),
                                style = MaterialTheme.typography.bodySmall,
                                modifier = Modifier.padding(start = 8.dp),
                            )
                        }
                    }
                    if (open) {
                        Text(
                            text = stringResource(badgeInfo.description),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(top = 4.dp),
                        )
                    }
                }
            }
            // 可卸 / 可停：和列表里同一套颜色（允许 = secondary）与图标，默认只摆简写，点开才看说明。
            item(key = "capability-details") {
                Column(modifier = Modifier.padding(top = 8.dp)) {
                    CapabilityDetailRow(
                        label = stringResource(Res.string.cap_can_remove),
                        detail = stringResource(Res.string.eb_remove),
                        icon = Icons.Default.Delete,
                        open = expanded["cap:remove"] == true,
                        onClick = { toggle("cap:remove") },
                    )
                    CapabilityDetailRow(
                        label = stringResource(Res.string.cap_can_disable),
                        detail = stringResource(Res.string.eb_disable),
                        icon = Icons.Default.DisabledByDefault,
                        open = expanded["cap:disable"] == true,
                        onClick = { toggle("cap:disable") },
                    )
                }
            }
        }
    }
}

@Composable
private fun CapabilityDetailRow(
    label: String,
    detail: String,
    icon: ImageVector,
    open: Boolean,
    onClick: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(vertical = 6.dp),
    ) {
        AppBadgeContent(
            label = label,
            icon = icon,
            color = MaterialTheme.colorScheme.secondary,
            description = detail,
        )
        if (open) {
            Text(
                text = detail,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 4.dp),
            )
        }
    }
}
