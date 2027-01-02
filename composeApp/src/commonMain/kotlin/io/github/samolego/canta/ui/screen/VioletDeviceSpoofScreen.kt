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
import androidx.compose.material3.AlertDialog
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
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.samolego.canta.core.CantaHandler
import io.github.samolego.canta.core.CantaPlatform
import io.github.samolego.canta.core.TweakRun
import io.github.samolego.canta.data.violet.VioletTools
import io.github.samolego.canta.generated.resources.Res
import io.github.samolego.canta.generated.resources.violet_cancel
import io.github.samolego.canta.generated.resources.violet_confirm
import io.github.samolego.canta.generated.resources.violet_root_required
import io.github.samolego.canta.generated.resources.violet_spoof_applied
import io.github.samolego.canta.generated.resources.violet_spoof_apply
import io.github.samolego.canta.generated.resources.violet_spoof_brand
import io.github.samolego.canta.generated.resources.violet_spoof_current
import io.github.samolego.canta.generated.resources.violet_spoof_device
import io.github.samolego.canta.generated.resources.violet_spoof_fill_current
import io.github.samolego.canta.generated.resources.violet_spoof_fill_original
import io.github.samolego.canta.generated.resources.violet_spoof_fingerprint
import io.github.samolego.canta.generated.resources.violet_spoof_manufacturer
import io.github.samolego.canta.generated.resources.violet_spoof_model
import io.github.samolego.canta.generated.resources.violet_spoof_no_original
import io.github.samolego.canta.generated.resources.violet_spoof_note
import io.github.samolego.canta.generated.resources.violet_spoof_remove
import io.github.samolego.canta.generated.resources.violet_spoof_remove_confirm
import io.github.samolego.canta.generated.resources.violet_spoof_removed
import io.github.samolego.canta.generated.resources.violet_spoof_required
import io.github.samolego.canta.generated.resources.violet_spoof_save_original
import io.github.samolego.canta.generated.resources.violet_spoof_saved
import io.github.samolego.canta.generated.resources.violet_spoof_title
import io.github.samolego.canta.ui.component.ScreenTopBar
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource

@Composable
fun VioletDeviceSpoofScreen(
    handler: CantaHandler,
    platform: CantaPlatform,
    onNavigateBack: () -> Unit,
) {
    var currentBrand by remember { mutableStateOf("") }
    var currentManufacturer by remember { mutableStateOf("") }
    var currentModel by remember { mutableStateOf("") }
    var currentDevice by remember { mutableStateOf("") }
    var currentFingerprint by remember { mutableStateOf("") }

    var brand by remember { mutableStateOf("") }
    var manufacturer by remember { mutableStateOf("") }
    var model by remember { mutableStateOf("") }
    var device by remember { mutableStateOf("") }
    var fingerprint by remember { mutableStateOf("") }

    var busy by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf<TweakRun?>(null) }
    var notice by remember { mutableStateOf<String?>(null) }
    var askingRemove by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val canRoot = rememberVioletRootAccess(handler)

    val savedText = stringResource(Res.string.violet_spoof_saved)
    val noOriginalText = stringResource(Res.string.violet_spoof_no_original)
    val requiredText = stringResource(Res.string.violet_spoof_required)
    val appliedText = stringResource(Res.string.violet_spoof_applied)
    val removedText = stringResource(Res.string.violet_spoof_removed)

    suspend fun refresh() {
        val run = handler.runTweakCommand(VioletTools.devicePropsScript(), 30_000L)
        result = run
        if (run.ok) {
            val props = VioletTools.parseProps(run.output)
            currentBrand = props["ro.product.brand"].orEmpty()
            currentManufacturer = props["ro.product.manufacturer"].orEmpty()
            currentModel = props["ro.product.model"].orEmpty()
            currentDevice = props["ro.product.device"].orEmpty()
            currentFingerprint = props["ro.build.fingerprint"].orEmpty()
        }
    }

    LaunchedEffect(Unit) { refresh() }

    Scaffold(
        topBar = {
            ScreenTopBar(
                onNavigateBack = onNavigateBack,
                title = stringResource(Res.string.violet_spoof_title),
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
                    text = stringResource(Res.string.violet_spoof_current),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    text = buildString {
                        append("brand: ").append(currentBrand.ifEmpty { "—" }).append('\n')
                        append("manufacturer: ").append(currentManufacturer.ifEmpty { "—" }).append('\n')
                        append("model: ").append(currentModel.ifEmpty { "—" }).append('\n')
                        append("device: ").append(currentDevice.ifEmpty { "—" }).append('\n')
                        append("fingerprint: ").append(currentFingerprint.ifEmpty { "—" })
                    },
                    style = MaterialTheme.typography.bodySmall,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 11.sp,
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
                    value = brand,
                    onValueChange = { brand = it },
                    singleLine = true,
                    label = { Text(stringResource(Res.string.violet_spoof_brand)) },
                    modifier = Modifier.fillMaxWidth().showVioletKeyboardOnFocus(),
                )
                OutlinedTextField(
                    value = manufacturer,
                    onValueChange = { manufacturer = it },
                    singleLine = true,
                    label = { Text(stringResource(Res.string.violet_spoof_manufacturer)) },
                    modifier = Modifier.fillMaxWidth().showVioletKeyboardOnFocus(),
                )
                OutlinedTextField(
                    value = model,
                    onValueChange = { model = it },
                    singleLine = true,
                    label = { Text(stringResource(Res.string.violet_spoof_model)) },
                    modifier = Modifier.fillMaxWidth().showVioletKeyboardOnFocus(),
                )
                OutlinedTextField(
                    value = device,
                    onValueChange = { device = it },
                    singleLine = true,
                    label = { Text(stringResource(Res.string.violet_spoof_device)) },
                    modifier = Modifier.fillMaxWidth().showVioletKeyboardOnFocus(),
                )
                OutlinedTextField(
                    value = fingerprint,
                    onValueChange = { fingerprint = it },
                    singleLine = true,
                    label = { Text(stringResource(Res.string.violet_spoof_fingerprint)) },
                    modifier = Modifier.fillMaxWidth().showVioletKeyboardOnFocus(),
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    TextButton(
                        onClick = {
                            brand = currentBrand
                            manufacturer = currentManufacturer
                            model = currentModel
                            device = currentDevice
                            fingerprint = currentFingerprint
                            notice = null
                        },
                        enabled = !busy,
                        modifier = Modifier.weight(1f),
                    ) {
                        Text(stringResource(Res.string.violet_spoof_fill_current))
                    }
                    TextButton(
                        onClick = {
                            val values = listOf(
                                currentBrand, currentManufacturer, currentModel, currentDevice, currentFingerprint,
                            )
                            if (values.any { it.isBlank() }) {
                                notice = noOriginalText
                            } else {
                                platform.writeToolPref(VioletTools.PREF_SPOOF_BRAND, currentBrand)
                                platform.writeToolPref(VioletTools.PREF_SPOOF_MANUFACTURER, currentManufacturer)
                                platform.writeToolPref(VioletTools.PREF_SPOOF_MODEL, currentModel)
                                platform.writeToolPref(VioletTools.PREF_SPOOF_DEVICE, currentDevice)
                                platform.writeToolPref(VioletTools.PREF_SPOOF_FINGERPRINT, currentFingerprint)
                                notice = savedText
                            }
                        },
                        enabled = !busy,
                        modifier = Modifier.weight(1f),
                    ) {
                        Text(stringResource(Res.string.violet_spoof_save_original))
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    TextButton(
                        onClick = {
                            val b = platform.readToolPref(VioletTools.PREF_SPOOF_BRAND)
                            val m = platform.readToolPref(VioletTools.PREF_SPOOF_MANUFACTURER)
                            val mo = platform.readToolPref(VioletTools.PREF_SPOOF_MODEL)
                            val d = platform.readToolPref(VioletTools.PREF_SPOOF_DEVICE)
                            val f = platform.readToolPref(VioletTools.PREF_SPOOF_FINGERPRINT)
                            if (b.isNullOrBlank() || m.isNullOrBlank() || mo.isNullOrBlank() || d.isNullOrBlank()) {
                                notice = noOriginalText
                            } else {
                                brand = b
                                manufacturer = m
                                model = mo
                                device = d
                                fingerprint = f.orEmpty()
                                notice = null
                            }
                        },
                        enabled = !busy,
                        modifier = Modifier.weight(1f),
                    ) {
                        Text(stringResource(Res.string.violet_spoof_fill_original))
                    }
                    Button(
                        onClick = {
                            val script = VioletTools.deviceSpoofScript(brand, manufacturer, model, device, fingerprint)
                            if (script == null) {
                                notice = requiredText
                            } else if (!busy) {
                                busy = true
                                notice = null
                                scope.launch {
                                    try {
                                        val run = handler.runTweakCommand(script, 60_000L)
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
                        enabled = !busy && canRoot && handler.supportsTweakCommands,
                        modifier = Modifier.weight(1f).height(48.dp),
                    ) {
                        Text(stringResource(Res.string.violet_spoof_apply))
                    }
                }
                if (!canRoot) {
                    Text(
                        text = stringResource(Res.string.violet_root_required),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }
            VioletCard {
                Text(
                    text = stringResource(Res.string.violet_spoof_note),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                TextButton(
                    onClick = { if (!busy) askingRemove = true },
                    enabled = !busy && canRoot && handler.supportsTweakCommands,
                ) {
                    Text(stringResource(Res.string.violet_spoof_remove), color = MaterialTheme.colorScheme.error)
                }
            }
        }
    }

    if (askingRemove) {
        AlertDialog(
            onDismissRequest = { askingRemove = false },
            title = { Text(stringResource(Res.string.violet_spoof_remove)) },
            text = { Text(stringResource(Res.string.violet_spoof_remove_confirm)) },
            confirmButton = {
                TextButton(onClick = {
                    askingRemove = false
                    if (!busy) {
                        busy = true
                        notice = null
                        scope.launch {
                            try {
                                val run = handler.runTweakCommand(VioletTools.removeDeviceSpoofScript(), 30_000L)
                                result = run
                                if (run.ok) notice = removedText
                            } finally {
                                busy = false
                            }
                        }
                    }
                }) { Text(stringResource(Res.string.violet_confirm)) }
            },
            dismissButton = {
                TextButton(onClick = { askingRemove = false }) { Text(stringResource(Res.string.violet_cancel)) }
            },
        )
    }
}
