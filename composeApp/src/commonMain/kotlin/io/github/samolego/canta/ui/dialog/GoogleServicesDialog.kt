package io.github.samolego.canta.ui.dialog

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import io.github.samolego.canta.data.app.AppInfo
import io.github.samolego.canta.data.app.googleServiceApps
import io.github.samolego.canta.generated.resources.Res
import io.github.samolego.canta.generated.resources.google_services_description
import io.github.samolego.canta.generated.resources.google_services_disable
import io.github.samolego.canta.generated.resources.google_services_disabled_badge
import io.github.samolego.canta.generated.resources.google_services_empty
import io.github.samolego.canta.generated.resources.google_services_freeze
import io.github.samolego.canta.generated.resources.google_services_frozen_badge
import io.github.samolego.canta.generated.resources.google_services_title
import io.github.samolego.canta.ui.component.CantaDialog
import io.github.samolego.canta.ui.component.WIDE_DIALOG_WIDTH
import org.jetbrains.compose.resources.stringResource

/** 列表最多占这么高，再高就让名单自己滚：底下的两个按钮必须留在屏幕上。 */
private val LIST_MAX_HEIGHT = 300.dp

/**
 * 「Google 服务」预设：把这一组包一次冻掉或停掉。
 *
 * 进来时全选——打开这个对话框的人要的通常就是「Google 那一堆别跑了」，逐个取消比逐个勾选少见。
 *
 * @param apps 调用方已经筛过的、这台设备上真的有的 Google 包（空的就说没有）。
 * @param canSuspend 当前通道能冻结才给「冻结」那颗按钮；不能就只剩「停用」。
 */
@Composable
fun GoogleServicesDialog(
    apps: List<AppInfo>,
    canSuspend: Boolean,
    onFreeze: (List<String>) -> Unit,
    onDisable: (List<String>) -> Unit,
    onDismiss: () -> Unit,
) {
    var selected by remember { mutableStateOf(apps.map { it.packageName }.toSet()) }
    // 名字从预设清单里按包名取：设备报上来的 displayName 经常就是包名本身，或者带着一串
    // 「Google Play …」的后缀，不如这份手写的中文。
    val labels = remember { googleServiceApps.associate { it.packageName to it.label } }

    CantaDialog(
        onDismissRequest = onDismiss,
        title = stringResource(Res.string.google_services_title),
        widthFraction = WIDE_DIALOG_WIDTH,
        buttons = {
            // 「冻结」是主按钮，排在前面；通道不支持冻结时它就不出现，只剩「停用」。
            if (canSuspend) {
                TextButton(
                    onClick = {
                        // 一个都没勾就别开批次：空名单在底下会变成一次什么都不做的操作。
                        val picked = apps.map { it.packageName }.filter { it in selected }
                        if (picked.isNotEmpty()) onFreeze(picked)
                        onDismiss()
                    },
                ) { Text(stringResource(Res.string.google_services_freeze)) }
            }
            TextButton(
                onClick = {
                    val picked = apps.map { it.packageName }.filter { it in selected }
                    if (picked.isNotEmpty()) onDisable(picked)
                    onDismiss()
                },
            ) { Text(stringResource(Res.string.google_services_disable)) }
        },
    ) {
        Text(
            text = stringResource(Res.string.google_services_description),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(modifier = Modifier.height(12.dp))
        if (apps.isEmpty()) {
            Text(
                text = stringResource(Res.string.google_services_empty),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        } else {
            LazyColumn(modifier = Modifier.fillMaxWidth().heightIn(max = LIST_MAX_HEIGHT)) {
                items(apps, key = { it.packageName }) { app ->
                    GoogleServiceRow(
                        app = app,
                        label = labels[app.packageName]?.let { stringResource(it) } ?: app.name,
                        checked = app.packageName in selected,
                        onCheckedChange = { checked ->
                            selected = if (checked) {
                                selected + app.packageName
                            } else {
                                selected - app.packageName
                            }
                        },
                    )
                }
            }
        }
    }
}

/** 一行：勾选框 + 中文名 + 包名小字 + 现在的状态。整行可点，跟列表里的勾选一样。 */
@Composable
private fun GoogleServiceRow(
    app: AppInfo,
    label: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .toggleable(value = checked, role = Role.Checkbox, onValueChange = onCheckedChange)
            .padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Checkbox(checked = checked, onCheckedChange = null)
        Spacer(modifier = Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(text = label, style = MaterialTheme.typography.bodyMedium)
            Text(
                text = app.packageName,
                style = MaterialTheme.typography.bodySmall,
                color = scheme.onSurfaceVariant,
            )
        }
        // 两种状态分开写：冻结的包还在设备上、只是暂停，停用的包离开桌面；徽标说的就是这件事。
        if (app.isSuspended) {
            StatePill(text = stringResource(Res.string.google_services_frozen_badge), color = scheme.primary)
        } else if (app.isDisabledByUser) {
            StatePill(text = stringResource(Res.string.google_services_disabled_badge), color = scheme.tertiary)
        }
    }
}

@Composable
private fun StatePill(text: String, color: Color) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelSmall,
        color = color,
        modifier = Modifier
            .clip(RoundedCornerShape(percent = 50))
            .background(color.copy(alpha = 0.14f))
            .padding(horizontal = 8.dp, vertical = 2.dp),
    )
}
