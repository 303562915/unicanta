package io.github.samolego.canta.ui.screen

import androidx.compose.foundation.Image
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import io.github.samolego.canta.data.imagebed.ImageBed
import io.github.samolego.canta.generated.resources.Res
import io.github.samolego.canta.generated.resources.cancel
import io.github.samolego.canta.generated.resources.pf_avatar_option
import io.github.samolego.canta.generated.resources.pf_avatar_presets
import io.github.samolego.canta.generated.resources.pf_avatar_presets_failed
import io.github.samolego.canta.generated.resources.pf_avatar_upload_photo
import io.github.samolego.canta.generated.resources.pf_change_avatar
import io.github.samolego.canta.generated.resources.save
import io.github.samolego.canta.ui.component.CantaDialog
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.jetbrains.compose.resources.decodeToImageBitmap
import org.jetbrains.compose.resources.stringResource

private val presetIds = listOf("lin", "wan", "mori", "bai", "yu", "qi", "chen")

private data class PresetAvatar(val id: String, val bytes: ByteArray, val preview: ImageBitmap)

@Composable
internal fun ProfileAvatarPicker(
    onDismiss: () -> Unit,
    onUsePreset: (ByteArray) -> Unit,
    onPickPhoto: () -> Unit,
) {
    val presets by produceState<List<PresetAvatar>?>(initialValue = null) {
        value = withContext(Dispatchers.Default) {
            presetIds.mapNotNull { id ->
                try {
                    val bytes = Res.readBytes("files/avatars/$id.jpg")
                    if (bytes.size in 1..ImageBed.AVATAR_MAX_BYTES) {
                        PresetAvatar(id, bytes, bytes.decodeToImageBitmap())
                    } else null
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    null
                }
            }
        }
    }
    var selectedId by rememberSaveable { mutableStateOf<String?>(null) }
    val selected = presets?.firstOrNull { it.id == selectedId }

    CantaDialog(
        title = stringResource(Res.string.pf_change_avatar),
        onDismissRequest = onDismiss,
        scrollable = true,
        buttons = {
            TextButton(onClick = onDismiss) { Text(stringResource(Res.string.cancel)) }
            Button(enabled = selected != null, onClick = { selected?.let { onUsePreset(it.bytes) } }) {
                Text(stringResource(Res.string.save))
            }
        },
    ) {
        Text(stringResource(Res.string.pf_avatar_presets), style = MaterialTheme.typography.titleSmall)
        Spacer(Modifier.height(10.dp))
        val choices = presets
        when {
            choices == null -> LinearProgressIndicator(Modifier.fillMaxWidth())
            choices.isEmpty() -> Text(
                stringResource(Res.string.pf_avatar_presets_failed),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
            )
            else -> Column(
                modifier = Modifier.fillMaxWidth().selectableGroup(),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                choices.chunked(3).forEachIndexed { rowIndex, row ->
                    Row(Modifier.fillMaxWidth()) {
                        row.forEachIndexed { index, preset ->
                            val isSelected = selectedId == preset.id
                            Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                                Box(
                                    modifier = Modifier.size(64.dp).clip(CircleShape).selectable(
                                        selected = isSelected,
                                        role = Role.RadioButton,
                                        onClick = { selectedId = preset.id },
                                    ).border(
                                        width = if (isSelected) 3.dp else 1.dp,
                                        color = if (isSelected) MaterialTheme.colorScheme.primary
                                        else MaterialTheme.colorScheme.outlineVariant,
                                        shape = CircleShape,
                                    ).padding(5.dp),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Image(
                                        bitmap = preset.preview,
                                        contentDescription = stringResource(Res.string.pf_avatar_option, rowIndex * 3 + index + 1),
                                        modifier = Modifier.size(54.dp).clip(CircleShape),
                                        contentScale = ContentScale.Crop,
                                    )
                                }
                            }
                        }
                        repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
                    }
                }
            }
        }
        Spacer(Modifier.height(14.dp))
        OutlinedButton(onClick = onPickPhoto, modifier = Modifier.fillMaxWidth()) {
            Text(stringResource(Res.string.pf_avatar_upload_photo))
        }
    }
}
