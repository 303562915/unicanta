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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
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
import io.github.samolego.canta.generated.resources.pf_avatar_history
import io.github.samolego.canta.generated.resources.pf_avatar_history_empty
import io.github.samolego.canta.generated.resources.pf_avatar_option
import io.github.samolego.canta.generated.resources.pf_avatar_presets
import io.github.samolego.canta.generated.resources.pf_avatar_presets_failed
import io.github.samolego.canta.generated.resources.pf_avatar_upload_photo
import io.github.samolego.canta.generated.resources.pf_change_avatar
import io.github.samolego.canta.generated.resources.save
import io.github.samolego.canta.ui.component.AvatarHistoryItem
import io.github.samolego.canta.ui.component.CantaDialog
import io.github.samolego.canta.ui.component.loadAvatarHistory
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.jetbrains.compose.resources.decodeToImageBitmap
import org.jetbrains.compose.resources.stringResource

private val presetIds = listOf(
    "lin", "wan", "mori", "bai", "yu", "qi", "chen",
    "extra_01", "extra_02", "extra_03", "extra_04", "extra_05", "extra_06", "extra_07", "extra_08",
    "extra_09", "extra_10", "extra_11", "extra_12", "extra_13", "extra_14", "extra_15", "extra_16",
    "extra_17", "extra_18", "extra_19", "extra_20", "extra_21", "extra_22", "extra_23", "extra_24",
    "extra_25",
)

private data class PresetAvatar(val id: String, val bytes: ByteArray, val preview: ImageBitmap)

@Composable
internal fun ProfileAvatarPicker(
    owner: String,
    onDismiss: () -> Unit,
    onUseAvatar: (ByteArray, String?) -> Unit,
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
    val history by produceState<List<AvatarHistoryItem>?>(initialValue = null, key1 = owner) {
        value = loadAvatarHistory(owner)
    }
    var selectedPreset by rememberSaveable { mutableStateOf<String?>(null) }
    var selectedHistory by rememberSaveable { mutableStateOf<String?>(null) }
    val selectedPresetItem = presets?.firstOrNull { it.id == selectedPreset }
    val selectedHistoryItem = history?.firstOrNull { it.key == selectedHistory }
    val selectedBytes = selectedPresetItem?.bytes ?: selectedHistoryItem?.bytes

    CantaDialog(
        title = stringResource(Res.string.pf_change_avatar),
        onDismissRequest = onDismiss,
        scrollable = true,
        buttons = {
            TextButton(onClick = onDismiss) { Text(stringResource(Res.string.cancel)) }
            Button(enabled = selectedBytes != null, onClick = {
                selectedBytes?.let { bytes -> onUseAvatar(bytes, selectedHistoryItem?.key) }
            }) {
                Text(stringResource(Res.string.save))
            }
        },
    ) {
        Text(stringResource(Res.string.pf_avatar_presets), style = MaterialTheme.typography.titleSmall)
        Spacer(Modifier.height(10.dp))
        val presetChoices = presets
        when {
            presetChoices == null -> LinearProgressIndicator(Modifier.fillMaxWidth())
            presetChoices.isEmpty() -> Text(
                stringResource(Res.string.pf_avatar_presets_failed),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
            )
            else -> {
                val rows = (presetChoices.size + 4) / 5
                val visibleRows = rows.coerceAtMost(3)
                val gridHeight = (visibleRows * 50 + (visibleRows - 1) * 6).dp
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(gridHeight)
                        .verticalScroll(rememberScrollState())
                        .selectableGroup(),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    presetChoices.chunked(5).forEachIndexed { rowIndex, row ->
                        Row(Modifier.fillMaxWidth()) {
                            row.forEachIndexed { index, preset ->
                                val isSelected = selectedPreset == preset.id
                                Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                                    Box(
                                        modifier = Modifier.size(50.dp).clip(CircleShape).selectable(
                                            selected = isSelected,
                                            role = Role.RadioButton,
                                            onClick = {
                                                selectedPreset = preset.id
                                                selectedHistory = null
                                            },
                                        ).border(
                                            width = if (isSelected) 3.dp else 1.dp,
                                            color = if (isSelected) MaterialTheme.colorScheme.primary
                                            else MaterialTheme.colorScheme.outlineVariant,
                                            shape = CircleShape,
                                        ).padding(4.dp),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Image(
                                            bitmap = preset.preview,
                                            contentDescription = stringResource(Res.string.pf_avatar_option, rowIndex * 5 + index + 1),
                                            modifier = Modifier.size(42.dp).clip(CircleShape),
                                            contentScale = ContentScale.Crop,
                                        )
                                    }
                                }
                            }
                            repeat(5 - row.size) { Spacer(Modifier.weight(1f)) }
                        }
                    }
                }
            }
        }

        Spacer(Modifier.height(14.dp))
        Text(stringResource(Res.string.pf_avatar_history), style = MaterialTheme.typography.titleSmall)
        Spacer(Modifier.height(8.dp))
        val historyChoices = history
        when {
            historyChoices == null -> LinearProgressIndicator(Modifier.fillMaxWidth())
            historyChoices.isEmpty() -> Text(
                stringResource(Res.string.pf_avatar_history_empty),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            else -> Column(
                modifier = Modifier.fillMaxWidth().selectableGroup(),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                historyChoices.chunked(4).forEachIndexed { rowIndex, row ->
                    Row(Modifier.fillMaxWidth()) {
                        row.forEachIndexed { index, item ->
                            val isSelected = selectedHistory == item.key
                            Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                                Box(
                                    modifier = Modifier.size(52.dp).clip(CircleShape).selectable(
                                        selected = isSelected,
                                        role = Role.RadioButton,
                                        onClick = {
                                            selectedHistory = item.key
                                            selectedPreset = null
                                        },
                                    ).border(
                                        width = if (isSelected) 3.dp else 1.dp,
                                        color = if (isSelected) MaterialTheme.colorScheme.primary
                                        else MaterialTheme.colorScheme.outlineVariant,
                                        shape = CircleShape,
                                    ).padding(4.dp),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Image(
                                        bitmap = item.preview,
                                        contentDescription = stringResource(Res.string.pf_avatar_option, rowIndex * 4 + index + 1),
                                        modifier = Modifier.size(44.dp).clip(CircleShape),
                                        contentScale = ContentScale.Crop,
                                    )
                                }
                            }
                        }
                        repeat(4 - row.size) { Spacer(Modifier.weight(1f)) }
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
