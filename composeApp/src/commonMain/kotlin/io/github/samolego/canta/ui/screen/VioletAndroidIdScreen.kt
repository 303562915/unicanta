package io.github.samolego.canta.ui.screen

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import io.github.samolego.canta.core.CantaHandler
import io.github.samolego.canta.core.CantaPlatform
import io.github.samolego.canta.core.TweakRun
import io.github.samolego.canta.data.violet.VioletTools
import io.github.samolego.canta.generated.resources.Res
import io.github.samolego.canta.generated.resources.violet_android_id_applied
import io.github.samolego.canta.generated.resources.violet_android_id_apply
import io.github.samolego.canta.generated.resources.violet_android_id_backup
import io.github.samolego.canta.generated.resources.violet_android_id_backed_up
import io.github.samolego.canta.generated.resources.violet_android_id_current
import io.github.samolego.canta.generated.resources.violet_android_id_hint
import io.github.samolego.canta.generated.resources.violet_android_id_input
import io.github.samolego.canta.generated.resources.violet_android_id_invalid
import io.github.samolego.canta.generated.resources.violet_android_id_no_backup
import io.github.samolego.canta.generated.resources.violet_android_id_note
import io.github.samolego.canta.generated.resources.violet_android_id_random
import io.github.samolego.canta.generated.resources.violet_android_id_restore
import io.github.samolego.canta.generated.resources.violet_android_id_title
import io.github.samolego.canta.ui.component.ScreenTopBar
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource

@Composable
fun VioletAndroidIdScreen(
    handler: CantaHandler,
    platform: CantaPlatform,
    onNavigateBack: () -> Unit,
) {
    var currentId by remember { mutableStateOf<String?>(null) }
    var input by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf<TweakRun?>(null) }
    var notice by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()

    val backedUpText = stringResource(Res.string.violet_android_id_backed_up)
    val noBackupText = stringResource(Res.string.violet_android_id_no_backup)
    val invalidText = stringResource(Res.string.violet_android_id_invalid)
    val appliedText = stringResource(Res.string.violet_android_id_applied)

    suspend fun refresh() {
        val run = handler.runTweakCommand(VioletTools.androidIdGetScript(), 30_000L)
        result = run
        currentId = if (run.ok) {
            run.output.trim().takeIf { it.isNotEmpty() && !it.equals("null", ignoreCase = true) }
        } else {
            null
        }
    }

    LaunchedEffect(Unit) { refresh() }

    Scaffold(
        topBar = {
            ScreenTopBar(
                onNavigateBack = onNavigateBack,
                title = stringResource(Res.string.violet_android_id_title),
            )
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(16.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            VioletCard {
                Text(
                    text = stringResource(Res.string.violet_android_id_current, currentId ?: "—"),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                )
                notice?.let {
                    Text(text = it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                }
                violetFailureMessage(result?.failure)?.let {
                    Text(text = it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                }
                result?.let { VioletOutput(it.output) }
            }
            VioletCard {
                OutlinedTextField(
                    value = input,
                    onValueChange = { input = it.trim() },
                    singleLine = true,
                    label = { Text(stringResource(Res.string.violet_android_id_input)) },
                    supportingText = { Text(stringResource(Res.string.violet_android_id_hint)) },
                    modifier = Modifier.fillMaxWidth().showVioletKeyboardOnFocus(),
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    TextButton(
                        onClick = { input = VioletTools.randomAndroidId() },
                        enabled = !busy,
                        modifier = Modifier.weight(1f),
                    ) {
                        Text(stringResource(Res.string.violet_android_id_random))
                    }
                    TextButton(
                        onClick = {
                            val current = currentId
                            if (current.isNullOrBlank()) {
                                notice = noBackupText
                            } else {
                                platform.writeToolPref(VioletTools.PREF_ANDROID_ID_BACKUP, current)
                                notice = backedUpText
                            }
                        },
                        enabled = !busy,
                        modifier = Modifier.weight(1f),
                    ) {
                        Text(stringResource(Res.string.violet_android_id_backup))
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    TextButton(
                        onClick = {
                            val backup = platform.readToolPref(VioletTools.PREF_ANDROID_ID_BACKUP)
                            if (backup.isNullOrBlank()) {
                                notice = noBackupText
                            } else {
                                input = backup
                                notice = null
                            }
                        },
                        enabled = !busy,
                        modifier = Modifier.weight(1f),
                    ) {
                        Text(stringResource(Res.string.violet_android_id_restore))
                    }
                    Button(
                        onClick = {
                            val value = input.trim()
                            if (!VioletTools.isValidAndroidId(value)) {
                                notice = invalidText
                            } else {
                                busy = true
                                notice = null
                                scope.launch {
                                    try {
                                        val run = handler.runTweakCommand(VioletTools.androidIdSetScript(value), 30_000L)
                                        result = run
                                        if (run.ok) {
                                            notice = appliedText
                                            refresh()
                                        }
                                    } finally {
                                        busy = false
                                    }
                                }
                            }
                        },
                        enabled = !busy && handler.supportsTweakCommands,
                        modifier = Modifier.weight(1f).height(48.dp),
                    ) {
                        Text(stringResource(Res.string.violet_android_id_apply))
                    }
                }
            }
            VioletCard {
                Text(
                    text = stringResource(Res.string.violet_android_id_note),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}
