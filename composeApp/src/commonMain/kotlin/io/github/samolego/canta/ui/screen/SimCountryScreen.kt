package io.github.samolego.canta.ui.screen

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.foundation.BorderStroke
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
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
import io.github.samolego.canta.generated.resources.sim_picker_hint
import io.github.samolego.canta.generated.resources.sim_need_permission
import io.github.samolego.canta.generated.resources.sim_need_runtime
import io.github.samolego.canta.generated.resources.sim_no_override
import io.github.samolego.canta.generated.resources.sim_no_sim
import io.github.samolego.canta.generated.resources.sim_overview_carrier
import io.github.samolego.canta.generated.resources.sim_overview_country
import io.github.samolego.canta.generated.resources.sim_overview_default
import io.github.samolego.canta.generated.resources.sim_overview_no_override
import io.github.samolego.canta.generated.resources.sim_overview_override
import io.github.samolego.canta.generated.resources.sim_overview_title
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
import io.github.samolego.canta.ui.fl.FlBarButton
import io.github.samolego.canta.ui.fl.FlGlyphs
import kotlinx.coroutines.delay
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
    var statusMessage by remember { mutableStateOf<String?>(null) }
    var statusIsError by remember { mutableStateOf(false) }
    var pickerOpen by remember { mutableStateOf<String?>(null) }
    val drafts = remember { mutableStateMapOf<Int, SimDraft>() }

    fun captureDraft() = SimDraft(countryCode, countryIsCustom, customCountry, carrier, customCarrier)
    fun seedDraft(slot: SimSlot): SimDraft {
        val written = slot.carrierOverride
        val matched = written?.let { value -> SimPresets.carriers.firstOrNull { it.english.equals(value, true) || it.name.equals(value, true) } }
        return SimDraft(slot.countryIso?.uppercase(), false, "", matched ?: if (written != null) SimPresets.customCarrier else null, if (matched == null) written.orEmpty() else "")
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
        selectedSubId?.let { drafts[it] = captureDraft() }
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
                val next = result.slots.firstOrNull { it.subId == selectedSubId } ?: result.slots.first()
                if (next.subId != selectedSubId) select(next)
            }
        } finally { reading = false }
    }
    LaunchedEffect(Unit) { load() }
    LaunchedEffect(statusMessage) {
        val message = statusMessage ?: return@LaunchedEffect
        delay(2800)
        if (statusMessage == message) statusMessage = null
    }
    fun save(slot: SimSlot) {
        val iso = if (countryIsCustom) customCountry.trim().takeIf { it.length == 2 }?.uppercase() else countryCode
        val name = if (carrier?.isCustom == true) customCarrier.trim().takeIf(String::isNotEmpty) else carrier?.english?.takeIf(String::isNotBlank)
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
            } finally { busy = false }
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
                    if (selectedSubId == slot.subId) applyDraft(SimDraft(null, false, "", null, ""))
                }
                load()
            } finally { busy = false }
        }
    }
    fun grant() { scope.launch { SimCarrierConfig.requestAccess(); load() } }

    Scaffold(containerColor = NrfrBackground) { insets ->
        Box(Modifier.fillMaxSize().padding(insets)) {
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom = 96.dp)) {
                Header(onNavigateBack, { scope.launch { load() } }, !reading && !busy)
                Text(
                    stringResource(Res.string.sim_intro),
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 20.dp),
                    style = MaterialTheme.typography.bodyLarge,
                    color = NrfrInkSoft,
                )
                when (val current = state) {
                    null, is SimSlots.Blocked -> BlockCard((current as? SimSlots.Blocked)?.reason, reading || current == null, ::grant) { scope.launch { load() } }
                    is SimSlots.Loaded -> {
                        val slots = current.slots
                        val slot = slots.firstOrNull { it.subId == selectedSubId } ?: slots.first()
                        CurrentConfigsOverview(slots, selectedSubId, ::select, reading)
                        SectionLabel(stringResource(Res.string.sim_slot))
                        PickerField(stringResource(Res.string.sim_slot), slotLabel(slot), "SIM", Modifier.padding(horizontal = 24.dp, vertical = 6.dp), expanded = pickerOpen == "slot", onExpandedChange = { pickerOpen = if (it) "slot" else null }) { close ->
                            ShowPickerSheet(stringResource(Res.string.sim_slot), close) {
                                LazyColumn(Modifier.fillMaxWidth().heightIn(max = 360.dp).padding(horizontal = 8.dp)) {
                                    items(slots) { option -> SelectorSheetOption(slotLabel(option), selected = option.subId == slot.subId) { select(option); close() } }
                                }
                            }
                        }
                        CurrentConfigCard(slot)
                        SectionLabel(stringResource(Res.string.sim_country))
                        PickerField(
                            stringResource(Res.string.sim_country),
                            if (countryIsCustom) customCountry.ifBlank { stringResource(Res.string.sim_custom) } else SimPresets.countryName(countryCode) ?: stringResource(Res.string.sim_country_unset),
                            "CN", Modifier.padding(horizontal = 24.dp, vertical = 6.dp),
                            expanded = pickerOpen == "country", onExpandedChange = { pickerOpen = if (it) "country" else null },
                        ) { close ->
                            ShowPickerSheet(stringResource(Res.string.sim_country), close) {
                                LazyColumn(Modifier.fillMaxWidth().heightIn(max = 480.dp).padding(horizontal = 8.dp)) {
                                    items(SimPresets.countries) { option -> SelectorSheetOption("${option.name} (${option.code})", selected = !countryIsCustom && countryCode == option.code) { countryCode = option.code; countryIsCustom = false; if (carrier?.region != option.code) carrier = null; close() } }
                                    item { HorizontalDivider(Modifier.padding(vertical = 4.dp)); SelectorSheetOption(stringResource(Res.string.sim_custom), selected = countryIsCustom) { countryIsCustom = true; close() } }
                                }
                            }
                        }
                        if (countryIsCustom) OutlinedTextField(
                            customCountry, { customCountry = it.filter(Char::isLetter).take(2).uppercase() }, singleLine = true,
                            label = { Text(stringResource(Res.string.sim_custom_country)) },
                            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters, imeAction = ImeAction.Done),
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 6.dp), shape = RoundedCornerShape(24.dp),
                        )
                        SectionLabel(stringResource(Res.string.sim_carrier))
                        PickerField(
                            stringResource(Res.string.sim_carrier),
                            when { carrier?.isCustom == true -> customCarrier.ifBlank { stringResource(Res.string.sim_custom) }; carrier != null -> carrier?.name.orEmpty(); else -> stringResource(Res.string.sim_carrier_unset) },
                            "OP", Modifier.padding(horizontal = 24.dp, vertical = 6.dp),
                            expanded = pickerOpen == "carrier", onExpandedChange = { pickerOpen = if (it) "carrier" else null },
                        ) { close ->
                            ShowPickerSheet(stringResource(Res.string.sim_carrier), close) {
                                LazyColumn(Modifier.fillMaxWidth().heightIn(max = 520.dp).padding(horizontal = 8.dp)) {
                                    item { SelectorSheetOption(stringResource(Res.string.sim_custom), selected = carrier?.isCustom == true) { carrier = SimPresets.customCarrier; close() } }
                                    SimPresets.carriersByRegion().forEach { (region, presets) ->
                                        item { Text(SimPresets.regionName(region), style = MaterialTheme.typography.titleSmall, color = NrfrMute, modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp)) }
                                        items(presets) { preset -> SelectorSheetOption(preset.name, selected = carrier == preset) { carrier = preset; customCarrier = preset.english; if (countryIsCustom || countryCode != preset.region) { countryCode = preset.region; countryIsCustom = false; customCountry = "" }; close() } }
                                    }
                                }
                            }
                        }
                        if (carrier?.isCustom == true) OutlinedTextField(
                            customCarrier, { customCarrier = it }, singleLine = true, label = { Text(stringResource(Res.string.sim_custom_carrier)) },
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done), modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 6.dp), shape = RoundedCornerShape(24.dp),
                        )
                        val iso = if (countryIsCustom) customCountry.trim().takeIf { it.length == 2 } else countryCode
                        val name = if (carrier?.isCustom == true) customCarrier.trim().takeIf(String::isNotEmpty) else carrier?.english?.takeIf(String::isNotBlank)
                        Row(Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 18.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            OutlinedButton(onClick = { reset(slot) }, enabled = !busy, modifier = Modifier.weight(1f).height(56.dp), shape = CircleShape, border = BorderStroke(1.dp, NrfrLineStrong), colors = ButtonDefaults.outlinedButtonColors(contentColor = NrfrInk)) { Text(stringResource(Res.string.sim_reset), style = MaterialTheme.typography.titleMedium) }
                            Button(onClick = { save(slot) }, enabled = !busy && (iso != null || name != null), modifier = Modifier.weight(1f).height(56.dp), shape = CircleShape, colors = ButtonDefaults.buttonColors(containerColor = NrfrInk, contentColor = NrfrSurface)) { Text(stringResource(Res.string.sim_save), style = MaterialTheme.typography.titleMedium) }
                        }
                        ReportLine(report, busy)
                    }
                }
            }
            SoftStatusBanner(statusMessage, statusIsError, { statusMessage = null }, Modifier.align(Alignment.BottomCenter).padding(horizontal = 24.dp).padding(bottom = 72.dp))
        }
    }
}

@Composable
private fun Header(onBack: () -> Unit, onRefresh: () -> Unit, enabled: Boolean) {
    Row(Modifier.fillMaxWidth().padding(start = 24.dp, end = 24.dp, top = 18.dp, bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        FlBarButton(FlGlyphs.arrowBack, "返回", onBack, filled = false)
        Text(stringResource(Res.string.sim_title), modifier = Modifier.weight(1f).padding(start = 18.dp), style = MaterialTheme.typography.headlineMedium.copy(fontWeight = FontWeight.Bold, letterSpacing = (-0.3).sp))
        TextButton(onClick = onRefresh, enabled = enabled) { Text(stringResource(Res.string.sim_refresh), style = MaterialTheme.typography.titleMedium, color = NrfrInk) }
    }
}

@Composable
private fun SectionLabel(text: String) {
    Text(text.uppercase(), modifier = Modifier.padding(start = 28.dp, top = 14.dp, bottom = 2.dp), style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold, letterSpacing = 0.8.sp), color = NrfrMute)
}

@Composable
private fun CurrentConfigsOverview(slots: List<SimSlot>, selectedSubId: Int?, onSelect: (SimSlot) -> Unit, loading: Boolean) {
    Surface(Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 4.dp), shape = RoundedCornerShape(28.dp), color = NrfrSurface2, border = BorderStroke(1.dp, NrfrLine), tonalElevation = 0.dp) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp).height(48.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                Text(stringResource(Res.string.sim_overview_title), style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.SemiBold), color = NrfrMute)
                if (loading) CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp, color = NrfrLink)
            }
            if (slots.isEmpty()) Text(stringResource(Res.string.sim_overview_no_override), Modifier.padding(16.dp), color = NrfrMute)
            slots.sortedBy { it.slot }.forEach { slot ->
                val active = slot.subId == selectedSubId
                Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(NrfrWash).clickable { onSelect(slot) }.padding(horizontal = 14.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Box(Modifier.height(44.dp).widthIn(min = 78.dp).clip(CircleShape).background(NrfrInk).padding(horizontal = 12.dp), contentAlignment = Alignment.Center) { Text("SIM${slot.slot}", style = MaterialTheme.typography.titleMedium.copy(fontFamily = FontFamily.Monospace, fontWeight = FontWeight.SemiBold), color = NrfrSurface) }
                    Column(Modifier.weight(1f)) {
                        Text(slot.carrierName.ifBlank { "SIM ${slot.slot}" }, style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.SemiBold), maxLines = 1, overflow = TextOverflow.Ellipsis, color = NrfrInk)
                        val summary = listOfNotNull(slot.countryIso?.let { stringResource(Res.string.sim_overview_country, it) }, slot.carrierOverride?.let { stringResource(Res.string.sim_overview_carrier, it) }).joinToString(" · ").ifBlank { stringResource(Res.string.sim_overview_no_override) }
                        Text(summary, style = MaterialTheme.typography.bodyLarge.copy(fontFamily = if (slot.hasOverride) FontFamily.Monospace else FontFamily.SansSerif), color = if (slot.hasOverride) NrfrCodeAccent else NrfrMute, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                    Text(stringResource(if (slot.hasOverride) Res.string.sim_overview_override else Res.string.sim_overview_default), Modifier.clip(CircleShape).background(if (slot.hasOverride) NrfrLinkSoft else NrfrSurface2).padding(horizontal = 12.dp, vertical = 8.dp), style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold), color = if (slot.hasOverride) NrfrLink else NrfrMute)
                }
            }
        }
    }
}

@Composable
private fun CurrentConfigCard(slot: SimSlot) {
    Surface(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 8.dp),
        shape = RoundedCornerShape(24.dp),
        color = NrfrSurface2,
    ) {
        Column(Modifier.fillMaxWidth().padding(20.dp)) {
            Text(stringResource(Res.string.sim_current), style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.SemiBold), color = NrfrInk)
            Spacer(Modifier.height(8.dp))
            if (!slot.hasOverride) {
                Text(stringResource(Res.string.sim_no_override), style = MaterialTheme.typography.bodyLarge, color = NrfrMute)
            } else {
                slot.countryIso?.let { overrideRow(stringResource(Res.string.sim_country), it) }
                slot.carrierOverride?.let { overrideRow(stringResource(Res.string.sim_carrier), it) }
            }
        }
    }
}

@Composable
private fun overrideRow(label: String, value: String) {
    Row(Modifier.fillMaxWidth().padding(vertical = 3.dp)) {
        Text(label, modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge, color = NrfrMute)
        Text(value, style = MaterialTheme.typography.bodyLarge.copy(fontFamily = FontFamily.Monospace), color = NrfrInk)
    }
}

@Composable
private fun slotLabel(slot: SimSlot): String = if (slot.carrierName.isBlank()) {
    stringResource(Res.string.sim_slot_plain, slot.slot)
} else {
    stringResource(Res.string.sim_slot_value, slot.slot, slot.carrierName)
}

@Composable
private fun PickerField(
    label: String,
    value: String,
    iconGlyph: String,
    modifier: Modifier = Modifier,
    expanded: Boolean,
    onExpandedChange: (Boolean) -> Unit,
    menu: @Composable (close: () -> Unit) -> Unit,
) {
    Box(modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(NrfrSurface2).clickable { onExpandedChange(true) }.padding(horizontal = 14.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Box(Modifier.size(48.dp).clip(RoundedCornerShape(14.dp)).background(NrfrLinkSoft), contentAlignment = Alignment.Center) { Text(iconGlyph, style = MaterialTheme.typography.titleMedium.copy(fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold), color = NrfrLink) }
            Column(Modifier.weight(1f)) {
                Text(label, style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold), color = NrfrMute)
                Spacer(Modifier.height(2.dp))
                Text(value.ifEmpty { stringResource(Res.string.sim_picker_hint) }, style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.SemiBold), color = if (value.isEmpty()) NrfrMute else NrfrInk, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Box(Modifier.size(36.dp).clip(CircleShape).background(if (expanded) NrfrLinkSoft else NrfrWash), contentAlignment = Alignment.Center) { Icon(Icons.Default.KeyboardArrowDown, contentDescription = null, tint = if (expanded) NrfrLink else NrfrMute) }
        }
        if (expanded) menu { onExpandedChange(false) }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ShowPickerSheet(title: String, onClose: () -> Unit, content: @Composable () -> Unit) {
    val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(onDismissRequest = onClose, sheetState = sheet, containerColor = NrfrSurface2, shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)) {
        Text(title, Modifier.padding(horizontal = 24.dp, vertical = 12.dp), style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.SemiBold), color = NrfrInk)
        content()
        Spacer(Modifier.height(24.dp))
    }
}

@Composable
private fun SelectorSheetOption(text: String, selected: Boolean = false, onClick: () -> Unit) {
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(if (selected) NrfrLinkSoft else Color.Transparent).clickable { onClick() }.padding(horizontal = 16.dp, vertical = 14.dp)) {
        Text(text, style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.SemiBold), color = if (selected) NrfrLink else NrfrInk, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun BlockCard(reason: SimBlock?, reading: Boolean, onGrant: () -> Unit, onRetry: () -> Unit) {
    Surface(Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 12.dp), shape = RoundedCornerShape(24.dp), color = NrfrSurface2, border = BorderStroke(1.dp, NrfrLine)) {
        Column(Modifier.padding(20.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (reading) CircularProgressIndicator(Modifier.size(28.dp), color = NrfrLink)
            else {
                Text(when (reason) { SimBlock.NO_RUNTIME -> stringResource(Res.string.sim_need_runtime); SimBlock.NO_PERMISSION -> stringResource(Res.string.sim_need_permission); SimBlock.NO_SIM -> stringResource(Res.string.sim_no_sim); SimBlock.READ_FAILED, null -> stringResource(Res.string.sim_read_failed) }, style = MaterialTheme.typography.bodyLarge, color = NrfrMute)
                TextButton(onClick = if (reason == SimBlock.NO_PERMISSION) onGrant else onRetry) { Text(stringResource(if (reason == SimBlock.NO_PERMISSION) Res.string.sim_grant else Res.string.sim_retry), color = NrfrLink) }
            }
        }
    }
}

@Composable
private fun StatusBusySpinner(color: Color) {
    CircularProgressIndicator(Modifier.size(16.dp), color = color, strokeWidth = 2.dp)
}

@Composable
private fun SoftStatusBanner(message: String?, isError: Boolean, onDismiss: () -> Unit, modifier: Modifier = Modifier) {
    AnimatedVisibility(!message.isNullOrBlank(), modifier, enter = fadeIn() + slideInVertically { it / 3 }, exit = fadeOut() + slideOutVertically { it / 3 }) {
        val accent = if (isError) NrfrError else NrfrLink
        Surface(Modifier.clickable { onDismiss() }, shape = CircleShape, color = if (isError) NrfrErrorBg else NrfrOkBg, shadowElevation = 4.dp, border = BorderStroke(1.dp, accent.copy(alpha = .18f))) {
            Row(Modifier.padding(horizontal = 18.dp, vertical = 11.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Box(Modifier.size(7.dp).clip(CircleShape).background(accent))
                Text(message.orEmpty(), style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold), color = if (isError) NrfrError else NrfrInk, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

@Composable
private fun ReportLine(report: SimReport?, busy: Boolean) {
    val message = when (val current = report) {
        null -> null
        SimReport.Saved -> stringResource(Res.string.sim_saved)
        SimReport.Reset -> stringResource(Res.string.sim_reset_done)
        is SimReport.Failed -> stringResource(Res.string.sim_failed, current.message)
    }
    if (busy) Text(stringResource(Res.string.sim_working), Modifier.fillMaxWidth().padding(horizontal = 24.dp), color = NrfrMute)
    else if (message != null) Text(message, Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 6.dp), color = if (report is SimReport.Failed) NrfrError else NrfrLink)
}

private val NrfrInk = Color(0xFF1A1917)
private val NrfrInkSoft = Color(0xFF3D3B38)
private val NrfrMute = Color(0xFF7A7670)
private val NrfrLine = Color(0xFFDDD8D1)
private val NrfrLineStrong = Color(0xFFC9C2B8)
private val NrfrBackground = Color(0xFFFAF9F7)
private val NrfrSurface = Color(0xFFFAF9F7)
private val NrfrSurface2 = Color(0xFFFFFFFF)
private val NrfrWash = Color(0xFFF1EEE9)
private val NrfrLink = Color(0xFF3B6FD4)
private val NrfrLinkSoft = Color(0xFFE8EFFC)
private val NrfrCodeAccent = Color(0xFF7A4FD1)
private val NrfrCodeBg = Color(0xFF1C1B1A)
private val NrfrCodeFg = Color(0xFFF5F2ED)
private val NrfrOkBg = Color(0xFFEEF3FB)
private val NrfrError = Color(0xFFC44A3B)
private val NrfrErrorBg = Color(0xFFFBEEED)
