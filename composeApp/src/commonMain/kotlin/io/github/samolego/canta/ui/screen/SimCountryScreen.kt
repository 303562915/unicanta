package io.github.samolego.canta.ui.screen

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.samolego.canta.core.sim.SimBlock
import io.github.samolego.canta.core.sim.SimCarrierConfig
import io.github.samolego.canta.core.sim.SimSlot
import io.github.samolego.canta.core.sim.SimSlots
import io.github.samolego.canta.core.sim.SimWrite
import io.github.samolego.canta.data.sim.SimCarrierPreset
import io.github.samolego.canta.data.sim.SimPresets
import io.github.samolego.canta.generated.resources.Res
import io.github.samolego.canta.generated.resources.sim_carrier
import io.github.samolego.canta.generated.resources.sim_carrier_unset
import io.github.samolego.canta.generated.resources.sim_country
import io.github.samolego.canta.generated.resources.sim_country_unset
import io.github.samolego.canta.generated.resources.sim_current
import io.github.samolego.canta.generated.resources.sim_custom
import io.github.samolego.canta.generated.resources.sim_custom_carrier
import io.github.samolego.canta.generated.resources.sim_custom_country
import io.github.samolego.canta.generated.resources.sim_failed
import io.github.samolego.canta.generated.resources.sim_grant
import io.github.samolego.canta.generated.resources.sim_intro
import io.github.samolego.canta.generated.resources.sim_overview_carrier
import io.github.samolego.canta.generated.resources.sim_overview_country
import io.github.samolego.canta.generated.resources.sim_overview_default
import io.github.samolego.canta.generated.resources.sim_overview_no_override
import io.github.samolego.canta.generated.resources.sim_overview_override
import io.github.samolego.canta.generated.resources.sim_overview_title
import io.github.samolego.canta.generated.resources.sim_need_permission
import io.github.samolego.canta.generated.resources.sim_need_runtime
import io.github.samolego.canta.generated.resources.sim_no_override
import io.github.samolego.canta.generated.resources.sim_no_sim
import io.github.samolego.canta.generated.resources.sim_read_failed
import io.github.samolego.canta.generated.resources.sim_refresh
import io.github.samolego.canta.generated.resources.sim_reset
import io.github.samolego.canta.generated.resources.sim_reset_done
import io.github.samolego.canta.generated.resources.sim_retry
import io.github.samolego.canta.generated.resources.sim_save
import io.github.samolego.canta.generated.resources.sim_saved
import io.github.samolego.canta.generated.resources.sim_slot
import io.github.samolego.canta.generated.resources.sim_slot_plain
import io.github.samolego.canta.generated.resources.sim_slot_value
import io.github.samolego.canta.generated.resources.sim_title
import io.github.samolego.canta.generated.resources.sim_working
import io.github.samolego.canta.ui.component.ScreenTopBar
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource

private sealed interface SimReport {
    data object Saved : SimReport
    data object Reset : SimReport
    data class Failed(val message: String) : SimReport
}

private data class SimDraft(
    val countryCode: String?,
    val countryIsCustom: Boolean,
    val customCountry: String,
    val carrier: SimCarrierPreset?,
    val customCarrier: String,
)

@Composable
fun SimCountryScreen(onNavigateBack: () -> Unit) {
    val scope = rememberCoroutineScope()
    var reading by remember { mutableStateOf(true) }
    var state by remember { mutableStateOf<SimSlots?>(null) }
    var selectedSubId by remember { mutableStateOf<Int?>(null) }
    var countryCode by remember { mutableStateOf<String?>(null) }
    var countryIsCustom by remember { mutableStateOf(false) }
    var customCountry by remember { mutableStateOf("") }
    var carrier by remember { mutableStateOf<SimCarrierPreset?>(null) }
    var customCarrier by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var report by remember { mutableStateOf<SimReport?>(null) }
    val drafts = remember { mutableStateMapOf<Int, SimDraft>() }

    fun captureDraft() = SimDraft(countryCode, countryIsCustom, customCountry, carrier, customCarrier)

    fun seedDraft(slot: SimSlot): SimDraft {
        val written = slot.carrierOverride
        val matched = written?.let { value ->
            SimPresets.carriers.firstOrNull {
                it.english.equals(value, ignoreCase = true) || it.name.equals(value, ignoreCase = true)
            }
        }
        return SimDraft(
            countryCode = slot.countryIso?.uppercase(),
            countryIsCustom = false,
            customCountry = "",
            carrier = matched ?: if (written != null) SimPresets.customCarrier else null,
            customCarrier = if (matched == null) written.orEmpty() else "",
        )
    }

    fun applyDraft(draft: SimDraft) {
        countryCode = draft.countryCode
        countryIsCustom = draft.countryIsCustom
        customCountry = draft.customCountry
        carrier = draft.carrier
        customCarrier = draft.customCarrier
    }

    fun select(slot: SimSlot) {
        if (selectedSubId == slot.subId) return
        selectedSubId?.let { previous -> drafts[previous] = captureDraft() }
        selectedSubId = slot.subId
        applyDraft(drafts[slot.subId] ?: seedDraft(slot))
        report = null
    }

    suspend fun load() {
        reading = true
        try {
            val result = SimCarrierConfig.slots()
            state = result
            if (result is SimSlots.Loaded) {
                val keep = result.slots.firstOrNull { it.subId == selectedSubId } ?: result.slots.first()
                if (keep.subId != selectedSubId) select(keep) else selectedSubId = keep.subId
            }
        } finally {
            reading = false
        }
    }

    LaunchedEffect(Unit) { load() }

    fun save(slot: SimSlot) {
        val iso = if (countryIsCustom) customCountry.trim().takeIf { it.length == 2 }?.uppercase() else countryCode
        val name = if (carrier?.isCustom == true) customCarrier.trim().takeIf { it.isNotEmpty() }
        else carrier?.english?.takeIf { it.isNotBlank() }
        if (iso == null && name == null) return
        drafts[slot.subId] = captureDraft()
        scope.launch {
            busy = true
            try {
                report = when (val result = SimCarrierConfig.apply(slot.subId, iso, name)) {
                    SimWrite.Ok -> SimReport.Saved
                    is SimWrite.Refused -> SimReport.Failed(result.message)
                }
                load()
            } finally {
                busy = false
            }
        }
    }

    fun reset(slot: SimSlot) {
        scope.launch {
            busy = true
            try {
                report = when (val result = SimCarrierConfig.reset(slot.subId)) {
                    SimWrite.Ok -> SimReport.Reset
                    is SimWrite.Refused -> SimReport.Failed(result.message)
                }
                if (report == SimReport.Reset) {
                    drafts.remove(slot.subId)
                    if (selectedSubId == slot.subId) {
                        countryCode = null
                        countryIsCustom = false
                        customCountry = ""
                        carrier = null
                        customCarrier = ""
                    }
                }
                load()
            } finally {
                busy = false
            }
        }
    }

    fun grant() {
        scope.launch { SimCarrierConfig.requestAccess(); load() }
    }

    Scaffold(
        topBar = {
            ScreenTopBar(
                onNavigateBack = onNavigateBack,
                title = stringResource(Res.string.sim_title),
                actions = {
                    TextButton(onClick = { scope.launch { load() } }, enabled = !reading && !busy) {
                        Text(stringResource(Res.string.sim_refresh))
                    }
                },
            )
        },
    ) { padding ->
        LazyColumn(modifier = Modifier.fillMaxSize().padding(padding)) {
            item(key = "intro") {
                Text(
                    text = stringResource(Res.string.sim_intro),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 10.dp),
                )
            }
            when (val current = state) {
                null, is SimSlots.Blocked -> item(key = "blocked") {
                    val reason = (current as? SimSlots.Blocked)?.reason
                    BlockCard(reason, reading || current == null, ::grant) { scope.launch { load() } }
                }
                is SimSlots.Loaded -> {
                    val slots = current.slots
                    val slot = slots.firstOrNull { it.subId == selectedSubId } ?: slots.first()
                    item(key = "current-overview") {
                        CurrentConfigsOverview(
                            slots = slots,
                            selectedSubId = selectedSubId,
                            onSelect = ::select,
                        )
                    }
                    item(key = "slot-picker") {
                        PickerField(
                            label = stringResource(Res.string.sim_slot), value = slotLabel(slot),
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                        ) { close -> slots.forEach { option ->
                            DropdownMenuItem(text = { Text(slotLabel(option)) }, onClick = { select(option); close() })
                        } }
                    }
                    item(key = "current") { CurrentConfigCard(slot) }
                    item(key = "country-picker") {
                        val customLabel = stringResource(Res.string.sim_custom)
                        val unsetLabel = stringResource(Res.string.sim_country_unset)
                        PickerField(
                            label = stringResource(Res.string.sim_country),
                            value = when {
                                countryIsCustom -> customCountry.ifBlank { customLabel }
                                else -> SimPresets.countryName(countryCode) ?: unsetLabel
                            },
                            dim = !countryIsCustom && countryCode == null,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                        ) { close ->
                            DropdownMenuItem(text = { Text(stringResource(Res.string.sim_country_unset)) }, onClick = { countryCode = null; countryIsCustom = false; close() })
                            SimPresets.countries.forEach { option ->
                                DropdownMenuItem(text = { Text("${option.name} (${option.code})") }, onClick = { countryCode = option.code; countryIsCustom = false; if (carrier?.region != option.code) carrier = null; close() })
                            }
                            DropdownMenuItem(text = { Text(stringResource(Res.string.sim_custom)) }, onClick = { countryIsCustom = true; close() })
                        }
                    }
                    if (countryIsCustom) item(key = "custom-country") {
                        OutlinedTextField(
                            value = customCountry,
                            onValueChange = { customCountry = it.filter(Char::isLetter).take(2).uppercase() },
                            singleLine = true,
                            label = { Text(stringResource(Res.string.sim_custom_country)) },
                            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters, imeAction = ImeAction.Done),
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
                        )
                    }
                    item(key = "carrier-picker") {
                        val customLabel = stringResource(Res.string.sim_custom)
                        val unsetLabel = stringResource(Res.string.sim_carrier_unset)
                        PickerField(
                            label = stringResource(Res.string.sim_carrier),
                            value = when { carrier?.isCustom == true -> customCarrier.ifBlank { customLabel }; carrier != null -> carrier?.name.orEmpty(); else -> unsetLabel },
                            dim = carrier == null,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                        ) { close ->
                            DropdownMenuItem(text = { Text(stringResource(Res.string.sim_carrier_unset)) }, onClick = { carrier = null; close() })
                            DropdownMenuItem(text = { Text(stringResource(Res.string.sim_custom)) }, onClick = { carrier = SimPresets.customCarrier; close() })
                            SimPresets.carriersByRegion().forEach { (region, presets) ->
                                Text(text = SimPresets.regionName(region), style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 2.dp))
                                presets.forEach { preset -> DropdownMenuItem(text = { Text(preset.name) }, onClick = { carrier = preset; customCarrier = preset.english; if (countryIsCustom || countryCode != preset.region) { countryCode = preset.region; countryIsCustom = false; customCountry = "" }; close() }) }
                            }
                        }
                    }
                    if (carrier?.isCustom == true) item(key = "custom-carrier") {
                        OutlinedTextField(value = customCarrier, onValueChange = { customCarrier = it }, singleLine = true, label = { Text(stringResource(Res.string.sim_custom_carrier)) }, keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done), modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp))
                    }
                    item(key = "actions") {
                        val iso = if (countryIsCustom) customCountry.trim().takeIf { it.length == 2 } else countryCode
                        val name = if (carrier?.isCustom == true) customCarrier.trim().takeIf { it.isNotEmpty() } else carrier?.english?.takeIf { it.isNotBlank() }
                        Row(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                            OutlinedButton(onClick = { reset(slot) }, enabled = !busy, modifier = Modifier.weight(1f)) { Text(stringResource(Res.string.sim_reset)) }
                            Button(onClick = { save(slot) }, enabled = !busy && (iso != null || name != null), modifier = Modifier.weight(1f)) { Text(stringResource(Res.string.sim_save)) }
                        }
                    }
                    item(key = "report") { ReportLine(report, busy) }
                }
            }
            item(key = "bottom-space") { Spacer(modifier = Modifier.height(88.dp)) }
        }
    }
}

@Composable
private fun CurrentConfigsOverview(
    slots: List<SimSlot>,
    selectedSubId: Int?,
    onSelect: (SimSlot) -> Unit,
) {
    Card(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp), shape = RoundedCornerShape(16.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
        Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(Res.string.sim_overview_title), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            slots.sortedBy { it.slot }.forEach { slot ->
                Row(
                    modifier = Modifier.fillMaxWidth()
                        .background(if (slot.subId == selectedSubId) MaterialTheme.colorScheme.surfaceContainerHigh else MaterialTheme.colorScheme.surface)
                        .clickable { onSelect(slot) }
                        .padding(vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text("SIM${slot.slot}", modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp), fontFamily = FontFamily.Monospace, fontWeight = FontWeight.SemiBold)
                    Column(modifier = Modifier.weight(1f)) {
                        Text(slot.carrierName.ifBlank { "SIM ${slot.slot}" }, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        val summary = listOfNotNull(
                            slot.countryIso?.let { stringResource(Res.string.sim_overview_country, it) },
                            slot.carrierOverride?.let { stringResource(Res.string.sim_overview_carrier, it) },
                        ).joinToString(" · ").ifBlank { stringResource(Res.string.sim_overview_no_override) }
                        Text(summary, style = MaterialTheme.typography.bodySmall, color = if (slot.hasOverride) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                    Text(stringResource(if (slot.hasOverride) Res.string.sim_overview_override else Res.string.sim_overview_default), modifier = Modifier.padding(horizontal = 8.dp), color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelMedium)
                }
            }
        }
    }
}

@Composable
private fun slotLabel(slot: SimSlot): String = if (slot.carrierName.isBlank()) stringResource(Res.string.sim_slot_plain, slot.slot) else stringResource(Res.string.sim_slot_value, slot.slot, slot.carrierName)

@Composable
private fun PickerField(label: String, value: String, modifier: Modifier = Modifier, dim: Boolean = false, menu: @Composable (close: () -> Unit) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box(modifier = modifier.fillMaxWidth()) {
        Card(modifier = Modifier.fillMaxWidth().clickable { open = true }, shape = RoundedCornerShape(12.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh)) {
            Row(modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(value, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis, color = if (dim) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface)
                }
                Icon(Icons.Default.ArrowDropDown, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) { menu { open = false } }
    }
}

@Composable
private fun CurrentConfigCard(slot: SimSlot) {
    Card(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp), shape = RoundedCornerShape(12.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)) {
        Column(modifier = Modifier.fillMaxWidth().padding(14.dp)) {
            Text(stringResource(Res.string.sim_current), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            Spacer(modifier = Modifier.height(6.dp))
            if (!slot.hasOverride) Text(stringResource(Res.string.sim_no_override), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            else {
                slot.countryIso?.let { overrideRow(stringResource(Res.string.sim_country), it) }
                slot.carrierOverride?.let { overrideRow(stringResource(Res.string.sim_carrier), it) }
            }
        }
    }
}

@Composable
private fun overrideRow(label: String, value: String) {
    Row(modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp)) {
        Text(label, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
        Text(value, style = MaterialTheme.typography.bodyMedium, fontFamily = FontFamily.Monospace, fontSize = 12.sp)
    }
}

@Composable
private fun BlockCard(reason: SimBlock?, reading: Boolean, onGrant: () -> Unit, onRetry: () -> Unit) {
    Card(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), shape = RoundedCornerShape(12.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)) {
        Column(modifier = Modifier.fillMaxWidth().padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (reading) CircularProgressIndicator(modifier = Modifier.size(26.dp))
            else {
                Text(text = when (reason) {
                    SimBlock.NO_RUNTIME -> stringResource(Res.string.sim_need_runtime)
                    SimBlock.NO_PERMISSION -> stringResource(Res.string.sim_need_permission)
                    SimBlock.NO_SIM -> stringResource(Res.string.sim_no_sim)
                    SimBlock.READ_FAILED, null -> stringResource(Res.string.sim_read_failed)
                }, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                TextButton(onClick = if (reason == SimBlock.NO_PERMISSION) onGrant else onRetry) { Text(stringResource(if (reason == SimBlock.NO_PERMISSION) Res.string.sim_grant else Res.string.sim_retry)) }
            }
        }
    }
}

@Composable
private fun ReportLine(report: SimReport?, busy: Boolean) {
    val text = when (val current = report) {
        null -> null
        SimReport.Saved -> stringResource(Res.string.sim_saved)
        SimReport.Reset -> stringResource(Res.string.sim_reset_done)
        is SimReport.Failed -> stringResource(Res.string.sim_failed, current.message)
    }
    when {
        busy -> Text(stringResource(Res.string.sim_working), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 6.dp))
        text != null -> Text(text, style = MaterialTheme.typography.bodySmall, color = if (report is SimReport.Failed) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary, modifier = Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 6.dp))
    }
}
