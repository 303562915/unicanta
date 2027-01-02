package io.github.samolego.canta.ui.dialog

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
// Compose 资源是扩展属性，每个用到的 key 都必须单独 import，否则 Unresolved reference。
import io.github.samolego.canta.generated.resources.Res
import io.github.samolego.canta.generated.resources.cancel
import io.github.samolego.canta.generated.resources.frozen_pool_create_tag
import io.github.samolego.canta.generated.resources.frozen_pool_new_tag
import io.github.samolego.canta.generated.resources.frozen_pool_tags_empty
import io.github.samolego.canta.generated.resources.frozen_pool_tags_title
import io.github.samolego.canta.generated.resources.ok
import io.github.samolego.canta.ui.component.CantaDialog
import io.github.samolego.canta.ui.component.WIDE_DIALOG_WIDTH
import org.jetbrains.compose.resources.stringResource

/** 标签列表最多占这么高，再多让名单自己滚，底下按钮始终看得见。 */
private val TAG_LIST_MAX_HEIGHT = 320.dp

/**
 * 「给一个应用选标签」的对话框。
 *
 * 上面一行是新建标签的输入框，下面勾选这个应用当前属于哪些标签；
 * 点确定把勾好的集合交回调用方，新建标签只负责把名字抛出去（去重由调用方做）。
 *
 * @param allTags 现有全部标签名
 * @param selected 这个应用当前所属的标签
 * @param onConfirm 确认后的标签集合
 * @param onCreateTag 新建一个标签（名字去重由调用方做）
 * @param onDismiss 关闭对话框
 */
@Composable
fun TagPickerDialog(
    allTags: List<String>,
    selected: Set<String>,
    onConfirm: (Set<String>) -> Unit,
    onCreateTag: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    // 勾选状态跟着本次对话框走，取消就丢掉，不污染调用方那份。
    var checkedTags by remember { mutableStateOf(selected) }
    var newTagName by remember { mutableStateOf("") }
    // 本次对话框里新建的标签：列进来让用户看得见、也默认勾上，确定时才落盘。
    val createdTags = remember { mutableListOf<String>() }
    val visibleTags = allTags + createdTags

    CantaDialog(
        onDismissRequest = onDismiss,
        title = stringResource(Res.string.frozen_pool_tags_title),
        widthFraction = WIDE_DIALOG_WIDTH,
        // 内容自己滚（LazyColumn），这里不要再叠一层 verticalScroll。
        scrollable = false,
        buttons = {
            TextButton(onClick = onDismiss) { Text(stringResource(Res.string.cancel)) }
            TextButton(
                onClick = {
                    // 先交回结果再关，避免调用方在关闭后才收到集合而拿不到会话。
                    onConfirm(checkedTags)
                    onDismiss()
                },
            ) {
                Text(stringResource(Res.string.ok))
            }
        },
    ) {
        // 第一行：新建标签
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            OutlinedTextField(
                value = newTagName,
                onValueChange = { newTagName = it },
                placeholder = { Text(stringResource(Res.string.frozen_pool_new_tag)) },
                singleLine = true,
                modifier = Modifier.weight(1f),
            )
            Spacer(modifier = Modifier.width(8.dp))
            TextButton(
                onClick = {
                    val name = newTagName.trim()
                    // 重名不再新增一个（标签名是唯一键；重复会让下面的列表和分组都乱）。
                    if (name.isNotEmpty() && name !in visibleTags) {
                        createdTags += name
                        checkedTags = checkedTags + name
                        onCreateTag(name)
                        newTagName = ""
                    }
                },
                enabled = newTagName.isNotBlank(),
            ) {
                Text(stringResource(Res.string.frozen_pool_create_tag))
            }
        }
        Spacer(modifier = Modifier.height(8.dp))

        // 第二块：现有标签多选
        if (allTags.isEmpty()) {
            Text(
                text = stringResource(Res.string.frozen_pool_tags_empty),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(vertical = 24.dp),
            )
        } else {
            LazyColumn(modifier = Modifier.fillMaxWidth().heightIn(max = TAG_LIST_MAX_HEIGHT)) {
                itemsIndexed(visibleTags) { index, tag ->
                    val checked = tag in checkedTags
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                checkedTags = if (checked) checkedTags - tag else checkedTags + tag
                            }
                            .padding(vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        // onCheckedChange = null：整行可点，避免勾选框和整行两套点击打架。
                        Checkbox(checked = checked, onCheckedChange = null)
                        Spacer(modifier = Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = tag,
                                style = MaterialTheme.typography.bodyMedium,
                                maxLines = 1,
                            )
                        }
                    }
                }
            }
        }
    }
}
